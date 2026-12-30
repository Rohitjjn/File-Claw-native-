package com.example.ui.filemanager

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.paging.PagingData
import androidx.paging.cachedIn
import com.example.core.filemanager.FileManagerRepository
import com.example.core.filemanager.VaultEntry
import com.example.data.filemanager.CleanScanEngine
import com.example.data.filemanager.StorageVolumeInfo
import com.example.domain.filemanager.BoundedLruCache
import com.example.domain.filemanager.CleanDetailSort
import com.example.domain.filemanager.DirectoryListingResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File

class RouteScrollCache(
    val positions: MutableMap<String, Pair<Int, Int>> = HashMap()
) {
    fun getIndex(key: String): Int = positions[key]?.first ?: 0
    fun getOffset(key: String): Int = positions[key]?.second ?: 0
    fun update(key: String, index: Int, offset: Int) {
        positions[key] = index to offset
    }
}

private data class ManagedPagingFlowEntry(
    val flow: Flow<PagingData<MediaEntry>>,
    val childScope: CoroutineScope
)

class ManagedPagingFlowCache(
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

class LruSnapshotStateCache<T>(maxEntries: Int = 6) {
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

/**
 * Long-lived session container for File Manager UI state, caches, scroll positions,
 * and Paging flows. Hosted in [com.example.viewmodel.MainViewModel] so switching between
 * Recent and File System tabs or maximizing/minimizing never recreates repositories,
 * ContentObservers, or Paging streams.
 */
class FileManagerWorkspaceSession(appContext: Context) {

    val repository = FileManagerRepository(appContext.applicationContext)
    val cleanScanEngine by lazy { CleanScanEngine(appContext.applicationContext, repository) }
    val sessionScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    var cleanSortOption by mutableStateOf(CleanDetailSort.SIZE_DESC)
    var cleanSelectedPaths by mutableStateOf<Set<String>>(emptySet())

    val pagingFlowCache = ManagedPagingFlowCache(maxEntries = 8, parentScope = sessionScope)
    val pagingLastMutationTick = HashMap<String, Int>()
    val scrollCache = RouteScrollCache()
    val folderListingByRoute = LruSnapshotStateCache<DirectoryListingResult>(maxEntries = 16)
    val taggedFilesByRoute = LruSnapshotStateCache<List<File>>(maxEntries = 6)

    var hasHydratedInitialState by mutableStateOf(false)
        private set

    var searchQuery by mutableStateOf("")
    var searchFilters by mutableStateOf(SearchFilters())
    var searchTypeFilter: SearchTypeFilter
        get() = searchFilters.type
        set(value) {
            if (searchFilters.type != value) {
                searchFilters = searchFilters.copy(type = value)
            }
        }
    var searchSortOption: SearchSortOption
        get() = searchFilters.sort
        set(value) {
            if (searchFilters.sort != value) {
                searchFilters = searchFilters.copy(sort = value)
            }
        }
    var recentSearches by mutableStateOf<List<String>>(emptyList())
    var searchResults by mutableStateOf<List<File>>(emptyList())
    var searchAllRankedResults by mutableStateOf<List<File>>(emptyList())
    var searchTotalMatchCount by mutableIntStateOf(0)
    var searchPagesLoaded by mutableIntStateOf(1)
    var searchHasMore by mutableStateOf(false)
    var searchTriggerTick by mutableIntStateOf(0)
    var isSearching by mutableStateOf(false)
    var is3dAnimationsEnabled by mutableStateOf(true)

    var hasMediaPermission by mutableStateOf(false)
    var hasFullFileAccess by mutableStateOf(false)

    var storageStats by mutableStateOf(DeviceStorageStats())
    var storageBreakdown by mutableStateOf(StorageBreakdown())
    var categoryCounts by mutableStateOf(CategoryCounts())
    var removableVolumes by mutableStateOf<List<StorageVolumeInfo>>(emptyList())
    var isLoadingCounts by mutableStateOf(true)

    var refreshTick by mutableIntStateOf(0)
    var mutationTick by mutableIntStateOf(0)
    var recentDeviceFilesCount by mutableIntStateOf(0)
    var recentDeviceFilesRefreshTick by mutableIntStateOf(0)
    var forceDashboardRefreshTick by mutableIntStateOf(0)
    var handledForceTick by mutableIntStateOf(0)

    var sortOption by mutableStateOf(FileSortOption.NAME_ASC)
    var subfolderSortOption by mutableStateOf<FileSortOption?>(null)
    var systemAppsSortOption by mutableStateOf(FileSortOption.NAME_ASC)
    var folderGridView by mutableStateOf(false)
    val categorySortOptions = mutableStateMapOf<FileManagerCategory, FileSortOption>().apply {
        FileManagerCategory.entries.forEach { put(it, FileSortOption.DATE_DESC) }
    }
    val categoryArrivalOrders = mutableStateMapOf<FileManagerCategory, Boolean>().apply {
        FileManagerCategory.entries.forEach { put(it, false) }
    }
    val categoryGridViews = mutableStateMapOf<FileManagerCategory, Boolean>().apply {
        FileManagerCategory.entries.forEach { put(it, FileManagerRepository.defaultCategoryIsGrid(it)) }
    }
    var tagsSortOption by mutableStateOf(FileSortOption.DATE_DESC)
    var safeSortOption by mutableStateOf(FileSortOption.DATE_DESC)
    var trashSortOption by mutableStateOf(TrashSortOption.DATE_DESC)
    var showHiddenFiles by mutableStateOf(false)
    var whatsAppShowHiddenFiles by mutableStateOf(true)
    var docFilter by mutableStateOf("All")
    var apkTab by mutableStateOf(ApkInstallTab.NOT_INSTALLED)

    var isVaultUnlocked by mutableStateOf(false)
    val vaultAutoLockController = com.example.domain.filemanager.VaultAutoLockController()
    var lastVaultActivityAtMs by androidx.compose.runtime.mutableLongStateOf(0L)
    fun touchVaultActivity() {
        val now = System.currentTimeMillis()
        vaultAutoLockController.recordInteraction(now)
        lastVaultActivityAtMs = now
    }
    var isSelectionMode by mutableStateOf(false)
    var selectedPaths by mutableStateOf<Set<String>>(emptySet())
    var selectionSizeSummary by mutableStateOf(SelectionSizeSummary())

    var allTags by mutableStateOf<List<FileTag>>(DEFAULT_FILE_TAGS)
    var taggedCount by mutableIntStateOf(0)
    var photoAlbums by mutableStateOf<List<PhotoAlbum>>(emptyList())
    var albumOpenCounts by mutableStateOf<Map<String, Int>>(emptyMap())
    var trashEntries by mutableStateOf<List<FileManagerRepository.TrashItemEntry>>(emptyList())
    var trashHasLoadedOnce by mutableStateOf(false)
    var vaultEntries by mutableStateOf<List<VaultEntry>>(emptyList())

    @Volatile
    var resolvedDownloadsPath: String? = null
    @Volatile
    var resolvedWhatsAppPath: String? = null
    @Volatile
    var resolvedBluetoothPath: String? = null

    private data class InitialHydrationSnapshot(
        val mediaPerm: Boolean,
        val fullAccess: Boolean,
        val dashboardSnapshot: DashboardSnapshot?,
        val sort: FileSortOption,
        val subfolderSort: FileSortOption?,
        val systemAppsSort: FileSortOption,
        val folderGrid: Boolean,
        val categorySorts: Map<FileManagerCategory, FileSortOption>,
        val categoryArrivals: Map<FileManagerCategory, Boolean>,
        val categoryGrids: Map<FileManagerCategory, Boolean>,
        val tagsSort: FileSortOption,
        val safeSort: FileSortOption,
        val trashSort: TrashSortOption,
        val recentSearches: List<String>,
        val searchFilters: SearchFilters,
        val is3dAnimationsEnabled: Boolean,
        val tags: List<FileTag>,
        val taggedCount: Int,
        val volumes: List<StorageVolumeInfo>,
        val downloadsPath: String,
        val whatsAppPath: String,
        val bluetoothPath: String,
        val albumOpenCounts: Map<String, Int>
    )

    suspend fun hydrateInitialStateIfNeeded() {
        if (hasHydratedInitialState) return
        val snap = withContext(Dispatchers.IO) {
            InitialHydrationSnapshot(
                mediaPerm = repository.hasStorageOrMediaPermission(),
                fullAccess = repository.hasFullFileAccess(),
                dashboardSnapshot = repository.getCachedDashboardSnapshot(),
                sort = repository.loadSortOption(),
                subfolderSort = repository.loadSubfolderSortOption(),
                systemAppsSort = repository.loadSystemAppsSortOption(),
                folderGrid = repository.loadFolderIsGrid(),
                categorySorts = FileManagerCategory.entries.associateWith { repository.loadCategorySortOption(it) },
                categoryArrivals = FileManagerCategory.entries.associateWith { repository.loadCategoryArrivalOrder(it) },
                categoryGrids = FileManagerCategory.entries.associateWith { repository.loadCategoryIsGrid(it) },
                tagsSort = repository.loadTagsSortOption(),
                safeSort = repository.loadSafeSortOption(),
                trashSort = repository.loadTrashSortOption(),
                recentSearches = repository.loadRecentSearchQueries(),
                searchFilters = repository.loadSearchFilters(),
                is3dAnimationsEnabled = repository.load3dAnimationsEnabled(),
                tags = repository.loadTags(),
                taggedCount = repository.countAllTaggedFilesAsync(forceRecheck = false),
                volumes = repository.getRemovableVolumes(),
                downloadsPath = repository.resolveDownloadsDir().absolutePath,
                whatsAppPath = repository.resolveWhatsAppDir().absolutePath,
                bluetoothPath = repository.resolveBluetoothDir().absolutePath,
                albumOpenCounts = repository.loadAlbumOpenCounts()
            )
        }
        if (hasHydratedInitialState) return
        hasMediaPermission = snap.mediaPerm
        hasFullFileAccess = snap.fullAccess
        snap.dashboardSnapshot?.let { cached ->
            storageStats = cached.storageStats
            storageBreakdown = cached.storageBreakdown
            categoryCounts = cached.categoryCounts
            isLoadingCounts = false
        }
        sortOption = snap.sort
        subfolderSortOption = snap.subfolderSort
        systemAppsSortOption = snap.systemAppsSort
        folderGridView = snap.folderGrid
        snap.categorySorts.forEach { (cat, opt) -> categorySortOptions[cat] = opt }
        snap.categoryArrivals.forEach { (cat, enabled) -> categoryArrivalOrders[cat] = enabled }
        snap.categoryGrids.forEach { (cat, grid) -> categoryGridViews[cat] = grid }
        tagsSortOption = snap.tagsSort
        safeSortOption = snap.safeSort
        trashSortOption = snap.trashSort
        recentSearches = snap.recentSearches
        searchFilters = snap.searchFilters
        is3dAnimationsEnabled = snap.is3dAnimationsEnabled
        allTags = snap.tags
        taggedCount = snap.taggedCount
        removableVolumes = snap.volumes
        resolvedDownloadsPath = snap.downloadsPath
        resolvedWhatsAppPath = snap.whatsAppPath
        resolvedBluetoothPath = snap.bluetoothPath
        albumOpenCounts = snap.albumOpenCounts
        hasHydratedInitialState = true
    }

    fun dropRouteCaches(droppedRoutes: List<FileManagerRoute>, keepFolderListings: Boolean = false) {
        droppedRoutes.forEach { dropped ->
            val key = dropped.stateKey()
            if (!keepFolderListings) {
                folderListingByRoute.remove(key)
            }
            taggedFilesByRoute.remove(key)
            pagingFlowCache.removeByRoutePrefix(key)
            val prefix = "$key|"
            pagingLastMutationTick.keys.filter { it == key || it.startsWith(prefix) }
                .forEach { pagingLastMutationTick.remove(it) }
        }
    }

    fun clearSelection() {
        isSelectionMode = false
        selectedPaths = emptySet()
    }

    fun close() {
        cleanScanEngine.clearResources()
        repository.categoryEngine.stopObserving()
        repository.clearVaultTempPreviews()
        pagingFlowCache.clear()
        sessionScope.cancel()
    }
}
