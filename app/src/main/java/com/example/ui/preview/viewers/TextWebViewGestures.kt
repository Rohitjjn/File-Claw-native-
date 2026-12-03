package com.example.ui.preview.viewers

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
import com.example.core.format.TextZoomPolicy
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.roundToInt
import org.json.JSONObject
import org.json.JSONTokener

/**
 * Installs confirmed single-tap (Focus Mode) and smooth 60fps double-tap zoom detection on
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
}

/** Keeps links and code-copy buttons clickable instead of toggling Focus Mode. */
internal fun WebView.dispatchTextSingleTapIfNotInteractive(
    event: MotionEvent,
    onTap: () -> Unit,
    isActive: () -> Boolean = { true }
) {
    val density = resources.displayMetrics.density
    val x = event.x.toString()
    val y = event.y.toString()
    evaluateJavascript(
        "(function(){var v=window.visualViewport,scale=v&&v.scale>0?v.scale:1;var node=document.elementFromPoint($x/($density*scale),$y/($density*scale));return !!(node&&node.closest&&node.closest('a[href],button,input,textarea,select,.copy-btn'));})()"
    ) { result ->
        if (isActive() && result != "true") {
            onTap()
        }
    }
}

private val activeTextZoomAnimations = WeakHashMap<WebView, ValueAnimator>()
private val activeTextOverlayCleanups = WeakHashMap<WebView, () -> Unit>()
private val activeTextZoomSessions = WeakHashMap<WebView, AtomicInteger>()
private val textOverlayHandler = Handler(Looper.getMainLooper())

private tailrec fun Context.findTextHostWindow(): Window? = when (this) {
    is Activity -> window
    is ContextWrapper -> baseContext.findTextHostWindow()
    else -> null
}

private fun captureTextWindowPixelCopyOverlay(
    webView: WebView,
    isSessionValid: () -> Boolean,
    onReady: ((() -> Unit)?) -> Unit
) {
    val parentGroup = webView.parent as? ViewGroup
    val parentOverlay = parentGroup?.overlay
    val window = webView.context.findTextHostWindow()
    if (parentGroup == null || parentOverlay == null || window == null ||
        webView.width <= 0 || webView.height <= 0 || !webView.isAttachedToWindow
    ) {
        onReady(null)
        return
    }
    val parentLoc = IntArray(2)
    parentGroup.getLocationInWindow(parentLoc)
    val decor = window.decorView
    val cropLeft = (parentLoc[0] + webView.left).coerceIn(0, decor.width)
    val cropTop = (parentLoc[1] + webView.top).coerceIn(0, decor.height)
    val cropRight = (parentLoc[0] + webView.right).coerceIn(cropLeft, decor.width)
    val cropBottom = (parentLoc[1] + webView.bottom).coerceIn(cropTop, decor.height)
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
    val requested = runCatching {
        PixelCopy.request(
            window,
            Rect(cropLeft, cropTop, cropRight, cropBottom),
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
                    handoffTimeout?.let(textOverlayHandler::removeCallbacks)
                    activeTextOverlayCleanups.remove(webView)
                    runCatching { parentOverlay.remove(handoffDrawable) }
                    if (!bitmap.isRecycled) bitmap.recycle()
                }
                parentOverlay.add(handoffDrawable)
                activeTextOverlayCleanups[webView] = ::clearHandoffOverlay
                val fallback = Runnable { clearHandoffOverlay() }
                handoffTimeout = fallback
                textOverlayHandler.postDelayed(fallback, 750L)
                onReady(::clearHandoffOverlay)
            },
            textOverlayHandler
        )
    }.isSuccess
    if (!requested) {
        if (!bitmap.isRecycled) bitmap.recycle()
        onReady(null)
    }
}

/**
 * Smooth 60fps double-tap zoom matching PDF/DOCX: GPU RenderNode scaling -> PixelCopy handoff ->
 * native Chromium zoomBy() + focal pinning so the tapped point stays under the finger.
 */
internal fun WebView.animateTextDoubleTapZoom(
    event: MotionEvent,
    isActive: () -> Boolean = { true }
) {
    val webView = this
    val sessionCounter = activeTextZoomSessions.getOrPut(webView) { AtomicInteger(0) }
    val sessionId = sessionCounter.incrementAndGet()
    activeTextZoomAnimations.remove(webView)?.cancel()
    activeTextOverlayCleanups.remove(webView)?.invoke()

    fun isSessionValid(): Boolean =
        isActive() && webView.isAttachedToWindow && sessionCounter.get() == sessionId

    val density = resources.displayMetrics.density
    val tapX = event.x.toDouble()
    val tapY = event.y.toDouble()

    fun parseMetrics(result: String?): JSONObject? = runCatching {
        JSONObject(JSONTokener(result).nextValue().toString())
    }.getOrNull()

    fun launchScaleAnimator(
        startDesiredScale: Float,
        endDesiredScale: Float,
        renderDenominator: Float,
        pivotXValue: Float,
        pivotYValue: Float,
        onEnd: () -> Unit
    ) {
        if (!isSessionValid()) return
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
                    activeTextZoomAnimations.remove(this@animateTextDoubleTapZoom)
                    if (wasCancelled) return
                    onEnd()
                }

                override fun onAnimationCancel(animation: Animator) {
                    wasCancelled = true
                    activeTextZoomAnimations.remove(this@animateTextDoubleTapZoom)
                    activeTextOverlayCleanups.remove(this@animateTextDoubleTapZoom)?.invoke()
                    scaleX = 1f
                    scaleY = 1f
                    pivotX = width / 2f
                    pivotY = height / 2f
                }
            })
        }
        activeTextZoomAnimations[this@animateTextDoubleTapZoom] = animator
        animator.start()
    }

    fun startZoom(metrics: JSONObject) {
        if (!isSessionValid()) return
        val current = metrics.optDouble("scale", 1.0).toFloat()
            .takeIf { it.isFinite() && it > 0f }
            ?: TextZoomPolicy.DEFAULT_ZOOM
        val target = TextZoomPolicy.doubleTapTarget(current).coerceAtMost(TextZoomPolicy.MAX_ZOOM)
        if (!target.isFinite() || target <= 0f || abs(target - current) < 0.01f) return

        val anchorX = metrics.optDouble("anchorX", 0.0)
        val anchorY = metrics.optDouble("anchorY", 0.0)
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
                captureTextWindowPixelCopyOverlay(webView, ::isSessionValid) { clearOverlay ->
                    if (!isSessionValid()) {
                        clearOverlay?.invoke()
                        return@captureTextWindowPixelCopyOverlay
                    }
                    scaleX = 1f
                    scaleY = 1f
                    pivotX = width / 2f
                    pivotY = height / 2f
                    zoomBy(target / current)

                    var visualRequestId = 0L
                    fun settleFocalPoint(attempt: Int) {
                        if (!isSessionValid()) {
                            clearOverlay?.invoke()
                            return
                        }
                        evaluateJavascript(
                            "(function(){var v=window.visualViewport,scale=v&&v.scale>0?v.scale:1,pL=v?v.pageLeft:(window.scrollX||0),pT=v?v.pageTop:(window.scrollY||0),curX=pL+$tapX/($density*scale),curY=pT+$tapY/($density*scale);return JSON.stringify({scale:scale,dx:$anchorX-curX,dy:$anchorY-curY});})()"
                        ) { json ->
                            if (!isSessionValid()) {
                                clearOverlay?.invoke()
                                return@evaluateJavascript
                            }
                            val m = parseMetrics(json)
                            val scaleNow = m?.optDouble("scale", 1.0)?.toFloat() ?: 1f
                            val dx = m?.optDouble("dx", 0.0) ?: 0.0
                            val dy = m?.optDouble("dy", 0.0) ?: 0.0
                            val scaleMatched = abs(scaleNow - target) <= maxOf(0.08f, target * 0.05f)
                            if (!scaleMatched && attempt < 20) {
                                textOverlayHandler.postDelayed({ settleFocalPoint(attempt + 1) }, 16L)
                                return@evaluateJavascript
                            }
                            val dxPx = (dx * density * scaleNow).roundToInt()
                            val dyPx = (dy * density * scaleNow).roundToInt()
                            if ((abs(dxPx) > 2 || abs(dyPx) > 2) && attempt < 24) {
                                scrollBy(dxPx, dyPx)
                                textOverlayHandler.postDelayed({ settleFocalPoint(attempt + 1) }, 16L)
                                return@evaluateJavascript
                            }
                            evaluateJavascript("if(window.reportDocumentScrollProgress) reportDocumentScrollProgress();", null)
                            postVisualStateCallback(++visualRequestId, object : WebView.VisualStateCallback() {
                                override fun onComplete(requestId: Long) {
                                    clearOverlay?.invoke()
                                }
                            })
                        }
                    }
                    textOverlayHandler.postDelayed({ settleFocalPoint(0) }, 16L)
                }
            }
        } else {
            captureTextWindowPixelCopyOverlay(webView, ::isSessionValid) { clearOverlay ->
                if (!isSessionValid()) {
                    clearOverlay?.invoke()
                    return@captureTextWindowPixelCopyOverlay
                }
                scaleX = 1f
                scaleY = 1f
                pivotX = width / 2f
                pivotY = height / 2f
                zoomBy(target / current)

                var visualRequestId = 0L
                fun awaitZoomOutSettled(attempt: Int) {
                    if (!isSessionValid()) {
                        clearOverlay?.invoke()
                        return
                    }
                    evaluateJavascript(
                        "(function(){var v=window.visualViewport,scale=v&&v.scale>0?v.scale:1;if(Math.abs(scale-$target)>Math.max(0.08,$target*0.05)&&$attempt<16){return JSON.stringify({ready:false});}var desiredTop=Math.max(0,$anchorY-$tapY/($density*scale));window.scrollTo({left:0,top:desiredTop,behavior:'instant'});var pL=v?v.pageLeft:(window.scrollX||0),pT=v?v.pageTop:(window.scrollY||0);return JSON.stringify({ready:true,sx1:($anchorX-pL)*($density*scale),sy1:($anchorY-pT)*($density*scale)});})()"
                    ) { json ->
                        if (!isSessionValid()) {
                            clearOverlay?.invoke()
                            return@evaluateJavascript
                        }
                        val parsed = parseMetrics(json)
                        if (parsed == null || (!parsed.optBoolean("ready", false) && attempt < 16)) {
                            textOverlayHandler.postDelayed({ awaitZoomOutSettled(attempt + 1) }, 12L)
                            return@evaluateJavascript
                        }
                        val sx1 = parsed.optDouble("sx1", tapX).toFloat()
                        val sy1 = parsed.optDouble("sy1", tapY).toFloat()
                        val ratio = (current / target).coerceAtLeast(1f)
                        val outPivotX = TextZoomPolicy.zoomOutPivot(sx1, tapX.toFloat(), ratio)
                        val outPivotY = TextZoomPolicy.zoomOutPivot(sy1, tapY.toFloat(), ratio)

                        evaluateJavascript("if(window.reportDocumentScrollProgress) reportDocumentScrollProgress();", null)
                        postVisualStateCallback(++visualRequestId, object : WebView.VisualStateCallback() {
                            override fun onComplete(requestId: Long) {
                                if (!isSessionValid()) {
                                    clearOverlay?.invoke()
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
                                }
                                clearOverlay?.invoke()
                            }
                        })
                    }
                }
                textOverlayHandler.post { awaitZoomOutSettled(0) }
            }
        }
    }

    evaluateJavascript(
        "(function(){var v=window.visualViewport,scale=v&&v.scale>0?v.scale:1,pL=v?v.pageLeft:(window.scrollX||0),pT=v?v.pageTop:(window.scrollY||0);return JSON.stringify({scale:scale,anchorX:pL+$tapX/($density*scale),anchorY:pT+$tapY/($density*scale)});})()"
    ) { result ->
        if (isSessionValid()) {
            parseMetrics(result)?.let(::startZoom)
        }
    }
}
