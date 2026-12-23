package com.example.core.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackgroundPauseAndSessionPrefsTest {

    @Test
    fun shouldPauseOnPlayerExit_matchesBackgroundToggle() {
        assertTrue(BackgroundPlaybackPolicy.shouldPauseOnPlayerExit(backgroundPlayEnabled = false))
        assertFalse(BackgroundPlaybackPolicy.shouldPauseOnPlayerExit(backgroundPlayEnabled = true))
    }

    @Test
    fun shouldRunForeground_startsOnEveryPlayRegardlessOfToggle() {
        assertTrue(PlaybackForegroundPolicy.shouldRunForeground(isPlaying = true))
        assertFalse(PlaybackForegroundPolicy.shouldRunForeground(isPlaying = false))
    }

    @Test
    fun sessionPrefsPolicy_defaultsAndRoundTripsRepeatMode() {
        assertEquals(RepeatMode.ALL, PlayerSessionPrefsPolicy.parseRepeatMode(null))
        assertEquals(RepeatMode.ALL, PlayerSessionPrefsPolicy.parseRepeatMode(""))
        assertEquals(RepeatMode.ALL, PlayerSessionPrefsPolicy.parseRepeatMode("invalid"))

        assertEquals(
            RepeatMode.OFF,
            PlayerSessionPrefsPolicy.parseRepeatMode(PlayerSessionPrefsPolicy.encodeRepeatMode(RepeatMode.OFF))
        )
        assertEquals(
            RepeatMode.ALL,
            PlayerSessionPrefsPolicy.parseRepeatMode(PlayerSessionPrefsPolicy.encodeRepeatMode(RepeatMode.ALL))
        )
        assertEquals(
            RepeatMode.ONE,
            PlayerSessionPrefsPolicy.parseRepeatMode(PlayerSessionPrefsPolicy.encodeRepeatMode(RepeatMode.ONE))
        )
    }

    @Test
    fun loadQueue_preservesInitialShuffleAndRepeat() {
        val tracks = listOf(
            AudioTrack(id = "/m/1.mp3", path = "/m/1.mp3", fileName = "1.mp3", title = "One", artist = "A")
        )
        val fresh = PlayerQueueStateMachine.loadQueue(tracks, "/m/1.mp3", "m").state
        assertFalse(fresh.shuffle)
        assertEquals(RepeatMode.ALL, fresh.repeat)

        val restored = PlayerQueueStateMachine.loadQueue(
            tracks = tracks,
            initialTrackId = "/m/1.mp3",
            folderName = "m",
            initialShuffle = true,
            initialRepeat = RepeatMode.ONE
        ).state
        assertTrue(restored.shuffle)
        assertEquals(RepeatMode.ONE, restored.repeat)
    }

    @Test
    fun shouldPauseAndStop_guardsIdempotentExit() {
        assertFalse(PlaybackForegroundPolicy.shouldPauseAndStop(isPlaying = false, serviceRunning = false))
        assertTrue(PlaybackForegroundPolicy.shouldPauseAndStop(isPlaying = true, serviceRunning = false))
        assertTrue(PlaybackForegroundPolicy.shouldPauseAndStop(isPlaying = false, serviceRunning = true))
        assertTrue(PlaybackForegroundPolicy.shouldPauseAndStop(isPlaying = true, serviceRunning = true))
    }

    @Test
    fun shouldPersistPosition_protectsValidSavedPositionFromZeroOverwrite() {
        assertFalse(PlayerSessionPrefsPolicy.shouldPersistPosition(5_000L, 0L, isPlayerPrepared = false))
        assertFalse(PlayerSessionPrefsPolicy.shouldPersistPosition(0L, 42_000L, isPlayerPrepared = true))
        assertTrue(PlayerSessionPrefsPolicy.shouldPersistPosition(12_000L, 42_000L, isPlayerPrepared = true))
        assertTrue(PlayerSessionPrefsPolicy.shouldPersistPosition(0L, 0L, isPlayerPrepared = true))
    }
}
