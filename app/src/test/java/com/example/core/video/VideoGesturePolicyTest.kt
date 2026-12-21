package com.example.core.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoGesturePolicyTest {

    @Test
    fun zoneFor_splitsScreenIntoBrightnessCenterAndVolume() {
        assertEquals(VideoTouchZone.BRIGHTNESS, VideoGesturePolicy.zoneFor(100f, 500f, 1000f, 2000f))
        assertEquals(VideoTouchZone.CENTER, VideoGesturePolicy.zoneFor(500f, 500f, 1000f, 2000f))
        assertEquals(VideoTouchZone.VOLUME, VideoGesturePolicy.zoneFor(900f, 500f, 1000f, 2000f))
    }

    @Test
    fun zoneFor_zeroDimensions_defaultsToCenter() {
        assertEquals(VideoTouchZone.CENTER, VideoGesturePolicy.zoneFor(50f, 50f, 0f, 1000f))
        assertEquals(VideoTouchZone.CENTER, VideoGesturePolicy.zoneFor(50f, 50f, 1000f, 0f))
    }

    @Test
    fun nextBrightness_respectsHysteresisAndClamps() {
        assertEquals(0.5f, VideoGesturePolicy.nextBrightness(0.5f, 2f), 0.0001f)
        assertEquals(0.6f, VideoGesturePolicy.nextBrightness(0.5f, 20f), 0.0001f)
        assertEquals(1.0f, VideoGesturePolicy.nextBrightness(0.95f, 100f), 0.0001f)
        assertEquals(0.0f, VideoGesturePolicy.nextBrightness(0.05f, -100f), 0.0001f)
    }

    @Test
    fun nextVolumeStep_clampsWithinRange() {
        assertEquals(8, VideoGesturePolicy.nextVolumeStep(6, 15, 28f))
        assertEquals(15, VideoGesturePolicy.nextVolumeStep(14, 15, 200f))
        assertEquals(0, VideoGesturePolicy.nextVolumeStep(1, 15, -200f))
        assertEquals(0, VideoGesturePolicy.nextVolumeStep(5, 0, 50f))
    }

    @Test
    fun doubleTapAction_mapsLeftBackAndRightForward() {
        assertEquals(VideoSeekDirection.SEEK_BACK, VideoGesturePolicy.doubleTapAction(249f, 500f))
        assertEquals(VideoSeekDirection.SEEK_FORWARD, VideoGesturePolicy.doubleTapAction(250f, 500f))
        assertEquals(VideoSeekDirection.SEEK_FORWARD, VideoGesturePolicy.doubleTapAction(10f, 0f))
    }

    @Test
    fun isLongPressBoost_checksThresholdAndFormatPercent() {
        assertFalse(VideoGesturePolicy.isLongPressBoost(399L))
        assertTrue(VideoGesturePolicy.isLongPressBoost(400L))
        assertEquals("0%", VideoGesturePolicy.formatPercent(-0.2f))
        assertEquals("75%", VideoGesturePolicy.formatPercent(0.75f))
        assertEquals("100%", VideoGesturePolicy.formatPercent(1.5f))
    }
}
