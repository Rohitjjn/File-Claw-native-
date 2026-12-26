package com.example.core.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerEntryPolicyTest {

    @Test
    fun shouldOpen_returnsFalseForNullRequest() {
        assertFalse(PlayerEntryPolicy.shouldOpen(request = null, currentTrackPath = "/music/a.mp3"))
        assertFalse(PlayerEntryPolicy.shouldOpen(request = null, currentTrackPath = null))
    }

    @Test
    fun shouldOpen_returnsFalseForConsumedRequest() {
        val req = PlayerEntryRequest(trackPath = "/music/b.mp3", consumed = true)
        assertFalse(PlayerEntryPolicy.shouldOpen(req, currentTrackPath = "/music/a.mp3"))
        assertFalse(PlayerEntryPolicy.shouldOpen(req, currentTrackPath = null))
    }

    @Test
    fun shouldOpen_returnsFalseForSameTrackPath() {
        val req = PlayerEntryRequest(trackPath = "/music/a.mp3", consumed = false)
        assertFalse(PlayerEntryPolicy.shouldOpen(req, currentTrackPath = "/music/a.mp3"))
    }

    @Test
    fun shouldOpen_returnsTrueForDifferentUnconsumedTrackPath() {
        val req = PlayerEntryRequest(trackPath = "/music/b.mp3", consumed = false)
        assertTrue(PlayerEntryPolicy.shouldOpen(req, currentTrackPath = "/music/a.mp3"))
    }

    @Test
    fun shouldOpen_returnsFalseForBlankTrackPath() {
        assertFalse(PlayerEntryPolicy.shouldOpen(PlayerEntryRequest(""), currentTrackPath = null))
        assertFalse(PlayerEntryPolicy.shouldOpen(PlayerEntryRequest("   "), currentTrackPath = "/music/a.mp3"))
    }

    @Test
    fun shouldOpen_returnsTrueOnFirstOpenWithNoCurrentTrack() {
        val req = PlayerEntryRequest(trackPath = "/music/first.mp3", consumed = false)
        assertTrue(PlayerEntryPolicy.shouldOpen(req, currentTrackPath = null))
    }

    @Test
    fun consume_marksRequestAsConsumedAndPreservesNull() {
        assertNull(PlayerEntryPolicy.consume(null))
        val unconsumed = PlayerEntryRequest(trackPath = "/music/a.mp3", consumed = false)
        val consumed = PlayerEntryPolicy.consume(unconsumed)
        assertEquals(true, consumed?.consumed)
        assertFalse(PlayerEntryPolicy.shouldOpen(consumed, currentTrackPath = "/music/b.mp3"))
    }

    @Test
    fun reopenActiveTrack_preservesQueueStateAndElapsedPosition() {
        val tracks = listOf(
            AudioTrack(id = "/m/1.mp3", path = "/m/1.mp3", fileName = "1.mp3", title = "One", artist = "A", durationMs = 120_000L),
            AudioTrack(id = "/m/2.mp3", path = "/m/2.mp3", fileName = "2.mp3", title = "Two", artist = "A", durationMs = 120_000L)
        )
        val loaded = PlayerQueueStateMachine.loadQueue(tracks, "/m/1.mp3", "m", autoPlay = true).state
        val playingMidway = loaded.copy(currentIndex = 1, elapsedMs = 47_500L, isPlaying = true)

        // Simulating returning from Equalizer with stale initialTrackPath == "/m/1.mp3"
        val staleEntry = PlayerEntryPolicy.consume(PlayerEntryRequest("/m/1.mp3", consumed = false))
        assertFalse(PlayerEntryPolicy.shouldOpen(staleEntry, playingMidway.currentTrack?.path))
        // Simulating reopening the active track "/m/2.mp3"
        val sameEntry = PlayerEntryRequest("/m/2.mp3", consumed = false)
        assertFalse(PlayerEntryPolicy.shouldOpen(sameEntry, playingMidway.currentTrack?.path))

        // Position and track index remain untouched.
        assertEquals("/m/2.mp3", playingMidway.currentTrack?.path)
        assertEquals(47_500L, playingMidway.elapsedMs)
        assertTrue(playingMidway.isPlaying)
    }

    @Test
    fun shouldRestoreInsteadOfOpen_trueOnlyAfterProcessDeathMatchingSavedPath() {
        assertTrue(
            PlayerEntryPolicy.shouldRestoreInsteadOfOpen(
                hasCurrentTrack = false,
                isLoadingQueue = false,
                hasPendingEntryRequest = false,
                requestedPath = "/m/saved.mp3",
                savedLastTrackPath = "/m/saved.mp3"
            )
        )
        assertFalse(
            PlayerEntryPolicy.shouldRestoreInsteadOfOpen(
                hasCurrentTrack = false,
                isLoadingQueue = false,
                hasPendingEntryRequest = false,
                requestedPath = "/m/new.mp3",
                savedLastTrackPath = "/m/saved.mp3"
            )
        )
        assertFalse(
            PlayerEntryPolicy.shouldRestoreInsteadOfOpen(
                hasCurrentTrack = false,
                isLoadingQueue = false,
                hasPendingEntryRequest = true,
                requestedPath = "/m/saved.mp3",
                savedLastTrackPath = "/m/saved.mp3"
            )
        )
        assertFalse(
            PlayerEntryPolicy.shouldRestoreInsteadOfOpen(
                hasCurrentTrack = true,
                isLoadingQueue = false,
                hasPendingEntryRequest = false,
                requestedPath = "/m/saved.mp3",
                savedLastTrackPath = "/m/saved.mp3"
            )
        )
        assertFalse(
            PlayerEntryPolicy.shouldRestoreInsteadOfOpen(
                hasCurrentTrack = false,
                isLoadingQueue = true,
                hasPendingEntryRequest = false,
                requestedPath = "/m/saved.mp3",
                savedLastTrackPath = "/m/saved.mp3"
            )
        )
    }
}
