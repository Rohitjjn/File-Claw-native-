package com.example.core.video

import org.junit.Assert.assertEquals
import org.junit.Test

class VideoGestureRailPolicyTest {

    @Test
    fun brightnessRailRendersOnRightEdge() {
        assertEquals(RailSide.RIGHT, VideoGestureRailPolicy.railSideFor(isBrightness = true))
    }

    @Test
    fun volumeRailRendersOnLeftEdge() {
        assertEquals(RailSide.LEFT, VideoGestureRailPolicy.railSideFor(isBrightness = false))
    }

    @Test
    fun clampFractionBoundsToUnitInterval() {
        assertEquals(0f, VideoGestureRailPolicy.clampFraction(-0.4f), 0.0001f)
        assertEquals(0.6f, VideoGestureRailPolicy.clampFraction(0.6f), 0.0001f)
        assertEquals(1f, VideoGestureRailPolicy.clampFraction(1.9f), 0.0001f)
    }

    @Test
    fun railDimensionsAndDelayMatchSpec() {
        assertEquals(180, VideoGestureRailPolicy.RAIL_HEIGHT_DP)
        assertEquals(6, VideoGestureRailPolicy.RAIL_WIDTH_DP)
        assertEquals(900L, VideoGestureRailPolicy.HIDE_DELAY_MS)
    }
}
