package com.example.core.video

import java.util.Locale
import kotlin.math.abs

/** Pure-Kotlin policy for pinch-to-zoom clamping, snap-back, and label formatting on the video surface. */
object VideoZoomPolicy {
    const val MIN_ZOOM = 1f
    const val MAX_ZOOM = 4f

    /** Clamps a raw scale factor into `1f..4f` (NaN/non-finite collapses to `1f`). */
    fun clampZoom(raw: Float): Float =
        if (!raw.isFinite()) MIN_ZOOM else raw.coerceIn(MIN_ZOOM, MAX_ZOOM)

    /** Returns true when a pinch zoom level should snap back cleanly to the unzoomed fit (`1f`). */
    fun shouldSnapBackToOne(zoom: Float): Boolean =
        !zoom.isFinite() || zoom <= MIN_ZOOM

    /** Applies a multiplicative pinch factor and clamps the result to `1f..4f`. */
    fun applyZoomDelta(currentZoom: Float, factor: Float): Float {
        if (!factor.isFinite() || factor <= 0f) return clampZoom(currentZoom)
        return clampZoom(clampZoom(currentZoom) * factor)
    }

    /** Formats zoom magnification as `"2.3x"` (1 decimal, dropping `.0` for exact values like `"2x"`). */
    fun formatZoomLabel(zoom: Float): String {
        val clamped = clampZoom(zoom)
        val roundedTenths = (clamped * 10f).toInt() / 10f
        val formatted = String.format(Locale.ENGLISH, "%.1f", clamped)
        val trimmed = if (formatted.endsWith(".0") || abs(clamped - roundedTenths) < 0.001f && formatted.endsWith(".0")) {
            formatted.dropLast(2)
        } else {
            formatted
        }
        return "${trimmed}x"
    }
}
