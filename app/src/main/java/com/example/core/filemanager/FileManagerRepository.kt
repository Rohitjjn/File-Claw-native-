package com.example.core.filemanager

import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.media.MediaScannerConnection
import android.media.ThumbnailUtils
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import androidx.core.content.ContextCompat
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import com.example.core.io.BatchFileOperations
import com.example.core.security.PathGuard
import com.example.ui.filemanager.CategoryCounts
import com.example.ui.filemanager.DeviceStorageStats
import com.example.ui.filemanager.FileManagerCategory
import com.example.ui.filemanager.FileSortOption
import com.example.ui.filemanager.MediaEntry
import com.example.ui.filemanager.PhotoAlbum
import com.example.ui.filemanager.SearchSortOption
import com.example.ui.filemanager.SearchTypeFilter
import com.example.ui.filemanager.StorageBreakdown
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Pure Android storage & MediaStore repository powering the File Manager UI.
 * Combines OS MediaStore indices with real filesystem scanning, encrypted Private Safe,
 * and safe batch operations.
 */
class FileManagerRepository(private val context: Context) {

    private val metaPrefs = context.getSharedPreferences("file_manager_meta", Context.MODE_PRIVATE)
    val vaultAuthManager = VaultAuthManager(context)
    val vaultCrypto = PrivateVaultCrypto(context)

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

    suspend fun getStorageStats(): DeviceStorageStats = withContext(Dispatchers.IO) {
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
        val photos = loadAllPhotos().sumOf { it.size.coerceAtLeast(0L) }
        val videos = loadAllVideos().sumOf { it.size.coerceAtLeast(0L) }
        val audio = loadAllAudio().sumOf { it.size.coerceAtLeast(0L) }
        val docs = (loadCategoryEntries(FileManagerCategory.DOCUMENTS).sumOf { it.size.coerceAtLeast(0L) } +
            loadCategoryEntries(FileManagerCategory.APKS).sumOf { it.size.coerceAtLeast(0L) } +
            loadCategoryEntries(FileManagerCategory.ARCHIVES).sumOf { it.size.coerceAtLeast(0L) })
        val safeBytes = privateSafeDir.listFiles()
            ?.filter { !it.name.startsWith(".") }
            ?.sumOf { it.length().coerceAtLeast(0L) }
            ?: 0L
        StorageBreakdown(
            photosBytes = photos,
            videosBytes = videos,
            audioBytes = audio,
            docsAndOtherBytes = docs,
            safeBytes = safeBytes
        )
    }

    suspend fun getCategoryCounts(): CategoryCounts = withContext(Dispatchers.IO) {
        val photos = queryMediaStoreCount(MediaStore.Images.Media.EXTERNAL_CONTENT_URI)
            ?: scanExtensionFiles(IMAGE_EXTENSIONS).size
        val videos = queryMediaStoreCount(MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
            ?: scanExtensionFiles(VIDEO_EXTENSIONS).size
        val audio = queryMediaStoreCount(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI)
            ?: scanExtensionFiles(AUDIO_EXTENSIONS).size

        val docFiles = loadCategoryEntries(FileManagerCategory.DOCUMENTS)
        val apkFiles = loadCategoryEntries(FileManagerCategory.APKS)
        val archiveFiles = loadCategoryEntries(FileManagerCategory.ARCHIVES)

        val trashCount = trashDir.listFiles()?.count { !it.name.startsWith(".") } ?: 0
        val safeCount = privateSafeDir.listFiles()?.count {
            !it.name.startsWith(".") && (it.name.endsWith(PrivateVaultCrypto.VAULT_EXTENSION) || !it.name.startsWith(".tmp"))
        } ?: 0

        CategoryCounts(
            photos = photos,
            videos = videos,
            audio = audio,
            documents = docFiles.size,
            apks = apkFiles.size,
            archives = archiveFiles.size,
            trash = trashCount,
            safe = safeCount
        )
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
        when (category) {
            FileManagerCategory.PHOTOS -> loadAllPhotos()
            FileManagerCategory.VIDEOS -> loadAllVideos()
            FileManagerCategory.AUDIO -> loadAllAudio()
            FileManagerCategory.DOCUMENTS -> mergeAndDedupeFiles(
                queryFilesByExtensionMediaStore(DOCUMENT_EXTENSIONS),
                scanExtensionFiles(DOCUMENT_EXTENSIONS)
            )
            FileManagerCategory.APKS -> mergeAndDedupeFiles(
                queryFilesByExtensionMediaStore(APK_EXTENSIONS),
                scanExtensionFiles(APK_EXTENSIONS)
            )
            FileManagerCategory.ARCHIVES -> mergeAndDedupeFiles(
                queryFilesByExtensionMediaStore(ARCHIVE_EXTENSIONS),
                scanExtensionFiles(ARCHIVE_EXTENSIONS)
            )
        }
    }

    suspend fun listDirectory(
        dir: File,
        sort: FileSortOption,
        showHidden: Boolean = false
    ): List<File> = withContext(Dispatchers.IO) {
        val raw = dir.listFiles()?.filter { showHidden || !it.name.startsWith(".") } ?: emptyList()
        sortFiles(raw, sort)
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
            if (matches.size >= 400) break
            runCatching {
                root.walkTopDown()
                    .maxDepth(7)
                    .onEnter { d ->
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
            res
        }

    suspend fun moveItems(files: List<File>, destinationDir: File): BatchFileOperations.BatchOperationResult =
        withContext(Dispatchers.IO) {
            val oldPaths = files.map { it.absolutePath }
            val res = BatchFileOperations.moveFiles(files, destinationDir, overwrite = false)
            scanMediaPaths(oldPaths + res.affectedFiles.map { it.absolutePath })
            res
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
            result
        }

    suspend fun restoreFromTrash(files: List<File>): BatchFileOperations.BatchOperationResult =
        withContext(Dispatchers.IO) {
            val res = restoreManagedFiles(files, KEY_TRASH_MAP, resolveDownloadsDir())
            scanMediaPaths(res.affectedFiles.map { it.absolutePath })
            res
        }

    suspend fun emptyTrash(): BatchFileOperations.BatchOperationResult = withContext(Dispatchers.IO) {
        val items = trashDir.listFiles()?.toList().orEmpty()
        val result = BatchFileOperations.deleteFiles(items)
        clearMetadata(KEY_TRASH_MAP)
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
            BatchFileOperations.BatchOperationResult(
                action = BatchFileOperations.BatchAction.MOVE,
                totalCount = files.size,
                successfulCount = encryptedFiles.size,
                failedCount = files.size - encryptedFiles.size,
                errors = errors,
                affectedFiles = encryptedFiles
            )
        }

    suspend fun listVaultEntries(sort: FileSortOption = FileSortOption.DATE_DESC): List<VaultEntry> =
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
            when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !entry.contentUri.isNullOrBlank() -> {
                    context.contentResolver.loadThumbnail(Uri.parse(entry.contentUri), Size(320, 240), null)
                }
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && f.exists() -> {
                    ThumbnailUtils.createVideoThumbnail(f, Size(320, 240), null)
                }
                f.exists() -> {
                    val retriever = MediaMetadataRetriever()
                    try {
                        retriever.setDataSource(f.absolutePath)
                        retriever.getFrameAtTime(1_000_000L)
                    } finally {
                        retriever.release()
                    }
                }
                else -> null
            }
        }.getOrNull()
        if (bmp != null) videoThumbCache.put(entry.path, bmp)
        bmp
    }

    private fun queryMediaStoreCount(contentUri: Uri): Int? {
        return runCatching {
            context.contentResolver.query(
                contentUri,
                arrayOf(MediaStore.MediaColumns._ID),
                null,
                null,
                null
            )?.use { cursor ->
                cursor.count.takeIf { it > 0 }
            }
        }.getOrNull()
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

        private val videoThumbCache = LruCache<String, Bitmap>(64)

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
