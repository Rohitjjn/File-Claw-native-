package com.example.core.audio

import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackNotificationMetadataTest {

    @Test
    fun formatContentTitle_fallsBackGracefully() {
        assertEquals("Nocturne", PlaybackNotificationMetadataPolicy.formatContentTitle("Nocturne"))
        assertEquals("Nocturne", PlaybackNotificationMetadataPolicy.formatContentTitle("  Nocturne  "))
        assertEquals("Midnight Rain", PlaybackNotificationMetadataPolicy.formatContentTitle("Midnight_Rain.mp3"))
        assertEquals("Track 04", PlaybackNotificationMetadataPolicy.formatContentTitle("Track__04.FLAC"))
        assertEquals("Demo Song", PlaybackNotificationMetadataPolicy.formatContentTitle("Demo_Song.m4a"))
        assertEquals("Unknown Track", PlaybackNotificationMetadataPolicy.formatContentTitle(""))
        assertEquals("Unknown Track", PlaybackNotificationMetadataPolicy.formatContentTitle("   "))
        assertEquals("Unknown Track", PlaybackNotificationMetadataPolicy.formatContentTitle(null))
        assertEquals("Unknown Track", PlaybackNotificationMetadataPolicy.formatContentTitle(".mp3"))
    }

    @Test
    fun formatContentText_formatsArtistAndAlbumWithFallbacks() {
        assertEquals(
            "Chopin • Classics",
            PlaybackNotificationMetadataPolicy.formatContentText("Chopin", "Classics")
        )
        assertEquals(
            "Chopin",
            PlaybackNotificationMetadataPolicy.formatContentText("Chopin", "Chopin")
        )
        assertEquals(
            "Chopin",
            PlaybackNotificationMetadataPolicy.formatContentText("Chopin", "")
        )
        assertEquals(
            "Downloads",
            PlaybackNotificationMetadataPolicy.formatContentText(null, "Downloads")
        )
        assertEquals(
            "Podcasts",
            PlaybackNotificationMetadataPolicy.formatContentText(
                artist = "Nocturne",
                album = "nocturne",
                folderName = "Podcasts",
                title = "Nocturne.mp3"
            )
        )
        assertEquals(
            "File Claw Audio",
            PlaybackNotificationMetadataPolicy.formatContentText(" ", null)
        )
        assertEquals(
            "File Claw Audio",
            PlaybackNotificationMetadataPolicy.formatContentText(
                artist = "My Track",
                album = null,
                folderName = "My Track",
                title = "My_Track.mp3"
            )
        )
    }

    @Test
    fun computeTargetDimensions_capsMaxEdgeAt512AndPreservesAspect() {
        assertEquals(0 to 0, PlaybackNotificationMetadataPolicy.computeTargetDimensions(0, 100))
        assertEquals(300 to 200, PlaybackNotificationMetadataPolicy.computeTargetDimensions(300, 200))
        assertEquals(512 to 512, PlaybackNotificationMetadataPolicy.computeTargetDimensions(1024, 1024))
        assertEquals(512 to 256, PlaybackNotificationMetadataPolicy.computeTargetDimensions(2048, 1024))
        assertEquals(256 to 512, PlaybackNotificationMetadataPolicy.computeTargetDimensions(1024, 2048))
    }

    @Test
    fun channelConstants_matchSpec() {
        assertEquals("fileclaw_playback", PlaybackNotificationMetadataPolicy.CHANNEL_ID)
        assertEquals("Audio Playback", PlaybackNotificationMetadataPolicy.CHANNEL_NAME)
        assertEquals("File Claw", PlaybackNotificationMetadataPolicy.SUB_TEXT)
    }

    @Test
    fun artworkAttachPolicy_enforces400msTimeoutAndSourcePrecedence() {
        assertEquals(400L, ArtworkAttachPolicy.PRE_PREPARE_TIMEOUT_MS)
        assertEquals(
            ArtworkSource.BYTES,
            ArtworkAttachPolicy.resolveSource(byteArrayOf(1, 2, 3), "content://media/1")
        )
        assertEquals(
            ArtworkSource.CONTENT_URI,
            ArtworkAttachPolicy.resolveSource(null, "content://media/1")
        )
        assertEquals(
            ArtworkSource.CONTENT_URI,
            ArtworkAttachPolicy.resolveSource(byteArrayOf(), "content://media/1")
        )
        assertEquals(
            ArtworkSource.FALLBACK,
            ArtworkAttachPolicy.resolveSource(null, null)
        )
        assertEquals(
            ArtworkSource.FALLBACK,
            ArtworkAttachPolicy.resolveSource(byteArrayOf(), "   ")
        )
    }
}
