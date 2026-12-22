package com.example.core.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoMultiTapSeekPolicyTest {

    @Test
    fun singleTapArmsWindowAndDoesNotSeek() {
        val r = VideoMultiTapSeekPolicy.onTap(
            state = VideoMultiTapSeekPolicy.reset(),
            direction = VideoSeekDirection.SEEK_FORWARD,
            currentPositionMs = 30_000L,
            nowMs = 1_000L,
            durationMs = 200_000L
        )
        assertFalse(r.isMultiTapSeek)
        assertEquals(1, r.nextState.tapCount)
        assertTrue(VideoMultiTapSeekPolicy.shouldToggleControlsOnTimeout(r.nextState))
    }

    @Test
    fun doubleTripleQuadTapsAccumulateFromFirstTapPosition() {
        val s1 = VideoMultiTapSeekPolicy.onTap(VideoMultiTapSeekPolicy.reset(), VideoSeekDirection.SEEK_FORWARD, 20_000L, 1_000L, 200_000L)
        val s2 = VideoMultiTapSeekPolicy.onTap(s1.nextState, VideoSeekDirection.SEEK_FORWARD, 25_000L, 1_200L, 200_000L)
        assertTrue(s2.isMultiTapSeek)
        assertEquals(30_000L, s2.targetPositionMs)
        assertEquals("+10s", s2.label)

        val s3 = VideoMultiTapSeekPolicy.onTap(s2.nextState, VideoSeekDirection.SEEK_FORWARD, 35_000L, 1_350L, 200_000L)
        assertEquals(40_000L, s3.targetPositionMs)
        assertEquals("+20s", s3.label)

        val s4 = VideoMultiTapSeekPolicy.onTap(s3.nextState, VideoSeekDirection.SEEK_FORWARD, 45_000L, 1_500L, 200_000L)
        assertEquals(50_000L, s4.targetPositionMs)
        assertEquals("+30s", s4.label)
        assertFalse(VideoMultiTapSeekPolicy.shouldToggleControlsOnTimeout(s4.nextState))
    }

    @Test
    fun cumulativeSeekCapsAt60Seconds() {
        var st = VideoMultiTapSeekPolicy.onTap(VideoMultiTapSeekPolicy.reset(), VideoSeekDirection.SEEK_FORWARD, 10_000L, 1_000L, 300_000L).nextState
        var lastLabel = ""
        var lastTarget = 0L
        for (i in 1..10) {
            val res = VideoMultiTapSeekPolicy.onTap(st, VideoSeekDirection.SEEK_FORWARD, 10_000L, 1_000L + i * 100L, 300_000L)
            st = res.nextState
            lastLabel = res.label
            lastTarget = res.targetPositionMs
        }
        assertEquals("+60s", lastLabel)
        assertEquals(70_000L, lastTarget)
    }

    @Test
    fun oppositeSideTapResetsCount() {
        val s1 = VideoMultiTapSeekPolicy.onTap(VideoMultiTapSeekPolicy.reset(), VideoSeekDirection.SEEK_FORWARD, 40_000L, 1_000L, 200_000L)
        val s2 = VideoMultiTapSeekPolicy.onTap(s1.nextState, VideoSeekDirection.SEEK_FORWARD, 40_000L, 1_150L, 200_000L)
        assertEquals("+10s", s2.label)

        val s3 = VideoMultiTapSeekPolicy.onTap(s2.nextState, VideoSeekDirection.SEEK_BACK, 50_000L, 1_250L, 200_000L)
        assertFalse(s3.isMultiTapSeek)
        assertEquals(1, s3.nextState.tapCount)
        assertEquals(VideoSeekDirection.SEEK_BACK, s3.nextState.side)
    }

    @Test
    fun expiredWindowStartsNewSingleTap() {
        val s1 = VideoMultiTapSeekPolicy.onTap(VideoMultiTapSeekPolicy.reset(), VideoSeekDirection.SEEK_BACK, 40_000L, 1_000L, 200_000L)
        val s2 = VideoMultiTapSeekPolicy.onTap(s1.nextState, VideoSeekDirection.SEEK_BACK, 40_000L, 1_500L, 200_000L)
        assertFalse(s2.isMultiTapSeek)
        assertEquals(1, s2.nextState.tapCount)
    }

    @Test
    fun seekClampsToZeroAndDuration() {
        val b1 = VideoMultiTapSeekPolicy.onTap(VideoMultiTapSeekPolicy.reset(), VideoSeekDirection.SEEK_BACK, 5_000L, 1_000L, 100_000L)
        val b2 = VideoMultiTapSeekPolicy.onTap(b1.nextState, VideoSeekDirection.SEEK_BACK, 5_000L, 1_150L, 100_000L)
        assertEquals(0L, b2.targetPositionMs)
        assertEquals("-10s", b2.label)

        val f1 = VideoMultiTapSeekPolicy.onTap(VideoMultiTapSeekPolicy.reset(), VideoSeekDirection.SEEK_FORWARD, 95_000L, 2_000L, 100_000L)
        val f2 = VideoMultiTapSeekPolicy.onTap(f1.nextState, VideoSeekDirection.SEEK_FORWARD, 95_000L, 2_150L, 100_000L)
        assertEquals(100_000L, f2.targetPositionMs)
    }
}
