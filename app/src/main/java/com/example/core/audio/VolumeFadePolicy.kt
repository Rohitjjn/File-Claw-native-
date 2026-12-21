package com.example.core.audio

/**
 * Pure-Kotlin volume ramp math used during audio track switches to avoid abrupt clicks.
 * All emitted levels stay strictly inside `0f..1f`.
 */
object VolumeFadePolicy {
    const val DEFAULT_FADE_DOWN_MS = 120L
    const val DEFAULT_FADE_DOWN_STEPS = 4
    const val DEFAULT_FADE_UP_MS = 200L
    const val DEFAULT_FADE_UP_STEPS = 5

    /** Descending ramp from `1f` down to `0f` over [steps] steps (minimum 2). */
    fun fadeDownSteps(
        durationMs: Long = DEFAULT_FADE_DOWN_MS,
        steps: Int = DEFAULT_FADE_DOWN_STEPS
    ): List<Float> {
        val count = steps.coerceAtLeast(2)
        val safeDuration = durationMs.coerceAtLeast(0L)
        if (safeDuration == 0L) return listOf(0f)
        return List(count) { idx ->
            val fraction = idx.toFloat() / (count - 1).toFloat()
            (1f - fraction).coerceIn(0f, 1f)
        }
    }

    /** Ascending ramp from `0f` up to `1f` over [steps] steps (minimum 2). */
    fun fadeUpSteps(
        durationMs: Long = DEFAULT_FADE_UP_MS,
        steps: Int = DEFAULT_FADE_UP_STEPS
    ): List<Float> {
        val count = steps.coerceAtLeast(2)
        val safeDuration = durationMs.coerceAtLeast(0L)
        if (safeDuration == 0L) return listOf(1f)
        return List(count) { idx ->
            val fraction = idx.toFloat() / (count - 1).toFloat()
            fraction.coerceIn(0f, 1f)
        }
    }

    /** Delay interval between consecutive volume ramp steps. */
    fun stepDelayMs(durationMs: Long, steps: Int): Long {
        val safeSteps = steps.coerceAtLeast(1)
        return (durationMs.coerceAtLeast(0L) / safeSteps.toLong()).coerceAtLeast(1L)
    }
}

/** Pure-Kotlin epoch check preventing in-flight loads from starting after player exit. */
object PlaybackEpochPolicy {
    fun compare(start: Long, current: Long): Boolean = start == current
}
