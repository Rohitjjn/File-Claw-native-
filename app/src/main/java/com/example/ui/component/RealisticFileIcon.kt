package com.example.ui.component

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.ClaudeOnyx

private enum class DocIconVisualKind {
    PDF, WORD, SHEET, SLIDE, MARKDOWN, TEXT, ARCHIVE, IMAGE, CODE, AUDIO, VIDEO, FONT, MODEL3D, DATABASE, GENERIC
}

private data class DocIconPalette(
    val kind: DocIconVisualKind,
    val accent: Color,
    val accentDeep: Color,
    val sheetTop: Color,
    val sheetBottom: Color,
    val cornerFold: Color,
    val border: Color,
    val tagText: String,
    val darkSheet: Boolean
)

/**
 * Bespoke realistic dog-ear document icon rendered with crisp vector geometry,
 * subtle paper elevation, folded corner crease, and format-authentic artwork.
 */
@Composable
fun RealisticFileIcon(
    extension: String,
    modifier: Modifier = Modifier,
    sizeDp: Int = 40
) {
    val ext = extension.lowercase().trim()
    val isDarkApp = MaterialTheme.colorScheme.background == ClaudeOnyx
    val textMeasurer = rememberTextMeasurer()

    val palette = remember(ext, isDarkApp) {
        paletteForExtension(ext, isDarkApp)
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(sizeDp.dp)
            .semantics { contentDescription = "${ext.ifEmpty { "file" }} icon" }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height

            val docWidth = w * 0.78f
            val docHeight = h * 0.90f
            val left = (w - docWidth) / 2f
            val top = (h - docHeight) / 2f
            val right = left + docWidth
            val bottom = top + docHeight
            val fold = docWidth * 0.28f
            val cornerR = docWidth * 0.12f

            // Subtle ambient drop shadow beneath the paper page
            val shadowPath = buildDogEarPagePath(
                left = left,
                top = top + h * 0.035f,
                right = right,
                bottom = bottom + h * 0.035f,
                fold = fold,
                radius = cornerR
            )
            drawPath(
                path = shadowPath,
                color = if (isDarkApp) Color.Black.copy(alpha = 0.42f) else Color.Black.copy(alpha = 0.09f)
            )

            // Main folded paper page body
            val pagePath = buildDogEarPagePath(
                left = left,
                top = top,
                right = right,
                bottom = bottom,
                fold = fold,
                radius = cornerR
            )
            drawPath(
                path = pagePath,
                brush = Brush.verticalGradient(
                    colors = listOf(palette.sheetTop, palette.sheetBottom),
                    startY = top,
                    endY = bottom
                )
            )
            drawPath(
                path = pagePath,
                color = palette.border,
                style = Stroke(width = (w * 0.025f).coerceAtLeast(1f))
            )

            // Soft crease shadow under the folded corner
            val creaseShadow = Path().apply {
                moveTo(right - fold, top)
                lineTo(right, top + fold)
                lineTo(right - fold + w * 0.015f, top + fold + h * 0.045f)
                close()
            }
            drawPath(
                path = creaseShadow,
                color = Color.Black.copy(alpha = if (palette.darkSheet) 0.25f else 0.08f)
            )

            // Top-right folded dog-ear triangle
            val foldTriangle = Path().apply {
                moveTo(right - fold, top)
                lineTo(right - fold, top + fold - cornerR * 0.35f)
                quadraticBezierTo(
                    right - fold, top + fold,
                    right - fold + cornerR * 0.35f, top + fold
                )
                lineTo(right, top + fold)
                close()
            }
            drawPath(
                path = foldTriangle,
                color = palette.cornerFold
            )
            drawPath(
                path = foldTriangle,
                color = palette.border.copy(alpha = 0.6f),
                style = Stroke(width = (w * 0.018f).coerceAtLeast(0.8f), join = StrokeJoin.Round)
            )

            // Format-specific realistic interior artwork
            drawInteriorArtwork(
                palette = palette,
                left = left,
                top = top,
                docWidth = docWidth,
                docHeight = docHeight,
                fold = fold
            )

            // Crisp format tag ribbon near bottom of document page
            if (palette.tagText.isNotEmpty() && docHeight >= 22f) {
                val pillHeight = docHeight * 0.28f
                val pillTop = bottom - pillHeight - docHeight * 0.09f
                val pillLeft = left + docWidth * 0.10f
                val pillWidth = docWidth * 0.80f
                val pillRadius = CornerRadius(pillHeight * 0.28f, pillHeight * 0.28f)

                drawRoundRect(
                    brush = Brush.horizontalGradient(listOf(palette.accent, palette.accentDeep)),
                    topLeft = Offset(pillLeft, pillTop),
                    size = Size(pillWidth, pillHeight),
                    cornerRadius = pillRadius
                )

                val fontSizePx = (pillHeight * 0.56f).coerceIn(6f, 22f)
                val fontSizeSp = fontSizePx.toSp()
                val layoutResult = textMeasurer.measure(
                    text = palette.tagText,
                    style = TextStyle(
                        color = Color.White,
                        fontSize = fontSizeSp,
                        fontWeight = FontWeight.ExtraBold,
                        fontFamily = FontFamily.SansSerif,
                        letterSpacing = 0.3.sp
                    ),
                    maxLines = 1,
                    softWrap = false
                )
                val textX = pillLeft + (pillWidth - layoutResult.size.width) / 2f
                val textY = pillTop + (pillHeight - layoutResult.size.height) / 2f
                drawText(
                    textLayoutResult = layoutResult,
                    topLeft = Offset(textX, textY)
                )
            }
        }
    }
}

private fun buildDogEarPagePath(
    left: Float,
    top: Float,
    right: Float,
    bottom: Float,
    fold: Float,
    radius: Float
): Path = Path().apply {
    moveTo(left + radius, top)
    lineTo(right - fold, top)
    lineTo(right, top + fold)
    lineTo(right, bottom - radius)
    quadraticBezierTo(right, bottom, right - radius, bottom)
    lineTo(left + radius, bottom)
    quadraticBezierTo(left, bottom, left, bottom - radius)
    lineTo(left, top + radius)
    quadraticBezierTo(left, top, left + radius, top)
    close()
}

private fun DrawScope.drawInteriorArtwork(
    palette: DocIconPalette,
    left: Float,
    top: Float,
    docWidth: Float,
    docHeight: Float,
    fold: Float
) {
    val lineColor = if (palette.darkSheet) Color.White.copy(alpha = 0.28f) else Color(0xFFCBD2DC)
    val strokeW = (docWidth * 0.055f).coerceAtLeast(1.2f)
    val contentLeft = left + docWidth * 0.16f
    val contentRight = left + docWidth * 0.84f
    val topAreaY = top + docHeight * 0.20f

    when (palette.kind) {
        DocIconVisualKind.PDF -> {
            // Stylized crimson Adobe-like ribbon loop + crisp ruled lines
            val cx = left + docWidth * 0.45f
            val cy = top + docHeight * 0.36f
            val r = docWidth * 0.19f
            val pdfRibbon = Path().apply {
                moveTo(cx, cy - r)
                cubicTo(cx + r * 0.6f, cy - r * 0.2f, cx + r, cy + r * 0.6f, cx + r * 0.85f, cy + r * 0.72f)
                cubicTo(cx + r * 0.3f, cy + r * 0.35f, cx - r * 0.55f, cy + r * 0.45f, cx - r * 0.85f, cy + r * 0.68f)
                cubicTo(cx - r * 0.9f, cy + r * 0.2f, cx - r * 0.3f, cy - r * 0.3f, cx, cy - r)
            }
            drawPath(
                path = pdfRibbon,
                color = palette.accent,
                style = Stroke(width = strokeW * 1.05f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }

        DocIconVisualKind.WORD -> {
            // Crisp document paragraph lines with royal blue heading bar
            drawLine(
                color = palette.accent,
                start = Offset(contentLeft, topAreaY),
                end = Offset(left + docWidth * 0.62f, topAreaY),
                strokeWidth = strokeW * 1.25f,
                cap = StrokeCap.Round
            )
            listOf(0.32f, 0.42f, 0.52f).forEachIndexed { idx, yFrac ->
                val endX = if (idx == 2) left + docWidth * 0.68f else contentRight
                drawLine(
                    color = lineColor,
                    start = Offset(contentLeft, top + docHeight * yFrac),
                    end = Offset(endX, top + docHeight * yFrac),
                    strokeWidth = strokeW,
                    cap = StrokeCap.Round
                )
            }
        }

        DocIconVisualKind.SHEET -> {
            // Crisp miniature spreadsheet table cells
            val gridLeft = left + docWidth * 0.16f
            val gridTop = top + docHeight * 0.22f
            val gridW = docWidth * 0.68f
            val gridH = docHeight * 0.34f
            drawRoundRect(
                color = palette.accent.copy(alpha = 0.16f),
                topLeft = Offset(gridLeft, gridTop),
                size = Size(gridW, gridH),
                cornerRadius = CornerRadius(docWidth * 0.05f, docWidth * 0.05f)
            )
            drawRoundRect(
                color = palette.accent,
                topLeft = Offset(gridLeft, gridTop),
                size = Size(gridW, gridH),
                cornerRadius = CornerRadius(docWidth * 0.05f, docWidth * 0.05f),
                style = Stroke(width = strokeW * 0.7f)
            )
            drawLine(
                color = palette.accent,
                start = Offset(gridLeft, gridTop + gridH * 0.45f),
                end = Offset(gridLeft + gridW, gridTop + gridH * 0.45f),
                strokeWidth = strokeW * 0.65f
            )
            drawLine(
                color = palette.accent,
                start = Offset(gridLeft + gridW * 0.45f, gridTop),
                end = Offset(gridLeft + gridW * 0.45f, gridTop + gridH),
                strokeWidth = strokeW * 0.65f
            )
        }

        DocIconVisualKind.SLIDE -> {
            // Presentation mini bar chart
            val baseLine = top + docHeight * 0.54f
            val barW = docWidth * 0.13f
            listOf(0.18f, 0.30f, 0.23f).forEachIndexed { idx, hFrac ->
                val bx = left + docWidth * (0.20f + idx * 0.23f)
                val bh = docHeight * hFrac
                drawRoundRect(
                    color = if (idx == 1) palette.accent else palette.accent.copy(alpha = 0.55f),
                    topLeft = Offset(bx, baseLine - bh),
                    size = Size(barW, bh),
                    cornerRadius = CornerRadius(barW * 0.35f, barW * 0.35f)
                )
            }
        }

        DocIconVisualKind.MARKDOWN -> {
            // Terracotta editorial rule + "M↓" style bars
            drawLine(
                color = palette.accent,
                start = Offset(contentLeft, topAreaY + docHeight * 0.02f),
                end = Offset(left + docWidth * 0.58f, topAreaY + docHeight * 0.02f),
                strokeWidth = strokeW * 1.4f,
                cap = StrokeCap.Round
            )
            listOf(0.34f, 0.44f).forEach { yFrac ->
                drawLine(
                    color = lineColor,
                    start = Offset(contentLeft, top + docHeight * yFrac),
                    end = Offset(contentRight, top + docHeight * yFrac),
                    strokeWidth = strokeW,
                    cap = StrokeCap.Round
                )
            }
            // Accent quote bar on left
            drawLine(
                color = palette.accent.copy(alpha = 0.7f),
                start = Offset(contentLeft, top + docHeight * 0.53f),
                end = Offset(left + docWidth * 0.52f, top + docHeight * 0.53f),
                strokeWidth = strokeW,
                cap = StrokeCap.Round
            )
        }

        DocIconVisualKind.TEXT -> {
            // Classic clean notebook text lines
            listOf(0.22f, 0.32f, 0.42f, 0.52f).forEachIndexed { idx, yFrac ->
                val endX = if (idx == 3) left + docWidth * 0.62f else contentRight
                drawLine(
                    color = if (idx == 0) palette.accent.copy(alpha = 0.75f) else lineColor,
                    start = Offset(contentLeft, top + docHeight * yFrac),
                    end = Offset(endX, top + docHeight * yFrac),
                    strokeWidth = strokeW,
                    cap = StrokeCap.Round
                )
            }
        }

        DocIconVisualKind.ARCHIVE -> {
            // Realistic staggered zipper teeth running vertically down the sheet
            val cx = left + docWidth * 0.48f
            val teethTop = top + docHeight * 0.08f
            val teethBottom = top + docHeight * 0.54f
            val step = (teethBottom - teethTop) / 5f
            val toothW = docWidth * 0.13f
            val toothH = step * 0.52f
            for (i in 0 until 5) {
                val y = teethTop + i * step
                val xOffset = if (i % 2 == 0) -toothW * 0.85f else -toothW * 0.15f
                drawRoundRect(
                    color = palette.accent.copy(alpha = 0.88f),
                    topLeft = Offset(cx + xOffset, y),
                    size = Size(toothW, toothH),
                    cornerRadius = CornerRadius(toothH * 0.3f, toothH * 0.3f)
                )
            }
            // Zipper pull slider
            drawRoundRect(
                color = palette.accentDeep,
                topLeft = Offset(cx - toothW * 0.7f, teethBottom - step * 0.3f),
                size = Size(toothW * 1.4f, step * 0.9f),
                cornerRadius = CornerRadius(toothW * 0.35f, toothW * 0.35f)
            )
        }

        DocIconVisualKind.IMAGE -> {
            // Crisp sky & mountain landscape inside the page
            val frameLeft = left + docWidth * 0.15f
            val frameTop = top + docHeight * 0.22f
            val frameW = docWidth * 0.70f
            val frameH = docHeight * 0.35f
            drawRoundRect(
                color = Color(0xFFE0F2FE),
                topLeft = Offset(frameLeft, frameTop),
                size = Size(frameW, frameH),
                cornerRadius = CornerRadius(docWidth * 0.06f, docWidth * 0.06f)
            )
            // Sun
            drawCircle(
                color = Color(0xFFF59E0B),
                radius = frameW * 0.11f,
                center = Offset(frameLeft + frameW * 0.74f, frameTop + frameH * 0.32f)
            )
            // Mountains
            val mountain = Path().apply {
                moveTo(frameLeft + frameW * 0.06f, frameTop + frameH * 0.92f)
                lineTo(frameLeft + frameW * 0.38f, frameTop + frameH * 0.34f)
                lineTo(frameLeft + frameW * 0.62f, frameTop + frameH * 0.74f)
                lineTo(frameLeft + frameW * 0.78f, frameTop + frameH * 0.50f)
                lineTo(frameLeft + frameW * 0.94f, frameTop + frameH * 0.92f)
                close()
            }
            drawPath(path = mountain, color = palette.accent)
        }

        DocIconVisualKind.CODE -> {
            // Sleek syntax-highlighted code lines on dark card
            val bracketColor = Color(0xFFF59E0B)
            val kwColor = Color(0xFF60A5FA)
            val strColor = Color(0xFF34D399)
            drawLine(
                color = bracketColor,
                start = Offset(contentLeft, top + docHeight * 0.22f),
                end = Offset(left + docWidth * 0.45f, top + docHeight * 0.22f),
                strokeWidth = strokeW,
                cap = StrokeCap.Round
            )
            drawLine(
                color = kwColor,
                start = Offset(left + docWidth * 0.26f, top + docHeight * 0.34f),
                end = Offset(contentRight, top + docHeight * 0.34f),
                strokeWidth = strokeW,
                cap = StrokeCap.Round
            )
            drawLine(
                color = strColor,
                start = Offset(left + docWidth * 0.26f, top + docHeight * 0.46f),
                end = Offset(left + docWidth * 0.74f, top + docHeight * 0.46f),
                strokeWidth = strokeW,
                cap = StrokeCap.Round
            )
        }

        DocIconVisualKind.AUDIO -> {
            // Equalizer waveform bars
            val midY = top + docHeight * 0.38f
            val barW = docWidth * 0.08f
            val heights = listOf(0.14f, 0.26f, 0.34f, 0.22f, 0.16f)
            heights.forEachIndexed { idx, hFrac ->
                val bx = left + docWidth * (0.18f + idx * 0.14f)
                val bh = docHeight * hFrac
                drawRoundRect(
                    color = palette.accent,
                    topLeft = Offset(bx, midY - bh / 2f),
                    size = Size(barW, bh),
                    cornerRadius = CornerRadius(barW / 2f, barW / 2f)
                )
            }
        }

        DocIconVisualKind.VIDEO -> {
            // Crisp play circle & triangle
            val cx = left + docWidth * 0.48f
            val cy = top + docHeight * 0.38f
            val r = docWidth * 0.22f
            drawCircle(color = palette.accent.copy(alpha = 0.16f), radius = r, center = Offset(cx, cy))
            val play = Path().apply {
                moveTo(cx - r * 0.28f, cy - r * 0.44f)
                lineTo(cx + r * 0.50f, cy)
                lineTo(cx - r * 0.28f, cy + r * 0.44f)
                close()
            }
            drawPath(path = play, color = palette.accent)
        }

        DocIconVisualKind.FONT,
        DocIconVisualKind.MODEL3D,
        DocIconVisualKind.DATABASE,
        DocIconVisualKind.GENERIC -> {
            listOf(0.24f, 0.36f, 0.48f).forEachIndexed { idx, yFrac ->
                val endX = if (idx == 2) left + docWidth * 0.64f else contentRight
                drawLine(
                    color = if (idx == 0) palette.accent.copy(alpha = 0.72f) else lineColor,
                    start = Offset(contentLeft, top + docHeight * yFrac),
                    end = Offset(endX, top + docHeight * yFrac),
                    strokeWidth = strokeW,
                    cap = StrokeCap.Round
                )
            }
        }
    }
}

private fun paletteForExtension(ext: String, isDarkApp: Boolean): DocIconPalette {
    val lightPaperTop = Color(0xFFFFFFFF)
    val lightPaperBottom = Color(0xFFF6F4EE)
    val lightCorner = Color(0xFFE7E2D8)
    val lightBorder = Color(0xFFD9D3C7)

    val darkPaperTop = Color(0xFF2F2D29)
    val darkPaperBottom = Color(0xFF262420)
    val darkCorner = Color(0xFF3E3B36)
    val darkBorder = Color(0xFF47443E)

    val paperTop = if (isDarkApp) darkPaperTop else lightPaperTop
    val paperBottom = if (isDarkApp) darkPaperBottom else lightPaperBottom
    val corner = if (isDarkApp) darkCorner else lightCorner
    val border = if (isDarkApp) darkBorder else lightBorder

    return when (ext) {
        "pdf" -> DocIconPalette(
            kind = DocIconVisualKind.PDF,
            accent = Color(0xFFE03E2D),
            accentDeep = Color(0xFFB92618),
            sheetTop = paperTop,
            sheetBottom = paperBottom,
            cornerFold = corner,
            border = border,
            tagText = "PDF",
            darkSheet = isDarkApp
        )
        "doc", "docx", "docm", "dotx", "dotm", "odt", "rtf" -> DocIconPalette(
            kind = DocIconVisualKind.WORD,
            accent = Color(0xFF2B6CB0),
            accentDeep = Color(0xFF1A4B8C),
            sheetTop = paperTop,
            sheetBottom = paperBottom,
            cornerFold = corner,
            border = border,
            tagText = ext.uppercase().take(4),
            darkSheet = isDarkApp
        )
        "xls", "xlsx", "xlsm", "csv", "tsv", "ods" -> DocIconPalette(
            kind = DocIconVisualKind.SHEET,
            accent = Color(0xFF16824A),
            accentDeep = Color(0xFF0E6035),
            sheetTop = paperTop,
            sheetBottom = paperBottom,
            cornerFold = corner,
            border = border,
            tagText = ext.uppercase().take(4),
            darkSheet = isDarkApp
        )
        "ppt", "pptx", "odp" -> DocIconPalette(
            kind = DocIconVisualKind.SLIDE,
            accent = Color(0xFFD9532F),
            accentDeep = Color(0xFFB03A1B),
            sheetTop = paperTop,
            sheetBottom = paperBottom,
            cornerFold = corner,
            border = border,
            tagText = ext.uppercase().take(4),
            darkSheet = isDarkApp
        )
        "md", "markdown", "mdx" -> DocIconPalette(
            kind = DocIconVisualKind.MARKDOWN,
            accent = Color(0xFFCC785C),
            accentDeep = Color(0xFFA9583E),
            sheetTop = paperTop,
            sheetBottom = paperBottom,
            cornerFold = corner,
            border = border,
            tagText = "MD",
            darkSheet = isDarkApp
        )
        "txt", "log", "ini", "conf", "env" -> DocIconPalette(
            kind = DocIconVisualKind.TEXT,
            accent = Color(0xFF64748B),
            accentDeep = Color(0xFF475569),
            sheetTop = paperTop,
            sheetBottom = paperBottom,
            cornerFold = corner,
            border = border,
            tagText = ext.uppercase().take(4).ifEmpty { "TXT" },
            darkSheet = isDarkApp
        )
        "zip", "rar", "7z", "tar", "gz", "bz2", "xz", "cbz", "jar", "apk", "aab" -> DocIconPalette(
            kind = DocIconVisualKind.ARCHIVE,
            accent = Color(0xFFC27A2C),
            accentDeep = Color(0xFF975A18),
            sheetTop = if (isDarkApp) Color(0xFF332D24) else Color(0xFFFFFAF0),
            sheetBottom = if (isDarkApp) Color(0xFF28231B) else Color(0xFFF6ECDC),
            cornerFold = if (isDarkApp) Color(0xFF453D30) else Color(0xFFEAD9BF),
            border = if (isDarkApp) Color(0xFF524737) else Color(0xFFDCC7A7),
            tagText = ext.uppercase().take(4),
            darkSheet = isDarkApp
        )
        "png", "jpg", "jpeg", "webp", "gif", "bmp", "svg", "heic", "ico" -> DocIconPalette(
            kind = DocIconVisualKind.IMAGE,
            accent = Color(0xFF2563EB),
            accentDeep = Color(0xFF1D4ED8),
            sheetTop = paperTop,
            sheetBottom = paperBottom,
            cornerFold = corner,
            border = border,
            tagText = ext.uppercase().take(4),
            darkSheet = isDarkApp
        )
        "kt", "java", "py", "js", "ts", "tsx", "jsx", "json", "xml", "html", "htm", "css", "c", "cpp", "h", "sql", "yaml", "yml", "sh", "rs", "go" -> DocIconPalette(
            kind = DocIconVisualKind.CODE,
            accent = Color(0xFF7C3AED),
            accentDeep = Color(0xFF5B21B6),
            sheetTop = Color(0xFF272B36),
            sheetBottom = Color(0xFF1C2029),
            cornerFold = Color(0xFF363C4B),
            border = Color(0xFF3E4556),
            tagText = ext.uppercase().take(4),
            darkSheet = true
        )
        "mp3", "wav", "m4a", "ogg", "flac", "aac" -> DocIconPalette(
            kind = DocIconVisualKind.AUDIO,
            accent = Color(0xFF8B5CF6),
            accentDeep = Color(0xFF6D28D9),
            sheetTop = paperTop,
            sheetBottom = paperBottom,
            cornerFold = corner,
            border = border,
            tagText = ext.uppercase().take(4),
            darkSheet = isDarkApp
        )
        "mp4", "mkv", "webm", "mov", "avi" -> DocIconPalette(
            kind = DocIconVisualKind.VIDEO,
            accent = Color(0xFFE11D48),
            accentDeep = Color(0xFFBE123C),
            sheetTop = paperTop,
            sheetBottom = paperBottom,
            cornerFold = corner,
            border = border,
            tagText = ext.uppercase().take(4),
            darkSheet = isDarkApp
        )
        "ttf", "otf", "woff", "woff2" -> DocIconPalette(
            kind = DocIconVisualKind.FONT,
            accent = Color(0xFF0D9488),
            accentDeep = Color(0xFF0F766E),
            sheetTop = paperTop,
            sheetBottom = paperBottom,
            cornerFold = corner,
            border = border,
            tagText = ext.uppercase().take(4),
            darkSheet = isDarkApp
        )
        "sqlite", "db", "sqlite3" -> DocIconPalette(
            kind = DocIconVisualKind.DATABASE,
            accent = Color(0xFF0284C7),
            accentDeep = Color(0xFF0369A1),
            sheetTop = paperTop,
            sheetBottom = paperBottom,
            cornerFold = corner,
            border = border,
            tagText = "DB",
            darkSheet = isDarkApp
        )
        "obj", "stl", "glb", "gltf" -> DocIconPalette(
            kind = DocIconVisualKind.MODEL3D,
            accent = Color(0xFF059669),
            accentDeep = Color(0xFF047857),
            sheetTop = paperTop,
            sheetBottom = paperBottom,
            cornerFold = corner,
            border = border,
            tagText = ext.uppercase().take(4),
            darkSheet = isDarkApp
        )
        else -> DocIconPalette(
            kind = DocIconVisualKind.GENERIC,
            accent = Color(0xFFCC785C),
            accentDeep = Color(0xFFA9583E),
            sheetTop = paperTop,
            sheetBottom = paperBottom,
            cornerFold = corner,
            border = border,
            tagText = ext.uppercase().take(4).ifEmpty { "FILE" },
            darkSheet = isDarkApp
        )
    }
}
