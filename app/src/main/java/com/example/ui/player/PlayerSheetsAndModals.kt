package com.example.ui.player

import android.content.res.Configuration
import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Equalizer
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FastForward
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.audio.AudioArtworkLoader
import com.example.core.audio.AudioFilePolicy
import com.example.core.audio.AudioTrack
import com.example.core.audio.EditorialSheetHeightPolicy
import com.example.core.audio.SleepTimerPolicy
import java.util.Locale

private val SheetTopShape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)

@Composable
fun EditorialBackdrop(
    visible: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalEditorialColors.current
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(260)),
        exit = fadeOut(tween(220)),
        modifier = modifier
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.backdrop)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                )
        )
    }
}

@Composable
fun EditorialBottomSheetContainer(
    visible: Boolean,
    maxHeightFraction: Float = 0.78f,
    testTag: String,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val colors = LocalEditorialColors.current
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    if (isLandscape) {
        val sideShape = RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp)
        AnimatedVisibility(
            visible = visible,
            enter = slideInHorizontally(
                animationSpec = tween(durationMillis = 300, easing = EditorialEaseOut),
                initialOffsetX = { it }
            ),
            exit = slideOutHorizontally(
                animationSpec = tween(durationMillis = 240, easing = EditorialEaseOut),
                targetOffsetX = { it }
            ),
            modifier = modifier
        ) {
            Box(
                contentAlignment = Alignment.CenterEnd,
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .displayCutoutPadding()
            ) {
                Surface(
                    shape = sideShape,
                    color = colors.paper,
                    border = BorderStroke(1.dp, colors.hairline),
                    shadowElevation = 18.dp,
                    modifier = Modifier
                        .fillMaxHeight()
                        .width(360.dp)
                        .testTag(testTag)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {}
                        )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(top = 16.dp, bottom = 14.dp)
                    ) {
                        content()
                    }
                }
            }
        }
        return
    }

    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically(
            animationSpec = tween(durationMillis = 320, easing = EditorialEaseOut),
            initialOffsetY = { it }
        ),
        exit = slideOutVertically(
            animationSpec = tween(durationMillis = 260, easing = EditorialEaseOut),
            targetOffsetY = { it }
        ),
        modifier = modifier
    ) {
        BoxWithConstraints(
            contentAlignment = Alignment.BottomCenter,
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .displayCutoutPadding()
        ) {
            val resolvedMaxHeight = EditorialSheetHeightPolicy.computeSheetMaxHeightDp(
                availableHeightDp = maxHeight.value,
                maxHeightFraction = maxHeightFraction
            ).dp
            Surface(
                shape = SheetTopShape,
                color = colors.paper,
                border = BorderStroke(1.dp, colors.hairline),
                shadowElevation = 18.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 440.dp)
                    .heightIn(max = resolvedMaxHeight)
                    .testTag(testTag)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(top = 12.dp, bottom = 14.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .width(40.dp)
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(colors.strong)
                            .align(Alignment.CenterHorizontally)
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    content()
                }
            }
        }
    }
}

/** Bottom Sheet 1: Device-wide library / folder playlist queue drawer (`LazyColumn` for 1000+ tracks). */
@Composable
fun PlaylistBottomSheet(
    visible: Boolean,
    tracks: List<AudioTrack>,
    folderName: String,
    currentIndex: Int,
    isPlaying: Boolean,
    upNextQueue: List<String>,
    libraryMode: Boolean = false,
    onSelectTrack: (Int) -> Unit,
    onOpenSongMenu: (AudioTrack) -> Unit,
    onClose: () -> Unit
) {
    val colors = LocalEditorialColors.current
    val queuedIds = remember(upNextQueue) { upNextQueue.toSet() }
    var searchQuery by remember { mutableStateOf("") }

    val filteredEntries = remember(tracks, searchQuery) {
        val q = searchQuery.trim().lowercase(Locale.ROOT)
        if (q.isEmpty()) {
            tracks.mapIndexed { idx, track -> idx to track }
        } else {
            tracks.mapIndexedNotNull { idx, track ->
                val matches = track.title.lowercase(Locale.ROOT).contains(q) ||
                    track.artist.lowercase(Locale.ROOT).contains(q) ||
                    track.fileName.lowercase(Locale.ROOT).contains(q)
                if (matches) idx to track else null
            }
        }
    }

    EditorialBottomSheetContainer(
        visible = visible,
        maxHeightFraction = 0.84f,
        testTag = "playlist_sheet"
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
        ) {
            item(key = "__playlist_header__") {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Library",
                            fontFamily = EditorialFonts.Serif,
                            fontWeight = FontWeight.Medium,
                            fontSize = 22.sp,
                            color = colors.ink
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "${tracks.size} ${if (tracks.size == 1) "track" else "tracks"} on device",
                            fontFamily = EditorialFonts.Mono,
                            fontSize = 11.sp,
                            color = colors.secondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("playlist_count_label")
                        )
                    }
                    IconButton(
                        onClick = onClose,
                        modifier = Modifier.testTag("playlist_close")
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(colors.elevated)
                                .border(1.dp, colors.hairline, CircleShape)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = "Close Playlist",
                                tint = colors.ink,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }

            if (libraryMode && folderName.isNotBlank()) {
                item(key = "__playlist_source_chip__") {
                    Surface(
                        shape = CircleShape,
                        color = colors.elevated,
                        border = BorderStroke(1.dp, colors.hairline),
                        modifier = Modifier
                            .padding(bottom = 10.dp)
                            .testTag("playlist_source_chip")
                    ) {
                        Text(
                            text = "Playing from: $folderName",
                            fontFamily = EditorialFonts.Mono,
                            fontSize = 11.sp,
                            color = colors.secondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                        )
                    }
                }
            }

            item(key = "__playlist_search__") {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = {
                        Text(
                            text = "Search title, artist, or file",
                            fontFamily = EditorialFonts.Sans,
                            fontSize = 13.sp,
                            color = colors.mutedText
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Outlined.Search,
                            contentDescription = null,
                            tint = colors.secondary,
                            modifier = Modifier.size(18.dp)
                        )
                    },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(
                                    imageVector = Icons.Outlined.Close,
                                    contentDescription = "Clear search",
                                    tint = colors.secondary,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = colors.elevated,
                        unfocusedContainerColor = colors.elevated,
                        focusedBorderColor = colors.terracottaText,
                        unfocusedBorderColor = colors.hairline,
                        focusedTextColor = colors.ink,
                        unfocusedTextColor = colors.ink,
                        cursorColor = colors.terracotta
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 10.dp)
                        .testTag("playlist_search_field")
                )
            }

            item(key = "__playlist_divider__") {
                HorizontalDivider(color = colors.hairline)
                Spacer(modifier = Modifier.height(6.dp))
            }

            if (filteredEntries.isEmpty()) {
                item(key = "__playlist_empty__") {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 24.dp)
                    ) {
                        Text(
                            text = if (tracks.isEmpty()) {
                                "No audio tracks found"
                            } else {
                                "No tracks match \"$searchQuery\""
                            },
                            fontFamily = EditorialFonts.Sans,
                            fontSize = 14.sp,
                            color = colors.secondary
                        )
                    }
                }
            } else {
                itemsIndexed(
                    items = filteredEntries,
                    key = { _, entry -> entry.second.id }
                ) { pos, (originalIndex, track) ->
                    val isCurrent = originalIndex == currentIndex
                    val isQueued = track.id in queuedIds
                    PlaylistRowItem(
                        index = originalIndex,
                        track = track,
                        isCurrent = isCurrent,
                        isPlaying = isPlaying && isCurrent,
                        isQueued = isQueued,
                        onClick = { onSelectTrack(originalIndex) },
                        onMoreClick = { onOpenSongMenu(track) }
                    )
                    if (pos < filteredEntries.lastIndex) {
                        HorizontalDivider(
                            color = colors.hairline.copy(alpha = 0.7f),
                            modifier = Modifier.padding(horizontal = 4.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaylistRowItem(
    index: Int,
    track: AudioTrack,
    isCurrent: Boolean,
    isPlaying: Boolean,
    isQueued: Boolean,
    onClick: () -> Unit,
    onMoreClick: () -> Unit
) {
    val colors = LocalEditorialColors.current
    val variant = remember(track.id) { AudioFilePolicy.variantForTrack(track.id) }
    var rowArt by remember(track.artworkCacheKey) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(track.artworkCacheKey) {
        rowArt = AudioArtworkLoader.loadArtwork(track)
    }

    val rowBackground = if (isCurrent) colors.terracottaTint else Color.Transparent

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(rowBackground)
            .clickable(onClick = onClick)
            .padding(start = 6.dp, top = 6.dp, bottom = 6.dp, end = 0.dp)
            .testTag("playlist_row_$index")
    ) {
        // Small swatch or embedded thumbnail
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(
                    Brush.linearGradient(
                        listOf(Color(variant.startHex), Color(variant.endHex))
                    )
                )
                .border(1.dp, colors.hairline, RoundedCornerShape(12.dp))
        ) {
            val bmp = rowArt
            if (bmp != null && !bmp.isRecycled && !isCurrent) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(Color(variant.accentHex))
                ) {
                    if (isPlaying) {
                        MiniEqualizerBars(isPlaying = true, barColor = Color(0xFFFAF9F6))
                    } else {
                        Text(
                            text = String.format(Locale.US, "%02d", index + 1),
                            fontFamily = EditorialFonts.Mono,
                            fontSize = 8.sp,
                            fontWeight = FontWeight.Medium,
                            color = Color(0xFFFAF9F6)
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = track.title,
                    fontFamily = EditorialFonts.Serif,
                    fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Medium,
                    fontSize = 16.sp,
                    color = if (isCurrent) colors.terracottaText else colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (isCurrent) {
                    NowPlayingBars(
                        isPlaying = isPlaying,
                        barColor = colors.terracottaText,
                        withTestTag = false
                    )
                }
                if (isQueued) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(colors.elevated)
                            .border(1.dp, colors.hairline, CircleShape)
                            .padding(horizontal = 6.dp, vertical = 1.dp)
                    ) {
                        Text(
                            text = "Next",
                            fontFamily = EditorialFonts.Mono,
                            fontSize = 9.sp,
                            color = colors.terracottaText
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = buildString {
                    append(track.artist)
                    if (track.durationMs > 0L) {
                        append(" • ")
                        append(AudioFilePolicy.formatTimestamp(track.durationMs))
                    }
                },
                fontFamily = EditorialFonts.Sans,
                fontSize = 12.sp,
                color = colors.secondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        IconButton(
            onClick = onMoreClick,
            modifier = Modifier.testTag("playlist_row_menu_$index")
        ) {
            Icon(
                imageVector = Icons.Outlined.MoreVert,
                contentDescription = "Song options",
                tint = colors.secondary,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

/**
 * Bottom Sheet 2: Player screen 3-dot menu.
 * Round 20 adds Equalizer and Background play toggle rows.
 */
@Composable
fun PlayerMenuBottomSheet(
    visible: Boolean,
    track: AudioTrack?,
    trackIndex: Int,
    sleepStatusLabel: String,
    backgroundPlayEnabled: Boolean,
    onShare: () -> Unit,
    onSetRingtone: () -> Unit,
    onOpenSleepTimer: () -> Unit,
    onOpenEqualizer: () -> Unit,
    onToggleBackgroundPlay: (Boolean) -> Unit,
    onOpenProperties: () -> Unit,
    onMoveToTrash: () -> Unit
) {
    val colors = LocalEditorialColors.current
    val variant = remember(track?.id) {
        AudioFilePolicy.variantForTrack(track?.id ?: "default")
    }

    EditorialBottomSheetContainer(
        visible = visible && track != null,
        maxHeightFraction = 0.72f,
        testTag = "player_menu_sheet"
    ) {
        if (track == null) return@EditorialBottomSheetContainer
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 10.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(colors.elevated)
                    .border(1.dp, colors.hairline, RoundedCornerShape(16.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(variant.accentHex))
                ) {
                    Text(
                        text = String.format(Locale.US, "%02d", (trackIndex + 1).coerceAtLeast(1)),
                        fontFamily = EditorialFonts.Serif,
                        fontStyle = FontStyle.Italic,
                        fontWeight = FontWeight.Medium,
                        fontSize = 13.sp,
                        color = Color(0xFFFAF9F6)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        fontFamily = EditorialFonts.Serif,
                        fontWeight = FontWeight.Medium,
                        fontSize = 16.sp,
                        color = colors.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = track.artist,
                        fontFamily = EditorialFonts.Sans,
                        fontSize = 12.sp,
                        color = colors.secondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
            ) {
                EditorialMenuRow(
                    icon = Icons.Outlined.Share,
                    label = "Share audio",
                    onClick = onShare,
                    testTag = "song_menu_share_current"
                )
                EditorialMenuRow(
                    icon = Icons.Outlined.NotificationsNone,
                    label = "Set as ringtone",
                    onClick = onSetRingtone,
                    testTag = "song_menu_ringtone"
                )
                EditorialMenuRow(
                    icon = Icons.Outlined.Bedtime,
                    label = "Sleep timer",
                    trailingText = sleepStatusLabel,
                    trailingTag = "sleep_timer_status",
                    onClick = onOpenSleepTimer,
                    testTag = "song_menu_sleep"
                )
                EditorialMenuRow(
                    icon = Icons.Outlined.Equalizer,
                    label = "Equalizer",
                    onClick = onOpenEqualizer,
                    testTag = "player_menu_equalizer"
                )
                EditorialToggleMenuRow(
                    icon = Icons.Outlined.Headphones,
                    label = "Background play",
                    checked = backgroundPlayEnabled,
                    onCheckedChange = onToggleBackgroundPlay,
                    testTag = "player_menu_background_toggle"
                )
                EditorialMenuRow(
                    icon = Icons.Outlined.Info,
                    label = "Properties",
                    onClick = onOpenProperties,
                    testTag = "song_menu_properties_current"
                )

                HorizontalDivider(
                    color = colors.hairline,
                    modifier = Modifier.padding(vertical = 6.dp, horizontal = 8.dp)
                )

                EditorialMenuRow(
                    icon = Icons.Outlined.DeleteOutline,
                    label = "Move to trash",
                    tint = colors.danger,
                    labelWeight = FontWeight.Medium,
                    onClick = onMoveToTrash,
                    testTag = "song_menu_trash_current"
                )
            }
        }
    }
}

/** Bottom Sheet 3: Per-song 3-dot menu inside Playlist sheet. */
@Composable
fun SongItemMenuBottomSheet(
    visible: Boolean,
    track: AudioTrack?,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    onShare: () -> Unit,
    onProperties: () -> Unit,
    onMoveToTrash: () -> Unit
) {
    val colors = LocalEditorialColors.current

    EditorialBottomSheetContainer(
        visible = visible && track != null,
        maxHeightFraction = 0.72f,
        testTag = "song_menu_sheet"
    ) {
        if (track == null) return@EditorialBottomSheetContainer
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 6.dp)
            ) {
                Text(
                    text = track.title,
                    fontFamily = EditorialFonts.Serif,
                    fontWeight = FontWeight.Medium,
                    fontSize = 17.sp,
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = track.artist,
                    fontFamily = EditorialFonts.Sans,
                    fontSize = 12.sp,
                    color = colors.secondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            HorizontalDivider(
                color = colors.hairline,
                modifier = Modifier.padding(vertical = 8.dp, horizontal = 6.dp)
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
            ) {
                EditorialMenuRow(
                    icon = Icons.Outlined.FastForward,
                    label = "Play next",
                    iconTint = colors.terracotta,
                    onClick = onPlayNext,
                    testTag = "song_menu_play_next"
                )
                EditorialMenuRow(
                    icon = Icons.Outlined.Add,
                    label = "Add to queue",
                    onClick = onAddToQueue,
                    testTag = "song_menu_add_queue"
                )
                EditorialMenuRow(
                    icon = Icons.Outlined.Share,
                    label = "Share",
                    onClick = onShare,
                    testTag = "song_menu_share"
                )
                EditorialMenuRow(
                    icon = Icons.Outlined.Info,
                    label = "Properties",
                    onClick = onProperties,
                    testTag = "song_menu_properties"
                )

                HorizontalDivider(
                    color = colors.hairline,
                    modifier = Modifier.padding(vertical = 6.dp, horizontal = 8.dp)
                )

                EditorialMenuRow(
                    icon = Icons.Outlined.DeleteOutline,
                    label = "Move to trash",
                    tint = colors.danger,
                    labelWeight = FontWeight.Medium,
                    onClick = onMoveToTrash,
                    testTag = "song_menu_trash"
                )
            }
        }
    }
}

/** Sleep timer chip selector sheet (`Off / 5 / 10 / 15 / 30 / 60 min`). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SleepTimerBottomSheet(
    visible: Boolean,
    selectedMinutes: Int,
    statusLabel: String,
    onSelectMinutes: (Int) -> Unit,
    onClose: () -> Unit
) {
    val colors = LocalEditorialColors.current

    EditorialBottomSheetContainer(
        visible = visible,
        maxHeightFraction = 0.50f,
        testTag = "sleep_timer_sheet"
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column {
                    Text(
                        text = "Sleep timer",
                        fontFamily = EditorialFonts.Serif,
                        fontWeight = FontWeight.Medium,
                        fontSize = 21.sp,
                        color = colors.ink
                    )
                    Text(
                        text = statusLabel,
                        fontFamily = EditorialFonts.Mono,
                        fontSize = 11.sp,
                        color = colors.secondary
                    )
                }
                IconButton(onClick = onClose) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(colors.elevated)
                            .border(1.dp, colors.hairline, CircleShape)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = "Close Sleep Timer",
                            tint = colors.ink,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    SleepTimerPolicy.PRESET_MINUTES.forEach { minutes ->
                        val isSelected = selectedMinutes == minutes
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (isSelected) colors.terracottaTint else colors.elevated,
                            border = BorderStroke(
                                width = 1.dp,
                                color = if (isSelected) colors.terracotta else colors.hairline
                            ),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { onSelectMinutes(minutes) }
                                .testTag("sleep_chip_$minutes")
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp)
                            ) {
                                Text(
                                    text = SleepTimerPolicy.chipLabel(minutes),
                                    fontFamily = EditorialFonts.Mono,
                                    fontSize = 12.sp,
                                    fontWeight = if (isSelected) FontWeight.Medium else FontWeight.Normal,
                                    color = if (isSelected) colors.terracottaText else colors.ink
                                )
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }
}

/** Centered Audio Properties modal (`maxWidth 360.dp`, `24.dp` corners). */
@Composable
fun AudioPropertiesModal(
    visible: Boolean,
    track: AudioTrack?,
    onClose: () -> Unit
) {
    val colors = LocalEditorialColors.current
    AnimatedVisibility(
        visible = visible && track != null,
        enter = fadeIn(tween(200)),
        exit = fadeOut(tween(180))
    ) {
        if (track == null) return@AnimatedVisibility
        val rows = remember(track) { AudioFilePolicy.buildPropertiesRows(track) }
        BoxWithConstraints(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .displayCutoutPadding()
                .padding(horizontal = 20.dp, vertical = 16.dp)
        ) {
            val modalMaxHeight = EditorialSheetHeightPolicy.computeModalMaxHeightDp(
                availableHeightDp = maxHeight.value,
                verticalMarginDp = 0f
            ).dp
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = colors.paper,
                border = BorderStroke(1.dp, colors.hairline),
                shadowElevation = 20.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 360.dp)
                    .heightIn(max = modalMaxHeight)
                    .testTag("props_modal")
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    )
            ) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp)
                    ) {
                        Text(
                            text = "Audio Properties",
                            fontFamily = EditorialFonts.Serif,
                            fontWeight = FontWeight.Medium,
                            fontSize = 21.sp,
                            color = colors.ink
                        )
                        IconButton(
                            onClick = onClose,
                            modifier = Modifier.testTag("props_close")
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(colors.elevated)
                                    .border(1.dp, colors.hairline, CircleShape)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Close,
                                    contentDescription = "Close Properties",
                                    tint = colors.ink,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }

                    HorizontalDivider(color = colors.hairline)

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState())
                            .padding(top = 8.dp)
                    ) {
                        rows.forEachIndexed { idx, row ->
                            Row(
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 7.dp)
                            ) {
                                Text(
                                    text = row.label,
                                    fontFamily = EditorialFonts.Sans,
                                    fontSize = 12.5.sp,
                                    color = colors.secondary,
                                    modifier = Modifier.padding(end = 16.dp)
                                )
                                Text(
                                    text = row.value,
                                    fontFamily = EditorialFonts.Mono,
                                    fontSize = 11.sp,
                                    color = colors.ink,
                                    textAlign = TextAlign.End,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            if (idx < rows.lastIndex) {
                                HorizontalDivider(color = colors.hairline.copy(alpha = 0.7f))
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(18.dp))

                    Button(
                        onClick = onClose,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.ink,
                            contentColor = colors.paper
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("props_done")
                    ) {
                        Text(
                            text = "Done",
                            fontFamily = EditorialFonts.Sans,
                            fontWeight = FontWeight.Medium,
                            fontSize = 14.sp
                        )
                    }
                }
            }
        }
    }
}

/** Calm guidance dialog shown when `WRITE_SETTINGS` is needed for ringtone changes. */
@Composable
fun RingtonePermissionDialog(
    visible: Boolean,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalEditorialColors.current
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(180)),
        exit = fadeOut(tween(150))
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxSize()
                .background(colors.backdrop)
                .padding(24.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = colors.paper,
                border = BorderStroke(1.dp, colors.hairline),
                shadowElevation = 20.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 360.dp)
                    .testTag("ringtone_permission_dialog")
            ) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Text(
                        text = "Allow ringtone change",
                        fontFamily = EditorialFonts.Serif,
                        fontWeight = FontWeight.Medium,
                        fontSize = 20.sp,
                        color = colors.ink
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Android requires the \"Modify system settings\" permission to assign a default ringtone. Enable it in Settings and return here to finish automatically.",
                        fontFamily = EditorialFonts.Sans,
                        fontSize = 13.5.sp,
                        lineHeight = 20.sp,
                        color = colors.secondary
                    )
                    Spacer(modifier = Modifier.height(18.dp))
                    Row(
                        horizontalArrangement = Arrangement.End,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        TextButton(
                            onClick = onDismiss,
                            modifier = Modifier.testTag("ringtone_dialog_cancel")
                        ) {
                            Text(
                                text = "Cancel",
                                fontFamily = EditorialFonts.Sans,
                                color = colors.secondary
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = onOpenSettings,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.terracotta,
                                contentColor = colors.onAccent
                            ),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("ringtone_dialog_open_settings")
                        ) {
                            Text(
                                text = "Open Settings",
                                fontFamily = EditorialFonts.Sans,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Calm pre-permission dialog shown on Android 13+ before requesting `POST_NOTIFICATIONS`. */
@Composable
fun BackgroundNotificationPermissionDialog(
    visible: Boolean,
    onAllow: () -> Unit,
    onContinueWithout: () -> Unit,
    title: String = "Show playback controls",
    body: String = "Allow notifications so File Claw can display play/pause, skip, and lock-screen controls while music plays in the background."
) {
    val colors = LocalEditorialColors.current
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(180)),
        exit = fadeOut(tween(150))
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxSize()
                .background(colors.backdrop)
                .padding(24.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = colors.paper,
                border = BorderStroke(1.dp, colors.hairline),
                shadowElevation = 20.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 360.dp)
                    .testTag("background_notification_permission_dialog")
            ) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Text(
                        text = title,
                        fontFamily = EditorialFonts.Serif,
                        fontWeight = FontWeight.Medium,
                        fontSize = 20.sp,
                        color = colors.ink
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = body,
                        fontFamily = EditorialFonts.Sans,
                        fontSize = 13.5.sp,
                        lineHeight = 20.sp,
                        color = colors.secondary
                    )
                    Spacer(modifier = Modifier.height(18.dp))
                    Row(
                        horizontalArrangement = Arrangement.End,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        TextButton(
                            onClick = onContinueWithout,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("background_notif_dialog_skip")
                        ) {
                            Text(
                                text = "Not now",
                                fontFamily = EditorialFonts.Sans,
                                color = colors.secondary
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = onAllow,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.terracotta,
                                contentColor = Color.White
                            ),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("background_notif_dialog_allow")
                        ) {
                            Text(
                                text = "Allow",
                                fontFamily = EditorialFonts.Sans,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Calm inline error card shown inside the artwork frame when a track fails to decode. */
@Composable
fun PlayerErrorCard(
    message: String,
    canSkip: Boolean,
    onRetry: () -> Unit,
    onSkip: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalEditorialColors.current
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.hairline),
        modifier = modifier.fillMaxWidth().padding(horizontal = 4.dp)
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.padding(24.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(colors.dangerTint)
            ) {
                Icon(
                    imageVector = Icons.Outlined.ErrorOutline,
                    contentDescription = null,
                    tint = colors.danger,
                    modifier = Modifier.size(24.dp)
                )
            }
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = "Playback error",
                fontFamily = EditorialFonts.Serif,
                fontWeight = FontWeight.Medium,
                fontSize = 19.sp,
                color = colors.ink
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = message,
                fontFamily = EditorialFonts.Sans,
                fontSize = 13.sp,
                color = colors.secondary,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(18.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = onRetry,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.terracotta,
                        contentColor = colors.onAccent
                    ),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("player_error_retry")
                ) {
                    Text(
                        text = "Retry",
                        fontFamily = EditorialFonts.Sans,
                        fontWeight = FontWeight.Medium
                    )
                }
                if (canSkip) {
                    OutlinedButton(
                        onClick = onSkip,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, colors.strong),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.ink),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("player_error_skip")
                    ) {
                        Text(
                            text = "Skip",
                            fontFamily = EditorialFonts.Sans,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EditorialMenuRow(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    testTag: String,
    tint: Color? = null,
    iconTint: Color? = null,
    labelWeight: FontWeight = FontWeight.Normal,
    trailingText: String? = null,
    trailingTag: String? = null
) {
    val colors = LocalEditorialColors.current
    val resolvedLabelColor = tint ?: colors.ink
    val resolvedIconColor = iconTint ?: tint ?: colors.secondary

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .testTag(testTag)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = resolvedIconColor,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(14.dp))
        Text(
            text = label,
            fontFamily = EditorialFonts.Sans,
            fontWeight = labelWeight,
            fontSize = 14.sp,
            color = resolvedLabelColor,
            modifier = Modifier.weight(1f)
        )
        if (trailingText != null) {
            Text(
                text = trailingText,
                fontFamily = EditorialFonts.Mono,
                fontSize = 11.sp,
                color = colors.mutedText,
                modifier = if (trailingTag != null) Modifier.testTag(trailingTag) else Modifier
            )
        }
    }
}

@Composable
private fun EditorialToggleMenuRow(
    icon: ImageVector,
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    val colors = LocalEditorialColors.current
    val switchColors = SwitchDefaults.colors(
        checkedThumbColor = Color.White,
        checkedTrackColor = colors.terracotta,
        checkedBorderColor = colors.terracotta,
        uncheckedThumbColor = Color.White,
        uncheckedTrackColor = if (colors.isDark) colors.strong else colors.secondary,
        uncheckedBorderColor = if (colors.isDark) colors.strong else colors.secondary
    )

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable { onCheckedChange(!checked) }
            .padding(start = 14.dp, end = 8.dp, top = 4.dp, bottom = 4.dp)
            .testTag(testTag)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = colors.secondary,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(14.dp))
        Text(
            text = label,
            fontFamily = EditorialFonts.Sans,
            fontWeight = FontWeight.Normal,
            fontSize = 14.sp,
            color = colors.ink,
            modifier = Modifier.weight(1f)
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = switchColors
        )
    }
}
