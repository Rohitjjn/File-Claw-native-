package com.example.ui.filemanager

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.RestoreFromTrash
import androidx.compose.material.icons.outlined.Search
import androidx.compose.foundation.border
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import com.example.ui.component.ClaudeWhiteDropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.core.filemanager.VaultAuthManager
import com.example.core.filemanager.VaultEntry
import com.example.core.search.FileSearchEngine
import com.example.core.search.FileSearchRanker
import com.example.data.filemanager.ArchiveExtractor
import com.example.data.filemanager.FileSystemBrowser
import com.example.data.filemanager.StorageVolumeInfo
import com.example.domain.filemanager.FileItem
import com.example.ui.component.FileIcon
import com.example.ui.component.MediaThumbnailOrIcon
import com.example.ui.component.formatFileSize
import com.example.ui.mascot.MascotEmotion
import com.example.ui.mascot.MascotScene
import com.example.ui.mascot.MascotView
import com.example.ui.theme.ClaudeOnyx
import com.example.utils.ApkIconModel
import com.example.utils.AudioAlbumArtModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext
import java.io.File
import java.text.NumberFormat
import java.util.Locale

enum class DocTileKind(val label: String) {
    PDF("PDF"),
    WORD("DOC"),
    SHEETS("XLS"),
    SLIDES("PPT"),
    TEXT("TXT")
}

object CategoryGridVisualLogic {
    fun classifyDocumentTileKind(extension: String, name: String): DocTileKind {
        val ext = extension.ifBlank { name.substringAfterLast('.', "") }
            .lowercase(Locale.US)
            .trim()
            .removePrefix(".")
        return when (ext) {
            "pdf" -> DocTileKind.PDF
            "doc", "docx", "odt", "rtf" -> DocTileKind.WORD
            "xls", "xlsx", "ods", "csv", "tsv" -> DocTileKind.SHEETS
            "ppt", "pptx", "odp" -> DocTileKind.SLIDES
            else -> DocTileKind.TEXT
        }
    }

    // Strictly orange-free accent palette: Crimson, Cobalt, Emerald, Deep Cobalt, Slate
    fun documentAccentHex(kind: DocTileKind, isDark: Boolean): Long = when (kind) {
        DocTileKind.PDF -> if (isDark) 0xFFF87171L else 0xFFC62828L
        DocTileKind.WORD -> if (isDark) 0xFF60A5FAL else 0xFF2563EBL
        DocTileKind.SHEETS -> if (isDark) 0xFF4ADE80L else 0xFF2E7D5BL
        DocTileKind.SLIDES -> if (isDark) 0xFF3B82F6L else 0xFF1E40AFL
        DocTileKind.TEXT -> if (isDark) 0xFF94A3B8L else 0xFF475569L
    }

    fun formatApkGridSubtitle(versionName: String, sizeBytes: Long): String {
        val sizeStr = formatFileSize(sizeBytes)
        return if (versionName.isNotBlank()) "v$versionName · $sizeStr" else sizeStr
    }

    fun formatArchiveGridBadge(extension: String, name: String): String {
        val lowerName = name.trim().lowercase(Locale.US)
        return when {
            lowerName.endsWith(".tar.gz") -> "TGZ"
            lowerName.endsWith(".tar.xz") -> "TXZ"
            else -> extension.ifBlank { name.substringAfterLast('.', "ARC") }
                .trim()
                .removePrefix(".")
                .uppercase(Locale.US)
                .ifBlank { "ARC" }
                .take(4)
        }
    }

    fun formatArchiveGridSubtitle(sizeBytes: Long, entryCount: Int?): String {
        val sizeStr = formatFileSize(sizeBytes)
        return if (entryCount != null && entryCount >= 0) {
            val noun = if (entryCount == 1) "item" else "items"
            "$sizeStr · $entryCount $noun"
        } else {
            sizeStr
        }
    }
}

enum class BrowserFileAction {
    OPEN,
    OPEN_FOLDER,
    EXTRACT_HERE,
    EXTRACT_TO,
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
    canExtract: Boolean = false,
    isProtected: Boolean = false,
    allowCopyOut: Boolean = true,
    onAction: (BrowserFileAction) -> Unit
) {
    val activeCharcoal = MaterialTheme.colorScheme.onSurface
    val mutedCharcoal = activeCharcoal.copy(alpha = 0.45f)
    val dividerTint = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)

    ClaudeWhiteDropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss
    ) {
        DropdownMenuItem(
            text = { Text("Open", color = activeCharcoal, fontWeight = FontWeight.Medium) },
            leadingIcon = {
                Icon(
                    Icons.Outlined.FileOpen,
                    contentDescription = null,
                    tint = activeCharcoal,
                    modifier = Modifier.size(20.dp)
                )
            },
            onClick = { onAction(BrowserFileAction.OPEN) }
        )
        if (canOpenParentFolder && !inTrashOrSafe && !isDirectory) {
            DropdownMenuItem(
                text = { Text("Show in folder", color = activeCharcoal, fontWeight = FontWeight.Medium) },
                leadingIcon = {
                    Icon(
                        Icons.Outlined.FolderOpen,
                        contentDescription = null,
                        tint = activeCharcoal,
                        modifier = Modifier.size(20.dp)
                    )
                },
                onClick = { onAction(BrowserFileAction.OPEN_FOLDER) }
            )
        }
        if (inTrashOrSafe) {
            DropdownMenuItem(
                text = { Text("Restore", color = activeCharcoal, fontWeight = FontWeight.Medium) },
                leadingIcon = {
                    Icon(
                        Icons.Outlined.RestoreFromTrash,
                        contentDescription = null,
                        tint = activeCharcoal,
                        modifier = Modifier.size(20.dp)
                    )
                },
                onClick = { onAction(BrowserFileAction.RESTORE) }
            )
            DropdownMenuItem(
                text = { Text("Properties", color = activeCharcoal, fontWeight = FontWeight.Medium) },
                leadingIcon = {
                    Icon(
                        Icons.Outlined.Info,
                        contentDescription = null,
                        tint = activeCharcoal,
                        modifier = Modifier.size(20.dp)
                    )
                },
                onClick = { onAction(BrowserFileAction.PROPERTIES) }
            )
            HorizontalDivider(color = dividerTint, modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp))
            DropdownMenuItem(
                text = { Text("Delete permanently", color = activeCharcoal, fontWeight = FontWeight.Medium) },
                leadingIcon = {
                    Icon(
                        Icons.Outlined.DeleteForever,
                        contentDescription = null,
                        tint = activeCharcoal,
                        modifier = Modifier.size(20.dp)
                    )
                },
                onClick = { onAction(BrowserFileAction.DELETE) }
            )
        } else if (isProtected) {
            if (allowCopyOut) {
                DropdownMenuItem(
                    text = { Text("Copy to…", color = activeCharcoal, fontWeight = FontWeight.Medium) },
                    leadingIcon = {
                        Icon(
                            Icons.Outlined.ContentCopy,
                            contentDescription = null,
                            tint = activeCharcoal,
                            modifier = Modifier.size(20.dp)
                        )
                    },
                    onClick = { onAction(BrowserFileAction.COPY) }
                )
            }
            DropdownMenuItem(
                text = { Text("Properties", color = activeCharcoal, fontWeight = FontWeight.Medium) },
                leadingIcon = {
                    Icon(
                        Icons.Outlined.Info,
                        contentDescription = null,
                        tint = activeCharcoal,
                        modifier = Modifier.size(20.dp)
                    )
                },
                onClick = { onAction(BrowserFileAction.PROPERTIES) }
            )
            HorizontalDivider(color = dividerTint, modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp))
            DropdownMenuItem(
                text = { Text("Protected system folder", color = mutedCharcoal, fontWeight = FontWeight.Medium) },
                enabled = false,
                leadingIcon = {
                    Icon(
                        Icons.Outlined.Lock,
                        contentDescription = "Protected system folder",
                        tint = mutedCharcoal,
                        modifier = Modifier.size(20.dp)
                    )
                },
                onClick = {}
            )
        } else {
            if (canExtract && !isDirectory) {
                DropdownMenuItem(
                    text = { Text("Extract here", color = activeCharcoal, fontWeight = FontWeight.Medium) },
                    leadingIcon = {
                        Icon(
                            Icons.Outlined.FolderZip,
                            contentDescription = null,
                            tint = activeCharcoal,
                            modifier = Modifier.size(20.dp)
                        )
                    },
                    onClick = { onAction(BrowserFileAction.EXTRACT_HERE) }
                )
                DropdownMenuItem(
                    text = { Text("Extract to…", color = activeCharcoal, fontWeight = FontWeight.Medium) },
                    leadingIcon = {
                        Icon(
                            Icons.Outlined.FolderOpen,
                            contentDescription = null,
                            tint = activeCharcoal,
                            modifier = Modifier.size(20.dp)
                        )
                    },
                    onClick = { onAction(BrowserFileAction.EXTRACT_TO) }
                )
            }
            if (!isDirectory) {
                DropdownMenuItem(
                    text = { Text("Share", color = activeCharcoal, fontWeight = FontWeight.Medium) },
                    leadingIcon = {
                        Icon(
                            Icons.Outlined.Share,
                            contentDescription = null,
                            tint = activeCharcoal,
                            modifier = Modifier.size(20.dp)
                        )
                    },
                    onClick = { onAction(BrowserFileAction.SHARE) }
                )
            }
            DropdownMenuItem(
                text = { Text("Rename", color = activeCharcoal, fontWeight = FontWeight.Medium) },
                leadingIcon = {
                    Icon(
                        Icons.Outlined.DriveFileRenameOutline,
                        contentDescription = null,
                        tint = activeCharcoal,
                        modifier = Modifier.size(20.dp)
                    )
                },
                onClick = { onAction(BrowserFileAction.RENAME) }
            )
            DropdownMenuItem(
                text = { Text("Copy to…", color = activeCharcoal, fontWeight = FontWeight.Medium) },
                leadingIcon = {
                    Icon(
                        Icons.Outlined.ContentCopy,
                        contentDescription = null,
                        tint = activeCharcoal,
                        modifier = Modifier.size(20.dp)
                    )
                },
                onClick = { onAction(BrowserFileAction.COPY) }
            )
            DropdownMenuItem(
                text = { Text("Move to…", color = activeCharcoal, fontWeight = FontWeight.Medium) },
                leadingIcon = {
                    Icon(
                        Icons.AutoMirrored.Outlined.DriveFileMove,
                        contentDescription = null,
                        tint = activeCharcoal,
                        modifier = Modifier.size(20.dp)
                    )
                },
                onClick = { onAction(BrowserFileAction.MOVE) }
            )
            if (!isDirectory) {
                DropdownMenuItem(
                    text = { Text("Move to Private Safe", color = activeCharcoal, fontWeight = FontWeight.Medium) },
                    leadingIcon = {
                        Icon(
                            Icons.Outlined.Lock,
                            contentDescription = null,
                            tint = activeCharcoal,
                            modifier = Modifier.size(20.dp)
                        )
                    },
                    onClick = { onAction(BrowserFileAction.MOVE_TO_SAFE) }
                )
            }
            DropdownMenuItem(
                text = { Text("Properties", color = activeCharcoal, fontWeight = FontWeight.Medium) },
                leadingIcon = {
                    Icon(
                        Icons.Outlined.Info,
                        contentDescription = null,
                        tint = activeCharcoal,
                        modifier = Modifier.size(20.dp)
                    )
                },
                onClick = { onAction(BrowserFileAction.PROPERTIES) }
            )
            HorizontalDivider(color = dividerTint, modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp))
            DropdownMenuItem(
                text = { Text("Delete", color = activeCharcoal, fontWeight = FontWeight.Medium) },
                leadingIcon = {
                    Icon(
                        Icons.Outlined.DeleteOutline,
                        contentDescription = null,
                        tint = activeCharcoal,
                        modifier = Modifier.size(20.dp)
                    )
                },
                onClick = { onAction(BrowserFileAction.DELETE) }
            )
        }
    }
}

@Composable
fun MediaCategoryListView(
    category: FileManagerCategory,
    entries: LazyPagingItems<MediaEntry>,
    totalCount: Int = 0,
    isMaximized: Boolean,
    onToggleMaximize: (() -> Unit)? = null,
    sortOption: FileSortOption,
    isGridView: Boolean = false,
    onToggleGrid: (() -> Unit)? = null,
    docFilter: String = "All",
    onDocFilterChange: (String) -> Unit = {},
    apkTab: ApkInstallTab = ApkInstallTab.NOT_INSTALLED,
    onApkTabChange: (ApkInstallTab) -> Unit = {},
    systemApps: List<SystemAppEntry> = emptyList(),
    isSystemAppsLoading: Boolean = false,
    onOpenSystemAppInfo: (String) -> Unit = {},
    onShareSystemApp: (SystemAppEntry) -> Unit = {},
    onCompressSystemApp: (SystemAppEntry) -> Unit = {},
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
    onMediaAction: ((MediaEntry, BrowserFileAction) -> Unit)? = null,
    initialScrollIndex: Int = 0,
    initialScrollOffset: Int = 0,
    onScrollPositionChanged: (Int, Int) -> Unit = { _, _ -> }
) {
    val haptic = LocalHapticFeedback.current
    val docFilters = listOf("All", "PDF", "Word", "Sheets", "Slides", "Text")
    val isSystemAppsMode = category == FileManagerCategory.APKS && apkTab == ApkInstallTab.SYSTEM
    val isInitialLoading = if (isSystemAppsMode) {
        isSystemAppsLoading && systemApps.isEmpty()
    } else {
        entries.loadState.refresh is LoadState.Loading && entries.itemCount == 0
    }
    val resolvedCount = when {
        isSystemAppsMode -> systemApps.size
        entries.loadState.append.endOfPaginationReached -> entries.itemCount
        totalCount > 0 && (category != FileManagerCategory.DOCUMENTS || docFilter == "All") && category != FileManagerCategory.APKS -> totalCount
        else -> entries.itemCount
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
            subtitle = if (isSystemAppsMode) {
                "$resolvedCount ${if (resolvedCount == 1) "app" else "apps"}"
            } else {
                "$resolvedCount ${if (resolvedCount == 1) "file" else "files"}"
            },
            onBack = onBack,
            isMaximized = isMaximized,
            onToggleMaximize = onToggleMaximize,
            isSelectionMode = isSelectionMode,
            selectedCount = selectedPaths.size,
            onClearSelection = onClearSelection,
            onSelectAll = onSelectAllMatching,
            sortOption = sortOption,
            onSortChange = onSortChange,
            isGridView = isGridView,
            onToggleGrid = if (isSystemAppsMode) null else onToggleGrid,
            onRefresh = onRefresh,
            expandableSortSection = true
        )

        if (category == FileManagerCategory.APKS) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                border = BorderStroke(0.9.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = if (isMaximized) 14.dp else 4.dp, vertical = 8.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val tabItems = listOf(
                        ApkInstallTab.NOT_INSTALLED to "fm_apk_tab_not_installed",
                        ApkInstallTab.INSTALLED to "fm_apk_tab_installed",
                        ApkInstallTab.SYSTEM to "fm_apk_tab_system"
                    )
                    tabItems.forEach { (tab, tag) ->
                        val selected = apkTab == tab
                        Surface(
                            onClick = { onApkTabChange(tab) },
                            shape = RoundedCornerShape(9.dp),
                            color = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                            modifier = Modifier
                                .weight(1f)
                                .height(34.dp)
                                .testTag(tag)
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 4.dp)
                            ) {
                                Text(
                                    text = tab.label,
                                    fontSize = 11.5.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }

        if (category == FileManagerCategory.DOCUMENTS) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = if (isMaximized) 14.dp else 4.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(docFilters) { chip ->
                    val selected = chip == docFilter
                    Surface(
                        onClick = { onDocFilterChange(chip) },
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
            isInitialLoading -> LoadingFileManagerState(
                if (isSystemAppsMode) "Loading system apps…" else "Scanning ${category.title.lowercase()}…"
            )
            isSystemAppsMode && systemApps.isEmpty() -> EmptyFileManagerState(
                icon = emptyIcon,
                title = "No system apps visible",
                subtitle = "Pre-installed system applications reported by Android will appear here."
            )
            isSystemAppsMode -> {
                val sysListState = rememberLazyListState()
                LazyColumn(
                    state = sysListState,
                    contentPadding = PaddingValues(vertical = 8.dp, horizontal = if (isMaximized) 14.dp else 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("fm_system_apps_list")
                ) {
                    items(
                        items = systemApps,
                        key = { it.packageName }
                    ) { app ->
                        val selectionKey = app.selectionKey
                        val isSelected = selectedPaths.contains(selectionKey)
                        SystemAppRow(
                            entry = app,
                            isSelected = isSelected,
                            isSelectionMode = isSelectionMode,
                            onClick = {
                                if (isSelectionMode) {
                                    onToggleSelect(File(selectionKey))
                                } else {
                                    onOpenSystemAppInfo(app.packageName)
                                }
                            },
                            onLongClick = {
                                if (!isSelected) {
                                    runCatching { haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
                                    onEnsurePathsSelected(listOf(selectionKey))
                                }
                            },
                            onSelect = {
                                if (isSelected) {
                                    onToggleSelect(File(selectionKey))
                                } else {
                                    onEnsurePathsSelected(listOf(selectionKey))
                                }
                            },
                            onShare = { onShareSystemApp(app) },
                            onCompress = { onCompressSystemApp(app) },
                            onAppInfo = { onOpenSystemAppInfo(app.packageName) }
                        )
                    }
                }
            }
            entries.itemCount == 0 -> EmptyFileManagerState(
                icon = emptyIcon,
                title = if (category == FileManagerCategory.APKS) {
                    if (apkTab == ApkInstallTab.NOT_INSTALLED) "No pending APK installers" else "No installed APKs cached"
                } else {
                    "No ${category.title.lowercase()} found"
                },
                subtitle = if (category == FileManagerCategory.APKS) {
                    if (apkTab == ApkInstallTab.NOT_INSTALLED) {
                        "APK installer packages on your device that are not yet installed will appear here."
                    } else {
                        "APK packages found in storage that match currently installed apps will appear here."
                    }
                } else {
                    "Files matching this category across device storage will appear here."
                }
            )
            isGridView -> {
                val context = LocalContext.current
                val isDark = MaterialTheme.colorScheme.background == ClaudeOnyx
                val cobaltAccent = if (isDark) Color(0xFF60A5FA) else Color(0xFF2563EB)
                val isPhotosCategory = category == FileManagerCategory.PHOTOS
                val cols = if (isPhotosCategory) 3 else 2
                val gridGutter = if (isPhotosCategory) 1.dp else 8.dp
                val gridPadding = if (isPhotosCategory) {
                    PaddingValues(1.dp)
                } else {
                    PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                }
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
                    columns = GridCells.Fixed(cols),
                    contentPadding = gridPadding,
                    verticalArrangement = Arrangement.spacedBy(gridGutter),
                    horizontalArrangement = Arrangement.spacedBy(gridGutter),
                    modifier = Modifier
                        .weight(1f)
                        .dragMultiSelectAndCrossAppDrop(
                            gridState = gridState,
                            itemCount = entries.itemCount,
                            itemPathAt = { idx -> entries.peek(idx)?.path },
                            selectedPaths = selectedPaths,
                            allowCrossAppDrop = true,
                            onEnsurePathsSelected = onEnsurePathsSelected,
                            onSelectionChanged = onSelectionChanged,
                            onDragBannerChange = onDragBannerChange
                        )
                ) {
                    items(
                        count = entries.itemCount,
                        key = { idx -> entries.peek(idx)?.path ?: "entry_grid_$idx" },
                        contentType = { "media_entry_grid_${category.name}" }
                    ) { idx ->
                        val entry = entries[idx] ?: return@items
                        val file = remember(entry.path) { entry.toFile() }
                        val isSelected = selectedPaths.contains(entry.path)

                        if (isPhotosCategory) {
                            Box(
                                modifier = Modifier
                                    .aspectRatio(1f)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                    .combinedClickable(
                                        onClick = {
                                            if (isSelectionMode) onToggleSelect(file) else onOpenMedia(entry)
                                        },
                                        onLongClick = {
                                            if (!isSelected) {
                                                runCatching { haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
                                                onEnsurePathsSelected(listOf(file.absolutePath))
                                            }
                                        }
                                    )
                            ) {
                                val photoRequest = remember(context, entry.contentUri, entry.path, entry.dateModified) {
                                    ImageRequest.Builder(context)
                                        .data(entry.contentUri ?: file)
                                        .size(240)
                                        .crossfade(true)
                                        .build()
                                }
                                AsyncImage(
                                    model = photoRequest,
                                    contentDescription = entry.name,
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
                                        contentDescription = if (isSelected) "Selected" else "Select",
                                        tint = if (isSelected) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.80f),
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(6.dp)
                                            .size(22.dp)
                                    )
                                }
                            }
                            return@items
                        }

                        val cardShape = RoundedCornerShape(14.dp)
                        Surface(
                            shape = cardShape,
                            color = if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.10f) else MaterialTheme.colorScheme.surface,
                            border = BorderStroke(
                                1.dp,
                                if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.50f)
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(cardShape)
                                .combinedClickable(
                                    onClick = {
                                        if (isSelectionMode) onToggleSelect(file) else onOpenMedia(entry)
                                    },
                                    onLongClick = {
                                        if (!isSelected) {
                                            runCatching { haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
                                            onEnsurePathsSelected(listOf(file.absolutePath))
                                        }
                                    }
                                )
                        ) {
                            Box(modifier = Modifier.padding(10.dp)) {
                                when (category) {
                                    FileManagerCategory.AUDIO -> {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(end = 18.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            val artKey = remember(entry.contentUri, entry.path, entry.dateModified) {
                                                "${entry.contentUri ?: entry.path}:${entry.dateModified}"
                                            }
                                            var artFailed by remember(artKey) { mutableStateOf(false) }
                                            Box(
                                                modifier = Modifier
                                                    .size(48.dp)
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(cobaltAccent),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Outlined.MusicNote,
                                                    contentDescription = null,
                                                    tint = Color.White,
                                                    modifier = Modifier.size(22.dp)
                                                )
                                                if (!artFailed) {
                                                    val artRequest = remember(context, artKey) {
                                                        ImageRequest.Builder(context)
                                                            .data(
                                                                AudioAlbumArtModel(
                                                                    path = file.absolutePath,
                                                                    contentUri = entry.contentUri,
                                                                    lastModifiedMs = entry.dateModified
                                                                )
                                                            )
                                                            .size(160)
                                                            .crossfade(true)
                                                            .build()
                                                    }
                                                    AsyncImage(
                                                        model = artRequest,
                                                        contentDescription = entry.name,
                                                        contentScale = ContentScale.Crop,
                                                        onError = { artFailed = true },
                                                        modifier = Modifier.fillMaxSize()
                                                    )
                                                }
                                            }
                                            Spacer(modifier = Modifier.width(10.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = entry.name,
                                                    fontSize = 12.5.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Spacer(modifier = Modifier.height(2.dp))
                                                Text(
                                                    text = buildString {
                                                        if (entry.artist.isNotBlank()) {
                                                            append(entry.artist)
                                                            append(" · ")
                                                        }
                                                        append(formatFileSize(entry.size))
                                                    },
                                                    fontSize = 10.5.sp,
                                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.62f),
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                if (entry.durationMs > 0L) {
                                                    Spacer(modifier = Modifier.height(2.dp))
                                                    Text(
                                                        text = formatMediaDuration(entry.durationMs),
                                                        fontSize = 10.5.sp,
                                                        fontWeight = FontWeight.Medium,
                                                        color = cobaltAccent,
                                                        maxLines = 1
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    FileManagerCategory.DOCUMENTS -> {
                                        val docKind = remember(entry.extension, entry.name) {
                                            CategoryGridVisualLogic.classifyDocumentTileKind(entry.extension, entry.name)
                                        }
                                        val docAccent = Color(CategoryGridVisualLogic.documentAccentHex(docKind, isDark))
                                        Column(modifier = Modifier.fillMaxWidth()) {
                                            Box(
                                                modifier = Modifier
                                                    .size(44.dp)
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(docAccent.copy(alpha = 0.14f)),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    text = docKind.label,
                                                    fontSize = 11.5.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = docAccent
                                                )
                                            }
                                            Spacer(modifier = Modifier.height(8.dp))
                                            Text(
                                                text = entry.name,
                                                fontSize = 12.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Spacer(modifier = Modifier.height(4.dp))
                                            Text(
                                                text = buildString {
                                                    append(formatFileSize(entry.size))
                                                    if (entry.dateModified > 0L) {
                                                        append(" · ")
                                                        append(formatShortDate(entry.dateModified))
                                                    }
                                                },
                                                fontSize = 10.5.sp,
                                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.60f),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }

                                    FileManagerCategory.APKS -> {
                                        Column(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalAlignment = Alignment.CenterHorizontally
                                        ) {
                                            Spacer(modifier = Modifier.height(4.dp))
                                            MediaThumbnailOrIcon(
                                                name = entry.name,
                                                path = file.absolutePath,
                                                extension = entry.extension,
                                                contentUri = entry.contentUri,
                                                lastModifiedMs = entry.dateModified,
                                                sizeDp = 48,
                                                cornerRadius = 12.dp
                                            )
                                            Spacer(modifier = Modifier.height(8.dp))
                                            Text(
                                                text = entry.name,
                                                fontSize = 12.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                                textAlign = TextAlign.Center
                                            )
                                            Spacer(modifier = Modifier.height(3.dp))
                                            Text(
                                                text = CategoryGridVisualLogic.formatApkGridSubtitle(
                                                    versionName = entry.versionName,
                                                    sizeBytes = entry.size
                                                ),
                                                fontSize = 10.5.sp,
                                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.60f),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                textAlign = TextAlign.Center
                                            )
                                        }
                                    }

                                    FileManagerCategory.ARCHIVES -> {
                                        val badgeLabel = remember(entry.extension, entry.name) {
                                            CategoryGridVisualLogic.formatArchiveGridBadge(entry.extension, entry.name)
                                        }
                                        val entryCount by produceState<Int?>(
                                            initialValue = null,
                                            key1 = entry.path,
                                            key2 = entry.size,
                                            key3 = entry.dateModified
                                        ) {
                                            value = withContext(Dispatchers.IO) {
                                                ArchiveExtractor.countArchiveEntriesCached(file)
                                            }
                                        }
                                        Column(modifier = Modifier.fillMaxWidth()) {
                                            Surface(
                                                shape = RoundedCornerShape(8.dp),
                                                color = cobaltAccent.copy(alpha = 0.14f)
                                            ) {
                                                Text(
                                                    text = badgeLabel,
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = cobaltAccent,
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                                )
                                            }
                                            Spacer(modifier = Modifier.height(8.dp))
                                            Text(
                                                text = entry.name,
                                                fontSize = 12.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Spacer(modifier = Modifier.height(4.dp))
                                            Text(
                                                text = CategoryGridVisualLogic.formatArchiveGridSubtitle(
                                                    sizeBytes = entry.size,
                                                    entryCount = entryCount
                                                ),
                                                fontSize = 10.5.sp,
                                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.60f),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }

                                    else -> {
                                        Column(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalAlignment = Alignment.CenterHorizontally
                                        ) {
                                            MediaThumbnailOrIcon(
                                                name = entry.name,
                                                path = file.absolutePath,
                                                extension = entry.extension,
                                                contentUri = entry.contentUri,
                                                lastModifiedMs = entry.dateModified,
                                                sizeDp = 44,
                                                cornerRadius = 10.dp
                                            )
                                            Spacer(modifier = Modifier.height(8.dp))
                                            Text(
                                                text = entry.name,
                                                fontSize = 12.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                textAlign = TextAlign.Center
                                            )
                                        }
                                    }
                                }

                                if (isSelectionMode) {
                                    Icon(
                                        imageVector = Icons.Filled.CheckCircle,
                                        contentDescription = if (isSelected) "Selected" else "Select",
                                        tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.25f),
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .size(20.dp)
                                    )
                                } else if (onMediaAction != null) {
                                    var cardMenuExpanded by remember(entry.path) { mutableStateOf(false) }
                                    Box(modifier = Modifier.align(Alignment.TopEnd)) {
                                        IconButton(
                                            onClick = { cardMenuExpanded = true },
                                            modifier = Modifier.size(28.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.MoreVert,
                                                contentDescription = "Options for ${entry.name}",
                                                tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.56f),
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                        FileItemDropdownMenu(
                                            expanded = cardMenuExpanded,
                                            onDismiss = { cardMenuExpanded = false },
                                            isDirectory = false,
                                            canOpenParentFolder = true,
                                            canExtract = com.example.data.filemanager.ArchiveExtractor.isSupportedArchiveName(entry.name),
                                            onAction = { action ->
                                                cardMenuExpanded = false
                                                onMediaAction(entry, action)
                                            }
                                        )
                                    }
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
                    modifier = Modifier
                        .weight(1f)
                        .dragMultiSelectAndCrossAppDrop(
                            listState = listState,
                            itemCount = entries.itemCount,
                            itemPathAt = { idx -> entries.peek(idx)?.path },
                            selectedPaths = selectedPaths,
                            allowCrossAppDrop = true,
                            onEnsurePathsSelected = onEnsurePathsSelected,
                            onSelectionChanged = onSelectionChanged,
                            onDragBannerChange = onDragBannerChange
                        )
                ) {
                    items(
                        count = entries.itemCount,
                        key = { idx -> entries.peek(idx)?.path ?: "entry_$idx" },
                        contentType = { "media_entry" }
                    ) { idx ->
                        val entry = entries[idx] ?: return@items
                        val file = remember(entry.path) { entry.toFile() }
                        val isSelected = selectedPaths.contains(entry.path)
                        val subtitle = buildString {
                            append(formatFileSize(entry.size))
                            if (category == FileManagerCategory.APKS) {
                                if (entry.versionName.isNotBlank()) {
                                    append(" · v")
                                    append(entry.versionName)
                                }
                                if (entry.packageName.isNotBlank()) {
                                    append(" · ")
                                    append(entry.packageName)
                                }
                            } else {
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
                        }

                        FileManagerFileRow(
                            file = file,
                            displayName = entry.name,
                            isDirectory = false,
                            subtitle = subtitle,
                            contentUri = entry.contentUri,
                            lastModifiedMs = entry.dateModified,
                            isSelected = isSelected,
                            isSelectionMode = isSelectionMode,
                            canOpenParentFolder = true,
                            onFileAction = onMediaAction?.let { handler ->
                                { _, action -> handler(entry, action) }
                            },
                            onClick = {
                                if (isSelectionMode) onToggleSelect(file) else onOpenMedia(entry)
                            },
                            onLongClick = {
                                if (!isSelected) {
                                    runCatching { haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
                                    onEnsurePathsSelected(listOf(file.absolutePath))
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SystemAppRow(
    entry: SystemAppEntry,
    isSelected: Boolean,
    isSelectionMode: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onSelect: () -> Unit,
    onShare: () -> Unit,
    onCompress: () -> Unit,
    onAppInfo: () -> Unit
) {
    val context = LocalContext.current
    var menuExpanded by remember(entry.packageName) { mutableStateOf(false) }
    var iconFailed by remember(entry.packageName, entry.lastUpdateTimeMs) { mutableStateOf(false) }

    val subtitle = remember(entry) {
        buildString {
            append(entry.packageName)
            if (entry.versionName.isNotBlank()) {
                append(" · v")
                append(entry.versionName)
            }
            if (entry.sizeBytes > 0L) {
                append(" · ")
                append(formatFileSize(entry.sizeBytes))
            }
        }
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.09f) else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (isSelected) 1.4.dp else 0.9.dp,
            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.48f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .testTag("fm_system_app_row_${entry.packageName}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 60.dp)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center
            ) {
                if (iconFailed) {
                    FileIcon(extension = "apk", size = 40)
                } else {
                    val req = remember(context, entry.sourceApkPath, entry.packageName, entry.lastUpdateTimeMs) {
                        ImageRequest.Builder(context)
                            .data(
                                ApkIconModel(
                                    path = entry.sourceApkPath,
                                    lastModifiedMs = entry.lastUpdateTimeMs,
                                    packageName = entry.packageName
                                )
                            )
                            .size(160)
                            .crossfade(true)
                            .build()
                    }
                    AsyncImage(
                        model = req,
                        contentDescription = entry.label,
                        contentScale = ContentScale.Fit,
                        onError = { iconFailed = true },
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.label,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    fontSize = 11.5.sp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.62f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (isSelectionMode) {
                Icon(
                    imageVector = Icons.Filled.CheckCircle,
                    contentDescription = if (isSelected) "Selected" else "Select",
                    tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.25f),
                    modifier = Modifier.size(22.dp)
                )
            } else {
                Box {
                    IconButton(
                        onClick = { menuExpanded = true },
                        modifier = Modifier
                            .size(40.dp)
                            .testTag("fm_system_app_more_${entry.packageName}")
                    ) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = "Options for ${entry.label}",
                            tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.58f),
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    ClaudeWhiteDropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false }
                    ) {
                        val activeCharcoal = MaterialTheme.colorScheme.onSurface
                        DropdownMenuItem(
                            text = { Text("Select", color = activeCharcoal, fontWeight = FontWeight.Medium) },
                            leadingIcon = {
                                Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = activeCharcoal, modifier = Modifier.size(20.dp))
                            },
                            onClick = {
                                menuExpanded = false
                                onSelect()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Share", color = activeCharcoal, fontWeight = FontWeight.Medium) },
                            leadingIcon = {
                                Icon(Icons.Outlined.Share, contentDescription = null, tint = activeCharcoal, modifier = Modifier.size(20.dp))
                            },
                            onClick = {
                                menuExpanded = false
                                onShare()
                            }
                        )
                        if (entry.canReadApk) {
                            DropdownMenuItem(
                                text = { Text("Compress", color = activeCharcoal, fontWeight = FontWeight.Medium) },
                                leadingIcon = {
                                    Icon(Icons.Outlined.FolderZip, contentDescription = null, tint = activeCharcoal, modifier = Modifier.size(20.dp))
                                },
                                onClick = {
                                    menuExpanded = false
                                    onCompress()
                                }
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("App Info", color = activeCharcoal, fontWeight = FontWeight.Medium) },
                            leadingIcon = {
                                Icon(Icons.Outlined.Info, contentDescription = null, tint = activeCharcoal, modifier = Modifier.size(20.dp))
                            },
                            onClick = {
                                menuExpanded = false
                                onAppInfo()
                            }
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
    items: List<FileItem>,
    isLoading: Boolean,
    isMaximized: Boolean,
    onToggleMaximize: (() -> Unit)? = null,
    sortOption: FileSortOption,
    isGridView: Boolean,
    showHiddenFiles: Boolean,
    selectedPaths: Set<String>,
    isSelectionMode: Boolean,
    onBack: () -> Unit,
    onNavigateFolder: (File) -> Unit,
    onBreadcrumbClick: (File) -> Unit = onNavigateFolder,
    onSortChange: (FileSortOption) -> Unit,
    onToggleGrid: () -> Unit,
    onToggleHidden: () -> Unit,
    onClearSelection: () -> Unit,
    onSelectAll: (List<File>) -> Unit,
    onNewFolderClick: () -> Unit,
    onOpenSafeShortcut: (() -> Unit)? = null,
    onRefresh: () -> Unit,
    onToggleSelect: (File) -> Unit,
    onEnsurePathsSelected: (List<String>) -> Unit,
    onSelectionChanged: ((Set<String>) -> Unit)? = null,
    onDropItemsToFolder: ((List<File>, File) -> Unit)? = null,
    onFolderDropRejected: ((String) -> Unit)? = null,
    onDragBannerChange: (Int?) -> Unit = {},
    onOpenFile: (File) -> Unit,
    onFileAction: ((File, BrowserFileAction) -> Unit)? = null,
    requiresSafAuthorization: Boolean = false,
    safItems: List<FileItem> = emptyList(),
    onAuthorizeSaf: (() -> Unit)? = null,
    onOpenSafItem: ((FileItem) -> Unit)? = null,
    onSafItemProperties: ((FileItem) -> Unit)? = null,
    initialScrollIndex: Int = 0,
    initialScrollOffset: Int = 0,
    onScrollPositionChanged: (Int, Int) -> Unit = { _, _ -> },
    rootLabel: String = "Internal Storage"
) {
    val haptic = LocalHapticFeedback.current
    val breadcrumbs = remember(currentPath, rootPath, rootLabel) {
        buildBreadcrumbs(currentPath, rootPath, rootLabel)
    }
    val breadcrumbListState = rememberLazyListState()
    LaunchedEffect(breadcrumbs.size, currentPath) {
        if (breadcrumbs.isNotEmpty()) {
            breadcrumbListState.animateScrollToItem(breadcrumbs.lastIndex)
        }
    }

    var visibleChunkLimit by remember(currentPath, sortOption, showHiddenFiles, items.size) {
        val minNeeded = (initialScrollIndex + FileSystemBrowser.DEFAULT_CHUNK_SIZE)
            .coerceAtLeast(FileSystemBrowser.DEFAULT_CHUNK_SIZE)
        mutableIntStateOf(if (items.isEmpty()) 0 else minNeeded.coerceAtMost(items.size))
    }
    val visibleItems = remember(items, visibleChunkLimit) {
        if (items.size <= visibleChunkLimit) items else items.take(visibleChunkLimit)
    }

    Column(modifier = Modifier.fillMaxSize()) {
        val visibleCount = if (safItems.isNotEmpty()) safItems.size else items.size
        FileManagerSubHeader(
            title = title,
            subtitle = "$visibleCount ${if (visibleCount == 1) "item" else "items"}",
            onBack = onBack,
            isMaximized = isMaximized,
            onToggleMaximize = onToggleMaximize,
            isSelectionMode = isSelectionMode,
            selectedCount = selectedPaths.size,
            onClearSelection = onClearSelection,
            onSelectAll = { onSelectAll(items.mapNotNull { it.toFileOrNull() ?: File(it.path) }) },
            sortOption = sortOption,
            onSortChange = onSortChange,
            isGridView = isGridView,
            onToggleGrid = onToggleGrid,
            showHiddenFiles = showHiddenFiles,
            onToggleHidden = onToggleHidden,
            onNewFolder = onNewFolderClick,
            onOpenSafeShortcut = onOpenSafeShortcut,
            onRefresh = onRefresh,
            refreshFirst = true,
            expandableSortSection = true
        )

        // Breadcrumbs bar with auto-scroll to active folder
        LazyRow(
            state = breadcrumbListState,
            contentPadding = PaddingValues(horizontal = if (isMaximized) 14.dp else 4.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            items(breadcrumbs, key = { it.second.absolutePath }) { (crumbName, crumbFile) ->
                val isCurrentCrumb = crumbFile.absolutePath == currentPath
                var crumbDropHighlighted by remember(crumbFile.absolutePath) { mutableStateOf(false) }
                val crumbDropModifier = if (!isCurrentCrumb && onDropItemsToFolder != null) {
                    Modifier.folderDropTarget(
                        destinationDir = crumbFile,
                        enabled = true,
                        onDropHighlightChange = { crumbDropHighlighted = it },
                        onDropRejected = { msg -> onFolderDropRejected?.invoke(msg) },
                        onDropFiles = { sources, dest -> onDropItemsToFolder(sources, dest) }
                    )
                } else {
                    Modifier
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        onClick = {
                            if (!isCurrentCrumb) {
                                onBreadcrumbClick(crumbFile)
                            }
                        },
                        shape = RoundedCornerShape(8.dp),
                        color = when {
                            crumbDropHighlighted -> MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
                            isCurrentCrumb -> MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                            else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
                        },
                        border = if (crumbDropHighlighted) {
                            BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
                        } else {
                            null
                        },
                        modifier = crumbDropModifier
                    ) {
                        Text(
                            text = crumbName,
                            fontSize = 11.5.sp,
                            fontWeight = if (isCurrentCrumb || crumbDropHighlighted) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (isCurrentCrumb || crumbDropHighlighted) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface.copy(alpha = 0.78f)
                            },
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                    if (!isCurrentCrumb) {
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
            isLoading && items.isEmpty() && safItems.isEmpty() && !requiresSafAuthorization ->
                FileListSkeletonState(isMaximized = isMaximized)
            requiresSafAuthorization -> Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(20.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Lock,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(34.dp)
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        val isScopedData = com.example.domain.filemanager.StoragePermissionManager
                            .extractRestrictedRelativePath(currentPath) != null
                        Text(
                            text = if (isScopedData) "Restricted Scoped Folder" else "Folder Authorization Needed",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = if (isScopedData) {
                                "Android 11+ requires explicit folder authorization to view Android/data or Android/obb contents."
                            } else {
                                "Grant folder authorization to access this storage drive or directory."
                            },
                            fontSize = 12.5.sp,
                            lineHeight = 18.sp,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f),
                            textAlign = TextAlign.Center
                        )
                        if (onAuthorizeSaf != null) {
                            Spacer(modifier = Modifier.height(14.dp))
                            Button(
                                onClick = onAuthorizeSaf,
                                modifier = Modifier.testTag("fm_authorize_saf_button")
                            ) {
                                Text("Authorize Folder Access")
                            }
                        }
                    }
                }
            }
            safItems.isNotEmpty() -> {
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
                    contentPadding = PaddingValues(vertical = 6.dp, horizontal = if (isMaximized) 14.dp else 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    items(safItems, key = { it.id }) { safItem ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { onOpenSafItem?.invoke(safItem) }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 10.dp, end = 4.dp, top = 9.dp, bottom = 9.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (safItem.isDirectory) {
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
                                    MediaThumbnailOrIcon(
                                        name = safItem.name,
                                        path = safItem.path,
                                        extension = safItem.extension,
                                        contentUri = safItem.contentUri,
                                        lastModifiedMs = safItem.lastModifiedMs,
                                        sizeDp = 38,
                                        cornerRadius = 10.dp
                                    )
                                }
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = safItem.name,
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    val safSubtitle = if (safItem.isDirectory) {
                                        "SAF Folder · ${formatShortDate(safItem.lastModifiedMs)}"
                                    } else {
                                        "${formatFileSize(safItem.sizeBytes)} · ${formatShortDate(safItem.lastModifiedMs)}"
                                    }
                                    Text(
                                        text = safSubtitle,
                                        fontSize = 11.5.sp,
                                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.56f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                var safMenuExpanded by remember(safItem.id) { mutableStateOf(false) }
                                Box {
                                    IconButton(
                                        onClick = { safMenuExpanded = true },
                                        modifier = Modifier.size(40.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.MoreVert,
                                            contentDescription = "Options for ${safItem.name}",
                                            tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.56f),
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                    ClaudeWhiteDropdownMenu(
                                        expanded = safMenuExpanded,
                                        onDismissRequest = { safMenuExpanded = false }
                                    ) {
                                        val menuTint = MaterialTheme.colorScheme.onSurface
                                        DropdownMenuItem(
                                            text = { Text("Open", color = menuTint, fontWeight = FontWeight.Medium) },
                                            leadingIcon = {
                                                Icon(Icons.Outlined.FileOpen, contentDescription = null, tint = menuTint, modifier = Modifier.size(20.dp))
                                            },
                                            onClick = {
                                                safMenuExpanded = false
                                                onOpenSafItem?.invoke(safItem)
                                            }
                                        )
                                        if (onSafItemProperties != null) {
                                            DropdownMenuItem(
                                                text = { Text("Properties", color = menuTint, fontWeight = FontWeight.Medium) },
                                                leadingIcon = {
                                                    Icon(Icons.Outlined.Info, contentDescription = null, tint = menuTint, modifier = Modifier.size(20.dp))
                                                },
                                                onClick = {
                                                    safMenuExpanded = false
                                                    onSafItemProperties(safItem)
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
            items.isEmpty() -> EmptyFileManagerState(
                icon = Icons.Outlined.FolderOpen,
                title = "Empty folder",
                subtitle = "No visible files or subfolders in $title."
            )
            isGridView -> {
                val cols = if (isMaximized) 3 else 2
                val gridState = rememberLazyGridState(
                    initialFirstVisibleItemIndex = initialScrollIndex,
                    initialFirstVisibleItemScrollOffset = initialScrollOffset
                )
                LaunchedEffect(gridState, items.size) {
                    snapshotFlow {
                        val lastVis = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                        Triple(gridState.firstVisibleItemIndex, gridState.firstVisibleItemScrollOffset, lastVis)
                    }
                        .distinctUntilChanged()
                        .collectLatest { (index, offset, lastVis) ->
                            onScrollPositionChanged(index, offset)
                            val nextLimit = FileSystemBrowser.nextVisibleChunkLimit(
                                totalCount = items.size,
                                currentLimit = visibleChunkLimit,
                                lastVisibleIndex = lastVis
                            )
                            if (nextLimit > visibleChunkLimit) {
                                visibleChunkLimit = nextLimit
                            }
                        }
                }
                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Fixed(cols),
                    contentPadding = PaddingValues(if (isMaximized) 14.dp else 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .weight(1f)
                        .dragMultiSelectAndCrossAppDrop(
                            gridState = gridState,
                            itemCount = visibleItems.size,
                            itemPathAt = { idx -> visibleItems.getOrNull(idx)?.path },
                            selectedPaths = selectedPaths,
                            allowCrossAppDrop = true,
                            onEnsurePathsSelected = onEnsurePathsSelected,
                            onSelectionChanged = onSelectionChanged,
                            onDragBannerChange = onDragBannerChange
                        )
                ) {
                    items(
                        items = visibleItems,
                        key = { it.path },
                        contentType = { if (it.isDirectory) "folder_grid" else "file_grid" }
                    ) { item ->
                        val file = remember(item.path) { File(item.path) }
                        val isSelected = selectedPaths.contains(item.path)
                        var isDropHighlighted by remember(item.path) { mutableStateOf(false) }
                        val dropModifier = if (item.isDirectory && onDropItemsToFolder != null) {
                            Modifier.folderDropTarget(
                                destinationDir = file,
                                enabled = !selectedPaths.contains(item.path),
                                isSafDirectory = item.isSafDocument,
                                onDropHighlightChange = { isDropHighlighted = it },
                                onDropRejected = { msg -> onFolderDropRejected?.invoke(msg) },
                                onDropFiles = { sources, dest -> onDropItemsToFolder(sources, dest) }
                            )
                        } else {
                            Modifier
                        }
                        FileManagerGridCard(
                            file = file,
                            displayName = item.name,
                            isDirectory = item.isDirectory,
                            extension = item.extension,
                            sizeBytes = item.sizeBytes,
                            lastModifiedMs = item.lastModifiedMs,
                            isSelected = isSelected,
                            isSelectionMode = isSelectionMode,
                            isDropHighlighted = isDropHighlighted,
                            dropModifier = dropModifier,
                            onClick = {
                                if (isSelectionMode) onToggleSelect(file)
                                else if (item.isDirectory) onNavigateFolder(file)
                                else onOpenFile(file)
                            },
                            onLongClick = {
                                if (!isSelected) {
                                    runCatching { haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
                                    onEnsurePathsSelected(listOf(item.path))
                                }
                            }
                        )
                    }
                }
            }
            else -> {
                val listState = rememberLazyListState(
                    initialFirstVisibleItemIndex = initialScrollIndex,
                    initialFirstVisibleItemScrollOffset = initialScrollOffset
                )
                LaunchedEffect(listState, items.size) {
                    snapshotFlow {
                        val lastVis = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                        Triple(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset, lastVis)
                    }
                        .distinctUntilChanged()
                        .collectLatest { (index, offset, lastVis) ->
                            onScrollPositionChanged(index, offset)
                            val nextLimit = FileSystemBrowser.nextVisibleChunkLimit(
                                totalCount = items.size,
                                currentLimit = visibleChunkLimit,
                                lastVisibleIndex = lastVis
                            )
                            if (nextLimit > visibleChunkLimit) {
                                visibleChunkLimit = nextLimit
                            }
                        }
                }
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(vertical = 6.dp, horizontal = if (isMaximized) 14.dp else 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .weight(1f)
                        .dragMultiSelectAndCrossAppDrop(
                            listState = listState,
                            itemCount = visibleItems.size,
                            itemPathAt = { idx -> visibleItems.getOrNull(idx)?.path },
                            selectedPaths = selectedPaths,
                            allowCrossAppDrop = true,
                            onEnsurePathsSelected = onEnsurePathsSelected,
                            onSelectionChanged = onSelectionChanged,
                            onDragBannerChange = onDragBannerChange
                        )
                ) {
                    items(
                        items = visibleItems,
                        key = { it.path },
                        contentType = { if (it.isDirectory) "folder_row" else "file_row" }
                    ) { item ->
                        val file = remember(item.path) { File(item.path) }
                        val isSelected = selectedPaths.contains(item.path)
                        var isDropHighlighted by remember(item.path) { mutableStateOf(false) }
                        val dropModifier = if (item.isDirectory && onDropItemsToFolder != null) {
                            Modifier.folderDropTarget(
                                destinationDir = file,
                                enabled = !selectedPaths.contains(item.path),
                                isSafDirectory = item.isSafDocument,
                                onDropHighlightChange = { isDropHighlighted = it },
                                onDropRejected = { msg -> onFolderDropRejected?.invoke(msg) },
                                onDropFiles = { sources, dest -> onDropItemsToFolder(sources, dest) }
                            )
                        } else {
                            Modifier
                        }
                        val subtitle = if (item.isDirectory) {
                            "Folder · ${formatShortDate(item.lastModifiedMs)}"
                        } else {
                            "${formatFileSize(item.sizeBytes)} · ${formatShortDate(item.lastModifiedMs)}"
                        }
                        FileManagerFileRow(
                            file = file,
                            displayName = item.name,
                            isDirectory = item.isDirectory,
                            extension = item.extension,
                            lastModifiedMs = item.lastModifiedMs,
                            subtitle = subtitle,
                            isSelected = isSelected,
                            isSelectionMode = isSelectionMode,
                            isDropHighlighted = isDropHighlighted,
                            dropModifier = dropModifier,
                            onFileAction = onFileAction,
                            onClick = {
                                if (isSelectionMode) onToggleSelect(file)
                                else if (item.isDirectory) onNavigateFolder(file)
                                else onOpenFile(file)
                            },
                            onLongClick = {
                                if (!isSelected) {
                                    runCatching { haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
                                    onEnsurePathsSelected(listOf(item.path))
                                }
                            }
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
    onToggleMaximize: (() -> Unit)? = null,
    sortOption: TrashSortOption = TrashSortOption.TIME_TO_DELETION,
    onSortChange: (TrashSortOption) -> Unit = {},
    selectedPaths: Set<String>,
    isSelectionMode: Boolean,
    onBack: () -> Unit,
    onClearSelection: () -> Unit,
    onSelectAll: (List<File>) -> Unit,
    onEnterSelectionMode: (() -> Unit)? = null,
    onEmptyTrash: () -> Unit,
    onRefresh: () -> Unit,
    onToggleSelect: (File) -> Unit,
    onEnsurePathsSelected: (List<String>) -> Unit,
    onSelectionChanged: ((Set<String>) -> Unit)? = null,
    onDragBannerChange: (Int?) -> Unit = {},
    onOpenFile: (File) -> Unit,
    onFileAction: ((File, BrowserFileAction) -> Unit)? = null,
    initialScrollIndex: Int = 0,
    initialScrollOffset: Int = 0,
    onScrollPositionChanged: (Int, Int) -> Unit = { _, _ -> },
    trashedAtByPath: Map<String, Long> = emptyMap()
) {
    val haptic = LocalHapticFeedback.current

    Column(modifier = Modifier.fillMaxSize()) {
        FileManagerSubHeader(
            title = "Recently deleted",
            subtitle = "${files.size} ${if (files.size == 1) "item" else "items"}",
            onBack = onBack,
            isMaximized = isMaximized,
            onToggleMaximize = onToggleMaximize,
            isSelectionMode = isSelectionMode,
            selectedCount = selectedPaths.size,
            onClearSelection = onClearSelection,
            onSelectAll = { onSelectAll(files) },
            onEnterSelectionMode = if (!isSelectionMode && files.isNotEmpty()) onEnterSelectionMode else null,
            trashSortOption = sortOption,
            onTrashSortChange = onSortChange,
            onEmptyTrash = if (files.isNotEmpty()) onEmptyTrash else null,
            onRefresh = onRefresh,
            expandableSortSection = true
        )

        when {
            isLoading && files.isEmpty() -> FileListSkeletonState(isMaximized = isMaximized)
            files.isEmpty() -> EmptyFileManagerState(
                icon = Icons.Outlined.RestoreFromTrash,
                title = "Trash is empty",
                subtitle = "Deleted items auto-delete permanently after 30 days."
            )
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
                            itemCount = files.size,
                            itemPathAt = { idx -> files.getOrNull(idx)?.absolutePath },
                            selectedPaths = selectedPaths,
                            allowCrossAppDrop = true,
                            onEnsurePathsSelected = onEnsurePathsSelected,
                            onSelectionChanged = onSelectionChanged,
                            onDragBannerChange = onDragBannerChange
                        )
                ) {
                    items(files, key = { it.absolutePath }) { item ->
                        val isSelected = selectedPaths.contains(item.absolutePath)
                        val trashedAt = trashedAtByPath[item.absolutePath] ?: item.lastModified()
                        val autoDeleteText = com.example.data.filemanager.TrashVaultPolicy
                            .formatAutoDeleteLabel(trashedAt)
                        val subtitle = if (item.isDirectory) {
                            "$autoDeleteText · Folder"
                        } else {
                            "$autoDeleteText · ${formatFileSize(item.length())}"
                        }
                        FileManagerFileRow(
                            file = item,
                            subtitle = subtitle,
                            lastModifiedMs = item.lastModified(),
                            isSelected = isSelected,
                            isSelectionMode = isSelectionMode,
                            inTrashOrSafe = true,
                            onFileAction = onFileAction,
                            onClick = {
                                if (isSelectionMode) onToggleSelect(item)
                                else if (!item.isDirectory) onOpenFile(item)
                            },
                            onLongClick = {
                                if (!isSelected) {
                                    runCatching { haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
                                    onEnsurePathsSelected(listOf(item.absolutePath))
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun TagsBrowserView(
    tags: List<FileTag>,
    selectedTagId: String?,
    files: List<File>,
    tagNamesForPath: (String) -> List<String>,
    isLoading: Boolean,
    isMaximized: Boolean,
    onToggleMaximize: (() -> Unit)? = null,
    sortOption: FileSortOption,
    selectedPaths: Set<String>,
    isSelectionMode: Boolean,
    onSelectTag: (String?) -> Unit,
    onRenameTag: (FileTag, String) -> Unit,
    onCreateTag: (String) -> Unit,
    onBack: () -> Unit,
    onSortChange: (FileSortOption) -> Unit,
    onClearSelection: () -> Unit,
    onSelectAll: (List<File>) -> Unit,
    onRefresh: () -> Unit,
    onToggleSelect: (File) -> Unit,
    onEnsurePathsSelected: (List<String>) -> Unit,
    onSelectionChanged: ((Set<String>) -> Unit)? = null,
    onDragBannerChange: (Int?) -> Unit = {},
    onOpenFolder: (File) -> Unit,
    onOpenFile: (File) -> Unit,
    onFileAction: ((File, BrowserFileAction) -> Unit)? = null,
    initialScrollIndex: Int = 0,
    initialScrollOffset: Int = 0,
    onScrollPositionChanged: (Int, Int) -> Unit = { _, _ -> }
) {
    val haptic = LocalHapticFeedback.current
    var tagToRename by remember { mutableStateOf<FileTag?>(null) }
    var showCreateTagDialog by remember { mutableStateOf(false) }

    val activeTagName = remember(tags, selectedTagId) {
        if (selectedTagId.isNullOrBlank()) "All Tags"
        else tags.firstOrNull { it.id == selectedTagId }?.name ?: "Tags"
    }

    Column(modifier = Modifier.fillMaxSize()) {
        FileManagerSubHeader(
            title = if (selectedTagId.isNullOrBlank()) "Tags" else activeTagName,
            subtitle = "${files.size} ${if (files.size == 1) "tagged item" else "tagged items"}",
            onBack = onBack,
            isMaximized = isMaximized,
            onToggleMaximize = onToggleMaximize,
            isSelectionMode = isSelectionMode,
            selectedCount = selectedPaths.size,
            onClearSelection = onClearSelection,
            onSelectAll = { onSelectAll(files) },
            sortOption = sortOption,
            onSortChange = onSortChange,
            onRefresh = onRefresh,
            expandableSortSection = true
        )

        LazyRow(
            contentPadding = PaddingValues(horizontal = if (isMaximized) 14.dp else 4.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            item(key = "tag_all") {
                val selected = selectedTagId.isNullOrBlank()
                Surface(
                    onClick = { onSelectTag(null) },
                    shape = CircleShape,
                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                    border = BorderStroke(
                        1.dp,
                        if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
                    ),
                    modifier = Modifier.testTag("fm_tag_chip_all")
                ) {
                    Text(
                        text = "All",
                        fontSize = 12.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }

            items(tags, key = { it.id }) { tag ->
                val selected = selectedTagId == tag.id
                Surface(
                    onClick = { onSelectTag(tag.id) },
                    shape = CircleShape,
                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                    border = BorderStroke(
                        1.dp,
                        if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
                    ),
                    modifier = Modifier.testTag("fm_tag_chip_${tag.id}")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(start = 10.dp, end = 6.dp, top = 5.dp, bottom = 5.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(if (selected) Color.White else Color(tag.colorArgb))
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = tag.name,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(CircleShape)
                                .clickable { tagToRename = tag }
                                .testTag("fm_tag_edit_${tag.id}"),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Edit,
                                contentDescription = "Rename ${tag.name}",
                                tint = if (selected) Color.White.copy(alpha = 0.9f) else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
                                modifier = Modifier.size(13.dp)
                            )
                        }
                    }
                }
            }

            item(key = "tag_add") {
                Surface(
                    onClick = { showCreateTagDialog = true },
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                    modifier = Modifier.testTag("fm_tag_add_button")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = "New tag",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "New",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }

        when {
            isLoading && files.isEmpty() -> LoadingFileManagerState("Loading tagged files…")
            files.isEmpty() -> EmptyFileManagerState(
                icon = Icons.AutoMirrored.Outlined.Label,
                title = "No tagged files yet",
                subtitle = "Long-press any file or folder, then tap Tag in the bottom bar to organize it under Important, Work, Study, or custom tags."
            )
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
                            itemCount = files.size,
                            itemPathAt = { idx -> files.getOrNull(idx)?.absolutePath },
                            selectedPaths = selectedPaths,
                            allowCrossAppDrop = true,
                            onEnsurePathsSelected = onEnsurePathsSelected,
                            onSelectionChanged = onSelectionChanged,
                            onDragBannerChange = onDragBannerChange
                        )
                ) {
                    items(files, key = { it.absolutePath }) { item ->
                        val isSelected = selectedPaths.contains(item.absolutePath)
                        val appliedNames = tagNamesForPath(item.absolutePath)
                        val baseMeta = if (item.isDirectory) {
                            "Folder · ${formatShortDate(item.lastModified())}"
                        } else {
                            "${formatFileSize(item.length())} · ${formatShortDate(item.lastModified())}"
                        }
                        val subtitle = if (appliedNames.isNotEmpty()) {
                            "${appliedNames.joinToString(", ")} · $baseMeta"
                        } else {
                            baseMeta
                        }
                        FileManagerFileRow(
                            file = item,
                            subtitle = subtitle,
                            lastModifiedMs = item.lastModified(),
                            isSelected = isSelected,
                            isSelectionMode = isSelectionMode,
                            canOpenParentFolder = true,
                            onFileAction = onFileAction,
                            onClick = {
                                if (isSelectionMode) onToggleSelect(item)
                                else if (item.isDirectory) onOpenFolder(item)
                                else onOpenFile(item)
                            },
                            onLongClick = {
                                if (!isSelected) {
                                    runCatching { haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
                                    onEnsurePathsSelected(listOf(item.absolutePath))
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    tagToRename?.let { target ->
        RenameTagDialog(
            currentName = target.name,
            onDismiss = { tagToRename = null },
            onConfirm = { newName ->
                tagToRename = null
                onRenameTag(target, newName)
            }
        )
    }

    if (showCreateTagDialog) {
        var newName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCreateTagDialog = false },
            title = { Text("Create tag", fontWeight = FontWeight.SemiBold) },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text("Tag name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val clean = newName.trim()
                        showCreateTagDialog = false
                        if (clean.isNotEmpty()) onCreateTag(clean)
                    },
                    enabled = newName.isNotBlank()
                ) {
                    Text("Create")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateTagDialog = false }) { Text("Cancel") }
            }
        )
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
    onToggleMaximize: (() -> Unit)? = null,
    sortOption: FileSortOption = FileSortOption.DATE_DESC,
    onSortChange: ((FileSortOption) -> Unit)? = null,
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
    onEnsurePathsSelected: (List<String>) -> Unit,
    onSelectionChanged: ((Set<String>) -> Unit)? = null,
    onOpenEntry: (VaultEntry) -> Unit,
    onEntryAction: ((VaultEntry, BrowserFileAction) -> Unit)? = null,
    initialScrollIndex: Int = 0,
    initialScrollOffset: Int = 0,
    onScrollPositionChanged: (Int, Int) -> Unit = { _, _ -> },
    is3dAnimationsEnabled: Boolean = true,
    autoLockRemainingSeconds: Int = 60,
    showAutoLockChip: Boolean = autoLockRemainingSeconds in 1..10,
    onVaultInteraction: () -> Unit = {}
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val hasBiometricHardware = remember(context) { BiometricVaultHelper.canUseBiometric(context) }
    var biometricEnabled by remember(authManager) { mutableStateOf(authManager.isBiometricEnabled()) }
    var hasSecurityQuestion by remember(authManager, isUnlocked) {
        mutableStateOf(authManager.hasSecurityQuestion())
    }
    var dismissedSecurityMigration by remember(isUnlocked) { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .then(
                if (isUnlocked) {
                    Modifier.pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                awaitPointerEvent(PointerEventPass.Initial)
                                onVaultInteraction()
                            }
                        }
                    }
                } else {
                    Modifier
                }
            )
    ) {
        FileManagerSubHeader(
            title = "Private Safe",
            subtitle = if (isUnlocked) {
                "${entries.size} encrypted ${if (entries.size == 1) "item" else "items"}"
            } else if (encryptedCount > 0) {
                "$encryptedCount ${if (encryptedCount == 1) "item" else "items"} locked"
            } else {
                "Locked storage"
            },
            onBack = onBack,
            isMaximized = isMaximized,
            onToggleMaximize = onToggleMaximize,
            isSelectionMode = isUnlocked && isSelectionMode,
            selectedCount = selectedPaths.size,
            onClearSelection = {
                onVaultInteraction()
                onClearSelection()
            },
            onSelectAll = {
                onVaultInteraction()
                onSelectAll(entries)
            },
            sortOption = if (isUnlocked) sortOption else null,
            onSortChange = if (isUnlocked) {
                { opt ->
                    onVaultInteraction()
                    onSortChange?.invoke(opt)
                }
            } else {
                null
            },
            onBrowseToAddSafe = if (isUnlocked) {
                {
                    onVaultInteraction()
                    onBrowseToAddSafe()
                }
            } else {
                null
            },
            onLockSafe = if (isUnlocked) onLockSafe else null,
            onChangeSafePin = if (isUnlocked) {
                {
                    onVaultInteraction()
                    onChangeSafePin()
                }
            } else {
                null
            },
            onRefresh = if (isUnlocked) {
                {
                    onVaultInteraction()
                    onRefresh()
                }
            } else {
                null
            },
            expandableSortSection = true,
            headerTrailingActions = if (isUnlocked) {
                {
                    if (hasBiometricHardware) {
                        IconButton(
                            onClick = {
                                onVaultInteraction()
                                val next = !biometricEnabled
                                biometricEnabled = next
                                authManager.setBiometricEnabled(next)
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("fm_vault_biometric_toggle")
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = if (biometricEnabled) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant
                                },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Outlined.Fingerprint,
                                        contentDescription = if (biometricEnabled) "Biometric unlock enabled" else "Biometric unlock disabled",
                                        tint = if (biometricEnabled) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        modifier = Modifier.size(19.dp)
                                    )
                                }
                            }
                        }
                    }
                    IconButton(
                        onClick = onLockSafe,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("fm_lock_safe_button")
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.size(36.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Outlined.Lock,
                                    contentDescription = "Lock Safe",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                        }
                    }
                }
            } else {
                null
            }
        )

        if (!isUnlocked) {
            SafePinLockView(
                authManager = authManager,
                isMaximized = isMaximized,
                encryptedCount = encryptedCount,
                onUnlocked = onUnlocked,
                is3dAnimationsEnabled = is3dAnimationsEnabled,
                modifier = Modifier.weight(1f)
            )
        } else {
            val isVaultDark = MaterialTheme.colorScheme.background == ClaudeOnyx
            val countdownTint = if (isVaultDark) Color(0xFFF87171) else Color(0xFFC62828)

            if (showAutoLockChip && autoLockRemainingSeconds in 1..10) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp, bottom = 2.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        shape = CircleShape,
                        color = countdownTint.copy(alpha = 0.12f),
                        border = BorderStroke(0.8.dp, countdownTint.copy(alpha = 0.42f)),
                        modifier = Modifier.testTag("fm_vault_autolock_chip")
                    ) {
                        Text(
                            text = "Locks in ${autoLockRemainingSeconds}s",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = countdownTint,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            if (authManager.isPinSet() && !hasSecurityQuestion && !dismissedSecurityMigration) {
                SetSecurityQuestionDialog(
                    authManager = authManager,
                    onDismiss = { dismissedSecurityMigration = true },
                    onSaved = { hasSecurityQuestion = true }
                )
            }

            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when {
                    isLoading && entries.isEmpty() -> LoadingFileManagerState("Decrypting vault index…")
                    entries.isEmpty() -> Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Surface(
                                shape = RoundedCornerShape(22.dp),
                                color = MaterialTheme.colorScheme.primary.copy(alpha = if (isVaultDark) 0.14f else 0.08f),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.24f)),
                                modifier = Modifier.size(96.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                                    MascotView(
                                        scene = MascotScene.GUARDIAN,
                                        emotion = MascotEmotion.INVITING_WAVE,
                                        is3dEnabled = is3dAnimationsEnabled,
                                        size = 86.dp,
                                        contentDescription = "Private Safe guardian illustration"
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(14.dp))
                            Text(
                                text = "Private Safe is empty",
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Select device files to encrypt them inside your PIN-protected Private Safe.",
                                fontSize = 12.5.sp,
                                lineHeight = 18.sp,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f),
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            Button(
                                onClick = {
                                    onVaultInteraction()
                                    onBrowseToAddSafe()
                                },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("fm_add_to_safe_button")
                            ) {
                                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Add files to Safe")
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
                                    onVaultInteraction()
                                    onScrollPositionChanged(index, offset)
                                }
                        }
                        LazyColumn(
                            state = listState,
                            contentPadding = PaddingValues(
                                start = if (isMaximized) 14.dp else 4.dp,
                                end = if (isMaximized) 14.dp else 4.dp,
                                top = 6.dp,
                                bottom = if (!isSelectionMode) 108.dp else 18.dp
                            ),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .fillMaxSize()
                                .dragMultiSelectAndCrossAppDrop(
                                    listState = listState,
                                    itemCount = entries.size,
                                    itemPathAt = { idx -> entries.getOrNull(idx)?.vaultFile?.absolutePath },
                                    selectedPaths = selectedPaths,
                                    allowCrossAppDrop = false,
                                    onEnsurePathsSelected = onEnsurePathsSelected,
                                    onSelectionChanged = onSelectionChanged
                                )
                        ) {
                            items(entries, key = { it.vaultFile.absolutePath }) { entry ->
                                val isSelected = selectedPaths.contains(entry.vaultFile.absolutePath)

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
                                                onVaultInteraction()
                                                if (isSelectionMode) onToggleSelect(entry)
                                                else if (!entry.isDirectory) onOpenEntry(entry)
                                            },
                                            onLongClick = {
                                                onVaultInteraction()
                                                if (!isSelected) {
                                                    runCatching { haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
                                                    onEnsurePathsSelected(listOf(entry.vaultFile.absolutePath))
                                                }
                                            }
                                        )
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 64.dp)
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
                                            val typeTag = entry.extension.takeIf { it.isNotBlank() }?.uppercase(Locale.US) ?: "AES"
                                            Text(
                                                text = "Encrypted ${formatShortDate(entry.encryptedAt)} · $sizeLabel · $typeTag",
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
                                            var vaultMenuExpanded by remember(entry.vaultFile.absolutePath) { mutableStateOf(false) }
                                            Box {
                                                IconButton(
                                                    onClick = {
                                                        onVaultInteraction()
                                                        if (onEntryAction != null) {
                                                            vaultMenuExpanded = true
                                                        } else {
                                                            onOpenEntry(entry)
                                                        }
                                                    },
                                                    modifier = Modifier
                                                        .size(48.dp)
                                                        .testTag("fm_row_more_${entry.displayName}")
                                                ) {
                                                    Icon(
                                                        imageVector = if (onEntryAction != null) Icons.Default.MoreVert else Icons.Default.ChevronRight,
                                                        contentDescription = "Options for ${entry.displayName}",
                                                        tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.56f),
                                                        modifier = Modifier.size(20.dp)
                                                    )
                                                }
                                                if (onEntryAction != null) {
                                                    FileItemDropdownMenu(
                                                        expanded = vaultMenuExpanded,
                                                        onDismiss = { vaultMenuExpanded = false },
                                                        isDirectory = entry.isDirectory,
                                                        inTrashOrSafe = true,
                                                        onAction = { action ->
                                                            onVaultInteraction()
                                                            vaultMenuExpanded = false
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

                if (!isSelectionMode && entries.isNotEmpty()) {
                    ExtendedFloatingActionButton(
                        onClick = {
                            onVaultInteraction()
                            onBrowseToAddSafe()
                        },
                        icon = {
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = null
                            )
                        },
                        text = { Text("Add files", fontWeight = FontWeight.SemiBold) },
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = Color.White,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .navigationBarsPadding()
                            .padding(end = if (isMaximized) 18.dp else 10.dp, bottom = 34.dp)
                            .testTag("fm_add_to_safe_fab")
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchResultsView(
    query: String,
    onQueryChange: (String) -> Unit,
    onSubmitSearch: () -> Unit,
    results: List<File>,
    isSearching: Boolean,
    isMaximized: Boolean,
    onToggleMaximize: (() -> Unit)? = null,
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
    onEnsurePathsSelected: (List<String>) -> Unit,
    onSelectionChanged: ((Set<String>) -> Unit)? = null,
    onDragBannerChange: (Int?) -> Unit = {},
    onOpenFolder: (File) -> Unit,
    onOpenFile: (File) -> Unit,
    onFileAction: ((File, BrowserFileAction) -> Unit)? = null,
    onOpenSearchFilters: (() -> Unit)? = null,
    hasActiveFilter: Boolean = false,
    filters: SearchFilters = SearchFilters(type = typeFilter, sort = searchSort),
    onFiltersChange: (SearchFilters) -> Unit = {},
    totalMatchCount: Int = results.size,
    hasMore: Boolean = false,
    onLoadMore: () -> Unit = {},
    volumes: List<StorageVolumeInfo> = emptyList(),
    internalRootPath: String = "/storage/emulated/0",
    initialScrollIndex: Int = 0,
    initialScrollOffset: Int = 0,
    onScrollPositionChanged: (Int, Int) -> Unit = { _, _ -> }
) {
    val haptic = LocalHapticFeedback.current
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    val imeVisible = WindowInsets.isImeVisible

    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
        keyboardController?.show()
    }

    // Back closes soft keyboard first; when IME is already hidden, Back pops SearchResults in one tap.
    BackHandler(enabled = imeVisible) {
        keyboardController?.hide()
    }

    val hasActiveQueryOrFilter = query.trim().isNotEmpty() || filters.hasSearchCriteria
    val pulseTransition = rememberInfiniteTransition(label = "filter_dot_pulse")
    val pulseAlpha by pulseTransition.animateFloat(
        initialValue = 0.45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(900),
            repeatMode = RepeatMode.Reverse
        ),
        label = "filter_dot_alpha"
    )

    val subtitleText = when {
        !hasActiveQueryOrFilter -> "Search by name, .ext, folder or filters"
        isSearching && results.isEmpty() -> "Searching…"
        hasMore -> {
            val totalFmt = NumberFormat.getIntegerInstance().format(totalMatchCount)
            "Showing ${results.size} of $totalFmt matches"
        }
        else -> {
            val totalFmt = NumberFormat.getIntegerInstance().format(totalMatchCount)
            "$totalFmt ${if (totalMatchCount == 1) "match" else "matches"}"
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        FileManagerSubHeader(
            title = if (query.isBlank()) "Search · ${typeFilter.label}" else "Search results",
            subtitle = subtitleText,
            onBack = {
                keyboardController?.hide()
                onBack()
            },
            isMaximized = isMaximized,
            onToggleMaximize = onToggleMaximize,
            isSelectionMode = isSelectionMode,
            selectedCount = selectedPaths.size,
            onClearSelection = onClearSelection,
            onSelectAll = { onSelectAll(results) }
        )

        // Single autofocused Search Input inside SearchResults
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(
                width = 1.2.dp,
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = if (isMaximized) 14.dp else 4.dp, vertical = 6.dp)
                .height(42.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 10.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Search,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(17.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) {
                        Text(
                            text = "Search files, .pdf, budget report…",
                            fontSize = 12.5.sp,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f),
                            maxLines = 1
                        )
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { onSubmitSearch() }),
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            fontSize = 13.5.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(focusRequester)
                            .testTag("fm_sub_search_input")
                    )
                }
                if (query.isNotEmpty()) {
                    IconButton(
                        onClick = { onQueryChange("") },
                        modifier = Modifier.size(30.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Clear,
                            contentDescription = "Clear search",
                            tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
                if (onOpenSearchFilters != null) {
                    Spacer(modifier = Modifier.width(2.dp))
                    IconButton(
                        onClick = onOpenSearchFilters,
                        modifier = Modifier
                            .size(34.dp)
                            .testTag("fm_sub_search_filter_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Outlined.Tune,
                                contentDescription = "Search filters",
                                tint = if (hasActiveFilter) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)
                                },
                                modifier = Modifier.size(18.dp)
                            )
                            if (hasActiveFilter) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primary.copy(alpha = pulseAlpha))
                                )
                            }
                        }
                    }
                }
            }
        }

        if (isSearching) {
            LinearProgressIndicator(
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = if (isMaximized) 14.dp else 4.dp)
                    .height(2.5.dp)
                    .testTag("fm_search_progress")
            )
        }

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

        // Removable Active Non-Default Filter Chips
        val activeChips = buildList<Pair<String, () -> Unit>> {
            if (filters.dateRange != SearchDateRange.ANY) {
                add(
                    "Date: ${filters.dateRange.label}" to {
                        onFiltersChange(
                            filters.copy(
                                dateRange = SearchDateRange.ANY,
                                customDateFromMs = null,
                                customDateToMs = null
                            )
                        )
                    }
                )
            }
            if (filters.sizeRange != SearchSizeRange.ANY) {
                add(
                    "Size: ${filters.sizeRange.label}" to {
                        onFiltersChange(
                            filters.copy(
                                sizeRange = SearchSizeRange.ANY,
                                customMinSizeBytes = null,
                                customMaxSizeBytes = null
                            )
                        )
                    }
                )
            }
            if (filters.locationScope != SearchLocationScope.EVERYWHERE) {
                add(
                    "In: ${filters.locationLabel}" to {
                        onFiltersChange(
                            filters.copy(
                                locationScope = SearchLocationScope.EVERYWHERE,
                                locationPath = null,
                                locationLabel = "Everywhere"
                            )
                        )
                    }
                )
            }
            if (filters.includeHidden) {
                add(
                    "Hidden files" to {
                        onFiltersChange(filters.copy(includeHidden = false))
                    }
                )
            }
        }
        if (activeChips.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = if (isMaximized) 14.dp else 4.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(activeChips, key = { it.first }) { (label, onRemove) ->
                    Surface(
                        onClick = onRemove,
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                        border = BorderStroke(0.9.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(start = 10.dp, end = 6.dp, top = 4.dp, bottom = 4.dp)
                        ) {
                            Text(
                                text = label,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Remove $label filter",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(13.dp)
                            )
                        }
                    }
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
                subtitle = "Try multiple keywords like \"budget report\", extensions like .pdf, or adjust your filters."
            )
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
                LaunchedEffect(listState, results.size, hasMore) {
                    if (!hasMore) return@LaunchedEffect
                    snapshotFlow {
                        val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                        lastVisible >= (results.size - 10).coerceAtLeast(0)
                    }
                        .distinctUntilChanged()
                        .collectLatest { nearEnd ->
                            if (nearEnd && hasMore) onLoadMore()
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
                            itemCount = results.size,
                            itemPathAt = { idx -> results.getOrNull(idx)?.absolutePath },
                            selectedPaths = selectedPaths,
                            allowCrossAppDrop = true,
                            onEnsurePathsSelected = onEnsurePathsSelected,
                            onSelectionChanged = onSelectionChanged,
                            onDragBannerChange = onDragBannerChange
                        )
                ) {
                    items(results, key = { it.absolutePath }) { item ->
                        val isSelected = selectedPaths.contains(item.absolutePath)
                        val breadcrumb = remember(item.absolutePath, internalRootPath, volumes) {
                            FileSearchEngine.formatReadableBreadcrumb(item, internalRootPath, volumes)
                        }
                        val subtitle = if (item.isDirectory) {
                            "Folder · $breadcrumb"
                        } else {
                            "${formatFileSize(item.length())} · $breadcrumb · ${formatShortDate(item.lastModified())}"
                        }
                        FileManagerFileRow(
                            file = item,
                            subtitle = subtitle,
                            lastModifiedMs = item.lastModified(),
                            highlightQuery = query,
                            isSelected = isSelected,
                            isSelectionMode = isSelectionMode,
                            canOpenParentFolder = true,
                            onFileAction = onFileAction,
                            onClick = {
                                if (isSelectionMode) onToggleSelect(item)
                                else if (item.isDirectory) onOpenFolder(item)
                                else onOpenFile(item)
                            },
                            onLongClick = {
                                if (!isSelected) {
                                    runCatching { haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
                                    onEnsurePathsSelected(listOf(item.absolutePath))
                                }
                            }
                        )
                    }
                    if (hasMore) {
                        item(key = "__search_load_more__") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                OutlinedButton(
                                    onClick = onLoadMore,
                                    shape = CircleShape,
                                    modifier = Modifier.testTag("fm_search_load_more")
                                ) {
                                    Text("Load more (${results.size} of $totalMatchCount)", fontSize = 12.sp)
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
    displayName: String = file.name,
    isDirectory: Boolean = file.isDirectory,
    extension: String = file.extension,
    lastModifiedMs: Long = 0L,
    highlightQuery: String = "",
    contentUri: String? = null,
    isSelected: Boolean,
    isSelectionMode: Boolean,
    inTrashOrSafe: Boolean = false,
    canOpenParentFolder: Boolean = false,
    isDropHighlighted: Boolean = false,
    dropModifier: Modifier = Modifier,
    onFileAction: ((File, BrowserFileAction) -> Unit)? = null,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val isProtectedFolder = remember(file.absolutePath, isDirectory, inTrashOrSafe) {
        isDirectory && !inTrashOrSafe && com.example.core.security.PathGuard.isProtectedFolder(file)
    }
    val allowCopyOut = remember(file.absolutePath, isProtectedFolder) {
        !isProtectedFolder || (
            !com.example.core.security.PathGuard.isRestrictedAndroidSubtree(file) &&
                !com.example.core.security.PathGuard.isVolumeRootPath(file.absolutePath) &&
                !com.example.core.security.PathGuard.isSystemJunkFolderName(file.name)
            )
    }
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = when {
            isDropHighlighted -> MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
            isSelected -> MaterialTheme.colorScheme.primary.copy(alpha = 0.1f)
            else -> MaterialTheme.colorScheme.surface
        },
        border = BorderStroke(
            width = if (isDropHighlighted) 1.8.dp else 1.dp,
            color = when {
                isDropHighlighted || isSelected -> MaterialTheme.colorScheme.primary
                else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
            }
        ),
        modifier = Modifier
            .fillMaxWidth()
            .then(dropModifier)
            .clip(RoundedCornerShape(14.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 4.dp, top = 9.dp, bottom = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isDirectory) {
                Box(
                    modifier = Modifier.size(38.dp),
                    contentAlignment = Alignment.Center
                ) {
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
                    if (isProtectedFolder) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .size(16.dp)
                                .testTag("fm_protected_lock_$displayName")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Outlined.Lock,
                                    contentDescription = "Protected system folder",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(10.dp)
                                )
                            }
                        }
                    }
                }
            } else {
                MediaThumbnailOrIcon(
                    name = displayName,
                    path = file.absolutePath,
                    extension = extension,
                    contentUri = contentUri,
                    lastModifiedMs = lastModifiedMs,
                    sizeDp = 38,
                    cornerRadius = 10.dp
                )
            }

            Spacer(modifier = Modifier.width(10.dp))

            Column(modifier = Modifier.weight(1f)) {
                HighlightedMatchName(name = displayName, query = highlightQuery)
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
                var rowMenuExpanded by remember(file.absolutePath) { mutableStateOf(false) }
                Box {
                    IconButton(
                        onClick = {
                            if (onFileAction != null) {
                                rowMenuExpanded = true
                            } else {
                                onClick()
                            }
                        },
                        modifier = Modifier
                            .size(40.dp)
                            .testTag("fm_row_more_$displayName")
                    ) {
                        Icon(
                            imageVector = if (onFileAction != null) Icons.Default.MoreVert else Icons.Default.ChevronRight,
                            contentDescription = "Options for $displayName",
                            tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.56f),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    if (onFileAction != null) {
                        FileItemDropdownMenu(
                            expanded = rowMenuExpanded,
                            onDismiss = { rowMenuExpanded = false },
                            isDirectory = isDirectory,
                            inTrashOrSafe = inTrashOrSafe,
                            canOpenParentFolder = canOpenParentFolder,
                            canExtract = !isDirectory && !inTrashOrSafe &&
                                com.example.data.filemanager.ArchiveExtractor.isSupportedArchiveName(displayName),
                            isProtected = isProtectedFolder,
                            allowCopyOut = allowCopyOut,
                            onAction = { action ->
                                rowMenuExpanded = false
                                onFileAction(file, action)
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HighlightedMatchName(name: String, query: String) {
    val highlightColor = MaterialTheme.colorScheme.primary
    val annotated = remember(name, query) {
        val ranges = FileSearchEngine.findTokenHighlightRanges(query, name)
        buildAnnotatedString {
            if (ranges.isEmpty()) {
                append(name)
            } else {
                var cursor = 0
                for (range in ranges) {
                    val start = range.start.coerceIn(cursor, name.length)
                    val end = range.end.coerceIn(start, name.length)
                    if (start > cursor) {
                        append(name.substring(cursor, start))
                    }
                    if (end > start) {
                        withStyle(
                            SpanStyle(
                                fontWeight = FontWeight.Bold,
                                color = highlightColor,
                                background = highlightColor.copy(alpha = 0.12f)
                            )
                        ) {
                            append(name.substring(start, end))
                        }
                    }
                    cursor = end
                }
                if (cursor < name.length) {
                    append(name.substring(cursor))
                }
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
    displayName: String = file.name,
    isDirectory: Boolean = file.isDirectory,
    extension: String = file.extension,
    sizeBytes: Long = 0L,
    lastModifiedMs: Long = 0L,
    isSelected: Boolean,
    isSelectionMode: Boolean,
    isDropHighlighted: Boolean = false,
    dropModifier: Modifier = Modifier,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val isProtectedFolder = remember(file.absolutePath, isDirectory) {
        isDirectory && com.example.core.security.PathGuard.isProtectedFolder(file)
    }
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = when {
            isDropHighlighted -> MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
            isSelected -> MaterialTheme.colorScheme.primary.copy(alpha = 0.1f)
            else -> MaterialTheme.colorScheme.surface
        },
        border = BorderStroke(
            width = if (isDropHighlighted) 1.8.dp else 1.dp,
            color = when {
                isDropHighlighted || isSelected -> MaterialTheme.colorScheme.primary
                else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
            }
        ),
        modifier = Modifier
            .fillMaxWidth()
            .then(dropModifier)
            .clip(RoundedCornerShape(14.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) {
        Box(modifier = Modifier.padding(10.dp)) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(modifier = Modifier.height(6.dp))
                if (isDirectory) {
                    Box(modifier = Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Filled.Folder,
                            contentDescription = "Folder",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(40.dp)
                        )
                        if (isProtectedFolder) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .size(16.dp)
                                    .testTag("fm_grid_protected_lock_$displayName")
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Outlined.Lock,
                                        contentDescription = "Protected system folder",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(10.dp)
                                    )
                                }
                            }
                        }
                    }
                } else {
                    MediaThumbnailOrIcon(
                        name = displayName,
                        path = file.absolutePath,
                        extension = extension,
                        lastModifiedMs = lastModifiedMs,
                        sizeDp = 42,
                        cornerRadius = 10.dp
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = displayName,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(2.dp))
                val metaText = if (isDirectory) "Folder" else formatFileSize(sizeBytes)
                Text(
                    text = metaText,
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
            }
        }
    }
}

private fun buildBreadcrumbs(
    currentPath: String,
    rootPath: String,
    rootLabel: String = "Internal Storage"
): List<Pair<String, File>> {
    val rootFile = File(rootPath)
    val currentFile = File(currentPath)
    val rootCanonical = runCatching { rootFile.canonicalPath }.getOrElse { rootFile.absolutePath }
    val curCanonical = runCatching { currentFile.canonicalPath }.getOrElse { currentFile.absolutePath }
    if (!curCanonical.startsWith(rootCanonical)) {
        return listOf((currentFile.name.ifBlank { currentPath }) to currentFile)
    }
    val crumbs = mutableListOf(rootLabel to rootFile)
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
