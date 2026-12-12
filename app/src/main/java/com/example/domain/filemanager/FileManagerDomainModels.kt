package com.example.domain.filemanager

import java.io.File

/**
 * High-level storage categories surfaced by MediaStore and the File Manager dashboard.
 */
enum class StorageCategory(val displayName: String) {
    IMAGES("Photos"),
    VIDEOS("Videos"),
    AUDIO("Audio"),
    DOCUMENTS("Documents"),
    APKS("APKs"),
    ARCHIVES("Archives")
}

/**
 * Lightweight, immutable domain representation of a filesystem or SAF entry.
 * Deliberately excludes bitmap/content payloads so directory listings of 5,000+ entries remain safe on 4GB RAM devices.
 */
data class FileItem(
    val id: String,
    val name: String,
    val path: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val extension: String,
    val mimeType: String? = null,
    val contentUri: String? = null,
    val isHidden: Boolean = name.startsWith("."),
    val isSafDocument: Boolean = false
) {
    fun toFileOrNull(): File? = if (isSafDocument || path.isBlank()) null else File(path)
}

/**
 * Exact item count and cumulative byte footprint for a single [StorageCategory].
 */
data class CategoryStat(
    val count: Int = 0,
    val totalBytes: Long = 0L
)

/**
 * Snapshot of all 6 MediaStore categories paired with the external volume generation token.
 */
data class CachedCategoryStats(
    val images: CategoryStat = CategoryStat(),
    val videos: CategoryStat = CategoryStat(),
    val audio: CategoryStat = CategoryStat(),
    val documents: CategoryStat = CategoryStat(),
    val apks: CategoryStat = CategoryStat(),
    val archives: CategoryStat = CategoryStat(),
    val mediaStoreGeneration: Long = -1L,
    val updatedAtMs: Long = 0L
) {
    val totalCategoryCount: Int
        get() = images.count + videos.count + audio.count + documents.count + apks.count + archives.count

    fun statFor(category: StorageCategory): CategoryStat = when (category) {
        StorageCategory.IMAGES -> images
        StorageCategory.VIDEOS -> videos
        StorageCategory.AUDIO -> audio
        StorageCategory.DOCUMENTS -> documents
        StorageCategory.APKS -> apks
        StorageCategory.ARCHIVES -> archives
    }

    fun applyDelta(category: StorageCategory, countDelta: Int, bytesDelta: Long): CachedCategoryStats {
        fun CategoryStat.adjust(): CategoryStat = CategoryStat(
            count = (count + countDelta).coerceAtLeast(0),
            totalBytes = (totalBytes + bytesDelta).coerceAtLeast(0L)
        )
        return when (category) {
            StorageCategory.IMAGES -> copy(images = images.adjust())
            StorageCategory.VIDEOS -> copy(videos = videos.adjust())
            StorageCategory.AUDIO -> copy(audio = audio.adjust())
            StorageCategory.DOCUMENTS -> copy(documents = documents.adjust())
            StorageCategory.APKS -> copy(apks = apks.adjust())
            StorageCategory.ARCHIVES -> copy(archives = archives.adjust())
        }
    }
}

/**
 * Conflict resolution policy applied when copying or moving into a folder containing a matching filename.
 */
enum class ConflictPolicy(val title: String, val subtitle: String) {
    REPLACE(
        title = "Replace",
        subtitle = "Overwrite existing files with the same name"
    ),
    SKIP(
        title = "Skip",
        subtitle = "Keep existing files and skip conflicting items"
    ),
    KEEP_BOTH(
        title = "Keep both",
        subtitle = "Auto-rename copies as filename (1).ext"
    )
}

enum class FileOperationType(val label: String) {
    COPY("Copying"),
    MOVE("Moving"),
    DELETE("Deleting"),
    EXTRACT("Extracting"),
    COMPRESS("Compressing")
}

/**
 * Real-time progress snapshot shared between WorkManager foreground execution and the Compose progress sheet.
 */
data class FileOperationProgress(
    val workId: String,
    val operationType: FileOperationType,
    val totalCount: Int,
    val completedCount: Int,
    val copiedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val currentFileName: String,
    val progressPercent: Int,
    val isRunning: Boolean,
    val isFinished: Boolean,
    val isCancelled: Boolean = false,
    val successfulCount: Int = 0,
    val skippedCount: Int = 0,
    val failedCount: Int = 0,
    val errorMessage: String? = null,
    val affectedPaths: List<String> = emptyList(),
    val extractedDestPath: String? = null,
    val destinationFolderPath: String? = null
)

/**
 * Effective scoped storage access tier detected by [StoragePermissionManager].
 */
enum class StorageAccessLevel {
    FULL_ACCESS,
    GRANULAR_MEDIA,
    NO_ACCESS
}

/**
 * Persisted SAF tree URI grant covering restricted directories such as Android/data or Android/obb.
 */
data class SafTreeGrant(
    val uriString: String,
    val displayLabel: String,
    val canRead: Boolean,
    val canWrite: Boolean
)

/**
 * Result of browsing a directory via direct [File] I/O or SAF [DocumentFile].
 */
data class DirectoryListingResult(
    val items: List<FileItem>,
    val isRestrictedPath: Boolean = false,
    val requiresSafAuthorization: Boolean = false,
    val activeSafUri: String? = null
)
