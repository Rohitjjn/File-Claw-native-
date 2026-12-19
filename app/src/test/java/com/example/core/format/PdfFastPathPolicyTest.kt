package com.example.core.format

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfFastPathPolicyTest {

    @Test
    fun `fast pass caps scanned page around 1_4MP while crisp pass stays within 32MP and 32MB`() {
        val (fastW, fastH) = PdfFastPathPolicy.computeFastPassDimensions(
            orientedWidth = 2480,
            orientedHeight = 3508,
            maxRenderWidthPx = 1440
        )
        val fastArea = fastW.toLong() * fastH.toLong()
        assertTrue("Expected fast pass <= 1.6MP, got $fastArea", fastArea <= PdfFastPathPolicy.MAX_FAST_PASS_PIXELS)
        assertTrue("Expected fast pass >= 1.0MP on A4 scan, got $fastArea", fastArea >= 1_000_000L)

        val (crispW, crispH) = PdfFastPathPolicy.computeCrispPassDimensions(
            orientedWidth = 2480,
            orientedHeight = 3508,
            maxRenderWidthPx = 1440
        )
        val crispArea = crispW.toLong() * crispH.toLong()
        assertTrue(crispArea <= PdfFallbackBitmapPolicy.MAX_PIXELS)
        assertTrue(crispArea * 4L <= PdfFallbackBitmapPolicy.MAX_BYTES)
        assertTrue(PdfFastPathPolicy.shouldUpgradeToCrisp(fastW to fastH, crispW to crispH))

        val worstCaseConcurrent = PdfFastPathPolicy.estimateConcurrentMemoryBytes(
            scratchWidthPx = crispW,
            scratchHeightPx = crispH,
            inMemoryCacheLimitBytes = 24L * 1024L * 1024L
        )
        assertTrue(
            "Expected worst-case concurrent memory <= 40 MB, got $worstCaseConcurrent",
            worstCaseConcurrent <= 40L * 1024L * 1024L
        )
    }

    @Test
    fun `directional prefetch prioritizes fling direction within +-2 and cancels on reversal`() {
        val forward = PdfFastPathPolicy.computePrefetchPlan(
            visibleStartIndex = 5,
            visibleEndIndex = 6,
            pageCount = 20,
            direction = PdfFastPathPolicy.ScrollDirection.FORWARD
        )
        assertEquals(listOf(7, 8, 4, 3), forward)

        val backward = PdfFastPathPolicy.computePrefetchPlan(
            visibleStartIndex = 5,
            visibleEndIndex = 6,
            pageCount = 20,
            direction = PdfFastPathPolicy.ScrollDirection.BACKWARD
        )
        assertEquals(listOf(4, 3, 7, 8), backward)

        val idle = PdfFastPathPolicy.computePrefetchPlan(
            visibleStartIndex = 0,
            visibleEndIndex = 0,
            pageCount = 4,
            direction = PdfFastPathPolicy.ScrollDirection.IDLE
        )
        assertEquals(listOf(1, 2), idle)

        assertTrue(
            PdfFastPathPolicy.shouldCancelPrefetch(
                PdfFastPathPolicy.ScrollDirection.FORWARD,
                PdfFastPathPolicy.ScrollDirection.BACKWARD
            )
        )
        assertTrue(
            PdfFastPathPolicy.shouldCancelPrefetch(
                PdfFastPathPolicy.ScrollDirection.BACKWARD,
                PdfFastPathPolicy.ScrollDirection.FORWARD
            )
        )
        assertFalse(
            PdfFastPathPolicy.shouldCancelPrefetch(
                PdfFastPathPolicy.ScrollDirection.FORWARD,
                PdfFastPathPolicy.ScrollDirection.FORWARD
            )
        )
    }

    @Test
    fun `disk LRU evicts oldest entries first to stay under 64MB and keys include path size mtime page budget`() {
        val keyA = PdfFastPathPolicy.buildRawCacheKey("/sdcard/Download/CET.pdf", 12_345_678L, 1700000000000L, 0, "fast1400k")
        val keyB = PdfFastPathPolicy.buildRawCacheKey("/sdcard/Download/CET.pdf", 12_345_678L, 1700000000001L, 0, "fast1400k")
        assertEquals("/sdcard/Download/CET.pdf|12345678|1700000000000|0|fast1400k", keyA)
        assertTrue(
            PdfFastPathPolicy.buildDiskFileName("/sdcard/Download/CET.pdf", 12_345_678L, 1700000000000L, 0, "fast1400k") !=
                PdfFastPathPolicy.buildDiskFileName("/sdcard/Download/CET.pdf", 12_345_678L, 1700000000001L, 0, "fast1400k")
        )
        assertFalse(keyA == keyB)

        val entries = listOf(
            PdfFastPathPolicy.DiskCacheEntry("oldest", 25L * 1024L * 1024L, 100L),
            PdfFastPathPolicy.DiskCacheEntry("second", 25L * 1024L * 1024L, 200L),
            PdfFastPathPolicy.DiskCacheEntry("newest", 30L * 1024L * 1024L, 300L)
        )
        val victims = PdfFastPathPolicy.computeEvictionVictims(entries, PdfFastPathPolicy.DISK_CACHE_MAX_BYTES)
        assertEquals(listOf("oldest"), victims.map { it.key })
    }
}
