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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.graphics.vector.ImageVector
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

/** Scrim-backed slide-up bottom sheet shell dismissible via tap-outside or Back. */
@Composable
private fun VideoBottomSheetContainer(
    visible: Boolean,
    title: String,
    subtitle: String? = null,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit
) {
    if (visible) {
        BackHandler(onBack = onDismiss)
    }
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(180)),
        exit = fadeOut(tween(150))
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(SheetBackdrop)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                ),
            contentAlignment = Alignment.BottomCenter
        ) {
            AnimatedVisibility(
                visible = visible,
                enter = slideInVertically(
                    animationSpec = tween(260, easing = EditorialEaseOut),
                    initialOffsetY = { it / 2 }
                ) + fadeIn(tween(180)),
                exit = slideOutVertically(
                    animationSpec = tween(180),
                    targetOffsetY = { it / 2 }
                ) + fadeOut(tween(140))
            ) {
                Surface(
                    shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                    color = SheetSurface,
                    border = BorderStroke(1.dp, SheetHairline),
                    modifier = Modifier
                        .widthIn(max = 600.dp)
                        .fillMaxWidth()
                        .heightIn(max = 460.dp)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {}
                        )
                ) {
                    Column(
                        modifier = Modifier
                            .navigationBarsPadding()
                            .padding(bottom = 14.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = title,
                                    fontFamily = EditorialFonts.Serif,
                                    fontSize = 19.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = SheetInk,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (!subtitle.isNullOrBlank()) {
                                    Text(
                                        text = subtitle,
                                        fontFamily = EditorialFonts.Sans,
                                        fontSize = 12.sp,
                                        color = SheetMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            IconButton(onClick = onDismiss) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Close",
                                    tint = SheetMuted,
                                    modifier = Modifier.size(20.dp)
                                )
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

/** Sibling-folder video playlist sheet sorted naturally A->Z. */
@Composable
fun VideoPlaylistSheet(
    visible: Boolean,
    folderName: String,
    items: List<VideoQueueItem>,
    currentIndex: Int,
    onSelectIndex: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val accent = MaterialTheme.colorScheme.primary
    VideoBottomSheetContainer(
        visible = visible,
        title = folderName.ifBlank { "Folder playlist" },
        subtitle = "${items.size} video${if (items.size == 1) "" else "s"}",
        onDismiss = onDismiss
    ) {
        if (items.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(28.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "No videos found in this folder.",
                    fontFamily = EditorialFonts.Sans,
                    fontSize = 14.sp,
                    color = SheetMuted
                )
            }
        } else {
            LazyColumn(modifier = Modifier.fillMaxWidth()) {
                itemsIndexed(items, key = { _, item -> item.id }) { index, item ->
                    val active = index == currentIndex
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(if (active) accent.copy(alpha = 0.14f) else Color.Transparent)
                            .clickable {
                                onSelectIndex(index)
                                onDismiss()
                            }
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier.width(28.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            if (active) {
                                Icon(
                                    imageVector = Icons.Default.PlayArrow,
                                    contentDescription = "Now playing",
                                    tint = accent,
                                    modifier = Modifier.size(18.dp)
                                )
                            } else {
                                Text(
                                    text = "${index + 1}",
                                    fontFamily = EditorialFonts.Mono,
                                    fontSize = 12.sp,
                                    color = SheetMuted
                                )
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.title,
                                fontFamily = EditorialFonts.Sans,
                                fontSize = 14.sp,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (active) accent else SheetInk,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = formatBytes(item.sizeBytes),
                                fontFamily = EditorialFonts.Mono,
                                fontSize = 11.sp,
                                color = SheetMuted
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 3-dot overflow menu with Equalizer, Pop player, Speed chips, Loop mode, and Properties. */
@Composable
fun VideoOverflowMenuSheet(
    visible: Boolean,
    userSpeed: Float,
    loopMode: VideoLoopMode,
    isAutoPipEnabled: Boolean,
    onOpenEqualizer: () -> Unit,
    onPopPlayer: () -> Unit,
    onToggleAutoPip: () -> Unit,
    onSelectSpeed: (Float) -> Unit,
    onCycleLoopMode: () -> Unit,
    onOpenProperties: () -> Unit,
    onDismiss: () -> Unit
) {
    val accent = MaterialTheme.colorScheme.primary
    VideoBottomSheetContainer(
        visible = visible,
        title = "Playback options",
        onDismiss = onDismiss
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
            MenuActionRow(
                icon = Icons.Default.Equalizer,
                label = "Equalizer",
                onClick = {
                    onDismiss()
                    onOpenEqualizer()
                },
                modifier = Modifier.testTag("video_menu_equalizer")
            )
            MenuActionRow(
                icon = Icons.Default.PictureInPictureAlt,
                label = "Pop player",
                onClick = {
                    onDismiss()
                    onPopPlayer()
                },
                modifier = Modifier.testTag("video_pop_player")
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggleAutoPip)
                    .padding(horizontal = 20.dp, vertical = 6.dp)
                    .testTag("video_pip_auto_toggle"),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.PictureInPictureAlt,
                    contentDescription = null,
                    tint = SheetInk,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(14.dp))
                Text(
                    text = "Auto pop-up player",
                    fontFamily = EditorialFonts.Sans,
                    fontSize = 15.sp,
                    color = SheetInk,
                    modifier = Modifier.weight(1f)
                )
                Switch(
                    checked = isAutoPipEnabled,
                    onCheckedChange = { onToggleAutoPip() },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = accent
                    )
                )
            }
            MenuActionRow(
                icon = Icons.Default.Repeat,
                label = "Loop mode",
                trailingText = loopMode.label,
                onClick = onCycleLoopMode
            )

            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Playback speed",
                fontFamily = EditorialFonts.Sans,
                fontSize = 12.sp,
                color = SheetMuted,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                PlaybackSpeedPolicy.CHIP_SPEEDS.forEach { speed ->
                    val selected = abs(userSpeed - speed) < 0.01f
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = if (selected) accent else SheetElevated,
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
                            fontSize = 13.sp,
                            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                            color = if (selected) Color.White else SheetInk,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
            HorizontalDivider(color = SheetHairline)
            MenuActionRow(
                icon = Icons.Default.Info,
                label = "Properties",
                onClick = {
                    onDismiss()
                    onOpenProperties()
                }
            )
        }
    }
}

/** Shared track picker sheet for Audio tracks and Subtitles (Off, embedded, sidecars). */
@Composable
fun VideoTrackPickerSheet(
    visible: Boolean,
    title: String,
    emptyMessage: String,
    options: List<VideoTrackOption>,
    onSelect: (VideoTrackOption) -> Unit,
    onDismiss: () -> Unit
) {
    val accent = MaterialTheme.colorScheme.primary
    VideoBottomSheetContainer(
        visible = visible,
        title = title,
        onDismiss = onDismiss
    ) {
        if (options.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(28.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = emptyMessage,
                    fontFamily = EditorialFonts.Sans,
                    fontSize = 14.sp,
                    color = SheetMuted
                )
            }
        } else {
            LazyColumn(modifier = Modifier.fillMaxWidth()) {
                itemsIndexed(options, key = { _, opt -> opt.id }) { _, option ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(if (option.isSelected) accent.copy(alpha = 0.14f) else Color.Transparent)
                            .clickable {
                                onSelect(option)
                                onDismiss()
                            }
                            .padding(horizontal = 20.dp, vertical = 14.dp),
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
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = "Selected",
                                tint = accent,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Lightweight video properties dialog displaying verified container metadata. */
@Composable
fun VideoPropertiesDialog(
    state: VideoPlayerUiState,
    onDismiss: () -> Unit
) {
    val item = state.currentItem ?: return
    val resolution = if (state.videoWidth > 0 && state.videoHeight > 0) {
        "${state.videoWidth} × ${state.videoHeight}"
    } else {
        "Unknown"
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SheetSurface,
        titleContentColor = SheetInk,
        textContentColor = SheetMuted,
        title = {
            Text(
                text = "Video properties",
                fontFamily = EditorialFonts.Serif,
                fontSize = 19.sp
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PropertyLine("Name", item.fileName)
                PropertyLine("Folder", state.folderName)
                PropertyLine("Size", formatBytes(item.sizeBytes))
                PropertyLine("Duration", VideoResumePolicy.formatTimestamp(state.durationMs))
                PropertyLine("Resolution", resolution)
                PropertyLine("Speed", PlaybackSpeedPolicy.formatChipLabel(state.userSpeed))
                PropertyLine("Path", item.path)
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", color = MaterialTheme.colorScheme.primary)
            }
        }
    )
}

@Composable
private fun MenuActionRow(
    icon: ImageVector,
    label: String,
    trailingText: String? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = SheetInk,
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.width(14.dp))
        Text(
            text = label,
            fontFamily = EditorialFonts.Sans,
            fontSize = 15.sp,
            color = SheetInk,
            modifier = Modifier.weight(1f)
        )
        if (!trailingText.isNullOrBlank()) {
            Text(
                text = trailingText,
                fontFamily = EditorialFonts.Mono,
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

@Composable
private fun PropertyLine(label: String, value: String) {
    Column {
        Text(
            text = label,
            fontFamily = EditorialFonts.Sans,
            fontSize = 11.sp,
            color = SheetMuted
        )
        Text(
            text = value,
            fontFamily = EditorialFonts.Mono,
            fontSize = 12.sp,
            color = SheetInk
        )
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
