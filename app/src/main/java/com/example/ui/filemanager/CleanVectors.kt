package com.example.ui.filemanager

import android.graphics.BitmapFactory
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
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.filemanager.CleanCategoryType
import com.example.ui.theme.ClaudeOnyx
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Clean-specific palette. Strictly no orange/amber/tangerine/coral.
 * Allowed: black/white/neutral greys, blue, green, red (where appropriate).
 */
object CleanPalette {
    fun isDark(): @Composable () -> Boolean = { MaterialTheme.colorScheme.background == ClaudeOnyx }

    @Composable
    fun accent(): Color {
        val dark = MaterialTheme.colorScheme.background == ClaudeOnyx
        return if (dark) Color(0xFF5B9BFF) else Color(0xFF1E63D8)
    }

    @Composable
    fun accentSoft(): Color {
        val dark = MaterialTheme.colorScheme.background == ClaudeOnyx
        return if (dark) Color(0xFF1B2D45) else Color(0xFFDCEBFF)
    }

    @Composable
    fun success(): Color {
        val dark = MaterialTheme.colorScheme.background == ClaudeOnyx
        return if (dark) Color(0xFF56C288) else Color(0xFF2E7D5B)
    }

    @Composable
    fun successSoft(): Color {
        val dark = MaterialTheme.colorScheme.background == ClaudeOnyx
        return if (dark) Color(0xFF173328) else Color(0xFFDDF5E8)
    }

    @Composable
    fun danger(): Color {
        val dark = MaterialTheme.colorScheme.background == ClaudeOnyx
        return if (dark) Color(0xFFEF5350) else Color(0xFFD93025)
    }

    @Composable
    fun track(): Color {
        val dark = MaterialTheme.colorScheme.background == ClaudeOnyx
        return if (dark) Color(0xFF3A3D42) else Color(0xFFD7DDE3)
    }

    @Composable
    fun surfaceMuted(): Color {
        val dark = MaterialTheme.colorScheme.background == ClaudeOnyx
        return if (dark) Color(0xFF23262B) else Color(0xFFF3F6F9)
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

/**
 * Renders an offline-rendered 3D sprite-sheet animation (exported via Three.js pipeline).
 * Falls back to a static poster frame when animations are disabled (reduced motion) or
 * when the sprite sheet fails to decode.
 */
@Composable
fun AnimatedSpriteImage(
    spriteSheetResId: Int,
    posterResId: Int,
    frameCount: Int,
    columns: Int,
    frameDurationMs: Int,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    animationsEnabled: Boolean = true
) {
    val context = LocalContext.current
    val spriteBitmap by produceState<ImageBitmap?>(initialValue = null, spriteSheetResId) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                BitmapFactory.decodeResource(context.resources, spriteSheetResId)?.asImageBitmap()
            }.getOrNull()
        }
    }

    if (!animationsEnabled || spriteBitmap == null || frameCount <= 1) {
        // Static poster (or fallback while sheet loads)
        Image(
            painter = painterResource(id = posterResId),
            contentDescription = contentDescription,
            contentScale = ContentScale.Crop,
            modifier = modifier
        )
        return
    }

    val sheet = spriteBitmap!!
    val rows = (frameCount + columns - 1) / columns
    val frameW = sheet.width / columns
    val frameH = sheet.height / rows
    var frameIndex by remember(spriteSheetResId) { mutableIntStateOf(0) }

    LaunchedEffect(spriteSheetResId, animationsEnabled, frameCount, frameDurationMs) {
        if (!animationsEnabled || frameCount <= 1) return@LaunchedEffect
        val frameNanos = frameDurationMs * 1_000_000L
        var lastFrameNanos = 0L
        var acc = 0L
        while (isActive) {
            val now = withFrameNanos { it }
            if (lastFrameNanos == 0L) {
                lastFrameNanos = now
            } else {
                acc += (now - lastFrameNanos)
                lastFrameNanos = now
                if (acc >= frameNanos) {
                    val steps = (acc / frameNanos).toInt().coerceAtLeast(1)
                    acc -= frameNanos * steps
                    frameIndex = (frameIndex + steps) % frameCount
                }
            }
        }
    }

    val srcX = (frameIndex % columns) * frameW
    val srcY = (frameIndex / columns) * frameH

    Canvas(modifier = modifier) {
        drawImage(
            image = sheet,
            srcOffset = IntOffset(srcX, srcY),
            srcSize = IntSize(frameW, frameH),
            dstSize = IntSize(size.width.toInt().coerceAtLeast(1), size.height.toInt().coerceAtLeast(1))
        )
    }
}

@Composable
fun CleanHeroBroomRingIllustration(
    progressFraction: Float,
    animationsEnabled: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = 116.dp
) {
    val isDark = MaterialTheme.colorScheme.background == ClaudeOnyx
    val accent = CleanPalette.accent()
    val success = CleanPalette.success()
    val trackColor = CleanPalette.track()
    val innerBg = if (isDark) Color(0xFF1E242B) else Color(0xFFF1F6FA)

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
                color = trackColor.copy(alpha = 0.55f),
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = Offset(arcPad, arcPad),
                size = arcSize,
                style = Stroke(width = ringStroke, cap = StrokeCap.Round)
            )

            val sweep = (progressFraction.coerceIn(0.16f, 1f)) * 360f
            drawArc(
                brush = Brush.sweepGradient(
                    colors = listOf(accent, success, accent)
                ),
                startAngle = -90f,
                sweepAngle = sweep,
                useCenter = false,
                topLeft = Offset(arcPad, arcPad),
                size = arcSize,
                style = Stroke(width = ringStroke, cap = StrokeCap.Round)
            )
        }

        Box(
            modifier = Modifier
                .size(size * 0.74f)
                .clip(CircleShape)
                .background(innerBg)
                .border(1.dp, accent.copy(alpha = 0.22f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            AnimatedSpriteImage(
                spriteSheetResId = R.drawable.clean_3d_idle_sheet,
                posterResId = R.drawable.clean_3d_idle,
                frameCount = 12,
                columns = 4,
                frameDurationMs = 90,
                contentDescription = null,
                animationsEnabled = animationsEnabled,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(CircleShape)
            )
        }
    }
}

@Composable
fun CleanRadarScanIllustration(
    animationsEnabled: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = 116.dp
) {
    val isDark = MaterialTheme.colorScheme.background == ClaudeOnyx
    val accent = CleanPalette.accent()
    val success = CleanPalette.success()
    val innerBg = if (isDark) Color(0xFF1C232C) else Color(0xFFF0F6FB)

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

    val pulse = if (animationsEnabled) {
        val infinite = rememberInfiniteTransition(label = "clean_radar_pulse")
        val v by infinite.animateFloat(
            initialValue = 0.92f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "clean_radar_pulse_v"
        )
        v
    } else 1f

    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = this.size.width
            val cx = w / 2f
            val cy = this.size.height / 2f
            val stroke = w * 0.022f

            drawCircle(
                color = accent.copy(alpha = 0.08f),
                radius = w * 0.46f * pulse,
                center = Offset(cx, cy)
            )
            listOf(0.45f, 0.36f, 0.27f).forEachIndexed { idx, frac ->
                drawCircle(
                    color = accent.copy(alpha = 0.16f + (2 - idx) * 0.07f),
                    radius = w * frac,
                    center = Offset(cx, cy),
                    style = Stroke(width = stroke)
                )
            }
        }

        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { rotationZ = sweepAngle }
        ) {
            val w = this.size.width
            val stroke = w * 0.065f
            val pad = stroke * 0.85f
            drawArc(
                brush = Brush.sweepGradient(
                    0.0f to Color.Transparent,
                    0.70f to success.copy(alpha = 0.20f),
                    1.0f to accent.copy(alpha = 0.95f)
                ),
                startAngle = -90f,
                sweepAngle = 110f,
                useCenter = false,
                topLeft = Offset(pad, pad),
                size = Size(w - pad * 2f, w - pad * 2f),
                style = Stroke(width = stroke, cap = StrokeCap.Round)
            )
        }

        Box(
            modifier = Modifier
                .size(size * 0.72f)
                .clip(CircleShape)
                .background(innerBg)
                .border(1.dp, accent.copy(alpha = 0.28f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            AnimatedSpriteImage(
                spriteSheetResId = R.drawable.clean_3d_scanning_sheet,
                posterResId = R.drawable.clean_3d_scanning,
                frameCount = 12,
                columns = 4,
                frameDurationMs = 85,
                contentDescription = null,
                animationsEnabled = animationsEnabled,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(CircleShape)
            )
        }
    }
}

@Composable
fun CleanAllClearCelebrationIllustration(
    animationsEnabled: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = 112.dp
) {
    val isDark = MaterialTheme.colorScheme.background == ClaudeOnyx
    val success = CleanPalette.success()
    val accent = CleanPalette.accent()
    val innerBg = if (isDark) Color(0xFF1A2A23) else Color(0xFFF0F8F4)

    val bobScale = if (animationsEnabled) {
        val infinite = rememberInfiniteTransition(label = "clean_celebration")
        val value by infinite.animateFloat(
            initialValue = 0.975f,
            targetValue = 1.025f,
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
                color = success.copy(alpha = 0.14f),
                radius = w * 0.46f,
                center = Offset(cx, cy)
            )
            drawCircle(
                color = success.copy(alpha = 0.34f),
                radius = w * 0.41f,
                center = Offset(cx, cy),
                style = Stroke(width = w * 0.026f)
            )
            drawSparkleStar(
                center = Offset(cx - w * 0.36f, cy - h * 0.30f),
                radius = w * 0.058f,
                color = accent
            )
            drawSparkleStar(
                center = Offset(cx + w * 0.37f, cy - h * 0.27f),
                radius = w * 0.050f,
                color = success
            )
            drawSparkleStar(
                center = Offset(cx + w * 0.34f, cy + h * 0.34f),
                radius = w * 0.038f,
                color = accent.copy(alpha = 0.75f)
            )
        }

        Box(
            modifier = Modifier
                .size(size * 0.74f)
                .clip(CircleShape)
                .background(innerBg)
                .border(1.5.dp, success.copy(alpha = 0.40f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            AnimatedSpriteImage(
                spriteSheetResId = R.drawable.clean_3d_all_clean_sheet,
                posterResId = R.drawable.clean_3d_all_clean,
                frameCount = 12,
                columns = 4,
                frameDurationMs = 90,
                contentDescription = null,
                animationsEnabled = animationsEnabled,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(CircleShape)
            )
        }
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
    val isDark = MaterialTheme.colorScheme.background == ClaudeOnyx
    val lidProgress by animateFloatAsState(
        targetValue = if (category == CleanCategoryType.JUNK_AND_EMPTY && selectedCount > 0) 1f else 0f,
        animationSpec = tween(durationMillis = if (animationsEnabled) 260 else 0),
        label = "junk_lid_open"
    )

    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val pad = w * 0.06f
        val r = w * 0.26f
        val bgColor = when (category) {
            CleanCategoryType.LARGE_FILES -> if (isDark) Color(0xFF9E86FF) else Color(0xFF5E35B1)
            CleanCategoryType.DUPLICATES -> if (isDark) Color(0xFF7BA9F7) else Color(0xFF1A73E8)
            // Junk uses red (appropriate for destructive/junk) — NO orange.
            CleanCategoryType.JUNK_AND_EMPTY -> if (isDark) Color(0xFFEF5350) else Color(0xFFD93025)
            // Old downloads uses blue — NO orange/coral.
            CleanCategoryType.OLD_DOWNLOADS -> if (isDark) Color(0xFF5B9BFF) else Color(0xFF1E63D8)
            CleanCategoryType.INSTALLED_APKS -> if (isDark) Color(0xFF56C288) else Color(0xFF2E7D5B)
            CleanCategoryType.SCREENSHOTS_AND_WHATSAPP -> if (isDark) Color(0xFF4DB6AC) else Color(0xFF00897B)
        }

        drawRoundRect(
            color = bgColor.copy(alpha = if (isDark) 0.18f else 0.12f),
            topLeft = Offset(pad, pad),
            size = Size(w - pad * 2f, h - pad * 2f),
            cornerRadius = CornerRadius(r, r)
        )
        drawRoundRect(
            color = bgColor.copy(alpha = if (isDark) 0.30f else 0.20f),
            topLeft = Offset(pad, pad),
            size = Size(w - pad * 2f, h - pad * 2f),
            cornerRadius = CornerRadius(r, r),
            style = Stroke(width = w * 0.022f)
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

@Composable
fun SafeGuardianIllustration(
    animationsEnabled: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = 72.dp
) {
    val isDark = MaterialTheme.colorScheme.background == ClaudeOnyx
    val accent = if (isDark) Color(0xFF5B9BFF) else Color(0xFF1E63D8)
    val innerBg = if (isDark) Color(0xFF1D242C) else Color(0xFFF0F5FA)

    val breathe = if (animationsEnabled) {
        val infinite = rememberInfiniteTransition(label = "safe_guardian_breathe")
        val v by infinite.animateFloat(
            initialValue = 0.985f,
            targetValue = 1.015f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2600, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "safe_guardian_scale"
        )
        v
    } else 1f

    Box(
        modifier = modifier
            .size(size)
            .graphicsLayer {
                scaleX = breathe
                scaleY = breathe
            }
            .clip(RoundedCornerShape(size * 0.28f))
            .background(innerBg)
            .border(1.dp, accent.copy(alpha = 0.22f), RoundedCornerShape(size * 0.28f)),
        contentAlignment = Alignment.Center
    ) {
        AnimatedSpriteImage(
            spriteSheetResId = R.drawable.safe_3d_guardian_sheet,
            posterResId = R.drawable.safe_3d_guardian,
            frameCount = 12,
            columns = 4,
            frameDurationMs = 110,
            contentDescription = null,
            animationsEnabled = animationsEnabled,
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(size * 0.28f))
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
