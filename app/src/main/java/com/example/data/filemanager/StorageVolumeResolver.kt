package com.example.data.filemanager

import android.app.usage.StorageStatsManager
import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import android.os.storage.StorageVolume
import java.io.File

/**
 * Metadata and capacity summary for a mounted Android storage volume (Internal, SD Card, or USB OTG).
 */
data class StorageVolumeInfo(
    val id: String,
    val label: String,
    val rootPath: String,
    val isPrimary: Boolean,
    val isRemovable: Boolean,
    val isMounted: Boolean,
    val totalBytes: Long = 0L,
    val freeBytes: Long = 0L,
    val usedBytes: Long = (totalBytes - freeBytes).coerceAtLeast(0L),
    val uuid: String? = null
) {
    val usedFraction: Float
        get() = if (totalBytes > 0L) (usedBytes.toDouble() / totalBytes.toDouble()).toFloat().coerceIn(0f, 1f) else 0f
}

/**
 * Resolves all mounted Android storage volumes across API 26–34:
 * - API 30+ (`Build.VERSION_CODES.R`): uses [StorageVolume.getDirectory] directly.
 * - API 26–29: derives volume root directories from `context.getExternalFilesDirs(null)` by stripping
 *   `/Android/data/<packageName>/files`, matching them with [StorageManager.getStorageVolumes].
 */
class StorageVolumeResolver(private val context: Context) {

    fun getMountedVolumes(): List<StorageVolumeInfo> {
        val storageManager = context.getSystemService(Context.STORAGE_SERVICE) as? StorageManager
        val systemVolumes = runCatching { storageManager?.storageVolumes.orEmpty() }.getOrDefault(emptyList())
        val appExternalRoots = resolveAppExternalVolumeRoots(context)
        val primaryRoot = runCatching { Environment.getExternalStorageDirectory() }.getOrNull()

        val resolved = LinkedHashMap<String, StorageVolumeInfo>()

        for (vol in systemVolumes) {
            val mounted = isVolumeMounted(vol)
            if (!mounted) continue

            val rootDir = resolveDirectoryForVolume(vol, primaryRoot, appExternalRoots) ?: continue
            val canonicalRoot = runCatching { rootDir.canonicalPath }.getOrElse { rootDir.absolutePath }
            if (canonicalRoot.isBlank()) continue

            val (total, free) = readVolumeCapacity(vol.isPrimary, rootDir)
            val used = (total - free).coerceAtLeast(0L)
            val rawLabel = runCatching { vol.getDescription(context) }.getOrNull().orEmpty().trim()
            val label = when {
                vol.isPrimary -> rawLabel.ifBlank { "Internal Storage" }
                rawLabel.isNotBlank() -> rawLabel
                else -> rootDir.name.ifBlank { "External Storage" }
            }
            val volumeId = vol.uuid?.takeIf { it.isNotBlank() }
                ?: if (vol.isPrimary) "primary" else rootDir.name.ifBlank { canonicalRoot }

            resolved[canonicalRoot] = StorageVolumeInfo(
                id = volumeId,
                label = label,
                rootPath = canonicalRoot,
                isPrimary = vol.isPrimary,
                isRemovable = vol.isRemovable || !vol.isPrimary,
                isMounted = true,
                totalBytes = total,
                freeBytes = free,
                usedBytes = used,
                uuid = vol.uuid
            )
        }

        // Catch any extra derived mounted root from getExternalFilesDirs that wasn't matched cleanly on legacy APIs
        for (extRoot in appExternalRoots) {
            val canonical = runCatching { extRoot.canonicalPath }.getOrElse { extRoot.absolutePath }
            if (resolved.containsKey(canonical)) continue
            if (!extRoot.exists() || !extRoot.isDirectory) continue
            val isPrimaryRoot = primaryRoot?.let {
                runCatching { it.canonicalPath }.getOrElse { primaryRoot.absolutePath } == canonical
            } == true
            val (total, free) = readVolumeCapacity(isPrimaryRoot, extRoot)
            if (total <= 0L && free <= 0L) continue
            val id = extRoot.name.ifBlank { canonical }
            resolved[canonical] = StorageVolumeInfo(
                id = id,
                label = if (isPrimaryRoot) "Internal Storage" else "SD / USB ($id)",
                rootPath = canonical,
                isPrimary = isPrimaryRoot,
                isRemovable = !isPrimaryRoot,
                isMounted = true,
                totalBytes = total,
                freeBytes = free,
                usedBytes = (total - free).coerceAtLeast(0L),
                uuid = id.takeUnless { isPrimaryRoot }
            )
        }

        if (resolved.isEmpty() && primaryRoot != null && primaryRoot.exists()) {
            val canonical = runCatching { primaryRoot.canonicalPath }.getOrElse { primaryRoot.absolutePath }
            val (total, free) = readVolumeCapacity(isPrimary = true, rootDir = primaryRoot)
            resolved[canonical] = StorageVolumeInfo(
                id = "primary",
                label = "Internal Storage",
                rootPath = canonical,
                isPrimary = true,
                isRemovable = false,
                isMounted = true,
                totalBytes = total,
                freeBytes = free,
                usedBytes = (total - free).coerceAtLeast(0L)
            )
        }

        return resolved.values.sortedWith(compareBy<StorageVolumeInfo> { !it.isPrimary }.thenBy { it.label.lowercase() })
    }

    fun getRemovableVolumes(): List<StorageVolumeInfo> =
        getMountedVolumes().filter { it.isRemovable && !it.isPrimary && it.isMounted }

    fun findVolumeForPath(path: String): StorageVolumeInfo? {
        val mounted = getMountedVolumes()
        val matchedRoot = matchVolumeRootForPath(path, mounted.map { it.rootPath }) ?: return null
        return mounted.firstOrNull { it.rootPath == matchedRoot }
    }

    fun getAllVolumeTrashDirectories(legacyTrashDir: File? = null): List<File> {
        val dirs = LinkedHashMap<String, File>()
        legacyTrashDir?.let { dir ->
            val key = runCatching { dir.canonicalPath }.getOrElse { dir.absolutePath }
            dirs[key] = dir
        }
        for (vol in getMountedVolumes()) {
            val trash = File(vol.rootPath, TrashVaultPolicy.TRASH_DIR_NAME)
            val key = runCatching { trash.canonicalPath }.getOrElse { trash.absolutePath }
            dirs[key] = trash
        }
        return dirs.values.toList()
    }

    fun resolveTrashDirForFile(source: File, legacyTrashDir: File): File {
        val sourceCanonical = runCatching { source.canonicalPath }.getOrElse { source.absolutePath }
        val mountedRoots = getMountedVolumes().map { it.rootPath }
        val matchedRoot = matchVolumeRootForPath(sourceCanonical, mountedRoots)
        val trashDir = if (matchedRoot != null) {
            File(matchedRoot, TrashVaultPolicy.TRASH_DIR_NAME)
        } else {
            legacyTrashDir
        }
        ensureHiddenTrashDirectory(trashDir)
        return trashDir
    }

    private fun isVolumeMounted(vol: StorageVolume): Boolean {
        val state = vol.state
        return state == Environment.MEDIA_MOUNTED || state == Environment.MEDIA_MOUNTED_READ_ONLY
    }

    private fun resolveDirectoryForVolume(
        vol: StorageVolume,
        primaryRoot: File?,
        appExternalRoots: List<File>
    ): File? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val dir = vol.directory
            if (dir != null && dir.exists()) return dir
        }
        if (vol.isPrimary && primaryRoot != null && primaryRoot.exists()) {
            return primaryRoot
        }
        val uuid = vol.uuid?.takeIf { it.isNotBlank() }
        if (uuid != null) {
            val byUuid = appExternalRoots.firstOrNull { root ->
                root.name.equals(uuid, ignoreCase = true) ||
                    root.absolutePath.contains("/$uuid", ignoreCase = true)
            }
            if (byUuid != null) return byUuid
            val directStorage = File("/storage/$uuid")
            if (directStorage.exists() && directStorage.isDirectory) return directStorage
        }
        if (!vol.isPrimary) {
            val primaryCanon = primaryRoot?.let { runCatching { it.canonicalPath }.getOrElse { primaryRoot.absolutePath } }
            return appExternalRoots.firstOrNull { root ->
                val canon = runCatching { root.canonicalPath }.getOrElse { root.absolutePath }
                canon != primaryCanon
            }
        }
        return null
    }

    private fun readVolumeCapacity(isPrimary: Boolean, rootDir: File): Pair<Long, Long> {
        if (isPrimary && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val osStats = runCatching {
                val statsMgr = context.getSystemService(Context.STORAGE_STATS_SERVICE) as? StorageStatsManager
                if (statsMgr != null) {
                    val total = statsMgr.getTotalBytes(StorageManager.UUID_DEFAULT)
                    val free = statsMgr.getFreeBytes(StorageManager.UUID_DEFAULT)
                    if (total > 0L) total to free else null
                } else null
            }.getOrNull()
            if (osStats != null) return osStats
        }
        return runCatching {
            val stat = StatFs(rootDir.absolutePath)
            stat.totalBytes to stat.availableBytes
        }.getOrDefault(0L to 0L)
    }

    private fun resolveAppExternalVolumeRoots(context: Context): List<File> {
        val pkg = context.packageName
        val extDirs = runCatching { context.getExternalFilesDirs(null) }.getOrNull() ?: return emptyList()
        val roots = LinkedHashMap<String, File>()
        for (dir in extDirs) {
            if (dir == null) continue
            val rootPath = deriveVolumeRootFromAppExternalDir(dir.absolutePath, pkg) ?: continue
            val rootFile = File(rootPath)
            if (rootFile.exists() && rootFile.isDirectory) {
                roots[rootFile.absolutePath] = rootFile
            }
        }
        return roots.values.toList()
    }

    companion object {
        fun ensureHiddenTrashDirectory(dir: File): Boolean {
            val createdOrExists = if (dir.exists()) dir.isDirectory else dir.mkdirs()
            if (createdOrExists) {
                val nomedia = File(dir, ".nomedia")
                if (!nomedia.exists()) {
                    runCatching { nomedia.createNewFile() }
                }
            }
            return createdOrExists
        }

        /**
         * Derives the volume mount root (e.g. `/storage/1234-5678`) from an app external files dir
         * returned by `context.getExternalFilesDirs(null)` on API 26–29.
         */
        fun deriveVolumeRootFromAppExternalDir(appExternalDirPath: String, packageName: String): String? {
            if (appExternalDirPath.isBlank() || packageName.isBlank()) return null
            val normalized = appExternalDirPath.replace('\\', '/').trimEnd('/')
            val marker = "/Android/data/$packageName/files"
            val idx = normalized.indexOf(marker, ignoreCase = true)
            if (idx > 0) {
                return normalized.substring(0, idx)
            }
            val genericIdx = normalized.indexOf("/Android/data/", ignoreCase = true)
            if (genericIdx > 0) {
                return normalized.substring(0, genericIdx)
            }
            return null
        }

        /**
         * Returns the longest matching mounted volume root prefix for [filePath], or null if [filePath]
         * resides outside mounted external volumes (e.g., inside app-private `filesDir`).
         */
        fun matchVolumeRootForPath(filePath: String, volumeRoots: List<String>): String? {
            if (filePath.isBlank() || volumeRoots.isEmpty()) return null
            val cleanPath = filePath.replace('\\', '/').trimEnd('/')
            var bestRoot: String? = null
            var bestLen = -1
            for (rawRoot in volumeRoots) {
                val cleanRoot = rawRoot.replace('\\', '/').trimEnd('/')
                if (cleanRoot.isEmpty()) continue
                val matches = cleanPath == cleanRoot || cleanPath.startsWith("$cleanRoot/")
                if (matches && cleanRoot.length > bestLen) {
                    bestRoot = rawRoot
                    bestLen = cleanRoot.length
                }
            }
            return bestRoot
        }
    }
}
