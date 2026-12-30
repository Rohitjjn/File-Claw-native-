package com.example.core.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Round32ZoomPolicyTest {

    @Test
    fun clampZoomRespectsRangeAndNonFiniteValues() {
        assertEquals(1f, VideoZoomPolicy.clampZoom(0.2f), 0.0001f)
        assertEquals(1f, VideoZoomPolicy.clampZoom(-3f), 0.0001f)
        assertEquals(2.3f, VideoZoomPolicy.clampZoom(2.3f), 0.0001f)
        assertEquals(4f, VideoZoomPolicy.clampZoom(9.5f), 0.0001f)
        assertEquals(1f, VideoZoomPolicy.clampZoom(Float.NaN), 0.0001f)
        assertEquals(1f, VideoZoomPolicy.clampZoom(Float.POSITIVE_INFINITY), 0.0001f)
    }

    @Test
    fun shouldSnapBackToOneAtOrBelowOne() {
        assertTrue(VideoZoomPolicy.shouldSnapBackToOne(0.8f))
        assertTrue(VideoZoomPolicy.shouldSnapBackToOne(1f))
        assertTrue(VideoZoomPolicy.shouldSnapBackToOne(Float.NaN))
        assertFalse(VideoZoomPolicy.shouldSnapBackToOne(1.05f))
        assertFalse(VideoZoomPolicy.shouldSnapBackToOne(4f))
    }

    @Test
    fun applyZoomDeltaClampsAndIgnoresInvalidFactors() {
        assertEquals(2f, VideoZoomPolicy.applyZoomDelta(1f, 2f), 0.0001f)
        assertEquals(4f, VideoZoomPolicy.applyZoomDelta(3f, 2f), 0.0001f)
        assertEquals(1f, VideoZoomPolicy.applyZoomDelta(1.2f, 0.5f), 0.0001f)
        assertEquals(2.5f, VideoZoomPolicy.applyZoomDelta(2.5f, Float.NaN), 0.0001f)
        assertEquals(2.5f, VideoZoomPolicy.applyZoomDelta(2.5f, 0f), 0.0001f)
    }

    @Test
    fun formatZoomLabelDropsTrailingZero() {
        assertEquals("1x", VideoZoomPolicy.formatZoomLabel(1f))
        assertEquals("2x", VideoZoomPolicy.formatZoomLabel(2f))
        assertEquals("2.3x", VideoZoomPolicy.formatZoomLabel(2.3f))
        assertEquals("4x", VideoZoomPolicy.formatZoomLabel(5f))
    }

    @Test
    fun formatZoomPercentRoundsToWholePercentAndClamps() {
        assertEquals("100%", VideoZoomPolicy.formatZoomPercent(1f))
        assertEquals("150%", VideoZoomPolicy.formatZoomPercent(1.5f))
        assertEquals("230%", VideoZoomPolicy.formatZoomPercent(2.3f))
        assertEquals("400%", VideoZoomPolicy.formatZoomPercent(5f))
        assertEquals("100%", VideoZoomPolicy.formatZoomPercent(0.5f))
    }

    @Test
    fun shouldUseResizedSurfaceZoomOnlyForVlcOrFfmpegSoftware() {
        assertTrue(VideoZoomPolicy.shouldUseResizedSurfaceZoom(usingVlc = true, videoDecoderName = null))
        assertTrue(VideoZoomPolicy.shouldUseResizedSurfaceZoom(usingVlc = false, videoDecoderName = "ffmpeg.hevc.decoder"))
        assertFalse(VideoZoomPolicy.shouldUseResizedSurfaceZoom(usingVlc = false, videoDecoderName = "c2.qti.avc.decoder"))
        assertFalse(VideoZoomPolicy.shouldUseResizedSurfaceZoom(usingVlc = false, videoDecoderName = null))
    }
}
