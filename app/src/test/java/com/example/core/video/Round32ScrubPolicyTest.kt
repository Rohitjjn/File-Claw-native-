package com.example.core.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Round32ScrubPolicyTest {

    @Test
    fun releaseSeekTargetClampsCleanlyAtBoundsAndZeroDuration() {
        assertEquals(0L, VideoScrubPolicy.resolveReleaseSeekTarget(-10_000L, 90_000L))
        assertEquals(45_000L, VideoScrubPolicy.resolveReleaseSeekTarget(45_000L, 90_000L))
        assertEquals(90_000L, VideoScrubPolicy.resolveReleaseSeekTarget(120_000L, 90_000L))
        assertEquals(0L, VideoScrubPolicy.resolveReleaseSeekTarget(15_000L, 0L))
    }

    @Test
    fun shouldEmitPreviewSeekIsCompletelyRemoved() {
        val methodNames = VideoScrubPolicy::class.java.declaredMethods.map { it.name }.toSet()
        assertTrue("shouldEmitPreviewSeek must not exist", "shouldEmitPreviewSeek" !in methodNames)
        val fieldNames = VideoScrubPolicy::class.java.declaredFields.map { it.name }.toSet()
        assertTrue("PREVIEW_THROTTLE_MS must not exist", "PREVIEW_THROTTLE_MS" !in fieldNames)
    }

    @Test
    fun doubleTapCumulativeMathLandsExactlyFromBasePosition() {
        val base = 30_000L
        val duration = 180_000L
        val first = VideoMultiTapSeekPolicy.onTap(
            VideoMultiTapSeekPolicy.reset(), VideoSeekDirection.SEEK_FORWARD, base, 1_000L, duration
        )
        val second = VideoMultiTapSeekPolicy.onTap(
            first.nextState, VideoSeekDirection.SEEK_FORWARD, base + 2_000L, 1_150L, duration
        )
        val third = VideoMultiTapSeekPolicy.onTap(
            second.nextState, VideoSeekDirection.SEEK_FORWARD, base + 12_000L, 1_300L, duration
        )
        assertEquals(40_000L, second.targetPositionMs)
        assertEquals("+10s", second.label)
        assertEquals(50_000L, third.targetPositionMs)
        assertEquals("+20s", third.label)
    }
}
