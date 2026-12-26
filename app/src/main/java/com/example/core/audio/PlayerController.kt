package com.example.core.audio

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.example.core.filemanager.FileManagerRepository
import com.example.services.PlayerPlaybackService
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
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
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
    val pendingRingtoneTrack: AudioTrack? = null,
    val backgroundPlayEnabled: Boolean = false,
    val libraryMode: Boolean = false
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
 * Round 20 attaches [EqualizerEngine] to the single [ExoPlayer] audio session and
 * optionally backs playback with [PlayerPlaybackService] (Media3 `MediaSessionService`)
 * when the user enables Background play.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PlayerController(appContext: Context) {

    private companion object {
        const val TAG_BG = "PLAYER_BG"
        const val BG_PREFS_NAME = "player_bg_prefs"
        const val KEY_BACKGROUND_PLAY_ENABLED = "background_play_enabled"
    }

    private val context = appContext.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val queueRepository = AudioQueueRepository(context)
    private val fileManagerRepository = FileManagerRepository(context)
    private val bgPrefs: SharedPreferences =
        context.getSharedPreferences(BG_PREFS_NAME, Context.MODE_PRIVATE)
    private val sessionPrefs: SharedPreferences =
        context.getSharedPreferences(PlayerSessionPrefsPolicy.PREFS_NAME, Context.MODE_PRIVATE)

    private var exoPlayer: ExoPlayer? = null
    private var progressJob: Job? = null
    private var sleepTimerJob: Job? = null
    private var loadQueueJob: Job? = null
    private var metadataJob: Job? = null
    private var prepareTrackJob: Job? = null
    private var fadeJob: Job? = null
    private var prepareGeneration: Long = 0L
    @Volatile
    private var playbackSessionEpoch: Long = 0L
    private var pendingFadeIn: Boolean = false

    private var activeSessionFolderPath: String? = null
    private var lastLoadedTrackPath: String? = null
    private var pendingEntryRequest: PlayerEntryRequest? = null

    private val _uiState = MutableStateFlow(
        PlayerUiState(
            queue = PlayerQueueState(
                shuffle = sessionPrefs.getBoolean(PlayerSessionPrefsPolicy.KEY_SHUFFLE_ENABLED, false),
                repeat = PlayerSessionPrefsPolicy.parseRepeatMode(
                    sessionPrefs.getString(PlayerSessionPrefsPolicy.KEY_REPEAT_MODE, null)
                )
            ),
            backgroundPlayEnabled = bgPrefs.getBoolean(KEY_BACKGROUND_PLAY_ENABLED, false)
        )
    )
    val uiState: StateFlow<PlayerUiState> = _uiState.asStateFlow()
    val equalizerState: StateFlow<EqualizerUiState> = EqualizerEngine.uiState

    init {
        EqualizerEngine.initialize(context)
    }

    private val playerListener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            val player = exoPlayer ?: return
            when (playbackState) {
                Player.STATE_BUFFERING -> {
                    _uiState.update { it.copy(isBuffering = true) }
                }
                Player.STATE_READY -> {
                    EqualizerEngine.attach(context, player.audioSessionId)
                    if (pendingFadeIn) {
                        pendingFadeIn = false
                        startFadeUp(player, prepareGeneration, playbackSessionEpoch)
                    }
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
            if (isPlaying) {
                startProgressTicker()
                if (PlaybackForegroundPolicy.shouldRunForeground(isPlaying)) {
                    startPlaybackService()
                }
            } else {
                stopProgressTicker()
            }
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

    /** Exposes the single shared [ExoPlayer] instance for [PlayerPlaybackService]. */
    fun getOrCreatePlayerForSession(): ExoPlayer = ensurePlayer()

    fun isBackgroundPlayEnabled(): Boolean = _uiState.value.backgroundPlayEnabled

    fun markPlaybackNotificationPermissionResult(granted: Boolean, permanentlyDenied: Boolean) {
        bgPrefs.edit()
            .putBoolean(NotificationPermissionPolicy.KEY_PLAYBACK_NOTIF_ASKED, true)
            .putBoolean(
                NotificationPermissionPolicy.KEY_PLAYBACK_NOTIF_DENIED_PERMANENTLY,
                if (granted) false else permanentlyDenied
            )
            .apply()
    }

    /** Idempotent helper invoked after notification permission is granted mid-playback. */
    fun ensurePlaybackServiceRunning() {
        if (_uiState.value.currentTrack != null) {
            startPlaybackService()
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
            .setSeekBackIncrementMs(10_000L)
            .setSeekForwardIncrementMs(10_000L)
            .build()
            .also {
                it.addListener(playerListener)
                exoPlayer = it
                EqualizerEngine.attach(context, it.audioSessionId)
            }
    }

    /** Re-attaches [EqualizerEngine] back to the audio player's session after leaving video playback. */
    fun reattachEqualizerToAudioPlayer() {
        val hasTrack = _uiState.value.currentTrack != null
        val sessionId = exoPlayer?.audioSessionId ?: -1
        if (hasTrack && sessionId > 0) {
            EqualizerEngine.attach(context, sessionId)
        } else {
            EqualizerEngine.detach()
        }
    }

    /** Marks the latest navigation entry request as consumed so recompositions never restart playback. */
    fun consumeEntryRequest() {
        pendingEntryRequest = PlayerEntryPolicy.consume(pendingEntryRequest)
    }

    /** Returns true if entering [trackPath] after process death should restore paused instead of autoplaying from 0:00. */
    fun shouldRestoreEntry(trackPath: String?): Boolean {
        val state = _uiState.value
        val savedLast = sessionPrefs.getString(PlayerSessionPrefsPolicy.KEY_LAST_TRACK_PATH, null)
        return PlayerEntryPolicy.shouldRestoreInsteadOfOpen(
            hasCurrentTrack = state.queue.currentTrack != null,
            isLoadingQueue = state.isLoadingQueue,
            hasPendingEntryRequest = !trackPath.isNullOrBlank() && pendingEntryRequest?.trackPath == trackPath,
            requestedPath = trackPath,
            savedLastTrackPath = savedLast
        )
    }

    /** Marks a restored entry request as consumed so subsequent recompositions do not re-trigger openTrack. */
    fun markEntryHandled(trackPath: String?) {
        if (!trackPath.isNullOrBlank()) {
            pendingEntryRequest = PlayerEntryRequest(trackPath = trackPath, consumed = true)
        }
    }

    /** Returns true only if [trackPath] represents an unconsumed entry request for a different track. */
    fun shouldOpenEntry(trackPath: String?): Boolean {
        if (trackPath.isNullOrBlank()) return false
        val currentPath = _uiState.value.queue.currentTrack?.path
        val req = pendingEntryRequest?.takeIf { it.trackPath == trackPath }
            ?: PlayerEntryRequest(trackPath = trackPath, consumed = false).also { pendingEntryRequest = it }
        return PlayerEntryPolicy.shouldOpen(req, currentPath)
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
            val currentPos = exoPlayer?.currentPosition?.coerceAtLeast(0L)
                ?: currentTrack.durationMs.coerceAtMost(_uiState.value.queue.elapsedMs)
            _uiState.update { it.copy(queue = it.queue.copy(elapsedMs = currentPos)) }
            pendingEntryRequest = PlayerEntryRequest(trackPath = targetPath, consumed = true)
            return
        }

        val existingInQueueIdx = _uiState.value.queue.tracks.indexOfFirst { it.path == targetPath }
        if (existingInQueueIdx >= 0 && _uiState.value.libraryMode) {
            pendingEntryRequest = PlayerEntryRequest(trackPath = targetPath, consumed = true)
            playTrackAtIndex(existingInQueueIdx)
            return
        }

        pendingEntryRequest = PlayerEntryRequest(trackPath = targetPath, consumed = true)
        loadQueueJob?.cancel()
        _uiState.update { it.copy(isLoadingQueue = true) }

        loadQueueJob = scope.launch {
            val libraryQueue = queueRepository.loadDeviceLibraryQueue(targetPath)
            activeSessionFolderPath = libraryQueue.folderPath
            val savedShuffle = sessionPrefs.getBoolean(PlayerSessionPrefsPolicy.KEY_SHUFFLE_ENABLED, false)
            val savedRepeat = PlayerSessionPrefsPolicy.parseRepeatMode(
                sessionPrefs.getString(PlayerSessionPrefsPolicy.KEY_REPEAT_MODE, null)
            )
            val transition = PlayerQueueStateMachine.loadQueue(
                tracks = libraryQueue.tracks,
                initialTrackId = libraryQueue.initialTrackId,
                folderName = libraryQueue.folderName,
                autoPlay = true,
                initialShuffle = savedShuffle,
                initialRepeat = savedRepeat
            )
            _uiState.update {
                it.copy(
                    isLoadingQueue = false,
                    libraryMode = libraryQueue.libraryMode,
                    activeDurationMs = transition.state.currentTrack?.durationMs ?: 0L
                )
            }
            applyTransition(transition)
        }
    }

    /** Restores last-played audio track paused at its saved position when returning after process death. */
    fun restoreLastTrackIfNeeded(fallbackPath: String? = null) {
        val livePlayer = exoPlayer
        if (_uiState.value.queue.currentTrack != null || _uiState.value.isLoadingQueue) return
        val liveMediaId = livePlayer?.currentMediaItem?.mediaId?.takeIf { it.isNotBlank() }
        val path = liveMediaId
            ?: fallbackPath?.takeIf { it.isNotBlank() }
            ?: sessionPrefs.getString(PlayerSessionPrefsPolicy.KEY_LAST_TRACK_PATH, null)?.takeIf { it.isNotBlank() }
            ?: return
        val candidateFile = File(path)
        if (!candidateFile.exists() || !candidateFile.canRead()) return
        val savedPosMs = if (liveMediaId != null && livePlayer != null) {
            livePlayer.currentPosition.coerceAtLeast(0L)
        } else {
            sessionPrefs.getLong(PlayerSessionPrefsPolicy.KEY_LAST_POSITION_MS, 0L).coerceAtLeast(0L)
        }
        val savedDurMs = sessionPrefs.getLong(PlayerSessionPrefsPolicy.KEY_LAST_DURATION_MS, 0L).coerceAtLeast(0L)
        loadQueueJob?.cancel()
        _uiState.update { it.copy(isLoadingQueue = true) }
        loadQueueJob = scope.launch {
            val libraryQueue = queueRepository.loadDeviceLibraryQueue(path)
            activeSessionFolderPath = libraryQueue.folderPath
            val savedShuffle = sessionPrefs.getBoolean(PlayerSessionPrefsPolicy.KEY_SHUFFLE_ENABLED, false)
            val savedRepeat = PlayerSessionPrefsPolicy.parseRepeatMode(sessionPrefs.getString(PlayerSessionPrefsPolicy.KEY_REPEAT_MODE, null))
            val transition = PlayerQueueStateMachine.loadQueue(libraryQueue.tracks, libraryQueue.initialTrackId, libraryQueue.folderName, autoPlay = false, initialShuffle = savedShuffle, initialRepeat = savedRepeat)
            val track = transition.state.currentTrack ?: run { _uiState.update { it.copy(isLoadingQueue = false) }; return@launch }
            val clampedPos = if (savedDurMs > 0L) savedPosMs.coerceIn(0L, savedDurMs) else savedPosMs
            val preserveLivePlayback = liveMediaId != null && livePlayer?.isPlaying == true
            _uiState.update {
                it.copy(
                    isLoadingQueue = false,
                    libraryMode = libraryQueue.libraryMode,
                    queue = transition.state.copy(elapsedMs = clampedPos, isPlaying = preserveLivePlayback),
                    activeDurationMs = savedDurMs.takeIf { d -> d > 0L } ?: track.durationMs
                )
            }
            if (liveMediaId == null) {
                loadIntoExoPlayer(track, autoPlay = false, seekToZero = false, initialPositionMs = clampedPos)
            } else {
                lastLoadedTrackPath = track.path
            }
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
            persistPlaybackSnapshot(player.currentPosition.coerceAtLeast(0L))
        } else {
            if (lastLoadedTrackPath != current.path) {
                loadIntoExoPlayer(current, autoPlay = true, seekToZero = false, initialPositionMs = _uiState.value.queue.elapsedMs)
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
        sessionPrefs.edit()
            .putBoolean(PlayerSessionPrefsPolicy.KEY_SHUFFLE_ENABLED, transition.state.shuffle)
            .apply()
        applyTransition(transition)
    }

    fun cycleRepeat() {
        val transition = PlayerQueueStateMachine.cycleRepeat(_uiState.value.queue)
        sessionPrefs.edit()
            .putString(
                PlayerSessionPrefsPolicy.KEY_REPEAT_MODE,
                PlayerSessionPrefsPolicy.encodeRepeatMode(transition.state.repeat)
            )
            .apply()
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
            it.copy(isScrubbing = false, scrubPositionMs = clamped, queue = it.queue.copy(elapsedMs = clamped))
        }
        persistPlaybackSnapshot(clamped)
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

    fun setEqualizerEnabled(enabled: Boolean) = EqualizerEngine.setEnabled(enabled)

    fun setEqualizerBandPercent(bandIndex: Int, percent: Int) =
        EqualizerEngine.setBandLevelPercent(bandIndex, percent)

    fun applyEqualizerPreset(presetName: String) = EqualizerEngine.applyPreset(presetName)

    fun resetEqualizer() = EqualizerEngine.resetToFlat()

    /**
     * Toggles background playback persistence and synchronizes [PlayerPlaybackService].
     * When [notificationBlocked] is true (Android 13+ notification permission denied),
     * background play remains enabled but displays the specific blocked-notification toast.
     */
    fun setBackgroundPlayEnabled(enabled: Boolean, notificationBlocked: Boolean = false) {
        bgPrefs.edit().putBoolean(KEY_BACKGROUND_PLAY_ENABLED, enabled).apply()
        _uiState.update { it.copy(backgroundPlayEnabled = enabled) }
        Log.i(TAG_BG, "backgroundPlayEnabled=$enabled notificationBlocked=$notificationBlocked")

        if (enabled) {
            if (_uiState.value.currentTrack != null) {
                startPlaybackService()
            }
            val message = if (notificationBlocked) {
                BackgroundPlaybackPolicy.toastForNotificationBlocked()
            } else {
                BackgroundPlaybackPolicy.toastFor(true)
            }
            showToast(message)
        } else {
            stopPlaybackService(fromHiddenApp = false)
            showToast(BackgroundPlaybackPolicy.toastFor(false))
        }
    }

    /**
     * Called when navigating back out of the player screen.
     * - Background play ON: no-op (audio and notification persist).
     * - Background play OFF: pauses playback (preserving queue & position) and stops the service.
     *   Idempotent so rapid double-back does not dispatch redundant stop intents.
     */
    fun onPlayerScreenExit() {
        val bgEnabled = _uiState.value.backgroundPlayEnabled
        if (BackgroundPlaybackPolicy.shouldPauseOnPlayerExit(bgEnabled)) {
            if (PlaybackForegroundPolicy.shouldForceStopPendingLoad(bgEnabled)) {
                playbackSessionEpoch++
                prepareTrackJob?.cancel()
                fadeJob?.cancel()
                pendingFadeIn = false
                exoPlayer?.playWhenReady = false
            }
            val player = exoPlayer
            val isPlaying = player?.isPlaying == true
            val serviceRunning = PlayerPlaybackService.isRunning
            if (!PlaybackForegroundPolicy.shouldPauseAndStop(isPlaying = isPlaying, serviceRunning = serviceRunning)) {
                Log.d(TAG_BG, "onPlayerScreenExit: already paused & service stopped (idempotent no-op)")
                return
            }
            if (isPlaying) {
                Log.i(TAG_BG, "onPlayerScreenExit: pausing playback (backgroundPlayEnabled=false)")
                player?.pause()
            }
            stopPlaybackService(fromHiddenApp = false)
        } else {
            Log.d(TAG_BG, "onPlayerScreenExit: keeping playback alive (backgroundPlayEnabled=true)")
        }
    }

    /** Pauses playback when the task is cleared from Recents without clearing the active queue. */
    fun pauseFromTaskRemoved() {
        mainHandler.post {
            stopProgressTicker()
            fadeJob?.cancel()
            pendingFadeIn = false
            val player = exoPlayer
            if (player != null) {
                val pos = player.currentPosition.coerceAtLeast(0L)
                player.playWhenReady = false
                player.pause()
                _uiState.update { it.copy(queue = it.queue.copy(isPlaying = false, elapsedMs = pos)) }
            }
        }
    }

    /** Called from the notification's Close action to pause playback and clear the queue. */
    fun stopAndClearFromNotification() {
        mainHandler.post {
            playbackSessionEpoch++
            stopProgressTicker()
            sleepTimerJob?.cancel()
            prepareTrackJob?.cancel()
            fadeJob?.cancel()
            pendingFadeIn = false
            exoPlayer?.playWhenReady = false
            exoPlayer?.pause()
            exoPlayer?.clearMediaItems()
            lastLoadedTrackPath = null
            activeSessionFolderPath = null
            pendingEntryRequest = null
            _uiState.update {
                it.copy(
                    queue = PlayerQueueState(
                        shuffle = sessionPrefs.getBoolean(PlayerSessionPrefsPolicy.KEY_SHUFFLE_ENABLED, false),
                        repeat = PlayerSessionPrefsPolicy.parseRepeatMode(
                            sessionPrefs.getString(PlayerSessionPrefsPolicy.KEY_REPEAT_MODE, null)
                        )
                    ),
                    activeDurationMs = 0L,
                    sleepTimerMinutesSelected = 0,
                    sleepTimerRemainingSeconds = null,
                    libraryMode = false
                )
            }
            stopPlaybackService(fromHiddenApp = false)
        }
    }

    /** Called from `MainActivity.onStop()` to pause playback when background play is OFF. */
    fun onAppHidden(isChangingConfigurations: Boolean) {
        if (isChangingConfigurations) {
            Log.d(TAG_BG, "onAppHidden ignored due to configuration change")
            return
        }
        val bgEnabled = _uiState.value.backgroundPlayEnabled
        val player = exoPlayer
        val preparedPos = player?.takeIf { it.playbackState != Player.STATE_IDLE }?.currentPosition?.coerceAtLeast(0L)
        if (BackgroundPlaybackPolicy.shouldPauseWhenAppHidden(bgEnabled)) {
            persistPlaybackSnapshot(preparedPos)
            if (player != null && player.isPlaying) {
                Log.i(TAG_BG, "pausing playback on app hidden (backgroundPlayEnabled=false)")
                player.pause()
            }
            stopPlaybackService(fromHiddenApp = true)
        } else {
            persistPlaybackSnapshot(preparedPos)
            Log.d(TAG_BG, "app hidden with backgroundPlayEnabled=true (continuing playback)")
        }
    }

    private fun startPlaybackService() {
        runCatching {
            val intent = Intent(context, PlayerPlaybackService::class.java)
            ContextCompat.startForegroundService(context, intent)
            Log.d(TAG_BG, "requested PlayerPlaybackService startForegroundService")
        }.onFailure { err ->
            Log.w(TAG_BG, "failed to start PlayerPlaybackService: ${err.message}")
        }
    }

    /**
     * Internal-only stop helper. External stop-service calls are banned from `core/audio`
     * to prevent racing Media3's asynchronous `startForeground()` contract.
     */
    private fun stopPlaybackService(fromHiddenApp: Boolean) {
        if (!PlayerPlaybackService.isRunning) {
            Log.d(TAG_BG, "stopPlaybackService skipped (service not running)")
            return
        }
        val useForegroundDispatch = PlaybackForegroundPolicy.shouldSendStopFromForeground(fromHiddenApp)
        runCatching {
            val intent = Intent(context, PlayerPlaybackService::class.java)
                .setAction(PlayerPlaybackService.ACTION_STOP_SERVICE)
            ContextCompat.startForegroundService(context, intent)
            Log.d(TAG_BG, "requested PlayerPlaybackService ACTION_STOP_SERVICE (fromHidden=$useForegroundDispatch)")
        }.onFailure { err ->
            Log.w(TAG_BG, "failed to stop PlayerPlaybackService: ${err.message}")
        }
    }

    fun release() {
        mainHandler.post {
            stopProgressTicker()
            sleepTimerJob?.cancel()
            loadQueueJob?.cancel()
            metadataJob?.cancel()
            prepareTrackJob?.cancel()
            stopPlaybackService(fromHiddenApp = false)
            EqualizerEngine.detach()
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

    private fun loadIntoExoPlayer(track: AudioTrack, autoPlay: Boolean, seekToZero: Boolean, initialPositionMs: Long = 0L) {
        val file = File(track.path)
        if (!file.exists()) {
            val removed = PlayerQueueStateMachine.handleDeletedWhilePlaying(_uiState.value.queue, track.id)
            applyTransition(removed)
            return
        }

        prepareTrackJob?.cancel()
        fadeJob?.cancel()
        val generation = ++prepareGeneration
        val epochAtStart = playbackSessionEpoch
        prepareTrackJob = scope.launch {
            val contentUri = track.contentUri?.let { runCatching { Uri.parse(it) }.getOrNull() }
                ?.takeIf { it.scheme == "content" }
            val uri = contentUri ?: Uri.fromFile(file)
            val albumLabel = _uiState.value.queue.folderName.ifBlank { track.album }
                .ifBlank { "File Claw" }

            // Pre-resolve cover art BEFORE prepare() with a bounded 400ms budget so there is
            // zero mid-playback re-prepare glitch.
            val artBytes = withContext(Dispatchers.IO) {
                withTimeoutOrNull(ArtworkAttachPolicy.PRE_PREPARE_TIMEOUT_MS) {
                    val bitmap = AudioArtworkLoader.loadArtworkBlocking(track) ?: return@withTimeoutOrNull null
                    PlaybackNotificationArtworkPolicy.buildArtworkData(bitmap)
                }
            }

            if (generation != prepareGeneration) return@launch
            if (!PlaybackEpochPolicy.compare(epochAtStart, playbackSessionEpoch)) {
                exoPlayer?.playWhenReady = false
                return@launch
            }
            if (!file.exists()) {
                val removed = PlayerQueueStateMachine.handleDeletedWhilePlaying(_uiState.value.queue, track.id)
                applyTransition(removed)
                return@launch
            }

            val player = ensurePlayer()
            // Gentle fade-down when switching away from an actively playing track (120ms total).
            if (player.isPlaying) {
                val downRamp = VolumeFadePolicy.fadeDownSteps()
                val stepDelay = VolumeFadePolicy.stepDelayMs(
                    durationMs = VolumeFadePolicy.DEFAULT_FADE_DOWN_MS,
                    steps = downRamp.size
                )
                for (vol in downRamp) {
                    if (generation != prepareGeneration ||
                        !PlaybackEpochPolicy.compare(epochAtStart, playbackSessionEpoch)
                    ) {
                        player.volume = 1f
                        player.playWhenReady = false
                        return@launch
                    }
                    player.volume = vol
                    delay(stepDelay)
                }
            }

            if (!PlaybackEpochPolicy.compare(epochAtStart, playbackSessionEpoch)) {
                player.volume = 1f
                player.playWhenReady = false
                return@launch
            }

            val mediaMetadata = MediaMetadata.Builder()
                .setTitle(track.title)
                .setArtist(track.artist)
                .setAlbumTitle(albumLabel)
                .setExtras(android.os.Bundle().apply {
                    putString(
                        PlaybackNotificationMetadataPolicy.EXTRA_FOLDER_NAME,
                        File(track.parentFolder).name
                    )
                })
                .apply {
                    when (ArtworkAttachPolicy.resolveSource(artBytes, contentUri?.toString())) {
                        ArtworkSource.BYTES -> setArtworkData(artBytes!!, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
                        ArtworkSource.CONTENT_URI -> setArtworkUri(contentUri!!)
                        ArtworkSource.FALLBACK -> Unit
                    }
                }
                .build()
            val mediaItem = MediaItem.Builder()
                .setUri(uri)
                .setMediaId(track.id)
                .setMediaMetadata(mediaMetadata)
                .build()

            lastLoadedTrackPath = track.path
            pendingFadeIn = autoPlay
            player.volume = if (autoPlay) 0f else 1f
            if (initialPositionMs > 0L) player.setMediaItem(mediaItem, initialPositionMs) else player.setMediaItem(mediaItem)
            if (seekToZero && initialPositionMs <= 0L) player.seekTo(0L)
            player.playWhenReady = autoPlay
            player.prepare()
            val savedLastPath = sessionPrefs.getString(PlayerSessionPrefsPolicy.KEY_LAST_TRACK_PATH, null)
            persistPlaybackSnapshot(
                overridePosMs = if (seekToZero) 0L else initialPositionMs.takeIf { it > 0L },
                forceTrack = track,
                allowZeroOverwrite = seekToZero && autoPlay && track.path != savedLastPath
            )
            if (autoPlay && PlaybackForegroundPolicy.shouldRunForeground(autoPlay)) {
                startPlaybackService()
            }
        }
    }

    private fun startFadeUp(player: ExoPlayer, generation: Long, epochAtStart: Long) {
        fadeJob?.cancel()
        fadeJob = scope.launch {
            val upRamp = VolumeFadePolicy.fadeUpSteps()
            val stepDelay = VolumeFadePolicy.stepDelayMs(
                durationMs = VolumeFadePolicy.DEFAULT_FADE_UP_MS,
                steps = upRamp.size
            )
            for (vol in upRamp) {
                if (generation != prepareGeneration ||
                    !PlaybackEpochPolicy.compare(epochAtStart, playbackSessionEpoch)
                ) {
                    return@launch
                }
                player.volume = vol
                delay(stepDelay)
            }
            player.volume = 1f
        }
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
                    persistPlaybackSnapshot(pos)
                }
                delay(500L)
            }
        }
    }

    private fun persistPlaybackSnapshot(
        overridePosMs: Long? = null,
        forceTrack: AudioTrack? = null,
        allowZeroOverwrite: Boolean = false
    ) {
        val track = forceTrack ?: _uiState.value.queue.currentTrack ?: return
        val existingSaved = sessionPrefs.getLong(PlayerSessionPrefsPolicy.KEY_LAST_POSITION_MS, 0L)
        val candidatePos = (overridePosMs ?: _uiState.value.queue.elapsedMs).coerceAtLeast(0L)
        val dur = _uiState.value.displayedDurationMs.coerceAtLeast(track.durationMs).coerceAtLeast(0L)
        val isPrepared = exoPlayer?.let { it.playbackState != Player.STATE_IDLE } == true
        val editor = sessionPrefs.edit().putString(PlayerSessionPrefsPolicy.KEY_LAST_TRACK_PATH, track.path)
        if (dur > 0L) editor.putLong(PlayerSessionPrefsPolicy.KEY_LAST_DURATION_MS, dur)
        if (allowZeroOverwrite || PlayerSessionPrefsPolicy.shouldPersistPosition(candidatePos, existingSaved, isPrepared)) {
            editor.putLong(PlayerSessionPrefsPolicy.KEY_LAST_POSITION_MS, candidatePos)
        }
        editor.apply()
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
