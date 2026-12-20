package com.example.ui.player

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.audio.AudioFilePolicy
import kotlin.math.roundToInt

@Composable
internal fun EditorialCircleIconButton(
    onClick: () -> Unit,
    contentDescription: String,
    testTag: String,
    content: @Composable () -> Unit
) {
    val colors = LocalEditorialColors.current
    IconButton(
        onClick = onClick,
        modifier = Modifier
            .semantics { this.contentDescription = contentDescription }
            .testTag(testTag)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(colors.elevated)
                .border(1.dp, colors.hairline, CircleShape)
        ) {
            content()
        }
    }
}

@Composable
internal fun EditorialControlButton(
    active: Boolean,
    visualSizeDp: Int,
    onClick: () -> Unit,
    contentDescription: String,
    testTag: String,
    content: @Composable (tint: Color) -> Unit
) {
    val colors = LocalEditorialColors.current
    val tint = if (active) colors.terracotta else colors.secondary
    val bg = if (active) colors.terracottaTint else Color.Transparent

    IconButton(
        onClick = onClick,
        modifier = Modifier
            .semantics { this.contentDescription = contentDescription }
            .testTag(testTag)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(visualSizeDp.dp)
                .clip(CircleShape)
                .background(bg)
        ) {
            content(tint)
        }
    }
}

@Composable
internal fun EditorialSeekBar(
    positionMs: Long,
    durationMs: Long,
    isDragging: Boolean,
    enabled: Boolean,
    onScrubStart: (Long) -> Unit,
    onScrubChange: (Long) -> Unit,
    onScrubEnd: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalEditorialColors.current
    var trackWidthPx by remember { mutableFloatStateOf(1f) }
    val thumbScale by animateFloatAsState(
        targetValue = if (isDragging) 1.22f else 1f,
        animationSpec = tween(150),
        label = "thumb_scale"
    )
    val fraction = if (durationMs > 0L) {
        (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    var localDragX by remember { mutableFloatStateOf(0f) }

    Column(modifier = modifier) {
        Box(
            contentAlignment = Alignment.CenterStart,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .onSizeChanged { trackWidthPx = it.width.toFloat().coerceAtLeast(1f) }
                .pointerInput(enabled, durationMs) {
                    if (!enabled) return@pointerInput
                    detectTapGestures { offset ->
                        val ratio = (offset.x / trackWidthPx).coerceIn(0f, 1f)
                        val target = (ratio * durationMs).toLong()
                        onScrubEnd(target)
                    }
                }
                .pointerInput(enabled, durationMs) {
                    if (!enabled) return@pointerInput
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            localDragX = offset.x.coerceIn(0f, trackWidthPx)
                            val target = ((localDragX / trackWidthPx) * durationMs).toLong()
                            onScrubStart(target)
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            localDragX = (localDragX + dragAmount).coerceIn(0f, trackWidthPx)
                            val target = ((localDragX / trackWidthPx) * durationMs).toLong()
                            onScrubChange(target)
                        },
                        onDragEnd = {
                            val target = ((localDragX / trackWidthPx) * durationMs).toLong()
                            onScrubEnd(target)
                        },
                        onDragCancel = {
                            val target = ((localDragX / trackWidthPx) * durationMs).toLong()
                            onScrubEnd(target)
                        }
                    )
                }
                .testTag("player_progress_track")
        ) {
            // 5.dp background track
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .clip(CircleShape)
                    .background(colors.hairline)
            ) {
                // Active terracotta fill
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction)
                        .height(5.dp)
                        .clip(CircleShape)
                        .background(colors.terracotta)
                )
            }

            // 14.dp white thumb with 2.5.dp terracotta border, scaling 1.22x while dragging
            val thumbRadiusPx = with(LocalDensity.current) { 7.dp.toPx() }
            val minThumbX = thumbRadiusPx
            val maxThumbX = (trackWidthPx - thumbRadiusPx).coerceAtLeast(minThumbX)
            val thumbOffsetX = (fraction * trackWidthPx).coerceIn(minThumbX, maxThumbX).roundToInt()
            Box(
                modifier = Modifier
                    .offset { IntOffset(x = thumbOffsetX, y = 0) }
                    .offset(x = (-7).dp)
                    .scale(thumbScale)
                    .size(14.dp)
                    .shadow(3.dp, CircleShape)
                    .clip(CircleShape)
                    .background(colors.surface)
                    .border(2.5.dp, colors.terracotta, CircleShape)
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = AudioFilePolicy.formatTimestamp(positionMs),
                fontFamily = EditorialFonts.Mono,
                fontSize = 11.sp,
                color = colors.secondary,
                modifier = Modifier.testTag("player_elapsed_time")
            )
            Text(
                text = AudioFilePolicy.formatTimestamp(durationMs),
                fontFamily = EditorialFonts.Mono,
                fontSize = 11.sp,
                color = colors.secondary,
                modifier = Modifier.testTag("player_total_time")
            )
        }
    }
}
