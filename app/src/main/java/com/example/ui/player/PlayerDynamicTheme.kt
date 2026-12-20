package com.example.ui.player

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.example.core.audio.BoundedArtworkLru
import kotlin.math.abs

/**
 * Runtime colors derived from the active track's embedded artwork (zero extra dependencies —
 * fast quantized RGB/HSV sampling with editorial terracotta fallbacks).
 */
@Immutable
data class PlayerDynamicColors(
    val dominant: Color,
    val vibrant: Color,
    val muted: Color,
    val isFromArtwork: Boolean = false
)

val DefaultLightPlayerDynamicColors = PlayerDynamicColors(
    dominant = Color(0xFFD97757),
    vibrant = Color(0xFFC66444),
    muted = Color(0xFFEDE7DC),
    isFromArtwork = false
)

val DefaultDarkPlayerDynamicColors = PlayerDynamicColors(
    dominant = Color(0xFFD97757),
    vibrant = Color(0xFFC66444),
    muted = Color(0xFF26241F),
    isFromArtwork = false
)

val LocalPlayerDynamicColors = staticCompositionLocalOf { DefaultLightPlayerDynamicColors }

/**
 * Pure-Kotlin pixel color bucketizer (usable by both Compose UI and [PlaybackNotificationProvider]).
 * Samples a downscaled copy of the bitmap (max 24x24) so extraction takes < 1ms off the main thread.
 */
object PlayerArtworkPaletteExtractor {
    private val cache = BoundedArtworkLru<IntArray>(maxEntries = 32)
    private const val SAMPLE_SIZE = 24
    private const val FALLBACK_DOMINANT = 0xFFD97757.toInt()
    private const val FALLBACK_VIBRANT = 0xFFC66444.toInt()
    private const val FALLBACK_MUTED = 0xFF8C6D53.toInt()

    /**
     * Returns `[dominantArgb, vibrantArgb, mutedArgb]` for [bitmap], cached by [cacheKey].
     * Never throws; falls back to warm editorial tones when artwork is null or unreadable.
     */
    fun extractArgbTriplet(cacheKey: String?, bitmap: Bitmap?): IntArray {
        if (!cacheKey.isNullOrBlank()) {
            cache.get(cacheKey)?.let { return it }
        }
        val fallback = intArrayOf(FALLBACK_DOMINANT, FALLBACK_VIBRANT, FALLBACK_MUTED)
        if (bitmap == null || bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) {
            return fallback
        }

        val extracted = runCatching {
            val scaled = Bitmap.createScaledBitmap(bitmap, SAMPLE_SIZE, SAMPLE_SIZE, true)
            try {
                val pixels = IntArray(SAMPLE_SIZE * SAMPLE_SIZE)
                scaled.getPixels(pixels, 0, SAMPLE_SIZE, 0, 0, SAMPLE_SIZE, SAMPLE_SIZE)
                selectPaletteColors(pixels)
            } finally {
                if (scaled !== bitmap) {
                    runCatching { scaled.recycle() }
                }
            }
        }.getOrDefault(fallback)

        if (!cacheKey.isNullOrBlank()) {
            cache.put(cacheKey, extracted)
        }
        return extracted
    }

    fun extractComposeColors(
        cacheKey: String?,
        bitmap: Bitmap?,
        fallback: PlayerDynamicColors
    ): PlayerDynamicColors {
        if (bitmap == null || bitmap.isRecycled) return fallback
        val triplet = extractArgbTriplet(cacheKey, bitmap)
        return PlayerDynamicColors(
            dominant = Color(triplet[0]),
            vibrant = Color(triplet[1]),
            muted = Color(triplet[2]),
            isFromArtwork = true
        )
    }

    fun clearCache() {
        cache.clear()
    }

    private fun selectPaletteColors(pixels: IntArray): IntArray {
        // Quantize RGB channels to 4 bits (16 buckets per channel) to group similar tones.
        val bucketCounts = HashMap<Int, Int>(64)
        val bucketSumR = HashMap<Int, Long>(64)
        val bucketSumG = HashMap<Int, Long>(64)
        val bucketSumB = HashMap<Int, Long>(64)

        val hsv = FloatArray(3)
        var bestVibrantColor = FALLBACK_VIBRANT
        var bestVibrantScore = -1f
        var bestMutedColor = FALLBACK_MUTED
        var bestMutedScore = -1f

        for (px in pixels) {
            val a = AndroidColor.alpha(px)
            if (a < 180) continue
            val r = AndroidColor.red(px)
            val g = AndroidColor.green(px)
            val b = AndroidColor.blue(px)

            // Skip extreme near-white / near-black pixels for richer visual tints.
            val lum = (0.299f * r + 0.587f * g + 0.114f * b) / 255f
            if (lum < 0.08f || lum > 0.94f) continue

            val key = ((r shr 4) shl 8) or ((g shr 4) shl 4) or (b shr 4)
            bucketCounts[key] = (bucketCounts[key] ?: 0) + 1
            bucketSumR[key] = (bucketSumR[key] ?: 0L) + r
            bucketSumG[key] = (bucketSumG[key] ?: 0L) + g
            bucketSumB[key] = (bucketSumB[key] ?: 0L) + b

            AndroidColor.RGBToHSV(r, g, b, hsv)
            val sat = hsv[1]
            val value = hsv[2]

            val vibrantScore = sat * (1f - abs(value - 0.65f))
            if (sat >= 0.35f && vibrantScore > bestVibrantScore) {
                bestVibrantScore = vibrantScore
                bestVibrantColor = AndroidColor.rgb(r, g, b)
            }

            val mutedScore = (1f - abs(sat - 0.28f)) * (1f - abs(lum - 0.50f))
            if (sat <= 0.45f && mutedScore > bestMutedScore) {
                bestMutedScore = mutedScore
                bestMutedColor = AndroidColor.rgb(r, g, b)
            }
        }

        val dominantEntry = bucketCounts.maxByOrNull { it.value }
        val dominant = if (dominantEntry != null && dominantEntry.value > 0) {
            val k = dominantEntry.key
            val c = dominantEntry.value.toLong()
            AndroidColor.rgb(
                (bucketSumR[k]!! / c).toInt().coerceIn(0, 255),
                (bucketSumG[k]!! / c).toInt().coerceIn(0, 255),
                (bucketSumB[k]!! / c).toInt().coerceIn(0, 255)
            )
        } else {
            FALLBACK_DOMINANT
        }

        val vibrant = if (bestVibrantScore >= 0f) bestVibrantColor else dominant
        val muted = if (bestMutedScore >= 0f) bestMutedColor else dominant
        return intArrayOf(dominant, vibrant, muted)
    }
}
