package com.example.ui.filemanager

import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import com.example.ui.component.ClaudeWhiteDropdownMenu
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloseFullscreen
import androidx.compose.material.icons.outlined.Collections
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material.icons.outlined.Photo
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.surfaceColorAtElevation
import androidx.compose.runtime.Composable
import com.example.core.filemanager.FileManagerRepository
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import com.example.ui.component.FileIcon
import com.example.ui.component.VideoThumbnailCachePolicy
import com.example.ui.component.formatFileSize
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import java.io.File

@Composable
fun CompactMaximizeToggleButton(
    isMaximized: Boolean,
    onToggleMaximize: () -> Unit,
    modifier: Modifier = Modifier
) {
    IconButton(
        onClick = onToggleMaximize,
        modifier = modifier
            .size(48.dp)
            .testTag("fm_maximize_button")
    ) {
        Surface(
            shape = RoundedCornerShape(9.dp),
            color = MaterialTheme.colorScheme.primary,
            shadowElevation = 1.dp,
            modifier = Modifier.size(if (isMaximized) 32.dp else 28.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = if (isMaximized) Icons.Outlined.CloseFullscreen else Icons.Outlined.OpenInFull,
                    contentDescription = if (isMaximized) "Minimize File Manager" else "Maximize File Manager",
                    tint = Color.White,
                    modifier = Modifier.size(if (isMaximized) 16.dp else 14.dp)
                )
            }
        }
    }
}

data class SelectionSizeSummary(
    val totalBytes: Long? = null,
    val isCalculating: Boolean = false
)

val LocalFileManagerSelectionSummary = compositionLocalOf<SelectionSizeSummary?> { null }

@Composable
fun FileManagerSubHeader(
    title: String,
    subtitle: String? = null,
    onBack: () -> Unit,
    isMaximized: Boolean,
    @Suppress("UNUSED_PARAMETER") onToggleMaximize: (() -> Unit)? = null,
    isSelectionMode: Boolean = false,
    selectedCount: Int = 0,
    selectedTotalBytes: Long? = null,
    isCalculatingSelectionSize: Boolean = false,
    onClearSelection: (() -> Unit)? = null,
    onSelectAll: (() -> Unit)? = null,
    onEnterSelectionMode: (() -> Unit)? = null,
    sortOption: FileSortOption? = null,
    onSortChange: ((FileSortOption) -> Unit)? = null,
    useArrivalOrder: Boolean? = null,
    onToggleArrivalOrder: (() -> Unit)? = null,
    trashSortOption: TrashSortOption? = null,
    onTrashSortChange: ((TrashSortOption) -> Unit)? = null,
    isGridView: Boolean? = null,
    onToggleGrid: (() -> Unit)? = null,
    showHiddenFiles: Boolean? = null,
    onToggleHidden: (() -> Unit)? = null,
    onNewFolder: (() -> Unit)? = null,
    onEmptyTrash: (() -> Unit)? = null,
    onBrowseToAddSafe: (() -> Unit)? = null,
    onOpenSafeShortcut: (() -> Unit)? = null,
    onLockSafe: (() -> Unit)? = null,
    onChangeSafePin: (() -> Unit)? = null,
    onRefresh: (() -> Unit)? = null,
    refreshFirst: Boolean = false,
    expandableSortSection: Boolean = false,
    headerTrailingActions: (@Composable RowScope.() -> Unit)? = null
) {
    var headerMenuExpanded by remember { mutableStateOf(false) }
    var sortExpanded by remember { mutableStateOf(false) }
    val showSelectionHeader = isSelectionMode
    val localSummary = LocalFileManagerSelectionSummary.current
    val effectiveSelectedBytes = selectedTotalBytes ?: localSummary?.totalBytes
    val effectiveCalculating = isCalculatingSelectionSize || (localSummary?.isCalculating == true)
    val selectionSubtitle = if (showSelectionHeader && selectedCount > 0) {
        when {
            effectiveCalculating && effectiveSelectedBytes != null && effectiveSelectedBytes > 0L ->
                "Calculating... (${formatFileSize(effectiveSelectedBytes)})"
            effectiveCalculating -> "Calculating..."
            effectiveSelectedBytes != null -> formatFileSize(effectiveSelectedBytes)
            else -> null
        }
    } else {
        null
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = if (isMaximized) 4.dp else 0.dp, vertical = 2.dp)
        ) {
            // Left: Back or Clear Selection
            IconButton(
                onClick = {
                    if (showSelectionHeader && onClearSelection != null) {
                        onClearSelection()
                    } else {
                        onBack()
                    }
                },
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .size(48.dp)
                    .testTag("fm_sub_back_button")
            ) {
                Icon(
                    imageVector = if (showSelectionHeader) Icons.Default.Close else Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = if (showSelectionHeader) "Clear selection" else "Back",
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(20.dp)
                )
            }

            // Center: File/Folder Title + Subtitle
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(
                        start = 52.dp,
                        end = if (!showSelectionHeader && headerTrailingActions != null) 144.dp else 52.dp
                    ),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = if (showSelectionHeader) {
                        if (selectedCount > 0) "$selectedCount selected" else "Select items"
                    } else {
                        title
                    },
                    fontSize = if (isMaximized) 16.5.sp else 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val resolvedSubtitle = if (showSelectionHeader) selectionSubtitle else subtitle
                if (!resolvedSubtitle.isNullOrBlank()) {
                    Text(
                        text = resolvedSubtitle,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.56f),
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Right: Optional trailing actions + Select All / 3-dot options menu
            Row(
                modifier = Modifier.align(Alignment.CenterEnd),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (!showSelectionHeader && headerTrailingActions != null) {
                    headerTrailingActions()
                }
                Box {
                    if (showSelectionHeader) {
                        if (onSelectAll != null) {
                            IconButton(
                                onClick = onSelectAll,
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("fm_select_all_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.SelectAll,
                                    contentDescription = "Select all",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(21.dp)
                                )
                            }
                        }
                    } else {
                    val hasAnyMenuAction = onNewFolder != null ||
                        onToggleGrid != null ||
                        onToggleHidden != null ||
                        onSortChange != null ||
                        (trashSortOption != null && onTrashSortChange != null) ||
                        onEnterSelectionMode != null ||
                        onEmptyTrash != null ||
                        onBrowseToAddSafe != null ||
                        onOpenSafeShortcut != null ||
                        onLockSafe != null ||
                        onChangeSafePin != null ||
                        onRefresh != null
                    if (hasAnyMenuAction) {
                        IconButton(
                            onClick = {
                                sortExpanded = false
                                headerMenuExpanded = true
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("fm_header_more_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.MoreVert,
                                contentDescription = "Folder options",
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        ClaudeWhiteDropdownMenu(
                            expanded = headerMenuExpanded,
                            onDismissRequest = {
                                headerMenuExpanded = false
                                sortExpanded = false
                            }
                        ) {
                            val activeCharcoal = MaterialTheme.colorScheme.onSurface

                            if (refreshFirst && onRefresh != null) {
                                DropdownMenuItem(
                                    text = { Text("Refresh", color = activeCharcoal, fontWeight = FontWeight.Medium) },
                                    leadingIcon = {
                                        Icon(Icons.Outlined.Refresh, contentDescription = null, tint = activeCharcoal, modifier = Modifier.size(20.dp))
                                    },
                                    onClick = {
                                        headerMenuExpanded = false
                                        sortExpanded = false
                                        onRefresh()
                                    }
                                )
                            }
                            if (onNewFolder != null) {
                                DropdownMenuItem(
                                    text = { Text("New folder", color = activeCharcoal, fontWeight = FontWeight.Medium) },
                                    leadingIcon = {
                                        Icon(Icons.Outlined.CreateNewFolder, contentDescription = null, tint = activeCharcoal, modifier = Modifier.size(20.dp))
                                    },
                                    onClick = {
                                        headerMenuExpanded = false
                                        sortExpanded = false
                                        onNewFolder()
                                    }
                                )
                            }
                            if (onToggleGrid != null && isGridView != null) {
                                DropdownMenuItem(
                                    text = { Text(if (isGridView) "List view" else "Grid view", color = activeCharcoal, fontWeight = FontWeight.Medium) },
                                    leadingIcon = {
                                        Icon(
                                            if (isGridView) Icons.AutoMirrored.Outlined.ViewList else Icons.Outlined.GridView,
                                            contentDescription = null,
                                            tint = activeCharcoal,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    },
                                    onClick = {
                                        headerMenuExpanded = false
                                        sortExpanded = false
                                        onToggleGrid()
                                    }
                                )
                            }
                            if (onToggleHidden != null && showHiddenFiles != null) {
                                DropdownMenuItem(
                                    text = { Text(if (showHiddenFiles) "Hide hidden files" else "Show hidden files", color = activeCharcoal, fontWeight = FontWeight.Medium) },
                                    leadingIcon = {
                                        Icon(
                                            if (showHiddenFiles) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                            contentDescription = null,
                                            tint = activeCharcoal,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    },
                                    onClick = {
                                        headerMenuExpanded = false
                                        sortExpanded = false
                                        onToggleHidden()
                                    }
                                )
                            }
                            if (onBrowseToAddSafe != null) {
                                DropdownMenuItem(
                                    text = { Text("Add files to Safe", color = activeCharcoal, fontWeight = FontWeight.Medium) },
                                    leadingIcon = {
                                        Icon(Icons.Outlined.Lock, contentDescription = null, tint = activeCharcoal, modifier = Modifier.size(20.dp))
                                    },
                                    onClick = {
                                        headerMenuExpanded = false
                                        sortExpanded = false
                                        onBrowseToAddSafe()
                                    }
                                )
                            }
                            if (onChangeSafePin != null) {
                                DropdownMenuItem(
                                    text = { Text("Change Safe PIN", color = activeCharcoal, fontWeight = FontWeight.Medium) },
                                    leadingIcon = {
                                        Icon(Icons.Outlined.Key, contentDescription = null, tint = activeCharcoal, modifier = Modifier.size(20.dp))
                                    },
                                    onClick = {
                                        headerMenuExpanded = false
                                        sortExpanded = false
                                        onChangeSafePin()
                                    }
                                )
                            }
                            if (onLockSafe != null) {
                                DropdownMenuItem(
                                    text = { Text("Lock Private Safe", color = activeCharcoal, fontWeight = FontWeight.Medium) },
                                    leadingIcon = {
                                        Icon(Icons.Outlined.Lock, contentDescription = null, tint = activeCharcoal, modifier = Modifier.size(20.dp))
                                    },
                                    onClick = {
                                        headerMenuExpanded = false
                                        sortExpanded = false
                                        onLockSafe()
                                    }
                                )
                            }
                            if (onOpenSafeShortcut != null) {
                                DropdownMenuItem(
                                    text = { Text("Private Safe", color = activeCharcoal, fontWeight = FontWeight.Medium) },
                                    leadingIcon = {
                                        Icon(Icons.Outlined.Lock, contentDescription = null, tint = activeCharcoal, modifier = Modifier.size(20.dp))
                                    },
                                    onClick = {
                                        headerMenuExpanded = false
                                        sortExpanded = false
                                        onOpenSafeShortcut()
                                    }
                                )
                            }
                            if (onEnterSelectionMode != null) {
                                DropdownMenuItem(
                                    text = { Text("Select", color = activeCharcoal, fontWeight = FontWeight.Medium) },
                                    leadingIcon = {
                                        Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = activeCharcoal, modifier = Modifier.size(20.dp))
                                    },
                                    onClick = {
                                        headerMenuExpanded = false
                                        sortExpanded = false
                                        onEnterSelectionMode()
                                    }
                                )
                            }
                            if (onEmptyTrash != null) {
                                DropdownMenuItem(
                                    text = { Text("Empty Trash", color = activeCharcoal, fontWeight = FontWeight.Medium) },
                                    leadingIcon = {
                                        Icon(Icons.Outlined.DeleteSweep, contentDescription = null, tint = activeCharcoal, modifier = Modifier.size(20.dp))
                                    },
                                    onClick = {
                                        headerMenuExpanded = false
                                        sortExpanded = false
                                        onEmptyTrash()
                                    }
                                )
                            }
                            if (!refreshFirst && onRefresh != null) {
                                DropdownMenuItem(
                                    text = { Text("Refresh", color = activeCharcoal, fontWeight = FontWeight.Medium) },
                                    leadingIcon = {
                                        Icon(Icons.Outlined.Refresh, contentDescription = null, tint = activeCharcoal, modifier = Modifier.size(20.dp))
                                    },
                                    onClick = {
                                        headerMenuExpanded = false
                                        sortExpanded = false
                                        onRefresh()
                                    }
                                )
                            }
                            if (onSortChange != null && sortOption != null) {
                                HorizontalDivider(
                                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                                )
                                if (expandableSortSection) {
                                    val chevronRotation by animateFloatAsState(
                                        targetValue = if (sortExpanded) 180f else 0f,
                                        label = "sort_chevron_rotation"
                                    )
                                    val activeSortLabel = when {
                                        sortOption == FileSortOption.DATE_DESC && useArrivalOrder == true ->
                                            "Newest added"
                                        sortOption == FileSortOption.DATE_DESC && useArrivalOrder == false ->
                                            "Date modified (mtime)"
                                        else -> sortOption.label
                                    }
                                    DropdownMenuItem(
                                        text = {
                                            Column {
                                                Text(
                                                    text = "Sort by",
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = activeCharcoal
                                                )
                                                Text(
                                                    text = activeSortLabel,
                                                    fontSize = 11.sp,
                                                    color = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.testTag("fm_sort_active_label")
                                                )
                                            }
                                        },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Outlined.Sort,
                                                contentDescription = null,
                                                tint = activeCharcoal,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        },
                                        trailingIcon = {
                                            Icon(
                                                imageVector = Icons.Default.ExpandMore,
                                                contentDescription = if (sortExpanded) "Collapse sort options" else "Expand sort options",
                                                tint = activeCharcoal.copy(alpha = 0.7f),
                                                modifier = Modifier
                                                    .size(20.dp)
                                                    .rotate(chevronRotation)
                                            )
                                        },
                                        onClick = { sortExpanded = !sortExpanded },
                                        modifier = Modifier.testTag("fm_menu_sort_by_toggle")
                                    )
                                    AnimatedVisibility(visible = sortExpanded) {
                                        Column {
                                            FileSortOption.entries.forEach { option ->
                                                val selected = option == sortOption
                                                DropdownMenuItem(
                                                    text = {
                                                        Text(
                                                            text = option.label,
                                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                                            color = if (selected) MaterialTheme.colorScheme.primary else activeCharcoal
                                                        )
                                                    },
                                                    leadingIcon = {
                                                        if (selected) {
                                                            Icon(
                                                                imageVector = Icons.Default.Check,
                                                                contentDescription = null,
                                                                tint = MaterialTheme.colorScheme.primary,
                                                                modifier = Modifier.size(18.dp)
                                                            )
                                                        } else {
                                                            Spacer(modifier = Modifier.size(18.dp))
                                                        }
                                                    },
                                                    onClick = {
                                                        sortExpanded = false
                                                        headerMenuExpanded = false
                                                        onSortChange(option)
                                                    },
                                                    modifier = Modifier.testTag("fm_sort_option_${option.name}")
                                                )
                                            }
                                            if (sortOption == FileSortOption.DATE_DESC &&
                                                useArrivalOrder != null &&
                                                onToggleArrivalOrder != null
                                            ) {
                                                HorizontalDivider(
                                                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
                                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp)
                                                )
                                                DropdownMenuItem(
                                                    text = {
                                                        Text(
                                                            text = if (useArrivalOrder) {
                                                                "Prefer newly added first"
                                                            } else {
                                                                "Prefer newly added first (off)"
                                                            },
                                                            fontSize = 12.sp,
                                                            fontWeight = FontWeight.Medium,
                                                            color = if (useArrivalOrder) MaterialTheme.colorScheme.primary else activeCharcoal
                                                        )
                                                    },
                                                    leadingIcon = {
                                                        if (useArrivalOrder) {
                                                            Icon(
                                                                imageVector = Icons.Default.Check,
                                                                contentDescription = null,
                                                                tint = MaterialTheme.colorScheme.primary,
                                                                modifier = Modifier.size(18.dp)
                                                            )
                                                        } else {
                                                            Spacer(modifier = Modifier.size(18.dp))
                                                        }
                                                    },
                                                    onClick = {
                                                        sortExpanded = false
                                                        headerMenuExpanded = false
                                                        onToggleArrivalOrder()
                                                    },
                                                    modifier = Modifier.testTag("fm_sort_arrival_toggle")
                                                )
                                            }
                                        }
                                    }
                                } else {
                                    FileSortOption.entries.forEach { option ->
                                        val selected = option == sortOption
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = "Sort: ${option.label}",
                                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                                    color = activeCharcoal
                                                )
                                            },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = if (selected) Icons.Default.Check else Icons.AutoMirrored.Outlined.Sort,
                                                    contentDescription = null,
                                                    tint = activeCharcoal,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                            },
                                            onClick = {
                                                headerMenuExpanded = false
                                                onSortChange(option)
                                            }
                                        )
                                    }
                                }
                            } else if (trashSortOption != null && onTrashSortChange != null) {
                                HorizontalDivider(
                                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                                )
                                val chevronRotation by animateFloatAsState(
                                    targetValue = if (sortExpanded) 180f else 0f,
                                    label = "trash_sort_chevron_rotation"
                                )
                                DropdownMenuItem(
                                    text = {
                                        Column {
                                            Text(
                                                text = "Sort by",
                                                fontWeight = FontWeight.SemiBold,
                                                color = activeCharcoal
                                            )
                                            Text(
                                                text = trashSortOption.label,
                                                fontSize = 11.sp,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Outlined.Sort,
                                            contentDescription = null,
                                            tint = activeCharcoal,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    },
                                    trailingIcon = {
                                        Icon(
                                            imageVector = Icons.Default.ExpandMore,
                                            contentDescription = if (sortExpanded) "Collapse sort options" else "Expand sort options",
                                            tint = activeCharcoal.copy(alpha = 0.7f),
                                            modifier = Modifier
                                                .size(20.dp)
                                                .rotate(chevronRotation)
                                        )
                                    },
                                    onClick = { sortExpanded = !sortExpanded },
                                    modifier = Modifier.testTag("fm_menu_trash_sort_by_toggle")
                                )
                                AnimatedVisibility(visible = sortExpanded) {
                                    Column {
                                        TrashSortOption.entries.forEach { option ->
                                            val selected = option == trashSortOption
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        text = option.label,
                                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                                        color = if (selected) MaterialTheme.colorScheme.primary else activeCharcoal
                                                    )
                                                },
                                                leadingIcon = {
                                                    if (selected) {
                                                        Icon(
                                                            imageVector = Icons.Default.Check,
                                                            contentDescription = null,
                                                            tint = MaterialTheme.colorScheme.primary,
                                                            modifier = Modifier.size(18.dp)
                                                        )
                                                    } else {
                                                        Spacer(modifier = Modifier.size(18.dp))
                                                    }
                                                },
                                                onClick = {
                                                    sortExpanded = false
                                                    headerMenuExpanded = false
                                                    onTrashSortChange(option)
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
        HorizontalDivider(
            thickness = 0.8.dp,
            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
        )
    }
}

private fun resolveAlbumSelectionPath(album: PhotoAlbum): String {
    return album.folderPath.takeIf { it.isNotBlank() }
        ?: album.coverPath.substringBeforeLast('/', "").takeIf { it.isNotBlank() }
        ?: album.coverPath
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PhotoAlbumsView(
    albums: List<PhotoAlbum>,
    totalPhotos: Int,
    isLoading: Boolean,
    isMaximized: Boolean,
    onToggleMaximize: (() -> Unit)? = null,
    sortOption: FileSortOption = FileSortOption.DATE_DESC,
    onSortChange: ((FileSortOption) -> Unit)? = null,
    isGridView: Boolean = true,
    onToggleGrid: (() -> Unit)? = null,
    selectedPaths: Set<String> = emptySet(),
    isSelectionMode: Boolean = false,
    onClearSelection: () -> Unit = {},
    onSelectAllAlbums: () -> Unit = {},
    onToggleAlbumSelect: (PhotoAlbum) -> Unit = {},
    onEnsureAlbumSelected: (PhotoAlbum) -> Unit = {},
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onOpenAllPhotos: () -> Unit,
    onOpenAlbum: (PhotoAlbum) -> Unit,
    initialScrollIndex: Int = 0,
    initialScrollOffset: Int = 0,
    onScrollPositionChanged: (Int, Int) -> Unit = { _, _ -> }
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val sortedAlbums = remember(albums, sortOption) {
        FileManagerRepository.sortPhotoAlbums(albums, sortOption)
    }

    Column(modifier = Modifier.fillMaxSize()) {
        FileManagerSubHeader(
            title = "Photo Albums",
            subtitle = "${sortedAlbums.size} albums · $totalPhotos photos",
            onBack = onBack,
            isMaximized = isMaximized,
            onToggleMaximize = onToggleMaximize,
            isSelectionMode = isSelectionMode,
            selectedCount = selectedPaths.size,
            onClearSelection = onClearSelection,
            onSelectAll = onSelectAllAlbums,
            sortOption = sortOption,
            onSortChange = onSortChange,
            isGridView = isGridView,
            onToggleGrid = onToggleGrid,
            onRefresh = onRefresh,
            expandableSortSection = true
        )

        when {
            isLoading && sortedAlbums.isEmpty() -> LoadingFileManagerState("Loading photo albums…")
            sortedAlbums.isEmpty() -> EmptyFileManagerState(
                icon = Icons.Outlined.Photo,
                title = "No photos found",
                subtitle = "Grant media access or save images on your device to see them organized into albums."
            )
            isGridView -> {
                val columns = 2
                val gridState = rememberLazyGridState(
                    initialFirstVisibleItemIndex = initialScrollIndex,
                    initialFirstVisibleItemScrollOffset = initialScrollOffset
                )
                LaunchedEffect(gridState) {
                    snapshotFlow { gridState.firstVisibleItemIndex to gridState.firstVisibleItemScrollOffset }
                        .distinctUntilChanged()
                        .collectLatest { (index, offset) ->
                            onScrollPositionChanged(index, offset)
                        }
                }
                val albumCardColor = MaterialTheme.colorScheme.surfaceColorAtElevation(2.dp)
                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Fixed(columns),
                    contentPadding = PaddingValues(horizontal = if (isMaximized) 14.dp else 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    item(key = "all_photos_shortcut") {
                        val firstCover = sortedAlbums.first()
                        val allCoverKey = remember(firstCover.coverUri, firstCover.coverPath, firstCover.latestModified) {
                            "album_all:${firstCover.coverUri ?: firstCover.coverPath}:${firstCover.latestModified}"
                        }
                        val allInteraction = remember { MutableInteractionSource() }
                        val allPressed by allInteraction.collectIsPressedAsState()
                        val allScale by animateFloatAsState(
                            targetValue = if (allPressed) 0.972f else 1f,
                            animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                            label = "all_photos_press"
                        )
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = albumCardColor,
                            tonalElevation = 2.dp,
                            modifier = Modifier
                                .graphicsLayer {
                                    scaleX = allScale
                                    scaleY = allScale
                                }
                                .clip(RoundedCornerShape(14.dp))
                                .combinedClickable(
                                    interactionSource = allInteraction,
                                    indication = LocalIndication.current,
                                    onClick = { if (!isSelectionMode) onOpenAllPhotos() }
                                )
                                .testTag("fm_album_all_photos")
                        ) {
                            Column {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .aspectRatio(1.05f)
                                        .clip(RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp))
                                        .background(Color(0xFF1E293B))
                                ) {
                                    val allCoverRequest = remember(context, allCoverKey) {
                                        ImageRequest.Builder(context)
                                            .data(firstCover.coverUri ?: File(firstCover.coverPath))
                                            .size(384, 384)
                                            .memoryCacheKey(allCoverKey)
                                            .diskCacheKey(allCoverKey)
                                            .memoryCachePolicy(CachePolicy.ENABLED)
                                            .diskCachePolicy(CachePolicy.ENABLED)
                                            .placeholder(android.graphics.drawable.ColorDrawable(0xFF1E293B.toInt()))
                                            .crossfade(120)
                                            .build()
                                    }
                                    AsyncImage(
                                        model = allCoverRequest,
                                        contentDescription = "All Photos",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(44.dp)
                                            .align(Alignment.BottomCenter)
                                            .background(
                                                androidx.compose.ui.graphics.Brush.verticalGradient(
                                                    listOf(Color.Transparent, Color.Black.copy(alpha = 0.28f))
                                                )
                                            )
                                    )
                                    Surface(
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier
                                            .align(Alignment.BottomStart)
                                            .padding(8.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.Collections,
                                                contentDescription = null,
                                                tint = Color.White,
                                                modifier = Modifier.size(12.dp)
                                            )
                                            Text(
                                                text = "ALL",
                                                fontSize = 9.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = Color.White
                                            )
                                        }
                                    }
                                }
                                Column(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = "All Photos",
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.primary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = MediaGridVisualPolicy.formatAlbumPhotoCount(totalPhotos),
                                        fontSize = 11.5.sp,
                                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.68f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }

                    items(
                        items = sortedAlbums,
                        key = { it.id },
                        contentType = { "photo_album" }
                    ) { album ->
                        val selectionPath = remember(album) { resolveAlbumSelectionPath(album) }
                        val isSelected = selectedPaths.contains(selectionPath)
                        val albumCoverKey = remember(album.id, album.coverUri, album.coverPath, album.latestModified) {
                            "album_cover:${album.id}:${album.coverUri ?: album.coverPath}:${album.latestModified}"
                        }
                        val cardInteraction = remember(album.id) { MutableInteractionSource() }
                        val isPressed by cardInteraction.collectIsPressedAsState()
                        val cardScale by animateFloatAsState(
                            targetValue = if (isPressed) 0.972f else 1f,
                            animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                            label = "album_card_press"
                        )
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
                            } else {
                                albumCardColor
                            },
                            border = if (isSelected) {
                                BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
                            } else {
                                null
                            },
                            tonalElevation = if (isSelected) 3.dp else 2.dp,
                            modifier = Modifier
                                .graphicsLayer {
                                    scaleX = cardScale
                                    scaleY = cardScale
                                }
                                .clip(RoundedCornerShape(14.dp))
                                .combinedClickable(
                                    interactionSource = cardInteraction,
                                    indication = LocalIndication.current,
                                    onClick = {
                                        if (isSelectionMode) {
                                            onToggleAlbumSelect(album)
                                        } else {
                                            onOpenAlbum(album)
                                        }
                                    },
                                    onLongClick = {
                                        runCatching { haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
                                        if (!isSelected) {
                                            onEnsureAlbumSelected(album)
                                        } else {
                                            onToggleAlbumSelect(album)
                                        }
                                    }
                                )
                                .testTag("fm_album_${album.name}")
                        ) {
                            Column {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .aspectRatio(1.05f)
                                        .clip(RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp))
                                        .background(Color(0xFF1E293B))
                                ) {
                                    val albumCoverRequest = remember(context, albumCoverKey) {
                                        ImageRequest.Builder(context)
                                            .data(album.coverUri ?: File(album.coverPath))
                                            .size(384, 384)
                                            .memoryCacheKey(albumCoverKey)
                                            .diskCacheKey(albumCoverKey)
                                            .memoryCachePolicy(CachePolicy.ENABLED)
                                            .diskCachePolicy(CachePolicy.ENABLED)
                                            .placeholder(android.graphics.drawable.ColorDrawable(0xFF1E293B.toInt()))
                                            .crossfade(120)
                                            .build()
                                    }
                                    AsyncImage(
                                        model = albumCoverRequest,
                                        contentDescription = album.name,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(32.dp)
                                            .align(Alignment.BottomCenter)
                                            .background(
                                                androidx.compose.ui.graphics.Brush.verticalGradient(
                                                    listOf(Color.Transparent, Color.Black.copy(alpha = 0.18f))
                                                )
                                            )
                                    )
                                    if (isSelectionMode) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .background(
                                                    if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.24f)
                                                    else Color.Black.copy(alpha = 0.14f)
                                                )
                                        )
                                        Icon(
                                            imageVector = if (isSelected) Icons.Filled.CheckCircle else Icons.Outlined.CheckCircle,
                                            contentDescription = if (isSelected) "Selected" else "Select ${album.name}",
                                            tint = if (isSelected) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.9f),
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .padding(8.dp)
                                                .size(22.dp)
                                        )
                                    }
                                }
                                Column(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = album.name,
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = MediaGridVisualPolicy.formatAlbumPhotoCount(album.count),
                                        fontSize = 11.5.sp,
                                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.68f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
            else -> {
                val listState = rememberLazyListState(
                    initialFirstVisibleItemIndex = initialScrollIndex,
                    initialFirstVisibleItemScrollOffset = initialScrollOffset
                )
                LaunchedEffect(listState) {
                    snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }
                        .distinctUntilChanged()
                        .collectLatest { (index, offset) ->
                            onScrollPositionChanged(index, offset)
                        }
                }
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(vertical = 8.dp, horizontal = if (isMaximized) 14.dp else 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    item(key = "all_photos_shortcut_row") {
                        val firstCover = sortedAlbums.first()
                        val allCoverKey = remember(firstCover.coverUri, firstCover.coverPath, firstCover.latestModified) {
                            "album_all:${firstCover.coverUri ?: firstCover.coverPath}:${firstCover.latestModified}"
                        }
                        Surface(
                            onClick = { if (!isSelectionMode) onOpenAllPhotos() },
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(50.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(Color(0xFF1E293B)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    val allCoverRequest = remember(context, allCoverKey) {
                                        ImageRequest.Builder(context)
                                            .data(firstCover.coverUri ?: File(firstCover.coverPath))
                                            .size(256, 256)
                                            .memoryCacheKey(allCoverKey)
                                            .diskCacheKey(allCoverKey)
                                            .memoryCachePolicy(CachePolicy.ENABLED)
                                            .diskCachePolicy(CachePolicy.ENABLED)
                                            .crossfade(120)
                                            .build()
                                    }
                                    AsyncImage(
                                        model = allCoverRequest,
                                        contentDescription = "All Photos",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(Color.Black.copy(alpha = 0.28f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Collections,
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "All Photos",
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.primary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = "$totalPhotos photos",
                                        fontSize = 11.5.sp,
                                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)
                                    )
                                }
                                Icon(
                                    imageVector = Icons.Default.ChevronRight,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }

                    items(
                        items = sortedAlbums,
                        key = { it.id },
                        contentType = { "photo_album_row" }
                    ) { album ->
                        val selectionPath = remember(album) { resolveAlbumSelectionPath(album) }
                        val isSelected = selectedPaths.contains(selectionPath)
                        val albumCoverKey = remember(album.id, album.coverUri, album.coverPath, album.latestModified) {
                            "album_cover:${album.id}:${album.coverUri ?: album.coverPath}:${album.latestModified}"
                        }
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.09f) else MaterialTheme.colorScheme.surface,
                            border = BorderStroke(
                                if (isSelected) 1.5.dp else 1.dp,
                                if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .combinedClickable(
                                    onClick = {
                                        if (isSelectionMode) onToggleAlbumSelect(album) else onOpenAlbum(album)
                                    },
                                    onLongClick = {
                                        runCatching { haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
                                        if (!isSelected) onEnsureAlbumSelected(album) else onToggleAlbumSelect(album)
                                    }
                                )
                                .testTag("fm_album_${album.name}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val albumCoverRequest = remember(context, albumCoverKey) {
                                    ImageRequest.Builder(context)
                                        .data(album.coverUri ?: File(album.coverPath))
                                        .size(256, 256)
                                        .memoryCacheKey(albumCoverKey)
                                        .diskCacheKey(albumCoverKey)
                                        .memoryCachePolicy(CachePolicy.ENABLED)
                                        .diskCachePolicy(CachePolicy.ENABLED)
                                        .crossfade(120)
                                        .build()
                                }
                                AsyncImage(
                                    model = albumCoverRequest,
                                    contentDescription = album.name,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(50.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(Color(0xFF1E293B))
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = album.name,
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = buildString {
                                            append("${album.count} ${if (album.count == 1) "photo" else "photos"}")
                                            if (album.latestModified > 0L) {
                                                append(" · ")
                                                append(formatShortDate(album.latestModified))
                                            }
                                        },
                                        fontSize = 11.5.sp,
                                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (isSelectionMode) {
                                    Icon(
                                        imageVector = if (isSelected) Icons.Filled.CheckCircle else Icons.Outlined.CheckCircle,
                                        contentDescription = if (isSelected) "Selected" else "Select ${album.name}",
                                        tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f),
                                        modifier = Modifier.size(20.dp)
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Default.ChevronRight,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f),
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AlbumPhotosGridView(
    title: String,
    photos: LazyPagingItems<MediaEntry>,
    totalCount: Int = 0,
    isMaximized: Boolean,
    onToggleMaximize: (() -> Unit)? = null,
    sortOption: FileSortOption = FileSortOption.DATE_DESC,
    onSortChange: ((FileSortOption) -> Unit)? = null,
    useArrivalOrder: Boolean? = null,
    onToggleArrivalOrder: (() -> Unit)? = null,
    isGridView: Boolean = true,
    onToggleGrid: (() -> Unit)? = null,
    selectedPaths: Set<String>,
    isSelectionMode: Boolean,
    onBack: () -> Unit,
    onClearSelection: () -> Unit,
    onSelectAllMatching: () -> Unit,
    onRefresh: () -> Unit,
    onToggleSelect: (File) -> Unit,
    onEnsurePathsSelected: (List<String>) -> Unit,
    onSelectionChanged: ((Set<String>) -> Unit)? = null,
    onDragBannerChange: (Int?) -> Unit = {},
    onOpenMedia: (MediaEntry) -> Unit,
    initialScrollIndex: Int = 0,
    initialScrollOffset: Int = 0,
    onScrollPositionChanged: (Int, Int) -> Unit = { _, _ -> }
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val isInitialLoading = photos.loadState.refresh is LoadState.Loading && photos.itemCount == 0
    val subtitleCount = when {
        photos.loadState.append.endOfPaginationReached -> "${photos.itemCount} photos"
        totalCount > 0 -> "$totalCount photos"
        else -> "${photos.itemCount} photos"
    }

    Column(modifier = Modifier.fillMaxSize()) {
        FileManagerSubHeader(
            title = title,
            subtitle = subtitleCount,
            onBack = onBack,
            isMaximized = isMaximized,
            onToggleMaximize = onToggleMaximize,
            isSelectionMode = isSelectionMode,
            selectedCount = selectedPaths.size,
            onClearSelection = onClearSelection,
            onSelectAll = onSelectAllMatching,
            sortOption = sortOption,
            onSortChange = onSortChange,
            useArrivalOrder = useArrivalOrder,
            onToggleArrivalOrder = onToggleArrivalOrder,
            isGridView = isGridView,
            onToggleGrid = onToggleGrid,
            onRefresh = onRefresh,
            expandableSortSection = true
        )

        when {
            isInitialLoading -> LoadingFileManagerState("Loading photos…")
            photos.itemCount == 0 -> EmptyFileManagerState(
                icon = Icons.Outlined.Photo,
                title = "No photos in $title",
                subtitle = "Images saved in this folder will appear here."
            )
            isGridView -> {
                val gridState = rememberLazyGridState(
                    initialFirstVisibleItemIndex = initialScrollIndex,
                    initialFirstVisibleItemScrollOffset = initialScrollOffset
                )
                LaunchedEffect(gridState) {
                    snapshotFlow { gridState.firstVisibleItemIndex to gridState.firstVisibleItemScrollOffset }
                        .distinctUntilChanged()
                        .collectLatest { (index, offset) ->
                            onScrollPositionChanged(index, offset)
                        }
                }
                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Fixed(3),
                    contentPadding = PaddingValues(1.dp),
                    verticalArrangement = Arrangement.spacedBy(1.dp),
                    horizontalArrangement = Arrangement.spacedBy(1.dp),
                    modifier = Modifier
                        .weight(1f)
                        .dragMultiSelectAndCrossAppDrop(
                            gridState = gridState,
                            itemCount = photos.itemCount,
                            itemPathAt = { idx -> photos.peek(idx)?.path },
                            selectedPaths = selectedPaths,
                            allowCrossAppDrop = true,
                            onEnsurePathsSelected = onEnsurePathsSelected,
                            onSelectionChanged = onSelectionChanged,
                            onDragBannerChange = onDragBannerChange
                        )
                ) {
                    items(
                        count = photos.itemCount,
                        key = { idx -> photos.peek(idx)?.path ?: "photo_$idx" },
                        contentType = { "photo_grid_tile" }
                    ) { idx ->
                        val photo = photos[idx] ?: return@items
                        val file = remember(photo.path) { photo.toFile() }
                        val isSelected = selectedPaths.contains(photo.path)

                        Box(
                            modifier = Modifier
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(4.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .combinedClickable(
                                    onClick = {
                                        if (isSelectionMode) onToggleSelect(file) else onOpenMedia(photo)
                                    },
                                    onLongClick = {
                                        if (!isSelected) {
                                            runCatching { haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
                                            onEnsurePathsSelected(listOf(file.absolutePath))
                                        }
                                    }
                                )
                        ) {
                            val photoRequest = remember(context, photo.contentUri, photo.path, photo.dateModified) {
                                ImageRequest.Builder(context)
                                    .data(photo.contentUri ?: file)
                                    .size(240)
                                    .crossfade(true)
                                    .build()
                            }
                            AsyncImage(
                                model = photoRequest,
                                contentDescription = photo.name,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )

                            if (isSelectionMode) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(
                                            if (isSelected) Color.Black.copy(alpha = 0.36f)
                                            else Color.Black.copy(alpha = 0.12f)
                                        )
                                )
                                Icon(
                                    imageVector = Icons.Filled.CheckCircle,
                                    contentDescription = if (isSelected) "Selected" else "Not selected",
                                    tint = if (isSelected) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.80f),
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(6.dp)
                                        .size(22.dp)
                                )
                            }
                        }
                    }
                }
            }
            else -> {
                val listState = rememberLazyListState(
                    initialFirstVisibleItemIndex = initialScrollIndex,
                    initialFirstVisibleItemScrollOffset = initialScrollOffset
                )
                LaunchedEffect(listState) {
                    snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }
                        .distinctUntilChanged()
                        .collectLatest { (index, offset) ->
                            onScrollPositionChanged(index, offset)
                        }
                }
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(vertical = 8.dp, horizontal = if (isMaximized) 14.dp else 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .weight(1f)
                        .dragMultiSelectAndCrossAppDrop(
                            listState = listState,
                            itemCount = photos.itemCount,
                            itemPathAt = { idx -> photos.peek(idx)?.path },
                            selectedPaths = selectedPaths,
                            allowCrossAppDrop = true,
                            onEnsurePathsSelected = onEnsurePathsSelected,
                            onSelectionChanged = onSelectionChanged,
                            onDragBannerChange = onDragBannerChange
                        )
                ) {
                    items(
                        count = photos.itemCount,
                        key = { idx -> photos.peek(idx)?.path ?: "photo_row_$idx" },
                        contentType = { "photo_row" }
                    ) { idx ->
                        val photo = photos[idx] ?: return@items
                        val file = remember(photo.path) { photo.toFile() }
                        val isSelected = selectedPaths.contains(photo.path)
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.09f) else MaterialTheme.colorScheme.surface,
                            border = BorderStroke(
                                1.dp,
                                if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .combinedClickable(
                                    onClick = {
                                        if (isSelectionMode) onToggleSelect(file) else onOpenMedia(photo)
                                    },
                                    onLongClick = {
                                        if (!isSelected) {
                                            runCatching { haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
                                            onEnsurePathsSelected(listOf(file.absolutePath))
                                        }
                                    }
                                )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val photoRequest = remember(context, photo.contentUri, photo.path, photo.dateModified) {
                                    ImageRequest.Builder(context)
                                        .data(photo.contentUri ?: file)
                                        .size(160)
                                        .crossfade(true)
                                        .build()
                                }
                                AsyncImage(
                                    model = photoRequest,
                                    contentDescription = photo.name,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(50.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant)
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = photo.name,
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(modifier = Modifier.height(3.dp))
                                    Text(
                                        text = buildString {
                                            append(formatFileSize(photo.size))
                                            if (photo.dateModified > 0L) {
                                                append(" · ")
                                                append(formatShortDate(photo.dateModified))
                                            }
                                        },
                                        fontSize = 11.5.sp,
                                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.56f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (isSelectionMode) {
                                    Icon(
                                        imageVector = Icons.Filled.CheckCircle,
                                        contentDescription = if (isSelected) "Selected" else "Not selected",
                                        tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.25f),
                                        modifier = Modifier.size(22.dp)
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Default.ChevronRight,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f),
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun VideosBrowserView(
    videos: LazyPagingItems<MediaEntry>,
    totalCount: Int = 0,
    isMaximized: Boolean,
    onToggleMaximize: (() -> Unit)? = null,
    sortOption: FileSortOption,
    useArrivalOrder: Boolean? = null,
    onToggleArrivalOrder: (() -> Unit)? = null,
    isGridView: Boolean = false,
    onToggleGrid: (() -> Unit)? = null,
    selectedPaths: Set<String>,
    isSelectionMode: Boolean,
    onBack: () -> Unit,
    onSortChange: (FileSortOption) -> Unit,
    onClearSelection: () -> Unit,
    onSelectAllMatching: () -> Unit,
    onRefresh: () -> Unit,
    onToggleSelect: (File) -> Unit,
    onEnsurePathsSelected: (List<String>) -> Unit,
    onSelectionChanged: ((Set<String>) -> Unit)? = null,
    onDragBannerChange: (Int?) -> Unit = {},
    onOpenMedia: (MediaEntry) -> Unit,
    onItemAction: ((MediaEntry, BrowserFileAction) -> Unit)? = null,
    initialScrollIndex: Int = 0,
    initialScrollOffset: Int = 0,
    onScrollPositionChanged: (Int, Int) -> Unit = { _, _ -> }
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val isInitialLoading = videos.loadState.refresh is LoadState.Loading && videos.itemCount == 0
    val subtitleCount = when {
        videos.loadState.append.endOfPaginationReached -> "${videos.itemCount} videos"
        totalCount > 0 -> "$totalCount videos"
        else -> "${videos.itemCount} videos"
    }

    Column(modifier = Modifier.fillMaxSize()) {
        FileManagerSubHeader(
            title = "Videos",
            subtitle = subtitleCount,
            onBack = onBack,
            isMaximized = isMaximized,
            onToggleMaximize = onToggleMaximize,
            isSelectionMode = isSelectionMode,
            selectedCount = selectedPaths.size,
            onClearSelection = onClearSelection,
            onSelectAll = onSelectAllMatching,
            sortOption = sortOption,
            onSortChange = onSortChange,
            useArrivalOrder = useArrivalOrder,
            onToggleArrivalOrder = onToggleArrivalOrder,
            isGridView = isGridView,
            onToggleGrid = onToggleGrid,
            onRefresh = onRefresh,
            expandableSortSection = true
        )

        LaunchedEffect(videos.itemCount) {
            if (videos.itemCount > 0) {
                val firstPage = (0 until minOf(videos.itemCount, 24)).mapNotNull { videos.peek(it) }
                VideoThumbnailCachePolicy.prefetchVideos(context, firstPage, maxCount = 24)
            }
        }

        when {
            isInitialLoading -> LoadingFileManagerState("Scanning videos…")
            videos.itemCount == 0 -> EmptyFileManagerState(
                icon = Icons.Outlined.Videocam,
                title = "No videos found",
                subtitle = "Grant video permission or add video files to browse them here."
            )
            isGridView -> {
                val gridState = rememberLazyGridState(
                    initialFirstVisibleItemIndex = initialScrollIndex,
                    initialFirstVisibleItemScrollOffset = initialScrollOffset
                )
                LaunchedEffect(gridState) {
                    snapshotFlow { gridState.firstVisibleItemIndex to gridState.firstVisibleItemScrollOffset }
                        .distinctUntilChanged()
                        .collectLatest { (index, offset) ->
                            onScrollPositionChanged(index, offset)
                        }
                }
                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Fixed(3),
                    contentPadding = PaddingValues(1.dp),
                    verticalArrangement = Arrangement.spacedBy(1.dp),
                    horizontalArrangement = Arrangement.spacedBy(1.dp),
                    modifier = Modifier
                        .weight(1f)
                        .dragMultiSelectAndCrossAppDrop(
                            gridState = gridState,
                            itemCount = videos.itemCount,
                            itemPathAt = { idx -> videos.peek(idx)?.path },
                            selectedPaths = selectedPaths,
                            allowCrossAppDrop = true,
                            onEnsurePathsSelected = onEnsurePathsSelected,
                            onSelectionChanged = onSelectionChanged,
                            onDragBannerChange = onDragBannerChange
                        )
                ) {
                    items(
                        count = videos.itemCount,
                        key = { idx -> videos.peek(idx)?.path ?: "video_grid_$idx" },
                        contentType = { "video_grid_card" }
                    ) { idx ->
                        val video = videos[idx] ?: return@items
                        val file = remember(video.path) { video.toFile() }
                        val isSelected = selectedPaths.contains(video.path)
                        val thumbKey = remember(video.contentUri, video.path, video.dateModified) {
                            VideoThumbnailCachePolicy.cacheKey(video.contentUri, video.path, video.dateModified)
                        }
                        var thumbFailed by remember(thumbKey) { mutableStateOf(false) }
                        var thumbLoaded by remember(thumbKey) { mutableStateOf(false) }
                        val fadeDelayMs = remember(idx) {
                            MediaGridVisualPolicy.computeStaggeredFadeDelayMs(idx)
                        }
                        val thumbAlpha by animateFloatAsState(
                            targetValue = if (thumbLoaded) 1f else 0f,
                            animationSpec = tween(durationMillis = 200, delayMillis = fadeDelayMs),
                            label = "video_thumb_fade"
                        )
                        val tileInteraction = remember(thumbKey) { MutableInteractionSource() }
                        val isTilePressed by tileInteraction.collectIsPressedAsState()

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(4.dp))
                                .background(
                                    if (!thumbFailed) Color(VideoThumbnailCachePolicy.VIDEO_PLACEHOLDER_ARGB)
                                    else MaterialTheme.colorScheme.surfaceVariant
                                )
                                .combinedClickable(
                                    interactionSource = tileInteraction,
                                    indication = LocalIndication.current,
                                    onClick = {
                                        if (isSelectionMode) onToggleSelect(file) else onOpenMedia(video)
                                    },
                                    onLongClick = {
                                        if (!isSelected) {
                                            runCatching { haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
                                            onEnsurePathsSelected(listOf(file.absolutePath))
                                        }
                                    }
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            if (!thumbFailed) {
                                val videoRequest = remember(context, thumbKey) {
                                    val data: Any = video.contentUri
                                        ?.takeIf { it.isNotBlank() }
                                        ?.let(Uri::parse) ?: file
                                    VideoThumbnailCachePolicy.buildRequest(
                                        context = context,
                                        modelData = data,
                                        contentUri = video.contentUri,
                                        path = video.path,
                                        lastModifiedMs = video.dateModified
                                    )
                                }
                                AsyncImage(
                                    model = videoRequest,
                                    contentDescription = video.name,
                                    contentScale = ContentScale.Crop,
                                    onSuccess = { thumbLoaded = true },
                                    onError = { thumbFailed = true },
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .graphicsLayer { alpha = thumbAlpha }
                                )
                                Box(
                                    modifier = Modifier
                                        .size(30.dp)
                                        .clip(CircleShape)
                                        .background(Color(0x990F172A))
                                        .border(1.dp, Color.White.copy(alpha = 0.24f), CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.PlayArrow,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(17.dp)
                                    )
                                }
                            } else {
                                FileIcon(extension = video.extension, size = 42)
                            }

                            if (video.durationMs > 0L) {
                                Surface(
                                    shape = RoundedCornerShape(4.dp),
                                    color = Color(0xD60F172A),
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .padding(4.dp)
                                ) {
                                    Text(
                                        text = formatMediaDuration(video.durationMs),
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color.White,
                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                    )
                                }
                            }

                            androidx.compose.animation.AnimatedVisibility(
                                visible = isTilePressed && !isSelectionMode,
                                enter = fadeIn(tween(120)),
                                exit = fadeOut(tween(160)),
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(4.dp)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(4.dp),
                                    color = Color(0xD90F172A)
                                ) {
                                    Text(
                                        text = MediaGridVisualPolicy.formatVideoMicroCaption(video.size, video.extension),
                                        fontSize = 9.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = Color.White,
                                        maxLines = 1,
                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                    )
                                }
                            }

                            if (isSelectionMode) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(
                                            if (isSelected) Color.Black.copy(alpha = 0.36f)
                                            else Color.Black.copy(alpha = 0.12f)
                                        )
                                )
                                Icon(
                                    imageVector = Icons.Filled.CheckCircle,
                                    contentDescription = if (isSelected) "Selected" else "Not selected",
                                    tint = if (isSelected) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.80f),
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(6.dp)
                                        .size(22.dp)
                                )
                            }
                        }
                    }
                }
            }
            else -> {
                val listState = rememberLazyListState(
                    initialFirstVisibleItemIndex = initialScrollIndex,
                    initialFirstVisibleItemScrollOffset = initialScrollOffset
                )
                LaunchedEffect(listState) {
                    snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }
                        .distinctUntilChanged()
                        .collectLatest { (index, offset) ->
                            onScrollPositionChanged(index, offset)
                        }
                }
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(vertical = 8.dp, horizontal = if (isMaximized) 14.dp else 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .weight(1f)
                        .dragMultiSelectAndCrossAppDrop(
                            listState = listState,
                            itemCount = videos.itemCount,
                            itemPathAt = { idx -> videos.peek(idx)?.path },
                            selectedPaths = selectedPaths,
                            allowCrossAppDrop = true,
                            onEnsurePathsSelected = onEnsurePathsSelected,
                            onSelectionChanged = onSelectionChanged,
                            onDragBannerChange = onDragBannerChange
                        )
                ) {
                    items(
                        count = videos.itemCount,
                        key = { idx -> videos.peek(idx)?.path ?: "video_$idx" },
                        contentType = { "video_row" }
                    ) { idx ->
                        val video = videos[idx] ?: return@items
                        val file = remember(video.path) { video.toFile() }
                        val isSelected = selectedPaths.contains(video.path)
                        val thumbKey = remember(video.contentUri, video.path, video.dateModified) {
                            VideoThumbnailCachePolicy.cacheKey(video.contentUri, video.path, video.dateModified)
                        }
                        var thumbFailed by remember(thumbKey) { mutableStateOf(false) }

                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.09f) else MaterialTheme.colorScheme.surface,
                            border = BorderStroke(
                                1.dp,
                                if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .combinedClickable(
                                    onClick = {
                                        if (isSelectionMode) onToggleSelect(file) else onOpenMedia(video)
                                    },
                                    onLongClick = {
                                        if (!isSelected) {
                                            runCatching { haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
                                            onEnsurePathsSelected(listOf(file.absolutePath))
                                        }
                                    }
                                )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(if (isMaximized) 88.dp else 68.dp)
                                        .height(if (isMaximized) 58.dp else 48.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(
                                            if (!thumbFailed) Color(VideoThumbnailCachePolicy.VIDEO_PLACEHOLDER_ARGB)
                                            else Color.Transparent
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (!thumbFailed) {
                                        val videoRequest = remember(context, thumbKey) {
                                            val data: Any = video.contentUri
                                                ?.takeIf { it.isNotBlank() }
                                                ?.let(Uri::parse) ?: file
                                            VideoThumbnailCachePolicy.buildRequest(
                                                context = context,
                                                modelData = data,
                                                contentUri = video.contentUri,
                                                path = video.path,
                                                lastModifiedMs = video.dateModified
                                            )
                                        }
                                        AsyncImage(
                                            model = videoRequest,
                                            contentDescription = video.name,
                                            contentScale = ContentScale.Crop,
                                            onError = { thumbFailed = true },
                                            modifier = Modifier.fillMaxSize()
                                        )
                                        Box(
                                            modifier = Modifier
                                                .size(22.dp)
                                                .clip(CircleShape)
                                                .background(Color.Black.copy(alpha = 0.56f)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.PlayArrow,
                                                contentDescription = null,
                                                tint = Color.White,
                                                modifier = Modifier.size(14.dp)
                                            )
                                        }
                                    } else {
                                        FileIcon(
                                            extension = video.extension,
                                            size = if (isMaximized) 46 else 40
                                        )
                                    }

                                    if (video.durationMs > 0L) {
                                        Surface(
                                            shape = RoundedCornerShape(5.dp),
                                            color = Color.Black.copy(alpha = 0.68f),
                                            modifier = Modifier
                                                .align(Alignment.BottomEnd)
                                                .padding(4.dp)
                                        ) {
                                            Text(
                                                text = formatMediaDuration(video.durationMs),
                                                fontSize = 9.5.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = Color.White,
                                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                            )
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.width(10.dp))

                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = video.name,
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(modifier = Modifier.height(3.dp))
                                    Text(
                                        text = buildString {
                                            append(formatFileSize(video.size))
                                            if (video.albumName.isNotBlank()) {
                                                append(" · ")
                                                append(video.albumName)
                                            }
                                        },
                                        fontSize = 11.5.sp,
                                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.56f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                if (isSelectionMode) {
                                    Icon(
                                        imageVector = Icons.Filled.CheckCircle,
                                        contentDescription = null,
                                        tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.25f),
                                        modifier = Modifier.size(22.dp)
                                    )
                                } else {
                                    var rowMenuExpanded by remember(video.path) { mutableStateOf(false) }
                                    Box {
                                        IconButton(
                                            onClick = {
                                                if (onItemAction != null) {
                                                    rowMenuExpanded = true
                                                } else {
                                                    onOpenMedia(video)
                                                }
                                            },
                                            modifier = Modifier
                                                .size(40.dp)
                                                .testTag("fm_row_more_${video.name}")
                                        ) {
                                            Icon(
                                                imageVector = if (onItemAction != null) Icons.Default.MoreVert else Icons.Default.ChevronRight,
                                                contentDescription = "Options for ${video.name}",
                                                tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.56f),
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                        if (onItemAction != null) {
                                            FileItemDropdownMenu(
                                                expanded = rowMenuExpanded,
                                                onDismiss = { rowMenuExpanded = false },
                                                isDirectory = false,
                                                canOpenParentFolder = true,
                                                onAction = { action ->
                                                    rowMenuExpanded = false
                                                    onItemAction(video, action)
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun LoadingFileManagerState(message: String) {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(
                color = MaterialTheme.colorScheme.primary,
                strokeWidth = 3.dp,
                modifier = Modifier.size(34.dp)
            )
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = message,
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.62f)
            )
        }
    }
}

@Composable
fun EmptyFileManagerState(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.1f),
                modifier = Modifier.size(64.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(30.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = title,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = subtitle,
                fontSize = 12.5.sp,
                lineHeight = 18.sp,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                textAlign = TextAlign.Center
            )
        }
    }
}
