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

    @Test
    fun restCycle_isDeterministicAndTransitionsActiveToRestAndBack() {
        val c1 = MascotRestCycleController(seed = 0x434C4157L, initialClockMs = 0L)
        val c2 = MascotRestCycleController(seed = 0x434C4157L, initialClockMs = 0L)

        // Starts ACTIVE with non-zero sway after initial edge blend
        val fStart = c1.update(1_500L)
        assertEquals(MascotRestCyclePhase.ACTIVE, fStart.phase)
        assertTrue(fStart.swayAmplitudeScale > 0.9f)
        assertEquals(fStart, c2.update(1_500L))

        // Step in 500ms increments up to 10s: must visit REST where sway == 0 and breath == 0.30,
        // and then transition back to ACTIVE.
        var sawRest = false
        var returnedActiveAfterRest = false
        var nowMs = 0L
        while (nowMs <= 12_000L) {
            val frame = c1.update(nowMs)
            assertEquals(frame, c2.update(nowMs))
            if (frame.phase == MascotRestCyclePhase.REST) {
                sawRest = true
                assertEquals(0f, frame.swayAmplitudeScale, 0.0001f)
                assertEquals(0.30f, frame.breathingAmplitudeScale, 0.0001f)
                assertEquals(0f, frame.lookOffset, 0.0001f)
            } else if (sawRest && frame.phase == MascotRestCyclePhase.ACTIVE) {
                returnedActiveAfterRest = true
                break
            }
            nowMs += 250L
        }
        assertTrue("Expected rest cycle to enter REST phase within 12s", sawRest)
        assertTrue("Expected rest cycle to return to ACTIVE phase after REST", returnedActiveAfterRest)
    }

    @Test
    fun easingAndScalarTween_supportSmooth300to600msAndOneSecondFillMorph() {
        assertEquals(0f, MascotEasing.easeInOutCubic(0f), 0.0001f)
        assertEquals(0.5f, MascotEasing.easeInOutCubic(0.5f), 0.0001f)
        assertEquals(1f, MascotEasing.easeInOutCubic(1f), 0.0001f)
        assertEquals(0f, MascotEasing.easeInOutSine(0f), 0.0001f)
        assertEquals(1f, MascotEasing.easeInOutSine(1f), 0.0001f)
        assertTrue("easeOutBack should overshoot > 1f mid-curve", MascotEasing.easeOutBack(0.6f) > 1.0f)
        assertEquals(1f, MascotEasing.easeOutBack(1f), 0.0001f)

        val fillTween = MascotScalarTween(initialValue = 0.2f, defaultDurationMs = 1_000f)
        fillTween.retarget(0.8f, nowMs = 1_000L)
        assertTrue(fillTween.isActive)
        assertEquals(0.2f, fillTween.sample(1_000L), 0.0001f)
        assertEquals(0.5f, fillTween.sample(1_500L), 0.001f)
        assertEquals(0.8f, fillTween.sample(2_000L), 0.0001f)
        assertFalse(fillTween.isActive)
    }

    @Test
    fun sleepyZzzLifecycle_staggersThreeBubblesRisesAndSyncsWithLockoutCadence() {
        val b0 = MascotZzzLifecycle.sampleBubble(index = 0, timeSec = 0.8f, lockoutSeconds = 0L)
        val b1 = MascotZzzLifecycle.sampleBubble(index = 1, timeSec = 0.8f, lockoutSeconds = 0L)
        val b2 = MascotZzzLifecycle.sampleBubble(index = 2, timeSec = 0.8f, lockoutSeconds = 0L)

        // Distinct staggered progress & scale in [0.4, 0.9]
        assertTrue(b0.progress != b1.progress && b1.progress != b2.progress)
        listOf(b0, b1, b2).forEach { b ->
            assertTrue(b.scale in 0.4f..0.9f)
            assertTrue(b.offsetY >= 0f)
            assertTrue(b.opacity in 0f..1f)
        }

        // Later time advances upward (y +0.25/s within cycle)
        val early = MascotZzzLifecycle.sampleBubble(index = 0, timeSec = 0.5f, lockoutSeconds = 0L)
        val later = MascotZzzLifecycle.sampleBubble(index = 0, timeSec = 1.5f, lockoutSeconds = 0L)
        assertTrue(later.offsetY > early.offsetY)
        assertTrue(later.scale > early.scale)

        // Lockout cadence changes cleanly between high lockout (>20s) and near-unlock (<=8s)
        assertTrue(MascotZzzLifecycle.cadenceMultiplier(30L) < MascotZzzLifecycle.cadenceMultiplier(5L))

        // Sleepy mouth gently opens and closes over 1.5s cycle
        assertEquals(0f, MascotZzzLifecycle.sleepyMouthOpenFactor(0f, 1.5f), 0.001f)
        assertEquals(1f, MascotZzzLifecycle.sleepyMouthOpenFactor(0.75f, 1.5f), 0.001f)
        assertEquals(0f, MascotZzzLifecycle.sleepyMouthOpenFactor(1.499f, 1.5f), 0.02f)
    }

    @Test
    fun blinkAndMotionCurves_respectPerEmotionRatesAndDampedOscillations() {
        assertEquals(null, MascotBlinkPolicy.blinkIntervalSec(MascotEmotion.SLEEPY, MascotRestCyclePhase.REST))
        val surprised = MascotBlinkPolicy.blinkIntervalSec(MascotEmotion.SURPRISED, MascotRestCyclePhase.ACTIVE)!!
        val normal = MascotBlinkPolicy.blinkIntervalSec(MascotEmotion.IDLE, MascotRestCyclePhase.ACTIVE)!!
        val rested = MascotBlinkPolicy.blinkIntervalSec(MascotEmotion.IDLE, MascotRestCyclePhase.REST)!!
        assertTrue(surprised < normal)
        assertTrue(normal < rested)

        // Wrong PIN shake peaks around +-0.22 rad and decays cleanly to 0 at end
        val peakEarly = MascotMotionCurves.wrongPinHeadYaw(1f / 12f)
        assertTrue(kotlin.math.abs(peakEarly) <= 0.22f)
        assertTrue(kotlin.math.abs(peakEarly) > 0.17f)
        assertEquals(0f, MascotMotionCurves.wrongPinHeadYaw(1f), 0.0001f)

        // Scan shake envelope starts and ends at 0, peaking in the middle
        assertEquals(0f, MascotMotionCurves.scanShakeEnvelope(0f), 0.0001f)
        assertTrue(MascotMotionCurves.scanShakeEnvelope(0.45f) > 0.7f)
        assertEquals(0f, MascotMotionCurves.scanShakeEnvelope(1f), 0.0001f)

        // Tap lid pop overshoots before settling back to 0
        val popPeak = MascotMotionCurves.tapLidPopAngleRad(0.28f, peakRad = -0.85f)
        assertTrue(popPeak < -0.85f) // negative angle overshoot beyond -0.85 rad
        assertEquals(0f, MascotMotionCurves.tapLidPopAngleRad(1f, peakRad = -0.85f), 0.0001f)
    }
}
