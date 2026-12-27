package com.example.core.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets

class VideoDecoderAndSubtitleTest {

    @Test
    fun decoderPolicy_classifiesHardwareAndSoftwareDecoders() {
        assertEquals("HW", VideoDecoderPolicy.classifyDecoderKind("c2.qti.hevc.decoder"))
        assertEquals("HW", VideoDecoderPolicy.classifyDecoderKind("OMX.Exynos.hevc.dec"))
        assertEquals("SW", VideoDecoderPolicy.classifyDecoderKind("c2.android.hevc.decoder"))
        assertEquals("SW", VideoDecoderPolicy.classifyDecoderKind("OMX.google.aac.decoder"))
        assertEquals("SW", VideoDecoderPolicy.classifyDecoderKind("libffmpeg"))
        assertEquals("SW", VideoDecoderPolicy.classifyDecoderKind("ffmpegAudioRenderer"))
    }

    @Test
    fun decoderPolicy_formatsPropertiesLabelAndDiagnostics() {
        assertEquals(
            "VLC (HEVC fallback)",
            VideoDecoderPolicy.formatPropertiesDecoderLabel(true, null, null, "HEVC fallback")
        )
        assertEquals(
            "HW (c2.qti.hevc.decoder) · Audio: SW (ffmpeg) · Auto",
            VideoDecoderPolicy.formatPropertiesDecoderLabel(
                usingVlc = false,
                videoDecoderName = "c2.qti.hevc.decoder",
                audioDecoderName = "ffmpeg",
                reason = "Auto"
            )
        )
        val diag = VideoDecoderPolicy.formatDiagnosticSummary(
            errorCodeName = "ERROR_CODE_DECODER_INIT_FAILED",
            videoCodec = "video/hevc",
            videoProfile = "Main10",
            width = 3840,
            height = 2160,
            audioCodec = "audio/mp4a-latm",
            videoDecoderName = "c2.qti.hevc.decoder",
            audioDecoderName = "c2.android.aac.decoder"
        )
        assertTrue(diag.contains("ERROR_CODE_DECODER_INIT_FAILED"))
        assertTrue(diag.contains("video/hevc (Main10)"))
        assertTrue(diag.contains("3840x2160"))
        assertTrue(diag.contains("audio/mp4a-latm"))
    }

    @Test
    fun decoderPolicy_neverPlaysSilentlyAndClampsDelay() {
        assertTrue(VideoDecoderPolicy.hasPlayableAudioTrack(hasAnyAudioTrack = false, hasSupportedAudioTrack = false))
        assertFalse(VideoDecoderPolicy.hasPlayableAudioTrack(hasAnyAudioTrack = true, hasSupportedAudioTrack = false))
        assertTrue(VideoDecoderPolicy.hasPlayableAudioTrack(hasAnyAudioTrack = true, hasSupportedAudioTrack = true))

        assertEquals(VideoDecoderMode.VLC, VideoDecoderPolicy.alternateMode(false, VideoDecoderMode.AUTO))
        assertEquals(VideoDecoderMode.AUTO, VideoDecoderPolicy.alternateMode(true, VideoDecoderMode.AUTO))

        assertEquals(-5_000L, VideoDecoderPolicy.clampAudioDelayMs(-9_000L))
        assertEquals(5_000L, VideoDecoderPolicy.clampAudioDelayMs(9_000L))
        assertEquals("+1.2s", VideoDecoderPolicy.formatSyncDelayLabel(1_200L))
        assertEquals("-0.3s", VideoDecoderPolicy.formatSyncDelayLabel(-300L))
        assertEquals("0.0s", VideoDecoderPolicy.formatSyncDelayLabel(0L))
    }

    @Test
    fun downmixPolicy_matchesMedia3InputByOutputRowMajorLayout() {
        assertTrue(VideoAudioDownmixPolicy.shouldDownmixToStereo(2))
        assertTrue(VideoAudioDownmixPolicy.shouldDownmixToStereo(4))
        assertFalse(VideoAudioDownmixPolicy.shouldDownmixToStereo(6))
        assertFalse(VideoAudioDownmixPolicy.shouldDownmixToStereo(8))

        val m51 = VideoAudioDownmixPolicy.matrix51ToStereo()
        assertEquals(6 * 2, m51.size)
        // Media3 index = inputChannel * outputChannelCount (2) + outputChannel
        assertTrue(m51[0 * 2 + 0] > 0f) // FL -> L
        assertEquals(0f, m51[0 * 2 + 1], 0.0001f) // FL -> R
        assertEquals(0f, m51[1 * 2 + 0], 0.0001f) // FR -> L
        assertTrue(m51[1 * 2 + 1] > 0f) // FR -> R
        assertEquals(m51[2 * 2 + 0], m51[2 * 2 + 1], 0.0001f) // FC -> L == R
        assertEquals(0f, m51[3 * 2 + 0], 0.0001f) // LFE muted
        assertEquals(0f, m51[3 * 2 + 1], 0.0001f)

        val m71 = VideoAudioDownmixPolicy.matrix71ToStereo()
        assertEquals(8 * 2, m71.size)
        assertTrue(m71[6 * 2 + 0] > 0f) // SL -> L
        assertEquals(0f, m71[6 * 2 + 1], 0.0001f)
        assertEquals(0f, m71[7 * 2 + 0], 0.0001f)
        assertTrue(m71[7 * 2 + 1] > 0f) // SR -> R
    }

    @Test
    fun aspectPolicy_mapsVlcAndComposeRatios() {
        assertNull(VideoAspectMode.FIT.toVlcAspectRatio())
        assertEquals("16:9", VideoAspectMode.RATIO_16_9.toVlcAspectRatio())
        assertEquals("4:3", VideoAspectMode.RATIO_4_3.toVlcAspectRatio())
        assertEquals(16f / 9f, VideoAspectMode.RATIO_16_9.toRatioOrNull() ?: 0f, 0.001f)
        assertEquals(4f / 3f, VideoAspectMode.RATIO_4_3.toRatioOrNull() ?: 0f, 0.001f)
        assertEquals(VideoAspectMode.FIT, VideoAspectMode.fromNameOrFit("unknown"))
        assertEquals(VideoAspectMode.FILL, VideoAspectMode.FIT.next())
    }

    @Test
    fun subtitleSettingsPolicy_routesComplexFormatsAndClampsValues() {
        assertTrue(VideoSubtitleSettingsPolicy.shouldRouteSubtitleToVlc("application/pgs", null))
        assertTrue(VideoSubtitleSettingsPolicy.shouldRouteSubtitleToVlc("application/vobsub", null))
        assertTrue(VideoSubtitleSettingsPolicy.shouldRouteSubtitleToVlc("text/x-ssa", null))
        assertTrue(VideoSubtitleSettingsPolicy.shouldRouteSubtitleToVlc(null, "ass"))
        assertTrue(VideoSubtitleSettingsPolicy.shouldRouteSubtitleToVlc(null, ".sup"))
        assertTrue(VideoSubtitleSettingsPolicy.shouldRouteSubtitleToVlc(null, "idx"))
        assertFalse(VideoSubtitleSettingsPolicy.shouldRouteSubtitleToVlc("application/x-subrip", "srt"))
        assertFalse(VideoSubtitleSettingsPolicy.shouldRouteSubtitleToVlc("text/vtt", "vtt"))

        val clamped = VideoSubtitleSettingsPolicy.sanitize(
            VideoSubtitleSettings(fontSizeSp = 99f, bottomOffsetDp = -10f, delayMs = 25_000L)
        )
        assertEquals(VideoSubtitleSettingsPolicy.MAX_FONT_SIZE_SP, clamped.fontSizeSp, 0.01f)
        assertEquals(0f, clamped.bottomOffsetDp, 0.01f)
        assertEquals(VideoSubtitleSettingsPolicy.MAX_DELAY_MS, clamped.delayMs)

        assertEquals(8f, VideoSubtitleSettingsPolicy.computeBottomPaddingDp(true, true, 80f), 0.01f)
        assertTrue(
            VideoSubtitleSettingsPolicy.computeBottomPaddingDp(true, false, 16f) >
                VideoSubtitleSettingsPolicy.computeBottomPaddingDp(false, false, 16f)
        )
        assertTrue(
            VideoSubtitleSettingsPolicy.toVlcRelFontSize(32f) <
                VideoSubtitleSettingsPolicy.toVlcRelFontSize(12f)
        )
    }

    @Test
    fun sidecarPolicy_ranksExpandedFormatsAndHindiLabel() {
        val ranked = SubtitleSidecarPolicy.rankSidecars(
            videoFileName = "movie.mkv",
            candidatePaths = listOf(
                "/Movies/movie.sup",
                "/Movies/movie.hi.srt",
                "/Movies/movie.ttml",
                "/Movies/movie.idx",
                "/Movies/movie.sub",
                "/Movies/movie.tx3g"
            )
        )
        assertEquals(6, ranked.size)
        assertEquals("ttml", ranked[0].extension)
        assertEquals("tx3g", ranked[1].extension)
        assertEquals("sup", ranked[2].extension)
        assertEquals("idx", ranked[3].extension)
        assertEquals("sub", ranked[4].extension)
        assertEquals("Hindi (SRT)", ranked[5].displayLabel)
    }

    @Test
    fun subtitleEncodingHelper_decodesDevanagariUtf8BomAndWindows1252() {
        val hindi = "नमस्ते दुनिया"
        val utf8Bytes = hindi.toByteArray(StandardCharsets.UTF_8)
        assertEquals(hindi, SubtitleEncodingHelper.decodeBytes(utf8Bytes, SubtitleEncodingPreset.AUTO))

        val utf8Bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + utf8Bytes
        assertEquals(hindi, SubtitleEncodingHelper.decodeBytes(utf8Bom, SubtitleEncodingPreset.AUTO))

        val utf16LeBom = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + hindi.toByteArray(StandardCharsets.UTF_16LE)
        assertEquals(hindi, SubtitleEncodingHelper.decodeBytes(utf16LeBom, SubtitleEncodingPreset.AUTO))

        val utf16BeBom = byteArrayOf(0xFE.toByte(), 0xFF.toByte()) + hindi.toByteArray(StandardCharsets.UTF_16BE)
        assertEquals(hindi, SubtitleEncodingHelper.decodeBytes(utf16BeBom, SubtitleEncodingPreset.AUTO))

        val win1252 = "Café — naïve".toByteArray(Charset.forName("windows-1252"))
        assertEquals("Café — naïve", SubtitleEncodingHelper.decodeBytes(win1252, SubtitleEncodingPreset.WINDOWS_1252))
    }
}
