package com.example.core.audio

import com.example.services.PlayerPlaybackService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackForegroundPolicyTest {

    @Test
    fun actionStopServiceConstant_matchesExpectedAction() {
        assertEquals(
            "com.example.action.PLAYER_SERVICE_STOP",
            PlayerPlaybackService.ACTION_STOP_SERVICE
        )
    }

    @Test
    fun shouldRunForeground_tracksIsPlaying() {
        assertTrue(PlaybackForegroundPolicy.shouldRunForeground(isPlaying = true))
        assertFalse(PlaybackForegroundPolicy.shouldRunForeground(isPlaying = false))
    }

    @Test
    fun shouldSendStopFromForeground_trueWhenHiddenAppStopRequested() {
        assertTrue(
            PlaybackForegroundPolicy.shouldSendStopFromForeground(
                shouldUseStartForegroundService = true
            )
        )
    }

    @Test
    fun shouldSendStopFromForeground_falseWhenForegroundStopRequested() {
        assertFalse(
            PlaybackForegroundPolicy.shouldSendStopFromForeground(
                shouldUseStartForegroundService = false
            )
        )
    }

    @Test
    fun shouldPauseAndStop_trueOnlyWhenPlayingOrServiceRunning() {
        assertFalse(PlaybackForegroundPolicy.shouldPauseAndStop(isPlaying = false, serviceRunning = false))
        assertTrue(PlaybackForegroundPolicy.shouldPauseAndStop(isPlaying = true, serviceRunning = false))
        assertTrue(PlaybackForegroundPolicy.shouldPauseAndStop(isPlaying = false, serviceRunning = true))
        assertTrue(PlaybackForegroundPolicy.shouldPauseAndStop(isPlaying = true, serviceRunning = true))
    }
}
