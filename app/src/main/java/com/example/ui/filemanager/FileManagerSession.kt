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
    val folderListingByRoute = LruSnapshotStateCache<DirectoryListingResult>(maxEntries = 6)
    val taggedFilesByRoute = LruSnapshotStateCache<List<File>>(maxEntries = 6)

    var hasHydratedInitialState by mutableStateOf(false)
        private set

    var searchQuery by mutableStateOf("")
    var searchTypeFilter by mutableStateOf(SearchTypeFilter.ALL)
    var searchSortOption by mutableStateOf(SearchSortOption.RELEVANCE)
    var recentSearches by mutableStateOf<List<String>>(emptyList())
    var searchResults by mutableStateOf<List<File>>(emptyList())
    var isSearching by mutableStateOf(false)

    var hasMediaPermission by mutableStateOf(false)
    var hasFullFileAccess by mutableStateOf(false)

    var storageStats by mutableStateOf(DeviceStorageStats())
    var storageBreakdown by mutableStateOf(StorageBreakdown())
    var categoryCounts by mutableStateOf(CategoryCounts())
    var removableVolumes by mutableStateOf<List<StorageVolumeInfo>>(emptyList())
    var isLoadingCounts by mutableStateOf(true)

    var refreshTick by mutableIntStateOf(0)
    var mutationTick by mutableIntStateOf(0)
    var forceDashboardRefreshTick by mutableIntStateOf(0)
    var handledForceTick by mutableIntStateOf(0)

    // Internal Storage (folder browser) has its own independent preferences.
    var internalStorageSort by mutableStateOf(FileSortOption.NAME_ASC)
    var internalStorageViewMode by mutableStateOf(CategoryViewMode.LIST)

    // Six dashboard categories each have independent sort + view mode preferences.
    var categorySorts by mutableStateOf<Map<FileManagerCategory, FileSortOption>>(emptyMap())
    var categoryViewModes by mutableStateOf<Map<FileManagerCategory, CategoryViewMode>>(emptyMap())

    // Trash has its own independent sort preference.
    var trashSort by mutableStateOf(TrashSortOption.TIME_TO_DELETE)

    var showHiddenFiles by mutableStateOf(false)
    var whatsAppShowHiddenFiles by mutableStateOf(true)
    var docFilter by mutableStateOf("All")
    var apkTab by mutableStateOf(ApkInstallTab.NOT_INSTALLED)

    var isVaultUnlocked by mutableStateOf(false)
    var isSelectionMode by mutableStateOf(false)
    var selectedPaths by mutableStateOf<Set<String>>(emptySet())
    var selectionSizeSummary by mutableStateOf(SelectionSizeSummary())

    var allTags by mutableStateOf<List<FileTag>>(DEFAULT_FILE_TAGS)
    var taggedCount by mutableIntStateOf(0)
    var photoAlbums by mutableStateOf<List<PhotoAlbum>>(emptyList())
    var trashEntries by mutableStateOf<List<FileManagerRepository.TrashItemEntry>>(emptyList())
    var trashHasLoadedOnce by mutableStateOf(false)
    var vaultEntries by mutableStateOf<List<VaultEntry>>(emptyList())

    @Volatile
    var resolvedDownloadsPath: String? = null
    @Volatile
    var resolvedWhatsAppPath: String? = null
    @Volatile
    var resolvedBluetoothPath: String? = null

    fun sortForCategory(category: FileManagerCategory): FileSortOption =
        categorySorts[category] ?: FileSortOption.DATE_DESC

    fun viewModeForCategory(category: FileManagerCategory): CategoryViewMode =
        categoryViewModes[category] ?: CategoryViewMode.LIST

    fun setCategorySort(category: FileManagerCategory, sort: FileSortOption) {
        categorySorts = categorySorts + (category to sort)
    }

    fun setCategoryViewMode(category: FileManagerCategory, mode: CategoryViewMode) {
        categoryViewModes = categoryViewModes + (category to mode)
    }

    private data class InitialHydrationSnapshot(
        val mediaPerm: Boolean,
        val fullAccess: Boolean,
        val dashboardSnapshot: DashboardSnapshot?,
        val internalSort: FileSortOption,
        val internalViewMode: CategoryViewMode,
        val categorySorts: Map<FileManagerCategory, FileSortOption>,
        val categoryViewModes: Map<FileManagerCategory, CategoryViewMode>,
        val trashSort: TrashSortOption,
        val recentSearches: List<String>,
        val tags: List<FileTag>,
        val taggedCount: Int,
        val volumes: List<StorageVolumeInfo>,
        val downloadsPath: String,
        val whatsAppPath: String,
        val bluetoothPath: String
    )

    suspend fun hydrateInitialStateIfNeeded() {
        if (hasHydratedInitialState) return
        val snap = withContext(Dispatchers.IO) {
            val catSorts = FileManagerCategory.entries.associateWith { repository.loadCategorySort(it) }
            val catViews = FileManagerCategory.entries.associateWith { repository.loadCategoryViewMode(it) }
            InitialHydrationSnapshot(
                mediaPerm = repository.hasStorageOrMediaPermission(),
                fullAccess = repository.hasFullFileAccess(),
                dashboardSnapshot = repository.getCachedDashboardSnapshot(),
                internalSort = repository.loadInternalStorageSort(),
                internalViewMode = repository.loadInternalStorageViewMode(),
                categorySorts = catSorts,
                categoryViewModes = catViews,
                trashSort = repository.loadTrashSort(),
                recentSearches = repository.loadRecentSearchQueries(),
                tags = repository.loadTags(),
                taggedCount = repository.countAllTaggedFilesAsync(forceRecheck = false),
                volumes = repository.getRemovableVolumes(),
                downloadsPath = repository.resolveDownloadsDir().absolutePath,
                whatsAppPath = repository.resolveWhatsAppDir().absolutePath,
                bluetoothPath = repository.resolveBluetoothDir().absolutePath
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
        internalStorageSort = snap.internalSort
        internalStorageViewMode = snap.internalViewMode
        categorySorts = snap.categorySorts
        categoryViewModes = snap.categoryViewModes
        trashSort = snap.trashSort
        recentSearches = snap.recentSearches
        allTags = snap.tags
        taggedCount = snap.taggedCount
        removableVolumes = snap.volumes
        resolvedDownloadsPath = snap.downloadsPath
        resolvedWhatsAppPath = snap.whatsAppPath
        resolvedBluetoothPath = snap.bluetoothPath
        hasHydratedInitialState = true
    }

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
