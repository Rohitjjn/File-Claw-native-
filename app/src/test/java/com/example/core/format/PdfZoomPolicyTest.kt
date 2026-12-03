package com.example.core.format

import org.junit.Assert.assertEquals
import org.junit.Test

class PdfZoomPolicyTest {

    @Test
    fun `coerce clamps zoom within 1x to 8x and guards non-finite inputs`() {
        assertEquals(PdfZoomPolicy.MIN_ZOOM, PdfZoomPolicy.coerce(0.5f), 0.0001f)
        assertEquals(PdfZoomPolicy.MAX_ZOOM, PdfZoomPolicy.coerce(12.0f), 0.0001f)
        assertEquals(2.75f, PdfZoomPolicy.coerce(2.75f), 0.0001f)
        assertEquals(PdfZoomPolicy.DEFAULT_ZOOM, PdfZoomPolicy.coerce(Float.NaN), 0.0001f)
        assertEquals(PdfZoomPolicy.DEFAULT_ZOOM, PdfZoomPolicy.coerce(Float.POSITIVE_INFINITY), 0.0001f)
    }

    @Test
    fun `doubleTapTarget toggles cleanly between fit width and 4x magnification`() {
        assertEquals(PdfZoomPolicy.DOUBLE_TAP_ZOOM, PdfZoomPolicy.doubleTapTarget(1.0f), 0.0001f)
        assertEquals(PdfZoomPolicy.DOUBLE_TAP_ZOOM, PdfZoomPolicy.doubleTapTarget(1.49f), 0.0001f)
        assertEquals(PdfZoomPolicy.DEFAULT_ZOOM, PdfZoomPolicy.doubleTapTarget(1.5f), 0.0001f)
        assertEquals(PdfZoomPolicy.DEFAULT_ZOOM, PdfZoomPolicy.doubleTapTarget(4.0f), 0.0001f)
    }

    @Test
    fun `zoomOutPivot anchors zoomed point back onto tap coordinate at start of animation`() {
        // When anchor stayed directly under tap, pivot equals tap
        assertEquals(600f, PdfZoomPolicy.zoomOutPivot(600f, 600f, 4.0f), 0.001f)
        // When zoomed-out scroll clamped near top (anchor landed at y=300 while tap was y=600)
        val pivot = PdfZoomPolicy.zoomOutPivot(anchorViewCoord = 300f, tapViewCoord = 600f, scaleRatio = 4.0f)
        assertEquals(200f, pivot, 0.001f)
        // At t=0 (scale=4.0), anchor 300 transforms to tap 600: pivot + 4 * (300 - pivot)
        assertEquals(600f, pivot + 4.0f * (300f - pivot), 0.001f)
        // Guards invalid ratio or non-finite inputs
        assertEquals(500f, PdfZoomPolicy.zoomOutPivot(400f, 500f, 1.0f), 0.001f)
        assertEquals(500f, PdfZoomPolicy.zoomOutPivot(Float.NaN, 500f, 4.0f), 0.001f)
    }
}
