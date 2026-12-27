package com.example.core.video

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.util.VLCVideoLayout
import java.io.File

/**
 * Lightweight libVLC 3.6.x fallback decoder used automatically when Media3 ExoPlayer
 * cannot parse or decode a container/codec (e.g. WMV, DivX, AC3/DTS).
 */
internal class VlcFallbackEngine(
    private val context: Context,
    private val listener: Listener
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
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val delayedTrackRefreshRunnable = Runnable { dispatchTracks() }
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
        if (attachedLayout === layout) return
        detachLayout()
        attachedLayout = layout
        runCatching {
            mediaPlayer?.attachViews(layout, /* dm = */ null, /* enableSubtitles = */ true, /* textureView = */ true)
        }.onFailure { err ->
            Log.w(TAG, "Failed to attach VLCVideoLayout", err)
        }
    }

    fun detachLayout() {
        if (attachedLayout != null) {
            runCatching { mediaPlayer?.detachViews() }
            attachedLayout = null
        }
    }

    fun load(
        file: File,
        startPositionMs: Long,
        autoPlay: Boolean,
        speed: Float,
        availableSidecars: List<SubtitleSidecarCandidate> = emptyList()
    ) {
        val player = ensurePlayer()
        currentPath = file.path
        sidecars = availableSidecars
        selectedSidecarPath = null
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
        attachedLayout?.let { layout ->
            runCatching {
                player.detachViews()
                player.attachViews(layout, null, true, true)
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

    fun setSpeed(speed: Float) {
        runCatching { mediaPlayer?.rate = speed.coerceIn(0.25f, 4.0f) }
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
                    player.addSlave(org.videolan.libvlc.interfaces.IMedia.Slave.Type.Subtitle, Uri.fromFile(subFile), true)
                }
                dispatchTracks()
            }
            return
        }
        selectedSidecarPath = null
        runCatching { player.setSpuTrack(option.trackIndex) }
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
        val options = arrayListOf(
            "--no-drop-late-frames",
            "--no-skip-frames"
        )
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
        when (event.type) {
            MediaPlayer.Event.Opening -> listener.onBuffering(true)
            MediaPlayer.Event.Buffering -> {
                listener.onBuffering(event.buffering < 100f && !isPreparedReady)
            }
            MediaPlayer.Event.Playing -> {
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
                listener.onBuffering(false)
                requestedPlayWhenReady = false
                listener.onPlayingChanged(false)
            }
            MediaPlayer.Event.Stopped -> {
                listener.onBuffering(false)
                listener.onPlayingChanged(false)
            }
            MediaPlayer.Event.TimeChanged -> {
                listener.onTimeChanged(event.timeChanged.coerceAtLeast(0L), player.length.coerceAtLeast(0L))
            }
            MediaPlayer.Event.LengthChanged -> {
                listener.onTimeChanged(player.time.coerceAtLeast(0L), event.lengthChanged.coerceAtLeast(0L))
            }
            MediaPlayer.Event.Vout -> {
                hasVoutFired = true
                flushPendingSeekIfReady(player)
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
                listener.onError("Unable to play this video format")
            }
        }
    }

    private fun emitVideoSize(player: MediaPlayer) {
        val vt = runCatching { player.currentVideoTrack }.getOrNull() ?: return
        if (vt.width > 0 && vt.height > 0) {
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
