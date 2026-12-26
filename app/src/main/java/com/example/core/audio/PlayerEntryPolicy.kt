package com.example.core.audio

/**
 * Tracks a one-shot request to open a specific audio track when navigating
 * into the music player screen so returning from sub-screens (like Equalizer)
 * never resets playback back to the originally tapped track.
 */
data class PlayerEntryRequest(
    val trackPath: String,
    val consumed: Boolean = false
)

/** Pure-Kotlin continuity policy enforcing consume-once track entry requests. */
object PlayerEntryPolicy {

    /**
     * Returns true only when [request] is non-null, non-blank, not yet consumed,
     * and points to a different file than [currentTrackPath].
     */
    fun shouldOpen(
        request: PlayerEntryRequest?,
        currentTrackPath: String?
    ): Boolean {
        if (request == null || request.consumed) return false
        val target = request.trackPath.trim()
        if (target.isEmpty()) return false
        if (!currentTrackPath.isNullOrBlank() && currentTrackPath == target) return false
        return true
    }

    /** Marks [request] as consumed so subsequent recompositions become no-ops. */
    fun consume(request: PlayerEntryRequest?): PlayerEntryRequest? =
        request?.copy(consumed = true)

    /**
     * Returns true when entering the player screen after process death (no loaded track,
     * no pending explicit open request) and [requestedPath] matches [savedLastTrackPath],
     * so playback restores paused at its saved position instead of autoplaying from 0:00.
     */
    fun shouldRestoreInsteadOfOpen(
        hasCurrentTrack: Boolean,
        isLoadingQueue: Boolean,
        hasPendingEntryRequest: Boolean,
        requestedPath: String?,
        savedLastTrackPath: String?
    ): Boolean {
        if (hasCurrentTrack || isLoadingQueue || hasPendingEntryRequest) return false
        val target = requestedPath?.trim().orEmpty()
        val saved = savedLastTrackPath?.trim().orEmpty()
        return target.isNotEmpty() && saved.isNotEmpty() && target == saved
    }
}
