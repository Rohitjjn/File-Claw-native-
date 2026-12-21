package com.example.core.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SubtitleSidecarPolicyTest {

    @Test
    fun rankSidecars_prefersExactMatchAndExtensionPriority() {
        val candidates = listOf(
            "/Movies/Dune.ass",
            "/Movies/Dune.en.srt",
            "/Movies/Dune.vtt",
            "/Movies/Dune.srt",
            "/Movies/Other.srt",
            "/Movies/Dune.txt"
        )
        val ranked = SubtitleSidecarPolicy.rankSidecars("dune.mp4", candidates)
        assertEquals(
            listOf("Dune.srt", "Dune.vtt", "Dune.ass", "Dune.en.srt"),
            ranked.map { it.fileName }
        )
        assertTrue(ranked.first().isExactMatch)
        assertEquals("English (SRT)", ranked.last().displayLabel)
    }

    @Test
    fun rankSidecars_parsesRegionalAndUnknownLanguageSuffixes() {
        val ranked = SubtitleSidecarPolicy.rankSidecars(
            "Clip.mkv",
            listOf("/v/Clip.hi-IN.vtt", "/v/Clip.commentary.ssa")
        )
        assertEquals(2, ranked.size)
        assertEquals("Hindi (VTT)", ranked[0].displayLabel)
        assertEquals("Commentary (SSA)", ranked[1].displayLabel)
    }

    @Test
    fun parseLanguageLabel_handlesEmptyAndKnownCodes() {
        assertEquals("Unknown", SubtitleSidecarPolicy.parseLanguageLabel("   "))
        assertEquals("Japanese", SubtitleSidecarPolicy.parseLanguageLabel("jpn"))
        assertEquals("Spanish", SubtitleSidecarPolicy.parseLanguageLabel("es_MX"))
    }
}
