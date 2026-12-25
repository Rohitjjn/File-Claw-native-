package com.example.core.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Round31SpeedPolicyTest {

    @Test
    fun chipSpeeds_includeAllNinePresetsInExactOrder() {
        assertEquals(
            listOf(0.25f, 0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f, 3.0f),
            PlaybackSpeedPolicy.CHIP_SPEEDS
        )
        assertEquals("3x", PlaybackSpeedPolicy.formatChipLabel(3.0f))
        assertEquals("Normal", PlaybackSpeedPolicy.secondaryLabel(1.0f))
        assertNull(PlaybackSpeedPolicy.secondaryLabel(3.0f))
    }

    @Test
    fun boostRestore_preservesSelectedThreeXAndClampsOutOfRange() {
        val boost = PlaybackSpeedPolicy.boostSpec()
        assertEquals(2.0f, boost.speed, 0.0001f)
        assertEquals(1.0f, boost.pitch, 0.0001f)
        assertEquals(150L, PlaybackSpeedPolicy.BOOST_RELEASE_DEBOUNCE_MS)
        assertTrue(PlaybackSpeedPolicy.shouldRestoreAfterDebounce(150L))

        val restored = PlaybackSpeedPolicy.restoreSpec(3.0f)
        assertEquals(3.0f, restored.speed, 0.0001f)
        assertEquals(1.0f, restored.pitch, 0.0001f)
        assertEquals(3.0f, PlaybackSpeedPolicy.sanitizeSpeed(5.0f), 0.0001f)
        assertEquals(0.25f, PlaybackSpeedPolicy.sanitizeSpeed(0.05f), 0.0001f)
    }
}
