package com.example.data.filemanager

import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import com.example.domain.filemanager.CachedCategoryStats
import com.example.domain.filemanager.CategoryStat
import com.example.domain.filemanager.StorageCategory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * High-speed MediaStore aggregation engine backed by [CategoryStatsCache] and live
 * debounced (500ms) [ContentObserver] synchronization.
 *
 * Queries `MediaStore.Files.getContentUri("external")` in a single pass on [Dispatchers.IO],
 * skipping full queries when `MediaStore.getGeneration` matches the cached generation token.
 */
class MediaStoreCategoryEngine(
    private val context: Context,
    val cache: CategoryStatsCache = CategoryStatsCache(context)
) {

    val categoryStats: StateFlow<CachedCategoryStats?> = cache.statsFlow

    init {
        TrashVaultPolicy.configureAppContext(context)
    }

    private val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var observerRegistered = false
    private var debounceJob: Job? = null
    private val observerLock = Any()
    private val pendingAffectedCategories = mutableSetOf<StorageCategory>()
    private var pendingNeedsFullRefresh = false
    private val keyedListeners = java.util.concurrent.ConcurrentHashMap<String, () -> Unit>()
    private var onReconciledListener: (() -> Unit)? = null

    private val contentObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            onChange(selfChange, null)
        }

        override fun onChange(selfChange: Boolean, uri: Uri?) {
            scheduleDebouncedRefresh(uri)
        }
    }

    private fun ensureObserverRegistered() {
        if (observerRegistered) return
        runCatching {
            context.contentResolver.registerContentObserver(
                MediaStore.Files.getContentUri("external"),
                true,
                contentObserver
            )
            observerRegistered = true
        }
    }

    private fun unregisterObserverIfIdle() {
        if (onReconciledListener != null || keyedListeners.isNotEmpty()) return
        debounceJob?.cancel()
        debounceJob = null
        synchronized(observerLock) {
            pendingAffectedCategories.clear()
            pendingNeedsFullRefresh = false
        }
        if (!observerRegistered) return
        runCatching {
            context.contentResolver.unregisterContentObserver(contentObserver)
        }
        observerRegistered = false
    }

    /**
     * Registers a keyed listener alongside [startObserving] so independent UI surfaces
     * (such as the sidebar Recent Files drawer) can observe MediaStore changes without
     * overwriting [FileManagerWorkspace]'s primary listener.
     */
    fun registerListener(key: String, onUpdated: () -> Unit) {
        keyedListeners[key] = onUpdated
        ensureObserverRegistered()
    }

    fun unregisterListener(key: String) {
        keyedListeners.remove(key)
        unregisterObserverIfIdle()
    }

    internal fun dispatchReconciledNotificationsForTest() {
        onReconciledListener?.invoke()
        keyedListeners.values.forEach { listener ->
            runCatching { listener.invoke() }
        }
    }

    /**
     * Registers a debounced `ContentObserver` on `MediaStore.Files.getContentUri("external")`.
     * Call cleanly from lifecycle `ON_START` / `DisposableEffect`.
     */
    fun startObserving(onUpdated: (() -> Unit)? = null) {
        onReconciledListener = onUpdated
        ensureObserverRegistered()
    }

    /**
     * Unregisters the primary listener and cancels pending debounce jobs if no keyed
     * listeners remain active.
     */
    fun stopObserving() {
        onReconciledListener = null
        unregisterObserverIfIdle()
    }

    private fun scheduleDebouncedRefresh(uri: Uri? = null) {
        val inferredCategory = classifyChangedUri(uri?.toString())
        synchronized(observerLock) {
            if (inferredCategory != null) {
                pendingAffectedCategories.add(inferredCategory)
            } else {
                pendingNeedsFullRefresh = true
            }
        }
        debounceJob?.cancel()
        debounceJob = engineScope.launch {
            delay(OBSERVER_DEBOUNCE_MS)
            val (affected, needsFull) = synchronized(observerLock) {
                val cats = pendingAffectedCategories.toSet()
                val full = pendingNeedsFullRefresh
                pendingAffectedCategories.clear()
                pendingNeedsFullRefresh = false
                cats to full
            }
            val currentGen = readExternalGenerationToken()
            val cached = cache.getCurrent()
            if (!needsFull && cached != null && affected.isNotEmpty()) {
                var updated: CachedCategoryStats = cached
                for (category in affected) {
                    val stat = querySingleCategory(category)
                    updated = updateCategoryStat(updated, category, stat, currentGen)
                }
                cache.saveAndEmit(updated)
            } else {
                val queried = queryMediaStoreSinglePass(currentGen)
                cache.saveAndEmit(queried)
            }
            dispatchReconciledNotificationsForTest()
        }
    }

    private fun updateCategoryStat(
        base: CachedCategoryStats,
        category: StorageCategory,
        stat: CategoryStat,
        generationToken: Long
    ): CachedCategoryStats {
        val now = System.currentTimeMillis()
        return when (category) {
            StorageCategory.IMAGES -> base.copy(images = stat, mediaStoreGeneration = generationToken, updatedAtMs = now)
            StorageCategory.VIDEOS -> base.copy(videos = stat, mediaStoreGeneration = generationToken, updatedAtMs = now)
            StorageCategory.AUDIO -> base.copy(audio = stat, mediaStoreGeneration = generationToken, updatedAtMs = now)
            StorageCategory.DOCUMENTS -> base.copy(documents = stat, mediaStoreGeneration = generationToken, updatedAtMs = now)
            StorageCategory.APKS -> base.copy(apks = stat, mediaStoreGeneration = generationToken, updatedAtMs = now)
            StorageCategory.ARCHIVES -> base.copy(archives = stat, mediaStoreGeneration = generationToken, updatedAtMs = now)
        }
    }

    private fun querySingleCategory(category: StorageCategory): CategoryStat {
        val uri = when (category) {
            StorageCategory.IMAGES -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            StorageCategory.VIDEOS -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            StorageCategory.AUDIO -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            else -> return queryMediaStoreSinglePass(readExternalGenerationToken()).statFor(category)
        }
        var count = 0
        var bytes = 0L
        val projection = arrayOf(
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DATA
        )
        runCatching {
            context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                val sizeCol = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
                val dataCol = cursor.getColumnIndex(MediaStore.MediaColumns.DATA)
                while (cursor.moveToNext()) {
                    val path = if (dataCol >= 0) cursor.getString(dataCol) else null
                    if (TrashVaultPolicy.isTrashPath(path)) continue
                    count++
                    if (sizeCol >= 0) {
                        bytes += cursor.getLong(sizeCol).coerceAtLeast(0L)
                    }
                }
            }
        }
        return CategoryStat(count = count, totalBytes = bytes)
    }

    fun applyOptimisticDelta(category: StorageCategory, countDelta: Int, bytesDelta: Long) {
        cache.applyOptimisticDelta(category, countDelta, bytesDelta)
    }

    fun adjustForFiles(files: List<File>, isRemoval: Boolean) {
        cache.adjustForFiles(files, isRemoval)
    }

    fun readExternalGenerationToken(): Long {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return -1L
        return runCatching {
            MediaStore.getGeneration(context, MediaStore.VOLUME_EXTERNAL)
        }.getOrDefault(-1L)
    }

    /**
     * Emits immediately from cache when generation token matches and cache isn't dirty/stale,
     * otherwise runs the single-pass `MediaStore.Files` aggregation on [Dispatchers.IO].
     */
    suspend fun refreshIfNeeded(forceRefresh: Boolean = false): CachedCategoryStats =
        withContext(Dispatchers.IO) {
            val cached = cache.getCurrent()
            val currentGen = readExternalGenerationToken()
            val cacheFresh = shouldReuseCache(
                cached = cached,
                currentGeneration = currentGen,
                isDirty = cache.isDirty(),
                forceRefresh = forceRefresh,
                nowMs = System.currentTimeMillis()
            )
            if (cacheFresh && cached != null) {
                return@withContext cached
            }

            val queried = queryMediaStoreSinglePass(currentGen)
            cache.saveAndEmit(queried)
            queried
        }

    private fun queryMediaStoreSinglePass(generationToken: Long): CachedCategoryStats {
        var imgC = 0; var imgB = 0L
        var vidC = 0; var vidB = 0L
        var audC = 0; var audB = 0L
        var docC = 0; var docB = 0L
        var apkC = 0; var apkB = 0L
        var arcC = 0; var arcB = 0L

        val uri = MediaStore.Files.getContentUri("external")
        val projection = arrayOf(
            MediaStore.Files.FileColumns.MEDIA_TYPE,
            MediaStore.Files.FileColumns.MIME_TYPE,
            MediaStore.Files.FileColumns.DISPLAY_NAME,
            MediaStore.Files.FileColumns.DATA,
            MediaStore.Files.FileColumns.SIZE
        )

        runCatching {
            context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                val typeCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.MEDIA_TYPE)
                val mimeCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.MIME_TYPE)
                val nameCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.DISPLAY_NAME)
                val dataCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.DATA)
                val sizeCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.SIZE)

                while (cursor.moveToNext()) {
                    val mediaType = if (typeCol >= 0) cursor.getInt(typeCol) else MediaStore.Files.FileColumns.MEDIA_TYPE_NONE
                    val mime = if (mimeCol >= 0) cursor.getString(mimeCol).orEmpty() else ""
                    val rawPath = if (dataCol >= 0) cursor.getString(dataCol) else null
                    if (TrashVaultPolicy.isTrashPath(rawPath)) continue
                    val pathOrName = rawPath
                        ?: (if (nameCol >= 0) cursor.getString(nameCol) else null)
                        ?: ""
                    val size = if (sizeCol >= 0) cursor.getLong(sizeCol).coerceAtLeast(0L) else 0L

                    when (classifyMediaStoreRow(mediaType, mime, pathOrName)) {
                        StorageCategory.IMAGES -> { imgC++; imgB += size }
                        StorageCategory.VIDEOS -> { vidC++; vidB += size }
                        StorageCategory.AUDIO -> { audC++; audB += size }
                        StorageCategory.DOCUMENTS -> { docC++; docB += size }
                        StorageCategory.APKS -> { apkC++; apkB += size }
                        StorageCategory.ARCHIVES -> { arcC++; arcB += size }
                        null -> Unit
                    }
                }
            }
        }

        return CachedCategoryStats(
            images = CategoryStat(imgC, imgB),
            videos = CategoryStat(vidC, vidB),
            audio = CategoryStat(audC, audB),
            documents = CategoryStat(docC, docB),
            apks = CategoryStat(apkC, apkB),
            archives = CategoryStat(arcC, arcB),
            mediaStoreGeneration = generationToken,
            updatedAtMs = System.currentTimeMillis()
        )
    }

    companion object {
        const val OBSERVER_DEBOUNCE_MS = 500L
        const val LEGACY_TTL_MS = 30_000L

        fun classifyChangedUri(uriString: String?): StorageCategory? {
            if (uriString.isNullOrBlank()) return null
            val lower = uriString.lowercase()
            return when {
                "/images" in lower -> StorageCategory.IMAGES
                "/video" in lower -> StorageCategory.VIDEOS
                "/audio" in lower -> StorageCategory.AUDIO
                else -> null
            }
        }

        private val DOCUMENT_MIME_TYPES = setOf(
            "application/pdf",
            "application/msword",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "application/vnd.ms-excel",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            "application/vnd.ms-powerpoint",
            "application/vnd.openxmlformats-officedocument.presentationml.presentation",
            "application/vnd.oasis.opendocument.text",
            "application/vnd.oasis.opendocument.spreadsheet",
            "application/vnd.oasis.opendocument.presentation",
            "application/rtf",
            "application/epub+zip",
            "application/json",
            "application/xml",
            "text/csv",
            "text/markdown",
            "text/plain"
        )

        private val ARCHIVE_MIME_TYPES = setOf(
            "application/zip",
            "application/x-zip-compressed",
            "application/x-rar-compressed",
            "application/vnd.rar",
            "application/x-7z-compressed",
            "application/x-tar",
            "application/gzip",
            "application/x-gzip",
            "application/x-bzip2",
            "application/x-xz",
            "application/java-archive"
        )

        private const val APK_MIME = "application/vnd.android.package-archive"

        fun shouldReuseCache(
            cached: CachedCategoryStats?,
            currentGeneration: Long,
            isDirty: Boolean,
            forceRefresh: Boolean,
            nowMs: Long
        ): Boolean {
            if (forceRefresh || isDirty || cached == null || cached.updatedAtMs <= 0L) return false
            if (currentGeneration >= 0L && cached.mediaStoreGeneration >= 0L) {
                return cached.mediaStoreGeneration == currentGeneration
            }
            return (nowMs - cached.updatedAtMs) in 0L..LEGACY_TTL_MS
        }

        fun classifyMediaStoreRow(
            mediaType: Int,
            mimeType: String,
            pathOrName: String
        ): StorageCategory? {
            if (mediaType == MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE) return StorageCategory.IMAGES
            if (mediaType == MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO) return StorageCategory.VIDEOS
            if (mediaType == MediaStore.Files.FileColumns.MEDIA_TYPE_AUDIO) return StorageCategory.AUDIO

            val normalizedMime = mimeType.lowercase().substringBefore(';').trim()
            if (normalizedMime == APK_MIME) return StorageCategory.APKS
            if (normalizedMime in ARCHIVE_MIME_TYPES) return StorageCategory.ARCHIVES
            if (normalizedMime in DOCUMENT_MIME_TYPES || normalizedMime.startsWith("text/")) {
                return StorageCategory.DOCUMENTS
            }

            val ext = pathOrName.substringAfterLast('.', "").lowercase()
            if (ext.isNotEmpty()) {
                return CategoryStatsCache.classifyExtension(ext)
            }
            return null
        }
    }
}
