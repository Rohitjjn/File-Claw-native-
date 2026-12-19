package com.example.core.audio

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.example.core.filemanager.FileManagerRepository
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

/** Snapshot exposed to `PlayerViewModel` and Compose screens. */
data class PlayerUiState(
    val queue: PlayerQueueState = PlayerQueueState(),
    val isLoadingQueue: Boolean = false,
    val isBuffering: Boolean = false,
    val isScrubbing: Boolean = false,
    val scrubPositionMs: Long = 0L,
    val activeDurationMs: Long = 0L,
    val sleepTimerMinutesSelected: Int = 0,
    val sleepTimerRemainingSeconds: Long? = null,
    val toastMessage: String? = null,
    val toastId: Long = 0L,
    val pendingRingtoneTrack: AudioTrack? = null
) {
    val currentTrack: AudioTrack?
        get() = queue.currentTrack

    val displayedPositionMs: Long
        get() = if (isScrubbing) scrubPositionMs else queue.elapsedMs

    val displayedDurationMs: Long
        get() = activeDurationMs.takeIf { it > 0L } ?: (currentTrack?.durationMs ?: 0L)

    val sleepStatusLabel: String
        get() = SleepTimerPolicy.statusLabel(sleepTimerRemainingSeconds)
}

/**
 * Process-wide singleton audio playback engine owned by [com.example.FileClawApp].
 *
 * Round 19 intentionally runs **without** a foreground `MediaSessionService` or
 * lock-screen notification (those land in Round 20). Playback continues while the
 * app process stays alive and across in-app screen navigation / rotation.
 */
class PlayerController(appContext: Context) {

    private val context = appContext.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val queueRepository = AudioQueueRepository(context)
    private val fileManagerRepository = FileManagerRepository(context)

    private var exoPlayer: ExoPlayer? = null
    private var progressJob: Job? = null
    private var sleepTimerJob: Job? = null
    private var loadQueueJob: Job? = null
    private var metadataJob: Job? = null

    private var activeSessionFolderPath: String? = null
    private var lastLoadedTrackPath: String? = null

    private val _uiState = MutableStateFlow(PlayerUiState())
    val uiState: StateFlow<PlayerUiState> = _uiState.asStateFlow()

    private val playerListener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            val player = exoPlayer ?: return
            when (playbackState) {
                Player.STATE_BUFFERING -> {
                    _uiState.update { it.copy(isBuffering = true) }
                }
                Player.STATE_READY -> {
                    val dur = player.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: 0L
                    _uiState.update { state ->
                        val updatedTracks = state.queue.currentTrack?.let { current ->
                            if (dur > 0L && current.durationMs <= 0L) {
                                state.queue.tracks.map { t -> if (t.id == current.id) t.copy(durationMs = dur) else t }
                            } else {
                                state.queue.tracks
                            }
                        } ?: state.queue.tracks
                        state.copy(
                            isBuffering = false,
                            activeDurationMs = if (dur > 0L) dur else state.activeDurationMs,
                            queue = state.queue.copy(
                                tracks = updatedTracks,
                                errorMessage = null,
                                consecutiveErrors = 0
                            )
                        )
                    }
                }
                Player.STATE_ENDED -> {
                    handleAutoTrackEnd()
                }
                Player.STATE_IDLE -> {
                    _uiState.update { it.copy(isBuffering = false) }
                }
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _uiState.update { it.copy(queue = it.queue.copy(isPlaying = isPlaying)) }
            if (isPlaying) startProgressTicker() else stopProgressTicker()
        }

        override fun onPlayerError(error: PlaybackException) {
            val current = _uiState.value.queue.currentTrack ?: return
            if (!File(current.path).exists()) {
                val removed = PlayerQueueStateMachine.handleDeletedWhilePlaying(_uiState.value.queue, current.id)
                applyTransition(removed)
                return
            }
            val friendlyMessage = error.errorCodeName
                .takeIf { it.isNotBlank() }
                ?.let { "Unable to decode this track ($it)." }
                ?: "Unable to play this audio file."
            val transition = PlayerQueueStateMachine.recordPlaybackFailure(
                current = _uiState.value.queue,
                message = friendlyMessage
            )
            applyTransition(transition)
        }
    }

    private fun ensurePlayer(): ExoPlayer {
        exoPlayer?.let { return it }
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()
        return ExoPlayer.Builder(context)
            .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ true)
            .setHandleAudioBecomingNoisy(true)
            .build()
            .also {
                it.addListener(playerListener)
                exoPlayer = it
            }
    }

    /**
     * Single entry point used by ALL app entry points (AUDIO category tiles, folder
     * browser rows, Search results, Recent files).
     *
     * Reopening the already-active file leaves playback position untouched instead of
     * restarting from zero.
     */
    fun openTrack(targetPath: String) {
        if (targetPath.isBlank()) return
        val currentTrack = _uiState.value.queue.currentTrack
        if (currentTrack != null && currentTrack.path == targetPath) {
            // Re-entering the player screen for the active track preserves elapsed position.
            val currentPos = exoPlayer?.currentPosition?.coerceAtLeast(0L) ?: currentTrack.durationMs.coerceAtMost(_uiState.value.queue.elapsedMs)
            _uiState.update { it.copy(queue = it.queue.copy(elapsedMs = currentPos)) }
            return
        }

        val existingInQueueIdx = _uiState.value.queue.tracks.indexOfFirst { it.path == targetPath }
        val targetParent = File(targetPath).parent
        if (existingInQueueIdx >= 0 && targetParent != null && targetParent == activeSessionFolderPath) {
            playTrackAtIndex(existingInQueueIdx)
            return
        }

        loadQueueJob?.cancel()
        _uiState.update { it.copy(isLoadingQueue = true) }

        loadQueueJob = scope.launch {
            val folderQueue = queueRepository.loadParentFolderQueue(targetPath)
            activeSessionFolderPath = folderQueue.folderPath
            val transition = PlayerQueueStateMachine.loadQueue(
                tracks = folderQueue.tracks,
                initialTrackId = folderQueue.initialTrackId,
                folderName = folderQueue.folderName,
                autoPlay = true
            )
            _uiState.update {
                it.copy(
                    isLoadingQueue = false,
                    activeDurationMs = transition.state.currentTrack?.durationMs ?: 0L
                )
            }
            applyTransition(transition)
        }
    }

    fun togglePlayPause() {
        val current = _uiState.value.queue.currentTrack ?: return
        val player = ensurePlayer()
        if (!File(current.path).exists()) {
            applyTransition(PlayerQueueStateMachine.handleDeletedWhilePlaying(_uiState.value.queue, current.id))
            return
        }
        if (player.isPlaying) {
            player.pause()
        } else {
            if (lastLoadedTrackPath != current.path) {
                loadIntoExoPlayer(current, autoPlay = true, seekToZero = false)
            } else {
                if (player.playbackState == Player.STATE_ENDED) {
                    player.seekTo(0L)
                }
                player.play()
            }
        }
    }

    fun playTrackAtIndex(index: Int) {
        val transition = PlayerQueueStateMachine.selectTrackAt(
            current = _uiState.value.queue,
            index = index,
            autoStart = true
        )
        applyTransition(transition)
    }

    fun nextTrack() {
        val transition = PlayerQueueStateMachine.playNext(
            current = _uiState.value.queue,
            autoAdvance = false
        )
        applyTransition(transition)
    }

    fun previousTrack() {
        val currentQueue = _uiState.value.queue.copy(
            elapsedMs = exoPlayer?.currentPosition?.coerceAtLeast(0L) ?: _uiState.value.queue.elapsedMs
        )
        val transition = PlayerQueueStateMachine.playPrev(currentQueue)
        applyTransition(transition)
    }

    fun toggleShuffle() {
        val transition = PlayerQueueStateMachine.toggleShuffle(_uiState.value.queue)
        applyTransition(transition)
    }

    fun cycleRepeat() {
        val transition = PlayerQueueStateMachine.cycleRepeat(_uiState.value.queue)
        applyTransition(transition)
    }

    fun playNextInQueue(trackId: String) {
        val transition = PlayerQueueStateMachine.playNextInQueue(_uiState.value.queue, trackId)
        applyTransition(transition)
    }

    fun addToQueue(trackId: String) {
        val transition = PlayerQueueStateMachine.addToQueue(_uiState.value.queue, trackId)
        applyTransition(transition)
    }

    fun retryCurrentTrack() {
        val current = _uiState.value.queue.currentTrack ?: return
        val cleared = PlayerQueueStateMachine.clearError(_uiState.value.queue)
        _uiState.update { it.copy(queue = cleared) }
        loadIntoExoPlayer(current, autoPlay = true, seekToZero = true)
    }

    fun skipFromError() {
        val cleared = PlayerQueueStateMachine.clearError(_uiState.value.queue)
        val transition = PlayerQueueStateMachine.playNext(cleared, autoAdvance = false)
        applyTransition(transition)
    }

    fun startScrubbing(positionMs: Long) {
        val maxDur = _uiState.value.displayedDurationMs.coerceAtLeast(0L)
        _uiState.update {
            it.copy(
                isScrubbing = true,
                scrubPositionMs = positionMs.coerceIn(0L, maxDur)
            )
        }
    }

    fun updateScrubPosition(positionMs: Long) {
        val maxDur = _uiState.value.displayedDurationMs.coerceAtLeast(0L)
        _uiState.update {
            it.copy(scrubPositionMs = positionMs.coerceIn(0L, maxDur))
        }
    }

    fun finishScrubbing(targetPositionMs: Long) {
        val maxDur = _uiState.value.displayedDurationMs.coerceAtLeast(0L)
        val clamped = targetPositionMs.coerceIn(0L, maxDur)
        exoPlayer?.seekTo(clamped)
        _uiState.update {
            it.copy(
                isScrubbing = false,
                scrubPositionMs = clamped,
                queue = it.queue.copy(elapsedMs = clamped)
            )
        }
    }

    fun setSleepTimerMinutes(minutes: Int) {
        sleepTimerJob?.cancel()
        if (minutes <= 0) {
            _uiState.update {
                it.copy(
                    sleepTimerMinutesSelected = 0,
                    sleepTimerRemainingSeconds = null
                )
            }
            showToast(SleepTimerPolicy.toastForSelection(0))
            return
        }
        val totalSeconds = minutes * 60L
        _uiState.update {
            it.copy(
                sleepTimerMinutesSelected = minutes,
                sleepTimerRemainingSeconds = totalSeconds
            )
        }
        showToast(SleepTimerPolicy.toastForSelection(minutes))

        sleepTimerJob = scope.launch {
            while (isActive) {
                delay(1_000L)
                val (nextRemaining, expired) = SleepTimerPolicy.nextRemainingSeconds(
                    _uiState.value.sleepTimerRemainingSeconds
                )
                if (expired) {
                    exoPlayer?.pause()
                    _uiState.update {
                        it.copy(
                            sleepTimerMinutesSelected = 0,
                            sleepTimerRemainingSeconds = null,
                            queue = it.queue.copy(isPlaying = false)
                        )
                    }
                    showToast("Sleep timer paused playback")
                    break
                } else {
                    _uiState.update { it.copy(sleepTimerRemainingSeconds = nextRemaining) }
                }
            }
        }
    }

    fun shareTrack(track: AudioTrack) {
        AudioActionHelper.shareAudioTrack(context, track).onFailure { err ->
            showToast(err.message ?: "Unable to share audio")
        }
    }

    fun requestSetAsRingtone(track: AudioTrack) {
        when (val result = AudioActionHelper.setAsRingtone(context, track)) {
            is RingtoneSetResult.Success -> {
                _uiState.update { it.copy(pendingRingtoneTrack = null) }
                showToast("Ringtone set")
            }
            is RingtoneSetResult.NeedsWriteSettingsPermission -> {
                _uiState.update { it.copy(pendingRingtoneTrack = track) }
            }
            is RingtoneSetResult.Failure -> {
                _uiState.update { it.copy(pendingRingtoneTrack = null) }
                showToast(result.message)
            }
        }
    }

    fun dismissRingtonePermissionDialog() {
        _uiState.update { it.copy(pendingRingtoneTrack = null) }
    }

    fun retryPendingRingtoneIfPermitted() {
        val pending = _uiState.value.pendingRingtoneTrack ?: return
        if (android.provider.Settings.System.canWrite(context)) {
            requestSetAsRingtone(pending)
        }
    }

    fun moveTrackToTrash(track: AudioTrack) {
        scope.launch {
            val file = File(track.path)
            if (!file.exists()) {
                applyTransition(PlayerQueueStateMachine.handleDeletedWhilePlaying(_uiState.value.queue, track.id))
                return@launch
            }
            val outcome = runCatching {
                fileManagerRepository.moveToTrashWithPlan(listOf(file))
            }.getOrNull()

            val succeeded = outcome != null &&
                (outcome.immediateResult.successfulCount > 0 || !file.exists())
            if (succeeded) {
                val transition = PlayerQueueStateMachine.moveToTrash(_uiState.value.queue, track.id)
                applyTransition(transition)
            } else {
                showToast("Could not move \"${track.title}\" to trash")
            }
        }
    }

    fun enrichTrackForProperties(track: AudioTrack) {
        if (track.metadataLoaded && track.bitrateBps != null && track.sampleRateHz != null) return
        enrichTrackAsync(track)
    }

    fun consumeToast(toastId: Long) {
        _uiState.update { current ->
            if (current.toastId == toastId) current.copy(toastMessage = null) else current
        }
    }

    fun onTrimMemory() {
        AudioArtworkLoader.clearMemoryCache()
    }

    fun release() {
        mainHandler.post {
            stopProgressTicker()
            sleepTimerJob?.cancel()
            loadQueueJob?.cancel()
            metadataJob?.cancel()
            exoPlayer?.removeListener(playerListener)
            exoPlayer?.release()
            exoPlayer = null
            lastLoadedTrackPath = null
        }
    }

    private fun handleAutoTrackEnd() {
        val transition = PlayerQueueStateMachine.playNext(
            current = _uiState.value.queue,
            autoAdvance = true
        )
        applyTransition(transition)
    }

    private fun applyTransition(transition: QueueTransition) {
        _uiState.update { state ->
            state.copy(
                queue = transition.state,
                activeDurationMs = transition.state.currentTrack?.durationMs
                    ?.takeIf { it > 0L } ?: if (transition.shouldLoadCurrent) 0L else state.activeDurationMs
            )
        }
        transition.toastMessage?.let { showToast(it) }

        val player = exoPlayer
        val nextTrack = transition.state.currentTrack
        if (transition.shouldPause || nextTrack == null) {
            player?.pause()
            if (transition.seekToZero) {
                player?.seekTo(0L)
            }
            return
        }

        if (transition.shouldLoadCurrent) {
            loadIntoExoPlayer(
                track = nextTrack,
                autoPlay = transition.state.isPlaying,
                seekToZero = transition.seekToZero
            )
            enrichTrackAsync(nextTrack)
        } else if (transition.seekToZero) {
            player?.seekTo(0L)
            if (transition.state.isPlaying) {
                player?.play()
            }
        }
    }

    private fun loadIntoExoPlayer(track: AudioTrack, autoPlay: Boolean, seekToZero: Boolean) {
        val file = File(track.path)
        if (!file.exists()) {
            val removed = PlayerQueueStateMachine.handleDeletedWhilePlaying(_uiState.value.queue, track.id)
            applyTransition(removed)
            return
        }

        val player = ensurePlayer()
        val uri = track.contentUri?.let { runCatching { Uri.parse(it) }.getOrNull() }
            ?.takeIf { it.scheme == "content" }
            ?: Uri.fromFile(file)
        val mediaItem = MediaItem.fromUri(uri)

        lastLoadedTrackPath = track.path
        player.setMediaItem(mediaItem)
        if (seekToZero) {
            player.seekTo(0L)
        }
        player.playWhenReady = autoPlay
        player.prepare()
    }

    private fun enrichTrackAsync(track: AudioTrack) {
        metadataJob?.cancel()
        metadataJob = scope.launch {
            val enriched = queueRepository.enrichTrackMetadata(track)
            _uiState.update { state ->
                val updatedList = state.queue.tracks.map { item ->
                    if (item.id == enriched.id) enriched else item
                }
                val activeDur = if (state.currentTrack?.id == enriched.id && enriched.durationMs > 0L) {
                    enriched.durationMs
                } else {
                    state.activeDurationMs
                }
                state.copy(
                    queue = state.queue.copy(tracks = updatedList),
                    activeDurationMs = activeDur
                )
            }
        }
    }

    private fun startProgressTicker() {
        if (progressJob?.isActive == true) return
        progressJob = scope.launch {
            while (isActive) {
                val player = exoPlayer
                if (player != null && player.isPlaying && !_uiState.value.isScrubbing) {
                    val pos = player.currentPosition.coerceAtLeast(0L)
                    val dur = player.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: 0L
                    _uiState.update { state ->
                        state.copy(
                            activeDurationMs = if (dur > 0L) dur else state.activeDurationMs,
                            queue = state.queue.copy(elapsedMs = pos)
                        )
                    }
                }
                delay(500L)
            }
        }
    }

    private fun stopProgressTicker() {
        progressJob?.cancel()
        progressJob = null
    }

    private fun showToast(message: String) {
        _uiState.update { state ->
            state.copy(
                toastMessage = message,
                toastId = state.toastId + 1L
            )
        }
    }
}
