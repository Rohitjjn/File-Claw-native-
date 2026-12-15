package com.example.ui.preview.pdf

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Rect
import android.graphics.drawable.BitmapDrawable
import android.os.Handler
import android.os.Looper
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.PixelCopy
import android.view.ViewGroup
import android.view.Window
import android.view.animation.PathInterpolator
import android.webkit.WebView
import com.example.core.format.PdfDoubleTapStateMachine
import com.example.core.format.PdfZoomPolicy
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import org.json.JSONObject
import org.json.JSONTokener

internal class PdfGestureController(
    private val onReset: () -> Unit
) {
    fun reset() = onReset()
}

/**
 * Installs confirmed single-tap and double-tap gesture detection for PDF preview while
 * leaving Chromium in control of scrolling and multi-touch pinch zooming.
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
    setOnTouchListener { _, event ->
        detector.onTouchEvent(event)
        if (event.pointerCount > 1) {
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
    val density = resources.displayMetrics.density
    val x = event.x.toString()
    val y = event.y.toString()
    evaluateJavascript(
        "(function(){var v=window.visualViewport,scale=v&&v.scale>0?v.scale:1;var node=document.elementFromPoint($x/($density*scale),$y/($density*scale));return !!(node&&node.closest&&node.closest('a[href],button,input,textarea,select,.page-failure'));})()"
    ) { result ->
        if (isActive() && result != "true") {
            onTap()
        }
    }
}

private val activePdfZoomAnimations = WeakHashMap<WebView, ValueAnimator>()
private val activePdfOverlayCleanups = WeakHashMap<WebView, () -> Unit>()
private val activePdfZoomSessions = WeakHashMap<WebView, AtomicInteger>()
private val pdfOverlayHandler = Handler(Looper.getMainLooper())

private tailrec fun Context.findPdfHostWindow(): Window? = when (this) {
    is Activity -> window
    is ContextWrapper -> baseContext.findPdfHostWindow()
    else -> null
}

private fun capturePdfWindowPixelCopyOverlay(
    webView: WebView,
    isSessionValid: () -> Boolean,
    onReady: ((() -> Unit)?) -> Unit
) {
    val parentGroup = webView.parent as? ViewGroup
    val parentOverlay = parentGroup?.overlay
    val window = webView.context.findPdfHostWindow()
    if (parentGroup == null || parentOverlay == null || window == null ||
        webView.width <= 0 || webView.height <= 0 || !webView.isAttachedToWindow
    ) {
        onReady(null)
        return
    }
    val parentLoc = IntArray(2)
    parentGroup.getLocationInWindow(parentLoc)
    val decor = window.decorView
    val decorW = decor.width
    val decorH = decor.height
    val cropLeft = (parentLoc[0] + webView.left).coerceIn(0, decorW)
    val cropTop = (parentLoc[1] + webView.top).coerceIn(0, decorH)
    val cropRight = (parentLoc[0] + webView.right).coerceIn(cropLeft, decorW)
    val cropBottom = (parentLoc[1] + webView.bottom).coerceIn(cropTop, decorH)
    val cropW = cropRight - cropLeft
    val cropH = cropBottom - cropTop
    if (cropW <= 0 || cropH <= 0) {
        onReady(null)
        return
    }
    val downscale = if (cropW.toLong() * cropH.toLong() * 4L > 32_000_000L) 0.5f else 1f
    val bmpW = (cropW * downscale).toInt().coerceAtLeast(1)
    val bmpH = (cropH * downscale).toInt().coerceAtLeast(1)
    val bitmap = runCatching {
        Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
    }.getOrNull()
    if (bitmap == null) {
        onReady(null)
        return
    }
    val srcRect = Rect(cropLeft, cropTop, cropRight, cropBottom)
    val requested = runCatching {
        PixelCopy.request(
            window,
            srcRect,
            bitmap,
            { copyResult ->
                if (copyResult != PixelCopy.SUCCESS || !isSessionValid() || !webView.isAttachedToWindow) {
                    if (!bitmap.isRecycled) bitmap.recycle()
                    onReady(null)
                    return@request
                }
                val handoffDrawable = BitmapDrawable(webView.resources, bitmap).apply {
                    setBounds(
                        cropLeft - parentLoc[0],
                        cropTop - parentLoc[1],
                        cropRight - parentLoc[0],
                        cropBottom - parentLoc[1]
                    )
                }
                var handoffCleaned = false
                var handoffTimeout: Runnable? = null
                fun clearHandoffOverlay() {
                    if (handoffCleaned) return
                    handoffCleaned = true
                    handoffTimeout?.let(pdfOverlayHandler::removeCallbacks)
                    activePdfOverlayCleanups.remove(webView)
                    runCatching { parentOverlay.remove(handoffDrawable) }
                    if (!bitmap.isRecycled) bitmap.recycle()
                }
                parentOverlay.add(handoffDrawable)
                activePdfOverlayCleanups[webView] = ::clearHandoffOverlay
                val fallback = Runnable { clearHandoffOverlay() }
                handoffTimeout = fallback
                pdfOverlayHandler.postDelayed(fallback, 750L)
                onReady(::clearHandoffOverlay)
            },
            pdfOverlayHandler
        )
    }.isSuccess
    if (!requested) {
        if (!bitmap.isRecycled) bitmap.recycle()
        onReady(null)
    }
}

internal fun resetPdfDoubleTapState(webView: WebView) {
    activePdfZoomSessions[webView]?.incrementAndGet()
    activePdfZoomAnimations.remove(webView)?.cancel()
    activePdfOverlayCleanups.remove(webView)?.invoke()
    webView.scaleX = 1f
    webView.scaleY = 1f
    if (webView.width > 0 && webView.height > 0) {
        webView.pivotX = webView.width / 2f
        webView.pivotY = webView.height / 2f
    }
}

/**
 * Smooth 60fps double-tap zoom matching the DOCX reader: GPU RenderNode animation with
 * PixelCopy visual handoff into native Chromium zoomBy() + `.zoom-anchor-space` focal pinning
 * against `#pdf-scroller` / `#pdf-document`, keeping the tapped point pinned under the finger.
 */
internal fun WebView.animatePdfDoubleTapZoom(
    event: MotionEvent,
    isActive: () -> Boolean = { true },
    stateMachine: PdfDoubleTapStateMachine? = null
) {
    val webView = this
    val sessionCounter = activePdfZoomSessions.getOrPut(webView) { AtomicInteger(0) }
    val sessionId = sessionCounter.incrementAndGet()
    activePdfZoomAnimations.remove(webView)?.cancel()
    activePdfOverlayCleanups.remove(webView)?.invoke()

    fun isSessionValid(): Boolean =
        isActive() && webView.isAttachedToWindow && sessionCounter.get() == sessionId

    val density = resources.displayMetrics.density.takeIf { it.isFinite() && it > 0f } ?: 1f
    val tapX = event.x.toDouble()
    val tapY = event.y.toDouble()

    if (stateMachine != null && !stateMachine.snapshot().isReadyForDoubleTap && webView.progress >= 100) {
        @Suppress("DEPRECATION")
        val initialCssScale = (webView.scale / density).takeIf { it.isFinite() && it > 0f } ?: PdfZoomPolicy.DEFAULT_ZOOM
        stateMachine.onPageFinished(initialCssScale)
    }

    fun parseMetrics(result: String?): JSONObject? = runCatching {
        JSONObject(JSONTokener(result).nextValue().toString())
    }.getOrNull()

    fun fallbackMetrics(): JSONObject {
        @Suppress("DEPRECATION")
        val nativeScale = webView.scale
        val resolvedScale = stateMachine?.resolveGestureScale(null, nativeScale, density)
            ?: (nativeScale / density).takeIf { it.isFinite() && it > 0f }?.let(PdfZoomPolicy::coerce)
            ?: PdfZoomPolicy.DEFAULT_ZOOM
        return JSONObject().apply {
            put("scale", resolvedScale.toDouble())
            put("anchorX", tapX / (density * resolvedScale))
            put("anchorY", tapY / (density * resolvedScale))
        }
    }

    fun metricsScript(): String =
        "(function(){var s=document.getElementById('pdf-scroller'),d=document.getElementById('pdf-document'),v=window.visualViewport,scale=v&&v.scale>0?v.scale:1,r=d&&d.getBoundingClientRect(),sr=s&&s.getBoundingClientRect();if(s&&d&&v&&r&&sr){return JSON.stringify({scale:scale,anchorX:$tapX/($density*scale)+v.offsetLeft-(r.left-sr.left),anchorY:$tapY/($density*scale)+v.offsetTop-(r.top-sr.top)});}var pageLeft=v?v.pageLeft:(window.scrollX||0),pageTop=v?v.pageTop:(window.scrollY||0);return JSON.stringify({scale:scale,anchorX:pageLeft+$tapX/($density*scale),anchorY:pageTop+$tapY/($density*scale)});})()"

    fun launchScaleAnimator(
        startDesiredScale: Float,
        endDesiredScale: Float,
        renderDenominator: Float,
        pivotXValue: Float,
        pivotYValue: Float,
        onEnd: () -> Unit
    ) {
        if (!isSessionValid()) {
            stateMachine?.cancelDoubleTap()
            return
        }
        pivotX = pivotXValue
        pivotY = pivotYValue
        val startRenderScale = (startDesiredScale / renderDenominator).coerceAtLeast(0.01f)
        scaleX = startRenderScale
        scaleY = startRenderScale
        var wasCancelled = false
        val animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 260L
            interpolator = PathInterpolator(0.25f, 0.1f, 0.25f, 1.0f)
            addUpdateListener { valueAnimator ->
                if (!isSessionValid()) {
                    cancel()
                    return@addUpdateListener
                }
                val fraction = valueAnimator.animatedValue as Float
                val desiredScale = startDesiredScale + (endDesiredScale - startDesiredScale) * fraction
                val renderScale = desiredScale / renderDenominator
                if (renderScale.isFinite() && renderScale > 0f && abs(renderScale - scaleX) > 0.0001f) {
                    scaleX = renderScale
                    scaleY = renderScale
                }
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    activePdfZoomAnimations.remove(this@animatePdfDoubleTapZoom)
                    if (wasCancelled) return
                    onEnd()
                }

                override fun onAnimationCancel(animation: Animator) {
                    wasCancelled = true
                    stateMachine?.cancelDoubleTap()
                    activePdfZoomAnimations.remove(this@animatePdfDoubleTapZoom)
                    activePdfOverlayCleanups.remove(this@animatePdfDoubleTapZoom)?.invoke()
                    scaleX = 1f
                    scaleY = 1f
                    pivotX = width / 2f
                    pivotY = height / 2f
                    evaluateJavascript("window.__pdfZoomSettling=false;", null)
                }
            })
        }
        activePdfZoomAnimations[this@animatePdfDoubleTapZoom] = animator
        animator.start()
    }

    fun startZoom(metrics: JSONObject) {
        if (!isSessionValid()) return
        val jsScale = metrics.optDouble("scale", Double.NaN).toFloat()
            .takeIf { it.isFinite() && it > 0f }
        @Suppress("DEPRECATION")
        val nativeScale = webView.scale
        val plan = stateMachine?.planDoubleTap(jsScale, nativeScale, density)
        val current = plan?.startScale
            ?: stateMachine?.resolveGestureScale(jsScale, nativeScale, density)
            ?: jsScale?.let(PdfZoomPolicy::coerce)
            ?: PdfZoomPolicy.DEFAULT_ZOOM
        val target = plan?.targetScale
            ?: PdfZoomPolicy.doubleTapTarget(current).coerceAtMost(PdfZoomPolicy.MAX_ZOOM)
        if (!target.isFinite() || target <= 0f || abs(target - current) < 0.01f) {
            stateMachine?.cancelDoubleTap()
            return
        }

        val anchorX = metrics.optDouble("anchorX", tapX / (density * current))
        val anchorY = metrics.optDouble("anchorY", tapY / (density * current))
        val zoomingIn = target > current

        if (zoomingIn) {
            launchScaleAnimator(
                startDesiredScale = current,
                endDesiredScale = target,
                renderDenominator = current,
                pivotXValue = tapX.toFloat(),
                pivotYValue = tapY.toFloat()
            ) {
                if (!isSessionValid()) return@launchScaleAnimator
                capturePdfWindowPixelCopyOverlay(webView, ::isSessionValid) { clearOverlay ->
                    if (!isSessionValid()) {
                        clearOverlay?.invoke()
                        return@capturePdfWindowPixelCopyOverlay
                    }
                    scaleX = 1f
                    scaleY = 1f
                    pivotX = width / 2f
                    pivotY = height / 2f
                    zoomBy(target / current)
                    var retriedZoomBy = false

                    evaluateJavascript(
                        "(function(){window.__pdfZoomSettling=true;var s=document.getElementById('pdf-scroller'),d=document.getElementById('pdf-document'),v=window.visualViewport;if(!v){window.__pdfZoomSettling=false;return;}if(s&&d){if(!s.classList.contains('zoom-anchor-space')){var b=d.getBoundingClientRect();s.classList.add('zoom-anchor-space');void s.offsetWidth;var a=d.getBoundingClientRect();s.scrollLeft=Math.max(0,s.scrollLeft+(a.left-b.left));s.scrollTop=Math.max(0,s.scrollTop+(a.top-b.top));}var stable=0,tries=0;function settle(){var r=d.getBoundingClientRect(),sr=s.getBoundingClientRect(),scale=v.scale>0?v.scale:1,x=$tapX/($density*scale)+v.offsetLeft-(r.left-sr.left),y=$tapY/($density*scale)+v.offsetTop-(r.top-sr.top),dx=$anchorX-x,dy=$anchorY-y;if(Math.abs(scale-$target)>Math.max(0.05,$target*0.03)){stable=0;}else if(Math.abs(dx)>0.5||Math.abs(dy)>0.5){s.scrollLeft+=dx;s.scrollTop+=dy;stable=0;}else{stable++;}if(stable<3&&tries++<40){requestAnimationFrame(settle);return;}window.__pdfZoomSettling=false;}requestAnimationFrame(settle);}else{var stable2=0,tries2=0;function settleWin(){var scale=v.scale>0?v.scale:1,curX=v.pageLeft+$tapX/($density*scale),curY=v.pageTop+$tapY/($density*scale),dx=$anchorX-curX,dy=$anchorY-curY;if(Math.abs(scale-$target)>Math.max(0.05,$target*0.03)){stable2=0;}else if(Math.abs(dx)>0.5||Math.abs(dy)>0.5){window.scrollBy({left:dx,top:dy,behavior:'instant'});stable2=0;}else{stable2++;}if(stable2<3&&tries2++<40){requestAnimationFrame(settleWin);return;}window.__pdfZoomSettling=false;}requestAnimationFrame(settleWin);}})()",
                        null
                    )

                    var visualRequestId = 0L
                    fun awaitSettle(attempt: Int) {
                        if (!isSessionValid()) {
                            clearOverlay?.invoke()
                            stateMachine?.cancelDoubleTap()
                            return
                        }
                        evaluateJavascript("(function(){var v=window.visualViewport;return JSON.stringify({settling:!!window.__pdfZoomSettling,scale:v&&v.scale>0?v.scale:1});})()") { statusJson ->
                            if (!isSessionValid()) {
                                clearOverlay?.invoke()
                                stateMachine?.cancelDoubleTap()
                                return@evaluateJavascript
                            }
                            val status = parseMetrics(statusJson)
                            val settling = status?.optBoolean("settling", false) ?: false
                            val observedScale = status?.optDouble("scale", current.toDouble())?.toFloat() ?: current
                            if (!retriedZoomBy && attempt == 2 && abs(observedScale - current) < 0.05f) {
                                retriedZoomBy = true
                                webView.zoomBy(target / current)
                            }
                            if (!settling || attempt >= 30) {
                                stateMachine?.completeDoubleTap(observedScale.takeIf { it > 1.05f } ?: target)
                                if (clearOverlay != null) {
                                    postVisualStateCallback(++visualRequestId, object : WebView.VisualStateCallback() {
                                        override fun onComplete(requestId: Long) {
                                            clearOverlay()
                                        }
                                    })
                                }
                            } else {
                                pdfOverlayHandler.postDelayed({ awaitSettle(attempt + 1) }, 16L)
                            }
                        }
                    }
                    pdfOverlayHandler.postDelayed({ awaitSettle(0) }, 16L)
                }
            }
        } else {
            capturePdfWindowPixelCopyOverlay(webView, ::isSessionValid) { clearOverlay ->
                if (!isSessionValid()) {
                    clearOverlay?.invoke()
                    stateMachine?.cancelDoubleTap()
                    return@capturePdfWindowPixelCopyOverlay
                }
                scaleX = 1f
                scaleY = 1f
                pivotX = width / 2f
                pivotY = height / 2f
                zoomBy(target / current)

                var visualRequestId = 0L
                fun awaitZoomOutScaleCommitted(attempt: Int) {
                    if (!isSessionValid()) {
                        clearOverlay?.invoke()
                        stateMachine?.cancelDoubleTap()
                        return
                    }
                    evaluateJavascript(
                        "(function(){var v=window.visualViewport,scale=v&&v.scale>0?v.scale:1;if(Math.abs(scale-$target)>Math.max(0.05,$target*0.05)&&$attempt<16){return JSON.stringify({ready:false});}var s=document.getElementById('pdf-scroller'),d=document.getElementById('pdf-document');if(!s||!d||!v){var desiredTop=Math.max(0,$anchorY-$tapY/($density*scale));window.scrollTo({left:0,top:desiredTop,behavior:'instant'});var pL=v?v.pageLeft:(window.scrollX||0),pT=v?v.pageTop:(window.scrollY||0);return JSON.stringify({ready:true,sx1:($anchorX-pL)*($density*scale),sy1:($anchorY-pT)*($density*scale)});}if(s.classList.contains('zoom-anchor-space')){var b=d.getBoundingClientRect();s.classList.remove('zoom-anchor-space');void s.offsetWidth;var a=d.getBoundingClientRect();s.scrollLeft=0;s.scrollTop=Math.max(0,s.scrollTop+(a.top-b.top));}else{s.scrollLeft=0;}var r=d.getBoundingClientRect(),sr=s.getBoundingClientRect(),curY=$tapY/($density*scale)+v.offsetTop-(r.top-sr.top);s.scrollTop=Math.max(0,s.scrollTop+($anchorY-curY));var r1=d.getBoundingClientRect(),sr1=s.getBoundingClientRect();return JSON.stringify({ready:true,sx1:((r1.left-sr1.left)+$anchorX-v.offsetLeft)*($density*scale),sy1:((r1.top-sr1.top)+$anchorY-v.offsetTop)*($density*scale)});})()"
                    ) { json ->
                        if (!isSessionValid()) {
                            clearOverlay?.invoke()
                            stateMachine?.cancelDoubleTap()
                            return@evaluateJavascript
                        }
                        val parsed = parseMetrics(json)
                        if (parsed == null || (!parsed.optBoolean("ready", false) && attempt < 16)) {
                            pdfOverlayHandler.postDelayed({ awaitZoomOutScaleCommitted(attempt + 1) }, 12L)
                            return@evaluateJavascript
                        }
                        val sx1 = parsed.optDouble("sx1", tapX).toFloat()
                        val sy1 = parsed.optDouble("sy1", tapY).toFloat()
                        val ratio = (current / target).coerceAtLeast(1f)
                        val outPivotX = PdfZoomPolicy.zoomOutPivot(sx1, tapX.toFloat(), ratio)
                        val outPivotY = PdfZoomPolicy.zoomOutPivot(sy1, tapY.toFloat(), ratio)

                        postVisualStateCallback(++visualRequestId, object : WebView.VisualStateCallback() {
                            override fun onComplete(requestId: Long) {
                                if (!isSessionValid()) {
                                    clearOverlay?.invoke()
                                    stateMachine?.cancelDoubleTap()
                                    return
                                }
                                launchScaleAnimator(
                                    startDesiredScale = current,
                                    endDesiredScale = target,
                                    renderDenominator = target,
                                    pivotXValue = outPivotX,
                                    pivotYValue = outPivotY
                                ) {
                                    scaleX = 1f
                                    scaleY = 1f
                                    pivotX = width / 2f
                                    pivotY = height / 2f
                                    stateMachine?.completeDoubleTap(target)
                                }
                                clearOverlay?.invoke()
                            }
                        })
                    }
                }
                pdfOverlayHandler.post { awaitZoomOutScaleCommitted(0) }
            }
        }
    }

    evaluateJavascript(metricsScript()) { result ->
        if (isSessionValid()) {
            val metrics = parseMetrics(result) ?: fallbackMetrics()
            startZoom(metrics)
        }
    }
}
