package com.example.core.video

/** Pure-Kotlin policy deciding whether the video surface needs playback restored on resume. */
object VideoRestorePolicy {
    fun needsRestore(
        playerExists: Boolean,
        mediaIdMatches: Boolean,
        hasCurrentItem: Boolean,
        isInPip: Boolean
    ): Boolean {
        if (!hasCurrentItem || isInPip) return false
        return !playerExists || !mediaIdMatches
    }
}
