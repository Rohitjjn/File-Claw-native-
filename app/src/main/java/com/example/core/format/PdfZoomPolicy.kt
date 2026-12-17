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

enum class DoubleTapActionMode(val actionLabel: String) {
    INITIALIZE_THEN_ZOOM("initialize-then-zoom"),
    FOCAL_ZOOM("focal-zoom")
}

/**
 * Pure-Kotlin state machine synchronizing PDF WebView readiness, anchor-space initialization,
 * viewport scale, and document-swap resets so the very first double-tap always resolves a valid
 * focal zoom transition without layout-reflow jumps or pinch collisions.
 */
class PdfDoubleTapStateMachine(
    initialDocumentKey: String = ""
) {
    data class Snapshot(
        val documentKey: String,
        val isPageFinished: Boolean,
        val isDocumentLoaded: Boolean,
        val initialized: Boolean,
        val currentScale: Float,
        val isAnimating: Boolean
    ) {
        val isReadyForDoubleTap: Boolean
            get() = isPageFinished || isDocumentLoaded
    }

    data class ZoomPlan(
        val startScale: Float,
        val targetScale: Float,
        val mode: DoubleTapActionMode = DoubleTapActionMode.FOCAL_ZOOM
    ) {
        val action: String get() = mode.actionLabel
        val isZoomIn: Boolean get() = targetScale > startScale
        val ratio: Float get() = targetScale / startScale
    }

    private var documentKey: String = initialDocumentKey
    private var isPageFinished: Boolean = false
    private var isDocumentLoaded: Boolean = false
    private var initialized: Boolean = false
    private var currentScale: Float = PdfZoomPolicy.DEFAULT_ZOOM
    private var isAnimating: Boolean = false

    fun snapshot(): Snapshot = Snapshot(
        documentKey = documentKey,
        isPageFinished = isPageFinished,
        isDocumentLoaded = isDocumentLoaded,
        initialized = initialized,
        currentScale = currentScale,
        isAnimating = isAnimating
    )

    fun reset(newDocumentKey: String) {
        documentKey = newDocumentKey
        isPageFinished = false
        isDocumentLoaded = false
        initialized = false
        currentScale = PdfZoomPolicy.DEFAULT_ZOOM
        isAnimating = false
    }

    fun onPageFinished(initialScale: Float = PdfZoomPolicy.DEFAULT_ZOOM) {
        isPageFinished = true
        val normalized = normalizeScale(initialScale)
        if (normalized != null) {
            currentScale = normalized
        }
    }

    fun onDocumentLoaded() {
        isDocumentLoaded = true
    }

    fun onAnchorSpaceInitialized(initialScale: Float? = null) {
        initialized = true
        normalizeScale(initialScale)?.let { currentScale = it }
    }

    fun onScaleUpdated(scale: Float) {
        val normalized = normalizeScale(scale) ?: return
        currentScale = normalized
    }

    /**
     * Resolves the best current viewport scale from JS `visualViewport.scale` or native
     * `WebView.scale / density`, falling back to the tracked [currentScale].
     */
    fun resolveGestureScale(
        jsViewportScale: Float?,
        nativeWebViewScale: Float?,
        displayDensity: Float
    ): Float {
        normalizeScale(jsViewportScale)?.let {
            currentScale = it
            return it
        }
        val safeDensity = if (displayDensity.isFinite() && displayDensity > 0f) displayDensity else 1f
        val derivedNative = if (nativeWebViewScale != null && nativeWebViewScale.isFinite() && nativeWebViewScale > 0f) {
            nativeWebViewScale / safeDensity
        } else {
            null
        }
        normalizeScale(derivedNative)?.let {
            currentScale = it
            return it
        }
        return currentScale
    }

    fun planDoubleTap(
        jsViewportScale: Float?,
        nativeWebViewScale: Float?,
        displayDensity: Float
    ): ZoomPlan? {
        if (!isPageFinished && !isDocumentLoaded) return null
        val mode = if (initialized) {
            DoubleTapActionMode.FOCAL_ZOOM
        } else {
            DoubleTapActionMode.INITIALIZE_THEN_ZOOM
        }
        val start = resolveGestureScale(jsViewportScale, nativeWebViewScale, displayDensity)
        val target = PdfZoomPolicy.doubleTapTarget(start).coerceAtMost(PdfZoomPolicy.MAX_ZOOM)
        if (!target.isFinite() || target <= 0f || abs(target - start) < 0.01f) return null
        isAnimating = true
        return ZoomPlan(startScale = start, targetScale = target, mode = mode)
    }

    fun completeDoubleTap(committedScale: Float, markInitialized: Boolean = true) {
        isAnimating = false
        if (markInitialized) initialized = true
        normalizeScale(committedScale)?.let { currentScale = it }
    }

    fun cancelDoubleTap() {
        isAnimating = false
    }

    private fun normalizeScale(raw: Float?): Float? {
        if (raw == null || !raw.isFinite() || raw <= 0f) return null
        return PdfZoomPolicy.coerce(raw)
    }

    companion object {
        const val STALE_METRIC_VIEWPORT_RATIO = 0.40

        fun isStaleMetricDelta(deltaPx: Double, viewportHeightCss: Double): Boolean {
            if (!deltaPx.isFinite() || !viewportHeightCss.isFinite() || viewportHeightCss <= 0.0) {
                return false
            }
            return abs(deltaPx) > viewportHeightCss * STALE_METRIC_VIEWPORT_RATIO
        }
    }
}


