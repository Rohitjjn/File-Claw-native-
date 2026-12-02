package com.example.core.format

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DocxPrintLayoutPolicyTest {
    @Test
    fun `accepts unit-scale print layout when paper width differs from phone viewport`() {
        assertTrue(DocxPrintLayoutPolicy.isReadyForPrint(
            scale = 1.0,
            viewportWidth = 400.0,
            rootWidth = 390.0,
            pageWidth = 794.0,
            transform = "none"
        ))
    }

    @Test
    fun `rejects preview zoom leaking into print`() {
        assertFalse(DocxPrintLayoutPolicy.isReadyForPrint(
            scale = 0.5,
            viewportWidth = 400.0,
            rootWidth = 400.0,
            pageWidth = 400.0,
            transform = "none"
        ))
    }

    @Test
    fun `rejects zero geometry and residual transforms`() {
        assertFalse(DocxPrintLayoutPolicy.isReadyForPrint(
            scale = 1.0,
            viewportWidth = 400.0,
            rootWidth = 0.0,
            pageWidth = 100.0,
            transform = "none"
        ))
        assertFalse(DocxPrintLayoutPolicy.isReadyForPrint(
            scale = 1.0,
            viewportWidth = 400.0,
            rootWidth = 400.0,
            pageWidth = 400.0,
            transform = "matrix(0.5, 0, 0, 0.5, 0, 0)"
        ))
    }

    @Test
    fun `rejects non-finite and zero print dimensions`() {
        assertFalse(DocxPrintLayoutPolicy.isReadyForPrint(
            scale = Double.NaN,
            viewportWidth = 400.0,
            rootWidth = 400.0,
            pageWidth = 400.0,
            transform = "none"
        ))
        assertFalse(DocxPrintLayoutPolicy.isReadyForPrint(
            scale = 1.0,
            viewportWidth = 0.0,
            rootWidth = 400.0,
            pageWidth = 400.0,
            transform = "none"
        ))
    }
}
