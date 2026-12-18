package com.example.core.format

import kotlin.math.abs

/**
 * Unified presentation routing & resource budget policy for `.pptx`, `.pptm`, `.ppsx`,
 * `.potx`, `.potm`, `.odp`, `.otp`, and `.ppt` files.
 *
 * Always routes to [RenderEngine.NATIVE_DECK] so all decks use the fast, offline Compose
 * deck renderer with bounded memory and deterministic zoom/search/print behavior.
 */
object PptxPreviewPolicy {

    const val HARD_SLIDE_LIMIT = 200
    const val LOW_RAM_SLIDE_LIMIT = 120
    const val LOW_RAM_MEMORY_CLASS_MB = 192
    const val MAX_PPT_STREAM_BYTES = 24 * 1024 * 1024

    // Slide bitmap cache & decode caps
    const val SLIDE_BITMAP_LRU_BUDGET_BYTES = 24L * 1024L * 1024L
    const val LOW_RAM_SLIDE_BITMAP_LRU_BUDGET_BYTES = 12L * 1024L * 1024L
    const val MAX_MEDIA_ENTRY_BYTES = 16 * 1024 * 1024
    const val MAX_BITMAP_OVERSAMPLE = 1.5f
    const val DEFAULT_SLIDE_WIDTH_EMU = 12_192_000L
    const val DEFAULT_SLIDE_HEIGHT_EMU = 6_858_000L

    val OOXML_PRESENTATION_EXTENSIONS = setOf("pptx", "pptm", "ppsx", "potx", "potm")
    val ODF_PRESENTATION_EXTENSIONS = setOf("odp", "otp")
    val LEGACY_PRESENTATION_EXTENSIONS = setOf("ppt")
    val ALL_PRESENTATION_EXTENSIONS =
        OOXML_PRESENTATION_EXTENSIONS + ODF_PRESENTATION_EXTENSIONS + LEGACY_PRESENTATION_EXTENSIONS

    enum class RenderEngine {
        /** Native Jetpack Compose slide deck extracted safely with bounded memory. */
        NATIVE_DECK
    }

    data class Budget(
        val engine: RenderEngine,
        val isLowRamProfile: Boolean,
        val maxSlides: Int,
        val maxExtractBytes: Int,
        val bitmapCacheBudgetBytes: Long = slideBitmapBudgetBytes(isLowRamProfile),
        val optimizationReason: String? = null
    )

    fun isPresentationExtension(extension: String): Boolean =
        extension.lowercase().trim().removePrefix(".") in ALL_PRESENTATION_EXTENSIONS

    fun isOoxmlPresentation(extension: String): Boolean =
        extension.lowercase().trim().removePrefix(".") in OOXML_PRESENTATION_EXTENSIONS

    fun slideBitmapBudgetBytes(isLowRamProfile: Boolean): Long =
        if (isLowRamProfile) LOW_RAM_SLIDE_BITMAP_LRU_BUDGET_BYTES else SLIDE_BITMAP_LRU_BUDGET_BYTES

    /**
     * Computes the smallest power-of-two `inSampleSize` so decoded dimensions stay
     * <= [maxOversample] * target display size (default <= 1.5x display).
     */
    fun computeBitmapInSampleSize(
        rawWidthPx: Int,
        rawHeightPx: Int,
        targetWidthPx: Int,
        targetHeightPx: Int,
        maxOversample: Float = MAX_BITMAP_OVERSAMPLE
    ): Int {
        if (rawWidthPx <= 0 || rawHeightPx <= 0 || targetWidthPx <= 0 || targetHeightPx <= 0) {
            return 1
        }
        val safeOversample = if (maxOversample.isFinite() && maxOversample >= 1f) maxOversample else MAX_BITMAP_OVERSAMPLE
        val maxAllowedWidth = (targetWidthPx * safeOversample).coerceAtLeast(1f)
        val maxAllowedHeight = (targetHeightPx * safeOversample).coerceAtLeast(1f)

        var sampleSize = 1
        while (sampleSize < 64 &&
            ((rawWidthPx.toFloat() / sampleSize) > maxAllowedWidth ||
                (rawHeightPx.toFloat() / sampleSize) > maxAllowedHeight)
        ) {
            val next = sampleSize * 2
            if (rawWidthPx / next < 1 && rawHeightPx / next < 1) break
            sampleSize = next
        }
        return sampleSize
    }

    fun selectBudget(
        @Suppress("UNUSED_PARAMETER") extension: String,
        @Suppress("UNUSED_PARAMETER") fileBytes: Long,
        memoryClassMb: Int = 256,
        isLowRamDevice: Boolean = false
    ): Budget {
        val lowRam = isLowRamDevice || memoryClassMb in 1..LOW_RAM_MEMORY_CLASS_MB
        val maxSlides = if (lowRam) LOW_RAM_SLIDE_LIMIT else HARD_SLIDE_LIMIT
        val maxExtractBytes = if (lowRam) 8 * 1024 * 1024 else 20 * 1024 * 1024
        val bitmapBudget = slideBitmapBudgetBytes(lowRam)

        return Budget(
            engine = RenderEngine.NATIVE_DECK,
            isLowRamProfile = lowRam,
            maxSlides = maxSlides,
            maxExtractBytes = maxExtractBytes,
            bitmapCacheBudgetBytes = bitmapBudget,
            optimizationReason = null
        )
    }
}

data class SlideBitmapCacheKey(
    val deckPath: String,
    val slideNumber: Int,
    val entryPath: String,
    val bucketWidthPx: Int
)

/**
 * Pure-Kotlin bounded LRU cache for decoded presentation media that always evicts
 * far-offscreen slides first relative to `currentSlideNumber`, breaking ties by
 * least-recent access order, keeping total cached bytes <= [maxBudgetBytes].
 */
class SlideBitmapLruCache<V>(
    private val maxBudgetBytes: Long = PptxPreviewPolicy.SLIDE_BITMAP_LRU_BUDGET_BYTES
) {
    private data class Entry<V>(
        val key: SlideBitmapCacheKey,
        val value: V,
        val byteCount: Long,
        var lastAccessSeq: Long
    )

    private val entries = LinkedHashMap<SlideBitmapCacheKey, Entry<V>>()
    private var accessSeq = 0L
    private var currentSlideNumber = 1
    var totalBytes: Long = 0L
        private set

    val size: Int
        @Synchronized get() = entries.size

    @Synchronized
    fun updateCurrentSlide(slideNumber: Int) {
        currentSlideNumber = slideNumber.coerceAtLeast(1)
    }

    @Synchronized
    fun get(key: SlideBitmapCacheKey): V? {
        val hit = entries[key] ?: return null
        hit.lastAccessSeq = ++accessSeq
        return hit.value
    }

    @Synchronized
    fun put(key: SlideBitmapCacheKey, value: V, byteCount: Long): List<Pair<SlideBitmapCacheKey, V>> {
        val safeBytes = byteCount.coerceAtLeast(0L)
        if (maxBudgetBytes <= 0L || safeBytes > maxBudgetBytes) {
            return emptyList()
        }
        val evicted = mutableListOf<Pair<SlideBitmapCacheKey, V>>()
        entries.remove(key)?.let { old ->
            totalBytes -= old.byteCount
            evicted.add(old.key to old.value)
        }
        entries[key] = Entry(key, value, safeBytes, ++accessSeq)
        totalBytes += safeBytes

        while (totalBytes > maxBudgetBytes && entries.size > 1) {
            val victim = entries.values
                .asSequence()
                .filter { it.key != key }
                .maxWithOrNull { a, b ->
                    val distCmp = abs(a.key.slideNumber - currentSlideNumber)
                        .compareTo(abs(b.key.slideNumber - currentSlideNumber))
                    if (distCmp != 0) distCmp
                    else b.lastAccessSeq.compareTo(a.lastAccessSeq)
                } ?: break
            entries.remove(victim.key)
            totalBytes -= victim.byteCount
            evicted.add(victim.key to victim.value)
        }
        return evicted
    }

    @Synchronized
    fun clear(): List<Pair<SlideBitmapCacheKey, V>> {
        val all = entries.values.map { it.key to it.value }
        entries.clear()
        totalBytes = 0L
        return all
    }

    @Synchronized
    fun keysSnapshot(): List<SlideBitmapCacheKey> = entries.keys.toList()
}
