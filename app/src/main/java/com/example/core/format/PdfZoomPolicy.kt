package com.example.core.format

import kotlin.math.abs

/**
 * Zoom policy and focal-pivot math for the PDF preview engine.
 *
 * Native Android WebView page-scale bounds align with `search.html`'s viewport
 * (`minimum-scale=1, maximum-scale=8`) and crisp tile re-rasterization cap (`8x`).
 */
object PdfZoomPolicy {

    const val DEFAULT_ZOOM = 1.0f
    const val MIN_ZOOM = 1.0f
    const val MAX_ZOOM = 8.0f
    const val DOUBLE_TAP_ZOOM = 4.0f

    fun coerce(zoom: Float): Float =
        if (zoom.isFinite()) zoom.coerceIn(MIN_ZOOM, MAX_ZOOM) else DEFAULT_ZOOM

    /** Double-tap alternates cleanly between fit-width (100%) and 400% reading magnification. */
    fun doubleTapTarget(zoom: Float): Float =
        if (coerce(zoom) < 1.5f) DOUBLE_TAP_ZOOM else DEFAULT_ZOOM

    /**
     * Computes the RenderNode pivot so a zoom-out animation from `scaleRatio` down to `1.0`
     * starts with `anchorViewCoord` visually under `tapViewCoord` and lands seamlessly on `anchorViewCoord`.
     */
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
