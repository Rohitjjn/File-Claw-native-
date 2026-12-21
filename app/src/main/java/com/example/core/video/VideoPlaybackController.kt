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
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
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

/** Immutable snapshot rendered by `EditorialVideoPlayerScreen` and its overlays/sheets. */
data class VideoPlayerUiState(
    val queue: List<VideoQueueItem> = emptyList(),
    val folderName: String = "",
    val currentIndex: Int = 0,
    val isLoading: Boolean = false,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val bufferedMs: Long = 0L,
    val userSpeed: Float = PlaybackSpeedPolicy.DEFAULT_SPEED,
    val activeSpeed: Float = PlaybackSpeedPolicy.DEFAULT_SPEED,
    val isSpeedBoosted: Boolean = false,
    val loopMode: VideoLoopMode = VideoLoopMode.OFF,
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
    val audioTracks: List<VideoTrackOption> = emptyList(),
    val subtitleTracks: List<VideoTrackOption> = emptyList(),
    val sidecars: List<SubtitleSidecarCandidate> = emptyList(),
    val selectedSidecarPath: String? = null,
    val subtitlesDisabled: Boolean = true,
    val toastMessage: String? = null,
    val toastId: Long = 0L,
    val resumeToastMessage: String? = null,
    val resumeToastId: Long = 0L,
    val errorMessage: String? = null,
    val isLandscapeLocked: Boolean = false
) {
    val currentItem: VideoQueueItem?
        get() = queue.getOrNull(currentIndex)

    val aspectRatio: Float
        get() = if (videoWidth > 0 && videoHeight > 0) {
            videoWidth.toFloat() / videoHeight.toFloat()
        } else {
            16f / 9f
        }
}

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
    private var wasPlayingBeforeFocusLoss: Boolean = false
    private var latestTracks: Tracks = Tracks.EMPTY
    private var focusRequest: AudioFocusRequest? = null

    private val _uiState = MutableStateFlow(VideoPlayerUiState())
    val uiState: StateFlow<VideoPlayerUiState> = _uiState.asStateFlow()

    private val audioFocusListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        when (focusChange) {
            AudioManager.AUDIOFOCUS_LOSS,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                val player = exoPlayer
                wasPlayingBeforeFocusLoss = player?.isPlaying == true
                if (wasPlayingBeforeFocusLoss) {
                    player?.pause()
                }
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                exoPlayer?.volume = 0.25f
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                exoPlayer?.volume = 1.0f
                if (wasPlayingBeforeFocusLoss) {
                    wasPlayingBeforeFocusLoss = false
                    exoPlayer?.play()
                }
            }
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
                _uiState.update {
                    it.copy(videoWidth = videoSize.width, videoHeight = videoSize.height)
                }
            }
        }

        override fun onTracksChanged(tracks: Tracks) {
            latestTracks = tracks
            rebuildTrackLists(tracks)
        }

        override fun onPlayerError(error: PlaybackException) {
            Log.w(TAG, "Video playback error: ${error.errorCodeName}", error)
            _uiState.update {
                it.copy(
                    isBuffering = false,
                    errorMessage = error.errorCodeName.takeIf { n -> n.isNotBlank() }
                        ?.let { name -> "Unable to play video ($name)" }
                        ?: "Unable to play this video file"
                )
            }
        }
    }

    fun getPlayer(): ExoPlayer = ensurePlayer()

    private fun ensurePlayer(): ExoPlayer {
        exoPlayer?.let { return it }
        val attrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()
        return ExoPlayer.Builder(context)
            .setTrackSelector(trackSelector)
            .setAudioAttributes(attrs, /* handleAudioFocus = */ true)
            .setSeekBackIncrementMs(10_000L)
            .setSeekForwardIncrementMs(10_000L)
            .build()
            .also {
                it.addListener(playerListener)
                exoPlayer = it
            }
    }

    fun openVideo(path: String) {
        if (path.isBlank()) return
        val existing = _uiState.value.currentItem
        if (existing != null && existing.path == path && exoPlayer != null) {
            return
        }
        loadJob?.cancel()
        _uiState.update { it.copy(isLoading = true, errorMessage = null) }
        loadJob = scope.launch {
            val queueData = VideoQueueRepository.loadSiblingQueue(path)
            _uiState.update {
                it.copy(
                    queue = queueData.items,
                    folderName = queueData.folderName,
                    currentIndex = queueData.initialIndex,
                    isLoading = false
                )
            }
            val initial = queueData.items.getOrNull(queueData.initialIndex) ?: return@launch
            loadItem(initial, checkResume = true)
        }
    }

    fun switchToIndex(index: Int) {
        val items = _uiState.value.queue
        if (index !in items.indices) return
        saveCurrentPositionNow()
        _uiState.update { it.copy(currentIndex = index, errorMessage = null) }
        loadItem(items[index], checkResume = true)
    }

    fun nextVideo() {
        val state = _uiState.value
        if (state.queue.isEmpty()) return
        val next = (state.currentIndex + 1) % state.queue.size
        switchToIndex(next)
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

    fun togglePlayPause() {
        val player = ensurePlayer()
        if (player.isPlaying) {
            player.pause()
        } else {
            if (player.playbackState == Player.STATE_ENDED) {
                player.seekTo(0L)
            }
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

    fun seekBy(deltaMs: Long) {
        val player = exoPlayer ?: return
        seekTo(player.currentPosition + deltaMs)
    }

    fun setPlaybackSpeed(speed: Float) {
        val spec = PlaybackSpeedPolicy.restoreSpec(speed)
        _uiState.update {
            it.copy(
                userSpeed = spec.speed,
                activeSpeed = spec.speed,
                isSpeedBoosted = false
            )
        }
        exoPlayer?.playbackParameters = PlaybackParameters(spec.speed, spec.pitch)
        showToast("Speed ${PlaybackSpeedPolicy.formatChipLabel(spec.speed)}")
    }

    fun startSpeedBoost() {
        boostReleaseJob?.cancel()
        val spec = PlaybackSpeedPolicy.boostSpec()
        _uiState.update {
            it.copy(
                activeSpeed = spec.speed,
                isSpeedBoosted = true
            )
        }
        exoPlayer?.playbackParameters = PlaybackParameters(spec.speed, spec.pitch)
    }

    fun stopSpeedBoost() {
        boostReleaseJob?.cancel()
        boostReleaseJob = scope.launch {
            delay(PlaybackSpeedPolicy.BOOST_RELEASE_DEBOUNCE_MS)
            val restore = PlaybackSpeedPolicy.restoreSpec(_uiState.value.userSpeed)
            _uiState.update {
                it.copy(
                    activeSpeed = restore.speed,
                    isSpeedBoosted = false
                )
            }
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
            val subConfig = buildSubtitleConfig(candidate)
            val item = MediaItem.Builder()
                .setUri(Uri.fromFile(File(current.path)))
                .setMediaId(current.id)
                .setSubtitleConfigurations(listOf(subConfig))
                .build()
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
            rebuildTrackLists(latestTracks)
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
        val pos = player.currentPosition.coerceAtLeast(0L)
        val dur = player.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: _uiState.value.durationMs
        resumeStore.savePosition(item.path, pos, dur)
        lastSavedAtMs = System.currentTimeMillis()
    }

    private fun loadItem(item: VideoQueueItem, checkResume: Boolean) {
        val file = File(item.path)
        if (!file.exists()) {
            _uiState.update { it.copy(errorMessage = "Video file not found on disk") }
            return
        }
        pendingResumeCheckPath = if (checkResume) item.path else null
        pendingResumeSavedMs = if (checkResume) resumeStore.loadPosition(item.path) else 0L

        val player = ensurePlayer()
        val spec = PlaybackSpeedPolicy.restoreSpec(_uiState.value.userSpeed)
        _uiState.update {
            it.copy(
                positionMs = 0L,
                durationMs = item.durationMs,
                bufferedMs = 0L,
                selectedSidecarPath = null,
                subtitlesDisabled = true,
                activeSpeed = spec.speed,
                isSpeedBoosted = false
            )
        }

        scope.launch {
            val sidecars = VideoQueueRepository.findSidecars(item.path)
            _uiState.update { it.copy(sidecars = sidecars) }
            rebuildTrackLists(latestTracks)
        }

        val mediaItem = MediaItem.Builder()
            .setUri(Uri.fromFile(file))
            .setMediaId(item.id)
            .build()
        trackSelector.setParameters(
            trackSelector.buildUponParameters()
                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .build()
        )
        player.playbackParameters = PlaybackParameters(spec.speed, spec.pitch)
        requestAudioFocus()
        player.setMediaItem(mediaItem)
        player.playWhenReady = true
        player.prepare()
    }

    private fun applyPendingResumeIfReady(player: ExoPlayer, durationMs: Long) {
        val targetPath = pendingResumeCheckPath ?: return
        val savedMs = pendingResumeSavedMs
        pendingResumeCheckPath = null
        pendingResumeSavedMs = 0L
        if (_uiState.value.currentItem?.path != targetPath) return

        when (VideoResumePolicy.decideResume(savedMs, durationMs)) {
            VideoResumeAction.RESUME -> {
                player.seekTo(savedMs)
                _uiState.update {
                    it.copy(
                        positionMs = savedMs,
                        resumeToastMessage = VideoResumePolicy.resumeToastMessage(savedMs),
                        resumeToastId = it.resumeToastId + 1L
                    )
                }
            }
            VideoResumeAction.END_NEAR -> resumeStore.clearPosition(targetPath)
            VideoResumeAction.START_OVER -> Unit
        }
    }

    private fun handleTrackEnded() {
        val state = _uiState.value
        val current = state.currentItem
        if (current != null) {
            resumeStore.clearPosition(current.path)
        }
        when (state.loopMode) {
            VideoLoopMode.ONE -> {
                exoPlayer?.seekTo(0L)
                exoPlayer?.play()
            }
            VideoLoopMode.ALL -> nextVideo()
            VideoLoopMode.OFF -> {
                if (state.currentIndex < state.queue.lastIndex) {
                    nextVideo()
                } else {
                    _uiState.update { it.copy(isPlaying = false) }
                }
            }
        }
    }

    private fun rebuildTrackLists(tracks: Tracks) {
        val audioRaw = mutableListOf<RawTrackInfo>()
        val textRaw = mutableListOf<RawTrackInfo>()
        tracks.groups.forEachIndexed { gIdx, group ->
            for (tIdx in 0 until group.length) {
                val format = group.getTrackFormat(tIdx)
                val info = RawTrackInfo(
                    groupIndex = gIdx,
                    trackIndex = tIdx,
                    language = format.language,
                    label = format.label,
                    channelCount = format.channelCount.coerceAtLeast(0),
                    isDefault = (format.selectionFlags and C.SELECTION_FLAG_DEFAULT) != 0,
                    isSelected = group.isTrackSelected(tIdx),
                    isSupported = group.isTrackSupported(tIdx)
                )
                when (group.type) {
                    C.TRACK_TYPE_AUDIO -> audioRaw.add(info)
                    C.TRACK_TYPE_TEXT -> textRaw.add(info)
                }
            }
        }
        val state = _uiState.value
        _uiState.update {
            it.copy(
                audioTracks = TrackSelectionPolicy.buildAudioOptions(audioRaw),
                subtitleTracks = TrackSelectionPolicy.buildSubtitleOptions(
                    embeddedTracks = textRaw,
                    sidecars = state.sidecars,
                    selectedSidecarPath = state.selectedSidecarPath,
                    subtitlesDisabled = state.subtitlesDisabled
                )
            )
        }
    }

    private fun buildSubtitleConfig(candidate: SubtitleSidecarCandidate): MediaItem.SubtitleConfiguration {
        val mime = when (candidate.extension) {
            "vtt" -> MimeTypes.TEXT_VTT
            "ass", "ssa" -> MimeTypes.TEXT_SSA
            else -> MimeTypes.APPLICATION_SUBRIP
        }
        return MediaItem.SubtitleConfiguration.Builder(Uri.fromFile(File(candidate.path)))
            .setMimeType(mime)
            .setLanguage(candidate.languageCode)
            .setLabel(candidate.displayLabel)
            .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
            .build()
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
                    _uiState.update {
                        it.copy(positionMs = pos, durationMs = dur, bufferedMs = buf)
                    }
                    val now = System.currentTimeMillis()
                    if (VideoResumePolicy.shouldSavePeriodic(lastSavedAtMs, now, player.isPlaying)) {
                        saveCurrentPositionNow()
                    }
                }
                delay(250L)
            }
        }
    }

    private fun stopProgressTicker() {
        progressJob?.cancel()
        progressJob = null
    }

    private fun requestAudioFocus() {
        val am = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val req = focusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(
                    PlatformAudioAttributes.Builder()
                        .setUsage(PlatformAudioAttributes.USAGE_MEDIA)
                        .setContentType(PlatformAudioAttributes.CONTENT_TYPE_MOVIE)
                        .build()
                )
                .setOnAudioFocusChangeListener(audioFocusListener)
                .build()
                .also { focusRequest = it }
            am.requestAudioFocus(req)
        } else {
            @Suppress("DEPRECATION")
            am.requestAudioFocus(audioFocusListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
        }
    }

    private fun abandonAudioFocus() {
        val am = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { am.abandonAudioFocusRequest(it) }
        } else {
            @Suppress("DEPRECATION")
            am.abandonAudioFocus(audioFocusListener)
        }
    }
}
