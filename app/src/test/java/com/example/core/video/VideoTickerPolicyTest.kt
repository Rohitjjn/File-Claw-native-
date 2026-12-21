package com.example.core.video

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoTickerPolicyTest {

    @Test
    fun shouldEmit_skipsIdenticalSnapshotsAndEmitsOnAnyChange() {
        val base = VideoTickerPolicy.Snapshot(positionMs = 1_000L, durationMs = 10_000L, bufferedMs = 4_000L)
        assertFalse(VideoTickerPolicy.shouldEmit(base, base.copy()))
        assertTrue(VideoTickerPolicy.shouldEmit(base, base.copy(positionMs = 1_250L)))
        assertTrue(VideoTickerPolicy.shouldEmit(base, base.copy(durationMs = 12_000L)))
        assertTrue(VideoTickerPolicy.shouldEmit(base, base.copy(bufferedMs = 4_500L)))
    }
}
