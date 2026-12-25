package com.example.core.video

/** Pure-Kotlin policy for scrubber tap mapping and release-seek clamping. */
object VideoScrubPolicy {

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
