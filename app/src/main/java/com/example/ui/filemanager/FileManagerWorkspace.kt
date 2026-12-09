package com.example.ui.filemanager

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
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
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.paging.compose.collectAsLazyPagingItems
import com.example.core.filemanager.FileManagerRepository
import com.example.core.filemanager.VaultEntry
import com.example.core.io.FolderSizeCalculator
import com.example.core.io.FolderSizeSessionCache
import com.example.data.RecentFileEntity
import com.example.data.filemanager.StorageVolumeInfo
import com.example.domain.filemanager.BoundedLruCache
import com.example.domain.filemanager.ConflictPolicy
import com.example.domain.filemanager.DirectoryListingResult
import com.example.domain.filemanager.FileOperationType
import com.example.domain.filemanager.StoragePermissionManager
import com.example.ui.component.FilePropertiesOverlayPanel
import com.example.ui.component.dismissTextToolbarOnOutsideTap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.util.Collections

private class RouteScrollCache(
    val positions: MutableMap<String, Pair<Int, Int>> = HashMap()
) {
    fun getIndex(key: String): Int = positions[key]?.first ?: 0
    fun getOffset(key: String): Int = positions[key]?.second ?: 0
    fun update(key: String, index: Int, offset: Int) {
        positions[key] = index to offset
    }

    companion object {
        val Saver: Saver<RouteScrollCache, String> = Saver(
            save = { cache ->
                val json = JSONObject()
                cache.positions.forEach { (k, pair) ->
                    json.put(k, "${pair.first}:${pair.second}")
                }
                json.toString()
            },
            restore = { raw ->
                val map = HashMap<String, Pair<Int, Int>>()
                runCatching {
                    val json = JSONObject(raw)
                    val keys = json.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val parts = json.optString(k).split(':')
                        if (parts.size == 2) {
                            val idx = parts[0].toIntOrNull() ?: 0
                            val off = parts[1].toIntOrNull() ?: 0
                            map[k] = idx to off
                        }
                    }
                }
                RouteScrollCache(map)
            }
        )
    }
}

private data class PendingConflictResolution(
    val operationType: FileOperationType,
    val sources: List<File>,
    val destinationDir: File,
    val conflictNames: List<String>
)

private data class ManagedPagingFlowEntry(
    val flow: Flow<PagingData<MediaEntry>>,
    val childScope: CoroutineScope
)

private class ManagedPagingFlowCache(
    maxEntries: Int,
    private val parentScope: CoroutineScope
) {
    private val lru = BoundedLruCache<String, ManagedPagingFlowEntry>(maxEntries) { _, evicted ->
        evicted.childScope.cancel()
    }

    fun getOrPut(
        key: String,
        factory: () -> Flow<PagingData<MediaEntry>>
    ): Flow<PagingData<MediaEntry>> {
        return lru.getOrPut(key) {
            val childScope = CoroutineScope(
                parentScope.coroutineContext + SupervisorJob(parentScope.coroutineContext[Job])
            )
            ManagedPagingFlowEntry(
                flow = factory().cachedIn(childScope),
                childScope = childScope
            )
        }.flow
    }

    fun removeByRoutePrefix(routeKey: String) {
        val prefix = "$routeKey|"
        val matching = lru.keysSnapshot().filter { it == routeKey || it.startsWith(prefix) }
        matching.forEach { lru.remove(it) }
    }

    fun clear() {
        lru.clear()
    }
}

private class LruSnapshotStateCache<T>(maxEntries: Int = 6) {
    private val stateMap = mutableStateMapOf<String, T>()
    private val lru = BoundedLruCache<String, Unit>(maxEntries) { evictedKey, _ ->
        stateMap.remove(evictedKey)
    }

    operator fun get(key: String): T? = stateMap[key]

    fun touch(key: String) {
        if (stateMap.containsKey(key)) {
            lru.put(key, Unit)
        }
    }

    operator fun set(key: String, value: T) {
        stateMap[key] = value
        lru.put(key, Unit)
    }

    fun remove(key: String) {
        lru.remove(key)
        stateMap.remove(key)
    }
}

@Composable
fun FileManagerWorkspace(
    routeStack: List<FileManagerRoute>,
    onRouteStackChange: (List<FileManagerRoute>) -> Unit,
    isMaximized: Boolean,
    onToggleMaximize: () -> Unit,
    onOpenFileEntity: (RecentFileEntity) -> Unit,
    modifier: Modifier = Modifier,
    isWorkspaceVisible: Boolean = true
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

    val engineCategoryStats by repository.categoryEngine.categoryStats.collectAsState()
    val activeOperationProgress by repository.operationRepository.operationProgress.collectAsState()

    val cachedSnapshot = remember(repository) { repository.getCachedDashboardSnapshot() }
    var storageStats by remember { mutableStateOf(cachedSnapshot?.storageStats ?: DeviceStorageStats()) }
    var storageBreakdown by remember { mutableStateOf(cachedSnapshot?.storageBreakdown ?: StorageBreakdown()) }
    var categoryCounts by remember {
        mutableStateOf(
            cachedSnapshot?.categoryCounts ?: engineCategoryStats?.let { stats ->
                CategoryCounts(
                    photos = stats.images.count,
                    videos = stats.videos.count,
                    audio = stats.audio.count,
                    documents = stats.documents.count,
                    apks = stats.apks.count,
                    archives = stats.archives.count
                )
            } ?: CategoryCounts()
        )
    }
    var removableVolumes by remember(repository) { mutableStateOf(repository.getRemovableVolumes()) }
    var isLoadingCounts by remember { mutableStateOf(cachedSnapshot == null && engineCategoryStats == null) }
    var refreshTick by remember { mutableIntStateOf(0) }
    var mutationTick by remember { mutableIntStateOf(0) }
    var forceDashboardRefreshTick by remember { mutableIntStateOf(0) }
    var handledForceTick by remember { mutableIntStateOf(0) }

    val snackbarHostState = remember { SnackbarHostState() }
    var undoSnackbarJob by remember { mutableStateOf<Job?>(null) }

    var sortOption by remember(repository) { mutableStateOf(repository.loadSortOption()) }
    var folderGridView by remember { mutableStateOf(false) }
    var showHiddenFiles by remember { mutableStateOf(false) }
    var docFilter by rememberSaveable { mutableStateOf("All") }
    var apkTab by rememberSaveable { mutableStateOf(ApkInstallTab.NOT_INSTALLED) }

    // Private Safe PIN lock session state (auto-locks when leaving PrivateSafe)
    var isVaultUnlocked by remember { mutableStateOf(false) }
    var showChangePinDialog by remember { mutableStateOf(false) }

    // Selection & dialogs state
    var isSelectionMode by remember { mutableStateOf(false) }
    var selectedPaths by remember { mutableStateOf<Set<String>>(emptySet()) }
    var activeDragBannerCount by remember { mutableStateOf<Int?>(null) }
    var searchBoundsInRoot by remember { mutableStateOf<Rect?>(null) }
    var renameTarget by remember { mutableStateOf<File?>(null) }
    var pendingDeleteTargets by remember { mutableStateOf<List<File>?>(null) }
    var pendingVaultDeleteTargets by remember { mutableStateOf<List<VaultEntry>?>(null) }
    var pendingFolderAction by remember { mutableStateOf<PendingFolderAction?>(null) }
    var pendingConflict by remember { mutableStateOf<PendingConflictResolution?>(null) }
    var showNewFolderDialog by remember { mutableStateOf(false) }
    var showEmptyTrashConfirm by remember { mutableStateOf(false) }
    var propertiesEntity by remember { mutableStateOf<RecentFileEntity?>(null) }
    var compressChoiceFiles by remember { mutableStateOf<List<File>?>(null) }
    var tagTargetFiles by remember { mutableStateOf<List<File>?>(null) }
    var showAddToSafePicker by remember { mutableStateOf(false) }
    var selectionSizeSummary by remember { mutableStateOf(SelectionSizeSummary()) }

    // Per-route scroll positions (survives Back, breadcrumb pops & rotation without recomposition jank)
    val scrollCache = rememberSaveable(saver = RouteScrollCache.Saver) { RouteScrollCache() }

    // Bounded cached Paging flows keyed by route + query options; evicted flows cancel their own child scopes
    val pagingFlowCache = remember(scope) { ManagedPagingFlowCache(maxEntries = 8, parentScope = scope) }
    val pagingLastMutationTick = remember { HashMap<String, Int>() }
    DisposableEffect(pagingFlowCache) {
        onDispose { pagingFlowCache.clear() }
    }

    // Bounded LRU (max 6) per-route data caches (prevent unbounded retention across navigation)
    var allTags by remember { mutableStateOf(repository.loadTags()) }
    var taggedCount by remember { mutableIntStateOf(repository.countAllTaggedFiles()) }
    val taggedFilesByRoute = remember { LruSnapshotStateCache<List<File>>(maxEntries = 6) }
    var photoAlbums by remember { mutableStateOf<List<PhotoAlbum>>(emptyList()) }
    val folderListingByRoute = remember { LruSnapshotStateCache<DirectoryListingResult>(maxEntries = 6) }
    var trashEntries by remember { mutableStateOf<List<FileManagerRepository.TrashItemEntry>>(emptyList()) }
    var vaultEntries by remember { mutableStateOf<List<VaultEntry>>(emptyList()) }
    var isSubLoading by remember { mutableStateOf(false) }

    fun dropRouteCaches(droppedRoutes: List<FileManagerRoute>) {
        droppedRoutes.forEach { dropped ->
            val key = dropped.stateKey()
            folderListingByRoute.remove(key)
            taggedFilesByRoute.remove(key)
            pagingFlowCache.removeByRoutePrefix(key)
            val prefix = "$key|"
            pagingLastMutationTick.keys.filter { it == key || it.startsWith(prefix) }
                .forEach { pagingLastMutationTick.remove(it) }
        }
    }

    fun triggerDataRefresh(invalidateDashboard: Boolean = false) {
        FolderSizeSessionCache.clear()
        if (invalidateDashboard) {
            repository.invalidateDashboardCache()
            forceDashboardRefreshTick++
        }
        allTags = repository.loadTags()
        taggedCount = repository.countAllTaggedFiles()
        removableVolumes = repository.getRemovableVolumes()
        mutationTick++
        refreshTick++
    }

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
            dropRouteCaches(listOf(currentRoute))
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

    fun ensurePathsSelected(paths: List<String>) {
        if (paths.isEmpty()) return
        isSelectionMode = true
        selectedPaths = selectedPaths + paths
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
        triggerDataRefresh(invalidateDashboard = true)
    }

    val safTreeLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val treeUri = result.data?.data
        if (treeUri != null) {
            val granted = repository.permissionManager.persistTreePermission(treeUri)
            if (granted) {
                Toast.makeText(context, "Folder access authorized", Toast.LENGTH_SHORT).show()
                triggerDataRefresh(invalidateDashboard = true)
            } else {
                Toast.makeText(context, "Could not persist folder access", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val requestMediaPermissions: () -> Unit = {
        mediaPermissionLauncher.launch(repository.permissionManager.getFallbackOrLegacyPermissions())
    }

    val requestAllFilesPermission: () -> Unit = {
        val intent = repository.permissionManager.buildAllFilesAccessIntent()
        if (intent != null) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(intent) }
        } else {
            requestMediaPermissions()
        }
    }

    // Re-check permissions, sync debounced ContentObserver, and refresh counts with lifecycle
    DisposableEffect(lifecycleOwner, isWorkspaceVisible) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    hasMediaPermission = repository.hasStorageOrMediaPermission()
                    hasFullFileAccess = repository.hasFullFileAccess()
                    removableVolumes = repository.getRemovableVolumes()
                    if (isWorkspaceVisible) {
                        repository.categoryEngine.startObserving {
                            mutationTick++
                            refreshTick++
                        }
                    }
                    refreshTick++
                }
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> {
                    repository.categoryEngine.stopObserving()
                }
                else -> Unit
            }
        }
        if (isWorkspaceVisible && lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            repository.categoryEngine.startObserving {
                mutationTick++
                refreshTick++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            repository.categoryEngine.stopObserving()
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Listen for SD card / USB OTG mount & unmount events only while FileManagerWorkspace is visible
    val latestRouteStack by rememberUpdatedState(routeStack)
    val latestOnRouteStackChange by rememberUpdatedState(onRouteStackChange)
    DisposableEffect(context, isWorkspaceVisible) {
        if (!isWorkspaceVisible) {
            onDispose {}
        } else {
            val mediaVolumeReceiver = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context?, intent: Intent?) {
                    val action = intent?.action ?: return
                    removableVolumes = repository.getRemovableVolumes()
                    val internalRootClean = repository.rootStorageDir.absolutePath.trimEnd('/')
                    val stackSnapshot = latestRouteStack
                    val unmountedRoutes = stackSnapshot.filterIsInstance<FileManagerRoute.FolderBrowser>().filter { r ->
                        val clean = r.path.trimEnd('/')
                        val isInternal = clean == internalRootClean || clean.startsWith("$internalRootClean/")
                        !isInternal && repository.volumeResolver.findVolumeForPath(r.path) == null
                    }
                    if (unmountedRoutes.isNotEmpty()) {
                        val droppedKeys = unmountedRoutes.map { it.stateKey() }.toSet()
                        dropRouteCaches(unmountedRoutes)
                        clearSelection()
                        val remaining = stackSnapshot.filter { it.stateKey() !in droppedKeys }
                            .ifEmpty { listOf(FileManagerRoute.Dashboard) }
                        latestOnRouteStackChange(remaining)
                        Toast.makeText(context, "External storage disconnected", Toast.LENGTH_SHORT).show()
                    } else if (action == Intent.ACTION_MEDIA_MOUNTED) {
                        removableVolumes = repository.getRemovableVolumes()
                    }
                    triggerDataRefresh(invalidateDashboard = true)
                }
            }
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_MEDIA_MOUNTED)
                addAction(Intent.ACTION_MEDIA_EJECT)
                addAction(Intent.ACTION_MEDIA_REMOVED)
                addDataScheme("file")
            }
            ContextCompat.registerReceiver(context, mediaVolumeReceiver, filter, ContextCompat.RECEIVER_EXPORTED)
            onDispose {
                runCatching { context.unregisterReceiver(mediaVolumeReceiver) }
            }
        }
    }

    // Emit instant optimistic/cached stats updates whenever MediaStoreCategoryEngine emits
    LaunchedEffect(engineCategoryStats) {
        val stats = engineCategoryStats ?: return@LaunchedEffect
        if (stats.updatedAtMs > 0L) {
            categoryCounts = categoryCounts.copy(
                photos = stats.images.count,
                videos = stats.videos.count,
                audio = stats.audio.count,
                documents = stats.documents.count,
                apks = stats.apks.count,
                archives = stats.archives.count
            )
            storageBreakdown = storageBreakdown.copy(
                photosBytes = stats.images.totalBytes,
                videosBytes = stats.videos.totalBytes,
                audioBytes = stats.audio.totalBytes,
                docsAndOtherBytes = stats.documents.totalBytes + stats.apks.totalBytes + stats.archives.totalBytes
            )
            isLoadingCounts = false
        }
    }

    // Back press closes properties overlay or navigates inside File Manager stack only while workspace is visible
    BackHandler(
        enabled = isWorkspaceVisible && (
            propertiesEntity != null ||
                pendingConflict != null ||
                routeStack.size > 1 ||
                isSelectionMode ||
                searchQuery.isNotEmpty()
            )
    ) {
        when {
            propertiesEntity != null -> propertiesEntity = null
            pendingConflict != null -> pendingConflict = null
            isSelectionMode -> clearSelection()
            searchQuery.isNotEmpty() -> {
                searchQuery = ""
                if (currentRoute is FileManagerRoute.SearchResults && routeStack.size > 1) {
                    searchTypeFilter = SearchTypeFilter.ALL
                    dropRouteCaches(listOf(currentRoute))
                    onRouteStackChange(routeStack.dropLast(1))
                }
            }
            else -> popRoute()
        }
    }

    // Load cached dashboard storage & category counts quickly without unnecessary full rescans
    LaunchedEffect(refreshTick, forceDashboardRefreshTick, hasMediaPermission, hasFullFileAccess) {
        if (storageStats.totalBytes == 0L) isLoadingCounts = true
        val force = forceDashboardRefreshTick > handledForceTick
        handledForceTick = forceDashboardRefreshTick
        val snapshot = repository.refreshDashboardSnapshot(forceRefresh = force)
        storageStats = snapshot.storageStats
        storageBreakdown = snapshot.storageBreakdown
        categoryCounts = snapshot.categoryCounts
        removableVolumes = repository.getRemovableVolumes()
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

    // Load cached/live data for active non-paged sub-route safely with cancellation cleanup
    LaunchedEffect(currentRoute, sortOption, showHiddenFiles, isVaultUnlocked, refreshTick) {
        when (val route = currentRoute) {
            is FileManagerRoute.Dashboard,
            is FileManagerRoute.SearchResults,
            is FileManagerRoute.AlbumPhotos,
            is FileManagerRoute.CategoryList -> {
                isSubLoading = false
            }
            is FileManagerRoute.PhotoAlbums -> {
                isSubLoading = photoAlbums.isEmpty()
                try {
                    photoAlbums = repository.loadPhotoAlbums()
                } finally {
                    isSubLoading = false
                }
            }
            is FileManagerRoute.FolderBrowser -> {
                val routeKey = route.stateKey()
                folderListingByRoute.touch(routeKey)
                isSubLoading = folderListingByRoute[routeKey] == null
                try {
                    val dir = File(route.path)
                    val internalClean = repository.rootStorageDir.absolutePath.trimEnd('/')
                    val cleanRoutePath = route.path.trimEnd('/')
                    val isInternalPath = cleanRoutePath == internalClean || cleanRoutePath.startsWith("$internalClean/")
                    val isRestricted = StoragePermissionManager.isScopedRestrictedDirectoryPath(route.path)
                    val mountedVolume = if (isInternalPath) null else repository.volumeResolver.findVolumeForPath(route.path)
                    if (!isInternalPath && mountedVolume == null && !isRestricted) {
                        folderListingByRoute[routeKey] = DirectoryListingResult(emptyList())
                    } else if (!dir.exists() && !isRestricted && (
                            route.path == repository.resolveWhatsAppDir().absolutePath ||
                                route.path == repository.resolveDownloadsDir().absolutePath ||
                                route.path == repository.resolveBluetoothDir().absolutePath
                            )
                    ) {
                        folderListingByRoute[routeKey] = DirectoryListingResult(emptyList())
                    } else {
                        folderListingByRoute[routeKey] = repository.listDirectoryItems(dir, sortOption, showHiddenFiles)
                    }
                } finally {
                    isSubLoading = false
                }
            }
            is FileManagerRoute.Tags -> {
                val routeKey = route.stateKey()
                taggedFilesByRoute.touch(routeKey)
                isSubLoading = taggedFilesByRoute[routeKey] == null
                try {
                    allTags = repository.loadTags()
                    taggedFilesByRoute[routeKey] = repository.getFilesForTag(route.selectedTagId, sortOption)
                    taggedCount = repository.countAllTaggedFiles()
                } finally {
                    isSubLoading = false
                }
            }
            is FileManagerRoute.PrivateSafe -> {
                if (isVaultUnlocked) {
                    isSubLoading = vaultEntries.isEmpty()
                    try {
                        vaultEntries = repository.listVaultEntries(sortOption)
                    } finally {
                        isSubLoading = false
                    }
                } else {
                    vaultEntries = emptyList()
                    isSubLoading = false
                }
            }
            is FileManagerRoute.Trash -> {
                isSubLoading = trashEntries.isEmpty()
                try {
                    trashEntries = repository.listTrashEntries(sortOption)
                } finally {
                    isSubLoading = false
                }
            }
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

    val promptInstallApk: (File) -> Unit = { file ->
        runCatching {
            val uri = androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }.onFailure {
            Toast.makeText(context, "Unable to install APK: ${it.message}", Toast.LENGTH_SHORT).show()
        }
    }

    val handleOpenFile: (File) -> Unit = { file ->
        if (file.extension.equals("apk", ignoreCase = true)) {
            promptInstallApk(file)
        } else {
            onOpenFileEntity(file.toRecentFileEntity())
        }
    }

    val handleOpenMedia: (MediaEntry) -> Unit = { entry ->
        val file = File(entry.path)
        if (file.extension.equals("apk", ignoreCase = true) || entry.extension.equals("apk", ignoreCase = true)) {
            promptInstallApk(file)
        } else {
            onOpenFileEntity(entry.toRecentFileEntity())
        }
    }

    val enqueueBatchFileOperation: (FileOperationType, List<File>, File?, ConflictPolicy) -> Unit =
        { opType, sources, destinationDir, policy ->
            scope.launch {
                clearSelection()
                repository.operationRepository.enqueueBatchOperation(
                    type = opType,
                    sources = sources,
                    destinationDir = destinationDir,
                    conflictPolicy = policy,
                    onCompleted = { finished ->
                        val msg = when {
                            finished.isCancelled -> "${opType.label} cancelled"
                            finished.failedCount > 0 ->
                                "${opType.label}: ${finished.successfulCount} done, ${finished.failedCount} failed"
                            finished.skippedCount > 0 ->
                                "${opType.label}: ${finished.successfulCount} done, ${finished.skippedCount} skipped"
                            else -> "${opType.label} complete (${finished.successfulCount} item(s))"
                        }
                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                        triggerDataRefresh(invalidateDashboard = false)
                    }
                )
            }
        }

    val handleBrowserFileAction: (File, BrowserFileAction) -> Unit = { file, action ->
        when (action) {
            BrowserFileAction.OPEN -> handleOpenFile(file)
            BrowserFileAction.OPEN_FOLDER -> {
                file.parentFile?.let { parent -> openFolderRoute(parent, parent.name.ifBlank { "Folder" }) }
            }
            BrowserFileAction.SHARE -> shareMultipleFiles(context, listOf(file))
            BrowserFileAction.RENAME -> renameTarget = file
            BrowserFileAction.COPY -> pendingFolderAction = PendingFolderAction.Copy(listOf(file))
            BrowserFileAction.MOVE -> pendingFolderAction = PendingFolderAction.Move(listOf(file))
            BrowserFileAction.MOVE_TO_SAFE -> {
                scope.launch {
                    val res = repository.moveToPrivateSafe(listOf(file))
                    val msg = if (res.successfulCount > 0) {
                        "Encrypted ${file.name} in Private Safe"
                    } else {
                        res.errors.firstOrNull() ?: "Encryption failed"
                    }
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    triggerDataRefresh(invalidateDashboard = false)
                }
            }
            BrowserFileAction.RESTORE -> {
                scope.launch {
                    val res = repository.restoreFromTrash(listOf(file))
                    val msg = if (res.successfulCount > 0) {
                        "Restored ${file.name}"
                    } else {
                        res.errors.firstOrNull() ?: "Restore failed"
                    }
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    triggerDataRefresh(invalidateDashboard = false)
                }
            }
            BrowserFileAction.PROPERTIES -> propertiesEntity = file.toRecentFileEntity()
            BrowserFileAction.DELETE -> pendingDeleteTargets = listOf(file)
        }
    }

    val handleVaultEntryAction: (VaultEntry, BrowserFileAction) -> Unit = { entry, action ->
        when (action) {
            BrowserFileAction.OPEN -> handleOpenVaultEntry(entry)
            BrowserFileAction.RESTORE -> {
                scope.launch {
                    val res = repository.restoreVaultEntries(listOf(entry))
                    val msg = if (res.successfulCount > 0) {
                        "Restored ${entry.displayName}"
                    } else {
                        res.errors.firstOrNull() ?: "Restore failed"
                    }
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    triggerDataRefresh(invalidateDashboard = false)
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

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(if (isMaximized) MaterialTheme.colorScheme.background else Color.Transparent)
            .dismissTextToolbarOnOutsideTap(protectedBoundsInRoot = searchBoundsInRoot)
            .testTag("file_manager_workspace")
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .then(if (isMaximized) Modifier.statusBarsPadding() else Modifier)
        ) {
            // Dashboard Top Bar: Search Bar + Maximize/Minimize toggle (hidden inside sub-screens)
            if (currentRoute is FileManagerRoute.Dashboard) {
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
                        onToggleMaximize = onToggleMaximize,
                        onSearchBoundsChanged = { searchBoundsInRoot = it }
                    )
                }
            }

        // Main Content Area with per-route scroll state restoration
        LaunchedEffect(isSelectionMode, selectedPaths, currentRoute, vaultEntries) {
            if (!isSelectionMode || selectedPaths.isEmpty()) {
                selectionSizeSummary = SelectionSizeSummary()
                return@LaunchedEffect
            }
            val overrides = if (currentRoute is FileManagerRoute.PrivateSafe) {
                vaultEntries.associate { it.vaultFile.absolutePath to it.originalSize }
            } else {
                emptyMap()
            }
            FolderSizeCalculator.observeSelectionTotalBytes(
                paths = selectedPaths.toList(),
                overrideSizesByPath = overrides
            ).collect { progress ->
                selectionSizeSummary = SelectionSizeSummary(
                    totalBytes = progress.totalBytes,
                    isCalculating = !progress.isComplete
                )
            }
        }

        val saveableStateHolder = rememberSaveableStateHolder()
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
            val routeKey = currentRoute.stateKey()
            CompositionLocalProvider(LocalFileManagerSelectionSummary provides selectionSizeSummary) {
            saveableStateHolder.SaveableStateProvider(key = routeKey) {
            when (val route = currentRoute) {
                is FileManagerRoute.Dashboard -> {
                    val tagSummary = remember(allTags) {
                        allTags.take(3).joinToString(" · ") { it.name }
                    }
                    FileManagerDashboard(
                        storageStats = storageStats,
                        storageBreakdown = storageBreakdown,
                        counts = categoryCounts,
                        taggedCount = taggedCount,
                        tagSummary = tagSummary,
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
                        onOpenTags = {
                            pushRoute(FileManagerRoute.Tags())
                        },
                        onOpenPrivateSafe = {
                            pushRoute(FileManagerRoute.PrivateSafe)
                        },
                        onOpenTrash = {
                            pushRoute(FileManagerRoute.Trash)
                        },
                        onOpenInternalStorage = {
                            openFolderRoute(repository.rootStorageDir, "Internal Storage")
                        },
                        removableVolumes = removableVolumes,
                        onOpenVolume = { vol ->
                            val latestVol = repository.getRemovableVolumes().firstOrNull { it.rootPath == vol.rootPath }
                            val volDir = File(vol.rootPath)
                            if (latestVol == null || !latestVol.isMounted || !volDir.exists()) {
                                removableVolumes = repository.getRemovableVolumes()
                                Toast.makeText(context, "${vol.label} is not mounted", Toast.LENGTH_SHORT).show()
                            } else {
                                openFolderRoute(volDir, vol.label)
                            }
                        }
                    )
                }

                is FileManagerRoute.PhotoAlbums -> {
                    PhotoAlbumsView(
                        albums = photoAlbums,
                        totalPhotos = categoryCounts.photos,
                        isLoading = isSubLoading,
                        isMaximized = isMaximized,
                        onToggleMaximize = onToggleMaximize,
                        onBack = ::popRoute,
                        onRefresh = { triggerDataRefresh(invalidateDashboard = true) },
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
                        },
                        initialScrollIndex = scrollCache.getIndex(routeKey),
                        initialScrollOffset = scrollCache.getOffset(routeKey),
                        onScrollPositionChanged = { idx, off -> scrollCache.update(routeKey, idx, off) }
                    )
                }

                is FileManagerRoute.AlbumPhotos -> {
                    val pagingKey = "${routeKey}|$sortOption"
                    val albumFlow = remember(pagingKey) {
                        pagingFlowCache.getOrPut(pagingKey) {
                            pagingLastMutationTick[pagingKey] = mutationTick
                            repository.pagedAlbumPhotosFlow(route.album, sortOption)
                        }
                    }
                    val lazyPhotos = albumFlow.collectAsLazyPagingItems()
                    LaunchedEffect(mutationTick, pagingKey) {
                        val lastSeen = pagingLastMutationTick[pagingKey] ?: mutationTick
                        if (mutationTick > lastSeen) {
                            pagingLastMutationTick[pagingKey] = mutationTick
                            lazyPhotos.refresh()
                        }
                    }
                    AlbumPhotosGridView(
                        title = route.album.name,
                        photos = lazyPhotos,
                        totalCount = if (route.album.id == "__ALL_PHOTOS__") categoryCounts.photos else route.album.count,
                        isMaximized = isMaximized,
                        onToggleMaximize = onToggleMaximize,
                        selectedPaths = selectedPaths,
                        isSelectionMode = isSelectionMode,
                        onBack = ::popRoute,
                        onClearSelection = ::clearSelection,
                        onSelectAllMatching = {
                            scope.launch {
                                selectAllPaths(repository.queryMatchingPathsForAlbum(route.album))
                            }
                        },
                        onRefresh = {
                            pagingLastMutationTick[pagingKey] = mutationTick
                            lazyPhotos.refresh()
                            triggerDataRefresh(invalidateDashboard = true)
                        },
                        onToggleSelect = ::toggleSelect,
                        onEnsurePathsSelected = ::ensurePathsSelected,
                        onDragBannerChange = { activeDragBannerCount = it },
                        onOpenMedia = handleOpenMedia,
                        initialScrollIndex = scrollCache.getIndex(routeKey),
                        initialScrollOffset = scrollCache.getOffset(routeKey),
                        onScrollPositionChanged = { idx, off -> scrollCache.update(routeKey, idx, off) }
                    )
                }

                is FileManagerRoute.CategoryList -> {
                    val activeDocFilter = if (route.category == FileManagerCategory.DOCUMENTS) docFilter else "All"
                    val activeApkTab = if (route.category == FileManagerCategory.APKS) apkTab else null
                    val pagingKey = "${routeKey}|$sortOption|$activeDocFilter|${activeApkTab?.name.orEmpty()}"
                    val categoryFlow = remember(pagingKey) {
                        pagingFlowCache.getOrPut(pagingKey) {
                            pagingLastMutationTick[pagingKey] = mutationTick
                            repository.pagedCategoryEntriesFlow(
                                category = route.category,
                                sortOption = sortOption,
                                docFilter = activeDocFilter,
                                apkTab = activeApkTab
                            )
                        }
                    }
                    val lazyEntries = categoryFlow.collectAsLazyPagingItems()
                    LaunchedEffect(mutationTick, pagingKey) {
                        val lastSeen = pagingLastMutationTick[pagingKey] ?: mutationTick
                        if (mutationTick > lastSeen) {
                            pagingLastMutationTick[pagingKey] = mutationTick
                            lazyEntries.refresh()
                        }
                    }
                    val expectedTotal = when (route.category) {
                        FileManagerCategory.PHOTOS -> categoryCounts.photos
                        FileManagerCategory.VIDEOS -> categoryCounts.videos
                        FileManagerCategory.AUDIO -> categoryCounts.audio
                        FileManagerCategory.DOCUMENTS -> categoryCounts.documents
                        FileManagerCategory.APKS -> categoryCounts.apks
                        FileManagerCategory.ARCHIVES -> categoryCounts.archives
                    }
                    if (route.category == FileManagerCategory.VIDEOS) {
                        VideosBrowserView(
                            videos = lazyEntries,
                            totalCount = expectedTotal,
                            isMaximized = isMaximized,
                            sortOption = sortOption,
                            selectedPaths = selectedPaths,
                            isSelectionMode = isSelectionMode,
                            onBack = ::popRoute,
                            onSortChange = {
                                sortOption = it
                                repository.saveSortOption(it)
                            },
                            onClearSelection = ::clearSelection,
                            onSelectAllMatching = {
                                scope.launch {
                                    selectAllPaths(repository.queryMatchingPathsForCategory(FileManagerCategory.VIDEOS))
                                }
                            },
                            onRefresh = {
                                pagingLastMutationTick[pagingKey] = mutationTick
                                lazyEntries.refresh()
                                triggerDataRefresh(invalidateDashboard = true)
                            },
                            onToggleSelect = ::toggleSelect,
                            onEnsurePathsSelected = ::ensurePathsSelected,
                            onDragBannerChange = { activeDragBannerCount = it },
                            onOpenMedia = handleOpenMedia,
                            onItemAction = { entry, action ->
                                if (action == BrowserFileAction.PROPERTIES) {
                                    propertiesEntity = entry.toRecentFileEntity()
                                } else {
                                    handleBrowserFileAction(entry.toFile(), action)
                                }
                            },
                            initialScrollIndex = scrollCache.getIndex(routeKey),
                            initialScrollOffset = scrollCache.getOffset(routeKey),
                            onScrollPositionChanged = { idx, off -> scrollCache.update(routeKey, idx, off) }
                        )
                    } else {
                        MediaCategoryListView(
                            category = route.category,
                            entries = lazyEntries,
                            totalCount = expectedTotal,
                            isMaximized = isMaximized,
                            sortOption = sortOption,
                            docFilter = docFilter,
                            onDocFilterChange = { docFilter = it },
                            apkTab = apkTab,
                            onApkTabChange = { apkTab = it },
                            selectedPaths = selectedPaths,
                            isSelectionMode = isSelectionMode,
                            onBack = ::popRoute,
                            onSortChange = {
                                sortOption = it
                                repository.saveSortOption(it)
                            },
                            onClearSelection = ::clearSelection,
                            onSelectAllMatching = {
                                scope.launch {
                                    selectAllPaths(
                                        repository.queryMatchingPathsForCategory(
                                            category = route.category,
                                            docFilter = activeDocFilter,
                                            apkTab = activeApkTab
                                        )
                                    )
                                }
                            },
                            onRefresh = {
                                pagingLastMutationTick[pagingKey] = mutationTick
                                lazyEntries.refresh()
                                triggerDataRefresh(invalidateDashboard = true)
                            },
                            onToggleSelect = ::toggleSelect,
                            onEnsurePathsSelected = ::ensurePathsSelected,
                            onDragBannerChange = { activeDragBannerCount = it },
                            onOpenMedia = handleOpenMedia,
                            onMediaAction = { entry, action ->
                                if (action == BrowserFileAction.PROPERTIES) {
                                    propertiesEntity = entry.toRecentFileEntity()
                                } else {
                                    handleBrowserFileAction(entry.toFile(), action)
                                }
                            },
                            initialScrollIndex = scrollCache.getIndex(routeKey),
                            initialScrollOffset = scrollCache.getOffset(routeKey),
                            onScrollPositionChanged = { idx, off -> scrollCache.update(routeKey, idx, off) }
                        )
                    }
                }

                is FileManagerRoute.FolderBrowser -> {
                    val activeListing = folderListingByRoute[routeKey] ?: DirectoryListingResult(emptyList())
                    val directItems = if (activeListing.activeSafUri != null) emptyList() else activeListing.items
                    val safItems = if (activeListing.activeSafUri != null) activeListing.items else emptyList()
                    val activeVolume = remember(route.path, removableVolumes) {
                        repository.volumeResolver.findVolumeForPath(route.path)
                    }
                    val browserRootPath = activeVolume?.rootPath ?: repository.rootStorageDir.absolutePath
                    val browserRootLabel = activeVolume?.label ?: "Internal Storage"
                    FolderBrowserView(
                        currentPath = route.path,
                        rootPath = browserRootPath,
                        rootLabel = browserRootLabel,
                        title = route.title,
                        items = directItems,
                        isLoading = isSubLoading,
                        isMaximized = isMaximized,
                        sortOption = sortOption,
                        isGridView = folderGridView,
                        showHiddenFiles = showHiddenFiles,
                        selectedPaths = selectedPaths,
                        isSelectionMode = isSelectionMode,
                        onBack = ::popRoute,
                        onNavigateFolder = { dir -> openFolderRoute(dir, dir.name) },
                        onBreadcrumbClick = { dir ->
                            clearSelection()
                            val nextStack = resolveBreadcrumbPopStack(
                                currentStack = routeStack,
                                targetPath = dir.absolutePath,
                                targetTitle = dir.name
                            )
                            val nextKeys = nextStack.map { it.stateKey() }.toSet()
                            dropRouteCaches(routeStack.filter { it.stateKey() !in nextKeys })
                            onRouteStackChange(nextStack)
                        },
                        onSortChange = {
                            sortOption = it
                            repository.saveSortOption(it)
                        },
                        onToggleGrid = { folderGridView = !folderGridView },
                        onToggleHidden = { showHiddenFiles = !showHiddenFiles },
                        onClearSelection = ::clearSelection,
                        onSelectAll = ::selectAll,
                        onNewFolderClick = { showNewFolderDialog = true },
                        onOpenSafeShortcut = { pushRoute(FileManagerRoute.PrivateSafe) },
                        onRefresh = { triggerDataRefresh(invalidateDashboard = true) },
                        onToggleSelect = ::toggleSelect,
                        onEnsurePathsSelected = ::ensurePathsSelected,
                        onDragBannerChange = { activeDragBannerCount = it },
                        onOpenFile = handleOpenFile,
                        onFileAction = handleBrowserFileAction,
                        requiresSafAuthorization = activeListing.requiresSafAuthorization,
                        safItems = safItems,
                        onAuthorizeSaf = {
                            val rel = StoragePermissionManager.extractRestrictedRelativePath(route.path)
                            val intent = if (rel != null) {
                                repository.permissionManager.buildOpenDocumentTreeIntent(rel)
                            } else {
                                repository.permissionManager.buildOpenVolumeTreeIntent(activeVolume?.uuid ?: activeVolume?.id)
                            }
                            safTreeLauncher.launch(intent)
                        },
                        onOpenSafItem = { item ->
                            if (item.isDirectory) {
                                openFolderRoute(File(route.path, item.name), item.name)
                            } else {
                                scope.launch {
                                    repository.prepareSafPreviewEntity(item)
                                        .onSuccess(onOpenFileEntity)
                                        .onFailure { err ->
                                            Toast.makeText(
                                                context,
                                                err.message ?: "Unable to open document",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                }
                            }
                        },
                        onSafItemProperties = { item ->
                            propertiesEntity = RecentFileEntity(
                                name = item.name,
                                path = item.path,
                                extension = item.extension,
                                size = item.sizeBytes,
                                lastOpened = item.lastModifiedMs,
                                sourceUri = item.contentUri
                            )
                        },
                        initialScrollIndex = scrollCache.getIndex(routeKey),
                        initialScrollOffset = scrollCache.getOffset(routeKey),
                        onScrollPositionChanged = { idx, off -> scrollCache.update(routeKey, idx, off) }
                    )
                }

                is FileManagerRoute.Tags -> {
                    val tagNameMap = remember(allTags) { allTags.associate { it.id to it.name } }
                    val routeTaggedFiles = taggedFilesByRoute[routeKey].orEmpty()
                    TagsBrowserView(
                        tags = allTags,
                        selectedTagId = route.selectedTagId,
                        files = routeTaggedFiles,
                        tagNamesForPath = { path ->
                            repository.getTagsForPath(path).mapNotNull { tagNameMap[it] }
                        },
                        isLoading = isSubLoading,
                        isMaximized = isMaximized,
                        sortOption = sortOption,
                        selectedPaths = selectedPaths,
                        isSelectionMode = isSelectionMode,
                        onSelectTag = { nextTagId ->
                            dropRouteCaches(listOf(route))
                            val updatedStack = routeStack.dropLast(1) + FileManagerRoute.Tags(nextTagId)
                            onRouteStackChange(updatedStack)
                        },
                        onRenameTag = { tag, newName ->
                            allTags = repository.renameTag(tag.id, newName)
                            refreshTick++
                        },
                        onCreateTag = { newName ->
                            allTags = repository.createTag(newName)
                            refreshTick++
                        },
                        onBack = ::popRoute,
                        onSortChange = {
                            sortOption = it
                            repository.saveSortOption(it)
                        },
                        onClearSelection = ::clearSelection,
                        onSelectAll = ::selectAll,
                        onRefresh = { triggerDataRefresh(invalidateDashboard = true) },
                        onToggleSelect = ::toggleSelect,
                        onEnsurePathsSelected = ::ensurePathsSelected,
                        onDragBannerChange = { activeDragBannerCount = it },
                        onOpenFolder = { dir -> openFolderRoute(dir, dir.name) },
                        onOpenFile = handleOpenFile,
                        onFileAction = handleBrowserFileAction,
                        initialScrollIndex = scrollCache.getIndex(routeKey),
                        initialScrollOffset = scrollCache.getOffset(routeKey),
                        onScrollPositionChanged = { idx, off -> scrollCache.update(routeKey, idx, off) }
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
                        onBrowseToAddSafe = { showAddToSafePicker = true },
                        onRefresh = { triggerDataRefresh(invalidateDashboard = true) },
                        onToggleSelect = { entry -> toggleSelectPath(entry.vaultFile.absolutePath) },
                        onEnsurePathsSelected = ::ensurePathsSelected,
                        onOpenEntry = handleOpenVaultEntry,
                        onEntryAction = handleVaultEntryAction,
                        initialScrollIndex = scrollCache.getIndex(routeKey),
                        initialScrollOffset = scrollCache.getOffset(routeKey),
                        onScrollPositionChanged = { idx, off -> scrollCache.update(routeKey, idx, off) }
                    )
                }

                is FileManagerRoute.Trash -> {
                    val trashFiles = remember(trashEntries) { trashEntries.map { it.file } }
                    val trashedAtByPath = remember(trashEntries) {
                        trashEntries.associate { it.file.absolutePath to it.trashedAtMs }
                    }
                    TrashVaultView(
                        files = trashFiles,
                        trashedAtByPath = trashedAtByPath,
                        isLoading = isSubLoading,
                        isMaximized = isMaximized,
                        selectedPaths = selectedPaths,
                        isSelectionMode = isSelectionMode,
                        onBack = ::popRoute,
                        onClearSelection = ::clearSelection,
                        onSelectAll = ::selectAll,
                        onEmptyTrash = { showEmptyTrashConfirm = true },
                        onRefresh = { triggerDataRefresh(invalidateDashboard = true) },
                        onToggleSelect = ::toggleSelect,
                        onEnsurePathsSelected = ::ensurePathsSelected,
                        onDragBannerChange = { activeDragBannerCount = it },
                        onOpenFile = handleOpenFile,
                        onFileAction = handleBrowserFileAction,
                        initialScrollIndex = scrollCache.getIndex(routeKey),
                        initialScrollOffset = scrollCache.getOffset(routeKey),
                        onScrollPositionChanged = { idx, off -> scrollCache.update(routeKey, idx, off) }
                    )
                }

                is FileManagerRoute.SearchResults -> {
                    SearchResultsView(
                        query = searchQuery,
                        onQueryChange = { searchQuery = it },
                        onSubmitSearch = {
                            val clean = searchQuery.trim()
                            if (clean.isNotEmpty()) {
                                recentSearches = repository.saveRecentSearchQuery(clean)
                            }
                            keyboardController?.hide()
                        },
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
                        onEnsurePathsSelected = ::ensurePathsSelected,
                        onDragBannerChange = { activeDragBannerCount = it },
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
                            handleOpenFile(file)
                        },
                        onFileAction = handleBrowserFileAction,
                        initialScrollIndex = scrollCache.getIndex(routeKey),
                        initialScrollOffset = scrollCache.getOffset(routeKey),
                        onScrollPositionChanged = { idx, off -> scrollCache.update(routeKey, idx, off) }
                    )
                }
            }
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
                selectedFiles = selectedFiles,
                inTrash = currentRoute is FileManagerRoute.Trash,
                inSafe = currentRoute is FileManagerRoute.PrivateSafe,
                onShare = { shareMultipleFiles(context, selectedFiles) },
                onTag = { tagTargetFiles = selectedFiles },
                onCopy = { pendingFolderAction = PendingFolderAction.Copy(selectedFiles) },
                onMove = { pendingFolderAction = PendingFolderAction.Move(selectedFiles) },
                onRename = { selectedFiles.firstOrNull()?.let { renameTarget = it } },
                onCompress = { compressChoiceFiles = selectedFiles },
                onOpenWith = { selectedFiles.firstOrNull()?.let { openFileWithSystem(context, it) } },
                onProperties = {
                    if (currentRoute is FileManagerRoute.PrivateSafe) {
                        selectedVaultEntries.firstOrNull()?.let { entry ->
                            propertiesEntity = RecentFileEntity(
                                name = entry.displayName,
                                path = entry.originalPath.ifBlank { entry.vaultFile.absolutePath },
                                extension = entry.extension,
                                size = entry.originalSize,
                                lastOpened = entry.originalModified.takeIf { it > 0L } ?: entry.encryptedAt
                            )
                        }
                    } else {
                        selectedFiles.firstOrNull()?.let { propertiesEntity = it.toRecentFileEntity() }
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
                        triggerDataRefresh(invalidateDashboard = false)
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
        } // end workspace Column

        CrossAppDragFloatingBanner(
            fileCount = activeDragBannerCount,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 18.dp)
        )

        activeOperationProgress?.let { opProgress ->
            FileOperationProgressBanner(
                progress = opProgress,
                onCancel = { repository.operationRepository.cancelActiveOperation() },
                onDismiss = { repository.operationRepository.dismissProgressBanner() },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 12.dp)
            )
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(
                    horizontal = 16.dp,
                    vertical = if (isSelectionMode || activeOperationProgress != null) 80.dp else 16.dp
                )
        )

        propertiesEntity?.let { entity ->
            FilePropertiesOverlayPanel(
                fileEntity = entity,
                onDismissRequest = { propertiesEntity = null },
                applyNavigationBarsPadding = isMaximized,
                modifier = Modifier.align(Alignment.BottomCenter)
            )
        }
    }

    val showTrashUndoSnackbar: (List<File>) -> Unit = { trashedItems ->
        if (trashedItems.isNotEmpty()) {
            undoSnackbarJob?.cancel()
            snackbarHostState.currentSnackbarData?.dismiss()
            undoSnackbarJob = scope.launch {
                val res = snackbarHostState.showSnackbar(
                    message = "Moved ${trashedItems.size} item(s) to Trash",
                    actionLabel = "UNDO",
                    duration = SnackbarDuration.Long
                )
                if (res == SnackbarResult.ActionPerformed) {
                    val restored = repository.restoreFromTrash(trashedItems)
                    val msg = if (restored.successfulCount > 0) {
                        "Restored ${restored.successfulCount} item(s)"
                    } else {
                        restored.errors.firstOrNull() ?: "Restore failed"
                    }
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    triggerDataRefresh(invalidateDashboard = false)
                }
            }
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
                            triggerDataRefresh(invalidateDashboard = false)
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
                            clearSelection()
                            triggerDataRefresh(invalidateDashboard = false)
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
                    val outcome = repository.moveToTrashWithPlan(targets)
                    val movedImmediately = outcome.immediateResult.affectedFiles
                    val undoBatch = Collections.synchronizedList(mutableListOf<File>())
                    undoBatch.addAll(movedImmediately)
                    clearSelection()
                    triggerDataRefresh(invalidateDashboard = false)
                    if (movedImmediately.isNotEmpty()) {
                        showTrashUndoSnackbar(synchronized(undoBatch) { undoBatch.toList() })
                    } else if (outcome.fallbackGroups.isEmpty()) {
                        Toast.makeText(
                            context,
                            outcome.immediateResult.errors.firstOrNull() ?: "Move to Trash failed",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    outcome.fallbackGroups.forEach { (destTrashDir, fallbackSources) ->
                        repository.operationRepository.enqueueBatchOperation(
                            type = FileOperationType.MOVE,
                            sources = fallbackSources,
                            destinationDir = destTrashDir,
                            conflictPolicy = ConflictPolicy.KEEP_BOTH,
                            isTrashMove = true,
                            onCompleted = { finished ->
                                val movedNow = finished.affectedPaths.map(::File).filter { it.exists() }
                                if (movedNow.isNotEmpty()) {
                                    undoBatch.addAll(movedNow)
                                    showTrashUndoSnackbar(synchronized(undoBatch) { undoBatch.toList() })
                                } else if (finished.failedCount > 0 || finished.isCancelled) {
                                    val msg = if (finished.isCancelled) {
                                        "Move to Trash cancelled"
                                    } else {
                                        "Move to Trash failed (${finished.failedCount})"
                                    }
                                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                }
                                triggerDataRefresh(invalidateDashboard = false)
                            }
                        )
                    }
                }
            },
            onDeletePermanently = {
                pendingDeleteTargets = null
                if (targets.size == 1 && targets.first().isFile) {
                    val single = targets.first()
                    scope.launch {
                        repository.operationRepository.deleteSingleItem(single)
                            .onSuccess {
                                Toast.makeText(context, "Deleted ${single.name}", Toast.LENGTH_SHORT).show()
                                clearSelection()
                                triggerDataRefresh(invalidateDashboard = false)
                            }
                            .onFailure { err ->
                                Toast.makeText(context, err.message ?: "Delete failed", Toast.LENGTH_SHORT).show()
                            }
                    }
                } else {
                    enqueueBatchFileOperation(FileOperationType.DELETE, targets, null, ConflictPolicy.REPLACE)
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
                    triggerDataRefresh(invalidateDashboard = false)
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
                            triggerDataRefresh(invalidateDashboard = false)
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
                when (action) {
                    is PendingFolderAction.Copy -> {
                        val conflicts = repository.operationRepository.detectConflicts(action.files, destDir)
                        if (conflicts.isNotEmpty()) {
                            pendingConflict = PendingConflictResolution(
                                operationType = FileOperationType.COPY,
                                sources = action.files,
                                destinationDir = destDir,
                                conflictNames = conflicts.map { it.name }
                            )
                        } else {
                            enqueueBatchFileOperation(FileOperationType.COPY, action.files, destDir, ConflictPolicy.KEEP_BOTH)
                        }
                    }
                    is PendingFolderAction.Move -> {
                        val conflicts = repository.operationRepository.detectConflicts(action.files, destDir)
                        if (conflicts.isNotEmpty()) {
                            pendingConflict = PendingConflictResolution(
                                operationType = FileOperationType.MOVE,
                                sources = action.files,
                                destinationDir = destDir,
                                conflictNames = conflicts.map { it.name }
                            )
                        } else {
                            enqueueBatchFileOperation(FileOperationType.MOVE, action.files, destDir, ConflictPolicy.KEEP_BOTH)
                        }
                    }
                    is PendingFolderAction.Compress -> {
                        scope.launch {
                            val res = repository.compressItems(action.files, destDir)
                            val msg = if (res.successfulCount > 0) {
                                "Compressed to ${res.affectedFiles.firstOrNull()?.name ?: "archive.zip"}"
                            } else {
                                res.errors.firstOrNull() ?: "Compression failed"
                            }
                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            clearSelection()
                            triggerDataRefresh(invalidateDashboard = false)
                        }
                    }
                }
            }
        )
    }

    pendingConflict?.let { conflict ->
        ConflictResolutionDialog(
            conflictNames = conflict.conflictNames,
            destinationFolderName = conflict.destinationDir.name.ifBlank { "destination" },
            onDismiss = { pendingConflict = null },
            onSelectPolicy = { chosenPolicy ->
                val active = conflict
                pendingConflict = null
                enqueueBatchFileOperation(
                    active.operationType,
                    active.sources,
                    active.destinationDir,
                    chosenPolicy
                )
            }
        )
    }

    compressChoiceFiles?.let { filesToCompress ->
        CompressDestinationChoiceDialog(
            selectedCount = filesToCompress.size,
            onDismiss = { compressChoiceFiles = null },
            onCompressToParentFolder = {
                compressChoiceFiles = null
                val destDir = filesToCompress.firstOrNull()?.parentFile?.takeIf { it.exists() && it.canWrite() }
                    ?: repository.resolveDownloadsDir().apply { if (!exists()) mkdirs() }
                scope.launch {
                    val res = repository.compressItems(filesToCompress, destDir)
                    val msg = if (res.successfulCount > 0) {
                        "Created ${res.affectedFiles.firstOrNull()?.name ?: "archive.zip"} in ${destDir.name}"
                    } else {
                        res.errors.firstOrNull() ?: "Compression failed"
                    }
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    clearSelection()
                    triggerDataRefresh(invalidateDashboard = false)
                }
            },
            onSelectFolder = {
                val files = filesToCompress
                compressChoiceFiles = null
                pendingFolderAction = PendingFolderAction.Compress(files)
            }
        )
    }

    tagTargetFiles?.let { filesToTag ->
        TagAssignmentDialog(
            selectedFiles = filesToTag,
            repository = repository,
            onDismiss = { tagTargetFiles = null },
            onTagsChanged = {
                allTags = repository.loadTags()
                taggedCount = repository.countAllTaggedFiles()
                refreshTick++
            }
        )
    }

    if (showAddToSafePicker) {
        AddToSafePickerDialog(
            repository = repository,
            onDismiss = { showAddToSafePicker = false },
            onLockSelectedFiles = { pickedFiles ->
                showAddToSafePicker = false
                scope.launch {
                    val res = repository.moveToPrivateSafe(pickedFiles)
                    val msg = if (res.successfulCount > 0) {
                        "Encrypted ${res.successfulCount} item(s) in Private Safe"
                    } else {
                        res.errors.firstOrNull() ?: "Encryption failed"
                    }
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    triggerDataRefresh(invalidateDashboard = false)
                }
            }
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
    onToggleMaximize: () -> Unit,
    onSearchBoundsChanged: (Rect) -> Unit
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
                .onGloballyPositioned { coords -> onSearchBoundsChanged(coords.boundsInRoot()) }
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

        CompactMaximizeToggleButton(
            isMaximized = isMaximized,
            onToggleMaximize = onToggleMaximize
        )
    }
}
