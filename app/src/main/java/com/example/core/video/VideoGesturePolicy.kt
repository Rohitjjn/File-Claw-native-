package com.example.core.video

import kotlin.math.abs
import kotlin.math.roundToInt

/** Horizontal touch zones controlling brightness, volume, or center tap actions. */
enum class VideoTouchZone {
    BRIGHTNESS,
    CENTER,
    VOLUME
}

/** Result of double-tapping the left or right half of the video surface. */
enum class VideoSeekDirection(val deltaMs: Long, val label: String) {
    SEEK_BACK(-10_000L, "-10s"),
    SEEK_FORWARD(10_000L, "+10s")
}

/**
 * Pure-Kotlin gesture math for the editorial video player:
 * - Left 45% vertical drag -> brightness (`0f..1f`, `0.005f/dp`, hysteresis `0.02f`)
 * - Right 45% vertical drag -> volume (`0..maxVolume`)
 * - Double-tap left/right half -> seek `-10s` / `+10s`
 * - Long-press threshold `400ms` -> `2.0x` pitch-preserved boost
 */
object VideoGesturePolicy {
    const val ZONE_EDGE_FRACTION = 0.45f
    const val BRIGHTNESS_STEP_PER_DP = 0.005f
    const val BRIGHTNESS_HYSTERESIS = 0.02f
    const val VOLUME_DP_PER_STEP = 14f
    const val LONG_PRESS_BOOST_THRESHOLD_MS = 400L

    fun zoneFor(x: Float, y: Float, width: Float, height: Float): VideoTouchZone {
        if (width <= 0f || height <= 0f) return VideoTouchZone.CENTER
        val clampedX = x.coerceIn(0f, width)
        val fraction = clampedX / width
        return when {
            fraction < ZONE_EDGE_FRACTION -> VideoTouchZone.BRIGHTNESS
            fraction > (1f - ZONE_EDGE_FRACTION) -> VideoTouchZone.VOLUME
            else -> VideoTouchZone.CENTER
        }
    }

    /**
     * Maps vertical drag distance (`deltaDp`, positive = dragging upward = brighter)
     * into a clamped `0f..1f` screen brightness value with [BRIGHTNESS_HYSTERESIS].
     */
    fun nextBrightness(current: Float, deltaDp: Float): Float {
        val base = current.coerceIn(0f, 1f)
        val delta = deltaDp * BRIGHTNESS_STEP_PER_DP
        if (abs(delta) < BRIGHTNESS_HYSTERESIS) return base
        return (base + delta).coerceIn(0f, 1f)
    }

    /**
     * Maps vertical drag distance (`deltaDp`, positive = dragging upward = louder)
     * into a clamped integer volume step in `0..maxVolume`.
     */
    fun nextVolumeStep(currentVolume: Int, maxVolume: Int, deltaDp: Float): Int {
        if (maxVolume <= 0) return 0
        val stepDelta = (deltaDp / VOLUME_DP_PER_STEP).roundToInt()
        return (currentVolume + stepDelta).coerceIn(0, maxVolume)
    }

    /** Maps `x` against `width / 2` to determine `-10s` or `+10s` seek direction. */
    fun doubleTapAction(x: Float, width: Float): VideoSeekDirection {
        if (width <= 0f) return VideoSeekDirection.SEEK_FORWARD
        return if (x < width / 2f) {
            VideoSeekDirection.SEEK_BACK
        } else {
            VideoSeekDirection.SEEK_FORWARD
        }
    }

    fun isLongPressBoost(heldDurationMs: Long): Boolean =
        heldDurationMs >= LONG_PRESS_BOOST_THRESHOLD_MS

    fun formatPercent(value: Float): String =
        "${(value.coerceIn(0f, 1f) * 100f).roundToInt()}%"
}
