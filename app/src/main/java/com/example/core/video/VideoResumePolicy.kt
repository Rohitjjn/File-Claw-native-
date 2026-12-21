package com.example.core.video

/** Outcome when deciding whether to resume a previously played video file. */
enum class VideoResumeAction {
    START_OVER,
    RESUME,
    END_NEAR
}

/**
 * Pure-Kotlin resume decision, save cadence, and bounded LRU trim policy (`<= 256` entries).
 */
object VideoResumePolicy {
    const val PREFS_NAME = "video_resume_prefs"
    const val MIN_RESUME_MS = 5_000L
    const val MAX_RESUME_FRACTION = 0.92
    const val SAVE_INTERVAL_MS = 5_000L
    const val MAX_ENTRIES = 256

    fun decideResume(savedMs: Long, durationMs: Long): VideoResumeAction {
        if (savedMs < MIN_RESUME_MS || durationMs <= 0L) return VideoResumeAction.START_OVER
        val endThreshold = (durationMs.toDouble() * MAX_RESUME_FRACTION).toLong()
        return when {
            savedMs > endThreshold -> VideoResumeAction.END_NEAR
            else -> VideoResumeAction.RESUME
        }
    }

    fun shouldSavePeriodic(lastSavedAtMs: Long, nowMs: Long, isPlaying: Boolean): Boolean {
        if (!isPlaying) return false
        return (nowMs - lastSavedAtMs) >= SAVE_INTERVAL_MS
    }

    /** Returns keys to evict (oldest first) so the store holds at most [maxEntries] items. */
    fun keysToEvict(orderedKeysOldestFirst: List<String>, maxEntries: Int = MAX_ENTRIES): List<String> {
        val cap = maxEntries.coerceAtLeast(1)
        val excess = orderedKeysOldestFirst.size - cap
        return if (excess <= 0) emptyList() else orderedKeysOldestFirst.take(excess)
    }

    /** Formats milliseconds as `mm:ss` (or `h:mm:ss` for >= 1 hour). */
    fun formatTimestamp(ms: Long): String {
        val totalSeconds = (ms.coerceAtLeast(0L) / 1000L)
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            String.format(java.util.Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(java.util.Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    fun resumeToastMessage(positionMs: Long): String =
        "Resumed at ${formatTimestamp(positionMs)}"
}
