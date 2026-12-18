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
 * auto-advance playback cadence (`3s`/`5s`/`10s`), landscape fullscreen toggle, and
 * offline visual printing for presentation formats.
 */
@Stable
class PptxViewerState(
    initialSlide: Int = 1,
    initialTotalSlides: Int = 1,
    initialSlideshowActive: Boolean = false,
    initialAutoAdvanceEnabled: Boolean = false,
    initialAutoAdvanceSeconds: Int = DEFAULT_AUTO_ADVANCE_SECONDS,
    initialLandscapeFullscreen: Boolean = false
) {
    var currentSlide by mutableIntStateOf(initialSlide.coerceAtLeast(1))
    var totalSlides by mutableIntStateOf(initialTotalSlides.coerceAtLeast(1))
    var isSlideshowActive by mutableStateOf(initialSlideshowActive)
    var isAutoAdvanceEnabled by mutableStateOf(initialAutoAdvanceEnabled)
        private set
    var autoAdvanceSeconds by mutableIntStateOf(coerceInterval(initialAutoAdvanceSeconds))
        private set
    var isLandscapeFullscreen by mutableStateOf(initialLandscapeFullscreen)
        private set
    var autoAdvanceResetToken by mutableIntStateOf(0)
        private set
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
        isAutoAdvanceEnabled = false
        isLandscapeFullscreen = false
    }

    fun toggleAutoAdvance() {
        isAutoAdvanceEnabled = !isAutoAdvanceEnabled
        autoAdvanceResetToken++
    }

    fun updateAutoAdvanceEnabled(enabled: Boolean) {
        if (isAutoAdvanceEnabled != enabled) {
            isAutoAdvanceEnabled = enabled
            autoAdvanceResetToken++
        }
    }

    fun cycleAutoAdvanceInterval() {
        val idx = AUTO_ADVANCE_INTERVALS.indexOf(autoAdvanceSeconds)
        autoAdvanceSeconds = if (idx < 0) {
            DEFAULT_AUTO_ADVANCE_SECONDS
        } else {
            AUTO_ADVANCE_INTERVALS[(idx + 1) % AUTO_ADVANCE_INTERVALS.size]
        }
        autoAdvanceResetToken++
    }

    fun setAutoAdvanceInterval(seconds: Int) {
        autoAdvanceSeconds = coerceInterval(seconds)
        autoAdvanceResetToken++
    }

    fun resetAutoAdvanceTimer() {
        autoAdvanceResetToken++
    }

    fun toggleLandscapeFullscreen() {
        isLandscapeFullscreen = !isLandscapeFullscreen
    }

    fun installPrintAction(action: () -> Unit) {
        printAction = action
    }

    fun print() {
        printAction?.invoke()
    }

    companion object {
        val AUTO_ADVANCE_INTERVALS = listOf(3, 5, 10)
        const val DEFAULT_AUTO_ADVANCE_SECONDS = 5

        fun coerceInterval(seconds: Int): Int =
            if (seconds in AUTO_ADVANCE_INTERVALS) seconds else DEFAULT_AUTO_ADVANCE_SECONDS

        val Saver: Saver<PptxViewerState, Any> = listSaver(
            save = {
                listOf(
                    it.currentSlide,
                    it.totalSlides,
                    it.isSlideshowActive,
                    it.isAutoAdvanceEnabled,
                    it.autoAdvanceSeconds,
                    it.isLandscapeFullscreen
                )
            },
            restore = { saved ->
                PptxViewerState(
                    initialSlide = (saved.getOrNull(0) as? Int) ?: 1,
                    initialTotalSlides = (saved.getOrNull(1) as? Int) ?: 1,
                    initialSlideshowActive = (saved.getOrNull(2) as? Boolean) ?: false,
                    initialAutoAdvanceEnabled = (saved.getOrNull(3) as? Boolean) ?: false,
                    initialAutoAdvanceSeconds = (saved.getOrNull(4) as? Int) ?: DEFAULT_AUTO_ADVANCE_SECONDS,
                    initialLandscapeFullscreen = (saved.getOrNull(5) as? Boolean) ?: false
                )
            }
        )
    }
}

@Composable
fun rememberPptxViewerState(fileKey: String?): PptxViewerState {
    return rememberSaveable(fileKey, saver = PptxViewerState.Saver) { PptxViewerState() }
}
