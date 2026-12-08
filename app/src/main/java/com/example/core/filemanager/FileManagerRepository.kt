package com.example.core.filemanager

import android.app.usage.StorageStatsManager
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.media.MediaScannerConnection
import android.media.ThumbnailUtils
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import androidx.core.content.ContextCompat
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import com.example.core.io.BatchFileOperations
import com.example.core.security.PathGuard
import com.example.ui.filemanager.CategoryCounts
import com.example.ui.filemanager.DEFAULT_FILE_TAGS
import com.example.ui.filemanager.DashboardSnapshot
import com.example.ui.filemanager.DeviceStorageStats
import com.example.ui.filemanager.FileManagerCategory
import com.example.ui.filemanager.FileSortOption
import com.example.ui.filemanager.FileTag
import com.example.ui.filemanager.MediaEntry
import com.example.ui.filemanager.PhotoAlbum
import com.example.ui.filemanager.SearchSortOption
import com.example.ui.filemanager.SearchTypeFilter
import com.example.ui.filemanager.StorageBreakdown
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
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

    private val metaPrefs = context.getSharedPreferences("file_manager_meta", Context.MODE_PRIVATE)
    val vaultAuthManager = VaultAuthManager(context)
    val vaultCrypto = PrivateVaultCrypto(context)
    private val categoryMemoryCache = ConcurrentHashMap<FileManagerCategory, List<MediaEntry>>()

    val rootStorageDir: File
        get() = Environment.getExternalStorageDirectory()

    val trashDir: File
        get() = File(context.filesDir, "file_trash").apply { if (!exists()) mkdirs() }

    val privateSafeDir: File
        get() = File(context.filesDir, "private_safe").apply { if (!exists()) mkdirs() }

    private val safePreviewTempDir: File
        get() = File(context.cacheDir, "safe_preview_tmp")

    fun hasStorageOrMediaPermission(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && Environment.isExternalStorageManager()) {
            return true
        }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val images = ContextCompat.checkSelfPermission(context, android.Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED
            val video = ContextCompat.checkSelfPermission(context, android.Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED
            val audio = ContextCompat.checkSelfPermission(context, android.Manifest.permission.READ_MEDIA_AUDIO) == PackageManager.PERMISSION_GRANTED
            images || video || audio
        } else {
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun hasFullFileAccess(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun getCachedDashboardSnapshot(): DashboardSnapshot? {
        return DashboardSnapshot.fromJsonString(metaPrefs.getString(KEY_DASHBOARD_SNAPSHOT, null))
    }

    fun invalidateDashboardCache() {
        metaPrefs.edit().putBoolean(KEY_DASHBOARD_DIRTY, true).apply()
        categoryMemoryCache.clear()
    }

    fun loadSortOption(): FileSortOption {
        return resolveSortOption(metaPrefs.getString(KEY_FILE_SORT_OPTION, null))
    }

    fun saveSortOption(sort: FileSortOption) {
        metaPrefs.edit().putString(KEY_FILE_SORT_OPTION, sort.name).apply()
    }

    suspend fun refreshDashboardSnapshot(forceRefresh: Boolean = false): DashboardSnapshot =
        withContext(Dispatchers.IO) {
            val cached = getCachedDashboardSnapshot()
            val isDirty = metaPrefs.getBoolean(KEY_DASHBOARD_DIRTY, false)

            val localTrashCount = countTrashItems()
            val (localSafeCount, localSafeBytes) = computeLocalSafeStats()

            if (!forceRefresh && !isDirty && cached != null && cached.isFresh()) {
                val updated = cached.copy(
                    categoryCounts = cached.categoryCounts.copy(
                        trash = localTrashCount,
                        safe = localSafeCount
                    ),
                    storageBreakdown = cached.storageBreakdown.copy(
                        safeBytes = localSafeBytes
                    )
                )
                return@withContext updated
            }

            val stats = getStorageStats()

            val imgStats = queryMediaStats(MediaStore.Images.Media.EXTERNAL_CONTENT_URI)
            val vidStats = queryMediaStats(MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
            val audStats = queryMediaStats(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI)
            val otherStats = queryOtherCategoriesStatsMediaStore()

            // Single fallback walk ONLY for categories not yet indexed by MediaStore
            val needImg = imgStats.count == 0
            val needVid = vidStats.count == 0
            val needAud = audStats.count == 0
            val needDocs = otherStats.docCount == 0 && otherStats.apkCount == 0 && otherStats.archiveCount == 0
            val fallback = if (needImg || needVid || needAud || needDocs) {
                scanAllCategoryFallbacksOnce(needImg, needVid, needAud, needDocs)
            } else {
                FallbackCategoryStats()
            }

            val finalPhotos = if (imgStats.count > 0) imgStats else StatBucket(fallback.photoCount, fallback.photoBytes)
            val finalVideos = if (vidStats.count > 0) vidStats else StatBucket(fallback.videoCount, fallback.videoBytes)
            val finalAudio = if (audStats.count > 0) audStats else StatBucket(fallback.audioCount, fallback.audioBytes)
            val finalDocCount = if (otherStats.docCount > 0) otherStats.docCount else fallback.docCount
            val finalApkCount = if (otherStats.apkCount > 0) otherStats.apkCount else fallback.apkCount
            val finalArchCount = if (otherStats.archiveCount > 0) otherStats.archiveCount else fallback.archiveCount
            val finalOtherBytes = if ((otherStats.docBytes + otherStats.apkBytes + otherStats.archiveBytes) > 0L) {
                otherStats.docBytes + otherStats.apkBytes + otherStats.archiveBytes
            } else {
                fallback.docBytes + fallback.apkBytes + fallback.archiveBytes
            }

            val snapshot = DashboardSnapshot(
                storageStats = stats,
                storageBreakdown = StorageBreakdown(
                    photosBytes = finalPhotos.bytes,
                    videosBytes = finalVideos.bytes,
                    audioBytes = finalAudio.bytes,
                    docsAndOtherBytes = finalOtherBytes,
                    safeBytes = localSafeBytes
                ),
                categoryCounts = CategoryCounts(
                    photos = finalPhotos.count,
                    videos = finalVideos.count,
                    audio = finalAudio.count,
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

    suspend fun loadPhotoAlbums(): List<PhotoAlbum> = withContext(Dispatchers.IO) {
        groupPhotosIntoAlbums(loadAllPhotos())
    }

    suspend fun loadPhotosInAlbum(album: PhotoAlbum): List<MediaEntry> = withContext(Dispatchers.IO) {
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
            MediaEntry(
                id = index.toLong() + 1L,
                name = file.name,
                path = file.absolutePath,
                contentUri = Uri.fromFile(file).toString(),
                size = file.length(),
                dateModified = file.lastModified(),
                albumName = file.parentFile?.name ?: "Photos",
                folderPath = file.parentFile?.absolutePath ?: ""
            )
        }
    }

    suspend fun loadAllVideos(): List<MediaEntry> = withContext(Dispatchers.IO) {
        val fromMediaStore = queryVideosFromMediaStore()
        if (fromMediaStore.isNotEmpty()) return@withContext fromMediaStore
        scanExtensionFiles(VIDEO_EXTENSIONS).mapIndexed { index, file ->
            MediaEntry(
                id = index.toLong() + 1L,
                name = file.name,
                path = file.absolutePath,
                contentUri = Uri.fromFile(file).toString(),
                size = file.length(),
                dateModified = file.lastModified(),
                albumName = file.parentFile?.name ?: "Videos",
                folderPath = file.parentFile?.absolutePath ?: ""
            )
        }
    }

    suspend fun loadAllAudio(): List<MediaEntry> = withContext(Dispatchers.IO) {
        val fromMediaStore = queryAudioFromMediaStore()
        if (fromMediaStore.isNotEmpty()) return@withContext fromMediaStore
        scanExtensionFiles(AUDIO_EXTENSIONS).mapIndexed { index, file ->
            MediaEntry(
                id = index.toLong() + 1L,
                name = file.name,
                path = file.absolutePath,
                contentUri = Uri.fromFile(file).toString(),
                size = file.length(),
                dateModified = file.lastModified(),
                albumName = file.parentFile?.name ?: "Audio",
                folderPath = file.parentFile?.absolutePath ?: ""
            )
        }
    }

    suspend fun loadCategoryEntries(category: FileManagerCategory): List<MediaEntry> = withContext(Dispatchers.IO) {
        categoryMemoryCache[category]?.let { return@withContext it }
        val result = when (category) {
            FileManagerCategory.PHOTOS -> loadAllPhotos()
            FileManagerCategory.VIDEOS -> loadAllVideos()
            FileManagerCategory.AUDIO -> loadAllAudio()
            FileManagerCategory.DOCUMENTS -> mergeAndDedupeFiles(
                queryFilesByExtensionMediaStore(DOCUMENT_EXTENSIONS),
                scanExtensionFiles(DOCUMENT_EXTENSIONS)
            )
            FileManagerCategory.APKS -> enrichApkEntries(
                mergeAndDedupeFiles(
                    queryFilesByExtensionMediaStore(APK_EXTENSIONS),
                    scanExtensionFiles(APK_EXTENSIONS)
                )
            )
            FileManagerCategory.ARCHIVES -> mergeAndDedupeFiles(
                queryFilesByExtensionMediaStore(ARCHIVE_EXTENSIONS),
                scanExtensionFiles(ARCHIVE_EXTENSIONS)
            )
        }
        categoryMemoryCache[category] = result
        result
    }

    suspend fun listDirectory(
        dir: File,
        sort: FileSortOption,
        showHidden: Boolean = false
    ): List<File> = withContext(Dispatchers.IO) {
        val raw = dir.listFiles()?.filter { showHidden || !it.name.startsWith(".") } ?: emptyList()
        sortFiles(raw, sort)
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

    suspend fun searchDeviceFiles(
        query: String,
        typeFilter: SearchTypeFilter = SearchTypeFilter.ALL,
        sortOption: SearchSortOption = SearchSortOption.RELEVANCE
    ): List<File> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        val hasQuery = trimmed.isNotEmpty()
        if (!hasQuery && typeFilter == SearchTypeFilter.ALL) return@withContext emptyList()

        val extQuery = trimmed.removePrefix(".").lowercase()
        val isExtQuery = trimmed.startsWith(".") && extQuery.isNotEmpty()
        val privateCanonical = runCatching { privateSafeDir.canonicalPath }.getOrElse { privateSafeDir.absolutePath }
        val trashCanonical = runCatching { trashDir.canonicalPath }.getOrElse { trashDir.absolutePath }
        val previewTmpCanonical = runCatching { safePreviewTempDir.canonicalPath }.getOrElse { safePreviewTempDir.absolutePath }

        fun isProtectedInternal(f: File): Boolean {
            val c = runCatching { f.canonicalPath }.getOrElse { f.absolutePath }
            return c.startsWith(privateCanonical) || c.startsWith(trashCanonical) || c.startsWith(previewTmpCanonical)
        }

        val matches = LinkedHashMap<String, File>()

        // Fast MediaStore query first
        if (typeFilter != SearchTypeFilter.FOLDERS) {
            runCatching {
                val uri = MediaStore.Files.getContentUri("external")
                val projection = arrayOf(MediaStore.Files.FileColumns.DATA)
                val selection = if (hasQuery && !isExtQuery) {
                    "${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE ?"
                } else {
                    null
                }
                val args = if (selection != null) arrayOf("%$trimmed%") else null
                context.contentResolver.query(uri, projection, selection, args, null)?.use { cursor ->
                    val dataCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.DATA)
                    while (cursor.moveToNext() && matches.size < 400) {
                        coroutineContext.ensureActive()
                        val path = if (dataCol >= 0) cursor.getString(dataCol) else null
                        if (!path.isNullOrBlank()) {
                            val f = File(path)
                            if (f.exists() && !isProtectedInternal(f)) {
                                val nameOrExtMatches = !hasQuery ||
                                    f.name.contains(trimmed, ignoreCase = true) ||
                                    (isExtQuery && f.extension.equals(extQuery, ignoreCase = true)) ||
                                    (f.parentFile?.name?.contains(trimmed, ignoreCase = true) == true)
                                if (nameOrExtMatches && matchesSearchType(f, typeFilter)) {
                                    matches[f.absolutePath] = f
                                }
                            }
                        }
                    }
                }
            }
        }

        // Supplement with direct filesystem walk
        val scanRoots = listOfNotNull(
            rootStorageDir.takeIf { it.exists() },
            context.filesDir
        )
        for (root in scanRoots) {
            coroutineContext.ensureActive()
            if (matches.size >= 400) break
            runCatching {
                root.walkTopDown()
                    .maxDepth(7)
                    .onEnter { d ->
                        coroutineContext.ensureActive()
                        val name = d.name
                        !name.startsWith(".") &&
                            !name.equals("Android", ignoreCase = true) &&
                            !name.contains("cache", ignoreCase = true) &&
                            !isProtectedInternal(d)
                    }
                    .filter { f ->
                        !f.name.startsWith(".") &&
                            !isProtectedInternal(f) &&
                            matchesSearchType(f, typeFilter) &&
                            (!hasQuery ||
                                f.name.contains(trimmed, ignoreCase = true) ||
                                (isExtQuery && f.extension.equals(extQuery, ignoreCase = true)) ||
                                (f.parentFile?.name?.contains(trimmed, ignoreCase = true) == true))
                    }
                    .take(400 - matches.size)
                    .forEach { f ->
                        matches[f.absolutePath] = f
                    }
            }
        }

        val candidates = matches.values.toList()
        if (!hasQuery) {
            return@withContext when (sortOption) {
                SearchSortOption.RELEVANCE, SearchSortOption.DATE_DESC ->
                    candidates.sortedByDescending { it.lastModified() }.take(150)
                SearchSortOption.SIZE_DESC ->
                    candidates.sortedByDescending { if (it.isDirectory) -1L else it.length() }.take(150)
                SearchSortOption.NAME_ASC ->
                    candidates.sortedBy { it.name.lowercase() }.take(150)
            }
        }

        val ranked = candidates.sortedWith(
            when (sortOption) {
                SearchSortOption.RELEVANCE -> compareByDescending<File> {
                    val baseScore = com.example.core.search.FileSearchRanker.relevanceScore(trimmed, it.name)
                    when {
                        baseScore > 0 -> baseScore + if (it.isDirectory) 25 else 0
                        isExtQuery && it.extension.equals(extQuery, ignoreCase = true) -> 90
                        it.parentFile?.name?.contains(trimmed, ignoreCase = true) == true -> 60
                        else -> 0
                    }
                }.thenBy { it.name.length }.thenBy { it.name.lowercase() }
                SearchSortOption.DATE_DESC -> compareByDescending<File> { it.lastModified() }.thenBy { it.name.lowercase() }
                SearchSortOption.SIZE_DESC -> compareByDescending<File> { if (it.isDirectory) -1L else it.length() }.thenBy { it.name.lowercase() }
                SearchSortOption.NAME_ASC -> compareBy<File> { !it.isDirectory }.thenBy { it.name.lowercase() }
            }
        )
        ranked.take(150)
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
            require(!folder.exists()) { "\"$safeName\" already exists" }
            check(folder.mkdirs()) {
                if (!hasFullFileAccess() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    "Enable All Files Access to create folders here"
                } else {
                    "Unable to create folder here"
                }
            }
            invalidateDashboardCache()
            folder
        }
    }

    suspend fun renameItem(target: File, rawNewName: String): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            require(target.exists()) { "Item no longer exists" }
            val safeName = PathGuard.sanitizeFileName(rawNewName.trim(), "")
            require(safeName.isNotBlank()) { "Name cannot be empty" }
            val parent = target.parentFile ?: throw IllegalStateException("Missing parent directory")
            val dest = File(parent, safeName)
            val isCaseOnlyChange = dest.name != target.name && dest.name.equals(target.name, ignoreCase = true)
            if (dest.exists() && !isCaseOnlyChange) {
                throw IllegalArgumentException("\"$safeName\" already exists")
            }

            if (isCaseOnlyChange) {
                val temp = PathGuard.uniqueFile(parent, ".rename_tmp_${target.name}")
                moveOrRenamePath(target, temp)
                moveOrRenamePath(temp, dest)
            } else {
                moveOrRenamePath(target, dest)
            }
            scanMediaPaths(listOf(target.absolutePath, dest.absolutePath))
            migrateTaggedPath(target.absolutePath, dest.absolutePath)
            invalidateDashboardCache()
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
            val res = BatchFileOperations.copyFiles(files, destinationDir, overwrite = false)
            scanMediaPaths(res.affectedFiles.map { it.absolutePath })
            invalidateDashboardCache()
            res
        }

    suspend fun moveItems(files: List<File>, destinationDir: File): BatchFileOperations.BatchOperationResult =
        withContext(Dispatchers.IO) {
            val oldPaths = files.map { it.absolutePath }
            val res = BatchFileOperations.moveFiles(files, destinationDir, overwrite = false)
            scanMediaPaths(oldPaths + res.affectedFiles.map { it.absolutePath })
            invalidateDashboardCache()
            res
        }

    suspend fun compressItems(
        files: List<File>,
        destinationDir: File,
        archiveBaseName: String? = null
    ): BatchFileOperations.BatchOperationResult =
        withContext(Dispatchers.IO) {
            val res = BatchFileOperations.compressToZip(files, destinationDir, archiveBaseName)
            scanMediaPaths(res.affectedFiles.map { it.absolutePath })
            invalidateDashboardCache()
            res
        }

    // ---- Tags Persistence & Filtering ----

    fun loadTags(): List<FileTag> {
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
        if (parsed.isEmpty()) {
            saveTags(DEFAULT_FILE_TAGS)
            return DEFAULT_FILE_TAGS
        }
        return parsed
    }

    private fun saveTags(tags: List<FileTag>) {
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

    private fun loadTagAssignmentMap(): MutableMap<String, MutableSet<String>> {
        val raw = metaPrefs.getString(KEY_TAG_ASSIGNMENTS, "{}") ?: "{}"
        val out = LinkedHashMap<String, MutableSet<String>>()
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
        return out
    }

    private fun saveTagAssignmentMap(map: Map<String, Set<String>>) {
        val json = JSONObject()
        map.forEach { (path, ids) ->
            if (ids.isNotEmpty()) {
                val arr = JSONArray()
                ids.forEach { arr.put(it) }
                json.put(path, arr)
            }
        }
        metaPrefs.edit().putString(KEY_TAG_ASSIGNMENTS, json.toString()).apply()
    }

    fun getTagsForPaths(paths: List<String>): Set<String> {
        if (paths.isEmpty()) return emptySet()
        val map = loadTagAssignmentMap()
        val firstTags = map[paths.first()] ?: return emptySet()
        return paths.drop(1).fold(firstTags.toSet()) { acc, p ->
            acc.intersect(map[p] ?: emptySet())
        }
    }

    fun getTagsForPath(path: String): Set<String> {
        return loadTagAssignmentMap()[path]?.toSet() ?: emptySet()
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

    fun countAllTaggedFiles(): Int {
        val validTagIds = loadTags().map { it.id }.toSet()
        return loadTagAssignmentMap().count { (path, ids) ->
            ids.any { it in validTagIds } && File(path).exists()
        }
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
        withContext(Dispatchers.IO) {
            val origins = files.associateBy { it.name }
            val oldPaths = files.map { it.absolutePath }
            val result = BatchFileOperations.moveToTrash(files, trashDir)
            result.affectedFiles.forEach { trashedFile ->
                val original = origins[trashedFile.name]?.absolutePath
                recordOriginMetadata(KEY_TRASH_MAP, trashedFile.absolutePath, original)
            }
            scanMediaPaths(oldPaths)
            invalidateDashboardCache()
            result
        }

    suspend fun restoreFromTrash(files: List<File>): BatchFileOperations.BatchOperationResult =
        withContext(Dispatchers.IO) {
            val res = restoreManagedFiles(files, KEY_TRASH_MAP, resolveDownloadsDir())
            scanMediaPaths(res.affectedFiles.map { it.absolutePath })
            invalidateDashboardCache()
            res
        }

    suspend fun emptyTrash(): BatchFileOperations.BatchOperationResult = withContext(Dispatchers.IO) {
        val items = trashDir.listFiles()?.toList().orEmpty()
        val result = BatchFileOperations.deleteFiles(items)
        clearMetadata(KEY_TRASH_MAP)
        invalidateDashboardCache()
        result
    }

    suspend fun deletePermanently(files: List<File>): BatchFileOperations.BatchOperationResult =
        withContext(Dispatchers.IO) {
            val paths = files.map { it.absolutePath }
            val result = BatchFileOperations.deleteFiles(files)
            result.affectedFiles.forEach {
                removeOriginMetadata(KEY_TRASH_MAP, it.absolutePath)
                removeOriginMetadata(KEY_SAFE_MAP, it.absolutePath)
            }
            scanMediaPaths(paths)
            invalidateDashboardCache()
            result
        }

    suspend fun moveToPrivateSafe(files: List<File>): BatchFileOperations.BatchOperationResult =
        withContext(Dispatchers.IO) {
            if (files.isEmpty()) {
                return@withContext BatchFileOperations.BatchOperationResult(BatchFileOperations.BatchAction.MOVE, 0, 0, 0, emptyList(), emptyList())
            }
            val encryptedFiles = mutableListOf<File>()
            val errors = mutableListOf<String>()
            val removedPaths = mutableListOf<String>()

            for (source in files) {
                runCatching {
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
                    encryptedFiles.add(entry.vaultFile)
                    removedPaths.add(source.absolutePath)
                }.onFailure { err ->
                    errors.add("${source.name}: ${err.message ?: "Encryption failed"}")
                }
            }

            scanMediaPaths(removedPaths)
            invalidateDashboardCache()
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
                FileSortOption.SIZE_DESC -> entries.sortedWith(compareBy({ !it.isDirectory }, { -it.originalSize }, { it.displayName.lowercase() }))
                FileSortOption.TYPE -> entries.sortedWith(compareBy({ !it.isDirectory }, { it.extension }, { it.displayName.lowercase() }))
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

            scanMediaPaths(restored.map { it.absolutePath })
            invalidateDashboardCache()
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
            invalidateDashboardCache()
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
            val res = restoreManagedFiles(files, KEY_SAFE_MAP, resolveDownloadsDir())
            scanMediaPaths(res.affectedFiles.map { it.absolutePath })
            res
        }

    private fun scanMediaPaths(paths: List<String>) {
        if (paths.isEmpty()) return
        runCatching {
            MediaScannerConnection.scanFile(context, paths.toTypedArray(), null, null)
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
        for (item in files) {
            val recordedOrigin = getOriginMetadata(mapKey, item.absolutePath)
            val destParent = recordedOrigin?.let { File(it).parentFile }?.takeIf { it.exists() || it.mkdirs() }
                ?: fallbackDir.apply { if (!exists()) mkdirs() }
            val result = BatchFileOperations.moveFiles(listOf(item), destParent, overwrite = false)
            if (result.successfulCount > 0) {
                restored.addAll(result.affectedFiles)
                removeOriginMetadata(mapKey, item.absolutePath)
            } else {
                errors.addAll(result.errors)
            }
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
        videoThumbCache.get(entry.path)?.let { return@withContext it }
        val bmp = runCatching {
            val f = File(entry.path)
            val raw = when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !entry.contentUri.isNullOrBlank() -> {
                    context.contentResolver.loadThumbnail(Uri.parse(entry.contentUri), Size(280, 220), null)
                }
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && f.exists() -> {
                    ThumbnailUtils.createVideoThumbnail(f, Size(280, 220), null)
                }
                f.exists() -> {
                    val retriever = MediaMetadataRetriever()
                    try {
                        retriever.setDataSource(f.absolutePath)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                            retriever.getScaledFrameAtTime(
                                1_000_000L,
                                MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                                280,
                                220
                            ) ?: retriever.getScaledFrameAtTime(
                                0L,
                                MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                                280,
                                220
                            )
                        } else {
                            retriever.getFrameAtTime(1_000_000L) ?: retriever.getFrameAtTime(0L)
                        }
                    } finally {
                        runCatching { retriever.release() }
                    }
                }
                else -> null
            }
            if (raw != null && maxOf(raw.width, raw.height) > 320) {
                val ratio = 320f / maxOf(raw.width, raw.height).toFloat()
                val dstW = (raw.width * ratio).toInt().coerceAtLeast(1)
                val dstH = (raw.height * ratio).toInt().coerceAtLeast(1)
                val scaled = Bitmap.createScaledBitmap(raw, dstW, dstH, true)
                if (scaled !== raw) raw.recycle()
                scaled
            } else {
                raw
            }
        }.getOrNull()
        if (bmp != null) videoThumbCache.put(entry.path, bmp)
        bmp
    }

    private data class StatBucket(val count: Int = 0, val bytes: Long = 0L)

    private data class OtherMediaStats(
        val docCount: Int = 0,
        val docBytes: Long = 0L,
        val apkCount: Int = 0,
        val apkBytes: Long = 0L,
        val archiveCount: Int = 0,
        val archiveBytes: Long = 0L
    )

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
        return trashDir.listFiles()?.count { !it.name.startsWith(".") } ?: 0
    }

    private fun computeLocalSafeStats(): Pair<Int, Long> {
        val children = privateSafeDir.listFiles()?.filter {
            !it.name.startsWith(".") && (it.name.endsWith(PrivateVaultCrypto.VAULT_EXTENSION) || !it.name.startsWith(".tmp"))
        }.orEmpty()
        val bytes = children.sumOf { it.length().coerceAtLeast(0L) }
        return children.size to bytes
    }

    private fun queryMediaStats(contentUri: Uri): StatBucket {
        return runCatching {
            var count = 0
            var bytes = 0L
            context.contentResolver.query(
                contentUri,
                arrayOf(MediaStore.MediaColumns.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                val sizeCol = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
                while (cursor.moveToNext()) {
                    count++
                    if (sizeCol >= 0) {
                        bytes += cursor.getLong(sizeCol).coerceAtLeast(0L)
                    }
                }
            }
            StatBucket(count = count, bytes = bytes)
        }.getOrDefault(StatBucket())
    }

    private fun queryOtherCategoriesStatsMediaStore(): OtherMediaStats {
        var docCount = 0
        var docBytes = 0L
        var apkCount = 0
        var apkBytes = 0L
        var archiveCount = 0
        var archiveBytes = 0L
        runCatching {
            val uri = MediaStore.Files.getContentUri("external")
            val projection = arrayOf(
                MediaStore.Files.FileColumns.DISPLAY_NAME,
                MediaStore.Files.FileColumns.DATA,
                MediaStore.Files.FileColumns.SIZE
            )
            context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                val nameCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.DISPLAY_NAME)
                val dataCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.DATA)
                val sizeCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.SIZE)
                while (cursor.moveToNext()) {
                    val pathOrName = (if (dataCol >= 0) cursor.getString(dataCol) else null)
                        ?: (if (nameCol >= 0) cursor.getString(nameCol) else null)
                        ?: continue
                    val ext = pathOrName.substringAfterLast('.', "").lowercase()
                    if (ext.isEmpty()) continue
                    val sz = if (sizeCol >= 0) cursor.getLong(sizeCol).coerceAtLeast(0L) else 0L
                    when (ext) {
                        in DOCUMENT_EXTENSIONS -> {
                            docCount++
                            docBytes += sz
                        }
                        in APK_EXTENSIONS -> {
                            apkCount++
                            apkBytes += sz
                        }
                        in ARCHIVE_EXTENSIONS -> {
                            archiveCount++
                            archiveBytes += sz
                        }
                    }
                }
            }
        }
        return OtherMediaStats(
            docCount = docCount,
            docBytes = docBytes,
            apkCount = apkCount,
            apkBytes = apkBytes,
            archiveCount = archiveCount,
            archiveBytes = archiveBytes
        )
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
                            !n.contains("cache", ignoreCase = true)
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

    private fun enrichApkEntries(entries: List<MediaEntry>): List<MediaEntry> {
        if (entries.isEmpty()) return entries
        val pm = context.packageManager
        val installedSet = getInstalledPackageNames()
        return entries.map { entry ->
            if (!entry.extension.equals("apk", ignoreCase = true)) {
                return@map entry.copy(isPackageInstalled = false)
            }
            val pkgInfo = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageArchiveInfo(entry.path, PackageManager.PackageInfoFlags.of(0L))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageArchiveInfo(entry.path, 0)
                }
            }.getOrNull()
            val pkgName = pkgInfo?.packageName.orEmpty()
            val verName = pkgInfo?.versionName.orEmpty()
            val installed = pkgName.isNotBlank() && isPackageInstalledOnDevice(pkgName, installedSet)
            entry.copy(
                packageName = pkgName,
                versionName = verName,
                isPackageInstalled = installed
            )
        }
    }

    private fun queryImagesFromMediaStore(): List<MediaEntry> {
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
                null,
                null,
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
                    val file = File(path)
                    if (!file.exists()) continue
                    val name = cursor.getString(nameCol) ?: file.name
                    val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id).toString()
                    val bucket = cursor.getString(bucketCol) ?: file.parentFile?.name ?: "Photos"
                    results.add(
                        MediaEntry(
                            id = id,
                            name = name,
                            path = path,
                            contentUri = uri,
                            size = cursor.getLong(sizeCol).takeIf { it > 0 } ?: file.length(),
                            dateModified = cursor.getLong(dateCol) * 1000L,
                            albumName = bucket,
                            folderPath = file.parentFile?.absolutePath.orEmpty()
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
                    val file = File(path)
                    if (!file.exists()) continue
                    val name = cursor.getString(nameCol) ?: file.name
                    val uri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id).toString()
                    results.add(
                        MediaEntry(
                            id = id,
                            name = name,
                            path = path,
                            contentUri = uri,
                            size = cursor.getLong(sizeCol).takeIf { it > 0 } ?: file.length(),
                            dateModified = cursor.getLong(dateCol) * 1000L,
                            durationMs = cursor.getLong(durCol),
                            albumName = cursor.getString(bucketCol) ?: file.parentFile?.name ?: "Videos",
                            folderPath = file.parentFile?.absolutePath.orEmpty()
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
                    val file = File(path)
                    if (!file.exists()) continue
                    val name = cursor.getString(nameCol) ?: file.name
                    val uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id).toString()
                    val artist = if (artistCol >= 0) cursor.getString(artistCol).orEmpty() else ""
                    results.add(
                        MediaEntry(
                            id = id,
                            name = name,
                            path = path,
                            contentUri = uri,
                            size = cursor.getLong(sizeCol).takeIf { it > 0 } ?: file.length(),
                            dateModified = cursor.getLong(dateCol) * 1000L,
                            durationMs = cursor.getLong(durCol),
                            folderPath = file.parentFile?.absolutePath.orEmpty(),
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
        val projection = arrayOf(
            MediaStore.Files.FileColumns.DATA,
            MediaStore.Files.FileColumns.DISPLAY_NAME
        )
        runCatching {
            context.contentResolver.query(
                uri,
                projection,
                null,
                null,
                "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC"
            )?.use { cursor ->
                val dataCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATA)
                while (cursor.moveToNext() && results.size < 3000) {
                    val path = cursor.getString(dataCol) ?: continue
                    val ext = path.substringAfterLast('.', "").lowercase()
                    if (ext in extensions) {
                        val f = File(path)
                        if (f.exists() && f.isFile) results.add(f)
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
                            !n.contains("cache", ignoreCase = true)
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

    private fun mergeAndDedupeFiles(primary: List<File>, secondary: List<File>): List<MediaEntry> {
        val map = LinkedHashMap<String, File>()
        for (f in primary) map[f.absolutePath] = f
        for (f in secondary) map.putIfAbsent(f.absolutePath, f)
        return map.values
            .sortedByDescending { it.lastModified() }
            .mapIndexed { idx, file ->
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
    }

    companion object {
        private const val KEY_TRASH_MAP = "trash_origin_map"
        private const val KEY_SAFE_MAP = "safe_origin_map"
        private const val KEY_RECENT_SEARCHES = "recent_search_queries"
        private const val KEY_DASHBOARD_SNAPSHOT = "dashboard_stats_snapshot_v1"
        private const val KEY_DASHBOARD_DIRTY = "dashboard_stats_dirty_v1"
        private const val KEY_TAGS_LIST = "file_manager_tags_v1"
        private const val KEY_TAG_ASSIGNMENTS = "file_manager_tag_assignments_v1"
        private const val KEY_FILE_SORT_OPTION = "file_manager_sort_option_v1"

        private val videoThumbCache = object : LruCache<String, Bitmap>(6 * 1024) {
            override fun sizeOf(key: String, value: Bitmap): Int {
                return (value.allocationByteCount / 1024).coerceAtLeast(1)
            }
        }

        fun resolveSortOption(raw: String?): FileSortOption {
            if (raw.isNullOrBlank()) return FileSortOption.NAME_ASC
            return FileSortOption.entries.firstOrNull { it.name == raw } ?: FileSortOption.NAME_ASC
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
        val VIDEO_EXTENSIONS = setOf("mp4", "mkv", "webm", "avi", "mov", "3gp", "m4v")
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
                FileSortOption.SIZE_DESC -> compareBy<File>({ !it.isDirectory }, { -it.length() }, { it.name.lowercase() })
                FileSortOption.TYPE -> compareBy<File>({ !it.isDirectory }, { it.extension.lowercase() }, { it.name.lowercase() })
            }
            return files.sortedWith(comparator)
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
