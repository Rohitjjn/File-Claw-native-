package com.example.ui.preview.docx

import android.view.GestureDetector
import android.view.MotionEvent
import android.webkit.WebView
import com.example.core.format.DocxDoubleTapStateMachine
import com.example.core.format.DocxZoomPolicy

/** Detects confirmed taps while leaving JS `#zoom-layer` in control of pinch and pan. */
internal fun WebView.installDocxGestureListeners(
    isActive: () -> Boolean = { true },
    onSingleTapConfirmed: (MotionEvent) -> Unit,
    onDoubleTap: (MotionEvent) -> Unit
) {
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
}

/** A hyperlink tap stays clickable and never toggles the preview's focus mode. */
internal fun WebView.dispatchSingleTapIfNotLink(
    event: MotionEvent,
    onTap: () -> Unit,
    isActive: () -> Boolean = { true },
    onResolved: () -> Unit = {}
) {
    val density = resources.displayMetrics.density.takeIf { it.isFinite() && it > 0f } ?: 1f
    val x = event.x / density
    val y = event.y / density
    evaluateJavascript(
        "(function(){var node=document.elementFromPoint($x,$y);return !!(node&&node.closest&&node.closest('a[href]'));})()"
    ) { result ->
        if (isActive()) {
            if (result != "true") onTap()
            onResolved()
        }
    }
}

/**
 * Delegates double-tap focal zoom cleanly to the JS `#zoom-layer` CSS transform controller,
 * gated by [DocxDoubleTapStateMachine] readiness. Zero native zoomBy or PixelCopy overlays.
 */
internal fun WebView.animateDocxDoubleTapZoom(
    event: MotionEvent,
    isActive: () -> Boolean = { true },
    stateMachine: DocxDoubleTapStateMachine? = null,
    onScaleUpdate: (Float) -> Unit = {}
) {
    if (!isActive() || !isAttachedToWindow) return
    if (stateMachine != null && !stateMachine.snapshot().isReadyForDoubleTap) {
        return
    }
    val density = resources.displayMetrics.density.takeIf { it.isFinite() && it > 0f } ?: 1f
    val tapCssX = event.x.toDouble() / density
    val tapCssY = event.y.toDouble() / density

    evaluateJavascript("(function(){return window.DocxViewer&&window.DocxViewer.getState?window.DocxViewer.getState().zoom:1;})()") { rawScale ->
        if (!isActive() || !isAttachedToWindow) return@evaluateJavascript
        val currentScale = rawScale?.toFloatOrNull()?.takeIf { it.isFinite() && it > 0f }
            ?: stateMachine?.snapshot()?.currentRelativeZoom
            ?: DocxZoomPolicy.DEFAULT_ZOOM
        val plan = if (stateMachine != null) {
            stateMachine.planDoubleTap(currentScale) ?: return@evaluateJavascript
        } else {
            null
        }
        val targetZoom = (plan?.targetRelativeZoom ?: DocxZoomPolicy.doubleTapTarget(currentScale))
            .coerceIn(1.0f, DocxZoomPolicy.MAX_ZOOM)

        evaluateJavascript(
            "(function(){return window.DocxViewer&&window.DocxViewer.doubleTapAt?window.DocxViewer.doubleTapAt($tapCssX,$tapCssY,$targetZoom):$currentScale;})()"
        ) { appliedRaw ->
            val committed = appliedRaw?.toFloatOrNull()?.takeIf { it.isFinite() && it > 0f } ?: targetZoom
            stateMachine?.completeDoubleTap(committed)
            onScaleUpdate(committed)
        }
    }
}
