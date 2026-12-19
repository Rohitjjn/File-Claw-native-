package com.example.core.format

import kotlin.math.abs

/**
 * Pure-Kotlin slide layout and color-contrast model shared by both the Compose deck renderer
 * (`PptxSlideCanvas`) and the offline Android Canvas PDF flattener (`SlideGraphicsPainter`).
 */
object SlidePaintModel {

    private const val COLOR_LIGHT_SURFACE = 0xFFFFFFFFL
    private const val COLOR_DARK_SURFACE = 0xFF181C24L
    private const val COLOR_LIGHT_INK = 0xFF0F172AL
    private const val COLOR_LIGHT_MODE_INK = 0xFFF8FAFCL
    private const val COLOR_MUTED_LIGHT_BG = 0xFF475569L
    private const val COLOR_MUTED_DARK_BG = 0xFFCBD5E1L
    private const val COLOR_ACCENT_LIGHT_BG = 0xFF2563EBL
    private const val COLOR_ACCENT_DARK_BG = 0xFF60A5FAL

    data class PaintImage(
        val mediaEntryPath: String,
        val bounds: PresentationSlideExtractor.NormalizedRect,
        val crop: PresentationSlideExtractor.ImageCropRect,
        val description: String
    )

    data class PaintTextBox(
        val bounds: PresentationSlideExtractor.NormalizedRect,
        val paragraphs: List<String>,
        val fillArgb: Long?,
        val inkArgb: Long,
        val baseFontPt: Float,
        val isTitle: Boolean,
        val isBold: Boolean,
        val isItalic: Boolean,
        val textAlign: PresentationSlideExtractor.SlideTextAlign
    )

    data class PaintTable(
        val bounds: PresentationSlideExtractor.NormalizedRect,
        val rows: List<List<String>>,
        val columnWidthFractions: List<Float> = emptyList(),
        val cellSpans: List<List<PresentationSlideExtractor.TableCellSpan>> = emptyList(),
        val headerFillArgb: Long,
        val rowFillArgb: Long,
        val altRowFillArgb: Long,
        val borderArgb: Long,
        val headerInkArgb: Long,
        val bodyInkArgb: Long
    ) {
        fun normalizedColumnWidths(colCount: Int): FloatArray {
            val safeCols = colCount.coerceAtLeast(1)
            val result = FloatArray(safeCols)
            if (columnWidthFractions.size == safeCols) {
                var sum = 0f
                for (i in 0 until safeCols) {
                    val w = columnWidthFractions[i].takeIf { it.isFinite() && it > 0f } ?: 0f
                    result[i] = w
                    sum += w
                }
                if (sum > 0.0001f) {
                    for (i in 0 until safeCols) {
                        result[i] = result[i] / sum
                    }
                    return result
                }
            }
            val eq = 1f / safeCols.toFloat()
            for (i in 0 until safeCols) result[i] = eq
            return result
        }
    }

    data class PaintChart(
        val bounds: PresentationSlideExtractor.NormalizedRect,
        val title: String,
        val chartTypeHint: String,
        val fillArgb: Long,
        val borderArgb: Long,
        val accentArgb: Long,
        val inkArgb: Long
    )

    data class FolioSpec(
        val title: String,
        val bullets: List<String>,
        val titleInkArgb: Long,
        val bulletInkArgb: Long,
        val accentArgb: Long
    )

    data class SlidePaintSpec(
        val slideNumber: Int,
        val aspectRatio: Float,
        val backgroundArgb: Long,
        val isDarkBackground: Boolean,
        val backgroundImageEntry: String?,
        val accentArgb: Long,
        val autoInkArgb: Long,
        val autoMutedInkArgb: Long,
        val hasVisualLayout: Boolean,
        val images: List<PaintImage>,
        val tables: List<PaintTable>,
        val charts: List<PaintChart>,
        val textBoxes: List<PaintTextBox>,
        val folio: FolioSpec?
    )

    fun parseHexArgb(raw: String?): Long? {
        val clean = raw?.trim()?.removePrefix("#").orEmpty()
        if (clean.length != 6) return null
        val rgb = clean.toLongOrNull(16) ?: return null
        return 0xFF000000L or rgb
    }

    fun relativeLuminance(argb: Long): Float {
        val r = ((argb ushr 16) and 0xFFL).toFloat() / 255f
        val g = ((argb ushr 8) and 0xFFL).toFloat() / 255f
        val b = (argb and 0xFFL).toFloat() / 255f
        return 0.2126f * r + 0.7152f * g + 0.0722f * b
    }

    fun build(
        slide: PresentationSlideExtractor.ExtractedSlide,
        isDarkSurfaceFallback: Boolean
    ): SlidePaintSpec {
        val w = slide.slideWidthEmu.coerceAtLeast(1L).toFloat()
        val h = slide.slideHeightEmu.coerceAtLeast(1L).toFloat()
        val aspectRatio = (w / h).coerceIn(0.6f, 2.4f)

        val explicitBg = parseHexArgb(slide.backgroundHex)
        val bgArgb = explicitBg ?: if (isDarkSurfaceFallback) COLOR_DARK_SURFACE else COLOR_LIGHT_SURFACE
        val isDarkBg = relativeLuminance(bgArgb) < 0.42f
        val autoInk = if (isDarkBg) COLOR_LIGHT_MODE_INK else COLOR_LIGHT_INK
        val autoMuted = if (isDarkBg) COLOR_MUTED_DARK_BG else COLOR_MUTED_LIGHT_BG
        val accent = if (isDarkBg) COLOR_ACCENT_DARK_BG else COLOR_ACCENT_LIGHT_BG

        val hasVisualLayout = slide.imageElements.isNotEmpty() ||
            slide.textBoxes.isNotEmpty() ||
            slide.tables.isNotEmpty() ||
            slide.charts.isNotEmpty()

        val images = slide.imageElements.map { img ->
            PaintImage(
                mediaEntryPath = img.mediaEntryPath,
                bounds = img.bounds,
                crop = img.crop,
                description = img.description
            )
        }

        val tables = slide.tables.map { tbl ->
            PaintTable(
                bounds = tbl.bounds,
                rows = tbl.rows,
                columnWidthFractions = tbl.columnWidthFractions,
                cellSpans = tbl.cellSpans,
                headerFillArgb = if (isDarkBg) 0xFF1E293BL else 0xFFEFF6FFL,
                rowFillArgb = if (isDarkBg) 0xFF111827L else 0xFFFFFFFFL,
                altRowFillArgb = if (isDarkBg) 0xFF172030L else 0xFFF8FAFCL,
                borderArgb = if (isDarkBg) 0xFF334155L else 0xFFCBD5E1L,
                headerInkArgb = if (isDarkBg) 0xFF93C5FDL else 0xFF1E3A8AL,
                bodyInkArgb = autoInk
            )
        }

        val charts = slide.charts.map { ch ->
            PaintChart(
                bounds = ch.bounds,
                title = ch.title,
                chartTypeHint = ch.chartTypeHint,
                fillArgb = if (isDarkBg) 0xFF1E293BL else 0xFFF8FAFCL,
                borderArgb = if (isDarkBg) 0xFF334155L else 0xFFCBD5E1L,
                accentArgb = accent,
                inkArgb = autoInk
            )
        }

        val textBoxes = slide.textBoxes.map { box ->
            val boxFill = parseHexArgb(box.fillHex)
            val against = boxFill ?: bgArgb
            val againstDark = relativeLuminance(against) < 0.42f
            val ink = parseHexArgb(box.textColorHex)?.let { explicit ->
                if (abs(relativeLuminance(explicit) - relativeLuminance(against)) < 0.22f) {
                    if (againstDark) COLOR_LIGHT_MODE_INK else COLOR_LIGHT_INK
                } else {
                    explicit
                }
            } ?: if (againstDark) COLOR_LIGHT_MODE_INK else COLOR_LIGHT_INK

            val basePt = box.fontSizeSpHint ?: if (box.isTitle) 24f else 15f
            PaintTextBox(
                bounds = box.bounds,
                paragraphs = box.paragraphs,
                fillArgb = boxFill,
                inkArgb = ink,
                baseFontPt = basePt,
                isTitle = box.isTitle,
                isBold = box.isBoldHint,
                isItalic = box.isItalicHint,
                textAlign = box.textAlign
            )
        }

        val folio = if (!hasVisualLayout) {
            FolioSpec(
                title = slide.title,
                bullets = slide.bodyParagraphs.take(10),
                titleInkArgb = autoInk,
                bulletInkArgb = autoMuted,
                accentArgb = accent
            )
        } else {
            null
        }

        return SlidePaintSpec(
            slideNumber = slide.slideNumber,
            aspectRatio = aspectRatio,
            backgroundArgb = bgArgb,
            isDarkBackground = isDarkBg,
            backgroundImageEntry = slide.backgroundImageEntry,
            accentArgb = accent,
            autoInkArgb = autoInk,
            autoMutedInkArgb = autoMuted,
            hasVisualLayout = hasVisualLayout,
            images = images,
            tables = tables,
            charts = charts,
            textBoxes = textBoxes,
            folio = folio
        )
    }
}
