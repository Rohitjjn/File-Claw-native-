package com.example.ui.mascot

import com.example.domain.filemanager.CleanHeroState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class MascotLogicTest {

    @Test
    fun emotionMapper_mapsEveryCleanAndGuardianStateDeterministically() {
        assertEquals(
            MascotEmotion.IDLE,
            MascotEmotionMapper.fromCleanState(CleanHeroState.IDLE)
        )
        assertEquals(
            MascotEmotion.CURIOUS_SCANNING,
            MascotEmotionMapper.fromCleanState(CleanHeroState.SCANNING)
        )
        assertEquals(
            MascotEmotion.DETERMINED,
            MascotEmotionMapper.fromCleanState(
                heroState = CleanHeroState.RESULTS,
                usedStorageFraction = 0.62f,
                totalCleanableBytes = 64L * 1024L * 1024L
            )
        )
        assertEquals(
            MascotEmotion.WORRIED,
            MascotEmotionMapper.fromCleanState(
                heroState = CleanHeroState.RESULTS,
                usedStorageFraction = 0.90f,
                totalCleanableBytes = 512L * 1024L * 1024L
            )
        )
        assertEquals(
            MascotEmotion.PROUD,
            MascotEmotionMapper.fromCleanState(
                heroState = CleanHeroState.ALL_CLEAN,
                usedStorageFraction = 0.45f
            )
        )
        assertEquals(
            MascotEmotion.SAD,
            MascotEmotionMapper.fromCleanState(
                heroState = CleanHeroState.IDLE,
                hasStoragePermission = false
            )
        )
        assertEquals(
            MascotEmotion.SAD,
            MascotEmotionMapper.fromCleanState(
                heroState = CleanHeroState.RESULTS,
                hasScanError = true
            )
        )

        // Guardian / Private Safe states
        assertEquals(
            MascotEmotion.IDLE,
            MascotEmotionMapper.fromSafePinState(
                enteredDigits = 0,
                hasError = false,
                isLockedOut = false,
                isUnlocked = false
            )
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
            MascotEmotion.SLEEPY,
            MascotEmotionMapper.fromSafePinState(
                enteredDigits = 0,
                hasError = false,
                isLockedOut = true,
                isUnlocked = false
            )
        )
        assertEquals(
            MascotEmotion.UNLOCKED,
            MascotEmotionMapper.fromSafePinState(
                enteredDigits = 4,
                hasError = false,
                isLockedOut = false,
                isUnlocked = true,
                isVaultEmpty = false
            )
        )
        assertEquals(
            MascotEmotion.INVITING_WAVE,
            MascotEmotionMapper.fromSafePinState(
                enteredDigits = 4,
                hasError = false,
                isLockedOut = false,
                isUnlocked = true,
                isVaultEmpty = true
            )
        )
        assertEquals("smiley", MascotScene.SMILEY.wireName)
        assertEquals("bin", MascotScene.BIN.wireName)
    }

    @Test
    fun stateMachine_sanitizesInvalidInputsWithoutThrowing() {
        val sm = CleanMascotStateMachine(clockMs = { 1_000L })

        val nanUpdate = sm.evaluate(
            CleanMascotInput(
                heroState = CleanHeroState.RESULTS,
                usedStorageFraction = Float.NaN,
                totalCleanableBytes = -500L,
                lastFreedBytes = -10L
            )
        )
        assertEquals(MascotEmotion.DETERMINED, nanUpdate.emotion)

        val infUpdate = sm.evaluate(
            CleanMascotInput(
                heroState = CleanHeroState.IDLE,
                usedStorageFraction = Float.POSITIVE_INFINITY,
                totalCleanableBytes = 0L,
                lastFreedBytes = Long.MAX_VALUE
            )
        )
        assertEquals(MascotEmotion.JOYFUL, infUpdate.emotion)
        assertEquals(2.0f, infUpdate.intensity, 0.01f)

        val deniedUpdate = sm.evaluate(
            CleanMascotInput(
                heroState = CleanHeroState.IDLE,
                usedStorageFraction = Float.NEGATIVE_INFINITY,
                hasStoragePermission = false
            )
        )
        assertEquals(MascotEmotion.SAD, deniedUpdate.emotion)
    }

    @Test
    fun stateMachine_surprisedTransitionsToDeterminedWithinWindow() {
        var now = 1_000L
        val sm = CleanMascotStateMachine(clockMs = { now })

        assertEquals(
            MascotEmotion.CURIOUS_SCANNING,
            sm.evaluate(CleanMascotInput(CleanHeroState.SCANNING)).emotion
        )

        now += 500L
        val firstResults = sm.evaluate(
            CleanMascotInput(
                heroState = CleanHeroState.RESULTS,
                usedStorageFraction = 0.50f,
                totalCleanableBytes = 128L * 1024L * 1024L
            )
        )
        assertEquals(MascotEmotion.SURPRISED, firstResults.emotion)

        now += 749L
        assertEquals(
            MascotEmotion.SURPRISED,
            sm.evaluate(
                CleanMascotInput(
                    heroState = CleanHeroState.RESULTS,
                    usedStorageFraction = 0.50f,
                    totalCleanableBytes = 128L * 1024L * 1024L
                )
            ).emotion
        )

        now += 1L // 750ms elapsed -> within 600-900ms window
        assertEquals(
            MascotEmotion.DETERMINED,
            sm.evaluate(
                CleanMascotInput(
                    heroState = CleanHeroState.RESULTS,
                    usedStorageFraction = 0.50f,
                    totalCleanableBytes = 128L * 1024L * 1024L
                )
            ).emotion
        )
    }

    @Test
    fun stateMachine_joyfulTriggersHeartEyesAboveOneGbAndAutoReturns() {
        var now = 10_000L
        val sm = CleanMascotStateMachine(clockMs = { now })

        val subGbFreed = sm.evaluate(
            CleanMascotInput(
                heroState = CleanHeroState.ALL_CLEAN,
                lastFreedBytes = 250L * 1024L * 1024L,
                lastFreedAtMs = 10_000L
            )
        )
        assertEquals(MascotEmotion.JOYFUL, subGbFreed.emotion)
        assertEquals(1.0f, subGbFreed.intensity, 0.01f)

        now += 3_000L
        assertEquals(
            MascotEmotion.PROUD,
            sm.evaluate(
                CleanMascotInput(
                    heroState = CleanHeroState.ALL_CLEAN,
                    lastFreedBytes = 250L * 1024L * 1024L,
                    lastFreedAtMs = 10_000L
                )
            ).emotion
        )

        now += 1_000L
        val overGbFreed = sm.evaluate(
            CleanMascotInput(
                heroState = CleanHeroState.ALL_CLEAN,
                lastFreedBytes = 1_500L * 1024L * 1024L,
                lastFreedAtMs = now
            )
        )
        assertEquals(MascotEmotion.JOYFUL, overGbFreed.emotion)
        assertEquals(2.0f, overGbFreed.intensity, 0.01f)
    }

    @Test
    fun stateMachine_sleepyAfterTwentySecondsIdleAndWakesOnTouch() {
        var now = 5_000L
        val sm = CleanMascotStateMachine(clockMs = { now })
        val idleInput = CleanMascotInput(heroState = CleanHeroState.IDLE, usedStorageFraction = 0.40f)

        assertEquals(MascotEmotion.IDLE, sm.evaluate(idleInput).emotion)

        now += 19_999L
        assertEquals(MascotEmotion.IDLE, sm.evaluate(idleInput).emotion)

        now += 1L
        assertEquals(MascotEmotion.SLEEPY, sm.evaluate(idleInput).emotion)

        // Touch interaction immediately wakes Clawy
        sm.recordInteraction()
        assertEquals(MascotEmotion.IDLE, sm.evaluate(idleInput).emotion)

        // Storage >= 90% triggers WORRIED while awake
        assertEquals(
            MascotEmotion.WORRIED,
            sm.evaluate(CleanMascotInput(heroState = CleanHeroState.IDLE, usedStorageFraction = 0.91f)).emotion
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
    fun pinnedThreeJsAsset_existsAndMatchesExpectedSizeAndSha256() {
        val candidates = listOf(
            File("src/main/assets/mascot3d/three.module.min.js"),
            File("app/src/main/assets/mascot3d/three.module.min.js")
        )
        val threeFile = candidates.firstOrNull { it.exists() }
        requireNotNull(threeFile) { "Expected pinned three.module.min.js to exist in assets/mascot3d" }
        assertEquals(670_681L, threeFile.length())
        assertTrue(threeFile.inputStream().use { ThreeAssetChecksumVerifier.verifyExpectedThreeJs(it) })
    }
}
