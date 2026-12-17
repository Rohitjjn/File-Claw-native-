package com.example.ui.preview.docx

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.fillMaxSize
import android.view.ViewGroup
import android.widget.FrameLayout
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewAssetLoader
import com.example.core.format.DocxDoubleTapStateMachine
import java.io.File
import java.io.FileInputStream

/** Local-only renderer host with an asset-loader stream for the selected DOCX. */
@Composable
internal fun DocxWebViewHost(
    file: File,
    generation: Long,
    dark: Boolean,
    paper: String,
    pagePaper: String,
    ink: String,
    edge: String,
    searchQuery: String,
    next: Int,
    previous: Int,
    scrollToPage: Int?,
    pageJumpToken: Int = 0,
    onVisualRender: (Long, Int, Int, Int, Int) -> Unit,
    onPageChanged: (Int, Int) -> Unit,
    onProgress: (Long, Long, Long) -> Unit,
    onFailure: (Long, String) -> Unit,
    onSearch: (Int, Int, Boolean) -> Unit,
    onZoom: (Float) -> Unit,
    onTap: () -> Unit,
    onCreated: (WebView?) -> Unit,
    onScrollProgress: (Float, Int, Int) -> Unit = { _, _, _ -> },
    modifier: Modifier = Modifier
) {
    var searchCursor by remember(generation) { mutableStateOf(DocxSearchController.Cursor()) }
    var viewerReady by remember(generation) { mutableStateOf(false) }
    var lastPage by remember(generation) { mutableStateOf<Int?>(null) }
    var lastJumpToken by remember(generation) { mutableIntStateOf(-1) }
    var lastThemeKey by remember(generation) { mutableStateOf<String?>(null) }
    val alive = remember(generation) { java.util.concurrent.atomic.AtomicBoolean(true) }
    val doubleTapStateMachine = remember(generation) { DocxDoubleTapStateMachine("${file.absolutePath}#$generation") }
    AndroidView(
        modifier = modifier.fillMaxSize().clipToBounds(),
        factory = { context ->
            lateinit var web: WebView
            var nativeFitScale = 1f
            alive.set(true)
            val loader = WebViewAssetLoader.Builder()
                .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(context))
                .addPathHandler("/docx-src/", object : WebViewAssetLoader.PathHandler {
                    override fun handle(path: String): WebResourceResponse? {
                        if (path != "document.docx" || !file.isFile) return null
                        val size = file.length()
                        return runCatching {
                            WebResourceResponse(
                                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                                null, 200, "OK", mapOf("Content-Length" to size.toString()),
                                FileInputStream(file)
                            )
                        }.getOrNull()
                    }
                }).build()
            // This WebView is the phone preview only: its fit transform and native zoom are not
            // printable state. DocxPrintController asks FilePrintHelper for a fresh print-mode WebView.
            web = WebView(context).apply {
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                setBackgroundColor(android.graphics.Color.parseColor(paper))
                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = false
                    allowFileAccess = false
                    allowContentAccess = false
                    @Suppress("DEPRECATION")
                    allowFileAccessFromFileURLs = false
                    @Suppress("DEPRECATION")
                    allowUniversalAccessFromFileURLs = false
                    setSupportZoom(true)
                    builtInZoomControls = true
                    displayZoomControls = false
                    useWideViewPort = true
                    loadWithOverviewMode = false
                }
                installDocxGestureListeners(
                    isActive = alive::get,
                    onSingleTapConfirmed = { event ->
                        dispatchSingleTapIfNotLink(event, onTap, isActive = alive::get)
                    },
                    onDoubleTap = { event ->
                        animateDocxDoubleTapZoom(
                            event = event,
                            isActive = alive::get,
                            stateMachine = doubleTapStateMachine,
                            onScaleUpdate = onZoom
                        )
                    }
                )
                var visualStateRequestId = 0L
                val bridge = DocxJsBridge(
                    isCurrent = { alive.get() },
                    onVisualRender = { id, pages, height, width, visiblePages, renderedFitScale ->
                        if (id == generation && alive.get()) {
                            // DOM geometry is necessary but does not prove Chromium has committed
                            // the corresponding pixels. Hold Compose readiness until that frame.
                            web.postVisualStateCallback(
                                ++visualStateRequestId,
                                object : WebView.VisualStateCallback() {
                                    override fun onComplete(requestId: Long) {
                                        if (alive.get() && id == generation) {
                                            nativeFitScale = renderedFitScale.coerceAtLeast(0.01f)
                                            web.evaluateJavascript(
                                                "(function(){if(!window.__docxNativeFitScale)window.__docxNativeFitScale=$nativeFitScale;if(window.DocxViewer&&DocxViewer.initZoomAnchorSpace)DocxViewer.initZoomAnchorSpace();})()",
                                                null
                                            )
                                            viewerReady = true
                                            doubleTapStateMachine.onDocumentLoaded(com.example.core.format.DocxZoomPolicy.DEFAULT_ZOOM)
                                            doubleTapStateMachine.onAnchorSpaceInitialized()
                                            onZoom(com.example.core.format.DocxZoomPolicy.DEFAULT_ZOOM)
                                            onVisualRender(id, pages, height, width, visiblePages)
                                        }
                                    }
                                }
                            )
                        }
                    },
                    onPageChanged = onPageChanged,
                    onProgress = { id, loaded, total -> if (id == generation) onProgress(id, loaded, total) },
                    onFailure = { id, code -> if (id == generation) onFailure(id, code) },
                    onSearch = onSearch,
                    onScrollProgress = onScrollProgress
                )
                addJavascriptInterface(bridge, "DocxBridge")
                webViewClient = DocxWebViewClient(
                    assets = loader,
                    onFailure = { code -> if (alive.get()) onFailure(generation, code) },
                    onExternalUrl = { uri ->
                        launchDocxExternalLink(context, uri) {
                            Toast.makeText(context.applicationContext, "No app can open this link.", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onPageFinished = { page ->
                        if (alive.get() && page === web) {
                            doubleTapStateMachine.onPageFinished()
                            lastThemeKey = "$dark|$paper|$pagePaper|$ink|$edge"
                            page.evaluateJavascript(
                                "DocxViewer.setTheme($dark,${org.json.JSONObject.quote(paper)},${org.json.JSONObject.quote(pagePaper)},${org.json.JSONObject.quote(ink)},${org.json.JSONObject.quote(edge)});", null
                            )
                        }
                    },
                    onScaleChanged = { scale ->
                        if (alive.get()) {
                            val relZoom = com.example.core.format.DocxZoomPolicy.fromWebViewScale(
                                scale, web.resources.displayMetrics.density, nativeFitScale
                            )
                            doubleTapStateMachine.onScaleUpdated(relZoom)
                            onZoom(relZoom)
                        }
                    }
                )
                onCreated(this)
                val url = "https://appassets.androidplatform.net/assets/docx_viewer/index.html?file=" +
                    android.net.Uri.encode("https://appassets.androidplatform.net/docx-src/document.docx") +
                    "&generation=$generation&dark=${if (dark) 1 else 0}"
                loadUrl(url)
            }
            web
        },
        update = { web ->
            web.setBackgroundColor(android.graphics.Color.parseColor(paper))
            if (web.progress >= 100 && viewerReady) {
                val plan = DocxSearchController.plan(searchCursor, searchQuery, next, previous)
                searchCursor = plan.cursor
                val themeKey = "$dark|$paper|$pagePaper|$ink|$edge"
                val shouldApplyTheme = themeKey != lastThemeKey
                if (shouldApplyTheme) lastThemeKey = themeKey
                val shouldGoToPage = scrollToPage != null &&
                    (pageJumpToken != lastJumpToken || (pageJumpToken == 0 && scrollToPage != lastPage))
                val actions = buildString {
                    if (shouldApplyTheme) {
                        append("DocxViewer.setTheme($dark,${org.json.JSONObject.quote(paper)},${org.json.JSONObject.quote(pagePaper)},${org.json.JSONObject.quote(ink)},${org.json.JSONObject.quote(edge)});")
                    }
                    if (shouldGoToPage) {
                        append("DocxViewer.goToPage($scrollToPage);")
                        lastPage = scrollToPage
                        lastJumpToken = pageJumpToken
                    }
                    plan.commands.forEach { command ->
                        when (command) {
                            is DocxSearchController.Command.Search -> append("DocxViewer.search(${org.json.JSONObject.quote(command.query)});")
                            DocxSearchController.Command.Next -> append("DocxViewer.next();")
                            DocxSearchController.Command.Previous -> append("DocxViewer.previous();")
                            DocxSearchController.Command.Clear -> append("DocxViewer.clearSearch();")
                        }
                    }
                }
                if (actions.isNotEmpty()) web.evaluateJavascript(actions, null)
            }
        },
        onRelease = { web ->
            alive.set(false)
            doubleTapStateMachine.reset(file.absolutePath)
            onCreated(null)
            web.stopLoading()
            web.clearHistory()
            web.removeJavascriptInterface("DocxBridge")
            web.destroy()
        }
    )
}
