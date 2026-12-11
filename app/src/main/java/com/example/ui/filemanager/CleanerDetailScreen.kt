package com.example.ui.filemanager

import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.itemKey
import coil.compose.AsyncImage
import com.example.domain.filemanager.CleanCandidateItem
import com.example.domain.filemanager.CleanCategoryType
import com.example.domain.filemanager.CleanDetailSort
import com.example.domain.filemanager.CleanEngineUiState
import com.example.domain.filemanager.CleanScanRules
import com.example.domain.filemanager.DuplicateGroup
import com.example.domain.filemanager.DuplicateKeepRule
import com.example.domain.filemanager.JunkGroupType
import com.example.domain.filemanager.LargeFileTypeFilter
import com.example.ui.component.formatFileSize
import com.example.ui.theme.ClaudeOnyx
import com.example.ui.filemanager.CleanPalette
import java.io.File
import java.text.DateFormat
import java.util.Date
import java.util.Locale

@Composable
fun CleanerDetailScreen(
    category: CleanCategoryType,
    state: CleanEngineUiState,
    largeFilesPaging: LazyPagingItems<MediaEntry>?,
    sortOption: CleanDetailSort,
    selectedPaths: Set<String>,
    onSortChange: (CleanDetailSort) -> Unit,
    onToggleSelectPath: (String) -> Unit,
    onReplaceSelectedPaths: (Set<String>) -> Unit,
    onSelectAllNonLarge: () -> Unit,
    onSelectAllLarge: () -> Unit,
    onLargeFiltersChange: (Int, LargeFileTypeFilter) -> Unit,
    onOldDownloadsDaysChange: (Int) -> Unit,
    onMediaCleanupDaysChange: (Int) -> Unit,
    onDuplicateKeepRuleChange: (DuplicateKeepRule, String) -> Unit,
    onIgnoreItem: (CleanCandidateItem) -> Unit,
    onOpenFile: (File) -> Unit,
    onShowProperties: (File) -> Unit,
    onMoveSelectedToTrash: (List<File>, Long) -> Unit,
    onRescan: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val animationsEnabled = rememberCleanAnimationsEnabled()
    val summary = state.summaries[category]
    var showOverflowMenu by remember { mutableStateOf(false) }
    var showSortSubmenu by remember { mutableStateOf(false) }
    var showFilterDialog by remember { mutableStateOf(false) }
    var showTrashConfirm by remember { mutableStateOf(false) }
    var showKeepFolderDialog by remember { mutableStateOf(false) }

    val sortedDirectItems = remember(
        category,
        state.junkItems,
        state.oldDownloadItems,
        state.installedApkItems,
        state.screenshotWhatsappItems,
        sortOption
    ) {
        val raw = when (category) {
            CleanCategoryType.JUNK_AND_EMPTY -> state.junkItems
            CleanCategoryType.OLD_DOWNLOADS -> state.oldDownloadItems
            CleanCategoryType.INSTALLED_APKS -> state.installedApkItems
            CleanCategoryType.SCREENSHOTS_AND_WHATSAPP -> state.screenshotWhatsappItems
            else -> emptyList()
        }
        sortCleanCandidates(raw, sortOption)
    }

    val junkByGroup = remember(state.junkItems, sortOption) {
        JunkGroupType.entries.associateWith { grp ->
            sortCleanCandidates(state.junkItems.filter { it.junkGroup == grp }, sortOption)
        }.filterValues { it.isNotEmpty() }
    }

    val expandedJunkGroups = remember {
        mutableStateMapOf<JunkGroupType, Boolean>().apply {
            JunkGroupType.entries.forEach { put(it, true) }
        }
    }

    // Selected byte total
    val sizeByPath = remember(
        state.duplicateGroups,
        state.junkItems,
        state.oldDownloadItems,
        state.installedApkItems,
        state.screenshotWhatsappItems,
        largeFilesPaging?.itemSnapshotList
    ) {
        val map = HashMap<String, Long>()
        state.duplicateGroups.forEach { g -> g.items.forEach { map[it.path] = it.sizeBytes } }
        state.junkItems.forEach { map[it.path] = it.sizeBytes }
        state.oldDownloadItems.forEach { map[it.path] = it.sizeBytes }
        state.installedApkItems.forEach { map[it.path] = it.sizeBytes }
        state.screenshotWhatsappItems.forEach { map[it.path] = it.sizeBytes }
        largeFilesPaging?.itemSnapshotList?.items?.forEach { map[it.path] = it.size }
        map
    }
    val selectedTotalBytes = remember(selectedPaths, sizeByPath) {
        selectedPaths.sumOf { path ->
            sizeByPath[path] ?: File(path).let { if (it.exists() && it.isFile) it.length() else 0L }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .widthIn(max = 680.dp)
            .navigationBarsPadding()
            .testTag("cleaner_detail_screen")
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("cleaner_detail_back")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back"
                    )
                }
                CleanCategoryIllustration(
                    category = category,
                    selectedCount = selectedPaths.size,
                    animationsEnabled = animationsEnabled,
                    size = 38.dp
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = category.title,
                        fontFamily = FontFamily.Serif,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${summary?.itemCount ?: 0} items · ${formatFileSize(summary?.totalBytes ?: 0L)}",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.66f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Box {
                    IconButton(
                        onClick = { showOverflowMenu = true },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("cleaner_detail_menu")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.MoreVert,
                            contentDescription = "More options"
                        )
                    }
                    DropdownMenu(
                        expanded = showOverflowMenu,
                        onDismissRequest = {
                            showOverflowMenu = false
                            showSortSubmenu = false
                        }
                    ) {
                        DropdownMenuItem(
                            text = {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Sort")
                                    Icon(
                                        imageVector = if (showSortSubmenu) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            },
                            onClick = { showSortSubmenu = !showSortSubmenu },
                            leadingIcon = {
                                Icon(Icons.AutoMirrored.Outlined.Sort, contentDescription = null)
                            },
                            modifier = Modifier.testTag("cleaner_menu_sort")
                        )
                        if (showSortSubmenu) {
                            CleanDetailSort.entries.forEach { option ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = if (option == sortOption) "✓ ${option.label}" else option.label,
                                            fontWeight = if (option == sortOption) FontWeight.SemiBold else FontWeight.Normal,
                                            color = if (option == sortOption) CleanPalette.accent() else MaterialTheme.colorScheme.onSurface
                                        )
                                    },
                                    onClick = {
                                        showOverflowMenu = false
                                        showSortSubmenu = false
                                        onSortChange(option)
                                    },
                                    modifier = Modifier
                                        .padding(start = 12.dp)
                                        .testTag("cleaner_sort_${option.name.lowercase()}")
                                )
                            }
                        }
                        DropdownMenuItem(
                            text = { Text("Refresh") },
                            onClick = {
                                showOverflowMenu = false
                                showSortSubmenu = false
                                onRescan()
                            },
                            leadingIcon = {
                                Icon(Icons.Outlined.Refresh, contentDescription = null)
                            },
                            modifier = Modifier.testTag("cleaner_menu_refresh")
                        )
                        DropdownMenuItem(
                            text = { Text("Filters") },
                            onClick = {
                                showOverflowMenu = false
                                showSortSubmenu = false
                                showFilterDialog = true
                            },
                            modifier = Modifier.testTag("cleaner_menu_filters")
                        )
                    }
                }
            }

            // Selection controls (filters moved to 3-dot menu -> Filters dialog)
            CleanerControlsStrip(
                category = category,
                state = state,
                selectedCount = selectedPaths.size,
                hasItems = when (category) {
                    CleanCategoryType.LARGE_FILES -> (largeFilesPaging?.itemCount ?: 0) > 0
                    CleanCategoryType.DUPLICATES -> state.duplicateGroups.isNotEmpty()
                    else -> sortedDirectItems.isNotEmpty()
                },
                onSelectExtrasDuplicates = {
                    val extras = CleanScanRules.selectExtraDuplicatePaths(
                        groups = state.duplicateGroups,
                        keepRule = state.duplicateKeepRule,
                        keepFolderPath = state.duplicateKeepFolderPath
                    )
                    onReplaceSelectedPaths(extras)
                },
                onToggleSelectAll = {
                    if (selectedPaths.isNotEmpty()) {
                        onReplaceSelectedPaths(emptySet())
                    } else if (category == CleanCategoryType.LARGE_FILES) {
                        onSelectAllLarge()
                    } else {
                        onSelectAllNonLarge()
                    }
                }
            )

            // Main Content
            val bottomContentPadding = if (selectedPaths.isNotEmpty()) 92.dp else 18.dp
            when (category) {
                CleanCategoryType.LARGE_FILES -> {
                    val paging = largeFilesPaging
                    if (paging == null) {
                        CleanerEmptyStateView(animationsEnabled = animationsEnabled)
                    } else {
                        val isRefreshing = paging.loadState.refresh is LoadState.Loading && paging.itemCount == 0
                        if (!isRefreshing && paging.itemCount == 0 && summary?.isScanning != true) {
                            CleanerEmptyStateView(animationsEnabled = animationsEnabled)
                        } else {
                            LazyColumn(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                                contentPadding = PaddingValues(
                                    start = 16.dp,
                                    end = 16.dp,
                                    top = 6.dp,
                                    bottom = bottomContentPadding
                                ),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(
                                    count = paging.itemCount,
                                    key = paging.itemKey { it.path }
                                ) { idx ->
                                    val entry = paging[idx] ?: return@items
                                    val candidate = CleanCandidateItem(
                                        id = entry.id,
                                        name = entry.name,
                                        path = entry.path,
                                        sizeBytes = entry.size,
                                        lastModifiedMs = entry.dateModified,
                                        mimeType = entry.artist.takeIf { it.isNotBlank() },
                                        contentUri = entry.contentUri,
                                        category = CleanCategoryType.LARGE_FILES,
                                        extraLabel = entry.folderPath.substringAfterLast('/', "Storage")
                                    )
                                    CleanerCandidateRow(
                                        item = candidate,
                                        selected = candidate.path in selectedPaths,
                                        onToggleSelect = { onToggleSelectPath(candidate.path) },
                                        onOpen = { onOpenFile(File(candidate.path)) },
                                        onProperties = { onShowProperties(File(candidate.path)) },
                                        onIgnore = { onIgnoreItem(candidate) }
                                    )
                                }
                            }
                        }
                    }
                }

                CleanCategoryType.DUPLICATES -> {
                    if (state.duplicateGroups.isEmpty() && summary?.isScanning != true) {
                        CleanerEmptyStateView(animationsEnabled = animationsEnabled)
                    } else {
                        DuplicateGroupsList(
                            groups = state.duplicateGroups,
                            selectedPaths = selectedPaths,
                            bottomPadding = bottomContentPadding,
                            onToggleSelect = onToggleSelectPath,
                            onOpenFile = onOpenFile,
                            onShowProperties = onShowProperties,
                            onIgnoreItem = onIgnoreItem,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                        )
                    }
                }

                CleanCategoryType.JUNK_AND_EMPTY -> {
                    if (junkByGroup.isEmpty() && summary?.isScanning != true) {
                        CleanerEmptyStateView(animationsEnabled = animationsEnabled)
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            contentPadding = PaddingValues(
                                start = 16.dp,
                                end = 16.dp,
                                top = 6.dp,
                                bottom = bottomContentPadding
                            ),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            junkByGroup.forEach { (grp, grpItems) ->
                                val isExpanded = expandedJunkGroups[grp] != false
                                val grpPaths = grpItems.map { it.path }
                                val allGroupSelected = grpPaths.isNotEmpty() && grpPaths.all { it in selectedPaths }
                                item(key = "hdr_${grp.name}") {
                                    Surface(
                                        shape = RoundedCornerShape(14.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { expandedJunkGroups[grp] = !isExpanded }
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 12.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Checkbox(
                                                checked = allGroupSelected,
                                                onCheckedChange = { checked ->
                                                    val next = selectedPaths.toMutableSet()
                                                    if (checked) next.addAll(grpPaths) else next.removeAll(grpPaths.toSet())
                                                    onReplaceSelectedPaths(next)
                                                }
                                            )
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = "${grp.title} (${grpItems.size})",
                                                    fontSize = 14.sp,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                                Text(
                                                    text = "${grp.description} · ${formatFileSize(grpItems.sumOf { it.sizeBytes })}",
                                                    fontSize = 11.5.sp,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            Icon(
                                                imageVector = if (isExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                                contentDescription = if (isExpanded) "Collapse group" else "Expand group"
                                            )
                                        }
                                    }
                                }
                                if (isExpanded) {
                                    items(grpItems, key = { it.path }) { item ->
                                        CleanerCandidateRow(
                                            item = item,
                                            selected = item.path in selectedPaths,
                                            onToggleSelect = { onToggleSelectPath(item.path) },
                                            onOpen = {
                                                if (!item.isDirectory) onOpenFile(File(item.path))
                                            },
                                            onProperties = { onShowProperties(File(item.path)) },
                                            onIgnore = { onIgnoreItem(item) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                CleanCategoryType.OLD_DOWNLOADS,
                CleanCategoryType.INSTALLED_APKS,
                CleanCategoryType.SCREENSHOTS_AND_WHATSAPP -> {
                    if (sortedDirectItems.isEmpty() && summary?.isScanning != true) {
                        CleanerEmptyStateView(animationsEnabled = animationsEnabled)
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            contentPadding = PaddingValues(
                                start = 16.dp,
                                end = 16.dp,
                                top = 6.dp,
                                bottom = bottomContentPadding
                            ),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(sortedDirectItems, key = { it.path }) { item ->
                                CleanerCandidateRow(
                                    item = item,
                                    selected = item.path in selectedPaths,
                                    onToggleSelect = { onToggleSelectPath(item.path) },
                                    onOpen = { onOpenFile(File(item.path)) },
                                    onProperties = { onShowProperties(File(item.path)) },
                                    onIgnore = { onIgnoreItem(item) }
                                )
                            }
                        }
                    }
                }
            }
        }

        // Sticky animated bottom action bar
        AnimatedVisibility(
            visible = selectedPaths.isNotEmpty(),
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
        ) {
            Surface(
                tonalElevation = 4.dp,
                shadowElevation = 8.dp,
                shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${selectedPaths.size} selected",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "${formatFileSize(selectedTotalBytes)} will move to Trash",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.66f)
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Button(
                        onClick = { showTrashConfirm = true },
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = CleanPalette.danger(),
                            contentColor = Color.White
                        ),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("clean_move_to_trash_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.DeleteOutline,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Move to Trash", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }

    if (showTrashConfirm) {
        AlertDialog(
            onDismissRequest = { showTrashConfirm = false },
            title = { Text("Move ${selectedPaths.size} item(s) to Trash?") },
            text = {
                Text(
                    "Selected items (${formatFileSize(selectedTotalBytes)}) will stay in Trash for 30 days before permanent deletion. You can undo right away or restore them anytime."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showTrashConfirm = false
                        val targets = selectedPaths.map { File(it) }
                        onMoveSelectedToTrash(targets, selectedTotalBytes)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CleanPalette.danger(),
                        contentColor = Color.White
                    ),
                    modifier = Modifier.testTag("clean_trash_confirm_button")
                ) {
                    Text("Move to Trash")
                }
            },
            dismissButton = {
                TextButton(onClick = { showTrashConfirm = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showFilterDialog) {
        CleanerFilterDialog(
            category = category,
            state = state,
            onDismiss = { showFilterDialog = false },
            onLargeFiltersChange = { mb, filter ->
                onLargeFiltersChange(mb, filter)
            },
            onOldDownloadsDaysChange = { days ->
                onOldDownloadsDaysChange(days)
            },
            onMediaCleanupDaysChange = { days ->
                onMediaCleanupDaysChange(days)
            },
            onDuplicateKeepRuleClick = { rule ->
                if (rule == DuplicateKeepRule.IN_FOLDER) {
                    showFilterDialog = false
                    showKeepFolderDialog = true
                } else {
                    onDuplicateKeepRuleChange(rule, state.duplicateKeepFolderPath)
                }
            },
            onSelectExtrasDuplicates = {
                val extras = CleanScanRules.selectExtraDuplicatePaths(
                    groups = state.duplicateGroups,
                    keepRule = state.duplicateKeepRule,
                    keepFolderPath = state.duplicateKeepFolderPath
                )
                onReplaceSelectedPaths(extras)
            }
        )
    }

    if (showKeepFolderDialog) {
        var folderInput by rememberSaveable { mutableStateOf(state.duplicateKeepFolderPath) }
        AlertDialog(
            onDismissRequest = { showKeepFolderDialog = false },
            title = { Text("Prefer copies in folder") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Enter the folder path whose copy should be marked Original when available:",
                        fontSize = 13.sp
                    )
                    OutlinedTextField(
                        value = folderInput,
                        onValueChange = { folderInput = it },
                        singleLine = true,
                        label = { Text("Folder path") },
                        placeholder = { Text("/storage/emulated/0/DCIM") }
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showKeepFolderDialog = false
                        onDuplicateKeepRuleChange(DuplicateKeepRule.IN_FOLDER, folderInput.trim())
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CleanPalette.accent(), contentColor = Color.White)
                ) {
                    Text("Apply")
                }
            },
            dismissButton = {
                TextButton(onClick = { showKeepFolderDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun CleanerControlsStrip(
    category: CleanCategoryType,
    state: CleanEngineUiState,
    selectedCount: Int,
    hasItems: Boolean,
    onSelectExtrasDuplicates: () -> Unit,
    onToggleSelectAll: () -> Unit
) {
    // Inline filters removed from main screen to reduce clutter.
    // Filters are available via the 3-dot menu -> Filters dialog.
    if (!hasItems && category != CleanCategoryType.DUPLICATES) return

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (category == CleanCategoryType.DUPLICATES && hasItems) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilledTonalButton(
                    onClick = onSelectExtrasDuplicates,
                    modifier = Modifier
                        .heightIn(min = 40.dp)
                        .testTag("clean_select_extras_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.AutoAwesome,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Select extras")
                }
            }
        }

        if (hasItems) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (selectedCount > 0) "$selectedCount selected" else "Tap checkbox to select",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                TextButton(
                    onClick = onToggleSelectAll,
                    modifier = Modifier.testTag("clean_select_all_toggle")
                ) {
                    Text(if (selectedCount > 0) "Clear selection" else "Select all")
                }
            }
        }
    }
}

@Composable
private fun CleanerFilterDialog(
    category: CleanCategoryType,
    state: CleanEngineUiState,
    onDismiss: () -> Unit,
    onLargeFiltersChange: (Int, LargeFileTypeFilter) -> Unit,
    onOldDownloadsDaysChange: (Int) -> Unit,
    onMediaCleanupDaysChange: (Int) -> Unit,
    onDuplicateKeepRuleClick: (DuplicateKeepRule) -> Unit,
    onSelectExtrasDuplicates: () -> Unit
) {
    val hasFilters = when (category) {
        CleanCategoryType.LARGE_FILES,
        CleanCategoryType.DUPLICATES,
        CleanCategoryType.OLD_DOWNLOADS,
        CleanCategoryType.SCREENSHOTS_AND_WHATSAPP -> true
        else -> false
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Filters") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (!hasFilters) {
                    Text(
                        text = "No filters available for this cleaner.",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                when (category) {
                    CleanCategoryType.LARGE_FILES -> {
                        Text(
                            text = "Minimum size",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(20, 50, 100, 500).forEach { mb ->
                                FilterChip(
                                    selected = state.largeThresholdMb == mb,
                                    onClick = { onLargeFiltersChange(mb, state.largeTypeFilter) },
                                    label = { Text(">= $mb MB") }
                                )
                            }
                        }
                        Text(
                            text = "File type",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            LargeFileTypeFilter.entries.forEach { filter ->
                                FilterChip(
                                    selected = state.largeTypeFilter == filter,
                                    onClick = { onLargeFiltersChange(state.largeThresholdMb, filter) },
                                    label = { Text(filter.label) }
                                )
                            }
                        }
                    }

                    CleanCategoryType.DUPLICATES -> {
                        Text(
                            text = "Keep rule",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            DuplicateKeepRule.entries.forEach { rule ->
                                FilterChip(
                                    selected = state.duplicateKeepRule == rule,
                                    onClick = { onDuplicateKeepRuleClick(rule) },
                                    label = { Text("Keep ${rule.label}") }
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(2.dp))
                        FilledTonalButton(
                            onClick = {
                                onSelectExtrasDuplicates()
                                onDismiss()
                            },
                            modifier = Modifier
                                .heightIn(min = 44.dp)
                                .testTag("clean_filter_select_extras_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.AutoAwesome,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Select extras")
                        }
                        Text(
                            text = "Selects duplicate copies for cleanup while keeping the original based on the rule above.",
                            fontSize = 11.5.sp,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.66f)
                        )
                    }

                    CleanCategoryType.OLD_DOWNLOADS -> {
                        Text(
                            text = "Age",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(30, 60, 90, 180).forEach { days ->
                                FilterChip(
                                    selected = state.oldDownloadsDays == days,
                                    onClick = { onOldDownloadsDaysChange(days) },
                                    label = { Text("${days}d+") }
                                )
                            }
                        }
                    }

                    CleanCategoryType.SCREENSHOTS_AND_WHATSAPP -> {
                        Text(
                            text = "Age",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(30, 90).forEach { days ->
                                FilterChip(
                                    selected = state.mediaCleanupDays == days,
                                    onClick = { onMediaCleanupDaysChange(days) },
                                    label = { Text("Older than ${days}d") }
                                )
                            }
                        }
                    }

                    else -> Unit
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        }
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DuplicateGroupsList(
    groups: List<DuplicateGroup>,
    selectedPaths: Set<String>,
    bottomPadding: androidx.compose.ui.unit.Dp,
    onToggleSelect: (String) -> Unit,
    onOpenFile: (File) -> Unit,
    onShowProperties: (File) -> Unit,
    onIgnoreItem: (CleanCandidateItem) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = bottomPadding),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        groups.forEach { group ->
            stickyHeader(key = "dup_hdr_${group.groupId}") {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
                    border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${group.items.size} exact copies · ${formatFileSize(group.sizeBytes)} each",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Save ${formatFileSize(group.reclaimableBytes)}",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = CleanPalette.success()
                        )
                    }
                }
            }

            items(group.items, key = { "${group.groupId}|${it.path}" }) { item ->
                CleanerCandidateRow(
                    item = item,
                    selected = item.path in selectedPaths,
                    badgeText = if (item.isOriginalInGroup) "Original" else null,
                    onToggleSelect = { onToggleSelect(item.path) },
                    onOpen = { onOpenFile(File(item.path)) },
                    onProperties = { onShowProperties(File(item.path)) },
                    onIgnore = { onIgnoreItem(item) }
                )
            }
        }
    }
}

@Composable
private fun CleanerCandidateRow(
    item: CleanCandidateItem,
    selected: Boolean,
    onToggleSelect: () -> Unit,
    onOpen: () -> Unit,
    onProperties: () -> Unit,
    onIgnore: () -> Unit,
    badgeText: String? = null
) {
    val isDark = MaterialTheme.colorScheme.background == ClaudeOnyx
    val sageColor = if (isDark) Color(0xFF56C288) else Color(0xFF2E7D5B)
    val secondaryColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.66f)
    var showMenu by remember { mutableStateOf(false) }
    val dateFormatter = remember { DateFormat.getDateInstance(DateFormat.MEDIUM) }
    val dateLabel = remember(item.lastModifiedMs) {
        if (item.lastModifiedMs > 0L) dateFormatter.format(Date(item.lastModifiedMs)) else ""
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (selected) {
            CleanPalette.accentSoft().copy(alpha = 0.55f)
        } else {
            MaterialTheme.colorScheme.surface
        },
        border = BorderStroke(
            width = if (selected) 1.4.dp else 1.dp,
            color = if (selected) {
                CleanPalette.accent()
            } else {
                MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
            }
        ),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 66.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onOpen)
            .testTag("clean_item_row")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 6.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onToggleSelect,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("clean_item_checkbox")
            ) {
                Icon(
                    imageVector = if (selected) Icons.Filled.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                    contentDescription = if (selected) "Deselect ${item.name}" else "Select ${item.name}",
                    tint = if (selected) CleanPalette.accent() else secondaryColor
                )
            }

            CandidateThumbnail(item = item)

            Spacer(modifier = Modifier.width(10.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = item.name,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (!badgeText.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = sageColor.copy(alpha = 0.16f),
                            border = BorderStroke(0.6.dp, sageColor.copy(alpha = 0.30f))
                        ) {
                            Text(
                                text = badgeText,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = sageColor,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                val metaText = buildString {
                    append(formatFileSize(item.sizeBytes))
                    if (dateLabel.isNotBlank()) {
                        append(" · ")
                        append(dateLabel)
                    }
                    if (item.extraLabel.isNotBlank()) {
                        append(" · ")
                        append(item.extraLabel)
                    }
                }
                Text(
                    text = metaText,
                    fontSize = 11.5.sp,
                    color = secondaryColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = item.parentFolderPath,
                    fontSize = 11.sp,
                    color = secondaryColor.copy(alpha = 0.78f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Box {
                IconButton(
                    onClick = { showMenu = true },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("clean_item_menu")
                ) {
                    Icon(
                        imageVector = Icons.Filled.MoreVert,
                        contentDescription = "More actions for ${item.name}"
                    )
                }
                DropdownMenu(
                    expanded = showMenu,
                    onDismissRequest = { showMenu = false }
                ) {
                    if (!item.isDirectory) {
                        DropdownMenuItem(
                            text = { Text("Open") },
                            onClick = {
                                showMenu = false
                                onOpen()
                            }
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("Properties") },
                        onClick = {
                            showMenu = false
                            onProperties()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Don't suggest again") },
                        onClick = {
                            showMenu = false
                            onIgnore()
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun CandidateThumbnail(item: CleanCandidateItem) {
    val ext = item.name.substringAfterLast('.', "").lowercase(Locale.US)
    val isMedia = ext in setOf("jpg", "jpeg", "png", "webp", "gif", "heic", "mp4", "mkv", "mov", "3gp", "webm")
    if (isMedia && !item.isDirectory) {
        val model: Any = item.contentUri?.takeIf { it.isNotBlank() }?.let(Uri::parse) ?: File(item.path)
        AsyncImage(
            model = model,
            contentDescription = item.name,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(42.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
        )
    } else {
        val icon = when {
            item.isDirectory -> Icons.Outlined.Folder
            item.category == CleanCategoryType.INSTALLED_APKS || ext == "apk" -> Icons.Outlined.Android
            else -> Icons.Outlined.Description
        }
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = item.name,
                tint = CleanPalette.accent(),
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

@Composable
private fun CleanerEmptyStateView(animationsEnabled: Boolean) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        CleanAllClearCelebrationIllustration(
            animationsEnabled = animationsEnabled,
            size = 104.dp
        )
        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = "All clear here!",
            fontFamily = FontFamily.Serif,
            fontSize = 19.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "No cleanable items match this filter.",
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.66f)
        )
    }
}

private fun sortCleanCandidates(
    items: List<CleanCandidateItem>,
    sort: CleanDetailSort
): List<CleanCandidateItem> = when (sort) {
    CleanDetailSort.SIZE_DESC -> items.sortedWith(compareByDescending<CleanCandidateItem> { it.sizeBytes }.thenBy { it.name.lowercase(Locale.US) })
    CleanDetailSort.DATE_ASC -> items.sortedWith(compareBy<CleanCandidateItem> { it.lastModifiedMs }.thenBy { it.name.lowercase(Locale.US) })
    CleanDetailSort.DATE_DESC -> items.sortedWith(compareByDescending<CleanCandidateItem> { it.lastModifiedMs }.thenBy { it.name.lowercase(Locale.US) })
    CleanDetailSort.NAME_ASC -> items.sortedBy { it.name.lowercase(Locale.US) }
}
