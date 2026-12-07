package com.example.ui.preview.pptx

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

/**
 * UI-only controller coordinating slide tracking, Go to Slide jumps, Slideshow mode,
 * and offline printing for presentation formats without coupling Chrome components to WebView.
 */
@Stable
class PptxViewerState {
    var currentSlide by mutableIntStateOf(1)
    var totalSlides by mutableIntStateOf(1)
    var isSlideshowActive by mutableStateOf(false)
    var scrollRequestToken by mutableIntStateOf(0)
        private set
    var requestedSlide by mutableStateOf<Int?>(null)
        private set

    private var printAction: (() -> Unit)? = null

    fun updateSlideProgress(slide: Int, total: Int) {
        totalSlides = total.coerceAtLeast(1)
        currentSlide = slide.coerceIn(1, totalSlides)
    }

    fun goToSlide(slideOneBased: Int) {
        val clamped = slideOneBased.coerceIn(1, totalSlides.coerceAtLeast(1))
        currentSlide = clamped
        requestedSlide = clamped
        scrollRequestToken++
    }

    fun consumeScrollRequest() {
        requestedSlide = null
    }

    fun enterSlideshow(startSlide: Int = currentSlide) {
        currentSlide = startSlide.coerceIn(1, totalSlides.coerceAtLeast(1))
        isSlideshowActive = true
    }

    fun exitSlideshow() {
        isSlideshowActive = false
    }

    fun installPrintAction(action: () -> Unit) {
        printAction = action
    }

    fun print() {
        printAction?.invoke()
    }
}

@Composable
fun rememberPptxViewerState(fileKey: String?): PptxViewerState {
    return remember(fileKey) { PptxViewerState() }
}
