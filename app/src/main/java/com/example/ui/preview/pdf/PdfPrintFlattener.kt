package com.example.ui.preview.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.util.Log
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.webkit.WebViewAssetLoader
import androidx.webkit.WebViewClientCompat
import com.example.core.format.PdfPrintFlattenPolicy
import com.example.utils.PdfRangeResponder
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.json.JSONObject

private const val PDF_FLATTEN_URL = "https://appassets.androidplatform.net/assets/pdfjs/search.html?flattenPrint=1"
private const val PAGE_STALL_TIMEOUT_MS = 35_000L

internal interface FlattenPrintHandle {
    fun cancel()
}

/**
 * Renders an unlocked encrypted PDF page-by-page sequentially through PDF.js
 * into an unencrypted flattened [PdfDocument] at `cacheDir/print/<name>-print.pdf`.
 * Reuses a single decoded bitmap and enforces strict sequential rendering so
 * memory stays bounded even on large secured PDFs.
 */
internal fun flattenEncryptedPdfForPrint(
    context: Context,
    pdfFile: File,
    jobName: String,
    password: String?,
    onProgress: (currentPage: Int, totalPages: Int) -> Unit,
    onSuccess: (File) -> Unit,
    onError: (String) -> Unit
): FlattenPrintHandle {
    val appContext = context.applicationContext
    val mainHandler = Handler(Looper.getMainLooper())
    val cancelled = AtomicBoolean(false)
    val finished = AtomicBoolean(false)
    val workerExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "pdf-print-flattener").apply { isDaemon = true }
    }
    val workerScope = CoroutineScope(workerExecutor.asCoroutineDispatcher())
    val outFile = PdfPrintFlattenPolicy.buildTempPrintFile(appContext.cacheDir, jobName)

    var flattenWebView: WebView? = null
    var stallTimeoutRunnable: Runnable? = null
    var pdfDocument: PdfDocument? = null
    var reusableBitmap: Bitmap? = null
    var totalPagesCount = 0

    fun cleanupResources(deleteOutput: Boolean) {
        stallTimeoutRunnable?.let(mainHandler::removeCallbacks)
        stallTimeoutRunnable = null
        mainHandler.post {
            flattenWebView?.let { web ->
                runCatching {
                    web.evaluateJavascript("if (window.disposeFlattenPrint) disposeFlattenPrint();", null)
                    web.stopLoading()
                    web.removeJavascriptInterface("Android")
                    web.destroy()
                }
            }
            flattenWebView = null
        }
        workerScope.launch {
            runCatching { pdfDocument?.close() }
            pdfDocument = null
            runCatching { reusableBitmap?.recycle() }
            reusableBitmap = null
            if (deleteOutput) {
                PdfPrintFlattenPolicy.cleanupTempPrintFile(outFile)
            }
            workerScope.cancel()
            workerExecutor.shutdown()
        }
    }

    fun fail(reason: String, cause: Throwable? = null) {
        if (!finished.compareAndSet(false, true)) return
        Log.w("PdfPrintFlattener", "Flatten print failed for ${pdfFile.name}: $reason", cause)
        cleanupResources(deleteOutput = true)
        if (!cancelled.get()) {
            mainHandler.post { onError(reason) }
        }
    }

    fun refreshStallTimer(label: String) {
        stallTimeoutRunnable?.let(mainHandler::removeCallbacks)
        val runnable = Runnable {
            fail("Timed out during $label")
        }
        stallTimeoutRunnable = runnable
        mainHandler.postDelayed(runnable, PAGE_STALL_TIMEOUT_MS)
    }

    fun requestNextPage(pageNumber: Int) {
        if (cancelled.get() || finished.get()) return
        refreshStallTimer("page $pageNumber")
        mainHandler.post {
            if (cancelled.get() || finished.get()) return@post
            onProgress(pageNumber, totalPagesCount.coerceAtLeast(1))
            flattenWebView?.evaluateJavascript(
                "window.renderFlattenPage($pageNumber, ${PdfPrintFlattenPolicy.MAX_PRINT_PAGE_PIXELS}, ${PdfPrintFlattenPolicy.MAX_PRINT_DIM_PX}, ${PdfPrintFlattenPolicy.TARGET_PRINT_DPI});",
                null
            )
        }
    }

    val handle = object : FlattenPrintHandle {
        override fun cancel() {
            if (!cancelled.compareAndSet(false, true)) return
            if (finished.compareAndSet(false, true)) {
                cleanupResources(deleteOutput = true)
            }
        }
    }

    mainHandler.post {
        if (cancelled.get()) return@post
        if (!pdfFile.isFile || pdfFile.length() <= 0L) {
            fail("Source PDF file is unavailable")
            return@post
        }

        val defaultAssetsHandler = WebViewAssetLoader.AssetsPathHandler(appContext)
        val assetLoader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", object : WebViewAssetLoader.PathHandler {
                override fun handle(path: String): WebResourceResponse? {
                    if (path.endsWith(".mjs", ignoreCase = true)) {
                        return runCatching {
                            WebResourceResponse(
                                "application/javascript",
                                "UTF-8",
                                appContext.assets.open(path)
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

        runCatching {
            val webView = WebView(appContext).apply {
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
                            mainHandler.post {
                                if (cancelled.get() || finished.get()) return@post
                                refreshStallTimer("opening PDF")
                                val quotedPwd = JSONObject.quote(password.orEmpty())
                                flattenWebView?.evaluateJavascript("window.openPdfForFlatten($quotedPwd);", null)
                            }
                        }

                        @JavascriptInterface
                        fun onFlattenDocumentOpened(pageCount: Int) {
                            if (cancelled.get() || finished.get()) return
                            if (pageCount <= 0) {
                                fail("PDF has no printable pages")
                                return
                            }
                            totalPagesCount = pageCount
                            workerScope.launch {
                                runCatching {
                                    pdfDocument = PdfDocument()
                                    outFile.parentFile?.mkdirs()
                                    if (outFile.exists()) outFile.delete()
                                }.onSuccess {
                                    requestNextPage(1)
                                }.onFailure { err ->
                                    fail("Unable to initialize print document", err)
                                }
                            }
                        }

                        @JavascriptInterface
                        fun onFlattenPageRendered(
                            pageNumber: Int,
                            pageWidthPt: Int,
                            pageHeightPt: Int,
                            dataUrl: String
                        ) {
                            if (cancelled.get() || finished.get()) return
                            workerScope.launch {
                                val stepResult = runCatching {
                                    val base64Idx = dataUrl.indexOf("base64,")
                                    val payload = if (base64Idx >= 0) {
                                        dataUrl.substring(base64Idx + 7)
                                    } else {
                                        dataUrl
                                    }
                                    val encodedBytes = Base64.decode(payload, Base64.DEFAULT)
                                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                                    BitmapFactory.decodeByteArray(encodedBytes, 0, encodedBytes.size, bounds)
                                    val decodedW = bounds.outWidth.coerceAtLeast(1)
                                    val decodedH = bounds.outHeight.coerceAtLeast(1)

                                    val existing = reusableBitmap
                                    val decodeOpts = BitmapFactory.Options().apply {
                                        inPreferredConfig = Bitmap.Config.ARGB_8888
                                        inMutable = true
                                        if (existing != null &&
                                            !existing.isRecycled &&
                                            existing.isMutable &&
                                            existing.width == decodedW &&
                                            existing.height == decodedH
                                        ) {
                                            inBitmap = existing
                                        }
                                    }
                                    val pageBitmap = BitmapFactory.decodeByteArray(encodedBytes, 0, encodedBytes.size, decodeOpts)
                                        ?: error("Failed decoding rendered page $pageNumber")

                                    val activeBmp = if (existing == null || existing.isRecycled || existing.width != pageBitmap.width || existing.height != pageBitmap.height) {
                                        if (existing != null && existing !== pageBitmap && !existing.isRecycled) {
                                            existing.recycle()
                                        }
                                        reusableBitmap = pageBitmap
                                        pageBitmap
                                    } else {
                                        if (pageBitmap !== existing) {
                                            Canvas(existing).apply {
                                                drawColor(Color.WHITE)
                                                drawBitmap(pageBitmap, 0f, 0f, null)
                                            }
                                            pageBitmap.recycle()
                                        }
                                        existing
                                    }

                                    val doc = pdfDocument ?: error("PdfDocument closed")
                                    val safeW = pageWidthPt.coerceAtLeast(72)
                                    val safeH = pageHeightPt.coerceAtLeast(72)
                                    val pageInfo = PdfDocument.PageInfo.Builder(safeW, safeH, pageNumber).create()
                                    val pdfPage = doc.startPage(pageInfo)
                                    try {
                                        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
                                        pdfPage.canvas.drawColor(Color.WHITE)
                                        pdfPage.canvas.drawBitmap(
                                            activeBmp,
                                            null,
                                            RectF(0f, 0f, safeW.toFloat(), safeH.toFloat()),
                                            paint
                                        )
                                    } finally {
                                        doc.finishPage(pdfPage)
                                    }

                                    if (pageNumber >= totalPagesCount) {
                                        outFile.parentFile?.mkdirs()
                                        FileOutputStream(outFile).use { fos ->
                                            doc.writeTo(fos)
                                            fos.flush()
                                        }
                                        true
                                    } else {
                                        false
                                    }
                                }

                                stepResult.onSuccess { isDone ->
                                    if (cancelled.get() || finished.get()) return@onSuccess
                                    if (isDone) {
                                        if (finished.compareAndSet(false, true)) {
                                            stallTimeoutRunnable?.let(mainHandler::removeCallbacks)
                                            runCatching { pdfDocument?.close() }
                                            pdfDocument = null
                                            runCatching { reusableBitmap?.recycle() }
                                            reusableBitmap = null
                                            mainHandler.post {
                                                flattenWebView?.let { web ->
                                                    runCatching {
                                                        web.evaluateJavascript("if (window.disposeFlattenPrint) disposeFlattenPrint();", null)
                                                        web.stopLoading()
                                                        web.removeJavascriptInterface("Android")
                                                        web.destroy()
                                                    }
                                                }
                                                flattenWebView = null
                                                onSuccess(outFile)
                                            }
                                            workerScope.cancel()
                                            workerExecutor.shutdown()
                                        }
                                    } else {
                                        requestNextPage(pageNumber + 1)
                                    }
                                }.onFailure { err ->
                                    fail("Page $pageNumber flatten error: ${err.message}", err)
                                }
                            }
                        }

                        @JavascriptInterface
                        fun onFlattenError(message: String) {
                            fail(message.ifBlank { "Unable to flatten PDF" })
                        }

                        @JavascriptInterface
                        fun onPdfError(message: String) {
                            fail(message.ifBlank { "Unable to read PDF" })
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

                    override fun onRenderProcessGone(
                        view: WebView,
                        detail: RenderProcessGoneDetail?
                    ): Boolean {
                        fail("WebView renderer stopped during print preparation")
                        return true
                    }
                }
            }
            flattenWebView = webView
            refreshStallTimer("loading PDF.js")
            webView.loadUrl(PDF_FLATTEN_URL)
        }.onFailure { err ->
            fail("Failed to start PDF flatten renderer", err)
        }
    }

    return handle
}
