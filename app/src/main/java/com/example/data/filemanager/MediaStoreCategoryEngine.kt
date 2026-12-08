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

    private val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var observerRegistered = false
    private var debounceJob: Job? = null
    private var onReconciledListener: (() -> Unit)? = null

    private val contentObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            onChange(selfChange, null)
        }

        override fun onChange(selfChange: Boolean, uri: Uri?) {
            scheduleDebouncedRefresh()
        }
    }

    /**
     * Registers a debounced `ContentObserver` on `MediaStore.Files.getContentUri("external")`.
     * Call cleanly from lifecycle `ON_START` / `DisposableEffect`.
     */
    fun startObserving(onUpdated: (() -> Unit)? = null) {
        onReconciledListener = onUpdated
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

    /**
     * Unregisters the `ContentObserver` and cancels pending debounce jobs cleanly.
     */
    fun stopObserving() {
        debounceJob?.cancel()
        debounceJob = null
        onReconciledListener = null
        if (!observerRegistered) return
        runCatching {
            context.contentResolver.unregisterContentObserver(contentObserver)
        }
        observerRegistered = false
    }

    private fun scheduleDebouncedRefresh() {
        debounceJob?.cancel()
        debounceJob = engineScope.launch {
            delay(OBSERVER_DEBOUNCE_MS)
            refreshIfNeeded(forceRefresh = true)
            onReconciledListener?.invoke()
        }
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
                    val pathOrName = (if (dataCol >= 0) cursor.getString(dataCol) else null)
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
