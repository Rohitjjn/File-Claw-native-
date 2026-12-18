package com.example.ui.preview.pdf

import android.net.Uri
import android.util.Log
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import androidx.webkit.WebViewAssetLoader
import androidx.webkit.WebViewClientCompat
import com.example.utils.PdfRangeResponder
import java.io.File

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

/** Local asset and range request interception for the PDF.js reader WebView. */
internal class PdfWebViewClient(
    private val pdfFile: File,
    private val assetLoader: WebViewAssetLoader,
    private val isActive: () -> Boolean,
    private val onRendererGone: () -> Unit,
    private val onPageFinished: (WebView) -> Unit = {}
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
            "if (window.installPdfZoomTouchHandlers) installPdfZoomTouchHandlers();",
            null
        )
        onPageFinished(view)
    }

    override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
        Log.e("PdfJsReader", "PDF renderer process gone (crashed=${detail.didCrash()})")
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
