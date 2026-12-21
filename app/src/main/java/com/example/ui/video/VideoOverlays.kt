package com.example.ui.video

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.BrightnessMedium
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistPlay
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Subtitles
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.video.VideoGesturePolicy
import com.example.core.video.VideoResumePolicy
import com.example.core.video.VideoSeekDirection
import com.example.ui.player.EditorialFonts

private val VideoScrimTop = Color(0xCC0B0F17)
private val VideoScrimBottom = Color(0xE60B0F17)
private val VideoCircleBg = Color(0x8A0B0F17)
private val VideoPillBg = Color(0xCC141923)
private val VideoSubtleBorder = Color(0x33FFFFFF)
private val VideoSlateMuted = Color(0xFFCBD5E1)

/** Top editorial bar with circular back, title/folder subtitle, playlist, and overflow actions. */
@Composable
fun VideoTopBar(
    title: String,
    folderName: String,
    onBackClick: () -> Unit,
    onPlaylistClick: () -> Unit,
    onMenuClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    colors = listOf(VideoScrimTop, Color.Transparent)
                )
            )
            .statusBarsPadding()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        VideoCircleIconButton(
            onClick = onBackClick,
            contentDescription = "Back",
            modifier = Modifier.testTag("video_back_button")
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(22.dp)
            )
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
            Icon(
                imageVector = Icons.Default.PlaylistPlay,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(24.dp)
            )
        }

        Spacer(modifier = Modifier.width(6.dp))

        VideoCircleIconButton(
            onClick = onMenuClick,
            contentDescription = "More options",
            modifier = Modifier.testTag("video_menu_open")
        ) {
            Icon(
                imageVector = Icons.Default.MoreVert,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

/** Bottom scrubber + monospace timestamps + editorial control row placed below the slider. */
@Composable
fun VideoBottomControls(
    positionMs: Long,
    durationMs: Long,
    bufferedMs: Long,
    isPlaying: Boolean,
    isLandscapeLocked: Boolean,
    hasActiveSubtitle: Boolean,
    hasMultipleAudioTracks: Boolean,
    onSeekStart: () -> Unit,
    onSeekChange: (Long) -> Unit,
    onSeekFinish: (Long) -> Unit,
    onOpenSubtitles: () -> Unit,
    onOpenAudioTracks: () -> Unit,
    onPreviousClick: () -> Unit,
    onPlayPauseClick: () -> Unit,
    onToggleOrientation: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accent = MaterialTheme.colorScheme.primary
    val safeDuration = durationMs.coerceAtLeast(1L)
    val clampedPos = positionMs.coerceIn(0L, safeDuration)
    val bufferedFraction = (bufferedMs.coerceIn(0L, safeDuration).toFloat() / safeDuration.toFloat())
        .coerceIn(0f, 1f)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color.Transparent, VideoScrimBottom)
                )
            )
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        // Time labels flanking the scrubber
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = VideoResumePolicy.formatTimestamp(positionMs),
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

        // Buffered track painted behind M3 Slider
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(36.dp),
            contentAlignment = Alignment.Center
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .padding(horizontal = 10.dp)
            ) {
                val trackRadius = CornerRadius(size.height / 2f, size.height / 2f)
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.20f),
                    cornerRadius = trackRadius
                )
                if (bufferedFraction > 0f) {
                    drawRoundRect(
                        color = Color.White.copy(alpha = 0.44f),
                        topLeft = Offset.Zero,
                        size = Size(size.width * bufferedFraction, size.height),
                        cornerRadius = trackRadius
                    )
                }
            }
            Slider(
                value = clampedPos.toFloat(),
                onValueChange = { raw ->
                    onSeekStart()
                    onSeekChange(raw.toLong())
                },
                onValueChangeFinished = {
                    onSeekFinish(clampedPos)
                },
                valueRange = 0f..safeDuration.toFloat(),
                colors = SliderDefaults.colors(
                    thumbColor = Color.White,
                    activeTrackColor = accent,
                    inactiveTrackColor = Color.Transparent
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("video_seek_slider")
            )
        }

        Spacer(modifier = Modifier.height(6.dp))

        // Control row strictly BELOW slider: left pickers, centered transport, right rotate
        Box(
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.align(Alignment.CenterStart),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onOpenSubtitles,
                    modifier = Modifier.testTag("video_subtitle_pick")
                ) {
                    Icon(
                        imageVector = Icons.Default.Subtitles,
                        contentDescription = "Subtitles",
                        tint = if (hasActiveSubtitle) accent else Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }
                IconButton(
                    onClick = onOpenAudioTracks,
                    modifier = Modifier.testTag("video_audio_pick")
                ) {
                    Icon(
                        imageVector = Icons.Default.GraphicEq,
                        contentDescription = "Audio track",
                        tint = if (hasMultipleAudioTracks) accent else Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.align(Alignment.Center),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                IconButton(
                    onClick = onPreviousClick,
                    modifier = Modifier.testTag("video_prev")
                ) {
                    Icon(
                        imageVector = Icons.Default.SkipPrevious,
                        contentDescription = "Previous video",
                        tint = Color.White,
                        modifier = Modifier.size(28.dp)
                    )
                }

                Surface(
                    shape = CircleShape,
                    color = accent,
                    modifier = Modifier
                        .size(52.dp)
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
}

/** Compact brightness or volume pill driven by vertical side-zone drags. */
@Composable
fun VideoGesturePill(
    isBrightness: Boolean,
    fraction: Float,
    modifier: Modifier = Modifier
) {
    val accent = MaterialTheme.colorScheme.primary
    val safeFraction = fraction.coerceIn(0f, 1f)
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = VideoPillBg,
        border = androidx.compose.foundation.BorderStroke(1.dp, VideoSubtleBorder),
        modifier = modifier.testTag(if (isBrightness) "video_brightness_pill" else "video_volume_pill")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = if (isBrightness) Icons.Default.BrightnessMedium else Icons.AutoMirrored.Filled.VolumeUp,
                contentDescription = if (isBrightness) "Brightness" else "Volume",
                tint = Color.White,
                modifier = Modifier.size(18.dp)
            )
            Box(
                modifier = Modifier
                    .width(92.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Color.White.copy(alpha = 0.22f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(safeFraction)
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(accent)
                )
            }
            Text(
                text = VideoGesturePolicy.formatPercent(safeFraction),
                fontFamily = EditorialFonts.Mono,
                fontSize = 12.sp,
                color = Color.White,
                modifier = Modifier.widthIn(min = 36.dp),
                textAlign = TextAlign.End
            )
        }
    }
}

/** Brief translucent indicator shown on double-tap `-10s` / `+10s`. */
@Composable
fun VideoSeekRipple(
    direction: VideoSeekDirection,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = VideoPillBg,
        border = androidx.compose.foundation.BorderStroke(1.dp, VideoSubtleBorder),
        modifier = modifier.testTag("video_seek_ripple")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = if (direction == VideoSeekDirection.SEEK_BACK) {
                    Icons.Default.FastRewind
                } else {
                    Icons.Default.FastForward
                },
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = direction.label,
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
        border = androidx.compose.foundation.BorderStroke(1.dp, accent.copy(alpha = 0.7f)),
        modifier = modifier.testTag("video_speed_pill")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = "2x",
                fontFamily = EditorialFonts.Mono,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = Color.White
            )
            Icon(
                imageVector = Icons.Default.FastForward,
                contentDescription = "2x speed active",
                tint = accent,
                modifier = Modifier.size(16.dp)
            )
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
        border = androidx.compose.foundation.BorderStroke(1.dp, VideoSubtleBorder),
        modifier = modifier.then(
            if (isResume) Modifier.testTag("video_resume_toast") else Modifier
        )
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
            border = androidx.compose.foundation.BorderStroke(1.dp, VideoSubtleBorder),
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
            border = androidx.compose.foundation.BorderStroke(1.dp, VideoSubtleBorder),
            modifier = modifier
                .padding(24.dp)
                .widthIn(max = 360.dp)
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Playback unavailable",
                    fontFamily = EditorialFonts.Serif,
                    fontSize = 18.sp,
                    color = Color.White
                )
                Text(
                    text = errorMessage,
                    fontFamily = EditorialFonts.Sans,
                    fontSize = 13.sp,
                    color = VideoSlateMuted,
                    textAlign = TextAlign.Center
                )
                Button(
                    onClick = onBackClick,
                    colors = ButtonDefaults.buttonColors(containerColor = accent)
                ) {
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
        border = androidx.compose.foundation.BorderStroke(1.dp, VideoSubtleBorder),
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
