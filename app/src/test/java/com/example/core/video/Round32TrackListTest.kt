package com.example.core.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Round32TrackListTest {

    @Test
    fun buildAudioOptionsIncludesUnsupportedTrackWithSuffix() {
        val options = TrackSelectionPolicy.buildAudioOptions(
            listOf(
                RawTrackInfo(0, 0, "en", "AAC", channelCount = 2, isDefault = true, isSelected = true, isSupported = true),
                RawTrackInfo(1, 0, "hi", "AC3 5.1", channelCount = 6, isDefault = false, isSelected = false, isSupported = false)
            )
        )
        assertEquals(2, options.size)
        assertTrue(options[0].isSupported)
        assertFalse(options[0].metadata.contains(TrackSelectionPolicy.UNSUPPORTED_DECODER_SUFFIX))
        assertFalse(options[1].isSupported)
        assertEquals(
            "Hindi · 6 channels · ${TrackSelectionPolicy.UNSUPPORTED_DECODER_SUFFIX}",
            options[1].metadata
        )
    }

    @Test
    fun buildSubtitleOptionsIncludesUnsupportedEmbeddedTrackWithSuffix() {
        val options = TrackSelectionPolicy.buildSubtitleOptions(
            embeddedTracks = listOf(
                RawTrackInfo(0, 0, "en", "SRT", isSelected = false, isSupported = true),
                RawTrackInfo(1, 0, "ja", "ASS", isSelected = false, isSupported = false)
            ),
            sidecars = emptyList(),
            selectedSidecarPath = null,
            subtitlesDisabled = false
        )
        assertEquals(3, options.size)
        assertTrue(options[0].isOffOption)
        assertTrue(options[1].isSupported)
        assertFalse(options[2].isSupported)
        assertTrue(options[2].metadata.endsWith(TrackSelectionPolicy.UNSUPPORTED_DECODER_SUFFIX))
    }

    @Test
    fun tapToSwitchPolicyRoutesOnlyUnsupportedEmbeddedTracksOnExo() {
        val unsupportedAudio = VideoTrackOption("a1", 0, 0, "AC3", isSelected = false, isSupported = false)
        val supportedAudio = VideoTrackOption("a0", 0, 0, "AAC", isSelected = true, isSupported = true)
        val offSub = VideoTrackOption("off", -1, -1, "Off", isSelected = false, isOffOption = true, isSupported = false)
        val sidecar = VideoTrackOption("sc", -1, 0, "Hindi", isSelected = false, isSidecar = true, isSupported = false)

        assertTrue(TrackSelectionPolicy.shouldSwitchToCompatibilityEngine(unsupportedAudio, usingVlcFallback = false))
        assertFalse(TrackSelectionPolicy.shouldSwitchToCompatibilityEngine(unsupportedAudio, usingVlcFallback = true))
        assertFalse(TrackSelectionPolicy.shouldSwitchToCompatibilityEngine(supportedAudio, usingVlcFallback = false))
        assertFalse(TrackSelectionPolicy.shouldSwitchToCompatibilityEngine(offSub, usingVlcFallback = false))
        assertFalse(TrackSelectionPolicy.shouldSwitchToCompatibilityEngine(sidecar, usingVlcFallback = false))
    }
}
