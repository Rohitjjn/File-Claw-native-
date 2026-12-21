package com.example.core.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoFocusPolicyTest {

    @Test
    fun mapFocusChange_mapsLossDuckGainAndUnknown() {
        assertEquals(FocusAction.PAUSE, VideoFocusPolicy.mapFocusChange(VideoFocusPolicy.AUDIOFOCUS_LOSS))
        assertEquals(FocusAction.PAUSE, VideoFocusPolicy.mapFocusChange(VideoFocusPolicy.AUDIOFOCUS_LOSS_TRANSIENT))
        assertEquals(FocusAction.DUCK, VideoFocusPolicy.mapFocusChange(VideoFocusPolicy.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK))
        assertEquals(FocusAction.RESUME, VideoFocusPolicy.mapFocusChange(VideoFocusPolicy.AUDIOFOCUS_GAIN))
        assertEquals(FocusAction.NONE, VideoFocusPolicy.mapFocusChange(99))
    }

    @Test
    fun shouldAutoResume_onlyWhenGainAndPreviouslyPlaying() {
        assertTrue(VideoFocusPolicy.shouldAutoResume(wasPlayingBeforeFocusLoss = true, action = FocusAction.RESUME))
        assertFalse(VideoFocusPolicy.shouldAutoResume(wasPlayingBeforeFocusLoss = false, action = FocusAction.RESUME))
        assertFalse(VideoFocusPolicy.shouldAutoResume(wasPlayingBeforeFocusLoss = true, action = FocusAction.PAUSE))
        assertFalse(VideoFocusPolicy.shouldAutoResume(wasPlayingBeforeFocusLoss = true, action = FocusAction.DUCK))
    }

    @Test
    fun duckAndFullVolume_matchSingleApplicationValues() {
        assertEquals(0.25f, VideoFocusPolicy.DUCK_VOLUME, 0.0001f)
        assertEquals(1.0f, VideoFocusPolicy.FULL_VOLUME, 0.0001f)
    }

    @Test
    fun mapFocusChange_zeroAndArbitraryNegative_mapToNone() {
        assertEquals(FocusAction.NONE, VideoFocusPolicy.mapFocusChange(0))
        assertEquals(FocusAction.NONE, VideoFocusPolicy.mapFocusChange(-99))
    }

    @Test
    fun shouldAutoResume_noneAction_alwaysFalse() {
        assertFalse(VideoFocusPolicy.shouldAutoResume(wasPlayingBeforeFocusLoss = true, action = FocusAction.NONE))
        assertFalse(VideoFocusPolicy.shouldAutoResume(wasPlayingBeforeFocusLoss = false, action = FocusAction.NONE))
    }

    @Test
    fun duckVolume_strictlyBetweenZeroAndFull() {
        assertTrue(VideoFocusPolicy.DUCK_VOLUME > 0f && VideoFocusPolicy.DUCK_VOLUME < VideoFocusPolicy.FULL_VOLUME)
    }
}
