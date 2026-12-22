package com.example.core.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackNotificationPostPolicyTest {

    @Test
    fun decidePostMediaCard_falseWhenNoActiveItem() {
        assertFalse(
            PlaybackNotificationPostPolicy.decidePostMediaCard(
                hasActiveItem = false,
                isPlaying = true,
                isBuffering = false,
                backgroundPlayEnabled = true
            )
        )
    }

    @Test
    fun decidePostMediaCard_trueWhenPlayingOrPausedWithActiveItem() {
        assertTrue(PlaybackNotificationPostPolicy.decidePostMediaCard(true, true, false, false))
        assertTrue(PlaybackNotificationPostPolicy.decidePostMediaCard(true, false, false, false))
        assertTrue(PlaybackNotificationPostPolicy.decidePostMediaCard(true, false, true, true))
    }

    @Test
    fun decideTransportAction_playingIncludesPrevPauseNextClose() {
        assertEquals(
            listOf(
                PlaybackNotificationPostPolicy.TransportAction.PREVIOUS,
                PlaybackNotificationPostPolicy.TransportAction.PAUSE,
                PlaybackNotificationPostPolicy.TransportAction.NEXT,
                PlaybackNotificationPostPolicy.TransportAction.CLOSE
            ),
            PlaybackNotificationPostPolicy.decideTransportAction(isPlaying = true, hasQueue = true)
        )
    }

    @Test
    fun decideTransportAction_pausedIncludesPrevPlayNextClose() {
        assertEquals(
            listOf(
                PlaybackNotificationPostPolicy.TransportAction.PREVIOUS,
                PlaybackNotificationPostPolicy.TransportAction.PLAY,
                PlaybackNotificationPostPolicy.TransportAction.NEXT,
                PlaybackNotificationPostPolicy.TransportAction.CLOSE
            ),
            PlaybackNotificationPostPolicy.decideTransportAction(isPlaying = false, hasQueue = true)
        )
    }

    @Test
    fun decideTransportAction_emptyQueueOnlyShowsClose() {
        assertEquals(
            listOf(PlaybackNotificationPostPolicy.TransportAction.CLOSE),
            PlaybackNotificationPostPolicy.decideTransportAction(isPlaying = false, hasQueue = false)
        )
    }

    @Test
    fun isOngoing_andPauseOnTaskRemoved() {
        assertTrue(PlaybackNotificationPostPolicy.isOngoing(isPlaying = true, hasActiveItem = true, backgroundPlayEnabled = false))
        assertTrue(PlaybackNotificationPostPolicy.isOngoing(isPlaying = false, hasActiveItem = true, backgroundPlayEnabled = true))
        assertFalse(PlaybackNotificationPostPolicy.isOngoing(isPlaying = false, hasActiveItem = true, backgroundPlayEnabled = false))
        assertTrue(PlaybackNotificationPostPolicy.shouldPauseOnTaskRemoved(hasActiveItem = true))
        assertFalse(PlaybackNotificationPostPolicy.shouldPauseOnTaskRemoved(hasActiveItem = false))
    }
}
