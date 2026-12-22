package com.example.core.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationArtworkPolicyTest {

    @Test
    fun constants_matchEditorialSpec() {
        assertEquals(512, NotificationArtworkPolicy.ARTWORK_SIZE_PX)
        assertEquals(6, NotificationArtworkPolicy.CACHE_MAX_ENTRIES)
    }

    @Test
    fun selectGradientColors_isDeterministicPerMediaId() {
        val first = NotificationArtworkPolicy.selectGradientColors("track_42")
        val second = NotificationArtworkPolicy.selectGradientColors("track_42")
        assertEquals(first, second)
        // Both endpoints must be opaque ARGB colors.
        assertTrue((first.first ushr 24) == 0xFF)
        assertTrue((first.second ushr 24) == 0xFF)
        assertNotEquals(first.first, first.second)
    }

    @Test
    fun selectGradientColors_handlesBlankMediaIdSafely() {
        val blank = NotificationArtworkPolicy.selectGradientColors("")
        val defaultKey = NotificationArtworkPolicy.selectGradientColors("default")
        assertEquals(defaultKey, blank)
    }

    @Test
    fun extractMonogram_cleansTitleAndFallsBackToNote() {
        assertEquals("N", NotificationArtworkPolicy.extractMonogram("nocturne_op9.mp3"))
        assertEquals("2", NotificationArtworkPolicy.extractMonogram("24_caprices.flac"))
        assertEquals("A", NotificationArtworkPolicy.extractMonogram("  \"aurora\".m4a"))
        assertEquals("\u266A", NotificationArtworkPolicy.extractMonogram(""))
        assertEquals("\u266A", NotificationArtworkPolicy.extractMonogram("   "))
        assertEquals("\u266A", NotificationArtworkPolicy.extractMonogram(null))
        assertEquals("\u266A", NotificationArtworkPolicy.extractMonogram("..."))
    }
}
