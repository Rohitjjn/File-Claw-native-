package com.example.ui.filemanager

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.MediaScannerConnection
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
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SnackbarVisuals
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
import androidx.paging.compose.collectAsLazyPagingItems
import com.example.core.archive.ArchiveLimitExceededException
import com.example.core.filemanager.FileManagerRepository
import com.example.core.filemanager.VaultEntry
import com.example.core.io.FolderSizeCalculator
import com.example.core.io.FolderSizeSessionCache
import com.example.data.RecentFileEntity
import com.example.data.filemanager.ArchiveExtractor
import com.example.data.filemanager.ArchiveInspectionResult
import com.example.data.filemanager.SupportedArchiveFormat
import com.example.domain.filemanager.CleanCategoryType
import com.example.domain.filemanager.CleanHeroState
import com.example.domain.filemanager.CleanScanRules
import com.example.domain.filemanager.ConflictPolicy
import com.example.domain.filemanager.DirectoryListingResult
import com.example.domain.filemanager.FileOperationType
import com.example.domain.filemanager.StoragePermissionManager
import com.example.ui.component.FilePropertiesOverlayPanel
import com.example.ui.component.dismissTextToolbarOnOutsideTap
import com.example.ui.component.formatFileSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import java.io.File
import java.util.Collections

private data class PendingConflictResolution(
    val operationType: FileOperationType,
    val sources: List<File>,
    val destinationDir: File,
    val conflictNames: List<String>
)

private data class PendingExtractPasswordState(
    val archives: List<File>,
    val destinationParentDir: File?,
    val inspection: ArchiveInspectionResult,
    val attemptsRemaining: Int = 3,
    val errorMessage: String? = null
)

private data class PendingExtractRatioState(
    val archives: List<File>,
    val destinationParentDir: File?,
    val password: String?,
    val inspection: ArchiveInspectionResult
)

private class ExtractCompletionSnackbarVisuals(
    override val message: String,
    val destFolder: File
) : SnackbarVisuals {
    override val actionLabel: String = "OPEN"
    override val withDismissAction: Boolean = false
    override val duration: SnackbarDuration = SnackbarDuration.Indefinite
}

@Composable
fun FileManagerWorkspace(
    routeStack: List<FileManagerRoute>,
    onRouteStackChange: (List<FileManagerRoute>) -> Unit,
    isMaximized: Boolean,
    onToggleMaximize: () -> Unit,
    onOpenFileEntity: (RecentFileEntity) -> Unit,
    modifier: Modifier = Modifier,
    isWorkspaceVisible: Boolean = true,
    session: FileManagerWorkspaceSession? = null
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()
    val activeSession = session ?: remember(context) {
        FileManagerWorkspaceSession(context.applicationContext)
    }
    if (session == null) {
        DisposableEffect(activeSession) {
            onDispose { activeSession.close() }
        }
    }
    val repository = activeSession.repository

    val currentRoute = routeStack.lastOrNull() ?: FileManagerRoute.Dashboard

    val engineCategoryStats by repository.categoryEngine.categoryStats.collectAsState()
    val activeOperationProgress by repository.operationRepository.operationProgress.collectAsState()
    val cleanState by activeSession.cleanScanEngine.uiState.collectAsState()

    val snackbarHostState = remember { SnackbarHostState() }
    var undoSnackbarJob by remember { mutableStateOf<Job?>(null) }

    var showChangePinDialog by remember { mutableStateOf(false) }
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
    var pendingExtractPassword by remember { mutableStateOf<PendingExtractPasswordState?>(null) }
    var pendingExtractRatio by remember { mutableStateOf<PendingExtractRatioState?>(null) }
    var showSearchFilterSheet by remember { mutableStateOf(false) }
    var searchRevision by remember { mutableIntStateOf(0) }
    var pendingSafeAuthAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var isMovingToSafe by remember { mutableStateOf(false) }
    var showExtractProgressModal by remember { mutableStateOf(false) }
    var trackedExtractArchiveName by remember { mutableStateOf("") }
    var isLaunchingExtract by remember { mutableStateOf(false) }

    var backgroundedArchiveWorkId by remember { mutableStateOf<String?>(null) }

    val scrollCache = activeSession.scrollCache
    val pagingFlowCache = activeSession.pagingFlowCache
    val pagingLastMutationTick = activeSession.pagingLastMutationTick
    val taggedFilesByRoute = activeSession.taggedFilesByRoute
    val folderListingByRoute = activeSession.folderListingByRoute
    var isSubLoading by remember { mutableStateOf(false) }

    LaunchedEffect(activeSession) {
        activeSession.hydrateInitialStateIfNeeded()
        activeSession.cleanScanEngine.hydrateFromRoom()
    }

    fun dropRouteCaches(droppedRoutes: List<FileManagerRoute>) {
        activeSession.dropRouteCaches(droppedRoutes)
    }

    fun triggerDataRefresh(invalidateDashboard: Boolean = false) {
        FolderSizeSessionCache.clear()
        if (invalidateDashboard) {
            repository.invalidateDashboardCache()
            activeSession.forceDashboardRefreshTick++
        }
        activeSession.sessionScope.launch {
            val (tags, count, volumes) = withContext(Dispatchers.IO) {
                Triple(
                    repository.loadTags(),
                    repository.countAllTaggedFilesAsync(forceRecheck = true),
                    repository.getRemovableVolumes()
                )
            }
            activeSession.allTags = tags
            activeSession.taggedCount = count
            activeSession.removableVolumes = volumes
            activeSession.mutationTick++
            activeSession.refreshTick++
        }
    }

    fun pushRoute(route: FileManagerRoute) {
        activeSession.clearSelection()
        onRouteStackChange(routeStack + route)
    }

    fun openSearchHub(initialQuery: String = activeSession.searchQuery) {
        val cleaned = routeStack.filterNot { it is FileManagerRoute.SearchResults }
        onRouteStackChange(cleaned + FileManagerRoute.SearchResults(initialQuery))
    }

    fun popRoute() {
        activeSession.clearSelection()
        if (currentRoute is FileManagerRoute.SearchResults) {
            activeSession.searchQuery = ""
            activeSession.searchTypeFilter = SearchTypeFilter.ALL
        }
        if (currentRoute is FileManagerRoute.PrivateSafe) {
            activeSession.isVaultUnlocked = false
            repository.clearVaultTempPreviews()
        }
        if (routeStack.size > 1) {
            dropRouteCaches(listOf(currentRoute))
            onRouteStackChange(routeStack.dropLast(1))
        }
    }

    fun clearSelection() {
        activeSession.clearSelection()
    }

    val replaceSelection: (Set<String>) -> Unit = { next ->
        activeSession.selectedPaths = next
        activeSession.isSelectionMode = next.isNotEmpty()
    }

    fun toggleSelectPath(path: String) {
        val next = activeSession.selectedPaths.toMutableSet()
        if (!next.add(path)) {
            next.remove(path)
        }
        replaceSelection(next)
    }

    fun toggleSelect(file: File) {
        toggleSelectPath(file.absolutePath)
    }

    fun ensurePathsSelected(paths: List<String>) {
        if (paths.isEmpty()) return
        replaceSelection(activeSession.selectedPaths + paths)
    }

    fun selectAllPaths(paths: List<String>) {
        val distinct = paths.toSet()
        if (distinct.isEmpty()) {
            clearSelection()
        } else if (activeSession.selectedPaths.size == distinct.size && activeSession.selectedPaths.containsAll(distinct)) {
            clearSelection()
        } else {
            replaceSelection(distinct)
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
        if (currentRoute !is FileManagerRoute.PrivateSafe && activeSession.isVaultUnlocked) {
            activeSession.isVaultUnlocked = false
            repository.clearVaultTempPreviews()
        }
        if (currentRoute !is FileManagerRoute.CleanDetail && activeSession.cleanSelectedPaths.isNotEmpty()) {
            activeSession.cleanSelectedPaths = emptySet()
        }
    }

    val mediaPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        activeSession.hasMediaPermission = repository.hasStorageOrMediaPermission()
        activeSession.hasFullFileAccess = repository.hasFullFileAccess()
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
                    activeSession.hasMediaPermission = repository.hasStorageOrMediaPermission()
                    activeSession.hasFullFileAccess = repository.hasFullFileAccess()
                    activeSession.sessionScope.launch {
                        activeSession.removableVolumes = withContext(Dispatchers.IO) {
                            repository.getRemovableVolumes()
                        }
                    }
                    if (isWorkspaceVisible) {
                        repository.categoryEngine.startObserving {
                            activeSession.mutationTick++
                            activeSession.refreshTick++
                        }
                    }
                    activeSession.refreshTick++
                }
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> {
                    repository.categoryEngine.stopObserving()
                }
                else -> Unit
            }
        }
        if (isWorkspaceVisible && lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            repository.categoryEngine.startObserving {
                activeSession.mutationTick++
                activeSession.refreshTick++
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
                    activeSession.sessionScope.launch {
                        val updatedVolumes = withContext(Dispatchers.IO) {
                            repository.getRemovableVolumes()
                        }
                        activeSession.removableVolumes = updatedVolumes
                        val internalRootClean = repository.rootStorageDir.absolutePath.trimEnd('/')
                        val stackSnapshot = latestRouteStack
                        val unmountedRoutes = stackSnapshot.filterIsInstance<FileManagerRoute.FolderBrowser>().filter { r ->
                            val clean = r.path.trimEnd('/')
                            val isInternal = clean == internalRootClean || clean.startsWith("$internalRootClean/")
                            !isInternal && withContext(Dispatchers.IO) {
                                repository.volumeResolver.findVolumeForPath(r.path) == null
                            }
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
                            activeSession.removableVolumes = updatedVolumes
                        }
                        triggerDataRefresh(invalidateDashboard = true)
                    }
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
            activeSession.categoryCounts = activeSession.categoryCounts.copy(
                photos = stats.images.count,
                videos = stats.videos.count,
                audio = stats.audio.count,
                documents = stats.documents.count,
                apks = stats.apks.count,
                archives = stats.archives.count
            )
            activeSession.storageBreakdown = activeSession.storageBreakdown.copy(
                photosBytes = stats.images.totalBytes,
                videosBytes = stats.videos.totalBytes,
                audioBytes = stats.audio.totalBytes,
                docsAndOtherBytes = stats.documents.totalBytes + stats.apks.totalBytes + stats.archives.totalBytes
            )
            activeSession.isLoadingCounts = false
        }
    }

    // Back press closes properties overlay or navigates inside File Manager stack only while workspace is visible
    BackHandler(
        enabled = isWorkspaceVisible && (
            propertiesEntity != null ||
                pendingConflict != null ||
                routeStack.size > 1 ||
                activeSession.isSelectionMode ||
                activeSession.cleanSelectedPaths.isNotEmpty() ||
                activeSession.searchQuery.isNotEmpty()
            )
    ) {
        when {
            propertiesEntity != null -> propertiesEntity = null
            pendingConflict != null -> pendingConflict = null
            activeSession.isSelectionMode -> clearSelection()
            activeSession.cleanSelectedPaths.isNotEmpty() -> activeSession.cleanSelectedPaths = emptySet()
            activeSession.searchQuery.isNotEmpty() -> {
                activeSession.searchQuery = ""
                if (currentRoute is FileManagerRoute.SearchResults && routeStack.size > 1) {
                    activeSession.searchTypeFilter = SearchTypeFilter.ALL
                    dropRouteCaches(listOf(currentRoute))
                    onRouteStackChange(routeStack.dropLast(1))
                }
            }
            else -> popRoute()
        }
    }

    // Load cached dashboard storage & category counts quickly without unnecessary full rescans
    LaunchedEffect(
        activeSession.refreshTick,
        activeSession.forceDashboardRefreshTick,
        activeSession.hasMediaPermission,
        activeSession.hasFullFileAccess
    ) {
        activeSession.hydrateInitialStateIfNeeded()
        if (activeSession.storageStats.totalBytes == 0L) activeSession.isLoadingCounts = true
        val force = activeSession.forceDashboardRefreshTick > activeSession.handledForceTick
        activeSession.handledForceTick = activeSession.forceDashboardRefreshTick
        val snapshot = repository.refreshDashboardSnapshot(forceRefresh = force)
        val volumes = withContext(Dispatchers.IO) { repository.getRemovableVolumes() }
        activeSession.storageStats = snapshot.storageStats
        activeSession.storageBreakdown = snapshot.storageBreakdown
        activeSession.categoryCounts = snapshot.categoryCounts
        activeSession.removableVolumes = volumes
        activeSession.isLoadingCounts = false
    }

    // Debounced search supporting text queries + category type filters + sort order
    LaunchedEffect(
        activeSession.searchQuery,
        activeSession.searchTypeFilter,
        activeSession.searchSortOption,
        activeSession.refreshTick
    ) {
        val requestRev = searchRevision + 1
        searchRevision = requestRev
        val trimmed = activeSession.searchQuery.trim()
        if (trimmed.isEmpty() && activeSession.searchTypeFilter == SearchTypeFilter.ALL) {
            activeSession.searchResults = emptyList()
            activeSession.isSearching = false
            return@LaunchedEffect
        }
        activeSession.isSearching = true
        if (trimmed.isNotEmpty()) delay(170L)
        val found = repository.searchDeviceFiles(
            trimmed,
            activeSession.searchTypeFilter,
            activeSession.searchSortOption
        )
        if (searchRevision == requestRev) {
            activeSession.searchResults = found
            activeSession.isSearching = false
        }
    }

    // Load cached/live data for active non-paged sub-route safely with cancellation cleanup
    LaunchedEffect(
        currentRoute,
        activeSession.internalStorageSort,
        activeSession.trashSort,
        activeSession.showHiddenFiles,
        activeSession.whatsAppShowHiddenFiles,
        activeSession.isVaultUnlocked,
        activeSession.refreshTick
    ) {
        when (val route = currentRoute) {
            is FileManagerRoute.Dashboard,
            is FileManagerRoute.SearchResults,
            is FileManagerRoute.AlbumPhotos,
            is FileManagerRoute.CategoryList -> {
                isSubLoading = false
            }
            is FileManagerRoute.PhotoAlbums -> {
                isSubLoading = activeSession.photoAlbums.isEmpty()
                try {
                    activeSession.photoAlbums = repository.loadPhotoAlbums()
                } finally {
                    isSubLoading = false
                }
            }
            is FileManagerRoute.FolderBrowser -> {
                val routeKey = route.stateKey()
                val effectiveShowHidden = if (isWhatsAppFolderPath(route.path)) {
                    activeSession.whatsAppShowHiddenFiles
                } else {
                    activeSession.showHiddenFiles
                }
                folderListingByRoute.touch(routeKey)
                val wasCacheMiss = folderListingByRoute[routeKey] == null
                val isDownloadsTarget = CacheMissSkeletonPolicy.isDownloadsPath(
                    route.path,
                    activeSession.resolvedDownloadsPath
                )
                isSubLoading = wasCacheMiss
                val startMs = System.currentTimeMillis()
                try {
                    val listing = withContext(Dispatchers.IO) {
                        val dir = File(route.path)
                        val internalClean = repository.rootStorageDir.absolutePath.trimEnd('/')
                        val cleanRoutePath = route.path.trimEnd('/')
                        val isInternalPath = cleanRoutePath == internalClean || cleanRoutePath.startsWith("$internalClean/")
                        val isRestricted = StoragePermissionManager.isScopedRestrictedDirectoryPath(route.path)
                        val mountedVolume = if (isInternalPath) null else repository.volumeResolver.findVolumeForPath(route.path)
                        when {
                            !isInternalPath && mountedVolume == null && !isRestricted ->
                                DirectoryListingResult(emptyList())
                            !dir.exists() && !isRestricted && (
                                route.path == (activeSession.resolvedWhatsAppPath ?: repository.resolveWhatsAppDir().absolutePath) ||
                                    route.path == (activeSession.resolvedDownloadsPath ?: repository.resolveDownloadsDir().absolutePath) ||
                                    route.path == (activeSession.resolvedBluetoothPath ?: repository.resolveBluetoothDir().absolutePath)
                                ) ->
                                DirectoryListingResult(emptyList())
                            else ->
                                repository.listDirectoryItems(dir, activeSession.internalStorageSort, effectiveShowHidden)
                        }
                    }
                    val remDelay = CacheMissSkeletonPolicy.remainingSkeletonDelayMs(
                        isTargetRoute = isDownloadsTarget,
                        wasCacheMiss = wasCacheMiss,
                        elapsedMs = System.currentTimeMillis() - startMs
                    )
                    if (remDelay > 0L) delay(remDelay)
                    folderListingByRoute[routeKey] = listing
                } finally {
                    isSubLoading = false
                }
            }
            is FileManagerRoute.Tags -> {
                val routeKey = route.stateKey()
                taggedFilesByRoute.touch(routeKey)
                isSubLoading = taggedFilesByRoute[routeKey] == null
                try {
                    val (tags, taggedFiles, count) = withContext(Dispatchers.IO) {
                        val t = repository.loadTags()
                        val files = repository.getFilesForTag(route.selectedTagId, activeSession.internalStorageSort)
                        val c = repository.countAllTaggedFilesAsync(forceRecheck = false)
                        Triple(t, files, c)
                    }
                    activeSession.allTags = tags
                    taggedFilesByRoute[routeKey] = taggedFiles
                    activeSession.taggedCount = count
                } finally {
                    isSubLoading = false
                }
            }
            is FileManagerRoute.PrivateSafe -> {
                if (activeSession.isVaultUnlocked) {
                    isSubLoading = activeSession.vaultEntries.isEmpty()
                    try {
                        activeSession.vaultEntries = repository.listVaultEntries(activeSession.internalStorageSort)
                    } finally {
                        isSubLoading = false
                    }
                } else {
                    activeSession.vaultEntries = emptyList()
                    isSubLoading = false
                }
            }
            is FileManagerRoute.Clean,
            is FileManagerRoute.CleanDetail -> {
                isSubLoading = false
                activeSession.cleanScanEngine.hydrateAndAutoScanIfNeeded()
            }
            is FileManagerRoute.Trash -> {
                val wasCacheMiss = !activeSession.trashHasLoadedOnce
                isSubLoading = wasCacheMiss && activeSession.trashEntries.isEmpty()
                val startMs = System.currentTimeMillis()
                try {
                    val loaded = repository.listTrashEntries(activeSession.trashSort)
                    val remDelay = CacheMissSkeletonPolicy.remainingSkeletonDelayMs(
                        isTargetRoute = true,
                        wasCacheMiss = wasCacheMiss,
                        elapsedMs = System.currentTimeMillis() - startMs
                    )
                    if (remDelay > 0L) delay(remDelay)
                    activeSession.trashEntries = loaded
                    activeSession.trashHasLoadedOnce = true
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

    val performUndoExtraction: (File, List<String>) -> Unit = { destFolder, extractedPaths ->
        scope.launch {
            withContext(Dispatchers.IO) {
                runCatching { destFolder.deleteRecursively() }
                if (extractedPaths.isNotEmpty()) {
                    extractedPaths.chunked(500).forEach { chunk ->
                        runCatching {
                            MediaScannerConnection.scanFile(context, chunk.toTypedArray(), null, null)
                        }
                    }
                }
                repository.invalidateDashboardCache()
            }
            Toast.makeText(context, "Undid extraction (${destFolder.name})", Toast.LENGTH_SHORT).show()
            triggerDataRefresh(invalidateDashboard = true)
        }
    }


    val launchExtractWorker: (List<File>, File?, String?) -> Unit = { archives, destParentDir, password ->
        val runningOp = activeOperationProgress
        if (isLaunchingExtract || (runningOp != null && runningOp.isRunning && runningOp.operationType == FileOperationType.EXTRACT)) {
            Toast.makeText(context, "Extraction already in progress", Toast.LENGTH_SHORT).show()
        } else {
            isLaunchingExtract = true
            trackedExtractArchiveName = if (archives.size == 1) {
                archives.first().name
            } else {
                "${archives.size} archives (${archives.firstOrNull()?.name.orEmpty()})"
            }
            showExtractProgressModal = true
            scope.launch {
                clearSelection()
                try {
                    repository.operationRepository.enqueueExtractOperation(
                        archives = archives,
                        destinationParentDir = destParentDir,
                        password = password,
                        onCompleted = { finished ->
                            showExtractProgressModal = false
                            isLaunchingExtract = false
                            trackedExtractArchiveName = ""
                            if (finished.isCancelled) {
                                Toast.makeText(context, "Extraction cancelled", Toast.LENGTH_SHORT).show()
                            } else if (finished.failedCount > 0 && finished.successfulCount == 0) {
                                Toast.makeText(
                                    context,
                                    finished.errorMessage ?: "Extraction failed",
                                    Toast.LENGTH_LONG
                                ).show()
                            } else {
                                val destFolder = finished.extractedDestPath?.takeIf { it.isNotBlank() }?.let(::File)
                                if (destFolder != null) {
                                    undoSnackbarJob?.cancel()
                                    snackbarHostState.currentSnackbarData?.dismiss()
                                    undoSnackbarJob = scope.launch {
                                        val visuals = ExtractCompletionSnackbarVisuals(
                                            message = "Extracted to ${destFolder.name}",
                                            destFolder = destFolder
                                        )
                                        val autoDismiss = launch {
                                            delay(4000)
                                            snackbarHostState.currentSnackbarData?.dismiss()
                                        }
                                        val res = snackbarHostState.showSnackbar(visuals)
                                        autoDismiss.cancel()
                                        if (res == SnackbarResult.ActionPerformed) {
                                            openFolderRoute(destFolder, destFolder.name)
                                        }
                                    }
                                } else {
                                    Toast.makeText(
                                        context,
                                        "Extracted ${finished.successfulCount} archive(s)",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }
                            triggerDataRefresh(invalidateDashboard = true)
                        }
                    )
                } catch (t: Throwable) {
                    showExtractProgressModal = false
                    isLaunchingExtract = false
                    trackedExtractArchiveName = ""
                    Toast.makeText(context, t.message ?: "Unable to start extraction", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    val startSafeExtractFlow: (List<File>, File?) -> Unit = { archives, destParentDir ->
        val runningOp = activeOperationProgress
        if (isLaunchingExtract || (runningOp != null && runningOp.isRunning && runningOp.operationType == FileOperationType.EXTRACT)) {
            Toast.makeText(context, "Extraction already in progress", Toast.LENGTH_SHORT).show()
        } else {
            val valid = archives.filter { ArchiveExtractor.isSupportedArchive(it) }
            if (valid.isEmpty()) {
                Toast.makeText(context, "Archive format is not supported for extraction", Toast.LENGTH_SHORT).show()
            } else {
                scope.launch {
                    val preflight = withContext(Dispatchers.IO) {
                        runCatching {
                            val inspections = valid.map { ArchiveExtractor.inspectArchive(it) }
                            val totalDeclared = inspections.sumOf { it.declaredUncompressedBytes }
                                .coerceAtLeast(valid.sumOf { it.length() })
                            val spaceTarget = destParentDir ?: valid.first().parentFile ?: repository.rootStorageDir
                            ArchiveExtractor.checkFreeSpace(spaceTarget, totalDeclared)
                            inspections
                        }
                    }
                    preflight.onFailure { err ->
                        Toast.makeText(context, err.message ?: "Cannot extract archive", Toast.LENGTH_LONG).show()
                    }.onSuccess { inspections ->
                        val encrypted = inspections.firstOrNull { it.requiresPassword }
                        if (encrypted != null) {
                            pendingExtractPassword = PendingExtractPasswordState(
                                archives = valid,
                                destinationParentDir = destParentDir,
                                inspection = encrypted,
                                attemptsRemaining = 3
                            )
                        } else {
                            val suspicious = inspections.firstOrNull { it.requiresRatioConfirmation }
                            if (suspicious != null) {
                                pendingExtractRatio = PendingExtractRatioState(
                                    archives = valid,
                                    destinationParentDir = destParentDir,
                                    password = null,
                                    inspection = suspicious
                                )
                            } else {
                                launchExtractWorker(valid, destParentDir, null)
                            }
                        }
                    }
                }
            }
        }
    }

    val performAuthorizedSafeMove: (List<File>) -> Unit = { targets ->
        if (!isMovingToSafe) {
            val fileTargets = targets.filter { !it.isDirectory }
            if (fileTargets.isEmpty()) {
                Toast.makeText(context, "Folders cannot be moved to Private Safe", Toast.LENGTH_SHORT).show()
            } else {
                isMovingToSafe = true
                scope.launch {
                    try {
                        val res = repository.moveToPrivateSafe(fileTargets, isVaultAuthorized = true)
                        val msg = if (res.successfulCount > 0) {
                            if (fileTargets.size == 1) "Encrypted ${fileTargets.first().name} in Private Safe"
                            else "Encrypted ${res.successfulCount} item(s) in Private Safe"
                        } else {
                            res.errors.firstOrNull() ?: "Encryption failed"
                        }
                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                        clearSelection()
                        triggerDataRefresh(invalidateDashboard = false)
                    } finally {
                        isMovingToSafe = false
                    }
                }
            }
        }
    }

    val requestMoveToPrivateSafe: (List<File>) -> Unit = { targets ->
        if (!isMovingToSafe) {
            if (targets.isEmpty() || targets.all { it.isDirectory }) {
                Toast.makeText(context, "Folders cannot be moved to Private Safe", Toast.LENGTH_SHORT).show()
            } else if (!repository.vaultAuthManager.isPinSet() || !activeSession.isVaultUnlocked) {
                pendingSafeAuthAction = { performAuthorizedSafeMove(targets) }
            } else {
                performAuthorizedSafeMove(targets)
            }
        }
    }

    val handleBrowserFileAction: (File, BrowserFileAction) -> Unit = { file, action ->
        when (action) {
            BrowserFileAction.OPEN -> {
                if (file.isDirectory) openFolderRoute(file, file.name) else handleOpenFile(file)
            }
            BrowserFileAction.OPEN_FOLDER -> {
                file.parentFile?.let { parent -> openFolderRoute(parent, parent.name.ifBlank { "Folder" }) }
            }
            BrowserFileAction.EXTRACT_HERE -> startSafeExtractFlow(listOf(file), null)
            BrowserFileAction.EXTRACT_TO -> pendingFolderAction = PendingFolderAction.Extract(listOf(file))
            BrowserFileAction.SHARE -> shareMultipleFiles(context, listOf(file))
            BrowserFileAction.RENAME -> renameTarget = file
            BrowserFileAction.COPY -> pendingFolderAction = PendingFolderAction.Copy(listOf(file))
            BrowserFileAction.MOVE -> pendingFolderAction = PendingFolderAction.Move(listOf(file))
            BrowserFileAction.MOVE_TO_SAFE -> requestMoveToPrivateSafe(listOf(file))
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
                        query = activeSession.searchQuery,
                        onQueryChange = { newQuery ->
                            activeSession.searchQuery = newQuery
                            if (newQuery.isNotBlank()) {
                                openSearchHub(newQuery)
                            }
                        },
                        onSubmitSearch = {
                            val clean = activeSession.searchQuery.trim()
                            if (clean.isNotEmpty()) {
                                activeSession.recentSearches = repository.saveRecentSearchQuery(clean)
                            }
                            openSearchHub(activeSession.searchQuery)
                            keyboardController?.hide()
                        },
                        onOpenSearchFilters = {
                            showSearchFilterSheet = true
                        },
                        hasActiveFilter = activeSession.searchTypeFilter != SearchTypeFilter.ALL ||
                            activeSession.searchSortOption != SearchSortOption.RELEVANCE,
                        isMaximized = isMaximized,
                        onToggleMaximize = onToggleMaximize,
                        onSearchBoundsChanged = { searchBoundsInRoot = it }
                    )
                }
            }

        // Main Content Area with per-route scroll state restoration
        LaunchedEffect(activeSession.isSelectionMode, activeSession.selectedPaths, currentRoute, activeSession.vaultEntries) {
            if (!activeSession.isSelectionMode || activeSession.selectedPaths.isEmpty()) {
                activeSession.selectionSizeSummary = SelectionSizeSummary()
                return@LaunchedEffect
            }
            val overrides = if (currentRoute is FileManagerRoute.PrivateSafe) {
                activeSession.vaultEntries.associate { it.vaultFile.absolutePath to it.originalSize }
            } else {
                emptyMap()
            }
            FolderSizeCalculator.observeSelectionTotalBytes(
                paths = activeSession.selectedPaths.toList(),
                overrideSizesByPath = overrides
            ).collect { progress ->
                activeSession.selectionSizeSummary = SelectionSizeSummary(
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
            CompositionLocalProvider(LocalFileManagerSelectionSummary provides activeSession.selectionSizeSummary) {
            saveableStateHolder.SaveableStateProvider(key = routeKey) {
            when (val route = currentRoute) {
                is FileManagerRoute.Dashboard -> {
                    val tagSummary = remember(activeSession.allTags) {
                        activeSession.allTags.take(3).joinToString(" · ") { it.name }
                    }
                    FileManagerDashboard(
                        storageStats = activeSession.storageStats,
                        storageBreakdown = activeSession.storageBreakdown,
                        counts = activeSession.categoryCounts,
                        taggedCount = activeSession.taggedCount,
                        tagSummary = tagSummary,
                        isLoadingCounts = activeSession.isLoadingCounts,
                        isMaximized = isMaximized,
                        hasMediaPermission = activeSession.hasMediaPermission,
                        hasFullFileAccess = activeSession.hasFullFileAccess,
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
                            val cached = activeSession.resolvedWhatsAppPath
                            if (cached != null) {
                                openFolderRoute(File(cached), "WhatsApp")
                            } else {
                                scope.launch {
                                    val dir = withContext(Dispatchers.IO) {
                                        repository.resolveWhatsAppDir().also {
                                            activeSession.resolvedWhatsAppPath = it.absolutePath
                                        }
                                    }
                                    openFolderRoute(dir, "WhatsApp")
                                }
                            }
                        },
                        onOpenDownloads = {
                            val cached = activeSession.resolvedDownloadsPath
                            if (cached != null) {
                                openFolderRoute(File(cached), "Downloads")
                            } else {
                                scope.launch {
                                    val dir = withContext(Dispatchers.IO) {
                                        repository.resolveDownloadsDir().also {
                                            activeSession.resolvedDownloadsPath = it.absolutePath
                                        }
                                    }
                                    openFolderRoute(dir, "Downloads")
                                }
                            }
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
                        onOpenClean = {
                            pushRoute(FileManagerRoute.Clean)
                        },
                        cleanSubtitle = when {
                            cleanState.heroState == CleanHeroState.SCANNING -> "Scanning storage..."
                            cleanState.totalCleanableBytes > 0L -> "${formatFileSize(cleanState.totalCleanableBytes)} can be cleaned"
                            cleanState.heroState == CleanHeroState.ALL_CLEAN -> "Everything looks tidy"
                            else -> "Find large files, duplicates & junk"
                        },
                        onOpenInternalStorage = {
                            openFolderRoute(repository.rootStorageDir, "Internal Storage")
                        },
                        removableVolumes = activeSession.removableVolumes,
                        onOpenVolume = { vol ->
                            scope.launch {
                                val (latestVol, updatedVolumes, exists) = withContext(Dispatchers.IO) {
                                    val vols = repository.getRemovableVolumes()
                                    val match = vols.firstOrNull { it.rootPath == vol.rootPath }
                                    val dir = File(vol.rootPath)
                                    Triple(match, vols, dir.exists())
                                }
                                activeSession.removableVolumes = updatedVolumes
                                if (latestVol == null || !latestVol.isMounted || !exists) {
                                    Toast.makeText(context, "${vol.label} is not mounted", Toast.LENGTH_SHORT).show()
                                } else {
                                    openFolderRoute(File(vol.rootPath), vol.label)
                                }
                            }
                        }
                    )
                }

                is FileManagerRoute.PhotoAlbums -> {
                    val categorySort = activeSession.getCategorySort(FileManagerCategory.PHOTOS)
                    val categoryViewMode = activeSession.getCategoryViewMode(FileManagerCategory.PHOTOS)
                    PhotoAlbumsView(
                        albums = activeSession.photoAlbums,
                        totalPhotos = activeSession.categoryCounts.photos,
                        isLoading = isSubLoading,
                        isMaximized = isMaximized,
                        onToggleMaximize = onToggleMaximize,
                        sortOption = categorySort,
                        viewMode = categoryViewMode,
                        onSortChange = {
                            activeSession.setCategorySort(FileManagerCategory.PHOTOS, it)
                            repository.saveCategorySort(FileManagerCategory.PHOTOS, it)
                        },
                        onViewModeChange = {
                            activeSession.setCategoryViewMode(FileManagerCategory.PHOTOS, it)
                            repository.saveCategoryViewMode(FileManagerCategory.PHOTOS, it)
                        },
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
                                        count = activeSession.categoryCounts.photos,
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
                    val photosSort = activeSession.getCategorySort(FileManagerCategory.PHOTOS)
                    val photosViewMode = activeSession.getCategoryViewMode(FileManagerCategory.PHOTOS)
                    val pagingKey = "${routeKey}|${photosSort}"
                    val albumFlow = remember(pagingKey) {
                        pagingFlowCache.getOrPut(pagingKey) {
                            pagingLastMutationTick[pagingKey] = activeSession.mutationTick
                            repository.pagedAlbumPhotosFlow(route.album, photosSort)
                        }
                    }
                    val lazyPhotos = albumFlow.collectAsLazyPagingItems()
                    LaunchedEffect(activeSession.mutationTick, pagingKey) {
                        val lastSeen = pagingLastMutationTick[pagingKey] ?: activeSession.mutationTick
                        if (activeSession.mutationTick > lastSeen) {
                            pagingLastMutationTick[pagingKey] = activeSession.mutationTick
                            lazyPhotos.refresh()
                        }
                    }
                    AlbumPhotosGridView(
                        title = route.album.name,
                        photos = lazyPhotos,
                        totalCount = if (route.album.id == "__ALL_PHOTOS__") activeSession.categoryCounts.photos else route.album.count,
                        isMaximized = isMaximized,
                        onToggleMaximize = onToggleMaximize,
                        sortOption = photosSort,
                        viewMode = photosViewMode,
                        onSortChange = {
                            activeSession.setCategorySort(FileManagerCategory.PHOTOS, it)
                            repository.saveCategorySort(FileManagerCategory.PHOTOS, it)
                        },
                        onViewModeChange = {
                            activeSession.setCategoryViewMode(FileManagerCategory.PHOTOS, it)
                            repository.saveCategoryViewMode(FileManagerCategory.PHOTOS, it)
                        },
                        selectedPaths = activeSession.selectedPaths,
                        isSelectionMode = activeSession.isSelectionMode,
                        onBack = ::popRoute,
                        onClearSelection = ::clearSelection,
                        onSelectAllMatching = {
                            scope.launch {
                                selectAllPaths(repository.queryMatchingPathsForAlbum(route.album))
                            }
                        },
                        onRefresh = {
                            pagingLastMutationTick[pagingKey] = activeSession.mutationTick
                            lazyPhotos.refresh()
                            triggerDataRefresh(invalidateDashboard = true)
                        },
                        onToggleSelect = ::toggleSelect,
                        onEnsurePathsSelected = ::ensurePathsSelected,
                        onSelectionChanged = replaceSelection,
                        onDragBannerChange = { activeDragBannerCount = it },
                        onOpenMedia = handleOpenMedia,
                        initialScrollIndex = scrollCache.getIndex(routeKey),
                        initialScrollOffset = scrollCache.getOffset(routeKey),
                        onScrollPositionChanged = { idx, off -> scrollCache.update(routeKey, idx, off) }
                    )
                }

                is FileManagerRoute.CategoryList -> {
                    val activeDocFilter = if (route.category == FileManagerCategory.DOCUMENTS) activeSession.docFilter else "All"
                    val activeApkTab = if (route.category == FileManagerCategory.APKS) activeSession.apkTab else null
                    val categorySort = activeSession.sortForCategory(route.category)
                    val categoryViewMode = activeSession.viewModeForCategory(route.category)
                    val pagingKey = "${routeKey}|$categorySort|$activeDocFilter|${activeApkTab?.name.orEmpty()}"
                    val categoryFlow = remember(pagingKey) {
                        pagingFlowCache.getOrPut(pagingKey) {
                            pagingLastMutationTick[pagingKey] = activeSession.mutationTick
                            repository.pagedCategoryEntriesFlow(
                                category = route.category,
                                sortOption = categorySort,
                                docFilter = activeDocFilter,
                                apkTab = activeApkTab
                            )
                        }
                    }
                    val lazyEntries = categoryFlow.collectAsLazyPagingItems()
                    LaunchedEffect(activeSession.mutationTick, pagingKey) {
                        val lastSeen = pagingLastMutationTick[pagingKey] ?: activeSession.mutationTick
                        if (activeSession.mutationTick > lastSeen) {
                            pagingLastMutationTick[pagingKey] = activeSession.mutationTick
                            lazyEntries.refresh()
                        }
                    }
                    val expectedTotal = when (route.category) {
                        FileManagerCategory.PHOTOS -> activeSession.categoryCounts.photos
                        FileManagerCategory.VIDEOS -> activeSession.categoryCounts.videos
                        FileManagerCategory.AUDIO -> activeSession.categoryCounts.audio
                        FileManagerCategory.DOCUMENTS -> activeSession.categoryCounts.documents
                        FileManagerCategory.APKS -> activeSession.categoryCounts.apks
                        FileManagerCategory.ARCHIVES -> activeSession.categoryCounts.archives
                    }
                    if (route.category == FileManagerCategory.VIDEOS) {
                        VideosBrowserView(
                            videos = lazyEntries,
                            totalCount = expectedTotal,
                            isMaximized = isMaximized,
                            sortOption = categorySort,
                            viewMode = categoryViewMode,
                            selectedPaths = activeSession.selectedPaths,
                            isSelectionMode = activeSession.isSelectionMode,
                            onBack = ::popRoute,
                            onSortChange = {
                                activeSession.setCategorySort(route.category, it)
                                repository.saveCategorySort(route.category, it)
                            },
                            onViewModeChange = {
                                activeSession.setCategoryViewMode(route.category, it)
                                repository.saveCategoryViewMode(route.category, it)
                            },
                            onClearSelection = ::clearSelection,
                            onSelectAllMatching = {
                                scope.launch {
                                    selectAllPaths(repository.queryMatchingPathsForCategory(FileManagerCategory.VIDEOS))
                                }
                            },
                            onRefresh = {
                                pagingLastMutationTick[pagingKey] = activeSession.mutationTick
                                lazyEntries.refresh()
                                triggerDataRefresh(invalidateDashboard = true)
                            },
                            onToggleSelect = ::toggleSelect,
                            onEnsurePathsSelected = ::ensurePathsSelected,
                            onSelectionChanged = replaceSelection,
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
                            sortOption = categorySort,
                            viewMode = categoryViewMode,
                            docFilter = activeSession.docFilter,
                            onDocFilterChange = { activeSession.docFilter = it },
                            apkTab = activeSession.apkTab,
                            onApkTabChange = { activeSession.apkTab = it },
                            selectedPaths = activeSession.selectedPaths,
                            isSelectionMode = activeSession.isSelectionMode,
                            onBack = ::popRoute,
                            onSortChange = {
                                activeSession.setCategorySort(route.category, it)
                                repository.saveCategorySort(route.category, it)
                            },
                            onViewModeChange = {
                                activeSession.setCategoryViewMode(route.category, it)
                                repository.saveCategoryViewMode(route.category, it)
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
                                pagingLastMutationTick[pagingKey] = activeSession.mutationTick
                                lazyEntries.refresh()
                                triggerDataRefresh(invalidateDashboard = true)
                            },
                            onToggleSelect = ::toggleSelect,
                            onEnsurePathsSelected = ::ensurePathsSelected,
                            onSelectionChanged = replaceSelection,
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
                    val activeVolume = remember(route.path, activeSession.removableVolumes) {
                        repository.volumeResolver.findVolumeForPath(route.path)
                    }
                    val browserRootPath = activeVolume?.rootPath ?: repository.rootStorageDir.absolutePath
                    val browserRootLabel = activeVolume?.label ?: "Internal Storage"
                    val isWhatsAppFolder = remember(route.path) { isWhatsAppFolderPath(route.path) }
                    val effectiveShowHidden = if (isWhatsAppFolder) {
                        activeSession.whatsAppShowHiddenFiles
                    } else {
                        activeSession.showHiddenFiles
                    }
                    FolderBrowserView(
                        currentPath = route.path,
                        rootPath = browserRootPath,
                        rootLabel = browserRootLabel,
                        title = route.title,
                        items = directItems,
                        isLoading = isSubLoading,
                        isMaximized = isMaximized,
                        sortOption = activeSession.internalStorageSort,
                        isGridView = activeSession.internalStorageViewMode == CategoryViewMode.GRID,
                        showHiddenFiles = effectiveShowHidden,
                        selectedPaths = activeSession.selectedPaths,
                        isSelectionMode = activeSession.isSelectionMode,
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
                            activeSession.internalStorageSort = it
                            repository.saveInternalStorageSort(it)
                        },
                        onToggleGrid = {
                            val next = if (activeSession.internalStorageViewMode == CategoryViewMode.GRID) CategoryViewMode.LIST else CategoryViewMode.GRID
                            activeSession.internalStorageViewMode = next
                            repository.saveInternalStorageViewMode(next)
                        },
                        onToggleHidden = {
                            if (isWhatsAppFolder) {
                                activeSession.whatsAppShowHiddenFiles = !activeSession.whatsAppShowHiddenFiles
                            } else {
                                activeSession.showHiddenFiles = !activeSession.showHiddenFiles
                            }
                        },
                        onClearSelection = ::clearSelection,
                        onSelectAll = ::selectAll,
                        onNewFolderClick = { showNewFolderDialog = true },
                        onOpenSafeShortcut = null,
                        onRefresh = { triggerDataRefresh(invalidateDashboard = true) },
                        onToggleSelect = ::toggleSelect,
                        onEnsurePathsSelected = ::ensurePathsSelected,
                        onSelectionChanged = replaceSelection,
                        onDropItemsToFolder = { sources, destDir ->
                            scope.launch {
                                val conflicts = withContext(Dispatchers.IO) {
                                    repository.operationRepository.detectConflicts(sources, destDir)
                                }
                                if (conflicts.isNotEmpty()) {
                                    pendingConflict = PendingConflictResolution(
                                        operationType = FileOperationType.MOVE,
                                        sources = sources,
                                        destinationDir = destDir,
                                        conflictNames = conflicts.map { it.name }
                                    )
                                } else {
                                    enqueueBatchFileOperation(FileOperationType.MOVE, sources, destDir, ConflictPolicy.KEEP_BOTH)
                                }
                            }
                        },
                        onFolderDropRejected = { reason ->
                            Toast.makeText(context, reason, Toast.LENGTH_SHORT).show()
                        },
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
                    val tagNameMap = remember(activeSession.allTags) { activeSession.allTags.associate { it.id to it.name } }
                    val routeTaggedFiles = taggedFilesByRoute[routeKey].orEmpty()
                    TagsBrowserView(
                        tags = activeSession.allTags,
                        selectedTagId = route.selectedTagId,
                        files = routeTaggedFiles,
                        tagNamesForPath = { path ->
                            repository.getTagsForPath(path).mapNotNull { tagNameMap[it] }
                        },
                        isLoading = isSubLoading,
                        isMaximized = isMaximized,
                        sortOption = activeSession.internalStorageSort,
                        selectedPaths = activeSession.selectedPaths,
                        isSelectionMode = activeSession.isSelectionMode,
                        onSelectTag = { nextTagId ->
                            dropRouteCaches(listOf(route))
                            val updatedStack = routeStack.dropLast(1) + FileManagerRoute.Tags(nextTagId)
                            onRouteStackChange(updatedStack)
                        },
                        onRenameTag = { tag, newName ->
                            activeSession.allTags = repository.renameTag(tag.id, newName)
                            activeSession.refreshTick++
                        },
                        onCreateTag = { newName ->
                            activeSession.allTags = repository.createTag(newName)
                            activeSession.refreshTick++
                        },
                        onBack = ::popRoute,
                        onSortChange = {
                            activeSession.internalStorageSort = it
                            repository.saveInternalStorageSort(it)
                        },
                        onClearSelection = ::clearSelection,
                        onSelectAll = ::selectAll,
                        onRefresh = { triggerDataRefresh(invalidateDashboard = true) },
                        onToggleSelect = ::toggleSelect,
                        onEnsurePathsSelected = ::ensurePathsSelected,
                        onSelectionChanged = replaceSelection,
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
                        entries = activeSession.vaultEntries,
                        authManager = repository.vaultAuthManager,
                        encryptedCount = activeSession.categoryCounts.safe,
                        isUnlocked = activeSession.isVaultUnlocked,
                        isLoading = isSubLoading,
                        isMaximized = isMaximized,
                        selectedPaths = activeSession.selectedPaths,
                        isSelectionMode = activeSession.isSelectionMode,
                        onUnlocked = {
                            activeSession.isVaultUnlocked = true
                            activeSession.refreshTick++
                        },
                        onLockSafe = {
                            activeSession.isVaultUnlocked = false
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
                        onSelectionChanged = replaceSelection,
                        onOpenEntry = handleOpenVaultEntry,
                        onEntryAction = handleVaultEntryAction,
                        initialScrollIndex = scrollCache.getIndex(routeKey),
                        initialScrollOffset = scrollCache.getOffset(routeKey),
                        onScrollPositionChanged = { idx, off -> scrollCache.update(routeKey, idx, off) }
                    )
                }

                is FileManagerRoute.Trash -> {
                    val trashFiles = remember(activeSession.trashEntries) { activeSession.trashEntries.map { it.file } }
                    val trashedAtByPath = remember(activeSession.trashEntries) {
                        activeSession.trashEntries.associate { it.file.absolutePath to it.trashedAtMs }
                    }
                    TrashVaultView(
                        files = trashFiles,
                        trashedAtByPath = trashedAtByPath,
                        isLoading = isSubLoading,
                        isMaximized = isMaximized,
                        sortOption = activeSession.trashSort,
                        selectedPaths = activeSession.selectedPaths,
                        isSelectionMode = activeSession.isSelectionMode,
                        onBack = ::popRoute,
                        onSortChange = { next ->
                            activeSession.trashSort = next
                            repository.saveTrashSort(next)
                            activeSession.refreshTick++
                        },
                        onClearSelection = ::clearSelection,
                        onEnterSelectionMode = { activeSession.isSelectionMode = true },
                        onSelectAll = ::selectAll,
                        onEmptyTrash = { showEmptyTrashConfirm = true },
                        onRefresh = { triggerDataRefresh(invalidateDashboard = true) },
                        onToggleSelect = ::toggleSelect,
                        onEnsurePathsSelected = ::ensurePathsSelected,
                        onSelectionChanged = replaceSelection,
                        onDragBannerChange = { activeDragBannerCount = it },
                        onOpenFile = handleOpenFile,
                        onFileAction = handleBrowserFileAction,
                        initialScrollIndex = scrollCache.getIndex(routeKey),
                        initialScrollOffset = scrollCache.getOffset(routeKey),
                        onScrollPositionChanged = { idx, off -> scrollCache.update(routeKey, idx, off) }
                    )
                }

                is FileManagerRoute.Clean -> {
                    CleanHubScreen(
                        state = cleanState,
                        storageStats = activeSession.storageStats,
                        onBack = ::popRoute,
                        onStartScan = { activeSession.cleanScanEngine.startScan() },
                        onCancelScan = { activeSession.cleanScanEngine.cancelScan() },
                        onQuickCleanConfirmed = {
                            val quickItems = cleanState.safestQuickCleanItems
                            if (quickItems.isNotEmpty()) {
                                val targets = quickItems.map { File(it.path) }
                                val totalBytes = quickItems.sumOf { it.sizeBytes.coerceAtLeast(0L) }
                                scope.launch {
                                    val outcome = repository.moveToTrashWithPlan(targets)
                                    val immediate = outcome.immediateResult
                                    if (immediate.affectedFiles.isNotEmpty()) {
                                        activeSession.cleanScanEngine.recordItemsMovedToTrash(
                                            removedPaths = targets.map { it.absolutePath },
                                            freedBytes = totalBytes
                                        )
                                        triggerDataRefresh(invalidateDashboard = true)
                                        undoSnackbarJob?.cancel()
                                        snackbarHostState.currentSnackbarData?.dismiss()
                                        undoSnackbarJob = scope.launch {
                                            val autoDismiss = launch {
                                                delay(3000)
                                                snackbarHostState.currentSnackbarData?.dismiss()
                                            }
                                            val res = snackbarHostState.showSnackbar(
                                                message = "Moved ${immediate.affectedFiles.size} item(s) to Trash",
                                                actionLabel = "UNDO",
                                                duration = SnackbarDuration.Indefinite
                                            )
                                            autoDismiss.cancel()
                                            if (res == SnackbarResult.ActionPerformed) {
                                                repository.restoreFromTrash(immediate.affectedFiles)
                                                activeSession.cleanScanEngine.startScan()
                                                triggerDataRefresh(invalidateDashboard = true)
                                            }
                                        }
                                    } else if (outcome.fallbackGroups.isNotEmpty()) {
                                        val firstGroup = outcome.fallbackGroups.entries.first()
                                        repository.operationRepository.enqueueBatchOperation(
                                            type = FileOperationType.MOVE,
                                            sources = firstGroup.value,
                                            destinationDir = firstGroup.key,
                                            conflictPolicy = ConflictPolicy.KEEP_BOTH,
                                            isTrashMove = true,
                                            onCompleted = {
                                                activeSession.sessionScope.launch {
                                                    activeSession.cleanScanEngine.recordItemsMovedToTrash(
                                                        removedPaths = targets.map { it.absolutePath },
                                                        freedBytes = totalBytes
                                                    )
                                                }
                                                triggerDataRefresh(invalidateDashboard = true)
                                            }
                                        )
                                    }
                                }
                            }
                        },
                        onOpenCleaner = { category ->
                            activeSession.cleanSelectedPaths = emptySet()
                            pushRoute(FileManagerRoute.CleanDetail(category))
                        }
                    )
                }

                is FileManagerRoute.CleanDetail -> {
                    val isLargeCategory = route.category == CleanCategoryType.LARGE_FILES
                    val largeKey = "${routeKey}|${activeSession.cleanSortOption}|${cleanState.largeThresholdMb}|${cleanState.largeTypeFilter}|${cleanState.ignoredPaths.size}"
                    val largeFlow = if (isLargeCategory) {
                        remember(largeKey) {
                            pagingFlowCache.getOrPut(largeKey) {
                                pagingLastMutationTick[largeKey] = activeSession.mutationTick
                                activeSession.cleanScanEngine.createLargeFilesPager(activeSession.cleanSortOption)
                            }
                        }
                    } else {
                        null
                    }
                    val lazyLargeItems = largeFlow?.collectAsLazyPagingItems()
                    if (lazyLargeItems != null) {
                        LaunchedEffect(activeSession.mutationTick, largeKey) {
                            val lastSeen = pagingLastMutationTick[largeKey] ?: activeSession.mutationTick
                            if (activeSession.mutationTick > lastSeen) {
                                pagingLastMutationTick[largeKey] = activeSession.mutationTick
                                lazyLargeItems.refresh()
                            }
                        }
                    }
                    CleanerDetailScreen(
                        category = route.category,
                        state = cleanState,
                        largeFilesPaging = lazyLargeItems,
                        sortOption = activeSession.cleanSortOption,
                        selectedPaths = activeSession.cleanSelectedPaths,
                        onSortChange = { activeSession.cleanSortOption = it },
                        onToggleSelectPath = { path ->
                            val next = activeSession.cleanSelectedPaths.toMutableSet()
                            if (!next.add(path)) next.remove(path)
                            activeSession.cleanSelectedPaths = next
                        },
                        onReplaceSelectedPaths = { activeSession.cleanSelectedPaths = it },
                        onSelectAllNonLarge = {
                            val paths = when (route.category) {
                                CleanCategoryType.DUPLICATES -> CleanScanRules.selectExtraDuplicatePaths(
                                    cleanState.duplicateGroups,
                                    cleanState.duplicateKeepRule,
                                    cleanState.duplicateKeepFolderPath
                                )
                                CleanCategoryType.JUNK_AND_EMPTY -> cleanState.junkItems.map { it.path }.toSet()
                                CleanCategoryType.OLD_DOWNLOADS -> cleanState.oldDownloadItems.map { it.path }.toSet()
                                CleanCategoryType.INSTALLED_APKS -> cleanState.installedApkItems.map { it.path }.toSet()
                                CleanCategoryType.SCREENSHOTS_AND_WHATSAPP -> cleanState.screenshotWhatsappItems.map { it.path }.toSet()
                                CleanCategoryType.LARGE_FILES -> emptySet()
                            }
                            activeSession.cleanSelectedPaths = paths
                        },
                        onSelectAllLarge = {
                            scope.launch {
                                val paths = activeSession.cleanScanEngine.getAllLargeFilePathsForSelection()
                                activeSession.cleanSelectedPaths = paths.toSet()
                            }
                        },
                        onLargeFiltersChange = { mb, filter ->
                            scope.launch {
                                activeSession.cleanSelectedPaths = emptySet()
                                activeSession.cleanScanEngine.updateLargeFileFilters(mb, filter)
                            }
                        },
                        onOldDownloadsDaysChange = { days ->
                            scope.launch {
                                activeSession.cleanSelectedPaths = emptySet()
                                activeSession.cleanScanEngine.updateOldDownloadsDays(days)
                            }
                        },
                        onMediaCleanupDaysChange = { days ->
                            scope.launch {
                                activeSession.cleanSelectedPaths = emptySet()
                                activeSession.cleanScanEngine.updateMediaCleanupDays(days)
                            }
                        },
                        onDuplicateKeepRuleChange = { rule, folder ->
                            scope.launch {
                                activeSession.cleanScanEngine.updateDuplicateKeepRule(rule, folder)
                            }
                        },
                        onIgnoreItem = { item ->
                            scope.launch {
                                activeSession.cleanSelectedPaths = activeSession.cleanSelectedPaths - item.path
                                activeSession.cleanScanEngine.ignorePath(item.path, route.category)
                                Toast.makeText(context, "Hidden from suggestions", Toast.LENGTH_SHORT).show()
                            }
                        },
                        onOpenFile = handleOpenFile,
                        onShowProperties = { file -> propertiesEntity = file.toRecentFileEntity() },
                        onMoveSelectedToTrash = { targets, totalBytes ->
                            scope.launch {
                                val outcome = repository.moveToTrashWithPlan(targets)
                                val immediate = outcome.immediateResult
                                if (immediate.affectedFiles.isNotEmpty()) {
                                    activeSession.cleanSelectedPaths = emptySet()
                                    activeSession.cleanScanEngine.recordItemsMovedToTrash(
                                        removedPaths = targets.map { it.absolutePath },
                                        freedBytes = totalBytes
                                    )
                                    triggerDataRefresh(invalidateDashboard = true)
                                    undoSnackbarJob?.cancel()
                                    snackbarHostState.currentSnackbarData?.dismiss()
                                    undoSnackbarJob = scope.launch {
                                        val res = snackbarHostState.showSnackbar(
                                            message = "Moved ${immediate.affectedFiles.size} item(s) to Trash",
                                            actionLabel = "UNDO",
                                            duration = SnackbarDuration.Long
                                        )
                                        if (res == SnackbarResult.ActionPerformed) {
                                            repository.restoreFromTrash(immediate.affectedFiles)
                                            activeSession.cleanScanEngine.startScan()
                                            triggerDataRefresh(invalidateDashboard = true)
                                        }
                                    }
                                } else if (outcome.fallbackGroups.isNotEmpty()) {
                                    val firstGroup = outcome.fallbackGroups.entries.first()
                                    repository.operationRepository.enqueueBatchOperation(
                                        type = FileOperationType.MOVE,
                                        sources = firstGroup.value,
                                        destinationDir = firstGroup.key,
                                        conflictPolicy = ConflictPolicy.KEEP_BOTH,
                                        isTrashMove = true,
                                        onCompleted = {
                                            activeSession.sessionScope.launch {
                                                activeSession.cleanSelectedPaths = emptySet()
                                                activeSession.cleanScanEngine.recordItemsMovedToTrash(
                                                    removedPaths = targets.map { it.absolutePath },
                                                    freedBytes = totalBytes
                                                )
                                            }
                                            triggerDataRefresh(invalidateDashboard = true)
                                        }
                                    )
                                }
                            }
                        },
                        onRescan = { activeSession.cleanScanEngine.startScan() },
                        onBack = ::popRoute
                    )
                }

                is FileManagerRoute.SearchResults -> {
                    SearchResultsView(
                        query = activeSession.searchQuery,
                        onQueryChange = { activeSession.searchQuery = it },
                        onSubmitSearch = {
                            val clean = activeSession.searchQuery.trim()
                            if (clean.isNotEmpty()) {
                                activeSession.recentSearches = repository.saveRecentSearchQuery(clean)
                            }
                            keyboardController?.hide()
                        },
                        results = activeSession.searchResults,
                        isSearching = activeSession.isSearching,
                        isMaximized = isMaximized,
                        typeFilter = activeSession.searchTypeFilter,
                        onTypeFilterChange = { activeSession.searchTypeFilter = it },
                        searchSort = activeSession.searchSortOption,
                        onSearchSortChange = { activeSession.searchSortOption = it },
                        recentSearches = activeSession.recentSearches,
                        onSelectRecentQuery = { picked ->
                            activeSession.searchQuery = picked
                            activeSession.recentSearches = repository.saveRecentSearchQuery(picked)
                            keyboardController?.hide()
                        },
                        onRemoveRecentQuery = { target ->
                            activeSession.recentSearches = repository.removeRecentSearchQuery(target)
                        },
                        onClearRecentQueries = {
                            activeSession.recentSearches = repository.clearRecentSearchQueries()
                        },
                        selectedPaths = activeSession.selectedPaths,
                        isSelectionMode = activeSession.isSelectionMode,
                        onBack = {
                            activeSession.searchQuery = ""
                            activeSession.searchTypeFilter = SearchTypeFilter.ALL
                            popRoute()
                        },
                        onClearSelection = ::clearSelection,
                        onSelectAll = ::selectAll,
                        onToggleSelect = ::toggleSelect,
                        onEnsurePathsSelected = ::ensurePathsSelected,
                        onSelectionChanged = replaceSelection,
                        onDragBannerChange = { activeDragBannerCount = it },
                        onOpenFolder = { dir ->
                            if (activeSession.searchQuery.trim().length >= 2) {
                                activeSession.recentSearches = repository.saveRecentSearchQuery(activeSession.searchQuery.trim())
                            }
                            activeSession.searchQuery = ""
                            activeSession.searchTypeFilter = SearchTypeFilter.ALL
                            openFolderRoute(dir, dir.name)
                        },
                        onOpenFile = { file ->
                            if (activeSession.searchQuery.trim().length >= 2) {
                                activeSession.recentSearches = repository.saveRecentSearchQuery(activeSession.searchQuery.trim())
                            }
                            handleOpenFile(file)
                        },
                        onFileAction = handleBrowserFileAction,
                        onOpenSearchFilters = { showSearchFilterSheet = true },
                        hasActiveFilter = activeSession.searchTypeFilter != SearchTypeFilter.ALL ||
                            activeSession.searchSortOption != SearchSortOption.RELEVANCE,
                        initialScrollIndex = scrollCache.getIndex(routeKey),
                        initialScrollOffset = scrollCache.getOffset(routeKey),
                        onScrollPositionChanged = { idx, off -> scrollCache.update(routeKey, idx, off) }
                    )
                }
            }
            }
            }
        }

        if (activeSession.isSelectionMode && activeSession.selectedPaths.isNotEmpty() &&
            (currentRoute !is FileManagerRoute.PrivateSafe || activeSession.isVaultUnlocked)
        ) {
            val selectedFiles = remember(activeSession.selectedPaths) { activeSession.selectedPaths.map { File(it) } }
            val selectedVaultEntries = if (currentRoute is FileManagerRoute.PrivateSafe) {
                activeSession.vaultEntries.filter { activeSession.selectedPaths.contains(it.vaultFile.absolutePath) }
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
                onExtractHere = { startSafeExtractFlow(selectedFiles, null) },
                onExtractTo = { pendingFolderAction = PendingFolderAction.Extract(selectedFiles) },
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
            // Only show live progress for running operations. Finished ops are auto-dismissed.
            val hideForArchiveModal = opProgress.isRunning &&
                (opProgress.operationType == FileOperationType.EXTRACT || opProgress.operationType == FileOperationType.COMPRESS)
            if (opProgress.isRunning && !hideForArchiveModal) {
                FileOperationProgressBanner(
                    progress = opProgress,
                    onCancel = { repository.operationRepository.cancelActiveOperation() },
                    onDismiss = { repository.operationRepository.dismissProgressBanner() },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 12.dp)
                )
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(
                    horizontal = 16.dp,
                    vertical = if (activeSession.isSelectionMode || activeOperationProgress != null) 80.dp else 16.dp
                )
        ) { data ->
            val visuals = data.visuals
            if (visuals is ExtractCompletionSnackbarVisuals) {
                Snackbar(
                    modifier = Modifier.padding(4.dp),
                    action = {
                        TextButton(
                            onClick = { data.performAction() },
                            modifier = Modifier.testTag("fm_extract_snackbar_open")
                        ) {
                            Text("OPEN", fontWeight = FontWeight.SemiBold)
                        }
                    }
                ) {
                    Text(visuals.message)
                }
            } else {
                Snackbar(snackbarData = data)
            }
        }

        propertiesEntity?.let { entity ->
            FilePropertiesOverlayPanel(
                fileEntity = entity,
                onDismissRequest = { propertiesEntity = null },
                applyNavigationBarsPadding = isMaximized,
                modifier = Modifier.align(Alignment.BottomCenter)
            )
        }
    }

    // Reattach a running background operation after process recreation / activity restart.
    LaunchedEffect(Unit) {
        activeSession.repository.operationRepository.reattachActiveWorkIfNeeded {
            triggerDataRefresh(invalidateDashboard = true)
        }
    }

    // Never leave a persistent completion banner. Surface finished batch outcomes via transient toast.
    LaunchedEffect(activeOperationProgress?.workId, activeOperationProgress?.isFinished, activeOperationProgress?.isCancelled) {
        val op = activeOperationProgress ?: return@LaunchedEffect
        if (!(op.isFinished || op.isCancelled)) return@LaunchedEffect
        val msg = when {
            op.isCancelled -> "${op.operationType.label} cancelled"
            op.operationType == FileOperationType.DELETE -> null // trash/delete flows have their own snackbars
            op.operationType == FileOperationType.EXTRACT || op.operationType == FileOperationType.COMPRESS -> {
                when {
                    op.failedCount > 0 && op.successfulCount == 0 -> op.errorMessage ?: "${op.operationType.label} failed"
                    op.failedCount > 0 -> "${op.operationType.label} finished with ${op.failedCount} failed item(s)"
                    else -> null // success handled by notification/snackbar (extract) or silently (compress foreground)
                }
            }
            op.failedCount > 0 && op.successfulCount == 0 -> op.errorMessage ?: "${op.operationType.label} failed"
            op.failedCount > 0 -> "${op.operationType.label}: ${op.successfulCount} done, ${op.failedCount} failed"
            op.skippedCount > 0 && op.successfulCount == 0 -> "${op.operationType.label}: ${op.skippedCount} skipped"
            else -> null
        }
        activeSession.repository.operationRepository.dismissProgressBanner()
        if (!msg.isNullOrBlank()) {
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
        }
    }

    // Handle completion-notification "Tap to open" destination.
    val pendingOpenFolder by FileManagerNavBridge.pendingOpenFolderPath
    LaunchedEffect(pendingOpenFolder) {
        val dest = pendingOpenFolder ?: return@LaunchedEffect
        FileManagerNavBridge.pendingOpenFolderPath.value = null
        val destFile = File(dest)
        val folder = when {
            destFile.isDirectory -> destFile
            destFile.parentFile?.isDirectory == true -> destFile.parentFile!!
            else -> null
        }
        if (folder != null) {
            openFolderRoute(folder, folder.name)
        }
    }

    // Restore live progress modal when the ongoing-operation notification is tapped.
    val pendingRestoreOpId by FileManagerNavBridge.pendingRestoreOperationId
    LaunchedEffect(pendingRestoreOpId) {
        val restoreId = pendingRestoreOpId ?: return@LaunchedEffect
        FileManagerNavBridge.pendingRestoreOperationId.value = null
        backgroundedArchiveWorkId = null
        activeSession.repository.operationRepository.reattachActiveWorkIfNeeded {
            triggerDataRefresh(invalidateDashboard = true)
        }
    }

    val showTrashUndoSnackbar: (List<File>) -> Unit = { trashedItems ->
        if (trashedItems.isNotEmpty()) {
            undoSnackbarJob?.cancel()
            snackbarHostState.currentSnackbarData?.dismiss()
            undoSnackbarJob = scope.launch {
                val autoDismiss = launch {
                    delay(3000)
                    snackbarHostState.currentSnackbarData?.dismiss()
                }
                val res = snackbarHostState.showSnackbar(
                    message = "Moved ${trashedItems.size} item(s) to Trash",
                    actionLabel = "UNDO",
                    duration = SnackbarDuration.Indefinite
                )
                autoDismiss.cancel()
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
                        scope.launch {
                            val conflicts = withContext(Dispatchers.IO) {
                                repository.operationRepository.detectConflicts(action.files, destDir)
                            }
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
                    }
                    is PendingFolderAction.Move -> {
                        scope.launch {
                            val conflicts = withContext(Dispatchers.IO) {
                                repository.operationRepository.detectConflicts(action.files, destDir)
                            }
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
                    }
                    is PendingFolderAction.Compress -> {
                        scope.launch {
                            val runningOp = activeSession.repository.operationRepository.operationProgress.value
                            if (runningOp != null && runningOp.isRunning && runningOp.operationType == FileOperationType.COMPRESS) {
                                Toast.makeText(context, "Compression already in progress", Toast.LENGTH_SHORT).show()
                                return@launch
                            }
                            trackedExtractArchiveName = action.files.firstOrNull()?.name.orEmpty()
                            backgroundedArchiveWorkId = null
                            showExtractProgressModal = true
                            try {
                                activeSession.repository.operationRepository.enqueueCompressOperation(
                                    sources = action.files,
                                    destinationDir = destDir,
                                    onCompleted = { triggerDataRefresh(invalidateDashboard = true) }
                                )
                                clearSelection()
                            } catch (t: Throwable) {
                                showExtractProgressModal = false
                                Toast.makeText(context, t.message ?: "Unable to start compression", Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                    is PendingFolderAction.Extract -> {
                        startSafeExtractFlow(action.files, destDir)
                    }
                }
            }
        )
    }

    pendingExtractPassword?.let { state ->
        ArchivePasswordDialog(
            archiveName = state.inspection.archiveFile.name,
            attemptsRemaining = state.attemptsRemaining,
            errorMessage = state.errorMessage,
            onDismiss = { pendingExtractPassword = null },
            onSubmit = { enteredPwd ->
                scope.launch {
                    val isValid = withContext(Dispatchers.IO) {
                        when (state.inspection.format) {
                            SupportedArchiveFormat.ZIP -> ArchiveExtractor.verifyZipPassword(
                                state.inspection.archiveFile,
                                enteredPwd
                            )
                            SupportedArchiveFormat.SEVEN_Z -> runCatching {
                                SevenZFile.builder()
                                    .setFile(state.inspection.archiveFile)
                                    .setPassword(enteredPwd.toCharArray())
                                    .get()
                                    .use { sz ->
                                        val entry = sz.nextEntry
                                        if (entry != null && !entry.isDirectory) {
                                            sz.getInputStream(entry).use { it.read(ByteArray(32)) }
                                        }
                                    }
                                true
                            }.getOrDefault(false)
                            else -> true
                        }
                    }
                    if (!isValid) {
                        val remaining = state.attemptsRemaining - 1
                        if (remaining <= 0) {
                            pendingExtractPassword = null
                            Toast.makeText(
                                context,
                                "Incorrect password. Maximum attempts reached.",
                                Toast.LENGTH_LONG
                            ).show()
                        } else {
                            pendingExtractPassword = state.copy(
                                attemptsRemaining = remaining,
                                errorMessage = "Incorrect password ($remaining ${if (remaining == 1) "try" else "tries"} left)"
                            )
                        }
                    } else {
                        pendingExtractPassword = null
                        if (state.inspection.requiresRatioConfirmation) {
                            pendingExtractRatio = PendingExtractRatioState(
                                archives = state.archives,
                                destinationParentDir = state.destinationParentDir,
                                password = enteredPwd,
                                inspection = state.inspection
                            )
                        } else {
                            launchExtractWorker(state.archives, state.destinationParentDir, enteredPwd)
                        }
                    }
                }
            }
        )
    }

    pendingExtractRatio?.let { state ->
        ArchiveRatioWarningDialog(
            archiveName = state.inspection.archiveFile.name,
            maxRatio = state.inspection.maxCompressionRatio,
            declaredBytes = state.inspection.declaredUncompressedBytes,
            onDismiss = { pendingExtractRatio = null },
            onProceed = {
                val target = state
                pendingExtractRatio = null
                launchExtractWorker(target.archives, target.destinationParentDir, target.password)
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
                val files = filesToCompress
                compressChoiceFiles = null
                scope.launch {
                    val runningOp = activeSession.repository.operationRepository.operationProgress.value
                    if (runningOp != null && runningOp.isRunning && runningOp.operationType == FileOperationType.COMPRESS) {
                        Toast.makeText(context, "Compression already in progress", Toast.LENGTH_SHORT).show()
                        return@launch
                    }
                    val destDir = withContext(Dispatchers.IO) {
                        files.firstOrNull()?.parentFile?.takeIf { it.exists() && it.canWrite() }
                            ?: activeSession.repository.resolveDownloadsDir().apply { if (!exists()) mkdirs() }
                    }
                    trackedExtractArchiveName = files.firstOrNull()?.name.orEmpty()
                    backgroundedArchiveWorkId = null
                    showExtractProgressModal = true
                    try {
                        activeSession.repository.operationRepository.enqueueCompressOperation(
                            sources = files,
                            destinationDir = destDir,
                            onCompleted = { triggerDataRefresh(invalidateDashboard = true) }
                        )
                        clearSelection()
                    } catch (t: Throwable) {
                        showExtractProgressModal = false
                        Toast.makeText(context, t.message ?: "Unable to start compression", Toast.LENGTH_LONG).show()
                    }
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
                scope.launch {
                    val (tags, count) = withContext(Dispatchers.IO) {
                        repository.loadTags() to repository.countAllTaggedFilesAsync(forceRecheck = true)
                    }
                    activeSession.allTags = tags
                    activeSession.taggedCount = count
                    activeSession.refreshTick++
                }
            }
        )
    }

    if (showAddToSafePicker) {
        AddToSafePickerDialog(
            repository = repository,
            onDismiss = { showAddToSafePicker = false },
            onLockSelectedFiles = { pickedFiles ->
                showAddToSafePicker = false
                requestMoveToPrivateSafe(pickedFiles)
            }
        )
    }

    pendingSafeAuthAction?.let { authorizedAction ->
        SafePinAuthDialog(
            authManager = repository.vaultAuthManager,
            onDismiss = { pendingSafeAuthAction = null },
            onAuthenticated = {
                activeSession.isVaultUnlocked = true
                val actionToRun = authorizedAction
                pendingSafeAuthAction = null
                actionToRun()
            }
        )
    }

    if (showSearchFilterSheet) {
        SearchFilterSheetDialog(
            initialTypeFilter = activeSession.searchTypeFilter,
            initialSortOption = activeSession.searchSortOption,
            onDismiss = { showSearchFilterSheet = false },
            onReset = {
                activeSession.searchTypeFilter = SearchTypeFilter.ALL
                activeSession.searchSortOption = SearchSortOption.RELEVANCE
                showSearchFilterSheet = false
            },
            onApply = { nextType, nextSort ->
                activeSession.searchTypeFilter = nextType
                activeSession.searchSortOption = nextSort
                showSearchFilterSheet = false
                if (currentRoute !is FileManagerRoute.SearchResults) {
                    openSearchHub(activeSession.searchQuery)
                }
            }
        )
    }

    val runningArchiveOp = activeOperationProgress?.takeIf {
        it.isRunning &&
            (it.operationType == FileOperationType.EXTRACT || it.operationType == FileOperationType.COMPRESS) &&
            it.workId != backgroundedArchiveWorkId
    }
    // Keep modal state coherent when operation ends.
    LaunchedEffect(activeOperationProgress?.workId, activeOperationProgress?.isRunning) {
        val op = activeOperationProgress
        if (op == null || !op.isRunning) {
            backgroundedArchiveWorkId = null
            if (op?.operationType == FileOperationType.EXTRACT || op?.operationType == FileOperationType.COMPRESS) {
                showExtractProgressModal = false
                isLaunchingExtract = false
                trackedExtractArchiveName = ""
            }
        }
    }
    if (runningArchiveOp != null) {
        ArchiveOperationProgressDialog(
            title = if (runningArchiveOp.operationType == FileOperationType.COMPRESS) "Compressing files" else "Extracting archive",
            archiveName = trackedExtractArchiveName.ifBlank { runningArchiveOp.currentFileName },
            progress = runningArchiveOp,
            onRunInBackground = { backgroundedArchiveWorkId = runningArchiveOp.workId },
            onCancel = {
                repository.operationRepository.cancelActiveOperation()
                backgroundedArchiveWorkId = null
                showExtractProgressModal = false
                isLaunchingExtract = false
                trackedExtractArchiveName = ""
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
