package com.example.ui.preview.pptx

import android.app.ActivityManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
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

    var extractedDeck by remember(fileEntity.path) {
        mutableStateOf<PresentationSlideExtractor.PresentationDeck?>(null)
    }

    // Native deck extraction runs lazily off the main thread for NATIVE_DECK OR when Slideshow is launched on a streamed deck.
    val needsDeck = budget.engine == PptxPreviewPolicy.RenderEngine.NATIVE_DECK || viewerState.isSlideshowActive
    LaunchedEffect(fileEntity.path, needsDeck) {
        if (needsDeck && extractedDeck == null) {
            val loaded = withContext(Dispatchers.IO) {
                PresentationSlideExtractor.extract(
                    file = sourceFile,
                    maxSlides = budget.maxSlides,
                    maxTotalBytes = budget.maxExtractBytes
                )
            }
            val withBudgetNote = if (!budget.optimizationReason.isNullOrBlank() && loaded.note.isNullOrBlank()) {
                loaded.copy(note = budget.optimizationReason)
            } else {
                loaded
            }
            extractedDeck = withBudgetNote
            if (withBudgetNote.slides.isNotEmpty()) {
                viewerState.updateSlideProgress(viewerState.currentSlide, withBudgetNote.slides.size)
            }
        }
    }

    LaunchedEffect(viewerState.currentSlide, viewerState.totalSlides) {
        onSlideProgressChanged(viewerState.currentSlide, viewerState.totalSlides)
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
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    PremiumLoadingIndicator(text = "Preparing Slides...")
                }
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
                        .background(androidx.compose.ui.graphics.Color(0xFF141312)),
                    contentAlignment = Alignment.Center
                ) {
                    PremiumLoadingIndicator(text = "Starting Slideshow...")
                }
            } else {
                PresentationSlideshowOverlay(
                    deck = deck,
                    initialSlide = viewerState.currentSlide,
                    onSlideChanged = { newSlide ->
                        viewerState.updateSlideProgress(newSlide, deck.slides.size.coerceAtLeast(1))
                    },
                    onDismiss = { viewerState.exitSlideshow() },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}
