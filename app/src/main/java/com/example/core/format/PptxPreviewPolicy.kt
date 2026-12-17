package com.example.core.format

import kotlin.math.abs

/**
 * Memory- and format-aware routing & resource budget policy for presentation files
 * (`.pptx`, `.pptm`, `.ppsx`, `.potx`, `.potm`, `.odp`, `.otp`, `.ppt`).
 *
 * Pure Kotlin: keeps unit tests fast and enforces hard safety ceilings for low-RAM devices
 * and slide media bitmap caches.
 */
object PptxPreviewPolicy {

    const val STANDARD_WEB_STREAM_LIMIT_BYTES = 18L * 1024L * 1024L
    const val LOW_RAM_WEB_STREAM_LIMIT_BYTES = 6L * 1024L * 1024L
    const val HARD_SLIDE_LIMIT = 200
    const val LOW_RAM_SLIDE_LIMIT = 120
    const val LOW_RAM_MEMORY_CLASS_MB = 192
    const val MAX_PPT_STREAM_BYTES = 24 * 1024 * 1024

    // Package E: Slide bitmap cache & decode caps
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
        /** Stream raw bytes over WebViewAssetLoader directly to pptx_editor.html (no Base64). */
        WEB_STREAM,
        /** Native Jetpack Compose slide cards extracted safely with bounded memory. */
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
     * Computes the smallest power-of-two [BitmapFactory.Options.inSampleSize] so decoded
     * dimensions stay <= [maxOversample] * target display size (default <= 1.5x display).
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
        extension: String,
        fileBytes: Long,
        memoryClassMb: Int = 256,
        isLowRamDevice: Boolean = false,
        webViewProcessFailed: Boolean = false
    ): Budget {
        val ext = extension.lowercase().trim().removePrefix(".")
        val lowRam = isLowRamDevice || memoryClassMb in 1..LOW_RAM_MEMORY_CLASS_MB
        val maxSlides = if (lowRam) LOW_RAM_SLIDE_LIMIT else HARD_SLIDE_LIMIT
        val maxExtractBytes = if (lowRam) 8 * 1024 * 1024 else 20 * 1024 * 1024
        val bitmapBudget = slideBitmapBudgetBytes(lowRam)

        if (ext in ODF_PRESENTATION_EXTENSIONS || ext in LEGACY_PRESENTATION_EXTENSIONS) {
            return Budget(
                engine = RenderEngine.NATIVE_DECK,
                isLowRamProfile = lowRam,
                maxSlides = maxSlides,
                maxExtractBytes = maxExtractBytes,
                bitmapCacheBudgetBytes = bitmapBudget,
                optimizationReason = if (ext == "ppt") {
                    "Legacy binary PowerPoint (.ppt) rendered natively for fast, low-memory viewing."
                } else {
                    "OpenDocument Presentation (.odp) rendered natively with speaker notes."
                }
            )
        }

        if (webViewProcessFailed) {
            return Budget(
                engine = RenderEngine.NATIVE_DECK,
                isLowRamProfile = lowRam,
                maxSlides = maxSlides,
                maxExtractBytes = maxExtractBytes,
                bitmapCacheBudgetBytes = bitmapBudget,
                optimizationReason = "Switched to lightweight native slide view to preserve memory."
            )
        }

        val webLimit = if (lowRam) LOW_RAM_WEB_STREAM_LIMIT_BYTES else STANDARD_WEB_STREAM_LIMIT_BYTES
        return if (fileBytes in 1L..webLimit) {
            Budget(
                engine = RenderEngine.WEB_STREAM,
                isLowRamProfile = lowRam,
                maxSlides = maxSlides,
                maxExtractBytes = maxExtractBytes,
                bitmapCacheBudgetBytes = bitmapBudget,
                optimizationReason = null
            )
        } else {
            val mb = (fileBytes / (1024.0 * 1024.0)).let { String.format("%.1f", it) }
            Budget(
                engine = RenderEngine.NATIVE_DECK,
                isLowRamProfile = lowRam,
                maxSlides = maxSlides,
                maxExtractBytes = maxExtractBytes,
                bitmapCacheBudgetBytes = bitmapBudget,
                optimizationReason = "Large presentation ($mb MB): opened in fast memory-safe slide mode."
            )
        }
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
 * far-offscreen slides first relative to [currentSlideNumber], breaking ties by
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
