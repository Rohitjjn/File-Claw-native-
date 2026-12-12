package com.example.ui.mascot

import com.example.domain.filemanager.CleanHeroState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class MascotLogicTest {

    @Test
    fun emotionMapper_mapsCleanHeroAndSafeStatesDeterministically() {
        assertEquals(
            MascotEmotion.IDLE,
            MascotEmotionMapper.fromCleanHeroState(CleanHeroState.IDLE)
        )
        assertEquals(
            MascotEmotion.SCANNING,
            MascotEmotionMapper.fromCleanHeroState(CleanHeroState.SCANNING)
        )
        assertEquals(
            MascotEmotion.HAPPY,
            MascotEmotionMapper.fromCleanHeroState(CleanHeroState.RESULTS, 64L * 1024L * 1024L)
        )
        assertEquals(
            MascotEmotion.WORRIED,
            MascotEmotionMapper.fromCleanHeroState(CleanHeroState.RESULTS, 512L * 1024L * 1024L)
        )
        assertEquals(
            MascotEmotion.CELEBRATING,
            MascotEmotionMapper.fromCleanHeroState(CleanHeroState.ALL_CLEAN)
        )

        assertEquals(
            MascotEmotion.TYPING,
            MascotEmotionMapper.fromSafePinState(
                enteredDigits = 2,
                hasError = false,
                isLockedOut = false,
                isUnlocked = false
            )
        )
        assertEquals(
            MascotEmotion.ERROR_SHAKE,
            MascotEmotionMapper.fromSafePinState(
                enteredDigits = 0,
                hasError = true,
                isLockedOut = false,
                isUnlocked = false
            )
        )
        assertEquals(
            MascotEmotion.UNLOCKED,
            MascotEmotionMapper.fromSafePinState(
                enteredDigits = 4,
                hasError = false,
                isLockedOut = false,
                isUnlocked = true
            )
        )
    }

    @Test
    fun fallbackPolicy_gatesLowRamReducedMotionUserToggleAndWebGlErrors() {
        assertFalse(
            MascotFallbackPolicy.shouldUseStaticFallback(
                systemAnimationsEnabled = true,
                user3dEnabled = true,
                isLowRamDevice = false,
                webGlFailed = false
            )
        )
        assertTrue(
            MascotFallbackPolicy.shouldUseStaticFallback(
                systemAnimationsEnabled = false,
                user3dEnabled = true,
                isLowRamDevice = false,
                webGlFailed = false
            )
        )
        assertTrue(
            MascotFallbackPolicy.shouldUseStaticFallback(
                systemAnimationsEnabled = true,
                user3dEnabled = false,
                isLowRamDevice = false,
                webGlFailed = false
            )
        )
        assertTrue(
            MascotFallbackPolicy.shouldUseStaticFallback(
                systemAnimationsEnabled = true,
                user3dEnabled = true,
                isLowRamDevice = true,
                webGlFailed = false
            )
        )
        assertTrue(
            MascotFallbackPolicy.shouldUseStaticFallback(
                systemAnimationsEnabled = true,
                user3dEnabled = true,
                isLowRamDevice = false,
                webGlFailed = true
            )
        )
    }

    @Test
    fun pinnedThreeJsAsset_existsAndMatchesExpectedSha256() {
        val candidates = listOf(
            File("src/main/assets/mascot3d/three.module.min.js"),
            File("app/src/main/assets/mascot3d/three.module.min.js")
        )
        val threeFile = candidates.firstOrNull { it.exists() }
        requireNotNull(threeFile) { "Expected pinned three.module.min.js to exist in assets/mascot3d" }
        assertTrue(threeFile.inputStream().use { ThreeAssetChecksumVerifier.verifyExpectedThreeJs(it) })
    }
}
