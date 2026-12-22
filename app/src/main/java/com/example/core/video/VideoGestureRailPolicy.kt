package com.example.core.video

/** Edge placement for vertical gesture feedback rails (mirrored opposite to drag zone). */
enum class RailSide {
    LEFT,
    RIGHT
}

/**
 * Pure-Kotlin placement and timing policy for video gesture vertical rails:
 * - Brightness drag (left 45%) shows vertical rail on the **RIGHT** edge.
 * - Volume drag (right 45%) shows vertical rail on the **LEFT** edge.
 */
object VideoGestureRailPolicy {
    const val RAIL_HEIGHT_DP = 180
    const val RAIL_WIDTH_DP = 6
    const val HIDE_DELAY_MS = 900L

    fun railSideFor(isBrightness: Boolean): RailSide =
        if (isBrightness) RailSide.RIGHT else RailSide.LEFT

    fun clampFraction(fraction: Float): Float = fraction.coerceIn(0f, 1f)
}
