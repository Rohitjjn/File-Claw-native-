package com.example.core.format

/**
 * Device-aware per-page canvas pixel budget for the bundled PDF.js reader (Loop 10).
 *
 * The reader previously used one fixed 9M-pixel budget on every device. On high-density
 * phones (devicePixelRatio ~3) the backing pixels genuinely needed for a crisp page at
 * 3x pinch zoom exceed that budget, so the canvas was undersampled and zoomed text
 * stayed visibly blurry exactly inside the practical 2x-3x range.
 *
 * This policy derives a conservative budget from app heap signals only:
 *  - [ActivityManager.isLowRamDevice] flags entry-level devices;
 *  - [ActivityManager.memoryClass] is the **per-app Java heap cap in megabytes**. It is
 *    a heap headroom signal and must NOT be read as the phone's physical RAM size.
 * Canvas rasters are allocated by the WebView renderer process, but heap headroom is the
 * best offline proxy for what a device can sustain without renderer kills or OOM.
 */
object PdfRenderBudgetPolicy {

    /** Hard floor so even the weakest devices keep a meaningful re-render budget. */
    const val MIN_BUDGET_PIXELS: Long = 4_000_000L

    /** Hard ceiling; anything above this risks renderer termination on any device. */
    const val MAX_BUDGET_PIXELS: Long = 24_000_000L

    /** Budget used when no heap signal is available at all. */
    const val DEFAULT_BUDGET_PIXELS: Long = 8_000_000L

    /**
     * Maps device heap signals to a per-page canvas pixel budget (width x height of the
     * backing store, before the 4 bytes-per-pixel RGBA multiplication).
     * Tuned so 3 resident canvases stay <= 120 MB even on heavy 32+ page PDFs.
     */
    fun budgetPixels(isLowRamDevice: Boolean, memoryClassMb: Int?): Long = when {
        isLowRamDevice -> 4_000_000L
        memoryClassMb == null -> DEFAULT_BUDGET_PIXELS
        memoryClassMb >= 256 -> 10_000_000L
        memoryClassMb >= 128 -> 8_000_000L
        else -> 6_000_000L
    }

    /**
     * Loop 12: how many pages may keep a rendered canvas at the same time. The reader
     * keeps at most this many pages rendered and releases the least-recently-rendered
     * non-visible page first.
     */
    const val RESIDENT_PAGE_WINDOW = 3

    /** RGBA bytes per backing pixel. */
    const val BYTES_PER_PIXEL = 4

    /**
     * Total RGBA budget across all simultaneously resident page canvases. The reader
     * divides this by [RESIDENT_PAGE_WINDOW] x [BYTES_PER_PIXEL] to recover the
     * per-page pixel budget, so the device tiers still hold per page while
     * the aggregate stays bounded on every device.
     */
    fun totalCanvasBytes(isLowRamDevice: Boolean, memoryClassMb: Int?): Long =
        budgetPixels(isLowRamDevice, memoryClassMb) * RESIDENT_PAGE_WINDOW * BYTES_PER_PIXEL

    /** Clamps any externally supplied budget into the safe range. */
    fun coerceBudget(pixels: Long): Long = pixels.coerceIn(MIN_BUDGET_PIXELS, MAX_BUDGET_PIXELS)
}

/**
 * Memory-safe bitmap sizing guard for [com.example.ui.preview.pdf.NativePdfFallbackView].
 * Ensures every allocated ARGB_8888 fallback page bitmap stays strictly within 32 MP and 32 MB.
 */
object PdfFallbackBitmapPolicy {
    const val MAX_PIXELS: Long = 32_000_000L
    const val MAX_BYTES: Long = 32_000_000L
    const val ARGB_8888_BYTES_PER_PIXEL: Long = 4L

    fun computeSafeDimensions(
        orientedWidth: Int,
        orientedHeight: Int,
        maxRenderWidthPx: Int
    ): Pair<Int, Int> {
        val safeOrientedW = orientedWidth.coerceAtLeast(1)
        val safeOrientedH = orientedHeight.coerceAtLeast(1)
        val safeMaxRenderW = maxRenderWidthPx.coerceAtLeast(64)
        val scale = kotlin.math.min(2.0f, safeMaxRenderW.toFloat() / safeOrientedW.toFloat())
        var bmpW = (safeOrientedW * scale).toDouble().let { kotlin.math.round(it).toInt() }.coerceIn(64, 1600)
        var bmpH = (safeOrientedH * scale).toDouble().let { kotlin.math.round(it).toInt() }.coerceIn(64, 2200)

        val maxAllowedPixels = kotlin.math.min(MAX_PIXELS, MAX_BYTES / ARGB_8888_BYTES_PER_PIXEL)
        val currentPixels = bmpW.toLong() * bmpH.toLong()
        if (currentPixels > maxAllowedPixels && currentPixels > 0L) {
            val downscale = kotlin.math.sqrt(maxAllowedPixels.toDouble() / currentPixels.toDouble())
            bmpW = (bmpW * downscale).toInt().coerceAtLeast(64)
            bmpH = (bmpH * downscale).toInt().coerceAtLeast(64)
        }
        return bmpW to bmpH
    }
}

