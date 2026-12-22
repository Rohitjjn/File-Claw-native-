package com.example.ui.video

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QueuePlayNext
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.video.VideoQueueItem
import com.example.core.video.VideoResumePolicy
import com.example.ui.component.MediaThumbnailOrIcon
import com.example.ui.player.EditorialFonts

private val PlaylistInk = Color(0xFFF1F5F9)
private val PlaylistMuted = Color(0xFF94A3B8)
private val PlaylistPopupBg = Color(0xFF1E2533)
private val PlaylistProgressTrack = Color(0x33FFFFFF)

/**
 * Device-wide video playlist sheet mirroring the Videos category order with real thumbnails,
 * saved watch-progress bars, and per-row 3-dot queue/file menus.
 */
@Composable
fun VideoPlaylistSheet(
    visible: Boolean,
    items: List<VideoQueueItem>,
    currentIndex: Int,
    savedPositions: Map<String, Long>,
    onSelectIndex: (Int) -> Unit,
    onPlayNext: (VideoQueueItem) -> Unit,
    onAddToQueueEnd: (VideoQueueItem) -> Unit,
    onShare: (VideoQueueItem) -> Unit,
    onProperties: (VideoQueueItem) -> Unit,
    onDeleteRequest: (VideoQueueItem) -> Unit,
    onDismiss: () -> Unit
) {
    val accent = MaterialTheme.colorScheme.primary
    VideoBottomSheetContainer(
        visible = visible,
        title = "Videos Library",
        subtitle = "${items.size} video${if (items.size == 1) "" else "s"} on device",
        onDismiss = onDismiss
    ) {
        if (items.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxWidth().padding(28.dp),
                contentAlignment = Alignment.Center
            ) {
                Text("No videos found on device.", fontFamily = EditorialFonts.Sans, fontSize = 14.sp, color = PlaylistMuted)
            }
        } else {
            LazyColumn(modifier = Modifier.fillMaxWidth()) {
                itemsIndexed(items, key = { _, item -> item.id }) { index, item ->
                    val active = index == currentIndex
                    val savedMs = savedPositions[item.path] ?: 0L
                    val progressFraction = if (savedMs > 0L && item.durationMs > 0L) {
                        (savedMs.toFloat() / item.durationMs.toFloat()).coerceIn(0.02f, 1f)
                    } else {
                        0f
                    }
                    var rowMenuExpanded by remember(item.id) { mutableStateOf(false) }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(if (active) accent.copy(alpha = 0.14f) else Color.Transparent)
                            .clickable {
                                onSelectIndex(index)
                                onDismiss()
                            }
                            .padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.width(64.dp)) {
                            Box(modifier = Modifier.clip(RoundedCornerShape(8.dp))) {
                                MediaThumbnailOrIcon(
                                    name = item.fileName,
                                    path = item.path,
                                    extension = item.fileName.substringAfterLast('.', ""),
                                    sizeDp = 44,
                                    cornerRadius = 8.dp,
                                    contentUri = item.contentUri.takeIf { it.isNotBlank() },
                                    showVideoPlayBadge = false,
                                    lastModifiedMs = item.lastModifiedMs,
                                    modifier = Modifier.width(64.dp).height(40.dp)
                                )
                                if (active) {
                                    Box(
                                        modifier = Modifier
                                            .matchParentSize()
                                            .background(Color.Black.copy(alpha = 0.45f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Default.PlayArrow, contentDescription = "Now playing", tint = Color.White, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                            if (progressFraction > 0f) {
                                Spacer(modifier = Modifier.height(3.dp))
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(3.dp)
                                        .clip(RoundedCornerShape(2.dp))
                                        .background(PlaylistProgressTrack)
                                        .testTag("video_row_progress_$index")
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth(progressFraction)
                                            .height(3.dp)
                                            .background(accent)
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.width(12.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.title,
                                fontFamily = EditorialFonts.Sans,
                                fontSize = 14.sp,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (active) accent else PlaylistInk,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (item.durationMs > 0L) {
                                    "${VideoResumePolicy.formatTimestamp(item.durationMs)} • ${item.folderName}"
                                } else {
                                    item.folderName
                                },
                                fontFamily = EditorialFonts.Mono,
                                fontSize = 11.sp,
                                color = PlaylistMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Box {
                            IconButton(
                                onClick = { rowMenuExpanded = true },
                                modifier = Modifier.testTag("video_row_menu_$index")
                            ) {
                                Icon(Icons.Default.MoreVert, contentDescription = "Video options", tint = PlaylistMuted, modifier = Modifier.size(20.dp))
                            }
                            DropdownMenu(
                                expanded = rowMenuExpanded,
                                onDismissRequest = { rowMenuExpanded = false },
                                modifier = Modifier.background(PlaylistPopupBg)
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Play now", color = PlaylistInk) },
                                    leadingIcon = { Icon(Icons.Default.PlayArrow, null, tint = PlaylistInk) },
                                    onClick = { rowMenuExpanded = false; onSelectIndex(index); onDismiss() }
                                )
                                DropdownMenuItem(
                                    text = { Text("Play next", color = PlaylistInk) },
                                    leadingIcon = { Icon(Icons.Default.QueuePlayNext, null, tint = PlaylistInk) },
                                    onClick = { rowMenuExpanded = false; onPlayNext(item) }
                                )
                                DropdownMenuItem(
                                    text = { Text("Add to queue end", color = PlaylistInk) },
                                    leadingIcon = { Icon(Icons.Default.QueuePlayNext, null, tint = PlaylistInk) },
                                    onClick = { rowMenuExpanded = false; onAddToQueueEnd(item) }
                                )
                                DropdownMenuItem(
                                    text = { Text("Share", color = PlaylistInk) },
                                    leadingIcon = { Icon(Icons.Default.Share, null, tint = PlaylistInk) },
                                    onClick = { rowMenuExpanded = false; onShare(item) }
                                )
                                DropdownMenuItem(
                                    text = { Text("Properties", color = PlaylistInk) },
                                    leadingIcon = { Icon(Icons.Default.Info, null, tint = PlaylistInk) },
                                    onClick = { rowMenuExpanded = false; onProperties(item) }
                                )
                                DropdownMenuItem(
                                    text = { Text("Delete", color = Color(0xFFF87171)) },
                                    leadingIcon = { Icon(Icons.Default.DeleteOutline, null, tint = Color(0xFFF87171)) },
                                    onClick = { rowMenuExpanded = false; onDeleteRequest(item) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
