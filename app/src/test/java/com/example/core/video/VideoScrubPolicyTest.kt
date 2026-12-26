package com.example.core.video

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoScrubPolicyTest {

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

    @Test
    fun previewSeekThrottlesTo100Ms() {
        assertTrue(VideoScrubPolicy.shouldEmitPreviewSeek(lastPreviewAtMs = 0L, nowMs = 1_000L))
        assertFalse(VideoScrubPolicy.shouldEmitPreviewSeek(lastPreviewAtMs = 1_000L, nowMs = 1_099L))
        assertTrue(VideoScrubPolicy.shouldEmitPreviewSeek(lastPreviewAtMs = 1_000L, nowMs = 1_100L))
    }

    @Test
    fun horizontalSwipeSeekMapsAndClampsAcrossWidth() {
        org.junit.Assert.assertEquals(
            75_000L,
            VideoScrubPolicy.resolveHorizontalSeekMs(
                startPosMs = 30_000L,
                deltaX = 500f,
                widthPx = 1_000f,
                durationMs = 120_000L
            )
        )
        org.junit.Assert.assertEquals(
            0L,
            VideoScrubPolicy.resolveHorizontalSeekMs(
                startPosMs = 10_000L,
                deltaX = -900f,
                widthPx = 1_000f,
                durationMs = 120_000L
            )
        )
        org.junit.Assert.assertEquals(
            120_000L,
            VideoScrubPolicy.resolveHorizontalSeekMs(
                startPosMs = 100_000L,
                deltaX = 900f,
                widthPx = 1_000f,
                durationMs = 120_000L
            )
        )
        org.junit.Assert.assertEquals("+12s", VideoScrubPolicy.formatSeekDeltaLabel(12_000L))
        org.junit.Assert.assertEquals("-1:05", VideoScrubPolicy.formatSeekDeltaLabel(-65_000L))
    }
}
