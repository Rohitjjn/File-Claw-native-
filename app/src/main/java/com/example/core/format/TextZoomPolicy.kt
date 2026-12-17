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

class TextDoubleTapStateMachine(
    initialDocumentKey: String = ""
) {
    data class Snapshot(
        val documentKey: String,
        val isPageFinished: Boolean,
        val initialized: Boolean,
        val currentScale: Float,
        val isAnimating: Boolean
    ) {
        val isReadyForDoubleTap: Boolean
            get() = isPageFinished
    }

    data class ZoomPlan(
        val startScale: Float,
        val targetScale: Float,
        val mode: DoubleTapActionMode
    ) {
        val action: String get() = mode.actionLabel
        val isZoomIn: Boolean get() = targetScale > startScale
    }

    private var documentKey: String = initialDocumentKey
    private var isPageFinished: Boolean = false
    private var initialized: Boolean = false
    private var currentScale: Float = TextZoomPolicy.DEFAULT_ZOOM
    private var isAnimating: Boolean = false

    fun snapshot(): Snapshot = Snapshot(
        documentKey = documentKey,
        isPageFinished = isPageFinished,
        initialized = initialized,
        currentScale = currentScale,
        isAnimating = isAnimating
    )

    fun reset(newDocumentKey: String) {
        documentKey = newDocumentKey
        isPageFinished = false
        initialized = false
        currentScale = TextZoomPolicy.DEFAULT_ZOOM
        isAnimating = false
    }

    fun onPageFinished(initialScale: Float = TextZoomPolicy.DEFAULT_ZOOM) {
        isPageFinished = true
        if (initialScale.isFinite() && initialScale > 0f) {
            currentScale = TextZoomPolicy.coerce(initialScale)
        }
    }

    fun onAnchorSpaceInitialized(initialScale: Float? = null) {
        initialized = true
        if (initialScale != null && initialScale.isFinite() && initialScale > 0f) {
            currentScale = TextZoomPolicy.coerce(initialScale)
        }
    }

    fun onScaleUpdated(scale: Float) {
        if (scale.isFinite() && scale > 0f) {
            currentScale = TextZoomPolicy.coerce(scale)
        }
    }

    fun planDoubleTap(jsViewportScale: Float?): ZoomPlan? {
        if (!isPageFinished) return null
        val mode = if (initialized) {
            DoubleTapActionMode.FOCAL_ZOOM
        } else {
            DoubleTapActionMode.INITIALIZE_THEN_ZOOM
        }
        val start = jsViewportScale
            ?.takeIf { it.isFinite() && it > 0f }
            ?.let(TextZoomPolicy::coerce)
            ?.also { currentScale = it }
            ?: currentScale
        val target = TextZoomPolicy.doubleTapTarget(start).coerceAtMost(TextZoomPolicy.MAX_ZOOM)
        if (!target.isFinite() || target <= 0f || abs(target - start) < 0.01f) return null
        isAnimating = true
        return ZoomPlan(startScale = start, targetScale = target, mode = mode)
    }

    fun completeDoubleTap(committedScale: Float, markInitialized: Boolean = true) {
        isAnimating = false
        if (markInitialized) initialized = true
        if (committedScale.isFinite() && committedScale > 0f) {
            currentScale = TextZoomPolicy.coerce(committedScale)
        }
    }

    fun cancelDoubleTap() {
        isAnimating = false
    }
}

