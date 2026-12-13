package com.example.data.filemanager

import android.content.Context
import android.os.Build
import android.provider.MediaStore
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import com.example.core.filemanager.FileManagerRepository
import com.example.data.AppDatabase
import com.example.domain.filemanager.CleanCandidateItem
import com.example.domain.filemanager.CleanCategorySummary
import com.example.domain.filemanager.CleanCategoryType
import com.example.domain.filemanager.CleanDetailSort
import com.example.domain.filemanager.CleanEngineUiState
import com.example.domain.filemanager.CleanHeroState
import com.example.domain.filemanager.CleanScanRules
import com.example.domain.filemanager.DuplicateGroup
import com.example.domain.filemanager.DuplicateKeepRule
import com.example.domain.filemanager.JunkGroupType
import com.example.domain.filemanager.LargeFileTypeFilter
import com.example.ui.filemanager.MediaEntry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files
import java.security.MessageDigest
import java.util.Locale

@OptIn(ExperimentalCoroutinesApi::class)
class CleanScanEngine(
    private val context: Context,
    private val repository: FileManagerRepository
) {
    private val appContext = context.applicationContext ?: context
    private val cleanDao = AppDatabase.getDatabase(appContext).cleanDao()
    private val scanDispatcher = Dispatchers.IO.limitedParallelism(2)
    private val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _uiState = MutableStateFlow(CleanEngineUiState())
    val uiState: StateFlow<CleanEngineUiState> = _uiState.asStateFlow()

    @Volatile
    private var activeScanJob: Job? = null

    @Volatile
    private var hasHydratedFromRoom = false

    @Volatile
    private var lastEmitMs = 0L

    private var workingState = CleanEngineUiState()

    suspend fun hydrateAndAutoScanIfNeeded(force: Boolean = false) {
        hydrateFromRoom()
        val now = System.currentTimeMillis()
        val staleByTime = workingState.lastScanCompletedAtMs <= 0L ||
            (now - workingState.lastScanCompletedAtMs) >= CleanScanRules.ONE_DAY_MS
        val currentGen = readExternalMediaStoreGeneration()
        val cachedGen = cleanDao.getMeta(META_LAST_MEDIA_GEN)?.valueText?.toLongOrNull() ?: -1L
        val genChanged = currentGen > 0L && cachedGen != currentGen
        if (force || staleByTime || genChanged) {
            startScan()
        }
    }

    suspend fun hydrateFromRoom() {
        if (hasHydratedFromRoom) return
        withContext(Dispatchers.IO) {
            if (hasHydratedFromRoom) return@withContext
            val metaMap = cleanDao.getAllMeta().associateBy { it.metaKey }
            val ignored = cleanDao.getAllIgnoredPaths().map { it.path }.toSet()
            val stageCaches = cleanDao.getAllStageCaches().associateBy { it.categoryName }

            val thresholdMb = metaMap[META_LARGE_THRESHOLD_MB]?.valueText?.toIntOrNull() ?: 50
            val largeFilter = metaMap[META_LARGE_TYPE_FILTER]?.valueText?.let { raw ->
                LargeFileTypeFilter.entries.firstOrNull { it.name == raw }
            } ?: LargeFileTypeFilter.ALL
            val oldDays = metaMap[META_OLD_DOWNLOADS_DAYS]?.valueText?.toIntOrNull() ?: 90
            val mediaDays = metaMap[META_MEDIA_CLEANUP_DAYS]?.valueText?.toIntOrNull() ?: 30
            val keepRule = metaMap[META_DUP_KEEP_RULE]?.valueText?.let { raw ->
                DuplicateKeepRule.entries.firstOrNull { it.name == raw }
            } ?: DuplicateKeepRule.OLDEST
            val keepFolder = metaMap[META_DUP_KEEP_FOLDER]?.valueText.orEmpty()
            val lastScanMs = metaMap[META_LAST_SCAN_MS]?.valueText?.toLongOrNull() ?: 0L
            val lastFreedBytes = metaMap[META_LAST_FREED_BYTES]?.valueText?.toLongOrNull() ?: 0L
            val lastFreedAtMs = metaMap[META_LAST_FREED_AT_MS]?.valueText?.toLongOrNull() ?: 0L

            val dupGroups = stageCaches[CleanCategoryType.DUPLICATES.name]
                ?.let { decodeDuplicateGroups(it.payloadJson, ignored, keepRule, keepFolder) }
                ?: emptyList()
            val junkItems = stageCaches[CleanCategoryType.JUNK_AND_EMPTY.name]
                ?.let { decodeCandidateItems(it.payloadJson, CleanCategoryType.JUNK_AND_EMPTY, ignored) }
                ?: emptyList()
            val oldDownloadItems = stageCaches[CleanCategoryType.OLD_DOWNLOADS.name]
                ?.let { decodeCandidateItems(it.payloadJson, CleanCategoryType.OLD_DOWNLOADS, ignored) }
                ?: emptyList()
            val apkItems = stageCaches[CleanCategoryType.INSTALLED_APKS.name]
                ?.let { decodeCandidateItems(it.payloadJson, CleanCategoryType.INSTALLED_APKS, ignored) }
                ?: emptyList()
            val mediaItems = stageCaches[CleanCategoryType.SCREENSHOTS_AND_WHATSAPP.name]
                ?.let { decodeCandidateItems(it.payloadJson, CleanCategoryType.SCREENSHOTS_AND_WHATSAPP, ignored) }
                ?: emptyList()

            val largeEntity = stageCaches[CleanCategoryType.LARGE_FILES.name]
            val summaries = EnumMapLike.buildSummaries(
                largeCount = largeEntity?.itemCount ?: 0,
                largeBytes = largeEntity?.totalBytes ?: 0L,
                largeScanned = largeEntity != null,
                dupGroups = dupGroups,
                dupScanned = stageCaches.containsKey(CleanCategoryType.DUPLICATES.name),
                junkItems = junkItems,
                junkScanned = stageCaches.containsKey(CleanCategoryType.JUNK_AND_EMPTY.name),
                oldDownloads = oldDownloadItems,
                oldDownloadsScanned = stageCaches.containsKey(CleanCategoryType.OLD_DOWNLOADS.name),
                apkItems = apkItems,
                apkScanned = stageCaches.containsKey(CleanCategoryType.INSTALLED_APKS.name),
                mediaItems = mediaItems,
                mediaScanned = stageCaches.containsKey(CleanCategoryType.SCREENSHOTS_AND_WHATSAPP.name),
                activeStages = emptySet(),
                fromCache = true
            )

            val hasAnyScan = stageCaches.isNotEmpty()
            val totalCleanable = summaries.values.sumOf { it.totalBytes }
            val hero = when {
                !hasAnyScan -> CleanHeroState.IDLE
                totalCleanable == 0L && summaries.values.sumOf { it.itemCount } == 0 -> CleanHeroState.ALL_CLEAN
                else -> CleanHeroState.RESULTS
            }

            workingState = CleanEngineUiState(
                heroState = hero,
                activeStages = emptySet(),
                completedStages = stageCaches.keys.mapNotNull { key ->
                    CleanCategoryType.entries.firstOrNull { it.name == key }
                }.toSet(),
                scanProgressFraction = if (hasAnyScan) 1f else 0f,
                lastScanCompletedAtMs = lastScanMs,
                lastFreedBytes = lastFreedBytes,
                lastFreedAtMs = lastFreedAtMs,
                largeThresholdMb = thresholdMb,
                largeTypeFilter = largeFilter,
                oldDownloadsDays = oldDays,
                mediaCleanupDays = mediaDays,
                duplicateKeepRule = keepRule,
                duplicateKeepFolderPath = keepFolder,
                ignoredPaths = ignored,
                summaries = summaries,
                duplicateGroups = dupGroups,
                junkItems = junkItems,
                oldDownloadItems = oldDownloadItems,
                installedApkItems = apkItems,
                screenshotWhatsappItems = mediaItems,
                hasMoreLargeFiles = (largeEntity?.itemCount ?: 0) > 0
            )
            emitState(force = true)
            hasHydratedFromRoom = true
        }
    }

    fun startScan() {
        if (activeScanJob?.isActive == true) return
        activeScanJob = engineScope.launch(scanDispatcher) {
            hydrateFromRoom()
            val allStages = CleanCategoryType.entries.toSet()
            val completed = LinkedHashSet<CleanCategoryType>()
            workingState = workingState.copy(
                heroState = CleanHeroState.SCANNING,
                activeStages = allStages,
                completedStages = emptySet(),
                scanProgressFraction = 0.05f,
                scanError = null,
                summaries = workingState.summaries.mapValues { (cat, s) ->
                    s.copy(isScanning = true)
                }
            )
            emitState(force = true)

            try {
                // Stage 1: Large files summary
                ensureActive()
                val largeSummary = scanLargeFilesStage()
                completed.add(CleanCategoryType.LARGE_FILES)
                updateStageCompletion(
                    stage = CleanCategoryType.LARGE_FILES,
                    completed = completed,
                    largeCount = largeSummary.count,
                    largeBytes = largeSummary.totalBytes
                )

                // Stage 2: Junk & empty folders (shared FS walk)
                ensureActive()
                val fsWalkSnapshot = scanFilesystemOnceForJunkAndDupCandidates()
                completed.add(CleanCategoryType.JUNK_AND_EMPTY)
                persistStageItems(CleanCategoryType.JUNK_AND_EMPTY, fsWalkSnapshot.junkItems)
                workingState = workingState.copy(junkItems = fsWalkSnapshot.junkItems)
                updateStageCompletion(CleanCategoryType.JUNK_AND_EMPTY, completed)

                // Stage 3: Old downloads
                ensureActive()
                val oldDownloads = scanOldDownloadsStage(workingState.oldDownloadsDays)
                completed.add(CleanCategoryType.OLD_DOWNLOADS)
                persistStageItems(CleanCategoryType.OLD_DOWNLOADS, oldDownloads)
                workingState = workingState.copy(oldDownloadItems = oldDownloads)
                updateStageCompletion(CleanCategoryType.OLD_DOWNLOADS, completed)

                // Stage 4: Installed APKs
                ensureActive()
                val apks = repository.findInstalledCleanApkCandidates()
                    .filterNot { it.path in workingState.ignoredPaths }
                completed.add(CleanCategoryType.INSTALLED_APKS)
                persistStageItems(CleanCategoryType.INSTALLED_APKS, apks)
                workingState = workingState.copy(installedApkItems = apks)
                updateStageCompletion(CleanCategoryType.INSTALLED_APKS, completed)

                // Stage 5: Screenshots & WhatsApp media
                ensureActive()
                val media = scanScreenshotsAndWhatsAppStage(workingState.mediaCleanupDays)
                completed.add(CleanCategoryType.SCREENSHOTS_AND_WHATSAPP)
                persistStageItems(CleanCategoryType.SCREENSHOTS_AND_WHATSAPP, media)
                workingState = workingState.copy(screenshotWhatsappItems = media)
                updateStageCompletion(CleanCategoryType.SCREENSHOTS_AND_WHATSAPP, completed)

                // Stage 6: 3-stage Duplicates (Size -> QuickHash -> SHA-256 with Room hash cache)
                ensureActive()
                val dupGroups = scanDuplicatesStage(fsWalkSnapshot.duplicateCandidates)
                completed.add(CleanCategoryType.DUPLICATES)
                persistDuplicateGroups(dupGroups)
                workingState = workingState.copy(duplicateGroups = dupGroups)
                updateStageCompletion(CleanCategoryType.DUPLICATES, completed)

                val now = System.currentTimeMillis()
                val gen = readExternalMediaStoreGeneration()
                cleanDao.upsertMeta(CleanMetaEntity(META_LAST_SCAN_MS, now.toString(), now))
                cleanDao.upsertMeta(CleanMetaEntity(META_LAST_MEDIA_GEN, gen.toString(), now))
                cleanDao.pruneOldDuplicateHashes(now - 30L * CleanScanRules.ONE_DAY_MS)

                val finalSummaries = rebuildSummaries(
                    state = workingState,
                    activeStages = emptySet(),
                    fromCache = false
                )
                val anyCleanable = finalSummaries.values.sumOf { it.itemCount } > 0
                workingState = workingState.copy(
                    heroState = if (anyCleanable) CleanHeroState.RESULTS else CleanHeroState.ALL_CLEAN,
                    activeStages = emptySet(),
                    completedStages = completed.toSet(),
                    scanProgressFraction = 1f,
                    lastScanCompletedAtMs = now,
                    scanError = null,
                    summaries = finalSummaries
                )
                emitState(force = true)
            } catch (_: kotlinx.coroutines.CancellationException) {
                val resetSummaries = rebuildSummaries(
                    state = workingState,
                    activeStages = emptySet(),
                    fromCache = true
                )
                val anyItems = resetSummaries.values.sumOf { it.itemCount } > 0
                workingState = workingState.copy(
                    heroState = when {
                        workingState.lastScanCompletedAtMs <= 0L && !anyItems -> CleanHeroState.IDLE
                        anyItems -> CleanHeroState.RESULTS
                        else -> CleanHeroState.ALL_CLEAN
                    },
                    activeStages = emptySet(),
                    summaries = resetSummaries
                )
                emitState(force = true)
            } catch (t: Throwable) {
                val resetSummaries = rebuildSummaries(
                    state = workingState,
                    activeStages = emptySet(),
                    fromCache = true
                )
                val anyItems = resetSummaries.values.sumOf { it.itemCount } > 0
                workingState = workingState.copy(
                    heroState = when {
                        workingState.lastScanCompletedAtMs <= 0L && !anyItems -> CleanHeroState.IDLE
                        anyItems -> CleanHeroState.RESULTS
                        else -> CleanHeroState.ALL_CLEAN
                    },
                    activeStages = emptySet(),
                    scanError = t.message?.takeIf { it.isNotBlank() } ?: "Unable to scan storage",
                    summaries = resetSummaries
                )
                emitState(force = true)
            }
        }
    }

    fun cancelScan() {
        activeScanJob?.cancel()
        activeScanJob = null
    }

    fun createLargeFilesPager(sortOption: CleanDetailSort): Flow<PagingData<MediaEntry>> {
        val st = _uiState.value
        val fallbackProvider: suspend () -> List<MediaEntry> = {
            val largeRoots = getScanRoots()
            val list = ArrayList<MediaEntry>()
            val seen = HashSet<String>()
            val thrBytes = st.largeThresholdMb.toLong().coerceAtLeast(1L) * 1024L * 1024L
            for (root in largeRoots) {
                runCatching {
                    root.walkTopDown()
                        .maxDepth(8)
                        .onEnter { d ->
                            !CleanScanRules.isProtectedPath(d.absolutePath, false, repository.privateSafeDir.absolutePath)
                        }
                        .filter { it.isFile && it.length() >= thrBytes }
                        .forEach { f ->
                            val canon = runCatching { f.canonicalPath }.getOrElse { f.absolutePath }
                            if (seen.add(canon)) {
                                list.add(
                                    MediaEntry(
                                        id = canon.hashCode().toLong() and 0x7FFFFFFFL,
                                        name = f.name,
                                        path = f.absolutePath,
                                        contentUri = null,
                                        size = f.length().coerceAtLeast(0L),
                                        dateModified = f.lastModified(),
                                        folderPath = f.parentFile?.absolutePath.orEmpty()
                                    )
                                )
                            }
                        }
                }
            }
            list
        }
        return Pager(
            config = PagingConfig(
                pageSize = MediaStoreQueryBuilder.DEFAULT_PAGE_SIZE,
                initialLoadSize = MediaStoreQueryBuilder.DEFAULT_PAGE_SIZE,
                enablePlaceholders = false
            ),
            pagingSourceFactory = {
                LargeFilesPagingSource(
                    context = appContext,
                    thresholdMb = st.largeThresholdMb,
                    typeFilter = st.largeTypeFilter,
                    sortOption = sortOption,
                    ignoredPaths = st.ignoredPaths,
                    privateSafeDirPath = repository.privateSafeDir.absolutePath,
                    fallbackProvider = fallbackProvider
                )
            }
        ).flow
    }

    suspend fun getAllLargeFilePathsForSelection(): List<String> = withContext(scanDispatcher) {
        val st = workingState
        LargeFilesPagingSource.scanLargeFilesSummary(
            context = appContext,
            thresholdMb = st.largeThresholdMb,
            typeFilter = st.largeTypeFilter,
            ignoredPaths = st.ignoredPaths,
            privateSafeDirPath = repository.privateSafeDir.absolutePath,
            mountedRoots = getScanRoots(),
            collectPaths = true
        ).allPaths
    }

    suspend fun updateLargeFileFilters(thresholdMb: Int, typeFilter: LargeFileTypeFilter) {
        withContext(scanDispatcher) {
            val now = System.currentTimeMillis()
            cleanDao.upsertMeta(CleanMetaEntity(META_LARGE_THRESHOLD_MB, thresholdMb.toString(), now))
            cleanDao.upsertMeta(CleanMetaEntity(META_LARGE_TYPE_FILTER, typeFilter.name, now))
            workingState = workingState.copy(
                largeThresholdMb = thresholdMb,
                largeTypeFilter = typeFilter
            )
            val summary = scanLargeFilesStage()
            val nextSummaries = workingState.summaries.toMutableMap()
            nextSummaries[CleanCategoryType.LARGE_FILES] = CleanCategorySummary(
                category = CleanCategoryType.LARGE_FILES,
                itemCount = summary.count,
                totalBytes = summary.totalBytes,
                isScanning = false,
                hasScannedOnce = true,
                fromCache = false
            )
            workingState = workingState.copy(
                summaries = nextSummaries,
                hasMoreLargeFiles = summary.count > 0
            )
            emitState(force = true)
        }
    }

    suspend fun updateOldDownloadsDays(days: Int) {
        withContext(scanDispatcher) {
            val now = System.currentTimeMillis()
            cleanDao.upsertMeta(CleanMetaEntity(META_OLD_DOWNLOADS_DAYS, days.toString(), now))
            val items = scanOldDownloadsStage(days)
            persistStageItems(CleanCategoryType.OLD_DOWNLOADS, items)
            workingState = workingState.copy(
                oldDownloadsDays = days,
                oldDownloadItems = items
            )
            refreshSummariesAndHero(fromCache = false)
        }
    }

    suspend fun updateMediaCleanupDays(days: Int) {
        withContext(scanDispatcher) {
            val now = System.currentTimeMillis()
            cleanDao.upsertMeta(CleanMetaEntity(META_MEDIA_CLEANUP_DAYS, days.toString(), now))
            val items = scanScreenshotsAndWhatsAppStage(days)
            persistStageItems(CleanCategoryType.SCREENSHOTS_AND_WHATSAPP, items)
            workingState = workingState.copy(
                mediaCleanupDays = days,
                screenshotWhatsappItems = items
            )
            refreshSummariesAndHero(fromCache = false)
        }
    }

    suspend fun updateDuplicateKeepRule(rule: DuplicateKeepRule, folderPath: String = workingState.duplicateKeepFolderPath) {
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            cleanDao.upsertMeta(CleanMetaEntity(META_DUP_KEEP_RULE, rule.name, now))
            cleanDao.upsertMeta(CleanMetaEntity(META_DUP_KEEP_FOLDER, folderPath, now))
            val updatedGroups = workingState.duplicateGroups.map { group ->
                CleanScanRules.applyKeepRuleToGroup(group, rule, folderPath)
            }
            workingState = workingState.copy(
                duplicateKeepRule = rule,
                duplicateKeepFolderPath = folderPath,
                duplicateGroups = updatedGroups
            )
            persistDuplicateGroups(updatedGroups)
            refreshSummariesAndHero(fromCache = false)
        }
    }

    suspend fun ignorePath(path: String, category: CleanCategoryType) {
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            cleanDao.insertIgnoredPath(
                CleanIgnorePathEntity(
                    path = path,
                    categoryName = category.name,
                    ignoredAtMs = now
                )
            )
            val nextIgnored = workingState.ignoredPaths + path
            removePathsFromWorkingLists(setOf(path), nextIgnored)
            refreshSummariesAndHero(fromCache = workingState.activeStages.isEmpty())
            if (category == CleanCategoryType.LARGE_FILES) {
                val summary = scanLargeFilesStage()
                val nextSummaries = workingState.summaries.toMutableMap()
                nextSummaries[CleanCategoryType.LARGE_FILES] = CleanCategorySummary(
                    category = CleanCategoryType.LARGE_FILES,
                    itemCount = summary.count,
                    totalBytes = summary.totalBytes,
                    isScanning = false,
                    hasScannedOnce = true,
                    fromCache = false
                )
                workingState = workingState.copy(summaries = nextSummaries)
                emitState(force = true)
            }
        }
    }

    suspend fun recordItemsMovedToTrash(removedPaths: Collection<String>, freedBytes: Long) {
        withContext(Dispatchers.IO) {
            if (removedPaths.isEmpty()) return@withContext
            val now = System.currentTimeMillis()
            val pathSet = removedPaths.toSet()
            cleanDao.upsertMeta(CleanMetaEntity(META_LAST_FREED_BYTES, freedBytes.coerceAtLeast(0L).toString(), now))
            cleanDao.upsertMeta(CleanMetaEntity(META_LAST_FREED_AT_MS, now.toString(), now))

            removePathsFromWorkingLists(pathSet, workingState.ignoredPaths)
            val largeSummary = scanLargeFilesStage()
            val nextSummaries = rebuildSummaries(
                state = workingState,
                activeStages = workingState.activeStages,
                fromCache = false,
                overrideLarge = largeSummary.count to largeSummary.totalBytes
            )
            val totalItems = nextSummaries.values.sumOf { it.itemCount }
            workingState = workingState.copy(
                lastFreedBytes = freedBytes.coerceAtLeast(0L),
                lastFreedAtMs = now,
                summaries = nextSummaries,
                heroState = when {
                    workingState.activeStages.isNotEmpty() -> CleanHeroState.SCANNING
                    totalItems == 0 -> CleanHeroState.ALL_CLEAN
                    else -> CleanHeroState.RESULTS
                }
            )
            persistStageItems(CleanCategoryType.JUNK_AND_EMPTY, workingState.junkItems)
            persistStageItems(CleanCategoryType.OLD_DOWNLOADS, workingState.oldDownloadItems)
            persistStageItems(CleanCategoryType.INSTALLED_APKS, workingState.installedApkItems)
            persistStageItems(CleanCategoryType.SCREENSHOTS_AND_WHATSAPP, workingState.screenshotWhatsappItems)
            persistDuplicateGroups(workingState.duplicateGroups)
            emitState(force = true)
        }
    }

    fun clearResources() {
        activeScanJob?.cancel()
        engineScope.cancel()
    }

    private suspend fun removePathsFromWorkingLists(pathSet: Set<String>, ignored: Set<String>) {
        val nextJunk = workingState.junkItems.filterNot { it.path in pathSet || it.path in ignored }
        val nextDownloads = workingState.oldDownloadItems.filterNot { it.path in pathSet || it.path in ignored }
        val nextApks = workingState.installedApkItems.filterNot { it.path in pathSet || it.path in ignored }
        val nextMedia = workingState.screenshotWhatsappItems.filterNot { it.path in pathSet || it.path in ignored }
        val nextGroups = workingState.duplicateGroups.mapNotNull { group ->
            val keptItems = group.items.filterNot { it.path in pathSet || it.path in ignored }
            if (keptItems.size <= 1) null
            else CleanScanRules.applyKeepRuleToGroup(
                group.copy(items = keptItems),
                workingState.duplicateKeepRule,
                workingState.duplicateKeepFolderPath
            )
        }
        workingState = workingState.copy(
            ignoredPaths = ignored,
            junkItems = nextJunk,
            oldDownloadItems = nextDownloads,
            installedApkItems = nextApks,
            screenshotWhatsappItems = nextMedia,
            duplicateGroups = nextGroups
        )
    }

    private suspend fun refreshSummariesAndHero(fromCache: Boolean) {
        val summaries = rebuildSummaries(workingState, workingState.activeStages, fromCache = fromCache)
        val totalItems = summaries.values.sumOf { it.itemCount }
        workingState = workingState.copy(
            summaries = summaries,
            heroState = when {
                workingState.activeStages.isNotEmpty() -> CleanHeroState.SCANNING
                totalItems == 0 -> CleanHeroState.ALL_CLEAN
                else -> CleanHeroState.RESULTS
            }
        )
        emitState(force = true)
    }

    private suspend fun updateStageCompletion(
        stage: CleanCategoryType,
        completed: Set<CleanCategoryType>,
        largeCount: Int? = null,
        largeBytes: Long? = null
    ) {
        val nextActive = workingState.activeStages - stage
        val overrideLarge = if (largeCount != null && largeBytes != null) largeCount to largeBytes else null
        val summaries = rebuildSummaries(
            state = workingState,
            activeStages = nextActive,
            fromCache = false,
            overrideLarge = overrideLarge
        )
        val fraction = (completed.size.toFloat() / CleanCategoryType.entries.size.toFloat()).coerceIn(0.05f, 1f)
        workingState = workingState.copy(
            activeStages = nextActive,
            completedStages = completed.toSet(),
            scanProgressFraction = fraction,
            summaries = summaries,
            hasMoreLargeFiles = (summaries[CleanCategoryType.LARGE_FILES]?.itemCount ?: 0) > 0
        )
        emitState(force = false)
    }

    private suspend fun scanLargeFilesStage(): LargeFilesPagingSource.Companion.LargeFilesSummaryResult {
        val summary = LargeFilesPagingSource.scanLargeFilesSummary(
            context = appContext,
            thresholdMb = workingState.largeThresholdMb,
            typeFilter = workingState.largeTypeFilter,
            ignoredPaths = workingState.ignoredPaths,
            privateSafeDirPath = repository.privateSafeDir.absolutePath,
            mountedRoots = getScanRoots(),
            collectPaths = false
        )
        val gen = readExternalMediaStoreGeneration()
        val now = System.currentTimeMillis()
        cleanDao.upsertStageCache(
            CleanScanStageCacheEntity(
                categoryName = CleanCategoryType.LARGE_FILES.name,
                payloadJson = "{}",
                itemCount = summary.count,
                totalBytes = summary.totalBytes,
                updatedAtMs = now,
                mediaStoreGeneration = gen
            )
        )
        return summary
    }

    private data class FsWalkSnapshot(
        val junkItems: List<CleanCandidateItem>,
        val duplicateCandidates: List<File>
    )

    private suspend fun scanFilesystemOnceForJunkAndDupCandidates(): FsWalkSnapshot {
        val ctx = currentCoroutineContext()
        val nowMs = System.currentTimeMillis()
        val privateDir = repository.privateSafeDir.absolutePath
        val ignored = workingState.ignoredPaths
        val junkOut = ArrayList<CleanCandidateItem>(64)
        val dupCandidates = ArrayList<File>(512)
        val seenCanonical = HashSet<String>(1024)
        val visitedDirs = HashSet<String>(512)
        val emptyDirStack = ArrayList<File>(256)
        var ops = 0

        fun visitDirectory(dir: File, depth: Int) {
            ctx.ensureActive()
            if (depth > 8) return
            val path = dir.absolutePath
            if (CleanScanRules.isProtectedPath(path, allowThumbnailsDir = true, privateSafeDirPath = privateDir)) {
                return
            }
            if (isSymlinkOrVisited(dir, visitedDirs)) return

            val children = dir.listFiles() ?: return
            var nonIgnoredCount = 0
            for (child in children) {
                ops++
                if (ops % 250 == 0) {
                    ctx.ensureActive()
                }
                if (child.isDirectory) {
                    if (!CleanScanRules.isProtectedPath(child.absolutePath, allowThumbnailsDir = true, privateSafeDirPath = privateDir)) {
                        nonIgnoredCount++
                        visitDirectory(child, depth + 1)
                    } else {
                        nonIgnoredCount++
                    }
                } else {
                    nonIgnoredCount++
                    val canon = runCatching { child.canonicalPath }.getOrElse { child.absolutePath }
                    if (!seenCanonical.add(canon)) continue
                    if (child.absolutePath in ignored) continue
                    if (CleanScanRules.isProtectedPath(child.absolutePath, allowThumbnailsDir = true, privateSafeDirPath = privateDir)) {
                        continue
                    }
                    val size = child.length().coerceAtLeast(0L)
                    val mod = child.lastModified()
                    val junkType = CleanScanRules.classifyJunkFile(
                        path = child.absolutePath,
                        fileName = child.name,
                        isDirectory = false,
                        isEmptyDirectory = false,
                        sizeBytes = size,
                        lastModifiedMs = mod,
                        nowMs = nowMs
                    )
                    if (junkType != null) {
                        junkOut.add(
                            CleanCandidateItem(
                                name = child.name,
                                path = child.absolutePath,
                                sizeBytes = size,
                                lastModifiedMs = mod,
                                isDirectory = false,
                                category = CleanCategoryType.JUNK_AND_EMPTY,
                                junkGroup = junkType,
                                extraLabel = junkType.title
                            )
                        )
                    }
                    if (!CleanScanRules.isInsideThumbnailsDir(child.absolutePath) &&
                        size >= CleanScanRules.MIN_DUPLICATE_BYTES
                    ) {
                        dupCandidates.add(child)
                    }
                }
            }

            if (nonIgnoredCount == 0 && depth >= 1 && dir.absolutePath !in ignored) {
                emptyDirStack.add(dir)
            }
        }

        for (root in getScanRoots()) {
            ctx.ensureActive()
            if (!root.exists() || !root.isDirectory) continue
            visitDirectory(root, 0)
            yield()
        }

        for (emptyDir in emptyDirStack) {
            ctx.ensureActive()
            val mod = emptyDir.lastModified()
            val junkType = CleanScanRules.classifyJunkFile(
                path = emptyDir.absolutePath,
                fileName = emptyDir.name,
                isDirectory = true,
                isEmptyDirectory = true,
                sizeBytes = 0L,
                lastModifiedMs = mod,
                nowMs = nowMs
            )
            if (junkType != null) {
                junkOut.add(
                    CleanCandidateItem(
                        name = emptyDir.name,
                        path = emptyDir.absolutePath,
                        sizeBytes = 0L,
                        lastModifiedMs = mod,
                        isDirectory = true,
                        category = CleanCategoryType.JUNK_AND_EMPTY,
                        junkGroup = junkType,
                        extraLabel = "Empty folder"
                    )
                )
            }
        }

        val sortedJunk = junkOut.sortedWith(
            compareBy<CleanCandidateItem> { it.junkGroup?.ordinal ?: 99 }
                .thenByDescending { it.sizeBytes }
                .thenBy { it.name.lowercase(Locale.US) }
        )
        return FsWalkSnapshot(junkItems = sortedJunk, duplicateCandidates = dupCandidates)
    }

    private suspend fun scanDuplicatesStage(candidates: List<File>): List<DuplicateGroup> {
        val ctx = currentCoroutineContext()
        val now = System.currentTimeMillis()
        val quickHashes = HashMap<String, String>()
        val shaHashes = HashMap<String, String>()

        // Stage 1: Group by exact size >= 10 KB
        val bySize = candidates
            .filter { it.length() >= CleanScanRules.MIN_DUPLICATE_BYTES }
            .groupBy { it.length() }
            .filterValues { it.size > 1 }
        if (bySize.isEmpty()) return emptyList()

        // Stage 2: Partial quick hash (head 64KB + tail 64KB + size)
        val byQuick = LinkedHashMap<String, MutableList<File>>()
        for ((size, sameSize) in bySize) {
            for (file in sameSize) {
                ctx.ensureActive()
                val path = file.absolutePath
                val mod = file.lastModified()
                val cached = runCatching { cleanDao.findCachedHash(path, size, mod) }.getOrNull()
                val qh = if (cached != null && cached.quickHash.isNotBlank()) {
                    quickHashes[path] = cached.quickHash
                    if (cached.sha256.isNotBlank()) shaHashes[path] = cached.sha256
                    cached.quickHash
                } else {
                    computeQuickHash(file)?.also { computedQh -> quickHashes[path] = computedQh }
                } ?: continue
                byQuick.getOrPut("$size|$qh") { mutableListOf() }.add(file)
            }
            yield()
        }
        val quickCandidates = byQuick.values.filter { it.size > 1 }
        if (quickCandidates.isEmpty()) return emptyList()

        // Stage 3: Streaming SHA-256 verification + Room cache upsert
        val grouped = LinkedHashMap<String, MutableList<File>>()
        for (bucket in quickCandidates) {
            for (file in bucket) {
                ctx.ensureActive()
                val path = file.absolutePath
                val size = file.length()
                val sha = shaHashes[path] ?: computeFullSha256(file)?.also { computed ->
                    val qh = quickHashes[path].orEmpty()
                    runCatching {
                        cleanDao.upsertDuplicateHash(
                            DuplicateHashCacheEntity(
                                path = path,
                                sizeBytes = size,
                                lastModifiedMs = file.lastModified(),
                                quickHash = qh,
                                sha256 = computed,
                                updatedAtMs = now
                            )
                        )
                    }
                } ?: continue
                grouped.getOrPut("$size|$sha") { mutableListOf() }.add(file)
            }
            yield()
        }
        val verifiedGroups = grouped.filterValues { it.size > 1 }

        val rawGroups = verifiedGroups.entries.map { (key, files) ->
            val sha = key.substringAfter('|')
            val sizeBytes = files.firstOrNull()?.length()?.coerceAtLeast(0L) ?: 0L
            val items = files.map { f ->
                CleanCandidateItem(
                    name = f.name,
                    path = f.absolutePath,
                    sizeBytes = sizeBytes,
                    lastModifiedMs = f.lastModified(),
                    isDirectory = false,
                    category = CleanCategoryType.DUPLICATES,
                    duplicateGroupId = sha
                )
            }
            CleanScanRules.applyKeepRuleToGroup(
                group = DuplicateGroup(
                    groupId = sha,
                    sha256 = sha,
                    sizeBytes = sizeBytes,
                    items = items,
                    originalPath = items.firstOrNull()?.path.orEmpty()
                ),
                keepRule = workingState.duplicateKeepRule,
                keepFolderPath = workingState.duplicateKeepFolderPath
            )
        }.sortedByDescending { it.reclaimableBytes }

        return rawGroups
    }

    private suspend fun scanOldDownloadsStage(days: Int): List<CleanCandidateItem> {
        val ctx = currentCoroutineContext()
        val nowMs = System.currentTimeMillis()
        val ignored = workingState.ignoredPaths
        val privateDir = repository.privateSafeDir.absolutePath
        val downloadDirs = (
            listOf(repository.resolveDownloadsDir()) +
                getScanRoots().map { File(it, "Download") } +
                getScanRoots().map { File(it, "Downloads") }
            )
            .filter { it.exists() && it.isDirectory }
            .distinctBy { dir -> runCatching { dir.canonicalPath }.getOrElse { dir.absolutePath } }

        val out = ArrayList<CleanCandidateItem>()
        val seen = HashSet<String>()
        for (dir in downloadDirs) {
            ctx.ensureActive()
            runCatching {
                dir.walkTopDown()
                    .maxDepth(5)
                    .onEnter { d ->
                        !CleanScanRules.isProtectedPath(d.absolutePath, false, privateDir)
                    }
                    .filter { it.isFile }
                    .forEach { file ->
                        ctx.ensureActive()
                        val canon = runCatching { file.canonicalPath }.getOrElse { file.absolutePath }
                        if (!seen.add(canon)) return@forEach
                        if (file.absolutePath in ignored) return@forEach
                        if (CleanScanRules.isProtectedPath(file.absolutePath, false, privateDir)) return@forEach
                        val mod = file.lastModified()
                        if (CleanScanRules.isOlderThanDays(mod, days, nowMs)) {
                            out.add(
                                CleanCandidateItem(
                                    name = file.name,
                                    path = file.absolutePath,
                                    sizeBytes = file.length().coerceAtLeast(0L),
                                    lastModifiedMs = mod,
                                    isDirectory = false,
                                    category = CleanCategoryType.OLD_DOWNLOADS,
                                    extraLabel = file.parentFile?.name ?: "Downloads"
                                )
                            )
                        }
                    }
            }
            yield()
        }
        return out.sortedByDescending { it.sizeBytes }
    }

    private suspend fun scanScreenshotsAndWhatsAppStage(days: Int): List<CleanCandidateItem> {
        val ctx = currentCoroutineContext()
        val nowMs = System.currentTimeMillis()
        val ignored = workingState.ignoredPaths
        val privateDir = repository.privateSafeDir.absolutePath
        val roots = getScanRoots()
        val candidateDirs = LinkedHashSet<File>()
        candidateDirs.add(repository.resolveWhatsAppDir())
        roots.forEach { root ->
            listOf(
                "Pictures/Screenshots",
                "DCIM/Screenshots",
                "Screenshots",
                "Android/media/com.whatsapp/WhatsApp/Media",
                "Android/media/com.whatsapp.w4b/WhatsApp Business/Media",
                "WhatsApp/Media"
            ).forEach { rel ->
                val f = File(root, rel)
                if (f.exists() && f.isDirectory) candidateDirs.add(f)
            }
        }

        val items = ArrayList<CleanCandidateItem>()
        val seen = HashSet<String>()

        for (dir in candidateDirs) {
            ctx.ensureActive()
            runCatching {
                dir.walkTopDown()
                    .maxDepth(4)
                    .onEnter { sub ->
                        val name = sub.name
                        !name.equals("Databases", ignoreCase = true) &&
                            !name.equals("Backups", ignoreCase = true) &&
                            !CleanScanRules.isProtectedPath(sub.absolutePath, false, privateDir)
                    }
                    .filter { it.isFile }
                    .forEach { file ->
                        ctx.ensureActive()
                        val canon = runCatching { file.canonicalPath }.getOrElse { file.absolutePath }
                        if (!seen.add(canon)) return@forEach
                        if (file.absolutePath in ignored) return@forEach
                        if (!CleanScanRules.matchesScreenshotOrWhatsAppMedia(file.absolutePath, file.name)) {
                            return@forEach
                        }
                        val mod = file.lastModified()
                        if (CleanScanRules.isOlderThanDays(mod, days, nowMs)) {
                            val normLower = file.absolutePath.lowercase(Locale.US)
                            val sourceTag = if (normLower.contains("whatsapp")) "WhatsApp" else "Screenshot"
                            items.add(
                                CleanCandidateItem(
                                    name = file.name,
                                    path = file.absolutePath,
                                    sizeBytes = file.length().coerceAtLeast(0L),
                                    lastModifiedMs = mod,
                                    isDirectory = false,
                                    category = CleanCategoryType.SCREENSHOTS_AND_WHATSAPP,
                                    extraLabel = sourceTag
                                )
                            )
                        }
                    }
            }
            yield()
        }

        return items.sortedByDescending { it.sizeBytes }
    }

    private fun getScanRoots(): List<File> {
        val roots = (repository.getMountedVolumes().map { File(it.rootPath) } +
            listOf(repository.rootStorageDir))
            .filter { it.exists() && it.isDirectory }
            .distinctBy { dir -> runCatching { dir.canonicalPath }.getOrElse { dir.absolutePath } }
        return roots
    }

    private fun isSymlinkOrVisited(dir: File, visitedCanonical: MutableSet<String>): Boolean {
        val isSymlink = runCatching { Files.isSymbolicLink(dir.toPath()) }.getOrDefault(false)
        if (isSymlink) return true
        val canon = runCatching { dir.canonicalPath }.getOrElse { dir.absolutePath }
        return !visitedCanonical.add(canon)
    }

    private fun readExternalMediaStoreGeneration(): Long {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return runCatching {
                MediaStore.getGeneration(appContext, MediaStore.VOLUME_EXTERNAL)
            }.getOrDefault(0L)
        }
        return 0L
    }

    private suspend fun emitState(force: Boolean) {
        val now = System.currentTimeMillis()
        if (!force && (now - lastEmitMs) < 250L) return
        lastEmitMs = now
        _uiState.value = workingState
    }

    private suspend fun persistStageItems(category: CleanCategoryType, items: List<CleanCandidateItem>) {
        val arr = JSONArray()
        items.forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("name", item.name)
                    put("path", item.path)
                    put("sizeBytes", item.sizeBytes)
                    put("lastModifiedMs", item.lastModifiedMs)
                    put("isDirectory", item.isDirectory)
                    put("mimeType", item.mimeType ?: "")
                    put("contentUri", item.contentUri ?: "")
                    put("junkGroup", item.junkGroup?.name ?: "")
                    put("apkPackageName", item.apkPackageName)
                    put("apkVersionName", item.apkVersionName)
                    put("apkVersionCode", item.apkVersionCode)
                    put("installedVersionCode", item.installedVersionCode ?: -1L)
                    put("extraLabel", item.extraLabel)
                }
            )
        }
        val now = System.currentTimeMillis()
        val gen = readExternalMediaStoreGeneration()
        cleanDao.upsertStageCache(
            CleanScanStageCacheEntity(
                categoryName = category.name,
                payloadJson = arr.toString(),
                itemCount = items.size,
                totalBytes = items.sumOf { it.sizeBytes.coerceAtLeast(0L) },
                updatedAtMs = now,
                mediaStoreGeneration = gen
            )
        )
    }

    private suspend fun persistDuplicateGroups(groups: List<DuplicateGroup>) {
        val arr = JSONArray()
        groups.forEach { group ->
            val itemsArr = JSONArray()
            group.items.forEach { item ->
                itemsArr.put(
                    JSONObject().apply {
                        put("name", item.name)
                        put("path", item.path)
                        put("sizeBytes", item.sizeBytes)
                        put("lastModifiedMs", item.lastModifiedMs)
                    }
                )
            }
            arr.put(
                JSONObject().apply {
                    put("groupId", group.groupId)
                    put("sha256", group.sha256)
                    put("sizeBytes", group.sizeBytes)
                    put("originalPath", group.originalPath)
                    put("items", itemsArr)
                }
            )
        }
        val now = System.currentTimeMillis()
        val gen = readExternalMediaStoreGeneration()
        cleanDao.upsertStageCache(
            CleanScanStageCacheEntity(
                categoryName = CleanCategoryType.DUPLICATES.name,
                payloadJson = arr.toString(),
                itemCount = groups.sumOf { (it.items.size - 1).coerceAtLeast(0) },
                totalBytes = groups.sumOf { it.reclaimableBytes },
                updatedAtMs = now,
                mediaStoreGeneration = gen
            )
        )
    }

    private fun decodeCandidateItems(
        rawJson: String,
        category: CleanCategoryType,
        ignoredPaths: Set<String>
    ): List<CleanCandidateItem> {
        if (rawJson.isBlank() || rawJson == "{}") return emptyList()
        return runCatching {
            val arr = JSONArray(rawJson)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val path = obj.optString("path").orEmpty()
                    if (path.isBlank() || path in ignoredPaths) continue
                    val installedCodeRaw = obj.optLong("installedVersionCode", -1L)
                    add(
                        CleanCandidateItem(
                            name = obj.optString("name", File(path).name),
                            path = path,
                            sizeBytes = obj.optLong("sizeBytes", 0L),
                            lastModifiedMs = obj.optLong("lastModifiedMs", 0L),
                            isDirectory = obj.optBoolean("isDirectory", false),
                            mimeType = obj.optString("mimeType").takeIf { it.isNotBlank() },
                            contentUri = obj.optString("contentUri").takeIf { it.isNotBlank() },
                            category = category,
                            junkGroup = obj.optString("junkGroup").takeIf { it.isNotBlank() }?.let { rawGroup ->
                                JunkGroupType.entries.firstOrNull { it.name == rawGroup }
                            },
                            apkPackageName = obj.optString("apkPackageName", ""),
                            apkVersionName = obj.optString("apkVersionName", ""),
                            apkVersionCode = obj.optLong("apkVersionCode", 0L),
                            installedVersionCode = installedCodeRaw.takeIf { it >= 0L },
                            extraLabel = obj.optString("extraLabel", "")
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun decodeDuplicateGroups(
        rawJson: String,
        ignoredPaths: Set<String>,
        keepRule: DuplicateKeepRule,
        keepFolder: String
    ): List<DuplicateGroup> {
        if (rawJson.isBlank() || rawJson == "{}") return emptyList()
        return runCatching {
            val arr = JSONArray(rawJson)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val groupId = obj.optString("groupId").orEmpty()
                    val sha256 = obj.optString("sha256").orEmpty()
                    val sizeBytes = obj.optLong("sizeBytes", 0L)
                    val origPath = obj.optString("originalPath").orEmpty()
                    val itemsArr = obj.optJSONArray("items") ?: continue
                    val items = buildList {
                        for (j in 0 until itemsArr.length()) {
                            val itemObj = itemsArr.optJSONObject(j) ?: continue
                            val path = itemObj.optString("path").orEmpty()
                            if (path.isBlank() || path in ignoredPaths) continue
                            add(
                                CleanCandidateItem(
                                    name = itemObj.optString("name", File(path).name),
                                    path = path,
                                    sizeBytes = itemObj.optLong("sizeBytes", sizeBytes),
                                    lastModifiedMs = itemObj.optLong("lastModifiedMs", 0L),
                                    category = CleanCategoryType.DUPLICATES,
                                    duplicateGroupId = groupId
                                )
                            )
                        }
                    }
                    if (items.size > 1) {
                        add(
                            CleanScanRules.applyKeepRuleToGroup(
                                group = DuplicateGroup(
                                    groupId = groupId,
                                    sha256 = sha256,
                                    sizeBytes = sizeBytes,
                                    items = items,
                                    originalPath = origPath
                                ),
                                keepRule = keepRule,
                                keepFolderPath = keepFolder
                            )
                        )
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun rebuildSummaries(
        state: CleanEngineUiState,
        activeStages: Set<CleanCategoryType>,
        fromCache: Boolean,
        overrideLarge: Pair<Int, Long>? = null
    ): Map<CleanCategoryType, CleanCategorySummary> {
        val currentLarge = state.summaries[CleanCategoryType.LARGE_FILES]
        val largeCount = overrideLarge?.first ?: (currentLarge?.itemCount ?: 0)
        val largeBytes = overrideLarge?.second ?: (currentLarge?.totalBytes ?: 0L)
        return EnumMapLike.buildSummaries(
            largeCount = largeCount,
            largeBytes = largeBytes,
            largeScanned = currentLarge?.hasScannedOnce == true || overrideLarge != null,
            dupGroups = state.duplicateGroups,
            dupScanned = CleanCategoryType.DUPLICATES !in activeStages,
            junkItems = state.junkItems,
            junkScanned = CleanCategoryType.JUNK_AND_EMPTY !in activeStages,
            oldDownloads = state.oldDownloadItems,
            oldDownloadsScanned = CleanCategoryType.OLD_DOWNLOADS !in activeStages,
            apkItems = state.installedApkItems,
            apkScanned = CleanCategoryType.INSTALLED_APKS !in activeStages,
            mediaItems = state.screenshotWhatsappItems,
            mediaScanned = CleanCategoryType.SCREENSHOTS_AND_WHATSAPP !in activeStages,
            activeStages = activeStages,
            fromCache = fromCache
        )
    }

    private object EnumMapLike {
        fun buildSummaries(
            largeCount: Int,
            largeBytes: Long,
            largeScanned: Boolean,
            dupGroups: List<DuplicateGroup>,
            dupScanned: Boolean,
            junkItems: List<CleanCandidateItem>,
            junkScanned: Boolean,
            oldDownloads: List<CleanCandidateItem>,
            oldDownloadsScanned: Boolean,
            apkItems: List<CleanCandidateItem>,
            apkScanned: Boolean,
            mediaItems: List<CleanCandidateItem>,
            mediaScanned: Boolean,
            activeStages: Set<CleanCategoryType>,
            fromCache: Boolean
        ): Map<CleanCategoryType, CleanCategorySummary> {
            return mapOf(
                CleanCategoryType.LARGE_FILES to CleanCategorySummary(
                    category = CleanCategoryType.LARGE_FILES,
                    itemCount = largeCount,
                    totalBytes = largeBytes,
                    isScanning = CleanCategoryType.LARGE_FILES in activeStages,
                    hasScannedOnce = largeScanned,
                    fromCache = fromCache
                ),
                CleanCategoryType.DUPLICATES to CleanCategorySummary(
                    category = CleanCategoryType.DUPLICATES,
                    itemCount = dupGroups.sumOf { (it.items.size - 1).coerceAtLeast(0) },
                    totalBytes = dupGroups.sumOf { it.reclaimableBytes },
                    isScanning = CleanCategoryType.DUPLICATES in activeStages,
                    hasScannedOnce = dupScanned,
                    fromCache = fromCache
                ),
                CleanCategoryType.JUNK_AND_EMPTY to CleanCategorySummary(
                    category = CleanCategoryType.JUNK_AND_EMPTY,
                    itemCount = junkItems.size,
                    totalBytes = junkItems.sumOf { it.sizeBytes.coerceAtLeast(0L) },
                    isScanning = CleanCategoryType.JUNK_AND_EMPTY in activeStages,
                    hasScannedOnce = junkScanned,
                    fromCache = fromCache
                ),
                CleanCategoryType.OLD_DOWNLOADS to CleanCategorySummary(
                    category = CleanCategoryType.OLD_DOWNLOADS,
                    itemCount = oldDownloads.size,
                    totalBytes = oldDownloads.sumOf { it.sizeBytes.coerceAtLeast(0L) },
                    isScanning = CleanCategoryType.OLD_DOWNLOADS in activeStages,
                    hasScannedOnce = oldDownloadsScanned,
                    fromCache = fromCache
                ),
                CleanCategoryType.INSTALLED_APKS to CleanCategorySummary(
                    category = CleanCategoryType.INSTALLED_APKS,
                    itemCount = apkItems.size,
                    totalBytes = apkItems.sumOf { it.sizeBytes.coerceAtLeast(0L) },
                    isScanning = CleanCategoryType.INSTALLED_APKS in activeStages,
                    hasScannedOnce = apkScanned,
                    fromCache = fromCache
                ),
                CleanCategoryType.SCREENSHOTS_AND_WHATSAPP to CleanCategorySummary(
                    category = CleanCategoryType.SCREENSHOTS_AND_WHATSAPP,
                    itemCount = mediaItems.size,
                    totalBytes = mediaItems.sumOf { it.sizeBytes.coerceAtLeast(0L) },
                    isScanning = CleanCategoryType.SCREENSHOTS_AND_WHATSAPP in activeStages,
                    hasScannedOnce = mediaScanned,
                    fromCache = fromCache
                )
            )
        }
    }

    companion object {
        private const val META_LARGE_THRESHOLD_MB = "large_threshold_mb"
        private const val META_LARGE_TYPE_FILTER = "large_type_filter"
        private const val META_OLD_DOWNLOADS_DAYS = "old_downloads_days"
        private const val META_MEDIA_CLEANUP_DAYS = "media_cleanup_days"
        private const val META_DUP_KEEP_RULE = "dup_keep_rule"
        private const val META_DUP_KEEP_FOLDER = "dup_keep_folder"
        private const val META_LAST_SCAN_MS = "last_scan_ms"
        private const val META_LAST_MEDIA_GEN = "last_media_gen"
        private const val META_LAST_FREED_BYTES = "last_freed_bytes"
        private const val META_LAST_FREED_AT_MS = "last_freed_at_ms"

        fun computeQuickHash(file: File): String? = runCatching {
            val size = file.length()
            if (size <= 0L) return@runCatching null
            val md = MessageDigest.getInstance("SHA-256")
            md.update(size.toString().toByteArray())
            val sliceSize = CleanScanRules.QUICK_HASH_SLICE_BYTES
            RandomAccessFile(file, "r").use { raf ->
                val headLen = minOf(size, sliceSize.toLong()).toInt()
                val buf = ByteArray(headLen)
                raf.seek(0L)
                raf.readFully(buf, 0, headLen)
                md.update(buf, 0, headLen)
                if (size > sliceSize.toLong()) {
                    val tailStart = (size - sliceSize.toLong()).coerceAtLeast(headLen.toLong())
                    val tailLen = (size - tailStart).toInt().coerceAtLeast(0)
                    if (tailLen > 0) {
                        val tailBuf = ByteArray(tailLen)
                        raf.seek(tailStart)
                        raf.readFully(tailBuf, 0, tailLen)
                        md.update(tailBuf, 0, tailLen)
                    }
                }
            }
            md.digest().joinToString("") { "%02x".format(it) }
        }.getOrNull()

        fun computeFullSha256(file: File): String? = runCatching {
            val md = MessageDigest.getInstance("SHA-256")
            val buf = ByteArray(CleanScanRules.SHA256_BUFFER_BYTES)
            file.inputStream().use { input ->
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    md.update(buf, 0, read)
                }
            }
            md.digest().joinToString("") { "%02x".format(it) }
        }.getOrNull()
    }
}
