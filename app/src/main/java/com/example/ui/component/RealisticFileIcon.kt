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

data class FileTypePaletteSpec(
    val family: String,
    val accentLightHex: Long,
    val accentDeepHex: Long,
    val darkAccentHex: Long,
    val tagText: String
)

/**
 * Pure non-orange registry powering [RealisticFileIcon] across every supported extension.
 * All accent colors belong strictly to Cobalt, Emerald, Crimson, and Slate families.
 */
object FileTypeIconPaletteRegistry {
    const val COBALT = 0xFF2563EBL
    const val COBALT_DEEP = 0xFF1D4ED8L
    const val COBALT_LIGHT = 0xFF60A5FAL

    const val EMERALD = 0xFF2E7D5BL
    const val EMERALD_DEEP = 0xFF1E5F43L
    const val EMERALD_LIGHT = 0xFF4ADE80L

    const val CRIMSON = 0xFFC62828L
    const val CRIMSON_DEEP = 0xFF991B1BL
    const val CRIMSON_LIGHT = 0xFFF87171L

    const val SLATE = 0xFF475569L
    const val SLATE_DEEP = 0xFF334155L
    const val SLATE_LIGHT = 0xFF94A3B8L

    fun normalizeExtension(extension: String): String {
        val cleaned = extension.lowercase().trim().removePrefix(".")
        return when {
            cleaned == "tar.gz" || cleaned == "tar.xz" || cleaned == "tar.bz2" -> cleaned
            cleaned.endsWith(".tar.gz") -> "tar.gz"
            cleaned.endsWith(".tar.xz") -> "tar.xz"
            else -> cleaned.substringAfterLast('.', cleaned)
        }
    }

    fun specForExtension(extension: String): FileTypePaletteSpec {
        val ext = normalizeExtension(extension)
        val badgeTag = when (ext) {
            "tar.gz" -> "TGZ"
            "tar.xz" -> "TXZ"
            "tar.bz2" -> "TBZ"
            else -> ext.uppercase().take(4).ifEmpty { "FILE" }
        }
        return when (ext) {
            "pdf" -> FileTypePaletteSpec("ADOBE_PDF", CRIMSON, CRIMSON_DEEP, CRIMSON_LIGHT, "PDF")
            "psd", "psb" -> FileTypePaletteSpec("ADOBE_PSD", COBALT, COBALT_DEEP, COBALT_LIGHT, badgeTag)
            "ai", "eps", "ps" -> FileTypePaletteSpec("ADOBE_AI", CRIMSON, CRIMSON_DEEP, CRIMSON_LIGHT, badgeTag)
            "dng" -> FileTypePaletteSpec("RAW_DNG", COBALT, COBALT_DEEP, COBALT_LIGHT, "DNG")
            "doc", "docx", "docm", "dotx", "dotm", "odt", "rtf", "wps" ->
                FileTypePaletteSpec("MS_WORD", COBALT, COBALT_DEEP, COBALT_LIGHT, badgeTag)
            "xls", "xlsx", "xlsm", "xlsb", "xltx", "xltm", "csv", "tsv", "ods" ->
                FileTypePaletteSpec("MS_EXCEL", EMERALD, EMERALD_DEEP, EMERALD_LIGHT, badgeTag)
            "ppt", "pptx", "pptm", "ppsx", "potx", "potm", "odp" ->
                FileTypePaletteSpec("MS_POWERPOINT", CRIMSON, CRIMSON_DEEP, CRIMSON_LIGHT, badgeTag)
            "msg", "eml", "vsd", "vsdx" ->
                FileTypePaletteSpec("MS_OFFICE_OTHER", COBALT, COBALT_DEEP, COBALT_LIGHT, badgeTag)
            "mpp" -> FileTypePaletteSpec("MS_OFFICE_OTHER", EMERALD, EMERALD_DEEP, EMERALD_LIGHT, "MPP")
            "md", "markdown", "mdx" ->
                FileTypePaletteSpec("MARKDOWN", COBALT, COBALT_DEEP, COBALT_LIGHT, "MD")
            "txt", "log", "ini", "conf", "env", "cfg", "properties" ->
                FileTypePaletteSpec("TEXT", SLATE, SLATE_DEEP, SLATE_LIGHT, if (ext.isEmpty()) "TXT" else badgeTag)
            "epub", "mobi", "azw3", "fb2" ->
                FileTypePaletteSpec("BOOK", COBALT, COBALT_DEEP, COBALT_LIGHT, badgeTag)
            "apk", "aab", "apks", "xapk" ->
                FileTypePaletteSpec("APK", EMERALD, EMERALD_DEEP, EMERALD_LIGHT, badgeTag)
            "zip", "rar", "7z", "tar", "gz", "bz2", "xz", "cbz", "cbr", "jar", "tgz", "tar.gz", "tar.xz", "tar.bz2" ->
                FileTypePaletteSpec("ARCHIVE", SLATE, SLATE_DEEP, SLATE_LIGHT, badgeTag)
            "png", "jpg", "jpeg", "webp", "gif", "bmp", "svg", "heic", "heif", "ico", "avif" ->
                FileTypePaletteSpec("IMAGE", EMERALD, EMERALD_DEEP, EMERALD_LIGHT, badgeTag)
            "kt", "kts", "java", "py", "js", "ts", "tsx", "jsx", "json", "xml", "html", "htm", "css",
            "c", "cpp", "cc", "h", "hpp", "sql", "yaml", "yml", "toml", "gradle", "sh", "bash", "rs",
            "go", "dart", "swift", "php", "rb" ->
                FileTypePaletteSpec("CODE", SLATE, SLATE_DEEP, SLATE_LIGHT, badgeTag)
            "mp3", "wav", "m4a", "ogg", "flac", "aac", "opus", "wma", "amr", "mid", "midi" ->
                FileTypePaletteSpec("AUDIO", CRIMSON, CRIMSON_DEEP, CRIMSON_LIGHT, badgeTag)
            in com.example.core.video.VideoMimePolicy.VIDEO_EXTENSIONS ->
                FileTypePaletteSpec("VIDEO", COBALT, COBALT_DEEP, COBALT_LIGHT, badgeTag)
            "ttf", "otf", "woff", "woff2", "ttc" ->
                FileTypePaletteSpec("FONT", EMERALD, EMERALD_DEEP, EMERALD_LIGHT, badgeTag)
            "sqlite", "db", "sqlite3" ->
                FileTypePaletteSpec("DATABASE", COBALT, COBALT_DEEP, COBALT_LIGHT, "DB")
            "obj", "stl", "glb", "gltf" ->
                FileTypePaletteSpec("MODEL3D", COBALT, COBALT_DEEP, COBALT_LIGHT, badgeTag)
            else ->
                FileTypePaletteSpec("OTHER", SLATE, SLATE_DEEP, SLATE_LIGHT, badgeTag)
        }
    }

    fun allPaletteHexValues(): List<Long> = listOf(
        COBALT, COBALT_DEEP, COBALT_LIGHT,
        EMERALD, EMERALD_DEEP, EMERALD_LIGHT,
        CRIMSON, CRIMSON_DEEP, CRIMSON_LIGHT,
        SLATE, SLATE_DEEP, SLATE_LIGHT
    )
}

fun resolveFileIconFamily(extension: String): String =
    FileTypeIconPaletteRegistry.specForExtension(extension).family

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
 * Tactile Swiss dog-ear file-type icon family rendered with unified geometry,
 * clean per-type vector glyphs, and a strictly non-orange Cobalt / Emerald / Crimson / Slate palette.
 */
@Composable
fun RealisticFileIcon(
    extension: String,
    modifier: Modifier = Modifier,
    sizeDp: Int = 40
) {
    val ext = remember(extension) { FileTypeIconPaletteRegistry.normalizeExtension(extension) }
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
                color = if (isDarkApp) Color.Black.copy(alpha = 0.44f) else Color(0xFF0F172A).copy(alpha = 0.10f)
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
                color = if (palette.darkSheet) Color.White.copy(alpha = 0.09f) else Color.White.copy(alpha = 0.92f),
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
                color = Color.Black.copy(alpha = if (palette.darkSheet) 0.26f else 0.06f)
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

            // Interior format-authentic vector glyph inside verified non-colliding emblem zone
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
    // Geometry verified with layout_ledger.py so interior emblem clears both dog-ear fold & bottom pill
    val badgeSize = docWidth * 0.45f
    val badgeLeft = left + (docWidth - badgeSize) * 0.42f
    val badgeTop = top + docHeight * 0.135f
    val badgeCorner = CornerRadius(badgeSize * 0.26f, badgeSize * 0.26f)
    val bCx = badgeLeft + badgeSize / 2f
    val bCy = badgeTop + badgeSize / 2f

    fun DrawScope.drawCenteredAccentTile() {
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
            // Crimson Acrobat tile with crisp white trefoil ribbon mark
            drawCenteredAccentTile()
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
            // Deep Cobalt slate tile with Cobalt-light "Ps" monogram
            val tileCorner = CornerRadius(badgeSize * 0.22f, badgeSize * 0.22f)
            drawRoundRect(
                brush = Brush.linearGradient(listOf(Color(0xFF0F172A), Color(0xFF1E293B))),
                topLeft = Offset(badgeLeft, badgeTop),
                size = Size(badgeSize, badgeSize),
                cornerRadius = tileCorner
            )
            drawRoundRect(
                color = Color(0xFF60A5FA).copy(alpha = 0.78f),
                topLeft = Offset(badgeLeft, badgeTop),
                size = Size(badgeSize, badgeSize),
                cornerRadius = tileCorner,
                style = Stroke(width = (badgeSize * 0.06f).coerceAtLeast(0.8f))
            )
            drawCenteredMonogram("Ps", bCx, bCy, badgeSize, textColor = Color(0xFF60A5FA), scaleFactor = 0.46f)
        }

        DocIconVisualKind.ADOBE_AI -> {
            // Dark slate tile with Crimson-light "Ai" monogram (strictly non-orange)
            val tileCorner = CornerRadius(badgeSize * 0.22f, badgeSize * 0.22f)
            drawRoundRect(
                brush = Brush.linearGradient(listOf(Color(0xFF1E293B), Color(0xFF0F172A))),
                topLeft = Offset(badgeLeft, badgeTop),
                size = Size(badgeSize, badgeSize),
                cornerRadius = tileCorner
            )
            drawRoundRect(
                color = Color(0xFFF87171).copy(alpha = 0.78f),
                topLeft = Offset(badgeLeft, badgeTop),
                size = Size(badgeSize, badgeSize),
                cornerRadius = tileCorner,
                style = Stroke(width = (badgeSize * 0.06f).coerceAtLeast(0.8f))
            )
            drawCenteredMonogram("Ai", bCx, bCy, badgeSize, textColor = Color(0xFFF87171), scaleFactor = 0.46f)
        }

        DocIconVisualKind.RAW_DNG -> {
            drawCenteredAccentTile()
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
            // Cobalt layered document panel + overlapping "W" badge
            val panelW = docWidth * 0.44f
            val panelH = docHeight * 0.34f
            val panelLeft = left + docWidth * 0.32f
            val panelTop = top + docHeight * 0.145f
            drawRoundRect(
                brush = Brush.verticalGradient(listOf(Color(0xFF60A5FA), Color(0xFF2563EB))),
                topLeft = Offset(panelLeft, panelTop),
                size = Size(panelW, panelH),
                cornerRadius = CornerRadius(panelW * 0.18f, panelW * 0.18f)
            )
            val stripeLeft = panelLeft + panelW * 0.26f
            val stripeRight = panelLeft + panelW * 0.82f
            val stripeStroke = (panelH * 0.09f).coerceAtLeast(0.9f)
            listOf(0.28f, 0.50f, 0.72f).forEach { yF ->
                drawLine(
                    color = Color.White.copy(alpha = 0.90f),
                    start = Offset(stripeLeft, panelTop + panelH * yF),
                    end = Offset(stripeRight, panelTop + panelH * yF),
                    strokeWidth = stripeStroke,
                    cap = StrokeCap.Round
                )
            }
            val tileSize = docWidth * 0.35f
            val tileLeft = left + docWidth * 0.15f
            val tileTop = panelTop + (panelH - tileSize) / 2f
            drawRoundRect(
                brush = Brush.linearGradient(listOf(palette.accent, palette.accentDeep)),
                topLeft = Offset(tileLeft, tileTop),
                size = Size(tileSize, tileSize),
                cornerRadius = CornerRadius(tileSize * 0.22f, tileSize * 0.22f)
            )
            drawCenteredMonogram("W", tileLeft + tileSize / 2f, tileTop + tileSize / 2f, tileSize)
        }

        DocIconVisualKind.SHEET -> {
            // Emerald grid sheet card + overlapping "X" badge
            val panelW = docWidth * 0.44f
            val panelH = docHeight * 0.34f
            val panelLeft = left + docWidth * 0.32f
            val panelTop = top + docHeight * 0.145f
            drawRoundRect(
                brush = Brush.verticalGradient(listOf(Color(0xFF4ADE80), Color(0xFF2E7D5B))),
                topLeft = Offset(panelLeft, panelTop),
                size = Size(panelW, panelH),
                cornerRadius = CornerRadius(panelW * 0.18f, panelW * 0.18f)
            )
            val lineS = (panelH * 0.07f).coerceAtLeast(0.8f)
            drawLine(
                color = Color.White.copy(alpha = 0.80f),
                start = Offset(panelLeft + panelW * 0.56f, panelTop + panelH * 0.14f),
                end = Offset(panelLeft + panelW * 0.56f, panelTop + panelH * 0.86f),
                strokeWidth = lineS
            )
            listOf(0.38f, 0.64f).forEach { yF ->
                drawLine(
                    color = Color.White.copy(alpha = 0.80f),
                    start = Offset(panelLeft + panelW * 0.22f, panelTop + panelH * yF),
                    end = Offset(panelLeft + panelW * 0.86f, panelTop + panelH * yF),
                    strokeWidth = lineS
                )
            }
            val tileSize = docWidth * 0.35f
            val tileLeft = left + docWidth * 0.15f
            val tileTop = panelTop + (panelH - tileSize) / 2f
            drawRoundRect(
                brush = Brush.linearGradient(listOf(palette.accent, palette.accentDeep)),
                topLeft = Offset(tileLeft, tileTop),
                size = Size(tileSize, tileSize),
                cornerRadius = CornerRadius(tileSize * 0.22f, tileSize * 0.22f)
            )
            drawCenteredMonogram("X", tileLeft + tileSize / 2f, tileTop + tileSize / 2f, tileSize)
        }

        DocIconVisualKind.SLIDE -> {
            // Non-orange Crimson circular pie chart + overlapping "P" badge
            val circleR = docWidth * 0.21f
            val cCenter = Offset(left + docWidth * 0.54f, top + docHeight * 0.31f)
            drawCircle(
                color = Color(0xFFFCA5A5),
                radius = circleR,
                center = cCenter
            )
            drawArc(
                color = Color(0xFFDC2626),
                startAngle = -90f,
                sweepAngle = 115f,
                useCenter = true,
                topLeft = Offset(cCenter.x - circleR, cCenter.y - circleR),
                size = Size(circleR * 2f, circleR * 2f)
            )
            val tileSize = docWidth * 0.35f
            val tileLeft = left + docWidth * 0.15f
            val tileTop = cCenter.y - tileSize / 2f
            drawRoundRect(
                brush = Brush.linearGradient(listOf(palette.accent, palette.accentDeep)),
                topLeft = Offset(tileLeft, tileTop),
                size = Size(tileSize, tileSize),
                cornerRadius = CornerRadius(tileSize * 0.22f, tileSize * 0.22f)
            )
            drawCenteredMonogram("P", tileLeft + tileSize / 2f, tileTop + tileSize / 2f, tileSize)
        }

        DocIconVisualKind.OFFICE_MAIL -> {
            drawCenteredAccentTile()
            val label = when {
                palette.tagText.startsWith("V") -> "V"
                palette.tagText == "MPP" -> "P"
                else -> "O"
            }
            drawCenteredMonogram(label, bCx, bCy, badgeSize, scaleFactor = 0.54f)
        }

        DocIconVisualKind.MARKDOWN -> {
            drawCenteredAccentTile()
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
            val lineColor = if (palette.darkSheet) Color.White.copy(alpha = 0.28f) else Color(0xFFCBD5E1)
            val cLeft = left + docWidth * 0.16f
            val cRight = left + docWidth * 0.72f
            listOf(0.23f, 0.33f, 0.43f, 0.53f).forEachIndexed { idx, yFrac ->
                val endX = if (idx == 3) left + docWidth * 0.52f else cRight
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
            // Slate archive badge with zipper / stacked bar emblem
            drawCenteredAccentTile()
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
            // Emerald APK tile with Android head + antennae + eyes
            drawCenteredAccentTile()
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
            // Emerald photo emblem: two-peak mountain silhouette + sun dot
            drawCenteredAccentTile()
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
            // Non-orange Cobalt/Emerald/White code brackets </>
            val cStroke = (badgeSize * 0.105f).coerceAtLeast(1.2f)
            val codeCx = left + docWidth * 0.46f
            val codeCy = top + docHeight * 0.35f
            val spanX = docWidth * 0.24f
            val spanY = docHeight * 0.11f
            val leftBracket = Path().apply {
                moveTo(codeCx - spanX * 0.35f, codeCy - spanY)
                lineTo(codeCx - spanX, codeCy)
                lineTo(codeCx - spanX * 0.35f, codeCy + spanY)
            }
            val rightBracket = Path().apply {
                moveTo(codeCx + spanX * 0.35f, codeCy - spanY)
                lineTo(codeCx + spanX, codeCy)
                lineTo(codeCx + spanX * 0.35f, codeCy + spanY)
            }
            drawPath(leftBracket, Color(0xFF60A5FA), style = Stroke(width = cStroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawPath(rightBracket, Color(0xFF4ADE80), style = Stroke(width = cStroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawLine(
                color = Color(0xFFF8FAFC),
                start = Offset(codeCx + spanX * 0.14f, codeCy - spanY * 1.05f),
                end = Offset(codeCx - spanX * 0.14f, codeCy + spanY * 1.05f),
                strokeWidth = cStroke * 0.9f,
                cap = StrokeCap.Round
            )
        }

        DocIconVisualKind.AUDIO -> {
            // Crimson audio note emblem
            drawCenteredAccentTile()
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
            // Cobalt video camcorder emblem
            drawCenteredAccentTile()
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
            drawCenteredAccentTile()
            val fStroke = (badgeSize * 0.10f).coerceAtLeast(1.2f)
            val r = badgeSize * 0.24f
            drawLine(Color.White, Offset(bCx, bCy - r), Offset(bCx - r * 0.85f, bCy + r), strokeWidth = fStroke, cap = StrokeCap.Round)
            drawLine(Color.White, Offset(bCx, bCy - r), Offset(bCx + r * 0.85f, bCy + r), strokeWidth = fStroke, cap = StrokeCap.Round)
            drawLine(Color.White, Offset(bCx - r * 0.5f, bCy + r * 0.26f), Offset(bCx + r * 0.5f, bCy + r * 0.26f), strokeWidth = fStroke * 0.9f, cap = StrokeCap.Round)
        }

        DocIconVisualKind.DATABASE -> {
            drawCenteredAccentTile()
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
            drawCenteredAccentTile()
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
            drawCenteredAccentTile()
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
            val lineColor = if (palette.darkSheet) Color.White.copy(alpha = 0.28f) else Color(0xFFCBD5E1)
            val cLeft = left + docWidth * 0.16f
            val cRight = left + docWidth * 0.72f
            listOf(0.24f, 0.36f, 0.48f).forEachIndexed { idx, yFrac ->
                val endX = if (idx == 2) left + docWidth * 0.56f else cRight
                drawLine(
                    color = if (idx == 0) palette.accent.copy(alpha = 0.85f) else lineColor,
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
    val lightPaperBottom = Color(0xFFF1F5F9)
    val lightCorner = Color(0xFFE2E8F0)
    val lightBorder = Color(0xFFCBD5E1)

    val darkPaperTop = Color(0xFF1E293B)
    val darkPaperBottom = Color(0xFF0F172A)
    val darkCorner = Color(0xFF334155)
    val darkBorder = Color(0xFF475569)

    val paperTop = if (isDarkApp) darkPaperTop else lightPaperTop
    val paperBottom = if (isDarkApp) darkPaperBottom else lightPaperBottom
    val corner = if (isDarkApp) darkCorner else lightCorner
    val border = if (isDarkApp) darkBorder else lightBorder

    val spec = FileTypeIconPaletteRegistry.specForExtension(ext)
    val visualKind = when (spec.family) {
        "ADOBE_PDF" -> DocIconVisualKind.ADOBE_PDF
        "ADOBE_PSD" -> DocIconVisualKind.ADOBE_PSD
        "ADOBE_AI" -> DocIconVisualKind.ADOBE_AI
        "RAW_DNG" -> DocIconVisualKind.RAW_DNG
        "MS_WORD" -> DocIconVisualKind.WORD
        "MS_EXCEL" -> DocIconVisualKind.SHEET
        "MS_POWERPOINT" -> DocIconVisualKind.SLIDE
        "MS_OFFICE_OTHER" -> DocIconVisualKind.OFFICE_MAIL
        "MARKDOWN" -> DocIconVisualKind.MARKDOWN
        "TEXT" -> DocIconVisualKind.TEXT
        "BOOK" -> DocIconVisualKind.BOOK
        "APK" -> DocIconVisualKind.APK
        "ARCHIVE" -> DocIconVisualKind.ARCHIVE
        "IMAGE" -> DocIconVisualKind.IMAGE
        "CODE" -> DocIconVisualKind.CODE
        "AUDIO" -> DocIconVisualKind.AUDIO
        "VIDEO" -> DocIconVisualKind.VIDEO
        "FONT" -> DocIconVisualKind.FONT
        "DATABASE" -> DocIconVisualKind.DATABASE
        "MODEL3D" -> DocIconVisualKind.MODEL3D
        else -> DocIconVisualKind.GENERIC
    }

    val isCodeSheet = visualKind == DocIconVisualKind.CODE
    return DocIconPalette(
        kind = visualKind,
        accent = Color(spec.accentLightHex),
        accentDeep = Color(spec.accentDeepHex),
        sheetTop = if (isCodeSheet) darkPaperTop else paperTop,
        sheetBottom = if (isCodeSheet) darkPaperBottom else paperBottom,
        cornerFold = if (isCodeSheet) darkCorner else corner,
        border = if (isCodeSheet) darkBorder else border,
        tagText = spec.tagText,
        darkSheet = if (isCodeSheet) true else isDarkApp
    )
}
