package com.example.core.format

import kotlin.math.abs

/**
 * Pure zoom bounds and focal-pivot math for Markdown & plain-text WebView readers.
 */
object TextZoomPolicy {

    const val DEFAULT_ZOOM = 1.0f
    const val MIN_ZOOM = 1.0f
    const val MAX_ZOOM = 5.0f
    const val DOUBLE_TAP_ZOOM = 2.5f

    fun coerce(zoom: Float): Float =
        if (zoom.isFinite()) zoom.coerceIn(MIN_ZOOM, MAX_ZOOM) else DEFAULT_ZOOM

    fun doubleTapTarget(zoom: Float): Float =
        if (coerce(zoom) < 1.5f) DOUBLE_TAP_ZOOM else DEFAULT_ZOOM

    fun zoomOutPivot(anchorViewCoord: Float, tapViewCoord: Float, scaleRatio: Float): Float {
        if (!anchorViewCoord.isFinite() || !tapViewCoord.isFinite() || !scaleRatio.isFinite()) {
            return tapViewCoord.takeIf { it.isFinite() } ?: 0f
        }
        val denom = scaleRatio - 1f
        if (abs(denom) < 0.001f) return tapViewCoord
        val pivot = (scaleRatio * anchorViewCoord - tapViewCoord) / denom
        return if (pivot.isFinite()) pivot else tapViewCoord
    }
}
