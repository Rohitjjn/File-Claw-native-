package com.example.core.audio

/**
 * Pure-Kotlin queue and playback state machine replicating the Round 19
 * editorial reference player semantics verbatim.
 */
data class PlayerQueueState(
    val tracks: List<AudioTrack> = emptyList(),
    val currentIndex: Int = 0,
    val isPlaying: Boolean = false,
    val elapsedMs: Long = 0L,
    val shuffle: Boolean = false,
    val repeat: RepeatMode = RepeatMode.ALL,
    val upNextQueue: List<String> = emptyList(),
    val errorMessage: String? = null,
    val consecutiveErrors: Int = 0,
    val folderName: String = ""
) {
    val currentTrack: AudioTrack?
        get() = tracks.getOrNull(currentIndex)

    fun queuedCountFor(trackId: String): Int =
        upNextQueue.count { it == trackId }
}

/** Explicit result emitted by state transitions so callers can sync ExoPlayer and toasts. */
data class QueueTransition(
    val state: PlayerQueueState,
    val shouldLoadCurrent: Boolean = false,
    val seekToZero: Boolean = false,
    val shouldPause: Boolean = false,
    val autoSkippedFromError: Boolean = false,
    val toastMessage: String? = null
)

object PlayerQueueStateMachine {

    const val RESTART_THRESHOLD_MS = 4_000L
    const val MAX_CONSECUTIVE_ERRORS_BEFORE_SKIP = 2

    /** Loads a folder or library playlist centered on [initialTrackId]. */
    fun loadQueue(
        tracks: List<AudioTrack>,
        initialTrackId: String,
        folderName: String,
        autoPlay: Boolean = true,
        initialShuffle: Boolean = false,
        initialRepeat: RepeatMode = RepeatMode.ALL
    ): QueueTransition {
        if (tracks.isEmpty()) {
            return QueueTransition(
                state = PlayerQueueState(
                    shuffle = initialShuffle,
                    repeat = initialRepeat,
                    folderName = folderName
                ),
                shouldPause = true
            )
        }
        val index = tracks.indexOfFirst { it.id == initialTrackId }.coerceAtLeast(0)
        val next = PlayerQueueState(
            tracks = tracks,
            currentIndex = index,
            isPlaying = autoPlay,
            elapsedMs = 0L,
            shuffle = initialShuffle,
            repeat = initialRepeat,
            upNextQueue = emptyList(),
            errorMessage = null,
            consecutiveErrors = 0,
            folderName = folderName
        )
        return QueueTransition(
            state = next,
            shouldLoadCurrent = true,
            seekToZero = true
        )
    }

    /**
     * Merges a refreshed/expanded folder playlist while keeping the active track,
     * shuffle, repeat, elapsed time, and up-next queue intact.
     */
    fun updateQueueTracks(
        current: PlayerQueueState,
        tracks: List<AudioTrack>,
        folderName: String = current.folderName
    ): PlayerQueueState {
        if (tracks.isEmpty()) {
            return current.copy(tracks = emptyList(), currentIndex = 0, isPlaying = false, folderName = folderName)
        }
        val currentId = current.currentTrack?.id
        val preservedIndex = if (currentId != null) {
            tracks.indexOfFirst { it.id == currentId }.takeIf { it >= 0 } ?: current.currentIndex.coerceIn(0, tracks.lastIndex)
        } else {
            current.currentIndex.coerceIn(0, tracks.lastIndex)
        }
        val validIds = tracks.map { it.id }.toSet()
        return current.copy(
            tracks = tracks,
            currentIndex = preservedIndex,
            upNextQueue = current.upNextQueue.filter { it in validIds },
            folderName = folderName
        )
    }

    fun selectTrackAt(
        current: PlayerQueueState,
        index: Int,
        autoStart: Boolean = true
    ): QueueTransition {
        if (current.tracks.isEmpty()) return QueueTransition(current)
        val size = current.tracks.size
        val wrapped = ((index % size) + size) % size
        val next = current.copy(
            currentIndex = wrapped,
            elapsedMs = 0L,
            isPlaying = if (autoStart) true else current.isPlaying,
            errorMessage = null,
            consecutiveErrors = 0
        )
        return QueueTransition(
            state = next,
            shouldLoadCurrent = true,
            seekToZero = true
        )
    }

    fun toggleShuffle(current: PlayerQueueState): QueueTransition {
        val nextShuffle = !current.shuffle
        return QueueTransition(
            state = current.copy(shuffle = nextShuffle),
            toastMessage = if (nextShuffle) "Shuffle on" else "Shuffle off"
        )
    }

    fun cycleRepeat(current: PlayerQueueState): QueueTransition {
        val nextRepeat = current.repeat.next()
        return QueueTransition(
            state = current.copy(repeat = nextRepeat),
            toastMessage = nextRepeat.toastLabel
        )
    }

    /** Prepends a track ID to the priority up-next queue (duplicates allowed). */
    fun playNextInQueue(current: PlayerQueueState, trackId: String): QueueTransition {
        val track = current.tracks.firstOrNull { it.id == trackId } ?: return QueueTransition(current)
        val updatedQueue = ArrayList<String>(current.upNextQueue.size + 1).apply {
            add(trackId)
            addAll(current.upNextQueue)
        }
        return QueueTransition(
            state = current.copy(upNextQueue = updatedQueue),
            toastMessage = "\"${track.title}\" will play next"
        )
    }

    /** Appends a track ID to the priority up-next queue (duplicates allowed). */
    fun addToQueue(current: PlayerQueueState, trackId: String): QueueTransition {
        val track = current.tracks.firstOrNull { it.id == trackId } ?: return QueueTransition(current)
        val updatedQueue = current.upNextQueue + trackId
        return QueueTransition(
            state = current.copy(upNextQueue = updatedQueue),
            toastMessage = "Added \"${track.title}\" to queue"
        )
    }

    /**
     * Advances to the next track matching the HTML reference state machine:
     * 1. autoAdvance && repeat == ONE -> restart current track to 0.
     * 2. Consume the first valid entry in [PlayerQueueState.upNextQueue].
     * 3. If shuffle is enabled -> uniform random index != currentIndex (when size > 1).
     * 4. If autoAdvance && isLast && repeat == OFF -> pause & reset elapsed to 0.
     * 5. Otherwise advance modulo playlist size.
     */
    fun playNext(
        current: PlayerQueueState,
        autoAdvance: Boolean = false,
        randomIndexProvider: (Int) -> Int = { size -> kotlin.random.Random.nextInt(size) }
    ): QueueTransition {
        if (current.tracks.isEmpty()) return QueueTransition(current)
        val size = current.tracks.size

        if (autoAdvance && current.repeat == RepeatMode.ONE) {
            return QueueTransition(
                state = current.copy(elapsedMs = 0L, errorMessage = null),
                seekToZero = true
            )
        }

        if (current.upNextQueue.isNotEmpty()) {
            val remaining = current.upNextQueue.toMutableList()
            while (remaining.isNotEmpty()) {
                val nextId = remaining.removeAt(0)
                val foundIdx = current.tracks.indexOfFirst { it.id == nextId }
                if (foundIdx != -1) {
                    val shouldPlay = current.isPlaying || autoAdvance
                    return QueueTransition(
                        state = current.copy(
                            currentIndex = foundIdx,
                            elapsedMs = 0L,
                            isPlaying = shouldPlay,
                            upNextQueue = remaining,
                            errorMessage = null
                        ),
                        shouldLoadCurrent = true,
                        seekToZero = true
                    )
                }
            }
            // All queued entries were stale; continue with remaining queue cleared.
            return playNext(
                current = current.copy(upNextQueue = emptyList()),
                autoAdvance = autoAdvance,
                randomIndexProvider = randomIndexProvider
            )
        }

        if (current.shuffle) {
            var nextIdx = current.currentIndex
            if (size > 1) {
                var attempts = 0
                while (nextIdx == current.currentIndex && attempts < 16) {
                    nextIdx = randomIndexProvider(size).coerceIn(0, size - 1)
                    attempts++
                }
                if (nextIdx == current.currentIndex) {
                    nextIdx = (current.currentIndex + 1) % size
                }
            }
            val shouldPlay = current.isPlaying || autoAdvance
            return QueueTransition(
                state = current.copy(
                    currentIndex = nextIdx,
                    elapsedMs = 0L,
                    isPlaying = shouldPlay,
                    errorMessage = null
                ),
                shouldLoadCurrent = true,
                seekToZero = true
            )
        }

        val isLast = current.currentIndex == size - 1
        if (autoAdvance && isLast && current.repeat == RepeatMode.OFF) {
            return QueueTransition(
                state = current.copy(isPlaying = false, elapsedMs = 0L, errorMessage = null),
                seekToZero = true,
                shouldPause = true
            )
        }

        val nextIdx = (current.currentIndex + 1) % size
        val shouldPlay = current.isPlaying || autoAdvance
        return QueueTransition(
            state = current.copy(
                currentIndex = nextIdx,
                elapsedMs = 0L,
                isPlaying = shouldPlay,
                errorMessage = null
            ),
            shouldLoadCurrent = true,
            seekToZero = true
        )
    }

    /**
     * Previous track behavior matching HTML reference:
     * restarts current track when `elapsedMs > 4000`, otherwise wraps backwards.
     */
    fun playPrev(current: PlayerQueueState): QueueTransition {
        if (current.tracks.isEmpty()) return QueueTransition(current)
        if (current.elapsedMs > RESTART_THRESHOLD_MS) {
            return QueueTransition(
                state = current.copy(elapsedMs = 0L, errorMessage = null),
                seekToZero = true
            )
        }
        val size = current.tracks.size
        val prevIdx = ((current.currentIndex - 1) % size + size) % size
        return QueueTransition(
            state = current.copy(
                currentIndex = prevIdx,
                elapsedMs = 0L,
                errorMessage = null
            ),
            shouldLoadCurrent = true,
            seekToZero = true
        )
    }

    /**
     * Removes a trashed (or deleted) track from both the playlist and all occurrences in
     * [PlayerQueueState.upNextQueue], keeping playback stable per the HTML reference rules.
     */
    fun moveToTrash(
        current: PlayerQueueState,
        trackId: String,
        toastVerb: String = "Moved"
    ): QueueTransition {
        val idx = current.tracks.indexOfFirst { it.id == trackId }
        if (idx == -1) return QueueTransition(current)

        val removed = current.tracks[idx]
        val wasCurrent = idx == current.currentIndex
        val updatedTracks = current.tracks.toMutableList().apply { removeAt(idx) }
        val updatedQueue = current.upNextQueue.filterNot { it == trackId }
        val toast = "$toastVerb \"${removed.title}\" to trash"

        if (updatedTracks.isEmpty()) {
            return QueueTransition(
                state = current.copy(
                    tracks = emptyList(),
                    currentIndex = 0,
                    isPlaying = false,
                    elapsedMs = 0L,
                    upNextQueue = emptyList(),
                    errorMessage = null,
                    consecutiveErrors = 0
                ),
                shouldPause = true,
                toastMessage = toast
            )
        }

        return if (wasCurrent) {
            val nextIdx = idx % updatedTracks.size
            QueueTransition(
                state = current.copy(
                    tracks = updatedTracks,
                    currentIndex = nextIdx,
                    elapsedMs = 0L,
                    upNextQueue = updatedQueue,
                    errorMessage = null,
                    consecutiveErrors = 0
                ),
                shouldLoadCurrent = true,
                seekToZero = true,
                toastMessage = toast
            )
        } else {
            val adjustedIdx = if (idx < current.currentIndex) current.currentIndex - 1 else current.currentIndex
            QueueTransition(
                state = current.copy(
                    tracks = updatedTracks,
                    currentIndex = adjustedIdx,
                    upNextQueue = updatedQueue
                ),
                toastMessage = toast
            )
        }
    }

    /**
     * Removes a file deleted externally while playing and skips forward smoothly.
     */
    fun handleDeletedWhilePlaying(current: PlayerQueueState, trackId: String): QueueTransition {
        val transition = moveToTrash(current, trackId)
        val removedName = current.tracks.firstOrNull { it.id == trackId }?.title ?: "Track"
        return transition.copy(
            toastMessage = "Skipped \"$removedName\" (file removed)"
        )
    }

    /**
     * Tracks consecutive decode failures; after [MAX_CONSECUTIVE_ERRORS_BEFORE_SKIP]
     * failures (and when another track exists), advances automatically.
     */
    fun recordPlaybackFailure(
        current: PlayerQueueState,
        message: String
    ): QueueTransition {
        val nextErrors = current.consecutiveErrors + 1
        if (nextErrors >= MAX_CONSECUTIVE_ERRORS_BEFORE_SKIP && current.tracks.size > 1) {
            val skipped = playNext(
                current = current.copy(consecutiveErrors = nextErrors, errorMessage = null),
                autoAdvance = false
            )
            return skipped.copy(
                state = skipped.state.copy(consecutiveErrors = nextErrors, errorMessage = null),
                autoSkippedFromError = true,
                toastMessage = "Skipped unplayable track"
            )
        }
        return QueueTransition(
            state = current.copy(
                isPlaying = false,
                consecutiveErrors = nextErrors,
                errorMessage = message.ifBlank { "Unable to play this audio file." }
            ),
            shouldPause = true
        )
    }

    fun clearError(current: PlayerQueueState): PlayerQueueState =
        current.copy(errorMessage = null, consecutiveErrors = 0)
}
