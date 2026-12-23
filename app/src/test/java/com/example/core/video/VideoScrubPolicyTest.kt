package com.example.core.video

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoScrubPolicyTest {

    @Test
    fun skipsWhenJumpBelowThreshold() {
        assertFalse(VideoScrubPolicy.shouldPreviewSeek(nowMs = 1_000L, lastPreviewAtMs = 0L, targetPositionMs = 5_900L, lastPreviewPositionMs = 5_000L))
    }

    @Test
    fun skipsWhenIntervalNotElapsed() {
        assertFalse(VideoScrubPolicy.shouldPreviewSeek(nowMs = 1_200L, lastPreviewAtMs = 1_000L, targetPositionMs = 10_000L, lastPreviewPositionMs = 5_000L))
    }

    @Test
    fun allowsWhenBothIntervalAndJumpSatisfied() {
        assertTrue(VideoScrubPolicy.shouldPreviewSeek(nowMs = 1_300L, lastPreviewAtMs = 1_000L, targetPositionMs = 6_000L, lastPreviewPositionMs = 5_000L))
    }

    @Test
    fun allowsBackwardJumpGreaterThanThreshold() {
        assertTrue(VideoScrubPolicy.shouldPreviewSeek(nowMs = 2_000L, lastPreviewAtMs = 1_000L, targetPositionMs = 2_000L, lastPreviewPositionMs = 5_000L))
    }

    @Test
    fun tickerSkipsEmissionWhileScrubbing() {
        val prev = VideoTickerPolicy.Snapshot(1_000L, 10_000L, 2_000L)
        val next = VideoTickerPolicy.Snapshot(1_250L, 10_000L, 2_000L)
        assertFalse(VideoTickerPolicy.shouldEmit(prev, next, isScrubbing = true))
        assertTrue(VideoTickerPolicy.shouldEmit(prev, next, isScrubbing = false))
    }

    @Test
    fun tapSeekMapsAcrossFullTrackWithInsets() {
        // Track width 220px, 10px inset each side => usable 200px (10..210)
        org.junit.Assert.assertEquals(
            0L,
            VideoScrubPolicy.resolveTapSeekPositionMs(tapX = 0f, trackWidthPx = 220f, horizontalInsetPx = 10f, durationMs = 100_000L)
        )
        org.junit.Assert.assertEquals(
            50_000L,
            VideoScrubPolicy.resolveTapSeekPositionMs(tapX = 110f, trackWidthPx = 220f, horizontalInsetPx = 10f, durationMs = 100_000L)
        )
        org.junit.Assert.assertEquals(
            100_000L,
            VideoScrubPolicy.resolveTapSeekPositionMs(tapX = 250f, trackWidthPx = 220f, horizontalInsetPx = 10f, durationMs = 100_000L)
        )
        org.junit.Assert.assertEquals(
            0L,
            VideoScrubPolicy.resolveTapSeekPositionMs(tapX = 100f, trackWidthPx = 220f, horizontalInsetPx = 10f, durationMs = 0L)
        )
    }

    @Test
    fun releaseSeekTargetClampsOutOfRangePositions() {
        org.junit.Assert.assertEquals(0L, VideoScrubPolicy.resolveReleaseSeekTarget(-500L, 60_000L))
        org.junit.Assert.assertEquals(42_500L, VideoScrubPolicy.resolveReleaseSeekTarget(42_500L, 60_000L))
        org.junit.Assert.assertEquals(60_000L, VideoScrubPolicy.resolveReleaseSeekTarget(99_000L, 60_000L))
        org.junit.Assert.assertEquals(0L, VideoScrubPolicy.resolveReleaseSeekTarget(10_000L, 0L))
    }
}
