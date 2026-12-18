package com.example.core.format

import java.io.File
import kotlin.math.roundToInt

/**
 * Pure-Kotlin policy for visual presentation PDF flattening before handing an offline PDF
 * to Android's PrintManager. Keeps per-slide raster memory bounded (<= 8.5 MP, <= 4096 px)
 * and standardizes temp file paths and user progress copy.
 */
object PptxPrintPolicy {

    const val TARGET_SLIDE_PRINT_WIDTH_PT: Int = 720
    const val PRINT_DPI: Int = 200
    const val MAX_SLIDE_PIXELS: Long = PdfPrintFlattenPolicy.MAX_PRINT_PAGE_PIXELS
    const val MAX_SLIDE_DIM_PX: Int = PdfPrintFlattenPolicy.MAX_PRINT_DIM_PX
    const val PRINT_ERROR_TOAST: String = "Couldn't prepare this presentation for printing"

    fun computeSlidePdfPageSizePt(
        slideWidthEmu: Long,
        slideHeightEmu: Long
    ): Pair<Int, Int> {
        val safeW = slideWidthEmu.coerceAtLeast(1L).toDouble()
        val safeH = slideHeightEmu.coerceAtLeast(1L).toDouble()
        val aspect = (safeW / safeH).coerceIn(0.6, 2.4)
        val pageWidthPt = TARGET_SLIDE_PRINT_WIDTH_PT
        val pageHeightPt = (pageWidthPt / aspect).roundToInt().coerceIn(240, 1440)
        return pageWidthPt to pageHeightPt
    }

    fun computeSlideBitmapSizePx(
        pageWidthPt: Int,
        pageHeightPt: Int,
        dpi: Int = PRINT_DPI
    ): PdfPagePixelSize = PdfPrintFlattenPolicy.computePrintBitmapSize(
        pageWidthPt = pageWidthPt.toDouble(),
        pageHeightPt = pageHeightPt.toDouble(),
        dpi = dpi,
        maxPagePixels = MAX_SLIDE_PIXELS,
        maxDimensionPx = MAX_SLIDE_DIM_PX
    )

    fun buildTempPrintFile(cacheDir: File, originalFileName: String): File =
        PdfPrintFlattenPolicy.buildTempPrintFile(cacheDir, originalFileName)

    fun cleanupTempPrintFile(file: File?): Boolean =
        PdfPrintFlattenPolicy.cleanupTempPrintFile(file)

    fun formatProgressText(currentSlide: Int, totalSlides: Int): String =
        if (totalSlides > 0 && currentSlide > 0) {
            "Preparing print — slide $currentSlide of $totalSlides"
        } else {
            "Preparing print\u2026"
        }
}
