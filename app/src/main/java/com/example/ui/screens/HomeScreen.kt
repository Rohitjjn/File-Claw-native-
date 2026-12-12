package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.RecentFileEntity
import com.example.ui.component.ClaudeAppBar
import com.example.ui.component.ClaudeButton
import com.example.ui.component.ClaudeCard
import com.example.ui.component.FileExtensionBadge
import com.example.ui.component.FileIcon
import com.example.ui.component.FilePropertiesBottomSheet
import com.example.ui.component.FilePropertiesOverlayPanel
import com.example.ui.component.MediaThumbnailOrIcon
import com.example.ui.component.RecentHistoryOverflowMenu
import com.example.ui.component.RecentSelectionActionBar
import com.example.ui.component.RecentSelectionHeaderStrip
import com.example.ui.component.StaggeredAnimatedItem
import com.example.ui.component.dismissTextToolbarOnOutsideTap
import com.example.ui.component.premiumLoadingPulse
import com.example.ui.theme.ClaudeOnyx
import com.example.viewmodel.MainViewModel
import kotlinx.coroutines.launch
import java.util.Calendar

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    viewModel: MainViewModel,
    @Suppress("UNUSED_PARAMETER") onNavigateToPreview: () -> Unit,
    onNavigateToSettings: () -> Unit,
    onNavigateToAllFiles: () -> Unit,
    onNavigateToSearch: () -> Unit,
    modifier: Modifier = Modifier
) {
    val coroutineScope = rememberCoroutineScope()
    val isFileManagerMaximized by viewModel.isFileManagerMaximized.collectAsState()
    val isFileManagerViewerOpen by viewModel.fileManagerViewerOpen.collectAsState()
    val selectedDrawerTab by viewModel.homeDrawerTab.collectAsState()
    val initialDrawerOpen = remember {
        viewModel.isHomeDrawerOpen.value && !viewModel.isFileManagerMaximized.value
    }
    val drawerState = rememberDrawerState(
        initialValue = if (initialDrawerOpen) DrawerValue.Open else DrawerValue.Closed
    )

    val files by viewModel.recentFilesState.collectAsState()
    val favoritePaths by viewModel.favoritePaths.collectAsState()
    val searchQuery by viewModel.searchQuery.collectAsState()
    val isInitialized by viewModel.isInitialized.collectAsState()
    val loadingFilePathState = viewModel.loadingFilePath.collectAsState()
    val settings by viewModel.settingsState.collectAsState()

    var isSearchActive by rememberSaveable { mutableStateOf(false) }
    var isGridView by rememberSaveable { mutableStateOf(false) }
    var showFavoritesOnly by rememberSaveable { mutableStateOf(false) }
    var selectedHomeRecentIds by remember { mutableStateOf(setOf<Int>()) }
    var homePropertiesFile by remember { mutableStateOf<RecentFileEntity?>(null) }
    val isHomeSelectionMode = selectedHomeRecentIds.isNotEmpty()
    val haptic = LocalHapticFeedback.current
    val searchFocusRequester = remember { FocusRequester() }
    var homeSearchBounds by remember { mutableStateOf<Rect?>(null) }

    LaunchedEffect(drawerState.currentValue, isFileManagerMaximized) {
        if (!isFileManagerMaximized) {
            viewModel.setHomeDrawerOpen(drawerState.currentValue == DrawerValue.Open)
        }
    }

    LaunchedEffect(files) {
        val validIds = files.map { it.id }.toSet()
        selectedHomeRecentIds = selectedHomeRecentIds.intersect(validIds)
    }

    LaunchedEffect(isSearchActive) {
        if (!isSearchActive) {
            viewModel.updateSearchQuery("")
        }
    }

    val pickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let { viewModel.importFileFromUri(it) }
    }

    val greeting = remember {
        when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
            in 0..11 -> "Good morning"
            in 12..16 -> "Good afternoon"
            else -> "Good evening"
        }
    }

    val maxProgress by animateFloatAsState(
        targetValue = if (isFileManagerMaximized) 1f else 0f,
        animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing),
        label = "fm_maximize_progress"
    )
    val isMaximizedOverlayActive = maxProgress > 0.005f

    var hasActivatedFileManager by rememberSaveable {
        mutableStateOf(selectedDrawerTab == 1 || isFileManagerMaximized)
    }
    LaunchedEffect(selectedDrawerTab, isFileManagerMaximized) {
        if (selectedDrawerTab == 1 || isFileManagerMaximized) {
            hasActivatedFileManager = true
        }
    }

    val minimizeToOpenSidebar: () -> Unit = {
        coroutineScope.launch {
            viewModel.setHomeDrawerTab(1)
            viewModel.setHomeDrawerOpen(true)
            drawerState.snapTo(DrawerValue.Open)
            viewModel.setFileManagerMaximized(false)
        }
    }

    val sharedFileManagerWorkspace = remember(viewModel) {
        movableContentOf<Boolean, Boolean, Modifier> { maximizedSlot, visibleSlot, slotModifier ->
            val currentRouteStack by viewModel.fileManagerRouteStack.collectAsState()
            val pendingReopenArchiveModal by viewModel.pendingReopenArchiveModal.collectAsState()
            com.example.ui.filemanager.FileManagerWorkspace(
                routeStack = currentRouteStack,
                onRouteStackChange = { viewModel.updateFileManagerRouteStack(it) },
                isMaximized = maximizedSlot,
                onToggleMaximize = {
                    if (viewModel.isFileManagerMaximized.value) {
                        minimizeToOpenSidebar()
                    } else {
                        viewModel.setHomeDrawerTab(1)
                        viewModel.setFileManagerMaximized(true)
                    }
                },
                onOpenFileEntity = { entity -> viewModel.openFileInFileManager(entity) },
                isWorkspaceVisible = visibleSlot,
                session = viewModel.fileManagerSession,
                reopenArchiveModalRequest = pendingReopenArchiveModal,
                onConsumeReopenArchiveModal = { viewModel.consumePendingReopenArchiveModal() },
                modifier = slotModifier
            )
        }
    }

    LaunchedEffect(isFileManagerViewerOpen) {
        if (isFileManagerViewerOpen) {
            viewModel.restoreFileManagerViewerIfNeeded()
        }
    }

    BackHandler(enabled = isHomeSelectionMode && !isFileManagerMaximized && !isFileManagerViewerOpen) {
        selectedHomeRecentIds = emptySet()
    }

    BackHandler(enabled = isFileManagerMaximized && !isFileManagerViewerOpen) {
        minimizeToOpenSidebar()
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .dismissTextToolbarOnOutsideTap(
                protectedBoundsInRoot = homeSearchBounds,
                enabled = isSearchActive
            )
            .testTag("home_screen")
    ) {
        val fullWidth = maxWidth
        val drawerTargetWidth = minOf(316.dp, fullWidth)

        ModalNavigationDrawer(
            drawerState = drawerState,
            gesturesEnabled = !isFileManagerMaximized && maxProgress == 0f,
            drawerContent = {
                HomeSidebarDrawer(
                    selectedDrawerTab = selectedDrawerTab,
                    onSelectDrawerTab = { viewModel.setHomeDrawerTab(it) },
                    files = files,
                    favoritePaths = favoritePaths,
                    historyLimit = settings.historyLimit,
                    loadingFilePath = loadingFilePathState.value,
                    onOpenFile = { file ->
                        coroutineScope.launch {
                            if (!isFileManagerMaximized) {
                                drawerState.close()
                            }
                            viewModel.openFile(file)
                        }
                    },
                    onToggleFavorite = { viewModel.toggleFavorite(it) },
                    onRemoveRecent = { viewModel.deleteRecentFile(it) },
                    onRemoveRecentBatch = { batch ->
                        viewModel.deleteRecentFilesBatch(batch, deleteFromDisk = false)
                    },
                    onImportClick = { pickerLauncher.launch(arrayOf("*/*")) },
                    onSearchClick = {
                        coroutineScope.launch {
                            drawerState.close()
                            onNavigateToSearch()
                        }
                    },
                    onSettingsClick = {
                        coroutineScope.launch {
                            drawerState.close()
                            onNavigateToSettings()
                        }
                    },
                    isDrawerOpen = !isFileManagerMaximized && drawerState.isOpen,
                    isFileManagerViewerOpen = isFileManagerViewerOpen,
                    isMaximizedOverlayActive = isMaximizedOverlayActive,
                    hasActivatedFileManager = hasActivatedFileManager,
                    renderFileManagerWorkspace = { maximizedSlot, visibleSlot, slotModifier ->
                        sharedFileManagerWorkspace(maximizedSlot, visibleSlot, slotModifier)
                    }
                )
            }
        ) {
        Scaffold(
            topBar = {
                if (isSearchActive) {
                    Surface(
                        color = MaterialTheme.colorScheme.background,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .statusBarsPadding()
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                        ) {
                            IconButton(
                                onClick = { isSearchActive = false; viewModel.updateSearchQuery("") },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "Close Search",
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(4.dp))
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(42.dp)
                                    .onGloballyPositioned { homeSearchBounds = it.boundsInRoot() }
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 12.dp)
                                ) {
                                    Icon(
                                        Icons.Outlined.Search,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                                        if (searchQuery.isEmpty()) {
                                            Text(
                                                "Search files...",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f)
                                            )
                                        }
                                        BasicTextField(
                                            value = searchQuery,
                                            onValueChange = { viewModel.updateSearchQuery(it) },
                                            singleLine = true,
                                            textStyle = MaterialTheme.typography.bodyMedium.copy(
                                                color = MaterialTheme.colorScheme.onSurface
                                            ),
                                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .focusRequester(searchFocusRequester)
                                        )
                                    }
                                    if (searchQuery.isNotEmpty()) {
                                        IconButton(
                                            onClick = { viewModel.updateSearchQuery("") },
                                            modifier = Modifier.size(32.dp)
                                        ) {
                                            Icon(
                                                Icons.Default.Clear,
                                                contentDescription = "Clear search",
                                                modifier = Modifier.size(16.dp),
                                                tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        LaunchedEffect(Unit) {
                            searchFocusRequester.requestFocus()
                        }
                    }
                } else {
                    ClaudeAppBar(
                        title = "Files Claw",
                        onNavIconClick = { coroutineScope.launch { drawerState.open() } },
                        navIcon = Icons.Default.Menu,
                        actions = {
                            IconButton(onClick = onNavigateToSearch) {
                                Icon(
                                    imageVector = Icons.Outlined.Search,
                                    contentDescription = "Search",
                                    tint = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            IconButton(onClick = onNavigateToSettings) {
                                Icon(
                                    imageVector = Icons.Outlined.Settings,
                                    contentDescription = "Settings",
                                    tint = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    )
                }
            },
            containerColor = MaterialTheme.colorScheme.background
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (!isInitialized) {
                    Box(modifier = Modifier.fillMaxSize())
                } else if (files.isEmpty()) {
                    HomeEmptyWorkspace(
                        onSelectFile = { pickerLauncher.launch(arrayOf("*/*")) }
                    )
                } else {
                    val targetFiles by remember(files, showFavoritesOnly, favoritePaths) {
                        derivedStateOf {
                            if (showFavoritesOnly) files.filter { favoritePaths.contains(it.path) } else files
                        }
                    }
                    val displayedFiles by remember(targetFiles, isGridView) {
                        derivedStateOf { targetFiles.take(if (isGridView) 6 else 6) }
                    }
                    val favCount by remember(files, favoritePaths) {
                        derivedStateOf { files.count { favoritePaths.contains(it.path) } }
                    }

                    LazyColumn(
                        state = rememberLazyListState(),
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 680.dp)
                            .align(Alignment.TopCenter),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 20.dp, bottom = 108.dp)
                    ) {
                        // Editorial Claude Greeting Hero + Quick Action Pills
                        item(contentType = "HeroHeader") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 8.dp)
                            ) {
                                Text(
                                    text = greeting,
                                    fontFamily = FontFamily.Serif,
                                    fontSize = 31.sp,
                                    lineHeight = 36.sp,
                                    fontWeight = FontWeight.Normal,
                                    letterSpacing = (-0.5).sp,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "Your local documents, ready to read and edit.",
                                    fontSize = 14.sp,
                                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.62f)
                                )
                                Spacer(modifier = Modifier.height(16.dp))

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    HomeQuickActionPill(
                                        label = "Open File",
                                        icon = Icons.Outlined.FolderOpen,
                                        primary = true,
                                        onClick = { pickerLauncher.launch(arrayOf("*/*")) },
                                        modifier = Modifier.weight(1.1f)
                                    )
                                    HomeQuickActionPill(
                                        label = "Search",
                                        icon = Icons.Outlined.Search,
                                        primary = false,
                                        onClick = onNavigateToSearch,
                                        modifier = Modifier.weight(0.95f)
                                    )
                                    HomeQuickActionPill(
                                        label = "History",
                                        icon = Icons.Outlined.History,
                                        primary = false,
                                        onClick = onNavigateToAllFiles,
                                        modifier = Modifier.weight(0.95f)
                                    )
                                }
                            }
                        }

                        // Section Header + Filter Segmented Pills or Selection Strip
                        item(contentType = "RecentFilesHeader") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 6.dp)
                            ) {
                                if (isHomeSelectionMode) {
                                    val allSelected = displayedFiles.isNotEmpty() &&
                                        displayedFiles.all { selectedHomeRecentIds.contains(it.id) }
                                    RecentSelectionHeaderStrip(
                                        selectedCount = selectedHomeRecentIds.size,
                                        allSelected = allSelected,
                                        onSelectAllToggle = {
                                            selectedHomeRecentIds = if (allSelected) {
                                                emptySet()
                                            } else {
                                                displayedFiles.map { it.id }.toSet()
                                            }
                                        },
                                        onClearSelection = { selectedHomeRecentIds = emptySet() }
                                    )
                                } else {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = "Recent Documents",
                                            fontFamily = FontFamily.Serif,
                                            fontSize = 18.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onBackground
                                        )

                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            IconButton(
                                                onClick = { isGridView = !isGridView },
                                                modifier = Modifier.size(40.dp)
                                            ) {
                                                Icon(
                                                    imageVector = if (isGridView) Icons.AutoMirrored.Outlined.ViewList else Icons.Outlined.GridView,
                                                    contentDescription = "Toggle Grid or List View",
                                                    tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f),
                                                    modifier = Modifier.size(20.dp)
                                                )
                                            }
                                            Spacer(modifier = Modifier.width(2.dp))
                                            TextButton(
                                                onClick = onNavigateToAllFiles,
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                                modifier = Modifier.testTag("view_all_button")
                                            ) {
                                                Text(
                                                    text = "View all",
                                                    fontSize = 13.5.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                        }
                                    }

                                    Spacer(modifier = Modifier.height(6.dp))

                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        HomeFilterChip(
                                            selected = !showFavoritesOnly,
                                            label = "All · ${files.size}",
                                            onClick = { showFavoritesOnly = false }
                                        )
                                        HomeFilterChip(
                                            selected = showFavoritesOnly,
                                            label = "★ Favorites · $favCount",
                                            accentGold = true,
                                            onClick = { showFavoritesOnly = true }
                                        )
                                    }
                                }
                            }
                        }

                        if (displayedFiles.isEmpty() && showFavoritesOnly) {
                            item(contentType = "EmptyFavorites") {
                                ClaudeCard(modifier = Modifier.fillMaxWidth()) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 12.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.StarOutline,
                                            contentDescription = null,
                                            tint = Color(0xFFE5A93C),
                                            modifier = Modifier.size(34.dp)
                                        )
                                        Spacer(modifier = Modifier.height(8.dp))
                                        Text(
                                            text = "No starred documents yet",
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(
                                            text = "Tap the 3-dot menu on any document to mark it as favourite.",
                                            fontSize = 12.5.sp,
                                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.58f),
                                            textAlign = TextAlign.Center
                                        )
                                    }
                                }
                            }
                        } else if (isGridView) {
                            val rows = displayedFiles.chunked(2)
                            itemsIndexed(
                                rows,
                                key = { _, row -> row.joinToString("-") { it.id.toString() } },
                                contentType = { _, _ -> "GridRow" }
                            ) { rowIndex, rowFiles ->
                                StaggeredAnimatedItem(index = rowIndex) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        for (file in rowFiles) {
                                            val isFav = favoritePaths.contains(file.path)
                                            val isSelected = selectedHomeRecentIds.contains(file.id)
                                            val isLoading by remember(file.path) {
                                                derivedStateOf { loadingFilePathState.value == file.path }
                                            }
                                            var menuExpanded by remember(file.id) { mutableStateOf(false) }
                                            val toggleThisSelection = {
                                                selectedHomeRecentIds = if (isSelected) {
                                                    selectedHomeRecentIds - file.id
                                                } else {
                                                    selectedHomeRecentIds + file.id
                                                }
                                            }
                                            Box(modifier = Modifier.weight(1f)) {
                                                @OptIn(ExperimentalFoundationApi::class)
                                                Surface(
                                                    shape = RoundedCornerShape(16.dp),
                                                    color = if (isSelected) {
                                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)
                                                    } else {
                                                        MaterialTheme.colorScheme.surface
                                                    },
                                                    border = BorderStroke(
                                                        width = if (isSelected) 1.5.dp else 1.dp,
                                                        color = if (isSelected) {
                                                            MaterialTheme.colorScheme.primary
                                                        } else {
                                                            MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)
                                                        }
                                                    ),
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clip(RoundedCornerShape(16.dp))
                                                        .combinedClickable(
                                                            onClick = {
                                                                if (isHomeSelectionMode) toggleThisSelection()
                                                                else viewModel.openFile(file)
                                                            },
                                                            onLongClick = {
                                                                runCatching { haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
                                                                selectedHomeRecentIds = selectedHomeRecentIds + file.id
                                                            }
                                                        )
                                                ) {
                                                    Column(
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .padding(start = 14.dp, end = 8.dp, top = 12.dp, bottom = 14.dp)
                                                    ) {
                                                        Row(
                                                            modifier = Modifier.fillMaxWidth(),
                                                            horizontalArrangement = Arrangement.SpaceBetween,
                                                            verticalAlignment = Alignment.CenterVertically
                                                        ) {
                                                            Row(
                                                                verticalAlignment = Alignment.CenterVertically,
                                                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                                                            ) {
                                                                FileExtensionBadge(extension = file.extension)
                                                                if (isFav) {
                                                                    Icon(
                                                                        imageVector = Icons.Filled.Star,
                                                                        contentDescription = "Favourite",
                                                                        tint = Color(0xFFE5A93C),
                                                                        modifier = Modifier.size(13.dp)
                                                                    )
                                                                }
                                                            }
                                                            if (isHomeSelectionMode) {
                                                                Icon(
                                                                    imageVector = if (isSelected) Icons.Filled.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                                                                    contentDescription = if (isSelected) "Selected" else "Not selected",
                                                                    tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f),
                                                                    modifier = Modifier
                                                                        .padding(6.dp)
                                                                        .size(20.dp)
                                                                )
                                                            } else {
                                                                Box {
                                                                    IconButton(
                                                                        onClick = { menuExpanded = true },
                                                                        modifier = Modifier
                                                                            .size(36.dp)
                                                                            .testTag("home_recent_more_${file.id}")
                                                                    ) {
                                                                        Icon(
                                                                            imageVector = Icons.Default.MoreVert,
                                                                            contentDescription = "More options",
                                                                            tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.62f),
                                                                            modifier = Modifier.size(18.dp)
                                                                        )
                                                                    }
                                                                    RecentHistoryOverflowMenu(
                                                                        expanded = menuExpanded,
                                                                        isFavorite = isFav,
                                                                        isSelected = isSelected,
                                                                        onDismiss = { menuExpanded = false },
                                                                        onSelect = { toggleThisSelection() },
                                                                        onToggleFavorite = { viewModel.toggleFavorite(file.path) },
                                                                        onProperties = { homePropertiesFile = file },
                                                                        onRemoveFromHistory = { viewModel.deleteRecentFile(file) }
                                                                    )
                                                                }
                                                            }
                                                        }
                                                        Spacer(modifier = Modifier.height(6.dp))
                                                        Box(
                                                            modifier = Modifier.fillMaxWidth(),
                                                            contentAlignment = Alignment.Center
                                                        ) {
                                                            MediaThumbnailOrIcon(
                                                                name = file.name,
                                                                path = file.path,
                                                                extension = file.extension,
                                                                contentUri = file.sourceUri,
                                                                sizeDp = 50,
                                                                cornerRadius = 12.dp,
                                                                modifier = Modifier.premiumLoadingPulse(isLoading)
                                                            )
                                                        }
                                                        Spacer(modifier = Modifier.height(10.dp))
                                                        Text(
                                                            text = file.name,
                                                            fontSize = 14.sp,
                                                            fontWeight = FontWeight.SemiBold,
                                                            color = MaterialTheme.colorScheme.onSurface,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                            modifier = Modifier.padding(end = 6.dp)
                                                        )
                                                        Spacer(modifier = Modifier.height(2.dp))
                                                        val formattedSize = remember(file.size) { formatFileSize(file.size) }
                                                        val formattedTime = remember(file.lastOpened) { formatElapsedTime(file.lastOpened) }
                                                        Text(
                                                            text = "$formattedSize · $formattedTime",
                                                            fontSize = 11.5.sp,
                                                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.56f),
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                            modifier = Modifier.padding(end = 6.dp)
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                        if (rowFiles.size == 1) {
                                            Spacer(modifier = Modifier.weight(1f))
                                        }
                                    }
                                }
                            }
                        } else {
                            itemsIndexed(
                                displayedFiles,
                                key = { _, it -> it.id },
                                contentType = { _, _ -> "RecentFile" }
                            ) { fileIndex, file ->
                                val isFav = favoritePaths.contains(file.path)
                                val isSelected = selectedHomeRecentIds.contains(file.id)
                                val isLoading by remember(file.path) {
                                    derivedStateOf { loadingFilePathState.value == file.path }
                                }
                                var menuExpanded by remember(file.id) { mutableStateOf(false) }
                                val toggleThisSelection = {
                                    selectedHomeRecentIds = if (isSelected) {
                                        selectedHomeRecentIds - file.id
                                    } else {
                                        selectedHomeRecentIds + file.id
                                    }
                                }
                                StaggeredAnimatedItem(index = fileIndex) {
                                    @OptIn(ExperimentalFoundationApi::class)
                                    Surface(
                                        shape = RoundedCornerShape(16.dp),
                                        color = if (isSelected) {
                                            MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)
                                        } else {
                                            MaterialTheme.colorScheme.surface
                                        },
                                        border = BorderStroke(
                                            width = if (isSelected) 1.5.dp else 1.dp,
                                            color = if (isSelected) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)
                                            }
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(16.dp))
                                            .combinedClickable(
                                                onClick = {
                                                    if (isHomeSelectionMode) toggleThisSelection()
                                                    else viewModel.openFile(file)
                                                },
                                                onLongClick = {
                                                    runCatching { haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
                                                    selectedHomeRecentIds = selectedHomeRecentIds + file.id
                                                }
                                            )
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                                        ) {
                                            MediaThumbnailOrIcon(
                                                name = file.name,
                                                path = file.path,
                                                extension = file.extension,
                                                contentUri = file.sourceUri,
                                                sizeDp = 44,
                                                cornerRadius = 11.dp,
                                                modifier = Modifier.premiumLoadingPulse(isLoading)
                                            )
                                            Column(modifier = Modifier.weight(1f)) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                                ) {
                                                    Text(
                                                        text = file.name,
                                                        fontSize = 15.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = MaterialTheme.colorScheme.onSurface,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.weight(1f, fill = false)
                                                    )
                                                    if (isFav) {
                                                        Icon(
                                                            imageVector = Icons.Filled.Star,
                                                            contentDescription = "Favourite",
                                                            tint = Color(0xFFE5A93C),
                                                            modifier = Modifier.size(14.dp)
                                                        )
                                                    }
                                                }
                                                Spacer(modifier = Modifier.height(4.dp))
                                                val formattedSize = remember(file.size) { formatFileSize(file.size) }
                                                val formattedTime = remember(file.lastOpened) { formatElapsedTime(file.lastOpened) }
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    FileExtensionBadge(extension = file.extension.ifEmpty { "file" })
                                                    Text(
                                                        text = "$formattedSize · $formattedTime",
                                                        fontSize = 12.sp,
                                                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.58f),
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                            }
                                            if (isHomeSelectionMode) {
                                                IconButton(
                                                    onClick = toggleThisSelection,
                                                    modifier = Modifier.size(40.dp)
                                                ) {
                                                    Icon(
                                                        imageVector = if (isSelected) Icons.Filled.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                                                        contentDescription = if (isSelected) "Selected" else "Not selected",
                                                        tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f),
                                                        modifier = Modifier.size(21.dp)
                                                    )
                                                }
                                            } else {
                                                Box {
                                                    IconButton(
                                                        onClick = { menuExpanded = true },
                                                        modifier = Modifier
                                                            .size(40.dp)
                                                            .testTag("home_recent_more_${file.id}")
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.Default.MoreVert,
                                                            contentDescription = "More options",
                                                            tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.62f),
                                                            modifier = Modifier.size(20.dp)
                                                        )
                                                    }
                                                    RecentHistoryOverflowMenu(
                                                        expanded = menuExpanded,
                                                        isFavorite = isFav,
                                                        isSelected = isSelected,
                                                        onDismiss = { menuExpanded = false },
                                                        onSelect = { toggleThisSelection() },
                                                        onToggleFavorite = { viewModel.toggleFavorite(file.path) },
                                                        onProperties = { homePropertiesFile = file },
                                                        onRemoveFromHistory = { viewModel.deleteRecentFile(file) }
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (isHomeSelectionMode) {
                        val selectedEntities = remember(files, selectedHomeRecentIds) {
                            files.filter { selectedHomeRecentIds.contains(it.id) }
                        }
                        val allFav = selectedEntities.isNotEmpty() && selectedEntities.all { favoritePaths.contains(it.path) }
                        RecentSelectionActionBar(
                            selectedCount = selectedEntities.size,
                            allFavorites = allFav,
                            canShowProperties = selectedEntities.size == 1,
                            onToggleFavorites = {
                                if (allFav) {
                                    selectedEntities.forEach { viewModel.toggleFavorite(it.path) }
                                } else {
                                    selectedEntities.filterNot { favoritePaths.contains(it.path) }
                                        .forEach { viewModel.toggleFavorite(it.path) }
                                }
                                selectedHomeRecentIds = emptySet()
                            },
                            onShowProperties = {
                                selectedEntities.firstOrNull()?.let { homePropertiesFile = it }
                            },
                            onRemoveSelected = {
                                viewModel.deleteRecentFilesBatch(selectedEntities, deleteFromDisk = false)
                                selectedHomeRecentIds = emptySet()
                            },
                            modifier = Modifier.align(Alignment.BottomCenter)
                        )
                    } else {
                        // Bottom primary pill CTA
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .navigationBarsPadding()
                                .padding(bottom = 20.dp)
                        ) {
                            ClaudeButton(
                                text = "Open New File",
                                onClick = { pickerLauncher.launch(arrayOf("*/*")) },
                                icon = Icons.Default.Add,
                                testTag = "open_new_file_button"
                            )
                        }
                    }
                }
            }
        }
        }

        homePropertiesFile?.let { entity ->
            FilePropertiesBottomSheet(
                fileEntity = entity,
                onDismissRequest = { homePropertiesFile = null }
            )
        }

        if (isMaximizedOverlayActive) {
            val currentWidth = androidx.compose.ui.unit.lerp(drawerTargetWidth, fullWidth, maxProgress)
            val endCorner = androidx.compose.ui.unit.lerp(18.dp, 0.dp, maxProgress)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.24f * maxProgress))
            ) {
                Surface(
                    shape = RoundedCornerShape(topEnd = endCorner, bottomEnd = endCorner),
                    color = MaterialTheme.colorScheme.background,
                    shadowElevation = (6f * (1f - maxProgress * 0.5f)).dp,
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .width(currentWidth)
                        .fillMaxHeight()
                ) {
                    sharedFileManagerWorkspace(
                        true,
                        isFileManagerMaximized && !isFileManagerViewerOpen,
                        Modifier.fillMaxSize()
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = isFileManagerViewerOpen,
            enter = slideInHorizontally(
                animationSpec = tween(durationMillis = 250, easing = FastOutSlowInEasing),
                initialOffsetX = { it / 6 }
            ) + fadeIn(animationSpec = tween(durationMillis = 200)),
            exit = slideOutHorizontally(
                animationSpec = tween(durationMillis = 210, easing = FastOutSlowInEasing),
                targetOffsetX = { it / 6 }
            ) + fadeOut(animationSpec = tween(durationMillis = 180)),
            modifier = Modifier.fillMaxSize()
        ) {
            DisposableEffect(Unit) {
                onDispose {
                    if (!viewModel.fileManagerViewerOpen.value) {
                        viewModel.closeCurrentFile()
                    }
                }
            }
            val blockTouchInteraction = remember { MutableInteractionSource() }
            Surface(
                color = MaterialTheme.colorScheme.background,
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = blockTouchInteraction,
                        indication = null,
                        onClick = {}
                    )
                    .testTag("file_manager_viewer_overlay")
            ) {
                FilePreviewScreen(
                    viewModel = viewModel,
                    onBackClick = { viewModel.closeFileManagerViewer() }
                )
            }
        }
    }
}

@Composable
private fun HomeSidebarDrawer(
    selectedDrawerTab: Int,
    onSelectDrawerTab: (Int) -> Unit,
    files: List<RecentFileEntity>,
    favoritePaths: Set<String>,
    historyLimit: Int,
    loadingFilePath: String?,
    onOpenFile: (RecentFileEntity) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onRemoveRecent: (RecentFileEntity) -> Unit,
    onRemoveRecentBatch: (List<RecentFileEntity>) -> Unit,
    onImportClick: () -> Unit,
    onSearchClick: () -> Unit,
    onSettingsClick: () -> Unit,
    isDrawerOpen: Boolean,
    isFileManagerViewerOpen: Boolean = false,
    isMaximizedOverlayActive: Boolean = false,
    hasActivatedFileManager: Boolean = false,
    renderFileManagerWorkspace: @Composable (maximized: Boolean, visible: Boolean, modifier: Modifier) -> Unit = { _, _, _ -> }
) {
    var selectedSidebarIds by remember { mutableStateOf(setOf<Int>()) }
    var drawerPropertiesFile by remember { mutableStateOf<RecentFileEntity?>(null) }
    val isDrawerSelectionMode = selectedSidebarIds.isNotEmpty()
    val haptic = LocalHapticFeedback.current

    LaunchedEffect(files, selectedDrawerTab) {
        if (selectedDrawerTab != 0) {
            selectedSidebarIds = emptySet()
            drawerPropertiesFile = null
        } else {
            val validIds = files.map { it.id }.toSet()
            selectedSidebarIds = selectedSidebarIds.intersect(validIds)
        }
    }

    BackHandler(enabled = selectedDrawerTab == 0 && (isDrawerSelectionMode || drawerPropertiesFile != null)) {
        when {
            drawerPropertiesFile != null -> drawerPropertiesFile = null
            isDrawerSelectionMode -> selectedSidebarIds = emptySet()
        }
    }

    ModalDrawerSheet(
        drawerContainerColor = MaterialTheme.colorScheme.surface,
        drawerContentColor = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.width(316.dp)
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxHeight()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                // Drawer Brand Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(40.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.Description,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = "Files Claw",
                                fontFamily = FontFamily.Serif,
                                fontSize = 19.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Local workspace",
                                fontSize = 11.5.sp,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
                            )
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onSearchClick, modifier = Modifier.size(40.dp)) {
                            Icon(
                                imageVector = Icons.Outlined.Search,
                                contentDescription = "Search Files",
                                tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        IconButton(onClick = onImportClick, modifier = Modifier.size(40.dp)) {
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = "Import File",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Claude-style Segmented Pill Switcher
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        listOf("Recent", "File System").forEachIndexed { index, label ->
                            val selected = selectedDrawerTab == index
                            Surface(
                                onClick = { onSelectDrawerTab(index) },
                                shape = RoundedCornerShape(9.dp),
                                color = if (selected) MaterialTheme.colorScheme.surface else Color.Transparent,
                                shadowElevation = if (selected) 1.dp else 0.dp,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(36.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = label,
                                        fontSize = 12.5.sp,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                        color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.62f)
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                if (selectedDrawerTab == 0) {
                    val drawerFiles by remember(files, historyLimit) {
                        derivedStateOf { files.take(historyLimit) }
                    }
                    if (isDrawerSelectionMode) {
                        val allSelected = drawerFiles.isNotEmpty() &&
                            drawerFiles.all { selectedSidebarIds.contains(it.id) }
                        RecentSelectionHeaderStrip(
                            selectedCount = selectedSidebarIds.size,
                            allSelected = allSelected,
                            onSelectAllToggle = {
                                selectedSidebarIds = if (allSelected) {
                                    emptySet()
                                } else {
                                    drawerFiles.map { it.id }.toSet()
                                }
                            },
                            onClearSelection = { selectedSidebarIds = emptySet() },
                            modifier = Modifier.padding(bottom = 8.dp)
                        )
                    } else if (drawerFiles.isNotEmpty()) {
                        val favTotal = remember(drawerFiles, favoritePaths) {
                            drawerFiles.count { favoritePaths.contains(it.path) }
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 2.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "OPENED HISTORY",
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 0.8.sp,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.48f)
                            )
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
                            ) {
                                Text(
                                    text = if (favTotal > 0) "${drawerFiles.size} · ★ $favTotal" else "${drawerFiles.size} files",
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.68f),
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }

                    Box(modifier = Modifier.weight(1f)) {
                        LazyColumn(
                            state = rememberLazyListState(),
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(bottom = if (isDrawerSelectionMode) 76.dp else 4.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(drawerFiles, key = { it.id }, contentType = { "DrawerFile" }) { file ->
                                val isLoading = loadingFilePath == file.path
                                val isFav = favoritePaths.contains(file.path)
                                val isSelected = selectedSidebarIds.contains(file.id)
                                var menuExpanded by remember(file.id) { mutableStateOf(false) }
                                val toggleDrawerSelection = {
                                    selectedSidebarIds = if (isSelected) {
                                        selectedSidebarIds - file.id
                                    } else {
                                        selectedSidebarIds + file.id
                                    }
                                }

                                @OptIn(ExperimentalFoundationApi::class)
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = if (isSelected) {
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
                                    } else {
                                        MaterialTheme.colorScheme.background.copy(alpha = 0.72f)
                                    },
                                    border = BorderStroke(
                                        width = if (isSelected) 1.4.dp else 1.dp,
                                        color = if (isSelected) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
                                        }
                                    ),
                                    shadowElevation = if (isSelected) 1.dp else 0.dp,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .combinedClickable(
                                            onClick = {
                                                if (isDrawerSelectionMode) toggleDrawerSelection()
                                                else onOpenFile(file)
                                            },
                                            onLongClick = {
                                                runCatching { haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
                                                selectedSidebarIds = selectedSidebarIds + file.id
                                            }
                                        )
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = 10.dp, end = 4.dp, top = 9.dp, bottom = 9.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        MediaThumbnailOrIcon(
                                            name = file.name,
                                            path = file.path,
                                            extension = file.extension,
                                            contentUri = file.sourceUri,
                                            sizeDp = 38,
                                            cornerRadius = 10.dp,
                                            modifier = Modifier.premiumLoadingPulse(isLoading)
                                        )
                                        Spacer(modifier = Modifier.width(10.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Text(
                                                    text = file.name,
                                                    fontSize = 13.5.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f, fill = false)
                                                )
                                                if (isFav) {
                                                    Icon(
                                                        imageVector = Icons.Filled.Star,
                                                        contentDescription = "Favourite",
                                                        tint = Color(0xFFE5A93C),
                                                        modifier = Modifier.size(12.dp)
                                                    )
                                                }
                                            }
                                            Spacer(modifier = Modifier.height(3.dp))
                                            val elapsedText = remember(file.lastOpened) { formatElapsedTime(file.lastOpened) }
                                            val sizeText = remember(file.size) { formatFileSize(file.size) }
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                                            ) {
                                                FileExtensionBadge(extension = file.extension.ifEmpty { "file" })
                                                Text(
                                                    text = "$sizeText · $elapsedText",
                                                    fontSize = 10.5.sp,
                                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.56f),
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                        if (isDrawerSelectionMode) {
                                            IconButton(
                                                onClick = toggleDrawerSelection,
                                                modifier = Modifier.size(36.dp)
                                            ) {
                                                Icon(
                                                    imageVector = if (isSelected) Icons.Filled.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                                                    contentDescription = if (isSelected) "Selected" else "Not selected",
                                                    tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f),
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        } else {
                                            Box {
                                                IconButton(
                                                    onClick = { menuExpanded = true },
                                                    modifier = Modifier
                                                        .size(36.dp)
                                                        .testTag("drawer_recent_more_${file.id}")
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Default.MoreVert,
                                                        contentDescription = "More options",
                                                        tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
                                                        modifier = Modifier.size(17.dp)
                                                    )
                                                }
                                                RecentHistoryOverflowMenu(
                                                    expanded = menuExpanded,
                                                    isFavorite = isFav,
                                                    isSelected = isSelected,
                                                    onDismiss = { menuExpanded = false },
                                                    onSelect = { toggleDrawerSelection() },
                                                    onToggleFavorite = { onToggleFavorite(file.path) },
                                                    onProperties = { drawerPropertiesFile = file },
                                                    onRemoveFromHistory = { onRemoveRecent(file) }
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            if (files.isEmpty()) {
                                item {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(24.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = "No recent files yet",
                                            fontSize = 13.sp,
                                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
                                        )
                                    }
                                }
                            }
                        }

                        if (isDrawerSelectionMode) {
                            val selectedEntities = remember(drawerFiles, selectedSidebarIds) {
                                drawerFiles.filter { selectedSidebarIds.contains(it.id) }
                            }
                            val allFav = selectedEntities.isNotEmpty() &&
                                selectedEntities.all { favoritePaths.contains(it.path) }
                            RecentSelectionActionBar(
                                selectedCount = selectedEntities.size,
                                allFavorites = allFav,
                                canShowProperties = selectedEntities.size == 1,
                                onToggleFavorites = {
                                    if (allFav) {
                                        selectedEntities.forEach { onToggleFavorite(it.path) }
                                    } else {
                                        selectedEntities.filterNot { favoritePaths.contains(it.path) }
                                            .forEach { onToggleFavorite(it.path) }
                                    }
                                    selectedSidebarIds = emptySet()
                                },
                                onShowProperties = {
                                    selectedEntities.firstOrNull()?.let { drawerPropertiesFile = it }
                                },
                                onRemoveSelected = {
                                    onRemoveRecentBatch(selectedEntities)
                                    selectedSidebarIds = emptySet()
                                },
                                applyNavPadding = false,
                                modifier = Modifier.align(Alignment.BottomCenter)
                            )
                        }

                        if (!isMaximizedOverlayActive && hasActivatedFileManager) {
                            Box(
                                modifier = Modifier
                                    .matchParentSize()
                                    .clearAndSetSemantics {}
                                    .layout { measurable, constraints ->
                                        measurable.measure(constraints)
                                        layout(0, 0) {}
                                    }
                            ) {
                                renderFileManagerWorkspace(false, false, Modifier.fillMaxSize())
                            }
                        }
                    }
                } else {
                    if (!isMaximizedOverlayActive) {
                        renderFileManagerWorkspace(
                            false,
                            isDrawerOpen && selectedDrawerTab == 1 && !isFileManagerViewerOpen,
                            Modifier.weight(1f)
                        )
                    } else {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }

                if (selectedDrawerTab == 0) {
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f),
                        modifier = Modifier.padding(vertical = 10.dp)
                    )

                    // Clean Footer Row with Settings shortcut (only shown on Recent tab)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(onClick = onSettingsClick)
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Outlined.Settings,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f),
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Settings",
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Text(
                            text = "v${com.example.BuildConfig.VERSION_NAME}",
                            fontSize = 11.5.sp,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f)
                        )
                    }
                }
            }

            drawerPropertiesFile?.let { entity ->
                FilePropertiesOverlayPanel(
                    fileEntity = entity,
                    onDismissRequest = { drawerPropertiesFile = null },
                    applyNavigationBarsPadding = true,
                    modifier = Modifier.align(Alignment.BottomCenter)
                )
            }
        }
    }
}

@Composable
private fun HomeQuickActionPill(
    label: String,
    icon: ImageVector,
    primary: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (primary) MaterialTheme.colorScheme.primary.copy(alpha = 0.13f) else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = 1.dp,
            color = if (primary) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outline
        ),
        modifier = modifier.heightIn(min = 44.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (primary) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f),
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                fontSize = 12.5.sp,
                fontWeight = if (primary) FontWeight.SemiBold else FontWeight.Medium,
                color = if (primary) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun HomeFilterChip(
    selected: Boolean,
    label: String,
    accentGold: Boolean = false,
    onClick: () -> Unit
) {
    val activeBg = if (accentGold) Color(0xFFE5A93C).copy(alpha = 0.18f) else MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
    val activeFg = if (accentGold) Color(0xFFC5841A) else MaterialTheme.colorScheme.primary
    val activeBorder = if (accentGold) Color(0xFFE5A93C).copy(alpha = 0.45f) else MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)

    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (selected) activeBg else MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, if (selected) activeBorder else MaterialTheme.colorScheme.outline.copy(alpha = 0.8f)),
        modifier = Modifier.heightIn(min = 34.dp)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
        ) {
            Text(
                text = label,
                fontSize = 12.5.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) activeFg else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun HomeEmptyWorkspace(
    onSelectFile: () -> Unit
) {
    val isDark = MaterialTheme.colorScheme.background == ClaudeOnyx
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 28.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = if (isDark) Color(0xFF261F1C) else Color(0xFFF6EDE6),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier.size(124.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Row(horizontalArrangement = Arrangement.spacedBy((-14).dp)) {
                        FileIcon(extension = "pdf", size = 48)
                        FileIcon(extension = "docx", size = 54)
                        FileIcon(extension = "md", size = 48)
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            Text(
                text = "Your workspace is ready",
                fontFamily = FontFamily.Serif,
                fontSize = 24.sp,
                fontWeight = FontWeight.Normal,
                color = MaterialTheme.colorScheme.onBackground,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = "Open any PDF, Word document, Markdown note, archive, or code file directly on your device.",
                fontSize = 14.sp,
                lineHeight = 20.sp,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.62f),
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 12.dp)
            )

            Spacer(modifier = Modifier.height(28.dp))

            ClaudeButton(
                text = "Select File",
                onClick = onSelectFile,
                icon = Icons.Default.Add,
                testTag = "empty_select_file_button"
            )
        }
    }
}

fun formatFileSize(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024) return String.format("%.1f KB", kb)
    val mb = kb / 1024.0
    return String.format("%.1f MB", mb)
}

fun formatElapsedTime(timestamp: Long): String {
    val now = System.currentTimeMillis()
    val diff = now - timestamp
    if (diff < 60 * 1000) return "just now"
    val mins = diff / (60 * 1000)
    if (mins < 60) return if (mins == 1L) "1 min ago" else "$mins mins ago"
    val hours = mins / 60
    if (hours < 24) return if (hours == 1L) "1 hour ago" else "$hours hours ago"
    val days = hours / 24
    return if (days == 1L) "1 day ago" else "$days days ago"
}
