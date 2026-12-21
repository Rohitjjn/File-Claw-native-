package com.example.core.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackSelectionPolicyTest {

    @Test
    fun videoLoopMode_cyclesOffOneAllOff() {
        assertEquals(VideoLoopMode.ONE, VideoLoopMode.OFF.next())
        assertEquals(VideoLoopMode.ALL, VideoLoopMode.ONE.next())
        assertEquals(VideoLoopMode.OFF, VideoLoopMode.ALL.next())
    }

    @Test
    fun buildAudioOptions_filtersUnsupportedAndFormatsLabels() {
        val options = TrackSelectionPolicy.buildAudioOptions(
            listOf(
                RawTrackInfo(0, 0, "en", null, channelCount = 6, isDefault = true, isSelected = true, isSupported = true),
                RawTrackInfo(1, 0, "und", "Director", channelCount = 2, isDefault = false, isSelected = false, isSupported = true),
                RawTrackInfo(2, 0, "fr", null, channelCount = 2, isDefault = false, isSelected = false, isSupported = false)
            )
        )
        assertEquals(2, options.size)
        assertEquals("English • 5.1 • Default", options[0].label)
        assertTrue(options[0].isSelected)
        assertEquals("Director • Stereo", options[1].label)
    }

    @Test
    fun buildSubtitleOptions_handlesOffEmbeddedAndSidecarSelection() {
        val embedded = listOf(
            RawTrackInfo(0, 0, "en", null, isSelected = true, isSupported = true)
        )
        val sidecars = listOf(
            SubtitleSidecarCandidate("/m/a.hi.srt", "a.hi.srt", "srt", "hi", "Hindi (SRT)", false)
        )

        val disabled = TrackSelectionPolicy.buildSubtitleOptions(embedded, sidecars, null, subtitlesDisabled = true)
        assertEquals(3, disabled.size)
        assertTrue(disabled[0].isOffOption && disabled[0].isSelected)
        assertFalse(disabled[1].isSelected)
        assertFalse(disabled[2].isSelected)

        val sidecarActive = TrackSelectionPolicy.buildSubtitleOptions(embedded, sidecars, "/m/a.hi.srt", subtitlesDisabled = false)
        assertFalse(sidecarActive[0].isSelected)
        assertFalse(sidecarActive[1].isSelected)
        assertTrue(sidecarActive[2].isSidecar && sidecarActive[2].isSelected)
        assertEquals("Hindi (SRT) • Sidecar", sidecarActive[2].label)
    }
}
