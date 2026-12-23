package com.example.ui.video

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MusicOff
import androidx.compose.material.icons.filled.PictureInPicture
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SubtitlesOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.video.PlaybackSpeedPolicy
import com.example.core.video.VideoLoopMode
import com.example.core.video.VideoPlayerUiState
import com.example.core.video.VideoQueueItem
import com.example.core.video.VideoResumePolicy
import com.example.core.video.VideoTrackOption
import com.example.ui.player.EditorialEaseOut
import com.example.ui.player.EditorialFonts
import kotlin.math.abs

private val SheetSurface = Color(0xFF141923)
private val SheetElevated = Color(0xFF1E2533)
private val SheetHairline = Color(0xFF2B3548)
private val SheetInk = Color(0xFFF1F5F9)
private val SheetMuted = Color(0xFF94A3B8)
private val SheetBackdrop = Color(0x99000000)
private val DangerRed = Color(0xFFF87171)

/** Scrim-backed slide-up bottom sheet shell dismissible via tap-outside or Back. */
@Composable
internal fun VideoBottomSheetContainer(
    visible: Boolean,
    title: String,
    subtitle: String? = null,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit
) {
    if (visible) BackHandler(onBack = onDismiss)
    AnimatedVisibility(visible = visible, enter = fadeIn(tween(180)), exit = fadeOut(tween(150))) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(SheetBackdrop)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
            contentAlignment = Alignment.BottomCenter
        ) {
            AnimatedVisibility(
                visible = visible,
                enter = slideInVertically(tween(260, easing = EditorialEaseOut)) { it / 2 } + fadeIn(tween(180)),
                exit = slideOutVertically(tween(180)) { it / 2 } + fadeOut(tween(140))
            ) {
                Surface(
                    shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                    color = SheetSurface,
                    border = BorderStroke(1.dp, SheetHairline),
                    modifier = Modifier
                        .widthIn(max = 600.dp)
                        .fillMaxWidth()
                        .heightIn(max = 480.dp)
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {})
                ) {
                    Column(modifier = Modifier.navigationBarsPadding().padding(bottom = 14.dp)) {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 2.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(32.dp)
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(SheetHairline)
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 6.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(title, fontFamily = EditorialFonts.Serif, fontSize = 19.sp, fontWeight = FontWeight.Medium, color = SheetInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (!subtitle.isNullOrBlank()) {
                                    Text(subtitle, fontFamily = EditorialFonts.Sans, fontSize = 12.sp, color = SheetMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            IconButton(onClick = onDismiss) {
                                Icon(Icons.Default.Close, contentDescription = "Close", tint = SheetMuted, modifier = Modifier.size(20.dp))
                            }
                        }
                        HorizontalDivider(color = SheetHairline)
                        content()
                    }
                }
            }
        }
    }
}

/** Anchored 3-dot overflow popup menu grouped into PLAYBACK, SPEED, and ACTIONS sections. */
@Composable
fun VideoOverflowMenuPopup(
    expanded: Boolean,
    userSpeed: Float,
    loopMode: VideoLoopMode,
    isAutoPipEnabled: Boolean,
    onOpenEqualizer: () -> Unit,
    onPopPlayer: () -> Unit,
    onToggleAutoPip: () -> Unit,
    onSelectSpeed: (Float) -> Unit,
    onCycleLoopMode: () -> Unit,
    onShare: () -> Unit,
    onOpenProperties: () -> Unit,
    onDeleteRequest: () -> Unit,
    onDismiss: () -> Unit
) {
    val accent = MaterialTheme.colorScheme.primary
    var sliderSpeed by remember(userSpeed, expanded) { mutableFloatStateOf(PlaybackSpeedPolicy.sanitizeSpeed(userSpeed)) }
    MaterialTheme(
        colorScheme = MaterialTheme.colorScheme.copy(
            surface = SheetElevated,
            surfaceTint = Color.Transparent,
            surfaceContainer = SheetElevated,
            surfaceContainerLow = SheetElevated,
            surfaceContainerHigh = SheetElevated
        ),
        shapes = MaterialTheme.shapes.copy(
            extraSmall = RoundedCornerShape(0.dp),
            small = RoundedCornerShape(0.dp),
            medium = RoundedCornerShape(0.dp),
            large = RoundedCornerShape(0.dp)
        )
    ) {
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = onDismiss,
            modifier = Modifier
                .width(268.dp)
                .clip(RectangleShape)
                .background(SheetElevated, shape = RectangleShape)
                .border(1.dp, SheetHairline, shape = RectangleShape)
                .testTag("video_menu_popup")
        ) {
        MenuSectionLabel("PLAYBACK")
        MenuActionItem(
            label = "Pop player",
            icon = Icons.Default.PictureInPicture,
            onClick = { onDismiss(); onPopPlayer() },
            modifier = Modifier.testTag("video_pop_player")
        )
        DropdownMenuItem(
            text = {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "Auto pop-up",
                        fontFamily = EditorialFonts.Sans,
                        fontSize = 14.sp,
                        color = SheetInk,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Switch(
                        checked = isAutoPipEnabled,
                        onCheckedChange = { onToggleAutoPip() },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = accent,
                            uncheckedThumbColor = SheetMuted,
                            uncheckedTrackColor = SheetSurface,
                            uncheckedBorderColor = SheetHairline
                        )
                    )
                }
            },
            leadingIcon = { Icon(Icons.Default.PictureInPictureAlt, null, tint = SheetInk, modifier = Modifier.size(20.dp)) },
            onClick = onToggleAutoPip,
            contentPadding = PaddingValues(horizontal = 16.dp),
            modifier = Modifier.heightIn(min = 48.dp).testTag("video_pip_auto_toggle")
        )
        MenuActionItem(
            label = "Equalizer",
            icon = Icons.Default.Equalizer,
            onClick = { onDismiss(); onOpenEqualizer() },
            modifier = Modifier.testTag("video_menu_equalizer")
        )
        DropdownMenuItem(
            text = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Loop mode", fontFamily = EditorialFonts.Sans, fontSize = 14.sp, color = SheetInk)
                    Text(loopMode.label, color = accent, fontFamily = EditorialFonts.Mono, fontSize = 12.sp)
                }
            },
            leadingIcon = { Icon(Icons.Default.Repeat, null, tint = SheetInk, modifier = Modifier.size(20.dp)) },
            onClick = onCycleLoopMode,
            contentPadding = PaddingValues(horizontal = 16.dp),
            modifier = Modifier.heightIn(min = 48.dp)
        )
        HorizontalDivider(color = SheetHairline, modifier = Modifier.padding(vertical = 4.dp))
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "SPEED",
                fontFamily = EditorialFonts.Mono,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = 0.8.sp,
                color = SheetMuted
            )
            Text(
                text = PlaybackSpeedPolicy.formatSpeedDisplayLabel(sliderSpeed),
                fontFamily = EditorialFonts.Mono,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = accent,
                modifier = Modifier.testTag("video_speed_chip")
            )
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 6.dp)
        ) {
            Slider(
                value = sliderSpeed,
                onValueChange = { raw ->
                    sliderSpeed = PlaybackSpeedPolicy.sanitizeSpeed(raw)
                },
                onValueChangeFinished = {
                    val snapped = PlaybackSpeedPolicy.snapSliderSpeed(sliderSpeed)
                    sliderSpeed = snapped
                    onSelectSpeed(snapped)
                },
                valueRange = 0.25f..2.0f,
                steps = 6,
                colors = SliderDefaults.colors(
                    thumbColor = Color.White,
                    activeTrackColor = accent,
                    inactiveTrackColor = SheetHairline,
                    activeTickColor = Color.Transparent,
                    inactiveTickColor = Color.Transparent
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("video_speed_slider")
            )
            val defaultFrac = PlaybackSpeedPolicy.defaultSpeedFraction().coerceIn(0.15f, 0.85f)
            val isAtDefault = PlaybackSpeedPolicy.isDefaultSpeed(PlaybackSpeedPolicy.snapSliderSpeed(sliderSpeed))
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Spacer(modifier = Modifier.weight(defaultFrac))
                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .height(5.dp)
                            .background(if (isAtDefault) accent else SheetMuted)
                    )
                    Spacer(modifier = Modifier.weight(1f - defaultFrac))
                }
                Box(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "0.25x",
                        fontFamily = EditorialFonts.Mono,
                        fontSize = 10.sp,
                        color = SheetMuted,
                        modifier = Modifier.align(Alignment.CenterStart)
                    )
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Spacer(modifier = Modifier.weight(defaultFrac))
                        Text(
                            text = "1x DEFAULT",
                            fontFamily = EditorialFonts.Mono,
                            fontSize = 9.sp,
                            fontWeight = if (isAtDefault) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (isAtDefault) accent else SheetMuted,
                            maxLines = 1,
                            modifier = Modifier.testTag("video_speed_default_label")
                        )
                        Spacer(modifier = Modifier.weight(1f - defaultFrac))
                    }
                    Text(
                        text = "2x",
                        fontFamily = EditorialFonts.Mono,
                        fontSize = 10.sp,
                        color = SheetMuted,
                        modifier = Modifier.align(Alignment.CenterEnd)
                    )
                }
            }
        }
        HorizontalDivider(color = SheetHairline, modifier = Modifier.padding(vertical = 4.dp))
        MenuSectionLabel("ACTIONS")
        DropdownMenuItem(
            text = { Text("Share", fontFamily = EditorialFonts.Sans, fontSize = 14.sp, color = SheetInk, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            leadingIcon = { Icon(Icons.Default.Share, null, tint = SheetInk, modifier = Modifier.size(20.dp)) },
            onClick = { onDismiss(); onShare() },
            contentPadding = PaddingValues(horizontal = 16.dp),
            modifier = Modifier.heightIn(min = 48.dp)
        )
        DropdownMenuItem(
            text = { Text("Properties", fontFamily = EditorialFonts.Sans, fontSize = 14.sp, color = SheetInk, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            leadingIcon = { Icon(Icons.Default.Info, null, tint = SheetInk, modifier = Modifier.size(20.dp)) },
            onClick = { onDismiss(); onOpenProperties() },
            contentPadding = PaddingValues(horizontal = 16.dp),
            modifier = Modifier.heightIn(min = 48.dp)
        )
        Spacer(modifier = Modifier.height(4.dp))
        DropdownMenuItem(
            text = { Text("Delete", fontFamily = EditorialFonts.Sans, fontSize = 14.sp, color = DangerRed, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            leadingIcon = { Icon(Icons.Default.DeleteOutline, null, tint = DangerRed, modifier = Modifier.size(20.dp)) },
            onClick = { onDismiss(); onDeleteRequest() },
            contentPadding = PaddingValues(horizontal = 16.dp),
            modifier = Modifier.heightIn(min = 48.dp)
        )
        }
    }
}

@Composable
private fun MenuSectionLabel(text: String) {
    Text(
        text = text,
        fontFamily = EditorialFonts.Mono,
        fontSize = 11.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 0.8.sp,
        color = SheetMuted,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
    )
}

@Composable
private fun MenuActionItem(
    label: String,
    icon: ImageVector,
    tint: Color = SheetInk,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    DropdownMenuItem(
        text = { Text(label, fontFamily = EditorialFonts.Sans, fontSize = 14.sp, color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = { Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp)) },
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 16.dp),
        modifier = modifier.heightIn(min = 48.dp)
    )
}

/** Combined track picker sheet: TOP = Audio tracks, BOTTOM = Subtitles (Off, embedded, sidecars). */
@Composable
fun VideoTrackPickerSheet(
    visible: Boolean,
    audioOptions: List<VideoTrackOption>,
    subtitleOptions: List<VideoTrackOption>,
    onSelectAudio: (VideoTrackOption) -> Unit,
    onSelectSubtitle: (VideoTrackOption) -> Unit,
    onDismiss: () -> Unit
) {
    val accent = MaterialTheme.colorScheme.primary
    val subtitleTrackCount = subtitleOptions.count { !it.isOffOption }
    VideoBottomSheetContainer(
        visible = visible,
        title = "Audio & Subtitles",
        subtitle = "${audioOptions.size} audio · $subtitleTrackCount ${if (subtitleTrackCount == 1) "subtitle" else "subtitles"}",
        onDismiss = onDismiss
    ) {
        LazyColumn(modifier = Modifier.fillMaxWidth()) {
            item {
                Text(
                    text = "AUDIO TRACKS · ${audioOptions.size}",
                    fontFamily = EditorialFonts.Mono,
                    fontSize = 11.sp,
                    letterSpacing = 0.7.sp,
                    color = SheetMuted,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp).testTag("video_audio_pick")
                )
            }
            if (audioOptions.isEmpty()) {
                item {
                    TrackEmptyState(
                        icon = Icons.Default.MusicOff,
                        message = "No selectable audio tracks found."
                    )
                }
            } else {
                items(audioOptions.size, key = { "a_${audioOptions[it].id}" }) { idx ->
                    val option = audioOptions[idx]
                    TrackOptionRow(option = option, accent = accent, onClick = { onSelectAudio(option); onDismiss() })
                }
            }
            item { HorizontalDivider(color = SheetHairline, modifier = Modifier.padding(top = 6.dp)) }
            item {
                Text(
                    text = "SUBTITLES · $subtitleTrackCount",
                    fontFamily = EditorialFonts.Mono,
                    fontSize = 11.sp,
                    letterSpacing = 0.7.sp,
                    color = SheetMuted,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp).testTag("video_subtitle_pick")
                )
            }
            if (subtitleOptions.isEmpty()) {
                item {
                    TrackEmptyState(
                        icon = Icons.Default.SubtitlesOff,
                        message = "No subtitles found."
                    )
                }
            } else {
                items(subtitleOptions.size, key = { "s_${subtitleOptions[it].id}" }) { idx ->
                    val option = subtitleOptions[idx]
                    TrackOptionRow(option = option, accent = accent, onClick = { onSelectSubtitle(option); onDismiss() })
                }
            }
        }
    }
}

@Composable
private fun TrackEmptyState(icon: ImageVector, message: String) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(icon, contentDescription = null, tint = SheetMuted, modifier = Modifier.size(20.dp))
        Text(
            text = message,
            fontFamily = EditorialFonts.Sans,
            fontSize = 13.sp,
            color = SheetMuted,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun TrackOptionRow(option: VideoTrackOption, accent: Color, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = option.displayTitle,
            fontFamily = EditorialFonts.Sans,
            fontSize = 15.sp,
            fontWeight = if (option.isSelected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (option.isSelected) accent else SheetInk,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (option.isSelected) {
            Icon(Icons.Default.Check, contentDescription = "Selected", tint = accent, modifier = Modifier.size(20.dp))
        }
    }
}

/** Lightweight video properties dialog usable for both the current video and playlist rows. */
@Composable
fun VideoPropertiesDialog(
    item: VideoQueueItem,
    state: VideoPlayerUiState,
    onDismiss: () -> Unit
) {
    val isCurrent = state.currentItem?.id == item.id
    val resolution = if (isCurrent && state.videoWidth > 0 && state.videoHeight > 0) {
        "${state.videoWidth} × ${state.videoHeight}"
    } else {
        "Unknown"
    }
    val durMs = if (isCurrent && state.durationMs > 0L) state.durationMs else item.durationMs
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SheetSurface,
        titleContentColor = SheetInk,
        textContentColor = SheetMuted,
        title = { Text("Video properties", fontFamily = EditorialFonts.Serif, fontSize = 19.sp) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PropertyLine("Name", item.fileName)
                PropertyLine("Folder", item.folderName)
                PropertyLine("Size", formatBytes(item.sizeBytes))
                PropertyLine("Duration", VideoResumePolicy.formatTimestamp(durMs))
                PropertyLine("Resolution", resolution)
                PropertyLine("Speed", PlaybackSpeedPolicy.formatChipLabel(state.userSpeed))
                PropertyLine("Path", item.path)
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close", color = MaterialTheme.colorScheme.primary) }
        }
    )
}

/** Confirmation dialog before moving a video file to Trash. */
@Composable
fun VideoDeleteConfirmDialog(
    item: VideoQueueItem,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SheetSurface,
        titleContentColor = SheetInk,
        textContentColor = SheetMuted,
        title = { Text("Move to trash?", fontFamily = EditorialFonts.Serif, fontSize = 19.sp) },
        text = { Text("Move \"${item.title}\" to File Claw Trash?", fontFamily = EditorialFonts.Sans, fontSize = 14.sp) },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text("Move to trash", color = DangerRed) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = SheetMuted) }
        }
    )
}

@Composable
private fun PropertyLine(label: String, value: String) {
    Column {
        Text(label, fontFamily = EditorialFonts.Sans, fontSize = 11.sp, color = SheetMuted)
        Text(value, fontFamily = EditorialFonts.Mono, fontSize = 12.sp, color = SheetInk)
    }
}

private fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(java.util.Locale.US, "%.0f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(java.util.Locale.US, "%.1f MB", mb)
    return String.format(java.util.Locale.US, "%.2f GB", mb / 1024.0)
}
