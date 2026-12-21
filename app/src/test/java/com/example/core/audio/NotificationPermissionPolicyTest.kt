package com.example.core.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationPermissionPolicyTest {

    @Test
    fun needsRuntimeRequest_falseBelowAndroid13() {
        assertFalse(NotificationPermissionPolicy.needsRuntimeRequest(sdkInt = 32, granted = false))
        assertFalse(NotificationPermissionPolicy.needsRuntimeRequest(sdkInt = 32, granted = true))
        assertFalse(NotificationPermissionPolicy.needsRuntimeRequest(sdkInt = 26, granted = false))
    }

    @Test
    fun needsRuntimeRequest_trueOnAndroid13PlusOnlyWhenDenied() {
        assertTrue(NotificationPermissionPolicy.needsRuntimeRequest(sdkInt = 33, granted = false))
        assertTrue(NotificationPermissionPolicy.needsRuntimeRequest(sdkInt = 34, granted = false))
        assertFalse(NotificationPermissionPolicy.needsRuntimeRequest(sdkInt = 33, granted = true))
        assertFalse(NotificationPermissionPolicy.needsRuntimeRequest(sdkInt = 34, granted = true))
    }

    @Test
    fun shouldAskNow_trueOnlyOnFirstPlayingSessionWhenNotPermanentlyDenied() {
        assertTrue(
            NotificationPermissionPolicy.shouldAskNow(
                hasAskedBefore = false,
                deniedPermanently = false,
                isPlaying = true
            )
        )
    }

    @Test
    fun shouldAskNow_falseWhenAlreadyAskedBefore() {
        assertFalse(
            NotificationPermissionPolicy.shouldAskNow(
                hasAskedBefore = true,
                deniedPermanently = false,
                isPlaying = true
            )
        )
    }

    @Test
    fun shouldAskNow_falseWhenPermanentlyDenied() {
        assertFalse(
            NotificationPermissionPolicy.shouldAskNow(
                hasAskedBefore = false,
                deniedPermanently = true,
                isPlaying = true
            )
        )
        assertFalse(
            NotificationPermissionPolicy.shouldAskNow(
                hasAskedBefore = true,
                deniedPermanently = true,
                isPlaying = true
            )
        )
    }

    @Test
    fun shouldAskNow_falseWhenNotPlaying() {
        assertFalse(
            NotificationPermissionPolicy.shouldAskNow(
                hasAskedBefore = false,
                deniedPermanently = false,
                isPlaying = false
            )
        )
    }

    @Test
    fun prefKeys_matchSpec() {
        assertEquals("playback_notif_asked", NotificationPermissionPolicy.KEY_PLAYBACK_NOTIF_ASKED)
        assertEquals(
            "playback_notif_denied_permanently",
            NotificationPermissionPolicy.KEY_PLAYBACK_NOTIF_DENIED_PERMANENTLY
        )
    }
}
