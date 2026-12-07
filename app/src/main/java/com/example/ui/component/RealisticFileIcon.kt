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
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.ClaudeOnyx
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private enum class DocIconVisualKind {
    ADOBE_PDF,
    ADOBE_PSD,
    ADOBE_AI,
    RAW_DNG,
    WORD,
    SHEET,
    SLIDE,
    OFFICE_MAIL,
    MARKDOWN,
    TEXT,
    ARCHIVE,
    APK,
    IMAGE,
    CODE,
    AUDIO,
    VIDEO,
    FONT,
    MODEL3D,
    DATABASE,
    BOOK,
    GENERIC
}

fun resolveFileIconFamily(extension: String): String = when (extension.lowercase().trim().removePrefix(".")) {
    "pdf" -> "ADOBE_PDF"
    "psd", "psb" -> "ADOBE_PSD"
    "ai", "eps", "ps" -> "ADOBE_AI"
    "dng" -> "RAW_DNG"
    "doc", "docx", "docm", "dotx", "dotm", "odt", "rtf", "wps" -> "MS_WORD"
    "xls", "xlsx", "xlsm", "xlsb", "xltx", "xltm", "ods", "csv", "tsv" -> "MS_EXCEL"
    "ppt", "pptx", "pptm", "ppsx", "potx", "potm", "odp" -> "MS_POWERPOINT"
    "msg", "eml", "vsd", "vsdx", "mpp" -> "MS_OFFICE_OTHER"
    "apk", "aab", "apks", "xapk" -> "APK"
    "zip", "rar", "7z", "tar", "gz", "bz2", "xz", "cbz", "cbr", "jar", "tgz" -> "ARCHIVE"
    "png", "jpg", "jpeg", "webp", "gif", "bmp", "svg", "heic", "heif", "ico", "avif" -> "IMAGE"
    "mp3", "wav", "m4a", "ogg", "flac", "aac", "opus", "wma", "amr", "mid", "midi" -> "AUDIO"
    "mp4", "mkv", "webm", "mov", "avi", "3gp", "m4v", "flv" -> "VIDEO"
    else -> "OTHER"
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
 * Google Files-inspired dog-ear document icon rendered with crisp vector geometry,
 * Google Material category accents matching the Library tiles, and format-authentic badges.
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
            val fold = docWidth * 0.27f
            val cornerR = docWidth * 0.14f

            // Subtle elevation shadow
            val shadowPath = buildDogEarPagePath(
                left = left,
                top = top + h * 0.032f,
                right = right,
                bottom = bottom + h * 0.032f,
                fold = fold,
                radius = cornerR
            )
            drawPath(
                path = shadowPath,
                color = if (isDarkApp) Color.Black.copy(alpha = 0.42f) else Color(0xFF1F2937).copy(alpha = 0.10f)
            )

            // Main folded paper sheet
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
                style = Stroke(width = (w * 0.022f).coerceAtLeast(0.9f))
            )

            // Crisp top-edge highlight
            drawLine(
                color = if (palette.darkSheet) Color.White.copy(alpha = 0.09f) else Color.White.copy(alpha = 0.9f),
                start = Offset(left + cornerR, top + w * 0.014f),
                end = Offset(right - fold - w * 0.01f, top + w * 0.014f),
                strokeWidth = (w * 0.016f).coerceAtLeast(0.6f),
                cap = StrokeCap.Round
            )

            // Soft crease shadow beneath dog-ear fold
            val creaseShadow = Path().apply {
                moveTo(right - fold, top)
                lineTo(right, top + fold)
                lineTo(right - fold + w * 0.015f, top + fold + h * 0.042f)
                close()
            }
            drawPath(
                path = creaseShadow,
                color = Color.Black.copy(alpha = if (palette.darkSheet) 0.24f else 0.06f)
            )

            // Top-right folded corner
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
                color = palette.border.copy(alpha = 0.65f),
                style = Stroke(width = (w * 0.016f).coerceAtLeast(0.75f), join = StrokeJoin.Round)
            )

            // Interior format-authentic vector glyph (MS Office, Adobe, or Google Files)
            drawInteriorArtwork(
                palette = palette,
                left = left,
                top = top,
                docWidth = docWidth,
                docHeight = docHeight,
                textMeasurer = textMeasurer
            )

            // Clean rounded extension badge at bottom of document sheet
            if (palette.tagText.isNotEmpty() && docHeight >= 22f) {
                val pillHeight = docHeight * 0.26f
                val pillTop = bottom - pillHeight - docHeight * 0.085f
                val pillLeft = left + docWidth * 0.11f
                val pillWidth = docWidth * 0.78f
                val pillRadius = CornerRadius(pillHeight * 0.34f, pillHeight * 0.34f)

                drawRoundRect(
                    brush = Brush.horizontalGradient(listOf(palette.accent, palette.accentDeep)),
                    topLeft = Offset(pillLeft, pillTop),
                    size = Size(pillWidth, pillHeight),
                    cornerRadius = pillRadius
                )

                val fontSizePx = (pillHeight * 0.56f).coerceIn(6f, 21f)
                val fontSizeSp = fontSizePx.toSp()
                val layoutResult = textMeasurer.measure(
                    text = palette.tagText,
                    style = TextStyle(
                        color = Color.White,
                        fontSize = fontSizeSp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.SansSerif,
                        letterSpacing = 0.25.sp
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
    textMeasurer: TextMeasurer
) {
    val strokeW = (docWidth * 0.056f).coerceAtLeast(1.1f)
    val badgeSize = docWidth * 0.52f
    val badgeLeft = left + (docWidth - badgeSize) / 2f
    val badgeTop = top + docHeight * 0.14f
    val badgeCorner = CornerRadius(badgeSize * 0.26f, badgeSize * 0.26f)
    val bCx = badgeLeft + badgeSize / 2f
    val bCy = badgeTop + badgeSize / 2f

    fun DrawScope.drawCenteredGoogleBadge() {
        drawRoundRect(
            brush = Brush.linearGradient(listOf(palette.accent, palette.accentDeep)),
            topLeft = Offset(badgeLeft, badgeTop),
            size = Size(badgeSize, badgeSize),
            cornerRadius = badgeCorner
        )
    }

    fun DrawScope.drawCenteredMonogram(
        letter: String,
        cx: Float,
        cy: Float,
        tileSize: Float,
        textColor: Color = Color.White,
        scaleFactor: Float = 0.56f
    ) {
        if (tileSize < 6f) return
        val fontPx = (tileSize * scaleFactor).coerceIn(5.5f, 28f)
        val measured = textMeasurer.measure(
            text = letter,
            style = TextStyle(
                color = textColor,
                fontSize = fontPx.toSp(),
                fontWeight = FontWeight.ExtraBold,
                fontFamily = FontFamily.SansSerif
            ),
            maxLines = 1,
            softWrap = false
        )
        drawText(
            textLayoutResult = measured,
            topLeft = Offset(cx - measured.size.width / 2f, cy - measured.size.height / 2f)
        )
    }

    when (palette.kind) {
        DocIconVisualKind.ADOBE_PDF -> {
            // Adobe Acrobat crimson tile with crisp white trefoil ribbon mark
            drawCenteredGoogleBadge()
            val r = badgeSize * 0.27f
            val pdfRibbon = Path().apply {
                moveTo(bCx, bCy - r * 1.05f)
                cubicTo(bCx + r * 0.55f, bCy - r * 0.15f, bCx + r * 1.05f, bCy + r * 0.65f, bCx + r * 0.85f, bCy + r * 0.78f)
                cubicTo(bCx + r * 0.25f, bCy + r * 0.35f, bCx - r * 0.55f, bCy + r * 0.45f, bCx - r * 0.88f, bCy + r * 0.72f)
                cubicTo(bCx - r * 0.92f, bCy + r * 0.20f, bCx - r * 0.28f, bCy - r * 0.30f, bCx, bCy - r * 1.05f)
            }
            drawPath(
                path = pdfRibbon,
                color = Color.White,
                style = Stroke(width = (badgeSize * 0.105f).coerceAtLeast(1.2f), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }

        DocIconVisualKind.ADOBE_PSD -> {
            // Official Adobe Photoshop dark navy tile with sky-blue #31A8FF "Ps" monogram
            val tileCorner = CornerRadius(badgeSize * 0.22f, badgeSize * 0.22f)
            drawRoundRect(
                brush = Brush.linearGradient(listOf(Color(0xFF001E36), Color(0xFF001222))),
                topLeft = Offset(badgeLeft, badgeTop),
                size = Size(badgeSize, badgeSize),
                cornerRadius = tileCorner
            )
            drawRoundRect(
                color = Color(0xFF31A8FF).copy(alpha = 0.7f),
                topLeft = Offset(badgeLeft, badgeTop),
                size = Size(badgeSize, badgeSize),
                cornerRadius = tileCorner,
                style = Stroke(width = (badgeSize * 0.06f).coerceAtLeast(0.8f))
            )
            drawCenteredMonogram("Ps", bCx, bCy, badgeSize, textColor = Color(0xFF31A8FF), scaleFactor = 0.46f)
        }

        DocIconVisualKind.ADOBE_AI -> {
            // Official Adobe Illustrator dark brown tile with amber #FF9A00 "Ai" monogram
            val tileCorner = CornerRadius(badgeSize * 0.22f, badgeSize * 0.22f)
            drawRoundRect(
                brush = Brush.linearGradient(listOf(Color(0xFF330000), Color(0xFF1F0000))),
                topLeft = Offset(badgeLeft, badgeTop),
                size = Size(badgeSize, badgeSize),
                cornerRadius = tileCorner
            )
            drawRoundRect(
                color = Color(0xFFFF9A00).copy(alpha = 0.75f),
                topLeft = Offset(badgeLeft, badgeTop),
                size = Size(badgeSize, badgeSize),
                cornerRadius = tileCorner,
                style = Stroke(width = (badgeSize * 0.06f).coerceAtLeast(0.8f))
            )
            drawCenteredMonogram("Ai", bCx, bCy, badgeSize, textColor = Color(0xFFFF9A00), scaleFactor = 0.46f)
        }

        DocIconVisualKind.RAW_DNG -> {
            // Camera RAW / Adobe DNG lens aperture ring icon
            drawCenteredGoogleBadge()
            val lensR = badgeSize * 0.28f
            drawCircle(
                color = Color.White,
                radius = lensR,
                center = Offset(bCx, bCy),
                style = Stroke(width = (badgeSize * 0.09f).coerceAtLeast(1.1f))
            )
            drawCircle(
                color = Color.White,
                radius = lensR * 0.42f,
                center = Offset(bCx, bCy)
            )
        }

        DocIconVisualKind.WORD -> {
            // Authentic Microsoft Word: layered document panel + overlapping royal-blue "W" badge
            val panelW = docWidth * 0.48f
            val panelH = docHeight * 0.38f
            val panelLeft = left + docWidth * 0.34f
            val panelTop = top + docHeight * 0.14f
            drawRoundRect(
                brush = Brush.verticalGradient(listOf(Color(0xFF41A5EE), Color(0xFF2B7CD3))),
                topLeft = Offset(panelLeft, panelTop),
                size = Size(panelW, panelH),
                cornerRadius = CornerRadius(panelW * 0.18f, panelW * 0.18f)
            )
            val stripeLeft = panelLeft + panelW * 0.26f
            val stripeRight = panelLeft + panelW * 0.82f
            val stripeStroke = (panelH * 0.09f).coerceAtLeast(0.9f)
            listOf(0.28f, 0.50f, 0.72f).forEach { yF ->
                drawLine(
                    color = Color.White.copy(alpha = 0.88f),
                    start = Offset(stripeLeft, panelTop + panelH * yF),
                    end = Offset(stripeRight, panelTop + panelH * yF),
                    strokeWidth = stripeStroke,
                    cap = StrokeCap.Round
                )
            }
            val tileSize = docWidth * 0.38f
            val tileLeft = left + docWidth * 0.16f
            val tileTop = panelTop + (panelH - tileSize) / 2f
            drawRoundRect(
                brush = Brush.linearGradient(listOf(Color(0xFF185ABD), Color(0xFF103F91))),
                topLeft = Offset(tileLeft, tileTop),
                size = Size(tileSize, tileSize),
                cornerRadius = CornerRadius(tileSize * 0.22f, tileSize * 0.22f)
            )
            drawCenteredMonogram("W", tileLeft + tileSize / 2f, tileTop + tileSize / 2f, tileSize)
        }

        DocIconVisualKind.SHEET -> {
            // Authentic Microsoft Excel: grid sheet card + overlapping forest-green "X" badge
            val panelW = docWidth * 0.48f
            val panelH = docHeight * 0.38f
            val panelLeft = left + docWidth * 0.34f
            val panelTop = top + docHeight * 0.14f
            drawRoundRect(
                brush = Brush.verticalGradient(listOf(Color(0xFF33C481), Color(0xFF21A366))),
                topLeft = Offset(panelLeft, panelTop),
                size = Size(panelW, panelH),
                cornerRadius = CornerRadius(panelW * 0.18f, panelW * 0.18f)
            )
            val lineS = (panelH * 0.07f).coerceAtLeast(0.8f)
            drawLine(
                color = Color.White.copy(alpha = 0.75f),
                start = Offset(panelLeft + panelW * 0.56f, panelTop + panelH * 0.14f),
                end = Offset(panelLeft + panelW * 0.56f, panelTop + panelH * 0.86f),
                strokeWidth = lineS
            )
            listOf(0.38f, 0.64f).forEach { yF ->
                drawLine(
                    color = Color.White.copy(alpha = 0.75f),
                    start = Offset(panelLeft + panelW * 0.22f, panelTop + panelH * yF),
                    end = Offset(panelLeft + panelW * 0.86f, panelTop + panelH * yF),
                    strokeWidth = lineS
                )
            }
            val tileSize = docWidth * 0.38f
            val tileLeft = left + docWidth * 0.16f
            val tileTop = panelTop + (panelH - tileSize) / 2f
            drawRoundRect(
                brush = Brush.linearGradient(listOf(Color(0xFF107C41), Color(0xFF0B5A30))),
                topLeft = Offset(tileLeft, tileTop),
                size = Size(tileSize, tileSize),
                cornerRadius = CornerRadius(tileSize * 0.22f, tileSize * 0.22f)
            )
            drawCenteredMonogram("X", tileLeft + tileSize / 2f, tileTop + tileSize / 2f, tileSize)
        }

        DocIconVisualKind.SLIDE -> {
            // Authentic Microsoft PowerPoint: circular pie chart + overlapping vermilion "P" badge
            val circleR = docWidth * 0.23f
            val cCenter = Offset(left + docWidth * 0.57f, top + docHeight * 0.33f)
            drawCircle(
                color = Color(0xFFFF8F6B),
                radius = circleR,
                center = cCenter
            )
            drawArc(
                color = Color(0xFFD24726),
                startAngle = -90f,
                sweepAngle = 115f,
                useCenter = true,
                topLeft = Offset(cCenter.x - circleR, cCenter.y - circleR),
                size = Size(circleR * 2f, circleR * 2f)
            )
            val tileSize = docWidth * 0.38f
            val tileLeft = left + docWidth * 0.16f
            val tileTop = cCenter.y - tileSize / 2f
            drawRoundRect(
                brush = Brush.linearGradient(listOf(Color(0xFFC43E1C), Color(0xFF9E2F14))),
                topLeft = Offset(tileLeft, tileTop),
                size = Size(tileSize, tileSize),
                cornerRadius = CornerRadius(tileSize * 0.22f, tileSize * 0.22f)
            )
            drawCenteredMonogram("P", tileLeft + tileSize / 2f, tileTop + tileSize / 2f, tileSize)
        }

        DocIconVisualKind.OFFICE_MAIL -> {
            // Microsoft Outlook / Visio / Project badge
            drawCenteredGoogleBadge()
            val label = when {
                palette.tagText.startsWith("V") -> "V"
                palette.tagText == "MPP" -> "P"
                else -> "O"
            }
            drawCenteredMonogram(label, bCx, bCy, badgeSize, scaleFactor = 0.54f)
        }

        DocIconVisualKind.MARKDOWN -> {
            // Claude-accented Markdown emblem: heading bar + ruled lines + terracotta quote accent
            drawCenteredGoogleBadge()
            val barStroke = (badgeSize * 0.11f).coerceAtLeast(1.2f)
            val mLeft = bCx - badgeSize * 0.28f
            val mRight = bCx + badgeSize * 0.28f
            val mTop = bCy - badgeSize * 0.22f
            val mBot = bCy + badgeSize * 0.22f
            val mPath = Path().apply {
                moveTo(mLeft, mBot)
                lineTo(mLeft, mTop)
                lineTo(bCx, bCy + badgeSize * 0.04f)
                lineTo(mRight, mTop)
                lineTo(mRight, mBot)
            }
            drawPath(
                path = mPath,
                color = Color.White,
                style = Stroke(width = barStroke, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }

        DocIconVisualKind.TEXT -> {
            // Google Files neutral slate text document bars
            val lineColor = if (palette.darkSheet) Color.White.copy(alpha = 0.26f) else Color(0xFFDADCE0)
            val cLeft = left + docWidth * 0.16f
            val cRight = left + docWidth * 0.84f
            listOf(0.24f, 0.34f, 0.44f, 0.54f).forEachIndexed { idx, yFrac ->
                val endX = if (idx == 3) left + docWidth * 0.58f else cRight
                drawLine(
                    color = if (idx == 0) palette.accent else lineColor,
                    start = Offset(cLeft, top + docHeight * yFrac),
                    end = Offset(endX, top + docHeight * yFrac),
                    strokeWidth = strokeW * 0.92f,
                    cap = StrokeCap.Round
                )
            }
        }

        DocIconVisualKind.ARCHIVE -> {
            // Matches Dashboard Archives tile (#8D6E4E): 3 centered horizontal white dashes stacked vertically
            drawCenteredGoogleBadge()
            val dashW = badgeSize * 0.34f
            val dashH = (badgeSize * 0.115f).coerceAtLeast(1.4f)
            listOf(-badgeSize * 0.20f, 0f, badgeSize * 0.20f).forEach { dy ->
                drawRoundRect(
                    color = Color.White,
                    topLeft = Offset(bCx - dashW / 2f, bCy + dy - dashH / 2f),
                    size = Size(dashW, dashH),
                    cornerRadius = CornerRadius(dashH * 0.3f, dashH * 0.3f)
                )
            }
        }

        DocIconVisualKind.APK -> {
            // Matches Dashboard APKs tile (#2EA44F): crisp Android dome head + 2 antennae + 2 eyes
            drawCenteredGoogleBadge()
            val domeW = badgeSize * 0.62f
            val domeH = badgeSize * 0.32f
            val domeLeft = bCx - domeW / 2f
            val domeTop = bCy - badgeSize * 0.08f
            val antStroke = (badgeSize * 0.068f).coerceAtLeast(1.1f)
            drawLine(
                color = Color.White,
                start = Offset(bCx - domeW * 0.24f, domeTop + domeH * 0.14f),
                end = Offset(bCx - domeW * 0.40f, domeTop - domeH * 0.38f),
                strokeWidth = antStroke,
                cap = StrokeCap.Round
            )
            drawLine(
                color = Color.White,
                start = Offset(bCx + domeW * 0.24f, domeTop + domeH * 0.14f),
                end = Offset(bCx + domeW * 0.40f, domeTop - domeH * 0.38f),
                strokeWidth = antStroke,
                cap = StrokeCap.Round
            )
            drawArc(
                color = Color.White,
                startAngle = 180f,
                sweepAngle = 180f,
                useCenter = true,
                topLeft = Offset(domeLeft, domeTop),
                size = Size(domeW, domeH * 1.85f)
            )
            val eyeR = badgeSize * 0.045f
            val eyeY = domeTop + domeH * 0.56f
            drawCircle(color = palette.accent, radius = eyeR, center = Offset(bCx - domeW * 0.20f, eyeY))
            drawCircle(color = palette.accent, radius = eyeR, center = Offset(bCx + domeW * 0.20f, eyeY))
        }

        DocIconVisualKind.IMAGE -> {
            // Matches Dashboard Photos tile (#1A73E8): crisp two-peak mountain silhouette + sun dot
            drawCenteredGoogleBadge()
            val baseY = bCy + badgeSize * 0.22f
            val mLeft = bCx - badgeSize * 0.30f
            val mRight = bCx + badgeSize * 0.30f
            val mountainPath = Path().apply {
                moveTo(mLeft, baseY)
                lineTo(bCx - badgeSize * 0.08f, bCy - badgeSize * 0.10f)
                lineTo(bCx + badgeSize * 0.06f, bCy + badgeSize * 0.08f)
                lineTo(bCx + badgeSize * 0.15f, bCy - badgeSize * 0.02f)
                lineTo(mRight, baseY)
                close()
            }
            drawPath(mountainPath, Color.White)
            drawCircle(
                color = Color.White,
                radius = badgeSize * 0.068f,
                center = Offset(bCx + badgeSize * 0.17f, bCy - badgeSize * 0.16f)
            )
        }

        DocIconVisualKind.CODE -> {
            // Google Dev crisp white angle brackets < >
            val cStroke = (badgeSize * 0.105f).coerceAtLeast(1.2f)
            val codeCx = left + docWidth * 0.48f
            val codeCy = top + docHeight * 0.38f
            val spanX = docWidth * 0.26f
            val spanY = docHeight * 0.12f
            val leftBracket = Path().apply {
                moveTo(codeCx - spanX * 0.35f, codeCy - spanY)
                lineTo(codeCx - spanX, codeCy)
                lineTo(codeCx - spanX * 0.35f, codeCy + spanY)
            }
            val rightBracket = Path().apply {
                moveTo(codeCx + spanX * 0.35f, codeCy - spanY)
                lineTo(codeCx + spanX, codeCy)
                moveTo(codeCx + spanX * 0.35f, codeCy + spanY)
                lineTo(codeCx + spanX, codeCy)
            }
            drawPath(leftBracket, Color(0xFF8AB4F8), style = Stroke(width = cStroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawPath(rightBracket, Color(0xFF81C995), style = Stroke(width = cStroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawLine(
                color = Color(0xFFFDD663),
                start = Offset(codeCx + spanX * 0.14f, codeCy - spanY * 1.05f),
                end = Offset(codeCx - spanX * 0.14f, codeCy + spanY * 1.05f),
                strokeWidth = cStroke * 0.9f,
                cap = StrokeCap.Round
            )
        }

        DocIconVisualKind.AUDIO -> {
            // Matches Dashboard Audio tile (#E86C3A): crisp single eighth music note
            drawCenteredGoogleBadge()
            val stemX = bCx + badgeSize * 0.03f
            val headR = badgeSize * 0.12f
            val headCy = bCy + badgeSize * 0.15f
            val topY = bCy - badgeSize * 0.22f
            val noteStroke = (badgeSize * 0.105f).coerceAtLeast(1.3f)
            drawCircle(
                color = Color.White,
                radius = headR,
                center = Offset(stemX - headR * 0.68f, headCy)
            )
            drawLine(
                color = Color.White,
                start = Offset(stemX, headCy),
                end = Offset(stemX, topY),
                strokeWidth = noteStroke,
                cap = StrokeCap.Round
            )
            drawLine(
                color = Color.White,
                start = Offset(stemX, topY),
                end = Offset(stemX + badgeSize * 0.17f, topY + badgeSize * 0.08f),
                strokeWidth = noteStroke * 1.1f,
                cap = StrokeCap.Round
            )
        }

        DocIconVisualKind.VIDEO -> {
            // Matches Dashboard Videos tile (#651FFF): crisp white camcorder body + right lens cone
            drawCenteredGoogleBadge()
            val bodyW = badgeSize * 0.40f
            val bodyH = badgeSize * 0.34f
            val bodyLeft = bCx - badgeSize * 0.29f
            val bodyTop = bCy - bodyH / 2f
            drawRoundRect(
                color = Color.White,
                topLeft = Offset(bodyLeft, bodyTop),
                size = Size(bodyW, bodyH),
                cornerRadius = CornerRadius(badgeSize * 0.07f, badgeSize * 0.07f)
            )
            val lensPath = Path().apply {
                moveTo(bodyLeft + bodyW + badgeSize * 0.02f, bCy - bodyH * 0.18f)
                lineTo(bodyLeft + bodyW + badgeSize * 0.20f, bCy - bodyH * 0.44f)
                lineTo(bodyLeft + bodyW + badgeSize * 0.20f, bCy + bodyH * 0.44f)
                lineTo(bodyLeft + bodyW + badgeSize * 0.02f, bCy + bodyH * 0.18f)
                close()
            }
            drawPath(lensPath, Color.White)
        }

        DocIconVisualKind.FONT -> {
            // Google Fonts Teal badge with crisp typographic "A" chevron
            drawCenteredGoogleBadge()
            val fStroke = (badgeSize * 0.10f).coerceAtLeast(1.2f)
            val r = badgeSize * 0.24f
            drawLine(Color.White, Offset(bCx, bCy - r), Offset(bCx - r * 0.85f, bCy + r), strokeWidth = fStroke, cap = StrokeCap.Round)
            drawLine(Color.White, Offset(bCx, bCy - r), Offset(bCx + r * 0.85f, bCy + r), strokeWidth = fStroke, cap = StrokeCap.Round)
            drawLine(Color.White, Offset(bCx - r * 0.5f, bCy + r * 0.26f), Offset(bCx + r * 0.5f, bCy + r * 0.26f), strokeWidth = fStroke * 0.9f, cap = StrokeCap.Round)
        }

        DocIconVisualKind.DATABASE -> {
            // Google Cloud Blue database disc stack
            drawCenteredGoogleBadge()
            val dW = badgeSize * 0.52f
            val dH = badgeSize * 0.15f
            listOf(-badgeSize * 0.17f, 0f, badgeSize * 0.17f).forEach { dy ->
                drawRoundRect(
                    color = Color.White,
                    topLeft = Offset(bCx - dW / 2f, bCy + dy - dH / 2f),
                    size = Size(dW, dH),
                    cornerRadius = CornerRadius(dH / 2f, dH / 2f)
                )
            }
        }

        DocIconVisualKind.MODEL3D -> {
            // Isometric 3D cube inside purple badge
            drawCenteredGoogleBadge()
            val cStroke = (badgeSize * 0.085f).coerceAtLeast(1.0f)
            val r = badgeSize * 0.27f
            val pts = (0 until 6).map { idx ->
                val a = (idx * 60.0 - 90.0) * PI / 180.0
                Offset(bCx + (cos(a) * r).toFloat(), bCy + (sin(a) * r).toFloat())
            }
            val hex = Path().apply {
                moveTo(pts[0].x, pts[0].y)
                pts.drop(1).forEach { lineTo(it.x, it.y) }
                close()
            }
            drawPath(hex, Color.White, style = Stroke(width = cStroke, join = StrokeJoin.Round))
            listOf(1, 3, 5).forEach { i ->
                drawLine(Color.White, Offset(bCx, bCy), pts[i], strokeWidth = cStroke * 0.85f, cap = StrokeCap.Round)
            }
        }

        DocIconVisualKind.BOOK -> {
            // Open book silhouette for EPUB/e-book files
            drawCenteredGoogleBadge()
            val bStroke = (badgeSize * 0.09f).coerceAtLeast(1.1f)
            val wHalf = badgeSize * 0.29f
            val hHalf = badgeSize * 0.20f
            val bookPath = Path().apply {
                moveTo(bCx, bCy - hHalf * 0.7f)
                quadraticBezierTo(bCx - wHalf * 0.5f, bCy - hHalf, bCx - wHalf, bCy - hHalf * 0.7f)
                lineTo(bCx - wHalf, bCy + hHalf)
                quadraticBezierTo(bCx - wHalf * 0.5f, bCy + hHalf * 0.7f, bCx, bCy + hHalf)
                quadraticBezierTo(bCx + wHalf * 0.5f, bCy + hHalf * 0.7f, bCx + wHalf, bCy + hHalf)
                lineTo(bCx + wHalf, bCy - hHalf * 0.7f)
                quadraticBezierTo(bCx + wHalf * 0.5f, bCy - hHalf, bCx, bCy - hHalf * 0.7f)
                close()
            }
            drawPath(bookPath, Color.White, style = Stroke(width = bStroke, join = StrokeJoin.Round))
            drawLine(Color.White, Offset(bCx, bCy - hHalf * 0.65f), Offset(bCx, bCy + hHalf * 0.95f), strokeWidth = bStroke * 0.85f)
        }

        DocIconVisualKind.GENERIC -> {
            val lineColor = if (palette.darkSheet) Color.White.copy(alpha = 0.26f) else Color(0xFFDADCE0)
            val cLeft = left + docWidth * 0.16f
            val cRight = left + docWidth * 0.84f
            listOf(0.24f, 0.36f, 0.48f).forEachIndexed { idx, yFrac ->
                val endX = if (idx == 2) left + docWidth * 0.64f else cRight
                drawLine(
                    color = if (idx == 0) palette.accent.copy(alpha = 0.82f) else lineColor,
                    start = Offset(cLeft, top + docHeight * yFrac),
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
    val lightPaperBottom = Color(0xFFF8F9FA)
    val lightCorner = Color(0xFFE8EAED)
    val lightBorder = Color(0xFFDADCE0)

    val darkPaperTop = Color(0xFF2F2D2A)
    val darkPaperBottom = Color(0xFF252320)
    val darkCorner = Color(0xFF3F3C37)
    val darkBorder = Color(0xFF49453F)

    val paperTop = if (isDarkApp) darkPaperTop else lightPaperTop
    val paperBottom = if (isDarkApp) darkPaperBottom else lightPaperBottom
    val corner = if (isDarkApp) darkCorner else lightCorner
    val border = if (isDarkApp) darkBorder else lightBorder

    return when (ext) {
        "pdf" -> DocIconPalette(
            kind = DocIconVisualKind.ADOBE_PDF,
            accent = Color(0xFFE5252A),
            accentDeep = Color(0xFFB71C1C),
            sheetTop = paperTop,
            sheetBottom = paperBottom,
            cornerFold = corner,
            border = border,
            tagText = "PDF",
            darkSheet = isDarkApp
        )
        "psd", "psb" -> DocIconPalette(
            kind = DocIconVisualKind.ADOBE_PSD,
            accent = Color(0xFF31A8FF),
            accentDeep = Color(0xFF0077C8),
            sheetTop = paperTop,
            sheetBottom = paperBottom,
            cornerFold = corner,
            border = border,
            tagText = ext.uppercase().take(4),
            darkSheet = isDarkApp
        )
        "ai", "eps", "ps" -> DocIconPalette(
            kind = DocIconVisualKind.ADOBE_AI,
            accent = Color(0xFFFF9A00),
            accentDeep = Color(0xFFE07A00),
            sheetTop = paperTop,
            sheetBottom = paperBottom,
            cornerFold = corner,
            border = border,
            tagText = ext.uppercase().take(4),
            darkSheet = isDarkApp
        )
        "dng" -> DocIconPalette(
            kind = DocIconVisualKind.RAW_DNG,
            accent = Color(0xFF0288D1),
            accentDeep = Color(0xFF01579B),
            sheetTop = paperTop,
            sheetBottom = paperBottom,
            cornerFold = corner,
            border = border,
            tagText = "DNG",
            darkSheet = isDarkApp
        )
        "doc", "docx", "docm", "dotx", "dotm", "odt", "rtf", "wps" -> DocIconPalette(
            kind = DocIconVisualKind.WORD,
            accent = Color(0xFF185ABD),
            accentDeep = Color(0xFF103F91),
            sheetTop = paperTop,
            sheetBottom = paperBottom,
            cornerFold = corner,
            border = border,
            tagText = ext.uppercase().take(4),
            darkSheet = isDarkApp
        )
        "xls", "xlsx", "xlsm", "xlsb", "xltx", "xltm", "csv", "tsv", "ods" -> DocIconPalette(
            kind = DocIconVisualKind.SHEET,
            accent = Color(0xFF107C41),
            accentDeep = Color(0xFF0B5A30),
            sheetTop = paperTop,
            sheetBottom = paperBottom,
            cornerFold = corner,
            border = border,
            tagText = ext.uppercase().take(4),
            darkSheet = isDarkApp
        )
        "ppt", "pptx", "pptm", "ppsx", "potx", "potm", "odp" -> DocIconPalette(
            kind = DocIconVisualKind.SLIDE,
            accent = Color(0xFFC43E1C),
            accentDeep = Color(0xFF9E2F14),
            sheetTop = paperTop,
            sheetBottom = paperBottom,
            cornerFold = corner,
            border = border,
            tagText = ext.uppercase().take(4),
            darkSheet = isDarkApp
        )
        "msg", "eml" -> DocIconPalette(
            kind = DocIconVisualKind.OFFICE_MAIL,
            accent = Color(0xFF0078D4),
            accentDeep = Color(0xFF005A9E),
            sheetTop = paperTop,
            sheetBottom = paperBottom,
            cornerFold = corner,
            border = border,
            tagText = ext.uppercase().take(4),
            darkSheet = isDarkApp
        )
        "vsd", "vsdx" -> DocIconPalette(
            kind = DocIconVisualKind.OFFICE_MAIL,
            accent = Color(0xFF3955A3),
            accentDeep = Color(0xFF283D78),
            sheetTop = paperTop,
            sheetBottom = paperBottom,
            cornerFold = corner,
            border = border,
            tagText = ext.uppercase().take(4),
            darkSheet = isDarkApp
        )
        "mpp" -> DocIconPalette(
            kind = DocIconVisualKind.OFFICE_MAIL,
            accent = Color(0xFF217346),
            accentDeep = Color(0xFF165231),
            sheetTop = paperTop,
            sheetBottom = paperBottom,
            cornerFold = corner,
            border = border,
            tagText = "MPP",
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
        "txt", "log", "ini", "conf", "env", "cfg", "properties" -> DocIconPalette(
            kind = DocIconVisualKind.TEXT,
            accent = Color(0xFF5F6368),
            accentDeep = Color(0xFF3C4043),
            sheetTop = paperTop,
            sheetBottom = paperBottom,
            cornerFold = corner,
            border = border,
            tagText = ext.uppercase().take(4).ifEmpty { "TXT" },
            darkSheet = isDarkApp
        )
        "epub", "mobi", "azw3", "fb2" -> DocIconPalette(
            kind = DocIconVisualKind.BOOK,
            accent = Color(0xFF3949AB),
            accentDeep = Color(0xFF283593),
            sheetTop = paperTop,
            sheetBottom = paperBottom,
            cornerFold = corner,
            border = border,
            tagText = ext.uppercase().take(4),
            darkSheet = isDarkApp
        )
        "apk", "aab", "apks", "xapk" -> DocIconPalette(
            kind = DocIconVisualKind.APK,
            accent = Color(0xFF2EA44F),
            accentDeep = Color(0xFF1E7E34),
            sheetTop = paperTop,
            sheetBottom = paperBottom,
            cornerFold = corner,
            border = border,
            tagText = ext.uppercase().take(4),
            darkSheet = isDarkApp
        )
        "zip", "rar", "7z", "tar", "gz", "bz2", "xz", "cbz", "cbr", "jar", "tgz" -> DocIconPalette(
            kind = DocIconVisualKind.ARCHIVE,
            accent = Color(0xFF8D6E4E),
            accentDeep = Color(0xFF6B5239),
            sheetTop = if (isDarkApp) Color(0xFF322D25) else Color(0xFFFAF6F0),
            sheetBottom = if (isDarkApp) Color(0xFF28231C) else Color(0xFFF2ECE1),
            cornerFold = if (isDarkApp) Color(0xFF443D32) else Color(0xFFE6DEC9),
            border = if (isDarkApp) Color(0xFF52493C) else Color(0xFFD4C7B2),
            tagText = ext.uppercase().take(4),
            darkSheet = isDarkApp
        )
        "png", "jpg", "jpeg", "webp", "gif", "bmp", "svg", "heic", "heif", "ico", "avif" -> DocIconPalette(
            kind = DocIconVisualKind.IMAGE,
            accent = Color(0xFF1A73E8),
            accentDeep = Color(0xFF1557B0),
            sheetTop = paperTop,
            sheetBottom = paperBottom,
            cornerFold = corner,
            border = border,
            tagText = ext.uppercase().take(4),
            darkSheet = isDarkApp
        )
        "kt", "kts", "java", "py", "js", "ts", "tsx", "jsx", "json", "xml", "html", "htm", "css",
        "c", "cpp", "cc", "h", "hpp", "sql", "yaml", "yml", "toml", "gradle", "sh", "bash", "rs", "go", "dart", "swift", "php", "rb" -> DocIconPalette(
            kind = DocIconVisualKind.CODE,
            accent = Color(0xFF3C4043),
            accentDeep = Color(0xFF202124),
            sheetTop = Color(0xFF272B36),
            sheetBottom = Color(0xFF1C2029),
            cornerFold = Color(0xFF363C4B),
            border = Color(0xFF3E4556),
            tagText = ext.uppercase().take(4),
            darkSheet = true
        )
        "mp3", "wav", "m4a", "ogg", "flac", "aac", "opus", "wma", "amr", "mid", "midi" -> DocIconPalette(
            kind = DocIconVisualKind.AUDIO,
            accent = Color(0xFFE86C3A),
            accentDeep = Color(0xFFC85527),
            sheetTop = paperTop,
            sheetBottom = paperBottom,
            cornerFold = corner,
            border = border,
            tagText = ext.uppercase().take(4),
            darkSheet = isDarkApp
        )
        "mp4", "mkv", "webm", "mov", "avi", "3gp", "m4v", "flv" -> DocIconPalette(
            kind = DocIconVisualKind.VIDEO,
            accent = Color(0xFF651FFF),
            accentDeep = Color(0xFF4A148C),
            sheetTop = paperTop,
            sheetBottom = paperBottom,
            cornerFold = corner,
            border = border,
            tagText = ext.uppercase().take(4),
            darkSheet = isDarkApp
        )
        "ttf", "otf", "woff", "woff2", "ttc" -> DocIconPalette(
            kind = DocIconVisualKind.FONT,
            accent = Color(0xFF00897B),
            accentDeep = Color(0xFF00695C),
            sheetTop = paperTop,
            sheetBottom = paperBottom,
            cornerFold = corner,
            border = border,
            tagText = ext.uppercase().take(4),
            darkSheet = isDarkApp
        )
        "sqlite", "db", "sqlite3" -> DocIconPalette(
            kind = DocIconVisualKind.DATABASE,
            accent = Color(0xFF0288D1),
            accentDeep = Color(0xFF01579B),
            sheetTop = paperTop,
            sheetBottom = paperBottom,
            cornerFold = corner,
            border = border,
            tagText = "DB",
            darkSheet = isDarkApp
        )
        "obj", "stl", "glb", "gltf" -> DocIconPalette(
            kind = DocIconVisualKind.MODEL3D,
            accent = Color(0xFF7B1FA2),
            accentDeep = Color(0xFF4A148C),
            sheetTop = paperTop,
            sheetBottom = paperBottom,
            cornerFold = corner,
            border = border,
            tagText = ext.uppercase().take(4),
            darkSheet = isDarkApp
        )
        else -> DocIconPalette(
            kind = DocIconVisualKind.GENERIC,
            accent = Color(0xFF5F6368),
            accentDeep = Color(0xFF3C4043),
            sheetTop = paperTop,
            sheetBottom = paperBottom,
            cornerFold = corner,
            border = border,
            tagText = ext.uppercase().take(4).ifEmpty { "FILE" },
            darkSheet = isDarkApp
        )
    }
}
