package com.example.ui.filemanager

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.RestoreFromTrash
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.filemanager.VaultAuthManager
import com.example.core.filemanager.VaultEntry
import com.example.core.search.FileSearchRanker
import com.example.ui.component.FileIcon
import com.example.ui.component.formatFileSize
import java.io.File

enum class BrowserFileAction {
    OPEN,
    OPEN_FOLDER,
    SHARE,
    RENAME,
    COPY,
    MOVE,
    MOVE_TO_SAFE,
    RESTORE,
    PROPERTIES,
    DELETE
}

@Composable
fun FileItemDropdownMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    isDirectory: Boolean,
    inTrashOrSafe: Boolean = false,
    canOpenParentFolder: Boolean = false,
    onAction: (BrowserFileAction) -> Unit
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss
    ) {
        DropdownMenuItem(
            text = { Text("Open") },
            onClick = { onAction(BrowserFileAction.OPEN) }
        )
        if (canOpenParentFolder && !inTrashOrSafe) {
            DropdownMenuItem(
                text = { Text("Show in folder") },
                onClick = { onAction(BrowserFileAction.OPEN_FOLDER) }
            )
        }
        if (inTrashOrSafe) {
            DropdownMenuItem(
                text = { Text("Restore") },
                onClick = { onAction(BrowserFileAction.RESTORE) }
            )
            DropdownMenuItem(
                text = { Text("Properties") },
                onClick = { onAction(BrowserFileAction.PROPERTIES) }
            )
            DropdownMenuItem(
                text = { Text("Delete permanently", color = Color(0xFFC62828)) },
                onClick = { onAction(BrowserFileAction.DELETE) }
            )
        } else {
            if (!isDirectory) {
                DropdownMenuItem(
                    text = { Text("Share") },
                    onClick = { onAction(BrowserFileAction.SHARE) }
                )
            }
            DropdownMenuItem(
                text = { Text("Rename") },
                onClick = { onAction(BrowserFileAction.RENAME) }
            )
            DropdownMenuItem(
                text = { Text("Copy to…") },
                onClick = { onAction(BrowserFileAction.COPY) }
            )
            DropdownMenuItem(
                text = { Text("Move to…") },
                onClick = { onAction(BrowserFileAction.MOVE) }
            )
            DropdownMenuItem(
                text = { Text("Move to Private Safe") },
                onClick = { onAction(BrowserFileAction.MOVE_TO_SAFE) }
            )
            DropdownMenuItem(
                text = { Text("Properties") },
                onClick = { onAction(BrowserFileAction.PROPERTIES) }
            )
            DropdownMenuItem(
                text = { Text("Delete", color = Color(0xFFC62828)) },
                onClick = { onAction(BrowserFileAction.DELETE) }
            )
        }
    }
}

@Composable
fun MediaCategoryListView(
    category: FileManagerCategory,
    entries: List<MediaEntry>,
    isLoading: Boolean,
    isMaximized: Boolean,
    sortOption: FileSortOption,
    selectedPaths: Set<String>,
    isSelectionMode: Boolean,
    onBack: () -> Unit,
    onSortChange: (FileSortOption) -> Unit,
    onClearSelection: () -> Unit,
    onSelectAll: (List<File>) -> Unit,
    onRefresh: () -> Unit,
    onToggleSelect: (File) -> Unit,
    onOpenMedia: (MediaEntry) -> Unit,
    onFileAction: (File, BrowserFileAction) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    var docFilter by remember(category) { mutableStateOf("All") }
    val docFilters = listOf("All", "PDF", "Word", "Sheets", "Slides", "Text")

    val filteredEntries = remember(entries, category, docFilter, sortOption) {
        val base = if (category == FileManagerCategory.DOCUMENTS && docFilter != "All") {
            entries.filter { entry ->
                when (docFilter) {
                    "PDF" -> entry.extension == "pdf"
                    "Word" -> entry.extension in setOf("doc", "docx", "docm", "dotx", "dotm", "rtf", "odt")
                    "Sheets" -> entry.extension in setOf("xls", "xlsx", "xlsm", "csv", "tsv", "ods")
                    "Slides" -> entry.extension in setOf("ppt", "pptx", "odp")
                    "Text" -> entry.extension in setOf("txt", "md", "markdown", "log", "json", "xml", "html", "htm")
                    else -> true
                }
            }
        } else {
            entries
        }
        when (sortOption) {
            FileSortOption.NAME_ASC -> base.sortedBy { it.name.lowercase() }
            FileSortOption.DATE_DESC -> base.sortedByDescending { it.dateModified }
            FileSortOption.SIZE_DESC -> base.sortedByDescending { it.size }
            FileSortOption.TYPE -> base.sortedWith(compareBy({ it.extension }, { it.name.lowercase() }))
        }
    }

    val emptyIcon = when (category) {
        FileManagerCategory.AUDIO -> Icons.Outlined.MusicNote
        FileManagerCategory.DOCUMENTS -> Icons.Outlined.Description
        FileManagerCategory.APKS -> Icons.Outlined.Android
        FileManagerCategory.ARCHIVES -> Icons.Outlined.FolderZip
        else -> Icons.Outlined.FolderOpen
    }

    Column(modifier = Modifier.fillMaxSize()) {
        FileManagerSubHeader(
            title = category.title,
            subtitle = "${filteredEntries.size} ${if (filteredEntries.size == 1) "file" else "files"}",
            onBack = onBack,
            isMaximized = isMaximized,
            isSelectionMode = isSelectionMode,
            selectedCount = selectedPaths.size,
            onClearSelection = onClearSelection,
            onSelectAll = { onSelectAll(filteredEntries.map { it.toFile() }) },
            sortOption = sortOption,
            onSortChange = onSortChange,
            onRefresh = onRefresh
        )

        if (category == FileManagerCategory.DOCUMENTS) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = if (isMaximized) 14.dp else 4.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(docFilters) { chip ->
                    val selected = chip == docFilter
                    Surface(
                        onClick = { docFilter = chip },
                        shape = CircleShape,
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                        border = BorderStroke(
                            1.dp,
                            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
                        )
                    ) {
                        Text(
                            text = chip,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }

        when {
            isLoading -> LoadingFileManagerState("Scanning ${category.title.lowercase()}…")
            filteredEntries.isEmpty() -> EmptyFileManagerState(
                icon = emptyIcon,
                title = "No ${category.title.lowercase()} found",
                subtitle = "Files matching this category across device storage will appear here."
            )
            else -> {
                LazyColumn(
                    contentPadding = PaddingValues(vertical = 8.dp, horizontal = if (isMaximized) 14.dp else 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    items(filteredEntries, key = { it.path }) { entry ->
                        val file = remember(entry.path) { entry.toFile() }
                        val isSelected = selectedPaths.contains(entry.path)
                        val subtitle = buildString {
                            append(formatFileSize(entry.size))
                            if (category == FileManagerCategory.AUDIO && entry.durationMs > 0L) {
                                append(" · ")
                                append(formatMediaDuration(entry.durationMs))
                            }
                            if (entry.artist.isNotBlank()) {
                                append(" · ")
                                append(entry.artist)
                            } else if (entry.albumName.isNotBlank()) {
                                append(" · ")
                                append(entry.albumName)
                            }
                        }

                        FileManagerFileRow(
                            file = file,
                            subtitle = subtitle,
                            isAudioHighlight = category == FileManagerCategory.AUDIO,
                            isSelected = isSelected,
                            isSelectionMode = isSelectionMode,
                            canOpenParentFolder = true,
                            onClick = {
                                if (isSelectionMode) onToggleSelect(file) else onOpenMedia(entry)
                            },
                            onLongClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                onToggleSelect(file)
                            },
                            onAction = { action -> onFileAction(file, action) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun FolderBrowserView(
    currentPath: String,
    rootPath: String,
    title: String,
    files: List<File>,
    isLoading: Boolean,
    isMaximized: Boolean,
    sortOption: FileSortOption,
    isGridView: Boolean,
    showHiddenFiles: Boolean,
    selectedPaths: Set<String>,
    isSelectionMode: Boolean,
    onBack: () -> Unit,
    onNavigateFolder: (File) -> Unit,
    onSortChange: (FileSortOption) -> Unit,
    onToggleGrid: () -> Unit,
    onToggleHidden: () -> Unit,
    onClearSelection: () -> Unit,
    onSelectAll: (List<File>) -> Unit,
    onNewFolderClick: () -> Unit,
    onOpenSafeShortcut: () -> Unit,
    onRefresh: () -> Unit,
    onToggleSelect: (File) -> Unit,
    onOpenFile: (File) -> Unit,
    onFileAction: (File, BrowserFileAction) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val breadcrumbs = remember(currentPath, rootPath) {
        buildBreadcrumbs(currentPath, rootPath)
    }

    Column(modifier = Modifier.fillMaxSize()) {
        FileManagerSubHeader(
            title = title,
            subtitle = "${files.size} ${if (files.size == 1) "item" else "items"}",
            onBack = onBack,
            isMaximized = isMaximized,
            isSelectionMode = isSelectionMode,
            selectedCount = selectedPaths.size,
            onClearSelection = onClearSelection,
            onSelectAll = { onSelectAll(files) },
            sortOption = sortOption,
            onSortChange = onSortChange,
            isGridView = isGridView,
            onToggleGrid = onToggleGrid,
            showHiddenFiles = showHiddenFiles,
            onToggleHidden = onToggleHidden,
            onNewFolder = onNewFolderClick,
            onOpenSafeShortcut = onOpenSafeShortcut,
            onRefresh = onRefresh
        )

        // Breadcrumbs bar
        LazyRow(
            contentPadding = PaddingValues(horizontal = if (isMaximized) 14.dp else 4.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            items(breadcrumbs, key = { it.second.absolutePath }) { (crumbName, crumbFile) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        onClick = { onNavigateFolder(crumbFile) },
                        shape = RoundedCornerShape(8.dp),
                        color = if (crumbFile.absolutePath == currentPath) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
                        }
                    ) {
                        Text(
                            text = crumbName,
                            fontSize = 11.5.sp,
                            fontWeight = if (crumbFile.absolutePath == currentPath) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (crumbFile.absolutePath == currentPath) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface.copy(alpha = 0.78f)
                            },
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                    if (crumbFile.absolutePath != currentPath) {
                        Icon(
                            imageVector = Icons.Default.ChevronRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f),
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }
        }

        when {
            isLoading -> LoadingFileManagerState("Opening folder…")
            files.isEmpty() -> EmptyFileManagerState(
                icon = Icons.Outlined.FolderOpen,
                title = "Empty folder",
                subtitle = "No visible files or subfolders in $title."
            )
            isGridView -> {
                val cols = if (isMaximized) 3 else 2
                LazyVerticalGrid(
                    columns = GridCells.Fixed(cols),
                    contentPadding = PaddingValues(if (isMaximized) 14.dp else 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    items(files, key = { it.absolutePath }) { item ->
                        val isSelected = selectedPaths.contains(item.absolutePath)
                        FileManagerGridCard(
                            file = item,
                            isSelected = isSelected,
                            isSelectionMode = isSelectionMode,
                            onClick = {
                                if (isSelectionMode) onToggleSelect(item)
                                else if (item.isDirectory) onNavigateFolder(item)
                                else onOpenFile(item)
                            },
                            onLongClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                onToggleSelect(item)
                            },
                            onAction = { action -> onFileAction(item, action) }
                        )
                    }
                }
            }
            else -> {
                LazyColumn(
                    contentPadding = PaddingValues(vertical = 6.dp, horizontal = if (isMaximized) 14.dp else 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    items(files, key = { it.absolutePath }) { item ->
                        val isSelected = selectedPaths.contains(item.absolutePath)
                        val subtitle = if (item.isDirectory) {
                            val children = item.listFiles()?.count { showHiddenFiles || !it.name.startsWith(".") } ?: 0
                            "$children ${if (children == 1) "item" else "items"} · ${formatShortDate(item.lastModified())}"
                        } else {
                            "${formatFileSize(item.length())} · ${formatShortDate(item.lastModified())}"
                        }
                        FileManagerFileRow(
                            file = item,
                            subtitle = subtitle,
                            isSelected = isSelected,
                            isSelectionMode = isSelectionMode,
                            onClick = {
                                if (isSelectionMode) onToggleSelect(item)
                                else if (item.isDirectory) onNavigateFolder(item)
                                else onOpenFile(item)
                            },
                            onLongClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                onToggleSelect(item)
                            },
                            onAction = { action -> onFileAction(item, action) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun TrashVaultView(
    files: List<File>,
    isLoading: Boolean,
    isMaximized: Boolean,
    selectedPaths: Set<String>,
    isSelectionMode: Boolean,
    onBack: () -> Unit,
    onClearSelection: () -> Unit,
    onSelectAll: (List<File>) -> Unit,
    onEmptyTrash: () -> Unit,
    onRefresh: () -> Unit,
    onToggleSelect: (File) -> Unit,
    onOpenFile: (File) -> Unit,
    onFileAction: (File, BrowserFileAction) -> Unit
) {
    val haptic = LocalHapticFeedback.current

    Column(modifier = Modifier.fillMaxSize()) {
        FileManagerSubHeader(
            title = "Recently deleted",
            subtitle = "${files.size} ${if (files.size == 1) "item" else "items"}",
            onBack = onBack,
            isMaximized = isMaximized,
            isSelectionMode = isSelectionMode,
            selectedCount = selectedPaths.size,
            onClearSelection = onClearSelection,
            onSelectAll = { onSelectAll(files) },
            onEmptyTrash = if (files.isNotEmpty()) onEmptyTrash else null,
            onRefresh = onRefresh
        )

        when {
            isLoading -> LoadingFileManagerState("Loading…")
            files.isEmpty() -> EmptyFileManagerState(
                icon = Icons.Outlined.RestoreFromTrash,
                title = "Trash is empty",
                subtitle = "Deleted files stay here until you restore or remove them permanently."
            )
            else -> {
                LazyColumn(
                    contentPadding = PaddingValues(vertical = 8.dp, horizontal = if (isMaximized) 14.dp else 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    items(files, key = { it.absolutePath }) { item ->
                        val isSelected = selectedPaths.contains(item.absolutePath)
                        val subtitle = if (item.isDirectory) {
                            "Folder · ${formatShortDate(item.lastModified())}"
                        } else {
                            "${formatFileSize(item.length())} · ${formatShortDate(item.lastModified())}"
                        }
                        FileManagerFileRow(
                            file = item,
                            subtitle = subtitle,
                            isSelected = isSelected,
                            isSelectionMode = isSelectionMode,
                            inTrashOrSafe = true,
                            onClick = {
                                if (isSelectionMode) onToggleSelect(item)
                                else if (!item.isDirectory) onOpenFile(item)
                            },
                            onLongClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                onToggleSelect(item)
                            },
                            onAction = { action -> onFileAction(item, action) }
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PrivateSafeVaultView(
    entries: List<VaultEntry>,
    authManager: VaultAuthManager,
    encryptedCount: Int,
    isUnlocked: Boolean,
    isLoading: Boolean,
    isMaximized: Boolean,
    selectedPaths: Set<String>,
    isSelectionMode: Boolean,
    onUnlocked: () -> Unit,
    onLockSafe: () -> Unit,
    onChangeSafePin: () -> Unit,
    onBack: () -> Unit,
    onClearSelection: () -> Unit,
    onSelectAll: (List<VaultEntry>) -> Unit,
    onBrowseToAddSafe: () -> Unit,
    onRefresh: () -> Unit,
    onToggleSelect: (VaultEntry) -> Unit,
    onOpenEntry: (VaultEntry) -> Unit,
    onEntryAction: (VaultEntry, BrowserFileAction) -> Unit
) {
    val haptic = LocalHapticFeedback.current

    Column(modifier = Modifier.fillMaxSize()) {
        FileManagerSubHeader(
            title = "Private Safe",
            subtitle = if (isUnlocked) {
                "${entries.size} encrypted ${if (entries.size == 1) "item" else "items"}"
            } else {
                "PIN protected · AES-256"
            },
            onBack = onBack,
            isMaximized = isMaximized,
            isSelectionMode = isUnlocked && isSelectionMode,
            selectedCount = selectedPaths.size,
            onClearSelection = onClearSelection,
            onSelectAll = { onSelectAll(entries) },
            onBrowseToAddSafe = if (isUnlocked) onBrowseToAddSafe else null,
            onLockSafe = if (isUnlocked) onLockSafe else null,
            onChangeSafePin = if (isUnlocked) onChangeSafePin else null,
            onRefresh = if (isUnlocked) onRefresh else null
        )

        if (!isUnlocked) {
            SafePinLockView(
                authManager = authManager,
                isMaximized = isMaximized,
                encryptedCount = encryptedCount,
                onUnlocked = onUnlocked,
                modifier = Modifier.weight(1f)
            )
            return@Column
        }

        // Security Status Strip with quick 1-tap Lock
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = if (isMaximized) 14.dp else 4.dp, vertical = 6.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Icon(
                        imageVector = Icons.Outlined.VerifiedUser,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "AES-256-GCM encrypted vault",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Surface(
                    onClick = onLockSafe,
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                    modifier = Modifier.testTag("fm_lock_safe_button")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Lock,
                            contentDescription = "Lock Safe",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(12.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Lock",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }

        when {
            isLoading -> LoadingFileManagerState("Decrypting vault index…")
            entries.isEmpty() -> EmptyFileManagerState(
                icon = Icons.Outlined.Lock,
                title = "Private Safe is empty",
                subtitle = "Long-press or tap 3-dot on any file or folder to encrypt and store it here."
            )
            else -> {
                LazyColumn(
                    contentPadding = PaddingValues(vertical = 6.dp, horizontal = if (isMaximized) 14.dp else 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    items(entries, key = { it.vaultFile.absolutePath }) { entry ->
                        val isSelected = selectedPaths.contains(entry.vaultFile.absolutePath)
                        var menuOpen by remember { mutableStateOf(false) }

                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.1f) else MaterialTheme.colorScheme.surface,
                            border = BorderStroke(
                                1.dp,
                                if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .combinedClickable(
                                    onClick = {
                                        if (isSelectionMode) onToggleSelect(entry)
                                        else if (!entry.isDirectory) onOpenEntry(entry)
                                    },
                                    onLongClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        onToggleSelect(entry)
                                    }
                                )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 10.dp, end = 4.dp, top = 9.dp, bottom = 9.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (entry.isDirectory) {
                                    Box(
                                        modifier = Modifier
                                            .size(38.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Folder,
                                            contentDescription = "Folder",
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                } else {
                                    FileIcon(extension = entry.extension, size = 38)
                                }

                                Spacer(modifier = Modifier.width(10.dp))

                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = entry.displayName,
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    val sizeLabel = if (entry.isDirectory) "Folder" else formatFileSize(entry.originalSize)
                                    Text(
                                        text = "$sizeLabel · Encrypted · ${formatShortDate(entry.encryptedAt)}",
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.56f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                if (isSelectionMode) {
                                    Icon(
                                        imageVector = Icons.Filled.CheckCircle,
                                        contentDescription = if (isSelected) "Selected" else "Select",
                                        tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.25f),
                                        modifier = Modifier
                                            .padding(end = 8.dp)
                                            .size(22.dp)
                                    )
                                } else {
                                    Box {
                                        IconButton(
                                            onClick = { menuOpen = true },
                                            modifier = Modifier.size(40.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.MoreVert,
                                                contentDescription = "Vault item options",
                                                tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.58f),
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                        FileItemDropdownMenu(
                                            expanded = menuOpen,
                                            onDismiss = { menuOpen = false },
                                            isDirectory = entry.isDirectory,
                                            inTrashOrSafe = true,
                                            onAction = { action ->
                                                menuOpen = false
                                                onEntryAction(entry, action)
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

@Composable
fun SearchResultsView(
    query: String,
    results: List<File>,
    isSearching: Boolean,
    isMaximized: Boolean,
    typeFilter: SearchTypeFilter,
    onTypeFilterChange: (SearchTypeFilter) -> Unit,
    searchSort: SearchSortOption,
    onSearchSortChange: (SearchSortOption) -> Unit,
    recentSearches: List<String>,
    onSelectRecentQuery: (String) -> Unit,
    onRemoveRecentQuery: (String) -> Unit,
    onClearRecentQueries: () -> Unit,
    selectedPaths: Set<String>,
    isSelectionMode: Boolean,
    onBack: () -> Unit,
    onClearSelection: () -> Unit,
    onSelectAll: (List<File>) -> Unit,
    onToggleSelect: (File) -> Unit,
    onOpenFolder: (File) -> Unit,
    onOpenFile: (File) -> Unit,
    onFileAction: (File, BrowserFileAction) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val hasActiveQueryOrFilter = query.trim().isNotEmpty() || typeFilter != SearchTypeFilter.ALL

    Column(modifier = Modifier.fillMaxSize()) {
        FileManagerSubHeader(
            title = if (query.isBlank()) "Search · ${typeFilter.label}" else "Results: $query",
            subtitle = when {
                !hasActiveQueryOrFilter -> "Filter by type or pick a recent search"
                isSearching -> "Searching…"
                else -> "${results.size} ${if (results.size == 1) "match" else "matches"}"
            },
            onBack = onBack,
            isMaximized = isMaximized,
            isSelectionMode = isSelectionMode,
            selectedCount = selectedPaths.size,
            onClearSelection = onClearSelection,
            onSelectAll = { onSelectAll(results) }
        )

        // Quick Type Filter Chips
        LazyRow(
            contentPadding = PaddingValues(horizontal = if (isMaximized) 14.dp else 4.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            items(SearchTypeFilter.entries) { filter ->
                val selected = filter == typeFilter
                Surface(
                    onClick = { onTypeFilterChange(filter) },
                    shape = CircleShape,
                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                    border = BorderStroke(
                        1.dp,
                        if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
                    ),
                    modifier = Modifier.testTag("fm_search_filter_${filter.name}")
                ) {
                    Text(
                        text = filter.label,
                        fontSize = 11.5.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp)
                    )
                }
            }
        }

        if (hasActiveQueryOrFilter) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = if (isMaximized) 14.dp else 4.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(SearchSortOption.entries) { sort ->
                    val selected = sort == searchSort
                    Surface(
                        onClick = { onSearchSortChange(sort) },
                        shape = RoundedCornerShape(9.dp),
                        color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        border = BorderStroke(
                            0.8.dp,
                            if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f) else Color.Transparent
                        )
                    ) {
                        Text(
                            text = sort.label,
                            fontSize = 11.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.68f),
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        }

        when {
            !hasActiveQueryOrFilter -> {
                SearchSuggestionsHub(
                    recentSearches = recentSearches,
                    isMaximized = isMaximized,
                    onSelectQuery = onSelectRecentQuery,
                    onRemoveRecent = onRemoveRecentQuery,
                    onClearRecents = onClearRecentQueries,
                    modifier = Modifier.weight(1f)
                )
            }
            isSearching && results.isEmpty() -> LoadingFileManagerState("Searching device files…")
            results.isEmpty() -> EmptyFileManagerState(
                icon = Icons.Outlined.Search,
                title = "No matching files",
                subtitle = "Try another filename, extension like .pdf or .mp4, or switch type filter."
            )
            else -> {
                LazyColumn(
                    contentPadding = PaddingValues(vertical = 8.dp, horizontal = if (isMaximized) 14.dp else 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    items(results, key = { it.absolutePath }) { item ->
                        val isSelected = selectedPaths.contains(item.absolutePath)
                        val subtitle = if (item.isDirectory) {
                            "Folder · ${item.parentFile?.name ?: "Storage"}"
                        } else {
                            "${formatFileSize(item.length())} · ${item.parentFile?.name.orEmpty()} · ${formatShortDate(item.lastModified())}"
                        }
                        FileManagerFileRow(
                            file = item,
                            subtitle = subtitle,
                            highlightQuery = query,
                            isSelected = isSelected,
                            isSelectionMode = isSelectionMode,
                            canOpenParentFolder = true,
                            onClick = {
                                if (isSelectionMode) onToggleSelect(item)
                                else if (item.isDirectory) onOpenFolder(item)
                                else onOpenFile(item)
                            },
                            onLongClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                onToggleSelect(item)
                            },
                            onAction = { action -> onFileAction(item, action) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchSuggestionsHub(
    recentSearches: List<String>,
    isMaximized: Boolean,
    onSelectQuery: (String) -> Unit,
    onRemoveRecent: (String) -> Unit,
    onClearRecents: () -> Unit,
    modifier: Modifier = Modifier
) {
    val quickExtensions = listOf(".pdf", ".docx", ".jpg", ".mp4", ".mp3", ".zip", ".apk")

    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = if (isMaximized) 14.dp else 6.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "QUICK EXTENSIONS",
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(quickExtensions) { ext ->
                        Surface(
                            onClick = { onSelectQuery(ext) },
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))
                        ) {
                            Text(
                                text = ext,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }
        }

        if (recentSearches.isNotEmpty()) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "RECENT SEARCHES",
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                    )
                    TextButton(
                        onClick = onClearRecents,
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                    ) {
                        Text("Clear", fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }

            items(recentSearches, key = { it }) { term ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onSelectQuery(term) }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.History,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = term,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = { onRemoveRecent(term) },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Remove recent search",
                                tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.48f),
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileManagerFileRow(
    file: File,
    subtitle: String,
    highlightQuery: String = "",
    isAudioHighlight: Boolean = false,
    isSelected: Boolean,
    isSelectionMode: Boolean,
    inTrashOrSafe: Boolean = false,
    canOpenParentFolder: Boolean = false,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onAction: (BrowserFileAction) -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.1f) else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.dp,
            if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 4.dp, top = 9.dp, bottom = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (file.isDirectory) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.Folder,
                        contentDescription = "Folder",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp)
                    )
                }
            } else if (isAudioHighlight) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFFF4EAE6)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.MusicNote,
                        contentDescription = "Audio",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            } else {
                FileIcon(
                    extension = file.extension,
                    size = 38
                )
            }

            Spacer(modifier = Modifier.width(10.dp))

            Column(modifier = Modifier.weight(1f)) {
                HighlightedMatchName(name = file.name, query = highlightQuery)
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    fontSize = 11.5.sp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.56f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (isSelectionMode) {
                Icon(
                    imageVector = Icons.Filled.CheckCircle,
                    contentDescription = if (isSelected) "Selected" else "Select",
                    tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.25f),
                    modifier = Modifier
                        .padding(end = 8.dp)
                        .size(22.dp)
                )
            } else {
                Box {
                    IconButton(
                        onClick = { menuOpen = true },
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.MoreVert,
                            contentDescription = "More options",
                            tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.58f),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    FileItemDropdownMenu(
                        expanded = menuOpen,
                        onDismiss = { menuOpen = false },
                        isDirectory = file.isDirectory,
                        inTrashOrSafe = inTrashOrSafe,
                        canOpenParentFolder = canOpenParentFolder,
                        onAction = { action ->
                            menuOpen = false
                            onAction(action)
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun HighlightedMatchName(name: String, query: String) {
    val highlightColor = MaterialTheme.colorScheme.primary
    val annotated = remember(name, query) {
        val clean = query.trim().removePrefix(".")
        val range = if (clean.isNotEmpty()) FileSearchRanker.firstMatchRange(clean, name) else null
        buildAnnotatedString {
            if (range == null) {
                append(name)
            } else {
                append(name.substring(0, range.start))
                withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = highlightColor)) {
                    append(name.substring(range.start, range.end))
                }
                append(name.substring(range.end))
            }
        }
    }
    Text(
        text = annotated,
        fontSize = 13.5.sp,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileManagerGridCard(
    file: File,
    isSelected: Boolean,
    isSelectionMode: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onAction: (BrowserFileAction) -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.1f) else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.dp,
            if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) {
        Box(modifier = Modifier.padding(10.dp)) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(modifier = Modifier.height(6.dp))
                if (file.isDirectory) {
                    Icon(
                        imageVector = Icons.Filled.Folder,
                        contentDescription = "Folder",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(40.dp)
                    )
                } else {
                    FileIcon(extension = file.extension, size = 40)
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = file.name,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = if (file.isDirectory) "Folder" else formatFileSize(file.length()),
                    fontSize = 10.5.sp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
                )
            }

            if (isSelectionMode) {
                Icon(
                    imageVector = Icons.Filled.CheckCircle,
                    contentDescription = null,
                    tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.25f),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(20.dp)
                )
            } else {
                Box(modifier = Modifier.align(Alignment.TopEnd)) {
                    IconButton(
                        onClick = { menuOpen = true },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.MoreVert,
                            contentDescription = "More options",
                            tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.58f),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    FileItemDropdownMenu(
                        expanded = menuOpen,
                        onDismiss = { menuOpen = false },
                        isDirectory = file.isDirectory,
                        onAction = { action ->
                            menuOpen = false
                            onAction(action)
                        }
                    )
                }
            }
        }
    }
}

private fun buildBreadcrumbs(currentPath: String, rootPath: String): List<Pair<String, File>> {
    val rootFile = File(rootPath)
    val currentFile = File(currentPath)
    val rootCanonical = runCatching { rootFile.canonicalPath }.getOrElse { rootFile.absolutePath }
    val curCanonical = runCatching { currentFile.canonicalPath }.getOrElse { currentFile.absolutePath }
    if (!curCanonical.startsWith(rootCanonical)) {
        return listOf((currentFile.name.ifBlank { currentPath }) to currentFile)
    }
    val crumbs = mutableListOf("Internal Storage" to rootFile)
    val rel = curCanonical.removePrefix(rootCanonical).trimStart(File.separatorChar)
    if (rel.isNotEmpty()) {
        var acc = rootFile
        rel.split(File.separatorChar).filter { it.isNotEmpty() }.forEach { part ->
            acc = File(acc, part)
            crumbs.add(part to acc)
        }
    }
    return crumbs
}
