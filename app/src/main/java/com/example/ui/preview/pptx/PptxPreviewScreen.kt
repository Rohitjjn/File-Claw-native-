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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.format.PptxPreviewPolicy
import com.example.core.format.PresentationSlideExtractor
import com.example.data.RecentFileEntity
import com.example.ui.component.PremiumLoadingIndicator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Top-level modular presentation preview screen matching the Document Preview shell.
 * Chooses memory-safe streamed WebView or native Compose slide cards according to
 * [PptxPreviewPolicy] and provides smooth swipeable Slideshow playback across all formats.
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
    onSingleTap: () -> Unit,
    onSlideProgressChanged: (Int, Int) -> Unit,
    onSearchResultCount: (Int, Int, Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val sourceFile = remember(fileEntity.path) { File(fileEntity.path) }
    var webViewFallbackReason by remember(fileEntity.path) { mutableStateOf<String?>(null) }

    val budget = remember(fileEntity.path, fileEntity.size, webViewFallbackReason) {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        PptxPreviewPolicy.selectBudget(
            extension = fileEntity.extension,
            fileBytes = sourceFile.length().takeIf { it > 0L } ?: fileEntity.size,
            memoryClassMb = am?.memoryClass ?: 256,
            isLowRamDevice = am?.isLowRamDevice == true,
            webViewProcessFailed = webViewFallbackReason != null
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

    var extractedDeck by remember(fileEntity.path) {
        mutableStateOf<PresentationSlideExtractor.PresentationDeck?>(null)
    }
    var peekedSlideCount by remember(fileEntity.path) {
        mutableStateOf<Int?>(null)
    }
    var reloadToken by remember(fileEntity.path) { mutableIntStateOf(0) }

    // Native deck extraction runs lazily off the main thread for NATIVE_DECK OR when Slideshow is launched on a streamed deck.
    val needsDeck = budget.engine == PptxPreviewPolicy.RenderEngine.NATIVE_DECK || viewerState.isSlideshowActive

    LaunchedEffect(fileEntity.path, needsDeck) {
        if (needsDeck && peekedSlideCount == null) {
            peekedSlideCount = withContext(Dispatchers.IO) {
                PresentationSlideExtractor.peekSlideCount(sourceFile)
            }
        }
    }

    LaunchedEffect(fileEntity.path, needsDeck, reloadToken) {
        if (needsDeck && extractedDeck == null) {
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
        if (budget.engine == PptxPreviewPolicy.RenderEngine.WEB_STREAM) {
            PptxWebViewHost(
                fileEntity = fileEntity,
                viewerState = viewerState,
                isNightMode = isNightMode,
                isLowRamProfile = budget.isLowRamProfile,
                topOffsetPx = topOffsetPx,
                searchQuery = searchQuery,
                searchTriggerNext = searchTriggerNext,
                searchTriggerPrev = searchTriggerPrev,
                onSingleTap = onSingleTap,
                onSearchResultCount = onSearchResultCount,
                onRenderFallbackRequested = { reason ->
                    webViewFallbackReason = reason.ifBlank { "Switched to fast slide card mode." }
                },
                modifier = Modifier.fillMaxSize()
            )
        } else {
            val deck = extractedDeck
            if (deck == null) {
                PptxDeckShimmerSkeleton(
                    estimatedCount = (peekedSlideCount ?: 3).coerceIn(1, 4),
                    topOffsetPx = topOffsetPx,
                    isDarkTheme = isNightMode,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                PptxNativeDeckViewer(
                    deck = deck,
                    viewerState = viewerState,
                    topOffsetPx = topOffsetPx,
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
    val border = if (isDarkTheme) Color(0xFF2B3444) else Color(0xFFE2E8F0)
    val baseTone = if (isDarkTheme) Color(0xFF232B3A) else Color(0xFFE2E8F0)
    val peakTone = if (isDarkTheme) Color(0xFF314059) else Color(0xFFDBEAFE)
    val shimmerBrush = Brush.linearGradient(
        colors = listOf(baseTone, peakTone, baseTone),
        start = Offset(shimmerOffset, 0f),
        end = Offset(shimmerOffset + 320f, 180f)
    )

    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = topPaddingDp + 12.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = modifier
            .fillMaxSize()
            .widthIn(max = 860.dp)
            .testTag("pptx_shimmer_skeleton")
    ) {
        items(estimatedCount) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = cardBg,
                border = BorderStroke(1.dp, border),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .width(72.dp)
                                .height(12.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(shimmerBrush)
                        )
                        Box(
                            modifier = Modifier
                                .width(64.dp)
                                .height(22.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(shimmerBrush)
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(16f / 9f)
                            .padding(horizontal = 16.dp, vertical = 14.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(0.62f)
                                    .height(20.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(shimmerBrush)
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(0.88f)
                                    .height(14.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(shimmerBrush)
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(0.74f)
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
}
