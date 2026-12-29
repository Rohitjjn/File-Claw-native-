package com.example.core.video

import android.content.Context
import android.graphics.Color
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.View
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.interfaces.IMedia
import org.videolan.libvlc.util.VLCVideoLayout
import java.io.File

/**
 * libVLC 3.6.x fallback decoder used when Media3 cannot parse/decode a format or when
 * the user selects VLC mode / complex subtitles (PGS, VobSub, styled ASS/SSA).
 *
 * Uses SurfaceView (`textureView = false`) on an opaque black background so PiP pop-up
 * windows never render transparent, and enables `--audio-time-stretch` for smooth
 * pitch-preserving 2x long-press boost without pausing, seeking, or re-preparing.
 *
 * [useOpenSlEs] defaults to `false` (AudioTrack) because `--aout=opensles` is deprecated
 * and can interfere with volume, audio delay, or multichannel downmix; keep it as an
 * opt-in flag for device A/B testing only.
 */
internal class VlcFallbackEngine(
    private val context: Context,
    private val listener: Listener,
    private val useOpenSlEs: Boolean = false
) {
    interface Listener {
        fun onBuffering(buffering: Boolean)
        fun onPlayingChanged(isPlaying: Boolean)
        fun onTimeChanged(positionMs: Long, durationMs: Long)
        fun onVideoSizeChanged(width: Int, height: Int)
        fun onTracksChanged(audioTracks: List<VideoTrackOption>, subtitleTracks: List<VideoTrackOption>)
        fun onEnded()
        fun onError(message: String)
    }

    private companion object {
        const val TAG = "VLC_FALLBACK"
        const val VLC_SUBTITLE_OFF_ID = -1
        const val TRACK_REFRESH_DELAY_MS = 800L
        const val RATE_DIAG_WINDOW_MS = 1_200L
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val delayedTrackRefreshRunnable = Runnable { dispatchTracks() }
    private val activeAout: String = if (useOpenSlEs) "opensles" else "default(audiotrack)"
    private val layoutChangeListener = View.OnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
        if (r - l != or - ol || b - t != ob - ot) {
            applyAspectAndZoomInternal()
        }
    }
    private var libVlc: LibVLC? = null
    private var mediaPlayer: MediaPlayer? = null
    private var attachedLayout: VLCVideoLayout? = null
    private var currentPath: String? = null
    private var sidecars: List<SubtitleSidecarCandidate> = emptyList()
    private var selectedSidecarPath: String? = null
    private var pendingPauseAfterPrepare: Boolean = false
    private var pendingStartMs: Long = 0L
    private var pendingSeekMs: Long? = null
    private var requestedPlayWhenReady: Boolean = false
    private var hasReportedError: Boolean = false
    private var isPreparedReady: Boolean = false
    private var hasVoutFired: Boolean = false
    private var subtitleSettings: VideoSubtitleSettings = VideoSubtitleSettings()
    private var currentZoom: Float = VideoZoomPolicy.MIN_ZOOM
    private var currentAudioDelayMs: Long = 0L
    private var lastVideoW: Int = 0
    private var lastVideoH: Int = 0
    private var lastControlsVisible: Boolean = false
    private var lastInPip: Boolean = false
    private var lastRateChangeAtMs: Long = 0L
    private var lastRateFrom: Float = 1f
    private var lastRateTo: Float = 1f

    val isPlaying: Boolean
        get() = runCatching { mediaPlayer?.isPlaying == true }.getOrDefault(false)

    val playWhenReady: Boolean
        get() = requestedPlayWhenReady

    val currentPositionMs: Long
        get() = runCatching { mediaPlayer?.time?.coerceAtLeast(0L) ?: 0L }.getOrDefault(0L)

    val durationMs: Long
        get() = runCatching { mediaPlayer?.length?.coerceAtLeast(0L) ?: 0L }.getOrDefault(0L)

    val hasMediaLoaded: Boolean
        get() = currentPath != null && mediaPlayer?.media != null

    val isErrorState: Boolean
        get() = hasReportedError

    val isIdleState: Boolean
        get() = mediaPlayer == null || !hasMediaLoaded || (!isPreparedReady && !isPlaying)

    fun attachLayout(layout: VLCVideoLayout) {
        layout.setBackgroundColor(Color.BLACK)
        if (attachedLayout === layout) {
            applyAspectAndZoomInternal()
            return
        }
        detachLayout()
        attachedLayout = layout
        layout.addOnLayoutChangeListener(layoutChangeListener)
        runCatching {
            // SurfaceView path (textureView = false) ensures opaque rendering in PiP windows.
            mediaPlayer?.attachViews(layout, /* dm = */ null, /* enableSubtitles = */ true, /* textureView = */ false)
            applyAspectAndZoomInternal()
            layout.post { if (attachedLayout === layout) applyAspectAndZoomInternal() }
        }.onFailure { err ->
            Log.w(TAG, "Failed to attach VLCVideoLayout", err)
        }
    }

    fun detachLayout() {
        attachedLayout?.let { layout ->
            layout.removeOnLayoutChangeListener(layoutChangeListener)
            runCatching { mediaPlayer?.detachViews() }
            attachedLayout = null
        }
    }

    /** Reattaches SurfaceView when entering/leaving PiP and reapplies zoom after layout changes. */
    fun onLayoutOrPipChanged(isInPip: Boolean, reattach: Boolean) {
        lastInPip = isInPip
        val player = mediaPlayer ?: return
        val layout = attachedLayout ?: return
        layout.setBackgroundColor(Color.BLACK)
        runCatching {
            if (reattach) {
                player.detachViews()
                player.attachViews(layout, null, true, false)
            }
            applyAspectAndZoomInternal()
            layout.post { if (attachedLayout === layout) applyAspectAndZoomInternal() }
        }.onFailure { err ->
            Log.w(TAG, "Failed to update VLC video surfaces (pip=$isInPip, reattach=$reattach)", err)
        }
    }

    fun applyZoom(zoom: Float) {
        currentZoom = VideoZoomPolicy.clampZoom(zoom)
        applyAspectAndZoomInternal()
    }

    private fun applyAspectAndZoomInternal() {
        val player = mediaPlayer ?: return
        val layout = attachedLayout
        runCatching {
            // Always Fit (no Stretch / Fill / forced aspect ratio).
            player.aspectRatio = null
            // Call updateVideoSurfaces() FIRST because VLC resets scale inside it.
            player.updateVideoSurfaces()
            val vt = runCatching { player.currentVideoTrack }.getOrNull()
            val videoW = vt?.width?.takeIf { it > 0 } ?: lastVideoW
            val videoH = vt?.height?.takeIf { it > 0 } ?: lastVideoH
            val sarNum = vt?.sarNum?.takeIf { it > 0 } ?: 1
            val sarDen = vt?.sarDen?.takeIf { it > 0 } ?: 1
            val rotationDegrees = VideoZoomPolicy.vlcOrientationToDegrees(vt?.orientation ?: 0)
            val scale = VideoZoomPolicy.computeVlcScale(
                viewW = layout?.width ?: 0,
                viewH = layout?.height ?: 0,
                videoW = videoW,
                videoH = videoH,
                sarNum = sarNum,
                sarDen = sarDen,
                rotationDegrees = rotationDegrees,
                zoom = currentZoom
            )
            player.scale = scale
        }.onFailure { err ->
            Log.w(TAG, "Failed to apply VLC Fit/zoom (zoom=$currentZoom)", err)
        }
    }

    fun applySubtitleSettings(
        settings: VideoSubtitleSettings,
        controlsVisible: Boolean,
        isInPip: Boolean
    ) {
        subtitleSettings = VideoSubtitleSettingsPolicy.sanitize(settings)
        lastControlsVisible = controlsVisible
        lastInPip = isInPip
        runCatching { mediaPlayer?.setSpuDelay(subtitleSettings.delayMs * 1_000L) }
    }

    fun setAudioDelayMs(delayMs: Long) {
        currentAudioDelayMs = VideoDecoderPolicy.clampAudioDelayMs(delayMs)
        runCatching { mediaPlayer?.setAudioDelay(currentAudioDelayMs * 1_000L) }
    }

    fun load(
        file: File,
        startPositionMs: Long,
        autoPlay: Boolean,
        speed: Float,
        availableSidecars: List<SubtitleSidecarCandidate> = emptyList(),
        initialSubtitleSettings: VideoSubtitleSettings = subtitleSettings,
        initialAudioDelayMs: Long = currentAudioDelayMs
    ) {
        subtitleSettings = VideoSubtitleSettingsPolicy.sanitize(initialSubtitleSettings)
        currentAudioDelayMs = VideoDecoderPolicy.clampAudioDelayMs(initialAudioDelayMs)
        val player = ensurePlayer()
        currentPath = file.path
        sidecars = availableSidecars
        selectedSidecarPath = null
        lastVideoW = 0
        lastVideoH = 0
        mainHandler.removeCallbacks(delayedTrackRefreshRunnable)
        hasReportedError = false
        isPreparedReady = false
        hasVoutFired = false
        pendingSeekMs = null
        pendingStartMs = startPositionMs.coerceAtLeast(0L)
        pendingPauseAfterPrepare = !autoPlay
        requestedPlayWhenReady = autoPlay

        val media = Media(libVlc, Uri.fromFile(file)).apply {
            setHWDecoderEnabled(true, false)
            addOption(":audio-time-stretch")
            addOption(":subsdec-encoding=${subtitleSettings.encoding.vlcValue}")
            if (pendingStartMs > 0L) {
                addOption(":start-time=${pendingStartMs / 1000.0}")
            }
            if (!autoPlay) {
                addOption(":start-paused")
            }
        }
        player.media = media
        media.release()
        player.rate = speed.coerceIn(0.25f, 4.0f)
        player.setAudioDelay(currentAudioDelayMs * 1_000L)
        player.setSpuDelay(subtitleSettings.delayMs * 1_000L)
        attachedLayout?.let { layout ->
            layout.setBackgroundColor(Color.BLACK)
            runCatching {
                player.detachViews()
                player.attachViews(layout, null, true, false)
                applyAspectAndZoomInternal()
                layout.post { if (attachedLayout === layout) applyAspectAndZoomInternal() }
            }
        }
        listener.onBuffering(true)
        player.play()
    }

    fun updateSidecars(newSidecars: List<SubtitleSidecarCandidate>) {
        sidecars = newSidecars
        dispatchTracks()
    }

    fun play() {
        val player = mediaPlayer ?: return
        requestedPlayWhenReady = true
        pendingPauseAfterPrepare = false
        player.play()
    }

    fun pause() {
        val player = mediaPlayer ?: return
        requestedPlayWhenReady = false
        pendingPauseAfterPrepare = true
        if (player.isPlaying) {
            player.pause()
        }
        listener.onPlayingChanged(false)
    }

    fun refreshTracks() {
        dispatchTracks()
    }

    fun seekTo(positionMs: Long) {
        val player = mediaPlayer ?: return
        val dur = durationMs
        val clamped = VlcSeekPolicy.clampSeekTarget(positionMs, dur)
        if (VlcSeekPolicy.canApplySeekImmediately(isPreparedReady, hasVoutFired)) {
            pendingSeekMs = null
            applySeek(player, clamped, dur)
        } else {
            pendingSeekMs = clamped
        }
        listener.onTimeChanged(clamped, dur)
    }

    private fun applySeek(player: MediaPlayer, targetMs: Long, knownDurationMs: Long) {
        val effectiveDur = if (knownDurationMs > 0L) knownDurationMs else runCatching { player.length }.getOrDefault(0L)
        val fraction = VlcSeekPolicy.resolveSeekFraction(targetMs, effectiveDur)
        runCatching {
            if (fraction != null) {
                player.setPosition(fraction)
            } else {
                player.time = targetMs
            }
        }
    }

    private fun flushPendingSeekIfReady(player: MediaPlayer) {
        if (!VlcSeekPolicy.canApplySeekImmediately(isPreparedReady, hasVoutFired)) return
        val target = VlcSeekPolicy.resolvePendingSeek(pendingSeekMs, pendingStartMs) ?: return
        pendingSeekMs = null
        pendingStartMs = 0L
        val dur = runCatching { player.length.coerceAtLeast(0L) }.getOrDefault(0L)
        val clamped = VlcSeekPolicy.clampSeekTarget(target, dur)
        applySeek(player, clamped, dur)
        listener.onTimeChanged(clamped, dur)
    }

    /** Updates playback speed in place without pausing, seeking, re-preparing, or reattaching surfaces. */
    fun setSpeed(speed: Float) {
        val player = mediaPlayer ?: return
        val targetRate = speed.coerceIn(0.25f, 4.0f)
        val startedAt = SystemClock.elapsedRealtime()
        val prevRate = runCatching { player.rate }.getOrDefault(1f)
        val playing = runCatching { player.isPlaying }.getOrDefault(false)
        val timeMs = runCatching { player.time }.getOrDefault(-1L)
        val lengthMs = runCatching { player.length }.getOrDefault(-1L)
        val audioTrackId = runCatching { player.audioTrack }.getOrDefault(-1)
        lastRateChangeAtMs = startedAt
        lastRateFrom = prevRate
        lastRateTo = targetRate
        runCatching { player.rate = targetRate }
            .onFailure { err -> Log.w(TAG, "Rate change failed ($prevRate -> $targetRate)", err) }
        val elapsedMs = SystemClock.elapsedRealtime() - startedAt
        Log.i(
            TAG,
            "rateChange $prevRate->$targetRate playing=$playing time=${timeMs}ms length=${lengthMs}ms " +
                "audioTrack=$audioTrackId audioDelay=${currentAudioDelayMs}ms aout=$activeAout elapsed=${elapsedMs}ms"
        )
    }

    fun selectAudioTrack(option: VideoTrackOption) {
        runCatching { mediaPlayer?.setAudioTrack(option.trackIndex) }
        dispatchTracks()
    }

    fun selectSubtitleOption(option: VideoTrackOption) {
        val player = mediaPlayer ?: return
        if (option.isOffOption) {
            selectedSidecarPath = null
            runCatching { player.setSpuTrack(VLC_SUBTITLE_OFF_ID) }
            dispatchTracks()
            return
        }
        if (option.isSidecar && option.sidecarPath != null) {
            val subFile = File(option.sidecarPath)
            if (subFile.exists()) {
                selectedSidecarPath = option.sidecarPath
                runCatching {
                    player.addSlave(IMedia.Slave.Type.Subtitle, Uri.fromFile(subFile), true)
                    player.setSpuDelay(subtitleSettings.delayMs * 1_000L)
                }
                dispatchTracks()
            }
            return
        }
        selectedSidecarPath = null
        runCatching {
            player.setSpuTrack(option.trackIndex)
            player.setSpuDelay(subtitleSettings.delayMs * 1_000L)
        }
        dispatchTracks()
    }

    fun stop() {
        mainHandler.removeCallbacks(delayedTrackRefreshRunnable)
        requestedPlayWhenReady = false
        pendingPauseAfterPrepare = false
        hasVoutFired = false
        pendingSeekMs = null
        runCatching { mediaPlayer?.stop() }
    }

    fun release() {
        mainHandler.removeCallbacks(delayedTrackRefreshRunnable)
        detachLayout()
        runCatching { mediaPlayer?.setEventListener(null) }
        runCatching { mediaPlayer?.stop() }
        runCatching { mediaPlayer?.release() }
        runCatching { libVlc?.release() }
        mediaPlayer = null
        libVlc = null
        currentPath = null
        isPreparedReady = false
        hasVoutFired = false
        pendingSeekMs = null
        hasReportedError = false
    }

    private fun ensurePlayer(): MediaPlayer {
        mediaPlayer?.let { return it }
        val bottomMarginPx = VideoSubtitleSettingsPolicy.computeBottomPaddingDp(
            controlsVisible = lastControlsVisible,
            isInPip = lastInPip,
            userBottomOffsetDp = subtitleSettings.bottomOffsetDp
        ).toInt()
        val options = arrayListOf(
            "--audio-time-stretch",
            "--subsdec-encoding=${subtitleSettings.encoding.vlcValue}",
            "--freetype-rel-fontsize=${VideoSubtitleSettingsPolicy.toVlcRelFontSize(subtitleSettings.fontSizeSp)}",
            "--freetype-color=${subtitleSettings.colorPreset.toVlcRgbInt()}",
            "--freetype-background-opacity=${VideoSubtitleSettingsPolicy.toVlcBackgroundOpacity(subtitleSettings.backgroundStyle)}",
            "--sub-margin=$bottomMarginPx"
        )
        if (useOpenSlEs) {
            options.add("--aout=opensles")
        }
        Log.i(TAG, "Initializing LibVLC aout=$activeAout audioTimeStretch=true")
        val vlc = LibVLC(context.applicationContext, options)
        libVlc = vlc
        return MediaPlayer(vlc).also { player ->
            player.setEventListener { event ->
                mainHandler.post { handleEvent(player, event) }
            }
            mediaPlayer = player
        }
    }

    private fun handleEvent(player: MediaPlayer, event: MediaPlayer.Event) {
        if (player !== mediaPlayer) return
        val sinceRateMs = if (lastRateChangeAtMs > 0L) SystemClock.elapsedRealtime() - lastRateChangeAtMs else -1L
        val inRateDiag = sinceRateMs in 0L..RATE_DIAG_WINDOW_MS
        when (event.type) {
            MediaPlayer.Event.Opening -> listener.onBuffering(true)
            MediaPlayer.Event.Buffering -> {
                if (inRateDiag) {
                    Log.i(TAG, "rateDiag+${sinceRateMs}ms event=Buffering pct=${event.buffering} ($lastRateFrom->$lastRateTo aout=$activeAout)")
                }
                listener.onBuffering(event.buffering < 100f && !isPreparedReady)
            }
            MediaPlayer.Event.Playing -> {
                if (inRateDiag) {
                    Log.i(TAG, "rateDiag+${sinceRateMs}ms event=Playing time=${player.time}ms ($lastRateFrom->$lastRateTo)")
                }
                isPreparedReady = true
                listener.onBuffering(false)
                flushPendingSeekIfReady(player)
                if (pendingPauseAfterPrepare) {
                    pendingPauseAfterPrepare = false
                    requestedPlayWhenReady = false
                    runCatching { player.pause() }
                    listener.onPlayingChanged(false)
                } else {
                    requestedPlayWhenReady = true
                    listener.onPlayingChanged(true)
                }
                emitVideoSize(player)
                dispatchTracks()
                mainHandler.removeCallbacks(delayedTrackRefreshRunnable)
                mainHandler.postDelayed(delayedTrackRefreshRunnable, TRACK_REFRESH_DELAY_MS)
            }
            MediaPlayer.Event.Paused -> {
                if (inRateDiag) {
                    Log.i(TAG, "rateDiag+${sinceRateMs}ms event=Paused time=${player.time}ms ($lastRateFrom->$lastRateTo)")
                }
                listener.onBuffering(false)
                requestedPlayWhenReady = false
                listener.onPlayingChanged(false)
            }
            MediaPlayer.Event.Stopped -> {
                listener.onBuffering(false)
                listener.onPlayingChanged(false)
            }
            MediaPlayer.Event.TimeChanged -> {
                if (inRateDiag) {
                    Log.d(TAG, "rateDiag+${sinceRateMs}ms event=TimeChanged time=${event.timeChanged}ms ($lastRateFrom->$lastRateTo)")
                }
                listener.onTimeChanged(event.timeChanged.coerceAtLeast(0L), player.length.coerceAtLeast(0L))
            }
            MediaPlayer.Event.LengthChanged -> {
                listener.onTimeChanged(player.time.coerceAtLeast(0L), event.lengthChanged.coerceAtLeast(0L))
            }
            MediaPlayer.Event.Vout -> {
                hasVoutFired = true
                flushPendingSeekIfReady(player)
                applyAspectAndZoomInternal()
                emitVideoSize(player)
                dispatchTracks()
            }
            MediaPlayer.Event.ESAdded,
            MediaPlayer.Event.ESDeleted,
            MediaPlayer.Event.ESSelected -> {
                emitVideoSize(player)
                dispatchTracks()
            }
            MediaPlayer.Event.EndReached -> {
                listener.onBuffering(false)
                requestedPlayWhenReady = false
                listener.onPlayingChanged(false)
                listener.onEnded()
            }
            MediaPlayer.Event.EncounteredError -> {
                hasReportedError = true
                listener.onBuffering(false)
                requestedPlayWhenReady = false
                listener.onPlayingChanged(false)
                listener.onError("Unable to play this video format with VLC")
            }
        }
    }

    private fun emitVideoSize(player: MediaPlayer) {
        val vt = runCatching { player.currentVideoTrack }.getOrNull() ?: return
        if (vt.width > 0 && vt.height > 0) {
            val sizeChanged = vt.width != lastVideoW || vt.height != lastVideoH
            lastVideoW = vt.width
            lastVideoH = vt.height
            if (sizeChanged && currentZoom > 1.01f) {
                applyAspectAndZoomInternal()
            }
            listener.onVideoSizeChanged(vt.width, vt.height)
        }
    }

    private fun dispatchTracks() {
        val player = mediaPlayer ?: return
        val selectedAudioId = runCatching { player.audioTrack }.getOrDefault(-1)
        val audioOpts = runCatching { player.audioTracks }.getOrNull().orEmpty()
            .filter { it.id >= 0 }
            .mapIndexed { idx, desc ->
                val title = desc.name?.takeIf { it.isNotBlank() } ?: "Audio Track ${idx + 1}"
                VideoTrackOption(
                    id = "vlc_audio_${desc.id}",
                    groupIndex = 0,
                    trackIndex = desc.id,
                    label = title,
                    isSelected = desc.id == selectedAudioId,
                    displayTitle = title,
                    badgeLabel = TrackSelectionPolicy.BADGE_EMBEDDED
                )
            }

        val selectedSpuId = runCatching { player.spuTrack }.getOrDefault(VLC_SUBTITLE_OFF_ID)
        val subOpts = mutableListOf(
            VideoTrackOption(
                id = TrackSelectionPolicy.SUBTITLE_OFF_ID,
                groupIndex = -1,
                trackIndex = VLC_SUBTITLE_OFF_ID,
                label = "Off",
                isSelected = selectedSidecarPath == null && selectedSpuId == VLC_SUBTITLE_OFF_ID,
                isOffOption = true,
                displayTitle = "Off",
                badgeLabel = TrackSelectionPolicy.BADGE_OFF
            )
        )
        runCatching { player.spuTracks }.getOrNull().orEmpty()
            .filter { it.id >= 0 }
            .forEachIndexed { idx, desc ->
                val title = desc.name?.takeIf { it.isNotBlank() } ?: "Subtitle ${idx + 1}"
                subOpts.add(
                    VideoTrackOption(
                        id = "vlc_sub_${desc.id}",
                        groupIndex = 0,
                        trackIndex = desc.id,
                        label = title,
                        isSelected = selectedSidecarPath == null && desc.id == selectedSpuId,
                        displayTitle = title,
                        badgeLabel = TrackSelectionPolicy.BADGE_EMBEDDED
                    )
                )
            }
        sidecars.forEachIndexed { idx, candidate ->
            subOpts.add(
                VideoTrackOption(
                    id = "vlc_sidecar_$idx",
                    groupIndex = -1,
                    trackIndex = idx,
                    label = candidate.displayLabel,
                    isSelected = selectedSidecarPath == candidate.path,
                    isSidecar = true,
                    sidecarPath = candidate.path,
                    displayTitle = candidate.displayLabel,
                    badgeLabel = TrackSelectionPolicy.BADGE_EXTERNAL
                )
            )
        }
        listener.onTracksChanged(audioOpts, subOpts)
    }
}
