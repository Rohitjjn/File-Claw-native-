package com.example.core.video

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoSeekPolicyTest {

    @Test
    fun useExactForSlider_onlyOnNonNegativeScrubFinish() {
        assertTrue(VideoSeekPolicy.useExactForSlider(targetMs = 0L, isScrubFinish = true))
        assertTrue(VideoSeekPolicy.useExactForSlider(targetMs = 42_000L, isScrubFinish = true))
        assertFalse(VideoSeekPolicy.useExactForSlider(targetMs = 42_000L, isScrubFinish = false))
        assertFalse(VideoSeekPolicy.useExactForSlider(targetMs = -1L, isScrubFinish = true))
    }

    @Test
    fun useExactForSlider_largeDurationOnFinish_returnsTrue() {
        assertTrue(VideoSeekPolicy.useExactForSlider(targetMs = 10_800_000L, isScrubFinish = true))
    }

    @Test
    fun useExactForSlider_zeroWhileNotFinished_returnsFalse() {
        assertFalse(VideoSeekPolicy.useExactForSlider(targetMs = 0L, isScrubFinish = false))
    }
}
