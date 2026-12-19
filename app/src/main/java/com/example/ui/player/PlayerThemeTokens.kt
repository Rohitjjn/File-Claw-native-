package com.example.ui.player

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R

/**
 * Bundled offline OFL typefaces matching the Claude Warm Editorial reference:
 * Newsreader (serif display), Inter (humanist sans), JetBrains Mono (tabular mono).
 */
object EditorialFonts {
    val Serif: FontFamily = FontFamily(
        Font(R.font.newsreader, weight = FontWeight.Normal, style = FontStyle.Normal),
        Font(R.font.newsreader, weight = FontWeight.Medium, style = FontStyle.Normal),
        Font(R.font.newsreader, weight = FontWeight.SemiBold, style = FontStyle.Normal),
        Font(R.font.newsreader, weight = FontWeight.Normal, style = FontStyle.Italic),
        Font(R.font.newsreader, weight = FontWeight.Medium, style = FontStyle.Italic)
    )

    val Sans: FontFamily = FontFamily(
        Font(R.font.inter, weight = FontWeight.Normal),
        Font(R.font.inter, weight = FontWeight.Medium),
        Font(R.font.inter, weight = FontWeight.SemiBold)
    )

    val Mono: FontFamily = FontFamily(
        Font(R.font.jetbrains_mono, weight = FontWeight.Normal),
        Font(R.font.jetbrains_mono, weight = FontWeight.Medium)
    )
}

/** Shared sheet slide curve matching reference CSS `cubic-bezier(0.22, 1, 0.36, 1)`. */
val EditorialEaseOut = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

/**
 * Claude Warm Editorial palette scoped **exclusively** to `com.example.ui.player`.
 * Small-text contrast adjustments follow the Round 19 `contrast.py` audit.
 */
@Immutable
data class EditorialPlayerColors(
    val isDark: Boolean,
    val paper: Color,
    val elevated: Color,
    val surface: Color,
    val hover: Color,
    val hairline: Color,
    val strong: Color,
    val ink: Color,
    val secondary: Color,
    val mutedText: Color,
    val mutedIcon: Color,
    val terracotta: Color,
    val terracottaText: Color,
    val terracottaHover: Color,
    val terracottaTint: Color,
    val terracottaGlow: Color,
    val danger: Color,
    val dangerTint: Color,
    val onAccent: Color,
    val backdrop: Color,
    val dotGrid: Color
)

val LightEditorialPlayerColors = EditorialPlayerColors(
    isDark = false,
    paper = Color(0xFFFAF9F6),
    elevated = Color(0xFFF2EFE9),
    surface = Color(0xFFFFFFFF),
    hover = Color(0xFFEAE5DC),
    hairline = Color(0xFFE6E2D8),
    strong = Color(0xFFD5CFC2),
    ink = Color(0xFF1A1918),
    secondary = Color(0xFF6B6860),
    // Light #969288 on #FAF9F6 is 2.95:1; use #6B6860 (5.28:1) for readable small labels.
    mutedText = Color(0xFF6B6860),
    mutedIcon = Color(0xFF969288),
    terracotta = Color(0xFFD97757),
    // Light #D97757 on #FAF9F6 is 2.97:1; use #C66444 (3.76:1) for small active text.
    terracottaText = Color(0xFFC66444),
    terracottaHover = Color(0xFFC66444),
    terracottaTint = Color(0xFFD97757).copy(alpha = 0.12f),
    terracottaGlow = Color(0xFFD97757).copy(alpha = 0.24f),
    danger = Color(0xFFC2412D),
    dangerTint = Color(0xFFC2412D).copy(alpha = 0.10f),
    onAccent = Color(0xFFFAF9F6),
    backdrop = Color(0xFF1A1918).copy(alpha = 0.32f),
    dotGrid = Color(0xFF6B6860).copy(alpha = 0.07f)
)

val DarkEditorialPlayerColors = EditorialPlayerColors(
    isDark = true,
    paper = Color(0xFF141413),
    elevated = Color(0xFF1C1B19),
    surface = Color(0xFF232220),
    hover = Color(0xFF26241F),
    hairline = Color(0xFF33312C),
    strong = Color(0xFF44413A),
    ink = Color(0xFFF5F4F1),
    secondary = Color(0xFFB5B1A8),
    mutedText = Color(0xFF8A867C),
    mutedIcon = Color(0xFF8A867C),
    terracotta = Color(0xFFD97757),
    terracottaText = Color(0xFFD97757),
    terracottaHover = Color(0xFFC66444),
    terracottaTint = Color(0xFFD97757).copy(alpha = 0.14f),
    terracottaGlow = Color(0xFFD97757).copy(alpha = 0.24f),
    danger = Color(0xFFC2412D),
    dangerTint = Color(0xFFC2412D).copy(alpha = 0.14f),
    onAccent = Color(0xFFFAF9F6),
    backdrop = Color(0xFF1A1918).copy(alpha = 0.48f),
    dotGrid = Color(0xFFB5B1A8).copy(alpha = 0.06f)
)

val LocalEditorialColors = staticCompositionLocalOf { LightEditorialPlayerColors }

/** Draws the faint 18.dp radial dot-grid paper texture behind the player shell. */
fun Modifier.editorialPaperTexture(paperColor: Color, dotColor: Color): Modifier = drawBehind {
    drawRect(color = paperColor)
    val stepPx = 18.dp.toPx()
    val radiusPx = 1.dp.toPx()
    if (stepPx <= 0f) return@drawBehind
    var y = stepPx / 2f
    while (y < size.height) {
        var x = stepPx / 2f
        while (x < size.width) {
            drawCircle(
                color = dotColor,
                radius = radiusPx,
                center = Offset(x, y)
            )
            x += stepPx
        }
        y += stepPx
    }
}
