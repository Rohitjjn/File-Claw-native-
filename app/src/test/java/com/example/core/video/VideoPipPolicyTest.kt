package com.example.core.video

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoPipPolicyTest {

    @Test
    fun decideAutoPip_requiresPlayingEnabledAndActiveRoute() {
        assertTrue(VideoPipPolicy.decideAutoPip(isPlaying = true, enabled = true, routeActive = true))
        assertFalse(VideoPipPolicy.decideAutoPip(isPlaying = false, enabled = true, routeActive = true))
        assertFalse(VideoPipPolicy.decideAutoPip(isPlaying = true, enabled = false, routeActive = true))
        assertFalse(VideoPipPolicy.decideAutoPip(isPlaying = true, enabled = true, routeActive = false))
    }

    @Test
    fun decideAutoPip_blocksErrorAndBufferingOnly() {
        assertFalse(
            VideoPipPolicy.decideAutoPip(
                isPlaying = true,
                enabled = true,
                routeActive = true,
                hasError = true
            )
        )
        assertFalse(
            VideoPipPolicy.decideAutoPip(
                isPlaying = true,
                enabled = true,
                routeActive = true,
                isBufferingOnly = true
            )
        )
    }

    @Test
    fun decideAutoPip_errorAndBufferingTogether_returnsFalse() {
        assertFalse(
            VideoPipPolicy.decideAutoPip(
                isPlaying = true,
                enabled = true,
                routeActive = true,
                hasError = true,
                isBufferingOnly = true
            )
        )
    }

    @Test
    fun preferenceConstants_defaultAutoPipOn() {
        assertTrue(VideoPipPolicy.DEFAULT_AUTO_PIP)
        assertTrue(VideoPipPolicy.KEY_AUTO_PIP == "video_pip_auto")
        assertTrue(VideoPipPolicy.PREFS_NAME == "video_pip_prefs")
    }

    @Test
    fun decideAutoPip_allFalse_returnsFalse() {
        assertFalse(
            VideoPipPolicy.decideAutoPip(
                isPlaying = false,
                enabled = false,
                routeActive = false,
                hasError = false,
                isBufferingOnly = false
            )
        )
    }
}
