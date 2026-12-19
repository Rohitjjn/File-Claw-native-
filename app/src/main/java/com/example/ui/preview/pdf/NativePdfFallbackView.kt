package com.example.ui.preview.pdf

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.core.format.PdfFallbackBitmapPolicy
import com.example.core.format.PdfFastPathPolicy
import com.example.core.format.PdfRotationPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

private val FallbackCanvasColor = Color(0xFFF0F0F0)

/**
 * High-speed native Android [PdfRenderer] fallback viewer for scanned/heavy PDFs:
 * - Two-pass rendering: fast ~1.4 MP pass on open/scroll, crisp pass when settled
 * - Reuses a single mutex-protected scratch [Bitmap] buffer inside `32 MP / 32 MB` caps
 * - `+/- 2` page directional prefetch ordered by fling direction, cancelling on fling reversal
 * - ~64 MB on-disk LRU cache (`cacheDir/pdf_page_cache`) keyed by `path|size|mtime|page|budget`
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
    val context = LocalContext.current
    val file = remember(filePath) { File(filePath) }
    val fileSizeBytes = remember(filePath) { file.length() }
    val fileLastModified = remember(filePath) { file.lastModified() }
    val diskCache = remember(context) { PdfDiskPageCache(context.cacheDir) }
    val mutex = remember(filePath) { Mutex() }

    var pfd by remember(filePath) { mutableStateOf<ParcelFileDescriptor?>(null) }
    var renderer by remember(filePath) { mutableStateOf<PdfRenderer?>(null) }
    var pageRatios by remember(filePath) { mutableStateOf<List<Float>>(emptyList()) }
    var scratchRenderBitmap by remember(filePath) { mutableStateOf<Bitmap?>(null) }
    val firstPagePaintLogged = remember(filePath) { AtomicBoolean(false) }
    val fallbackOpenStartMs = remember(filePath) { SystemClock.uptimeMillis() }

    val bitmapCache = remember(filePath) {
        val maxKb = (Runtime.getRuntime().maxMemory() / 1024L / 8L).toInt().coerceIn(8 * 1024, 24 * 1024)
        object : LruCache<String, Bitmap>(maxKb) {
            override fun sizeOf(key: String, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
        }
    }

    DisposableEffect(filePath) {
        onDispose {
            bitmapCache.evictAll()
            scratchRenderBitmap?.let { if (!it.isRecycled) it.recycle() }
            scratchRenderBitmap = null
            runCatching { renderer?.close() }
            runCatching { pfd?.close() }
            renderer = null
            pfd = null
        }
    }

    LaunchedEffect(filePath) {
        val coldStart = SystemClock.uptimeMillis()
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
                if (BuildConfig.DEBUG) {
                    val coldMs = SystemClock.uptimeMillis() - coldStart
                    Log.d("PDF_PERF", "native-cold-open pages=$count cold-open=${coldMs}ms file=${file.name}")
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

    fun renderPageWithReusedBuffer(
        activeRenderer: PdfRenderer,
        pageIndex: Int,
        normalizedRotation: Int,
        maxRenderWidthPx: Int,
        pass: PdfFastPathPolicy.RenderPass
    ): Pair<Bitmap?, Float?> {
        val renderStart = SystemClock.uptimeMillis()
        val memKey = "${pageIndex}_r${normalizedRotation}_w${maxRenderWidthPx}_${pass.budgetTag}"
        bitmapCache.get(memKey)?.let { cached ->
            if (!cached.isRecycled) {
                if (BuildConfig.DEBUG) {
                    Log.d("PDF_PERF", "page=${pageIndex + 1} pass=${pass.budgetTag} mem-cache-hit=${SystemClock.uptimeMillis() - renderStart}ms")
                }
                return cached to null
            }
        }
        val diskHitStart = SystemClock.uptimeMillis()
        diskCache.get(
            path = filePath,
            sizeBytes = fileSizeBytes,
            lastModifiedMs = fileLastModified,
            pageIndex = pageIndex,
            budgetTag = "${normalizedRotation}_${maxRenderWidthPx}_${pass.budgetTag}"
        )?.let { diskBmp ->
            bitmapCache.put(memKey, diskBmp)
            if (BuildConfig.DEBUG) {
                Log.d("PDF_PERF", "page=${pageIndex + 1} pass=${pass.budgetTag} cache-hit=${SystemClock.uptimeMillis() - diskHitStart}ms (disk)")
            }
            return diskBmp to null
        }

        return runCatching {
            val decodeStart = SystemClock.uptimeMillis()
            activeRenderer.openPage(pageIndex).use { page ->
                val actualRatio = (page.width.toFloat() / max(1, page.height).toFloat()).coerceIn(0.25f, 4f)
                val isQuarter = normalizedRotation % 180 == 90
                val orientedW = if (isQuarter) page.height else page.width
                val orientedH = if (isQuarter) page.width else page.height
                val (bmpW, bmpH) = when (pass) {
                    PdfFastPathPolicy.RenderPass.FAST -> PdfFastPathPolicy.computeFastPassDimensions(
                        orientedWidth = orientedW,
                        orientedHeight = orientedH,
                        maxRenderWidthPx = maxRenderWidthPx
                    )
                    PdfFastPathPolicy.RenderPass.CRISP -> PdfFastPathPolicy.computeCrispPassDimensions(
                        orientedWidth = orientedW,
                        orientedHeight = orientedH,
                        maxRenderWidthPx = maxRenderWidthPx
                    )
                }

                // Enforce single reused scratch render buffer within 32 MP / 32 MB limits
                val existing = scratchRenderBitmap
                val scratch = if (existing == null || existing.isRecycled || existing.width < bmpW || existing.height < bmpH) {
                    existing?.let { if (!it.isRecycled) it.recycle() }
                    val (safeW, safeH) = PdfFallbackBitmapPolicy.computeSafeDimensions(
                        orientedWidth = max(bmpW, existing?.width ?: bmpW),
                        orientedHeight = max(bmpH, existing?.height ?: bmpH),
                        maxRenderWidthPx = maxRenderWidthPx
                    )
                    Bitmap.createBitmap(max(safeW, bmpW), max(safeH, bmpH), Bitmap.Config.ARGB_8888).also {
                        scratchRenderBitmap = it
                    }
                } else {
                    existing
                }

                val whitePaint = Paint().apply { color = AndroidColor.WHITE }
                Canvas(scratch).drawRect(0f, 0f, bmpW.toFloat(), bmpH.toFloat(), whitePaint)

                val matrix = Matrix().apply {
                    postTranslate(-page.width / 2f, -page.height / 2f)
                    postRotate(normalizedRotation.toFloat())
                    val sx = bmpW.toFloat() / max(1, orientedW).toFloat()
                    val sy = bmpH.toFloat() / max(1, orientedH).toFloat()
                    postScale(sx, sy)
                    postTranslate(bmpW / 2f, bmpH / 2f)
                }
                page.render(
                    scratch,
                    Rect(0, 0, bmpW, bmpH),
                    matrix,
                    PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY
                )
                val decodeMs = SystemClock.uptimeMillis() - decodeStart
                val snapshot = Bitmap.createBitmap(scratch, 0, 0, bmpW, bmpH)
                bitmapCache.put(memKey, snapshot)
                diskCache.put(
                    path = filePath,
                    sizeBytes = fileSizeBytes,
                    lastModifiedMs = fileLastModified,
                    pageIndex = pageIndex,
                    budgetTag = "${normalizedRotation}_${maxRenderWidthPx}_${pass.budgetTag}",
                    bitmap = snapshot
                )
                if (BuildConfig.DEBUG) {
                    val totalPaintMs = SystemClock.uptimeMillis() - renderStart
                    Log.d("PDF_PERF", "page=${pageIndex + 1} pass=${pass.budgetTag} ${bmpW}x${bmpH} decode=${decodeMs}ms per-page-paint=${totalPaintMs}ms")
                    if (firstPagePaintLogged.compareAndSet(false, true)) {
                        Log.d("PDF_PERF", "first-page-paint=${SystemClock.uptimeMillis() - fallbackOpenStartMs}ms page=${pageIndex + 1}")
                    }
                }
                snapshot to actualRatio
            }
        }.getOrElse { null to null }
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

        // Directional +/- 2 prefetch ordered by fling direction, cancelling opposite direction on reversal
        var previousFirstVisible by remember(filePath) { mutableIntStateOf(0) }
        var activePrefetchDirection by remember(filePath) { mutableStateOf(PdfFastPathPolicy.ScrollDirection.IDLE) }
        var prefetchJob by remember(filePath) { mutableStateOf<Job?>(null) }

        LaunchedEffect(renderer, pageCount, normalizedRotation, maxRenderWidthPx) {
            val activeRenderer = renderer ?: return@LaunchedEffect
            if (pageCount <= 1) return@LaunchedEffect
            snapshotFlow {
                val visible = listState.layoutInfo.visibleItemsInfo
                val first = visible.firstOrNull()?.index ?: listState.firstVisibleItemIndex
                val last = visible.lastOrNull()?.index ?: first
                first to last
            }
                .distinctUntilChanged()
                .collect { (firstVisible, lastVisible) ->
                    val newDir = PdfFastPathPolicy.detectScrollDirection(previousFirstVisible, firstVisible)
                    previousFirstVisible = firstVisible
                    if (PdfFastPathPolicy.shouldCancelPrefetch(activePrefetchDirection, newDir) || prefetchJob?.isActive == true) {
                        prefetchJob?.cancel()
                    }
                    activePrefetchDirection = newDir
                    val plan = PdfFastPathPolicy.computePrefetchPlan(
                        visibleStartIndex = firstVisible,
                        visibleEndIndex = lastVisible,
                        pageCount = pageCount,
                        direction = newDir
                    )
                    if (plan.isNotEmpty()) {
                        prefetchJob = scope.launch(Dispatchers.IO) {
                            delay(45L)
                            for (targetIdx in plan) {
                                ensureActive()
                                mutex.withLock {
                                    ensureActive()
                                    renderPageWithReusedBuffer(
                                        activeRenderer = activeRenderer,
                                        pageIndex = targetIdx,
                                        normalizedRotation = normalizedRotation,
                                        maxRenderWidthPx = maxRenderWidthPx,
                                        pass = PdfFastPathPolicy.RenderPass.FAST
                                    )
                                }
                            }
                        }
                    }
                }
        }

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
                    val fastKey = "${pageIndex}_r${normalizedRotation}_w${maxRenderWidthPx}_a${retryAttempt}_${PdfFastPathPolicy.RenderPass.FAST.budgetTag}"
                    val crispKey = "${pageIndex}_r${normalizedRotation}_w${maxRenderWidthPx}_a${retryAttempt}_${PdfFastPathPolicy.RenderPass.CRISP.budgetTag}"
                    var bitmap by remember(fastKey, crispKey) {
                        mutableStateOf(bitmapCache.get(crispKey) ?: bitmapCache.get(fastKey))
                    }
                    var isCrispReady by remember(crispKey) {
                        mutableStateOf(bitmapCache.get(crispKey) != null)
                    }
                    var pageFailed by remember(fastKey) { mutableStateOf(false) }

                    // Pass 1: Fast cache lookup or ~1.4 MP fast downscaled render
                    LaunchedEffect(fastKey, renderer) {
                        if (bitmap != null || pageFailed) return@LaunchedEffect
                        val activeRenderer = renderer ?: return@LaunchedEffect
                        val (rendered, actualRatio) = withContext(Dispatchers.IO) {
                            mutex.withLock {
                                renderPageWithReusedBuffer(
                                    activeRenderer = activeRenderer,
                                    pageIndex = pageIndex,
                                    normalizedRotation = normalizedRotation,
                                    maxRenderWidthPx = maxRenderWidthPx,
                                    pass = PdfFastPathPolicy.RenderPass.FAST
                                )
                            }
                        }
                        if (actualRatio != null && abs(actualRatio - baseRatio) > 0.03f) {
                            val updated = pageRatios.toMutableList()
                            if (pageIndex in updated.indices) {
                                updated[pageIndex] = actualRatio
                                pageRatios = updated
                            }
                        }
                        if (rendered != null) {
                            bitmap = rendered
                            pageFailed = false
                        } else {
                            pageFailed = true
                        }
                    }

                    // Pass 2: Settled crisp upgrade pass (only when scroll settles & crisp area meaningfully exceeds fast pass)
                    LaunchedEffect(crispKey, renderer, listState.isScrollInProgress, isCrispReady) {
                        if (isCrispReady || pageFailed || listState.isScrollInProgress) return@LaunchedEffect
                        val activeRenderer = renderer ?: return@LaunchedEffect
                        delay(110L)
                        if (listState.isScrollInProgress) return@LaunchedEffect
                        val (crispBmp, _) = withContext(Dispatchers.IO) {
                            mutex.withLock {
                                val currentBmp = bitmap
                                val crispDims = PdfFastPathPolicy.computeCrispPassDimensions(
                                    orientedWidth = (maxRenderWidthPx * 1.4f).roundToInt(),
                                    orientedHeight = ((maxRenderWidthPx * 1.4f) / baseRatio.coerceIn(0.25f, 4f)).roundToInt(),
                                    maxRenderWidthPx = maxRenderWidthPx
                                )
                                val currentDims = if (currentBmp != null && !currentBmp.isRecycled) {
                                    currentBmp.width to currentBmp.height
                                } else {
                                    0 to 0
                                }
                                if (currentBmp != null && !PdfFastPathPolicy.shouldUpgradeToCrisp(currentDims, crispDims)) {
                                    return@withLock currentBmp to null
                                }
                                renderPageWithReusedBuffer(
                                    activeRenderer = activeRenderer,
                                    pageIndex = pageIndex,
                                    normalizedRotation = normalizedRotation,
                                    maxRenderWidthPx = maxRenderWidthPx,
                                    pass = PdfFastPathPolicy.RenderPass.CRISP
                                )
                            }
                        }
                        if (crispBmp != null) {
                            bitmap = crispBmp
                            isCrispReady = true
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
