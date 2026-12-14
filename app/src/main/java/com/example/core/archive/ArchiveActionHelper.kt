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

    enum class ExtractAllChoice {
        PARENT_FOLDER,
        SELECT_FOLDER
    }

    fun resolveExtractAllDestinationLabel(choice: ExtractAllChoice, parentDir: File?): String = when (choice) {
        ExtractAllChoice.PARENT_FOLDER -> parentDir?.name?.takeIf { it.isNotBlank() }?.let { "In \"$it\"" }
            ?: "Extract beside the archive"
        ExtractAllChoice.SELECT_FOLDER -> "Pick any folder with system file picker"
    }
}
