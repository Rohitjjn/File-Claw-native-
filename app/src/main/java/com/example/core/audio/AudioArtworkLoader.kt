package com.example.core.audio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max

/**
 * Pure-Kotlin artwork sizing and cache policy rules shared between runtime decoding
 * and JVM unit tests.
 */
object AudioArtworkPolicy {
    const val MAX_ARTWORK_PX = 512
    const val MAX_CACHE_ENTRIES = 24

    fun buildCacheKey(path: String, lastModifiedMs: Long, sizeBytes: Long): String =
        "$path|$lastModifiedMs|$sizeBytes"

    /** Returns the largest power-of-two sample size keeping decoded edge close to [maxPx]. */
    fun computeInSampleSize(width: Int, height: Int, maxPx: Int = MAX_ARTWORK_PX): Int {
        if (width <= 0 || height <= 0 || maxPx <= 0) return 1
        var sample = 1
        val largest = max(width, height)
        while ((largest / sample) > maxPx) {
            sample *= 2
        }
        return sample.coerceAtLeast(1)
    }

    /** Returns scaled (width, height) preserving aspect ratio so max edge <= [maxPx]. */
    fun computeScaledDimensions(width: Int, height: Int, maxPx: Int = MAX_ARTWORK_PX): Pair<Int, Int> {
        if (width <= 0 || height <= 0 || maxPx <= 0) return 0 to 0
        val largest = max(width, height)
        if (largest <= maxPx) return width to height
        val scale = maxPx.toDouble() / largest.toDouble()
        val targetW = (width * scale).toInt().coerceAtLeast(1)
        val targetH = (height * scale).toInt().coerceAtLeast(1)
        return targetW to targetH
    }
}

/**
 * Generic bounded access-order LRU map (pure Kotlin, testable on JVM).
 */
class BoundedArtworkLru<V>(private val maxEntries: Int = AudioArtworkPolicy.MAX_CACHE_ENTRIES) {
    private val map = object : LinkedHashMap<String, V>(maxEntries + 1, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, V>?): Boolean =
            size > maxEntries
    }

    @Synchronized
    fun get(key: String): V? = map[key]

    @Synchronized
    fun put(key: String, value: V) {
        map[key] = value
    }

    @Synchronized
    fun remove(key: String): V? = map.remove(key)

    @Synchronized
    fun size(): Int = map.size

    @Synchronized
    fun clear() {
        map.clear()
    }
}

/**
 * Decodes embedded album art off the main thread, capped at 512 px, with a small
 * in-memory LRU cache keyed by `path|lastModified|size`.
 */
object AudioArtworkLoader {
    private val cache = BoundedArtworkLru<Bitmap>(AudioArtworkPolicy.MAX_CACHE_ENTRIES)
    private val missingKeys = BoundedArtworkLru<Boolean>(96)

    /**
     * Synchronous artwork decode reusing the bounded LRU and missing-key caches.
     * Call only from a background dispatcher (e.g. `Dispatchers.IO`).
     */
    fun loadArtworkBlocking(track: AudioTrack): Bitmap? {
        val key = track.artworkCacheKey
        cache.get(key)?.let { return if (!it.isRecycled) it else null }
        if (missingKeys.get(key) == true) return null

        val decoded = decodeEmbeddedArtwork(track.path)
        if (decoded != null) {
            cache.put(key, decoded)
        } else {
            missingKeys.put(key, true)
        }
        return decoded
    }

    suspend fun loadArtwork(track: AudioTrack): Bitmap? {
        val key = track.artworkCacheKey
        cache.get(key)?.let { return if (!it.isRecycled) it else null }
        if (missingKeys.get(key) == true) return null

        return withContext(Dispatchers.IO) {
            loadArtworkBlocking(track)
        }
    }

    fun clearMemoryCache() {
        cache.clear()
        missingKeys.clear()
    }

    private fun decodeEmbeddedArtwork(path: String): Bitmap? {
        val file = File(path)
        if (!file.exists() || !file.canRead()) return null
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(path)
            val bytes = retriever.embeddedPicture ?: return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            val sampleSize = AudioArtworkPolicy.computeInSampleSize(
                bounds.outWidth,
                bounds.outHeight,
                AudioArtworkPolicy.MAX_ARTWORK_PX
            )
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            val raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
            val (targetW, targetH) = AudioArtworkPolicy.computeScaledDimensions(
                raw.width,
                raw.height,
                AudioArtworkPolicy.MAX_ARTWORK_PX
            )
            if (targetW > 0 && targetH > 0 && (targetW < raw.width || targetH < raw.height)) {
                val scaled = Bitmap.createScaledBitmap(raw, targetW, targetH, true)
                if (scaled !== raw) raw.recycle()
                scaled
            } else {
                raw
            }
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }
}
