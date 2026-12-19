package com.example.core.audio

import com.example.data.RecentFileEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioPoliciesTest {

    @Test
    fun isAudioExtensionAndEntity_recognizesSupportedAudioOnly() {
        assertTrue(AudioFilePolicy.isAudioExtension("mp3"))
        assertTrue(AudioFilePolicy.isAudioExtension("track.FLAC"))
        assertTrue(AudioFilePolicy.isAudioExtension("memo.m4a"))
        assertTrue(AudioFilePolicy.isAudioExtension("clip.opus"))
        assertTrue(AudioFilePolicy.isAudioExtension("song.wav"))
        assertFalse(AudioFilePolicy.isAudioExtension("photo.jpg"))
        assertFalse(AudioFilePolicy.isAudioExtension("notes.md"))
        assertFalse(AudioFilePolicy.isAudioExtension("movie.mp4"))

        val entity = RecentFileEntity(
            name = "Morning.flac",
            path = "/Music/Morning.flac",
            extension = "flac",
            size = 1024L,
            lastOpened = 1_700_000_000_000L
        )
        assertTrue(AudioFilePolicy.isAudioEntity(entity))
    }

    @Test
    fun naturalSort_ordersNumericSegmentsIntuitively() {
        val unsorted = listOf("Track 10.mp3", "Track 2.mp3", "Track 1.mp3", "track 03.mp3")
        val sorted = unsorted.sortedWith(AudioFilePolicy.naturalFileNameComparator)
        assertEquals(listOf("Track 1.mp3", "Track 2.mp3", "track 03.mp3", "Track 10.mp3"), sorted)
    }

    @Test
    fun formatTimestamp_handlesUnderAndOverOneHour() {
        assertEquals("00:00", AudioFilePolicy.formatTimestamp(-5_000L))
        assertEquals("00:45", AudioFilePolicy.formatTimestamp(45_000L))
        assertEquals("03:24", AudioFilePolicy.formatTimestamp(204_000L))
        assertEquals("1:02:05", AudioFilePolicy.formatTimestamp(3_725_000L))
    }

    @Test
    fun metadataFallbackChain_mediaStoreThenRetrieverThenFileName() {
        assertEquals(
            "MS Title",
            AudioFilePolicy.resolveDisplayTitle("MS Title", "Ret Title", "01_file_name.mp3")
        )
        assertEquals(
            "Ret Title",
            AudioFilePolicy.resolveDisplayTitle("<unknown>", "Ret Title", "01_file_name.mp3")
        )
        assertEquals(
            "01 file name",
            AudioFilePolicy.resolveDisplayTitle("  ", "<unknown>", "01_file_name.flac")
        )

        assertEquals(
            "Clara Vance",
            AudioFilePolicy.resolveDisplayArtist("Clara Vance", "Fallback")
        )
        assertEquals(
            "Fallback",
            AudioFilePolicy.resolveDisplayArtist("unknown", "Fallback")
        )
        assertEquals(
            "Unknown Artist",
            AudioFilePolicy.resolveDisplayArtist("<unknown>", null)
        )
    }

    @Test
    fun editorialVariant_isDeterministicAndWithinFiveVariants() {
        assertEquals(5, AudioFilePolicy.EDITORIAL_VARIANTS.size)
        val first = AudioFilePolicy.variantForTrack("/Music/a.mp3")
        val second = AudioFilePolicy.variantForTrack("/Music/a.mp3")
        assertEquals(first, second)
        assertTrue(AudioFilePolicy.EDITORIAL_VARIANTS.contains(first))
        assertEquals("No. 01", AudioFilePolicy.editionLabel(0))
        assertEquals("No. 12", AudioFilePolicy.editionLabel(11))
    }

    @Test
    fun trackCountSubtitle_pluralizesProperly() {
        assertEquals("1 track • Podcasts", AudioFilePolicy.trackCountSubtitle(1, "Podcasts"))
        assertEquals("6 tracks • Music", AudioFilePolicy.trackCountSubtitle(6, "Music"))
    }

    @Test
    fun propertiesRows_followExactReferenceOrderAndFormatting() {
        val track = AudioTrack(
            id = "/Music/01.flac",
            path = "/Music/01.flac",
            fileName = "01.flac",
            title = "Morning Light",
            artist = "Clara Vance",
            durationMs = 204_000L,
            sizeBytes = 34L * 1024L * 1024L,
            formatLabel = "FLAC Lossless",
            bitrateBps = 1_411_000L,
            sampleRateHz = 96_000
        )
        val rows = AudioFilePolicy.buildPropertiesRows(track)
        assertEquals(
            listOf("Title", "Artist", "File name", "Location", "Format", "Bitrate", "Sample rate", "Duration", "File size"),
            rows.map { it.label }
        )
        assertEquals("1,411 kbps", rows[5].value)
        assertEquals("96.0 kHz", rows[6].value)
        assertEquals("03:24", rows[7].value)
        assertEquals("34.0 MB", rows[8].value)
    }

    @Test
    fun artworkPolicy_keySizingAndLruEviction() {
        assertEquals(
            "/Music/song.mp3|12345|999",
            AudioArtworkPolicy.buildCacheKey("/Music/song.mp3", 12345L, 999L)
        )
        assertEquals(1, AudioArtworkPolicy.computeInSampleSize(400, 400, 512))
        assertEquals(8, AudioArtworkPolicy.computeInSampleSize(2400, 2400, 512))

        val (w, h) = AudioArtworkPolicy.computeScaledDimensions(1024, 512, 512)
        assertEquals(512, w)
        assertEquals(256, h)

        val lru = BoundedArtworkLru<String>(maxEntries = 24)
        for (i in 1..25) {
            lru.put("k$i", "v$i")
        }
        assertEquals(24, lru.size())
        assertNull(lru.get("k1"))
        assertEquals("v25", lru.get("k25"))
    }

    @Test
    fun sleepTimerPolicy_presetsLabelsAndExpiry() {
        assertEquals(listOf(0, 5, 10, 15, 30, 60), SleepTimerPolicy.PRESET_MINUTES)
        assertEquals("Off", SleepTimerPolicy.statusLabel(null))
        assertEquals("Off", SleepTimerPolicy.statusLabel(0L))
        assertEquals("1 min", SleepTimerPolicy.statusLabel(1L))
        assertEquals("15 min", SleepTimerPolicy.statusLabel(900L))
        assertEquals("Sleep timer turned off", SleepTimerPolicy.toastForSelection(0))
        assertEquals("Sleep timer: 30 min", SleepTimerPolicy.toastForSelection(30))

        val (rem, expired1) = SleepTimerPolicy.nextRemainingSeconds(2L)
        assertEquals(1L, rem)
        assertFalse(expired1)

        val (remAfter, expired2) = SleepTimerPolicy.nextRemainingSeconds(1L)
        assertNull(remAfter)
        assertTrue(expired2)
    }
}
