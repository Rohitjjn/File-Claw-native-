package com.example.ui.filemanager

import com.example.domain.filemanager.CleanCategoryType
import org.json.JSONObject
import java.io.File

enum class FileManagerCategory(val title: String) {
    PHOTOS("Photos"),
    VIDEOS("Videos"),
    AUDIO("Audio"),
    DOCUMENTS("Documents"),
    APKS("APKs"),
    ARCHIVES("Archives")
}

enum class ApkInstallTab(val label: String) {
    NOT_INSTALLED("Not Installed"),
    INSTALLED("Installed")
}

enum class FileSortOption(val label: String) {
    NAME_ASC("Name (A–Z)"),
    DATE_DESC("Date modified"),
    SIZE_DESC("Largest first"),
    TYPE("Type")
}

enum class CategoryViewMode(val label: String) {
    LIST("List view"),
    GRID("Grid view")
}

enum class TrashSortOption(val label: String) {
    TIME_TO_DELETE("Time to deletion"),
    DATE_DELETED_DESC("Recently deleted"),
    NAME_ASC("Name (A–Z)"),
    SIZE_DESC("Largest first")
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

data class DashboardSnapshot(
    val storageStats: DeviceStorageStats = DeviceStorageStats(),
    val storageBreakdown: StorageBreakdown = StorageBreakdown(),
    val categoryCounts: CategoryCounts = CategoryCounts(),
    val updatedAtMs: Long = 0L
) {
    fun isFresh(nowMs: Long = System.currentTimeMillis(), ttlMs: Long = DEFAULT_TTL_MS): Boolean {
        if (updatedAtMs <= 0L || storageStats.totalBytes <= 0L) return false
        return (nowMs - updatedAtMs) in 0L..ttlMs
    }

    fun toJsonString(): String {
        val obj = JSONObject()
        obj.put("updatedAtMs", updatedAtMs)
        obj.put("totalBytes", storageStats.totalBytes)
        obj.put("freeBytes", storageStats.freeBytes)
        obj.put("usedBytes", storageStats.usedBytes)
        obj.put("photosBytes", storageBreakdown.photosBytes)
        obj.put("videosBytes", storageBreakdown.videosBytes)
        obj.put("audioBytes", storageBreakdown.audioBytes)
        obj.put("docsBytes", storageBreakdown.docsAndOtherBytes)
        obj.put("safeBytes", storageBreakdown.safeBytes)
        obj.put("photosCount", categoryCounts.photos)
        obj.put("videosCount", categoryCounts.videos)
        obj.put("audioCount", categoryCounts.audio)
        obj.put("documentsCount", categoryCounts.documents)
        obj.put("apksCount", categoryCounts.apks)
        obj.put("archivesCount", categoryCounts.archives)
        obj.put("trashCount", categoryCounts.trash)
        obj.put("safeCount", categoryCounts.safe)
        return obj.toString()
    }

    companion object {
        const val DEFAULT_TTL_MS = 45_000L

        fun fromJsonString(raw: String?): DashboardSnapshot? {
            if (raw.isNullOrBlank()) return null
            return runCatching {
                val obj = JSONObject(raw)
                DashboardSnapshot(
                    storageStats = DeviceStorageStats(
                        totalBytes = obj.optLong("totalBytes", 0L),
                        freeBytes = obj.optLong("freeBytes", 0L),
                        usedBytes = obj.optLong("usedBytes", 0L)
                    ),
                    storageBreakdown = StorageBreakdown(
                        photosBytes = obj.optLong("photosBytes", 0L),
                        videosBytes = obj.optLong("videosBytes", 0L),
                        audioBytes = obj.optLong("audioBytes", 0L),
                        docsAndOtherBytes = obj.optLong("docsBytes", 0L),
                        safeBytes = obj.optLong("safeBytes", 0L)
                    ),
                    categoryCounts = CategoryCounts(
                        photos = obj.optInt("photosCount", 0),
                        videos = obj.optInt("videosCount", 0),
                        audio = obj.optInt("audioCount", 0),
                        documents = obj.optInt("documentsCount", 0),
                        apks = obj.optInt("apksCount", 0),
                        archives = obj.optInt("archivesCount", 0),
                        trash = obj.optInt("trashCount", 0),
                        safe = obj.optInt("safeCount", 0)
                    ),
                    updatedAtMs = obj.optLong("updatedAtMs", 0L)
                )
            }.getOrNull()
        }
    }
}

data class PhotoAlbum(
    val id: String,
    val name: String,
    val folderPath: String,
    val coverPath: String,
    val coverUri: String?,
    val count: Int,
    val latestModified: Long,
    val bucketId: String? = null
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
    val artist: String = "",
    val packageName: String = "",
    val versionName: String = "",
    val isPackageInstalled: Boolean? = null
) {
    val extension: String get() = name.substringAfterLast('.', "").lowercase()
    fun toFile(): File = File(path)
}

data class FileTag(
    val id: String,
    val name: String,
    val colorArgb: Long = 0xFFCC785CL,
    val isDefault: Boolean = false
)

val DEFAULT_FILE_TAGS: List<FileTag> = listOf(
    FileTag(id = "important", name = "Important", colorArgb = 0xFFD93025L, isDefault = true),
    FileTag(id = "work", name = "Work", colorArgb = 0xFF1A73E8L, isDefault = true),
    FileTag(id = "study", name = "Study", colorArgb = 0xFF188038L, isDefault = true)
)

data class SelectionMoreMenuPolicy(
    val showCopy: Boolean,
    val showRename: Boolean,
    val showCompress: Boolean,
    val showExtractHere: Boolean = false,
    val showExtractTo: Boolean = false,
    val showOpenWith: Boolean,
    val showProperties: Boolean
)

fun computeSelectionMoreMenuPolicy(selectedFiles: List<File>): SelectionMoreMenuPolicy {
    val count = selectedFiles.size
    val single = if (count == 1) selectedFiles.firstOrNull() else null
    val allSupportedArchives = count >= 1 && selectedFiles.all {
        com.example.data.filemanager.ArchiveExtractor.isSupportedArchive(it)
    }
    return SelectionMoreMenuPolicy(
        showCopy = count > 0,
        showRename = count == 1,
        showCompress = count > 0,
        showExtractHere = allSupportedArchives,
        showExtractTo = allSupportedArchives,
        showOpenWith = count == 1 && single != null && single.isFile && !single.isDirectory,
        showProperties = count == 1
    )
}

sealed interface FileManagerRoute {
    data object Dashboard : FileManagerRoute
    data object PhotoAlbums : FileManagerRoute
    data class AlbumPhotos(val album: PhotoAlbum) : FileManagerRoute
    data class CategoryList(val category: FileManagerCategory) : FileManagerRoute
    data class FolderBrowser(val path: String, val title: String) : FileManagerRoute
    data class Tags(val selectedTagId: String? = null) : FileManagerRoute
    data object PrivateSafe : FileManagerRoute
    data object Trash : FileManagerRoute
    data object Clean : FileManagerRoute
    data class CleanDetail(val category: CleanCategoryType) : FileManagerRoute
    data class SearchResults(val query: String) : FileManagerRoute

    fun stateKey(): String = when (this) {
        is Dashboard -> "fm_dashboard"
        is PhotoAlbums -> "fm_photo_albums"
        is AlbumPhotos -> "fm_album:${album.id}"
        is CategoryList -> "fm_category:${category.name}"
        is FolderBrowser -> "fm_folder:$path"
        is Tags -> "fm_tags:${selectedTagId.orEmpty()}"
        is PrivateSafe -> "fm_private_safe"
        is Trash -> "fm_trash"
        is Clean -> "fm_clean"
        is CleanDetail -> "fm_clean_detail:${category.name}"
        is SearchResults -> "fm_search"
    }
}

object FileManagerRouteStackSerializer {
    fun toJson(stack: List<FileManagerRoute>): String {
        val sb = StringBuilder()
        sb.append('[')
        stack.forEachIndexed { index, route ->
            if (index > 0) sb.append(',')
            sb.append('{')
            when (route) {
                is FileManagerRoute.Dashboard -> appendField(sb, "type", "dashboard", first = true)
                is FileManagerRoute.PhotoAlbums -> appendField(sb, "type", "photo_albums", first = true)
                is FileManagerRoute.AlbumPhotos -> {
                    appendField(sb, "type", "album_photos", first = true)
                    appendField(sb, "id", route.album.id)
                    appendField(sb, "name", route.album.name)
                    appendField(sb, "folderPath", route.album.folderPath)
                    appendField(sb, "coverPath", route.album.coverPath)
                    appendField(sb, "coverUri", route.album.coverUri ?: "")
                    appendNumberField(sb, "count", route.album.count.toLong())
                    appendNumberField(sb, "latestModified", route.album.latestModified)
                    appendField(sb, "bucketId", route.album.bucketId ?: "")
                }
                is FileManagerRoute.CategoryList -> {
                    appendField(sb, "type", "category_list", first = true)
                    appendField(sb, "category", route.category.name)
                }
                is FileManagerRoute.FolderBrowser -> {
                    appendField(sb, "type", "folder_browser", first = true)
                    appendField(sb, "path", route.path)
                    appendField(sb, "title", route.title)
                }
                is FileManagerRoute.Tags -> {
                    appendField(sb, "type", "tags", first = true)
                    appendField(sb, "selectedTagId", route.selectedTagId ?: "")
                }
                is FileManagerRoute.PrivateSafe -> appendField(sb, "type", "private_safe", first = true)
                is FileManagerRoute.Trash -> appendField(sb, "type", "trash", first = true)
                is FileManagerRoute.Clean -> appendField(sb, "type", "clean", first = true)
                is FileManagerRoute.CleanDetail -> {
                    appendField(sb, "type", "clean_detail", first = true)
                    appendField(sb, "category", route.category.name)
                }
                is FileManagerRoute.SearchResults -> {
                    appendField(sb, "type", "search_results", first = true)
                    appendField(sb, "query", route.query)
                }
            }
            sb.append('}')
        }
        sb.append(']')
        return sb.toString()
    }

    fun fromJson(raw: String?): List<FileManagerRoute> {
        if (raw.isNullOrBlank()) return listOf(FileManagerRoute.Dashboard)
        val parsed = runCatching {
            val objects = parseJsonObjectArray(raw)
            buildList {
                for (map in objects) {
                    val route: FileManagerRoute? = when (map["type"]) {
                        "dashboard" -> FileManagerRoute.Dashboard
                        "photo_albums" -> FileManagerRoute.PhotoAlbums
                        "album_photos" -> FileManagerRoute.AlbumPhotos(
                            PhotoAlbum(
                                id = map["id"].orEmpty(),
                                name = map["name"].orEmpty(),
                                folderPath = map["folderPath"].orEmpty(),
                                coverPath = map["coverPath"].orEmpty(),
                                coverUri = map["coverUri"]?.takeIf { it.isNotBlank() },
                                count = map["count"]?.toIntOrNull() ?: 0,
                                latestModified = map["latestModified"]?.toLongOrNull() ?: 0L,
                                bucketId = map["bucketId"]?.takeIf { it.isNotBlank() }
                            )
                        )
                        "category_list" -> runCatching {
                            FileManagerRoute.CategoryList(FileManagerCategory.valueOf(map["category"].orEmpty()))
                        }.getOrNull()
                        "folder_browser" -> {
                            val p = map["path"].orEmpty()
                            if (p.isNotBlank()) FileManagerRoute.FolderBrowser(p, map["title"]?.ifBlank { "Folder" } ?: "Folder") else null
                        }
                        "tags" -> FileManagerRoute.Tags(map["selectedTagId"]?.takeIf { it.isNotBlank() })
                        "private_safe" -> FileManagerRoute.PrivateSafe
                        "trash" -> FileManagerRoute.Trash
                        "clean" -> FileManagerRoute.Clean
                        "clean_detail" -> runCatching {
                            FileManagerRoute.CleanDetail(CleanCategoryType.valueOf(map["category"].orEmpty()))
                        }.getOrNull()
                        "search_results" -> FileManagerRoute.SearchResults(map["query"].orEmpty())
                        else -> null
                    }
                    if (route != null) add(route)
                }
            }
        }.getOrDefault(emptyList())
        return parsed.ifEmpty { listOf(FileManagerRoute.Dashboard) }
    }

    private fun appendField(sb: StringBuilder, key: String, value: String, first: Boolean = false) {
        if (!first) sb.append(',')
        appendQuoted(sb, key)
        sb.append(':')
        appendQuoted(sb, value)
    }

    private fun appendNumberField(sb: StringBuilder, key: String, value: Long) {
        sb.append(',')
        appendQuoted(sb, key)
        sb.append(':')
        sb.append(value)
    }

    private fun appendQuoted(sb: StringBuilder, value: String) {
        sb.append('"')
        for (ch in value) {
            when (ch) {
                '\\' -> sb.append("\\\\")
                '"' -> sb.append("\\\"")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> sb.append(ch)
            }
        }
        sb.append('"')
    }

    private fun parseJsonObjectArray(raw: String): List<Map<String, String>> {
        var idx = 0
        val len = raw.length
        fun skipWs() {
            while (idx < len && raw[idx].isWhitespace()) idx++
        }
        fun parseString(): String {
            idx++ // skip opening quote
            val out = StringBuilder()
            while (idx < len) {
                val c = raw[idx++]
                if (c == '"') break
                if (c == '\\' && idx < len) {
                    val esc = raw[idx++]
                    when (esc) {
                        '\\' -> out.append('\\')
                        '"' -> out.append('"')
                        '/' -> out.append('/')
                        'n' -> out.append('\n')
                        'r' -> out.append('\r')
                        't' -> out.append('\t')
                        'u' -> {
                            if (idx + 4 <= len) {
                                val hex = raw.substring(idx, idx + 4).toIntOrNull(16)
                                if (hex != null) out.append(hex.toChar())
                                idx += 4
                            }
                        }
                        else -> out.append(esc)
                    }
                } else {
                    out.append(c)
                }
            }
            return out.toString()
        }
        fun parsePrimitiveToken(): String {
            val start = idx
            while (idx < len && raw[idx] != ',' && raw[idx] != '}' && !raw[idx].isWhitespace()) {
                idx++
            }
            return raw.substring(start, idx)
        }
        skipWs()
        if (idx >= len || raw[idx] != '[') return emptyList()
        idx++
        val list = mutableListOf<Map<String, String>>()
        while (idx < len) {
            skipWs()
            if (idx < len && raw[idx] == ']') break
            if (idx < len && raw[idx] == ',') {
                idx++
                continue
            }
            if (idx >= len || raw[idx] != '{') break
            idx++
            val map = mutableMapOf<String, String>()
            while (idx < len) {
                skipWs()
                if (idx < len && raw[idx] == '}') {
                    idx++
                    break
                }
                if (idx < len && raw[idx] == ',') {
                    idx++
                    continue
                }
                if (idx >= len || raw[idx] != '"') break
                val key = parseString()
                skipWs()
                if (idx < len && raw[idx] == ':') idx++
                skipWs()
                val value = if (idx < len && raw[idx] == '"') parseString() else parsePrimitiveToken()
                map[key] = value
            }
            list.add(map)
        }
        return list
    }
}

/**
 * Resolves the updated [FileManagerRoute] stack when tapping a breadcrumb folder path.
 * If [targetPath] already exists in [currentStack], pops back to that entry instead of pushing
 * a duplicate route. Otherwise replaces consecutive trailing FolderBrowser routes starting at
 * the nearest ancestor (or pushes cleanly onto the stack).
 */
fun resolveBreadcrumbPopStack(
    currentStack: List<FileManagerRoute>,
    targetPath: String,
    targetTitle: String
): List<FileManagerRoute> {
    val cleanTarget = targetPath.trimEnd('/').ifEmpty { "/" }
    val existingIndex = currentStack.indexOfLast { route ->
        route is FileManagerRoute.FolderBrowser &&
            route.path.trimEnd('/').ifEmpty { "/" } == cleanTarget
    }
    if (existingIndex >= 0) {
        return currentStack.take(existingIndex + 1)
    }

    val targetRoute = FileManagerRoute.FolderBrowser(
        path = targetPath,
        title = targetTitle.ifBlank { File(targetPath).name.ifBlank { "Internal Storage" } }
    )

    val lastFolderStartIndex = currentStack.indexOfLast { it !is FileManagerRoute.FolderBrowser } + 1
    if (lastFolderStartIndex < currentStack.size) {
        val prefix = currentStack.take(lastFolderStartIndex)
        val folderSegment = currentStack.drop(lastFolderStartIndex)
        val ancestorIdx = folderSegment.indexOfLast { route ->
            route is FileManagerRoute.FolderBrowser &&
                cleanTarget.startsWith(route.path.trimEnd('/') + "/")
        }
        if (ancestorIdx >= 0) {
            return prefix + folderSegment.take(ancestorIdx + 1) + targetRoute
        }
        return prefix + targetRoute
    }
    return currentStack + targetRoute
}

/**
 * Returns true when [path] points to a WhatsApp or WhatsApp Business directory tree
 * (legacy `/WhatsApp`, `/WhatsApp Business`, or scoped `Android/media/com.whatsapp*`).
 */
fun isWhatsAppFolderPath(path: String?): Boolean {
    if (path.isNullOrBlank()) return false
    val norm = path.replace('\\', '/').trimEnd('/').lowercase(java.util.Locale.US)
    if (norm.isEmpty()) return false
    if (norm.contains("/android/media/com.whatsapp.w4b")) return true
    if (norm.contains("/android/media/com.whatsapp")) return true
    if (norm.endsWith("/whatsapp business") || norm.contains("/whatsapp business/")) return true
    if (norm.endsWith("/whatsapp") || norm.contains("/whatsapp/")) return true
    return false
}



