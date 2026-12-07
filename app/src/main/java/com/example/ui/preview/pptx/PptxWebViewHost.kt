package com.example.ui.preview.pptx

import android.annotation.SuppressLint
import android.os.Build
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewAssetLoader
import com.example.data.RecentFileEntity
import com.example.ui.component.PremiumLoadingIndicator
import com.example.ui.preview.viewers.installSingleTapToggle
import java.io.File
import java.io.FileInputStream
import kotlin.math.roundToInt

/**
 * Memory-safe OOXML presentation WebView host that streams local presentation bytes via
 * [WebViewAssetLoader] (avoiding multi-megabyte Base64 allocations), handles renderer crashes
 * gracefully, and destroys WebView buffers cleanly on dispose.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun PptxWebViewHost(
    fileEntity: RecentFileEntity,
    viewerState: PptxViewerState,
    isNightMode: Boolean,
    isLowRamProfile: Boolean,
    topOffsetPx: Float,
    searchQuery: String,
    searchTriggerNext: Int,
    searchTriggerPrev: Int,
    onSingleTap: () -> Unit,
    onSearchResultCount: (Int, Int, Boolean) -> Unit,
    onRenderFallbackRequested: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    var isWebViewLoading by remember(fileEntity.path) { mutableStateOf(true) }
    var isPageFinished by remember(fileEntity.path) { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    val latestSingleTap = rememberUpdatedState(onSingleTap)
    val latestFallback = rememberUpdatedState(onRenderFallbackRequested)
    val latestSearchCallback = rememberUpdatedState(onSearchResultCount)

    val sourceFile = remember(fileEntity.path) { File(fileEntity.path) }
    val assetLoader = remember(fileEntity.path) {
        WebViewAssetLoader.Builder()
            .setDomain("appassets.androidplatform.net")
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(context))
            .addPathHandler("/pptx-src/", WebViewAssetLoader.PathHandler { path ->
                if (path == "presentation.pptx" && sourceFile.exists() && sourceFile.isFile) {
                    runCatching {
                        WebResourceResponse(
                            "application/vnd.openxmlformats-officedocument.presentationml.presentation",
                            null,
                            FileInputStream(sourceFile)
                        )
                    }.getOrNull()
                } else {
                    null
                }
            })
            .build()
    }

    val topOffsetCssPx = remember(topOffsetPx, density) {
        (topOffsetPx / density.density).coerceAtLeast(0f).roundToInt()
    }

    DisposableEffect(fileEntity.path) {
        onDispose {
            webViewRef?.let { wv ->
                wv.stopLoading()
                wv.clearHistory()
                wv.clearCache(true)
                wv.destroy()
            }
            webViewRef = null
        }
    }

    LaunchedEffect(isPageFinished, topOffsetCssPx) {
        if (isPageFinished) {
            webViewRef?.evaluateJavascript("if(window.setTopInsetPx) setTopInsetPx($topOffsetCssPx);", null)
        }
    }

    LaunchedEffect(isPageFinished, isNightMode) {
        if (isPageFinished) {
            webViewRef?.evaluateJavascript("if(window.setTheme) setTheme($isNightMode);", null)
        }
    }

    LaunchedEffect(isPageFinished, viewerState.scrollRequestToken) {
        val target = viewerState.requestedSlide ?: return@LaunchedEffect
        if (isPageFinished) {
            webViewRef?.evaluateJavascript("if(window.goToSlide) goToSlide($target);", null)
            viewerState.consumeScrollRequest()
        }
    }

    LaunchedEffect(searchQuery) {
        val wv = webViewRef ?: return@LaunchedEffect
        if (searchQuery.isBlank()) {
            wv.clearMatches()
            latestSearchCallback.value(0, 0, false)
        } else {
            wv.findAllAsync(searchQuery)
        }
    }

    LaunchedEffect(searchTriggerNext) {
        if (searchTriggerNext > 0 && searchQuery.isNotBlank()) {
            webViewRef?.findNext(true)
        }
    }

    LaunchedEffect(searchTriggerPrev) {
        if (searchTriggerPrev > 0 && searchQuery.isNotBlank()) {
            webViewRef?.findNext(false)
        }
    }

    val bgColor = if (isNightMode) Color(0xFF151514) else Color(0xFFfaf9f5)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(bgColor)
            .testTag("pptx_webview_host")
    ) {
        AndroidView(
            factory = { ctx ->
                WebView(ctx).apply {
                    webViewRef = this
                    installSingleTapToggle(onSingleTap = { latestSingleTap.value() })
                    settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        allowFileAccess = false
                        allowContentAccess = false
                        cacheMode = if (isLowRamProfile) WebSettings.LOAD_NO_CACHE else WebSettings.LOAD_DEFAULT
                        builtInZoomControls = true
                        displayZoomControls = false
                        setSupportZoom(true)
                        useWideViewPort = true
                        loadWithOverviewMode = true
                    }
                    setFindListener { activeOrdinal, numberOfMatches, isDoneCounting ->
                        if (isDoneCounting) {
                            latestSearchCallback.value(numberOfMatches, activeOrdinal, false)
                        }
                    }
                    setBackgroundColor(if (isNightMode) 0xFF151514.toInt() else 0xFFFAF9F5.toInt())

                    addJavascriptInterface(object {
                        @JavascriptInterface
                        fun onDocumentLoaded(totalPages: Int) {
                            post {
                                viewerState.updateSlideProgress(1, totalPages.coerceAtLeast(1))
                                isWebViewLoading = false
                            }
                        }

                        @JavascriptInterface
                        fun onSlideProgress(slide: Int, total: Int, @Suppress("UNUSED_PARAMETER") fraction: Double) {
                            post {
                                viewerState.updateSlideProgress(slide, total)
                            }
                        }

                        @JavascriptInterface
                        fun onDocumentError(error: String) {
                            post {
                                isWebViewLoading = false
                                latestFallback.value(error)
                            }
                        }
                    }, "Android")

                    webViewClient = object : WebViewClient() {
                        override fun shouldInterceptRequest(
                            view: WebView,
                            request: WebResourceRequest
                        ): WebResourceResponse? = assetLoader.shouldInterceptRequest(request.url)

                        override fun shouldOverrideUrlLoading(
                            view: WebView,
                            request: WebResourceRequest
                        ): Boolean = request.url.host != "appassets.androidplatform.net"

                        override fun onPageFinished(view: WebView?, url: String?) {
                            isPageFinished = true
                            val streamUrl = "https://appassets.androidplatform.net/pptx-src/presentation.pptx"
                            view?.evaluateJavascript(
                                "loadPptxFromUrl('$streamUrl', $isNightMode, $topOffsetCssPx);",
                                null
                            )
                        }

                        override fun onRenderProcessGone(
                            view: WebView?,
                            detail: RenderProcessGoneDetail?
                        ): Boolean {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                isWebViewLoading = false
                                latestFallback.value("WebView renderer recycled under memory pressure.")
                                return true
                            }
                            return false
                        }
                    }

                    webChromeClient = object : WebChromeClient() {
                        override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean = true
                    }

                    loadUrl("https://appassets.androidplatform.net/assets/editor/pptx_editor.html")
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        if (isWebViewLoading) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(bgColor),
                contentAlignment = Alignment.Center
            ) {
                PremiumLoadingIndicator(text = "Loading Presentation...")
            }
        }
    }
}
