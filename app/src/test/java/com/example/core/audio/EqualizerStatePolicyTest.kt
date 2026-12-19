package com.example.core.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EqualizerStatePolicyTest {

    @Test
    fun clampPercent_clampsLowerAndUpperBounds() {
        assertEquals(-100, EqualizerStatePolicy.clampPercent(-250))
        assertEquals(-100, EqualizerStatePolicy.clampPercent(-100))
        assertEquals(0, EqualizerStatePolicy.clampPercent(0))
        assertEquals(42, EqualizerStatePolicy.clampPercent(42))
        assertEquals(100, EqualizerStatePolicy.clampPercent(100))
        assertEquals(100, EqualizerStatePolicy.clampPercent(180))
    }

    @Test
    fun percentToMillibel_andBack_roundTripsSymmetricRange() {
        val samples = listOf(-100, -75, -50, -15, 0, 10, 45, 70, 100)
        for (pct in samples) {
            val mb = EqualizerStatePolicy.percentToMillibel(pct, minMb = -1500, maxMb = 1500)
            val roundTrip = EqualizerStatePolicy.millibelToPercent(mb, minMb = -1500, maxMb = 1500)
            assertEquals("Round-trip mismatch for $pct%", pct, roundTrip)
        }
    }

    @Test
    fun percentToMillibel_andBack_handlesAsymmetricAndZeroRange() {
        assertEquals(-1500, EqualizerStatePolicy.percentToMillibel(-100, minMb = -1500, maxMb = 1200))
        assertEquals(0, EqualizerStatePolicy.percentToMillibel(0, minMb = -1500, maxMb = 1200))
        assertEquals(1200, EqualizerStatePolicy.percentToMillibel(100, minMb = -1500, maxMb = 1200))
        assertEquals(-750, EqualizerStatePolicy.percentToMillibel(-50, minMb = -1500, maxMb = 1200))
        assertEquals(600, EqualizerStatePolicy.percentToMillibel(50, minMb = -1500, maxMb = 1200))

        assertEquals(-50, EqualizerStatePolicy.millibelToPercent(-750, minMb = -1500, maxMb = 1200))
        assertEquals(50, EqualizerStatePolicy.millibelToPercent(600, minMb = -1500, maxMb = 1200))

        // Zero-width range must never divide by zero.
        assertEquals(0, EqualizerStatePolicy.percentToMillibel(50, minMb = 0, maxMb = 0))
        assertEquals(0, EqualizerStatePolicy.millibelToPercent(0, minMb = 0, maxMb = 0))
    }

    @Test
    fun presets_haveExactOrderAndValues() {
        val expectedOrder = listOf(
            "Flat",
            "Bass Boost",
            "Vocal",
            "Treble Boost",
            "Rock",
            "Electronic"
        )
        assertEquals(expectedOrder, EqualizerStatePolicy.PRESET_NAMES)

        assertEquals(listOf(0, 0, 0, 0, 0), EqualizerStatePolicy.PRESETS["Flat"])
        assertEquals(listOf(90, 60, 20, 0, 0), EqualizerStatePolicy.PRESETS["Bass Boost"])
        assertEquals(listOf(-20, 25, 70, 35, 0), EqualizerStatePolicy.PRESETS["Vocal"])
        assertEquals(listOf(0, 0, 10, 55, 90), EqualizerStatePolicy.PRESETS["Treble Boost"])
        assertEquals(listOf(65, 35, -15, 45, 60), EqualizerStatePolicy.PRESETS["Rock"])
        assertEquals(listOf(80, 45, -5, 20, 70), EqualizerStatePolicy.PRESETS["Electronic"])
    }

    @Test
    fun presetFor_andIsCustom_detectNamedAndBentCurves() {
        assertEquals("Flat", EqualizerStatePolicy.presetFor(listOf(0, 0, 0, 0, 0)))
        assertFalse(EqualizerStatePolicy.isCustom(listOf(0, 0, 0, 0, 0)))

        assertEquals("Bass Boost", EqualizerStatePolicy.presetFor(listOf(90, 60, 20, 0, 0)))
        assertFalse(EqualizerStatePolicy.isCustom(listOf(90, 60, 20, 0, 0)))

        assertEquals("Rock", EqualizerStatePolicy.presetFor(listOf(65, 35, -15, 45, 60)))
        assertFalse(EqualizerStatePolicy.isCustom(listOf(65, 35, -15, 45, 60)))

        val bentCurve = listOf(90, 60, 25, 0, 0)
        assertEquals(EqualizerStatePolicy.PRESET_CUSTOM, EqualizerStatePolicy.presetFor(bentCurve))
        assertTrue(EqualizerStatePolicy.isCustom(bentCurve))
    }

    @Test
    fun resampleLevels_interpolatesForDifferentBandCounts() {
        val same = EqualizerStatePolicy.resampleLevels(listOf(90, 60, 20, 0, 0), 5)
        assertEquals(listOf(90, 60, 20, 0, 0), same)

        val threeBand = EqualizerStatePolicy.resampleLevels(listOf(100, 0, -100), 5)
        assertEquals(listOf(100, 50, 0, -50, -100), threeBand)

        val single = EqualizerStatePolicy.resampleLevels(listOf(10, 40, 80), 1)
        assertEquals(listOf(40), single)
    }

    @Test
    fun frequencyAndPercentFormatting_formatsHumanReadableLabels() {
        assertEquals("60 Hz", EqualizerStatePolicy.formatFrequencyMilliHz(60_000))
        assertEquals("910 Hz", EqualizerStatePolicy.formatFrequencyMilliHz(910_000))
        assertEquals("1.4 kHz", EqualizerStatePolicy.formatFrequencyMilliHz(1_400_000))
        assertEquals("14 kHz", EqualizerStatePolicy.formatFrequencyMilliHz(14_000_000))

        assertEquals("+60%", EqualizerStatePolicy.formatPercentLabel(60))
        assertEquals("0%", EqualizerStatePolicy.formatPercentLabel(0))
        assertEquals("-20%", EqualizerStatePolicy.formatPercentLabel(-20))
        assertEquals("+100%", EqualizerStatePolicy.formatPercentLabel(150))

        assertEquals("equalizer_preset_bass_boost", EqualizerStatePolicy.presetTestTag("Bass Boost"))
        assertEquals("equalizer_preset_custom", EqualizerStatePolicy.presetTestTag("Custom"))
    }

    @Test
    fun bandLevelsCsv_roundTripsAndHandlesMalformedInput() {
        val original = listOf(80, 45, -5, 20, 70)
        val csv = EqualizerStatePolicy.encodeBandLevelsCsv(original)
        assertEquals("80,45,-5,20,70", csv)
        assertEquals(original, EqualizerStatePolicy.parseBandLevelsCsv(csv, 5))

        assertEquals(listOf(0, 0, 0, 0, 0), EqualizerStatePolicy.parseBandLevelsCsv(null, 5))
        assertEquals(listOf(0, 0, 0, 0, 0), EqualizerStatePolicy.parseBandLevelsCsv("bad,data", 5))
        assertEquals(listOf(100, -100), EqualizerStatePolicy.parseBandLevelsCsv("999,-999", 2))
    }

    @Test
    fun backgroundPlaybackPolicy_notificationNeededRespectsSdkAndPermission() {
        assertFalse(
            BackgroundPlaybackPolicy.notificationNeeded(
                backgroundPlayEnabled = false,
                sdkInt = 34,
                hasPostNotificationsPermission = false
            )
        )
        assertFalse(
            BackgroundPlaybackPolicy.notificationNeeded(
                backgroundPlayEnabled = true,
                sdkInt = 32,
                hasPostNotificationsPermission = false
            )
        )
        assertTrue(
            BackgroundPlaybackPolicy.notificationNeeded(
                backgroundPlayEnabled = true,
                sdkInt = 33,
                hasPostNotificationsPermission = false
            )
        )
        assertFalse(
            BackgroundPlaybackPolicy.notificationNeeded(
                backgroundPlayEnabled = true,
                sdkInt = 34,
                hasPostNotificationsPermission = true
            )
        )
    }

    @Test
    fun backgroundPlaybackPolicy_pauseDecisionAndExactToasts() {
        assertTrue(BackgroundPlaybackPolicy.shouldPauseWhenAppHidden(backgroundPlayEnabled = false))
        assertFalse(BackgroundPlaybackPolicy.shouldPauseWhenAppHidden(backgroundPlayEnabled = true))

        assertEquals(
            "Background play on — notification and lock-screen controls added",
            BackgroundPlaybackPolicy.toastFor(true)
        )
        assertEquals(
            "Background play off — music pauses when you leave the app",
            BackgroundPlaybackPolicy.toastFor(false)
        )
        assertEquals(
            "Notification blocked — playback continues but without controls",
            BackgroundPlaybackPolicy.toastForNotificationBlocked()
        )
    }

    @Test
    fun backgroundPlaybackPolicy_evaluateToggleCombinesDecisions() {
        val enabledWithoutPerm = BackgroundPlaybackPolicy.evaluateToggle(
            targetEnabled = true,
            sdkInt = 34,
            hasPostNotificationsPermission = false
        )
        assertTrue(enabledWithoutPerm.shouldStartService)
        assertFalse(enabledWithoutPerm.shouldPauseOnAppHidden)
        assertTrue(enabledWithoutPerm.shouldRequestNotificationPermission)
        assertEquals(
            "Background play on — notification and lock-screen controls added",
            enabledWithoutPerm.toastMessage
        )

        val disabled = BackgroundPlaybackPolicy.evaluateToggle(
            targetEnabled = false,
            sdkInt = 34,
            hasPostNotificationsPermission = true
        )
        assertFalse(disabled.shouldStartService)
        assertTrue(disabled.shouldPauseOnAppHidden)
        assertFalse(disabled.shouldRequestNotificationPermission)
        assertEquals(
            "Background play off — music pauses when you leave the app",
            disabled.toastMessage
        )
    }
}
