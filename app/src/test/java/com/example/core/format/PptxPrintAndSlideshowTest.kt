package com.example.core.format

import com.example.ui.preview.pptx.PptxViewerState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.io.path.createTempDirectory

class PptxPrintAndSlideshowTest {

    @Test
    fun `PptxPrintPolicy clamps extreme aspect ratios, caps pixels at 8_5MP and 4096px, and cleans temp PDFs`() {
        val (narrowW, narrowH) = PptxPrintPolicy.computeSlidePdfPageSizePt(1_000_000L, 5_000_000L)
        assertEquals(720, narrowW)
        assertEquals(1200, narrowH) // clamped to 0.6 aspect

        val (wideW, wideH) = PptxPrintPolicy.computeSlidePdfPageSizePt(10_000_000L, 1_000_000L)
        assertEquals(720, wideW)
        assertEquals(300, wideH) // clamped to 2.4 aspect

        val pxSize = PptxPrintPolicy.computeSlideBitmapSizePx(narrowW, narrowH, dpi = 400)
        assertTrue(pxSize.areaPx <= PptxPrintPolicy.MAX_SLIDE_PIXELS)
        assertTrue(pxSize.widthPx <= PptxPrintPolicy.MAX_SLIDE_DIM_PX)
        assertTrue(pxSize.heightPx <= PptxPrintPolicy.MAX_SLIDE_DIM_PX)

        val tempDir = createTempDirectory("pptx_print_r18").toFile()
        try {
            val out = PptxPrintPolicy.buildTempPrintFile(tempDir, "Annual Review.pptx")
            out.parentFile?.mkdirs()
            out.writeText("%PDF-1.4")
            assertTrue(out.exists())
            assertTrue(PptxPrintPolicy.cleanupTempPrintFile(out))
            assertFalse(out.exists())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `Present defaults ON at 5s, pill cycles 3s-5s-10s-Pause synced, and Saver preserves slide plus elapsed timer`() {
        val state = PptxViewerState(initialSlide = 3, initialTotalSlides = 10)
        state.enterSlideshow(startSlide = 3)
        assertTrue(state.isSlideshowActive)
        assertTrue(state.isAutoAdvanceEnabled)
        assertEquals(5, state.autoAdvanceSeconds)
        assertEquals(0L, state.autoAdvanceElapsedMs)

        // From 5s -> 10s -> Pause -> 3s -> 5s
        state.cycleAutoAdvanceMode()
        assertTrue(state.isAutoAdvanceEnabled)
        assertEquals(10, state.autoAdvanceSeconds)

        state.cycleAutoAdvanceMode()
        assertFalse(state.isAutoAdvanceEnabled)

        state.cycleAutoAdvanceMode()
        assertTrue(state.isAutoAdvanceEnabled)
        assertEquals(3, state.autoAdvanceSeconds)

        state.cycleAutoAdvanceMode()
        assertTrue(state.isAutoAdvanceEnabled)
        assertEquals(5, state.autoAdvanceSeconds)

        // Simulate countdown advancing before SENSOR_LANDSCAPE configuration change
        state.updateAutoAdvanceElapsedMs(2450L)
        state.toggleLandscapeFullscreen()

        @Suppress("UNCHECKED_CAST")
        val savedPayload = with(PptxViewerState.Saver) {
            val scope = androidx.compose.runtime.saveable.SaverScope { true }
            scope.save(state)
        }
        val restored = PptxViewerState.Saver.restore(savedPayload!!)!!
        assertEquals(3, restored.currentSlide)
        assertTrue(restored.isSlideshowActive)
        assertTrue(restored.isAutoAdvanceEnabled)
        assertEquals(5, restored.autoAdvanceSeconds)
        assertTrue(restored.isLandscapeFullscreen)
        assertEquals(2450L, restored.autoAdvanceElapsedMs)
    }

    @Test
    fun `Present zoom uses DeckZoomPolicy 1x to 4x focal math and SlidePaintModel normalizes table column widths`() {
        val zoomed = DeckZoomPolicy.computeDoubleTapState(
            current = DeckZoomPolicy.DeckTransformState(),
            tapX = 250f,
            tapY = 150f,
            viewportWidthPx = 1000f,
            viewportHeightPx = 600f
        )
        assertEquals(DeckZoomPolicy.DOUBLE_TAP_ZOOM, zoomed.scale, 0.001f)
        assertTrue(zoomed.isZoomed)
        assertTrue(zoomed.panX > 0f)
        assertTrue(zoomed.panY > 0f)

        val unzoomed = DeckZoomPolicy.computeDoubleTapState(
            current = zoomed,
            tapX = 250f,
            tapY = 150f,
            viewportWidthPx = 1000f,
            viewportHeightPx = 600f
        )
        assertEquals(DeckZoomPolicy.MIN_ZOOM, unzoomed.scale, 0.001f)
        assertEquals(0f, unzoomed.panX, 0.001f)
        assertEquals(0f, unzoomed.panY, 0.001f)

        val paintTable = SlidePaintModel.PaintTable(
            bounds = PresentationSlideExtractor.NormalizedRect(0.1f, 0.2f, 0.8f, 0.4f),
            rows = listOf(listOf("A", "B", "C")),
            columnWidthFractions = listOf(2f, 4f, 2f),
            headerFillArgb = 0xFFFFFFFFL,
            rowFillArgb = 0xFFFFFFFFL,
            altRowFillArgb = 0xFFFFFFFFL,
            borderArgb = 0xFF000000L,
            headerInkArgb = 0xFF000000L,
            bodyInkArgb = 0xFF000000L
        )
        val normalized = paintTable.normalizedColumnWidths(3)
        assertEquals(0.25f, normalized[0], 0.001f)
        assertEquals(0.50f, normalized[1], 0.001f)
        assertEquals(0.25f, normalized[2], 0.001f)
    }
}
