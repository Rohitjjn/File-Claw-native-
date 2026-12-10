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
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.domain.filemanager.CleanCategoryType
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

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
    size: Dp = 108.dp
) {
    val primary = MaterialTheme.colorScheme.primary
    val tertiary = Color(0xFF2EA44F)
    val surfaceVariant = MaterialTheme.colorScheme.surfaceVariant
    val onPrimary = MaterialTheme.colorScheme.onPrimary

    val pulseScale = if (animationsEnabled) {
        val infinite = rememberInfiniteTransition(label = "clean_hero_pulse")
        val value by infinite.animateFloat(
            initialValue = 0.97f,
            targetValue = 1.03f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2200, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "clean_hero_scale"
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
                    scaleX = pulseScale
                    scaleY = pulseScale
                }
        ) {
            val w = this.size.width
            val h = this.size.height
            val cx = w / 2f
            val cy = h / 2f
            val ringStroke = w * 0.085f
            val arcPad = ringStroke * 0.85f
            val arcSize = Size(w - arcPad * 2f, h - arcPad * 2f)

            // Track ring
            drawArc(
                color = surfaceVariant.copy(alpha = 0.65f),
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = Offset(arcPad, arcPad),
                size = arcSize,
                style = Stroke(width = ringStroke, cap = StrokeCap.Round)
            )

            // Active sweep arc
            val sweep = (progressFraction.coerceIn(0.14f, 1f)) * 360f
            drawArc(
                brush = Brush.sweepGradient(
                    colors = listOf(primary, tertiary, primary)
                ),
                startAngle = -90f,
                sweepAngle = sweep,
                useCenter = false,
                topLeft = Offset(arcPad, arcPad),
                size = arcSize,
                style = Stroke(width = ringStroke, cap = StrokeCap.Round)
            )

            // Soft inner medallion
            drawCircle(
                color = primary.copy(alpha = 0.14f),
                radius = w * 0.34f,
                center = Offset(cx, cy)
            )

            // Stylized modern broom tilted cleanly inside the ring
            rotate(degrees = -26f, pivot = Offset(cx, cy)) {
                val handleW = w * 0.058f
                val handleH = h * 0.25f
                drawRoundRect(
                    color = primary,
                    topLeft = Offset(cx - handleW / 2f, cy - h * 0.24f),
                    size = Size(handleW, handleH),
                    cornerRadius = CornerRadius(handleW / 2f, handleW / 2f)
                )
                // Collar band
                val collarW = w * 0.22f
                val collarH = h * 0.052f
                drawRoundRect(
                    color = tertiary,
                    topLeft = Offset(cx - collarW / 2f, cy - h * 0.01f),
                    size = Size(collarW, collarH),
                    cornerRadius = CornerRadius(collarH / 2f, collarH / 2f)
                )
                // Sweeper bristles trapezoid
                val brushPath = Path().apply {
                    moveTo(cx - w * 0.11f, cy + h * 0.045f)
                    lineTo(cx + w * 0.11f, cy + h * 0.045f)
                    lineTo(cx + w * 0.17f, cy + h * 0.22f)
                    lineTo(cx - w * 0.17f, cy + h * 0.22f)
                    close()
                }
                drawPath(brushPath, color = primary)

                // Bristle notch lines
                drawLine(
                    color = onPrimary.copy(alpha = 0.85f),
                    start = Offset(cx - w * 0.055f, cy + h * 0.12f),
                    end = Offset(cx - w * 0.075f, cy + h * 0.22f),
                    strokeWidth = w * 0.022f,
                    cap = StrokeCap.Round
                )
                drawLine(
                    color = onPrimary.copy(alpha = 0.85f),
                    start = Offset(cx + w * 0.055f, cy + h * 0.12f),
                    end = Offset(cx + w * 0.075f, cy + h * 0.22f),
                    strokeWidth = w * 0.022f,
                    cap = StrokeCap.Round
                )
            }

            // Crisp four-point sparkle
            drawSparkleStar(
                center = Offset(cx + w * 0.20f, cy - h * 0.19f),
                radius = w * 0.068f,
                color = tertiary
            )
        }
    }
}

@Composable
fun CleanRadarScanIllustration(
    animationsEnabled: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = 108.dp
) {
    val primary = MaterialTheme.colorScheme.primary
    val accent = Color(0xFF1A73E8)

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
        // Static concentric radar rings
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = this.size.width
            val cx = w / 2f
            val cy = this.size.height / 2f
            val stroke = w * 0.024f

            drawCircle(
                color = primary.copy(alpha = 0.10f),
                radius = w * 0.44f,
                center = Offset(cx, cy)
            )
            listOf(0.43f, 0.30f, 0.17f).forEachIndexed { idx, frac ->
                drawCircle(
                    color = primary.copy(alpha = 0.25f + idx * 0.14f),
                    radius = w * frac,
                    center = Offset(cx, cy),
                    style = Stroke(width = stroke)
                )
            }
            drawCircle(
                color = primary,
                radius = w * 0.065f,
                center = Offset(cx, cy)
            )
        }

        // Rotating sweep arm using graphicsLayer (zero draw-scope reallocation)
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    rotationZ = sweepAngle
                }
        ) {
            val w = this.size.width
            val cx = w / 2f
            val cy = this.size.height / 2f
            drawArc(
                brush = Brush.sweepGradient(
                    0.0f to Color.Transparent,
                    0.75f to accent.copy(alpha = 0.04f),
                    1.0f to primary.copy(alpha = 0.45f)
                ),
                startAngle = -90f,
                sweepAngle = 90f,
                useCenter = true,
                topLeft = Offset(w * 0.07f, w * 0.07f),
                size = Size(w * 0.86f, w * 0.86f)
            )
            drawLine(
                color = primary,
                start = Offset(cx, cy),
                end = Offset(cx, w * 0.08f),
                strokeWidth = w * 0.036f,
                cap = StrokeCap.Round
            )
            drawCircle(
                color = accent,
                radius = w * 0.042f,
                center = Offset(cx + w * 0.21f, cy - w * 0.21f)
            )
        }
    }
}

@Composable
fun CleanAllClearCelebrationIllustration(
    animationsEnabled: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = 104.dp
) {
    val emerald = Color(0xFF2EA44F)
    val warmGold = Color(0xFFE86C3A)
    val sky = Color(0xFF1A73E8)

    val bobScale = if (animationsEnabled) {
        val infinite = rememberInfiniteTransition(label = "clean_celebration")
        val value by infinite.animateFloat(
            initialValue = 0.96f,
            targetValue = 1.04f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1800, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "clean_celebration_scale"
        )
        value
    } else {
        1f
    }

    Canvas(
        modifier = modifier
            .size(size)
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
            color = emerald.copy(alpha = 0.14f),
            radius = w * 0.42f,
            center = Offset(cx, cy)
        )
        drawCircle(
            color = emerald,
            radius = w * 0.30f,
            center = Offset(cx, cy)
        )

        val checkPath = Path().apply {
            moveTo(cx - w * 0.13f, cy + h * 0.01f)
            lineTo(cx - w * 0.03f, cy + h * 0.11f)
            lineTo(cx + w * 0.14f, cy - h * 0.09f)
        }
        drawPath(
            path = checkPath,
            color = Color.White,
            style = Stroke(
                width = w * 0.07f,
                cap = StrokeCap.Round,
                join = StrokeJoin.Round
            )
        )

        drawSparkleStar(
            center = Offset(cx - w * 0.34f, cy - h * 0.28f),
            radius = w * 0.065f,
            color = warmGold
        )
        drawSparkleStar(
            center = Offset(cx + w * 0.35f, cy - h * 0.25f),
            radius = w * 0.055f,
            color = sky
        )
        drawCircle(
            color = emerald,
            radius = w * 0.038f,
            center = Offset(cx + w * 0.36f, cy + h * 0.26f)
        )
    }
}

@Composable
fun CleanCategoryIllustration(
    category: CleanCategoryType,
    selectedCount: Int,
    animationsEnabled: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = 46.dp
) {
    val lidProgress by animateFloatAsState(
        targetValue = if (category == CleanCategoryType.JUNK_AND_EMPTY && selectedCount > 0) 1f else 0f,
        animationSpec = tween(durationMillis = if (animationsEnabled) 260 else 0),
        label = "junk_lid_open"
    )

    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val pad = w * 0.06f
        val r = w * 0.24f
        val bgColor = when (category) {
            CleanCategoryType.LARGE_FILES -> Color(0xFF651FFF)
            CleanCategoryType.DUPLICATES -> Color(0xFF1A73E8)
            CleanCategoryType.JUNK_AND_EMPTY -> Color(0xFFE86C3A)
            CleanCategoryType.OLD_DOWNLOADS -> Color(0xFFCC785C)
            CleanCategoryType.INSTALLED_APKS -> Color(0xFF2EA44F)
            CleanCategoryType.SCREENSHOTS_AND_WHATSAPP -> Color(0xFF00897B)
        }

        drawRoundRect(
            color = bgColor.copy(alpha = 0.14f),
            topLeft = Offset(pad, pad),
            size = Size(w - pad * 2f, h - pad * 2f),
            cornerRadius = CornerRadius(r, r)
        )

        val cx = w / 2f
        val cy = h / 2f

        when (category) {
            CleanCategoryType.LARGE_FILES -> {
                // Layered heavy slab + upward arrow accent
                drawRoundRect(
                    color = bgColor,
                    topLeft = Offset(cx - w * 0.22f, cy - h * 0.24f),
                    size = Size(w * 0.44f, h * 0.48f),
                    cornerRadius = CornerRadius(w * 0.08f, w * 0.08f)
                )
                drawLine(
                    color = Color.White,
                    start = Offset(cx - w * 0.11f, cy - h * 0.06f),
                    end = Offset(cx + w * 0.11f, cy - h * 0.06f),
                    strokeWidth = w * 0.06f,
                    cap = StrokeCap.Round
                )
                drawLine(
                    color = Color.White,
                    start = Offset(cx - w * 0.11f, cy + h * 0.08f),
                    end = Offset(cx + w * 0.05f, cy + h * 0.08f),
                    strokeWidth = w * 0.06f,
                    cap = StrokeCap.Round
                )
            }

            CleanCategoryType.DUPLICATES -> {
                // Two overlapping file cards
                drawRoundRect(
                    color = bgColor.copy(alpha = 0.55f),
                    topLeft = Offset(cx - w * 0.24f, cy - h * 0.25f),
                    size = Size(w * 0.34f, h * 0.40f),
                    cornerRadius = CornerRadius(w * 0.07f, w * 0.07f)
                )
                drawRoundRect(
                    color = bgColor,
                    topLeft = Offset(cx - w * 0.10f, cy - h * 0.13f),
                    size = Size(w * 0.34f, h * 0.40f),
                    cornerRadius = CornerRadius(w * 0.07f, w * 0.07f)
                )
                drawLine(
                    color = Color.White,
                    start = Offset(cx - w * 0.01f, cy + h * 0.04f),
                    end = Offset(cx + w * 0.15f, cy + h * 0.04f),
                    strokeWidth = w * 0.05f,
                    cap = StrokeCap.Round
                )
                drawLine(
                    color = Color.White,
                    start = Offset(cx - w * 0.01f, cy + h * 0.14f),
                    end = Offset(cx + w * 0.15f, cy + h * 0.14f),
                    strokeWidth = w * 0.05f,
                    cap = StrokeCap.Round
                )
            }

            CleanCategoryType.JUNK_AND_EMPTY -> {
                // Bin body + animated hinged lid
                val bodyW = w * 0.36f
                val bodyH = h * 0.33f
                val bodyTop = cy - h * 0.04f
                drawRoundRect(
                    color = bgColor,
                    topLeft = Offset(cx - bodyW / 2f, bodyTop),
                    size = Size(bodyW, bodyH),
                    cornerRadius = CornerRadius(w * 0.06f, w * 0.06f)
                )
                drawLine(
                    color = Color.White,
                    start = Offset(cx - w * 0.065f, bodyTop + bodyH * 0.26f),
                    end = Offset(cx - w * 0.065f, bodyTop + bodyH * 0.76f),
                    strokeWidth = w * 0.042f,
                    cap = StrokeCap.Round
                )
                drawLine(
                    color = Color.White,
                    start = Offset(cx + w * 0.065f, bodyTop + bodyH * 0.26f),
                    end = Offset(cx + w * 0.065f, bodyTop + bodyH * 0.76f),
                    strokeWidth = w * 0.042f,
                    cap = StrokeCap.Round
                )
                // Hinged lid rotates open on left pivot when selectedCount > 0
                val lidPivot = Offset(cx - w * 0.22f, bodyTop - h * 0.04f)
                rotate(degrees = -28f * lidProgress, pivot = lidPivot) {
                    val liftY = -h * 0.05f * lidProgress
                    drawRoundRect(
                        color = bgColor,
                        topLeft = Offset(cx - w * 0.22f, bodyTop - h * 0.10f + liftY),
                        size = Size(w * 0.44f, h * 0.075f),
                        cornerRadius = CornerRadius(w * 0.04f, w * 0.04f)
                    )
                    drawRoundRect(
                        color = bgColor,
                        topLeft = Offset(cx - w * 0.09f, bodyTop - h * 0.16f + liftY),
                        size = Size(w * 0.18f, h * 0.065f),
                        cornerRadius = CornerRadius(w * 0.03f, w * 0.03f)
                    )
                }
            }

            CleanCategoryType.OLD_DOWNLOADS -> {
                // Download tray + arrow
                val stroke = w * 0.075f
                drawLine(
                    color = bgColor,
                    start = Offset(cx, cy - h * 0.22f),
                    end = Offset(cx, cy + h * 0.07f),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round
                )
                val arrow = Path().apply {
                    moveTo(cx - w * 0.14f, cy - h * 0.04f)
                    lineTo(cx, cy + h * 0.10f)
                    lineTo(cx + w * 0.14f, cy - h * 0.04f)
                }
                drawPath(
                    arrow,
                    color = bgColor,
                    style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
                drawLine(
                    color = bgColor,
                    start = Offset(cx - w * 0.20f, cy + h * 0.21f),
                    end = Offset(cx + w * 0.20f, cy + h * 0.21f),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round
                )
            }

            CleanCategoryType.INSTALLED_APKS -> {
                // Android dome + installed checkmark dot
                val domeW = w * 0.44f
                val domeH = h * 0.24f
                val domeTop = cy - h * 0.06f
                drawLine(
                    color = bgColor,
                    start = Offset(cx - domeW * 0.25f, domeTop + domeH * 0.1f),
                    end = Offset(cx - domeW * 0.40f, domeTop - domeH * 0.35f),
                    strokeWidth = w * 0.045f,
                    cap = StrokeCap.Round
                )
                drawLine(
                    color = bgColor,
                    start = Offset(cx + domeW * 0.25f, domeTop + domeH * 0.1f),
                    end = Offset(cx + domeW * 0.40f, domeTop - domeH * 0.35f),
                    strokeWidth = w * 0.045f,
                    cap = StrokeCap.Round
                )
                drawArc(
                    color = bgColor,
                    startAngle = 180f,
                    sweepAngle = 180f,
                    useCenter = true,
                    topLeft = Offset(cx - domeW / 2f, domeTop),
                    size = Size(domeW, domeH * 1.85f)
                )
                drawCircle(
                    color = Color.White,
                    radius = w * 0.032f,
                    center = Offset(cx - domeW * 0.18f, domeTop + domeH * 0.56f)
                )
                drawCircle(
                    color = Color.White,
                    radius = w * 0.032f,
                    center = Offset(cx + domeW * 0.18f, domeTop + domeH * 0.56f)
                )
            }

            CleanCategoryType.SCREENSHOTS_AND_WHATSAPP -> {
                // Media gallery tile with crisp mountain peak
                val boxSize = w * 0.48f
                val left = cx - boxSize / 2f
                val top = cy - boxSize / 2f
                drawRoundRect(
                    color = bgColor,
                    topLeft = Offset(left, top),
                    size = Size(boxSize, boxSize),
                    cornerRadius = CornerRadius(w * 0.10f, w * 0.10f)
                )
                val peak = Path().apply {
                    moveTo(left + boxSize * 0.16f, top + boxSize * 0.78f)
                    lineTo(left + boxSize * 0.42f, top + boxSize * 0.40f)
                    lineTo(left + boxSize * 0.58f, top + boxSize * 0.60f)
                    lineTo(left + boxSize * 0.68f, top + boxSize * 0.48f)
                    lineTo(left + boxSize * 0.84f, top + boxSize * 0.78f)
                    close()
                }
                drawPath(peak, color = Color.White)
                drawCircle(
                    color = Color.White,
                    radius = boxSize * 0.09f,
                    center = Offset(left + boxSize * 0.70f, top + boxSize * 0.28f)
                )
            }
        }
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
