package com.example.ui.preview.docx

import android.view.GestureDetector
import android.view.MotionEvent
import android.view.animation.PathInterpolator
import android.webkit.WebView
import com.example.core.format.DocxZoomPolicy
import org.json.JSONObject
import org.json.JSONTokener

/** Detects confirmed taps while leaving Chromium all multi-touch streams. */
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

/** A hyperlink tap stays clickable and never toggles the preview's focus mode. */
internal fun WebView.dispatchSingleTapIfNotLink(
    event: MotionEvent,
    onTap: () -> Unit,
    isActive: () -> Boolean = { true },
    onResolved: () -> Unit = {}
) {
    val density = resources.displayMetrics.density
    val x = event.x.toString()
    val y = event.y.toString()
    evaluateJavascript(
        "(function(){var v=window.visualViewport,scale=v&&v.scale>0?v.scale:1;var node=document.elementFromPoint($x/($density*scale),$y/($density*scale));return !!(node&&node.closest&&node.closest('a[href]'));})()"
    ) { result ->
        if (isActive()) {
            if (result != "true") onTap()
            onResolved()
        }
    }
}

/** Animates the WebView render node smoothly, then commits or lands directly on live Chromium tiles. */
private val activeDocxZoomAnimations = java.util.WeakHashMap<WebView, android.animation.ValueAnimator>()
private val activeDocxOverlayCleanups = java.util.WeakHashMap<WebView, () -> Unit>()
private val activeDocxZoomSessions = java.util.WeakHashMap<WebView, java.util.concurrent.atomic.AtomicInteger>()
private val docxOverlayHandler = android.os.Handler(android.os.Looper.getMainLooper())

internal object DocxDoubleTapMath {
    fun zoomOutPivot(anchorViewCoord: Float, tapViewCoord: Float, scaleRatio: Float): Float {
        if (!anchorViewCoord.isFinite() || !tapViewCoord.isFinite() || !scaleRatio.isFinite()) {
            return tapViewCoord.takeIf { it.isFinite() } ?: 0f
        }
        val denom = scaleRatio - 1f
        if (kotlin.math.abs(denom) < 0.001f) return tapViewCoord
        val pivot = (scaleRatio * anchorViewCoord - tapViewCoord) / denom
        return if (pivot.isFinite()) pivot else tapViewCoord
    }
}

private tailrec fun android.content.Context.findDocxHostWindow(): android.view.Window? = when (this) {
    is android.app.Activity -> window
    is android.content.ContextWrapper -> baseContext.findDocxHostWindow()
    else -> null
}

private fun captureWindowPixelCopyOverlay(
    webView: WebView,
    isSessionValid: () -> Boolean,
    onReady: ((() -> Unit)?) -> Unit
) {
    val parentGroup = webView.parent as? android.view.ViewGroup
    val parentOverlay = parentGroup?.overlay
    val window = webView.context.findDocxHostWindow()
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
        android.graphics.Bitmap.createBitmap(bmpW, bmpH, android.graphics.Bitmap.Config.ARGB_8888)
    }.getOrNull()
    if (bitmap == null) {
        onReady(null)
        return
    }
    val srcRect = android.graphics.Rect(cropLeft, cropTop, cropRight, cropBottom)
    val requested = runCatching {
        android.view.PixelCopy.request(
            window,
            srcRect,
            bitmap,
            { copyResult ->
                if (copyResult != android.view.PixelCopy.SUCCESS || !isSessionValid() || !webView.isAttachedToWindow) {
                    if (!bitmap.isRecycled) bitmap.recycle()
                    onReady(null)
                    return@request
                }
                val handoffDrawable = android.graphics.drawable.BitmapDrawable(webView.resources, bitmap).apply {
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
                    handoffTimeout?.let(docxOverlayHandler::removeCallbacks)
                    activeDocxOverlayCleanups.remove(webView)
                    runCatching { parentOverlay.remove(handoffDrawable) }
                    if (!bitmap.isRecycled) bitmap.recycle()
                }
                parentOverlay.add(handoffDrawable)
                activeDocxOverlayCleanups[webView] = ::clearHandoffOverlay
                val fallback = Runnable { clearHandoffOverlay() }
                handoffTimeout = fallback
                docxOverlayHandler.postDelayed(fallback, 750L)
                onReady(::clearHandoffOverlay)
            },
            docxOverlayHandler
        )
    }.isSuccess
    if (!requested) {
        if (!bitmap.isRecycled) bitmap.recycle()
        onReady(null)
    }
}

internal fun WebView.animateDocxDoubleTapZoom(
    event: MotionEvent,
    isActive: () -> Boolean = { true },
    onScaleUpdate: (Float) -> Unit = {}
) {
    val webView = this
    val sessionCounter = activeDocxZoomSessions.getOrPut(webView) { java.util.concurrent.atomic.AtomicInteger(0) }
    val sessionId = sessionCounter.incrementAndGet()
    activeDocxZoomAnimations.remove(webView)?.cancel()
    activeDocxOverlayCleanups.remove(webView)?.invoke()
    fun isSessionValid(): Boolean = isActive() && webView.isAttachedToWindow && sessionCounter.get() == sessionId

    val density = resources.displayMetrics.density
    val tapX = event.x.toDouble()
    val tapY = event.y.toDouble()

    fun parseMetrics(result: String?): JSONObject? = runCatching {
        JSONObject(JSONTokener(result).nextValue().toString())
    }.getOrNull()

    fun clearActiveFlag() {
        evaluateJavascript(
            "(function(){if(window.DocxViewer)window.DocxViewer.stopZoomAnchorCorrection();window.__docxDoubleTapZoomActive=false;if(window.__docxDoubleTapReleaseTimer)clearTimeout(window.__docxDoubleTapReleaseTimer);window.__docxDoubleTapReleaseTimer=0;})()",
            null
        )
    }

    fun metricsScript(): String =
        "(function(){var s=document.getElementById('scroller'),d=document.getElementById('scaled-document'),v=window.visualViewport,state=window.DocxViewer.getState(),r=d&&d.getBoundingClientRect(),sr=s&&s.getBoundingClientRect(),scale=v?v.scale:1;return JSON.stringify({scale:scale,fitScale:state.nativeFitScale||state.fitScale,anchorX:r&&sr?$tapX/($density*scale)+v.offsetLeft-(r.left-sr.left):0,anchorY:r&&sr?$tapY/($density*scale)+v.offsetTop-(r.top-sr.top):0,anchorSpace:!!(s&&s.classList.contains('zoom-anchor-space')),scrollTop:s?s.scrollTop:0});})()"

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
        val animator = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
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
                if (renderScale.isFinite() && renderScale > 0f && kotlin.math.abs(renderScale - scaleX) > 0.0001f) {
                    scaleX = renderScale
                    scaleY = renderScale
                    onScaleUpdate(desiredScale)
                }
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    activeDocxZoomAnimations.remove(this@animateDocxDoubleTapZoom)
                    if (wasCancelled) return
                    onEnd()
                }

                override fun onAnimationCancel(animation: android.animation.Animator) {
                    wasCancelled = true
                    activeDocxZoomAnimations.remove(this@animateDocxDoubleTapZoom)
                    activeDocxOverlayCleanups.remove(this@animateDocxDoubleTapZoom)?.invoke()
                    scaleX = 1f
                    scaleY = 1f
                    pivotX = width / 2f
                    pivotY = height / 2f
                    clearActiveFlag()
                }
            })
        }
        activeDocxZoomAnimations[this@animateDocxDoubleTapZoom] = animator
        animator.start()
    }

    fun startZoom(metrics: JSONObject) {
        if (!isSessionValid()) return
        val current = metrics.optDouble("scale", 1.0).toFloat().takeIf { it.isFinite() && it > 0f }
            ?: DocxZoomPolicy.DEFAULT_ZOOM
        val fitScale = metrics.optDouble("fitScale", 1.0).toFloat().takeIf { it.isFinite() && it > 0f }
            ?: DocxZoomPolicy.DEFAULT_ZOOM
        val currentZoom = current / fitScale
        val targetZoom = DocxZoomPolicy.doubleTapTarget(currentZoom)
        val target = (fitScale * targetZoom).coerceAtMost(fitScale * DocxZoomPolicy.MAX_ZOOM)
        if (!target.isFinite() || target <= 0f || kotlin.math.abs(target - current) < 0.01f) return

        val anchorX = metrics.optDouble("anchorX", 0.0)
        val anchorY = metrics.optDouble("anchorY", 0.0)
        val zoomingIn = target > current

        if (zoomingIn) {
            evaluateJavascript(
                "(function(){window.__docxZoomRequest={current:$current,fitScale:$fitScale,targetZoom:$targetZoom,target:$target,duration:260,easing:'cubic-bezier(0.25,0.1,0.25,1)'};window.__docxDoubleTapZoomActive=true;if(window.__docxDoubleTapReleaseTimer)clearTimeout(window.__docxDoubleTapReleaseTimer);window.__docxDoubleTapReleaseTimer=setTimeout(function(){window.__docxDoubleTapZoomActive=false;window.__docxDoubleTapReleaseTimer=0;},5000);if(window.DocxViewer)window.DocxViewer.startZoomAnchorCorrection($anchorX,$anchorY,$tapX,$tapY,$density);})()",
                null
            )
            launchScaleAnimator(
                startDesiredScale = current,
                endDesiredScale = target,
                renderDenominator = current,
                pivotXValue = tapX.toFloat(),
                pivotYValue = tapY.toFloat()
            ) {
                if (!isSessionValid()) return@launchScaleAnimator
                captureWindowPixelCopyOverlay(webView, ::isSessionValid) { clearOverlay ->
                    if (!isSessionValid()) {
                        clearOverlay?.invoke()
                        clearActiveFlag()
                        return@captureWindowPixelCopyOverlay
                    }
                    scaleX = 1f
                    scaleY = 1f
                    pivotX = width / 2f
                    pivotY = height / 2f
                    zoomBy(target / current)

                    evaluateJavascript(
                        "(function(){if(window.DocxViewer)window.DocxViewer.stopZoomAnchorCorrection();var s=document.getElementById('scroller'),d=document.getElementById('scaled-document'),v=window.visualViewport;if(s&&d&&v){if(!s.classList.contains('zoom-anchor-space')){var b=d.getBoundingClientRect();s.classList.add('zoom-anchor-space');void s.offsetWidth;var a=d.getBoundingClientRect();s.scrollLeft=Math.max(0,s.scrollLeft+(a.left-b.left));s.scrollTop=Math.max(0,s.scrollTop+(a.top-b.top));}var stable=0,tries=0;function settle(){var r=d.getBoundingClientRect(),sr=s.getBoundingClientRect(),scale=v.scale,x=$tapX/($density*scale)+v.offsetLeft-(r.left-sr.left),y=$tapY/($density*scale)+v.offsetTop-(r.top-sr.top),dx=$anchorX-x,dy=$anchorY-y;window.__docxAnchorCorrection={x:x,y:y,dx:dx,dy:dy,scrollLeft:s.scrollLeft,scrollTop:s.scrollTop,maxScrollTop:s.scrollHeight-s.clientHeight,scale:scale};if(Math.abs(scale-$target)>Math.max(0.05,$target*0.03)){stable=0;}else if(Math.abs(dx)>0.5||Math.abs(dy)>0.5){s.scrollLeft+=dx;s.scrollTop+=dy;stable=0;}else stable++;if(stable<3&&tries++<40){requestAnimationFrame(settle);return;}window.__docxDoubleTapZoomActive=false;if(window.__docxDoubleTapReleaseTimer)clearTimeout(window.__docxDoubleTapReleaseTimer);window.__docxDoubleTapReleaseTimer=0;}requestAnimationFrame(settle);}else{window.__docxDoubleTapZoomActive=false;}})()",
                        null
                    )

                    if (clearOverlay != null) {
                        var visualRequestId = 0L
                        fun awaitSettle(attempt: Int) {
                            if (!isSessionValid()) {
                                clearOverlay()
                                return
                            }
                            evaluateJavascript("(function(){return !!window.__docxDoubleTapZoomActive;})()") { activeFlag ->
                                if (!isSessionValid()) {
                                    clearOverlay()
                                } else if (activeFlag == "false" || attempt >= 30) {
                                    postVisualStateCallback(++visualRequestId, object : WebView.VisualStateCallback() {
                                        override fun onComplete(requestId: Long) {
                                            clearOverlay()
                                        }
                                    })
                                } else {
                                    docxOverlayHandler.postDelayed({ awaitSettle(attempt + 1) }, 16L)
                                }
                            }
                        }
                        docxOverlayHandler.postDelayed({ awaitSettle(0) }, 16L)
                    }
                }
            }
        } else {
            evaluateJavascript(
                "(function(){window.__docxZoomRequest={current:$current,fitScale:$fitScale,targetZoom:$targetZoom,target:$target,duration:260,easing:'cubic-bezier(0.25,0.1,0.25,1)'};window.__docxDoubleTapZoomActive=true;if(window.__docxDoubleTapReleaseTimer)clearTimeout(window.__docxDoubleTapReleaseTimer);window.__docxDoubleTapReleaseTimer=setTimeout(function(){window.__docxDoubleTapZoomActive=false;window.__docxDoubleTapReleaseTimer=0;},5000);})()",
                null
            )
            captureWindowPixelCopyOverlay(webView, ::isSessionValid) { clearOverlay ->
                if (!isSessionValid()) {
                    clearOverlay?.invoke()
                    clearActiveFlag()
                    return@captureWindowPixelCopyOverlay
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
                        clearActiveFlag()
                        return
                    }
                    evaluateJavascript(
                        "(function(){var v=window.visualViewport,scale=v?v.scale:1;if(Math.abs(scale-$target)>Math.max(0.05,$target*0.05)&&$attempt<16){return JSON.stringify({ready:false});}var s=document.getElementById('scroller'),d=document.getElementById('scaled-document');if(!s||!d||!v){return JSON.stringify({ready:true,sx1:$tapX,sy1:$tapY});}if(s.classList.contains('zoom-anchor-space')){var b=d.getBoundingClientRect();s.classList.remove('zoom-anchor-space');void s.offsetWidth;var a=d.getBoundingClientRect();s.scrollLeft=0;s.scrollTop=Math.max(0,s.scrollTop+(a.top-b.top));}else{s.scrollLeft=0;}var r=d.getBoundingClientRect(),sr=s.getBoundingClientRect(),curY=$tapY/($density*scale)+v.offsetTop-(r.top-sr.top);s.scrollTop=Math.max(0,s.scrollTop+($anchorY-curY));var r1=d.getBoundingClientRect(),sr1=s.getBoundingClientRect();return JSON.stringify({ready:true,sx1:((r1.left-sr1.left)+$anchorX-v.offsetLeft)*($density*scale),sy1:((r1.top-sr1.top)+$anchorY-v.offsetTop)*($density*scale)});})()"
                    ) { json ->
                        if (!isSessionValid()) {
                            clearOverlay?.invoke()
                            clearActiveFlag()
                            return@evaluateJavascript
                        }
                        val parsed = parseMetrics(json)
                        if (parsed == null || (!parsed.optBoolean("ready", false) && attempt < 16)) {
                            docxOverlayHandler.postDelayed({ awaitZoomOutScaleCommitted(attempt + 1) }, 12L)
                            return@evaluateJavascript
                        }
                        val sx1 = parsed.optDouble("sx1", tapX).toFloat()
                        val sy1 = parsed.optDouble("sy1", tapY).toFloat()
                        val ratio = (current / target).coerceAtLeast(1f)
                        val outPivotX = DocxDoubleTapMath.zoomOutPivot(sx1, tapX.toFloat(), ratio)
                        val outPivotY = DocxDoubleTapMath.zoomOutPivot(sy1, tapY.toFloat(), ratio)

                        postVisualStateCallback(++visualRequestId, object : WebView.VisualStateCallback() {
                            override fun onComplete(requestId: Long) {
                                if (!isSessionValid()) {
                                    clearOverlay?.invoke()
                                    clearActiveFlag()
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
                                    clearActiveFlag()
                                }
                                clearOverlay?.invoke()
                            }
                        })
                    }
                }
                docxOverlayHandler.post { awaitZoomOutScaleCommitted(0) }
            }
        }
    }

    evaluateJavascript(
        "(function(){if(window.__docxAnchorFrame){cancelAnimationFrame(window.__docxAnchorFrame);window.__docxAnchorFrame=0;}})()"
    ) {
        if (isSessionValid()) {
            evaluateJavascript(metricsScript()) { result ->
                if (isSessionValid()) {
                    parseMetrics(result)?.let(::startZoom)
                }
            }
        }
    }
}
