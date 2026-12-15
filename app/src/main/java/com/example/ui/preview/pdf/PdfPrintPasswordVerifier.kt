package com.example.ui.preview.pdf

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.webkit.WebViewAssetLoader
import androidx.webkit.WebViewClientCompat
import com.example.utils.PdfRangeResponder
import java.io.File
import java.io.FileInputStream
import java.util.concurrent.atomic.AtomicBoolean
import org.json.JSONObject

private const val PDF_VERIFY_URL = "https://appassets.androidplatform.net/assets/pdfjs/search.html?verifyOnly=1"
private const val VERIFY_TIMEOUT_MS = 15_000L

/**
 * Verifies a user-entered PDF password locally using the bundled PDF.js engine
 * (`search.html?verifyOnly=1`) without altering or opening the print spooler prematurely.
 */
internal fun verifyPdfPasswordWithPdfJs(
    context: Context,
    pdfFile: File,
    password: String,
    onResult: (Boolean, String?) -> Unit
) {
    val mainHandler = Handler(Looper.getMainLooper())
    mainHandler.post {
        if (!pdfFile.isFile || pdfFile.length() <= 0L) {
            onResult(false, "PDF file is unavailable.")
            return@post
        }
        val finished = AtomicBoolean(false)
        var verifyWebView: WebView? = null
        var timeoutRunnable: Runnable? = null

        fun finish(ok: Boolean, message: String?) {
            if (!finished.compareAndSet(false, true)) return
            timeoutRunnable?.let(mainHandler::removeCallbacks)
            verifyWebView?.let { web ->
                runCatching {
                    web.stopLoading()
                    web.removeJavascriptInterface("Android")
                    web.destroy()
                }
            }
            verifyWebView = null
            onResult(ok, message)
        }

        val timeout = Runnable {
            finish(false, "Timed out verifying password.")
        }
        timeoutRunnable = timeout
        mainHandler.postDelayed(timeout, VERIFY_TIMEOUT_MS)

        val defaultAssetsHandler = WebViewAssetLoader.AssetsPathHandler(context)
        val assetLoader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", object : WebViewAssetLoader.PathHandler {
                override fun handle(path: String): WebResourceResponse? {
                    if (path.endsWith(".mjs", ignoreCase = true)) {
                        return runCatching {
                            WebResourceResponse(
                                "application/javascript",
                                "UTF-8",
                                context.assets.open(path)
                            )
                        }.getOrNull()
                    }
                    return defaultAssetsHandler.handle(path)
                }
            })
            .addPathHandler("/search-pdf/", object : WebViewAssetLoader.PathHandler {
                override fun handle(path: String): WebResourceResponse? {
                    if (path != "document.pdf" || !pdfFile.isFile) return null
                    return runCatching {
                        WebResourceResponse(
                            "application/pdf",
                            "binary",
                            200,
                            "OK",
                            mapOf(
                                "Content-Length" to pdfFile.length().toString(),
                                "Accept-Ranges" to "none"
                            ),
                            FileInputStream(pdfFile)
                        )
                    }.getOrNull()
                }
            })
            .build()

        val webView = WebView(context).apply {
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = false
                allowFileAccess = false
                allowContentAccess = false
                cacheMode = WebSettings.LOAD_NO_CACHE
            }
            addJavascriptInterface(
                object : Any() {
                    @JavascriptInterface
                    fun getPdfByteLength(): Long = if (pdfFile.isFile) pdfFile.length() else 0L

                    @JavascriptInterface
                    fun onPdfSearchReady(@Suppress("UNUSED_PARAMETER") status: String) {
                        mainHandler.post(Runnable {
                            if (finished.get()) return@Runnable
                            val quoted = JSONObject.quote(password)
                            verifyWebView?.evaluateJavascript("window.verifyPdfPassword($quoted);", null)
                        })
                    }

                    @JavascriptInterface
                    fun onPdfPasswordVerifyResult(ok: Boolean, message: String) {
                        mainHandler.post {
                            finish(ok, message.ifBlank { if (ok) null else "Incorrect password" })
                        }
                    }

                    @JavascriptInterface
                    fun onPdfError(message: String) {
                        mainHandler.post {
                            finish(false, message.ifBlank { "Incorrect password" })
                        }
                    }
                },
                "Android"
            )
            webViewClient = object : WebViewClientCompat() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                    !isBundledPdfReaderUri(request.url)

                @Deprecated("Deprecated in Java")
                @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
                override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean =
                    !isBundledPdfReaderUri(Uri.parse(url))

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
            }
        }
        verifyWebView = webView
        webView.loadUrl(PDF_VERIFY_URL)
    }
}
