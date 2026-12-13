package com.example.domain.filemanager

import com.example.data.filemanager.TrashVaultPolicy
import java.io.File
import java.util.Locale

enum class CleanCategoryType(
    val title: String,
    val shortTitle: String,
    val description: String
) {
    LARGE_FILES(
        title = "Large files",
        shortTitle = "Large",
        description = "Videos, archives & documents above threshold"
    ),
    DUPLICATES(
        title = "Duplicate files",
        shortTitle = "Duplicates",
        description = "Exact byte-for-byte copies wasting storage"
    ),
    JUNK_AND_EMPTY(
        title = "Junk & empty folders",
        shortTitle = "Junk",
        description = "Temp logs, .thumbnails cache & empty dirs"
    ),
    OLD_DOWNLOADS(
        title = "Old downloads",
        shortTitle = "Downloads",
        description = "Untouched files in Downloads"
    ),
    INSTALLED_APKS(
        title = "Installed APKs",
        shortTitle = "APKs",
        description = "Installer packages already installed"
    ),
    SCREENSHOTS_AND_WHATSAPP(
        title = "Screenshots & WhatsApp",
        shortTitle = "Media",
        description = "Old screenshots and WhatsApp media"
    )
}

enum class LargeFileTypeFilter(val label: String) {
    ALL("All"),
    VIDEOS("Videos"),
    AUDIO("Audio"),
    DOCS("Docs"),
    ARCHIVES("Archives"),
    APKS("APKs"),
    OTHER("Other")
}

enum class DuplicateKeepRule(val label: String) {
    OLDEST("Oldest"),
    NEWEST("Newest"),
    IN_FOLDER("In folder...")
}

enum class CleanHeroState {
    IDLE,
    SCANNING,
    RESULTS,
    ALL_CLEAN
}

enum class CleanDetailSort(val label: String) {
    SIZE_DESC("Largest"),
    DATE_ASC("Oldest"),
    DATE_DESC("Newest"),
    NAME_ASC("Name A–Z")
}

enum class JunkGroupType(
    val title: String,
    val description: String,
    val isSafestQuickClean: Boolean
) {
    EMPTY_FOLDERS(
        title = "Empty folders",
        description = "Directories containing no files or subfolders",
        isSafestQuickClean = true
    ),
    ZERO_BYTE(
        title = "Zero-byte files",
        description = "Corrupted or empty 0 B files",
        isSafestQuickClean = true
    ),
    TEMP_LOGS(
        title = "Temp & log files",
        description = ".tmp, .temp, .log, .cache, .bak files",
        isSafestQuickClean = true
    ),
    THUMBNAILS(
        title = "Thumbnail caches",
        description = "Regenerable files inside .thumbnails folders",
        isSafestQuickClean = true
    ),
    OS_CLUTTER(
        title = "Desktop & OS clutter",
        description = "Thumbs.db, .DS_Store, desktop.ini",
        isSafestQuickClean = true
    ),
    PARTIAL_DOWNLOADS(
        title = "Partial downloads",
        description = ".crdownload, .part, .partial, .download files",
        isSafestQuickClean = false
    )
}

data class CleanCandidateItem(
    val id: Long = 0L,
    val name: String,
    val path: String,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val isDirectory: Boolean = false,
    val mimeType: String? = null,
    val contentUri: String? = null,
    val category: CleanCategoryType,
    val junkGroup: JunkGroupType? = null,
    val duplicateGroupId: String? = null,
    val isOriginalInGroup: Boolean = false,
    val apkPackageName: String = "",
    val apkVersionName: String = "",
    val apkVersionCode: Long = 0L,
    val installedVersionCode: Long? = null,
    val extraLabel: String = ""
) {
    val parentFolderPath: String
        get() = path.substringBeforeLast('/', "")
}

data class DuplicateGroup(
    val groupId: String,
    val sha256: String,
    val sizeBytes: Long,
    val items: List<CleanCandidateItem>,
    val originalPath: String
) {
    val totalBytes: Long
        get() = items.sumOf { it.sizeBytes.coerceAtLeast(0L) }

    val reclaimableBytes: Long
        get() = items.filter { it.path != originalPath }.sumOf { it.sizeBytes.coerceAtLeast(0L) }
}

data class CleanCategorySummary(
    val category: CleanCategoryType,
    val itemCount: Int = 0,
    val totalBytes: Long = 0L,
    val isScanning: Boolean = false,
    val hasScannedOnce: Boolean = false,
    val fromCache: Boolean = false
)

data class CleanEngineUiState(
    val heroState: CleanHeroState = CleanHeroState.IDLE,
    val activeStages: Set<CleanCategoryType> = emptySet(),
    val completedStages: Set<CleanCategoryType> = emptySet(),
    val scanProgressFraction: Float = 0f,
    val lastScanCompletedAtMs: Long = 0L,
    val lastFreedBytes: Long = 0L,
    val lastFreedAtMs: Long = 0L,
    val largeThresholdMb: Int = 50,
    val largeTypeFilter: LargeFileTypeFilter = LargeFileTypeFilter.ALL,
    val oldDownloadsDays: Int = 90,
    val mediaCleanupDays: Int = 30,
    val duplicateKeepRule: DuplicateKeepRule = DuplicateKeepRule.OLDEST,
    val duplicateKeepFolderPath: String = "",
    val ignoredPaths: Set<String> = emptySet(),
    val summaries: Map<CleanCategoryType, CleanCategorySummary> = CleanCategoryType.entries.associateWith {
        CleanCategorySummary(category = it)
    },
    val duplicateGroups: List<DuplicateGroup> = emptyList(),
    val junkItems: List<CleanCandidateItem> = emptyList(),
    val oldDownloadItems: List<CleanCandidateItem> = emptyList(),
    val installedApkItems: List<CleanCandidateItem> = emptyList(),
    val screenshotWhatsappItems: List<CleanCandidateItem> = emptyList(),
    val hasMoreLargeFiles: Boolean = false,
    val scanError: String? = null
) {
    val totalCleanableBytes: Long
        get() = CleanCategoryType.entries.sumOf { cat ->
            val summary = summaries[cat] ?: return@sumOf 0L
            summary.totalBytes.coerceAtLeast(0L)
        }

    val totalCleanableItems: Int
        get() = CleanCategoryType.entries.sumOf { cat ->
            (summaries[cat]?.itemCount ?: 0).coerceAtLeast(0)
        }

    val safestQuickCleanItems: List<CleanCandidateItem>
        get() = junkItems.filter { it.junkGroup?.isSafestQuickClean == true && it.path !in ignoredPaths }

    val safestQuickCleanBytes: Long
        get() = safestQuickCleanItems.sumOf { it.sizeBytes.coerceAtLeast(0L) }
}

/**
 * Pure, unit-testable classification and safety policy rules for the Clean hub.
 */
object CleanScanRules {
    const val ONE_DAY_MS = 24L * 60L * 60L * 1000L
    const val MIN_DUPLICATE_BYTES = 10L * 1024L // 10 KB
    const val QUICK_HASH_SLICE_BYTES = 64 * 1024
    const val SHA256_BUFFER_BYTES = 64 * 1024

    val JUNK_TEMP_EXTENSIONS = setOf("tmp", "temp", "log", "cache", "bak")
    val JUNK_PARTIAL_EXTENSIONS = setOf("crdownload", "part", "partial", "download")
    val OS_CLUTTER_FILENAMES = setOf("thumbs.db", ".ds_store", "desktop.ini")

    private val VIDEO_EXTS = setOf("mp4", "mkv", "webm", "avi", "mov", "3gp", "m4v")
    private val AUDIO_EXTS = setOf("mp3", "wav", "m4a", "aac", "flac", "ogg", "opus", "wma")
    private val DOC_EXTS = setOf(
        "pdf", "doc", "docx", "docm", "dotx", "dotm",
        "xls", "xlsx", "xlsm", "csv", "tsv",
        "ppt", "pptx", "odp", "odt", "ods",
        "txt", "md", "markdown", "rtf", "epub", "log",
        "json", "xml", "html", "htm"
    )
    private val ARCHIVE_EXTS = setOf("zip", "rar", "7z", "tar", "gz", "bz2", "xz", "cbz", "jar")
    private val APK_EXTS = setOf("apk", "aab", "apks", "xapk")
    private val MEDIA_CLEANUP_EXTS = setOf(
        "jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif",
        "mp4", "mkv", "webm", "3gp", "mov", "m4v", "opus", "mp3", "aac", "m4a"
    )
    private val WHATSAPP_DB_OR_BACKUP_REGEX = Regex(
        """(?:^|/)(?:Databases|Backups)(?:/|$)|msgstore.*\.crypt\d*|wa\.db.*|chatsettingsbackup.*""",
        RegexOption.IGNORE_CASE
    )

    fun isProtectedPath(
        path: String?,
        allowThumbnailsDir: Boolean = false,
        privateSafeDirPath: String? = null
    ): Boolean {
        if (path.isNullOrBlank()) return true
        val norm = path.replace('\\', '/').trimEnd('/')
        if (norm.isBlank()) return true
        if (TrashVaultPolicy.isTrashPath(norm)) return true

        val cleanPrivate = privateSafeDirPath?.replace('\\', '/')?.trimEnd('/').orEmpty()
        if (cleanPrivate.isNotEmpty() &&
            (norm.equals(cleanPrivate, ignoreCase = true) ||
                norm.startsWith("$cleanPrivate/", ignoreCase = true))
        ) {
            return true
        }

        val lower = norm.lowercase(Locale.US)
        if (lower == "/" ||
            lower == "/system" || lower.startsWith("/system/") ||
            lower == "/vendor" || lower.startsWith("/vendor/") ||
            lower == "/product" || lower.startsWith("/product/") ||
            lower == "/apex" || lower.startsWith("/apex/") ||
            lower == "/proc" || lower.startsWith("/proc/") ||
            lower == "/sys" || lower.startsWith("/sys/") ||
            lower == "/dev" || lower.startsWith("/dev/") ||
            lower == "/oem" || lower.startsWith("/oem/") ||
            lower == "/odm" || lower.startsWith("/odm/") ||
            lower == "/data/data" || lower.startsWith("/data/data/") ||
            lower == "/data/user" || lower.startsWith("/data/user/") ||
            lower == "/data/user_de" || lower.startsWith("/data/user_de/") ||
            lower == "/data/system" || lower.startsWith("/data/system/") ||
            lower.contains("/android/data/") || lower.endsWith("/android/data") ||
            lower.contains("/android/obb/") || lower.endsWith("/android/obb") ||
            lower.endsWith("/android") ||
            lower.contains("/private_safe/") || lower.endsWith("/private_safe") ||
            lower.contains("/safe_preview_tmp/") || lower.endsWith("/safe_preview_tmp") ||
            lower.contains("/saf_preview_tmp/") || lower.endsWith("/saf_preview_tmp")
        ) {
            return true
        }
        if (WHATSAPP_DB_OR_BACKUP_REGEX.containsMatchIn(norm)) {
            return true
        }
        if (com.example.core.security.PathGuard.isVolumeRootPath(norm)) {
            return true
        }

        val segments = norm.split('/')
        for (seg in segments) {
            if (seg.isEmpty()) continue
            if (com.example.core.security.PathGuard.isSystemJunkFolderName(seg)) return true
            if (seg.equals(".nomedia", ignoreCase = true)) return true
            if (seg.startsWith(".")) {
                if (allowThumbnailsDir && seg.equals(".thumbnails", ignoreCase = true)) {
                    continue
                }
                if (seg.equals(".FileClawTrash", ignoreCase = true)) return true
                // Allow top-level /storage/emulated/0 without dots, skip hidden subdirs
                if (!seg.equals("..", ignoreCase = true)) {
                    return true
                }
            }
        }
        return false
    }

    fun isInsideThumbnailsDir(path: String): Boolean {
        val norm = path.replace('\\', '/')
        return norm.split('/').any { it.equals(".thumbnails", ignoreCase = true) }
    }

    fun isWhatsAppProtectedDatabaseOrBackup(path: String, fileName: String): Boolean {
        val norm = path.replace('\\', '/')
        val lowerName = fileName.lowercase(Locale.US)
        if (lowerName.contains(".crypt") || lowerName.endsWith(".db") || lowerName.contains("msgstore")) {
            return true
        }
        return WHATSAPP_DB_OR_BACKUP_REGEX.containsMatchIn(norm)
    }

    fun classifyJunkFile(
        path: String,
        fileName: String,
        isDirectory: Boolean,
        isEmptyDirectory: Boolean,
        sizeBytes: Long,
        lastModifiedMs: Long,
        nowMs: Long = System.currentTimeMillis()
    ): JunkGroupType? {
        if (fileName.equals(".nomedia", ignoreCase = true)) return null
        val inThumbs = isInsideThumbnailsDir(path)
        if (isProtectedPath(path, allowThumbnailsDir = true)) return null

        // Exclude anything created or modified in the last 24h
        if (lastModifiedMs > 0L && (nowMs - lastModifiedMs) < ONE_DAY_MS) {
            return null
        }

        if (isDirectory) {
            if (isEmptyDirectory &&
                !inThumbs &&
                !isSystemStandardTopFolder(path, fileName) &&
                !com.example.core.security.PathGuard.isProtectedFolder(File(path))
            ) {
                return JunkGroupType.EMPTY_FOLDERS
            }
            return null
        }

        val lowerName = fileName.lowercase(Locale.US)
        if (lowerName in OS_CLUTTER_FILENAMES) {
            return JunkGroupType.OS_CLUTTER
        }
        val ext = lowerName.substringAfterLast('.', "")
        if (ext in JUNK_PARTIAL_EXTENSIONS) {
            return JunkGroupType.PARTIAL_DOWNLOADS
        }
        if (inThumbs) {
            return JunkGroupType.THUMBNAILS
        }
        if (sizeBytes == 0L) {
            return JunkGroupType.ZERO_BYTE
        }
        if (ext in JUNK_TEMP_EXTENSIONS) {
            return JunkGroupType.TEMP_LOGS
        }
        return null
    }

    private fun isSystemStandardTopFolder(path: String, folderName: String): Boolean {
        if (com.example.core.security.PathGuard.isSystemJunkFolderName(folderName)) return true
        val parentPath = path.replace('\\', '/').trimEnd('/').substringBeforeLast('/', "")
        val parentName = parentPath.substringAfterLast('/', "")
        val topStandard = setOf(
            "dcim", "pictures", "movies", "music", "downloads", "download",
            "documents", "alarms", "notifications", "ringtones", "podcasts",
            "audiobooks", "recordings", "android"
        )
        val isVolumeDirectChild = com.example.core.security.PathGuard.isVolumeRootPath(parentPath) ||
            parentName.isBlank() ||
            parentName == "0" ||
            parentName.matches(Regex("[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}"))
        return isVolumeDirectChild && folderName.lowercase(Locale.US) in topStandard
    }

    fun classifyLargeFileType(extension: String, mimeType: String?): LargeFileTypeFilter {
        val ext = extension.trim().removePrefix(".").lowercase(Locale.US)
        val mime = mimeType?.lowercase(Locale.US).orEmpty()
        return when {
            ext in VIDEO_EXTS || mime.startsWith("video/") -> LargeFileTypeFilter.VIDEOS
            ext in AUDIO_EXTS || mime.startsWith("audio/") -> LargeFileTypeFilter.AUDIO
            ext in DOC_EXTS || mime.startsWith("text/") || mime == "application/pdf" -> LargeFileTypeFilter.DOCS
            ext in ARCHIVE_EXTS -> LargeFileTypeFilter.ARCHIVES
            ext in APK_EXTS || mime == "application/vnd.android.package-archive" -> LargeFileTypeFilter.APKS
            else -> LargeFileTypeFilter.OTHER
        }
    }

    fun matchesLargeFileFilter(
        sizeBytes: Long,
        thresholdMb: Int,
        extension: String,
        mimeType: String?,
        filter: LargeFileTypeFilter
    ): Boolean {
        val thresholdBytes = thresholdMb.toLong().coerceAtLeast(1L) * 1024L * 1024L
        if (sizeBytes < thresholdBytes) return false
        if (filter == LargeFileTypeFilter.ALL) return true
        return classifyLargeFileType(extension, mimeType) == filter
    }

    fun isOlderThanDays(lastModifiedMs: Long, days: Int, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (lastModifiedMs <= 0L) return false
        val cutoffMs = days.toLong().coerceAtLeast(1L) * ONE_DAY_MS
        return (nowMs - lastModifiedMs) >= cutoffMs
    }

    fun shouldSuggestInstalledApk(
        apkPackageName: String,
        apkVersionCode: Long,
        installedVersionCode: Long?
    ): Boolean {
        if (apkPackageName.isBlank() || installedVersionCode == null) return false
        if (apkVersionCode <= 0L) return true
        return installedVersionCode >= apkVersionCode
    }

    fun matchesScreenshotOrWhatsAppMedia(path: String, fileName: String): Boolean {
        if (isWhatsAppProtectedDatabaseOrBackup(path, fileName)) return false
        if (isProtectedPath(path, allowThumbnailsDir = false)) return false
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.US)
        if (ext !in MEDIA_CLEANUP_EXTS) return false
        val norm = path.replace('\\', '/').lowercase(Locale.US)
        val isScreenshot = norm.contains("/screenshots/") || fileName.lowercase(Locale.US).startsWith("screenshot")
        val isWhatsAppMedia = norm.contains("/whatsapp images/") ||
            norm.contains("/whatsapp video/") ||
            norm.contains("/whatsapp animated gifs/") ||
            norm.contains("/whatsapp voice notes/") ||
            norm.contains("/whatsapp documents/") ||
            norm.contains("/whatsapp/media/") ||
            norm.contains("/whatsapp business/media/")
        return isScreenshot || isWhatsAppMedia
    }

    fun chooseDuplicateOriginal(
        items: List<CleanCandidateItem>,
        keepRule: DuplicateKeepRule,
        keepFolderPath: String = ""
    ): CleanCandidateItem? {
        if (items.isEmpty()) return null
        val cleanFolder = keepFolderPath.replace('\\', '/').trimEnd('/')
        if (keepRule == DuplicateKeepRule.IN_FOLDER && cleanFolder.isNotBlank()) {
            val folderMatches = items.filter { item ->
                val normParent = item.parentFolderPath.replace('\\', '/').trimEnd('/')
                normParent.equals(cleanFolder, ignoreCase = true) ||
                    normParent.startsWith("$cleanFolder/", ignoreCase = true)
            }
            if (folderMatches.isNotEmpty()) {
                return folderMatches.minWithOrNull(
                    compareBy<CleanCandidateItem> { it.lastModifiedMs }.thenBy { it.path.lowercase(Locale.US) }
                )
            }
        }
        return when (keepRule) {
            DuplicateKeepRule.NEWEST -> items.maxWithOrNull(
                compareBy<CleanCandidateItem> { it.lastModifiedMs }.thenByDescending { it.path.lowercase(Locale.US) }
            )
            DuplicateKeepRule.OLDEST, DuplicateKeepRule.IN_FOLDER -> items.minWithOrNull(
                compareBy<CleanCandidateItem> { it.lastModifiedMs }.thenBy { it.path.lowercase(Locale.US) }
            )
        }
    }

    fun applyKeepRuleToGroup(
        group: DuplicateGroup,
        keepRule: DuplicateKeepRule,
        keepFolderPath: String = ""
    ): DuplicateGroup {
        val chosen = chooseDuplicateOriginal(group.items, keepRule, keepFolderPath) ?: return group
        val updatedItems = group.items.map { item ->
            item.copy(
                isOriginalInGroup = item.path == chosen.path,
                extraLabel = if (item.path == chosen.path) "Original" else "Duplicate copy"
            )
        }.sortedWith(compareByDescending<CleanCandidateItem> { it.isOriginalInGroup }.thenBy { it.lastModifiedMs })
        return group.copy(
            items = updatedItems,
            originalPath = chosen.path
        )
    }

    fun selectExtraDuplicatePaths(
        groups: List<DuplicateGroup>,
        keepRule: DuplicateKeepRule,
        keepFolderPath: String = ""
    ): Set<String> {
        val extras = LinkedHashSet<String>()
        for (rawGroup in groups) {
            val resolved = applyKeepRuleToGroup(rawGroup, keepRule, keepFolderPath)
            if (resolved.items.size <= 1) continue
            resolved.items.forEach { item ->
                if (item.path != resolved.originalPath) {
                    extras.add(item.path)
                }
            }
        }
        return extras
    }

    /**
     * Pure 3-stage duplicate grouping pipeline testable on any file set without Android Context.
     */
    fun <T> findDuplicateGroupsStagePipeline(
        candidates: List<T>,
        sizeSelector: (T) -> Long,
        quickHashProvider: (T) -> String?,
        sha256Provider: (T) -> String?
    ): Map<String, List<T>> {
        // Stage 1: Group strictly by exact size (>= 10 KB)
        val bySize = candidates
            .filter { sizeSelector(it) >= MIN_DUPLICATE_BYTES }
            .groupBy(sizeSelector)
            .filterValues { it.size > 1 }
        if (bySize.isEmpty()) return emptyMap()

        // Stage 2: Partial quick hash (first 64 KB + last 64 KB + size)
        val byQuick = LinkedHashMap<String, MutableList<T>>()
        for ((size, sameSize) in bySize) {
            for (item in sameSize) {
                val qh = quickHashProvider(item) ?: continue
                byQuick.getOrPut("$size|$qh") { mutableListOf() }.add(item)
            }
        }
        val quickCandidates = byQuick.values.filter { it.size > 1 }
        if (quickCandidates.isEmpty()) return emptyMap()

        // Stage 3: Full streaming SHA-256 verification
        val bySha256 = LinkedHashMap<String, MutableList<T>>()
        for (bucket in quickCandidates) {
            for (item in bucket) {
                val digest = sha256Provider(item) ?: continue
                bySha256.getOrPut("${sizeSelector(item)}|$digest") { mutableListOf() }.add(item)
            }
        }
        return bySha256.filterValues { it.size > 1 }
    }
}
