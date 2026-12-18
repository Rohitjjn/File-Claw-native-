package com.example.ui.preview.pdf

import android.view.GestureDetector
import android.view.MotionEvent
import android.webkit.WebView
import com.example.core.format.PdfDoubleTapStateMachine
import com.example.core.format.PdfZoomPolicy

internal class PdfGestureController(
    private val onReset: () -> Unit
) {
    fun reset() = onReset()
}

/**
 * Installs confirmed single-tap and double-tap gesture detection for PDF preview while
 * leaving the JS `#zoom-layer` transform controller in charge of pinch and pan.
 */
internal fun WebView.installPdfGestureListeners(
    isActive: () -> Boolean = { true },
    onSingleTapConfirmed: (MotionEvent) -> Unit,
    onDoubleTap: (MotionEvent) -> Unit
): PdfGestureController {
    var consumeDoubleTapSequence = false
    val detector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(event: MotionEvent): Boolean = true

        override fun onSingleTapConfirmed(event: MotionEvent): Boolean {
            if (isActive()) onSingleTapConfirmed(event)
            return true
        }

        override fun onDoubleTap(event: MotionEvent): Boolean {
            if (isActive()) {
                consumeDoubleTapSequence = true
                onDoubleTap(event)
            }
            return true
        }
    })
    setOnTouchListener { view, event ->
        detector.onTouchEvent(event)
        if (event.pointerCount > 1) {
            view.parent?.requestDisallowInterceptTouchEvent(true)
            consumeDoubleTapSequence = false
            false
        } else {
            val consume = consumeDoubleTapSequence
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                consumeDoubleTapSequence = false
            }
            consume
        }
    }
    return PdfGestureController {
        consumeDoubleTapSequence = false
        resetPdfDoubleTapState(this)
    }
}

/** Keeps links and page retry controls clickable instead of toggling Focus Mode. */
internal fun WebView.dispatchPdfSingleTapIfNotInteractive(
    event: MotionEvent,
    onTap: () -> Unit,
    isActive: () -> Boolean = { true }
) {
    val density = resources.displayMetrics.density.takeIf { it.isFinite() && it > 0f } ?: 1f
    val x = event.x / density
    val y = event.y / density
    evaluateJavascript(
        "(function(){var node=document.elementFromPoint($x,$y);return !!(node&&node.closest&&node.closest('a[href],button,input,textarea,select,.page-failure'));})()"
    ) { result ->
        if (isActive() && result != "true") {
            onTap()
        }
    }
}

internal fun resetPdfDoubleTapState(webView: WebView) {
    webView.scaleX = 1f
    webView.scaleY = 1f
    if (webView.width > 0 && webView.height > 0) {
        webView.pivotX = webView.width / 2f
        webView.pivotY = webView.height / 2f
    }
}

/**
 * Delegates double-tap focal zoom cleanly to the JS `#zoom-layer` CSS transform controller,
 * gated by [PdfDoubleTapStateMachine] readiness. Zero native zoomBy or PixelCopy overlays.
 */
internal fun WebView.animatePdfDoubleTapZoom(
    event: MotionEvent,
    isActive: () -> Boolean = { true },
    stateMachine: PdfDoubleTapStateMachine? = null,
    onScaleUpdate: (Float) -> Unit = {}
) {
    if (!isActive() || !isAttachedToWindow) return
    if (stateMachine != null && !stateMachine.snapshot().isReadyForDoubleTap) {
        return
    }
    val density = resources.displayMetrics.density.takeIf { it.isFinite() && it > 0f } ?: 1f
    val tapCssX = event.x.toDouble() / density
    val tapCssY = event.y.toDouble() / density

    evaluateJavascript("(function(){return window.pdfZoomState?window.pdfZoomState.scale:1;})()") { rawScale ->
        if (!isActive() || !isAttachedToWindow) return@evaluateJavascript
        val currentScale = rawScale?.toFloatOrNull()?.takeIf { it.isFinite() && it > 0f }
            ?: stateMachine?.snapshot()?.currentScale
            ?: PdfZoomPolicy.DEFAULT_ZOOM
        val plan = if (stateMachine != null) {
            stateMachine.planDoubleTap(currentScale, null, 1f) ?: return@evaluateJavascript
        } else {
            null
        }
        val targetScale = (plan?.targetScale ?: PdfZoomPolicy.doubleTapTarget(currentScale))
            .coerceIn(PdfZoomPolicy.MIN_ZOOM, PdfZoomPolicy.MAX_ZOOM)

        evaluateJavascript(
            "(function(){return window.pdfDoubleTapAt?window.pdfDoubleTapAt($tapCssX,$tapCssY,$targetScale):$currentScale;})()"
        ) { appliedRaw ->
            val committed = appliedRaw?.toFloatOrNull()?.takeIf { it.isFinite() && it > 0f } ?: targetScale
            stateMachine?.completeDoubleTap(committed)
            onScaleUpdate(committed)
        }
    }
}
