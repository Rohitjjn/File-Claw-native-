package com.example.core.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerQueueStateMachineTest {

    private fun track(id: String, title: String = "Track $id") = AudioTrack(
        id = id,
        path = "/storage/emulated/0/Music/$id.mp3",
        fileName = "$id.mp3",
        title = title,
        artist = "Artist $id",
        durationMs = 180_000L
    )

    private val sampleTracks = listOf(
        track("1", "One"),
        track("2", "Two"),
        track("3", "Three"),
        track("4", "Four")
    )

    @Test
    fun loadQueue_defaultsToRepeatAllAndShuffleOff() {
        val transition = PlayerQueueStateMachine.loadQueue(sampleTracks, "2", "Music")
        assertEquals(1, transition.state.currentIndex)
        assertTrue(transition.state.isPlaying)
        assertEquals(RepeatMode.ALL, transition.state.repeat)
        assertFalse(transition.state.shuffle)
        assertTrue(transition.state.upNextQueue.isEmpty())
        assertTrue(transition.shouldLoadCurrent)
        assertTrue(transition.seekToZero)
    }

    @Test
    fun loadQueue_emptyList_staysPaused() {
        val transition = PlayerQueueStateMachine.loadQueue(emptyList(), "missing", "Empty")
        assertTrue(transition.state.tracks.isEmpty())
        assertFalse(transition.state.isPlaying)
        assertTrue(transition.shouldPause)
        assertNull(transition.state.currentTrack)
    }

    @Test
    fun repeatCycle_matchesReferenceOrder() {
        var state = PlayerQueueStateMachine.loadQueue(sampleTracks, "1", "Music").state
        assertEquals(RepeatMode.ALL, state.repeat)

        val toOne = PlayerQueueStateMachine.cycleRepeat(state)
        assertEquals(RepeatMode.ONE, toOne.state.repeat)
        assertEquals("Repeat current track", toOne.toastMessage)

        val toOff = PlayerQueueStateMachine.cycleRepeat(toOne.state)
        assertEquals(RepeatMode.OFF, toOff.state.repeat)
        assertEquals("Repeat off", toOff.toastMessage)

        val backToAll = PlayerQueueStateMachine.cycleRepeat(toOff.state)
        assertEquals(RepeatMode.ALL, backToAll.state.repeat)
        assertEquals("Repeat all", backToAll.toastMessage)
    }

    @Test
    fun playNext_autoAdvanceOnRepeatOne_restartsCurrentTrack() {
        val state = PlayerQueueStateMachine.loadQueue(sampleTracks, "2", "Music").state
            .copy(repeat = RepeatMode.ONE, elapsedMs = 45_000L, isPlaying = true)
        val transition = PlayerQueueStateMachine.playNext(state, autoAdvance = true)
        assertEquals(1, transition.state.currentIndex)
        assertEquals(0L, transition.state.elapsedMs)
        assertTrue(transition.seekToZero)
        assertFalse(transition.shouldLoadCurrent)
        assertTrue(transition.state.isPlaying)
    }

    @Test
    fun playNext_manualNextOnRepeatOne_advancesNormally() {
        val state = PlayerQueueStateMachine.loadQueue(sampleTracks, "2", "Music").state
            .copy(repeat = RepeatMode.ONE, elapsedMs = 45_000L)
        val transition = PlayerQueueStateMachine.playNext(state, autoAdvance = false)
        assertEquals(2, transition.state.currentIndex)
        assertEquals(0L, transition.state.elapsedMs)
        assertTrue(transition.shouldLoadCurrent)
    }

    @Test
    fun playNext_autoAdvanceAtEndWithRepeatOff_pausesAndResets() {
        val state = PlayerQueueStateMachine.loadQueue(sampleTracks, "4", "Music").state
            .copy(repeat = RepeatMode.OFF, elapsedMs = 179_000L, isPlaying = true)
        val transition = PlayerQueueStateMachine.playNext(state, autoAdvance = true)
        assertEquals(3, transition.state.currentIndex)
        assertEquals(0L, transition.state.elapsedMs)
        assertFalse(transition.state.isPlaying)
        assertTrue(transition.shouldPause)
        assertTrue(transition.seekToZero)
    }

    @Test
    fun playNext_autoAdvanceAtEndWithRepeatAll_wrapsToFirst() {
        val state = PlayerQueueStateMachine.loadQueue(sampleTracks, "4", "Music").state
            .copy(repeat = RepeatMode.ALL, isPlaying = true)
        val transition = PlayerQueueStateMachine.playNext(state, autoAdvance = true)
        assertEquals(0, transition.state.currentIndex)
        assertTrue(transition.state.isPlaying)
        assertTrue(transition.shouldLoadCurrent)
    }

    @Test
    fun playNext_shufflePicksDifferentTrackWhenMultipleExist() {
        val state = PlayerQueueStateMachine.loadQueue(sampleTracks, "1", "Music").state
            .copy(shuffle = true, isPlaying = true)
        // Provider returns 0 first (same as current), then 2.
        val choices = ArrayDeque(listOf(0, 2))
        val transition = PlayerQueueStateMachine.playNext(
            current = state,
            autoAdvance = false,
            randomIndexProvider = { choices.removeFirst() }
        )
        assertEquals(2, transition.state.currentIndex)
        assertTrue(transition.shouldLoadCurrent)
    }

    @Test
    fun playNext_shuffleWithSingleTrack_staysOnZero() {
        val state = PlayerQueueStateMachine.loadQueue(listOf(track("1")), "1", "Solo").state
            .copy(shuffle = true, isPlaying = true)
        val transition = PlayerQueueStateMachine.playNext(state, autoAdvance = false)
        assertEquals(0, transition.state.currentIndex)
    }

    @Test
    fun upNextQueue_playNextPrepends_addToQueueAppends_duplicatesAllowed() {
        var state = PlayerQueueStateMachine.loadQueue(sampleTracks, "1", "Music").state
        state = PlayerQueueStateMachine.addToQueue(state, "4").state
        state = PlayerQueueStateMachine.playNextInQueue(state, "3").state
        state = PlayerQueueStateMachine.addToQueue(state, "3").state

        assertEquals(listOf("3", "4", "3"), state.upNextQueue)
        assertEquals(2, state.queuedCountFor("3"))
        assertEquals(1, state.queuedCountFor("4"))

        val firstPop = PlayerQueueStateMachine.playNext(state)
        assertEquals("3", firstPop.state.currentTrack?.id)
        assertEquals(listOf("4", "3"), firstPop.state.upNextQueue)

        val secondPop = PlayerQueueStateMachine.playNext(firstPop.state)
        assertEquals("4", secondPop.state.currentTrack?.id)
        assertEquals(listOf("3"), secondPop.state.upNextQueue)

        val thirdPop = PlayerQueueStateMachine.playNext(secondPop.state)
        assertEquals("3", thirdPop.state.currentTrack?.id)
        assertTrue(thirdPop.state.upNextQueue.isEmpty())
    }

    @Test
    fun upNextQueue_skipsStaleIdsGracefully() {
        val state = PlayerQueueStateMachine.loadQueue(sampleTracks, "1", "Music").state
            .copy(upNextQueue = listOf("missing", "3"))
        val transition = PlayerQueueStateMachine.playNext(state)
        assertEquals("3", transition.state.currentTrack?.id)
        assertTrue(transition.state.upNextQueue.isEmpty())
    }

    @Test
    fun playNext_upNextTakesPrecedenceOverShuffleAndRepeatOff() {
        val state = PlayerQueueStateMachine.loadQueue(sampleTracks, "4", "Music").state
            .copy(shuffle = true, repeat = RepeatMode.OFF, upNextQueue = listOf("2"), isPlaying = true)
        val transition = PlayerQueueStateMachine.playNext(
            current = state,
            autoAdvance = true,
            randomIndexProvider = { 0 }
        )
        assertEquals("2", transition.state.currentTrack?.id)
        assertTrue(transition.state.upNextQueue.isEmpty())
    }

    @Test
    fun playPrev_restartsWhenElapsedOverFourSeconds() {
        val state = PlayerQueueStateMachine.loadQueue(sampleTracks, "2", "Music").state
            .copy(elapsedMs = 4_001L)
        val transition = PlayerQueueStateMachine.playPrev(state)
        assertEquals(1, transition.state.currentIndex)
        assertEquals(0L, transition.state.elapsedMs)
        assertTrue(transition.seekToZero)
        assertFalse(transition.shouldLoadCurrent)
    }

    @Test
    fun playPrev_wrapsBackwardsWhenElapsedAtOrBelowFourSeconds() {
        val state = PlayerQueueStateMachine.loadQueue(sampleTracks, "1", "Music").state
            .copy(elapsedMs = 4_000L)
        val transition = PlayerQueueStateMachine.playPrev(state)
        assertEquals(3, transition.state.currentIndex)
        assertEquals(0L, transition.state.elapsedMs)
        assertTrue(transition.shouldLoadCurrent)
    }

    @Test
    fun moveToTrash_currentTrack_advancesModuloAndStripsQueueDuplicates() {
        val state = PlayerQueueStateMachine.loadQueue(sampleTracks, "4", "Music").state
            .copy(isPlaying = true, elapsedMs = 25_000L, upNextQueue = listOf("4", "2", "4"))
        val transition = PlayerQueueStateMachine.moveToTrash(state, "4")
        assertEquals(listOf("1", "2", "3"), transition.state.tracks.map { it.id })
        assertEquals(0, transition.state.currentIndex)
        assertEquals(0L, transition.state.elapsedMs)
        assertTrue(transition.state.isPlaying)
        assertEquals(listOf("2"), transition.state.upNextQueue)
        assertTrue(transition.shouldLoadCurrent)
        assertEquals("Moved \"Four\" to trash", transition.toastMessage)
    }

    @Test
    fun moveToTrash_beforeCurrent_decrementsCurrentIndex() {
        val state = PlayerQueueStateMachine.loadQueue(sampleTracks, "3", "Music").state
            .copy(isPlaying = true, elapsedMs = 15_000L)
        val transition = PlayerQueueStateMachine.moveToTrash(state, "1")
        assertEquals(1, transition.state.currentIndex)
        assertEquals("3", transition.state.currentTrack?.id)
        assertEquals(15_000L, transition.state.elapsedMs)
        assertFalse(transition.shouldLoadCurrent)
    }

    @Test
    fun moveToTrash_afterCurrent_keepsIndexAndPlaybackUntouched() {
        val state = PlayerQueueStateMachine.loadQueue(sampleTracks, "2", "Music").state
            .copy(isPlaying = true, elapsedMs = 20_000L)
        val transition = PlayerQueueStateMachine.moveToTrash(state, "4")
        assertEquals(1, transition.state.currentIndex)
        assertEquals("2", transition.state.currentTrack?.id)
        assertEquals(20_000L, transition.state.elapsedMs)
        assertFalse(transition.shouldLoadCurrent)
    }

    @Test
    fun moveToTrash_lastRemainingTrack_stopsPlaybackCleanly() {
        val state = PlayerQueueStateMachine.loadQueue(listOf(track("1", "Solo")), "1", "Music").state
            .copy(isPlaying = true, elapsedMs = 10_000L)
        val transition = PlayerQueueStateMachine.moveToTrash(state, "1")
        assertTrue(transition.state.tracks.isEmpty())
        assertEquals(0, transition.state.currentIndex)
        assertEquals(0L, transition.state.elapsedMs)
        assertFalse(transition.state.isPlaying)
        assertTrue(transition.shouldPause)
    }

    @Test
    fun handleDeletedWhilePlaying_skipsWithInformativeToast() {
        val state = PlayerQueueStateMachine.loadQueue(sampleTracks, "2", "Music").state
            .copy(isPlaying = true)
        val transition = PlayerQueueStateMachine.handleDeletedWhilePlaying(state, "2")
        assertEquals("3", transition.state.currentTrack?.id)
        assertEquals("Skipped \"Two\" (file removed)", transition.toastMessage)
        assertTrue(transition.shouldLoadCurrent)
    }

    @Test
    fun recordPlaybackFailure_autoSkipsAfterTwoConsecutiveErrors() {
        val state = PlayerQueueStateMachine.loadQueue(sampleTracks, "1", "Music").state
            .copy(isPlaying = true)

        val first = PlayerQueueStateMachine.recordPlaybackFailure(state, "Decode failed")
        assertEquals(1, first.state.consecutiveErrors)
        assertFalse(first.autoSkippedFromError)
        assertEquals("Decode failed", first.state.errorMessage)
        assertTrue(first.shouldPause)

        val second = PlayerQueueStateMachine.recordPlaybackFailure(first.state, "Decode failed")
        assertTrue(second.autoSkippedFromError)
        assertEquals(1, second.state.currentIndex)
        assertNull(second.state.errorMessage)
        assertTrue(second.shouldLoadCurrent)
        assertNotNull(second.toastMessage)
    }

    @Test
    fun recordPlaybackFailure_singleTrackDoesNotLoopInfinitely() {
        val state = PlayerQueueStateMachine.loadQueue(listOf(track("1")), "1", "Solo").state
            .copy(isPlaying = true)
        val first = PlayerQueueStateMachine.recordPlaybackFailure(state, "Corrupt")
        val second = PlayerQueueStateMachine.recordPlaybackFailure(first.state, "Corrupt")
        assertFalse(second.autoSkippedFromError)
        assertFalse(second.state.isPlaying)
        assertEquals("Corrupt", second.state.errorMessage)
    }

    @Test
    fun updateQueueTracks_preservesCurrentAndPrunesMissingQueueEntries() {
        val state = PlayerQueueStateMachine.loadQueue(sampleTracks, "2", "Music").state
            .copy(elapsedMs = 33_000L, shuffle = true, upNextQueue = listOf("3", "4"))
        val refreshed = listOf(track("0"), track("1"), track("2"), track("3"))
        val updated = PlayerQueueStateMachine.updateQueueTracks(state, refreshed, "Music")
        assertEquals(2, updated.currentIndex)
        assertEquals("2", updated.currentTrack?.id)
        assertEquals(33_000L, updated.elapsedMs)
        assertTrue(updated.shuffle)
        assertEquals(listOf("3"), updated.upNextQueue)
    }
}
