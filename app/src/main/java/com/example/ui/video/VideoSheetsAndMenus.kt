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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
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
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 8.dp),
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

/** Anchored 3-dot overflow popup menu replacing the full-width bottom sheet. */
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
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        modifier = Modifier
            .widthIn(min = 240.dp, max = 300.dp)
            .background(SheetElevated)
            .testTag("video_menu_popup")
    ) {
        DropdownMenuItem(
            text = { Text("Pop player", color = SheetInk) },
            leadingIcon = { Icon(Icons.Default.PictureInPictureAlt, null, tint = SheetInk) },
            onClick = { onDismiss(); onPopPlayer() },
            modifier = Modifier.testTag("video_pop_player")
        )
        DropdownMenuItem(
            text = {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("Auto pop-up", color = SheetInk, modifier = Modifier.weight(1f))
                    Switch(
                        checked = isAutoPipEnabled,
                        onCheckedChange = { onToggleAutoPip() },
                        colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = accent)
                    )
                }
            },
            leadingIcon = { Icon(Icons.Default.PictureInPictureAlt, null, tint = SheetInk) },
            onClick = onToggleAutoPip,
            modifier = Modifier.testTag("video_pip_auto_toggle")
        )
        DropdownMenuItem(
            text = { Text("Equalizer", color = SheetInk) },
            leadingIcon = { Icon(Icons.Default.Equalizer, null, tint = SheetInk) },
            onClick = { onDismiss(); onOpenEqualizer() },
            modifier = Modifier.testTag("video_menu_equalizer")
        )
        DropdownMenuItem(
            text = {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Loop mode", color = SheetInk)
                    Text(loopMode.label, color = accent, fontFamily = EditorialFonts.Mono, fontSize = 12.sp)
                }
            },
            leadingIcon = { Icon(Icons.Default.Repeat, null, tint = SheetInk) },
            onClick = onCycleLoopMode
        )
        HorizontalDivider(color = SheetHairline)
        Text("Speed", fontFamily = EditorialFonts.Sans, fontSize = 11.sp, color = SheetMuted, modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            PlaybackSpeedPolicy.CHIP_SPEEDS.forEach { speed ->
                val selected = abs(userSpeed - speed) < 0.01f
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (selected) accent else SheetSurface,
                    border = BorderStroke(1.dp, if (selected) accent else SheetHairline),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(999.dp))
                        .clickable { onSelectSpeed(speed) }
                        .testTag("video_speed_chip")
                ) {
                    Text(
                        text = PlaybackSpeedPolicy.formatChipLabel(speed),
                        fontFamily = EditorialFonts.Mono,
                        fontSize = 12.sp,
                        color = if (selected) Color.White else SheetInk,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }
        }
        HorizontalDivider(color = SheetHairline, modifier = Modifier.padding(top = 6.dp))
        DropdownMenuItem(
            text = { Text("Share", color = SheetInk) },
            leadingIcon = { Icon(Icons.Default.Share, null, tint = SheetInk) },
            onClick = { onDismiss(); onShare() }
        )
        DropdownMenuItem(
            text = { Text("Properties", color = SheetInk) },
            leadingIcon = { Icon(Icons.Default.Info, null, tint = SheetInk) },
            onClick = { onDismiss(); onOpenProperties() }
        )
        DropdownMenuItem(
            text = { Text("Delete", color = DangerRed) },
            leadingIcon = { Icon(Icons.Default.DeleteOutline, null, tint = DangerRed) },
            onClick = { onDismiss(); onDeleteRequest() }
        )
    }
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
    VideoBottomSheetContainer(
        visible = visible,
        title = "Audio & Subtitles",
        onDismiss = onDismiss
    ) {
        LazyColumn(modifier = Modifier.fillMaxWidth()) {
            item {
                Text(
                    text = "AUDIO TRACKS",
                    fontFamily = EditorialFonts.Mono,
                    fontSize = 11.sp,
                    color = SheetMuted,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp).testTag("video_audio_pick")
                )
            }
            if (audioOptions.isEmpty()) {
                item {
                    Text("No selectable audio tracks found.", fontFamily = EditorialFonts.Sans, fontSize = 13.sp, color = SheetMuted, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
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
                    text = "SUBTITLES",
                    fontFamily = EditorialFonts.Mono,
                    fontSize = 11.sp,
                    color = SheetMuted,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp).testTag("video_subtitle_pick")
                )
            }
            if (subtitleOptions.isEmpty()) {
                item {
                    Text("No subtitles found.", fontFamily = EditorialFonts.Sans, fontSize = 13.sp, color = SheetMuted, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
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
private fun TrackOptionRow(option: VideoTrackOption, accent: Color, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (option.isSelected) accent.copy(alpha = 0.14f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = option.label,
            fontFamily = EditorialFonts.Sans,
            fontSize = 14.sp,
            fontWeight = if (option.isSelected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (option.isSelected) accent else SheetInk,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (option.isSelected) {
            Icon(Icons.Default.Check, contentDescription = "Selected", tint = accent, modifier = Modifier.size(18.dp))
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
