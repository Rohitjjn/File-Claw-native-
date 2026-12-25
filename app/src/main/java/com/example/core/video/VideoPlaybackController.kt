package com.example.core.video

import android.content.Context
import android.media.AudioAttributes as PlatformAudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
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
import java.io.File

/**
 * Owns a dedicated Media3 [ExoPlayer] + [DefaultTrackSelector] strictly for video playback.
 * Completely independent from the audio `PlayerController` ExoPlayer instance.
 */
class VideoPlaybackController(appContext: Context) {

    private companion object {
        const val TAG = "VIDEO_PLAYER"
    }

    private val context = appContext.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val resumeStore = VideoResumeStore(context)
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val trackSelector = DefaultTrackSelector(context)
    private var exoPlayer: ExoPlayer? = null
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
    private var audioMutedForMediaId: String? = null

    private val _uiState = MutableStateFlow(
        VideoPlayerUiState(
            isAutoPipEnabled = VideoPipController.isAutoPipEnabled(context),
            savedPositions = resumeStore.loadAllPositions()
        )
    )
    val uiState: StateFlow<VideoPlayerUiState> = _uiState.asStateFlow()

    private val audioFocusListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        val action = VideoFocusPolicy.mapFocusChange(focusChange)
        val player = exoPlayer
        when (action) {
            FocusAction.PAUSE -> {
                wasPlayingBeforeFocusLoss = player?.isPlaying == true
                if (wasPlayingBeforeFocusLoss) player?.pause()
            }
            FocusAction.DUCK -> player?.volume = VideoFocusPolicy.DUCK_VOLUME
            FocusAction.RESUME -> {
                player?.volume = VideoFocusPolicy.FULL_VOLUME
                if (VideoFocusPolicy.shouldAutoResume(wasPlayingBeforeFocusLoss, action)) {
                    wasPlayingBeforeFocusLoss = false
                    player?.play()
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
            _uiState.update { it.copy(isPlaying = isPlaying) }
            if (isPlaying) {
                startProgressTicker()
            } else {
                saveCurrentPositionNow()
                stopProgressTicker()
            }
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) {
            if (videoSize.width > 0 && videoSize.height > 0) {
                _uiState.update { it.copy(videoWidth = videoSize.width, videoHeight = videoSize.height) }
            }
        }

        override fun onTracksChanged(tracks: Tracks) {
            latestTracks = tracks
            rebuildTrackLists(tracks)
        }

        override fun onPlayerError(error: PlaybackException) {
            Log.w(TAG, "Video playback error: ${error.errorCodeName}", error)
            val player = exoPlayer
            val mediaId = _uiState.value.currentItem?.id
            val hasVideo = latestTracks.groups.any { it.type == C.TRACK_TYPE_VIDEO } || _uiState.value.videoWidth > 0
            val audioDisabled = trackSelector.parameters.disabledTrackTypes.contains(C.TRACK_TYPE_AUDIO)
            if (player != null && mediaId != null && VideoPlaybackErrorPolicy.shouldMuteAndRetry(
                    error.errorCode, hasVideo, audioDisabled, audioMutedForMediaId == mediaId
                )
            ) {
                audioMutedForMediaId = mediaId
                val resumePos = player.currentPosition.coerceAtLeast(0L)
                val wasPlaying = player.playWhenReady
                trackSelector.setParameters(trackSelector.buildUponParameters().setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true).build())
                player.prepare(); player.seekTo(resumePos); player.playWhenReady = wasPlaying
                showToast(VideoPlaybackErrorPolicy.MUTED_FALLBACK_TOAST); return
            }
            _uiState.update {
                it.copy(
                    isBuffering = false,
                    errorMessage = error.errorCodeName.takeIf { n -> n.isNotBlank() }?.let { n -> "Unable to play video ($n)" }
                        ?: "Unable to play this video file"
                )
            }
        }
    }

    fun getPlayer(): ExoPlayer = ensurePlayer()

    private fun buildVideoMediaItem(file: File, mediaId: String, subtitles: List<MediaItem.SubtitleConfiguration> = emptyList()): MediaItem =
        MediaItem.Builder().setUri(Uri.fromFile(file)).setMediaId(mediaId)
            .apply { VideoMimePolicy.resolveForPath(file.path)?.let { setMimeType(it) }; if (subtitles.isNotEmpty()) setSubtitleConfigurations(subtitles) }
            .build()

    private fun ensurePlayer(): ExoPlayer {
        exoPlayer?.let { return it }
        val attrs = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build()
        val p = DefaultLoadControlPolicy.params()
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(p.minBufferMs, p.maxBufferMs, p.bufferForPlaybackMs, p.bufferForPlaybackAfterRebufferMs).build()
        val renderersFactory = DefaultRenderersFactory(context).setEnableDecoderFallback(true)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
        return ExoPlayer.Builder(context).setRenderersFactory(renderersFactory).setTrackSelector(trackSelector)
            .setLoadControl(loadControl).setAudioAttributes(attrs, /* handleAudioFocus = */ false)
            .setSeekBackIncrementMs(10_000L).setSeekForwardIncrementMs(10_000L).build()
            .also { it.addListener(playerListener); exoPlayer = it }
    }

    fun openVideo(path: String) {
        if (path.isBlank()) return
        resumeStore.saveLastActivePath(path)
        val existing = _uiState.value.currentItem
        val player = exoPlayer
        if (existing != null && existing.path == path && player != null) {
            val pos = player.currentPosition.coerceAtLeast(0L)
            if (!player.isPlaying && pos > VideoResumePolicy.MIN_RESUME_MS) {
                _uiState.update { it.copy(positionMs = pos, resumeToastMessage = VideoResumePolicy.resumeToastMessage(pos), resumeToastId = it.resumeToastId + 1L) }
            }
            return
        }
        if (existing != null && existing.path != path) saveCurrentPositionNow()
        loadJob?.cancel()
        _uiState.update { it.copy(isLoading = true, errorMessage = null) }
        loadJob = scope.launch {
            val queueData = VideoQueueRepository.loadDeviceVideoQueue(context, path)
            _uiState.update { it.copy(queue = queueData.items, folderName = queueData.folderName, currentIndex = queueData.initialIndex, isLoading = false, savedPositions = resumeStore.loadAllPositions()) }
            val initial = queueData.items.getOrNull(queueData.initialIndex) ?: return@launch
            loadItem(initial, checkResume = true, autoPlay = true)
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
        val player = exoPlayer
        if (player != null && player.currentPosition > 4_000L) {
            player.seekTo(0L)
            _uiState.update { it.copy(positionMs = 0L) }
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

    /** Restores a paused media item if the player surface lost its mediaItem or process restarted. */
    fun restorePlaybackIfNeeded(isInPip: Boolean, fallbackPath: String? = null) {
        val current = _uiState.value.currentItem
        if (current == null) {
            if (_uiState.value.isLoading || isInPip) return
            val path = fallbackPath?.takeIf { it.isNotBlank() } ?: resumeStore.loadLastActivePath() ?: return
            val file = File(path)
            if (!file.exists() || !file.canRead()) return
            loadJob?.cancel()
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            loadJob = scope.launch {
                val queueData = VideoQueueRepository.loadDeviceVideoQueue(context, path)
                _uiState.update { it.copy(queue = queueData.items, folderName = queueData.folderName, currentIndex = queueData.initialIndex, isLoading = false, savedPositions = resumeStore.loadAllPositions()) }
                val initial = queueData.items.getOrNull(queueData.initialIndex) ?: return@launch
                loadItem(initial, checkResume = true, autoPlay = false)
            }
            return
        }
        val existingPlayer = exoPlayer
        val matches = existingPlayer?.currentMediaItem?.mediaId == current.id
        if (!VideoRestorePolicy.needsRestore(existingPlayer != null, matches, true, isInPip)) return
        val savedPos = resumeStore.loadPosition(current.path).coerceAtLeast(_uiState.value.positionMs)
        val player = ensurePlayer()
        val file = File(current.path)
        if (!file.exists() || !file.canRead()) return
        player.setMediaItem(buildVideoMediaItem(file, current.id), savedPos)
        player.playWhenReady = false
        player.prepare()
        _uiState.update { it.copy(positionMs = savedPos, isPlaying = false) }
    }

    fun togglePlayPause() {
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
        val player = exoPlayer ?: return
        val duration = _uiState.value.durationMs.takeIf { it > 0L } ?: Long.MAX_VALUE
        val clamped = positionMs.coerceIn(0L, duration)
        player.seekTo(clamped)
        _uiState.update { it.copy(positionMs = clamped) }
    }

    fun setScrubbing(scrubbing: Boolean) {
        _uiState.update { it.copy(isScrubbing = scrubbing) }
    }

    /** Exact seek used exclusively when finishing a slider drag or track tap; restores default seek parameters and play/pause state. */
    fun finishScrubbing(positionMs: Long) {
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
        val player = exoPlayer ?: return
        seekTo(player.currentPosition + deltaMs)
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
        exoPlayer?.playbackParameters = PlaybackParameters(spec.speed, spec.pitch)
        showToast("Speed ${PlaybackSpeedPolicy.formatChipLabel(spec.speed)}")
    }

    fun startSpeedBoost() {
        boostReleaseJob?.cancel()
        val spec = PlaybackSpeedPolicy.boostSpec()
        _uiState.update { it.copy(activeSpeed = spec.speed, isSpeedBoosted = true) }
        exoPlayer?.playbackParameters = PlaybackParameters(spec.speed, spec.pitch)
    }

    fun stopSpeedBoost() {
        boostReleaseJob?.cancel()
        boostReleaseJob = scope.launch {
            delay(PlaybackSpeedPolicy.BOOST_RELEASE_DEBOUNCE_MS)
            val restore = PlaybackSpeedPolicy.restoreSpec(_uiState.value.userSpeed)
            _uiState.update { it.copy(activeSpeed = restore.speed, isSpeedBoosted = false) }
            exoPlayer?.playbackParameters = PlaybackParameters(restore.speed, restore.pitch)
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

    fun selectAudioTrack(option: VideoTrackOption) {
        val group = latestTracks.groups.getOrNull(option.groupIndex) ?: return
        val params = trackSelector.buildUponParameters()
            .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
            .addOverride(TrackSelectionOverride(group.mediaTrackGroup, listOf(option.trackIndex)))
            .build()
        trackSelector.setParameters(params)
        showToast("Audio: ${option.label}")
    }

    fun selectSubtitleOption(option: VideoTrackOption) {
        if (option.isOffOption) {
            trackSelector.setParameters(
                trackSelector.buildUponParameters()
                    .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                    .build()
            )
            _uiState.update { it.copy(subtitlesDisabled = true, selectedSidecarPath = null) }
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
            val subConfig = VideoTrackHelper.buildSubtitleConfig(candidate)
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
        saveCurrentPositionNow()
        exoPlayer?.pause()
    }

    /** Idempotent exit guard: saves position and pauses playback while keeping player alive for quick re-open. */
    fun pauseForScreenExit() {
        saveCurrentPositionNow()
        exoPlayer?.pause()
    }

    fun saveAndRelease() {
        saveCurrentPositionNow()
        stopProgressTicker()
        loadJob?.cancel()
        boostReleaseJob?.cancel()
        abandonAudioFocus()
        exoPlayer?.removeListener(playerListener)
        exoPlayer?.release()
        exoPlayer = null
    }

    fun saveCurrentPositionNow() {
        val item = _uiState.value.currentItem ?: return
        val player = exoPlayer ?: return
        val existingSaved = resumeStore.loadPosition(item.path)
        val pos = player.currentPosition.coerceAtLeast(0L).takeIf { it > 0L } ?: _uiState.value.positionMs
        val dur = player.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: _uiState.value.durationMs
        if (!VideoRestorePolicy.shouldSavePositionNow(
                isPlayerIdle = player.playbackState == Player.STATE_IDLE,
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
        if (!file.exists() || !file.canRead()) { _uiState.update { it.copy(errorMessage = "Video file not found on disk") }; return }
        resumeStore.saveLastActivePath(item.path)
        val savedMs = if (checkResume) resumeStore.loadPosition(item.path) else 0L
        pendingResumeCheckPath = if (checkResume) item.path else null
        pendingResumeSavedMs = savedMs
        pendingResumeApplySeek = autoPlay
        val player = ensurePlayer()
        val spec = PlaybackSpeedPolicy.restoreSpec(_uiState.value.userSpeed)
        _uiState.update {
            it.copy(
                positionMs = if (!autoPlay) savedMs else 0L,
                durationMs = item.durationMs,
                bufferedMs = 0L,
                isPlaying = autoPlay,
                selectedSidecarPath = null,
                subtitlesDisabled = true,
                activeSpeed = spec.speed,
                isSpeedBoosted = false,
                isScrubbing = false
            )
        }
        scope.launch {
            val sidecars = VideoQueueRepository.findSidecars(item.path)
            _uiState.update { it.copy(sidecars = sidecars) }
            rebuildTrackLists(latestTracks)
        }
        audioMutedForMediaId = null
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
            VideoLoopMode.ONE -> { exoPlayer?.seekTo(0L); exoPlayer?.play() }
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
