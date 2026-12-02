package com.example.ui.preview.docx

import com.example.core.format.DocxZoomPolicy
import org.junit.Assert.assertEquals
import org.junit.Test

class DocxNativeZoomPolicyTest {
    @Test fun nativeScaleStartsAtOneHundredPercent() {
        assertEquals(1f, DocxZoomPolicy.DEFAULT_ZOOM)
        assertEquals(100, DocxZoomPolicy.defaultPercent())
        assertEquals(1f, DocxZoomPolicy.coerce(1f))
    }

    @Test fun nativeChromiumScalesAreSanitizedToViewportBounds() {
        assertEquals(.5f, DocxZoomPolicy.coerce(.1f), .001f)
        assertEquals(10f, DocxZoomPolicy.coerce(12f), .001f)
        assertEquals(1f, DocxZoomPolicy.coerce(Float.NaN), .001f)
        assertEquals(1f, DocxZoomPolicy.coerce(Float.POSITIVE_INFINITY), .001f)
    }

    @Test fun doubleTapTargetTogglesBetweenFitAndZoomedIn() {
        assertEquals(4f, DocxZoomPolicy.doubleTapTarget(1f), .001f)
        assertEquals(4f, DocxZoomPolicy.doubleTapTarget(1.49f), .001f)
        assertEquals(1f, DocxZoomPolicy.doubleTapTarget(1.5f), .001f)
        assertEquals(1f, DocxZoomPolicy.doubleTapTarget(4f), .001f)
    }

    @Test fun zoomOutPivotAlignsAnchorAtTapWhenRatioStarts() {
        val ratio = 4f
        val tapX = 800f
        val anchorX = 920f
        val pivotX = DocxDoubleTapMath.zoomOutPivot(anchorX, tapX, ratio)
        val startScreenX = pivotX + ratio * (anchorX - pivotX)
        assertEquals(tapX, startScreenX, 0.01f)
    }

    @Test fun zoomOutPivotEqualsTapWhenAnchorMatchesTap() {
        assertEquals(540f, DocxDoubleTapMath.zoomOutPivot(540f, 540f, 4f), 0.001f)
        assertEquals(200f, DocxDoubleTapMath.zoomOutPivot(200f, 200f, 2.5f), 0.001f)
    }

    @Test fun zoomOutPivotHandlesDegenerateOrNonFiniteInputsSafely() {
        assertEquals(300f, DocxDoubleTapMath.zoomOutPivot(300f, 300f, 1f), 0.001f)
        assertEquals(120f, DocxDoubleTapMath.zoomOutPivot(Float.NaN, 120f, 4f), 0.001f)
        assertEquals(120f, DocxDoubleTapMath.zoomOutPivot(400f, 120f, Float.POSITIVE_INFINITY), 0.001f)
    }
}
