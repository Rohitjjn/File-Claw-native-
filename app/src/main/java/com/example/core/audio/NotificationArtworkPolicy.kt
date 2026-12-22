package com.example.core.audio

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.util.LruCache
import kotlin.math.abs

/**
 * Deterministic Editorial-style fallback cover art generator for media notifications.
 *
 * Pure palette/monogram helpers run on the JVM without Android framework classes;
 * [getOrCreateFallbackBitmap] renders a cached 512px `ARGB_8888` gradient card
 * keyed by `mediaId` (max 6 entries).
 */
object NotificationArtworkPolicy {
    const val ARTWORK_SIZE_PX = 512
    const val CACHE_MAX_ENTRIES = 6

    // Warm Editorial + deep neutral gradient pairs (orange-free outside terracotta editorial pair).
    private val GRADIENT_PALETTES: List<Pair<Int, Int>> = listOf(
        0xFF3E3530.toInt() to 0xFFD97757.toInt(), // Espresso to terracotta
        0xFF1F3A52.toInt() to 0xFF3B6E8C.toInt(), // Deep slate blue
        0xFF234038.toInt() to 0xFF3E7866.toInt(), // Forest sage
        0xFF3C2B42.toInt() to 0xFF72527C.toInt(), // Plum dusk
        0xFF2B313B.toInt() to 0xFF566275.toInt(), // Gunmetal mist
        0xFF4A2E2E.toInt() to 0xFF8C5353.toInt(), // Oxblood rose
        0xFF2B3C32.toInt() to 0xFF587A62.toInt(), // Moss slate
        0xFF2D2E42.toInt() to 0xFF555980.toInt()  // Indigo charcoal
    )

    private val bitmapCache: LruCache<String, Bitmap> =
        object : LruCache<String, Bitmap>(CACHE_MAX_ENTRIES) {
            override fun sizeOf(key: String, value: Bitmap): Int = 1
        }

    /** Deterministic two-color gradient pair derived from [mediaId]. */
    fun selectGradientColors(mediaId: String): Pair<Int, Int> {
        val key = mediaId.ifBlank { "default" }
        val index = abs(key.hashCode()) % GRADIENT_PALETTES.size
        return GRADIENT_PALETTES[index]
    }

    /** First alphanumeric character from [title] uppercased, or `"♪"` when unavailable. */
    fun extractMonogram(title: String?): String {
        val cleaned = PlaybackNotificationMetadataPolicy.formatContentTitle(title)
        if (cleaned == "Unknown Track") return "\u266A"
        val ch = cleaned.firstOrNull { it.isLetterOrDigit() } ?: return "\u266A"
        return ch.uppercaseChar().toString()
    }

    /** Returns a cached 512px Editorial gradient + monogram bitmap keyed by [mediaId]. */
    fun getOrCreateFallbackBitmap(mediaId: String, title: String?): Bitmap {
        val cacheKey = mediaId.ifBlank { title.orEmpty().ifBlank { "default" } }
        bitmapCache.get(cacheKey)?.takeIf { !it.isRecycled }?.let { return it }

        val (startColor, endColor) = selectGradientColors(cacheKey)
        val monogram = extractMonogram(title)
        val bitmap = renderBitmap(startColor, endColor, monogram)
        bitmapCache.put(cacheKey, bitmap)
        return bitmap
    }

    fun clearCache() {
        bitmapCache.evictAll()
    }

    private fun renderBitmap(startColor: Int, endColor: Int, monogram: String): Bitmap {
        val size = ARTWORK_SIZE_PX
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f,
                0f,
                size.toFloat(),
                size.toFloat(),
                startColor,
                endColor,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), bgPaint)

        // Subtle inner editorial frame ring
        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3f
            color = 0x2EFFFFFF
        }
        val inset = size * 0.08f
        canvas.drawRect(inset, inset, size - inset, size - inset, ringPaint)

        // Large serif monogram centered cleanly with subtle shadow
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFF7F4EE.toInt()
            textSize = size * 0.44f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SERIF, Typeface.NORMAL)
            setShadowLayer(12f, 0f, 4f, 0x55000000)
        }
        val fm = textPaint.fontMetrics
        val baseline = (size / 2f) - ((fm.ascent + fm.descent) / 2f)
        canvas.drawText(monogram, size / 2f, baseline, textPaint)

        return bmp
    }
}
