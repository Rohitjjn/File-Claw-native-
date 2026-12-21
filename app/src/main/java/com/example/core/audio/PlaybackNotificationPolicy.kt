package com.example.core.audio

import android.graphics.Bitmap
import java.io.ByteArrayOutputStream
import kotlin.math.max

/**
 * Pure-Kotlin formatting and sizing rules for media notifications and lock-screen
 * metadata so JVM unit tests can verify fallback text and artwork caps directly.
 */
object PlaybackNotificationMetadataPolicy {
    const val MAX_NOTIFICATION_ART_PX = 512
    const val CHANNEL_ID = "fileclaw_playback"
    const val CHANNEL_NAME = "Audio Playback"
    const val SUB_TEXT = "File Claw"
    const val DEFAULT_ACCENT_COLOR_ARGB = 0xFFD97757.toInt()

    fun formatContentTitle(title: String?): String =
        title?.trim()?.takeIf { it.isNotEmpty() } ?: "Unknown Track"

    fun formatContentText(artist: String?, album: String?): String {
        val cleanArtist = artist?.trim()?.takeIf { it.isNotEmpty() }
        val cleanAlbum = album?.trim()?.takeIf { it.isNotEmpty() }
        return when {
            cleanArtist != null && cleanAlbum != null -> "$cleanArtist • $cleanAlbum"
            cleanArtist != null -> cleanArtist
            cleanAlbum != null -> cleanAlbum
            else -> "File Claw Audio"
        }
    }

    fun computeTargetDimensions(
        width: Int,
        height: Int,
        maxPx: Int = MAX_NOTIFICATION_ART_PX
    ): Pair<Int, Int> {
        if (width <= 0 || height <= 0 || maxPx <= 0) return 0 to 0
        val largest = max(width, height)
        if (largest <= maxPx) return width to height
        val scale = maxPx.toDouble() / largest.toDouble()
        val targetW = (width * scale).toInt().coerceAtLeast(1)
        val targetH = (height * scale).toInt().coerceAtLeast(1)
        return targetW to targetH
    }
}

/** Compresses artwork bitmaps (`<= 512 px` JPEG) for MediaMetadata and MediaStyle notifications. */
object PlaybackNotificationArtworkPolicy {
    private const val JPEG_QUALITY = 85

    fun buildArtworkData(bitmap: Bitmap): ByteArray? = runCatching {
        if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return null
        val (targetW, targetH) = PlaybackNotificationMetadataPolicy.computeTargetDimensions(
            width = bitmap.width,
            height = bitmap.height,
            maxPx = PlaybackNotificationMetadataPolicy.MAX_NOTIFICATION_ART_PX
        )
        if (targetW <= 0 || targetH <= 0) return null
        val needsScale = targetW < bitmap.width || targetH < bitmap.height
        val scaled = if (needsScale) {
            Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
        } else {
            bitmap
        }
        val out = ByteArrayOutputStream()
        try {
            scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
            out.toByteArray()
        } finally {
            if (scaled !== bitmap) {
                runCatching { scaled.recycle() }
            }
        }
    }.getOrNull()
}

/** Precedence for attaching cover art onto a `MediaItem` before `ExoPlayer.prepare()`. */
enum class ArtworkSource {
    BYTES,
    CONTENT_URI,
    FALLBACK
}

/** Pure-Kotlin timeout and artwork attachment rules used before preparing a track. */
object ArtworkAttachPolicy {
    const val PRE_PREPARE_TIMEOUT_MS = 400L

    fun resolveSource(artBytes: ByteArray?, contentUri: String?): ArtworkSource = when {
        artBytes != null && artBytes.isNotEmpty() -> ArtworkSource.BYTES
        !contentUri.isNullOrBlank() -> ArtworkSource.CONTENT_URI
        else -> ArtworkSource.FALLBACK
    }
}

