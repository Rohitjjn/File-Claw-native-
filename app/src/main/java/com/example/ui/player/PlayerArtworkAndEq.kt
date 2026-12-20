package com.example.ui.player

import android.graphics.Bitmap
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.audio.EditorialTrackVariant
import kotlinx.coroutines.isActive

private val VinylCenterTone = Color(0xFF292725)
private val VinylMidTone = Color(0xFF171615)
private val VinylRimHighlight = Color(0xFF2E2C29)
private val VinylOuterEdge = Color(0xFF141312)
private val VinylLabelInk = Color(0xFFFAF9F6)
private val VinylSpindleInk = Color(0xFF1A1918)

/**
 * Main artwork frame (`22.dp` rounded square) displaying either decoded embedded
 * album art (`<= 512 px`) or the tactile editorial Canvas vinyl disc spinning at
 * `360 deg / 26 s` only while playing (holding its angle seamlessly when paused).
 */
@Composable
fun EditorialArtworkFrame(
    variant: EditorialTrackVariant,
    editionText: String,
    artworkBitmap: Bitmap?,
    isPlaying: Boolean,
    contentDescription: String,
    modifier: Modifier = Modifier
) {
    val colors = LocalEditorialColors.current
    val frameShape = RoundedCornerShape(22.dp)
    val startColor = Color(variant.startHex)
    val endColor = Color(variant.endHex)
    val accentColor = Color(variant.accentHex)

    var rotationDeg by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(isPlaying) {
        if (!isPlaying) return@LaunchedEffect
        var lastFrameNanos = 0L
        while (isActive) {
            withFrameNanos { frameNanos ->
                if (lastFrameNanos != 0L) {
                    val deltaSec = (frameNanos - lastFrameNanos) / 1_000_000_000f
                    rotationDeg = (rotationDeg + deltaSec * (360f / 12f)) % 360f
                }
                lastFrameNanos = frameNanos
            }
        }
    }

    val dynamicColors = LocalPlayerDynamicColors.current
    val glowColor = if (isPlaying) {
        if (dynamicColors.isFromArtwork) dynamicColors.dominant.copy(alpha = 0.28f) else colors.terracottaGlow
    } else {
        Color.Transparent
    }

    Surface(
        shape = frameShape,
        border = BorderStroke(1.dp, colors.hairline),
        color = startColor,
        modifier = modifier
            .aspectRatio(1f)
            .shadow(
                elevation = if (isPlaying) 16.dp else 4.dp,
                shape = frameShape,
                ambientColor = glowColor,
                spotColor = if (isPlaying) glowColor else colors.ink.copy(alpha = 0.08f)
            )
    ) {
        androidx.compose.animation.Crossfade(
            targetState = artworkBitmap,
            animationSpec = tween(durationMillis = 180),
            label = "artwork_frame_crossfade"
        ) { bmp ->
        if (bmp != null && !bmp.isRecycled) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(frameShape)
            )
        } else {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.linearGradient(
                            colors = listOf(startColor, endColor)
                        )
                    )
                    .padding(20.dp)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxSize(0.82f)
                        .graphicsLayer { rotationZ = rotationDeg }
                        .shadow(elevation = 10.dp, shape = CircleShape)
                        .clip(CircleShape)
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val radius = size.minDimension / 2f
                        val center = Offset(size.width / 2f, size.height / 2f)

                        // Radial vinyl body
                        drawCircle(
                            brush = Brush.radialGradient(
                                colorStops = arrayOf(
                                    0.00f to VinylCenterTone,
                                    0.58f to VinylMidTone,
                                    0.60f to VinylRimHighlight,
                                    1.00f to VinylOuterEdge
                                ),
                                center = center,
                                radius = radius
                            ),
                            radius = radius,
                            center = center
                        )

                        // Three subtle concentric groove rings (11%, 20%, 29% inset)
                        val strokeWidth = 1.dp.toPx()
                        drawCircle(
                            color = Color.White.copy(alpha = 0.06f),
                            radius = radius * (1f - 0.11f),
                            center = center,
                            style = Stroke(strokeWidth)
                        )
                        drawCircle(
                            color = Color.White.copy(alpha = 0.05f),
                            radius = radius * (1f - 0.20f),
                            center = center,
                            style = Stroke(strokeWidth)
                        )
                        drawCircle(
                            color = Color.White.copy(alpha = 0.06f),
                            radius = radius * (1f - 0.29f),
                            center = center,
                            style = Stroke(strokeWidth)
                        )

                        // Subtle outer rim highlight
                        drawCircle(
                            color = Color.White.copy(alpha = 0.08f),
                            radius = radius - strokeWidth / 2f,
                            center = center,
                            style = Stroke(strokeWidth)
                        )
                    }

                    // 38% terracotta / variant center label
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxSize(0.38f)
                            .clip(CircleShape)
                            .background(accentColor)
                            .padding(4.dp)
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text(
                                text = "SIDE A",
                                fontFamily = EditorialFonts.Mono,
                                fontSize = 7.sp,
                                letterSpacing = 1.1.sp,
                                color = VinylLabelInk.copy(alpha = 0.88f),
                                maxLines = 1
                            )
                            Text(
                                text = editionText,
                                fontFamily = EditorialFonts.Serif,
                                fontStyle = FontStyle.Italic,
                                fontWeight = FontWeight.Medium,
                                fontSize = 12.sp,
                                lineHeight = 14.sp,
                                color = VinylLabelInk,
                                maxLines = 1,
                                overflow = TextOverflow.Clip
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(VinylSpindleInk)
                                    .border(
                                        width = 1.dp,
                                        color = Color.White.copy(alpha = 0.28f),
                                        shape = CircleShape
                                    )
                            )
                        }
                    }
                }
            }
        }
        }
    }
}

/**
 * Staggered 3-bar mini equalizer shown inside the active playing playlist row.
 * Animates only when [isPlaying] is true (`0.75s`, `0.55s`, `0.85s`).
 */
@Composable
fun MiniEqualizerBars(
    isPlaying: Boolean,
    barColor: Color,
    modifier: Modifier = Modifier
) {
    if (!isPlaying) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.Bottom,
            modifier = modifier.height(10.dp)
        ) {
            repeat(3) {
                Box(
                    modifier = Modifier
                        .width(2.5.dp)
                        .fillMaxHeight(0.32f)
                        .clip(CircleShape)
                        .background(barColor)
                )
            }
        }
        return
    }

    val transition = rememberInfiniteTransition(label = "mini_eq")
    val bar1 by transition.animateFloat(
        initialValue = 0.30f,
        targetValue = 1.00f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 750, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "eq_bar_1"
    )
    val bar2 by transition.animateFloat(
        initialValue = 0.30f,
        targetValue = 1.00f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 550, delayMillis = 150, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "eq_bar_2"
    )
    val bar3 by transition.animateFloat(
        initialValue = 0.30f,
        targetValue = 1.00f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 850, delayMillis = 250, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "eq_bar_3"
    )

    Row(
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.Bottom,
        modifier = modifier.height(10.dp)
    ) {
        listOf(bar1, bar2, bar3).forEach { heightFraction ->
            Box(
                modifier = Modifier
                    .width(2.5.dp)
                    .fillMaxHeight(heightFraction)
                    .clip(CircleShape)
                    .background(barColor)
            )
        }
    }
}
