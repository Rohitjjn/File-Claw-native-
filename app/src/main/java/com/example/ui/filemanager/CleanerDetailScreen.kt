package com.example.ui.filemanager

import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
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
import androidx.compose.ui.graphics.graphicsLayer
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
    modifier: Modifier = Modifier,
    is3dAnimationsEnabled: Boolean = true
) {
    val cleanColors = rememberCleanColors()
    val animationsEnabled = rememberCleanAnimationsEnabled()
    val summary = state.summaries[category]

    var showOverflowMenu by remember { mutableStateOf(false) }
    var sortExpanded by remember { mutableStateOf(false) }
    var showFiltersDialog by remember { mutableStateOf(false) }
    var showTrashConfirm by remember { mutableStateOf(false) }
    var showKeepFolderDialog by remember { mutableStateOf(false) }

    val hasCategoryFilters = remember(category) {
        category == CleanCategoryType.LARGE_FILES ||
            category == CleanCategoryType.DUPLICATES ||
            category == CleanCategoryType.OLD_DOWNLOADS ||
            category == CleanCategoryType.SCREENSHOTS_AND_WHATSAPP
    }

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

    val hasItems = when (category) {
        CleanCategoryType.LARGE_FILES -> (largeFilesPaging?.itemCount ?: 0) > 0
        CleanCategoryType.DUPLICATES -> state.duplicateGroups.isNotEmpty()
        else -> sortedDirectItems.isNotEmpty()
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

    fun toggleSelectAllAction() {
        if (selectedPaths.isNotEmpty()) {
            onReplaceSelectedPaths(emptySet())
        } else if (category == CleanCategoryType.LARGE_FILES) {
            onSelectAllLarge()
        } else {
            onSelectAllNonLarge()
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(cleanColors.background)
            .widthIn(max = 680.dp)
            .navigationBarsPadding()
            .testTag("cleaner_detail_screen")
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top bar with single 3-dot overflow menu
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
                        contentDescription = "Back",
                        tint = cleanColors.textPrimary
                    )
                }
                CleanCategoryIllustration(
                    category = category,
                    selectedCount = selectedPaths.size,
                    animationsEnabled = animationsEnabled,
                    size = 40.dp
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = category.title,
                        fontFamily = FontFamily.Serif,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = cleanColors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${summary?.itemCount ?: 0} items · ${formatFileSize(summary?.totalBytes ?: 0L)}",
                        fontSize = 12.sp,
                        color = cleanColors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Box {
                    IconButton(
                        onClick = {
                            sortExpanded = false
                            showOverflowMenu = true
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("cleaner_detail_more")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.MoreVert,
                            contentDescription = "Cleaner options",
                            tint = cleanColors.textPrimary
                        )
                    }
                    DropdownMenu(
                        expanded = showOverflowMenu,
                        onDismissRequest = {
                            showOverflowMenu = false
                            sortExpanded = false
                        },
                        modifier = Modifier.background(cleanColors.cardSurface)
                    ) {
                        val chevronDeg by animateFloatAsState(
                            targetValue = if (sortExpanded) 180f else 0f,
                            label = "clean_sort_chevron"
                        )
                        DropdownMenuItem(
                            text = {
                                Column {
                                    Text(
                                        text = "Sort by",
                                        fontWeight = FontWeight.SemiBold,
                                        color = cleanColors.textPrimary
                                    )
                                    Text(
                                        text = sortOption.label,
                                        fontSize = 11.sp,
                                        color = cleanColors.accentBlue
                                    )
                                }
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.Sort,
                                    contentDescription = null,
                                    tint = cleanColors.textPrimary,
                                    modifier = Modifier.size(20.dp)
                                )
                            },
                            trailingIcon = {
                                Icon(
                                    imageVector = Icons.Default.KeyboardArrowDown,
                                    contentDescription = if (sortExpanded) "Collapse sort options" else "Expand sort options",
                                    tint = cleanColors.textSecondary,
                                    modifier = Modifier
                                        .size(20.dp)
                                        .graphicsLayer { rotationZ = chevronDeg }
                                )
                            },
                            onClick = { sortExpanded = !sortExpanded },
                            modifier = Modifier.testTag("cleaner_menu_sort_by")
                        )

                        AnimatedVisibility(
                            visible = sortExpanded,
                            enter = expandVertically() + fadeIn(),
                            exit = shrinkVertically() + fadeOut()
                        ) {
                            Column {
                                CleanDetailSort.entries.forEach { option ->
                                    val selectedSort = option == sortOption
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = option.label,
                                                fontSize = 13.5.sp,
                                                fontWeight = if (selectedSort) FontWeight.SemiBold else FontWeight.Normal,
                                                color = if (selectedSort) cleanColors.accentBlue else cleanColors.textPrimary,
                                                modifier = Modifier.padding(start = 12.dp)
                                            )
                                        },
                                        trailingIcon = {
                                            if (selectedSort) {
                                                Icon(
                                                    imageVector = Icons.Default.Check,
                                                    contentDescription = "Selected",
                                                    tint = cleanColors.accentBlue,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        },
                                        onClick = {
                                            sortExpanded = false
                                            showOverflowMenu = false
                                            onSortChange(option)
                                        }
                                    )
                                }
                            }
                        }

                        if (hasCategoryFilters) {
                            DropdownMenuItem(
                                text = { Text("Filters", color = cleanColors.textPrimary, fontWeight = FontWeight.Medium) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Outlined.Tune,
                                        contentDescription = null,
                                        tint = cleanColors.textPrimary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                },
                                onClick = {
                                    showOverflowMenu = false
                                    sortExpanded = false
                                    showFiltersDialog = true
                                },
                                modifier = Modifier.testTag("cleaner_menu_filters")
                            )
                        }

                        if (hasItems) {
                            val clearMode = selectedPaths.isNotEmpty()
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = if (clearMode) "Clear selection" else "Select all",
                                        color = cleanColors.textPrimary,
                                        fontWeight = FontWeight.Medium
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = if (clearMode) Icons.Outlined.CheckBoxOutlineBlank else Icons.Outlined.SelectAll,
                                        contentDescription = null,
                                        tint = cleanColors.textPrimary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                },
                                onClick = {
                                    showOverflowMenu = false
                                    sortExpanded = false
                                    toggleSelectAllAction()
                                },
                                modifier = Modifier.testTag("cleaner_menu_select_all")
                            )
                        }

                        HorizontalDivider(
                            color = cleanColors.border,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                        )

                        DropdownMenuItem(
                            text = { Text("Refresh", color = cleanColors.textPrimary, fontWeight = FontWeight.Medium) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Outlined.Refresh,
                                    contentDescription = null,
                                    tint = cleanColors.accentBlue,
                                    modifier = Modifier.size(20.dp)
                                )
                            },
                            onClick = {
                                showOverflowMenu = false
                                sortExpanded = false
                                onRescan()
                            },
                            modifier = Modifier.testTag("cleaner_menu_refresh")
                        )
                    }
                }
            }

            // Compact 1-row action / filter summary strip
            CleanerQuickActionBar(
                category = category,
                state = state,
                colors = cleanColors,
                selectedCount = selectedPaths.size,
                hasItems = hasItems,
                hasCategoryFilters = hasCategoryFilters,
                onOpenFilters = { showFiltersDialog = true },
                onSelectExtrasDuplicates = {
                    val extras = CleanScanRules.selectExtraDuplicatePaths(
                        groups = state.duplicateGroups,
                        keepRule = state.duplicateKeepRule,
                        keepFolderPath = state.duplicateKeepFolderPath
                    )
                    onReplaceSelectedPaths(extras)
                },
                onToggleSelectAll = ::toggleSelectAllAction
            )

            // Main Content
            val bottomContentPadding = if (selectedPaths.isNotEmpty()) 96.dp else 18.dp
            when (category) {
                CleanCategoryType.LARGE_FILES -> {
                    val paging = largeFilesPaging
                    if (paging == null) {
                        CleanerEmptyStateView(
                            animationsEnabled = animationsEnabled,
                            is3dAnimationsEnabled = is3dAnimationsEnabled,
                            colors = cleanColors
                        )
                    } else {
                        val isRefreshing = paging.loadState.refresh is LoadState.Loading && paging.itemCount == 0
                        if (!isRefreshing && paging.itemCount == 0 && summary?.isScanning != true) {
                            CleanerEmptyStateView(
                                animationsEnabled = animationsEnabled,
                                is3dAnimationsEnabled = is3dAnimationsEnabled,
                                colors = cleanColors
                            )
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
                                        colors = cleanColors,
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
                        CleanerEmptyStateView(
                            animationsEnabled = animationsEnabled,
                            is3dAnimationsEnabled = is3dAnimationsEnabled,
                            colors = cleanColors
                        )
                    } else {
                        DuplicateGroupsList(
                            groups = state.duplicateGroups,
                            selectedPaths = selectedPaths,
                            colors = cleanColors,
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
                        CleanerEmptyStateView(
                            animationsEnabled = animationsEnabled,
                            is3dAnimationsEnabled = is3dAnimationsEnabled,
                            colors = cleanColors
                        )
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
                                        color = cleanColors.subtleSurface,
                                        border = BorderStroke(1.dp, cleanColors.border),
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
                                                },
                                                colors = CheckboxDefaults.colors(
                                                    checkedColor = cleanColors.accentBlue,
                                                    uncheckedColor = cleanColors.textSecondary,
                                                    checkmarkColor = Color.White
                                                )
                                            )
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = "${grp.title} (${grpItems.size})",
                                                    fontSize = 14.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = cleanColors.textPrimary
                                                )
                                                Text(
                                                    text = "${grp.description} · ${formatFileSize(grpItems.sumOf { it.sizeBytes })}",
                                                    fontSize = 11.5.sp,
                                                    color = cleanColors.textSecondary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            Icon(
                                                imageVector = if (isExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                                contentDescription = if (isExpanded) "Collapse group" else "Expand group",
                                                tint = cleanColors.textSecondary
                                            )
                                        }
                                    }
                                }
                                if (isExpanded) {
                                    items(grpItems, key = { it.path }) { item ->
                                        CleanerCandidateRow(
                                            item = item,
                                            selected = item.path in selectedPaths,
                                            colors = cleanColors,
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
                        CleanerEmptyStateView(
                            animationsEnabled = animationsEnabled,
                            is3dAnimationsEnabled = is3dAnimationsEnabled,
                            colors = cleanColors
                        )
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
                                    colors = cleanColors,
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
                color = cleanColors.cardSurface,
                border = BorderStroke(1.dp, cleanColors.border),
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
                            color = cleanColors.textPrimary
                        )
                        Text(
                            text = "${formatFileSize(selectedTotalBytes)} will move to Trash",
                            fontSize = 12.sp,
                            color = cleanColors.textSecondary
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Button(
                        onClick = { showTrashConfirm = true },
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = cleanColors.accentRed,
                            contentColor = Color.White
                        ),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("clean_move_to_trash_button")
                    ) {
                        CleanAnimatedTrashLidIcon(
                            isArmed = selectedPaths.isNotEmpty(),
                            animationsEnabled = animationsEnabled,
                            tint = Color.White
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Move to Trash · ${formatFileSize(selectedTotalBytes)}",
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }

    if (showFiltersDialog && hasCategoryFilters) {
        CleanerFiltersDialog(
            category = category,
            state = state,
            colors = cleanColors,
            onDismiss = { showFiltersDialog = false },
            onLargeFiltersChange = onLargeFiltersChange,
            onOldDownloadsDaysChange = onOldDownloadsDaysChange,
            onMediaCleanupDaysChange = onMediaCleanupDaysChange,
            onDuplicateKeepRuleClick = { rule ->
                if (rule == DuplicateKeepRule.IN_FOLDER) {
                    showFiltersDialog = false
                    showKeepFolderDialog = true
                } else {
                    onDuplicateKeepRuleChange(rule, state.duplicateKeepFolderPath)
                }
            }
        )
    }

    if (showTrashConfirm) {
        AlertDialog(
            onDismissRequest = { showTrashConfirm = false },
            containerColor = cleanColors.cardSurface,
            titleContentColor = cleanColors.textPrimary,
            textContentColor = cleanColors.textSecondary,
            title = { Text("Move ${selectedPaths.size} item(s) to Trash?", fontWeight = FontWeight.SemiBold) },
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
                        containerColor = cleanColors.accentRed,
                        contentColor = Color.White
                    ),
                    modifier = Modifier.testTag("clean_trash_confirm_button")
                ) {
                    Text("Move to Trash", fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showTrashConfirm = false },
                    colors = ButtonDefaults.textButtonColors(contentColor = cleanColors.textSecondary)
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showKeepFolderDialog) {
        var folderInput by rememberSaveable { mutableStateOf(state.duplicateKeepFolderPath) }
        AlertDialog(
            onDismissRequest = { showKeepFolderDialog = false },
            containerColor = cleanColors.cardSurface,
            titleContentColor = cleanColors.textPrimary,
            textContentColor = cleanColors.textSecondary,
            title = { Text("Prefer copies in folder", fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Enter the folder path whose copy should be marked Original when available:",
                        fontSize = 13.sp,
                        color = cleanColors.textSecondary
                    )
                    OutlinedTextField(
                        value = folderInput,
                        onValueChange = { folderInput = it },
                        singleLine = true,
                        label = { Text("Folder path") },
                        placeholder = { Text("/storage/emulated/0/DCIM") },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = cleanColors.accentBlue,
                            focusedLabelColor = cleanColors.accentBlue,
                            cursorColor = cleanColors.accentBlue,
                            focusedTextColor = cleanColors.textPrimary,
                            unfocusedTextColor = cleanColors.textPrimary
                        )
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showKeepFolderDialog = false
                        onDuplicateKeepRuleChange(DuplicateKeepRule.IN_FOLDER, folderInput.trim())
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = cleanColors.accentBlue,
                        contentColor = Color.White
                    )
                ) {
                    Text("Apply", fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showKeepFolderDialog = false },
                    colors = ButtonDefaults.textButtonColors(contentColor = cleanColors.textSecondary)
                ) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun CleanerQuickActionBar(
    category: CleanCategoryType,
    state: CleanEngineUiState,
    colors: CleanColors,
    selectedCount: Int,
    hasItems: Boolean,
    hasCategoryFilters: Boolean,
    onOpenFilters: () -> Unit,
    onSelectExtrasDuplicates: () -> Unit,
    onToggleSelectAll: () -> Unit
) {
    val activeFilterSummary = when (category) {
        CleanCategoryType.LARGE_FILES -> "≥ ${state.largeThresholdMb} MB · ${state.largeTypeFilter.label}"
        CleanCategoryType.DUPLICATES -> "Keep ${state.duplicateKeepRule.label}"
        CleanCategoryType.OLD_DOWNLOADS -> "${state.oldDownloadsDays}d+ old"
        CleanCategoryType.SCREENSHOTS_AND_WHATSAPP -> "Older than ${state.mediaCleanupDays}d"
        else -> null
    }

    if (!hasCategoryFilters && !hasItems) return

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (activeFilterSummary != null) {
            Surface(
                onClick = onOpenFilters,
                shape = RoundedCornerShape(999.dp),
                color = colors.subtleSurface,
                border = BorderStroke(1.dp, colors.border),
                modifier = Modifier.testTag("clean_active_filter_pill")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Tune,
                        contentDescription = "Open filters",
                        tint = colors.accentBlue,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = activeFilterSummary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        } else {
            Text(
                text = if (selectedCount > 0) "$selectedCount selected" else "Tap checkbox to select",
                fontSize = 12.sp,
                color = colors.textSecondary
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (category == CleanCategoryType.DUPLICATES && hasItems) {
                Surface(
                    onClick = onSelectExtrasDuplicates,
                    shape = RoundedCornerShape(999.dp),
                    color = colors.accentBlueContainer,
                    border = BorderStroke(1.dp, colors.accentBlueBorder),
                    modifier = Modifier.testTag("clean_select_extras_button")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.AutoAwesome,
                            contentDescription = null,
                            tint = colors.accentBlue,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = "Select extras",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.accentBlue
                        )
                    }
                }
            }

            if (hasItems) {
                TextButton(
                    onClick = onToggleSelectAll,
                    colors = ButtonDefaults.textButtonColors(contentColor = colors.accentBlue),
                    modifier = Modifier.testTag("clean_select_all_toggle")
                ) {
                    Text(
                        text = if (selectedCount > 0) "Clear" else "Select all",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CleanerFiltersDialog(
    category: CleanCategoryType,
    state: CleanEngineUiState,
    colors: CleanColors,
    onDismiss: () -> Unit,
    onLargeFiltersChange: (Int, LargeFileTypeFilter) -> Unit,
    onOldDownloadsDaysChange: (Int) -> Unit,
    onMediaCleanupDaysChange: (Int) -> Unit,
    onDuplicateKeepRuleClick: (DuplicateKeepRule) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.cardSurface,
        titleContentColor = colors.textPrimary,
        textContentColor = colors.textSecondary,
        title = { Text("${category.title} filters", fontWeight = FontWeight.SemiBold) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                when (category) {
                    CleanCategoryType.LARGE_FILES -> {
                        Text(
                            text = "Minimum file size",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.textPrimary
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(20, 50, 100, 500).forEach { mb ->
                                CleanFilterOptionPill(
                                    label = "≥ $mb MB",
                                    selected = state.largeThresholdMb == mb,
                                    colors = colors,
                                    onClick = { onLargeFiltersChange(mb, state.largeTypeFilter) }
                                )
                            }
                        }

                        Text(
                            text = "File type",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.textPrimary
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            LargeFileTypeFilter.entries.forEach { filter ->
                                CleanFilterOptionPill(
                                    label = filter.label,
                                    selected = state.largeTypeFilter == filter,
                                    colors = colors,
                                    onClick = { onLargeFiltersChange(state.largeThresholdMb, filter) }
                                )
                            }
                        }
                    }

                    CleanCategoryType.DUPLICATES -> {
                        Text(
                            text = "Original copy preference",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.textPrimary
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            DuplicateKeepRule.entries.forEach { rule ->
                                CleanFilterOptionPill(
                                    label = "Keep ${rule.label}",
                                    selected = state.duplicateKeepRule == rule,
                                    colors = colors,
                                    onClick = { onDuplicateKeepRuleClick(rule) }
                                )
                            }
                        }
                    }

                    CleanCategoryType.OLD_DOWNLOADS -> {
                        Text(
                            text = "Download age",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.textPrimary
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(30, 60, 90, 180).forEach { days ->
                                CleanFilterOptionPill(
                                    label = "${days}d+",
                                    selected = state.oldDownloadsDays == days,
                                    colors = colors,
                                    onClick = { onOldDownloadsDaysChange(days) }
                                )
                            }
                        }
                    }

                    CleanCategoryType.SCREENSHOTS_AND_WHATSAPP -> {
                        Text(
                            text = "Media age",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.textPrimary
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(30, 90).forEach { days ->
                                CleanFilterOptionPill(
                                    label = "Older than ${days}d",
                                    selected = state.mediaCleanupDays == days,
                                    colors = colors,
                                    onClick = { onMediaCleanupDaysChange(days) }
                                )
                            }
                        }
                    }

                    else -> Unit
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.accentBlue,
                    contentColor = Color.White
                )
            ) {
                Text("Done", fontWeight = FontWeight.SemiBold)
            }
        }
    )
}

@Composable
private fun CleanFilterOptionPill(
    label: String,
    selected: Boolean,
    colors: CleanColors,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = if (selected) colors.accentBlueContainer else colors.subtleSurface,
        border = BorderStroke(
            width = if (selected) 1.2.dp else 1.dp,
            color = if (selected) colors.accentBlueBorder else colors.border
        )
    ) {
        Text(
            text = label,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) colors.accentBlue else colors.textPrimary,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DuplicateGroupsList(
    groups: List<DuplicateGroup>,
    selectedPaths: Set<String>,
    colors: CleanColors,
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
                    color = colors.subtleSurface,
                    border = BorderStroke(1.dp, colors.border),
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
                            color = colors.textPrimary
                        )
                        Text(
                            text = "Save ${formatFileSize(group.reclaimableBytes)}",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.accentBlue
                        )
                    }
                }
            }

            items(group.items, key = { "${group.groupId}|${it.path}" }) { item ->
                CleanerCandidateRow(
                    item = item,
                    selected = item.path in selectedPaths,
                    colors = colors,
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CleanerCandidateRow(
    item: CleanCandidateItem,
    selected: Boolean,
    colors: CleanColors,
    onToggleSelect: () -> Unit,
    onOpen: () -> Unit,
    onProperties: () -> Unit,
    onIgnore: () -> Unit,
    badgeText: String? = null
) {
    var showMenu by remember { mutableStateOf(false) }
    val dateFormatter = remember { DateFormat.getDateInstance(DateFormat.MEDIUM) }
    val dateLabel = remember(item.lastModifiedMs) {
        if (item.lastModifiedMs > 0L) dateFormatter.format(Date(item.lastModifiedMs)) else ""
    }

    val dismissState = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            if (value == SwipeToDismissBoxValue.EndToStart) {
                onIgnore()
            }
            false
        }
    )

    SwipeToDismissBox(
        state = dismissState,
        enableDismissFromStartToEnd = false,
        enableDismissFromEndToStart = true,
        backgroundContent = {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = colors.accentBlueContainer,
                border = BorderStroke(1.dp, colors.accentBlueBorder),
                modifier = Modifier.fillMaxSize()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Outlined.VisibilityOff,
                        contentDescription = "Ignore",
                        tint = colors.accentBlue,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Ignore",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.accentBlue
                    )
                }
            }
        }
    ) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = if (selected) colors.accentBlueContainer else colors.cardSurface,
            border = BorderStroke(
                width = if (selected) 1.4.dp else 1.dp,
                color = if (selected) colors.accentBlue else colors.border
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
                    tint = if (selected) colors.accentBlue else colors.textSecondary
                )
            }

            CandidateThumbnail(item = item, colors = colors)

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
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (!badgeText.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = colors.accentGreenContainer,
                            border = BorderStroke(0.8.dp, colors.accentGreenBorder)
                        ) {
                            Text(
                                text = badgeText,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = colors.accentGreen,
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
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = item.parentFolderPath,
                    fontSize = 11.sp,
                    color = colors.textSecondary.copy(alpha = 0.80f),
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
                        contentDescription = "More actions for ${item.name}",
                        tint = colors.textSecondary
                    )
                }
                DropdownMenu(
                    expanded = showMenu,
                    onDismissRequest = { showMenu = false },
                    modifier = Modifier.background(colors.cardSurface)
                ) {
                    if (!item.isDirectory) {
                        DropdownMenuItem(
                            text = { Text("Open", color = colors.textPrimary) },
                            onClick = {
                                showMenu = false
                                onOpen()
                            }
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("Properties", color = colors.textPrimary) },
                        onClick = {
                            showMenu = false
                            onProperties()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Don't suggest again", color = colors.textPrimary) },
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
}

@Composable
private fun CandidateThumbnail(item: CleanCandidateItem, colors: CleanColors) {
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
                .background(colors.subtleSurface)
        )
    } else {
        val icon = when {
            item.isDirectory -> Icons.Outlined.Folder
            item.category == CleanCategoryType.INSTALLED_APKS || ext == "apk" -> Icons.Outlined.Android
            else -> Icons.Outlined.Description
        }
        val iconTint = when {
            item.category == CleanCategoryType.INSTALLED_APKS || ext == "apk" -> colors.accentGreen
            item.category == CleanCategoryType.JUNK_AND_EMPTY -> colors.accentRed
            else -> colors.accentBlue
        }
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(colors.subtleSurface),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = item.name,
                tint = iconTint,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

@Composable
private fun CleanerEmptyStateView(
    animationsEnabled: Boolean,
    is3dAnimationsEnabled: Boolean,
    colors: CleanColors
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        CleanAllClearCelebrationIllustration(
            animationsEnabled = animationsEnabled,
            is3dAnimationsEnabled = is3dAnimationsEnabled,
            size = 112.dp
        )
        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = "All clean",
            fontFamily = FontFamily.Serif,
            fontSize = 20.sp,
            fontWeight = FontWeight.SemiBold,
            color = colors.textPrimary
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "No cleanable items match this filter.",
            fontSize = 13.sp,
            color = colors.textSecondary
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
