package com.example.ui.preview.pptx

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue

/**
 * UI-only controller coordinating slide tracking, Go to Slide jumps, Slideshow mode,
 * and offline printing for presentation formats without coupling Chrome components to WebView.
 * Persists slide index and active Present-mode state across orientation changes.
 */
@Stable
class PptxViewerState(
    initialSlide: Int = 1,
    initialTotalSlides: Int = 1,
    initialSlideshowActive: Boolean = false
) {
    var currentSlide by mutableIntStateOf(initialSlide.coerceAtLeast(1))
    var totalSlides by mutableIntStateOf(initialTotalSlides.coerceAtLeast(1))
    var isSlideshowActive by mutableStateOf(initialSlideshowActive)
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

    companion object {
        val Saver: Saver<PptxViewerState, Any> = listSaver(
            save = { listOf(it.currentSlide, it.totalSlides, it.isSlideshowActive) },
            restore = { saved ->
                PptxViewerState(
                    initialSlide = (saved.getOrNull(0) as? Int) ?: 1,
                    initialTotalSlides = (saved.getOrNull(1) as? Int) ?: 1,
                    initialSlideshowActive = (saved.getOrNull(2) as? Boolean) ?: false
                )
            }
        )
    }
}

@Composable
fun rememberPptxViewerState(fileKey: String?): PptxViewerState {
    return rememberSaveable(fileKey, saver = PptxViewerState.Saver) { PptxViewerState() }
}
