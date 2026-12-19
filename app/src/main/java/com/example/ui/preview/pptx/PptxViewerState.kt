package com.example.ui.preview.pptx

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue

/**
 * UI-only controller coordinating slide tracking, Go to Slide jumps, Slideshow mode,
 * auto-advance playback cadence (`3s`/`5s`/`10s`/`Pause`), landscape fullscreen toggle, and
 * offline visual printing for presentation formats.
 */
@Stable
class PptxViewerState(
    initialSlide: Int = 1,
    initialTotalSlides: Int = 1,
    initialSlideshowActive: Boolean = false,
    initialAutoAdvanceEnabled: Boolean = false,
    initialAutoAdvanceSeconds: Int = DEFAULT_AUTO_ADVANCE_SECONDS,
    initialLandscapeFullscreen: Boolean = false,
    initialAutoAdvanceElapsedMs: Long = 0L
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
    var autoAdvanceElapsedMs by mutableLongStateOf(initialAutoAdvanceElapsedMs.coerceAtLeast(0L))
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
        autoAdvanceElapsedMs = 0L
        scrollRequestToken++
    }

    fun consumeScrollRequest() {
        requestedSlide = null
    }

    fun enterSlideshow(
        startSlide: Int = currentSlide,
        autoStartAutoAdvance: Boolean = true
    ) {
        currentSlide = startSlide.coerceIn(1, totalSlides.coerceAtLeast(1))
        isSlideshowActive = true
        isAutoAdvanceEnabled = autoStartAutoAdvance
        autoAdvanceSeconds = DEFAULT_AUTO_ADVANCE_SECONDS
        autoAdvanceElapsedMs = 0L
        autoAdvanceResetToken++
    }

    fun exitSlideshow() {
        isSlideshowActive = false
        isAutoAdvanceEnabled = false
        isLandscapeFullscreen = false
        autoAdvanceElapsedMs = 0L
    }

    fun toggleAutoAdvance() {
        isAutoAdvanceEnabled = !isAutoAdvanceEnabled
        autoAdvanceElapsedMs = 0L
        autoAdvanceResetToken++
    }

    fun updateAutoAdvanceEnabled(enabled: Boolean) {
        if (isAutoAdvanceEnabled != enabled) {
            isAutoAdvanceEnabled = enabled
            autoAdvanceElapsedMs = 0L
            autoAdvanceResetToken++
        }
    }

    fun updateAutoAdvanceElapsedMs(elapsedMs: Long) {
        autoAdvanceElapsedMs = elapsedMs.coerceAtLeast(0L)
    }

    fun cycleAutoAdvanceInterval() {
        val idx = AUTO_ADVANCE_INTERVALS.indexOf(autoAdvanceSeconds)
        autoAdvanceSeconds = if (idx < 0) {
            DEFAULT_AUTO_ADVANCE_SECONDS
        } else {
            AUTO_ADVANCE_INTERVALS[(idx + 1) % AUTO_ADVANCE_INTERVALS.size]
        }
        autoAdvanceElapsedMs = 0L
        autoAdvanceResetToken++
    }

    /**
     * Cycles Present HUD auto-advance mode through `3s -> 5s -> 10s -> Pause -> 3s`,
     * keeping the Play/Pause icon and active countdown dot synchronized.
     */
    fun cycleAutoAdvanceMode() {
        if (!isAutoAdvanceEnabled) {
            isAutoAdvanceEnabled = true
            autoAdvanceSeconds = AUTO_ADVANCE_INTERVALS.first()
        } else {
            val idx = AUTO_ADVANCE_INTERVALS.indexOf(autoAdvanceSeconds)
            if (idx < 0) {
                autoAdvanceSeconds = DEFAULT_AUTO_ADVANCE_SECONDS
            } else if (idx + 1 < AUTO_ADVANCE_INTERVALS.size) {
                autoAdvanceSeconds = AUTO_ADVANCE_INTERVALS[idx + 1]
            } else {
                isAutoAdvanceEnabled = false
            }
        }
        autoAdvanceElapsedMs = 0L
        autoAdvanceResetToken++
    }

    fun setAutoAdvanceInterval(seconds: Int) {
        autoAdvanceSeconds = coerceInterval(seconds)
        autoAdvanceElapsedMs = 0L
        autoAdvanceResetToken++
    }

    fun resetAutoAdvanceTimer() {
        autoAdvanceElapsedMs = 0L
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
                    it.isLandscapeFullscreen,
                    it.autoAdvanceElapsedMs
                )
            },
            restore = { saved ->
                PptxViewerState(
                    initialSlide = (saved.getOrNull(0) as? Int) ?: 1,
                    initialTotalSlides = (saved.getOrNull(1) as? Int) ?: 1,
                    initialSlideshowActive = (saved.getOrNull(2) as? Boolean) ?: false,
                    initialAutoAdvanceEnabled = (saved.getOrNull(3) as? Boolean) ?: false,
                    initialAutoAdvanceSeconds = (saved.getOrNull(4) as? Int) ?: DEFAULT_AUTO_ADVANCE_SECONDS,
                    initialLandscapeFullscreen = (saved.getOrNull(5) as? Boolean) ?: false,
                    initialAutoAdvanceElapsedMs = (saved.getOrNull(6) as? Number)?.toLong() ?: 0L
                )
            }
        )
    }
}

@Composable
fun rememberPptxViewerState(fileKey: String?): PptxViewerState {
    return rememberSaveable(fileKey, saver = PptxViewerState.Saver) { PptxViewerState() }
}
