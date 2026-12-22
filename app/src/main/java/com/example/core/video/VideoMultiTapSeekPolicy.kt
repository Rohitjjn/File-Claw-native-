package com.example.core.video

import kotlin.math.abs

/**
 * Pure-Kotlin state machine for cumulative same-side multi-tap seeking.
 *
 * - First tap arms a [TAP_WINDOW_MS] timer; if it expires with `tapCount == 1`, caller toggles controls.
 * - Additional taps on the SAME side within [TAP_WINDOW_MS] accumulate ±[BASE_STEP_MS] up to
 *   [MAX_CUMULATIVE_MS] computed from the **first tap's position**.
 * - Tapping the opposite side resets the count back to 1 on that side.
 */
object VideoMultiTapSeekPolicy {
    const val TAP_WINDOW_MS = 260L
    const val BASE_STEP_MS = 10_000L
    const val MAX_CUMULATIVE_MS = 60_000L

    data class State(
        val side: VideoSeekDirection? = null,
        val tapCount: Int = 0,
        val basePositionMs: Long = 0L,
        val lastTapAtMs: Long = 0L
    )

    data class TapResult(
        val nextState: State,
        val isMultiTapSeek: Boolean,
        val direction: VideoSeekDirection,
        val cumulativeDeltaMs: Long,
        val targetPositionMs: Long,
        val label: String
    )

    fun onTap(
        state: State,
        direction: VideoSeekDirection,
        currentPositionMs: Long,
        nowMs: Long,
        durationMs: Long
    ): TapResult {
        val withinWindow = state.side == direction &&
            state.tapCount > 0 &&
            (nowMs - state.lastTapAtMs) in 0..TAP_WINDOW_MS

        if (!withinWindow) {
            val next = State(
                side = direction,
                tapCount = 1,
                basePositionMs = currentPositionMs.coerceAtLeast(0L),
                lastTapAtMs = nowMs
            )
            return TapResult(
                nextState = next,
                isMultiTapSeek = false,
                direction = direction,
                cumulativeDeltaMs = 0L,
                targetPositionMs = next.basePositionMs,
                label = ""
            )
        }

        val nextCount = state.tapCount + 1
        val seekSteps = (nextCount - 1).coerceAtLeast(1)
        val rawMag = (seekSteps * BASE_STEP_MS).coerceAtMost(MAX_CUMULATIVE_MS)
        val signedDelta = if (direction == VideoSeekDirection.SEEK_BACK) -rawMag else rawMag
        val maxPos = if (durationMs > 0L) durationMs else Long.MAX_VALUE
        val target = (state.basePositionMs + signedDelta).coerceIn(0L, maxPos)
        val next = State(
            side = direction,
            tapCount = nextCount,
            basePositionMs = state.basePositionMs,
            lastTapAtMs = nowMs
        )
        return TapResult(
            nextState = next,
            isMultiTapSeek = true,
            direction = direction,
            cumulativeDeltaMs = signedDelta,
            targetPositionMs = target,
            label = formatDeltaLabel(signedDelta)
        )
    }

    fun shouldToggleControlsOnTimeout(state: State): Boolean = state.tapCount == 1

    fun reset(): State = State()

    fun formatDeltaLabel(signedDeltaMs: Long): String {
        val seconds = (abs(signedDeltaMs) / 1_000L).coerceAtLeast(0L)
        return if (signedDeltaMs < 0L) "-${seconds}s" else "+${seconds}s"
    }
}
