package com.example.core.video

/** Pure-Kotlin policy deciding whether the video surface needs playback restored on resume. */
object VideoRestorePolicy {
    fun needsRestore(
        playerExists: Boolean,
        mediaIdMatches: Boolean,
        hasCurrentItem: Boolean,
        isInPip: Boolean,
        isPlayerIdle: Boolean = false,
        hasPlayerError: Boolean = false,
        hasMediaItem: Boolean = mediaIdMatches,
        isOpeningOrPreparing: Boolean = false
    ): Boolean {
        if (!hasCurrentItem || isInPip || isOpeningOrPreparing) return false
        return !playerExists || !hasMediaItem || !mediaIdMatches || isPlayerIdle || hasPlayerError
    }

    /** Prevents init/idle callbacks from overwriting or deleting a valid saved timestamp with 0ms. */
    fun shouldSavePositionNow(
        isPlayerIdle: Boolean,
        hasPendingResumeCheck: Boolean,
        positionMs: Long,
        existingSavedMs: Long,
        durationMs: Long
    ): Boolean {
        if (isPlayerIdle || hasPendingResumeCheck) return false
        if (durationMs <= 0L && positionMs < VideoResumePolicy.MIN_RESUME_MS) return false
        if (positionMs < VideoResumePolicy.MIN_RESUME_MS && existingSavedMs >= VideoResumePolicy.MIN_RESUME_MS) {
            return false
        }
        return true
    }

    fun shouldShowResumeToastOnReady(autoPlay: Boolean, action: VideoResumeAction): Boolean =
        autoPlay && action == VideoResumeAction.RESUME
}
