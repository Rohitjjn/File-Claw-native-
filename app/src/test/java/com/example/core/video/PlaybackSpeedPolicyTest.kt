package com.example.core.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackSpeedPolicyTest {

    @Test
    fun chipSpeeds_containsExpectedOrderedPresets() {
        assertEquals(
            listOf(0.25f, 0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f),
            PlaybackSpeedPolicy.CHIP_SPEEDS
        )
    }

    @Test
    fun boostAndRestoreSpecs_preserveUnityPitchAndClampSpeed() {
        val boost = PlaybackSpeedPolicy.boostSpec()
        assertEquals(2.0f, boost.speed, 0.0001f)
        assertEquals(1.0f, boost.pitch, 0.0001f)

        val restoredLow = PlaybackSpeedPolicy.restoreSpec(0.1f)
        assertEquals(0.25f, restoredLow.speed, 0.0001f)
        assertEquals(1.0f, restoredLow.pitch, 0.0001f)

        val restoredHigh = PlaybackSpeedPolicy.restoreSpec(4.0f)
        assertEquals(2.0f, restoredHigh.speed, 0.0001f)
    }

    @Test
    fun debounceAndLabelFormatting_matchPolicy() {
        assertFalse(PlaybackSpeedPolicy.shouldRestoreAfterDebounce(149L))
        assertTrue(PlaybackSpeedPolicy.shouldRestoreAfterDebounce(150L))
        assertEquals("1x", PlaybackSpeedPolicy.formatChipLabel(1.0f))
        assertEquals("1.25x", PlaybackSpeedPolicy.formatChipLabel(1.25f))
        assertEquals("1.5x", PlaybackSpeedPolicy.formatChipLabel(1.50f))
        assertEquals("2x", PlaybackSpeedPolicy.formatChipLabel(2.0f))
    }

    @Test
    fun snapSliderSpeed_roundsToQuarterIncrementsAndClamps() {
        assertEquals(0.25f, PlaybackSpeedPolicy.snapSliderSpeed(0.1f), 0.0001f)
        assertEquals(0.75f, PlaybackSpeedPolicy.snapSliderSpeed(0.72f), 0.0001f)
        assertEquals(1.0f, PlaybackSpeedPolicy.snapSliderSpeed(1.1f), 0.0001f)
        assertEquals(1.5f, PlaybackSpeedPolicy.snapSliderSpeed(1.48f), 0.0001f)
        assertEquals(2.0f, PlaybackSpeedPolicy.snapSliderSpeed(2.5f), 0.0001f)
    }

    @Test
    fun defaultSpeedHelpers_markExactOneXAtTrueTrackFraction() {
        assertTrue(PlaybackSpeedPolicy.isDefaultSpeed(1.0f))
        assertTrue(PlaybackSpeedPolicy.isDefaultSpeed(1.0004f))
        assertFalse(PlaybackSpeedPolicy.isDefaultSpeed(1.25f))
        assertFalse(PlaybackSpeedPolicy.isDefaultSpeed(0.75f))

        assertEquals(0.75f / 1.75f, PlaybackSpeedPolicy.defaultSpeedFraction(), 0.0001f)
        assertEquals("1x · Default", PlaybackSpeedPolicy.formatSpeedDisplayLabel(1.0f))
        assertEquals("1x · Default", PlaybackSpeedPolicy.formatSpeedDisplayLabel(1.08f))
        assertEquals("1.25x", PlaybackSpeedPolicy.formatSpeedDisplayLabel(1.25f))
        assertEquals("0.25x", PlaybackSpeedPolicy.formatSpeedDisplayLabel(0.1f))
        assertEquals("2x", PlaybackSpeedPolicy.formatSpeedDisplayLabel(2.8f))
    }
}
