package com.example.ui.filemanager

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.outlined.CloseFullscreen
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.example.core.filemanager.FileManagerRepository
import com.example.core.filemanager.VaultEntry
import com.example.data.RecentFileEntity
import com.example.ui.component.FilePropertiesBottomSheet
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun FileManagerWorkspace(
    routeStack: List<FileManagerRoute>,
    onRouteStackChange: (List<FileManagerRoute>) -> Unit,
    isMaximized: Boolean,
    onToggleMaximize: () -> Unit,
    onOpenFileEntity: (RecentFileEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()
    val repository = remember(context) { FileManagerRepository(context.applicationContext) }

    val currentRoute = routeStack.lastOrNull() ?: FileManagerRoute.Dashboard

    var searchQuery by remember {
        mutableStateOf((currentRoute as? FileManagerRoute.SearchResults)?.query.orEmpty())
    }
    var searchTypeFilter by remember { mutableStateOf(SearchTypeFilter.ALL) }
    var searchSortOption by remember { mutableStateOf(SearchSortOption.RELEVANCE) }
    var recentSearches by remember { mutableStateOf(repository.loadRecentSearchQueries()) }
    var searchResults by remember { mutableStateOf<List<File>>(emptyList()) }
    var isSearching by remember { mutableStateOf(false) }

    var hasMediaPermission by remember { mutableStateOf(repository.hasStorageOrMediaPermission()) }
    var hasFullFileAccess by remember { mutableStateOf(repository.hasFullFileAccess()) }

    var storageStats by remember { mutableStateOf(DeviceStorageStats()) }
    var storageBreakdown by remember { mutableStateOf(StorageBreakdown()) }
    var categoryCounts by remember { mutableStateOf(CategoryCounts()) }
    var isLoadingCounts by remember { mutableStateOf(true) }
    var refreshTick by remember { mutableIntStateOf(0) }

    var sortOption by remember { mutableStateOf(FileSortOption.DATE_DESC) }
    var folderGridView by remember { mutableStateOf(false) }
    var showHiddenFiles by remember { mutableStateOf(false) }

    // Private Safe PIN lock session state (auto-locks when leaving PrivateSafe)
    var isVaultUnlocked by remember { mutableStateOf(false) }
    var showChangePinDialog by remember { mutableStateOf(false) }

    // Selection & dialogs state
    var isSelectionMode by remember { mutableStateOf(false) }
    var selectedPaths by remember { mutableStateOf<Set<String>>(emptySet()) }
    var renameTarget by remember { mutableStateOf<File?>(null) }
    var pendingDeleteTargets by remember { mutableStateOf<List<File>?>(null) }
    var pendingVaultDeleteTargets by remember { mutableStateOf<List<VaultEntry>?>(null) }
    var pendingFolderAction by remember { mutableStateOf<PendingFolderAction?>(null) }
    var showNewFolderDialog by remember { mutableStateOf(false) }
    var showEmptyTrashConfirm by remember { mutableStateOf(false) }
    var propertiesEntity by remember { mutableStateOf<RecentFileEntity?>(null) }

    // Sub-screen data caches
    var photoAlbums by remember { mutableStateOf<List<PhotoAlbum>>(emptyList()) }
    var albumPhotos by remember { mutableStateOf<List<MediaEntry>>(emptyList()) }
    var categoryEntries by remember { mutableStateOf<List<MediaEntry>>(emptyList()) }
    var folderFiles by remember { mutableStateOf<List<File>>(emptyList()) }
    var trashFiles by remember { mutableStateOf<List<File>>(emptyList()) }
    var vaultEntries by remember { mutableStateOf<List<VaultEntry>>(emptyList()) }
    var isSubLoading by remember { mutableStateOf(false) }

    fun pushRoute(route: FileManagerRoute) {
        isSelectionMode = false
        selectedPaths = emptySet()
        onRouteStackChange(routeStack + route)
    }

    fun openSearchHub(initialQuery: String = searchQuery) {
        val cleaned = routeStack.filterNot { it is FileManagerRoute.SearchResults }
        onRouteStackChange(cleaned + FileManagerRoute.SearchResults(initialQuery))
    }

    fun popRoute() {
        isSelectionMode = false
        selectedPaths = emptySet()
        if (currentRoute is FileManagerRoute.SearchResults) {
            searchQuery = ""
            searchTypeFilter = SearchTypeFilter.ALL
        }
        if (currentRoute is FileManagerRoute.PrivateSafe) {
            isVaultUnlocked = false
            repository.clearVaultTempPreviews()
        }
        if (routeStack.size > 1) {
            onRouteStackChange(routeStack.dropLast(1))
        }
    }

    fun clearSelection() {
        isSelectionMode = false
        selectedPaths = emptySet()
    }

    fun toggleSelectPath(path: String) {
        isSelectionMode = true
        val next = selectedPaths.toMutableSet()
        if (!next.add(path)) {
            next.remove(path)
        }
        selectedPaths = next
        if (next.isEmpty()) isSelectionMode = false
    }

    fun toggleSelect(file: File) {
        toggleSelectPath(file.absolutePath)
    }

    fun selectAllPaths(paths: List<String>) {
        val distinct = paths.toSet()
        if (distinct.isEmpty()) {
            clearSelection()
        } else if (selectedPaths.size == distinct.size && selectedPaths.containsAll(distinct)) {
            clearSelection()
        } else {
            isSelectionMode = true
            selectedPaths = distinct
        }
    }

    fun selectAll(files: List<File>) {
        selectAllPaths(files.map { it.absolutePath })
    }

    val openFolderRoute: (File, String) -> Unit = { dir, title ->
        val next = FileManagerRoute.FolderBrowser(dir.absolutePath, title)
        val top = routeStack.lastOrNull()
        if (top !is FileManagerRoute.FolderBrowser || top.path != dir.absolutePath) {
            pushRoute(next)
        }
    }

    // Re-lock Private Safe automatically whenever leaving the PrivateSafe route
    LaunchedEffect(currentRoute) {
        if (currentRoute !is FileManagerRoute.PrivateSafe && isVaultUnlocked) {
            isVaultUnlocked = false
            repository.clearVaultTempPreviews()
        }
    }

    DisposableEffect(repository) {
        onDispose {
            repository.clearVaultTempPreviews()
        }
    }

    val mediaPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        hasMediaPermission = repository.hasStorageOrMediaPermission()
        hasFullFileAccess = repository.hasFullFileAccess()
        refreshTick++
    }

    val requestMediaPermissions: () -> Unit = {
        val perms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_MEDIA_AUDIO,
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
            )
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_MEDIA_AUDIO
            )
        } else {
            arrayOf(
                Manifest.permission.READ_EXTERNAL_STORAGE,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            )
        }
        mediaPermissionLauncher.launch(perms)
    }

    val requestAllFilesPermission: () -> Unit = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val appIntent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { context.startActivity(appIntent) }.onFailure {
                runCatching {
                    context.startActivity(
                        Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                    )
                }
            }
        } else {
            requestMediaPermissions()
        }
    }

    // Re-check permissions and refresh counts whenever Activity resumes
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasMediaPermission = repository.hasStorageOrMediaPermission()
                hasFullFileAccess = repository.hasFullFileAccess()
                refreshTick++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Back press navigates inside File Manager stack first
    BackHandler(enabled = routeStack.size > 1 || isSelectionMode || searchQuery.isNotEmpty()) {
        when {
            isSelectionMode -> clearSelection()
            searchQuery.isNotEmpty() -> {
                searchQuery = ""
                if (currentRoute is FileManagerRoute.SearchResults && routeStack.size > 1) {
                    searchTypeFilter = SearchTypeFilter.ALL
                    onRouteStackChange(routeStack.dropLast(1))
                }
            }
            else -> popRoute()
        }
    }

    // Load dashboard storage & category counts
    LaunchedEffect(refreshTick, hasMediaPermission, hasFullFileAccess) {
        isLoadingCounts = true
        storageStats = repository.getStorageStats()
        categoryCounts = repository.getCategoryCounts()
        storageBreakdown = repository.getStorageBreakdown()
        isLoadingCounts = false
    }

    // Debounced search supporting text queries + category type filters + sort order
    LaunchedEffect(searchQuery, searchTypeFilter, searchSortOption, refreshTick) {
        val trimmed = searchQuery.trim()
        if (trimmed.isEmpty() && searchTypeFilter == SearchTypeFilter.ALL) {
            searchResults = emptyList()
            isSearching = false
            return@LaunchedEffect
        }
        isSearching = true
        if (trimmed.isNotEmpty()) delay(170L)
        searchResults = repository.searchDeviceFiles(trimmed, searchTypeFilter, searchSortOption)
        isSearching = false
    }

    // Load data for active sub-route
    LaunchedEffect(currentRoute, sortOption, showHiddenFiles, isVaultUnlocked, refreshTick) {
        when (val route = currentRoute) {
            is FileManagerRoute.Dashboard -> Unit
            is FileManagerRoute.SearchResults -> Unit
            is FileManagerRoute.PhotoAlbums -> {
                isSubLoading = true
                photoAlbums = repository.loadPhotoAlbums()
                isSubLoading = false
            }
            is FileManagerRoute.AlbumPhotos -> {
                isSubLoading = true
                albumPhotos = if (route.album.id == "__ALL_PHOTOS__") {
                    repository.loadAllPhotos()
                } else {
                    repository.loadPhotosInAlbum(route.album)
                }
                isSubLoading = false
            }
            is FileManagerRoute.CategoryList -> {
                isSubLoading = true
                categoryEntries = repository.loadCategoryEntries(route.category)
                isSubLoading = false
            }
            is FileManagerRoute.FolderBrowser -> {
                isSubLoading = true
                val dir = File(route.path)
                if (!dir.exists() && (
                        route.path == repository.resolveWhatsAppDir().absolutePath ||
                            route.path == repository.resolveDownloadsDir().absolutePath ||
                            route.path == repository.resolveBluetoothDir().absolutePath
                        )
                ) {
                    folderFiles = emptyList()
                } else {
                    folderFiles = repository.listDirectory(dir, sortOption, showHiddenFiles)
                }
                isSubLoading = false
            }
            is FileManagerRoute.PrivateSafe -> {
                if (isVaultUnlocked) {
                    isSubLoading = true
                    vaultEntries = repository.listVaultEntries(sortOption)
                    isSubLoading = false
                } else {
                    vaultEntries = emptyList()
                    isSubLoading = false
                }
            }
            is FileManagerRoute.Trash -> {
                isSubLoading = true
                trashFiles = repository.listDirectory(repository.trashDir, sortOption, showHidden = true)
                isSubLoading = false
            }
        }
    }

    val handleFileAction: (File, BrowserFileAction) -> Unit = { file, action ->
        when (action) {
            BrowserFileAction.OPEN -> {
                if (file.isDirectory) {
                    openFolderRoute(file, file.name)
                } else {
                    onOpenFileEntity(file.toRecentFileEntity())
                }
            }
            BrowserFileAction.OPEN_FOLDER -> {
                val targetDir = if (file.isDirectory) file else file.parentFile
                if (targetDir != null && targetDir.exists()) {
                    searchQuery = ""
                    searchTypeFilter = SearchTypeFilter.ALL
                    openFolderRoute(targetDir, targetDir.name.ifBlank { "Folder" })
                } else {
                    Toast.makeText(context, "Containing folder unavailable", Toast.LENGTH_SHORT).show()
                }
            }
            BrowserFileAction.SHARE -> shareFileItem(context, file)
            BrowserFileAction.RENAME -> renameTarget = file
            BrowserFileAction.COPY -> pendingFolderAction = PendingFolderAction.Copy(listOf(file))
            BrowserFileAction.MOVE -> pendingFolderAction = PendingFolderAction.Move(listOf(file))
            BrowserFileAction.MOVE_TO_SAFE -> {
                scope.launch {
                    val res = repository.moveToPrivateSafe(listOf(file))
                    Toast.makeText(
                        context,
                        if (res.successfulCount > 0) "Encrypted & moved to Private Safe" else res.errors.firstOrNull() ?: "Move to Safe failed",
                        Toast.LENGTH_SHORT
                    ).show()
                    clearSelection()
                    refreshTick++
                }
            }
            BrowserFileAction.RESTORE -> {
                scope.launch {
                    val res = if (currentRoute is FileManagerRoute.Trash) {
                        repository.restoreFromTrash(listOf(file))
                    } else {
                        repository.restoreFromPrivateSafe(listOf(file))
                    }
                    Toast.makeText(
                        context,
                        if (res.successfulCount > 0) "Restored" else res.errors.firstOrNull() ?: "Restore failed",
                        Toast.LENGTH_SHORT
                    ).show()
                    clearSelection()
                    refreshTick++
                }
            }
            BrowserFileAction.PROPERTIES -> propertiesEntity = file.toRecentFileEntity()
            BrowserFileAction.DELETE -> pendingDeleteTargets = listOf(file)
        }
    }

    val handleOpenVaultEntry: (VaultEntry) -> Unit = { entry ->
        if (entry.isDirectory) {
            Toast.makeText(context, "Restore folder from Safe to browse its contents", Toast.LENGTH_SHORT).show()
        } else {
            scope.launch {
                repository.prepareVaultPreviewFile(entry)
                    .onSuccess { tempFile ->
                        onOpenFileEntity(
                            RecentFileEntity(
                                name = entry.displayName,
                                path = tempFile.absolutePath,
                                extension = entry.extension,
                                size = entry.originalSize,
                                lastOpened = entry.originalModified.takeIf { it > 0L } ?: entry.encryptedAt
                            )
                        )
                    }
                    .onFailure { err ->
                        Toast.makeText(context, err.message ?: "Unable to decrypt file", Toast.LENGTH_SHORT).show()
                    }
            }
        }
    }

    val handleVaultEntryAction: (VaultEntry, BrowserFileAction) -> Unit = { entry, action ->
        when (action) {
            BrowserFileAction.OPEN -> handleOpenVaultEntry(entry)
            BrowserFileAction.RESTORE -> {
                scope.launch {
                    val res = repository.restoreVaultEntries(listOf(entry))
                    Toast.makeText(
                        context,
                        if (res.successfulCount > 0) "Decrypted & restored ${entry.displayName}" else res.errors.firstOrNull() ?: "Restore failed",
                        Toast.LENGTH_SHORT
                    ).show()
                    clearSelection()
                    refreshTick++
                }
            }
            BrowserFileAction.PROPERTIES -> {
                propertiesEntity = RecentFileEntity(
                    name = entry.displayName,
                    path = entry.originalPath.ifBlank { entry.vaultFile.absolutePath },
                    extension = entry.extension,
                    size = entry.originalSize,
                    lastOpened = entry.originalModified.takeIf { it > 0L } ?: entry.encryptedAt
                )
            }
            BrowserFileAction.DELETE -> pendingVaultDeleteTargets = listOf(entry)
            else -> Unit
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(if (isMaximized) MaterialTheme.colorScheme.background else Color.Transparent)
            .then(if (isMaximized) Modifier.statusBarsPadding() else Modifier)
            .testTag("file_manager_workspace")
    ) {
        // Shared Top Bar: Enhanced Search Bar + Compact Maximize/Minimize Icon
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (isMaximized) {
                        Modifier
                            .widthIn(max = 680.dp)
                            .align(Alignment.CenterHorizontally)
                            .padding(horizontal = 18.dp, vertical = 10.dp)
                    } else {
                        Modifier.padding(bottom = 8.dp)
                    }
                )
        ) {
            FileManagerTopBar(
                query = searchQuery,
                onQueryChange = { newQuery ->
                    searchQuery = newQuery
                    if (newQuery.isNotBlank()) {
                        openSearchHub(newQuery)
                    } else if (currentRoute is FileManagerRoute.SearchResults && searchTypeFilter == SearchTypeFilter.ALL) {
                        // Keep Search Hub open so user can inspect recent queries or tap filter chips
                    }
                },
                onSubmitSearch = {
                    val clean = searchQuery.trim()
                    if (clean.isNotEmpty()) {
                        recentSearches = repository.saveRecentSearchQuery(clean)
                    }
                    openSearchHub(searchQuery)
                    keyboardController?.hide()
                },
                onOpenSearchFilters = {
                    openSearchHub(searchQuery)
                },
                hasActiveFilter = searchTypeFilter != SearchTypeFilter.ALL,
                isMaximized = isMaximized,
                onToggleMaximize = onToggleMaximize
            )
        }

        // Main Content Area
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .then(
                    if (isMaximized) {
                        Modifier
                            .widthIn(max = 680.dp)
                            .align(Alignment.CenterHorizontally)
                    } else {
                        Modifier
                    }
                )
        ) {
            when (val route = currentRoute) {
                is FileManagerRoute.Dashboard -> {
                    FileManagerDashboard(
                        storageStats = storageStats,
                        storageBreakdown = storageBreakdown,
                        counts = categoryCounts,
                        isLoadingCounts = isLoadingCounts,
                        isMaximized = isMaximized,
                        hasMediaPermission = hasMediaPermission,
                        hasFullFileAccess = hasFullFileAccess,
                        onRequestMediaPermission = requestMediaPermissions,
                        onRequestAllFilesAccess = requestAllFilesPermission,
                        onOpenCategory = { category ->
                            if (category == FileManagerCategory.PHOTOS) {
                                pushRoute(FileManagerRoute.PhotoAlbums)
                            } else {
                                pushRoute(FileManagerRoute.CategoryList(category))
                            }
                        },
                        onOpenWhatsApp = {
                            openFolderRoute(repository.resolveWhatsAppDir(), "WhatsApp")
                        },
                        onOpenDownloads = {
                            openFolderRoute(repository.resolveDownloadsDir(), "Downloads")
                        },
                        onOpenBluetooth = {
                            openFolderRoute(repository.resolveBluetoothDir(), "Bluetooth")
                        },
                        onOpenPrivateSafe = {
                            pushRoute(FileManagerRoute.PrivateSafe)
                        },
                        onOpenTrash = {
                            pushRoute(FileManagerRoute.Trash)
                        },
                        onOpenInternalStorage = {
                            openFolderRoute(repository.rootStorageDir, "Internal Storage")
                        }
                    )
                }

                is FileManagerRoute.PhotoAlbums -> {
                    PhotoAlbumsView(
                        albums = photoAlbums,
                        totalPhotos = categoryCounts.photos,
                        isLoading = isSubLoading,
                        isMaximized = isMaximized,
                        onBack = ::popRoute,
                        onRefresh = { refreshTick++ },
                        onOpenAllPhotos = {
                            pushRoute(
                                FileManagerRoute.AlbumPhotos(
                                    PhotoAlbum(
                                        id = "__ALL_PHOTOS__",
                                        name = "All Photos",
                                        folderPath = "",
                                        coverPath = "",
                                        coverUri = null,
                                        count = categoryCounts.photos,
                                        latestModified = 0L
                                    )
                                )
                            )
                        },
                        onOpenAlbum = { album ->
                            pushRoute(FileManagerRoute.AlbumPhotos(album))
                        }
                    )
                }

                is FileManagerRoute.AlbumPhotos -> {
                    AlbumPhotosGridView(
                        title = route.album.name,
                        photos = albumPhotos,
                        isLoading = isSubLoading,
                        isMaximized = isMaximized,
                        selectedPaths = selectedPaths,
                        isSelectionMode = isSelectionMode,
                        onBack = ::popRoute,
                        onClearSelection = ::clearSelection,
                        onSelectAll = ::selectAll,
                        onRefresh = { refreshTick++ },
                        onToggleSelect = ::toggleSelect,
                        onOpenMedia = { entry -> onOpenFileEntity(entry.toRecentFileEntity()) },
                        onFileAction = handleFileAction
                    )
                }

                is FileManagerRoute.CategoryList -> {
                    if (route.category == FileManagerCategory.VIDEOS) {
                        VideosBrowserView(
                            videos = categoryEntries,
                            repository = repository,
                            isLoading = isSubLoading,
                            isMaximized = isMaximized,
                            sortOption = sortOption,
                            selectedPaths = selectedPaths,
                            isSelectionMode = isSelectionMode,
                            onBack = ::popRoute,
                            onSortChange = { sortOption = it },
                            onClearSelection = ::clearSelection,
                            onSelectAll = ::selectAll,
                            onRefresh = { refreshTick++ },
                            onToggleSelect = ::toggleSelect,
                            onOpenMedia = { entry -> onOpenFileEntity(entry.toRecentFileEntity()) },
                            onFileAction = handleFileAction
                        )
                    } else {
                        MediaCategoryListView(
                            category = route.category,
                            entries = categoryEntries,
                            isLoading = isSubLoading,
                            isMaximized = isMaximized,
                            sortOption = sortOption,
                            selectedPaths = selectedPaths,
                            isSelectionMode = isSelectionMode,
                            onBack = ::popRoute,
                            onSortChange = { sortOption = it },
                            onClearSelection = ::clearSelection,
                            onSelectAll = ::selectAll,
                            onRefresh = { refreshTick++ },
                            onToggleSelect = ::toggleSelect,
                            onOpenMedia = { entry -> onOpenFileEntity(entry.toRecentFileEntity()) },
                            onFileAction = handleFileAction
                        )
                    }
                }

                is FileManagerRoute.FolderBrowser -> {
                    FolderBrowserView(
                        currentPath = route.path,
                        rootPath = repository.rootStorageDir.absolutePath,
                        title = route.title,
                        files = folderFiles,
                        isLoading = isSubLoading,
                        isMaximized = isMaximized,
                        sortOption = sortOption,
                        isGridView = folderGridView,
                        showHiddenFiles = showHiddenFiles,
                        selectedPaths = selectedPaths,
                        isSelectionMode = isSelectionMode,
                        onBack = ::popRoute,
                        onNavigateFolder = { dir -> openFolderRoute(dir, dir.name) },
                        onSortChange = { sortOption = it },
                        onToggleGrid = { folderGridView = !folderGridView },
                        onToggleHidden = { showHiddenFiles = !showHiddenFiles },
                        onClearSelection = ::clearSelection,
                        onSelectAll = ::selectAll,
                        onNewFolderClick = { showNewFolderDialog = true },
                        onOpenSafeShortcut = { pushRoute(FileManagerRoute.PrivateSafe) },
                        onRefresh = { refreshTick++ },
                        onToggleSelect = ::toggleSelect,
                        onOpenFile = { file -> onOpenFileEntity(file.toRecentFileEntity()) },
                        onFileAction = handleFileAction
                    )
                }

                is FileManagerRoute.PrivateSafe -> {
                    PrivateSafeVaultView(
                        entries = vaultEntries,
                        authManager = repository.vaultAuthManager,
                        encryptedCount = categoryCounts.safe,
                        isUnlocked = isVaultUnlocked,
                        isLoading = isSubLoading,
                        isMaximized = isMaximized,
                        selectedPaths = selectedPaths,
                        isSelectionMode = isSelectionMode,
                        onUnlocked = {
                            isVaultUnlocked = true
                            refreshTick++
                        },
                        onLockSafe = {
                            isVaultUnlocked = false
                            clearSelection()
                            repository.clearVaultTempPreviews()
                            Toast.makeText(context, "Private Safe locked", Toast.LENGTH_SHORT).show()
                        },
                        onChangeSafePin = { showChangePinDialog = true },
                        onBack = ::popRoute,
                        onClearSelection = ::clearSelection,
                        onSelectAll = { list -> selectAllPaths(list.map { it.vaultFile.absolutePath }) },
                        onBrowseToAddSafe = {
                            openFolderRoute(repository.rootStorageDir, "Internal Storage")
                        },
                        onRefresh = { refreshTick++ },
                        onToggleSelect = { entry -> toggleSelectPath(entry.vaultFile.absolutePath) },
                        onOpenEntry = handleOpenVaultEntry,
                        onEntryAction = handleVaultEntryAction
                    )
                }

                is FileManagerRoute.Trash -> {
                    TrashVaultView(
                        files = trashFiles,
                        isLoading = isSubLoading,
                        isMaximized = isMaximized,
                        selectedPaths = selectedPaths,
                        isSelectionMode = isSelectionMode,
                        onBack = ::popRoute,
                        onClearSelection = ::clearSelection,
                        onSelectAll = ::selectAll,
                        onEmptyTrash = { showEmptyTrashConfirm = true },
                        onRefresh = { refreshTick++ },
                        onToggleSelect = ::toggleSelect,
                        onOpenFile = { file -> onOpenFileEntity(file.toRecentFileEntity()) },
                        onFileAction = handleFileAction
                    )
                }

                is FileManagerRoute.SearchResults -> {
                    SearchResultsView(
                        query = searchQuery,
                        results = searchResults,
                        isSearching = isSearching,
                        isMaximized = isMaximized,
                        typeFilter = searchTypeFilter,
                        onTypeFilterChange = { searchTypeFilter = it },
                        searchSort = searchSortOption,
                        onSearchSortChange = { searchSortOption = it },
                        recentSearches = recentSearches,
                        onSelectRecentQuery = { picked ->
                            searchQuery = picked
                            recentSearches = repository.saveRecentSearchQuery(picked)
                            keyboardController?.hide()
                        },
                        onRemoveRecentQuery = { target ->
                            recentSearches = repository.removeRecentSearchQuery(target)
                        },
                        onClearRecentQueries = {
                            recentSearches = repository.clearRecentSearchQueries()
                        },
                        selectedPaths = selectedPaths,
                        isSelectionMode = isSelectionMode,
                        onBack = {
                            searchQuery = ""
                            searchTypeFilter = SearchTypeFilter.ALL
                            popRoute()
                        },
                        onClearSelection = ::clearSelection,
                        onSelectAll = ::selectAll,
                        onToggleSelect = ::toggleSelect,
                        onOpenFolder = { dir ->
                            if (searchQuery.trim().length >= 2) {
                                recentSearches = repository.saveRecentSearchQuery(searchQuery.trim())
                            }
                            searchQuery = ""
                            searchTypeFilter = SearchTypeFilter.ALL
                            openFolderRoute(dir, dir.name)
                        },
                        onOpenFile = { file ->
                            if (searchQuery.trim().length >= 2) {
                                recentSearches = repository.saveRecentSearchQuery(searchQuery.trim())
                            }
                            onOpenFileEntity(file.toRecentFileEntity())
                        },
                        onFileAction = handleFileAction
                    )
                }
            }
        }

        if (isSelectionMode && selectedPaths.isNotEmpty() && (currentRoute !is FileManagerRoute.PrivateSafe || isVaultUnlocked)) {
            val selectedFiles = selectedPaths.map { File(it) }
            val selectedVaultEntries = if (currentRoute is FileManagerRoute.PrivateSafe) {
                vaultEntries.filter { selectedPaths.contains(it.vaultFile.absolutePath) }
            } else {
                emptyList()
            }
            FileManagerBatchActionBar(
                selectedCount = selectedFiles.size,
                canShare = selectedFiles.any { it.isFile },
                inTrash = currentRoute is FileManagerRoute.Trash,
                inSafe = currentRoute is FileManagerRoute.PrivateSafe,
                onShare = { shareMultipleFiles(context, selectedFiles) },
                onCopy = { pendingFolderAction = PendingFolderAction.Copy(selectedFiles) },
                onMove = { pendingFolderAction = PendingFolderAction.Move(selectedFiles) },
                onMoveToSafe = {
                    scope.launch {
                        val res = repository.moveToPrivateSafe(selectedFiles)
                        val msg = if (res.successfulCount > 0) {
                            "Encrypted & moved ${res.successfulCount} item(s) to Private Safe"
                        } else {
                            res.errors.firstOrNull() ?: "Move to Safe failed"
                        }
                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                        clearSelection()
                        refreshTick++
                    }
                },
                onRestore = {
                    scope.launch {
                        val res = when (currentRoute) {
                            is FileManagerRoute.Trash -> repository.restoreFromTrash(selectedFiles)
                            is FileManagerRoute.PrivateSafe -> repository.restoreVaultEntries(selectedVaultEntries)
                            else -> repository.restoreFromPrivateSafe(selectedFiles)
                        }
                        val msg = if (res.successfulCount > 0) {
                            "Restored ${res.successfulCount} item(s)"
                        } else {
                            res.errors.firstOrNull() ?: "Restore failed"
                        }
                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                        clearSelection()
                        refreshTick++
                    }
                },
                onDelete = {
                    if (currentRoute is FileManagerRoute.PrivateSafe) {
                        pendingVaultDeleteTargets = selectedVaultEntries
                    } else {
                        pendingDeleteTargets = selectedFiles
                    }
                }
            )
        }
    }

    // ---- Dialogs & Sheets ----
    if (showChangePinDialog) {
        ChangeSafePinDialog(
            authManager = repository.vaultAuthManager,
            onDismiss = { showChangePinDialog = false },
            onPinUpdated = {
                showChangePinDialog = false
                Toast.makeText(context, "Private Safe PIN updated", Toast.LENGTH_SHORT).show()
            }
        )
    }

    if (showNewFolderDialog && currentRoute is FileManagerRoute.FolderBrowser) {
        val currentDir = File(currentRoute.path)
        NewFolderDialog(
            onDismiss = { showNewFolderDialog = false },
            onConfirm = { folderName ->
                showNewFolderDialog = false
                scope.launch {
                    repository.createFolder(currentDir, folderName)
                        .onSuccess {
                            Toast.makeText(context, "Created \"$folderName\"", Toast.LENGTH_SHORT).show()
                            refreshTick++
                        }
                        .onFailure { err ->
                            Toast.makeText(context, err.message ?: "Could not create folder", Toast.LENGTH_SHORT).show()
                        }
                }
            }
        )
    }

    renameTarget?.let { target ->
        RenameItemDialog(
            currentName = target.name,
            onDismiss = { renameTarget = null },
            onConfirm = { newName ->
                renameTarget = null
                scope.launch {
                    repository.renameItem(target, newName)
                        .onSuccess {
                            Toast.makeText(context, "Renamed to $newName", Toast.LENGTH_SHORT).show()
                            refreshTick++
                        }
                        .onFailure { err ->
                            Toast.makeText(context, err.message ?: "Rename failed", Toast.LENGTH_SHORT).show()
                        }
                }
            }
        )
    }

    pendingDeleteTargets?.let { targets ->
        val alreadyManaged = currentRoute is FileManagerRoute.Trash || currentRoute is FileManagerRoute.PrivateSafe
        DeleteConfirmDialog(
            itemCount = targets.size,
            alreadyInTrashOrSafe = alreadyManaged,
            onDismiss = { pendingDeleteTargets = null },
            onMoveToTrash = {
                pendingDeleteTargets = null
                scope.launch {
                    val res = repository.moveToTrash(targets)
                    val msg = if (res.successfulCount > 0) {
                        "Moved ${res.successfulCount} item(s) to Trash"
                    } else {
                        res.errors.firstOrNull() ?: "Move to Trash failed"
                    }
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    clearSelection()
                    refreshTick++
                }
            },
            onDeletePermanently = {
                pendingDeleteTargets = null
                scope.launch {
                    val res = repository.deletePermanently(targets)
                    val msg = if (res.successfulCount > 0) {
                        "Deleted ${res.successfulCount} item(s)"
                    } else {
                        res.errors.firstOrNull() ?: "Delete failed"
                    }
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    clearSelection()
                    refreshTick++
                }
            }
        )
    }

    pendingVaultDeleteTargets?.let { targets ->
        DeleteConfirmDialog(
            itemCount = targets.size,
            alreadyInTrashOrSafe = true,
            onDismiss = { pendingVaultDeleteTargets = null },
            onMoveToTrash = {},
            onDeletePermanently = {
                pendingVaultDeleteTargets = null
                scope.launch {
                    val res = repository.deleteVaultEntriesPermanently(targets)
                    val msg = if (res.successfulCount > 0) {
                        "Deleted ${res.successfulCount} encrypted item(s)"
                    } else {
                        res.errors.firstOrNull() ?: "Delete failed"
                    }
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    clearSelection()
                    refreshTick++
                }
            }
        )
    }

    if (showEmptyTrashConfirm) {
        AlertDialog(
            onDismissRequest = { showEmptyTrashConfirm = false },
            title = { Text("Empty Trash?", fontWeight = FontWeight.SemiBold) },
            text = { Text("All items in Recently deleted will be removed permanently.") },
            confirmButton = {
                Button(
                    onClick = {
                        showEmptyTrashConfirm = false
                        scope.launch {
                            val res = repository.emptyTrash()
                            Toast.makeText(context, "Removed ${res.successfulCount} item(s)", Toast.LENGTH_SHORT).show()
                            refreshTick++
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFC62828))
                ) {
                    Text("Empty Trash")
                }
            },
            dismissButton = {
                TextButton(onClick = { showEmptyTrashConfirm = false }) { Text("Cancel") }
            }
        )
    }

    pendingFolderAction?.let { action ->
        FolderDestinationPickerDialog(
            action = action,
            repository = repository,
            onDismiss = { pendingFolderAction = null },
            onSelectDestination = { destDir ->
                pendingFolderAction = null
                scope.launch {
                    val res = when (action) {
                        is PendingFolderAction.Copy -> repository.copyItems(action.files, destDir)
                        is PendingFolderAction.Move -> repository.moveItems(action.files, destDir)
                    }
                    val label = if (action is PendingFolderAction.Copy) "Copied" else "Moved"
                    val msg = if (res.successfulCount > 0) {
                        "$label ${res.successfulCount} item(s) to ${destDir.name}"
                    } else {
                        res.errors.firstOrNull() ?: "$label failed"
                    }
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    clearSelection()
                    refreshTick++
                }
            }
        )
    }

    propertiesEntity?.let { entity ->
        FilePropertiesBottomSheet(
            fileEntity = entity,
            onDismissRequest = { propertiesEntity = null }
        )
    }
}

@Composable
private fun FileManagerTopBar(
    query: String,
    onQueryChange: (String) -> Unit,
    onSubmitSearch: () -> Unit,
    onOpenSearchFilters: () -> Unit,
    hasActiveFilter: Boolean,
    isMaximized: Boolean,
    onToggleMaximize: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (isMaximized) 8.dp else 6.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(if (isMaximized) 15.dp else 13.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(
                width = if (isFocused || hasActiveFilter) 1.3.dp else 1.dp,
                color = if (isFocused || hasActiveFilter) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.72f)
                } else {
                    MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)
                }
            ),
            shadowElevation = if (isFocused) 1.5.dp else 0.5.dp,
            modifier = Modifier
                .weight(1f)
                .height(if (isMaximized) 44.dp else 40.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = 11.dp, end = 4.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Search,
                    contentDescription = null,
                    tint = if (isFocused) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.48f),
                    modifier = Modifier.size(17.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (query.isEmpty()) {
                        Text(
                            text = if (isMaximized) "Search files, .pdf, folders…" else "Search files, photos...",
                            fontSize = if (isMaximized) 13.5.sp else 12.sp,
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
                            fontSize = if (isMaximized) 14.sp else 12.5.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { isFocused = it.isFocused }
                            .testTag("fm_search_input")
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
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
                IconButton(
                    onClick = onOpenSearchFilters,
                    modifier = Modifier
                        .size(32.dp)
                        .testTag("fm_search_filter_button")
                ) {
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(
                                if (hasActiveFilter) {
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                } else {
                                    Color.Transparent
                                }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Tune,
                            contentDescription = "Search filters and recent history",
                            tint = if (hasActiveFilter) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface.copy(alpha = 0.56f)
                            },
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }

        // Compact Claude-styled Maximize / Minimize icon with accessible 44dp hit target
        IconButton(
            onClick = onToggleMaximize,
            modifier = Modifier
                .size(44.dp)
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
}
