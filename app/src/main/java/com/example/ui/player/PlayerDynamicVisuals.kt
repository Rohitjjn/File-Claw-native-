package com.example.ui.player

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.sin

/**
 * Artwork-driven decorative backdrop positioned behind the main editorial player card.
 *
 * Combines a soft dominant-color gradient (alpha <= 0.35) with a downscaled (`64px`)
 * artwork wash (`Modifier.blur` on API 31+, plain scaled bitmap below at alpha 0.30).
 */
@Composable
fun PlayerDynamicBackdrop(
    trackKey: String?,
    artworkBitmap: Bitmap?,
    paperColor: Color,
    dynamicColors: PlayerDynamicColors,
    modifier: Modifier = Modifier
) {
    var downscaledArt by remember(trackKey) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(trackKey, artworkBitmap) {
        val src = artworkBitmap
        if (src == null || src.isRecycled) {
            downscaledArt = null
            return@LaunchedEffect
        }
        downscaledArt = withContext(Dispatchers.Default) {
            runCatching {
                val target = 64
                if (src.width <= target && src.height <= target) {
                    src
                } else {
                    Bitmap.createScaledBitmap(src, target, target, true)
                }
            }.getOrNull()
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .testTag("player_dynamic_backdrop")
    ) {
        Crossfade(
            targetState = Pair(trackKey, downscaledArt),
            animationSpec = tween(durationMillis = 220),
            label = "dynamic_art_backdrop"
        ) { (_, art) ->
            Box(modifier = Modifier.fillMaxSize()) {
                if (art != null && !art.isRecycled) {
                    val blurModifier = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        Modifier.blur(radius = 28.dp)
                    } else {
                        Modifier
                    }
                    Image(
                        bitmap = art.asImageBitmap(),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .then(blurModifier)
                            .alpha(0.30f)
                    )
                }
                // Soft dominant-to-paper gradient wash keeping foreground contrast crisp.
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colorStops = arrayOf(
                                    0.00f to dynamicColors.dominant.copy(alpha = 0.28f),
                                    0.42f to dynamicColors.dominant.copy(alpha = 0.14f),
                                    0.82f to paperColor.copy(alpha = 0.88f),
                                    1.00f to paperColor
                                )
                            )
                        )
                )
            }
        }
    }
}

/**
 * Purely time-driven decorative 4-bar playback indicator (no audio sampling,
 * no microphone permission required).
 *
 * Cycles over `0.9s` using staggered sine offsets (`4.dp`–`14.dp`) while playing;
 * rests steadily at ~40% height (`6.dp`) when paused.
 */
@Composable
fun NowPlayingBars(
    isPlaying: Boolean,
    barColor: Color,
    modifier: Modifier = Modifier,
    withTestTag: Boolean = true
) {
    val tagModifier = if (withTestTag) modifier.testTag("player_now_playing_bars") else modifier

    if (!isPlaying) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = tagModifier.height(14.dp)
        ) {
            repeat(4) {
                Box(
                    modifier = Modifier
                        .width(2.5.dp)
                        .height(5.6.dp)
                        .clip(CircleShape)
                        .background(barColor.copy(alpha = 0.72f))
                )
            }
        }
        return
    }

    val transition = rememberInfiniteTransition(label = "now_playing_bars")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "now_playing_phase"
    )

    val phaseOffsets = remember { floatArrayOf(0f, 1.35f, 2.75f, 4.10f) }

    Row(
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = tagModifier.height(14.dp)
    ) {
        phaseOffsets.forEach { offset ->
            val wave = (sin(phase + offset) + 1f) / 2f
            val barHeightDp = 4f + wave * 10f
            Box(
                modifier = Modifier
                    .width(2.5.dp)
                    .height(barHeightDp.dp)
                    .clip(CircleShape)
                    .background(barColor)
            )
        }
    }
}
