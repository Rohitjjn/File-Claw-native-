package com.example.core.video

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoRestorePolicyTest {

    @Test
    fun needsRestore_falseWhenNoCurrentItem() {
        assertFalse(VideoRestorePolicy.needsRestore(playerExists = false, mediaIdMatches = false, hasCurrentItem = false, isInPip = false))
    }

    @Test
    fun needsRestore_falseWhenInPip() {
        assertFalse(VideoRestorePolicy.needsRestore(playerExists = false, mediaIdMatches = false, hasCurrentItem = true, isInPip = true))
    }

    @Test
    fun needsRestore_trueWhenPlayerMissingOrMediaMismatch() {
        assertTrue(VideoRestorePolicy.needsRestore(playerExists = false, mediaIdMatches = true, hasCurrentItem = true, isInPip = false))
        assertTrue(VideoRestorePolicy.needsRestore(playerExists = true, mediaIdMatches = false, hasCurrentItem = true, isInPip = false))
    }

    @Test
    fun needsRestore_falseWhenPlayerExistsAndMediaMatches() {
        assertFalse(VideoRestorePolicy.needsRestore(playerExists = true, mediaIdMatches = true, hasCurrentItem = true, isInPip = false))
    }
}
