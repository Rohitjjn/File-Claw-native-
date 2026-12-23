package com.example.data.filemanager

import com.example.domain.filemanager.DirectoryListingResult
import com.example.domain.filemanager.FileItem
import com.example.domain.filemanager.StoragePermissionManager
import com.example.ui.filemanager.FileSortOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Direct filesystem directory browser returning lightweight immutable [FileItem] domain models
 * on [Dispatchers.IO], with automatic SAF [DocumentFile] fallback for restricted Android 11+ paths.
 */
class FileSystemBrowser(
    private val permissionManager: StoragePermissionManager
) {

    suspend fun listDirectory(
        dir: File,
        sortOption: FileSortOption = FileSortOption.NAME_ASC,
        showHidden: Boolean = false,
        safVolumeId: String? = null,
        safVolumeRoot: String? = null
    ): DirectoryListingResult = withContext(Dispatchers.IO) {
        val isRestricted = StoragePermissionManager.isScopedRestrictedDirectoryPath(dir.absolutePath)

        // Check direct java.io.File listing first unless we know API 30+ blocks it
        val rawFiles = if (!isRestricted) {
            dir.listFiles()
        } else {
            // Try SAF DocumentFile first on Android 11+ Android/data & Android/obb
            val safDir = permissionManager.resolveAuthorizedSafDirectory(dir)
            if (safDir != null) {
                val safItems = permissionManager.listSafDirectory(safDir, showHidden)
                return@withContext DirectoryListingResult(
                    items = sortFileItems(safItems, sortOption),
                    isRestrictedPath = true,
                    requiresSafAuthorization = false,
                    activeSafUri = safDir.uri.toString()
                )
            }
            dir.listFiles()
        }

        if (rawFiles == null && (isRestricted || !safVolumeId.isNullOrBlank())) {
            if (!safVolumeId.isNullOrBlank() && !safVolumeRoot.isNullOrBlank()) {
                val safVolDir = permissionManager.resolveAuthorizedSafVolumeDirectory(dir, safVolumeId, safVolumeRoot)
                if (safVolDir != null) {
                    val safItems = permissionManager.listSafDirectory(safVolDir, showHidden)
                    return@withContext DirectoryListingResult(
                        items = sortFileItems(safItems, sortOption),
                        isRestrictedPath = true,
                        requiresSafAuthorization = false,
                        activeSafUri = safVolDir.uri.toString()
                    )
                }
            }
            return@withContext DirectoryListingResult(
                items = emptyList(),
                isRestrictedPath = true,
                requiresSafAuthorization = true,
                activeSafUri = null
            )
        }

        val items = (rawFiles ?: emptyArray())
            .asSequence()
            .filter { showHidden || !it.name.startsWith(".") }
            .filterNot { TrashVaultPolicy.isTrashPath(it.absolutePath) }
            .map { file ->
                val isDir = file.isDirectory
                FileItem(
                    id = file.absolutePath,
                    name = file.name,
                    path = file.absolutePath,
                    isDirectory = isDir,
                    sizeBytes = if (isDir) 0L else file.length().coerceAtLeast(0L),
                    lastModifiedMs = file.lastModified().coerceAtLeast(0L),
                    extension = if (isDir) "" else file.extension.lowercase(),
                    isHidden = file.name.startsWith(".")
                )
            }
            .toList()

        DirectoryListingResult(
            items = sortFileItems(items, sortOption),
            isRestrictedPath = isRestricted,
            requiresSafAuthorization = false
        )
    }

    companion object {
        const val DEFAULT_CHUNK_SIZE = 120

        fun nextVisibleChunkLimit(
            totalCount: Int,
            currentLimit: Int,
            lastVisibleIndex: Int,
            chunkSize: Int = DEFAULT_CHUNK_SIZE
        ): Int {
            if (totalCount <= 0) return 0
            val baseline = currentLimit.coerceAtLeast(chunkSize).coerceAtMost(totalCount)
            if (baseline >= totalCount) return totalCount
            return if (lastVisibleIndex >= baseline - 24) {
                (baseline + chunkSize).coerceAtMost(totalCount)
            } else {
                baseline
            }
        }

        fun sortFileItems(items: List<FileItem>, sortOption: FileSortOption): List<FileItem> {
            val comparator = when (sortOption) {
                FileSortOption.NAME_ASC -> compareBy<FileItem>({ !it.isDirectory }, { it.name.lowercase() })
                FileSortOption.DATE_DESC -> compareBy<FileItem>({ !it.isDirectory }, { -it.lastModifiedMs }, { it.name.lowercase() })
                FileSortOption.DATE_ASC -> compareBy<FileItem>({ !it.isDirectory }, { it.lastModifiedMs }, { it.name.lowercase() })
                FileSortOption.SIZE_DESC -> compareBy<FileItem>({ !it.isDirectory }, { -it.sizeBytes }, { it.name.lowercase() })
                FileSortOption.TYPE -> compareBy<FileItem>({ !it.isDirectory }, { it.extension.lowercase() }, { it.name.lowercase() })
                FileSortOption.FILENAME_MIXED -> Comparator<FileItem> { a, b ->
                    when {
                        a.isDirectory && !b.isDirectory -> -1
                        !a.isDirectory && b.isDirectory -> 1
                        a.isDirectory && b.isDirectory -> a.name.lowercase().compareTo(b.name.lowercase())
                        else -> b.lastModifiedMs.compareTo(a.lastModifiedMs).takeIf { it != 0 }
                            ?: a.name.lowercase().compareTo(b.name.lowercase())
                    }
                }
            }
            return items.sortedWith(comparator)
        }
    }
}
