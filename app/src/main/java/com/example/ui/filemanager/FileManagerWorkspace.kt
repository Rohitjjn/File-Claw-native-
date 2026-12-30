package com.example.ui.filemanager

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import com.example.BuildConfig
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
import androidx.paging.compose.collectAsLazyPagingItems
import com.example.core.archive.ArchiveLimitExceededException
import com.example.core.filemanager.FileManagerRepository
import com.example.core.filemanager.VaultEntry
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.SnackbarVisuals
import com.example.core.io.FolderSizeCalculator
import com.example.core.io.FolderSizeSessionCache
import com.example.core.search.FileSearchEngine
import com.example.core.security.PathGuard
import com.example.core.security.PathMutationOp
import com.example.data.RecentFileEntity
import com.example.data.filemanager.ArchiveCompressor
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
import kotlinx.coroutines.withTimeoutOrNull
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import java.io.File
import java.util.Collections

private class ExtractCompleteSnackbarVisuals(
    override val message: String,
    val destFolder: File,
    override val actionLabel: String = "OPEN",
    override val withDismissAction: Boolean = false,
    override val duration: SnackbarDuration = SnackbarDuration.Indefinite
) : SnackbarVisuals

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

@Composable
fun FileManagerWorkspace(
    routeStack: List<FileManagerRoute>,
    onRouteStackChange: (List<FileManagerRoute>) -> Unit,
    isMaximized: Boolean,
    onToggleMaximize: () -> Unit,
    onOpenFileEntity: (RecentFileEntity) -> Unit,
    modifier: Modifier = Modifier,
    isWorkspaceVisible: Boolean = true,
    session: FileManagerWorkspaceSession? = null,
    reopenArchiveModalRequest: Boolean = false,
    onConsumeReopenArchiveModal: () -> Unit = {}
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
    val activeArchiveDisplayName by repository.operationRepository.activeArchiveDisplayName.collectAsState()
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
    var protectedBlockedMessage by remember { mutableStateOf<String?>(null) }
    var isMovingToSafe by remember { mutableStateOf(false) }
    var showArchiveProgressModal by remember { mutableStateOf(false) }
    var trackedArchiveName by remember { mutableStateOf("") }
    var isLaunchingArchiveOp by remember { mutableStateOf(false) }
    var hasPromptedArchiveNotificationPerm by rememberSaveable { mutableStateOf(false) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ -> }

    val ensureArchiveNotificationPermission: () -> Unit = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasPromptedArchiveNotificationPerm) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                hasPromptedArchiveNotificationPerm = true
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    val scrollCache = activeSession.scrollCache
    val pagingFlowCache = activeSession.pagingFlowCache
    val pagingLastMutationTick = activeSession.pagingLastMutationTick
    val taggedFilesByRoute = activeSession.taggedFilesByRoute
    val folderListingByRoute = activeSession.folderListingByRoute
    var isSubLoading by remember { mutableStateOf(false) }

    LaunchedEffect(activeSession) {
        activeSession.hydrateInitialStateIfNeeded()
        activeSession.cleanScanEngine.hydrateFromRoom()
        repository.operationRepository.resumeActiveArchiveJobIfNeeded()
        if (activeSession.hasMediaPermission) {
            val warmupVideos = repository.loadTopVideosForWarmup(limit = 16)
            com.example.ui.component.VideoThumbnailCachePolicy.prefetchVideos(
                context = context,
                videos = warmupVideos,
                maxCount = 16
            )
        }
    }

    LaunchedEffect(reopenArchiveModalRequest) {
        if (reopenArchiveModalRequest) {
            repository.operationRepository.resumeActiveArchiveJobIfNeeded()
            showArchiveProgressModal = true
            onConsumeReopenArchiveModal()
        }
    }

    fun dropRouteCaches(droppedRoutes: List<FileManagerRoute>, keepFolderListings: Boolean = false) {
        activeSession.dropRouteCaches(droppedRoutes, keepFolderListings = keepFolderListings)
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
            activeSession.searchResults = emptyList()
            activeSession.searchAllRankedResults = emptyList()
            activeSession.searchTotalMatchCount = 0
            activeSession.searchPagesLoaded = 1
            activeSession.searchHasMore = false
        }
        if (currentRoute is FileManagerRoute.PrivateSafe) {
            activeSession.isVaultUnlocked = false
            repository.clearVaultTempPreviews()
        }
        if (routeStack.size > 1) {
            dropRouteCaches(listOf(currentRoute), keepFolderListings = true)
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
        val inherited = FolderBrowserSortPolicy.resolveInheritedCategoryForSubfolder(routeStack.lastOrNull())
        val next = FileManagerRoute.FolderBrowser(
            path = dir.absolutePath,
            title = title,
            inheritedCategory = inherited
        )
        val top = routeStack.lastOrNull()
        if (top !is FileManagerRoute.FolderBrowser || top.path != dir.absolutePath || top.inheritedCategory != inherited) {
            pushRoute(next)
        }
    }

    var vaultAutoLockSecondsRemaining by remember { mutableIntStateOf(60) }
    var showVaultAutoLockChip by remember { mutableStateOf(false) }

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

    // 60-second Private Safe inactivity auto-lock timer driven by VaultAutoLockController
    LaunchedEffect(currentRoute, activeSession.isVaultUnlocked, activeSession.lastVaultActivityAtMs) {
        if (currentRoute is FileManagerRoute.PrivateSafe && activeSession.isVaultUnlocked) {
            val controller = activeSession.vaultAutoLockController
            controller.startIfNeeded()
            if (activeSession.lastVaultActivityAtMs <= 0L) {
                activeSession.touchVaultActivity()
            }
            while (activeSession.isVaultUnlocked) {
                val now = System.currentTimeMillis()
                vaultAutoLockSecondsRemaining = controller.remainingSeconds(now)
                showVaultAutoLockChip = controller.shouldShowChip(now)
                if (controller.shouldLock(now)) {
                    activeSession.isVaultUnlocked = false
                    showVaultAutoLockChip = false
                    clearSelection()
                    repository.clearVaultTempPreviews()
                    Toast.makeText(context, "Private Safe auto-locked after inactivity", Toast.LENGTH_SHORT).show()
                    break
                }
                delay(500L)
            }
        } else {
            vaultAutoLockSecondsRemaining = 60
            showVaultAutoLockChip = false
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
        var pausedWhileActive = false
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
                    if (pausedWhileActive) {
                        pausedWhileActive = false
                        repository.invalidateDashboardCache()
                        activeSession.mutationTick++
                        activeSession.forceDashboardRefreshTick++
                    }
                    activeSession.refreshTick++
                }
                Lifecycle.Event.ON_PAUSE -> {
                    pausedWhileActive = true
                    repository.categoryEngine.stopObserving()
                }
                Lifecycle.Event.ON_STOP -> {
                    pausedWhileActive = true
                    repository.categoryEngine.stopObserving()
                    if (activeSession.isVaultUnlocked) {
                        activeSession.isVaultUnlocked = false
                        clearSelection()
                        repository.clearVaultTempPreviews()
                    }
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
                (currentRoute !is FileManagerRoute.SearchResults && activeSession.searchQuery.isNotEmpty())
            )
    ) {
        when {
            propertiesEntity != null -> propertiesEntity = null
            pendingConflict != null -> pendingConflict = null
            activeSession.isSelectionMode -> clearSelection()
            activeSession.cleanSelectedPaths.isNotEmpty() -> activeSession.cleanSelectedPaths = emptySet()
            currentRoute !is FileManagerRoute.SearchResults && activeSession.searchQuery.isNotEmpty() -> {
                activeSession.searchQuery = ""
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

    // Debounced search supporting multi-token queries + SearchFilters + 100-item paging (no refreshTick flicker)
    val isSearchRouteActive = currentRoute is FileManagerRoute.SearchResults
    LaunchedEffect(
        isSearchRouteActive,
        activeSession.searchQuery,
        activeSession.searchFilters,
        activeSession.searchTriggerTick
    ) {
        if (!isSearchRouteActive) return@LaunchedEffect
        val requestRev = searchRevision + 1
        searchRevision = requestRev
        val trimmed = activeSession.searchQuery.trim()
        if (trimmed.isEmpty() && !activeSession.searchFilters.hasSearchCriteria) {
            activeSession.searchAllRankedResults = emptyList()
            activeSession.searchResults = emptyList()
            activeSession.searchTotalMatchCount = 0
            activeSession.searchPagesLoaded = 1
            activeSession.searchHasMore = false
            activeSession.isSearching = false
            return@LaunchedEffect
        }
        activeSession.isSearching = true
        if (trimmed.isNotEmpty()) delay(150L)
        val pageResult = repository.searchDeviceFilesPaged(
            query = trimmed,
            filters = activeSession.searchFilters,
            pagesLoaded = 1
        )
        if (searchRevision == requestRev) {
            activeSession.searchAllRankedResults = pageResult.allRankedFiles
            activeSession.searchResults = pageResult.visibleFiles
            activeSession.searchTotalMatchCount = pageResult.totalMatchedCount
            activeSession.searchPagesLoaded = pageResult.pageCountLoaded
            activeSession.searchHasMore = pageResult.hasMore
            activeSession.isSearching = false
        }
    }

    val activeFolderSort = (currentRoute as? FileManagerRoute.FolderBrowser)?.let { folderRoute ->
        val vol = repository.volumeResolver.findVolumeForPath(folderRoute.path)
        val rootPath = vol?.rootPath ?: repository.rootStorageDir.absolutePath
        val isRoot = FolderBrowserSortPolicy.isRootStoragePath(folderRoute.path, rootPath)
        FolderBrowserSortPolicy.resolveEffectiveFolderSort(
            inheritedCategory = folderRoute.inheritedCategory,
            isRootStorage = isRoot,
            rootSortOption = activeSession.sortOption,
            subfolderSortOverride = activeSession.subfolderSortOption,
            categorySortOptions = activeSession.categorySortOptions
        )
    } ?: activeSession.sortOption

    // Load cached/live data for active non-paged sub-route safely with cancellation cleanup
    LaunchedEffect(
        currentRoute,
        activeFolderSort,
        activeSession.sortOption,
        activeSession.subfolderSortOption,
        activeSession.tagsSortOption,
        activeSession.safeSortOption,
        activeSession.trashSortOption,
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
                isSubLoading = wasCacheMiss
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
                                repository.listDirectoryItems(
                                    dir = dir,
                                    sort = activeFolderSort,
                                    showHidden = effectiveShowHidden,
                                    skipFileSizes = wasCacheMiss
                                )
                        }
                    }
                    folderListingByRoute[routeKey] = listing
                    if (listing.activeSafUri == null && listing.items.any { !it.isDirectory && it.sizeBytes < 0L }) {
                        activeSession.sessionScope.launch {
                            val hydrated = withContext(Dispatchers.IO) {
                                repository.hydrateDirectoryItemSizes(listing.items)
                            }
                            if (folderListingByRoute[routeKey] === listing) {
                                folderListingByRoute[routeKey] = listing.copy(items = hydrated)
                            }
                        }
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
                    val (tags, taggedFiles, count) = withContext(Dispatchers.IO) {
                        val t = repository.loadTags()
                        val files = repository.getFilesForTag(route.selectedTagId, activeSession.tagsSortOption)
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
                        activeSession.vaultEntries = repository.listVaultEntries(activeSession.safeSortOption)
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
                try {
                    val loaded = repository.listTrashEntries(activeSession.trashSortOption)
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
        com.example.utils.ApkInstallHelper.promptInstallApk(context, file)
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

    LaunchedEffect(activeOperationProgress?.isRunning, activeOperationProgress?.operationType) {
        val op = activeOperationProgress
        val isArchiveOp = op != null &&
            (op.operationType == FileOperationType.EXTRACT || op.operationType == FileOperationType.COMPRESS)
        if (!isArchiveOp || op?.isRunning != true) {
            showArchiveProgressModal = false
            isLaunchingArchiveOp = false
        }
    }

    LaunchedEffect(activeOperationProgress?.isFinished) {
        if (activeOperationProgress?.isFinished == true) {
            repository.operationRepository.dismissProgressBanner()
        }
    }

    val launchExtractWorker: (List<File>, File?, String?) -> Unit = { archives, destParentDir, password ->
        if (isLaunchingArchiveOp || repository.operationRepository.hasRunningArchiveOperation()) {
            Toast.makeText(context, "Archive operation already in progress", Toast.LENGTH_SHORT).show()
        } else {
            ensureArchiveNotificationPermission()
            isLaunchingArchiveOp = true
            trackedArchiveName = if (archives.size == 1) {
                archives.first().name
            } else {
                "${archives.size} archives (${archives.firstOrNull()?.name.orEmpty()})"
            }
            showArchiveProgressModal = true
            scope.launch {
                clearSelection()
                try {
                    repository.operationRepository.enqueueExtractOperation(
                        archives = archives,
                        destinationParentDir = destParentDir,
                        password = password,
                        onCompleted = { finished ->
                            showArchiveProgressModal = false
                            isLaunchingArchiveOp = false
                            trackedArchiveName = ""
                            repository.operationRepository.dismissProgressBanner()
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
                                        val res = withTimeoutOrNull(6_000L) {
                                            snackbarHostState.showSnackbar(
                                                ExtractCompleteSnackbarVisuals(
                                                    message = "Extracted to ${destFolder.name}",
                                                    destFolder = destFolder
                                                )
                                            )
                                        }
                                        if (res == null) {
                                            snackbarHostState.currentSnackbarData?.dismiss()
                                        } else if (res == SnackbarResult.ActionPerformed) {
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
                    showArchiveProgressModal = false
                    isLaunchingArchiveOp = false
                    trackedArchiveName = ""
                    Toast.makeText(context, t.message ?: "Unable to start extraction", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    val launchCompressWorker: (List<File>, File) -> Unit = { sources, destDir ->
        if (isLaunchingArchiveOp || repository.operationRepository.hasRunningArchiveOperation()) {
            Toast.makeText(context, "Archive operation already in progress", Toast.LENGTH_SHORT).show()
        } else {
            ensureArchiveNotificationPermission()
            isLaunchingArchiveOp = true
            val resolvedArchiveTarget = ArchiveCompressor.resolveArchiveTargetFile(sources, destDir)
            trackedArchiveName = resolvedArchiveTarget.name
            showArchiveProgressModal = true
            scope.launch {
                clearSelection()
                try {
                    repository.operationRepository.enqueueCompressOperation(
                        sources = sources,
                        destinationDir = destDir,
                        onCompleted = { finished ->
                            showArchiveProgressModal = false
                            isLaunchingArchiveOp = false
                            trackedArchiveName = ""
                            repository.operationRepository.dismissProgressBanner()
                            if (finished.isCancelled) {
                                Toast.makeText(context, "Compression cancelled", Toast.LENGTH_SHORT).show()
                            } else if (finished.failedCount > 0 && finished.successfulCount == 0) {
                                Toast.makeText(
                                    context,
                                    finished.errorMessage ?: "Compression failed",
                                    Toast.LENGTH_LONG
                                ).show()
                            } else {
                                val finalName = finished.affectedPaths.firstOrNull()
                                    ?.let { File(it).name }
                                    ?: resolvedArchiveTarget.name
                                Toast.makeText(context, "Compressed to $finalName", Toast.LENGTH_SHORT).show()
                            }
                            triggerDataRefresh(invalidateDashboard = true)
                        }
                    )
                } catch (t: Throwable) {
                    showArchiveProgressModal = false
                    isLaunchingArchiveOp = false
                    trackedArchiveName = ""
                    Toast.makeText(context, t.message ?: "Unable to start compression", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    val startSafeExtractFlow: (List<File>, File?) -> Unit = { archives, destParentDir ->
        if (isLaunchingArchiveOp || repository.operationRepository.hasRunningArchiveOperation()) {
            Toast.makeText(context, "Archive operation already in progress", Toast.LENGTH_SHORT).show()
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
                val startedOutsideVault = currentRoute !is FileManagerRoute.PrivateSafe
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
                        if (startedOutsideVault) {
                            activeSession.isVaultUnlocked = false
                            repository.clearVaultTempPreviews()
                        }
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
            } else {
                // Always prompt PIN/biometric via SafePinAuthDialog for Move to Private Safe
                pendingSafeAuthAction = { performAuthorizedSafeMove(targets) }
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
            BrowserFileAction.RENAME -> {
                if (com.example.core.security.PathGuard.isProtectedFolder(file)) {
                    protectedBlockedMessage = com.example.core.security.PathGuard.protectedBlockedDialogMessage(file)
                } else {
                    renameTarget = file
                }
            }
            BrowserFileAction.COPY -> {
                val verdict = com.example.core.security.PathGuard.evaluateMutationTarget(
                    file,
                    com.example.core.security.PathMutationOp.COPY_SOURCE
                )
                if (!verdict.allowed) {
                    protectedBlockedMessage = verdict.reason ?: com.example.core.security.PathGuard.protectedBlockedDialogMessage(file)
                } else {
                    pendingFolderAction = PendingFolderAction.Copy(listOf(file))
                }
            }
            BrowserFileAction.MOVE -> {
                if (com.example.core.security.PathGuard.isProtectedFolder(file)) {
                    protectedBlockedMessage = com.example.core.security.PathGuard.protectedBlockedDialogMessage(file)
                } else {
                    pendingFolderAction = PendingFolderAction.Move(listOf(file))
                }
            }
            BrowserFileAction.MOVE_TO_SAFE -> {
                if (com.example.core.security.PathGuard.isProtectedFolder(file)) {
                    protectedBlockedMessage = com.example.core.security.PathGuard.protectedBlockedDialogMessage(file)
                } else {
                    requestMoveToPrivateSafe(listOf(file))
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
            BrowserFileAction.DELETE -> {
                if (com.example.core.security.PathGuard.isProtectedFolder(file)) {
                    protectedBlockedMessage = com.example.core.security.PathGuard.protectedBlockedDialogMessage(file)
                } else {
                    pendingDeleteTargets = listOf(file)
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
                        onLaunchSearch = { openSearchHub("") },
                        onOpenSearchFilters = { showSearchFilterSheet = true },
                        hasActiveFilter = activeSession.searchFilters.hasNonDefaultFilters,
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
                    val photosGrid = activeSession.categoryGridViews[FileManagerCategory.PHOTOS] ?: true
                    PhotoAlbumsView(
                        albums = activeSession.photoAlbums,
                        openCounts = activeSession.albumOpenCounts,
                        totalPhotos = activeSession.categoryCounts.photos,
                        isLoading = isSubLoading,
                        isMaximized = isMaximized,
                        onToggleMaximize = onToggleMaximize,
                        onSortChange = null,
                        isGridView = photosGrid,
                        onToggleGrid = {
                            val next = !photosGrid
                            activeSession.categoryGridViews[FileManagerCategory.PHOTOS] = next
                            repository.saveCategoryIsGrid(FileManagerCategory.PHOTOS, next)
                        },
                        selectedPaths = activeSession.selectedPaths,
                        isSelectionMode = activeSession.isSelectionMode,
                        onClearSelection = ::clearSelection,
                        onSelectAllAlbums = {
                            val paths = activeSession.photoAlbums.mapNotNull { album ->
                                album.folderPath.takeIf { it.isNotBlank() }
                                    ?: album.coverPath.substringBeforeLast('/', "").takeIf { it.isNotBlank() }
                            }
                            selectAllPaths(paths)
                        },
                        onToggleAlbumSelect = { album ->
                            val targetPath = album.folderPath.takeIf { it.isNotBlank() }
                                ?: album.coverPath.substringBeforeLast('/', "").takeIf { it.isNotBlank() }
                                ?: album.coverPath
                            if (targetPath.isNotBlank()) {
                                toggleSelect(File(targetPath))
                            }
                        },
                        onEnsureAlbumSelected = { album ->
                            val targetPath = album.folderPath.takeIf { it.isNotBlank() }
                                ?: album.coverPath.substringBeforeLast('/', "").takeIf { it.isNotBlank() }
                                ?: album.coverPath
                            if (targetPath.isNotBlank()) {
                                ensurePathsSelected(listOf(targetPath))
                            }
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
                            activeSession.albumOpenCounts = repository.incrementAlbumOpenCount(album)
                            pushRoute(FileManagerRoute.AlbumPhotos(album))
                        },
                        initialScrollIndex = scrollCache.getIndex(routeKey),
                        initialScrollOffset = scrollCache.getOffset(routeKey),
                        onScrollPositionChanged = { idx, off -> scrollCache.update(routeKey, idx, off) }
                    )
                }

                is FileManagerRoute.AlbumPhotos -> {
                    val rawPhotosSort = activeSession.categorySortOptions[FileManagerCategory.PHOTOS] ?: FileSortOption.DATE_DESC
                    val photosSort = com.example.core.filemanager.FileSortPolicy.normalizeAlbumSortOption(rawPhotosSort)
                    val photosGrid = activeSession.categoryGridViews[FileManagerCategory.PHOTOS] ?: true
                    val pagingKey = "${routeKey}|$photosSort"
                    val albumFlow = remember(pagingKey) {
                        pagingFlowCache.getOrPut(pagingKey) {
                            pagingLastMutationTick[pagingKey] = activeSession.mutationTick
                            repository.pagedAlbumPhotosFlow(
                                album = route.album,
                                sortOption = photosSort,
                                useArrivalOrdering = false
                            )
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
                    if (BuildConfig.DEBUG) {
                        LaunchedEffect(pagingKey) {
                            val (sqlCol, sqlAsc) = com.example.data.filemanager.CategoryArrivalSortPolicy.resolveCategorySqlSort(
                                sortOption = photosSort,
                                useArrivalOrdering = false
                            )
                            Log.d(
                                "FM_SORT",
                                "OpenAlbum=${route.album.name} sort=$photosSort sqlCol=$sqlCol asc=$sqlAsc"
                            )
                        }
                        LaunchedEffect(pagingKey, lazyPhotos.itemCount, lazyPhotos.loadState.refresh) {
                            if (lazyPhotos.itemCount > 0) {
                                val top3 = (0 until minOf(3, lazyPhotos.itemCount)).mapNotNull { idx ->
                                    lazyPhotos.peek(idx)?.let { "${it.name}(mod=${it.dateModified},add=${it.dateAdded})" }
                                }
                                Log.d("FM_SORT", "Album=${route.album.name} sort=$photosSort top3=$top3")
                            }
                        }
                    }
                    AlbumPhotosGridView(
                        title = route.album.name,
                        photos = lazyPhotos,
                        totalCount = if (route.album.id == "__ALL_PHOTOS__") activeSession.categoryCounts.photos else route.album.count,
                        isMaximized = isMaximized,
                        onToggleMaximize = onToggleMaximize,
                        sortOption = photosSort,
                        onSortChange = { next ->
                            val normalized = com.example.core.filemanager.FileSortPolicy.normalizeAlbumSortOption(next)
                            activeSession.categorySortOptions[FileManagerCategory.PHOTOS] = normalized
                            repository.saveCategorySortOption(FileManagerCategory.PHOTOS, normalized)
                        },
                        useArrivalOrder = null,
                        onToggleArrivalOrder = null,
                        allowedSortOptions = com.example.core.filemanager.FileSortPolicy.allowedSortOptionsForAlbum(),
                        isGridView = photosGrid,
                        onToggleGrid = {
                            val next = !photosGrid
                            activeSession.categoryGridViews[FileManagerCategory.PHOTOS] = next
                            repository.saveCategoryIsGrid(FileManagerCategory.PHOTOS, next)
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
                    val catSort = activeSession.categorySortOptions[route.category] ?: FileSortOption.DATE_DESC
                    val catGrid = activeSession.categoryGridViews[route.category]
                        ?: FileManagerRepository.defaultCategoryIsGrid(route.category)
                    val pagingKey = "${routeKey}|$catSort|$activeDocFilter|${activeApkTab?.name.orEmpty()}"
                    val categoryFlow = remember(pagingKey) {
                        pagingFlowCache.getOrPut(pagingKey) {
                            pagingLastMutationTick[pagingKey] = activeSession.mutationTick
                            repository.pagedCategoryEntriesFlow(
                                category = route.category,
                                sortOption = catSort,
                                docFilter = activeDocFilter,
                                apkTab = activeApkTab,
                                useArrivalOrdering = false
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
                    if (BuildConfig.DEBUG) {
                        LaunchedEffect(pagingKey, lazyEntries.itemCount, lazyEntries.loadState.refresh) {
                            if (lazyEntries.itemCount > 0) {
                                val (sqlCol, sqlAsc) = com.example.data.filemanager.CategoryArrivalSortPolicy.resolveCategorySqlSort(
                                    sortOption = catSort,
                                    useArrivalOrdering = false
                                )
                                val top3 = (0 until minOf(3, lazyEntries.itemCount)).mapNotNull { idx ->
                                    lazyEntries.peek(idx)?.let { "${it.name}(mod=${it.dateModified},add=${it.dateAdded})" }
                                }
                                Log.d(
                                    "FM_SORT",
                                    "Category=${route.category.name} sort=$catSort sqlCol=$sqlCol asc=$sqlAsc top3=$top3"
                                )
                            }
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
                            sortOption = catSort,
                            useArrivalOrder = null,
                            onToggleArrivalOrder = null,
                            isGridView = catGrid,
                            onToggleGrid = {
                                val next = !catGrid
                                activeSession.categoryGridViews[route.category] = next
                                repository.saveCategoryIsGrid(route.category, next)
                            },
                            selectedPaths = activeSession.selectedPaths,
                            isSelectionMode = activeSession.isSelectionMode,
                            onBack = ::popRoute,
                            onSortChange = { next ->
                                val normalized = com.example.core.filemanager.FileSortPolicy.normalizeCategorySortOption(next)
                                activeSession.categorySortOptions[route.category] = normalized
                                repository.saveCategorySortOption(route.category, normalized)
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
                        var systemAppsList by remember { mutableStateOf<List<SystemAppEntry>>(emptyList()) }
                        var isSystemAppsLoading by remember { mutableStateOf(false) }
                        val isSystemAppsTab = route.category == FileManagerCategory.APKS && activeApkTab == ApkInstallTab.SYSTEM
                        val effectiveCategorySort = if (isSystemAppsTab) activeSession.systemAppsSortOption else catSort
                        LaunchedEffect(
                            route.category,
                            activeApkTab,
                            effectiveCategorySort,
                            activeSession.mutationTick,
                            activeSession.refreshTick
                        ) {
                            if (isSystemAppsTab) {
                                isSystemAppsLoading = true
                                systemAppsList = repository.loadSystemApps(effectiveCategorySort)
                                isSystemAppsLoading = false
                            }
                        }
                        val shareSingleSystemApp: (SystemAppEntry) -> Unit = { app ->
                            scope.launch {
                                val cachedApk = repository.prepareSystemAppShareApk(app)
                                if (cachedApk != null) {
                                    shareMultipleFiles(context, listOf(cachedApk))
                                } else {
                                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_SUBJECT, app.label)
                                        putExtra(Intent.EXTRA_TEXT, SystemAppsPolicy.buildSystemAppShareText(app))
                                    }
                                    runCatching {
                                        context.startActivity(Intent.createChooser(shareIntent, "Share ${app.label}"))
                                    }.onFailure {
                                        Toast.makeText(context, "Unable to share ${app.label}", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            }
                        }
                        val openAppInfoSettings: (String) -> Unit = { pkgName ->
                            runCatching {
                                context.startActivity(
                                    Intent(
                                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                        Uri.parse(SystemAppsPolicy.buildAppInfoSettingsUriString(pkgName))
                                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            }.onFailure {
                                Toast.makeText(context, "Unable to open App Info", Toast.LENGTH_SHORT).show()
                            }
                        }
                        MediaCategoryListView(
                            category = route.category,
                            entries = lazyEntries,
                            totalCount = expectedTotal,
                            isMaximized = isMaximized,
                            sortOption = effectiveCategorySort,
                            useArrivalOrder = null,
                            onToggleArrivalOrder = null,
                            isGridView = catGrid,
                            onToggleGrid = {
                                val next = !catGrid
                                activeSession.categoryGridViews[route.category] = next
                                repository.saveCategoryIsGrid(route.category, next)
                            },
                            docFilter = activeSession.docFilter,
                            onDocFilterChange = { activeSession.docFilter = it },
                            apkTab = activeSession.apkTab,
                            onApkTabChange = { nextTab ->
                                clearSelection()
                                activeSession.apkTab = nextTab
                            },
                            systemApps = systemAppsList,
                            isSystemAppsLoading = isSystemAppsLoading,
                            onOpenSystemAppInfo = openAppInfoSettings,
                            onShareSystemApp = shareSingleSystemApp,
                            onCompressSystemApp = { app ->
                                if (app.canReadApk) {
                                    pendingFolderAction = PendingFolderAction.Compress(listOf(File(app.sourceApkPath)))
                                } else {
                                    Toast.makeText(context, "System APK is protected and cannot be compressed", Toast.LENGTH_SHORT).show()
                                }
                            },
                            selectedPaths = activeSession.selectedPaths,
                            isSelectionMode = activeSession.isSelectionMode,
                            onBack = ::popRoute,
                            onSortChange = { next ->
                                if (isSystemAppsTab) {
                                    val normalized = com.example.core.filemanager.FileSortPolicy.normalizeSystemAppsSortOption(next)
                                    activeSession.systemAppsSortOption = normalized
                                    repository.saveSystemAppsSortOption(normalized)
                                } else {
                                    val normalized = com.example.core.filemanager.FileSortPolicy.normalizeCategorySortOption(next)
                                    activeSession.categorySortOptions[route.category] = normalized
                                    repository.saveCategorySortOption(route.category, normalized)
                                }
                            },
                            onClearSelection = ::clearSelection,
                            onSelectAllMatching = {
                                if (route.category != FileManagerCategory.APKS || activeApkTab != ApkInstallTab.SYSTEM || SystemAppsPolicy.isSelectableInSystemTab()) {
                                    scope.launch {
                                        selectAllPaths(
                                            repository.queryMatchingPathsForCategory(
                                                category = route.category,
                                                docFilter = activeDocFilter,
                                                apkTab = activeApkTab
                                            )
                                        )
                                    }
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
                    val isRootFolder = FolderBrowserSortPolicy.isRootStoragePath(route.path, browserRootPath)
                    val effectiveSort = FolderBrowserSortPolicy.resolveEffectiveFolderSort(
                        inheritedCategory = route.inheritedCategory,
                        isRootStorage = isRootFolder,
                        rootSortOption = activeSession.sortOption,
                        subfolderSortOverride = activeSession.subfolderSortOption,
                        categorySortOptions = activeSession.categorySortOptions
                    )
                    if (BuildConfig.DEBUG) {
                        LaunchedEffect(routeKey, route.inheritedCategory, effectiveSort) {
                            val (sqlCol, sqlAsc) = com.example.data.filemanager.CategoryArrivalSortPolicy.resolveCategorySqlSort(
                                sortOption = effectiveSort,
                                useArrivalOrdering = false
                            )
                            Log.d(
                                "FM_SORT",
                                "OpenFolder=${route.path} inherited=${route.inheritedCategory} sort=$effectiveSort effectiveCol=$sqlCol asc=$sqlAsc"
                            )
                        }
                    }
                    FolderBrowserView(
                        currentPath = route.path,
                        rootPath = browserRootPath,
                        rootLabel = browserRootLabel,
                        title = route.title,
                        items = directItems,
                        isLoading = isSubLoading,
                        isMaximized = isMaximized,
                        sortOption = effectiveSort,
                        useArrivalOrder = null,
                        onToggleArrivalOrder = null,
                        isGridView = activeSession.folderGridView,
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
                            dropRouteCaches(routeStack.filter { it.stateKey() !in nextKeys }, keepFolderListings = true)
                            onRouteStackChange(nextStack)
                        },
                        allowedSortOptions = when (route.inheritedCategory) {
                            FileManagerCategory.PHOTOS -> com.example.core.filemanager.FileSortPolicy.allowedSortOptionsForAlbum()
                            null -> com.example.core.filemanager.FileSortPolicy.allowedSortOptionsForFolders()
                            else -> com.example.core.filemanager.FileSortPolicy.allowedSortOptionsForCategory()
                        },
                        onSortChange = { next ->
                            val inheritedCat = route.inheritedCategory
                            if (inheritedCat != null) {
                                val normalized = if (inheritedCat == FileManagerCategory.PHOTOS) {
                                    com.example.core.filemanager.FileSortPolicy.normalizeAlbumSortOption(next)
                                } else {
                                    com.example.core.filemanager.FileSortPolicy.normalizeCategorySortOption(next)
                                }
                                activeSession.categorySortOptions[inheritedCat] = normalized
                                repository.saveCategorySortOption(inheritedCat, normalized)
                            } else if (isRootFolder) {
                                val normalized = com.example.core.filemanager.FileSortPolicy.normalizeFolderSortOption(next)
                                activeSession.sortOption = normalized
                                repository.saveSortOption(normalized)
                            } else {
                                val normalized = com.example.core.filemanager.FileSortPolicy.normalizeFolderSortOption(next)
                                activeSession.subfolderSortOption = normalized
                                repository.saveSubfolderSortOption(normalized)
                            }
                        },
                        onToggleGrid = {
                            val next = !activeSession.folderGridView
                            activeSession.folderGridView = next
                            repository.saveFolderIsGrid(next)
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
                        sortOption = activeSession.tagsSortOption,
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
                            activeSession.tagsSortOption = it
                            repository.saveTagsSortOption(it)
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
                        sortOption = activeSession.safeSortOption,
                        onSortChange = {
                            activeSession.safeSortOption = it
                            repository.saveSafeSortOption(it)
                        },
                        selectedPaths = activeSession.selectedPaths,
                        isSelectionMode = activeSession.isSelectionMode,
                        onUnlocked = {
                            activeSession.isVaultUnlocked = true
                            activeSession.touchVaultActivity()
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
                        onScrollPositionChanged = { idx, off -> scrollCache.update(routeKey, idx, off) },
                        is3dAnimationsEnabled = activeSession.is3dAnimationsEnabled,
                        autoLockRemainingSeconds = vaultAutoLockSecondsRemaining,
                        showAutoLockChip = showVaultAutoLockChip,
                        onVaultInteraction = { activeSession.touchVaultActivity() }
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
                        sortOption = activeSession.trashSortOption,
                        onSortChange = {
                            val normalized = com.example.core.filemanager.FileSortPolicy.normalizeTrashSortOption(it)
                            activeSession.trashSortOption = normalized
                            repository.saveTrashSortOption(normalized)
                        },
                        selectedPaths = activeSession.selectedPaths,
                        isSelectionMode = activeSession.isSelectionMode,
                        onBack = ::popRoute,
                        onClearSelection = ::clearSelection,
                        onSelectAll = ::selectAll,
                        onEnterSelectionMode = {
                            activeSession.selectedPaths = emptySet()
                            activeSession.isSelectionMode = true
                        },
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
                                            val res = withTimeoutOrNull(3_000L) {
                                                snackbarHostState.showSnackbar(
                                                    message = "Moved ${immediate.affectedFiles.size} item(s) to Trash",
                                                    actionLabel = "UNDO",
                                                    duration = SnackbarDuration.Indefinite
                                                )
                                            }
                                            if (res == null) {
                                                snackbarHostState.currentSnackbarData?.dismiss()
                                            } else if (res == SnackbarResult.ActionPerformed) {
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
                        },
                        hasStoragePermission = activeSession.hasMediaPermission || activeSession.hasFullFileAccess,
                        is3dAnimationsEnabled = activeSession.is3dAnimationsEnabled,
                        onToggle3dAnimations = { enabled ->
                            activeSession.is3dAnimationsEnabled = enabled
                            repository.save3dAnimationsEnabled(enabled)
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
                                        val res = withTimeoutOrNull(3_000L) {
                                            snackbarHostState.showSnackbar(
                                                message = "Moved ${immediate.affectedFiles.size} item(s) to Trash",
                                                actionLabel = "UNDO",
                                                duration = SnackbarDuration.Indefinite
                                            )
                                        }
                                        if (res == null) {
                                            snackbarHostState.currentSnackbarData?.dismiss()
                                        } else if (res == SnackbarResult.ActionPerformed) {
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
                        onBack = ::popRoute,
                        is3dAnimationsEnabled = activeSession.is3dAnimationsEnabled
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
                        typeFilter = activeSession.searchFilters.type,
                        onTypeFilterChange = { nextType ->
                            val updated = activeSession.searchFilters.copy(type = nextType)
                            activeSession.searchFilters = updated
                            repository.saveSearchFilters(updated)
                        },
                        searchSort = activeSession.searchFilters.sort,
                        onSearchSortChange = { nextSort ->
                            val updated = activeSession.searchFilters.copy(sort = nextSort)
                            activeSession.searchFilters = updated
                            repository.saveSearchFilters(updated)
                        },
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
                        hasActiveFilter = activeSession.searchFilters.hasNonDefaultFilters,
                        filters = activeSession.searchFilters,
                        onFiltersChange = { updated ->
                            activeSession.searchFilters = updated
                            repository.saveSearchFilters(updated)
                        },
                        totalMatchCount = activeSession.searchTotalMatchCount,
                        hasMore = activeSession.searchHasMore,
                        onLoadMore = {
                            val nextPage = activeSession.searchPagesLoaded + 1
                            val sliced = FileSearchEngine.slicePage(activeSession.searchAllRankedResults, nextPage)
                            activeSession.searchPagesLoaded = sliced.pageCountLoaded
                            activeSession.searchResults = sliced.visibleFiles
                            activeSession.searchHasMore = sliced.hasMore
                        },
                        volumes = activeSession.removableVolumes,
                        internalRootPath = repository.rootStorageDir.absolutePath,
                        initialScrollIndex = scrollCache.getIndex(routeKey),
                        initialScrollOffset = scrollCache.getOffset(routeKey),
                        onScrollPositionChanged = { idx, off -> scrollCache.update(routeKey, idx, off) }
                    )
                }
            }
            }
            }
        }

        val isSystemAppsTabActive = currentRoute is FileManagerRoute.CategoryList &&
            currentRoute.category == FileManagerCategory.APKS &&
            activeSession.apkTab == ApkInstallTab.SYSTEM &&
            !SystemAppsPolicy.isSelectableInSystemTab()
        if (!isSystemAppsTabActive && activeSession.isSelectionMode && activeSession.selectedPaths.isNotEmpty() &&
            (currentRoute !is FileManagerRoute.PrivateSafe || activeSession.isVaultUnlocked)
        ) {
            val selectedFiles = remember(activeSession.selectedPaths) {
                activeSession.selectedPaths
                    .filterNot { it.startsWith(SystemAppEntry.SYSTEM_APP_SELECTION_PREFIX) }
                    .map { File(it) }
            }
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
                onCopy = {
                    val blocked = selectedFiles.firstOrNull {
                        !com.example.core.security.PathGuard.evaluateMutationTarget(
                            it,
                            com.example.core.security.PathMutationOp.COPY_SOURCE
                        ).allowed
                    }
                    if (blocked != null) {
                        protectedBlockedMessage = com.example.core.security.PathGuard.protectedBlockedDialogMessage(blocked)
                    } else {
                        pendingFolderAction = PendingFolderAction.Copy(selectedFiles)
                    }
                },
                onMove = {
                    val blocked = selectedFiles.firstOrNull { com.example.core.security.PathGuard.isProtectedFolder(it) }
                    if (blocked != null) {
                        protectedBlockedMessage = com.example.core.security.PathGuard.protectedBlockedDialogMessage(blocked)
                    } else {
                        pendingFolderAction = PendingFolderAction.Move(selectedFiles)
                    }
                },
                onRename = {
                    selectedFiles.firstOrNull()?.let { target ->
                        if (com.example.core.security.PathGuard.isProtectedFolder(target)) {
                            protectedBlockedMessage = com.example.core.security.PathGuard.protectedBlockedDialogMessage(target)
                        } else {
                            renameTarget = target
                        }
                    }
                },
                onCompress = {
                    val blocked = selectedFiles.firstOrNull { com.example.core.security.PathGuard.isProtectedFolder(it) }
                    if (blocked != null) {
                        protectedBlockedMessage = com.example.core.security.PathGuard.protectedBlockedDialogMessage(blocked)
                    } else {
                        compressChoiceFiles = selectedFiles
                    }
                },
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
                        val blocked = selectedFiles.firstOrNull { com.example.core.security.PathGuard.isProtectedFolder(it) }
                        if (blocked != null) {
                            protectedBlockedMessage = com.example.core.security.PathGuard.protectedBlockedDialogMessage(blocked)
                        } else {
                            pendingDeleteTargets = selectedFiles
                        }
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
            val hideBannerForArchiveModal = showArchiveProgressModal &&
                (opProgress.operationType == FileOperationType.EXTRACT || opProgress.operationType == FileOperationType.COMPRESS)
            if (opProgress.isRunning && !hideBannerForArchiveModal) {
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
                    vertical = if (activeSession.isSelectionMode || (activeOperationProgress?.isRunning == true)) 80.dp else 16.dp
                )
        ) { snackbarData: SnackbarData ->
            val visuals = snackbarData.visuals
            if (visuals is ExtractCompleteSnackbarVisuals) {
                Snackbar(
                    containerColor = MaterialTheme.colorScheme.inverseSurface,
                    contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                    action = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(
                                onClick = { snackbarData.performAction() },
                                modifier = Modifier.testTag("fm_extract_open_btn")
                            ) {
                                Text("OPEN", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                            }
                            TextButton(
                                onClick = {
                                    undoSnackbarJob?.cancel()
                                    snackbarData.dismiss()
                                    scope.launch {
                                        val deleted = withContext(Dispatchers.IO) {
                                            val verdict = PathGuard.evaluateMutationTarget(
                                                visuals.destFolder,
                                                PathMutationOp.DELETE
                                            )
                                            verdict.allowed && visuals.destFolder.exists() && visuals.destFolder.deleteRecursively()
                                        }
                                        if (deleted) {
                                            Toast.makeText(
                                                context,
                                                "Undid extraction of ${visuals.destFolder.name}",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                            triggerDataRefresh(invalidateDashboard = true)
                                        } else {
                                            Toast.makeText(
                                                context,
                                                "Unable to undo extraction",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    }
                                },
                                modifier = Modifier.testTag("fm_extract_undo_btn")
                            ) {
                                Text("UNDO", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                ) {
                    Text(visuals.message, maxLines = 2)
                }
            } else {
                Snackbar(snackbarData = snackbarData)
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

    val showTrashUndoSnackbar: (List<File>) -> Unit = { trashedItems ->
        if (trashedItems.isNotEmpty()) {
            undoSnackbarJob?.cancel()
            snackbarHostState.currentSnackbarData?.dismiss()
            undoSnackbarJob = scope.launch {
                val res = withTimeoutOrNull(3_000L) {
                    snackbarHostState.showSnackbar(
                        message = "Moved ${trashedItems.size} item(s) to Trash",
                        actionLabel = "UNDO",
                        duration = SnackbarDuration.Indefinite
                    )
                }
                if (res == null) {
                    snackbarHostState.currentSnackbarData?.dismiss()
                } else if (res == SnackbarResult.ActionPerformed) {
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
            previewExtensions = targets.mapNotNull { it.extension.takeIf(String::isNotBlank) }.take(3),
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
            previewExtensions = targets.mapNotNull { it.extension.takeIf(String::isNotBlank) }.take(3),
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
        PermanentDeleteBottomSheet(
            itemCount = 0,
            isEmptyTrash = true,
            onDismiss = { showEmptyTrashConfirm = false },
            onConfirmDelete = {
                showEmptyTrashConfirm = false
                scope.launch {
                    val res = repository.emptyTrash()
                    Toast.makeText(context, "Removed ${res.successfulCount} item(s)", Toast.LENGTH_SHORT).show()
                    triggerDataRefresh(invalidateDashboard = false)
                }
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
                        launchCompressWorker(action.files, destDir)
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
                    val destDir = withContext(Dispatchers.IO) {
                        files.firstOrNull()?.parentFile?.takeIf { it.exists() && it.canWrite() }
                            ?: repository.resolveDownloadsDir().apply { if (!exists()) mkdirs() }
                    }
                    launchCompressWorker(files, destDir)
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
            is3dAnimationsEnabled = activeSession.is3dAnimationsEnabled,
            onDismiss = { pendingSafeAuthAction = null },
            onAuthenticated = {
                activeSession.isVaultUnlocked = true
                activeSession.touchVaultActivity()
                val actionToRun = authorizedAction
                pendingSafeAuthAction = null
                actionToRun()
            }
        )
    }

    if (showSearchFilterSheet) {
        SearchFilterSheetDialog(
            initialFilters = activeSession.searchFilters,
            query = activeSession.searchQuery,
            repository = repository,
            volumes = activeSession.removableVolumes,
            onDismiss = { showSearchFilterSheet = false },
            onReset = {
                val reset = SearchFilters()
                activeSession.searchFilters = reset
                repository.saveSearchFilters(reset)
                showSearchFilterSheet = false
            },
            onApply = { nextFilters ->
                activeSession.searchFilters = nextFilters
                repository.saveSearchFilters(nextFilters)
                showSearchFilterSheet = false
                if (currentRoute !is FileManagerRoute.SearchResults) {
                    openSearchHub(activeSession.searchQuery)
                } else {
                    activeSession.searchTriggerTick++
                }
            }
        )
    }

    val activeArchiveProgress = activeOperationProgress?.takeIf {
        showArchiveProgressModal &&
            (it.operationType == FileOperationType.EXTRACT || it.operationType == FileOperationType.COMPRESS) &&
            it.isRunning
    }
    if (activeArchiveProgress != null) {
        ArchiveExtractionProgressDialog(
            archiveName = trackedArchiveName
                .ifBlank { activeArchiveDisplayName }
                .ifBlank { activeArchiveProgress.currentFileName },
            progress = activeArchiveProgress,
            onRunInBackground = {
                ensureArchiveNotificationPermission()
                showArchiveProgressModal = false
            },
            onCancel = {
                repository.operationRepository.cancelActiveOperation()
                showArchiveProgressModal = false
                isLaunchingArchiveOp = false
                trackedArchiveName = ""
            }
        )
    }

    protectedBlockedMessage?.let { blockedMsg ->
        AlertDialog(
            onDismissRequest = { protectedBlockedMessage = null },
            title = { Text("Protected folder", fontWeight = FontWeight.SemiBold) },
            text = { Text(blockedMsg) },
            confirmButton = {
                Button(
                    onClick = { protectedBlockedMessage = null },
                    modifier = Modifier.testTag("fm_protected_blocked_ok")
                ) {
                    Text("OK")
                }
            }
        )
    }
}

@Composable
private fun FileManagerTopBar(
    onLaunchSearch: () -> Unit,
    onOpenSearchFilters: () -> Unit,
    hasActiveFilter: Boolean,
    isMaximized: Boolean,
    onToggleMaximize: () -> Unit,
    onSearchBoundsChanged: (Rect) -> Unit
) {
    val pulseTransition = rememberInfiniteTransition(label = "top_filter_dot_pulse")
    val pulseAlpha by pulseTransition.animateFloat(
        initialValue = 0.45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(900),
            repeatMode = RepeatMode.Reverse
        ),
        label = "top_filter_dot_alpha"
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (isMaximized) 8.dp else 6.dp)
    ) {
        Surface(
            onClick = onLaunchSearch,
            shape = RoundedCornerShape(if (isMaximized) 15.dp else 13.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(
                width = if (hasActiveFilter) 1.3.dp else 1.dp,
                color = if (hasActiveFilter) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.72f)
                } else {
                    MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)
                }
            ),
            shadowElevation = 0.5.dp,
            modifier = Modifier
                .weight(1f)
                .height(if (isMaximized) 44.dp else 40.dp)
                .onGloballyPositioned { coords -> onSearchBoundsChanged(coords.boundsInRoot()) }
                .testTag("fm_search_input")
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = 11.dp, end = 4.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Search,
                    contentDescription = "Search files",
                    tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.52f),
                    modifier = Modifier.size(17.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (isMaximized) "Search files, .pdf, folders…" else "Search files, photos…",
                    fontSize = if (isMaximized) 13.5.sp else 12.sp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.48f),
                    maxLines = 1,
                    modifier = Modifier.weight(1f)
                )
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
                        if (hasActiveFilter) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = pulseAlpha))
                            )
                        }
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
