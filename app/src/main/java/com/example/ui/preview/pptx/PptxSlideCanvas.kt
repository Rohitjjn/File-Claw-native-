package com.example.ui.preview.pptx

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.format.PresentationSlideExtractor
import com.example.core.format.SlidePaintModel
import kotlin.math.roundToInt

/**
 * Aspect-accurate slide canvas consuming [SlidePaintModel] to render OOXML backgrounds,
 * lazy EMU-positioned bitmaps, tables, chart placeholders, and styled text boxes,
 * with a clean typographic folio fallback for text-only `.ppt` / `.odp` slides.
 */
@Composable
internal fun PptxSlideCanvas(
    slide: PresentationSlideExtractor.ExtractedSlide,
    mediaLoader: PptxSlideMediaLoader?,
    shouldDecodeImages: Boolean,
    isDarkSurfaceFallback: Boolean,
    searchQuery: String = "",
    modifier: Modifier = Modifier
) {
    val paintSpec = remember(slide, isDarkSurfaceFallback) {
        SlidePaintModel.build(slide, isDarkSurfaceFallback)
    }

    val slideBgColor = Color(paintSpec.backgroundArgb.toInt())
    val accentColor = Color(paintSpec.accentArgb.toInt())

    BoxWithConstraints(
        modifier = modifier
            .aspectRatio(paintSpec.aspectRatio)
            .background(slideBgColor)
    ) {
        val density = LocalDensity.current
        val stageW = maxWidth
        val stageH = maxHeight
        val stageWPx = with(density) { stageW.toPx().roundToInt().coerceAtLeast(128) }
        val stageHPx = with(density) { stageH.toPx().roundToInt().coerceAtLeast(128) }
        val fontScale = (stageW.value / 420f).coerceIn(0.55f, 2.15f)

        val bgEntry = paintSpec.backgroundImageEntry
        if (!bgEntry.isNullOrBlank() && mediaLoader != null) {
            SlideMediaBitmapImage(
                mediaLoader = mediaLoader,
                slideNumber = paintSpec.slideNumber,
                entryPath = bgEntry,
                crop = PresentationSlideExtractor.ImageCropRect(),
                targetWidthPx = stageWPx,
                targetHeightPx = stageHPx,
                shouldDecode = shouldDecodeImages,
                contentDescription = "Slide ${paintSpec.slideNumber} background",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }

        if (paintSpec.hasVisualLayout) {
            paintSpec.images.forEach { image ->
                val imgW = (stageW * image.bounds.width).coerceAtLeast(8.dp)
                val imgH = (stageH * image.bounds.height).coerceAtLeast(8.dp)
                val targetW = with(density) { imgW.toPx().roundToInt().coerceAtLeast(64) }
                val targetH = with(density) { imgH.toPx().roundToInt().coerceAtLeast(64) }

                Box(
                    modifier = Modifier
                        .offset(x = stageW * image.bounds.left, y = stageH * image.bounds.top)
                        .size(width = imgW, height = imgH)
                        .clip(RoundedCornerShape(2.dp))
                ) {
                    if (mediaLoader != null) {
                        SlideMediaBitmapImage(
                            mediaLoader = mediaLoader,
                            slideNumber = paintSpec.slideNumber,
                            entryPath = image.mediaEntryPath,
                            crop = image.crop,
                            targetWidthPx = targetW,
                            targetHeightPx = targetH,
                            shouldDecode = shouldDecodeImages,
                            contentDescription = image.description.ifBlank { "Slide ${paintSpec.slideNumber} image" },
                            contentScale = ContentScale.FillBounds,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color(0xFFE2E8F0).copy(alpha = 0.55f))
                        )
                    }
                }
            }

            paintSpec.tables.forEach { table ->
                val tblW = (stageW * table.bounds.width).coerceAtLeast(48.dp)
                val tblH = (stageH * table.bounds.height).coerceAtLeast(24.dp)
                val borderCol = Color(table.borderArgb.toInt())
                val headerBg = Color(table.headerFillArgb.toInt())
                val rowBg = Color(table.rowFillArgb.toInt())
                val altRowBg = Color(table.altRowFillArgb.toInt())
                val headerInk = Color(table.headerInkArgb.toInt())
                val bodyInk = Color(table.bodyInkArgb.toInt())
                val cellSp = (10.5f * fontScale).coerceIn(7.5f, 13f)
                val visibleRows = table.rows.take(12)
                if (visibleRows.isEmpty()) return@forEach
                val colCount = (visibleRows.maxOfOrNull { it.size } ?: 1).coerceAtLeast(1)
                val rowCount = visibleRows.size
                val colFractions = table.normalizedColumnWidths(colCount)
                val colStarts = FloatArray(colCount + 1)
                for (i in 0 until colCount) {
                    colStarts[i + 1] = (colStarts[i] + colFractions[i]).coerceIn(0f, 1f)
                }
                colStarts[colCount] = 1f
                val rowH = tblH / rowCount.toFloat()

                Box(
                    modifier = Modifier
                        .offset(x = stageW * table.bounds.left, y = stageH * table.bounds.top)
                        .size(width = tblW, height = tblH)
                        .border(0.75.dp, borderCol)
                ) {
                    for (rIdx in 0 until rowCount) {
                        val isHeader = rIdx == 0
                        val bg = when {
                            isHeader -> headerBg
                            rIdx % 2 == 1 -> rowBg
                            else -> altRowBg
                        }
                        Box(
                            modifier = Modifier
                                .offset(x = 0.dp, y = rowH * rIdx.toFloat())
                                .size(width = tblW, height = rowH)
                                .background(bg)
                        )
                    }
                    visibleRows.forEachIndexed { rIdx, rowCells ->
                        val isHeader = rIdx == 0
                        val rowSpans = table.cellSpans.getOrNull(rIdx)
                        for (cIdx in 0 until colCount) {
                            val span = rowSpans?.getOrNull(cIdx) ?: PresentationSlideExtractor.TableCellSpan()
                            if (span.isMergedContinuation) continue
                            val endCol = (cIdx + span.colSpan).coerceIn(cIdx + 1, colCount)
                            val endRow = (rIdx + span.rowSpan).coerceIn(rIdx + 1, rowCount)
                            val xFrac = colStarts[cIdx]
                            val wFrac = (colStarts[endCol] - xFrac).coerceAtLeast(0.01f)
                            val cellBg = when {
                                isHeader -> headerBg
                                rIdx % 2 == 1 -> rowBg
                                else -> altRowBg
                            }
                            val cellText = rowCells.getOrNull(cIdx).orEmpty()
                            Box(
                                modifier = Modifier
                                    .offset(x = tblW * xFrac, y = rowH * rIdx.toFloat())
                                    .size(width = tblW * wFrac, height = rowH * (endRow - rIdx).toFloat())
                                    .background(cellBg)
                                    .border(0.5.dp, borderCol.copy(alpha = 0.5f))
                                    .padding(horizontal = (3f * fontScale).dp, vertical = (1.5f * fontScale).dp),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                Text(
                                    text = highlightQueryText(cellText, searchQuery, accentColor),
                                    fontSize = cellSp.sp,
                                    lineHeight = (cellSp * 1.18f).sp,
                                    fontWeight = if (isHeader) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (isHeader) headerInk else bodyInk,
                                    maxLines = if (endRow - rIdx > 1) 4 else 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            paintSpec.charts.forEach { chart ->
                val chW = (stageW * chart.bounds.width).coerceAtLeast(48.dp)
                val chH = (stageH * chart.bounds.height).coerceAtLeast(36.dp)
                val fillCol = Color(chart.fillArgb.toInt())
                val borderCol = Color(chart.borderArgb.toInt())
                val chartAccent = Color(chart.accentArgb.toInt())
                val inkCol = Color(chart.inkArgb.toInt())
                val titleSp = (11f * fontScale).coerceIn(8.5f, 15f)
                val subSp = (9.5f * fontScale).coerceIn(7.5f, 12f)

                Column(
                    modifier = Modifier
                        .offset(x = stageW * chart.bounds.left, y = stageH * chart.bounds.top)
                        .size(width = chW, height = chH)
                        .clip(RoundedCornerShape(6.dp))
                        .background(fillCol)
                        .border(1.dp, borderCol, RoundedCornerShape(6.dp))
                        .padding((8f * fontScale).coerceIn(4f, 12f).dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy((5f * fontScale).dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.BarChart,
                            contentDescription = chart.chartTypeHint,
                            tint = chartAccent,
                            modifier = Modifier.size((14f * fontScale).coerceIn(10f, 18f).dp)
                        )
                        Text(
                            text = highlightQueryText(chart.title, searchQuery, chartAccent),
                            fontSize = titleSp.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = inkCol,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                    }
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(vertical = (4f * fontScale).dp)
                    ) {
                        val barCount = 5
                        val gap = size.width * 0.08f
                        val barW = ((size.width - gap * (barCount + 1)) / barCount).coerceAtLeast(4f)
                        val heights = floatArrayOf(0.45f, 0.78f, 0.56f, 0.92f, 0.68f)
                        for (i in 0 until barCount) {
                            val bh = size.height * heights[i]
                            val bx = gap + i * (barW + gap)
                            val by = size.height - bh
                            drawRect(
                                color = chartAccent.copy(alpha = if (i == 3) 0.92f else 0.52f),
                                topLeft = Offset(bx, by),
                                size = Size(barW, bh)
                            )
                        }
                    }
                    Text(
                        text = chart.chartTypeHint,
                        fontSize = subSp.sp,
                        color = inkCol.copy(alpha = 0.65f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            paintSpec.textBoxes.forEach { textBox ->
                val boxW = (stageW * textBox.bounds.width).coerceAtLeast(24.dp)
                val boxH = (stageH * textBox.bounds.height).coerceAtLeast(16.dp)
                val boxBg = textBox.fillArgb?.let { Color(it.toInt()) }
                val effectiveInk = Color(textBox.inkArgb.toInt())

                val scaledSp = (textBox.baseFontPt * 0.62f * fontScale).coerceIn(
                    if (textBox.isTitle) 13f else 9.5f,
                    if (textBox.isTitle) 28f else 19f
                )
                val composeAlign = when (textBox.textAlign) {
                    PresentationSlideExtractor.SlideTextAlign.START -> TextAlign.Start
                    PresentationSlideExtractor.SlideTextAlign.CENTER -> TextAlign.Center
                    PresentationSlideExtractor.SlideTextAlign.END -> TextAlign.End
                    PresentationSlideExtractor.SlideTextAlign.JUSTIFY -> TextAlign.Justify
                }

                Column(
                    verticalArrangement = Arrangement.spacedBy((4f * fontScale).dp),
                    modifier = Modifier
                        .offset(x = stageW * textBox.bounds.left, y = stageH * textBox.bounds.top)
                        .size(width = boxW, height = boxH)
                        .then(if (boxBg != null) Modifier.background(boxBg, RoundedCornerShape(4.dp)) else Modifier)
                        .padding(horizontal = (4f * fontScale).dp, vertical = (2f * fontScale).dp)
                ) {
                    textBox.paragraphs.forEachIndexed { idx, para ->
                        val isHeadingPara = textBox.isTitle && idx == 0
                        Text(
                            text = highlightQueryText(para, searchQuery, accentColor),
                            fontFamily = if (isHeadingPara) FontFamily.Serif else FontFamily.SansSerif,
                            fontSize = scaledSp.sp,
                            lineHeight = (scaledSp * 1.28f).sp,
                            fontWeight = if (textBox.isBold || isHeadingPara) FontWeight.SemiBold else FontWeight.Normal,
                            fontStyle = if (textBox.isItalic) FontStyle.Italic else FontStyle.Normal,
                            color = effectiveInk,
                            textAlign = composeAlign,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        } else {
            val folio = paintSpec.folio
            if (folio != null) {
                val padH = (22f * fontScale).coerceIn(14f, 36f).dp
                val padV = (18f * fontScale).coerceIn(12f, 28f).dp
                val titleSp = (18f * fontScale).coerceIn(14f, 26f)
                val bodySp = (13f * fontScale).coerceIn(10.5f, 18f)
                val titleInk = Color(folio.titleInkArgb.toInt())
                val bulletInk = Color(folio.bulletInkArgb.toInt())
                val folioAccent = Color(folio.accentArgb.toInt())

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = padH, vertical = padV),
                    verticalArrangement = Arrangement.spacedBy((9f * fontScale).dp)
                ) {
                    Text(
                        text = highlightQueryText(folio.title, searchQuery, folioAccent),
                        fontFamily = FontFamily.Serif,
                        fontSize = titleSp.sp,
                        lineHeight = (titleSp * 1.26f).sp,
                        fontWeight = FontWeight.Bold,
                        color = titleInk,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    folio.bullets.forEach { para ->
                        Row(
                            horizontalArrangement = Arrangement.spacedBy((8f * fontScale).dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Box(
                                modifier = Modifier
                                    .padding(top = (bodySp * 0.45f).dp)
                                    .size((5f * fontScale).coerceIn(4f, 7f).dp)
                                    .clip(CircleShape)
                                    .background(folioAccent)
                            )
                            Text(
                                text = highlightQueryText(para, searchQuery, folioAccent),
                                fontSize = bodySp.sp,
                                lineHeight = (bodySp * 1.38f).sp,
                                color = bulletInk,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SlideMediaBitmapImage(
    mediaLoader: PptxSlideMediaLoader,
    slideNumber: Int,
    entryPath: String,
    crop: PresentationSlideExtractor.ImageCropRect,
    targetWidthPx: Int,
    targetHeightPx: Int,
    shouldDecode: Boolean,
    contentDescription: String,
    contentScale: ContentScale,
    modifier: Modifier = Modifier
) {
    var bitmap by remember(slideNumber, entryPath, targetWidthPx) {
        mutableStateOf<ImageBitmap?>(mediaLoader.getCached(slideNumber, entryPath, targetWidthPx))
    }

    LaunchedEffect(slideNumber, entryPath, targetWidthPx, shouldDecode) {
        if (shouldDecode && bitmap == null) {
            bitmap = mediaLoader.loadOrGetBitmap(
                slideNumber = slideNumber,
                entryPath = entryPath,
                crop = crop,
                targetWidthPx = targetWidthPx,
                targetHeightPx = targetHeightPx
            )
        }
    }

    val loaded = bitmap
    if (loaded != null) {
        Image(
            bitmap = loaded,
            contentDescription = contentDescription,
            contentScale = contentScale,
            modifier = modifier
        )
    } else {
        Box(
            modifier = modifier
                .background(Color(0xFF94A3B8).copy(alpha = 0.14f))
                .border(0.5.dp, Color(0xFF94A3B8).copy(alpha = 0.25f), RoundedCornerShape(2.dp))
        )
    }
}

private fun highlightQueryText(
    text: String,
    query: String,
    accent: Color
) = buildAnnotatedString {
    val q = query.trim()
    if (q.isEmpty()) {
        append(text)
        return@buildAnnotatedString
    }
    var cursor = 0
    while (cursor < text.length) {
        val hit = text.indexOf(q, startIndex = cursor, ignoreCase = true)
        if (hit < 0) {
            append(text.substring(cursor))
            break
        }
        if (hit > cursor) {
            append(text.substring(cursor, hit))
        }
        withStyle(
            SpanStyle(
                background = accent.copy(alpha = 0.24f),
                fontWeight = FontWeight.Bold
            )
        ) {
            append(text.substring(hit, hit + q.length))
        }
        cursor = hit + q.length
    }
}
