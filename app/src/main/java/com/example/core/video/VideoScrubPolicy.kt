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

    const val PREVIEW_THROTTLE_MS = 100L
    const val HORIZONTAL_SEEK_FULL_WIDTH_MS = 90_000L

    /** Returns true when enough time elapsed to emit another live preview seek. */
    fun shouldEmitPreviewSeek(lastPreviewAtMs: Long, nowMs: Long): Boolean =
        lastPreviewAtMs <= 0L || (nowMs - lastPreviewAtMs) >= PREVIEW_THROTTLE_MS

    /** Maps a horizontal drag delta across the player surface to a clamped seek timestamp. */
    fun resolveHorizontalSeekMs(
        startPosMs: Long,
        deltaX: Float,
        widthPx: Float,
        durationMs: Long
    ): Long {
        if (durationMs <= 0L || widthPx <= 0f) return 0L
        val deltaMs = ((deltaX / widthPx).toDouble() * HORIZONTAL_SEEK_FULL_WIDTH_MS.toDouble()).toLong()
        return (startPosMs + deltaMs).coerceIn(0L, durationMs)
    }

    /** Formats a signed seek offset such as `+12s` or `-0:15` for the horizontal seek pill. */
    fun formatSeekDeltaLabel(deltaMs: Long): String {
        val sign = if (deltaMs >= 0L) "+" else "-"
        val totalSeconds = kotlin.math.abs(deltaMs) / 1000L
        val minutes = totalSeconds / 60L
        val seconds = totalSeconds % 60L
        return if (minutes > 0L) {
            "$sign$minutes:${seconds.toString().padStart(2, '0')}"
        } else {
            "$sign${seconds}s"
        }
    }

    /** Clamps the final dragged/tapped position committed on pointer release. */
    fun resolveReleaseSeekTarget(latestDragMs: Long, durationMs: Long): Long {
        if (durationMs <= 0L) return 0L
        return latestDragMs.coerceIn(0L, durationMs)
    }
}
