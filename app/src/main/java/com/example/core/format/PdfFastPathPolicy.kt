package com.example.core.format

import java.security.MessageDigest
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Pure-Kotlin performance policy for scanned/heavy PDFs rendered through [NativePdfFallbackView].
 * Keeps all allocations strictly inside Round 14's `32 MP / 32 MB` ceiling while enabling:
 *  - Two-pass progressive rendering (`~1.4 MP` fast pass -> crisp settled upgrade pass)
 *  - Directional `+/- 2` page prefetch ordering and opposite-direction cancellation on fling reversal
 *  - ~64 MB disk LRU eviction planning keyed by `path|size|mtime|page|budget`
 */
object PdfFastPathPolicy {

    const val MIN_FAST_PASS_PIXELS: Long = 1_200_000L
    const val FAST_PASS_TARGET_PIXELS: Long = 1_400_000L
    const val MAX_FAST_PASS_PIXELS: Long = 1_600_000L
    const val PREFETCH_RADIUS: Int = 2
    const val DISK_CACHE_DIR_NAME: String = "pdf_page_cache"
    const val DISK_CACHE_MAX_BYTES: Long = 64L * 1024L * 1024L

    enum class ScrollDirection {
        FORWARD,
        BACKWARD,
        IDLE
    }

    enum class RenderPass(val budgetTag: String) {
        FAST("fast1400k"),
        CRISP("crisp")
    }

    data class DiskCacheEntry(
        val key: String,
        val sizeBytes: Long,
        val lastAccessMs: Long
    )

    fun computeFastPassDimensions(
        orientedWidth: Int,
        orientedHeight: Int,
        maxRenderWidthPx: Int
    ): Pair<Int, Int> {
        val (crispW, crispH) = PdfFallbackBitmapPolicy.computeSafeDimensions(
            orientedWidth = orientedWidth,
            orientedHeight = orientedHeight,
            maxRenderWidthPx = maxRenderWidthPx
        )
        val crispArea = crispW.toLong() * crispH.toLong()
        if (crispArea <= FAST_PASS_TARGET_PIXELS || crispArea <= 0L) {
            return crispW to crispH
        }
        val scale = sqrt(FAST_PASS_TARGET_PIXELS.toDouble() / crispArea.toDouble())
        val fastW = (crispW * scale).roundToInt().coerceIn(64, crispW)
        val fastH = (crispH * scale).roundToInt().coerceIn(64, crispH)
        return fastW to fastH
    }

    fun computeCrispPassDimensions(
        orientedWidth: Int,
        orientedHeight: Int,
        maxRenderWidthPx: Int
    ): Pair<Int, Int> = PdfFallbackBitmapPolicy.computeSafeDimensions(
        orientedWidth = orientedWidth,
        orientedHeight = orientedHeight,
        maxRenderWidthPx = maxRenderWidthPx
    )

    fun shouldUpgradeToCrisp(
        fastDims: Pair<Int, Int>,
        crispDims: Pair<Int, Int>
    ): Boolean {
        val fastArea = fastDims.first.toLong() * fastDims.second.toLong()
        val crispArea = crispDims.first.toLong() * crispDims.second.toLong()
        if (fastArea <= 0L) return crispArea > 0L
        return crispArea.toDouble() >= fastArea.toDouble() * 1.20
    }

    fun detectScrollDirection(previousIndex: Int, currentIndex: Int): ScrollDirection = when {
        currentIndex > previousIndex -> ScrollDirection.FORWARD
        currentIndex < previousIndex -> ScrollDirection.BACKWARD
        else -> ScrollDirection.IDLE
    }

    fun shouldCancelPrefetch(
        activeDirection: ScrollDirection,
        newDirection: ScrollDirection
    ): Boolean = (activeDirection == ScrollDirection.FORWARD && newDirection == ScrollDirection.BACKWARD) ||
        (activeDirection == ScrollDirection.BACKWARD && newDirection == ScrollDirection.FORWARD)

    /**
     * Produces an ordered list of non-visible page indices within `+/- PREFETCH_RADIUS` (`+/- 2`)
     * prioritized in the direction of scrolling/flinging.
     */
    fun computePrefetchPlan(
        visibleStartIndex: Int,
        visibleEndIndex: Int,
        pageCount: Int,
        direction: ScrollDirection
    ): List<Int> {
        if (pageCount <= 1) return emptyList()
        val start = visibleStartIndex.coerceIn(0, pageCount - 1)
        val end = visibleEndIndex.coerceIn(start, pageCount - 1)

        val ahead = ((end + 1)..minOf(pageCount - 1, end + PREFETCH_RADIUS)).toList()
        val behind = ((start - 1) downTo maxOf(0, start - PREFETCH_RADIUS)).toList()

        return when (direction) {
            ScrollDirection.FORWARD -> ahead + behind
            ScrollDirection.BACKWARD -> behind + ahead
            ScrollDirection.IDLE -> {
                val merged = ArrayList<Int>(ahead.size + behind.size)
                val maxLen = maxOf(ahead.size, behind.size)
                for (i in 0 until maxLen) {
                    ahead.getOrNull(i)?.let(merged::add)
                    behind.getOrNull(i)?.let(merged::add)
                }
                merged
            }
        }
    }

    fun buildRawCacheKey(
        path: String,
        sizeBytes: Long,
        lastModifiedMs: Long,
        pageIndex: Int,
        budgetTag: String
    ): String = "$path|$sizeBytes|$lastModifiedMs|$pageIndex|$budgetTag"

    fun buildDiskFileName(
        path: String,
        sizeBytes: Long,
        lastModifiedMs: Long,
        pageIndex: Int,
        budgetTag: String
    ): String {
        val raw = buildRawCacheKey(path, sizeBytes, lastModifiedMs, pageIndex, budgetTag)
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        val hex = digest.joinToString("") { "%02x".format(it) }
        return "${hex}.png"
    }

    /**
     * Computes LRU eviction victims so remaining disk usage stays `<= maxBytes`.
     */
    fun computeEvictionVictims(
        entries: List<DiskCacheEntry>,
        maxBytes: Long = DISK_CACHE_MAX_BYTES
    ): List<DiskCacheEntry> {
        if (entries.isEmpty()) return emptyList()
        val safeMax = maxBytes.coerceAtLeast(0L)
        var total = entries.sumOf { it.sizeBytes.coerceAtLeast(0L) }
        if (total <= safeMax) return emptyList()

        val sorted = entries.sortedWith(compareBy<DiskCacheEntry> { it.lastAccessMs }.thenBy { it.key })
        val victims = ArrayList<DiskCacheEntry>()
        for (entry in sorted) {
            if (total <= safeMax) break
            victims.add(entry)
            total -= entry.sizeBytes.coerceAtLeast(0L)
        }
        return victims
    }

    fun estimateBitmapBytes(widthPx: Int, heightPx: Int): Long =
        widthPx.coerceAtLeast(0).toLong() *
            heightPx.coerceAtLeast(0).toLong() *
            PdfFallbackBitmapPolicy.ARGB_8888_BYTES_PER_PIXEL

    fun estimateConcurrentMemoryBytes(
        scratchWidthPx: Int,
        scratchHeightPx: Int,
        inMemoryCacheLimitBytes: Long
    ): Long = estimateBitmapBytes(scratchWidthPx, scratchHeightPx) +
        inMemoryCacheLimitBytes.coerceAtLeast(0L)
}
