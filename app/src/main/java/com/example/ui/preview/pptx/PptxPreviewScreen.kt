package com.example.ui.preview.pptx

import android.app.ActivityManager
import android.content.Context
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Print
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.format.PptxPreviewPolicy
import com.example.core.format.PresentationSlideExtractor
import com.example.data.RecentFileEntity
import com.example.ui.component.PremiumLoadingIndicator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Unified native presentation preview screen.
 * Always renders via [PptxNativeDeckViewer] with a single compact toolbar above the
 * continuous PDF-style vertical deck and fullscreen Present overlay support.
 */
@Composable
fun PptxPreviewScreen(
    fileEntity: RecentFileEntity,
    viewerState: PptxViewerState,
    isNightMode: Boolean,
    topOffsetPx: Float,
    searchQuery: String,
    searchTriggerNext: Int,
    searchTriggerPrev: Int,
    isSearchOpen: Boolean = false,
    onSingleTap: () -> Unit,
    onSlideProgressChanged: (Int, Int) -> Unit,
    onSearchResultCount: (Int, Int, Boolean) -> Unit,
    onBackClick: () -> Unit = {},
    onOpenSearch: () -> Unit = {},
    onJumpToSlide: () -> Unit = {},
    onPrintClick: () -> Unit = {},
    onShareClick: () -> Unit = {},
    onPropertiesClick: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val sourceFile = remember(fileEntity.path) { File(fileEntity.path) }

    val budget = remember(fileEntity.path, fileEntity.size) {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        PptxPreviewPolicy.selectBudget(
            extension = fileEntity.extension,
            fileBytes = sourceFile.length().takeIf { it > 0L } ?: fileEntity.size,
            memoryClassMb = am?.memoryClass ?: 256,
            isLowRamDevice = am?.isLowRamDevice == true
        )
    }

    val mediaLoader = remember(fileEntity.path, budget.bitmapCacheBudgetBytes) {
        PptxSlideMediaLoader(
            deckFile = sourceFile,
            maxBudgetBytes = budget.bitmapCacheBudgetBytes
        )
    }
    DisposableEffect(mediaLoader) {
        onDispose { mediaLoader.clear() }
    }

    LaunchedEffect(onPrintClick) {
        viewerState.installPrintAction(onPrintClick)
    }

    var extractedDeck by remember(fileEntity.path) {
        mutableStateOf<PresentationSlideExtractor.PresentationDeck?>(null)
    }
    var peekedSlideCount by remember(fileEntity.path) {
        mutableStateOf<Int?>(null)
    }
    var reloadToken by remember(fileEntity.path) { mutableIntStateOf(0) }

    LaunchedEffect(fileEntity.path) {
        if (peekedSlideCount == null) {
            peekedSlideCount = withContext(Dispatchers.IO) {
                PresentationSlideExtractor.peekSlideCount(sourceFile)
            }
        }
    }

    LaunchedEffect(fileEntity.path, reloadToken) {
        if (extractedDeck == null) {
            val loaded = withContext(Dispatchers.IO) {
                PresentationSlideExtractor.extract(
                    file = sourceFile,
                    maxSlides = budget.maxSlides,
                    maxTotalBytes = budget.maxExtractBytes
                )
            }
            extractedDeck = loaded
            if (loaded.slides.isNotEmpty()) {
                viewerState.updateSlideProgress(viewerState.currentSlide, loaded.slides.size)
                mediaLoader.updateFocusSlide(viewerState.currentSlide)
            }
        }
    }

    LaunchedEffect(viewerState.currentSlide, viewerState.totalSlides) {
        onSlideProgressChanged(viewerState.currentSlide, viewerState.totalSlides)
    }

    val retryExtract: () -> Unit = {
        mediaLoader.clear()
        extractedDeck = null
        reloadToken++
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag("pptx_preview_screen")
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            if (!isSearchOpen && !viewerState.isSlideshowActive) {
                PptxDeckCompactToolbar(
                    title = fileEntity.name,
                    currentSlide = viewerState.currentSlide,
                    totalSlides = viewerState.totalSlides,
                    isDarkTheme = isNightMode,
                    onBackClick = onBackClick,
                    onJumpToSlide = onJumpToSlide,
                    onPresentClick = { viewerState.enterSlideshow(viewerState.currentSlide) },
                    onSearchClick = onOpenSearch,
                    onPrintClick = onPrintClick,
                    onShareClick = onShareClick,
                    onPropertiesClick = onPropertiesClick
                )
            }

            val deck = extractedDeck
            val effectiveTopOffsetPx = if (isSearchOpen) topOffsetPx else 0f
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                if (deck == null) {
                    PptxDeckShimmerSkeleton(
                        estimatedCount = (peekedSlideCount ?: 3).coerceIn(1, 4),
                        topOffsetPx = effectiveTopOffsetPx,
                        isDarkTheme = isNightMode,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    PptxNativeDeckViewer(
                        deck = deck,
                        viewerState = viewerState,
                        topOffsetPx = effectiveTopOffsetPx,
                        searchQuery = searchQuery,
                        searchTriggerNext = searchTriggerNext,
                        searchTriggerPrev = searchTriggerPrev,
                        isDarkTheme = isNightMode,
                        onSingleTap = onSingleTap,
                        onSearchResultCount = onSearchResultCount,
                        mediaLoader = mediaLoader,
                        onRetryExtract = retryExtract,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }

        if (viewerState.isSlideshowActive) {
            val deck = extractedDeck
            if (deck == null) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0xFF0B0F17)),
                    contentAlignment = Alignment.Center
                ) {
                    PremiumLoadingIndicator(text = "Starting Slideshow...")
                }
            } else {
                PresentationSlideshowOverlay(
                    deck = deck,
                    initialSlide = viewerState.currentSlide,
                    viewerState = viewerState,
                    mediaLoader = mediaLoader,
                    onSlideChanged = { newSlide ->
                        viewerState.updateSlideProgress(newSlide, deck.slides.size.coerceAtLeast(1))
                    },
                    onDismiss = { viewerState.exitSlideshow() },
                    onRetryExtract = retryExtract,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}

@Composable
private fun PptxDeckCompactToolbar(
    title: String,
    currentSlide: Int,
    totalSlides: Int,
    isDarkTheme: Boolean,
    onBackClick: () -> Unit,
    onJumpToSlide: () -> Unit,
    onPresentClick: () -> Unit,
    onSearchClick: () -> Unit,
    onPrintClick: () -> Unit,
    onShareClick: () -> Unit,
    onPropertiesClick: () -> Unit
) {
    val barBg = if (isDarkTheme) Color(0xFF0B0F17) else Color.White
    val barInk = if (isDarkTheme) Color(0xFFF8FAFC) else Color(0xFF0F172A)
    val dividerColor = if (isDarkTheme) Color(0xFF1E293B) else Color(0xFFE2E8F0)
    val cobalt = if (isDarkTheme) Color(0xFF60A5FA) else Color(0xFF2563EB)
    val pillBg = if (isDarkTheme) Color(0xFF1E293B) else Color(0xFFEFF6FF)
    val pillBorder = if (isDarkTheme) Color(0xFF334155) else Color(0xFFBFDBFE)
    var overflowExpanded by remember { mutableStateOf(false) }

    Surface(
        color = barBg,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("pptx_compact_toolbar")
    ) {
        Column(modifier = Modifier.fillMaxWidth().statusBarsPadding()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onBackClick,
                    modifier = Modifier.testTag("pptx_toolbar_back")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = barInk
                    )
                }

                Text(
                    text = title,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = barInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 6.dp)
                )

                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onJumpToSlide)
                        .padding(horizontal = 2.dp)
                        .testTag("pptx_slide_counter"),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        shape = CircleShape,
                        color = pillBg,
                        border = BorderStroke(1.dp, pillBorder)
                    ) {
                        Text(
                            text = "${currentSlide.coerceAtLeast(1)} / ${totalSlides.coerceAtLeast(1)}",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = cobalt,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }

                IconButton(
                    onClick = onPresentClick,
                    modifier = Modifier.testTag("pptx_toolbar_present")
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = "Present slideshow",
                        tint = cobalt
                    )
                }

                IconButton(
                    onClick = onSearchClick,
                    modifier = Modifier.testTag("pptx_toolbar_search")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Search,
                        contentDescription = "Find in slides",
                        tint = barInk
                    )
                }

                Box {
                    IconButton(
                        onClick = { overflowExpanded = true },
                        modifier = Modifier.testTag("pptx_toolbar_more")
                    ) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = "More presentation options",
                            tint = barInk
                        )
                    }
                    DropdownMenu(
                        expanded = overflowExpanded,
                        onDismissRequest = { overflowExpanded = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("Go to Slide") },
                            leadingIcon = { Icon(Icons.Outlined.Description, contentDescription = null) },
                            onClick = {
                                overflowExpanded = false
                                onJumpToSlide()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Print / Export as PDF") },
                            leadingIcon = { Icon(Icons.Outlined.Print, contentDescription = null) },
                            onClick = {
                                overflowExpanded = false
                                onPrintClick()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Share file") },
                            leadingIcon = { Icon(Icons.Outlined.Share, contentDescription = null) },
                            onClick = {
                                overflowExpanded = false
                                onShareClick()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Properties") },
                            leadingIcon = { Icon(Icons.Outlined.Info, contentDescription = null) },
                            onClick = {
                                overflowExpanded = false
                                onPropertiesClick()
                            }
                        )
                    }
                }
            }
            HorizontalDivider(thickness = 1.dp, color = dividerColor)
        }
    }
}

@Composable
private fun PptxDeckShimmerSkeleton(
    estimatedCount: Int,
    topOffsetPx: Float,
    isDarkTheme: Boolean,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val topPaddingDp = with(density) { topOffsetPx.coerceAtLeast(0f).toDp() }
    val transition = rememberInfiniteTransition(label = "pptx_shimmer")
    val shimmerOffset by transition.animateFloat(
        initialValue = -400f,
        targetValue = 1200f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1150, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "pptx_shimmer_offset"
    )

    val cardBg = if (isDarkTheme) Color(0xFF181C24) else Color.White
    val backdrop = if (isDarkTheme) Color(0xFF0B0F17) else Color(0xFFE2E8F0)
    val baseTone = if (isDarkTheme) Color(0xFF232B3A) else Color(0xFFE2E8F0)
    val peakTone = if (isDarkTheme) Color(0xFF314059) else Color(0xFFDBEAFE)
    val shimmerBrush = Brush.linearGradient(
        colors = listOf(baseTone, peakTone, baseTone),
        start = Offset(shimmerOffset, 0f),
        end = Offset(shimmerOffset + 320f, 180f)
    )

    LazyColumn(
        contentPadding = PaddingValues(top = topPaddingDp),
        verticalArrangement = Arrangement.spacedBy(1.dp),
        modifier = modifier
            .fillMaxSize()
            .background(backdrop)
            .testTag("pptx_shimmer_skeleton")
    ) {
        items(estimatedCount) {
            Surface(
                shape = RectangleShape,
                color = cardBg,
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                        .padding(horizontal = 24.dp, vertical = 22.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.58f)
                                .height(22.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(shimmerBrush)
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.86f)
                                .height(14.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(shimmerBrush)
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.72f)
                                .height(14.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(shimmerBrush)
                        )
                    }
                }
            }
        }
    }
}
