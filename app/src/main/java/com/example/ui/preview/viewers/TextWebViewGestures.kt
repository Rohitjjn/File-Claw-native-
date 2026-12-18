package com.example.ui.preview.viewers

import android.view.GestureDetector
import android.view.MotionEvent
import android.webkit.WebView
import com.example.core.format.TextDoubleTapStateMachine
import com.example.core.format.TextZoomPolicy

/**
 * Installs confirmed single-tap (Focus Mode) and smooth #zoom-layer double-tap detection on
 * Markdown and plain-text WebViews without interfering with multi-touch pinch or interactive buttons.
 */
internal fun WebView.installTextGestureListeners(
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

/** Keeps links and code-copy buttons clickable instead of toggling Focus Mode. */
internal fun WebView.dispatchTextSingleTapIfNotInteractive(
    event: MotionEvent,
    onTap: () -> Unit,
    isActive: () -> Boolean = { true }
) {
    val density = resources.displayMetrics.density.takeIf { it.isFinite() && it > 0f } ?: 1f
    val x = event.x / density
    val y = event.y / density
    evaluateJavascript(
        "(function(){var node=document.elementFromPoint($x,$y);return !!(node&&node.closest&&node.closest('a[href],button,input,textarea,select,.copy-btn'));})()"
    ) { result ->
        if (isActive() && result != "true") {
            onTap()
        }
    }
}

/**
 * Delegates double-tap focal zoom cleanly to the JS `#zoom-layer` CSS transform controller,
 * gated by [TextDoubleTapStateMachine] readiness. Zero native zoomBy or PixelCopy overlays.
 */
internal fun WebView.animateTextDoubleTapZoom(
    event: MotionEvent,
    isActive: () -> Boolean = { true },
    stateMachine: TextDoubleTapStateMachine? = null,
    onScaleUpdate: (Float) -> Unit = {}
) {
    if (!isActive() || !isAttachedToWindow) return
    if (stateMachine != null && !stateMachine.snapshot().isReadyForDoubleTap) {
        return
    }
    val density = resources.displayMetrics.density.takeIf { it.isFinite() && it > 0f } ?: 1f
    val tapCssX = event.x.toDouble() / density
    val tapCssY = event.y.toDouble() / density

    evaluateJavascript("(function(){return window.textZoomState?window.textZoomState.scale:1;})()") { rawScale ->
        if (!isActive() || !isAttachedToWindow) return@evaluateJavascript
        val currentScale = rawScale?.toFloatOrNull()?.takeIf { it.isFinite() && it > 0f }
            ?: stateMachine?.snapshot()?.currentScale
            ?: TextZoomPolicy.DEFAULT_ZOOM
        val plan = if (stateMachine != null) {
            stateMachine.planDoubleTap(currentScale) ?: return@evaluateJavascript
        } else {
            null
        }
        val targetScale = (plan?.targetScale ?: TextZoomPolicy.doubleTapTarget(currentScale))
            .coerceIn(TextZoomPolicy.MIN_ZOOM, TextZoomPolicy.MAX_ZOOM)

        evaluateJavascript(
            "(function(){return window.textDoubleTapAt?window.textDoubleTapAt($tapCssX,$tapCssY,$targetScale):$currentScale;})()"
        ) { appliedRaw ->
            val committed = appliedRaw?.toFloatOrNull()?.takeIf { it.isFinite() && it > 0f } ?: targetScale
            stateMachine?.completeDoubleTap(committed)
            onScaleUpdate(committed)
        }
    }
}
