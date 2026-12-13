package com.example.ui.filemanager

import android.provider.Settings
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.Collections
import androidx.compose.material.icons.outlined.CopyAll
import androidx.compose.material.icons.automirrored.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.domain.filemanager.CleanCategoryType
import com.example.ui.mascot.MascotEmotion
import com.example.ui.mascot.MascotScene
import com.example.ui.mascot.MascotView
import com.example.ui.theme.ClaudeOnyx
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Orange-free Clean palette: crisp light/dark neutrals, Cobalt Blue primary,
 * Emerald Green clean/safe accents, and Crimson Red destructive indicators.
 */
@Immutable
internal data class CleanColors(
    val isDark: Boolean,
    val background: Color,
    val cardSurface: Color,
    val subtleSurface: Color,
    val elevatedSurface: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val border: Color,
    val accentBlue: Color,
    val accentBlueContainer: Color,
    val accentBlueBorder: Color,
    val accentGreen: Color,
    val accentGreenContainer: Color,
    val accentGreenBorder: Color,
    val accentRed: Color,
    val accentRedContainer: Color,
    val trackNeutral: Color
)

@Immutable
internal data class CleanCategoryAccent(
    val tint: Color,
    val container: Color,
    val border: Color
)

@Composable
internal fun rememberCleanColors(): CleanColors {
    val isDark = MaterialTheme.colorScheme.background == ClaudeOnyx
    return remember(isDark) {
        if (isDark) {
            CleanColors(
                isDark = true,
                background = Color(0xFF141619),
                cardSurface = Color(0xFF1C2026),
                subtleSurface = Color(0xFF232830),
                elevatedSurface = Color(0xFF2B313B),
                textPrimary = Color(0xFFF8FAFC),
                textSecondary = Color(0xFF94A3B8),
                border = Color(0xFF2E3540),
                accentBlue = Color(0xFF60A5FA),
                accentBlueContainer = Color(0xFF172554),
                accentBlueBorder = Color(0xFF1D4ED8),
                accentGreen = Color(0xFF4ADE80),
                accentGreenContainer = Color(0xFF142B21),
                accentGreenBorder = Color(0xFF2E7D5B),
                accentRed = Color(0xFFF87171),
                accentRedContainer = Color(0xFF3D1919),
                trackNeutral = Color(0xFF2A313D)
            )
        } else {
            CleanColors(
                isDark = false,
                background = Color(0xFFF6F8FB),
                cardSurface = Color(0xFFFFFFFF),
                subtleSurface = Color(0xFFEEF2F7),
                elevatedSurface = Color(0xFFE2E8F0),
                textPrimary = Color(0xFF0F172A),
                textSecondary = Color(0xFF475569),
                border = Color(0xFFDDE3EC),
                accentBlue = Color(0xFF2563EB),
                accentBlueContainer = Color(0xFFEFF6FF),
                accentBlueBorder = Color(0xFFBFDBFE),
                accentGreen = Color(0xFF2E7D5B),
                accentGreenContainer = Color(0xFFEBF7F1),
                accentGreenBorder = Color(0xFFB3DFCA),
                accentRed = Color(0xFFC62828),
                accentRedContainer = Color(0xFFFDEDED),
                trackNeutral = Color(0xFFE2E8F0)
            )
        }
    }
}

internal fun categoryAccentFor(category: CleanCategoryType, colors: CleanColors): CleanCategoryAccent {
    return if (colors.isDark) {
        when (category) {
            CleanCategoryType.LARGE_FILES -> CleanCategoryAccent(
                tint = Color(0xFF60A5FA),
                container = Color(0xFF172554),
                border = Color(0xFF1E40AF)
            )
            CleanCategoryType.DUPLICATES -> CleanCategoryAccent(
                tint = Color(0xFF818CF8),
                container = Color(0xFF1E1B4B),
                border = Color(0xFF4338CA)
            )
            CleanCategoryType.JUNK_AND_EMPTY -> CleanCategoryAccent(
                tint = Color(0xFFF87171),
                container = Color(0xFF3D1919),
                border = Color(0xFF7F1D1D)
            )
            CleanCategoryType.OLD_DOWNLOADS -> CleanCategoryAccent(
                tint = Color(0xFF38BDF8),
                container = Color(0xFF0C2A3B),
                border = Color(0xFF0369A1)
            )
            CleanCategoryType.INSTALLED_APKS -> CleanCategoryAccent(
                tint = Color(0xFF4ADE80),
                container = Color(0xFF142B21),
                border = Color(0xFF2E7D5B)
            )
            CleanCategoryType.SCREENSHOTS_AND_WHATSAPP -> CleanCategoryAccent(
                tint = Color(0xFFA78BFA),
                container = Color(0xFF271E3E),
                border = Color(0xFF5B21B6)
            )
        }
    } else {
        when (category) {
            CleanCategoryType.LARGE_FILES -> CleanCategoryAccent(
                tint = Color(0xFF2563EB),
                container = Color(0xFFEFF6FF),
                border = Color(0xFFBFDBFE)
            )
            CleanCategoryType.DUPLICATES -> CleanCategoryAccent(
                tint = Color(0xFF4F46E5),
                container = Color(0xFFEEF2FF),
                border = Color(0xFFC7D2FE)
            )
            CleanCategoryType.JUNK_AND_EMPTY -> CleanCategoryAccent(
                tint = Color(0xFFC62828),
                container = Color(0xFFFDEDED),
                border = Color(0xFFF1B8B8)
            )
            CleanCategoryType.OLD_DOWNLOADS -> CleanCategoryAccent(
                tint = Color(0xFF0284C7),
                container = Color(0xFFF0F9FF),
                border = Color(0xFFBAE6FD)
            )
            CleanCategoryType.INSTALLED_APKS -> CleanCategoryAccent(
                tint = Color(0xFF2E7D5B),
                container = Color(0xFFEBF7F1),
                border = Color(0xFFB3DFCA)
            )
            CleanCategoryType.SCREENSHOTS_AND_WHATSAPP -> CleanCategoryAccent(
                tint = Color(0xFF6D28D9),
                container = Color(0xFFF5F3FF),
                border = Color(0xFFDDD6FE)
            )
        }
    }
}

@Composable
fun rememberCleanAnimationsEnabled(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            ) != 0f
        }.getOrDefault(true)
    }
}

@Composable
fun CleanHeroBroomRingIllustration(
    progressFraction: Float,
    animationsEnabled: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = 122.dp,
    is3dAnimationsEnabled: Boolean = true,
    emotion: MascotEmotion = MascotEmotion.IDLE,
    emotionIntensity: Float = 1.0f,
    fillLevel: Float = 0.35f,
    onMascotTap: (() -> Unit)? = null
) {
    val colors = rememberCleanColors()
    val animatedFraction by animateFloatAsState(
        targetValue = progressFraction.coerceIn(0.10f, 1f),
        animationSpec = tween(durationMillis = if (animationsEnabled) 650 else 0, easing = FastOutSlowInEasing),
        label = "clean_hero_ring_sweep"
    )

    val pulseScale = if (animationsEnabled) {
        val infinite = rememberInfiniteTransition(label = "clean_hero_pulse")
        val value by infinite.animateFloat(
            initialValue = 0.985f,
            targetValue = 1.015f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2400, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "clean_hero_scale"
        )
        value
    } else {
        1f
    }

    val ringColors = when (emotion) {
        MascotEmotion.WORRIED, MascotEmotion.SAD -> listOf(colors.accentRed, colors.accentBlue, colors.accentRed)
        MascotEmotion.JOYFUL, MascotEmotion.PROUD -> listOf(colors.accentGreen, colors.accentBlue, colors.accentGreen)
        else -> listOf(colors.accentBlue, colors.accentGreen, colors.accentBlue)
    }

    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = pulseScale
                    scaleY = pulseScale
                }
        ) {
            val w = this.size.width
            val ringStroke = w * 0.072f
            val arcPad = ringStroke * 0.72f
            val arcSize = Size(w - arcPad * 2f, w - arcPad * 2f)

            drawArc(
                color = colors.trackNeutral,
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = Offset(arcPad, arcPad),
                size = arcSize,
                style = Stroke(width = ringStroke, cap = StrokeCap.Round)
            )

            drawArc(
                brush = Brush.sweepGradient(colors = ringColors),
                startAngle = -90f,
                sweepAngle = animatedFraction * 360f,
                useCenter = false,
                topLeft = Offset(arcPad, arcPad),
                size = arcSize,
                style = Stroke(width = ringStroke, cap = StrokeCap.Round)
            )
        }

        Surface(
            shape = CircleShape,
            color = colors.subtleSurface,
            border = BorderStroke(1.dp, colors.border),
            modifier = Modifier.size(size * 0.76f)
        ) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                MascotView(
                    scene = MascotScene.BIN,
                    emotion = emotion,
                    intensity = emotionIntensity,
                    fillLevel = fillLevel,
                    is3dEnabled = is3dAnimationsEnabled,
                    size = size * 0.72f,
                    contentDescription = "Storage bin status",
                    onTap = { onMascotTap?.invoke() }
                )
            }
        }
    }
}

@Composable
fun CleanRadarScanIllustration(
    animationsEnabled: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = 122.dp,
    is3dAnimationsEnabled: Boolean = true,
    fillLevel: Float = 0.35f,
    onMascotTap: (() -> Unit)? = null
) {
    val colors = rememberCleanColors()

    val sweepAngle = if (animationsEnabled) {
        val infinite = rememberInfiniteTransition(label = "clean_radar")
        val angle by infinite.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1900, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "clean_radar_deg"
        )
        angle
    } else {
        35f
    }

    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = this.size.width
            val cx = w / 2f
            val cy = this.size.height / 2f
            val stroke = w * 0.024f

            drawCircle(
                color = colors.accentBlue.copy(alpha = 0.09f),
                radius = w * 0.46f,
                center = Offset(cx, cy)
            )
            listOf(0.45f, 0.39f).forEachIndexed { idx, frac ->
                drawCircle(
                    color = colors.accentBlue.copy(alpha = 0.22f + idx * 0.14f),
                    radius = w * frac,
                    center = Offset(cx, cy),
                    style = Stroke(width = stroke)
                )
            }
        }

        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    rotationZ = sweepAngle
                }
        ) {
            val w = this.size.width
            val stroke = w * 0.065f
            val pad = stroke * 0.85f
            drawArc(
                brush = Brush.sweepGradient(
                    0.0f to Color.Transparent,
                    0.68f to colors.accentGreen.copy(alpha = 0.32f),
                    1.0f to colors.accentBlue
                ),
                startAngle = -90f,
                sweepAngle = 115f,
                useCenter = false,
                topLeft = Offset(pad, pad),
                size = Size(w - pad * 2f, w - pad * 2f),
                style = Stroke(width = stroke, cap = StrokeCap.Round)
            )
        }

        Surface(
            shape = CircleShape,
            color = colors.subtleSurface,
            border = BorderStroke(1.dp, colors.accentBlueBorder),
            modifier = Modifier.size(size * 0.74f)
        ) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                MascotView(
                    scene = MascotScene.BIN,
                    emotion = MascotEmotion.CURIOUS_SCANNING,
                    fillLevel = fillLevel,
                    is3dEnabled = is3dAnimationsEnabled,
                    size = size * 0.70f,
                    contentDescription = "Scanning storage",
                    onTap = { onMascotTap?.invoke() }
                )
            }
        }
    }
}

@Composable
fun CleanAllClearCelebrationIllustration(
    animationsEnabled: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = 118.dp,
    is3dAnimationsEnabled: Boolean = true,
    emotion: MascotEmotion = MascotEmotion.PROUD,
    emotionIntensity: Float = 1.0f,
    fillLevel: Float = 0.05f,
    onMascotTap: (() -> Unit)? = null
) {
    val colors = rememberCleanColors()

    val bobScale = if (animationsEnabled) {
        val infinite = rememberInfiniteTransition(label = "clean_celebration")
        val value by infinite.animateFloat(
            initialValue = 0.975f,
            targetValue = 1.025f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2000, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "clean_celebration_scale"
        )
        value
    } else {
        1f
    }

    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = bobScale
                    scaleY = bobScale
                }
        ) {
            val w = this.size.width
            val h = this.size.height
            val cx = w / 2f
            val cy = h / 2f

            drawCircle(
                color = colors.accentGreen.copy(alpha = 0.14f),
                radius = w * 0.45f,
                center = Offset(cx, cy)
            )
            drawCircle(
                color = colors.accentGreen.copy(alpha = 0.36f),
                radius = w * 0.41f,
                center = Offset(cx, cy),
                style = Stroke(width = w * 0.026f)
            )
            drawSparkleStar(
                center = Offset(cx - w * 0.36f, cy - h * 0.30f),
                radius = w * 0.056f,
                color = colors.accentBlue
            )
            drawSparkleStar(
                center = Offset(cx + w * 0.37f, cy - h * 0.27f),
                radius = w * 0.050f,
                color = colors.accentGreen
            )
        }

        Surface(
            shape = CircleShape,
            color = colors.accentGreenContainer,
            border = BorderStroke(1.5.dp, colors.accentGreenBorder),
            modifier = Modifier.size(size * 0.75f)
        ) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                MascotView(
                    scene = MascotScene.BIN,
                    emotion = emotion,
                    intensity = emotionIntensity,
                    fillLevel = fillLevel,
                    is3dEnabled = is3dAnimationsEnabled,
                    size = size * 0.70f,
                    contentDescription = "All clean",
                    onTap = { onMascotTap?.invoke() }
                )
            }
        }
    }
}

@Composable
fun CleanCategoryIllustration(
    category: CleanCategoryType,
    selectedCount: Int,
    animationsEnabled: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp
) {
    val colors = rememberCleanColors()
    val accent = remember(category, colors) { categoryAccentFor(category, colors) }
    val liftProgress by animateFloatAsState(
        targetValue = if (selectedCount > 0) 1f else 0f,
        animationSpec = tween(durationMillis = if (animationsEnabled) 220 else 0),
        label = "clean_cat_lift"
    )

    val icon = when (category) {
        CleanCategoryType.LARGE_FILES -> Icons.AutoMirrored.Outlined.InsertDriveFile
        CleanCategoryType.DUPLICATES -> Icons.Outlined.CopyAll
        CleanCategoryType.JUNK_AND_EMPTY -> Icons.Outlined.DeleteSweep
        CleanCategoryType.OLD_DOWNLOADS -> Icons.Outlined.History
        CleanCategoryType.INSTALLED_APKS -> Icons.Outlined.Android
        CleanCategoryType.SCREENSHOTS_AND_WHATSAPP -> Icons.Outlined.Collections
    }

    val shape = RoundedCornerShape(14.dp)
    Surface(
        shape = shape,
        color = accent.container,
        border = BorderStroke(1.dp, accent.border),
        modifier = modifier
            .size(size)
            .graphicsLayer {
                if (liftProgress > 0f) {
                    val s = 1f + 0.05f * liftProgress
                    scaleX = s
                    scaleY = s
                    rotationZ = -3f * liftProgress
                }
            }
    ) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            // Subtle Canvas geometric backdrop per category
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = this.size.width
                val h = this.size.height
                drawCircle(
                    color = accent.tint.copy(alpha = 0.14f),
                    radius = w * 0.34f,
                    center = Offset(w * 0.76f, h * 0.24f)
                )
                drawCircle(
                    color = accent.tint.copy(alpha = 0.10f),
                    radius = w * 0.20f,
                    center = Offset(w * 0.20f, h * 0.80f)
                )
                if (category == CleanCategoryType.JUNK_AND_EMPTY) {
                    drawCircle(
                        color = accent.tint.copy(alpha = 0.45f),
                        radius = w * 0.038f,
                        center = Offset(w * 0.22f, h * 0.26f)
                    )
                    drawCircle(
                        color = accent.tint.copy(alpha = 0.32f),
                        radius = w * 0.028f,
                        center = Offset(w * 0.78f, h * 0.74f)
                    )
                }
            }
            Icon(
                imageVector = icon,
                contentDescription = category.title,
                tint = accent.tint,
                modifier = Modifier.size(size * 0.50f)
            )
        }
    }
}

@Composable
fun CleanAnimatedTrashLidIcon(
    isArmed: Boolean,
    animationsEnabled: Boolean,
    tint: Color,
    modifier: Modifier = Modifier
) {
    val lidAngle by animateFloatAsState(
        targetValue = if (isArmed) -24f else 0f,
        animationSpec = tween(durationMillis = if (animationsEnabled) 240 else 0),
        label = "trash_lid_tilt"
    )
    Canvas(modifier = modifier.size(18.dp)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = w * 0.11f

        // Animated lid at top
        val lidY = h * 0.26f + (if (lidAngle < 0f) -h * 0.06f else 0f)
        val tiltDy = (lidAngle / 24f) * (h * 0.09f)
        drawLine(
            color = tint,
            start = Offset(w * 0.16f, lidY + tiltDy),
            end = Offset(w * 0.84f, lidY - tiltDy),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.38f, lidY - h * 0.12f),
            end = Offset(w * 0.62f, lidY - h * 0.12f),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )

        // Bin body
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.24f, h * 0.36f),
            size = Size(w * 0.52f, h * 0.52f),
            cornerRadius = CornerRadius(w * 0.10f, w * 0.10f),
            style = Stroke(width = stroke)
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.42f, h * 0.48f),
            end = Offset(w * 0.42f, h * 0.74f),
            strokeWidth = stroke * 0.85f,
            cap = StrokeCap.Round
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.58f, h * 0.48f),
            end = Offset(w * 0.58f, h * 0.74f),
            strokeWidth = stroke * 0.85f,
            cap = StrokeCap.Round
        )
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawSparkleStar(
    center: Offset,
    radius: Float,
    color: Color
) {
    val path = Path()
    for (i in 0 until 8) {
        val r = if (i % 2 == 0) radius else radius * 0.36f
        val angle = (i * 45.0) * (PI / 180.0)
        val x = center.x + (cos(angle) * r).toFloat()
        val y = center.y + (sin(angle) * r).toFloat()
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.close()
    drawPath(path, color = color)
}
