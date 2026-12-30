package com.example.core.filemanager

import android.app.usage.StorageStatsManager
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import android.provider.MediaStore
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import coil.Coil
import coil.request.ImageRequest
import coil.request.SuccessResult
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import com.example.core.io.BatchFileOperations
import com.example.core.search.FileSearchEngine
import com.example.core.security.PathGuard
import com.example.core.security.PathMutationOp
import com.example.data.RecentFileEntity
import com.example.data.filemanager.CategoryStatsCache
import com.example.data.filemanager.FileOperationRepository
import com.example.data.filemanager.FileSystemBrowser
import com.example.data.filemanager.MediaStoreCategoryEngine
import com.example.data.filemanager.MediaStoreEntriesPagingSource
import com.example.data.filemanager.MediaStorePagingTarget
import com.example.data.filemanager.MediaStoreQueryBuilder
import com.example.data.filemanager.StorageVolumeResolver
import com.example.data.filemanager.TrashVaultPolicy
import com.example.domain.filemanager.DirectoryListingResult
import com.example.domain.filemanager.FileItem
import com.example.domain.filemanager.StoragePermissionManager
import com.example.ui.filemanager.ApkInstallTab
import com.example.ui.filemanager.CategoryCounts
import com.example.ui.filemanager.DEFAULT_FILE_TAGS
import com.example.ui.filemanager.DashboardSnapshot
import com.example.ui.filemanager.DeviceStorageStats
import com.example.ui.filemanager.FileManagerCategory
import com.example.ui.filemanager.FileSortOption
import com.example.ui.filemanager.FileTag
import com.example.ui.filemanager.MediaEntry
import com.example.ui.filemanager.PhotoAlbum
import com.example.ui.filemanager.SearchFilters
import com.example.ui.filemanager.SearchLocationScope
import com.example.ui.filemanager.SearchSortOption
import com.example.ui.filemanager.SearchTypeFilter
import com.example.ui.filemanager.StorageBreakdown
import com.example.ui.filemanager.TrashSortOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Pure Android storage & MediaStore repository powering the File Manager UI.
 * Combines OS MediaStore indices with real filesystem scanning, encrypted Private Safe,
 * and safe batch operations.
 */
class FileManagerRepository(private val context: Context) {

    data class CachedApkMeta(
        val packageName: String,
        val versionName: String,
        val versionCode: Long = 0L
    )

    private data class ApkInspectMeta(
        val packageName: String,
        val versionName: String,
        val versionCode: Long,
        val isInstalled: Boolean,
        val lastModified: Long
    )

    data class TrashItemEntry(
        val file: File,
        val originalPath: String,
        val trashedAtMs: Long
    )

    data class MoveToTrashOutcome(
        val immediateResult: BatchFileOperations.BatchOperationResult,
        val fallbackGroups: Map<File, List<File>> = emptyMap()
    )

    private val metaPrefs = context.getSharedPreferences(TrashVaultPolicy.META_PREFS_NAME, Context.MODE_PRIVATE)
    init {
        TrashVaultPolicy.configureAppContext(context)
    }
    val vaultAuthManager = VaultAuthManager(context)
    val vaultCrypto = PrivateVaultCrypto(context)
    val permissionManager = StoragePermissionManager(context)
    val volumeResolver = StorageVolumeResolver(context)
    val statsCache = CategoryStatsCache(context)
    val categoryEngine = MediaStoreCategoryEngine(context, statsCache)
    val fileBrowser = FileSystemBrowser(permissionManager)
    val operationRepository = FileOperationRepository(context, categoryEngine)
    private val categoryMemoryCache = ConcurrentHashMap<FileManagerCategory, List<MediaEntry>>()
    private val apkCacheLock = Any()
    private val persistedApkCache: LinkedHashMap<String, CachedApkMeta> by lazy {
        decodeApkMetaCacheJson(metaPrefs.getString(KEY_APK_META_CACHE, null))
    }
    @Volatile private var apkCacheDirty = false
    @Volatile private var cachedInstalledPackages: Pair<Long, Set<String>>? = null
    private val tagsLock = Any()
    @Volatile private var cachedTags: List<FileTag>? = null
    @Volatile private var cachedTagAssignments: Map<String, Set<String>>? = null
    @Volatile private var cachedTaggedCount: Int? = null
    private val folderIndexLock = Any()
    @Volatile private var folderIndexEpoch: Int = 0
    @Volatile private var cachedFolderIndex: Pair<Int, List<FileSearchEngine.IndexedFolder>>? = null
    private val categoryFirstSeenIndex = com.example.data.filemanager.CategoryArrivalFirstSeenIndex()

    val rootStorageDir: File
        get() = Environment.getExternalStorageDirectory()

    val trashDir: File
        get() = File(context.filesDir, TrashVaultPolicy.LEGACY_TRASH_DIR_NAME).apply {
            StorageVolumeResolver.ensureHiddenTrashDirectory(this)
        }

    val privateSafeDir: File
        get() = File(context.filesDir, "private_safe").apply { if (!exists()) mkdirs() }

    private val safePreviewTempDir: File
        get() = File(context.cacheDir, "safe_preview_tmp")

    private fun protectedInternalRoots(): List<File> = listOf(
        privateSafeDir,
        trashDir,
        safePreviewTempDir,
        File(context.cacheDir, "saf_preview_tmp")
    )

    fun hasStorageOrMediaPermission(): Boolean = permissionManager.hasAnyStorageAccess()

    fun hasFullFileAccess(): Boolean = permissionManager.isFullStorageAccessGranted()

    fun getMountedVolumes(): List<com.example.data.filemanager.StorageVolumeInfo> =
        volumeResolver.getMountedVolumes()

    fun getRemovableVolumes(): List<com.example.data.filemanager.StorageVolumeInfo> =
        volumeResolver.getRemovableVolumes()

    fun getCachedDashboardSnapshot(): DashboardSnapshot? {
        return DashboardSnapshot.fromJsonString(metaPrefs.getString(KEY_DASHBOARD_SNAPSHOT, null))
    }

    fun invalidateDashboardCache() {
        metaPrefs.edit().putBoolean(KEY_DASHBOARD_DIRTY, true).apply()
        statsCache.markDirty()
        categoryMemoryCache.clear()
        cachedInstalledPackages = null
        invalidateFolderSearchIndex()
    }

    fun invalidateFolderSearchIndex() {
        folderIndexEpoch++
    }

    private fun migrateLegacySortPrefsIfNeeded() {
        val currentVersion = metaPrefs.getInt(KEY_SORT_PREFS_VERSION, 0)
        if (currentVersion >= FileSortPolicy.SORT_PREFS_SCHEMA_VERSION) return
        val editor = metaPrefs.edit()
        if (currentVersion < 30) {
            metaPrefs.getString(KEY_FILE_SORT_OPTION, null)?.let { raw ->
                editor.putString(KEY_FILE_SORT_OPTION, FileSortPolicy.normalizeFolderSortOption(resolveSortOption(raw)).name)
            }
            metaPrefs.getString(KEY_SYSTEM_APPS_SORT_OPTION, null)?.let { raw ->
                editor.putString(KEY_SYSTEM_APPS_SORT_OPTION, FileSortPolicy.normalizeSystemAppsSortOption(resolveSortOption(raw)).name)
            }
            FileManagerCategory.entries.forEach { cat ->
                val key = categorySortPrefKey(cat)
                metaPrefs.getString(key, null)?.let { raw ->
                    val resolved = resolveCategorySortOption(raw)
                    val normalized = if (cat == FileManagerCategory.PHOTOS) {
                        FileSortPolicy.normalizeAlbumSortOption(resolved)
                    } else {
                        FileSortPolicy.normalizeCategorySortOption(resolved)
                    }
                    editor.putString(key, normalized.name)
                }
            }
            metaPrefs.getString(KEY_TRASH_SORT_OPTION, null)?.let { raw ->
                editor.putString(KEY_TRASH_SORT_OPTION, FileSortPolicy.normalizeTrashSortOption(resolveTrashSortOption(raw)).name)
            }
        }
        // v31 migration: clear ONLY subfolder sort override so it defaults back to FILENAME_MIXED (↓filename).
        editor.remove(KEY_SUBFOLDER_SORT_OPTION)
        editor.putInt(KEY_SORT_PREFS_VERSION, FileSortPolicy.SORT_PREFS_SCHEMA_VERSION).apply()
    }

    private val albumOpenCountsPrefs by lazy {
        context.getSharedPreferences(PREFS_ALBUM_OPEN_COUNTS, Context.MODE_PRIVATE)
    }

    fun loadAlbumOpenCounts(): Map<String, Int> {
        val result = HashMap<String, Int>()
        albumOpenCountsPrefs.all.forEach { (key, value) ->
            val count = (value as? Number)?.toInt() ?: 0
            if (count > 0) result[key] = count
        }
        return result
    }

    fun incrementAlbumOpenCount(album: PhotoAlbum): Map<String, Int> {
        val key = com.example.ui.filemanager.PhotoAlbumOrderPolicy.albumCountKey(album)
        if (key.isNotBlank()) {
            val next = albumOpenCountsPrefs.getInt(key, 0) + 1
            albumOpenCountsPrefs.edit().putInt(key, next).apply()
        }
        return loadAlbumOpenCounts()
    }

    fun loadSortOption(): FileSortOption {
        migrateLegacySortPrefsIfNeeded()
        return FileSortPolicy.normalizeFolderSortOption(resolveSortOption(metaPrefs.getString(KEY_FILE_SORT_OPTION, null)))
    }

    fun saveSortOption(sort: FileSortOption) {
        val normalized = FileSortPolicy.normalizeFolderSortOption(sort)
        metaPrefs.edit()
            .putString(KEY_FILE_SORT_OPTION, normalized.name)
            .putInt(KEY_SORT_PREFS_VERSION, FileSortPolicy.SORT_PREFS_SCHEMA_VERSION)
            .apply()
    }

    fun loadSubfolderSortOption(): FileSortOption? {
        migrateLegacySortPrefsIfNeeded()
        val raw = metaPrefs.getString(KEY_SUBFOLDER_SORT_OPTION, null) ?: return null
        val parsed = FileSortOption.entries.firstOrNull { it.name == raw } ?: return null
        return FileSortPolicy.normalizeFolderSortOption(parsed)
    }

    fun saveSubfolderSortOption(sort: FileSortOption) {
        val normalized = FileSortPolicy.normalizeFolderSortOption(sort)
        metaPrefs.edit()
            .putString(KEY_SUBFOLDER_SORT_OPTION, normalized.name)
            .putInt(KEY_SORT_PREFS_VERSION, FileSortPolicy.SORT_PREFS_SCHEMA_VERSION)
            .apply()
    }

    fun loadSystemAppsSortOption(): FileSortOption {
        migrateLegacySortPrefsIfNeeded()
        return FileSortPolicy.normalizeSystemAppsSortOption(resolveSortOption(metaPrefs.getString(KEY_SYSTEM_APPS_SORT_OPTION, null)))
    }

    fun saveSystemAppsSortOption(sort: FileSortOption) {
        val normalized = FileSortPolicy.normalizeSystemAppsSortOption(sort)
        metaPrefs.edit()
            .putString(KEY_SYSTEM_APPS_SORT_OPTION, normalized.name)
            .putInt(KEY_SORT_PREFS_VERSION, FileSortPolicy.SORT_PREFS_SCHEMA_VERSION)
            .apply()
    }

    fun loadCategorySortOption(category: FileManagerCategory): FileSortOption {
        migrateLegacySortPrefsIfNeeded()
        val resolved = resolveCategorySortOption(metaPrefs.getString(categorySortPrefKey(category), null))
        return if (category == FileManagerCategory.PHOTOS) {
            FileSortPolicy.normalizeAlbumSortOption(resolved)
        } else {
            FileSortPolicy.normalizeCategorySortOption(resolved)
        }
    }

    fun saveCategorySortOption(category: FileManagerCategory, sort: FileSortOption) {
        val normalized = if (category == FileManagerCategory.PHOTOS) {
            FileSortPolicy.normalizeAlbumSortOption(sort)
        } else {
            FileSortPolicy.normalizeCategorySortOption(sort)
        }
        metaPrefs.edit()
            .putString(categorySortPrefKey(category), normalized.name)
            .putInt(KEY_SORT_PREFS_VERSION, FileSortPolicy.SORT_PREFS_SCHEMA_VERSION)
            .apply()
    }

    fun loadCategoryArrivalOrder(category: FileManagerCategory): Boolean {
        val key = categoryArrivalPrefKey(category)
        val saved = metaPrefs.getBoolean(key, false)
        if (FileSortPolicy.shouldMigrateLegacyArrivalPreference(saved)) {
            metaPrefs.edit().remove(key).remove("fm_category_arrival_${category.name}").apply()
        }
        return false
    }

    fun saveCategoryArrivalOrder(category: FileManagerCategory, @Suppress("UNUSED_PARAMETER") enabled: Boolean) {
        metaPrefs.edit()
            .remove(categoryArrivalPrefKey(category))
            .remove("fm_category_arrival_${category.name}")
            .apply()
    }

    fun loadCategoryIsGrid(category: FileManagerCategory): Boolean {
        val key = categoryGridPrefKey(category)
        return if (metaPrefs.contains(key)) {
            metaPrefs.getBoolean(key, defaultCategoryIsGrid(category))
        } else {
            defaultCategoryIsGrid(category)
        }
    }

    fun saveCategoryIsGrid(category: FileManagerCategory, isGrid: Boolean) {
        metaPrefs.edit().putBoolean(categoryGridPrefKey(category), isGrid).apply()
    }

    fun loadFolderIsGrid(): Boolean {
        return metaPrefs.getBoolean(KEY_FOLDER_GRID_VIEW, false)
    }

    fun saveFolderIsGrid(isGrid: Boolean) {
        metaPrefs.edit().putBoolean(KEY_FOLDER_GRID_VIEW, isGrid).apply()
    }

    fun loadTagsSortOption(): FileSortOption {
        return resolveCategorySortOption(metaPrefs.getString(KEY_TAGS_SORT_OPTION, null))
    }

    fun saveTagsSortOption(sort: FileSortOption) {
        metaPrefs.edit().putString(KEY_TAGS_SORT_OPTION, sort.name).apply()
    }

    fun loadSafeSortOption(): FileSortOption {
        return resolveCategorySortOption(metaPrefs.getString(KEY_SAFE_SORT_OPTION, null))
    }

    fun saveSafeSortOption(sort: FileSortOption) {
        metaPrefs.edit().putString(KEY_SAFE_SORT_OPTION, sort.name).apply()
    }

    fun loadTrashSortOption(): TrashSortOption {
        migrateLegacySortPrefsIfNeeded()
        return FileSortPolicy.normalizeTrashSortOption(resolveTrashSortOption(metaPrefs.getString(KEY_TRASH_SORT_OPTION, null)))
    }

    fun saveTrashSortOption(sort: TrashSortOption) {
        val normalized = FileSortPolicy.normalizeTrashSortOption(sort)
        metaPrefs.edit()
            .putString(KEY_TRASH_SORT_OPTION, normalized.name)
            .putInt(KEY_SORT_PREFS_VERSION, FileSortPolicy.SORT_PREFS_SCHEMA_VERSION)
            .apply()
    }

    fun loadSearchFilters(): SearchFilters {
        return SearchFilters.fromJsonString(metaPrefs.getString(KEY_SEARCH_FILTERS, null))
    }

    fun saveSearchFilters(filters: SearchFilters) {
        metaPrefs.edit().putString(KEY_SEARCH_FILTERS, filters.toJsonString()).apply()
    }

    fun load3dAnimationsEnabled(): Boolean {
        return metaPrefs.getBoolean(KEY_3D_ANIMATIONS_ENABLED, true)
    }

    fun save3dAnimationsEnabled(enabled: Boolean) {
        metaPrefs.edit().putBoolean(KEY_3D_ANIMATIONS_ENABLED, enabled).apply()
    }

    suspend fun refreshDashboardSnapshot(forceRefresh: Boolean = false): DashboardSnapshot =
        withContext(Dispatchers.IO) {
            val cached = getCachedDashboardSnapshot()
            val isDirty = metaPrefs.getBoolean(KEY_DASHBOARD_DIRTY, false)

            val localTrashCount = countTrashItems()
            val (localSafeCount, localSafeBytes) = computeLocalSafeStats()
            val engineStats = categoryEngine.refreshIfNeeded(forceRefresh = forceRefresh || isDirty)

            if (!forceRefresh && !isDirty && cached != null && cached.isFresh()) {
                val synced = buildDashboardSnapshotFromStats(
                    storageStats = cached.storageStats,
                    engineStats = engineStats,
                    localTrashCount = localTrashCount,
                    localSafeCount = localSafeCount,
                    localSafeBytes = localSafeBytes
                )
                if (synced.categoryCounts != cached.categoryCounts || synced.storageBreakdown != cached.storageBreakdown) {
                    metaPrefs.edit().putString(KEY_DASHBOARD_SNAPSHOT, synced.toJsonString()).apply()
                }
                return@withContext synced
            }

            val stats = getStorageStats()
            val fallback = if (engineStats.totalCategoryCount == 0) {
                scanAllCategoryFallbacksOnce(needImg = true, needVid = true, needAud = true, needDocsApksArch = true)
            } else {
                FallbackCategoryStats()
            }

            val finalPhotosCount = if (engineStats.totalCategoryCount > 0) engineStats.images.count else fallback.photoCount
            val finalPhotosBytes = if (engineStats.totalCategoryCount > 0) engineStats.images.totalBytes else fallback.photoBytes
            val finalVideosCount = if (engineStats.totalCategoryCount > 0) engineStats.videos.count else fallback.videoCount
            val finalVideosBytes = if (engineStats.totalCategoryCount > 0) engineStats.videos.totalBytes else fallback.videoBytes
            val finalAudioCount = if (engineStats.totalCategoryCount > 0) engineStats.audio.count else fallback.audioCount
            val finalAudioBytes = if (engineStats.totalCategoryCount > 0) engineStats.audio.totalBytes else fallback.audioBytes
            val finalDocCount = if (engineStats.totalCategoryCount > 0) engineStats.documents.count else fallback.docCount
            val finalApkCount = if (engineStats.totalCategoryCount > 0) engineStats.apks.count else fallback.apkCount
            val finalArchCount = if (engineStats.totalCategoryCount > 0) engineStats.archives.count else fallback.archiveCount
            val engineOtherBytes = engineStats.documents.totalBytes + engineStats.apks.totalBytes + engineStats.archives.totalBytes
            val finalOtherBytes = if (engineStats.totalCategoryCount > 0) {
                engineOtherBytes
            } else {
                fallback.docBytes + fallback.apkBytes + fallback.archiveBytes
            }

            val snapshot = DashboardSnapshot(
                storageStats = stats,
                storageBreakdown = StorageBreakdown(
                    photosBytes = finalPhotosBytes,
                    videosBytes = finalVideosBytes,
                    audioBytes = finalAudioBytes,
                    docsAndOtherBytes = finalOtherBytes,
                    safeBytes = localSafeBytes
                ),
                categoryCounts = CategoryCounts(
                    photos = finalPhotosCount,
                    videos = finalVideosCount,
                    audio = finalAudioCount,
                    documents = finalDocCount,
                    apks = finalApkCount,
                    archives = finalArchCount,
                    trash = localTrashCount,
                    safe = localSafeCount
                ),
                updatedAtMs = System.currentTimeMillis()
            )
            metaPrefs.edit()
                .putString(KEY_DASHBOARD_SNAPSHOT, snapshot.toJsonString())
                .putBoolean(KEY_DASHBOARD_DIRTY, false)
                .apply()
            snapshot
        }

    private fun buildDashboardSnapshotFromStats(
        storageStats: DeviceStorageStats,
        engineStats: com.example.domain.filemanager.CachedCategoryStats,
        localTrashCount: Int,
        localSafeCount: Int,
        localSafeBytes: Long
    ): DashboardSnapshot {
        return DashboardSnapshot(
            storageStats = storageStats,
            storageBreakdown = StorageBreakdown(
                photosBytes = engineStats.images.totalBytes,
                videosBytes = engineStats.videos.totalBytes,
                audioBytes = engineStats.audio.totalBytes,
                docsAndOtherBytes = engineStats.documents.totalBytes + engineStats.apks.totalBytes + engineStats.archives.totalBytes,
                safeBytes = localSafeBytes
            ),
            categoryCounts = CategoryCounts(
                photos = engineStats.images.count,
                videos = engineStats.videos.count,
                audio = engineStats.audio.count,
                documents = engineStats.documents.count,
                apks = engineStats.apks.count,
                archives = engineStats.archives.count,
                trash = localTrashCount,
                safe = localSafeCount
            ),
            updatedAtMs = System.currentTimeMillis()
        )
    }

    suspend fun getStorageStats(): DeviceStorageStats = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val osStats = runCatching {
                val statsMgr = context.getSystemService(Context.STORAGE_STATS_SERVICE) as? StorageStatsManager
                if (statsMgr != null) {
                    val total = statsMgr.getTotalBytes(StorageManager.UUID_DEFAULT)
                    val free = statsMgr.getFreeBytes(StorageManager.UUID_DEFAULT)
                    if (total > 0L) {
                        val used = (total - free).coerceAtLeast(0L)
                        DeviceStorageStats(totalBytes = total, freeBytes = free, usedBytes = used)
                    } else null
                } else null
            }.getOrNull()
            if (osStats != null) return@withContext osStats
        }
        runCatching {
            val path = rootStorageDir.takeIf { it.exists() } ?: context.filesDir
            val stat = StatFs(path.absolutePath)
            val total = stat.totalBytes
            val free = stat.availableBytes
            val used = (total - free).coerceAtLeast(0L)
            DeviceStorageStats(totalBytes = total, freeBytes = free, usedBytes = used)
        }.getOrElse {
            DeviceStorageStats()
        }
    }

    suspend fun getStorageBreakdown(): StorageBreakdown = withContext(Dispatchers.IO) {
        refreshDashboardSnapshot(forceRefresh = false).storageBreakdown
    }

    suspend fun getCategoryCounts(): CategoryCounts = withContext(Dispatchers.IO) {
        refreshDashboardSnapshot(forceRefresh = false).categoryCounts
    }

    fun pagedAlbumPhotosFlow(
        album: PhotoAlbum,
        sortOption: FileSortOption = FileSortOption.DATE_DESC,
        useArrivalOrdering: Boolean = false
    ): Flow<PagingData<MediaEntry>> {
        return Pager(
            config = PagingConfig(
                pageSize = MediaStoreQueryBuilder.DEFAULT_PAGE_SIZE,
                initialLoadSize = MediaStoreQueryBuilder.DEFAULT_PAGE_SIZE,
                prefetchDistance = 40,
                enablePlaceholders = false
            ),
            pagingSourceFactory = {
                MediaStoreEntriesPagingSource(
                    context = context,
                    target = MediaStorePagingTarget.Album(album),
                    sortOption = sortOption,
                    useArrivalOrdering = false,
                    fallbackProvider = {
                        if (album.id == "__ALL_PHOTOS__") {
                            scanExtensionFiles(IMAGE_EXTENSIONS).mapIndexed { index, file ->
                                file.toMediaEntry(index.toLong() + 1L, "Photos")
                            }
                        } else {
                            scanExtensionFiles(IMAGE_EXTENSIONS)
                                .filter { file ->
                                    val folder = file.parentFile?.absolutePath.orEmpty()
                                    val name = file.parentFile?.name.orEmpty()
                                    folder == album.folderPath || folder == album.id || name == album.name
                                }
                                .mapIndexed { index, file ->
                                    file.toMediaEntry(index.toLong() + 1L, album.name)
                                }
                        }
                    }
                )
            }
        ).flow
    }

    fun pagedCategoryEntriesFlow(
        category: FileManagerCategory,
        sortOption: FileSortOption,
        docFilter: String = "All",
        apkTab: ApkInstallTab? = null,
        useArrivalOrdering: Boolean = false
    ): Flow<PagingData<MediaEntry>> {
        val target = MediaStorePagingTarget.Category(
            category = category,
            docFilter = if (category == FileManagerCategory.DOCUMENTS) docFilter else "All"
        )
        val trackFirstSeen = category == FileManagerCategory.DOCUMENTS ||
            category == FileManagerCategory.APKS ||
            category == FileManagerCategory.ARCHIVES
        val firstSeenCategoryKey = if (trackFirstSeen) {
            hydrateFirstSeenIndexIfNeeded(category)
            category.name
        } else {
            null
        }
        return Pager(
            config = PagingConfig(
                pageSize = MediaStoreQueryBuilder.DEFAULT_PAGE_SIZE,
                initialLoadSize = MediaStoreQueryBuilder.DEFAULT_PAGE_SIZE,
                prefetchDistance = 40,
                enablePlaceholders = false
            ),
            pagingSourceFactory = {
                val installedSet = if (category == FileManagerCategory.APKS) {
                    getInstalledPackageNamesCached()
                } else {
                    emptySet()
                }
                MediaStoreEntriesPagingSource(
                    context = context,
                    target = target,
                    sortOption = sortOption,
                    useArrivalOrdering = false,
                    firstSeenTimestampProvider = firstSeenCategoryKey?.let { key ->
                        { entries ->
                            val wasBaseline = categoryFirstSeenIndex.isBaselineRecorded(key)
                            val prevSize = categoryFirstSeenIndex.snapshotCategory(key).size
                            val resolved = categoryFirstSeenIndex.recordAndResolve(key, entries)
                            val updatedSnapshot = categoryFirstSeenIndex.snapshotCategory(key)
                            if (!wasBaseline || updatedSnapshot.size != prevSize) {
                                persistFirstSeenCategory(category, updatedSnapshot)
                            }
                            resolved
                        }
                    },
                    postProcessPage = { page ->
                        if (category == FileManagerCategory.APKS) {
                            val enriched = enrichApkEntries(page, installedSet)
                            when (apkTab) {
                                ApkInstallTab.NOT_INSTALLED -> enriched.filter { it.isPackageInstalled != true }
                                ApkInstallTab.INSTALLED -> enriched.filter { it.isPackageInstalled == true }
                                ApkInstallTab.SYSTEM -> emptyList()
                                null -> enriched
                            }
                        } else {
                            page
                        }
                    },
                    fallbackProvider = {
                        val exts = when (category) {
                            FileManagerCategory.PHOTOS -> IMAGE_EXTENSIONS
                            FileManagerCategory.VIDEOS -> VIDEO_EXTENSIONS
                            FileManagerCategory.AUDIO -> AUDIO_EXTENSIONS
                            FileManagerCategory.DOCUMENTS -> MediaStoreEntriesPagingSource.documentFilterSpecs(docFilter).first
                            FileManagerCategory.APKS -> APK_EXTENSIONS
                            FileManagerCategory.ARCHIVES -> ARCHIVE_EXTENSIONS
                        }
                        scanExtensionFiles(exts).mapIndexed { index, file ->
                            file.toMediaEntry(index.toLong() + 1L, category.title)
                        }
                    }
                )
            }
        ).flow
    }

    private fun hydrateFirstSeenIndexIfNeeded(category: FileManagerCategory) {
        val key = category.name
        if (categoryFirstSeenIndex.isBaselineRecorded(key)) return
        val raw = metaPrefs.getString(categoryFirstSeenPrefKey(category), null) ?: return
        val parsed = TrashVaultPolicy.parseJsonObject(raw) ?: return
        val restored = LinkedHashMap<String, Long>(parsed.size)
        parsed.forEach { (path, value) ->
            val ts = when (value) {
                is Number -> value.toLong()
                is String -> value.toLongOrNull() ?: 0L
                else -> 0L
            }
            if (ts > 0L) restored[path] = ts
        }
        val baselineDone = metaPrefs.getBoolean(categoryFirstSeenBaselinePrefKey(category), false)
        categoryFirstSeenIndex.restoreSnapshot(key, restored, baselineDone)
    }

    private fun persistFirstSeenCategory(category: FileManagerCategory, snapshot: Map<String, Long>) {
        val sb = StringBuilder(snapshot.size * 64 + 4)
        sb.append('{')
        var first = true
        snapshot.entries.toList().takeLast(2000).forEach { (path, ts) ->
            if (!first) sb.append(',')
            first = false
            TrashVaultPolicy.appendJsonString(sb, path)
            sb.append(':')
            sb.append(ts)
        }
        sb.append('}')
        metaPrefs.edit()
            .putString(categoryFirstSeenPrefKey(category), sb.toString())
            .putBoolean(categoryFirstSeenBaselinePrefKey(category), true)
            .apply()
    }

    fun pagedRecentDeviceFilesFlow(
        onCountUpdated: ((Int) -> Unit)? = null
    ): Flow<PagingData<MediaEntry>> {
        return Pager(
            config = PagingConfig(
                pageSize = com.example.data.filemanager.RecentDeviceFilesHelper.DEFAULT_RECENT_PAGE_SIZE,
                initialLoadSize = com.example.data.filemanager.RecentDeviceFilesHelper.DEFAULT_RECENT_PAGE_SIZE,
                prefetchDistance = 24,
                enablePlaceholders = false
            ),
            pagingSourceFactory = {
                com.example.data.filemanager.RecentDeviceFilesPagingSource {
                    val merged = queryRecentDeviceFilesMerged()
                    onCountUpdated?.invoke(merged.size)
                    merged
                }
            }
        ).flow
    }

    suspend fun queryRecentDeviceFilesMerged(): List<MediaEntry> = withContext(Dispatchers.IO) {
        val nowMs = System.currentTimeMillis()
        val retentionCutoffMs = nowMs -
            com.example.data.filemanager.RecentDeviceFilesHelper.RECENT_RETENTION_DAYS.toLong() *
            com.example.data.filemanager.RecentDeviceFilesHelper.MILLIS_PER_DAY
        val mediaStoreEntries = ArrayList<MediaEntry>(256)
        val uri = MediaStore.Files.getContentUri("external")
        val projection = arrayOf(
            MediaStore.Files.FileColumns._ID,
            MediaStore.Files.FileColumns.DISPLAY_NAME,
            MediaStore.Files.FileColumns.DATA,
            MediaStore.Files.FileColumns.SIZE,
            MediaStore.Files.FileColumns.DATE_MODIFIED,
            MediaStore.Files.FileColumns.DATE_ADDED,
            MediaStore.Files.FileColumns.MIME_TYPE
        )
        val sortOrder = "${MediaStore.Files.FileColumns.DATE_ADDED} DESC, ${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC"
        runCatching {
            context.contentResolver.query(uri, projection, null, null, sortOrder)?.use { cursor ->
                val idCol = cursor.getColumnIndex(MediaStore.Files.FileColumns._ID)
                val nameCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.DISPLAY_NAME)
                val dataCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.DATA)
                val sizeCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.SIZE)
                val modCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.DATE_MODIFIED)
                val addCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.DATE_ADDED)
                val mimeCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.MIME_TYPE)

                while (cursor.moveToNext()) {
                    val path = if (dataCol >= 0) cursor.getString(dataCol) else null
                    if (path.isNullOrBlank()) continue
                    val size = if (sizeCol >= 0) cursor.getLong(sizeCol).coerceAtLeast(0L) else 0L
                    if (!com.example.data.filemanager.RecentDeviceFilesHelper.isEligibleRecentFile(path, size)) continue
                    val mime = if (mimeCol >= 0) cursor.getString(mimeCol) else null
                    if (mime.isNullOrBlank() && size == 0L && File(path).isDirectory) continue

                    val dateModSec = if (modCol >= 0) cursor.getLong(modCol).coerceAtLeast(0L) else 0L
                    val dateAddSec = if (addCol >= 0) cursor.getLong(addCol).coerceAtLeast(0L) else 0L
                    val timestampMs = com.example.data.filemanager.RecentDeviceFilesHelper.effectiveTimestampMs(
                        dateModifiedSec = dateModSec,
                        dateAddedSec = dateAddSec,
                        fileLastModifiedMs = 0L
                    )
                    val dateAddedMs = if (dateAddSec > 0L) dateAddSec * 1000L else timestampMs
                    val effectiveGroupTs = if (dateAddedMs > 0L) dateAddedMs else timestampMs
                    if (effectiveGroupTs <= 0L || effectiveGroupTs < retentionCutoffMs) continue

                    val id = if (idCol >= 0) cursor.getLong(idCol) else 0L
                    val name = (if (nameCol >= 0) cursor.getString(nameCol) else null)
                        ?.takeIf { it.isNotBlank() }
                        ?: path.substringAfterLast('/')
                    val folderPath = path.substringBeforeLast('/', "")
                    val folderName = folderPath.substringAfterLast('/', "Recent")
                    val itemUri = if (id > 0L) ContentUris.withAppendedId(uri, id).toString() else null

                    mediaStoreEntries.add(
                        MediaEntry(
                            id = id,
                            name = name,
                            path = path,
                            contentUri = itemUri,
                            size = size,
                            dateModified = timestampMs,
                            albumName = folderName,
                            folderPath = folderPath,
                            dateAdded = dateAddedMs
                        )
                    )
                }
            }
        }

        val commonRoots = listOfNotNull(
            resolveDownloadsDir(),
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS),
            File(rootStorageDir, "Documents"),
            File(rootStorageDir, com.example.core.io.EditCopyStorage.ROOT_FOLDER_NAME),
            resolveBluetoothDir(),
            File(context.filesDir, "imported")
        )
            .filter { it.exists() && it.isDirectory }
            .distinctBy { it.absolutePath.replace('\\', '/').trimEnd('/') }

        val commonEntries = ArrayList<MediaEntry>(128)
        var syntheticId = -1L
        for (dir in commonRoots) {
            runCatching {
                dir.walkTopDown()
                    .maxDepth(5)
                    .onEnter { sub ->
                        val n = sub.name
                        !n.startsWith(".") &&
                            !n.equals("Android", ignoreCase = true) &&
                            !n.contains("cache", ignoreCase = true) &&
                            !TrashVaultPolicy.isTrashPath(sub.absolutePath)
                    }
                    .filter { file ->
                        file.isFile &&
                            file.lastModified() >= retentionCutoffMs &&
                            com.example.data.filemanager.RecentDeviceFilesHelper.isEligibleRecentFile(
                                path = file.absolutePath,
                                sizeBytes = file.length(),
                                isDirectory = false
                            )
                    }
                    .forEach { file ->
                        val entry = file.toMediaEntry(syntheticId--, dir.name.ifBlank { "Recent" })
                        commonEntries.add(entry.copy(dateAdded = entry.dateModified))
                    }
            }
        }

        val merged = com.example.data.filemanager.RecentDeviceFilesHelper.mergeAndDeduplicateRecentFiles(
            mediaStoreEntries = mediaStoreEntries,
            commonDirEntries = commonEntries
        )
        com.example.data.filemanager.RecentDeviceFilesHelper.filterWithinRetentionDays(
            entries = merged,
            nowMs = nowMs
        )
    }

    suspend fun queryMatchingPathsForAlbum(album: PhotoAlbum): List<String> = withContext(Dispatchers.IO) {
        val (sel, args) = MediaStoreQueryBuilder.buildAlbumSelection(album)
        val fromStore = queryPathsFromMediaStore(
            contentUri = MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            selection = sel,
            selectionArgs = args.takeIf { it.isNotEmpty() }?.toTypedArray()
        )
        if (fromStore.isNotEmpty()) return@withContext fromStore
        scanExtensionFiles(IMAGE_EXTENSIONS)
            .filter { file ->
                if (album.id == "__ALL_PHOTOS__") true
                else {
                    val folder = file.parentFile?.absolutePath.orEmpty()
                    folder == album.folderPath || folder == album.id
                }
            }
            .map { it.absolutePath }
    }

    suspend fun queryMatchingPathsForCategory(
        category: FileManagerCategory,
        docFilter: String = "All",
        apkTab: ApkInstallTab? = null
    ): List<String> = withContext(Dispatchers.IO) {
        val fromStore = when (category) {
            FileManagerCategory.PHOTOS -> queryPathsFromMediaStore(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, null, null)
            FileManagerCategory.VIDEOS -> queryPathsFromMediaStore(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, null, null)
            FileManagerCategory.AUDIO -> queryPathsFromMediaStore(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, null, null)
            FileManagerCategory.DOCUMENTS -> {
                val (exts, mimes) = MediaStoreEntriesPagingSource.documentFilterSpecs(docFilter)
                val (sel, args) = MediaStoreQueryBuilder.buildExtensionAndMimeSelection(exts, mimes)
                queryPathsFromMediaStore(
                    MediaStore.Files.getContentUri("external"),
                    sel,
                    args.takeIf { it.isNotEmpty() }?.toTypedArray()
                )
            }
            FileManagerCategory.APKS -> {
                val (sel, args) = MediaStoreQueryBuilder.buildExtensionAndMimeSelection(
                    APK_EXTENSIONS,
                    listOf("application/vnd.android.package-archive")
                )
                queryPathsFromMediaStore(
                    MediaStore.Files.getContentUri("external"),
                    sel,
                    args.takeIf { it.isNotEmpty() }?.toTypedArray()
                )
            }
            FileManagerCategory.ARCHIVES -> {
                val (sel, args) = MediaStoreQueryBuilder.buildExtensionAndMimeSelection(
                    ARCHIVE_EXTENSIONS,
                    MediaStoreEntriesPagingSource.ARCHIVE_MIME_TYPES
                )
                queryPathsFromMediaStore(
                    MediaStore.Files.getContentUri("external"),
                    sel,
                    args.takeIf { it.isNotEmpty() }?.toTypedArray()
                )
            }
        }
        val rawPaths = if (fromStore.isNotEmpty()) {
            fromStore
        } else {
            val exts = when (category) {
                FileManagerCategory.PHOTOS -> IMAGE_EXTENSIONS
                FileManagerCategory.VIDEOS -> VIDEO_EXTENSIONS
                FileManagerCategory.AUDIO -> AUDIO_EXTENSIONS
                FileManagerCategory.DOCUMENTS -> MediaStoreEntriesPagingSource.documentFilterSpecs(docFilter).first
                FileManagerCategory.APKS -> APK_EXTENSIONS
                FileManagerCategory.ARCHIVES -> ARCHIVE_EXTENSIONS
            }
            scanExtensionFiles(exts).map { it.absolutePath }
        }
        if (category != FileManagerCategory.APKS || apkTab == null || apkTab == ApkInstallTab.SYSTEM) {
            return@withContext if (apkTab == ApkInstallTab.SYSTEM) emptyList() else rawPaths
        }
        val installedSet = getInstalledPackageNamesCached()
        val filtered = rawPaths.filter { path ->
            val f = File(path)
            val isInstalled = inspectSingleApk(path, f.length(), f.lastModified(), installedSet).isInstalled
            if (apkTab == ApkInstallTab.INSTALLED) isInstalled else !isInstalled
        }
        flushApkCacheIfDirty()
        return@withContext filtered
    }

    private fun queryPathsFromMediaStore(
        contentUri: Uri,
        selection: String?,
        selectionArgs: Array<String>?
    ): List<String> {
        val paths = mutableListOf<String>()
        val projection = arrayOf(MediaStore.MediaColumns.DATA)
        runCatching {
            context.contentResolver.query(contentUri, projection, selection, selectionArgs, null)?.use { c ->
                val dataCol = c.getColumnIndex(MediaStore.MediaColumns.DATA)
                if (dataCol < 0) return@use
                while (c.moveToNext()) {
                    val p = c.getString(dataCol)
                    if (!p.isNullOrBlank() && !com.example.data.filemanager.TrashVaultPolicy.isTrashPath(p)) {
                        paths.add(p)
                    }
                }
            }
        }
        return paths
    }

    /**
     * Lightweight single-pass MediaStore query for Photo Albums: reads only `_ID`, `BUCKET_ID`,
     * `BUCKET_DISPLAY_NAME`, `DATA`, `DATE_MODIFIED` (no full `MediaEntry` allocation, no `File.exists()`).
     */
    suspend fun loadPhotoAlbums(): List<PhotoAlbum> = withContext(Dispatchers.IO) {
        data class AlbumAcc(
            val bucketId: String,
            val name: String,
            val folderPath: String,
            val coverPath: String,
            val coverUri: String,
            var count: Int,
            val latestModified: Long
        )

        val buckets = LinkedHashMap<String, AlbumAcc>()
        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.BUCKET_ID,
            MediaStore.Images.Media.BUCKET_DISPLAY_NAME,
            MediaStore.Images.Media.DATA,
            MediaStore.Images.Media.DATE_MODIFIED,
            MediaStore.Images.Media.DATE_ADDED
        )
        runCatching {
            context.contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                projection,
                null,
                null,
                "${MediaStore.Images.Media.DATE_MODIFIED} DESC, ${MediaStore.Images.Media._ID} DESC"
            )?.use { c ->
                val idCol = c.getColumnIndex(MediaStore.Images.Media._ID)
                val bucketIdCol = c.getColumnIndex(MediaStore.Images.Media.BUCKET_ID)
                val bucketNameCol = c.getColumnIndex(MediaStore.Images.Media.BUCKET_DISPLAY_NAME)
                val dataCol = c.getColumnIndex(MediaStore.Images.Media.DATA)
                val dateCol = c.getColumnIndex(MediaStore.Images.Media.DATE_MODIFIED)
                while (c.moveToNext()) {
                    val id = if (idCol >= 0) c.getLong(idCol) else 0L
                    val path = if (dataCol >= 0) c.getString(dataCol) else null
                    if (path.isNullOrBlank() || com.example.data.filemanager.TrashVaultPolicy.isTrashPath(path)) continue
                    val folderPath = path.substringBeforeLast('/', "")
                    val rawBucketId = if (bucketIdCol >= 0) c.getString(bucketIdCol) else null
                    val key = rawBucketId?.takeIf { it.isNotBlank() }
                        ?: folderPath.ifBlank { "Photos" }
                    val modSec = if (dateCol >= 0) c.getLong(dateCol).coerceAtLeast(0L) else 0L
                    val modifiedMs = FileSortPolicy.mediaStoreSecondsToMs(modSec)
                    val existing = buckets[key]
                    if (existing != null) {
                        existing.count++
                        if (modifiedMs > existing.latestModified) {
                            val coverUri = ContentUris.withAppendedId(
                                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                                id
                            ).toString()
                            buckets[key] = existing.copy(
                                coverPath = path,
                                coverUri = coverUri,
                                latestModified = modifiedMs
                            )
                        }
                    } else {
                        val albumName = (if (bucketNameCol >= 0) c.getString(bucketNameCol) else null)
                            ?.takeIf { it.isNotBlank() }
                            ?: folderPath.substringAfterLast('/', "Photos")
                        val coverUri = ContentUris.withAppendedId(
                            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                            id
                        ).toString()
                        buckets[key] = AlbumAcc(
                            bucketId = rawBucketId.orEmpty(),
                            name = albumName,
                            folderPath = folderPath,
                            coverPath = path,
                            coverUri = coverUri,
                            count = 1,
                            latestModified = modifiedMs
                        )
                    }
                }
            }
        }
        if (buckets.isNotEmpty()) {
            return@withContext buckets.values.map { acc ->
                PhotoAlbum(
                    id = acc.bucketId.ifBlank { acc.folderPath.ifBlank { acc.name } },
                    name = acc.name,
                    folderPath = acc.folderPath,
                    coverPath = acc.coverPath,
                    coverUri = acc.coverUri,
                    count = acc.count,
                    latestModified = acc.latestModified,
                    bucketId = acc.bucketId.takeIf { it.isNotBlank() }
                )
            }.sortedWith(compareByDescending<PhotoAlbum> { it.latestModified }.thenByDescending { it.count })
        }

        // Filesystem fallback only if MediaStore returned nothing
        val fallback = scanExtensionFiles(IMAGE_EXTENSIONS).mapIndexed { index, file ->
            file.toMediaEntry(index.toLong() + 1L, "Photos")
        }
        groupPhotosIntoAlbums(fallback)
    }

    suspend fun loadTopVideosForWarmup(limit: Int = 16): List<MediaEntry> = withContext(Dispatchers.IO) {
        val out = ArrayList<MediaEntry>(limit)
        val projection = arrayOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.DATA,
            MediaStore.Video.Media.SIZE,
            MediaStore.Video.Media.DATE_MODIFIED,
            MediaStore.Video.Media.DATE_ADDED
        )
        runCatching {
            context.contentResolver.query(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                projection,
                null,
                null,
                "${MediaStore.Video.Media.DATE_MODIFIED} DESC, ${MediaStore.Video.Media._ID} DESC"
            )?.use { c ->
                val idCol = c.getColumnIndex(MediaStore.Video.Media._ID)
                val nameCol = c.getColumnIndex(MediaStore.Video.Media.DISPLAY_NAME)
                val dataCol = c.getColumnIndex(MediaStore.Video.Media.DATA)
                val sizeCol = c.getColumnIndex(MediaStore.Video.Media.SIZE)
                val dateCol = c.getColumnIndex(MediaStore.Video.Media.DATE_MODIFIED)
                while (c.moveToNext() && out.size < limit) {
                    val id = if (idCol >= 0) c.getLong(idCol) else 0L
                    val path = if (dataCol >= 0) c.getString(dataCol) else null
                    if (path.isNullOrBlank() || com.example.data.filemanager.TrashVaultPolicy.isTrashPath(path)) continue
                    val modSec = if (dateCol >= 0) c.getLong(dateCol).coerceAtLeast(0L) else 0L
                    val modMs = FileSortPolicy.mediaStoreSecondsToMs(modSec)
                    val uri = if (id > 0L) {
                        ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id).toString()
                    } else null
                    out.add(
                        MediaEntry(
                            id = id,
                            name = (if (nameCol >= 0) c.getString(nameCol) else null).orEmpty().ifBlank { path.substringAfterLast('/') },
                            path = path,
                            contentUri = uri,
                            size = if (sizeCol >= 0) c.getLong(sizeCol).coerceAtLeast(0L) else 0L,
                            dateModified = modMs
                        )
                    )
                }
            }
        }
        out
    }

    suspend fun loadPhotosInAlbum(album: PhotoAlbum): List<MediaEntry> = withContext(Dispatchers.IO) {
        val (sel, args) = MediaStoreQueryBuilder.buildAlbumSelection(album)
        val fromMediaStore = queryImagesFromMediaStore(sel, args.takeIf { it.isNotEmpty() }?.toTypedArray())
        if (fromMediaStore.isNotEmpty()) return@withContext fromMediaStore
        loadAllPhotos()
            .filter {
                val folderKey = it.folderPath.ifBlank { it.albumName.ifBlank { "Pictures" } }
                folderKey == album.folderPath || folderKey == album.id
            }
            .sortedByDescending { it.dateModified }
    }

    suspend fun loadAllPhotos(): List<MediaEntry> = withContext(Dispatchers.IO) {
        val fromMediaStore = queryImagesFromMediaStore()
        if (fromMediaStore.isNotEmpty()) return@withContext fromMediaStore
        scanExtensionFiles(IMAGE_EXTENSIONS).mapIndexed { index, file ->
            file.toMediaEntry(index.toLong() + 1L, "Photos")
        }
    }

    suspend fun loadAllVideos(): List<MediaEntry> = withContext(Dispatchers.IO) {
        val fromMediaStore = queryVideosFromMediaStore()
        if (fromMediaStore.isNotEmpty()) return@withContext fromMediaStore
        scanExtensionFiles(VIDEO_EXTENSIONS).mapIndexed { index, file ->
            file.toMediaEntry(index.toLong() + 1L, "Videos")
        }
    }

    suspend fun loadAllAudio(): List<MediaEntry> = withContext(Dispatchers.IO) {
        val fromMediaStore = queryAudioFromMediaStore()
        if (fromMediaStore.isNotEmpty()) return@withContext fromMediaStore
        scanExtensionFiles(AUDIO_EXTENSIONS).mapIndexed { index, file ->
            file.toMediaEntry(index.toLong() + 1L, "Audio")
        }
    }

    suspend fun loadCategoryEntries(category: FileManagerCategory): List<MediaEntry> = withContext(Dispatchers.IO) {
        categoryMemoryCache[category]?.let { return@withContext it }
        val result = when (category) {
            FileManagerCategory.PHOTOS -> loadAllPhotos()
            FileManagerCategory.VIDEOS -> loadAllVideos()
            FileManagerCategory.AUDIO -> loadAllAudio()
            FileManagerCategory.DOCUMENTS -> {
                val mediaStore = queryFilesByExtensionMediaStore(DOCUMENT_EXTENSIONS)
                val files = if (mediaStore.isNotEmpty()) mediaStore else scanExtensionFiles(DOCUMENT_EXTENSIONS)
                files.toMediaEntries()
            }
            FileManagerCategory.APKS -> {
                val mediaStore = queryFilesByExtensionMediaStore(APK_EXTENSIONS)
                val files = if (mediaStore.isNotEmpty()) mediaStore else scanExtensionFiles(APK_EXTENSIONS)
                enrichApkEntries(files.toMediaEntries())
            }
            FileManagerCategory.ARCHIVES -> {
                val mediaStore = queryFilesByExtensionMediaStore(ARCHIVE_EXTENSIONS)
                val files = if (mediaStore.isNotEmpty()) mediaStore else scanExtensionFiles(ARCHIVE_EXTENSIONS)
                files.toMediaEntries()
            }
        }
        categoryMemoryCache[category] = result
        result
    }

    private fun File.toMediaEntry(id: Long, defaultAlbum: String): MediaEntry = MediaEntry(
        id = id,
        name = name,
        path = absolutePath,
        contentUri = Uri.fromFile(this).toString(),
        size = length(),
        dateModified = lastModified(),
        albumName = parentFile?.name ?: defaultAlbum,
        folderPath = parentFile?.absolutePath ?: ""
    )

    private fun List<File>.toMediaEntries(): List<MediaEntry> = mapIndexed { idx, file ->
        MediaEntry(
            id = idx.toLong() + 1L,
            name = file.name,
            path = file.absolutePath,
            contentUri = null,
            size = file.length(),
            dateModified = file.lastModified(),
            albumName = file.parentFile?.name.orEmpty(),
            folderPath = file.parentFile?.absolutePath.orEmpty()
        )
    }

    suspend fun listDirectory(
        dir: File,
        sort: FileSortOption,
        showHidden: Boolean = false
    ): List<File> = withContext(Dispatchers.IO) {
        val raw = dir.listFiles()?.filter { showHidden || !it.name.startsWith(".") } ?: emptyList()
        sortFiles(raw, sort)
    }

    suspend fun listDirectoryItems(
        dir: File,
        sort: FileSortOption,
        showHidden: Boolean = false,
        skipFileSizes: Boolean = false
    ): DirectoryListingResult {
        val vol = volumeResolver.findVolumeForPath(dir.absolutePath)
        val safVolId = if (vol != null && vol.isRemovable) vol.id else null
        val safVolRoot = if (vol != null && vol.isRemovable) vol.rootPath else null
        return fileBrowser.listDirectory(dir, sort, showHidden, safVolId, safVolRoot, skipFileSizes = skipFileSizes)
    }

    suspend fun hydrateDirectoryItemSizes(items: List<FileItem>): List<FileItem> =
        fileBrowser.hydrateFileSizes(items)

    suspend fun prepareSafPreviewEntity(item: FileItem): Result<RecentFileEntity> =
        withContext(Dispatchers.IO) {
            runCatching {
                val uriStr = item.contentUri ?: item.path
                val uri = Uri.parse(uriStr)
                val cacheDir = File(context.cacheDir, "saf_preview_tmp").apply { if (!exists()) mkdirs() }
                val safeName = PathGuard.sanitizeFileName(item.name, "document")
                val dest = File(cacheDir, "${System.currentTimeMillis()}_$safeName")
                context.contentResolver.openInputStream(uri)?.use { input ->
                    dest.outputStream().use { output -> input.copyTo(output, 64 * 1024) }
                } ?: error("Unable to open SAF document")
                RecentFileEntity(
                    name = item.name,
                    path = dest.absolutePath,
                    extension = item.extension,
                    size = dest.length().takeIf { it > 0L } ?: item.sizeBytes,
                    lastOpened = item.lastModifiedMs,
                    sourceUri = uriStr
                )
            }
        }

    suspend fun countDirectoryChildren(
        files: List<File>,
        showHidden: Boolean = false
    ): Map<String, Int> = withContext(Dispatchers.IO) {
        val dirs = files.filter { it.isDirectory }
        if (dirs.isEmpty()) return@withContext emptyMap()
        val counts = HashMap<String, Int>(dirs.size)
        for (dir in dirs) {
            coroutineContext.ensureActive()
            counts[dir.absolutePath] = dir.listFiles()?.count { showHidden || !it.name.startsWith(".") } ?: 0
        }
        counts
    }

    fun sortFiles(files: List<File>, sort: FileSortOption): List<File> = sortFileList(files, sort)

    fun resolveWhatsAppDir(): File {
        val root = rootStorageDir
        val candidates = listOf(
            File(root, "Android/media/com.whatsapp/WhatsApp/Media"),
            File(root, "Android/media/com.whatsapp/WhatsApp"),
            File(root, "WhatsApp/Media"),
            File(root, "WhatsApp"),
            File(root, "Android/media/com.whatsapp.w4b/WhatsApp Business/Media"),
            File(root, "Android/media/com.whatsapp.w4b/WhatsApp Business")
        )
        return candidates.firstOrNull { it.exists() && it.isDirectory }
            ?: File(root, "Android/media/com.whatsapp/WhatsApp")
    }

    fun resolveDownloadsDir(): File {
        val publicDl = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        return if (publicDl != null && publicDl.exists()) publicDl else File(rootStorageDir, "Download")
    }

    fun resolveBluetoothDir(): File {
        val root = rootStorageDir
        val candidates = listOf(
            File(root, "Bluetooth"),
            File(root, "Download/Bluetooth"),
            File(root, "bluetooth")
        )
        return candidates.firstOrNull { it.exists() && it.isDirectory } ?: File(root, "Bluetooth")
    }

    private fun getOrBuildFolderIndex(shouldContinue: () -> Boolean = { true }): List<FileSearchEngine.IndexedFolder> {
        val currentEpoch = folderIndexEpoch
        cachedFolderIndex?.let { (epoch, list) ->
            if (epoch == currentEpoch) return list
        }
        synchronized(folderIndexLock) {
            val epochNow = folderIndexEpoch
            cachedFolderIndex?.let { (epoch, list) ->
                if (epoch == epochNow) return list
            }
            val roots = (
                volumeResolver.getMountedVolumes().map { File(it.rootPath) } +
                    listOfNotNull(rootStorageDir.takeIf { it.exists() })
                )
                .distinctBy { it.absolutePath.replace('\\', '/').trimEnd('/') }
            val built = FileSearchEngine.buildFolderIndexFromRoots(
                roots = roots,
                protectedRoots = protectedInternalRoots(),
                shouldContinue = shouldContinue
            )
            cachedFolderIndex = epochNow to built
            return built
        }
    }

    suspend fun searchDeviceFiles(
        query: String,
        typeFilter: SearchTypeFilter = SearchTypeFilter.ALL,
        sortOption: SearchSortOption = SearchSortOption.RELEVANCE
    ): List<File> {
        return searchDeviceFilesPaged(
            query = query,
            filters = SearchFilters(type = typeFilter, sort = sortOption),
            pagesLoaded = 1
        ).visibleFiles
    }

    suspend fun searchDeviceFilesPaged(
        query: String,
        filters: SearchFilters,
        pagesLoaded: Int = 1
    ): FileSearchEngine.SearchPageResult = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        val tokens = FileSearchEngine.tokenizeQuery(trimmed)
        if (tokens.isEmpty() && !filters.hasSearchCriteria) {
            return@withContext FileSearchEngine.slicePage(emptyList(), pagesLoaded)
        }

        val nowMs = System.currentTimeMillis()
        val privateNorm = privateSafeDir.absolutePath.replace('\\', '/').trimEnd('/')
        val trashNorm = trashDir.absolutePath.replace('\\', '/').trimEnd('/')
        val previewTmpNorm = safePreviewTempDir.absolutePath.replace('\\', '/').trimEnd('/')

        fun isExcludedPath(path: String): Boolean {
            val norm = path.replace('\\', '/')
            return norm.startsWith(privateNorm, ignoreCase = true) ||
                norm.startsWith(trashNorm, ignoreCase = true) ||
                norm.startsWith(previewTmpNorm, ignoreCase = true) ||
                TrashVaultPolicy.isTrashPath(norm) ||
                PathGuard.isRestrictedAndroidSubtree(File(norm))
        }

        val candidateMap = LinkedHashMap<String, FileSearchEngine.SearchCandidate>(256)
        var mediaStoreQuerySucceeded = false

        // 1. MediaStore SQL pushdown query (zero File.exists() inside cursor loop)
        if (filters.type != SearchTypeFilter.FOLDERS) {
            val sqlSpec = FileSearchEngine.buildMediaStoreQuerySpec(trimmed, filters, nowMs)
            runCatching {
                val uri = MediaStore.Files.getContentUri("external")
                val projection = arrayOf(
                    MediaStore.Files.FileColumns.DATA,
                    MediaStore.Files.FileColumns.DISPLAY_NAME,
                    MediaStore.Files.FileColumns.SIZE,
                    MediaStore.Files.FileColumns.DATE_MODIFIED,
                    MediaStore.Files.FileColumns.MEDIA_TYPE
                )
                context.contentResolver.query(
                    uri,
                    projection,
                    sqlSpec.selection,
                    sqlSpec.selectionArgs,
                    sqlSpec.sortOrder
                )?.use { cursor ->
                    mediaStoreQuerySucceeded = true
                    val dataCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.DATA)
                    val nameCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.DISPLAY_NAME)
                    val sizeCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.SIZE)
                    val modifiedCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.DATE_MODIFIED)
                    var seenCount = 0
                    while (cursor.moveToNext() && seenCount < FileSearchEngine.MAX_CANDIDATES) {
                        coroutineContext.ensureActive()
                        val path = if (dataCol >= 0) cursor.getString(dataCol) else null
                        if (path.isNullOrBlank()) continue
                        if (isExcludedPath(path)) continue
                        val displayName = if (nameCol >= 0) {
                            cursor.getString(nameCol)?.takeIf { it.isNotBlank() }
                        } else {
                            null
                        } ?: path.substringAfterLast('/')
                        if (displayName.isBlank()) continue
                        val sizeBytes = if (sizeCol >= 0) cursor.getLong(sizeCol).coerceAtLeast(0L) else 0L
                        val modSeconds = if (modifiedCol >= 0) cursor.getLong(modifiedCol).coerceAtLeast(0L) else 0L
                        val modifiedMs = modSeconds * 1000L
                        val parentName = path.substringBeforeLast('/', "").substringAfterLast('/')
                        val isHidden = displayName.startsWith(".") || path.contains("/.")
                        val candidate = FileSearchEngine.SearchCandidate(
                            file = File(path),
                            name = displayName,
                            parentName = parentName,
                            path = path,
                            sizeBytes = sizeBytes,
                            lastModifiedMs = modifiedMs,
                            isDirectory = false,
                            isHidden = isHidden
                        )
                        if (FileSearchEngine.matchesCandidate(candidate, tokens, filters, nowMs)) {
                            candidateMap.putIfAbsent(path.replace('\\', '/'), candidate)
                            seenCount++
                        }
                    }
                }
            }
        }

        // 2. Cached FolderSearchIndex (name + path lookup without re-walking storage)
        if (filters.type == SearchTypeFilter.ALL || filters.type == SearchTypeFilter.FOLDERS) {
            val folders = getOrBuildFolderIndex {
                runCatching { coroutineContext.ensureActive() }.isSuccess
            }
            for (folder in folders) {
                coroutineContext.ensureActive()
                val candidate = FileSearchEngine.SearchCandidate(
                    file = folder.file,
                    name = folder.name,
                    parentName = folder.parentName,
                    path = folder.path,
                    sizeBytes = 0L,
                    lastModifiedMs = folder.lastModifiedMs,
                    isDirectory = true,
                    isHidden = folder.isHidden
                )
                if (FileSearchEngine.matchesCandidate(candidate, tokens, filters, nowMs)) {
                    candidateMap.putIfAbsent(folder.path, candidate)
                }
            }
        }

        // 3. Targeted fallback walk ONLY when MediaStore cannot cover the scope (e.g. removable USB / custom folder / denied)
        val shouldTargetedFallback = candidateMap.size < 20 && (
            !mediaStoreQuerySucceeded ||
                filters.locationScope == SearchLocationScope.CUSTOM_FOLDER ||
                filters.locationScope == SearchLocationScope.VOLUME
            )
        if (shouldTargetedFallback) {
            val targetedRoot = filters.locationPath?.takeIf { it.isNotBlank() }?.let(::File)
                ?: rootStorageDir.takeIf { it.exists() }
            if (targetedRoot != null && targetedRoot.exists() && targetedRoot.isDirectory) {
                runCatching {
                    val remainingCap = (FileSearchEngine.MAX_CANDIDATES - candidateMap.size).coerceAtMost(800)
                    if (remainingCap > 0) {
                        targetedRoot.walkTopDown()
                            .maxDepth(5)
                            .onEnter { dir ->
                                coroutineContext.ensureActive()
                                val n = dir.name
                                (filters.includeHidden || !n.startsWith(".")) &&
                                    !PathGuard.isRestrictedAndroidSubtree(dir) &&
                                    !isExcludedPath(dir.absolutePath)
                            }
                            .filter { f ->
                                !isExcludedPath(f.absolutePath) &&
                                    (filters.includeHidden || !f.name.startsWith("."))
                            }
                            .map { f ->
                                FileSearchEngine.SearchCandidate(
                                    file = f,
                                    name = f.name,
                                    parentName = f.parentFile?.name.orEmpty(),
                                    path = f.absolutePath,
                                    sizeBytes = if (f.isDirectory) 0L else f.length().coerceAtLeast(0L),
                                    lastModifiedMs = f.lastModified(),
                                    isDirectory = f.isDirectory,
                                    isHidden = f.name.startsWith(".")
                                )
                            }
                            .filter { FileSearchEngine.matchesCandidate(it, tokens, filters, nowMs) }
                            .take(remainingCap)
                            .forEach { c ->
                                candidateMap.putIfAbsent(c.path.replace('\\', '/'), c)
                            }
                    }
                }
            }
        }

        // 4. Rank & sort after collecting up to 2,000 candidates; return incremental page of 100
        val ranked = FileSearchEngine.sortAndRankCandidates(
            candidates = candidateMap.values.toList(),
            query = trimmed,
            sort = filters.sort
        )
        FileSearchEngine.slicePage(ranked, pagesLoaded)
    }

    suspend fun countMatchingSearchFiles(query: String, filters: SearchFilters): Int {
        return searchDeviceFilesPaged(query = query, filters = filters, pagesLoaded = 1).totalMatchedCount
    }

    fun loadRecentSearchQueries(): List<String> {
        val raw = metaPrefs.getString(KEY_RECENT_SEARCHES, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val item = arr.optString(i).trim()
                    if (item.isNotEmpty()) add(item)
                }
            }
        }.getOrDefault(emptyList())
    }

    fun saveRecentSearchQuery(query: String): List<String> {
        val clean = query.trim()
        if (clean.length < 2) return loadRecentSearchQueries()
        val updated = (listOf(clean) + loadRecentSearchQueries().filterNot { it.equals(clean, ignoreCase = true) }).take(8)
        val arr = JSONArray()
        updated.forEach { arr.put(it) }
        metaPrefs.edit().putString(KEY_RECENT_SEARCHES, arr.toString()).apply()
        return updated
    }

    fun removeRecentSearchQuery(query: String): List<String> {
        val updated = loadRecentSearchQueries().filterNot { it.equals(query, ignoreCase = true) }
        val arr = JSONArray()
        updated.forEach { arr.put(it) }
        metaPrefs.edit().putString(KEY_RECENT_SEARCHES, arr.toString()).apply()
        return updated
    }

    fun clearRecentSearchQueries(): List<String> {
        metaPrefs.edit().remove(KEY_RECENT_SEARCHES).apply()
        return emptyList()
    }

    suspend fun createFolder(parent: File, rawName: String): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val safeName = PathGuard.sanitizeFileName(rawName.trim(), "")
            require(safeName.isNotBlank()) { "Folder name cannot be empty" }
            val folder = File(parent, safeName)
            PathGuard.requireMutationAllowed(folder, PathMutationOp.CREATE_FOLDER, protectedInternalRoots())
            require(!folder.exists()) { "\"$safeName\" already exists" }
            check(folder.mkdirs()) {
                if (!hasFullFileAccess() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    "Enable All Files Access to create folders here"
                } else {
                    "Unable to create folder here"
                }
            }
            invalidateFolderSearchIndex()
            folder
        }
    }

    suspend fun renameItem(target: File, rawNewName: String): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            require(target.exists()) { "Item no longer exists" }
            PathGuard.requireMutationAllowed(target, PathMutationOp.RENAME, protectedInternalRoots())
            val safeName = PathGuard.sanitizeFileName(rawNewName.trim(), "")
            require(safeName.isNotBlank()) { "Name cannot be empty" }
            val parent = target.parentFile ?: throw IllegalStateException("Missing parent directory")
            val dest = File(parent, safeName)
            val isCaseOnlyChange = dest.name != target.name && dest.name.equals(target.name, ignoreCase = true)
            if (dest.exists() && !isCaseOnlyChange) {
                throw IllegalArgumentException("\"$safeName\" already exists")
            }

            val preCat = if (target.isFile) CategoryStatsCache.classifyExtension(target.extension.lowercase()) else null
            val preSize = if (target.isFile) target.length().coerceAtLeast(0L) else 0L
            val prePaths = com.example.data.filemanager.FileTransferExecutor.collectIndividualFilePaths(listOf(target))
            if (isCaseOnlyChange) {
                val temp = PathGuard.uniqueFile(parent, ".rename_tmp_${target.name}")
                moveOrRenamePath(target, temp)
                moveOrRenamePath(temp, dest)
            } else {
                moveOrRenamePath(target, dest)
            }
            val postPaths = com.example.data.filemanager.FileTransferExecutor.collectIndividualFilePaths(listOf(dest))
            scanMediaPaths((prePaths + postPaths).distinct())
            migrateTaggedPath(target.absolutePath, dest.absolutePath)
            if (dest.isFile) {
                val postCat = CategoryStatsCache.classifyExtension(dest.extension.lowercase())
                val postSize = dest.length().coerceAtLeast(0L)
                if (preCat != postCat) {
                    preCat?.let { categoryEngine.applyOptimisticDelta(it, -1, -preSize) }
                    postCat?.let { categoryEngine.applyOptimisticDelta(it, 1, postSize) }
                }
            }
            invalidateFolderSearchIndex()
            dest
        }
    }

    private fun moveOrRenamePath(source: File, dest: File) {
        if (source.renameTo(dest)) return
        val moved = runCatching {
            Files.move(source.toPath(), dest.toPath(), StandardCopyOption.ATOMIC_MOVE)
            true
        }.getOrElse {
            runCatching {
                Files.move(source.toPath(), dest.toPath())
                true
            }.getOrDefault(false)
        }
        check(moved) {
            if (!hasFullFileAccess() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                "Enable All Files Access to rename ${source.name}"
            } else {
                "Rename failed for ${source.name}"
            }
        }
    }

    suspend fun copyItems(files: List<File>, destinationDir: File): BatchFileOperations.BatchOperationResult =
        withContext(Dispatchers.IO) {
            val protected = protectedInternalRoots()
            val destVerdict = PathGuard.evaluateMutationTarget(destinationDir, PathMutationOp.COPY_DEST, protected)
            if (!destVerdict.allowed) {
                return@withContext BatchFileOperations.BatchOperationResult(
                    BatchFileOperations.BatchAction.COPY, files.size, 0, files.size,
                    listOf(destVerdict.reason ?: "Protected destination"), emptyList()
                )
            }
            val blockedErrors = mutableListOf<String>()
            val allowedFiles = files.filter { file ->
                val v = PathGuard.evaluateMutationTarget(file, PathMutationOp.COPY_SOURCE, protected)
                if (!v.allowed) blockedErrors.add("${file.name}: ${v.reason ?: "Protected path"}")
                v.allowed
            }
            if (allowedFiles.isEmpty()) {
                return@withContext BatchFileOperations.BatchOperationResult(
                    BatchFileOperations.BatchAction.COPY, files.size, 0, files.size, blockedErrors, emptyList()
                )
            }
            val sourcePaths = com.example.data.filemanager.FileTransferExecutor.collectIndividualFilePaths(allowedFiles)
            val res = BatchFileOperations.copyFiles(allowedFiles, destinationDir, overwrite = false)
            val destPaths = com.example.data.filemanager.FileTransferExecutor.collectIndividualFilePaths(res.affectedFiles)
            scanMediaPaths((sourcePaths + destPaths).distinct())
            categoryEngine.adjustForFiles(res.affectedFiles, isRemoval = false)
            res.copy(
                totalCount = files.size,
                failedCount = res.failedCount + blockedErrors.size,
                errors = blockedErrors + res.errors
            )
        }

    suspend fun moveItems(files: List<File>, destinationDir: File): BatchFileOperations.BatchOperationResult =
        withContext(Dispatchers.IO) {
            val protected = protectedInternalRoots()
            val destVerdict = PathGuard.evaluateMutationTarget(destinationDir, PathMutationOp.MOVE_DEST, protected)
            if (!destVerdict.allowed) {
                return@withContext BatchFileOperations.BatchOperationResult(
                    BatchFileOperations.BatchAction.MOVE, files.size, 0, files.size,
                    listOf(destVerdict.reason ?: "Protected destination"), emptyList()
                )
            }
            val blockedErrors = mutableListOf<String>()
            val allowedFiles = files.filter { file ->
                val v = PathGuard.evaluateMutationTarget(file, PathMutationOp.MOVE_SOURCE, protected)
                if (!v.allowed) blockedErrors.add("${file.name}: ${v.reason ?: "Protected path"}")
                v.allowed
            }
            if (allowedFiles.isEmpty()) {
                return@withContext BatchFileOperations.BatchOperationResult(
                    BatchFileOperations.BatchAction.MOVE, files.size, 0, files.size, blockedErrors, emptyList()
                )
            }
            val oldPaths = com.example.data.filemanager.FileTransferExecutor.collectIndividualFilePaths(allowedFiles)
            val res = BatchFileOperations.moveFiles(allowedFiles, destinationDir, overwrite = false)
            val destPaths = com.example.data.filemanager.FileTransferExecutor.collectIndividualFilePaths(res.affectedFiles)
            scanMediaPaths((oldPaths + destPaths).distinct())
            res.copy(
                totalCount = files.size,
                failedCount = res.failedCount + blockedErrors.size,
                errors = blockedErrors + res.errors
            )
        }

    suspend fun compressItems(
        files: List<File>,
        destinationDir: File,
        archiveBaseName: String? = null
    ): BatchFileOperations.BatchOperationResult =
        withContext(Dispatchers.IO) {
            val protected = protectedInternalRoots()
            val destVerdict = PathGuard.evaluateMutationTarget(destinationDir, PathMutationOp.COMPRESS_DEST, protected)
            if (!destVerdict.allowed) {
                return@withContext BatchFileOperations.BatchOperationResult(
                    BatchFileOperations.BatchAction.COMPRESS, files.size, 0, files.size,
                    listOf(destVerdict.reason ?: "Protected destination"), emptyList()
                )
            }
            val blockedErrors = mutableListOf<String>()
            val allowedFiles = files.filter { file ->
                val v = PathGuard.evaluateMutationTarget(file, PathMutationOp.COMPRESS_SOURCE, protected)
                if (!v.allowed) blockedErrors.add("${file.name}: ${v.reason ?: "Protected path"}")
                v.allowed
            }
            if (allowedFiles.isEmpty()) {
                return@withContext BatchFileOperations.BatchOperationResult(
                    BatchFileOperations.BatchAction.COMPRESS, files.size, 0, files.size, blockedErrors, emptyList()
                )
            }
            val res = BatchFileOperations.compressToZip(allowedFiles, destinationDir, archiveBaseName)
            scanMediaPaths(com.example.data.filemanager.FileTransferExecutor.collectIndividualFilePaths(res.affectedFiles))
            categoryEngine.adjustForFiles(res.affectedFiles, isRemoval = false)
            res.copy(
                failedCount = res.failedCount + blockedErrors.size,
                errors = blockedErrors + res.errors
            )
        }

    // ---- Tags Persistence & Filtering ----

    fun loadTags(): List<FileTag> {
        cachedTags?.let { return it }
        synchronized(tagsLock) {
            cachedTags?.let { return it }
            val raw = metaPrefs.getString(KEY_TAGS_LIST, null)
            if (raw.isNullOrBlank()) {
                saveTags(DEFAULT_FILE_TAGS)
                return DEFAULT_FILE_TAGS
            }
            val parsed = runCatching {
                val arr = JSONArray(raw)
                buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val id = obj.optString("id").trim()
                        val name = obj.optString("name").trim()
                        if (id.isNotEmpty() && name.isNotEmpty()) {
                            add(
                                FileTag(
                                    id = id,
                                    name = name,
                                    colorArgb = obj.optLong("colorArgb", 0xFFCC785CL),
                                    isDefault = obj.optBoolean("isDefault", false)
                                )
                            )
                        }
                    }
                }
            }.getOrDefault(emptyList())
            val resolved = if (parsed.isEmpty()) {
                saveTags(DEFAULT_FILE_TAGS)
                DEFAULT_FILE_TAGS
            } else {
                parsed
            }
            cachedTags = resolved
            return resolved
        }
    }

    private fun saveTags(tags: List<FileTag>) {
        synchronized(tagsLock) {
            cachedTags = tags
            cachedTaggedCount = null
        }
        val arr = JSONArray()
        tags.forEach { tag ->
            arr.put(
                JSONObject().apply {
                    put("id", tag.id)
                    put("name", tag.name)
                    put("colorArgb", tag.colorArgb)
                    put("isDefault", tag.isDefault)
                }
            )
        }
        metaPrefs.edit().putString(KEY_TAGS_LIST, arr.toString()).apply()
    }

    fun renameTag(tagId: String, newName: String): List<FileTag> {
        val clean = newName.trim()
        if (clean.isEmpty()) return loadTags()
        val updated = loadTags().map { tag ->
            if (tag.id == tagId) tag.copy(name = clean) else tag
        }
        saveTags(updated)
        return updated
    }

    fun createTag(rawName: String, colorArgb: Long = 0xFFCC785CL): List<FileTag> {
        val clean = rawName.trim()
        if (clean.isEmpty()) return loadTags()
        val current = loadTags()
        if (current.any { it.name.equals(clean, ignoreCase = true) }) {
            return current
        }
        val baseId = clean.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').ifEmpty { "tag" }
        var candidateId = baseId
        var suffix = 2
        val existingIds = current.map { it.id }.toSet()
        while (candidateId in existingIds) {
            candidateId = "${baseId}_$suffix"
            suffix++
        }
        val palette = listOf(0xFFCC785CL, 0xFF7B1FA2L, 0xFF00897BL, 0xFFE65100L, 0xFF3949ABL)
        val pickedColor = if (colorArgb == 0xFFCC785CL) palette[current.size % palette.size] else colorArgb
        val updated = current + FileTag(id = candidateId, name = clean, colorArgb = pickedColor, isDefault = false)
        saveTags(updated)
        return updated
    }

    fun deleteTag(tagId: String): List<FileTag> {
        val current = loadTags()
        val target = current.firstOrNull { it.id == tagId } ?: return current
        if (target.isDefault) return current
        val updated = current.filterNot { it.id == tagId }
        saveTags(updated)
        val map = loadTagAssignmentMap()
        var changed = false
        val cleanedMap = LinkedHashMap<String, MutableSet<String>>()
        map.forEach { (path, ids) ->
            val nextIds = ids.filterNot { it == tagId }.toMutableSet()
            if (nextIds.size != ids.size) changed = true
            if (nextIds.isNotEmpty()) cleanedMap[path] = nextIds
        }
        if (changed) saveTagAssignmentMap(cleanedMap)
        return updated
    }

    private fun readTagAssignmentMapSnapshot(): Map<String, Set<String>> {
        cachedTagAssignments?.let { return it }
        synchronized(tagsLock) {
            cachedTagAssignments?.let { return it }
            val raw = metaPrefs.getString(KEY_TAG_ASSIGNMENTS, "{}") ?: "{}"
            val out = LinkedHashMap<String, Set<String>>()
            runCatching {
                val json = JSONObject(raw)
                val keys = json.keys()
                while (keys.hasNext()) {
                    val path = keys.next()
                    val arr = json.optJSONArray(path) ?: continue
                    val set = LinkedHashSet<String>()
                    for (i in 0 until arr.length()) {
                        val id = arr.optString(i).trim()
                        if (id.isNotEmpty()) set.add(id)
                    }
                    if (set.isNotEmpty()) out[path] = set
                }
            }
            cachedTagAssignments = out
            return out
        }
    }

    private fun loadTagAssignmentMap(): MutableMap<String, MutableSet<String>> {
        val snap = readTagAssignmentMapSnapshot()
        val copy = LinkedHashMap<String, MutableSet<String>>(snap.size)
        snap.forEach { (path, ids) -> copy[path] = ids.toMutableSet() }
        return copy
    }

    private fun saveTagAssignmentMap(map: Map<String, Set<String>>) {
        val immutableSnapshot = LinkedHashMap<String, Set<String>>(map.size)
        map.forEach { (path, ids) ->
            if (ids.isNotEmpty()) immutableSnapshot[path] = ids.toSet()
        }
        synchronized(tagsLock) {
            cachedTagAssignments = immutableSnapshot
            cachedTaggedCount = null
        }
        val json = JSONObject()
        immutableSnapshot.forEach { (path, ids) ->
            val arr = JSONArray()
            ids.forEach { arr.put(it) }
            json.put(path, arr)
        }
        metaPrefs.edit().putString(KEY_TAG_ASSIGNMENTS, json.toString()).apply()
    }

    fun getTagsForPaths(paths: List<String>): Set<String> {
        if (paths.isEmpty()) return emptySet()
        val map = readTagAssignmentMapSnapshot()
        val firstTags = map[paths.first()] ?: return emptySet()
        return paths.drop(1).fold(firstTags) { acc, p ->
            acc.intersect(map[p] ?: emptySet())
        }
    }

    fun getTagsForPath(path: String): Set<String> {
        return readTagAssignmentMapSnapshot()[path] ?: emptySet()
    }

    fun setTagForPaths(paths: List<String>, tagId: String, assigned: Boolean) {
        if (paths.isEmpty()) return
        val map = loadTagAssignmentMap()
        for (p in paths) {
            val set = map.getOrPut(p) { LinkedHashSet() }
            if (assigned) set.add(tagId) else set.remove(tagId)
            if (set.isEmpty()) map.remove(p)
        }
        saveTagAssignmentMap(map)
    }

    private fun migrateTaggedPath(oldPath: String, newPath: String) {
        val map = loadTagAssignmentMap()
        val existing = map.remove(oldPath) ?: return
        map[newPath] = existing
        saveTagAssignmentMap(map)
    }

    fun getCachedTaggedCount(): Int = cachedTaggedCount ?: 0

    fun countAllTaggedFiles(): Int {
        cachedTaggedCount?.let { return it }
        val validTagIds = loadTags().map { it.id }.toSet()
        val computed = readTagAssignmentMapSnapshot().count { (path, ids) ->
            ids.any { it in validTagIds } && File(path).exists()
        }
        cachedTaggedCount = computed
        return computed
    }

    suspend fun countAllTaggedFilesAsync(forceRecheck: Boolean = false): Int =
        withContext(Dispatchers.IO) {
            if (!forceRecheck) {
                cachedTaggedCount?.let { return@withContext it }
            }
            val validTagIds = loadTags().map { it.id }.toSet()
            val snapshot = readTagAssignmentMapSnapshot()
            val count = snapshot.count { (path, ids) ->
                ids.any { it in validTagIds } && File(path).exists()
            }
            cachedTaggedCount = count
            count
        }

    suspend fun getFilesForTag(tagId: String?, sort: FileSortOption = FileSortOption.NAME_ASC): List<File> =
        withContext(Dispatchers.IO) {
            val validTagIds = loadTags().map { it.id }.toSet()
            val map = loadTagAssignmentMap()
            val files = map.entries.mapNotNull { (path, ids) ->
                val matches = if (tagId.isNullOrBlank()) {
                    ids.any { it in validTagIds }
                } else {
                    tagId in ids
                }
                if (!matches) null else File(path).takeIf { it.exists() }
            }
            sortFileList(files, sort)
        }

    suspend fun moveToTrash(files: List<File>): BatchFileOperations.BatchOperationResult =
        moveToTrashWithPlan(files).immediateResult

    /**
     * Performs instant same-volume rename into each file's volume `.FileClawTrash` (with `.nomedia`).
     * Any items whose rename fails (e.g. cross-volume or restricted paths) are returned in
     * [MoveToTrashOutcome.fallbackGroups] for execution via [FileOperationRepository].
     */
    suspend fun moveToTrashWithPlan(files: List<File>): MoveToTrashOutcome =
        withContext(Dispatchers.IO) {
            if (files.isEmpty()) {
                return@withContext MoveToTrashOutcome(
                    immediateResult = BatchFileOperations.BatchOperationResult(
                        BatchFileOperations.BatchAction.TRASH,
                        0, 0, 0, emptyList(), emptyList()
                    ),
                    fallbackGroups = emptyMap()
                )
            }
            val nowMs = System.currentTimeMillis()
            val trashedFiles = mutableListOf<File>()
            val movedPairs = mutableListOf<Pair<String, String>>()
            val fallbackGroups = LinkedHashMap<File, MutableList<File>>()
            val errors = mutableListOf<String>()
            val scannedSourcePaths = LinkedHashSet<String>()
            val preFileEntries = mutableListOf<Pair<String, Long>>()

            val protected = protectedInternalRoots()
            for (source in files) {
                if (!source.exists()) {
                    errors.add("${source.name}: File does not exist")
                    continue
                }
                val targetTrashDir = volumeResolver.resolveTrashDirForFile(source, trashDir)
                if (PathGuard.isInside(source, targetTrashDir) ||
                    com.example.data.filemanager.TrashVaultPolicy.isTrashPath(source.absolutePath)
                ) {
                    errors.add("${source.name}: Already in Trash")
                    continue
                }
                val verdict = PathGuard.evaluateMutationTarget(source, PathMutationOp.TRASH, protected)
                if (!verdict.allowed) {
                    errors.add("${source.name}: ${verdict.reason ?: "Protected path cannot be trashed"}")
                    continue
                }

                val prePaths = com.example.data.filemanager.FileTransferExecutor.collectIndividualFilePaths(listOf(source))
                val renameResult = BatchFileOperations.moveToTrash(listOf(source), targetTrashDir)
                val destFile = renameResult.affectedFiles.firstOrNull()
                if (destFile != null && renameResult.successfulCount > 0) {
                    trashedFiles.add(destFile)
                    movedPairs.add(source.absolutePath to destFile.absolutePath)
                    scannedSourcePaths.addAll(prePaths)
                    if (destFile.isFile) {
                        preFileEntries.add(destFile.extension.lowercase() to destFile.length().coerceAtLeast(0L))
                    }
                } else {
                    fallbackGroups.getOrPut(targetTrashDir) { mutableListOf() }.add(source)
                }
            }

            if (movedPairs.isNotEmpty()) {
                val originMap = loadTrashOriginMap()
                movedPairs.forEach { (orig, trashedPath) ->
                    originMap[trashedPath] = com.example.data.filemanager.TrashOriginRecord(
                        originalPath = orig,
                        trashedAtMs = nowMs
                    )
                }
                saveTrashOriginMap(originMap)
            }

            if (trashedFiles.isNotEmpty()) {
                preFileEntries.forEach { (ext, size) ->
                    CategoryStatsCache.classifyExtension(ext)?.let { cat ->
                        categoryEngine.applyOptimisticDelta(cat, -1, -size)
                    }
                }
                val destPaths = com.example.data.filemanager.FileTransferExecutor.collectIndividualFilePaths(trashedFiles)
                scanMediaPaths((scannedSourcePaths + destPaths).distinct())
            }

            val immediateResult = BatchFileOperations.BatchOperationResult(
                action = BatchFileOperations.BatchAction.TRASH,
                totalCount = files.size,
                successfulCount = trashedFiles.size,
                failedCount = errors.size,
                errors = errors,
                affectedFiles = trashedFiles
            )
            MoveToTrashOutcome(
                immediateResult = immediateResult,
                fallbackGroups = fallbackGroups
            )
        }

    suspend fun listTrashEntries(sort: TrashSortOption = TrashSortOption.DATE_DESC): List<TrashItemEntry> =
        withContext(Dispatchers.IO) {
            val nowMs = System.currentTimeMillis()
            val originMap = loadTrashOriginMap()
            val dirs = volumeResolver.getAllVolumeTrashDirectories(trashDir)
            val entries = mutableListOf<TrashItemEntry>()
            val seenPaths = HashSet<String>()
            for (dir in dirs) {
                if (!dir.exists() || !dir.isDirectory) continue
                dir.listFiles()?.forEach { f ->
                    if (f.name == ".nomedia") return@forEach
                    val canon = runCatching { f.canonicalPath }.getOrElse { f.absolutePath }
                    if (seenPaths.add(canon)) {
                        val rec = originMap[f.absolutePath]
                        entries.add(
                            TrashItemEntry(
                                file = f,
                                originalPath = rec?.originalPath.orEmpty(),
                                trashedAtMs = TrashVaultPolicy.effectiveTrashedAtMs(
                                    record = rec,
                                    fileLastModifiedMs = f.lastModified(),
                                    fallbackNowMs = nowMs
                                )
                            )
                        )
                    }
                }
            }
            sortTrashEntries(entries, sort)
        }

    suspend fun restoreFromTrash(files: List<File>): BatchFileOperations.BatchOperationResult =
        withContext(Dispatchers.IO) {
            val sourcePaths = com.example.data.filemanager.FileTransferExecutor.collectIndividualFilePaths(files)
            val res = restoreManagedFiles(files, KEY_TRASH_MAP, resolveDownloadsDir())
            val destPaths = com.example.data.filemanager.FileTransferExecutor.collectIndividualFilePaths(res.affectedFiles)
            scanMediaPaths((sourcePaths + destPaths).distinct())
            categoryEngine.adjustForFiles(res.affectedFiles, isRemoval = false)
            res
        }

    suspend fun emptyTrash(): BatchFileOperations.BatchOperationResult = withContext(Dispatchers.IO) {
        val protected = protectedInternalRoots()
        val dirs = volumeResolver.getAllVolumeTrashDirectories(trashDir)
        val items = dirs.flatMap { dir ->
            dir.listFiles()?.filter { it.name != ".nomedia" }.orEmpty()
        }.filter { item ->
            PathGuard.evaluateMutationTarget(item, PathMutationOp.PURGE_TRASH_ITEM, protected).allowed
        }
        val oldPaths = com.example.data.filemanager.FileTransferExecutor.collectIndividualFilePaths(items)
        val result = BatchFileOperations.deleteFiles(items)
        clearMetadata(KEY_TRASH_MAP)
        scanMediaPaths(oldPaths)
        result
    }

    suspend fun deletePermanently(files: List<File>): BatchFileOperations.BatchOperationResult =
        withContext(Dispatchers.IO) {
            val protected = protectedInternalRoots()
            val blockedErrors = mutableListOf<String>()
            val allowedFiles = files.filter { file ->
                val op = if (com.example.data.filemanager.TrashVaultPolicy.isTrashPath(file.absolutePath)) {
                    PathMutationOp.PURGE_TRASH_ITEM
                } else {
                    PathMutationOp.DELETE
                }
                val v = PathGuard.evaluateMutationTarget(file, op, protected)
                if (!v.allowed) blockedErrors.add("${file.name}: ${v.reason ?: "Protected path"}")
                v.allowed
            }
            if (allowedFiles.isEmpty()) {
                return@withContext BatchFileOperations.BatchOperationResult(
                    BatchFileOperations.BatchAction.DELETE, files.size, 0, files.size, blockedErrors, emptyList()
                )
            }
            val externalFiles = allowedFiles.filter {
                it.isFile && !com.example.data.filemanager.TrashVaultPolicy.isTrashPath(it.absolutePath)
            }
            val preDeltas = externalFiles.map { it.extension.lowercase() to it.length().coerceAtLeast(0L) }
            val paths = com.example.data.filemanager.FileTransferExecutor.collectIndividualFilePaths(allowedFiles)
            val result = BatchFileOperations.deleteFiles(allowedFiles)
            if (result.affectedFiles.isNotEmpty()) {
                val trashMap = loadTrashOriginMap()
                var trashChanged = false
                result.affectedFiles.forEach { f ->
                    if (trashMap.remove(f.absolutePath) != null) trashChanged = true
                    removeOriginMetadata(KEY_SAFE_MAP, f.absolutePath)
                }
                if (trashChanged) saveTrashOriginMap(trashMap)
            }
            if (result.successfulCount > 0) {
                preDeltas.forEach { (ext, size) ->
                    CategoryStatsCache.classifyExtension(ext)?.let { cat ->
                        categoryEngine.applyOptimisticDelta(cat, -1, -size)
                    }
                }
            }
            scanMediaPaths(paths)
            result.copy(
                totalCount = files.size,
                failedCount = result.failedCount + blockedErrors.size,
                errors = blockedErrors + result.errors
            )
        }

    suspend fun moveToPrivateSafe(
        files: List<File>,
        isVaultAuthorized: Boolean = false
    ): BatchFileOperations.BatchOperationResult =
        withContext(Dispatchers.IO) {
            if (files.isEmpty()) {
                return@withContext BatchFileOperations.BatchOperationResult(BatchFileOperations.BatchAction.MOVE, 0, 0, 0, emptyList(), emptyList())
            }
            if (!isVaultAuthorized || !vaultAuthManager.isPinSet()) {
                return@withContext BatchFileOperations.BatchOperationResult(
                    action = BatchFileOperations.BatchAction.MOVE,
                    totalCount = files.size,
                    successfulCount = 0,
                    failedCount = files.size,
                    errors = listOf("Private Safe PIN verification required"),
                    affectedFiles = emptyList()
                )
            }
            val protected = protectedInternalRoots()
            val encryptedFiles = mutableListOf<File>()
            val errors = mutableListOf<String>()
            val removedPaths = mutableListOf<String>()

            for (source in files) {
                if (source.isDirectory) {
                    errors.add("${source.name}: Folders cannot be moved to Private Safe")
                    continue
                }
                val verdict = PathGuard.evaluateMutationTarget(source, PathMutationOp.MOVE_TO_SAFE, protected)
                if (!verdict.allowed) {
                    errors.add("${source.name}: ${verdict.reason ?: "Protected path cannot be moved to Private Safe"}")
                    continue
                }
                runCatching {
                    val preCat = if (source.isFile) CategoryStatsCache.classifyExtension(source.extension.lowercase()) else null
                    val preSize = if (source.isFile) source.length().coerceAtLeast(0L) else 0L
                    val prePaths = com.example.data.filemanager.FileTransferExecutor.collectIndividualFilePaths(listOf(source))
                    val entry = vaultCrypto.encryptToVault(source, privateSafeDir, source.absolutePath)
                    check(vaultCrypto.readVaultHeader(entry.vaultFile) != null) {
                        "Verification failed after encrypting ${source.name}"
                    }
                    val deleted = BatchFileOperations.deleteFiles(listOf(source))
                    if (deleted.successfulCount == 0 && source.exists()) {
                        // Rollback encrypted copy so we don't duplicate if source cannot be removed
                        entry.vaultFile.delete()
                        throw IllegalStateException(
                            deleted.errors.firstOrNull() ?: "Could not remove original ${source.name}"
                        )
                    }
                    if (preCat != null) {
                        categoryEngine.applyOptimisticDelta(preCat, -1, -preSize)
                    }
                    encryptedFiles.add(entry.vaultFile)
                    removedPaths.addAll(prePaths)
                }.onFailure { err ->
                    errors.add("${source.name}: ${err.message ?: "Encryption failed"}")
                }
            }

            scanMediaPaths(removedPaths.distinct())
            BatchFileOperations.BatchOperationResult(
                action = BatchFileOperations.BatchAction.MOVE,
                totalCount = files.size,
                successfulCount = encryptedFiles.size,
                failedCount = files.size - encryptedFiles.size,
                errors = errors,
                affectedFiles = encryptedFiles
            )
        }

    suspend fun listVaultEntries(sort: FileSortOption = FileSortOption.NAME_ASC): List<VaultEntry> =
        withContext(Dispatchers.IO) {
            migrateLegacyPlainVaultItems()
            val entries = privateSafeDir.listFiles()
                ?.filter { it.isFile && it.name.endsWith(PrivateVaultCrypto.VAULT_EXTENSION) }
                ?.mapNotNull { vaultCrypto.readVaultHeader(it) }
                ?: emptyList()

            when (sort) {
                FileSortOption.NAME_ASC -> entries.sortedWith(compareBy({ !it.isDirectory }, { it.displayName.lowercase() }))
                FileSortOption.DATE_DESC -> entries.sortedWith(compareBy({ !it.isDirectory }, { -it.encryptedAt }, { it.displayName.lowercase() }))
                FileSortOption.DATE_ASC -> entries.sortedWith(compareBy({ !it.isDirectory }, { it.encryptedAt }, { it.displayName.lowercase() }))
                FileSortOption.SIZE_DESC -> entries.sortedWith(compareBy({ !it.isDirectory }, { -it.originalSize }, { it.displayName.lowercase() }))
                FileSortOption.TYPE -> entries.sortedWith(compareBy({ !it.isDirectory }, { it.extension }, { it.displayName.lowercase() }))
                FileSortOption.FILENAME_MIXED -> entries.sortedWith(
                    Comparator { a, b ->
                        when {
                            a.isDirectory && !b.isDirectory -> -1
                            !a.isDirectory && b.isDirectory -> 1
                            a.isDirectory && b.isDirectory -> a.displayName.lowercase().compareTo(b.displayName.lowercase())
                            else -> b.encryptedAt.compareTo(a.encryptedAt).takeIf { it != 0 }
                                ?: a.displayName.lowercase().compareTo(b.displayName.lowercase())
                        }
                    }
                )
            }
        }

    suspend fun restoreVaultEntries(entries: List<VaultEntry>): BatchFileOperations.BatchOperationResult =
        withContext(Dispatchers.IO) {
            if (entries.isEmpty()) {
                return@withContext BatchFileOperations.BatchOperationResult(BatchFileOperations.BatchAction.MOVE, 0, 0, 0, emptyList(), emptyList())
            }
            val restored = mutableListOf<File>()
            val errors = mutableListOf<String>()

            for (entry in entries) {
                runCatching {
                    val recordedOrigin = entry.originalPath.takeIf { it.isNotBlank() }
                        ?: getOriginMetadata(KEY_SAFE_MAP, entry.vaultFile.absolutePath)
                    val destParent = recordedOrigin?.let { File(it).parentFile }
                        ?.takeIf { it.exists() || it.mkdirs() }
                        ?: resolveDownloadsDir().apply { if (!exists()) mkdirs() }

                    val outFile = vaultCrypto.decryptToDestination(entry.vaultFile, destParent)
                    entry.vaultFile.delete()
                    removeOriginMetadata(KEY_SAFE_MAP, entry.vaultFile.absolutePath)
                    restored.add(outFile)
                }.onFailure { err ->
                    errors.add("${entry.displayName}: ${err.message ?: "Restore failed"}")
                }
            }

            scanMediaPaths(com.example.data.filemanager.FileTransferExecutor.collectIndividualFilePaths(restored))
            categoryEngine.adjustForFiles(restored, isRemoval = false)
            BatchFileOperations.BatchOperationResult(
                action = BatchFileOperations.BatchAction.MOVE,
                totalCount = entries.size,
                successfulCount = restored.size,
                failedCount = entries.size - restored.size,
                errors = errors,
                affectedFiles = restored
            )
        }

    suspend fun deleteVaultEntriesPermanently(entries: List<VaultEntry>): BatchFileOperations.BatchOperationResult =
        withContext(Dispatchers.IO) {
            val files = entries.map { it.vaultFile }
            val result = BatchFileOperations.deleteFiles(files)
            result.affectedFiles.forEach { removeOriginMetadata(KEY_SAFE_MAP, it.absolutePath) }
            result
        }

    suspend fun prepareVaultPreviewFile(entry: VaultEntry): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            vaultCrypto.decryptToPreviewFile(entry, safePreviewTempDir)
        }
    }

    fun clearVaultTempPreviews() {
        runCatching {
            if (safePreviewTempDir.exists()) {
                safePreviewTempDir.deleteRecursively()
            }
        }
    }

    private fun migrateLegacyPlainVaultItems() {
        val children = privateSafeDir.listFiles() ?: return
        for (item in children) {
            if (item.name.startsWith(".") || item.name.endsWith(PrivateVaultCrypto.VAULT_EXTENSION)) continue
            runCatching {
                val origin = getOriginMetadata(KEY_SAFE_MAP, item.absolutePath) ?: item.absolutePath
                val entry = vaultCrypto.encryptToVault(item, privateSafeDir, origin)
                if (vaultCrypto.readVaultHeader(entry.vaultFile) != null) {
                    BatchFileOperations.deleteFiles(listOf(item))
                    removeOriginMetadata(KEY_SAFE_MAP, item.absolutePath)
                } else {
                    entry.vaultFile.delete()
                }
            }
        }
    }

    suspend fun restoreFromPrivateSafe(files: List<File>): BatchFileOperations.BatchOperationResult =
        withContext(Dispatchers.IO) {
            val vaultEntries = files.mapNotNull { f ->
                if (f.name.endsWith(PrivateVaultCrypto.VAULT_EXTENSION)) vaultCrypto.readVaultHeader(f) else null
            }
            if (vaultEntries.isNotEmpty()) {
                return@withContext restoreVaultEntries(vaultEntries)
            }
            val sourcePaths = com.example.data.filemanager.FileTransferExecutor.collectIndividualFilePaths(files)
            val res = restoreManagedFiles(files, KEY_SAFE_MAP, resolveDownloadsDir())
            val destPaths = com.example.data.filemanager.FileTransferExecutor.collectIndividualFilePaths(res.affectedFiles)
            scanMediaPaths((sourcePaths + destPaths).distinct())
            res
        }

    private fun scanMediaPaths(paths: List<String>) {
        if (paths.isEmpty()) return
        paths.chunked(500).forEach { chunk ->
            runCatching {
                MediaScannerConnection.scanFile(context, chunk.toTypedArray(), null, null)
            }
        }
    }

    private fun restoreManagedFiles(
        files: List<File>,
        mapKey: String,
        fallbackDir: File
    ): BatchFileOperations.BatchOperationResult {
        if (files.isEmpty()) {
            return BatchFileOperations.BatchOperationResult(BatchFileOperations.BatchAction.MOVE, 0, 0, 0, emptyList(), emptyList())
        }
        val restored = mutableListOf<File>()
        val errors = mutableListOf<String>()
        val trashMap = if (mapKey == KEY_TRASH_MAP) loadTrashOriginMap() else null
        var trashMapChanged = false

        val protected = protectedInternalRoots()
        for (item in files) {
            if (mapKey == KEY_TRASH_MAP) {
                val srcVerdict = PathGuard.evaluateMutationTarget(item, PathMutationOp.RESTORE_TRASH_ITEM, protected)
                if (!srcVerdict.allowed) {
                    errors.add("${item.name}: ${srcVerdict.reason ?: "Item is outside Trash"}")
                    continue
                }
            }
            val recordedOrigin = if (trashMap != null) {
                trashMap[item.absolutePath]?.originalPath?.takeIf { it.isNotBlank() }
            } else {
                getOriginMetadata(mapKey, item.absolutePath)
            }
            val candidateParent = recordedOrigin?.let { File(it).parentFile }
            val safeCandidateParent = candidateParent?.takeIf {
                PathGuard.evaluateMutationTarget(it, PathMutationOp.MOVE_DEST, protected).allowed && (it.exists() || it.mkdirs())
            }
            val destParent = safeCandidateParent
                ?: fallbackDir.apply { if (!exists()) mkdirs() }

            val target = com.example.domain.filemanager.ConflictNameResolver.resolveTargetFile(
                destinationDir = destParent,
                originalName = item.name,
                policy = com.example.domain.filemanager.ConflictPolicy.KEEP_BOTH,
                isDirectory = item.isDirectory
            ) ?: PathGuard.uniqueFile(destParent, item.name)

            runCatching {
                com.example.data.filemanager.FileTransferExecutor.moveWithCrossVolumeFallback(
                    source = item,
                    target = target,
                    conflictPolicy = com.example.domain.filemanager.ConflictPolicy.KEEP_BOTH
                )
                restored.add(target)
                if (trashMap != null) {
                    if (trashMap.remove(item.absolutePath) != null) trashMapChanged = true
                } else {
                    removeOriginMetadata(mapKey, item.absolutePath)
                }
            }.onFailure { err ->
                errors.add("${item.name}: ${err.message ?: "Restore failed"}")
            }
        }
        if (trashMap != null && trashMapChanged) {
            saveTrashOriginMap(trashMap)
        }
        return BatchFileOperations.BatchOperationResult(
            action = BatchFileOperations.BatchAction.MOVE,
            totalCount = files.size,
            successfulCount = restored.size,
            failedCount = files.size - restored.size,
            errors = errors,
            affectedFiles = restored
        )
    }

    private fun loadTrashOriginMap(): MutableMap<String, com.example.data.filemanager.TrashOriginRecord> {
        return com.example.data.filemanager.TrashVaultPolicy.parseTrashOriginMap(
            metaPrefs.getString(KEY_TRASH_MAP, null)
        )
    }

    private fun saveTrashOriginMap(map: Map<String, com.example.data.filemanager.TrashOriginRecord>) {
        metaPrefs.edit()
            .putString(KEY_TRASH_MAP, com.example.data.filemanager.TrashVaultPolicy.encodeTrashOriginMap(map))
            .apply()
    }

    private fun recordOriginMetadata(prefKey: String, managedPath: String, originalPath: String?) {
        if (originalPath.isNullOrBlank()) return
        val json = runCatching { JSONObject(metaPrefs.getString(prefKey, "{}") ?: "{}") }.getOrElse { JSONObject() }
        json.put(managedPath, originalPath)
        metaPrefs.edit().putString(prefKey, json.toString()).apply()
    }

    private fun getOriginMetadata(prefKey: String, managedPath: String): String? {
        val json = runCatching { JSONObject(metaPrefs.getString(prefKey, "{}") ?: "{}") }.getOrNull() ?: return null
        return json.optString(managedPath).takeIf { it.isNotBlank() }
    }

    private fun removeOriginMetadata(prefKey: String, managedPath: String) {
        val json = runCatching { JSONObject(metaPrefs.getString(prefKey, "{}") ?: "{}") }.getOrNull() ?: return
        json.remove(managedPath)
        metaPrefs.edit().putString(prefKey, json.toString()).apply()
    }

    private fun clearMetadata(prefKey: String) {
        metaPrefs.edit().remove(prefKey).apply()
    }

    suspend fun loadVideoThumbnail(entry: MediaEntry): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            val loader = Coil.imageLoader(context)
            val data: Any = entry.contentUri?.takeIf { it.isNotBlank() }?.let(Uri::parse) ?: File(entry.path)
            val thumbCacheKey = "video_thumb:${entry.contentUri?.takeIf { it.isNotBlank() } ?: entry.path}:${entry.dateModified}"
            val request = ImageRequest.Builder(context)
                .data(data)
                .size(256, 256)
                .memoryCacheKey(thumbCacheKey)
                .diskCacheKey(thumbCacheKey)
                .build()
            val result = loader.execute(request) as? SuccessResult
            (result?.drawable as? BitmapDrawable)?.bitmap
        }.getOrNull()
    }

    private data class FallbackCategoryStats(
        val photoCount: Int = 0,
        val photoBytes: Long = 0L,
        val videoCount: Int = 0,
        val videoBytes: Long = 0L,
        val audioCount: Int = 0,
        val audioBytes: Long = 0L,
        val docCount: Int = 0,
        val docBytes: Long = 0L,
        val apkCount: Int = 0,
        val apkBytes: Long = 0L,
        val archiveCount: Int = 0,
        val archiveBytes: Long = 0L
    )

    private fun countTrashItems(): Int {
        return volumeResolver.getAllVolumeTrashDirectories(trashDir).sumOf { dir ->
            dir.listFiles()?.count { it.name != ".nomedia" } ?: 0
        }
    }

    private fun computeLocalSafeStats(): Pair<Int, Long> {
        val children = privateSafeDir.listFiles()?.filter {
            !it.name.startsWith(".") && (it.name.endsWith(PrivateVaultCrypto.VAULT_EXTENSION) || !it.name.startsWith(".tmp"))
        }.orEmpty()
        val bytes = children.sumOf { it.length().coerceAtLeast(0L) }
        return children.size to bytes
    }

    private fun scanAllCategoryFallbacksOnce(
        needImg: Boolean,
        needVid: Boolean,
        needAud: Boolean,
        needDocsApksArch: Boolean
    ): FallbackCategoryStats {
        var pCount = 0; var pBytes = 0L
        var vCount = 0; var vBytes = 0L
        var aCount = 0; var aBytes = 0L
        var dCount = 0; var dBytes = 0L
        var kCount = 0; var kBytes = 0L
        var rCount = 0; var rBytes = 0L

        val roots = listOfNotNull(
            rootStorageDir.takeIf { it.exists() },
            File(context.filesDir, "imported").takeIf { it.exists() },
            File(rootStorageDir, com.example.core.io.EditCopyStorage.ROOT_FOLDER_NAME).takeIf { it.exists() }
        )
        val seen = HashSet<String>(512)
        for (root in roots) {
            runCatching {
                root.walkTopDown()
                    .maxDepth(6)
                    .onEnter { dir ->
                        val n = dir.name
                        !n.startsWith(".") &&
                            !n.equals("Android", ignoreCase = true) &&
                            !n.contains("cache", ignoreCase = true) &&
                            !com.example.data.filemanager.TrashVaultPolicy.isTrashPath(dir.absolutePath)
                    }
                    .filter { it.isFile }
                    .take(6000)
                    .forEach { file ->
                        if (!seen.add(file.absolutePath)) return@forEach
                        val ext = file.extension.lowercase()
                        if (ext.isEmpty()) return@forEach
                        val sz = file.length().coerceAtLeast(0L)
                        when (ext) {
                            in IMAGE_EXTENSIONS -> if (needImg) { pCount++; pBytes += sz }
                            in VIDEO_EXTENSIONS -> if (needVid) { vCount++; vBytes += sz }
                            in AUDIO_EXTENSIONS -> if (needAud) { aCount++; aBytes += sz }
                            in DOCUMENT_EXTENSIONS -> if (needDocsApksArch) { dCount++; dBytes += sz }
                            in APK_EXTENSIONS -> if (needDocsApksArch) { kCount++; kBytes += sz }
                            in ARCHIVE_EXTENSIONS -> if (needDocsApksArch) { rCount++; rBytes += sz }
                        }
                    }
            }
        }
        return FallbackCategoryStats(
            photoCount = pCount, photoBytes = pBytes,
            videoCount = vCount, videoBytes = vBytes,
            audioCount = aCount, audioBytes = aBytes,
            docCount = dCount, docBytes = dBytes,
            apkCount = kCount, apkBytes = kBytes,
            archiveCount = rCount, archiveBytes = rBytes
        )
    }

    private fun getInstalledPackageNames(): Set<String> {
        val pm = context.packageManager
        val installed = HashSet<String>()
        runCatching {
            val mainIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(mainIntent, PackageManager.ResolveInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(mainIntent, 0)
            }
            resolved.forEach { info ->
                info.activityInfo?.packageName?.let { installed.add(it) }
            }
        }
        runCatching {
            val pkgs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getInstalledPackages(0)
            }
            pkgs.forEach { pkg -> installed.add(pkg.packageName) }
        }
        return installed
    }

    private fun isPackageInstalledOnDevice(packageName: String, installedCache: Set<String>): Boolean {
        if (classifyApkInstalledStatus(packageName, installedCache)) return true
        return runCatching {
            val pm = context.packageManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(packageName, 0)
            }
            true
        }.getOrDefault(false)
    }

    private fun getInstalledPackageNamesCached(): Set<String> {
        val now = System.currentTimeMillis()
        val cached = cachedInstalledPackages
        if (cached != null && now - cached.first <= 15_000L) {
            return cached.second
        }
        val fresh = getInstalledPackageNames()
        cachedInstalledPackages = now to fresh
        return fresh
    }

    fun getInstalledPackageVersionCodes(): Map<String, Long> {
        val pm = context.packageManager
        val out = HashMap<String, Long>()
        runCatching {
            val pkgs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getInstalledPackages(0)
            }
            pkgs.forEach { pkg ->
                val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    pkg.longVersionCode
                } else {
                    @Suppress("DEPRECATION")
                    pkg.versionCode.toLong()
                }
                out[pkg.packageName] = code
            }
        }
        return out
    }

    suspend fun loadSystemApps(
        sortOption: FileSortOption = FileSortOption.NAME_ASC
    ): List<com.example.ui.filemanager.SystemAppEntry> = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val apps = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(PackageManager.GET_META_DATA.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.getInstalledApplications(PackageManager.GET_META_DATA)
            }
        }.getOrDefault(emptyList())

        val results = ArrayList<com.example.ui.filemanager.SystemAppEntry>(apps.size.coerceAtLeast(16))
        for (appInfo in apps) {
            if (!com.example.ui.filemanager.SystemAppsPolicy.isSystemAppFlags(appInfo.flags)) continue
            val pkgName = appInfo.packageName.orEmpty()
            if (pkgName.isBlank()) continue
            val label = runCatching { appInfo.loadLabel(pm)?.toString() }
                .getOrNull()
                ?.takeIf { it.isNotBlank() }
                ?: pkgName
            val pkgInfo = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageInfo(pkgName, PackageManager.PackageInfoFlags.of(0L))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(pkgName, 0)
                }
            }.getOrNull()
            val versionName = pkgInfo?.versionName.orEmpty()
            val lastUpdateMs = pkgInfo?.lastUpdateTime?.coerceAtLeast(0L) ?: 0L
            val sourcePath = (appInfo.publicSourceDir ?: appInfo.sourceDir).orEmpty()
            val apkSize = if (sourcePath.isNotBlank()) {
                runCatching {
                    val f = File(sourcePath)
                    if (f.exists() && f.isFile && f.canRead()) f.length().coerceAtLeast(0L) else 0L
                }.getOrDefault(0L)
            } else 0L

            results.add(
                com.example.ui.filemanager.SystemAppEntry(
                    packageName = pkgName,
                    label = label,
                    versionName = versionName,
                    sourceApkPath = sourcePath,
                    sizeBytes = apkSize,
                    lastUpdateTimeMs = lastUpdateMs
                )
            )
        }
        com.example.ui.filemanager.SystemAppsPolicy.sortSystemApps(results, sortOption)
    }

    suspend fun prepareSystemAppShareApk(entry: com.example.ui.filemanager.SystemAppEntry): File? =
        withContext(Dispatchers.IO) {
            if (!entry.canReadApk) return@withContext null
            val sourceFile = File(entry.sourceApkPath)
            runCatching {
                val shareDir = File(context.cacheDir, "shared_apks").apply { mkdirs() }
                val safeLabel = PathGuard.sanitizeFileName(
                    "${entry.label.ifBlank { entry.packageName }}.apk",
                    "${entry.packageName}.apk"
                )
                val targetFile = File(shareDir, safeLabel)
                sourceFile.inputStream().use { input ->
                    targetFile.outputStream().use { output ->
                        input.copyTo(output, bufferSize = 64 * 1024)
                    }
                }
                targetFile
            }.getOrNull()
        }

    private fun inspectSingleApk(
        path: String,
        size: Long,
        lastModified: Long,
        installedSet: Set<String>
    ): ApkInspectMeta {
        val cacheKey = buildApkCacheKey(path, size, lastModified)
        val cached = synchronized(apkCacheLock) { persistedApkCache[cacheKey] }
        if (cached != null) {
            val installed = cached.packageName.isNotBlank() &&
                isPackageInstalledOnDevice(cached.packageName, installedSet)
            return ApkInspectMeta(
                packageName = cached.packageName,
                versionName = cached.versionName,
                versionCode = cached.versionCode,
                isInstalled = installed,
                lastModified = lastModified
            )
        }
        val pm = context.packageManager
        val pkgInfo = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageArchiveInfo(path, PackageManager.PackageInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageArchiveInfo(path, 0)
            }
        }.getOrNull()
        val pkgName = pkgInfo?.packageName.orEmpty()
        val verName = pkgInfo?.versionName.orEmpty()
        val verCode = if (pkgInfo != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                pkgInfo.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                pkgInfo.versionCode.toLong()
            }
        } else {
            0L
        }
        synchronized(apkCacheLock) {
            persistedApkCache[cacheKey] = CachedApkMeta(
                packageName = pkgName,
                versionName = verName,
                versionCode = verCode
            )
            apkCacheDirty = true
        }
        val installed = pkgName.isNotBlank() && isPackageInstalledOnDevice(pkgName, installedSet)
        return ApkInspectMeta(
            packageName = pkgName,
            versionName = verName,
            versionCode = verCode,
            isInstalled = installed,
            lastModified = lastModified
        )
    }

    suspend fun findInstalledCleanApkCandidates(): List<com.example.domain.filemanager.CleanCandidateItem> =
        withContext(Dispatchers.IO) {
            val installedVersions = getInstalledPackageVersionCodes()
            val installedNames = installedVersions.keys
            val rawFiles = (queryFilesByExtensionMediaStore(setOf("apk")) + scanExtensionFiles(setOf("apk")))
                .distinctBy { it.absolutePath }
                .filter {
                    it.exists() &&
                        it.isFile &&
                        !com.example.domain.filemanager.CleanScanRules.isProtectedPath(
                            path = it.absolutePath,
                            privateSafeDirPath = privateSafeDir.absolutePath
                        )
                }
            val result = ArrayList<com.example.domain.filemanager.CleanCandidateItem>()
            for (file in rawFiles) {
                val size = file.length().coerceAtLeast(0L)
                val mod = file.lastModified()
                val meta = inspectSingleApk(file.absolutePath, size, mod, installedNames)
                val installedCode = installedVersions[meta.packageName]
                if (com.example.domain.filemanager.CleanScanRules.shouldSuggestInstalledApk(
                        apkPackageName = meta.packageName,
                        apkVersionCode = meta.versionCode,
                        installedVersionCode = installedCode
                    )
                ) {
                    val verLabel = if (meta.versionName.isNotBlank()) "v${meta.versionName}" else ""
                    result.add(
                        com.example.domain.filemanager.CleanCandidateItem(
                            name = file.name,
                            path = file.absolutePath,
                            sizeBytes = size,
                            lastModifiedMs = mod,
                            isDirectory = false,
                            mimeType = "application/vnd.android.package-archive",
                            category = com.example.domain.filemanager.CleanCategoryType.INSTALLED_APKS,
                            apkPackageName = meta.packageName,
                            apkVersionName = meta.versionName,
                            apkVersionCode = meta.versionCode,
                            installedVersionCode = installedCode,
                            extraLabel = if (verLabel.isNotBlank()) {
                                "${meta.packageName} · $verLabel installed"
                            } else {
                                "${meta.packageName} installed"
                            }
                        )
                    )
                }
            }
            flushApkCacheIfDirty()
            result.sortedByDescending { it.sizeBytes }
        }

    private fun flushApkCacheIfDirty() {
        if (!apkCacheDirty) return
        val encoded = synchronized(apkCacheLock) {
            if (!apkCacheDirty) return
            apkCacheDirty = false
            encodeApkMetaCacheJson(persistedApkCache)
        }
        metaPrefs.edit().putString(KEY_APK_META_CACHE, encoded).apply()
    }

    private fun enrichApkEntries(
        entries: List<MediaEntry>,
        installedSet: Set<String> = getInstalledPackageNamesCached()
    ): List<MediaEntry> {
        if (entries.isEmpty()) return entries
        val out = entries.map { entry ->
            if (!entry.extension.equals("apk", ignoreCase = true)) {
                return@map entry.copy(isPackageInstalled = false)
            }
            val meta = inspectSingleApk(entry.path, entry.size, entry.dateModified, installedSet)
            entry.copy(
                packageName = meta.packageName,
                versionName = meta.versionName,
                isPackageInstalled = meta.isInstalled
            )
        }
        flushApkCacheIfDirty()
        return out
    }

    private fun queryImagesFromMediaStore(
        selection: String? = null,
        selectionArgs: Array<String>? = null
    ): List<MediaEntry> {
        val results = mutableListOf<MediaEntry>()
        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.DATA,
            MediaStore.Images.Media.SIZE,
            MediaStore.Images.Media.DATE_MODIFIED,
            MediaStore.Images.Media.BUCKET_DISPLAY_NAME
        )
        runCatching {
            context.contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                "${MediaStore.Images.Media.DATE_MODIFIED} DESC"
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
                val dataCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATA)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.SIZE)
                val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_MODIFIED)
                val bucketCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.BUCKET_DISPLAY_NAME)
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val path = cursor.getString(dataCol) ?: continue
                    if (com.example.data.filemanager.TrashVaultPolicy.isTrashPath(path)) continue
                    val folderPath = path.substringBeforeLast('/', "")
                    val name = cursor.getString(nameCol) ?: path.substringAfterLast('/')
                    val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id).toString()
                    val bucket = cursor.getString(bucketCol) ?: folderPath.substringAfterLast('/', "Photos")
                    results.add(
                        MediaEntry(
                            id = id,
                            name = name,
                            path = path,
                            contentUri = uri,
                            size = cursor.getLong(sizeCol).coerceAtLeast(0L),
                            dateModified = cursor.getLong(dateCol) * 1000L,
                            albumName = bucket,
                            folderPath = folderPath
                        )
                    )
                }
            }
        }
        return results
    }

    private fun queryVideosFromMediaStore(): List<MediaEntry> {
        val results = mutableListOf<MediaEntry>()
        val projection = arrayOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.DATA,
            MediaStore.Video.Media.SIZE,
            MediaStore.Video.Media.DATE_MODIFIED,
            MediaStore.Video.Media.DURATION,
            MediaStore.Video.Media.BUCKET_DISPLAY_NAME
        )
        runCatching {
            context.contentResolver.query(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                projection,
                null,
                null,
                "${MediaStore.Video.Media.DATE_MODIFIED} DESC"
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                val dataCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATA)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
                val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_MODIFIED)
                val durCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
                val bucketCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.BUCKET_DISPLAY_NAME)
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val path = cursor.getString(dataCol) ?: continue
                    if (com.example.data.filemanager.TrashVaultPolicy.isTrashPath(path)) continue
                    val folderPath = path.substringBeforeLast('/', "")
                    val name = cursor.getString(nameCol) ?: path.substringAfterLast('/')
                    val uri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id).toString()
                    results.add(
                        MediaEntry(
                            id = id,
                            name = name,
                            path = path,
                            contentUri = uri,
                            size = cursor.getLong(sizeCol).coerceAtLeast(0L),
                            dateModified = cursor.getLong(dateCol) * 1000L,
                            durationMs = cursor.getLong(durCol),
                            albumName = cursor.getString(bucketCol) ?: folderPath.substringAfterLast('/', "Videos"),
                            folderPath = folderPath
                        )
                    )
                }
            }
        }
        return results
    }

    private fun queryAudioFromMediaStore(): List<MediaEntry> {
        val results = mutableListOf<MediaEntry>()
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.DATA,
            MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.DATE_MODIFIED,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.ARTIST
        )
        runCatching {
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection,
                null,
                null,
                "${MediaStore.Audio.Media.DATE_MODIFIED} DESC"
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
                val dataCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
                val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_MODIFIED)
                val durCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val artistCol = cursor.getColumnIndex(MediaStore.Audio.Media.ARTIST)
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val path = cursor.getString(dataCol) ?: continue
                    if (com.example.data.filemanager.TrashVaultPolicy.isTrashPath(path)) continue
                    val folderPath = path.substringBeforeLast('/', "")
                    val name = cursor.getString(nameCol) ?: path.substringAfterLast('/')
                    val uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id).toString()
                    val artist = if (artistCol >= 0) cursor.getString(artistCol).orEmpty() else ""
                    results.add(
                        MediaEntry(
                            id = id,
                            name = name,
                            path = path,
                            contentUri = uri,
                            size = cursor.getLong(sizeCol).coerceAtLeast(0L),
                            dateModified = cursor.getLong(dateCol) * 1000L,
                            durationMs = cursor.getLong(durCol),
                            folderPath = folderPath,
                            artist = artist.takeIf { it != "<unknown>" }.orEmpty()
                        )
                    )
                }
            }
        }
        return results
    }

    private fun queryFilesByExtensionMediaStore(extensions: Set<String>): List<File> {
        val results = mutableListOf<File>()
        val uri = MediaStore.Files.getContentUri("external")
        val projection = arrayOf(MediaStore.Files.FileColumns.DATA)
        val (sel, args) = MediaStoreQueryBuilder.buildExtensionAndMimeSelection(extensions)
        runCatching {
            context.contentResolver.query(
                uri,
                projection,
                sel,
                args.takeIf { it.isNotEmpty() }?.toTypedArray(),
                "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC"
            )?.use { cursor ->
                val dataCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATA)
                while (cursor.moveToNext() && results.size < 3000) {
                    val path = cursor.getString(dataCol) ?: continue
                    if (com.example.data.filemanager.TrashVaultPolicy.isTrashPath(path)) continue
                    val ext = path.substringAfterLast('.', "").lowercase()
                    if (ext in extensions) {
                        results.add(File(path))
                    }
                }
            }
        }
        return results
    }

    private fun scanExtensionFiles(extensions: Set<String>): List<File> {
        val found = LinkedHashMap<String, File>()
        val roots = listOfNotNull(
            rootStorageDir.takeIf { it.exists() },
            File(context.filesDir, "imported").takeIf { it.exists() },
            File(rootStorageDir, com.example.core.io.EditCopyStorage.ROOT_FOLDER_NAME).takeIf { it.exists() }
        )
        for (root in roots) {
            runCatching {
                root.walkTopDown()
                    .maxDepth(6)
                    .onEnter { dir ->
                        val n = dir.name
                        !n.startsWith(".") &&
                            !n.equals("Android", ignoreCase = true) &&
                            !n.contains("cache", ignoreCase = true) &&
                            !com.example.data.filemanager.TrashVaultPolicy.isTrashPath(dir.absolutePath)
                    }
                    .filter { it.isFile && it.extension.lowercase() in extensions }
                    .take(2500)
                    .forEach { file ->
                        found[file.absolutePath] = file
                    }
            }
        }
        return found.values.sortedByDescending { it.lastModified() }
    }

    companion object {
        private const val KEY_TRASH_MAP = com.example.data.filemanager.TrashVaultPolicy.KEY_TRASH_MAP
        private const val KEY_SAFE_MAP = "safe_origin_map"
        private const val KEY_RECENT_SEARCHES = "recent_search_queries"
        private const val KEY_DASHBOARD_SNAPSHOT = "dashboard_stats_snapshot_v1"
        private const val KEY_DASHBOARD_DIRTY = "dashboard_stats_dirty_v1"
        private const val KEY_TAGS_LIST = "file_manager_tags_v1"
        private const val KEY_TAG_ASSIGNMENTS = "file_manager_tag_assignments_v1"
        private const val KEY_FILE_SORT_OPTION = "file_manager_sort_option_v1"
        private const val KEY_SUBFOLDER_SORT_OPTION = "fm_subfolder_sort_v1"
        private const val KEY_SYSTEM_APPS_SORT_OPTION = "fm_system_apps_sort_v1"
        private const val KEY_FOLDER_GRID_VIEW = "fm_folder_grid_v1"
        private const val KEY_TAGS_SORT_OPTION = "fm_tags_sort_v1"
        private const val KEY_SAFE_SORT_OPTION = "fm_safe_sort_v1"
        private const val KEY_TRASH_SORT_OPTION = "fm_trash_sort_v1"
        private const val KEY_SORT_PREFS_VERSION = "fm_sort_prefs_version_v1"
        private const val PREFS_ALBUM_OPEN_COUNTS = "fm_album_open_counts_v1"
        private const val KEY_SEARCH_FILTERS = "fm_search_filters_v1"
        private const val KEY_3D_ANIMATIONS_ENABLED = "fm_3d_animations_enabled_v1"
        private const val KEY_APK_META_CACHE = "apk_meta_cache_v1"
        private const val MAX_APK_META_CACHE_ENTRIES = 500

        fun categorySortPrefKey(category: FileManagerCategory): String =
            "fm_category_sort_${category.name}"

        fun categoryArrivalPrefKey(category: FileManagerCategory): String =
            "fm_category_arrival_v2_${category.name}"

        fun categoryFirstSeenPrefKey(category: FileManagerCategory): String =
            "fm_category_first_seen_${category.name}"

        fun categoryFirstSeenBaselinePrefKey(category: FileManagerCategory): String =
            "fm_category_first_seen_baseline_${category.name}"

        fun categoryGridPrefKey(category: FileManagerCategory): String =
            "fm_category_grid_${category.name}"

        fun defaultCategoryIsGrid(category: FileManagerCategory): Boolean =
            category == FileManagerCategory.PHOTOS

        fun buildApkCacheKey(path: String, size: Long, lastModified: Long): String =
            "$path|$size|$lastModified"

        fun decodeApkMetaCacheJson(raw: String?): LinkedHashMap<String, CachedApkMeta> {
            val out = object : LinkedHashMap<String, CachedApkMeta>(64, 0.75f, true) {
                override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedApkMeta>?): Boolean {
                    return size > MAX_APK_META_CACHE_ENTRIES
                }
            }
            val parsed = TrashVaultPolicy.parseJsonObject(raw) ?: return out
            parsed.forEach { (key, value) ->
                val obj = value as? Map<*, *> ?: return@forEach
                val verCodeRaw = obj["versionCode"]
                val verCode = when (verCodeRaw) {
                    is Number -> verCodeRaw.toLong()
                    is String -> verCodeRaw.toLongOrNull() ?: 0L
                    else -> 0L
                }
                out[key] = CachedApkMeta(
                    packageName = (obj["packageName"] as? String).orEmpty(),
                    versionName = (obj["versionName"] as? String).orEmpty(),
                    versionCode = verCode
                )
            }
            return out
        }

        fun encodeApkMetaCacheJson(cache: Map<String, CachedApkMeta>): String {
            val sb = StringBuilder(cache.size * 112 + 4)
            sb.append('{')
            var first = true
            cache.entries.toList().takeLast(MAX_APK_META_CACHE_ENTRIES).forEach { (key, meta) ->
                if (!first) sb.append(',')
                first = false
                TrashVaultPolicy.appendJsonString(sb, key)
                sb.append(":{\"packageName\":")
                TrashVaultPolicy.appendJsonString(sb, meta.packageName)
                sb.append(",\"versionName\":")
                TrashVaultPolicy.appendJsonString(sb, meta.versionName)
                sb.append(",\"versionCode\":")
                sb.append(meta.versionCode)
                sb.append('}')
            }
            sb.append('}')
            return sb.toString()
        }

        fun resolveSortOption(raw: String?): FileSortOption {
            if (raw.isNullOrBlank()) return FileSortOption.NAME_ASC
            return FileSortOption.entries.firstOrNull { it.name == raw } ?: FileSortOption.NAME_ASC
        }

        fun resolveCategorySortOption(raw: String?): FileSortOption {
            if (raw.isNullOrBlank()) return FileSortOption.DATE_DESC
            return FileSortOption.entries.firstOrNull { it.name == raw } ?: FileSortOption.DATE_DESC
        }

        fun resolveTrashSortOption(raw: String?): TrashSortOption {
            if (raw.isNullOrBlank()) return TrashSortOption.DATE_DESC
            return TrashSortOption.entries.firstOrNull { it.name == raw } ?: TrashSortOption.DATE_DESC
        }

        fun classifyApkInstalledStatus(packageName: String?, installedPackages: Set<String>): Boolean {
            return !packageName.isNullOrBlank() && installedPackages.contains(packageName)
        }

        fun partitionApkEntries(entries: List<MediaEntry>): Pair<List<MediaEntry>, List<MediaEntry>> {
            val notInstalled = entries.filter { it.isPackageInstalled != true }
            val installed = entries.filter { it.isPackageInstalled == true }
            return notInstalled to installed
        }

        val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif")
        val VIDEO_EXTENSIONS = com.example.core.video.VideoMimePolicy.VIDEO_EXTENSIONS
        val AUDIO_EXTENSIONS = setOf("mp3", "wav", "m4a", "aac", "flac", "ogg", "opus", "wma")
        val DOCUMENT_EXTENSIONS = setOf(
            "pdf", "doc", "docx", "docm", "dotx", "dotm",
            "xls", "xlsx", "xlsm", "csv", "tsv",
            "ppt", "pptx", "odp", "odt", "ods",
            "txt", "md", "markdown", "rtf", "epub", "log",
            "json", "xml", "html", "htm"
        )
        val APK_EXTENSIONS = setOf("apk", "aab", "apks", "xapk")
        val ARCHIVE_EXTENSIONS = setOf("zip", "rar", "7z", "tar", "gz", "bz2", "xz", "cbz", "jar")

        fun matchesSearchType(file: File, filter: SearchTypeFilter): Boolean {
            val ext = file.extension.lowercase()
            return when (filter) {
                SearchTypeFilter.ALL -> true
                SearchTypeFilter.FOLDERS -> file.isDirectory
                SearchTypeFilter.IMAGES -> file.isFile && ext in IMAGE_EXTENSIONS
                SearchTypeFilter.VIDEOS -> file.isFile && ext in VIDEO_EXTENSIONS
                SearchTypeFilter.AUDIO -> file.isFile && ext in AUDIO_EXTENSIONS
                SearchTypeFilter.DOCUMENTS -> file.isFile && ext in DOCUMENT_EXTENSIONS
                SearchTypeFilter.APKS -> file.isFile && ext in APK_EXTENSIONS
                SearchTypeFilter.ARCHIVES -> file.isFile && ext in ARCHIVE_EXTENSIONS
            }
        }

        fun sortFileList(files: List<File>, sort: FileSortOption): List<File> {
            val comparator = when (sort) {
                FileSortOption.NAME_ASC -> compareBy<File>({ !it.isDirectory }, { it.name.lowercase() })
                FileSortOption.DATE_DESC -> compareBy<File>({ !it.isDirectory }, { -it.lastModified() }, { it.name.lowercase() })
                FileSortOption.DATE_ASC -> compareBy<File>({ !it.isDirectory }, { it.lastModified() }, { it.name.lowercase() })
                FileSortOption.SIZE_DESC -> compareBy<File>({ !it.isDirectory }, { -it.length() }, { it.name.lowercase() })
                FileSortOption.TYPE -> compareBy<File>({ !it.isDirectory }, { it.extension.lowercase() }, { it.name.lowercase() })
                FileSortOption.FILENAME_MIXED -> Comparator<File> { a, b ->
                    when {
                        a.isDirectory && !b.isDirectory -> -1
                        !a.isDirectory && b.isDirectory -> 1
                        a.isDirectory && b.isDirectory -> a.name.lowercase().compareTo(b.name.lowercase())
                        else -> b.lastModified().compareTo(a.lastModified()).takeIf { it != 0 }
                            ?: a.name.lowercase().compareTo(b.name.lowercase())
                    }
                }
            }
            return files.sortedWith(comparator)
        }

        fun sortTrashEntries(entries: List<TrashItemEntry>, sort: TrashSortOption): List<TrashItemEntry> {
            val comparator = when (sort) {
                TrashSortOption.DATE_DESC -> compareBy<TrashItemEntry>(
                    { !it.file.isDirectory },
                    { -it.file.lastModified() },
                    { it.file.name.lowercase() }
                )
                TrashSortOption.DATE_ASC -> compareBy<TrashItemEntry>(
                    { !it.file.isDirectory },
                    { it.file.lastModified() },
                    { it.file.name.lowercase() }
                )
                TrashSortOption.TIME_TO_DELETION -> compareBy<TrashItemEntry>(
                    { it.trashedAtMs },
                    { !it.file.isDirectory },
                    { it.file.name.lowercase() }
                )
                TrashSortOption.NAME_ASC -> compareBy<TrashItemEntry>(
                    { !it.file.isDirectory },
                    { it.file.name.lowercase() }
                )
                TrashSortOption.SIZE_DESC -> compareBy<TrashItemEntry>(
                    { !it.file.isDirectory },
                    { -it.file.length() },
                    { it.file.name.lowercase() }
                )
            }
            return entries.sortedWith(comparator)
        }

        fun sortPhotoAlbums(albums: List<PhotoAlbum>, sort: FileSortOption): List<PhotoAlbum> {
            val comparator = when (sort) {
                FileSortOption.NAME_ASC, FileSortOption.FILENAME_MIXED ->
                    compareBy<PhotoAlbum>({ it.name.lowercase() }, { -it.latestModified })
                FileSortOption.DATE_DESC -> compareByDescending<PhotoAlbum> { it.latestModified }
                    .thenByDescending { it.count }
                    .thenBy { it.name.lowercase() }
                FileSortOption.DATE_ASC -> compareBy<PhotoAlbum> { it.latestModified }
                    .thenBy { it.name.lowercase() }
                FileSortOption.SIZE_DESC -> compareByDescending<PhotoAlbum> { it.count }
                    .thenByDescending { it.latestModified }
                    .thenBy { it.name.lowercase() }
                FileSortOption.TYPE -> compareBy<PhotoAlbum>({ it.name.lowercase() }, { -it.latestModified })
            }
            return albums.sortedWith(comparator)
        }

        fun groupPhotosIntoAlbums(photos: List<MediaEntry>): List<PhotoAlbum> {
            val grouped = LinkedHashMap<String, MutableList<MediaEntry>>()
            for (photo in photos) {
                val folderKey = photo.folderPath.ifBlank { photo.albumName.ifBlank { "Pictures" } }
                grouped.getOrPut(folderKey) { mutableListOf() }.add(photo)
            }
            return grouped.entries.map { (folderKey, items) ->
                val sortedItems = items.sortedByDescending { it.dateModified }
                val first = sortedItems.first()
                val albumTitle = first.albumName.ifBlank { File(folderKey).name.ifBlank { "Photos" } }
                PhotoAlbum(
                    id = folderKey,
                    name = albumTitle,
                    folderPath = folderKey,
                    coverPath = first.path,
                    coverUri = first.contentUri,
                    count = sortedItems.size,
                    latestModified = first.dateModified
                )
            }.sortedWith(compareByDescending<PhotoAlbum> { it.latestModified }.thenByDescending { it.count })
        }
    }
}
