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

    /** Maps a tap X coordinate on the progress track to a clamped playback timestamp. */
    fun resolveTapSeekPositionMs(
        tapX: Float,
        trackWidthPx: Float,
        horizontalInsetPx: Float,
        durationMs: Long
    ): Long {
        if (durationMs <= 0L || trackWidthPx <= 0f) return 0L
        val safeInset = horizontalInsetPx.coerceIn(0f, trackWidthPx / 2f)
        val usableWidth = (trackWidthPx - safeInset * 2f).coerceAtLeast(1f)
        val fraction = ((tapX - safeInset) / usableWidth).coerceIn(0f, 1f)
        return (fraction * durationMs.toDouble()).toLong().coerceIn(0L, durationMs)
    }

    /** Clamps the final dragged/tapped position committed on pointer release. */
    fun resolveReleaseSeekTarget(latestDragMs: Long, durationMs: Long): Long {
        if (durationMs <= 0L) return 0L
        return latestDragMs.coerceIn(0L, durationMs)
    }
}
