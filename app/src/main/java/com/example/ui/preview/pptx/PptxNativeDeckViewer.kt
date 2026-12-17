package com.example.ui.preview.pptx

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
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
import androidx.compose.material.icons.automirrored.outlined.Notes
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.format.PresentationSlideExtractor
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlin.math.abs

/**
 * Clean vertical presentation deck viewer rendering aspect-accurate OOXML slide canvases
 * (embedded photos, shapes, backgrounds, and text frames) with lazy `±1` image decoding
 * and a compact single-line outline chip for text-only `.ppt` / `.odp` decks.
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

    val filteredSlides = remember(deck.slides, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) deck.slides
        else deck.slides.filter { slide ->
            slide.title.contains(q, ignoreCase = true) ||
                slide.bodyParagraphs.any { it.contains(q, ignoreCase = true) } ||
                slide.textBoxes.any { box -> box.paragraphs.any { it.contains(q, ignoreCase = true) } } ||
                slide.speakerNotes.contains(q, ignoreCase = true)
        }
    }

    var activeMatchOrd by remember(deck.slides, searchQuery) { mutableIntStateOf(0) }
    var focusSlideNumber by remember(deck.slides) {
        mutableIntStateOf(deck.slides.firstOrNull()?.slideNumber ?: 1)
    }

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
        if (deck.isTextOnlyFormat && deck.slides.isNotEmpty()) {
            TextOnlyFormatChip(
                formatLabel = deck.formatLabel,
                isDarkTheme = isDarkTheme,
                modifier = Modifier
                    .padding(horizontal = 16.dp, vertical = 6.dp)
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
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 104.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 860.dp)
                    .align(Alignment.CenterHorizontally)
            ) {
                itemsIndexed(
                    items = filteredSlides,
                    key = { _, s -> s.slideNumber },
                    contentType = { _, _ -> "SlideFolioCard" }
                ) { _, slide ->
                    val shouldDecode = abs(slide.slideNumber - focusSlideNumber) <= 1
                    NativeSlideCard(
                        slide = slide,
                        mediaLoader = mediaLoader,
                        shouldDecodeImages = shouldDecode,
                        searchQuery = searchQuery,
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
private fun NativeSlideCard(
    slide: PresentationSlideExtractor.ExtractedSlide,
    mediaLoader: PptxSlideMediaLoader?,
    shouldDecodeImages: Boolean,
    searchQuery: String,
    isDarkTheme: Boolean,
    onTapSlide: () -> Unit,
    onPlayFromSlide: () -> Unit
) {
    val cardBg = if (isDarkTheme) Color(0xFF181C24) else Color.White
    val borderColor = if (isDarkTheme) Color(0xFF2B3444) else Color(0xFFE2E8F0)
    val headerBg = if (isDarkTheme) Color(0xFF1E293B) else Color(0xFFF8FAFC)
    val accent = if (isDarkTheme) Color(0xFF60A5FA) else Color(0xFF2563EB)
    val mutedInk = if (isDarkTheme) Color(0xFF94A3B8) else Color(0xFF475569)

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = cardBg,
        border = BorderStroke(1.dp, borderColor),
        shadowElevation = 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onTapSlide)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Minimal folio header with explicit >= 48dp accessible touch target on Present
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(headerBg)
                    .padding(start = 14.dp, end = 6.dp, top = 2.dp, bottom = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "SLIDE ${slide.slideNumber}",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.8.sp,
                    color = accent
                )

                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClick = onPlayFromSlide)
                        .padding(horizontal = 6.dp)
                        .testTag("pptx_present_slide_${slide.slideNumber}"),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = accent.copy(alpha = 0.14f)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.PlayArrow,
                                contentDescription = "Present from slide ${slide.slideNumber}",
                                tint = accent,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "Present",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = accent
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = borderColor.copy(alpha = 0.7f))

            PptxSlideCanvas(
                slide = slide,
                mediaLoader = mediaLoader,
                shouldDecodeImages = shouldDecodeImages,
                isDarkSurfaceFallback = isDarkTheme,
                searchQuery = searchQuery,
                modifier = Modifier.fillMaxWidth()
            )

            if (slide.speakerNotes.isNotBlank()) {
                HorizontalDivider(color = borderColor)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.Notes,
                        contentDescription = null,
                        tint = mutedInk,
                        modifier = Modifier
                            .padding(top = 2.dp)
                            .size(15.dp)
                    )
                    Text(
                        text = slide.speakerNotes,
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        color = mutedInk,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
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
