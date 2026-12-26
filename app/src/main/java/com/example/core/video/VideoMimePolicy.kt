package com.example.core.video

import java.util.Locale

/**
 * Pure Kotlin extension-to-MIME resolver for universal Media3 video and audio playback.
 * Unknown extensions return null so ExoPlayer falls back to container sniffing.
 */
object VideoMimePolicy {

    private val VIDEO_MIMES = mapOf(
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

    private val AUDIO_MIMES = mapOf(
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

    /**
     * Single shared extension list for video discovery, search, categorization, and icons.
     * Excludes `"ts"` so TypeScript source files are never misclassified as MPEG-TS video;
     * explicit `.ts` video opens still resolve via [resolveVideoMime].
     */
    val VIDEO_EXTENSIONS: Set<String> = VIDEO_MIMES.keys.filterNot { it == "ts" }.toSet()

    fun resolveVideoMime(extension: String): String? =
        VIDEO_MIMES[normalizeExtension(extension)]

    fun resolveAudioMime(extension: String): String? =
        AUDIO_MIMES[normalizeExtension(extension)]

    fun resolveForExtension(extension: String): String? {
        val ext = normalizeExtension(extension)
        return VIDEO_MIMES[ext] ?: AUDIO_MIMES[ext]
    }

    fun resolveForPath(path: String?): String? {
        if (path.isNullOrBlank()) return null
        val fileName = path.substringAfterLast('/').substringAfterLast('\\')
        val dot = fileName.lastIndexOf('.')
        if (dot < 0 || dot == fileName.length - 1) return null
        return resolveVideoMime(fileName.substring(dot + 1))
    }

    fun supportedVideoExtensions(): Set<String> = VIDEO_EXTENSIONS

    fun supportedAudioExtensions(): Set<String> = AUDIO_MIMES.keys

    private fun normalizeExtension(raw: String): String =
        raw.trim().removePrefix(".").lowercase(Locale.ROOT)
}
