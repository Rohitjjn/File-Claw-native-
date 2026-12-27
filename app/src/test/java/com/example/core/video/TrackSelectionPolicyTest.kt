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
    fun buildAudioOptions_includesUnsupportedAndFormatsLabels() {
        val options = TrackSelectionPolicy.buildAudioOptions(
            listOf(
                RawTrackInfo(0, 0, "en", null, channelCount = 6, isDefault = true, isSelected = true, isSupported = true),
                RawTrackInfo(1, 0, "und", "Director", channelCount = 2, isDefault = false, isSelected = false, isSupported = true),
                RawTrackInfo(2, 0, "fr", null, channelCount = 2, isDefault = false, isSelected = false, isSupported = false)
            )
        )
        assertEquals(3, options.size)
        assertEquals("English • 5.1 • Default", options[0].label)
        assertTrue(options[0].isSelected)
        assertTrue(options[0].isSupported)
        assertEquals("Director • Stereo", options[1].label)
        assertFalse(options[2].isSupported)
        assertTrue(options[2].metadata.contains(TrackSelectionPolicy.UNSUPPORTED_DECODER_SUFFIX))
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
        assertEquals("OFF", sidecarActive[0].badgeLabel)
        assertEquals("EMBEDDED", sidecarActive[1].badgeLabel)
        assertEquals("EXTERNAL", sidecarActive[2].badgeLabel)
        assertEquals("Hindi (SRT)", sidecarActive[2].displayTitle)
        assertEquals("External · .srt", sidecarActive[2].metadata)
        assertEquals("Embedded subtitle", sidecarActive[1].metadata)
        assertEquals("Hide subtitles", sidecarActive[0].metadata)
    }

    @Test
    fun formatAudioMetadata_andSubtitleHelpers_returnCleanStrings() {
        val stereoDefault = RawTrackInfo(0, 0, "en", null, channelCount = 2, isDefault = true)
        assertEquals("English · 2 channels · Default", TrackSelectionPolicy.formatAudioMetadata(stereoDefault))
        val monoOnly = RawTrackInfo(1, 0, "und", "Voice", channelCount = 1, isDefault = false)
        assertEquals("1 channel", TrackSelectionPolicy.formatAudioMetadata(monoOnly))
        assertEquals("OFF", TrackSelectionPolicy.formatSubtitleBadge(isOffOption = true, isSidecar = false))
        assertEquals("EXTERNAL", TrackSelectionPolicy.formatSubtitleBadge(isOffOption = false, isSidecar = true))
        assertEquals("EMBEDDED", TrackSelectionPolicy.formatSubtitleBadge(isOffOption = false, isSidecar = false))
        assertEquals("External · .vtt", TrackSelectionPolicy.formatSubtitleMetadata(false, true, "VTT"))
        assertEquals("Embedded · Default", TrackSelectionPolicy.formatSubtitleMetadata(false, false, isDefault = true))
    }
}
