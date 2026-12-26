package com.example.core.video

import androidx.media3.common.PlaybackException
import com.example.core.format.FormatRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Round31VideoMimePolicyTest {

    @Test
    fun videoExtensions_mapToExpectedRealMimeTypes() {
        val expected = mapOf(
            "mp4" to "video/mp4",
            "f4v" to "video/mp4",
            "m4v" to "video/x-m4v",
            "mkv" to "video/x-matroska",
            "webm" to "video/webm",
            "3gp" to "video/3gpp",
            "3gpp" to "video/3gpp",
            "3g2" to "video/3gpp2",
            "ts" to "video/mp2ts",
            "mts" to "video/mp2ts",
            "m2ts" to "video/mp2ts",
            "mov" to "video/quicktime",
            "avi" to "video/x-msvideo",
            "divx" to "video/x-msvideo",
            "mpg" to "video/mp2p",
            "mpeg" to "video/mp2p",
            "mpe" to "video/mp2p",
            "vob" to "video/mp2p",
            "flv" to "video/x-flv",
            "wmv" to "video/x-ms-wmv",
            "asf" to "video/x-ms-asf",
            "ogv" to "video/ogg"
        )
        expected.forEach { (ext, mime) ->
            assertEquals("Mismatch for .$ext", mime, VideoMimePolicy.resolveVideoMime(ext))
            assertEquals("Path mismatch for .$ext", mime, VideoMimePolicy.resolveForPath("/Movies/clip.${ext.uppercase()}"))
        }
        assertNull(VideoMimePolicy.resolveVideoMime("unknownxyz"))
        assertNull(VideoMimePolicy.resolveForPath("/Movies/no_extension"))
    }

    @Test
    fun audioExtensions_mapToExpectedRealMimeTypesAndRegistryDropsFakeOther() {
        val expected = mapOf(
            "amr" to "audio/amr",
            "awb" to "audio/amr-wb",
            "wma" to "audio/x-ms-wma",
            "mka" to "audio/x-matroska",
            "aiff" to "audio/aiff",
            "aif" to "audio/aiff",
            "ape" to "audio/x-ape",
            "wv" to "audio/x-wavpack",
            "opus" to "audio/ogg"
        )
        expected.forEach { (ext, mime) ->
            assertEquals("Mismatch for .$ext", mime, VideoMimePolicy.resolveAudioMime(ext))
            val spec = FormatRegistry.byExtension(ext)
            assertEquals("FormatRegistry MIME for .$ext", mime, spec?.mime)
        }
        FormatRegistry.all.forEach { spec ->
            assertNotEquals("audio/x-other", spec.mime)
            assertNotEquals("video/x-other", spec.mime)
        }
    }

    @Test
    fun playbackErrorPolicy_onlyMutesAndRetriesOnceForVideoAudioDecodeErrors() {
        val decodeErrors = listOf(
            PlaybackException.ERROR_CODE_DECODING_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED
        )
        decodeErrors.forEach { code ->
            assertTrue(VideoPlaybackErrorPolicy.shouldMuteAndRetry(code, hasVideoTrack = true, audioAlreadyDisabled = false, alreadyRetriedForMedia = false))
            assertFalse(VideoPlaybackErrorPolicy.shouldMuteAndRetry(code, hasVideoTrack = false, audioAlreadyDisabled = false, alreadyRetriedForMedia = false))
            assertFalse(VideoPlaybackErrorPolicy.shouldMuteAndRetry(code, hasVideoTrack = true, audioAlreadyDisabled = true, alreadyRetriedForMedia = false))
            assertFalse(VideoPlaybackErrorPolicy.shouldMuteAndRetry(code, hasVideoTrack = true, audioAlreadyDisabled = false, alreadyRetriedForMedia = true))
        }
        assertFalse(
            VideoPlaybackErrorPolicy.shouldMuteAndRetry(
                PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
                hasVideoTrack = true,
                audioAlreadyDisabled = false,
                alreadyRetriedForMedia = false
            )
        )
    }

    @Test
    fun sharedVideoExtensions_excludesTypeScriptAndCoversAllVideoContainers() {
        val shared = VideoMimePolicy.VIDEO_EXTENSIONS
        assertFalse("TypeScript .ts must not be in discovery list", "ts" in shared)
        assertTrue("wmv" in shared)
        assertTrue("divx" in shared)
        assertTrue("avi" in shared)
        assertTrue("mov" in shared)
        assertTrue("flv" in shared)
        assertTrue("mkv" in shared)
        assertEquals(shared, VideoQueueRepository.VIDEO_EXTENSIONS)
        assertEquals(shared, com.example.core.filemanager.FileManagerRepository.VIDEO_EXTENSIONS)
        assertEquals("video/mp2ts", VideoMimePolicy.resolveVideoMime("ts"))
    }

    @Test
    fun shouldFallbackToVlc_triggersOnceForUnsupportedContainersAndCodecs() {
        val vlcCandidates = listOf(
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
            PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED,
            PlaybackException.ERROR_CODE_DECODING_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED
        )
        vlcCandidates.forEach { code ->
            assertTrue(VideoPlaybackErrorPolicy.shouldFallbackToVlc(code, alreadyUsingVlc = false))
            assertFalse(VideoPlaybackErrorPolicy.shouldFallbackToVlc(code, alreadyUsingVlc = true))
        }
        assertFalse(
            VideoPlaybackErrorPolicy.shouldFallbackToVlc(
                PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
                alreadyUsingVlc = false
            )
        )
    }
}
