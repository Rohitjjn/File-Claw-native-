package com.example.core.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackExitAndSeekTest {

    @Test
    fun forceStopPendingLoad_whenBackgroundPlayOff_returnsTrue() {
        assertTrue(PlaybackForegroundPolicy.shouldForceStopPendingLoad(backgroundPlayEnabled = false))
    }

    @Test
    fun forceStopPendingLoad_whenBackgroundPlayOn_returnsFalse() {
        assertFalse(PlaybackForegroundPolicy.shouldForceStopPendingLoad(backgroundPlayEnabled = true))
    }

    @Test
    fun shouldPauseAndStop_idleAndStopped_returnsFalse() {
        assertFalse(PlaybackForegroundPolicy.shouldPauseAndStop(isPlaying = false, serviceRunning = false))
    }

    @Test
    fun shouldPauseAndStop_whenServiceRunningOrPlaying_returnsTrue() {
        assertTrue(PlaybackForegroundPolicy.shouldPauseAndStop(isPlaying = true, serviceRunning = false))
        assertTrue(PlaybackForegroundPolicy.shouldPauseAndStop(isPlaying = false, serviceRunning = true))
    }

    @Test
    fun fadeDownSteps_descendsFromOneToZeroWithinBounds() {
        val steps = VolumeFadePolicy.fadeDownSteps(durationMs = 120L, steps = 4)
        assertEquals(4, steps.size)
        assertEquals(1f, steps.first(), 0.0001f)
        assertEquals(0f, steps.last(), 0.0001f)
        assertTrue(steps.all { it in 0f..1f })
        assertTrue(steps.zipWithNext().all { (a, b) -> a >= b })
    }

    @Test
    fun fadeUpSteps_ascendsFromZeroToOneWithinBounds() {
        val steps = VolumeFadePolicy.fadeUpSteps(durationMs = 200L, steps = 5)
        assertEquals(5, steps.size)
        assertEquals(0f, steps.first(), 0.0001f)
        assertEquals(1f, steps.last(), 0.0001f)
        assertTrue(steps.all { it in 0f..1f })
        assertTrue(steps.zipWithNext().all { (a, b) -> a <= b })
    }

    @Test
    fun fadeSteps_zeroDuration_returnsImmediateEndpoint() {
        assertEquals(listOf(0f), VolumeFadePolicy.fadeDownSteps(durationMs = 0L, steps = 4))
        assertEquals(listOf(1f), VolumeFadePolicy.fadeUpSteps(durationMs = 0L, steps = 5))
    }

    @Test
    fun fadeSteps_minimumTwoStepsWhenPositiveDuration() {
        assertEquals(2, VolumeFadePolicy.fadeDownSteps(durationMs = 80L, steps = 1).size)
        assertEquals(2, VolumeFadePolicy.fadeUpSteps(durationMs = 80L, steps = 0).size)
    }

    @Test
    fun stepDelayMs_neverReturnsZeroOrNegative() {
        assertEquals(30L, VolumeFadePolicy.stepDelayMs(120L, 4))
        assertEquals(1L, VolumeFadePolicy.stepDelayMs(0L, 4))
        assertEquals(10L, VolumeFadePolicy.stepDelayMs(10L, 0))
    }

    @Test
    fun playbackEpochPolicy_detectsStaleEpoch() {
        assertTrue(PlaybackEpochPolicy.compare(start = 7L, current = 7L))
        assertFalse(PlaybackEpochPolicy.compare(start = 7L, current = 8L))
    }
}
