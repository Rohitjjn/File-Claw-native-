package com.example.ui.preview.pdf

import android.net.Uri
import android.os.Handler
import android.util.Log
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import androidx.webkit.WebViewAssetLoader
import androidx.webkit.WebViewClientCompat
import com.example.utils.PdfRangeResponder
import java.io.File
import kotlin.math.abs

internal fun isBundledPdfReaderUriParts(
    scheme: String?,
    host: String?,
    port: Int,
    userInfo: String?,
    path: String?
): Boolean {
    val safePath = path.orEmpty()
    return scheme == "https" &&
        host == "appassets.androidplatform.net" &&
        port in setOf(-1, 443) &&
        userInfo == null &&
        (safePath.startsWith("/assets/pdfjs/") || safePath == "/search-pdf/document.pdf")
}

internal fun isBundledPdfReaderUri(uri: Uri): Boolean = isBundledPdfReaderUriParts(
    scheme = uri.scheme,
    host = uri.host,
    port = uri.port,
    userInfo = uri.userInfo,
    path = uri.path
)

internal fun parsePdfSliceQuery(startParam: String?, endParam: String?): Pair<Long, Long>? {
    val start = startParam?.toLongOrNull() ?: return null
    val end = endParam?.toLongOrNull() ?: return null
    if (start < 0L || end < start) return null
    return start to end
}

/** Local asset/range interception and pinch-zoom render-scale policy for the PDF reader WebView. */
internal class PdfWebViewClient(
    private val pdfFile: File,
    private val assetLoader: WebViewAssetLoader,
    private val zoomSettleHandler: Handler,
    private val isActive: () -> Boolean,
    private val onRendererGone: () -> Unit,
    private val onPageFinished: (WebView) -> Unit = {},
    private val onScaleUpdated: (Float) -> Unit = {}
) : WebViewClientCompat() {

    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
        !isBundledPdfReaderUri(request.url)

    @Suppress("DEPRECATION")
    override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean =
        !isBundledPdfReaderUri(Uri.parse(url))

    override fun onPageFinished(view: WebView, url: String?) {
        super.onPageFinished(view, url)
        if (!isActive()) return
        view.evaluateJavascript(
            "if (window.initPdfZoomAnchorSpace) initPdfZoomAnchorSpace(); else if (window.syncPdfZoomAnchorSpace) syncPdfZoomAnchorSpace();",
            null
        )
        onPageFinished(view)
    }

    override fun onScaleChanged(view: WebView, oldScale: Float, newScale: Float) {
        // During the pinch the WebView only magnifies the rasterized bitmap; once the gesture
        // settles we re-render the visible pages at the new resolution for a crisp zoom.
        super.onScaleChanged(view, oldScale, newScale)
        if (!isActive()) return
        onScaleUpdated(newScale)
        if (abs(newScale - oldScale) < 0.01f) return
        zoomSettleHandler.removeCallbacksAndMessages(null)
        zoomSettleHandler.postDelayed({
            if (isActive()) {
                view.evaluateJavascript(
                    "if (window.syncPdfZoomAnchorSpace) syncPdfZoomAnchorSpace(); if (window.setPdfRenderScale) setPdfRenderScale($newScale);",
                    null
                )
            }
        }, 260L)
    }

    override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
        Log.e("PdfJsReader", "PDF renderer process gone (crashed=${detail.didCrash()})")
        zoomSettleHandler.removeCallbacksAndMessages(null)
        if (isActive()) onRendererGone()
        return true
    }

    override fun shouldInterceptRequest(
        view: WebView,
        request: WebResourceRequest
    ): WebResourceResponse? {
        val uri = request.url
        if (uri.path?.endsWith("/document.pdf") == true || uri.path?.contains("document.pdf") == true) {
            val slice = parsePdfSliceQuery(
                uri.getQueryParameter("rangeStart"),
                uri.getQueryParameter("rangeEnd")
            )
            val response = if (slice != null) {
                PdfRangeResponder.respondSlice(pdfFile, slice.first, slice.second)
            } else {
                PdfRangeResponder.respond(pdfFile, request.requestHeaders)
            }
            if (response != null) return response
        }
        return assetLoader.shouldInterceptRequest(uri)
    }

    @Suppress("DEPRECATION")
    override fun shouldInterceptRequest(view: WebView, url: String): WebResourceResponse? {
        val uri = Uri.parse(url)
        if (uri.path?.endsWith("/document.pdf") == true || uri.path?.contains("document.pdf") == true) {
            val slice = parsePdfSliceQuery(
                uri.getQueryParameter("rangeStart"),
                uri.getQueryParameter("rangeEnd")
            )
            val response = if (slice != null) {
                PdfRangeResponder.respondSlice(pdfFile, slice.first, slice.second)
            } else {
                PdfRangeResponder.respond(pdfFile, null)
            }
            if (response != null) return response
        }
        return assetLoader.shouldInterceptRequest(uri)
    }
}
