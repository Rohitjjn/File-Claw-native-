package com.example.ui.preview.pptx

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.Notes
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.format.PresentationSlideExtractor
import com.example.ui.preview.viewers.NoticeBanner
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * Lightweight, low-memory native Jetpack Compose presentation renderer used for:
 * - Legacy `.ppt` binary PowerPoint decks
 * - OpenDocument `.odp` / `.otp` presentations
 * - Very large `.pptx` files on low-RAM devices or after a WebView renderer fallback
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
    modifier: Modifier = Modifier
) {
    val listState = rememberLazyListState()
    val density = LocalDensity.current
    val topPaddingDp = with(density) { topOffsetPx.coerceAtLeast(0f).toDp() }
    val filteredSlides = remember(deck.slides, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) deck.slides
        else deck.slides.filter { slide ->
            slide.title.contains(q, ignoreCase = true) ||
                slide.bodyParagraphs.any { it.contains(q, ignoreCase = true) } ||
                slide.speakerNotes.contains(q, ignoreCase = true)
        }
    }

    var activeMatchOrd by remember(deck.slides, searchQuery) { mutableStateOf(0) }

    LaunchedEffect(searchQuery, filteredSlides.size) {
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
            activeMatchOrd = (activeMatchOrd + 1) % filteredSlides.size
            listState.animateScrollToItem(activeMatchOrd)
            onSearchResultCount(filteredSlides.size, activeMatchOrd, false)
        }
    }

    LaunchedEffect(searchTriggerPrev) {
        if (searchTriggerPrev > 0 && filteredSlides.isNotEmpty() && searchQuery.isNotBlank()) {
            activeMatchOrd = if (activeMatchOrd > 0) activeMatchOrd - 1 else filteredSlides.lastIndex
            listState.animateScrollToItem(activeMatchOrd)
            onSearchResultCount(filteredSlides.size, activeMatchOrd, false)
        }
    }

    LaunchedEffect(deck.slides.size) {
        if (deck.slides.isNotEmpty()) {
            viewerState.updateSlideProgress(viewerState.currentSlide, deck.slides.size)
        }
    }

    LaunchedEffect(listState, filteredSlides.size) {
        snapshotFlow { listState.firstVisibleItemIndex }
            .distinctUntilChanged()
            .collect { firstVisible ->
                if (!viewerState.isSlideshowActive && deck.slides.isNotEmpty()) {
                    val slide = filteredSlides.getOrNull(firstVisible)?.slideNumber ?: 1
                    viewerState.updateSlideProgress(slide, deck.slides.size)
                }
            }
    }

    LaunchedEffect(viewerState.scrollRequestToken) {
        val targetSlide = viewerState.requestedSlide ?: return@LaunchedEffect
        val idx = filteredSlides.indexOfFirst { it.slideNumber == targetSlide }.takeIf { it >= 0 }
            ?: (targetSlide - 1).coerceIn(0, (filteredSlides.size - 1).coerceAtLeast(0))
        if (filteredSlides.isNotEmpty()) {
            listState.animateScrollToItem(idx)
        }
        viewerState.consumeScrollRequest()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(top = topPaddingDp)
            .pointerInput(Unit) {
                detectTapGestures(onTap = { onSingleTap() })
            }
            .testTag("pptx_native_deck_viewer")
    ) {
        if (!deck.note.isNullOrBlank()) {
            NoticeBanner(deck.note)
        }

        if (filteredSlides.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (searchQuery.isNotBlank()) "No slides matching \"$searchQuery\""
                    else deck.note ?: "No slides found in this presentation.",
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                    modifier = Modifier.padding(24.dp)
                )
            }
        } else {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 104.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 820.dp)
                    .align(Alignment.CenterHorizontally)
            ) {
                itemsIndexed(
                    items = filteredSlides,
                    key = { _, s -> s.slideNumber },
                    contentType = { _, _ -> "SlideCard" }
                ) { _, slide ->
                    NativeSlideCard(
                        slide = slide,
                        formatLabel = deck.formatLabel,
                        isDarkTheme = isDarkTheme,
                        onTapSlide = onSingleTap,
                        onPlayFromSlide = { viewerState.enterSlideshow(slide.slideNumber) }
                    )
                }
            }
        }
    }
}

@Composable
private fun NativeSlideCard(
    slide: PresentationSlideExtractor.ExtractedSlide,
    formatLabel: String,
    isDarkTheme: Boolean,
    onTapSlide: () -> Unit,
    onPlayFromSlide: () -> Unit
) {
    val cardBg = if (isDarkTheme) Color(0xFF211F1D) else Color.White
    val borderColor = if (isDarkTheme) Color(0xFF35312D) else Color(0xFFE6DFD8)

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = cardBg,
        border = BorderStroke(1.dp, borderColor),
        shadowElevation = 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onTapSlide)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Slide top header bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.08f))
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "SLIDE ${slide.slideNumber} · $formatLabel",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.7.sp,
                    color = MaterialTheme.colorScheme.primary
                )
                Surface(
                    onClick = onPlayFromSlide,
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.PlayArrow,
                            contentDescription = "Present from slide ${slide.slideNumber}",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "Present",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            // Slide canvas
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 180.dp)
                    .padding(horizontal = 20.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = slide.title,
                    fontFamily = FontFamily.Serif,
                    fontSize = 19.sp,
                    lineHeight = 25.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                slide.bodyParagraphs.forEach { para ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Box(
                            modifier = Modifier
                                .padding(top = 7.dp)
                                .size(5.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.75f))
                        )
                        Text(
                            text = para,
                            fontSize = 14.sp,
                            lineHeight = 20.sp,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.86f)
                        )
                    }
                }
            }

            if (slide.speakerNotes.isNotBlank()) {
                HorizontalDivider(color = borderColor)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.Notes,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = slide.speakerNotes,
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f),
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/**
 * Full-screen swipeable slideshow stage overlay triggered by the orange Play button.
 */
@Composable
fun PresentationSlideshowOverlay(
    deck: PresentationSlideExtractor.PresentationDeck,
    initialSlide: Int,
    onSlideChanged: (Int) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val slides = deck.slides
    if (slides.isEmpty()) return

    val initialIdx = (initialSlide - 1).coerceIn(0, slides.lastIndex)
    val pagerState = rememberPagerState(initialPage = initialIdx) { slides.size }
    val scope = rememberCoroutineScope()
    var showHud by remember { mutableStateOf(true) }

    BackHandler { onDismiss() }

    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.currentPage }
            .distinctUntilChanged()
            .collect { page -> onSlideChanged(page + 1) }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF141312))
            .testTag("pptx_slideshow_overlay")
    ) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures(onTap = { showHud = !showHud })
                }
        ) { pageIdx ->
            val slide = slides[pageIdx]
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 68.dp),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = Color.White,
                    shadowElevation = 12.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 920.dp)
                        .aspectRatio(16f / 9f, matchHeightConstraintsFirst = false)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "SLIDE ${slide.slideNumber} / ${slides.size}",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.8.sp,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = slide.title,
                            fontFamily = FontFamily.Serif,
                            fontSize = 22.sp,
                            lineHeight = 28.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF141413)
                        )
                        slide.bodyParagraphs.forEach { para ->
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Box(
                                    modifier = Modifier
                                        .padding(top = 8.dp)
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primary)
                                )
                                Text(
                                    text = para,
                                    fontSize = 15.sp,
                                    lineHeight = 22.sp,
                                    color = Color(0xFF2B2926)
                                )
                            }
                        }
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = showHud,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                // Top exit bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = CircleShape,
                        color = Color.Black.copy(alpha = 0.56f)
                    ) {
                        Text(
                            text = "Slide ${pagerState.currentPage + 1} of ${slides.size}",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                        )
                    }
                    Surface(
                        onClick = onDismiss,
                        shape = CircleShape,
                        color = Color.Black.copy(alpha = 0.56f),
                        modifier = Modifier.testTag("pptx_slideshow_close_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Exit slideshow",
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Exit",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                color = Color.White
                            )
                        }
                    }
                }

                // Bottom Previous / Next pill
                Surface(
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.62f),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(bottom = 18.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                    ) {
                        IconButton(
                            onClick = {
                                if (pagerState.currentPage > 0) {
                                    scope.launch { pagerState.animateScrollToPage(pagerState.currentPage - 1) }
                                }
                            },
                            enabled = pagerState.currentPage > 0
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                                contentDescription = "Previous slide",
                                tint = if (pagerState.currentPage > 0) Color.White else Color.White.copy(alpha = 0.35f)
                            )
                        }
                        Text(
                            text = "${pagerState.currentPage + 1} / ${slides.size}",
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        IconButton(
                            onClick = {
                                if (pagerState.currentPage < slides.lastIndex) {
                                    scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
                                }
                            },
                            enabled = pagerState.currentPage < slides.lastIndex
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = "Next slide",
                                tint = if (pagerState.currentPage < slides.lastIndex) Color.White else Color.White.copy(alpha = 0.35f)
                            )
                        }
                    }
                }
            }
        }
    }
}
