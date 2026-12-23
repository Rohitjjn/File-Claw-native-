package com.example.ui.video

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.BrightnessMedium
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistPlay
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.video.VideoGesturePolicy
import com.example.core.video.VideoGestureRailPolicy
import com.example.core.video.VideoResumePolicy
import com.example.core.video.VideoScrubPolicy
import com.example.core.video.VideoSeekDirection
import com.example.ui.player.EditorialFonts
import kotlinx.coroutines.delay
import kotlin.math.abs

private val VideoScrimTop = Color(0xCC0B0F17)
private val VideoScrimBottom = Color(0xE60B0F17)
private val VideoCircleBg = Color(0x8A0B0F17)
private val VideoPillBg = Color(0xCC141923)
private val VideoSubtleBorder = Color(0x33FFFFFF)
private val VideoSlateMuted = Color(0xFFCBD5E1)

/** Top editorial bar with circular back, title/folder subtitle, playlist, and anchored overflow slot. */
@Composable
fun VideoTopBar(
    title: String,
    folderName: String,
    onBackClick: () -> Unit,
    onPlaylistClick: () -> Unit,
    onMenuClick: () -> Unit,
    overflowMenu: @Composable () -> Unit = {},
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(colors = listOf(VideoScrimTop, Color.Transparent)))
            .statusBarsPadding()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        VideoCircleIconButton(
            onClick = onBackClick,
            contentDescription = "Back",
            modifier = Modifier.testTag("video_back_button")
        ) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 12.dp)
        ) {
            Text(
                text = title.ifBlank { "Video" },
                fontFamily = EditorialFonts.Serif,
                fontSize = 18.sp,
                fontWeight = FontWeight.Medium,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (folderName.isNotBlank()) {
                Text(
                    text = folderName,
                    fontFamily = EditorialFonts.Sans,
                    fontSize = 12.sp,
                    color = VideoSlateMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        VideoCircleIconButton(
            onClick = onPlaylistClick,
            contentDescription = "Open playlist",
            modifier = Modifier.testTag("video_playlist_open")
        ) {
            Icon(Icons.Default.PlaylistPlay, contentDescription = null, tint = Color.White, modifier = Modifier.size(24.dp))
        }

        Spacer(modifier = Modifier.width(6.dp))

        Box {
            VideoCircleIconButton(
                onClick = onMenuClick,
                contentDescription = "More options",
                modifier = Modifier.testTag("video_menu_open")
            ) {
                Icon(Icons.Default.MoreVert, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
            }
            overflowMenu()
        }
    }
}

/**
 * Bottom scrubber with drag tooltip + buffered bar + EXACTLY 5 transport buttons:
 * `[Track] [Previous] [Play/Pause] [Next] [Rotate]`.
 */
@Composable
fun VideoBottomControls(
    positionMs: Long,
    durationMs: Long,
    bufferedMs: Long,
    isScrubbing: Boolean,
    isPlaying: Boolean,
    isLandscapeLocked: Boolean,
    hasActiveTrackCustomization: Boolean,
    onSeekStart: () -> Unit,
    onSeekChange: (Long) -> Unit,
    onSeekFinish: (Long) -> Unit,
    onOpenTracks: () -> Unit,
    onPreviousClick: () -> Unit,
    onPlayPauseClick: () -> Unit,
    onNextClick: () -> Unit,
    onToggleOrientation: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accent = MaterialTheme.colorScheme.primary
    val safeDuration = durationMs.coerceAtLeast(1L)
    val clampedPos = positionMs.coerceIn(0L, safeDuration)
    val bufferedFraction = (bufferedMs.coerceIn(0L, safeDuration).toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)

    val density = LocalDensity.current
    val trackInsetPx = with(density) { 10.dp.toPx() }
    var trackWidthPx by remember { mutableFloatStateOf(0f) }
    var isLocalDragging by remember { mutableStateOf(false) }
    var localDragMs by remember { mutableLongStateOf(clampedPos) }
    val latestDragRef = remember { LongArray(1) { clampedPos } }
    var pendingCommitMs by remember { mutableStateOf<Long?>(null) }

    LaunchedEffect(pendingCommitMs, clampedPos, isLocalDragging) {
        val target = pendingCommitMs ?: return@LaunchedEffect
        if (isLocalDragging) return@LaunchedEffect
        if (abs(clampedPos - target) <= 1_000L) {
            pendingCommitMs = null
        } else {
            delay(1_200L)
            pendingCommitMs = null
        }
    }

    val displayedSliderMs = when {
        isLocalDragging -> localDragMs
        pendingCommitMs != null -> pendingCommitMs!!
        else -> clampedPos
    }
    val latestDurationMs by rememberUpdatedState(durationMs)
    val latestSafeDuration by rememberUpdatedState(safeDuration)
    val latestOnSeekStart by rememberUpdatedState(onSeekStart)
    val latestOnSeekChange by rememberUpdatedState(onSeekChange)
    val latestOnSeekFinish by rememberUpdatedState(onSeekFinish)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(colors = listOf(Color.Transparent, VideoScrimBottom)))
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        if (isScrubbing || isLocalDragging) {
            Box(modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp), contentAlignment = Alignment.Center) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = VideoPillBg,
                    border = BorderStroke(1.dp, VideoSubtleBorder),
                    modifier = Modifier.testTag("video_scrub_tooltip")
                ) {
                    Text(
                        text = VideoResumePolicy.formatTimestamp(displayedSliderMs),
                        fontFamily = EditorialFonts.Mono,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = VideoResumePolicy.formatTimestamp(
                    if (isLocalDragging || pendingCommitMs != null) displayedSliderMs else positionMs
                ),
                fontFamily = EditorialFonts.Mono,
                fontSize = 12.sp,
                color = Color.White,
                modifier = Modifier.testTag("video_time_current")
            )
            Text(
                text = VideoResumePolicy.formatTimestamp(durationMs),
                fontFamily = EditorialFonts.Mono,
                fontSize = 12.sp,
                color = VideoSlateMuted,
                modifier = Modifier.testTag("video_time_total")
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
                .onSizeChanged { trackWidthPx = it.width.toFloat() }
                .pointerInput(durationMs > 0L) {
                    if (durationMs <= 0L) return@pointerInput
                    detectTapGestures { offset ->
                        val targetMs = VideoScrubPolicy.resolveTapSeekPositionMs(
                            tapX = offset.x,
                            trackWidthPx = trackWidthPx,
                            horizontalInsetPx = trackInsetPx,
                            durationMs = latestDurationMs
                        )
                        latestDragRef[0] = targetMs
                        localDragMs = targetMs
                        pendingCommitMs = targetMs
                        isLocalDragging = false
                        latestOnSeekStart()
                        latestOnSeekChange(targetMs)
                        latestOnSeekFinish(targetMs)
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .padding(horizontal = 10.dp)
            ) {
                val trackRadius = CornerRadius(size.height / 2f, size.height / 2f)
                drawRoundRect(color = Color.White.copy(alpha = 0.22f), cornerRadius = trackRadius)
                if (bufferedFraction > 0f) {
                    drawRoundRect(
                        color = Color.White.copy(alpha = 0.48f),
                        topLeft = Offset.Zero,
                        size = Size(size.width * bufferedFraction, size.height),
                        cornerRadius = trackRadius
                    )
                }
            }
            Slider(
                value = displayedSliderMs.coerceIn(0L, safeDuration).toFloat(),
                onValueChange = { raw ->
                    val targetMs = VideoScrubPolicy.resolveReleaseSeekTarget(raw.toLong(), latestSafeDuration)
                    if (!isLocalDragging) {
                        isLocalDragging = true
                        pendingCommitMs = null
                        latestOnSeekStart()
                    }
                    latestDragRef[0] = targetMs
                    localDragMs = targetMs
                    latestOnSeekChange(targetMs)
                },
                onValueChangeFinished = {
                    val commitMs = VideoScrubPolicy.resolveReleaseSeekTarget(latestDragRef[0], latestSafeDuration)
                    pendingCommitMs = commitMs
                    localDragMs = commitMs
                    isLocalDragging = false
                    latestOnSeekFinish(commitMs)
                },
                enabled = durationMs > 0L,
                valueRange = 0f..safeDuration.toFloat(),
                colors = SliderDefaults.colors(
                    thumbColor = Color.White,
                    activeTrackColor = accent,
                    inactiveTrackColor = Color.Transparent,
                    disabledThumbColor = Color.White.copy(alpha = 0.4f),
                    disabledActiveTrackColor = accent.copy(alpha = 0.4f),
                    disabledInactiveTrackColor = Color.Transparent
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("video_seek_slider")
            )
        }

        Spacer(modifier = Modifier.height(6.dp))

        // Exactly 5 transport buttons: Track | Previous | Play/Pause | Next | Rotate
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            IconButton(
                onClick = onOpenTracks,
                modifier = Modifier.testTag("video_track_pick")
            ) {
                Icon(
                    imageVector = Icons.Default.ClosedCaption,
                    contentDescription = "Audio and subtitles",
                    tint = if (hasActiveTrackCustomization) accent else Color.White,
                    modifier = Modifier.size(24.dp)
                )
            }
            IconButton(
                onClick = onPreviousClick,
                modifier = Modifier.testTag("video_prev")
            ) {
                Icon(Icons.Default.SkipPrevious, contentDescription = "Previous video", tint = Color.White, modifier = Modifier.size(28.dp))
            }
            Surface(
                shape = CircleShape,
                color = accent,
                modifier = Modifier
                    .size(54.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onPlayPauseClick)
                    .testTag("video_play_pause")
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = if (isPlaying) "Pause" else "Play",
                        tint = Color.White,
                        modifier = Modifier.size(30.dp)
                    )
                }
            }
            IconButton(
                onClick = onNextClick,
                modifier = Modifier.testTag("video_next")
            ) {
                Icon(Icons.Default.SkipNext, contentDescription = "Next video", tint = Color.White, modifier = Modifier.size(28.dp))
            }
            IconButton(
                onClick = onToggleOrientation,
                modifier = Modifier.testTag("video_orientation_toggle")
            ) {
                Icon(
                    imageVector = Icons.Default.ScreenRotation,
                    contentDescription = if (isLandscapeLocked) "Rotate to portrait" else "Rotate to landscape",
                    tint = if (isLandscapeLocked) accent else Color.White,
                    modifier = Modifier.size(23.dp)
                )
            }
        }
    }
}

/**
 * Vertical mirrored edge rail shown during brightness (right edge) or volume (left edge) drags.
 */
@Composable
fun VideoGestureRail(
    isBrightness: Boolean,
    fraction: Float,
    modifier: Modifier = Modifier
) {
    val accent = MaterialTheme.colorScheme.primary
    val safeFraction = VideoGestureRailPolicy.clampFraction(fraction)
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = VideoPillBg,
        border = BorderStroke(1.dp, VideoSubtleBorder),
        modifier = modifier.testTag(if (isBrightness) "video_brightness_rail" else "video_volume_rail")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = VideoGesturePolicy.formatPercent(safeFraction),
                fontFamily = EditorialFonts.Mono,
                fontSize = 11.sp,
                color = Color.White,
                modifier = Modifier.testTag(if (isBrightness) "video_brightness_pill" else "video_volume_pill")
            )
            Box(
                modifier = Modifier
                    .width(VideoGestureRailPolicy.RAIL_WIDTH_DP.dp)
                    .height(VideoGestureRailPolicy.RAIL_HEIGHT_DP.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color.White.copy(alpha = 0.22f)),
                contentAlignment = Alignment.BottomCenter
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .fillMaxHeight(safeFraction)
                        .clip(RoundedCornerShape(999.dp))
                        .background(accent)
                )
            }
            Icon(
                imageVector = if (isBrightness) Icons.Default.BrightnessMedium else Icons.AutoMirrored.Filled.VolumeUp,
                contentDescription = if (isBrightness) "Brightness" else "Volume",
                tint = Color.White,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

/** Translucent indicator shown during cumulative multi-tap seeks (e.g. `-20s`, `+30s`). */
@Composable
fun VideoSeekRipple(
    direction: VideoSeekDirection,
    label: String,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = VideoPillBg,
        border = BorderStroke(1.dp, VideoSubtleBorder),
        modifier = modifier.testTag("video_seek_ripple")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = if (direction == VideoSeekDirection.SEEK_BACK) Icons.Default.FastRewind else Icons.Default.FastForward,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = label.ifBlank { direction.label },
                fontFamily = EditorialFonts.Mono,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = Color.White
            )
        }
    }
}

/** Top-center pill shown while holding to boost playback to 2x speed. */
@Composable
fun VideoSpeedBoostPill(modifier: Modifier = Modifier) {
    val accent = MaterialTheme.colorScheme.primary
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = VideoPillBg,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.7f)),
        modifier = modifier.testTag("video_speed_pill")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text("2x", fontFamily = EditorialFonts.Mono, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = Color.White)
            Icon(Icons.Default.FastForward, contentDescription = "2x speed active", tint = accent, modifier = Modifier.size(16.dp))
        }
    }
}

/** Floating resume/info toast pill styled cleanly above the bottom controls. */
@Composable
fun VideoResumeToast(
    message: String,
    isResume: Boolean,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = VideoPillBg,
        border = BorderStroke(1.dp, VideoSubtleBorder),
        modifier = modifier.then(if (isResume) Modifier.testTag("video_resume_toast") else Modifier)
    ) {
        Text(
            text = message,
            fontFamily = EditorialFonts.Sans,
            fontSize = 13.sp,
            color = Color.White,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp)
        )
    }
}

/** Brief centered play/pause visual flash triggered on tap-toggle or error recovery. */
@Composable
fun VideoCenterPlayFlash(
    visible: Boolean,
    isPlaying: Boolean,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(120)) + scaleIn(tween(120), initialScale = 0.85f),
        exit = fadeOut(tween(240)) + scaleOut(tween(240), targetScale = 1.08f),
        modifier = modifier
    ) {
        Surface(
            shape = CircleShape,
            color = VideoCircleBg,
            border = BorderStroke(1.dp, VideoSubtleBorder),
            modifier = Modifier.size(68.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = if (isPlaying) Icons.Default.PlayArrow else Icons.Default.Pause,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(34.dp)
                )
            }
        }
    }
}

/** Centered buffering indicator or crisp error fallback card. */
@Composable
fun VideoStateOverlay(
    isBuffering: Boolean,
    errorMessage: String?,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accent = MaterialTheme.colorScheme.primary
    if (errorMessage != null) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = VideoPillBg,
            border = BorderStroke(1.dp, VideoSubtleBorder),
            modifier = modifier.padding(24.dp).widthIn(max = 360.dp)
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Playback unavailable", fontFamily = EditorialFonts.Serif, fontSize = 18.sp, color = Color.White)
                Text(errorMessage, fontFamily = EditorialFonts.Sans, fontSize = 13.sp, color = VideoSlateMuted, textAlign = TextAlign.Center)
                Button(onClick = onBackClick, colors = ButtonDefaults.buttonColors(containerColor = accent)) {
                    Text("Go back", color = Color.White)
                }
            }
        }
    } else if (isBuffering) {
        CircularProgressIndicator(
            color = accent,
            trackColor = Color.White.copy(alpha = 0.2f),
            strokeWidth = 3.dp,
            modifier = modifier.size(38.dp)
        )
    }
}

@Composable
private fun VideoCircleIconButton(
    onClick: () -> Unit,
    contentDescription: String,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Surface(
        shape = CircleShape,
        color = VideoCircleBg,
        border = BorderStroke(1.dp, VideoSubtleBorder),
        modifier = modifier.size(48.dp)
    ) {
        IconButton(
            onClick = onClick,
            modifier = Modifier.semantics { this.contentDescription = contentDescription }
        ) {
            content()
        }
    }
}
