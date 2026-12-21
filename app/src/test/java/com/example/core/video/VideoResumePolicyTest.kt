package com.example.core.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoResumePolicyTest {

    @Test
    fun decideResume_underFiveSecondsOrZeroDuration_startsOver() {
        assertEquals(VideoResumeAction.START_OVER, VideoResumePolicy.decideResume(4_999L, 120_000L))
        assertEquals(VideoResumeAction.START_OVER, VideoResumePolicy.decideResume(20_000L, 0L))
    }

    @Test
    fun decideResume_withinMiddleRange_resumes() {
        assertEquals(VideoResumeAction.RESUME, VideoResumePolicy.decideResume(5_000L, 100_000L))
        assertEquals(VideoResumeAction.RESUME, VideoResumePolicy.decideResume(92_000L, 100_000L))
    }

    @Test
    fun decideResume_past92Percent_marksEndNear() {
        assertEquals(VideoResumeAction.END_NEAR, VideoResumePolicy.decideResume(92_001L, 100_000L))
        assertEquals(VideoResumeAction.END_NEAR, VideoResumePolicy.decideResume(100_000L, 100_000L))
    }

    @Test
    fun shouldSavePeriodic_onlyWhenPlayingAndIntervalElapsed() {
        assertFalse(VideoResumePolicy.shouldSavePeriodic(0L, 10_000L, isPlaying = false))
        assertFalse(VideoResumePolicy.shouldSavePeriodic(1_000L, 5_999L, isPlaying = true))
        assertTrue(VideoResumePolicy.shouldSavePeriodic(1_000L, 6_000L, isPlaying = true))
    }

    @Test
    fun keysToEvict_trimsOldestEntriesAboveCap() {
        val keys = (1..260).map { "k$it" }
        val evicted = VideoResumePolicy.keysToEvict(keys)
        assertEquals(listOf("k1", "k2", "k3", "k4"), evicted)
        assertTrue(VideoResumePolicy.keysToEvict(listOf("a", "b")).isEmpty())
    }

    @Test
    fun formatTimestamp_handlesMinutesAndHours() {
        assertEquals("00:00", VideoResumePolicy.formatTimestamp(-500L))
        assertEquals("02:05", VideoResumePolicy.formatTimestamp(125_000L))
        assertEquals("1:01:09", VideoResumePolicy.formatTimestamp(3_669_000L))
        assertEquals("Resumed at 02:05", VideoResumePolicy.resumeToastMessage(125_000L))
    }
}
