package com.example.core.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Round31ScrubPolicyTest {

    @Test
    fun releaseTargetsAtExactZeroAndExactDurationClampCleanly() {
        val duration = 120_000L
        assertEquals(0L, VideoScrubPolicy.resolveReleaseSeekTarget(0L, duration))
        assertEquals(0L, VideoScrubPolicy.resolveReleaseSeekTarget(-1L, duration))
        assertEquals(duration, VideoScrubPolicy.resolveReleaseSeekTarget(duration, duration))
        assertEquals(duration, VideoScrubPolicy.resolveReleaseSeekTarget(duration + 500L, duration))
        assertEquals(0L, VideoScrubPolicy.resolveReleaseSeekTarget(5_000L, 0L))
    }

    @Test
    fun tapMappingRespectsInsetsAcrossTrackEdges() {
        assertEquals(0L, VideoScrubPolicy.resolveTapSeekPositionMs(10f, 220f, 10f, 100_000L))
        assertEquals(100_000L, VideoScrubPolicy.resolveTapSeekPositionMs(210f, 220f, 10f, 100_000L))
        assertEquals(25_000L, VideoScrubPolicy.resolveTapSeekPositionMs(60f, 220f, 10f, 100_000L))
    }

    @Test
    fun tickerRemainsBlockedWhileScrubbing() {
        val prev = VideoTickerPolicy.Snapshot(10_000L, 60_000L, 20_000L)
        val next = VideoTickerPolicy.Snapshot(10_500L, 60_000L, 20_000L)
        assertFalse(VideoTickerPolicy.shouldEmit(prev, next, isScrubbing = true))
        assertTrue(VideoTickerPolicy.shouldEmit(prev, next, isScrubbing = false))
    }
}
