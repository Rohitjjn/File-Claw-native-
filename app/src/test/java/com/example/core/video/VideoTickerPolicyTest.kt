package com.example.core.video

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoTickerPolicyTest {

    @Test
    fun shouldEmit_falseWhenSnapshotUnchanged() {
        val snap = VideoTickerPolicy.Snapshot(positionMs = 5_000L, durationMs = 60_000L, bufferedMs = 15_000L)
        assertFalse(VideoTickerPolicy.shouldEmit(snap, snap))
    }

    @Test
    fun shouldEmit_trueWhenPositionDurationOrBufferChangesAndNotScrubbing() {
        val base = VideoTickerPolicy.Snapshot(positionMs = 5_000L, durationMs = 60_000L, bufferedMs = 15_000L)
        assertTrue(VideoTickerPolicy.shouldEmit(base, base.copy(positionMs = 5_250L)))
        assertTrue(VideoTickerPolicy.shouldEmit(base, base.copy(durationMs = 61_000L)))
        assertTrue(VideoTickerPolicy.shouldEmit(base, base.copy(bufferedMs = 20_000L)))
    }

    @Test
    fun shouldEmit_falseWhenScrubbingEvenIfChanged() {
        val base = VideoTickerPolicy.Snapshot(positionMs = 5_000L, durationMs = 60_000L, bufferedMs = 15_000L)
        assertFalse(VideoTickerPolicy.shouldEmit(base, base.copy(positionMs = 10_000L), isScrubbing = true))
    }
}
