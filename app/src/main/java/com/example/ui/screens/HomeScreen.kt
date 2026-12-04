package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.ViewList
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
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
import com.example.ui.component.StaggeredAnimatedItem
import com.example.ui.component.premiumLoadingPulse
import com.example.ui.theme.ClaudeOnyx
import com.example.viewmodel.MainViewModel
import kotlinx.coroutines.launch
import java.util.Calendar

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    viewModel: MainViewModel,
    onNavigateToPreview: () -> Unit,
    onNavigateToSettings: () -> Unit,
    onNavigateToAllFiles: () -> Unit,
    onNavigateToSearch: () -> Unit,
    modifier: Modifier = Modifier
) {
    val coroutineScope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)

    val files by viewModel.recentFilesState.collectAsState()
    val favoritePaths by viewModel.favoritePaths.collectAsState()
    val searchQuery by viewModel.searchQuery.collectAsState()
    val isInitialized by viewModel.isInitialized.collectAsState()
    val loadingFilePathState = viewModel.loadingFilePath.collectAsState()
    val settings by viewModel.settingsState.collectAsState()
    val isFileManagerMaximized by viewModel.isFileManagerMaximized.collectAsState()
    val fileManagerRouteStack by viewModel.fileManagerRouteStack.collectAsState()

    var isSearchActive by rememberSaveable { mutableStateOf(false) }
    var isGridView by rememberSaveable { mutableStateOf(false) }
    var showFavoritesOnly by rememberSaveable { mutableStateOf(false) }
    var selectedDrawerTab by rememberSaveable { mutableIntStateOf(0) }
    val searchFocusRequester = remember { FocusRequester() }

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

    val minimizeToOpenSidebar: () -> Unit = {
        coroutineScope.launch {
            selectedDrawerTab = 1
            drawerState.snapTo(DrawerValue.Open)
            viewModel.setFileManagerMaximized(false)
        }
    }

    BackHandler(enabled = isFileManagerMaximized) {
        minimizeToOpenSidebar()
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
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
                    onSelectDrawerTab = { selectedDrawerTab = it },
                    files = files,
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
                    onRemoveRecent = { viewModel.deleteRecentFile(it) },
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
                    onMaximizeFileManager = {
                        selectedDrawerTab = 1
                        viewModel.setFileManagerMaximized(true)
                    },
                    fileManagerRouteStack = fileManagerRouteStack,
                    onFileManagerRouteStackChange = { viewModel.updateFileManagerRouteStack(it) }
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

                        // Section Header + Filter Segmented Pills
                        item(contentType = "RecentFilesHeader") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 6.dp)
                            ) {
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
                                                imageVector = if (isGridView) Icons.Outlined.ViewList else Icons.Outlined.GridView,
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
                                            text = "Tap the star on any document to keep it pinned here.",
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
                                            val isLoading by remember(file.path) {
                                                derivedStateOf { loadingFilePathState.value == file.path }
                                            }
                                            Box(modifier = Modifier.weight(1f)) {
                                                ClaudeCard(onClick = { viewModel.openFile(file) }) {
                                                    Column(modifier = Modifier.fillMaxWidth()) {
                                                        Row(
                                                            modifier = Modifier.fillMaxWidth(),
                                                            horizontalArrangement = Arrangement.SpaceBetween,
                                                            verticalAlignment = Alignment.CenterVertically
                                                        ) {
                                                            FileExtensionBadge(extension = file.extension)
                                                            IconButton(
                                                                onClick = { viewModel.toggleFavorite(file.path) },
                                                                modifier = Modifier.size(36.dp)
                                                            ) {
                                                                Icon(
                                                                    imageVector = if (isFav) Icons.Filled.Star else Icons.Outlined.StarOutline,
                                                                    contentDescription = "Toggle favorite",
                                                                    tint = if (isFav) Color(0xFFE5A93C) else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f),
                                                                    modifier = Modifier.size(18.dp)
                                                                )
                                                            }
                                                        }
                                                        Spacer(modifier = Modifier.height(6.dp))
                                                        Box(
                                                            modifier = Modifier.fillMaxWidth(),
                                                            contentAlignment = Alignment.Center
                                                        ) {
                                                            FileIcon(
                                                                extension = file.extension,
                                                                size = 50,
                                                                isSample = file.isSample,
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
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                        Spacer(modifier = Modifier.height(2.dp))
                                                        val formattedSize = remember(file.size) { formatFileSize(file.size) }
                                                        val formattedTime = remember(file.lastOpened) { formatElapsedTime(file.lastOpened) }
                                                        Text(
                                                            text = "$formattedSize · $formattedTime",
                                                            fontSize = 11.5.sp,
                                                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.56f),
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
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
                                val isLoading by remember(file.path) {
                                    derivedStateOf { loadingFilePathState.value == file.path }
                                }
                                StaggeredAnimatedItem(index = fileIndex) {
                                    ClaudeCard(onClick = { viewModel.openFile(file) }) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                                        ) {
                                            FileIcon(
                                                extension = file.extension,
                                                size = 44,
                                                isSample = file.isSample,
                                                modifier = Modifier.premiumLoadingPulse(isLoading)
                                            )
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = file.name,
                                                    fontSize = 15.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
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
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                IconButton(
                                                    onClick = { viewModel.toggleFavorite(file.path) },
                                                    modifier = Modifier.size(40.dp)
                                                ) {
                                                    Icon(
                                                        imageVector = if (isFav) Icons.Filled.Star else Icons.Outlined.StarOutline,
                                                        contentDescription = "Toggle favorite",
                                                        tint = if (isFav) Color(0xFFE5A93C) else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f),
                                                        modifier = Modifier.size(20.dp)
                                                    )
                                                }
                                                Icon(
                                                    imageVector = Icons.Default.ChevronRight,
                                                    contentDescription = "Open Preview",
                                                    tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.32f),
                                                    modifier = Modifier.size(20.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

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

        if (maxProgress > 0.005f) {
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
                    com.example.ui.filemanager.FileManagerWorkspace(
                        routeStack = fileManagerRouteStack,
                        onRouteStackChange = { viewModel.updateFileManagerRouteStack(it) },
                        isMaximized = true,
                        onToggleMaximize = minimizeToOpenSidebar,
                        onOpenFileEntity = { entity -> viewModel.openFile(entity) },
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
    }
}

@Composable
private fun HomeSidebarDrawer(
    selectedDrawerTab: Int,
    onSelectDrawerTab: (Int) -> Unit,
    files: List<RecentFileEntity>,
    historyLimit: Int,
    loadingFilePath: String?,
    onOpenFile: (RecentFileEntity) -> Unit,
    onRemoveRecent: (RecentFileEntity) -> Unit,
    onImportClick: () -> Unit,
    onSearchClick: () -> Unit,
    onSettingsClick: () -> Unit,
    onMaximizeFileManager: () -> Unit,
    fileManagerRouteStack: List<com.example.ui.filemanager.FileManagerRoute>,
    onFileManagerRouteStackChange: (List<com.example.ui.filemanager.FileManagerRoute>) -> Unit
) {

    ModalDrawerSheet(
        drawerContainerColor = MaterialTheme.colorScheme.surface,
        drawerContentColor = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.width(316.dp)
    ) {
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
                LazyColumn(
                    state = rememberLazyListState(),
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(drawerFiles, key = { it.id }, contentType = { "DrawerFile" }) { file ->
                        val isLoading = loadingFilePath == file.path
                        Surface(
                            onClick = { onOpenFile(file) },
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 10.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                FileIcon(
                                    extension = file.extension,
                                    size = 34,
                                    isSample = file.isSample,
                                    modifier = Modifier.premiumLoadingPulse(isLoading)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = file.name,
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val elapsedText = remember(file.lastOpened) { formatElapsedTime(file.lastOpened) }
                                    val sizeText = remember(file.size) { formatFileSize(file.size) }
                                    Text(
                                        text = "${file.extension.uppercase().ifEmpty { "FILE" }} · $sizeText · $elapsedText",
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(
                                    onClick = { onRemoveRecent(file) },
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Close,
                                        contentDescription = "Remove from history",
                                        tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.42f),
                                        modifier = Modifier.size(16.dp)
                                    )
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
            } else {
                com.example.ui.filemanager.FileManagerWorkspace(
                    routeStack = fileManagerRouteStack,
                    onRouteStackChange = onFileManagerRouteStackChange,
                    isMaximized = false,
                    onToggleMaximize = onMaximizeFileManager,
                    onOpenFileEntity = { entity -> onOpenFile(entity) },
                    modifier = Modifier.weight(1f)
                )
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
                        text = "v1.4.0",
                        fontSize = 11.5.sp,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f)
                    )
                }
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
