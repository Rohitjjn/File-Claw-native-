package com.example.core.format

import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class PdfPrintPath {
    DIRECT,
    FLATTEN_REQUIRED
}

/**
 * Pure-Kotlin policy governing safe page-by-page flattening of encrypted PDFs
 * before handing an unencrypted rasterized PDF to Android's PrintManager.
 */
object PdfPrintFlattenPolicy {
    const val TARGET_PRINT_DPI: Int = 250
    const val PDF_POINTS_PER_INCH: Double = 72.0
    const val MAX_PRINT_PAGE_PIXELS: Long = 8_500_000L
    const val MAX_PRINT_DIM_PX: Int = 4096
    const val MIN_PRINT_DIM_PX: Int = 64
    const val PRINT_SUBDIR_NAME: String = "print"
    const val PRINT_ERROR_TOAST: String = "Couldn't prepare this PDF for printing"

    fun decidePrintPath(isEncrypted: Boolean): PdfPrintPath =
        if (isEncrypted) PdfPrintPath.FLATTEN_REQUIRED else PdfPrintPath.DIRECT

    fun computePrintScale(
        pageWidthPt: Double,
        pageHeightPt: Double,
        dpi: Int = TARGET_PRINT_DPI,
        maxPagePixels: Long = MAX_PRINT_PAGE_PIXELS,
        maxDimensionPx: Int = MAX_PRINT_DIM_PX
    ): Double {
        val safeW = max(1.0, pageWidthPt)
        val safeH = max(1.0, pageHeightPt)
        val safeDpi = dpi.coerceIn(72, 600)
        val safeMaxPixels = maxPagePixels.coerceAtLeast(100_000L).toDouble()
        val safeMaxDim = maxDimensionPx.coerceAtLeast(MIN_PRINT_DIM_PX).toDouble()

        val targetScale = safeDpi.toDouble() / PDF_POINTS_PER_INCH
        val areaScale = sqrt(safeMaxPixels / (safeW * safeH))
        val dimScale = safeMaxDim / max(safeW, safeH)
        return max(0.05, min(targetScale, min(areaScale, dimScale)))
    }

    fun computePrintBitmapSize(
        pageWidthPt: Double,
        pageHeightPt: Double,
        dpi: Int = TARGET_PRINT_DPI,
        maxPagePixels: Long = MAX_PRINT_PAGE_PIXELS,
        maxDimensionPx: Int = MAX_PRINT_DIM_PX
    ): PdfPagePixelSize {
        val safeW = max(1.0, pageWidthPt)
        val safeH = max(1.0, pageHeightPt)
        val scale = computePrintScale(safeW, safeH, dpi, maxPagePixels, maxDimensionPx)
        val w = (safeW * scale).roundToInt().coerceIn(MIN_PRINT_DIM_PX, maxDimensionPx)
        val h = (safeH * scale).roundToInt().coerceIn(MIN_PRINT_DIM_PX, maxDimensionPx)
        val pixels = w.toLong() * h.toLong()
        if (pixels <= maxPagePixels) {
            return PdfPagePixelSize(w, h)
        }
        val downscale = sqrt(maxPagePixels.toDouble() / pixels.toDouble())
        return PdfPagePixelSize(
            widthPx = (w * downscale).toInt().coerceAtLeast(MIN_PRINT_DIM_PX),
            heightPx = (h * downscale).toInt().coerceAtLeast(MIN_PRINT_DIM_PX)
        )
    }

    fun sanitizePrintBaseName(originalFileName: String): String {
        val withoutExt = originalFileName.substringBeforeLast('.', originalFileName)
        val cleaned = withoutExt
            .replace(Regex("""[^A-Za-z0-9._-]"""), "_")
            .trim('_', '.', '-')
        return cleaned.ifBlank { "document" }.take(64)
    }

    fun buildTempPrintFile(cacheDir: File, originalFileName: String): File {
        val printDir = File(cacheDir, PRINT_SUBDIR_NAME)
        val base = sanitizePrintBaseName(originalFileName)
        return File(printDir, "$base-print.pdf")
    }

    fun cleanupTempPrintFile(file: File?): Boolean {
        if (file == null) return false
        return runCatching {
            if (file.exists()) file.delete() else false
        }.getOrDefault(false)
    }

    fun cleanupPrintCacheDir(cacheDir: File) {
        runCatching {
            val dir = File(cacheDir, PRINT_SUBDIR_NAME)
            if (dir.isDirectory) {
                dir.listFiles()?.forEach { child ->
                    if (child.isFile && child.name.endsWith("-print.pdf")) {
                        runCatching { child.delete() }
                    }
                }
            }
        }
    }
}
