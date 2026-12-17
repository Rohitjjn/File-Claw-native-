package com.example.core.format

/**
 * Zoom policy for the DOCX preview engine.
 *
 * Native Android WebView page-scale bounds. Viewport metadata and Chromium
 * own pinch, double-tap, and panning; this policy only sanitizes reported scale.
 * Values are relative factors (0.50 - 10.00), with 1.0 as the initial scale.
 */
object DocxZoomPolicy {

    const val DEFAULT_ZOOM = 1.00f
    const val MIN_ZOOM = 0.50f
    const val MAX_ZOOM = 10.00f
    fun coerce(zoom: Float): Float =
        if (zoom.isFinite()) zoom.coerceIn(MIN_ZOOM, MAX_ZOOM) else DEFAULT_ZOOM

    /** Convert native WebView scale to zoom relative to the document's initial fit width. */
    fun fromWebViewScale(scale: Float, density: Float, fitScale: Float = 1f): Float =
        if (scale.isFinite() && density.isFinite() && density > 0f && fitScale.isFinite() && fitScale > 0f) {
            coerce((scale / density) / fitScale)
        } else {
            DEFAULT_ZOOM
        }

    fun fromPercent(percent: Int): Float = coerce(percent / 100f)

    /** Double-tap alternates between fit width and a 400% reading step. */
    fun doubleTapTarget(zoom: Float): Float = if (coerce(zoom) < 1.5f) 4.0f else DEFAULT_ZOOM

    fun toPercent(zoom: Float): Int = Math.round(coerce(zoom) * 100f)

    /** Default display zoom percent. */
    fun defaultPercent(): Int = 100
}

class DocxDoubleTapStateMachine(
    initialDocumentKey: String = ""
) {
    data class Snapshot(
        val documentKey: String,
        val isPageFinished: Boolean,
        val isDocumentLoaded: Boolean,
        val initialized: Boolean,
        val currentRelativeZoom: Float,
        val isAnimating: Boolean
    ) {
        val isReadyForDoubleTap: Boolean
            get() = isPageFinished || isDocumentLoaded
    }

    data class ZoomPlan(
        val startRelativeZoom: Float,
        val targetRelativeZoom: Float,
        val mode: DoubleTapActionMode
    ) {
        val action: String get() = mode.actionLabel
        val isZoomIn: Boolean get() = targetRelativeZoom > startRelativeZoom
    }

    private var documentKey: String = initialDocumentKey
    private var isPageFinished: Boolean = false
    private var isDocumentLoaded: Boolean = false
    private var initialized: Boolean = false
    private var currentRelativeZoom: Float = DocxZoomPolicy.DEFAULT_ZOOM
    private var isAnimating: Boolean = false

    fun snapshot(): Snapshot = Snapshot(
        documentKey = documentKey,
        isPageFinished = isPageFinished,
        isDocumentLoaded = isDocumentLoaded,
        initialized = initialized,
        currentRelativeZoom = currentRelativeZoom,
        isAnimating = isAnimating
    )

    fun reset(newDocumentKey: String) {
        documentKey = newDocumentKey
        isPageFinished = false
        isDocumentLoaded = false
        initialized = false
        currentRelativeZoom = DocxZoomPolicy.DEFAULT_ZOOM
        isAnimating = false
    }

    fun onPageFinished() {
        isPageFinished = true
    }

    fun onDocumentLoaded(initialRelativeZoom: Float = DocxZoomPolicy.DEFAULT_ZOOM) {
        isDocumentLoaded = true
        if (initialRelativeZoom.isFinite() && initialRelativeZoom > 0f) {
            currentRelativeZoom = DocxZoomPolicy.coerce(initialRelativeZoom)
        }
    }

    fun onAnchorSpaceInitialized() {
        initialized = true
    }

    fun onScaleUpdated(relativeZoom: Float) {
        if (relativeZoom.isFinite() && relativeZoom > 0f) {
            currentRelativeZoom = DocxZoomPolicy.coerce(relativeZoom)
        }
    }

    fun planDoubleTap(currentRelativeZoomInput: Float?): ZoomPlan? {
        if (!isPageFinished && !isDocumentLoaded) return null
        val mode = if (initialized) {
            DoubleTapActionMode.FOCAL_ZOOM
        } else {
            DoubleTapActionMode.INITIALIZE_THEN_ZOOM
        }
        val start = currentRelativeZoomInput
            ?.takeIf { it.isFinite() && it > 0f }
            ?.let(DocxZoomPolicy::coerce)
            ?.also { currentRelativeZoom = it }
            ?: currentRelativeZoom
        val target = DocxZoomPolicy.doubleTapTarget(start).coerceAtMost(DocxZoomPolicy.MAX_ZOOM)
        if (!target.isFinite() || target <= 0f || kotlin.math.abs(target - start) < 0.01f) return null
        isAnimating = true
        return ZoomPlan(startRelativeZoom = start, targetRelativeZoom = target, mode = mode)
    }

    fun completeDoubleTap(committedRelativeZoom: Float, markInitialized: Boolean = true) {
        isAnimating = false
        if (markInitialized) initialized = true
        if (committedRelativeZoom.isFinite() && committedRelativeZoom > 0f) {
            currentRelativeZoom = DocxZoomPolicy.coerce(committedRelativeZoom)
        }
    }

    fun cancelDoubleTap() {
        isAnimating = false
    }
}

