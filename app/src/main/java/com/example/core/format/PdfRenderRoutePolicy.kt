package com.example.core.format

enum class PdfRenderRoute {
    PDF_JS,
    NATIVE_FALLBACK
}

data class PdfPagePixelSize(
    val widthPx: Int,
    val heightPx: Int
) {
    val areaPx: Long
        get() = widthPx.coerceAtLeast(0).toLong() * heightPx.coerceAtLeast(0).toLong()
}

/**
 * Pure-Kotlin routing decision for ultra-heavy / high-MP scanned PDFs.
 * Measures the median page pixel area of the first 2–3 pages; if > ~12 MP and the
 * document is not encrypted (Android PdfRenderer cannot open encrypted PDFs), routes
 * the whole document directly to [PdfRenderRoute.NATIVE_FALLBACK].
 */
object PdfRenderRoutePolicy {
    const val MEDIAN_AREA_THRESHOLD_PX: Long = 12_000_000L
    const val SAMPLE_PAGE_LIMIT: Int = 3
    const val SCANNED_PAGE_PIXEL_BUDGET: Double = 3.5e6
    const val FAST_PASS_PIXEL_BUDGET: Double = 1.25e6
    const val MAX_CONCURRENT_RENDERS: Int = 2

    fun medianPageAreaPx(firstPages: List<PdfPagePixelSize>): Long {
        if (firstPages.isEmpty()) return 0L
        val sortedAreas = firstPages
            .take(SAMPLE_PAGE_LIMIT)
            .map { it.areaPx }
            .sorted()
        val count = sortedAreas.size
        return if (count % 2 == 1) {
            sortedAreas[count / 2]
        } else {
            val mid = count / 2
            (sortedAreas[mid - 1] + sortedAreas[mid]) / 2L
        }
    }

    fun decideRoute(
        firstPages: List<PdfPagePixelSize>,
        isEncrypted: Boolean = false
    ): PdfRenderRoute {
        if (isEncrypted || firstPages.isEmpty()) return PdfRenderRoute.PDF_JS
        val median = medianPageAreaPx(firstPages)
        return if (median > MEDIAN_AREA_THRESHOLD_PX) {
            PdfRenderRoute.NATIVE_FALLBACK
        } else {
            PdfRenderRoute.PDF_JS
        }
    }
}
