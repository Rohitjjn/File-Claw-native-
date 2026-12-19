package com.example.core.format

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PptxPreviewPolicyTest {

    @Test
    fun `recognizes all supported presentation extensions`() {
        for (ext in listOf("pptx", "PPTX", ".pptm", "ppsx", "potx", "potm", "odp", "otp", "ppt")) {
            assertTrue("Expected $ext to be recognized", PptxPreviewPolicy.isPresentationExtension(ext))
        }
        assertFalse(PptxPreviewPolicy.isPresentationExtension("docx"))
        assertFalse(PptxPreviewPolicy.isPresentationExtension("pdf"))
    }

    @Test
    fun `routes all moderate and large pptx decks to unified native deck on standard device`() {
        val moderate = PptxPreviewPolicy.selectBudget(
            extension = "pptx",
            fileBytes = 4L * 1024L * 1024L,
            memoryClassMb = 256,
            isLowRamDevice = false
        )
        assertEquals(PptxPreviewPolicy.RenderEngine.NATIVE_DECK, moderate.engine)
        assertFalse(moderate.isLowRamProfile)
        assertEquals(PptxPreviewPolicy.HARD_SLIDE_LIMIT, moderate.maxSlides)
        assertNull(moderate.optimizationReason)

        val large = PptxPreviewPolicy.selectBudget(
            extension = "pptx",
            fileBytes = 64L * 1024L * 1024L,
            memoryClassMb = 256,
            isLowRamDevice = false
        )
        assertEquals(PptxPreviewPolicy.RenderEngine.NATIVE_DECK, large.engine)
        assertEquals(PptxPreviewPolicy.HARD_SLIDE_LIMIT, large.maxSlides)
        assertNull(large.optimizationReason)
    }

    @Test
    fun `tightens slide and extract cap on low-ram devices while keeping unified native engine`() {
        val lowRam = PptxPreviewPolicy.selectBudget(
            extension = "pptx",
            fileBytes = 10L * 1024L * 1024L,
            memoryClassMb = 128,
            isLowRamDevice = true
        )
        assertEquals(PptxPreviewPolicy.RenderEngine.NATIVE_DECK, lowRam.engine)
        assertTrue(lowRam.isLowRamProfile)
        assertEquals(PptxPreviewPolicy.LOW_RAM_SLIDE_LIMIT, lowRam.maxSlides)
        assertEquals(PptxPreviewPolicy.LOW_RAM_SLIDE_BITMAP_LRU_BUDGET_BYTES, lowRam.bitmapCacheBudgetBytes)
    }

    @Test
    fun `routes odp otp ppt and ppsx uniformly to native deck`() {
        for (ext in listOf("odp", "otp", "ppt", "ppsx", "potx", "pptm", "potm")) {
            val budget = PptxPreviewPolicy.selectBudget(ext, 512L * 1024L)
            assertEquals("Expected NATIVE_DECK for $ext", PptxPreviewPolicy.RenderEngine.NATIVE_DECK, budget.engine)
        }
    }

    @Test
    fun `visual-route guard enforces NATIVE_DECK, hasVisualLayout, null folio, and zero NoticeBanner`() {
        val visualSlide = PresentationSlideExtractor.ExtractedSlide(
            slideNumber = 1,
            title = "Revenue Slide",
            bodyParagraphs = listOf("Q4 growth"),
            textBoxes = listOf(
                PresentationSlideExtractor.SlideTextBox(
                    bounds = PresentationSlideExtractor.NormalizedRect(0.1f, 0.1f, 0.8f, 0.2f),
                    paragraphs = listOf("Revenue Slide"),
                    isTitle = true
                )
            )
        )
        val paintSpec = SlidePaintModel.build(visualSlide, isDarkSurfaceFallback = false)
        assertTrue(paintSpec.hasVisualLayout)
        assertNull(paintSpec.folio)

        val budget = PptxPreviewPolicy.selectBudget("pptx", 8L * 1024L * 1024L)
        assertEquals(PptxPreviewPolicy.RenderEngine.NATIVE_DECK, budget.engine)
        assertNull(budget.optimizationReason)

        val viewerCandidates = listOf(
            "src/main/java/com/example/ui/preview/pptx/PptxNativeDeckViewer.kt",
            "app/src/main/java/com/example/ui/preview/pptx/PptxNativeDeckViewer.kt"
        ).mapNotNull { p -> java.io.File(p).takeIf { it.isFile }?.readText() }
        val screenCandidates = listOf(
            "src/main/java/com/example/ui/preview/pptx/PptxPreviewScreen.kt",
            "app/src/main/java/com/example/ui/preview/pptx/PptxPreviewScreen.kt"
        ).mapNotNull { p -> java.io.File(p).takeIf { it.isFile }?.readText() }
        assertTrue(viewerCandidates.isNotEmpty() && screenCandidates.isNotEmpty())
        (viewerCandidates + screenCandidates).forEach { code ->
            assertFalse("Unexpected NoticeBanner in presentation UI", code.contains("NoticeBanner"))
            assertFalse("Unexpected optimizationReason in presentation UI", code.contains("optimizationReason"))
        }
    }
}
