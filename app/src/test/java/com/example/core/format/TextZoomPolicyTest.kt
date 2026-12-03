package com.example.core.format

import org.junit.Assert.assertEquals
import org.junit.Test

class TextZoomPolicyTest {

    @Test
    fun doubleTapTarget_togglesBetweenBaseScaleAndDoubleTapScale() {
        assertEquals(TextZoomPolicy.DOUBLE_TAP_ZOOM, TextZoomPolicy.doubleTapTarget(1.0f), 0.001f)
        assertEquals(TextZoomPolicy.DOUBLE_TAP_ZOOM, TextZoomPolicy.doubleTapTarget(1.25f), 0.001f)
        assertEquals(TextZoomPolicy.DEFAULT_ZOOM, TextZoomPolicy.doubleTapTarget(1.6f), 0.001f)
        assertEquals(TextZoomPolicy.DEFAULT_ZOOM, TextZoomPolicy.doubleTapTarget(2.5f), 0.001f)
        assertEquals(TextZoomPolicy.DEFAULT_ZOOM, TextZoomPolicy.doubleTapTarget(4.5f), 0.001f)
    }

    @Test
    fun doubleTapTarget_handlesInvalidInputAndZoomOutPivot() {
        assertEquals(TextZoomPolicy.DOUBLE_TAP_ZOOM, TextZoomPolicy.doubleTapTarget(Float.NaN), 0.001f)
        assertEquals(TextZoomPolicy.DOUBLE_TAP_ZOOM, TextZoomPolicy.doubleTapTarget(-1f), 0.001f)

        val pivot = TextZoomPolicy.zoomOutPivot(
            anchorViewCoord = 300f,
            tapViewCoord = 420f,
            scaleRatio = 2.5f
        )
        assertEquals(220f, pivot, 0.01f)
    }
}
