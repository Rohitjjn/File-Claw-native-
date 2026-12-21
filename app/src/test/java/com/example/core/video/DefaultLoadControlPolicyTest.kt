package com.example.core.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DefaultLoadControlPolicyTest {

    @Test
    fun params_matchBoundedVideoBufferDurations() {
        val p = DefaultLoadControlPolicy.params()
        assertEquals(15_000, p.minBufferMs)
        assertEquals(50_000, p.maxBufferMs)
        assertEquals(2_500, p.bufferForPlaybackMs)
        assertEquals(5_000, p.bufferForPlaybackAfterRebufferMs)
        assertTrue(p.minBufferMs < p.maxBufferMs)
        assertTrue(p.bufferForPlaybackMs <= p.bufferForPlaybackAfterRebufferMs)
    }

    @Test
    fun params_allDurationsPositiveAndRebufferBelowMin() {
        val p = DefaultLoadControlPolicy.params()
        assertTrue(p.bufferForPlaybackMs > 0)
        assertTrue(p.bufferForPlaybackAfterRebufferMs <= p.minBufferMs)
    }

    @Test
    fun params_returnsVideoDefaultSingleton() {
        assertEquals(DefaultLoadControlPolicy.VIDEO_DEFAULT, DefaultLoadControlPolicy.params())
    }
}
