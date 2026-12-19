package com.example.ui.preview.pptx

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import com.example.core.format.PresentationSlideExtractor
import com.example.core.format.SlidePaintModel
import kotlin.math.roundToInt

/**
 * Renders a [PresentationSlideExtractor.ExtractedSlide] onto an offscreen [Canvas] using the
 * shared [SlidePaintModel] visual layout (backgrounds, embedded images, tables, charts,
 * aligned/styled text boxes, and folio fallback) for offline PDF print flattening.
 */
internal object SlideGraphicsPainter {

    fun paintSlide(
        canvas: Canvas,
        widthPx: Int,
        heightPx: Int,
        slide: PresentationSlideExtractor.ExtractedSlide,
        mediaLoader: PptxSlideMediaLoader?
    ) {
        val spec = SlidePaintModel.build(slide, isDarkSurfaceFallback = false)
        val w = widthPx.toFloat().coerceAtLeast(1f)
        val h = heightPx.toFloat().coerceAtLeast(1f)
        val fontScale = (w / 420f).coerceIn(0.6f, 6.0f)

        canvas.drawColor(spec.backgroundArgb.toInt())

        val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        val bgEntry = spec.backgroundImageEntry
        if (!bgEntry.isNullOrBlank() && mediaLoader != null) {
            val bgBmp = mediaLoader.decodeBitmapForPrint(
                entryPath = bgEntry,
                crop = PresentationSlideExtractor.ImageCropRect(),
                targetWidthPx = widthPx,
                targetHeightPx = heightPx
            )
            if (bgBmp != null) {
                try {
                    val srcRect = computeCenterCropSrcRect(bgBmp.width, bgBmp.height, w, h)
                    canvas.drawBitmap(bgBmp, srcRect, RectF(0f, 0f, w, h), bitmapPaint)
                } finally {
                    if (!bgBmp.isRecycled) bgBmp.recycle()
                }
            }
        }

        if (spec.hasVisualLayout) {
            drawImages(canvas, w, h, spec, mediaLoader, bitmapPaint)
            drawTables(canvas, w, h, fontScale, spec)
            drawCharts(canvas, w, h, fontScale, spec)
            drawTextBoxes(canvas, w, h, fontScale, spec)
        } else {
            spec.folio?.let { folio ->
                drawFolio(canvas, w, h, fontScale, folio)
            }
        }
    }

    private fun drawImages(
        canvas: Canvas,
        w: Float,
        h: Float,
        spec: SlidePaintModel.SlidePaintSpec,
        mediaLoader: PptxSlideMediaLoader?,
        bitmapPaint: Paint
    ) {
        spec.images.forEach { image ->
            val left = w * image.bounds.left
            val top = h * image.bounds.top
            val imgW = (w * image.bounds.width).coerceAtLeast(8f)
            val imgH = (h * image.bounds.height).coerceAtLeast(8f)
            val dst = RectF(left, top, (left + imgW).coerceAtMost(w), (top + imgH).coerceAtMost(h))
            val targetW = imgW.roundToInt().coerceAtLeast(64)
            val targetH = imgH.roundToInt().coerceAtLeast(64)

            val bmp = mediaLoader?.decodeBitmapForPrint(
                entryPath = image.mediaEntryPath,
                crop = image.crop,
                targetWidthPx = targetW,
                targetHeightPx = targetH
            )
            if (bmp != null) {
                try {
                    canvas.drawBitmap(bmp, null, dst, bitmapPaint)
                } finally {
                    if (!bmp.isRecycled) bmp.recycle()
                }
            } else {
                val placeholderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.FILL
                    color = Color.argb(140, 226, 232, 240)
                }
                canvas.drawRect(dst, placeholderPaint)
            }
        }
    }

    private fun drawTables(
        canvas: Canvas,
        w: Float,
        h: Float,
        fontScale: Float,
        spec: SlidePaintModel.SlidePaintSpec
    ) {
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = (0.75f * fontScale).coerceAtLeast(1f)
        }
        val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.SANS_SERIF
        }

        spec.tables.forEach { table ->
            val left = w * table.bounds.left
            val top = h * table.bounds.top
            val tblW = (w * table.bounds.width).coerceAtLeast(48f * fontScale)
            val tblH = (h * table.bounds.height).coerceAtLeast(24f * fontScale)
            val right = (left + tblW).coerceAtMost(w)
            val bottom = (top + tblH).coerceAtMost(h)
            val visibleRows = table.rows.take(12)
            if (visibleRows.isEmpty()) return@forEach
            val colCount = (visibleRows.maxOfOrNull { it.size } ?: 1).coerceAtLeast(1)
            val rowCount = visibleRows.size
            val totalW = (right - left).coerceAtLeast(1f)
            val rowH = (bottom - top) / rowCount
            val colFractions = table.normalizedColumnWidths(colCount)
            val colStarts = FloatArray(colCount + 1)
            for (i in 0 until colCount) {
                colStarts[i + 1] = (colStarts[i] + colFractions[i]).coerceIn(0f, 1f)
            }
            colStarts[colCount] = 1f
            val cellPx = (10.5f * fontScale).coerceIn(8f * fontScale, 13f * fontScale)
            val padH = (3f * fontScale).coerceAtLeast(2f)
            val padV = (1.5f * fontScale).coerceAtLeast(1f)
            strokePaint.color = table.borderArgb.toInt()

            for (rIdx in 0 until rowCount) {
                val isHeader = rIdx == 0
                val rowTop = top + rIdx * rowH
                val rowBottom = rowTop + rowH
                fillPaint.color = when {
                    isHeader -> table.headerFillArgb.toInt()
                    rIdx % 2 == 1 -> table.rowFillArgb.toInt()
                    else -> table.altRowFillArgb.toInt()
                }
                canvas.drawRect(left, rowTop, right, rowBottom, fillPaint)
            }

            visibleRows.forEachIndexed { rIdx, rowCells ->
                val isHeader = rIdx == 0
                val rowSpans = table.cellSpans.getOrNull(rIdx)
                for (cIdx in 0 until colCount) {
                    val span = rowSpans?.getOrNull(cIdx) ?: PresentationSlideExtractor.TableCellSpan()
                    if (span.isMergedContinuation) continue
                    val endCol = (cIdx + span.colSpan).coerceIn(cIdx + 1, colCount)
                    val endRow = (rIdx + span.rowSpan).coerceIn(rIdx + 1, rowCount)
                    val cellLeft = left + totalW * colStarts[cIdx]
                    val cellRight = left + totalW * colStarts[endCol]
                    val cellTop = top + rIdx * rowH
                    val cellBottom = top + endRow * rowH
                    val cellH = (cellBottom - cellTop).coerceAtLeast(1f)
                    val cellW = (cellRight - cellLeft).coerceAtLeast(1f)

                    fillPaint.color = when {
                        isHeader -> table.headerFillArgb.toInt()
                        rIdx % 2 == 1 -> table.rowFillArgb.toInt()
                        else -> table.altRowFillArgb.toInt()
                    }
                    canvas.drawRect(cellLeft, cellTop, cellRight, cellBottom, fillPaint)
                    canvas.drawRect(cellLeft, cellTop, cellRight, cellBottom, strokePaint)

                    val cellText = rowCells.getOrNull(cIdx).orEmpty()
                    if (cellText.isNotEmpty()) {
                        textPaint.color = if (isHeader) table.headerInkArgb.toInt() else table.bodyInkArgb.toInt()
                        textPaint.textSize = cellPx
                        textPaint.typeface = if (isHeader) {
                            Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                        } else {
                            Typeface.SANS_SERIF
                        }
                        val availW = (cellW - padH * 2f).roundToInt().coerceAtLeast(4)
                        val layout = StaticLayout.Builder.obtain(cellText, 0, cellText.length, textPaint, availW)
                            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                            .setLineSpacing(0f, 1.18f)
                            .setMaxLines(if (endRow - rIdx > 1) 4 else 2)
                            .setEllipsize(TextUtils.TruncateAt.END)
                            .build()
                        canvas.save()
                        canvas.clipRect(cellLeft + padH, cellTop + padV, cellRight - padH, cellBottom - padV)
                        val dy = cellTop + ((cellH - layout.height).coerceAtLeast(0f) / 2f)
                        canvas.translate(cellLeft + padH, dy)
                        layout.draw(canvas)
                        canvas.restore()
                    }
                }
            }
            canvas.drawRect(left, top, right, bottom, strokePaint)
        }
    }

    private fun drawCharts(
        canvas: Canvas,
        w: Float,
        h: Float,
        fontScale: Float,
        spec: SlidePaintModel.SlidePaintSpec
    ) {
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = (1f * fontScale).coerceAtLeast(1f)
        }
        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val subPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.SANS_SERIF
        }
        val heights = floatArrayOf(0.45f, 0.78f, 0.56f, 0.92f, 0.68f)

        spec.charts.forEach { chart ->
            val left = w * chart.bounds.left
            val top = h * chart.bounds.top
            val chW = (w * chart.bounds.width).coerceAtLeast(48f * fontScale)
            val chH = (h * chart.bounds.height).coerceAtLeast(36f * fontScale)
            val rect = RectF(left, top, (left + chW).coerceAtMost(w), (top + chH).coerceAtMost(h))
            val radius = 6f * fontScale
            val pad = (8f * fontScale).coerceIn(4f * fontScale, 12f * fontScale)

            fillPaint.color = chart.fillArgb.toInt()
            strokePaint.color = chart.borderArgb.toInt()
            canvas.drawRoundRect(rect, radius, radius, fillPaint)
            canvas.drawRoundRect(rect, radius, radius, strokePaint)

            val titlePx = (11f * fontScale).coerceIn(8.5f * fontScale, 15f * fontScale)
            val subPx = (9.5f * fontScale).coerceIn(7.5f * fontScale, 12f * fontScale)
            titlePaint.color = chart.inkArgb.toInt()
            titlePaint.textSize = titlePx
            subPaint.color = withAlpha(chart.inkArgb.toInt(), 0.65f)
            subPaint.textSize = subPx

            val availW = (rect.width() - pad * 2f).roundToInt().coerceAtLeast(8)
            val titleLayout = StaticLayout.Builder.obtain(chart.title, 0, chart.title.length, titlePaint, availW)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setMaxLines(1)
                .setEllipsize(TextUtils.TruncateAt.END)
                .build()
            canvas.save()
            canvas.translate(rect.left + pad, rect.top + pad)
            titleLayout.draw(canvas)
            canvas.restore()

            val subLayout = StaticLayout.Builder.obtain(chart.chartTypeHint, 0, chart.chartTypeHint.length, subPaint, availW)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setMaxLines(1)
                .setEllipsize(TextUtils.TruncateAt.END)
                .build()
            val subTop = (rect.bottom - pad - subLayout.height).coerceAtLeast(rect.top + pad + titleLayout.height)
            canvas.save()
            canvas.translate(rect.left + pad, subTop)
            subLayout.draw(canvas)
            canvas.restore()

            val plotTop = rect.top + pad + titleLayout.height + (6f * fontScale)
            val plotBottom = subTop - (6f * fontScale)
            val plotHeight = plotBottom - plotTop
            if (plotHeight > 4f) {
                val plotLeft = rect.left + pad
                val plotWidth = (rect.width() - pad * 2f).coerceAtLeast(8f)
                val gap = plotWidth * 0.08f
                val barW = ((plotWidth - gap * (heights.size + 1)) / heights.size).coerceAtLeast(4f)
                val accentInt = chart.accentArgb.toInt()
                for (i in heights.indices) {
                    val bh = plotHeight * heights[i]
                    val bx = plotLeft + gap + i * (barW + gap)
                    val by = plotBottom - bh
                    fillPaint.color = withAlpha(accentInt, if (i == 3) 0.92f else 0.52f)
                    canvas.drawRect(bx, by, bx + barW, plotBottom, fillPaint)
                }
            }
        }
    }

    private fun drawTextBoxes(
        canvas: Canvas,
        w: Float,
        h: Float,
        fontScale: Float,
        spec: SlidePaintModel.SlidePaintSpec
    ) {
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)

        spec.textBoxes.forEach { textBox ->
            val left = w * textBox.bounds.left
            val top = h * textBox.bounds.top
            val boxW = (w * textBox.bounds.width).coerceAtLeast(24f * fontScale)
            val boxH = (h * textBox.bounds.height).coerceAtLeast(16f * fontScale)
            val right = (left + boxW).coerceAtMost(w)
            val bottom = (top + boxH).coerceAtMost(h)
            val rect = RectF(left, top, right, bottom)

            textBox.fillArgb?.let { fillArgb ->
                bgPaint.color = fillArgb.toInt()
                val radius = 4f * fontScale
                canvas.drawRoundRect(rect, radius, radius, bgPaint)
            }

            val scaledPx = (textBox.baseFontPt * 0.62f * fontScale).coerceIn(
                (if (textBox.isTitle) 13f else 9.5f) * fontScale,
                (if (textBox.isTitle) 28f else 19f) * fontScale
            )
            val padH = 4f * fontScale
            val padV = 2f * fontScale
            val paraGap = 4f * fontScale
            val availW = (rect.width() - padH * 2f).roundToInt().coerceAtLeast(8)
            val alignment = when (textBox.textAlign) {
                PresentationSlideExtractor.SlideTextAlign.START -> Layout.Alignment.ALIGN_NORMAL
                PresentationSlideExtractor.SlideTextAlign.CENTER -> Layout.Alignment.ALIGN_CENTER
                PresentationSlideExtractor.SlideTextAlign.END -> Layout.Alignment.ALIGN_OPPOSITE
                PresentationSlideExtractor.SlideTextAlign.JUSTIFY -> Layout.Alignment.ALIGN_NORMAL
            }

            canvas.save()
            canvas.clipRect(rect)
            var cursorY = rect.top + padV
            textBox.paragraphs.forEachIndexed { idx, para ->
                if (cursorY >= rect.bottom - padV) return@forEachIndexed
                val isHeadingPara = textBox.isTitle && idx == 0
                val isBold = textBox.isBold || isHeadingPara
                val tfBase = if (isHeadingPara) Typeface.SERIF else Typeface.SANS_SERIF
                val tfStyle = when {
                    isBold && textBox.isItalic -> Typeface.BOLD_ITALIC
                    isBold -> Typeface.BOLD
                    textBox.isItalic -> Typeface.ITALIC
                    else -> Typeface.NORMAL
                }
                textPaint.typeface = Typeface.create(tfBase, tfStyle)
                textPaint.color = textBox.inkArgb.toInt()
                textPaint.textSize = scaledPx

                val layout = StaticLayout.Builder.obtain(para, 0, para.length, textPaint, availW)
                    .setAlignment(alignment)
                    .setLineSpacing(0f, 1.28f)
                    .build()

                canvas.save()
                canvas.translate(rect.left + padH, cursorY)
                layout.draw(canvas)
                canvas.restore()
                cursorY += layout.height + paraGap
            }
            canvas.restore()
        }
    }

    private fun drawFolio(
        canvas: Canvas,
        w: Float,
        h: Float,
        fontScale: Float,
        folio: SlidePaintModel.FolioSpec
    ) {
        val padH = (22f * fontScale).coerceIn(14f * fontScale, 36f * fontScale)
        val padV = (18f * fontScale).coerceIn(12f * fontScale, 28f * fontScale)
        val titlePx = (18f * fontScale).coerceIn(14f * fontScale, 26f * fontScale)
        val bodyPx = (13f * fontScale).coerceIn(10.5f * fontScale, 18f * fontScale)
        val paraGap = 9f * fontScale
        val availTitleW = (w - padH * 2f).roundToInt().coerceAtLeast(16)

        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
            color = folio.titleInkArgb.toInt()
            textSize = titlePx
        }
        val titleLayout = StaticLayout.Builder.obtain(folio.title, 0, folio.title.length, titlePaint, availTitleW)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(0f, 1.26f)
            .setMaxLines(3)
            .setEllipsize(TextUtils.TruncateAt.END)
            .build()

        var cursorY = padV
        canvas.save()
        canvas.translate(padH, cursorY)
        titleLayout.draw(canvas)
        canvas.restore()
        cursorY += titleLayout.height + paraGap + (2f * fontScale)

        val dotRadius = ((5f * fontScale).coerceIn(4f * fontScale, 7f * fontScale)) / 2f
        val dotGap = 8f * fontScale
        val bulletIndent = dotRadius * 2f + dotGap
        val availBodyW = (w - padH * 2f - bulletIndent).roundToInt().coerceAtLeast(16)

        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = folio.accentArgb.toInt()
        }
        val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.SANS_SERIF
            color = folio.bulletInkArgb.toInt()
            textSize = bodyPx
        }

        folio.bullets.forEach { bullet ->
            if (cursorY >= h - padV) return@forEach
            val bodyLayout = StaticLayout.Builder.obtain(bullet, 0, bullet.length, bodyPaint, availBodyW)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(0f, 1.38f)
                .setMaxLines(3)
                .setEllipsize(TextUtils.TruncateAt.END)
                .build()
            val dotCy = cursorY + (bodyPx * 0.48f)
            canvas.drawCircle(padH + dotRadius, dotCy, dotRadius, dotPaint)
            canvas.save()
            canvas.translate(padH + bulletIndent, cursorY)
            bodyLayout.draw(canvas)
            canvas.restore()
            cursorY += bodyLayout.height + paraGap
        }
    }

    private fun computeCenterCropSrcRect(
        srcW: Int,
        srcH: Int,
        dstW: Float,
        dstH: Float
    ): Rect {
        val safeSrcW = srcW.coerceAtLeast(1)
        val safeSrcH = srcH.coerceAtLeast(1)
        val srcAspect = safeSrcW.toFloat() / safeSrcH.toFloat()
        val dstAspect = (dstW / dstH).coerceAtLeast(0.01f)
        return if (srcAspect > dstAspect) {
            val cropW = (safeSrcH * dstAspect).roundToInt().coerceIn(1, safeSrcW)
            val left = ((safeSrcW - cropW) / 2).coerceAtLeast(0)
            Rect(left, 0, left + cropW, safeSrcH)
        } else {
            val cropH = (safeSrcW / dstAspect).roundToInt().coerceIn(1, safeSrcH)
            val top = ((safeSrcH - cropH) / 2).coerceAtLeast(0)
            Rect(0, top, safeSrcW, top + cropH)
        }
    }

    private fun withAlpha(argb: Int, alpha: Float): Int {
        val a = (Color.alpha(argb) * alpha.coerceIn(0f, 1f)).roundToInt().coerceIn(0, 255)
        return Color.argb(a, Color.red(argb), Color.green(argb), Color.blue(argb))
    }
}
