package com.example.core.archive

import com.example.core.security.PathGuard
import java.io.File
import java.util.Locale

/**
 * Pure helpers for ZipPreview archive entry handling, safe single-entry extraction,
 * extract-all destination resolution, and APK-inside-archive detection.
 */
object ArchiveActionHelper {

    fun isApkEntryName(name: String): Boolean {
        return name.trim().lowercase(Locale.US).endsWith(".apk")
    }

    fun resolveArchiveExtractParentDir(
        archiveFile: File,
        downloadsDir: File?,
        appCacheDir: File?,
        appFilesDir: File?
    ): File {
        val parent = archiveFile.parentFile
        val isAppInternal = (appCacheDir != null && PathGuard.isInside(appCacheDir, archiveFile)) ||
            (appFilesDir != null && PathGuard.isInside(appFilesDir, archiveFile))
        if (!isAppInternal && parent != null && parent.exists() && parent.canWrite()) {
            return parent
        }
        val fallback = downloadsDir ?: parent ?: File(".")
        if (!fallback.exists()) {
            fallback.mkdirs()
        }
        return fallback
    }

    /**
     * Resolves an optional "Parent folder" quick root for [FolderDestinationPickerDialog] when
     * extracting an archive from the browser or archive preview.
     */
    fun resolveQuickExtractParentRoot(
        archiveFile: File?,
        downloadsDir: File? = null,
        appCacheDir: File? = null,
        appFilesDir: File? = null
    ): Pair<String, File>? {
        val target = archiveFile ?: return null
        val resolved = resolveArchiveExtractParentDir(
            archiveFile = target,
            downloadsDir = downloadsDir,
            appCacheDir = appCacheDir,
            appFilesDir = appFilesDir
        )
        return if (resolved.exists() && resolved.isDirectory) {
            "Parent folder" to resolved
        } else {
            null
        }
    }

    fun computeExtractProgressPercent(
        processedEntries: Int,
        totalEntries: Int,
        bytesExtracted: Long,
        totalBytes: Long
    ): Int {
        return when {
            totalBytes > 0L -> ((bytesExtracted.toDouble() / totalBytes.toDouble()) * 100.0)
                .toInt()
                .coerceIn(0, 100)
            totalEntries > 0 -> ((processedEntries.toDouble() / totalEntries.toDouble()) * 100.0)
                .toInt()
                .coerceIn(0, 100)
            else -> 0
        }
    }

    fun resolveSingleEntryDestinationFile(
        entryName: String,
        destinationParentDir: File
    ): File {
        val safeName = PathGuard.sanitizeFileName(entryName, "extracted_entry")
        return PathGuard.uniqueFile(destinationParentDir, safeName)
    }

    fun resolveApkStagingFile(
        cacheDir: File,
        archiveId: Int,
        entryPath: String,
        entryName: String
    ): File {
        val stagingDir = File(cacheDir, "zip_extracts")
        if (!stagingDir.exists()) {
            stagingDir.mkdirs()
        }
        val baseSafe = PathGuard.sanitizeFileName(entryName, "package.apk")
        val uniqueName = "${archiveId}_${PathGuard.cacheKey(entryPath)}_$baseSafe"
        return File(stagingDir, uniqueName)
    }
}
