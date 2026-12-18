package com.example.ui.preview.pptx

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.format.DeckZoomPolicy
import com.example.core.format.PresentationSlideExtractor
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Full-bleed vertical PDF-style presentation deck viewer with `1.dp` slide separations,
 * sharp edges, `[1x, 4x]` pinch/pan/focal-double-tap zoom via [DeckZoomPolicy], lazy `±1`
 * image decoding, and a compact single-line outline badge for text-only `.ppt` / `.odp` decks.
 */
@Composable
fun PptxNativeDeckViewer(
    deck: PresentationSlideExtractor.PresentationDeck,
    viewerState: PptxViewerState,
    topOffsetPx: Float,
    searchQuery: String,
    searchTriggerNext: Int,
    searchTriggerPrev: Int,
    isDarkTheme: Boolean,
    onSingleTap: () -> Unit,
    onSearchResultCount: (Int, Int, Boolean) -> Unit,
    mediaLoader: PptxSlideMediaLoader? = null,
    onRetryExtract: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val listState = rememberLazyListState()
    val density = LocalDensity.current
    val topPaddingDp = with(density) { topOffsetPx.coerceAtLeast(0f).toDp() }
    val scope = rememberCoroutineScope()

    val filteredSlides = remember(deck.slides, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) deck.slides
        else deck.slides.filter { slide ->
            slide.title.contains(q, ignoreCase = true) ||
                slide.bodyParagraphs.any { it.contains(q, ignoreCase = true) } ||
                slide.textBoxes.any { box -> box.paragraphs.any { it.contains(q, ignoreCase = true) } } ||
                slide.tables.any { tbl -> tbl.rows.any { row -> row.any { it.contains(q, ignoreCase = true) } } } ||
                slide.charts.any { ch -> ch.title.contains(q, ignoreCase = true) } ||
                slide.speakerNotes.contains(q, ignoreCase = true)
        }
    }

    var activeMatchOrd by remember(deck.slides, searchQuery) { mutableIntStateOf(0) }
    var focusSlideNumber by remember(deck.slides) {
        mutableIntStateOf(deck.slides.firstOrNull()?.slideNumber ?: 1)
    }

    // Deck zoom/pan state backed by DeckZoomPolicy
    var zoomScale by remember(deck.sourceFilePath) { mutableFloatStateOf(DeckZoomPolicy.MIN_ZOOM) }
    var zoomPanX by remember(deck.sourceFilePath) { mutableFloatStateOf(0f) }
    var zoomPanY by remember(deck.sourceFilePath) { mutableFloatStateOf(0f) }
    var viewportSize by remember { mutableStateOf(IntSize.Zero) }

    fun resetZoomImmediate() {
        zoomScale = DeckZoomPolicy.MIN_ZOOM
        zoomPanX = 0f
        zoomPanY = 0f
    }

    val zoomEasing = remember { CubicBezierEasing(0.25f, 0.1f, 0.25f, 1f) }
    suspend fun animateZoomTo(target: DeckZoomPolicy.DeckTransformState) {
        val startScale = zoomScale
        val startPanX = zoomPanX
        val startPanY = zoomPanY
        val progress = Animatable(0f)
        progress.animateTo(1f, animationSpec = tween(durationMillis = 200, easing = zoomEasing)) {
            val t = value
            zoomScale = startScale + (target.scale - startScale) * t
            zoomPanX = startPanX + (target.panX - startPanX) * t
            zoomPanY = startPanY + (target.panY - startPanY) * t
        }
    }

    LaunchedEffect(searchQuery, filteredSlides.size) {
        resetZoomImmediate()
        if (searchQuery.isBlank()) {
            activeMatchOrd = 0
            onSearchResultCount(0, 0, false)
        } else {
            activeMatchOrd = 0
            onSearchResultCount(filteredSlides.size, 0, false)
        }
    }

    LaunchedEffect(searchTriggerNext) {
        if (searchTriggerNext > 0 && filteredSlides.isNotEmpty() && searchQuery.isNotBlank()) {
            resetZoomImmediate()
            activeMatchOrd = (activeMatchOrd + 1) % filteredSlides.size
            listState.animateScrollToItem(activeMatchOrd)
            onSearchResultCount(filteredSlides.size, activeMatchOrd, false)
        }
    }

    LaunchedEffect(searchTriggerPrev) {
        if (searchTriggerPrev > 0 && filteredSlides.isNotEmpty() && searchQuery.isNotBlank()) {
            resetZoomImmediate()
            activeMatchOrd = if (activeMatchOrd > 0) activeMatchOrd - 1 else filteredSlides.lastIndex
            listState.animateScrollToItem(activeMatchOrd)
            onSearchResultCount(filteredSlides.size, activeMatchOrd, false)
        }
    }

    LaunchedEffect(deck.slides.size) {
        if (deck.slides.isNotEmpty()) {
            val initialSlide = deck.slides.first().slideNumber
            focusSlideNumber = initialSlide
            mediaLoader?.updateFocusSlide(initialSlide)
            viewerState.updateSlideProgress(viewerState.currentSlide, deck.slides.size)
        }
    }

    LaunchedEffect(listState, filteredSlides) {
        snapshotFlow { listState.firstVisibleItemIndex }
            .distinctUntilChanged()
            .collect { firstVisible ->
                val slide = filteredSlides.getOrNull(firstVisible)
                if (slide != null) {
                    focusSlideNumber = slide.slideNumber
                    mediaLoader?.updateFocusSlide(slide.slideNumber)
                    if (!viewerState.isSlideshowActive && deck.slides.isNotEmpty()) {
                        viewerState.updateSlideProgress(slide.slideNumber, deck.slides.size)
                    }
                }
            }
    }

    LaunchedEffect(viewerState.scrollRequestToken) {
        val targetSlide = viewerState.requestedSlide ?: return@LaunchedEffect
        resetZoomImmediate()
        val idx = filteredSlides.indexOfFirst { it.slideNumber == targetSlide }.takeIf { it >= 0 }
            ?: (targetSlide - 1).coerceIn(0, (filteredSlides.size - 1).coerceAtLeast(0))
        if (filteredSlides.isNotEmpty()) {
            listState.animateScrollToItem(idx)
        }
        viewerState.consumeScrollRequest()
    }

    val canvasBackdrop = if (isDarkTheme) Color(0xFF0B0F17) else Color(0xFFE2E8F0)

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(canvasBackdrop)
            .padding(top = topPaddingDp)
            .testTag("pptx_native_deck_viewer")
    ) {
        if (deck.isTextOnlyFormat && deck.slides.isNotEmpty()) {
            TextOnlyFormatChip(
                formatLabel = deck.formatLabel,
                isDarkTheme = isDarkTheme,
                modifier = Modifier
                    .padding(horizontal = 12.dp, vertical = 6.dp)
                    .align(Alignment.CenterHorizontally)
            )
        }

        if (filteredSlides.isEmpty()) {
            if (searchQuery.isNotBlank()) {
                DeckEmptySearchState(
                    query = searchQuery,
                    isDarkTheme = isDarkTheme,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                DeckExtractionErrorState(
                    message = deck.note ?: "Could not open slides from this presentation.",
                    isDarkTheme = isDarkTheme,
                    onRetry = onRetryExtract,
                    modifier = Modifier.fillMaxSize()
                )
            }
        } else {
            val isZoomed = zoomScale > DeckZoomPolicy.ZOOM_ACTIVE_THRESHOLD
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clipToBounds()
                    .onSizeChanged { viewportSize = it }
                    .pointerInput(deck.sourceFilePath) {
                        detectTapGestures(
                            onTap = { onSingleTap() },
                            onDoubleTap = { tapOffset ->
                                val vpW = viewportSize.width.toFloat().coerceAtLeast(1f)
                                val vpH = viewportSize.height.toFloat().coerceAtLeast(1f)
                                val current = DeckZoomPolicy.DeckTransformState(zoomScale, zoomPanX, zoomPanY)
                                val target = DeckZoomPolicy.computeDoubleTapState(
                                    current = current,
                                    tapX = tapOffset.x,
                                    tapY = tapOffset.y,
                                    viewportWidthPx = vpW,
                                    viewportHeightPx = vpH
                                )
                                scope.launch { animateZoomTo(target) }
                            }
                        )
                    }
                    .pointerInput(deck.sourceFilePath) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            do {
                                val event = awaitPointerEvent()
                                val pointerCount = event.changes.count { it.pressed }
                                val isActivelyZoomed = zoomScale > DeckZoomPolicy.ZOOM_ACTIVE_THRESHOLD
                                if (pointerCount >= 2 || isActivelyZoomed) {
                                    val zoomChange = event.calculateZoom()
                                    val panChange = event.calculatePan()
                                    val centroid = event.calculateCentroid(useCurrent = false)
                                    val vpW = viewportSize.width.toFloat().coerceAtLeast(1f)
                                    val vpH = viewportSize.height.toFloat().coerceAtLeast(1f)
                                    val current = DeckZoomPolicy.DeckTransformState(zoomScale, zoomPanX, zoomPanY)
                                    val next = DeckZoomPolicy.applyTransformGesture(
                                        current = current,
                                        zoomChange = zoomChange,
                                        panChangeX = panChange.x,
                                        panChangeY = panChange.y,
                                        centroidX = if (centroid.x.isFinite()) centroid.x else vpW / 2f,
                                        centroidY = if (centroid.y.isFinite()) centroid.y else vpH / 2f,
                                        viewportWidthPx = vpW,
                                        viewportHeightPx = vpH
                                    )
                                    zoomScale = next.scale
                                    zoomPanX = next.panX
                                    zoomPanY = next.panY
                                    if (pointerCount >= 2 || next.isZoomed) {
                                        event.changes.forEach { change ->
                                            if (change.positionChanged()) {
                                                change.consume()
                                            }
                                        }
                                    }
                                }
                            } while (event.changes.any { it.pressed })
                        }
                    }
            ) {
                LazyColumn(
                    state = listState,
                    userScrollEnabled = !isZoomed,
                    contentPadding = PaddingValues(0.dp),
                    verticalArrangement = Arrangement.spacedBy(1.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = zoomScale
                            scaleY = zoomScale
                            translationX = zoomPanX
                            translationY = zoomPanY
                        }
                ) {
                    itemsIndexed(
                        items = filteredSlides,
                        key = { _, s -> s.slideNumber },
                        contentType = { _, _ -> "SlidePdfPage" }
                    ) { _, slide ->
                        val shouldDecode = abs(slide.slideNumber - focusSlideNumber) <= 1
                        Surface(
                            shape = RectangleShape,
                            color = if (isDarkTheme) Color(0xFF181C24) else Color.White,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("pptx_slide_page_${slide.slideNumber}")
                        ) {
                            PptxSlideCanvas(
                                slide = slide,
                                mediaLoader = mediaLoader,
                                shouldDecodeImages = shouldDecode,
                                isDarkSurfaceFallback = isDarkTheme,
                                searchQuery = searchQuery,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TextOnlyFormatChip(
    formatLabel: String,
    isDarkTheme: Boolean,
    modifier: Modifier = Modifier
) {
    val chipBg = if (isDarkTheme) Color(0xFF1E293B) else Color(0xFFEFF6FF)
    val chipBorder = if (isDarkTheme) Color(0xFF334155) else Color(0xFFBFDBFE)
    val chipInk = if (isDarkTheme) Color(0xFF93C5FD) else Color(0xFF1D4ED8)
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = chipBg,
        border = BorderStroke(1.dp, chipBorder),
        modifier = modifier.testTag("pptx_text_mode_chip")
    ) {
        Text(
            text = "${formatLabel.ifBlank { "Deck" }} · Outline text view",
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = chipInk,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun DeckEmptySearchState(
    query: String,
    isDarkTheme: Boolean,
    modifier: Modifier = Modifier
) {
    val ink = if (isDarkTheme) Color(0xFF94A3B8) else Color(0xFF475569)
    Box(
        modifier = modifier.padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.SearchOff,
                contentDescription = "No search matches",
                tint = ink,
                modifier = Modifier.size(32.dp)
            )
            Text(
                text = "No slides matching \"$query\"",
                fontSize = 14.sp,
                color = ink,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun DeckExtractionErrorState(
    message: String,
    isDarkTheme: Boolean,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    val surfaceBg = if (isDarkTheme) Color(0xFF181C24) else Color.White
    val border = if (isDarkTheme) Color(0xFF334155) else Color(0xFFE2E8F0)
    val titleColor = if (isDarkTheme) Color(0xFFF8FAFC) else Color(0xFF0F172A)
    val bodyColor = if (isDarkTheme) Color(0xFF94A3B8) else Color(0xFF475569)
    val crimson = if (isDarkTheme) Color(0xFFF87171) else Color(0xFFC62828)
    val cobalt = Color(0xFF2563EB)

    Box(
        modifier = modifier.padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = surfaceBg,
            border = BorderStroke(1.dp, border),
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 420.dp)
                .testTag("pptx_error_card")
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.ErrorOutline,
                    contentDescription = "Could not open slides",
                    tint = crimson,
                    modifier = Modifier.size(34.dp)
                )
                Text(
                    text = "Could not open slides",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = titleColor,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = message,
                    fontSize = 13.sp,
                    color = bodyColor,
                    textAlign = TextAlign.Center
                )
                Button(
                    onClick = onRetry,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = cobalt,
                        contentColor = Color.White
                    ),
                    modifier = Modifier
                        .padding(top = 6.dp)
                        .heightIn(min = 48.dp)
                        .testTag("pptx_retry_button")
                ) {
                    Text(
                        text = "Retry",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}
