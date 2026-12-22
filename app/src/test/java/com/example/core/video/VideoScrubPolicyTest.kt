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
}
