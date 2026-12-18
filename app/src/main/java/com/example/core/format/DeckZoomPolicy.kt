package com.example.core.format

/**
 * Pure-Kotlin zoom & pan clamp policy for the continuous Compose presentation deck viewer.
 * Enforces `[1.0f, 4.0f]` scale range, `1x <-> 4x` double-tap targets, focal offset calculation,
 * and center-origin viewport pan clamping (`graphicsLayer` translation relative to center).
 */
object DeckZoomPolicy {

    const val MIN_ZOOM = 1.0f
    const val MAX_ZOOM = 4.0f
    const val DOUBLE_TAP_ZOOM = 4.0f
    const val ZOOM_ACTIVE_THRESHOLD = 1.02f

    data class DeckTransformState(
        val scale: Float = MIN_ZOOM,
        val panX: Float = 0f,
        val panY: Float = 0f
    ) {
        val isZoomed: Boolean get() = scale > ZOOM_ACTIVE_THRESHOLD
    }

    fun clampScale(scale: Float): Float =
        if (scale.isFinite()) scale.coerceIn(MIN_ZOOM, MAX_ZOOM) else MIN_ZOOM

    fun doubleTapTargetScale(currentScale: Float): Float =
        if (clampScale(currentScale) >= 1.5f) MIN_ZOOM else DOUBLE_TAP_ZOOM

    fun maxPanForDimension(viewportPx: Float, scale: Float): Float {
        if (!viewportPx.isFinite() || viewportPx <= 0f) return 0f
        val s = clampScale(scale)
        return ((viewportPx * (s - 1f)) / 2f).coerceAtLeast(0f)
    }

    fun clampPan(
        panX: Float,
        panY: Float,
        scale: Float,
        viewportWidthPx: Float,
        viewportHeightPx: Float
    ): Pair<Float, Float> {
        val s = clampScale(scale)
        if (s <= ZOOM_ACTIVE_THRESHOLD) return 0f to 0f
        val maxX = maxPanForDimension(viewportWidthPx, s)
        val maxY = maxPanForDimension(viewportHeightPx, s)
        val safeX = if (panX.isFinite()) panX.coerceIn(-maxX, maxX) else 0f
        val safeY = if (panY.isFinite()) panY.coerceIn(-maxY, maxY) else 0f
        return safeX to safeY
    }

    /**
     * Computes the new clamped state after a double-tap at `(tapX, tapY)` in viewport coordinates.
     * Zooming in keeps the tapped point anchored under the finger; zooming out resets to `(1x, 0, 0)`.
     */
    fun computeDoubleTapState(
        current: DeckTransformState,
        tapX: Float,
        tapY: Float,
        viewportWidthPx: Float,
        viewportHeightPx: Float
    ): DeckTransformState {
        val targetScale = doubleTapTargetScale(current.scale)
        if (targetScale <= ZOOM_ACTIVE_THRESHOLD) {
            return DeckTransformState(scale = MIN_ZOOM, panX = 0f, panY = 0f)
        }
        val centerX = viewportWidthPx / 2f
        val centerY = viewportHeightPx / 2f
        val rawPanX = (centerX - tapX) * (targetScale - 1f)
        val rawPanY = (centerY - tapY) * (targetScale - 1f)
        val (clampedX, clampedY) = clampPan(
            panX = rawPanX,
            panY = rawPanY,
            scale = targetScale,
            viewportWidthPx = viewportWidthPx,
            viewportHeightPx = viewportHeightPx
        )
        return DeckTransformState(scale = targetScale, panX = clampedX, panY = clampedY)
    }

    /**
     * Applies a pinch/pan transform gesture increment anchored at [centroidX], [centroidY]
     * in viewport coordinates, keeping scale within `[MIN_ZOOM, MAX_ZOOM]` and pan clamped.
     */
    fun applyTransformGesture(
        current: DeckTransformState,
        zoomChange: Float,
        panChangeX: Float,
        panChangeY: Float,
        centroidX: Float,
        centroidY: Float,
        viewportWidthPx: Float,
        viewportHeightPx: Float
    ): DeckTransformState {
        val oldScale = clampScale(current.scale)
        val safeZoomChange = if (zoomChange.isFinite() && zoomChange > 0f) zoomChange else 1f
        val newScale = clampScale(oldScale * safeZoomChange)
        if (newScale <= ZOOM_ACTIVE_THRESHOLD) {
            return DeckTransformState(scale = MIN_ZOOM, panX = 0f, panY = 0f)
        }
        val ratio = newScale / oldScale
        val centerX = viewportWidthPx / 2f
        val centerY = viewportHeightPx / 2f
        val safePanX = if (panChangeX.isFinite()) panChangeX else 0f
        val safePanY = if (panChangeY.isFinite()) panChangeY else 0f
        val rawPanX = (current.panX - (centroidX - centerX)) * ratio + (centroidX - centerX) + safePanX
        val rawPanY = (current.panY - (centroidY - centerY)) * ratio + (centroidY - centerY) + safePanY
        val (clampedX, clampedY) = clampPan(
            panX = rawPanX,
            panY = rawPanY,
            scale = newScale,
            viewportWidthPx = viewportWidthPx,
            viewportHeightPx = viewportHeightPx
        )
        return DeckTransformState(scale = newScale, panX = clampedX, panY = clampedY)
    }
}
