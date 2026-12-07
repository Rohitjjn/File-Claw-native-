package com.example.core.format

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
    fun `streams moderate pptx over WebViewAssetLoader on standard device`() {
        val budget = PptxPreviewPolicy.selectBudget(
            extension = "pptx",
            fileBytes = 4L * 1024L * 1024L,
            memoryClassMb = 256,
            isLowRamDevice = false
        )
        assertEquals(PptxPreviewPolicy.RenderEngine.WEB_STREAM, budget.engine)
        assertFalse(budget.isLowRamProfile)
        assertEquals(PptxPreviewPolicy.HARD_SLIDE_LIMIT, budget.maxSlides)
        assertNull(budget.optimizationReason)
    }

    @Test
    fun `routes large pptx to memory-safe native deck on standard device`() {
        val budget = PptxPreviewPolicy.selectBudget(
            extension = "pptx",
            fileBytes = PptxPreviewPolicy.STANDARD_WEB_STREAM_LIMIT_BYTES + 1L,
            memoryClassMb = 256,
            isLowRamDevice = false
        )
        assertEquals(PptxPreviewPolicy.RenderEngine.NATIVE_DECK, budget.engine)
        assertNotNull(budget.optimizationReason)
    }

    @Test
    fun `tightens threshold and slide cap on low-ram devices`() {
        val overLowRamLimit = PptxPreviewPolicy.selectBudget(
            extension = "pptx",
            fileBytes = PptxPreviewPolicy.LOW_RAM_WEB_STREAM_LIMIT_BYTES + 1024L,
            memoryClassMb = 128,
            isLowRamDevice = true
        )
        assertEquals(PptxPreviewPolicy.RenderEngine.NATIVE_DECK, overLowRamLimit.engine)
        assertTrue(overLowRamLimit.isLowRamProfile)
        assertEquals(PptxPreviewPolicy.LOW_RAM_SLIDE_LIMIT, overLowRamLimit.maxSlides)
    }

    @Test
    fun `routes odp otp and legacy ppt to native deck and recovers on webview failure`() {
        val odp = PptxPreviewPolicy.selectBudget("odp", 512L * 1024L)
        val ppt = PptxPreviewPolicy.selectBudget("ppt", 512L * 1024L)
        val fallback = PptxPreviewPolicy.selectBudget(
            extension = "pptx",
            fileBytes = 1024L * 1024L,
            webViewProcessFailed = true
        )
        assertEquals(PptxPreviewPolicy.RenderEngine.NATIVE_DECK, odp.engine)
        assertEquals(PptxPreviewPolicy.RenderEngine.NATIVE_DECK, ppt.engine)
        assertEquals(PptxPreviewPolicy.RenderEngine.NATIVE_DECK, fallback.engine)
    }
}
