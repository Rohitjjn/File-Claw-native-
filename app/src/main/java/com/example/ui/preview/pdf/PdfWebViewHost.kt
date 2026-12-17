package com.example.ui.preview.pdf

import android.app.ActivityManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewAssetLoader
import com.example.core.format.PdfDoubleTapStateMachine
import com.example.core.format.PdfPagePixelSize
import com.example.core.format.PdfRenderBudgetPolicy
import com.example.core.format.PdfRotationPolicy
import com.example.core.format.PdfZoomPolicy
import com.example.ui.preview.viewers.PdfSearchSnapshot
import java.io.File
import java.io.FileInputStream
import java.util.concurrent.atomic.AtomicBoolean
import org.json.JSONObject

private const val PDF_READER_ENTRY_URL = "https://appassets.androidplatform.net/assets/pdfjs/search.html"
private const val PDF_LIGHT_CANVAS_COLOR = 0xFFF0F0F0.toInt()

/** Local-only PDF.js WebView host preserving password auth, rotation, search, bookmarks, and crisp zoom. */
@Composable
internal fun PdfWebViewHost(
    filePath: String,
    reloadKey: Int,
    viewRotation: Int,
    searchQuery: String,
    selectedMatchIndex: Int,
    scrollToPage: Int?,
    scrollToken: Int,
    savedPage: Int,
    onScrollToPageHandled: () -> Unit,
    onWebViewChanged: (WebView?) -> Unit,
    onJavascriptReady: () -> Unit,
    onDocumentLoaded: (Int) -> Unit,
    onPageChanged: (Int, Int) -> Unit,
    onSearchSnapshot: (PdfSearchSnapshot, Boolean) -> Unit,
    onSearchError: (String) -> Unit,
    onPasswordRequired: (Int) -> Unit,
    onError: (String) -> Unit,
    onSingleTap: () -> Unit,
    onScrollProgress: (Float, Int, Int) -> Unit = { _, _, _ -> },
    onRendererGone: () -> Unit,
    onPageRenderFailed: (Int, String) -> Unit = { _, _ -> },
    onRouteSample: (List<PdfPagePixelSize>) -> Unit = {},
    onResetFlagsForReload: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val pdfFile = remember(filePath) { File(filePath) }
    val assetLoader = remember(context, filePath) {
        val defaultAssetsHandler = WebViewAssetLoader.AssetsPathHandler(context)
        WebViewAssetLoader.Builder()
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
    }

    var webViewRef by remember(filePath, reloadKey) { mutableStateOf<WebView?>(null) }
    var isJavascriptReady by remember(filePath, reloadKey) { mutableStateOf(false) }
    var isPdfReady by remember(filePath, reloadKey) { mutableStateOf(false) }
    val doubleTapStateMachine = remember(filePath, reloadKey) { PdfDoubleTapStateMachine(filePath) }
    var gestureController by remember(filePath, reloadKey) { mutableStateOf<PdfGestureController?>(null) }

    val zoomSettleHandler = remember(filePath, reloadKey) { Handler(Looper.getMainLooper()) }
    DisposableEffect(filePath, reloadKey) {
        onDispose {
            zoomSettleHandler.removeCallbacksAndMessages(null)
            gestureController?.reset()
            doubleTapStateMachine.reset(filePath)
        }
    }

    val latestSearchSnapshot = rememberUpdatedState(onSearchSnapshot)
    val latestSearchError = rememberUpdatedState(onSearchError)
    val latestPageChanged = rememberUpdatedState(onPageChanged)
    val latestSingleTap = rememberUpdatedState(onSingleTap)
    val latestDocumentLoaded = rememberUpdatedState(onDocumentLoaded)
    val latestPasswordRequired = rememberUpdatedState(onPasswordRequired)
    val latestError = rememberUpdatedState(onError)
    val latestJavascriptReady = rememberUpdatedState(onJavascriptReady)
    val latestRendererGone = rememberUpdatedState(onRendererGone)
    val latestResetFlags = rememberUpdatedState(onResetFlagsForReload)
    val latestWebViewChanged = rememberUpdatedState(onWebViewChanged)
    val latestScrollProgress = rememberUpdatedState(onScrollProgress)
    val latestPageRenderFailed = rememberUpdatedState(onPageRenderFailed)
    val latestRouteSample = rememberUpdatedState(onRouteSample)

    DisposableEffect(context, filePath, reloadKey) {
        val appContext = context.applicationContext
        val trimCallbacks = object : ComponentCallbacks2 {
            override fun onTrimMemory(level: Int) {
                if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
                    zoomSettleHandler.post {
                        webViewRef?.evaluateJavascript(
                            "if (window.trimPdfMemory) trimPdfMemory($level);",
                            null
                        )
                    }
                }
            }

            override fun onConfigurationChanged(newConfig: Configuration) = Unit

            @Deprecated("Deprecated in Java")
            override fun onLowMemory() {
                onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)
            }
        }
        appContext.registerComponentCallbacks(trimCallbacks)
        onDispose {
            runCatching { appContext.unregisterComponentCallbacks(trimCallbacks) }
        }
    }

    LaunchedEffect(webViewRef, isJavascriptReady, isPdfReady, searchQuery) {
        val webView = webViewRef ?: return@LaunchedEffect
        if (isJavascriptReady && isPdfReady) {
            val query = JSONObject.quote(searchQuery)
            webView.evaluateJavascript("searchPdf($query);", null)
        }
    }

    LaunchedEffect(webViewRef, isPdfReady, viewRotation) {
        val webView = webViewRef ?: return@LaunchedEffect
        if (isPdfReady) {
            val normalized = PdfRotationPolicy.normalize(viewRotation)
            webView.evaluateJavascript("if (window.setPageRotation) setPageRotation($normalized);", null)
        }
    }

    LaunchedEffect(webViewRef, isJavascriptReady, selectedMatchIndex) {
        val webView = webViewRef ?: return@LaunchedEffect
        if (isJavascriptReady) {
            webView.evaluateJavascript("showPdfSearchMatch($selectedMatchIndex);", null)
        }
    }

    LaunchedEffect(webViewRef, isPdfReady, scrollToPage, scrollToken) {
        val webView = webViewRef ?: return@LaunchedEffect
        if (isPdfReady && scrollToPage != null) {
            webView.evaluateJavascript("gotoPdfPage(${scrollToPage + 1});", null)
            onScrollToPageHandled()
        }
    }

    LaunchedEffect(webViewRef, isPdfReady, savedPage) {
        val webView = webViewRef ?: return@LaunchedEffect
        if (isPdfReady && savedPage > 0 && scrollToPage == null) {
            webView.evaluateJavascript("gotoPdfPage(${savedPage + 1});", null)
        }
    }

    val pdfQualityBudgetBytes = remember(filePath) {
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        PdfRenderBudgetPolicy.totalCanvasBytes(
            isLowRamDevice = activityManager?.isLowRamDevice == true,
            memoryClassMb = activityManager?.memoryClass
        )
    }
    LaunchedEffect(webViewRef, isJavascriptReady, pdfQualityBudgetBytes) {
        val webView = webViewRef ?: return@LaunchedEffect
        if (isJavascriptReady) {
            webView.evaluateJavascript(
                "if (window.setPdfQualityBudget) setPdfQualityBudget($pdfQualityBudgetBytes);",
                null
            )
        }
    }

    key(filePath, reloadKey) {
        val alive = remember(filePath, reloadKey) { AtomicBoolean(true) }
        AndroidView(
            modifier = modifier.fillMaxSize().clipToBounds(),
            factory = { viewContext ->
                lateinit var web: WebView
                alive.set(true)
                web = WebView(viewContext).apply {
                    layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    webViewRef = this
                    latestWebViewChanged.value(this)
                    setBackgroundColor(PDF_LIGHT_CANVAS_COLOR)
                    settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = false
                        allowFileAccess = false
                        allowContentAccess = false
                        builtInZoomControls = true
                        displayZoomControls = false
                        setSupportZoom(true)
                        useWideViewPort = true
                        loadWithOverviewMode = false
                        cacheMode = WebSettings.LOAD_NO_CACHE
                    }
                    gestureController = installPdfGestureListeners(
                        isActive = alive::get,
                        onSingleTapConfirmed = { event ->
                            dispatchPdfSingleTapIfNotInteractive(
                                event = event,
                                onTap = { latestSingleTap.value() },
                                isActive = alive::get
                            )
                        },
                        onDoubleTap = { event ->
                            animatePdfDoubleTapZoom(
                                event = event,
                                isActive = alive::get,
                                stateMachine = doubleTapStateMachine
                            )
                        }
                    )
                    addJavascriptInterface(
                        PdfJsBridge(
                            context = viewContext,
                            isCurrent = { alive.get() },
                            onReady = {
                                isJavascriptReady = true
                                latestJavascriptReady.value()
                            },
                            onDocumentLoaded = { pageCount ->
                                doubleTapStateMachine.onDocumentLoaded()
                                doubleTapStateMachine.onAnchorSpaceInitialized()
                                isPdfReady = true
                                latestDocumentLoaded.value(pageCount)
                            },
                            onPageChanged = { page, pageCount ->
                                latestPageChanged.value(page, pageCount)
                            },
                            onSearchSnapshot = { snapshot, searching ->
                                latestSearchSnapshot.value(snapshot, searching)
                            },
                            onSearchError = { message ->
                                latestSearchError.value(message)
                            },
                            onPasswordRequired = { reason ->
                                latestPasswordRequired.value(reason)
                            },
                            onError = { message ->
                                isPdfReady = false
                                latestError.value(message)
                            },
                            onSingleTap = {
                                latestSingleTap.value()
                            },
                            onScrollProgress = { progress, page, pageCount ->
                                latestScrollProgress.value(progress, page, pageCount)
                            },
                            onPageRenderFailed = { page, reason ->
                                latestPageRenderFailed.value(page, reason)
                            },
                            onRouteSample = { samples ->
                                latestRouteSample.value(samples)
                            },
                            getPdfByteLength = {
                                if (pdfFile.isFile) pdfFile.length() else 0L
                            }
                        ),
                        "Android"
                    )
                    webViewClient = PdfWebViewClient(
                        pdfFile = pdfFile,
                        assetLoader = assetLoader,
                        zoomSettleHandler = zoomSettleHandler,
                        isActive = { alive.get() },
                        onRendererGone = {
                            isPdfReady = false
                            isJavascriptReady = false
                            doubleTapStateMachine.reset(filePath)
                            latestRendererGone.value()
                        },
                        onPageFinished = { view ->
                            val density = view.resources.displayMetrics.density.takeIf { it > 0f } ?: 1f
                            @Suppress("DEPRECATION")
                            val cssScale = (view.scale / density).takeIf { it.isFinite() && it > 0f }
                                ?: PdfZoomPolicy.DEFAULT_ZOOM
                            doubleTapStateMachine.onPageFinished(cssScale)
                            doubleTapStateMachine.onAnchorSpaceInitialized(cssScale)
                        },
                        onScaleUpdated = { newScale ->
                            val density = resources.displayMetrics.density.takeIf { it > 0f } ?: 1f
                            if (newScale.isFinite() && newScale > 0f) {
                                doubleTapStateMachine.onScaleUpdated(newScale / density)
                            }
                        }
                    )
                    webChromeClient = object : WebChromeClient() {
                        override fun onConsoleMessage(message: ConsoleMessage?): Boolean {
                            Log.d(
                                "PdfJsReader",
                                "${message?.message()} -- line ${message?.lineNumber()} ${message?.sourceId()}"
                            )
                            return true
                        }
                    }
                }
                web
            },
            update = { webView ->
                webViewRef = webView
                latestWebViewChanged.value(webView)
                webView.setBackgroundColor(PDF_LIGHT_CANVAS_COLOR)
                if (webView.tag != filePath) {
                    webView.tag = filePath
                    isJavascriptReady = false
                    isPdfReady = false
                    gestureController?.reset()
                    doubleTapStateMachine.reset(filePath)
                    latestResetFlags.value()
                    webView.loadUrl(PDF_READER_ENTRY_URL)
                }
            },
            onRelease = { webView ->
                alive.set(false)
                zoomSettleHandler.removeCallbacksAndMessages(null)
                gestureController?.reset()
                gestureController = null
                doubleTapStateMachine.reset(filePath)
                webViewRef = null
                latestWebViewChanged.value(null)
                webView.evaluateJavascript("if (window.disposePdfReader) disposePdfReader();", null)
                webView.stopLoading()
                webView.clearHistory()
                webView.removeJavascriptInterface("Android")
                webView.destroy()
            }
        )
    }
}
