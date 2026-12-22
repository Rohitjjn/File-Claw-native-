package com.example.core.video

/** Pure-Kotlin policy throttling keyframe preview seeks during slider scrubbing. */
object VideoScrubPolicy {
    const val SCRUB_PREVIEW_INTERVAL_MS = 300L
    const val MIN_PREVIEW_JUMP_MS = 1_000L

    fun shouldPreviewSeek(
        nowMs: Long,
        lastPreviewAtMs: Long,
        targetPositionMs: Long,
        lastPreviewPositionMs: Long
    ): Boolean {
        val jump = kotlin.math.abs(targetPositionMs - lastPreviewPositionMs)
        if (jump < MIN_PREVIEW_JUMP_MS) return false
        return (nowMs - lastPreviewAtMs) >= SCRUB_PREVIEW_INTERVAL_MS
    }
}
