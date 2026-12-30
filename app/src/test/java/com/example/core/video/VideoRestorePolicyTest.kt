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

    @Test
    fun needsRestore_trueWhenPlayerIdleErroredOrMissingMediaItem() {
        assertTrue(
            VideoRestorePolicy.needsRestore(
                playerExists = true,
                mediaIdMatches = true,
                hasCurrentItem = true,
                isInPip = false,
                isPlayerIdle = true
            )
        )
        assertTrue(
            VideoRestorePolicy.needsRestore(
                playerExists = true,
                mediaIdMatches = true,
                hasCurrentItem = true,
                isInPip = false,
                hasPlayerError = true
            )
        )
        assertTrue(
            VideoRestorePolicy.needsRestore(
                playerExists = true,
                mediaIdMatches = true,
                hasCurrentItem = true,
                isInPip = false,
                hasMediaItem = false
            )
        )
    }

    @Test
    fun needsRestore_falseWhenOpeningOrPreparing() {
        assertFalse(
            VideoRestorePolicy.needsRestore(
                playerExists = true,
                mediaIdMatches = true,
                hasCurrentItem = true,
                isInPip = false,
                isPlayerIdle = true,
                isOpeningOrPreparing = true
            )
        )
        assertFalse(
            VideoRestorePolicy.needsRestore(
                playerExists = true,
                mediaIdMatches = false,
                hasCurrentItem = true,
                isInPip = false,
                isOpeningOrPreparing = true
            )
        )
    }

    @Test
    fun shouldSavePositionNow_protectsValidSavedPositionDuringIdleAndInit() {
        assertFalse(VideoRestorePolicy.shouldSavePositionNow(isPlayerIdle = true, hasPendingResumeCheck = false, positionMs = 20_000L, existingSavedMs = 15_000L, durationMs = 60_000L))
        assertFalse(VideoRestorePolicy.shouldSavePositionNow(isPlayerIdle = false, hasPendingResumeCheck = true, positionMs = 0L, existingSavedMs = 15_000L, durationMs = 60_000L))
        assertFalse(VideoRestorePolicy.shouldSavePositionNow(isPlayerIdle = false, hasPendingResumeCheck = false, positionMs = 0L, existingSavedMs = 25_000L, durationMs = 60_000L))
        assertFalse(VideoRestorePolicy.shouldSavePositionNow(isPlayerIdle = false, hasPendingResumeCheck = false, positionMs = 500L, existingSavedMs = 0L, durationMs = 0L))
        assertTrue(VideoRestorePolicy.shouldSavePositionNow(isPlayerIdle = false, hasPendingResumeCheck = false, positionMs = 30_000L, existingSavedMs = 15_000L, durationMs = 60_000L))
        assertTrue(VideoRestorePolicy.shouldSavePositionNow(isPlayerIdle = false, hasPendingResumeCheck = false, positionMs = 59_000L, existingSavedMs = 15_000L, durationMs = 60_000L))
    }

    @Test
    fun shouldShowResumeToastOnReady_onlyWhenAutoPlayingResume() {
        assertTrue(VideoRestorePolicy.shouldShowResumeToastOnReady(autoPlay = true, action = VideoResumeAction.RESUME))
        assertFalse(VideoRestorePolicy.shouldShowResumeToastOnReady(autoPlay = false, action = VideoResumeAction.RESUME))
        assertFalse(VideoRestorePolicy.shouldShowResumeToastOnReady(autoPlay = true, action = VideoResumeAction.START_OVER))
        assertFalse(VideoRestorePolicy.shouldShowResumeToastOnReady(autoPlay = true, action = VideoResumeAction.END_NEAR))
    }
}
