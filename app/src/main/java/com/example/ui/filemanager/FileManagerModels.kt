package com.example.ui.filemanager

import java.io.File

enum class FileManagerCategory(val title: String) {
    PHOTOS("Photos"),
    VIDEOS("Videos"),
    AUDIO("Audio"),
    DOCUMENTS("Documents"),
    APKS("APKs"),
    ARCHIVES("Archives")
}

enum class FileSortOption(val label: String) {
    NAME_ASC("Name (A–Z)"),
    DATE_DESC("Newest first"),
    SIZE_DESC("Largest first"),
    TYPE("Type")
}

data class DeviceStorageStats(
    val totalBytes: Long = 0L,
    val freeBytes: Long = 0L,
    val usedBytes: Long = 0L
) {
    val usedFraction: Float
        get() = if (totalBytes > 0L) (usedBytes.toDouble() / totalBytes.toDouble()).toFloat().coerceIn(0f, 1f) else 0f
}

data class StorageBreakdown(
    val photosBytes: Long = 0L,
    val videosBytes: Long = 0L,
    val audioBytes: Long = 0L,
    val docsAndOtherBytes: Long = 0L,
    val safeBytes: Long = 0L
)

enum class SearchTypeFilter(val label: String) {
    ALL("All"),
    IMAGES("Photos"),
    VIDEOS("Videos"),
    AUDIO("Audio"),
    DOCUMENTS("Docs"),
    APKS("APKs"),
    ARCHIVES("Archives"),
    FOLDERS("Folders")
}

enum class SearchSortOption(val label: String) {
    RELEVANCE("Relevance"),
    DATE_DESC("Newest"),
    SIZE_DESC("Largest"),
    NAME_ASC("Name A–Z")
}

data class CategoryCounts(
    val photos: Int = 0,
    val videos: Int = 0,
    val audio: Int = 0,
    val documents: Int = 0,
    val apks: Int = 0,
    val archives: Int = 0,
    val trash: Int = 0,
    val safe: Int = 0
)

data class PhotoAlbum(
    val id: String,
    val name: String,
    val folderPath: String,
    val coverPath: String,
    val coverUri: String?,
    val count: Int,
    val latestModified: Long
)

data class MediaEntry(
    val id: Long,
    val name: String,
    val path: String,
    val contentUri: String?,
    val size: Long,
    val dateModified: Long,
    val durationMs: Long = 0L,
    val albumName: String = "",
    val folderPath: String = "",
    val artist: String = ""
) {
    val extension: String get() = name.substringAfterLast('.', "").lowercase()
    fun toFile(): File = File(path)
}

sealed interface FileManagerRoute {
    data object Dashboard : FileManagerRoute
    data object PhotoAlbums : FileManagerRoute
    data class AlbumPhotos(val album: PhotoAlbum) : FileManagerRoute
    data class CategoryList(val category: FileManagerCategory) : FileManagerRoute
    data class FolderBrowser(val path: String, val title: String) : FileManagerRoute
    data object PrivateSafe : FileManagerRoute
    data object Trash : FileManagerRoute
    data class SearchResults(val query: String) : FileManagerRoute
}
