package com.example.core.video

import android.content.Context
import android.media.AudioAttributes as PlatformAudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.text.CueGroup
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import com.example.core.audio.EqualizerEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.videolan.libvlc.util.VLCVideoLayout
import java.io.File

/**
 * Owns a dedicated Media3 [ExoPlayer] + [DefaultTrackSelector] strictly for video playback.
 * Completely independent from the audio `PlayerController` ExoPlayer instance.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class VideoPlaybackController(appContext: Context) {

    private companion object {
        const val TAG = "VIDEO_PLAYER"
    }

    private val context = appContext.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val resumeStore = VideoResumeStore(context)
    private val prefsStore = VideoPreferencesStore(context)
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val trackSelector = DefaultTrackSelector(context)
    private var exoPlayer: ExoPlayer? = null
    private var exoPlayerBuiltForMode: VideoDecoderMode? = null
    private var exoPlayerAutoStage: VideoAutoStage = VideoAutoStage.HW_THEN_FFMPEG
    private var currentAutoStage: VideoAutoStage = VideoAutoStage.HW_THEN_FFMPEG
    private var hasRenderedFirstFrame: Boolean = false
    private var playingWithoutFrameStartedAtMs: Long = 0L
    private var progressJob: Job? = null
    private var loadJob: Job? = null
    private var boostReleaseJob: Job? = null
    private var lastSavedAtMs: Long = 0L
    private var pendingResumeCheckPath: String? = null
    private var pendingResumeSavedMs: Long = 0L
    private var pendingResumeApplySeek: Boolean = true
    private var wasPlayingBeforeFocusLoss: Boolean = false
    private var latestTracks: Tracks = Tracks.EMPTY
    private var focusRequest: AudioFocusRequest? = null
    private var usingVlcFallback: Boolean = false
    private var vlcFallbackEngine: VlcFallbackEngine? = null
    private var vlcTriedForPath: String? = null
    private var activeExoError: Boolean = false
    private var lastVideoCodec: String? = null
    private var lastVideoProfile: String? = null
    private var lastAudioCodec: String? = null
    private var lastZoom: Float = VideoZoomPolicy.MIN_ZOOM
    private var appliedRememberedAudioForPath: String? = null
    private var appliedRememberedSubForPath: String? = null
    private var controlsVisibleForSubtitles: Boolean = true
    private var inPipForSubtitles: Boolean = false
    private var wasBackgrounded: Boolean = false

    private val _uiState = MutableStateFlow(
        VideoPlayerUiState(
            isAutoPipEnabled = VideoPipController.isAutoPipEnabled(context),
            savedPositions = resumeStore.loadAllPositions(),
            aspectMode = prefsStore.loadAspectMode(),
            audioDelayMs = prefsStore.loadAudioDelayMs(),
            subtitleSettings = prefsStore.loadSubtitleSettings()
        )
    )
    val uiState: StateFlow<VideoPlayerUiState> = _uiState.asStateFlow()

    private val audioFocusListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        val action = VideoFocusPolicy.mapFocusChange(focusChange)
        val player = exoPlayer
        when (action) {
            FocusAction.PAUSE -> {
                wasPlayingBeforeFocusLoss = isActivePlaying()
                if (wasPlayingBeforeFocusLoss) {
                    if (usingVlcFallback) vlcFallbackEngine?.pause() else player?.pause()
                }
            }
            FocusAction.DUCK -> player?.volume = VideoFocusPolicy.DUCK_VOLUME
            FocusAction.RESUME -> {
                player?.volume = VideoFocusPolicy.FULL_VOLUME
                if (VideoFocusPolicy.shouldAutoResume(wasPlayingBeforeFocusLoss, action)) {
                    wasPlayingBeforeFocusLoss = false
                    if (usingVlcFallback) vlcFallbackEngine?.play() else player?.play()
                }
            }
            FocusAction.NONE -> Unit
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            val player = exoPlayer ?: return
            when (playbackState) {
                Player.STATE_BUFFERING -> _uiState.update { it.copy(isBuffering = true) }
                Player.STATE_READY -> {
                    activeExoError = false
                    EqualizerEngine.attach(context, player.audioSessionId)
                    val duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: 0L
                    _uiState.update {
                        it.copy(
                            isBuffering = false,
                            durationMs = if (duration > 0L) duration else it.durationMs,
                            errorMessage = null
                        )
                    }
                    applyPendingResumeIfReady(player, duration)
                }
                Player.STATE_ENDED -> handleTrackEnded()
                Player.STATE_IDLE -> _uiState.update { it.copy(isBuffering = false) }
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (usingVlcFallback) return
            _uiState.update { it.copy(isPlaying = isPlaying) }
            if (isPlaying) {
                startProgressTicker()
            } else {
                saveCurrentPositionNow()
                stopProgressTicker()
            }
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) {
            if (usingVlcFallback) return
            if (videoSize.width > 0 && videoSize.height > 0) {
                _uiState.update { it.copy(videoWidth = videoSize.width, videoHeight = videoSize.height) }
            }
        }

        override fun onRenderedFirstFrame() {
            if (usingVlcFallback) return
            hasRenderedFirstFrame = true
            playingWithoutFrameStartedAtMs = 0L
        }

        override fun onCues(cueGroup: CueGroup) {
            if (usingVlcFallback) return
            _uiState.update { it.copy(activeCues = if (it.subtitlesDisabled) emptyList() else cueGroup.cues) }
        }

        override fun onTracksChanged(tracks: Tracks) {
            if (usingVlcFallback) return
            latestTracks = tracks
            rebuildTrackLists(tracks)
            val currentItem = _uiState.value.currentItem ?: return
            val hasAnyAudio = tracks.groups.any { it.type == C.TRACK_TYPE_AUDIO && it.length > 0 }
            val hasSupportedAudio = tracks.groups.any { g ->
                g.type == C.TRACK_TYPE_AUDIO && (0 until g.length).any { g.isTrackSupported(it) }
            }
            if (!VideoDecoderPolicy.hasPlayableAudioTrack(hasAnyAudio, hasSupportedAudio) &&
                _uiState.value.decoderMode == VideoDecoderMode.AUTO &&
                vlcTriedForPath != currentItem.path
            ) {
                val resumePos = (exoPlayer?.currentPosition?.coerceAtLeast(0L) ?: 0L)
                    .takeIf { it > 0L } ?: _uiState.value.positionMs
                val autoPlay = exoPlayer?.playWhenReady == true || _uiState.value.isPlaying
                Log.w(TAG, "No playable audio track on stage $currentAutoStage for ${currentItem.fileName}; advancing decoder")
                if (advanceAutoDecoderStage("No playable audio track on Media3", resumePos, autoPlay)) {
                    return
                }
            }
            applyRememberedTracksIfNeeded(currentItem.path, usingVlc = false)
        }

        override fun onPlayerError(error: PlaybackException) {
            if (usingVlcFallback) return
            activeExoError = true
            val currentItem = _uiState.value.currentItem
            val diagnostic = VideoDecoderPolicy.formatDiagnosticSummary(
                errorCodeName = error.errorCodeName,
                videoCodec = lastVideoCodec,
                videoProfile = lastVideoProfile,
                width = _uiState.value.videoWidth,
                height = _uiState.value.videoHeight,
                audioCodec = lastAudioCodec,
                videoDecoderName = _uiState.value.videoDecoderName,
                audioDecoderName = _uiState.value.audioDecoderName
            )
            Log.w(TAG, "Video playback error on stage $currentAutoStage [$diagnostic]", error)
            if (currentItem != null && _uiState.value.decoderMode == VideoDecoderMode.AUTO) {
                val resumePos = (exoPlayer?.currentPosition?.coerceAtLeast(0L) ?: 0L)
                    .takeIf { it > 0L } ?: _uiState.value.positionMs
                val autoPlay = exoPlayer?.playWhenReady == true || _uiState.value.isPlaying
                val isContainerOrManifestError =
                    error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED ||
                        error.errorCode == PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED
                if (isContainerOrManifestError && vlcTriedForPath != currentItem.path) {
                    // NextLib replaces decoders, not extractors; container errors jump straight to VLC.
                    switchToVlcFallback(currentItem, resumePos, autoPlay, reason = diagnostic)
                    return
                }
                if (error.errorCode in VideoPlaybackErrorPolicy.VLC_FALLBACK_ERROR_CODES &&
                    advanceAutoDecoderStage(diagnostic, resumePos, autoPlay)
                ) {
                    return
                }
            }
            _uiState.update {
                it.copy(
                    isBuffering = false,
                    isPlaying = false,
                    decoderReason = diagnostic,
                    errorMessage = error.errorCodeName.takeIf { n -> n.isNotBlank() }?.let { n -> "Unable to play video ($n)\n$diagnostic" }
                        ?: "Unable to play this video file"
                )
            }
        }
    }

    private val analyticsListener = object : AnalyticsListener {
        override fun onVideoDecoderInitialized(
            eventTime: AnalyticsListener.EventTime,
            decoderName: String,
            initializedTimestampMs: Long,
            initializationDurationMs: Long
        ) {
            if (usingVlcFallback) return
            Log.i(TAG, "Video decoder initialized: $decoderName (${VideoDecoderPolicy.classifyDecoderKind(decoderName)})")
            _uiState.update { it.copy(videoDecoderName = decoderName) }
        }

        override fun onAudioDecoderInitialized(
            eventTime: AnalyticsListener.EventTime,
            decoderName: String,
            initializedTimestampMs: Long,
            initializationDurationMs: Long
        ) {
            if (usingVlcFallback) return
            Log.i(TAG, "Audio decoder initialized: $decoderName (${VideoDecoderPolicy.classifyDecoderKind(decoderName)})")
            _uiState.update { it.copy(audioDecoderName = decoderName) }
        }

        override fun onVideoInputFormatChanged(
            eventTime: AnalyticsListener.EventTime,
            format: Format,
            decoderReuseEvaluation: DecoderReuseEvaluation?
        ) {
            lastVideoCodec = format.sampleMimeType ?: format.codecs
            lastVideoProfile = format.codecs
        }

        override fun onAudioInputFormatChanged(
            eventTime: AnalyticsListener.EventTime,
            format: Format,
            decoderReuseEvaluation: DecoderReuseEvaluation?
        ) {
            lastAudioCodec = format.sampleMimeType ?: format.codecs
        }
    }

    private fun isActivePlaying(): Boolean =
        if (usingVlcFallback) vlcFallbackEngine?.isPlaying == true else exoPlayer?.isPlaying == true

    private fun ensureVlcEngine(): VlcFallbackEngine {
        vlcFallbackEngine?.let { return it }
        return VlcFallbackEngine(
            context = context,
            listener = object : VlcFallbackEngine.Listener {
                override fun onBuffering(buffering: Boolean) {
                    if (usingVlcFallback) _uiState.update { it.copy(isBuffering = buffering) }
                }

                override fun onPlayingChanged(isPlaying: Boolean) {
                    if (!usingVlcFallback) return
                    _uiState.update { it.copy(isPlaying = isPlaying) }
                    if (isPlaying) {
                        startProgressTicker()
                    } else {
                        saveCurrentPositionNow()
                        stopProgressTicker()
                    }
                }

                override fun onTimeChanged(positionMs: Long, durationMs: Long) {
                    if (!usingVlcFallback) return
                    val cur = _uiState.value
                    val nextDur = if (durationMs > 0L) durationMs else cur.durationMs
                    val prevSnap = VideoTickerPolicy.Snapshot(cur.positionMs, cur.durationMs, cur.bufferedMs)
                    val nextSnap = VideoTickerPolicy.Snapshot(positionMs, nextDur, cur.bufferedMs)
                    if (VideoTickerPolicy.shouldEmit(prevSnap, nextSnap, isScrubbing = cur.isScrubbing)) {
                        _uiState.update { it.copy(positionMs = positionMs, durationMs = nextDur) }
                    }
                }

                override fun onVideoSizeChanged(width: Int, height: Int) {
                    if (usingVlcFallback) _uiState.update { it.copy(videoWidth = width, videoHeight = height) }
                }

                override fun onTracksChanged(
                    audioTracks: List<VideoTrackOption>,
                    subtitleTracks: List<VideoTrackOption>
                ) {
                    if (usingVlcFallback) {
                        _uiState.update { it.copy(audioTracks = audioTracks, subtitleTracks = subtitleTracks) }
                        _uiState.value.currentItem?.let { applyRememberedTracksIfNeeded(it.path, usingVlc = true) }
                    }
                }

                override fun onEnded() {
                    if (usingVlcFallback) handleTrackEnded()
                }

                override fun onError(message: String) {
                    if (usingVlcFallback) {
                        _uiState.update { it.copy(isBuffering = false, isPlaying = false, errorMessage = message) }
                    }
                }
            }
        ).also { vlcFallbackEngine = it }
    }

    /**
     * Advances Auto-mode decoding in strict order:
     * HW_THEN_FFMPEG -> FFMPEG_SW (NextLib) -> VLC (last resort), always resuming at [resumePosMs].
     */
    private fun advanceAutoDecoderStage(reason: String, resumePosMs: Long, autoPlay: Boolean): Boolean {
        val currentItem = _uiState.value.currentItem ?: return false
        val nextStage = VideoDecoderPolicy.nextAutoStage(currentAutoStage) ?: return false
        return when (nextStage) {
            VideoAutoStage.FFMPEG_SW -> {
                val file = File(currentItem.path)
                if (!file.exists() || !file.canRead()) return false
                currentAutoStage = VideoAutoStage.FFMPEG_SW
                activeExoError = false
                hasRenderedFirstFrame = false
                playingWithoutFrameStartedAtMs = 0L
                Log.i(TAG, "Auto decoder stage -> FFMPEG_SW at ${resumePosMs}ms ($reason)")
                val player = rebuildExoPlayer(mode = VideoDecoderMode.AUTO, autoStage = VideoAutoStage.FFMPEG_SW)
                val spec = PlaybackSpeedPolicy.restoreSpec(_uiState.value.userSpeed)
                player.playbackParameters = PlaybackParameters(spec.speed, spec.pitch)
                if (autoPlay) requestAudioFocus()
                player.setMediaItem(buildVideoMediaItem(file, currentItem.id), resumePosMs)
                player.playWhenReady = autoPlay
                player.prepare()
                _uiState.update {
                    it.copy(
                        usingVlcFallback = false,
                        positionMs = resumePosMs,
                        isPlaying = autoPlay,
                        isBuffering = true,
                        videoDecoderName = null,
                        audioDecoderName = null,
                        decoderReason = "FFmpeg SW fallback ($reason)",
                        errorMessage = null
                    )
                }
                true
            }
            VideoAutoStage.VLC -> {
                if (vlcTriedForPath == currentItem.path) return false
                Log.i(TAG, "Auto decoder stage -> VLC at ${resumePosMs}ms ($reason)")
                switchToVlcFallback(currentItem, resumePosMs, autoPlay, reason = reason)
                true
            }
            VideoAutoStage.HW_THEN_FFMPEG -> false
        }
    }

    private fun switchToVlcFallback(
        item: VideoQueueItem,
        startPosMs: Long,
        autoPlay: Boolean,
        reason: String = "Compatibility fallback"
    ) {
        val file = File(item.path)
        if (!file.exists() || !file.canRead()) {
            _uiState.update { it.copy(isBuffering = false, isPlaying = false, errorMessage = "Video file not found on disk") }
            return
        }
        vlcTriedForPath = item.path
        currentAutoStage = VideoAutoStage.VLC
        usingVlcFallback = true
        activeExoError = false
        hasRenderedFirstFrame = false
        playingWithoutFrameStartedAtMs = 0L
        exoPlayer?.stop()
        exoPlayer?.clearMediaItems()
        val spec = PlaybackSpeedPolicy.restoreSpec(_uiState.value.userSpeed)
        _uiState.update {
            it.copy(
                usingVlcFallback = true,
                decoderReason = reason,
                activeCues = emptyList(),
                isBuffering = true,
                errorMessage = null,
                positionMs = startPosMs,
                isPlaying = autoPlay
            )
        }
        if (autoPlay) requestAudioFocus()
        ensureVlcEngine().load(
            file = file,
            startPositionMs = startPosMs,
            autoPlay = autoPlay,
            speed = spec.speed,
            availableSidecars = _uiState.value.sidecars,
            initialSubtitleSettings = _uiState.value.subtitleSettings,
            initialAudioDelayMs = _uiState.value.audioDelayMs
        )
        showToast(VideoPlaybackErrorPolicy.VLC_FALLBACK_TOAST)
    }

    fun attachVlcLayout(layout: VLCVideoLayout) {
        val vlc = ensureVlcEngine()
        vlc.attachLayout(layout)
        vlc.applyZoom(lastZoom)
    }

    fun detachVlcLayout() {
        vlcFallbackEngine?.detachLayout()
    }

    fun onVlcLayoutOrPipChanged(isInPip: Boolean, reattach: Boolean) {
        inPipForSubtitles = isInPip
        vlcFallbackEngine?.onLayoutOrPipChanged(isInPip = isInPip, reattach = reattach)
        vlcFallbackEngine?.applySubtitleSettings(_uiState.value.subtitleSettings, controlsVisibleForSubtitles, isInPip)
    }

    fun applyZoomToVlc(zoom: Float) {
        lastZoom = VideoZoomPolicy.clampZoom(zoom)
        if (usingVlcFallback) {
            vlcFallbackEngine?.applyZoom(lastZoom)
        }
    }

    fun setSubtitleDisplayContext(controlsVisible: Boolean, isInPip: Boolean) {
        controlsVisibleForSubtitles = controlsVisible
        inPipForSubtitles = isInPip
        if (usingVlcFallback) {
            vlcFallbackEngine?.applySubtitleSettings(_uiState.value.subtitleSettings, controlsVisible, isInPip)
        }
    }

    fun getPlayer(): ExoPlayer = ensurePlayer()

    private fun buildVideoMediaItem(file: File, mediaId: String, subtitles: List<MediaItem.SubtitleConfiguration> = emptyList()): MediaItem =
        MediaItem.Builder().setUri(Uri.fromFile(file)).setMediaId(mediaId)
            .apply { VideoMimePolicy.resolveForPath(file.path)?.let { setMimeType(it) }; if (subtitles.isNotEmpty()) setSubtitleConfigurations(subtitles) }
            .build()

    private fun rebuildExoPlayer(
        mode: VideoDecoderMode,
        autoStage: VideoAutoStage = VideoAutoStage.HW_THEN_FFMPEG
    ): ExoPlayer {
        exoPlayer?.let { old ->
            old.removeListener(playerListener)
            old.removeAnalyticsListener(analyticsListener)
            old.release()
        }
        exoPlayer = null
        exoPlayerBuiltForMode = mode
        exoPlayerAutoStage = autoStage
        hasRenderedFirstFrame = false
        playingWithoutFrameStartedAtMs = 0L
        return ensurePlayer()
    }

    private fun ensurePlayer(): ExoPlayer {
        val targetMode = _uiState.value.decoderMode
        val targetStage = if (targetMode == VideoDecoderMode.AUTO) currentAutoStage else VideoAutoStage.HW_THEN_FFMPEG
        exoPlayer?.let { existing ->
            val modeMatches = exoPlayerBuiltForMode == targetMode || targetMode == VideoDecoderMode.VLC
            val stageMatches = exoPlayerAutoStage == targetStage || targetMode == VideoDecoderMode.VLC
            if (modeMatches && stageMatches) {
                return existing
            }
            return rebuildExoPlayer(targetMode, autoStage = targetStage)
        }
        val attrs = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build()
        val p = DefaultLoadControlPolicy.params()
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(p.minBufferMs, p.maxBufferMs, p.bufferForPlaybackMs, p.bufferForPlaybackAfterRebufferMs).build()
        val renderersFactory = VideoRenderersSupport.buildRenderersFactory(
            context = context,
            decoderMode = targetMode,
            autoStage = targetStage
        )
        exoPlayerBuiltForMode = targetMode
        exoPlayerAutoStage = targetStage
        return ExoPlayer.Builder(context).setRenderersFactory(renderersFactory).setTrackSelector(trackSelector)
            .setLoadControl(loadControl).setAudioAttributes(attrs, /* handleAudioFocus = */ false)
            .setSeekBackIncrementMs(10_000L).setSeekForwardIncrementMs(10_000L).build()
            .also {
                it.addListener(playerListener)
                it.addAnalyticsListener(analyticsListener)
                exoPlayer = it
            }
    }

    fun openVideo(path: String) {
        if (path.isBlank()) return
        wasBackgrounded = false
        resumeStore.saveLastActivePath(path)
        val existing = _uiState.value.currentItem
        if (existing != null && existing.path == path && !activeExoError && _uiState.value.errorMessage == null) {
            val savedMs = resumeStore.loadPosition(path)
            if (usingVlcFallback) {
                val vlc = vlcFallbackEngine
                if (vlc == null || vlc.isErrorState || vlc.isIdleState) {
                    loadItem(existing, checkResume = true, autoPlay = true)
                    return
                }
                val pos = vlc.currentPositionMs.takeIf { it > 0L } ?: _uiState.value.positionMs
                if (!vlc.isPlaying && !vlc.isOpeningOrPreparing) {
                    requestAudioFocus()
                    val resumePos = if (pos < VideoResumePolicy.MIN_RESUME_MS && savedMs > VideoResumePolicy.MIN_RESUME_MS) {
                        vlc.seekTo(savedMs)
                        savedMs
                    } else {
                        pos
                    }
                    vlc.play()
                    _uiState.update {
                        it.copy(
                            positionMs = resumePos,
                            isPlaying = true,
                            resumeToastMessage = if (resumePos > VideoResumePolicy.MIN_RESUME_MS) {
                                VideoResumePolicy.resumeToastMessage(resumePos)
                            } else {
                                it.resumeToastMessage
                            },
                            resumeToastId = if (resumePos > VideoResumePolicy.MIN_RESUME_MS) it.resumeToastId + 1L else it.resumeToastId
                        )
                    }
                }
                return
            }
            val player = exoPlayer
            if (player == null || player.currentMediaItem == null || player.playbackState == Player.STATE_IDLE) {
                loadItem(existing, checkResume = true, autoPlay = true)
                return
            }
            val pos = player.currentPosition.coerceAtLeast(0L).takeIf { it > 0L } ?: _uiState.value.positionMs
            if (!player.isPlaying) {
                requestAudioFocus()
                val resumePos = when {
                    player.playbackState == Player.STATE_ENDED -> {
                        player.seekTo(0L)
                        0L
                    }
                    pos < VideoResumePolicy.MIN_RESUME_MS && savedMs > VideoResumePolicy.MIN_RESUME_MS -> {
                        player.seekTo(savedMs)
                        savedMs
                    }
                    else -> pos
                }
                player.playWhenReady = true
                player.play()
                _uiState.update {
                    it.copy(
                        positionMs = resumePos,
                        isPlaying = true,
                        resumeToastMessage = if (resumePos > VideoResumePolicy.MIN_RESUME_MS) {
                            VideoResumePolicy.resumeToastMessage(resumePos)
                        } else {
                            it.resumeToastMessage
                        },
                        resumeToastId = if (resumePos > VideoResumePolicy.MIN_RESUME_MS) it.resumeToastId + 1L else it.resumeToastId
                    )
                }
            }
            return
        }
        if (existing != null && existing.path != path) saveCurrentPositionNow()
        loadJob?.cancel()
        _uiState.update { it.copy(isLoading = true, errorMessage = null) }
        loadJob = scope.launch {
            runCatching { VideoQueueRepository.loadDeviceVideoQueue(context, path) }
                .onSuccess { queueData ->
                    _uiState.update { it.copy(queue = queueData.items, folderName = queueData.folderName, currentIndex = queueData.initialIndex, isLoading = false, savedPositions = resumeStore.loadAllPositions()) }
                    val initial = queueData.items.getOrNull(queueData.initialIndex) ?: run {
                        _uiState.update { it.copy(errorMessage = "Video file not found on disk") }
                        return@launch
                    }
                    loadItem(initial, checkResume = true, autoPlay = true)
                }
                .onFailure { err ->
                    Log.w(TAG, "Failed to load video queue", err)
                    _uiState.update { it.copy(isLoading = false, errorMessage = "Unable to open this video file") }
                }
        }
    }

    fun switchToIndex(index: Int) {
        val items = _uiState.value.queue
        if (index !in items.indices) return
        saveCurrentPositionNow()
        _uiState.update { it.copy(currentIndex = index, errorMessage = null, savedPositions = resumeStore.loadAllPositions()) }
        loadItem(items[index], checkResume = true)
    }

    fun nextVideo() {
        val state = _uiState.value
        if (state.queue.isEmpty()) return
        switchToIndex((state.currentIndex + 1) % state.queue.size)
    }

    fun previousVideo() {
        val state = _uiState.value
        if (state.queue.isEmpty()) return
        val curPos = if (usingVlcFallback) {
            vlcFallbackEngine?.currentPositionMs ?: 0L
        } else {
            exoPlayer?.currentPosition ?: 0L
        }
        if (curPos > 4_000L) {
            seekTo(0L)
            return
        }
        val prev = if (state.currentIndex - 1 < 0) state.queue.lastIndex else state.currentIndex - 1
        switchToIndex(prev)
    }

    fun playNextInQueue(itemId: String) {
        val state = _uiState.value
        val result = VideoQueueMutationPolicy.playNext(state.queue, state.currentIndex, itemId)
        _uiState.update { it.copy(queue = result.items, currentIndex = result.currentIndex) }
        showToast("Will play next")
    }

    fun addToQueueEnd(itemId: String) {
        val state = _uiState.value
        val result = VideoQueueMutationPolicy.addToQueueEnd(state.queue, state.currentIndex, itemId)
        _uiState.update { it.copy(queue = result.items, currentIndex = result.currentIndex) }
        showToast("Added to queue")
    }

    fun moveVideoToTrash(item: VideoQueueItem, onCurrentDeleted: () -> Unit) {
        scope.launch {
            val moved = VideoFileActionsHelper.moveToTrash(context, item.path)
            if (!moved) {
                showToast("Could not move \"${item.title}\" to trash")
                return@launch
            }
            resumeStore.clearPosition(item.path)
            val state = _uiState.value
            val result = VideoQueueMutationPolicy.removeItem(state.queue, state.currentIndex, item.id)
            _uiState.update {
                it.copy(
                    queue = result.items,
                    currentIndex = result.currentIndex,
                    savedPositions = resumeStore.loadAllPositions()
                )
            }
            showToast("Moved to trash")
            if (result.shouldExitPlayer) onCurrentDeleted()
        }
    }

    /** Restores a paused media item only after a real background (`ON_STOP`) or cold process restart, never while opening/preparing. */
    fun restorePlaybackIfNeeded(isInPip: Boolean, fallbackPath: String? = null, fromResume: Boolean = false) {
        if (fromResume) {
            if (!wasBackgrounded) return
            wasBackgrounded = false
        }
        if (_uiState.value.isLoading || isInPip) return
        val current = _uiState.value.currentItem
        if (current == null) {
            val path = fallbackPath?.takeIf { it.isNotBlank() } ?: resumeStore.loadLastActivePath() ?: return
            val file = File(path)
            if (!file.exists() || !file.canRead()) {
                _uiState.update { it.copy(isLoading = false, errorMessage = "Video file not found on disk") }
                return
            }
            loadJob?.cancel()
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            loadJob = scope.launch {
                runCatching { VideoQueueRepository.loadDeviceVideoQueue(context, path) }
                    .onSuccess { queueData ->
                        _uiState.update { it.copy(queue = queueData.items, folderName = queueData.folderName, currentIndex = queueData.initialIndex, isLoading = false, savedPositions = resumeStore.loadAllPositions()) }
                        val initial = queueData.items.getOrNull(queueData.initialIndex) ?: run {
                            _uiState.update { it.copy(errorMessage = "Video file not found on disk") }
                            return@launch
                        }
                        loadItem(initial, checkResume = true, autoPlay = false)
                    }
                    .onFailure { err ->
                        Log.w(TAG, "Failed to restore video queue", err)
                        _uiState.update { it.copy(isLoading = false, errorMessage = "Unable to restore this video file") }
                    }
            }
            return
        }

        val savedPos = resumeStore.loadPosition(current.path).coerceAtLeast(_uiState.value.positionMs)
        if (usingVlcFallback) {
            val vlc = vlcFallbackEngine
            val needsVlcRestore = VideoRestorePolicy.needsRestore(
                playerExists = vlc != null,
                mediaIdMatches = vlc?.hasMediaLoaded == true,
                hasCurrentItem = true,
                isInPip = isInPip,
                isPlayerIdle = vlc?.isIdleState == true,
                hasPlayerError = vlc?.isErrorState == true || _uiState.value.errorMessage != null,
                hasMediaItem = vlc?.hasMediaLoaded == true,
                isOpeningOrPreparing = vlc?.isOpeningOrPreparing == true
            )
            if (!needsVlcRestore) return
            val file = File(current.path)
            if (!file.exists() || !file.canRead()) {
                _uiState.update { it.copy(isPlaying = false, errorMessage = "Video file not found on disk") }
                return
            }
            _uiState.update { it.copy(errorMessage = null, positionMs = savedPos, isPlaying = false) }
            val spec = PlaybackSpeedPolicy.restoreSpec(_uiState.value.userSpeed)
            ensureVlcEngine().load(file, savedPos, autoPlay = false, speed = spec.speed, availableSidecars = _uiState.value.sidecars)
            return
        }

        val existingPlayer = exoPlayer
        val hasMedia = existingPlayer?.currentMediaItem != null
        val matches = existingPlayer?.currentMediaItem?.mediaId == current.id
        val isIdle = existingPlayer?.playbackState == Player.STATE_IDLE
        val isBuffering = existingPlayer?.playbackState == Player.STATE_BUFFERING
        val hasError = activeExoError || existingPlayer?.playerError != null || _uiState.value.errorMessage != null
        if (!VideoRestorePolicy.needsRestore(
                playerExists = existingPlayer != null,
                mediaIdMatches = matches,
                hasCurrentItem = true,
                isInPip = isInPip,
                isPlayerIdle = isIdle,
                hasPlayerError = hasError,
                hasMediaItem = hasMedia,
                isOpeningOrPreparing = isBuffering
            )
        ) return
        val file = File(current.path)
        if (!file.exists() || !file.canRead()) {
            _uiState.update { it.copy(isPlaying = false, errorMessage = "Video file not found on disk") }
            return
        }
        val player = ensurePlayer()
        activeExoError = false
        val spec = PlaybackSpeedPolicy.restoreSpec(_uiState.value.userSpeed)
        player.playbackParameters = PlaybackParameters(spec.speed, spec.pitch)
        player.setMediaItem(buildVideoMediaItem(file, current.id), savedPos)
        player.playWhenReady = false
        player.prepare()
        _uiState.update { it.copy(positionMs = savedPos, isPlaying = false, errorMessage = null) }
    }

    /** Retries playback for the current video (or last active path) after an error. */
    fun retryCurrentVideo(fallbackPath: String? = null) {
        val current = _uiState.value.currentItem
        if (current != null) {
            vlcTriedForPath = null
            activeExoError = false
            _uiState.update { it.copy(errorMessage = null) }
            loadItem(current, checkResume = true, autoPlay = true)
            return
        }
        val path = fallbackPath?.takeIf { it.isNotBlank() } ?: resumeStore.loadLastActivePath() ?: return
        openVideo(path)
    }

    fun togglePlayPause() {
        if (usingVlcFallback) {
            val vlc = ensureVlcEngine()
            if (vlc.isPlaying) {
                vlc.pause()
            } else {
                requestAudioFocus()
                vlc.play()
            }
            return
        }
        val player = ensurePlayer()
        if (player.isPlaying) {
            player.pause()
        } else {
            if (player.playbackState == Player.STATE_ENDED) player.seekTo(0L)
            requestAudioFocus()
            player.play()
        }
    }

    fun seekTo(positionMs: Long) {
        val duration = _uiState.value.durationMs.takeIf { it > 0L } ?: Long.MAX_VALUE
        val clamped = positionMs.coerceIn(0L, duration)
        if (usingVlcFallback) {
            vlcFallbackEngine?.seekTo(clamped)
            _uiState.update { it.copy(positionMs = clamped) }
            return
        }
        val player = exoPlayer ?: return
        player.seekTo(clamped)
        _uiState.update { it.copy(positionMs = clamped) }
    }

    fun setScrubbing(scrubbing: Boolean) {
        _uiState.update { it.copy(isScrubbing = scrubbing) }
    }

    /** Exact seek used exclusively when finishing a slider drag, horizontal swipe, or track tap; restores default seek parameters and play/pause state. */
    fun finishScrubbing(positionMs: Long) {
        if (usingVlcFallback) {
            val vlc = vlcFallbackEngine ?: return
            val duration = _uiState.value.durationMs.takeIf { it > 0L }
                ?: vlc.durationMs.takeIf { it > 0L }
                ?: Long.MAX_VALUE
            val clamped = VideoScrubPolicy.resolveReleaseSeekTarget(positionMs, duration)
            val shouldResume = vlc.playWhenReady || _uiState.value.isPlaying
            vlc.seekTo(clamped)
            if (shouldResume && !vlc.isPlaying) vlc.play() else if (!shouldResume && vlc.isPlaying) vlc.pause()
            _uiState.update { it.copy(positionMs = clamped, isScrubbing = false) }
            return
        }
        val player = exoPlayer ?: return
        val duration = _uiState.value.durationMs.takeIf { it > 0L }
            ?: player.duration.takeIf { it != C.TIME_UNSET && it > 0L }
            ?: Long.MAX_VALUE
        val clamped = VideoScrubPolicy.resolveReleaseSeekTarget(positionMs, duration)
        val shouldResume = player.playWhenReady || _uiState.value.isPlaying
        player.setSeekParameters(SeekParameters.EXACT)
        player.seekTo(clamped)
        player.setSeekParameters(SeekParameters.DEFAULT)
        player.playWhenReady = shouldResume
        _uiState.update { it.copy(positionMs = clamped, isScrubbing = false) }
    }

    fun seekBy(deltaMs: Long) {
        val curPos = if (usingVlcFallback) {
            vlcFallbackEngine?.currentPositionMs ?: return
        } else {
            exoPlayer?.currentPosition ?: return
        }
        seekTo(curPos + deltaMs)
    }

    fun setAutoPipEnabled(enabled: Boolean) {
        VideoPipController.setAutoPipEnabled(context, enabled)
        _uiState.update { it.copy(isAutoPipEnabled = enabled) }
        showToast(if (enabled) "Auto pop-up player on" else "Auto pop-up player off")
    }

    fun toggleAutoPip() = setAutoPipEnabled(!_uiState.value.isAutoPipEnabled)

    fun setPlaybackSpeed(speed: Float) {
        val spec = PlaybackSpeedPolicy.restoreSpec(speed)
        _uiState.update { it.copy(userSpeed = spec.speed, activeSpeed = spec.speed, isSpeedBoosted = false) }
        if (usingVlcFallback) {
            vlcFallbackEngine?.setSpeed(spec.speed)
        } else {
            exoPlayer?.playbackParameters = PlaybackParameters(spec.speed, spec.pitch)
        }
        showToast("Speed ${PlaybackSpeedPolicy.formatChipLabel(spec.speed)}")
    }

    fun startSpeedBoost() {
        boostReleaseJob?.cancel()
        val spec = PlaybackSpeedPolicy.boostSpec()
        _uiState.update { it.copy(activeSpeed = spec.speed, isSpeedBoosted = true) }
        if (usingVlcFallback) {
            vlcFallbackEngine?.setSpeed(spec.speed)
        } else {
            exoPlayer?.playbackParameters = PlaybackParameters(spec.speed, spec.pitch)
        }
    }

    fun stopSpeedBoost() {
        boostReleaseJob?.cancel()
        boostReleaseJob = scope.launch {
            delay(PlaybackSpeedPolicy.BOOST_RELEASE_DEBOUNCE_MS)
            val restore = PlaybackSpeedPolicy.restoreSpec(_uiState.value.userSpeed)
            _uiState.update { it.copy(activeSpeed = restore.speed, isSpeedBoosted = false) }
            if (usingVlcFallback) {
                vlcFallbackEngine?.setSpeed(restore.speed)
            } else {
                exoPlayer?.playbackParameters = PlaybackParameters(restore.speed, restore.pitch)
            }
        }
    }

    fun cycleLoopMode() {
        val next = _uiState.value.loopMode.next()
        _uiState.update { it.copy(loopMode = next) }
        showToast("Loop: ${next.label}")
    }

    fun setLandscapeLocked(locked: Boolean) {
        _uiState.update { it.copy(isLandscapeLocked = locked) }
    }

    fun refreshTracks() {
        if (usingVlcFallback) {
            vlcFallbackEngine?.refreshTracks()
        } else {
            rebuildTrackLists(latestTracks)
        }
    }

    fun switchToCompatibilityEngine(option: VideoTrackOption) {
        if (!TrackSelectionPolicy.shouldSwitchToCompatibilityEngine(option, usingVlcFallback)) return
        val currentItem = _uiState.value.currentItem ?: return
        val resumePos = (exoPlayer?.currentPosition?.coerceAtLeast(0L) ?: 0L)
            .takeIf { it > 0L } ?: _uiState.value.positionMs
        val autoPlay = exoPlayer?.playWhenReady == true || _uiState.value.isPlaying
        switchToVlcFallback(currentItem, resumePos, autoPlay)
    }

    fun setDecoderMode(mode: VideoDecoderMode) {
        val currentItem = _uiState.value.currentItem ?: run {
            _uiState.update { it.copy(decoderMode = mode) }
            return
        }
        prefsStore.saveDecoderMode(currentItem.path, mode)
        val resumePos = (if (usingVlcFallback) vlcFallbackEngine?.currentPositionMs else exoPlayer?.currentPosition)
            ?.coerceAtLeast(0L)
            ?.takeIf { it > 0L } ?: _uiState.value.positionMs
        val autoPlay = isActivePlaying()
        _uiState.update { it.copy(decoderMode = mode, errorMessage = null, decoderReason = "Switched to ${mode.label}") }
        vlcTriedForPath = null
        currentAutoStage = VideoAutoStage.HW_THEN_FFMPEG
        hasRenderedFirstFrame = false
        playingWithoutFrameStartedAtMs = 0L
        activeExoError = false
        if (mode == VideoDecoderMode.VLC) {
            switchToVlcFallback(currentItem, resumePos, autoPlay, reason = "Selected manually")
            return
        }
        usingVlcFallback = false
        vlcFallbackEngine?.stop()
        val file = File(currentItem.path)
        if (!file.exists() || !file.canRead()) {
            _uiState.update { it.copy(isPlaying = false, errorMessage = "Video file not found on disk") }
            return
        }
        val player = rebuildExoPlayer(mode, autoStage = VideoAutoStage.HW_THEN_FFMPEG)
        val spec = PlaybackSpeedPolicy.restoreSpec(_uiState.value.userSpeed)
        player.playbackParameters = PlaybackParameters(spec.speed, spec.pitch)
        if (autoPlay) requestAudioFocus()
        player.setMediaItem(buildVideoMediaItem(file, currentItem.id), resumePos)
        player.playWhenReady = autoPlay
        player.prepare()
        _uiState.update {
            it.copy(
                usingVlcFallback = false,
                positionMs = resumePos,
                isPlaying = autoPlay,
                videoDecoderName = null,
                audioDecoderName = null,
                errorMessage = null
            )
        }
        showToast("Decoder: ${mode.label}")
    }

    fun tryAnotherDecoder() {
        val next = VideoDecoderPolicy.alternateMode(usingVlcFallback, _uiState.value.decoderMode)
        setDecoderMode(next)
    }

    fun setAspectMode(mode: VideoAspectMode) {
        prefsStore.clearSavedAspectMode()
        _uiState.update { it.copy(aspectMode = VideoAspectMode.FIT) }
        if (usingVlcFallback) {
            vlcFallbackEngine?.applyZoom(lastZoom)
        }
    }

    fun setAudioDelayMs(delayMs: Long) {
        val clamped = VideoDecoderPolicy.clampAudioDelayMs(delayMs)
        prefsStore.saveAudioDelayMs(clamped)
        _uiState.update { it.copy(audioDelayMs = clamped) }
        if (usingVlcFallback) {
            vlcFallbackEngine?.setAudioDelayMs(clamped)
        }
    }

    fun updateSubtitleSettings(settings: VideoSubtitleSettings) {
        val prevEncoding = _uiState.value.subtitleSettings.encoding
        val clean = VideoSubtitleSettingsPolicy.sanitize(settings)
        prefsStore.saveSubtitleSettings(clean)
        _uiState.update { it.copy(subtitleSettings = clean) }
        if (usingVlcFallback) {
            vlcFallbackEngine?.applySubtitleSettings(clean, controlsVisibleForSubtitles, inPipForSubtitles)
        }
        val selectedSidecar = _uiState.value.selectedSidecarPath
        if (prevEncoding != clean.encoding && selectedSidecar != null) {
            val opt = _uiState.value.subtitleTracks.firstOrNull { it.sidecarPath == selectedSidecar }
            if (opt != null) selectSubtitleOption(opt)
        }
    }

    fun importExternalSubtitle(uri: Uri) {
        scope.launch {
            val imported = SubtitleEncodingHelper.importFromUri(context, uri, _uiState.value.subtitleSettings.encoding)
            if (imported == null) {
                showToast("Could not load subtitle file")
                return@launch
            }
            val updated = _uiState.value.sidecars.filterNot { it.path == imported.path } + imported
            _uiState.update { it.copy(sidecars = updated) }
            if (usingVlcFallback) vlcFallbackEngine?.updateSidecars(updated) else rebuildTrackLists(latestTracks)
            val option = VideoTrackOption(
                id = "sidecar_picked_${imported.fileName}",
                groupIndex = -1,
                trackIndex = updated.lastIndex,
                label = imported.displayLabel,
                isSelected = true,
                isSidecar = true,
                sidecarPath = imported.path,
                displayTitle = imported.displayLabel,
                badgeLabel = TrackSelectionPolicy.BADGE_EXTERNAL
            )
            selectSubtitleOption(option)
        }
    }

    fun selectAudioTrack(option: VideoTrackOption) {
        _uiState.value.currentItem?.let { prefsStore.saveRememberedAudioTrackKey(it.path, option.displayTitle) }
        if (TrackSelectionPolicy.shouldSwitchToCompatibilityEngine(option, usingVlcFallback)) {
            switchToCompatibilityEngine(option)
            return
        }
        if (usingVlcFallback) {
            vlcFallbackEngine?.selectAudioTrack(option)
            showToast("Audio: ${option.label}")
            return
        }
        val group = latestTracks.groups.getOrNull(option.groupIndex) ?: return
        val params = trackSelector.buildUponParameters()
            .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
            .addOverride(TrackSelectionOverride(group.mediaTrackGroup, listOf(option.trackIndex)))
            .build()
        trackSelector.setParameters(params)
        showToast("Audio: ${option.label}")
    }

    fun selectSubtitleOption(option: VideoTrackOption) {
        val currentItem = _uiState.value.currentItem
        if (currentItem != null) {
            val key = when {
                option.isOffOption -> "off"
                option.isSidecar && option.sidecarPath != null -> "sidecar:${option.sidecarPath}"
                else -> option.displayTitle
            }
            prefsStore.saveRememberedSubtitleTrackKey(currentItem.path, key)
        }
        val ext = option.sidecarPath?.substringAfterLast('.', missingDelimiterValue = "")
        val needsVlcForSubtitle = VideoSubtitleSettingsPolicy.shouldRouteSubtitleToVlc(option.mimeType, ext) ||
            (!option.isSupported && !option.isSidecar)
        if (!option.isOffOption && !usingVlcFallback && currentItem != null && needsVlcForSubtitle) {
            val resumePos = (exoPlayer?.currentPosition?.coerceAtLeast(0L) ?: 0L)
                .takeIf { it > 0L } ?: _uiState.value.positionMs
            val autoPlay = exoPlayer?.playWhenReady == true || _uiState.value.isPlaying
            val reasonLabel = ext?.takeIf { it.isNotBlank() }?.uppercase() ?: option.mimeType ?: "unsupported"
            switchToVlcFallback(currentItem, resumePos, autoPlay, reason = "Subtitle not supported by Media3 ($reasonLabel)")
            return
        }
        if (TrackSelectionPolicy.shouldSwitchToCompatibilityEngine(option, usingVlcFallback)) {
            switchToCompatibilityEngine(option)
            return
        }
        if (usingVlcFallback) {
            vlcFallbackEngine?.selectSubtitleOption(option)
            _uiState.update {
                it.copy(
                    subtitlesDisabled = option.isOffOption,
                    activeCues = emptyList(),
                    selectedSidecarPath = if (option.isSidecar) option.sidecarPath else null
                )
            }
            showToast(if (option.isOffOption) "Subtitles off" else "Subtitle: ${option.label}")
            return
        }
        if (option.isOffOption) {
            trackSelector.setParameters(
                trackSelector.buildUponParameters()
                    .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                    .build()
            )
            _uiState.update { it.copy(subtitlesDisabled = true, selectedSidecarPath = null, activeCues = emptyList()) }
            rebuildTrackLists(latestTracks)
            showToast("Subtitles off")
            return
        }
        if (option.isSidecar && option.sidecarPath != null) {
            val current = _uiState.value.currentItem ?: return
            val player = ensurePlayer()
            val pos = player.currentPosition.coerceAtLeast(0L)
            val wasPlaying = player.isPlaying
            val candidate = _uiState.value.sidecars.firstOrNull { it.path == option.sidecarPath } ?: return
            scope.launch {
                val preparedFile = SubtitleEncodingHelper.prepareSubtitleFile(
                    context,
                    candidate.path,
                    _uiState.value.subtitleSettings.encoding
                )
                val subConfig = VideoTrackHelper.buildSubtitleConfig(candidate.copy(path = preparedFile.absolutePath))
                val item = buildVideoMediaItem(File(current.path), current.id, listOf(subConfig))
                trackSelector.setParameters(
                    trackSelector.buildUponParameters()
                        .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                        .build()
                )
                _uiState.update { it.copy(subtitlesDisabled = false, selectedSidecarPath = candidate.path) }
                player.setMediaItem(item, pos)
                player.playWhenReady = wasPlaying
                player.prepare()
                showToast("Subtitle: ${candidate.displayLabel}")
            }
            return
        }
        val group = latestTracks.groups.getOrNull(option.groupIndex) ?: return
        trackSelector.setParameters(
            trackSelector.buildUponParameters()
                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .addOverride(TrackSelectionOverride(group.mediaTrackGroup, listOf(option.trackIndex)))
                .build()
        )
        _uiState.update { it.copy(subtitlesDisabled = false, selectedSidecarPath = null) }
        rebuildTrackLists(latestTracks)
        showToast("Subtitle: ${option.label}")
    }

    fun consumeToast(id: Long) {
        _uiState.update { if (it.toastId == id) it.copy(toastMessage = null) else it }
    }

    fun consumeResumeToast(id: Long) {
        _uiState.update { if (it.resumeToastId == id) it.copy(resumeToastMessage = null) else it }
    }

    fun showToast(message: String) {
        _uiState.update { it.copy(toastMessage = message, toastId = it.toastId + 1L) }
    }

    fun onAppBackgrounded() {
        wasBackgrounded = true
        saveCurrentPositionNow()
        if (usingVlcFallback) vlcFallbackEngine?.pause() else exoPlayer?.pause()
    }

    /** Idempotent exit guard: saves position and pauses playback while keeping player alive for quick re-open. */
    fun pauseForScreenExit() {
        saveCurrentPositionNow()
        if (usingVlcFallback) vlcFallbackEngine?.pause() else exoPlayer?.pause()
    }

    fun saveAndRelease() {
        saveCurrentPositionNow()
        stopProgressTicker()
        loadJob?.cancel()
        boostReleaseJob?.cancel()
        abandonAudioFocus()
        vlcFallbackEngine?.release()
        vlcFallbackEngine = null
        usingVlcFallback = false
        exoPlayer?.removeListener(playerListener)
        exoPlayer?.release()
        exoPlayer = null
    }

    fun saveCurrentPositionNow() {
        val item = _uiState.value.currentItem ?: return
        val existingSaved = resumeStore.loadPosition(item.path)
        val pos: Long
        val dur: Long
        val isIdle: Boolean
        if (usingVlcFallback) {
            val vlc = vlcFallbackEngine ?: return
            pos = vlc.currentPositionMs.takeIf { it > 0L } ?: _uiState.value.positionMs
            dur = vlc.durationMs.takeIf { it > 0L } ?: _uiState.value.durationMs
            isIdle = vlc.isIdleState
        } else {
            val player = exoPlayer ?: return
            pos = player.currentPosition.coerceAtLeast(0L).takeIf { it > 0L } ?: _uiState.value.positionMs
            dur = player.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: _uiState.value.durationMs
            isIdle = player.playbackState == Player.STATE_IDLE
        }
        if (!VideoRestorePolicy.shouldSavePositionNow(
                isPlayerIdle = isIdle,
                hasPendingResumeCheck = pendingResumeCheckPath != null,
                positionMs = pos,
                existingSavedMs = existingSaved,
                durationMs = dur
            )
        ) return
        resumeStore.saveLastActivePath(item.path)
        resumeStore.savePosition(item.path, pos, dur)
        lastSavedAtMs = System.currentTimeMillis()
        _uiState.update { it.copy(savedPositions = resumeStore.loadAllPositions()) }
    }

    private fun loadItem(item: VideoQueueItem, checkResume: Boolean, autoPlay: Boolean = true) {
        val file = File(item.path)
        if (!file.exists() || !file.canRead()) { _uiState.update { it.copy(isPlaying = false, errorMessage = "Video file not found on disk") }; return }
        resumeStore.saveLastActivePath(item.path)
        val savedDecoderMode = prefsStore.loadDecoderMode(item.path)
        usingVlcFallback = false
        activeExoError = false
        vlcTriedForPath = null
        currentAutoStage = VideoAutoStage.HW_THEN_FFMPEG
        hasRenderedFirstFrame = false
        playingWithoutFrameStartedAtMs = 0L
        appliedRememberedAudioForPath = null
        appliedRememberedSubForPath = null
        lastVideoCodec = null
        lastVideoProfile = null
        lastAudioCodec = null
        vlcFallbackEngine?.stop()
        val savedMs = if (checkResume) resumeStore.loadPosition(item.path) else 0L
        pendingResumeCheckPath = if (checkResume) item.path else null
        pendingResumeSavedMs = savedMs
        pendingResumeApplySeek = autoPlay
        val spec = PlaybackSpeedPolicy.restoreSpec(_uiState.value.userSpeed)
        _uiState.update {
            it.copy(
                positionMs = if (!autoPlay) savedMs else 0L,
                durationMs = item.durationMs,
                bufferedMs = 0L,
                isPlaying = autoPlay,
                decoderMode = savedDecoderMode,
                videoDecoderName = null,
                audioDecoderName = null,
                decoderReason = null,
                activeCues = emptyList(),
                selectedSidecarPath = null,
                subtitlesDisabled = true,
                activeSpeed = spec.speed,
                isSpeedBoosted = false,
                isScrubbing = false,
                usingVlcFallback = false,
                errorMessage = null
            )
        }
        scope.launch {
            val sidecars = VideoQueueRepository.findSidecars(item.path)
            _uiState.update { it.copy(sidecars = sidecars) }
            if (usingVlcFallback) {
                vlcFallbackEngine?.updateSidecars(sidecars)
            } else {
                rebuildTrackLists(latestTracks)
                val rememberedSub = prefsStore.loadRememberedSubtitleTrackKey(item.path)
                if (rememberedSub == null && _uiState.value.selectedSidecarPath == null) {
                    sidecars.firstOrNull { it.isExactMatch }?.let { exact ->
                        val exactOpt = _uiState.value.subtitleTracks.firstOrNull { it.sidecarPath == exact.path }
                        if (exactOpt != null && !VideoSubtitleSettingsPolicy.shouldRouteSubtitleToVlc(null, exact.extension)) {
                            selectSubtitleOption(exactOpt)
                        }
                    }
                }
            }
        }
        if (savedDecoderMode == VideoDecoderMode.VLC) {
            switchToVlcFallback(item, savedMs, autoPlay, reason = "Remembered VLC mode")
            return
        }
        val player = ensurePlayer()
        val mediaItem = buildVideoMediaItem(file, item.id)
        trackSelector.setParameters(
            trackSelector.buildUponParameters().clearOverridesOfType(C.TRACK_TYPE_TEXT)
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false).build()
        )
        player.playbackParameters = PlaybackParameters(spec.speed, spec.pitch)
        if (autoPlay) requestAudioFocus()
        if (!autoPlay && savedMs > 0L) player.setMediaItem(mediaItem, savedMs) else player.setMediaItem(mediaItem)
        player.playWhenReady = autoPlay
        player.prepare()
    }

    private fun applyRememberedTracksIfNeeded(videoPath: String, usingVlc: Boolean) {
        if (appliedRememberedAudioForPath != videoPath) {
            val savedAudio = prefsStore.loadRememberedAudioTrackKey(videoPath)
            val audioOpts = _uiState.value.audioTracks
            if (savedAudio != null && audioOpts.isNotEmpty()) {
                appliedRememberedAudioForPath = videoPath
                audioOpts.firstOrNull { it.displayTitle.equals(savedAudio, ignoreCase = true) && !it.isSelected }?.let { match ->
                    if (usingVlc) {
                        vlcFallbackEngine?.selectAudioTrack(match)
                    } else if (match.isSupported) {
                        selectAudioTrack(match)
                    }
                    Unit
                }
            }
        }
        if (appliedRememberedSubForPath != videoPath) {
            val savedSub = prefsStore.loadRememberedSubtitleTrackKey(videoPath)
            val subOpts = _uiState.value.subtitleTracks
            if (savedSub != null && subOpts.size > 1) {
                appliedRememberedSubForPath = videoPath
                val match = when {
                    savedSub == "off" -> subOpts.firstOrNull { it.isOffOption }
                    savedSub.startsWith("sidecar:") -> subOpts.firstOrNull { it.sidecarPath == savedSub.removePrefix("sidecar:") }
                    else -> subOpts.firstOrNull { !it.isOffOption && it.displayTitle.equals(savedSub, ignoreCase = true) }
                }
                if (match != null && !match.isSelected) {
                    if (usingVlc) {
                        vlcFallbackEngine?.selectSubtitleOption(match)
                    } else {
                        selectSubtitleOption(match)
                    }
                }
            }
        }
    }

    private fun applyPendingResumeIfReady(player: ExoPlayer, durationMs: Long) {
        val targetPath = pendingResumeCheckPath ?: return
        val savedMs = pendingResumeSavedMs
        val shouldApplySeekAndToast = pendingResumeApplySeek
        pendingResumeCheckPath = null
        pendingResumeSavedMs = 0L
        pendingResumeApplySeek = true
        if (_uiState.value.currentItem?.path != targetPath) return
        val action = VideoResumePolicy.decideResume(savedMs, durationMs)
        when (action) {
            VideoResumeAction.RESUME -> {
                if (shouldApplySeekAndToast) {
                    player.seekTo(savedMs)
                }
                _uiState.update {
                    it.copy(
                        positionMs = if (shouldApplySeekAndToast) savedMs else player.currentPosition.coerceAtLeast(savedMs),
                        resumeToastMessage = if (VideoRestorePolicy.shouldShowResumeToastOnReady(shouldApplySeekAndToast, action)) {
                            VideoResumePolicy.resumeToastMessage(savedMs)
                        } else {
                            it.resumeToastMessage
                        },
                        resumeToastId = if (VideoRestorePolicy.shouldShowResumeToastOnReady(shouldApplySeekAndToast, action)) {
                            it.resumeToastId + 1L
                        } else {
                            it.resumeToastId
                        }
                    )
                }
            }
            VideoResumeAction.END_NEAR -> {
                resumeStore.clearPosition(targetPath)
                _uiState.update { it.copy(savedPositions = resumeStore.loadAllPositions()) }
            }
            VideoResumeAction.START_OVER -> Unit
        }
    }

    private fun handleTrackEnded() {
        val state = _uiState.value
        state.currentItem?.let {
            resumeStore.clearPosition(it.path)
            _uiState.update { st -> st.copy(savedPositions = resumeStore.loadAllPositions()) }
        }
        when (state.loopMode) {
            VideoLoopMode.ONE -> {
                if (usingVlcFallback) {
                    vlcFallbackEngine?.seekTo(0L)
                    vlcFallbackEngine?.play()
                } else {
                    exoPlayer?.seekTo(0L)
                    exoPlayer?.play()
                }
            }
            VideoLoopMode.ALL -> nextVideo()
            VideoLoopMode.OFF -> if (state.currentIndex < state.queue.lastIndex) nextVideo() else _uiState.update { it.copy(isPlaying = false) }
        }
    }

    private fun rebuildTrackLists(tracks: Tracks) {
        val state = _uiState.value
        val (audio, subs) = VideoTrackHelper.buildTrackOptions(tracks, state.sidecars, state.selectedSidecarPath, state.subtitlesDisabled)
        _uiState.update { it.copy(audioTracks = audio, subtitleTracks = subs) }
    }

    private fun startProgressTicker() {
        if (progressJob?.isActive == true) return
        progressJob = scope.launch {
            while (isActive) {
                if (usingVlcFallback) {
                    val vlc = vlcFallbackEngine
                    if (vlc != null) {
                        val pos = vlc.currentPositionMs
                        val dur = vlc.durationMs.takeIf { it > 0L } ?: _uiState.value.durationMs
                        val cur = _uiState.value
                        val prevSnap = VideoTickerPolicy.Snapshot(cur.positionMs, cur.durationMs, cur.bufferedMs)
                        val nextSnap = VideoTickerPolicy.Snapshot(pos, dur, cur.bufferedMs)
                        if (VideoTickerPolicy.shouldEmit(prevSnap, nextSnap, isScrubbing = cur.isScrubbing)) {
                            _uiState.update { it.copy(positionMs = pos, durationMs = dur) }
                        }
                        val now = System.currentTimeMillis()
                        if (VideoResumePolicy.shouldSavePeriodic(lastSavedAtMs, now, vlc.isPlaying)) saveCurrentPositionNow()
                    }
                } else {
                    val player = exoPlayer
                    if (player != null) {
                        val pos = player.currentPosition.coerceAtLeast(0L)
                        val dur = player.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: _uiState.value.durationMs
                        val buf = player.bufferedPosition.coerceAtLeast(0L)
                        val cur = _uiState.value
                        val prevSnap = VideoTickerPolicy.Snapshot(cur.positionMs, cur.durationMs, cur.bufferedMs)
                        val nextSnap = VideoTickerPolicy.Snapshot(pos, dur, buf)
                        if (VideoTickerPolicy.shouldEmit(prevSnap, nextSnap, isScrubbing = cur.isScrubbing)) {
                            _uiState.update { it.copy(positionMs = pos, durationMs = dur, bufferedMs = buf) }
                        }
                        val now = System.currentTimeMillis()
                        if (VideoResumePolicy.shouldSavePeriodic(lastSavedAtMs, now, player.isPlaying)) saveCurrentPositionNow()
                        // Watchdog for black video with audio / stuck decoder producing no frames.
                        val hasVideoTrack = latestTracks.groups.any { it.type == C.TRACK_TYPE_VIDEO && it.length > 0 }
                        if (player.isPlaying && !hasRenderedFirstFrame && hasVideoTrack) {
                            val nowElapsed = SystemClock.elapsedRealtime()
                            if (playingWithoutFrameStartedAtMs == 0L) {
                                playingWithoutFrameStartedAtMs = nowElapsed
                            } else if (_uiState.value.decoderMode == VideoDecoderMode.AUTO &&
                                !activeExoError &&
                                VideoDecoderPolicy.shouldTriggerNoFrameFallback(
                                    hasVideoTrack = true,
                                    isPlaying = true,
                                    hasRenderedFirstFrame = false,
                                    elapsedPlayingMs = nowElapsed - playingWithoutFrameStartedAtMs
                                )
                            ) {
                                val curItem = _uiState.value.currentItem
                                if (curItem != null) {
                                    val resumePos = pos.takeIf { it > 0L } ?: _uiState.value.positionMs
                                    Log.w(TAG, "No video frames rendered after ${VideoDecoderPolicy.NO_FRAME_WATCHDOG_MS}ms on stage $currentAutoStage for ${curItem.fileName}; advancing decoder")
                                    if (advanceAutoDecoderStage("No video frames rendered", resumePos, autoPlay = true)) {
                                        delay(250L)
                                        continue
                                    }
                                }
                            }
                        } else {
                            playingWithoutFrameStartedAtMs = 0L
                        }
                    }
                }
                delay(250L)
            }
        }
    }

    private fun stopProgressTicker() { progressJob?.cancel(); progressJob = null }

    private fun requestAudioFocus() {
        val am = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val req = focusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(
                    PlatformAudioAttributes.Builder().setUsage(PlatformAudioAttributes.USAGE_MEDIA)
                        .setContentType(PlatformAudioAttributes.CONTENT_TYPE_MOVIE).build()
                ).setOnAudioFocusChangeListener(audioFocusListener).build().also { focusRequest = it }
            am.requestAudioFocus(req)
        } else {
            @Suppress("DEPRECATION") am.requestAudioFocus(audioFocusListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
        }
    }

    private fun abandonAudioFocus() {
        val am = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) focusRequest?.let { am.abandonAudioFocusRequest(it) }
        else @Suppress("DEPRECATION") am.abandonAudioFocus(audioFocusListener)
    }
}
