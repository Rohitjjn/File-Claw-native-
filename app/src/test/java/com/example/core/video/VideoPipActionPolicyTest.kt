package com.example.core.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoPipActionPolicyTest {

    @Test
    fun buildActions_emptyQueue_returnsEmptyList() {
        assertTrue(
            VideoPipActionPolicy.buildActions(
                isPlaying = true,
                hasPrev = false,
                hasNext = false,
                queueEmpty = true
            ).isEmpty()
        )
    }

    @Test
    fun buildActions_playing_usesPauseActionAndRespectsPrevNext() {
        val actions = VideoPipActionPolicy.buildActions(
            isPlaying = true,
            hasPrev = true,
            hasNext = false,
            queueEmpty = false
        )
        assertEquals(3, actions.size)
        assertEquals(VideoPipActionKind.PREV, actions[0].kind)
        assertTrue(actions[0].isEnabled)
        assertEquals(VideoPipActionKind.PLAY_PAUSE, actions[1].kind)
        assertEquals("Pause", actions[1].title)
        assertTrue(actions[1].showPauseIcon)
        assertEquals(VideoPipActionKind.NEXT, actions[2].kind)
        assertFalse(actions[2].isEnabled)
    }

    @Test
    fun buildActions_paused_usesPlayAction() {
        val actions = VideoPipActionPolicy.buildActions(
            isPlaying = false,
            hasPrev = false,
            hasNext = true
        )
        assertEquals("Play", actions[1].title)
        assertFalse(actions[1].showPauseIcon)
        assertFalse(actions[0].isEnabled)
        assertTrue(actions[2].isEnabled)
    }

    @Test
    fun buildActions_singleItemQueue_disablesPrevAndNextKeepsPlayPause() {
        val actions = VideoPipActionPolicy.buildActions(isPlaying = true, hasPrev = false, hasNext = false)
        assertEquals(3, actions.size)
        assertFalse(actions[0].isEnabled)
        assertTrue(actions[1].isEnabled)
        assertFalse(actions[2].isEnabled)
    }

    @Test
    fun actionStrings_matchCustomBroadcastNamespace() {
        assertEquals("com.example.action.VIDEO_PIP_PREV", VideoPipActionKind.PREV.actionString)
        assertEquals("com.example.action.VIDEO_PIP_PLAY_PAUSE", VideoPipActionKind.PLAY_PAUSE.actionString)
        assertEquals("com.example.action.VIDEO_PIP_NEXT", VideoPipActionKind.NEXT.actionString)
    }

    @Test
    fun buildActions_bothPrevAndNextEnabled_setsAllEnabled() {
        val actions = VideoPipActionPolicy.buildActions(isPlaying = false, hasPrev = true, hasNext = true)
        assertTrue(actions.all { it.isEnabled })
    }
}
