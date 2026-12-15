package com.example.ui.preview.pdf

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableIntStateOf
import com.example.core.format.PdfFallbackBitmapPolicy
import com.example.core.format.PdfRotationPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

private val FallbackCanvasColor = Color(0xFFF0F0F0)

/**
 * Lightweight native Android [PdfRenderer] fallback viewer used automatically if the
 * Chromium WebView renderer process is terminated under heavy PDF memory pressure.
 * Renders only currently visible pages sequentially into a small bounded [LruCache].
 */
@Composable
internal fun NativePdfFallbackView(
    filePath: String,
    viewRotation: Int,
    scrollToPage: Int?,
    scrollToken: Int,
    onScrollToPageHandled: () -> Unit,
    onDocumentLoaded: (Int) -> Unit,
    onPageChanged: (Int, Int) -> Unit,
    onSingleTap: () -> Unit,
    onFallbackError: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val file = remember(filePath) { File(filePath) }
    val mutex = remember(filePath) { Mutex() }
    var pfd by remember(filePath) { mutableStateOf<ParcelFileDescriptor?>(null) }
    var renderer by remember(filePath) { mutableStateOf<PdfRenderer?>(null) }
    var pageRatios by remember(filePath) { mutableStateOf<List<Float>>(emptyList()) }

    val bitmapCache = remember(filePath) {
        val maxKb = (Runtime.getRuntime().maxMemory() / 1024L / 8L).toInt().coerceIn(8 * 1024, 32 * 1024)
        object : LruCache<String, Bitmap>(maxKb) {
            override fun sizeOf(key: String, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
        }
    }

    DisposableEffect(filePath) {
        onDispose {
            bitmapCache.evictAll()
            runCatching { renderer?.close() }
            runCatching { pfd?.close() }
            renderer = null
            pfd = null
        }
    }

    LaunchedEffect(filePath) {
        withContext(Dispatchers.IO) {
            runCatching {
                val descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                val pdfRenderer = PdfRenderer(descriptor)
                val count = pdfRenderer.pageCount
                if (count <= 0) {
                    pdfRenderer.close()
                    descriptor.close()
                    throw IllegalStateException("PDF contains no renderable pages.")
                }
                val ratios = ArrayList<Float>(count)
                pdfRenderer.openPage(0).use { first ->
                    val firstRatio = (first.width.toFloat() / max(1, first.height).toFloat()).coerceIn(0.25f, 4f)
                    repeat(count) { ratios.add(firstRatio) }
                }
                withContext(Dispatchers.Main) {
                    pfd = descriptor
                    renderer = pdfRenderer
                    pageRatios = ratios
                    onDocumentLoaded(count)
                    onPageChanged(1, count)
                }
            }.onFailure { err ->
                withContext(Dispatchers.Main) {
                    onFallbackError(err.message ?: "Unable to render PDF.")
                }
            }
        }
    }

    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val normalizedRotation = PdfRotationPolicy.normalize(viewRotation)
    val pageCount = pageRatios.size

    var zoomScale by remember { mutableFloatStateOf(1f) }
    var panOffset by remember { mutableStateOf(Offset.Zero) }
    val transformState = rememberTransformableState { zoomChange, offsetChange, _ ->
        val nextScale = (zoomScale * zoomChange).coerceIn(1f, 5f)
        zoomScale = nextScale
        panOffset = if (nextScale <= 1.02f) Offset.Zero else panOffset + offsetChange
    }

    LaunchedEffect(listState, pageCount) {
        if (pageCount <= 0) return@LaunchedEffect
        snapshotFlow { listState.firstVisibleItemIndex + 1 }
            .distinctUntilChanged()
            .collect { page ->
                onPageChanged(page.coerceIn(1, pageCount), pageCount)
            }
    }

    LaunchedEffect(scrollToPage, scrollToken, pageCount) {
        if (scrollToPage != null && pageCount > 0) {
            val idx = scrollToPage.coerceIn(0, pageCount - 1)
            listState.scrollToItem(idx)
            onScrollToPageHandled()
        }
    }

    val currentPage by remember {
        derivedStateOf { (listState.firstVisibleItemIndex + 1).coerceIn(1, max(1, pageCount)) }
    }
    val scrollFraction by remember(pageCount) {
        derivedStateOf {
            if (pageCount <= 1) 0f
            else (listState.firstVisibleItemIndex.toFloat() / (pageCount - 1).toFloat()).coerceIn(0f, 1f)
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(FallbackCanvasColor)
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { onSingleTap() },
                    onDoubleTap = {
                        if (zoomScale > 1.2f) {
                            zoomScale = 1f
                            panOffset = Offset.Zero
                        } else {
                            zoomScale = 2.4f
                        }
                    }
                )
            }
            .transformable(state = transformState)
    ) {
        val maxRenderWidthPx = constraints.maxWidth.coerceIn(480, 1440)

        if (renderer != null && pageCount > 0) {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = zoomScale
                        scaleY = zoomScale
                        translationX = panOffset.x
                        translationY = panOffset.y
                    }
            ) {
                items(pageCount, key = { it }) { pageIndex ->
                    val baseRatio = pageRatios.getOrElse(pageIndex) { 0.77f }
                    val displayRatio = if (normalizedRotation % 180 == 90) 1f / baseRatio else baseRatio
                    var retryAttempt by remember(pageIndex) { mutableIntStateOf(0) }
                    val cacheKey = "${pageIndex}_r${normalizedRotation}_w${maxRenderWidthPx}_a$retryAttempt"
                    var bitmap by remember(cacheKey) { mutableStateOf(bitmapCache.get(cacheKey)) }
                    var pageFailed by remember(cacheKey) { mutableStateOf(false) }

                    LaunchedEffect(cacheKey, renderer) {
                        if (bitmap != null || pageFailed) return@LaunchedEffect
                        val activeRenderer = renderer ?: return@LaunchedEffect
                        val rendered = withContext(Dispatchers.IO) {
                            mutex.withLock {
                                bitmapCache.get(cacheKey)?.let { return@withLock it }
                                runCatching {
                                    activeRenderer.openPage(pageIndex).use { page ->
                                        val isQuarter = normalizedRotation % 180 == 90
                                        val orientedW = if (isQuarter) page.height else page.width
                                        val orientedH = if (isQuarter) page.width else page.height
                                        val (bmpW, bmpH) = PdfFallbackBitmapPolicy.computeSafeDimensions(
                                            orientedWidth = orientedW,
                                            orientedHeight = orientedH,
                                            maxRenderWidthPx = maxRenderWidthPx
                                        )
                                        val bmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
                                        Canvas(bmp).drawColor(AndroidColor.WHITE)

                                        val matrix = Matrix().apply {
                                            postTranslate(-page.width / 2f, -page.height / 2f)
                                            postRotate(normalizedRotation.toFloat())
                                            val sx = bmpW.toFloat() / max(1, orientedW).toFloat()
                                            val sy = bmpH.toFloat() / max(1, orientedH).toFloat()
                                            postScale(sx, sy)
                                            postTranslate(bmpW / 2f, bmpH / 2f)
                                        }
                                        page.render(bmp, null, matrix, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                        bitmapCache.put(cacheKey, bmp)
                                        bmp
                                    }
                                }.getOrNull()
                            }
                        }
                        if (rendered != null) {
                            bitmap = rendered
                            pageFailed = false
                        } else {
                            pageFailed = true
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color.White,
                        shadowElevation = 3.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(displayRatio.coerceIn(0.3f, 3f))
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                            val bmp = bitmap
                            if (bmp != null && !bmp.isRecycled) {
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = "Page ${pageIndex + 1}",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else if (pageFailed) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        text = "Page ${pageIndex + 1} could not be rendered",
                                        color = Color(0xFF475569)
                                    )
                                    TextButton(onClick = { retryAttempt++ }) {
                                        Text("Retry")
                                    }
                                }
                            } else {
                                CircularProgressIndicator(
                                    color = Color.Black,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }
                    }
                }
            }

            if (pageCount > 1) {
                PdfPageScrubber(
                    currentPage = currentPage,
                    pageCount = pageCount,
                    scrollFraction = scrollFraction,
                    onScrubFraction = { frac ->
                        val targetIdx = ((pageCount - 1) * frac).roundToInt().coerceIn(0, pageCount - 1)
                        scope.launch { listState.scrollToItem(targetIdx) }
                    },
                    onJumpRequest = { page ->
                        val targetIdx = (page - 1).coerceIn(0, pageCount - 1)
                        scope.launch { listState.scrollToItem(targetIdx) }
                    },
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .navigationBarsPadding()
                        .padding(end = 2.dp)
                )
            }
        }
    }
}
