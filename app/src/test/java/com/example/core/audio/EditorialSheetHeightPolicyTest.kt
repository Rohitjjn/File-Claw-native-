package com.example.core.audio

import org.junit.Assert.assertEquals
import org.junit.Test

class EditorialSheetHeightPolicyTest {

    @Test
    fun portraitViewport_respectsExistingUpperBounds() {
        assertEquals(620f, EditorialSheetHeightPolicy.computeSheetMaxHeightDp(900f, 0.84f), 0.01f)
        assertEquals(620f, EditorialSheetHeightPolicy.computeSheetMaxHeightDp(900f, 0.72f), 0.01f)
        assertEquals(720f, EditorialSheetHeightPolicy.computeSheetMaxHeightDp(900f, 1.0f), 0.01f)
        assertEquals(450f, EditorialSheetHeightPolicy.computeSheetMaxHeightDp(900f, 0.50f), 0.01f)
    }

    @Test
    fun landscapeViewport360dp_scalesByFractionWithoutOverflow() {
        assertEquals(302.4f, EditorialSheetHeightPolicy.computeSheetMaxHeightDp(360f, 0.84f), 0.01f)
        assertEquals(259.2f, EditorialSheetHeightPolicy.computeSheetMaxHeightDp(360f, 0.72f), 0.01f)
        assertEquals(180.0f, EditorialSheetHeightPolicy.computeSheetMaxHeightDp(360f, 0.50f), 0.01f)
        assertEquals(360.0f, EditorialSheetHeightPolicy.computeSheetMaxHeightDp(360f, 1.0f), 0.01f)
    }

    @Test
    fun modalHeight_leavesVerticalMarginInLandscapeAndCapsInPortrait() {
        assertEquals(320f, EditorialSheetHeightPolicy.computeModalMaxHeightDp(360f), 0.01f)
        assertEquals(620f, EditorialSheetHeightPolicy.computeModalMaxHeightDp(900f), 0.01f)
        assertEquals(0f, EditorialSheetHeightPolicy.computeModalMaxHeightDp(20f), 0.01f)
    }

    @Test
    fun invalidDimensions_clampSafelyToZero() {
        assertEquals(0f, EditorialSheetHeightPolicy.computeSheetMaxHeightDp(0f, 0.84f), 0.01f)
        assertEquals(0f, EditorialSheetHeightPolicy.computeSheetMaxHeightDp(360f, 0f), 0.01f)
        assertEquals(360f, EditorialSheetHeightPolicy.computeSheetMaxHeightDp(360f, 1.5f), 0.01f)
    }
}
