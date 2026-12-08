package com.example.domain.filemanager

import java.io.File

/**
 * Pure Kotlin conflict detector and destination filename resolver supporting REPLACE, SKIP, and KEEP_BOTH.
 */
object ConflictNameResolver {

    /**
     * Returns the subset of [sources] whose name already exists inside [destinationDir].
     */
    fun detectConflicts(sources: List<File>, destinationDir: File): List<File> {
        if (!destinationDir.exists() || !destinationDir.isDirectory) return emptyList()
        return sources.filter { source ->
            val target = File(destinationDir, source.name)
            val srcCanonical = runCatching { source.canonicalPath }.getOrElse { source.absolutePath }
            val dstCanonical = runCatching { target.canonicalPath }.getOrElse { target.absolutePath }
            srcCanonical != dstCanonical && target.exists()
        }
    }

    /**
     * Resolves the destination [File] for [originalName] inside [destinationDir] under [policy],
     * or returns null when [ConflictPolicy.SKIP] encounters an existing file.
     */
    fun resolveTargetFile(
        destinationDir: File,
        originalName: String,
        policy: ConflictPolicy,
        isDirectory: Boolean = false
    ): File? {
        val candidate = File(destinationDir, originalName)
        if (!candidate.exists()) return candidate
        return when (policy) {
            ConflictPolicy.REPLACE -> candidate
            ConflictPolicy.SKIP -> null
            ConflictPolicy.KEEP_BOTH -> nextAvailableName(destinationDir, originalName, isDirectory)
        }
    }

    /**
     * Produces `filename (1).ext`, `filename (2).ext`, etc. (or `folder (1)` for directories/no-ext files).
     */
    fun nextAvailableName(
        destinationDir: File,
        originalName: String,
        isDirectory: Boolean = false
    ): File {
        val direct = File(destinationDir, originalName)
        if (!direct.exists()) return direct

        val (stem, extWithDot) = splitStemAndExtension(originalName, isDirectory)
        var index = 1
        while (index < 10_000) {
            val numberedName = "$stem ($index)$extWithDot"
            val numberedFile = File(destinationDir, numberedName)
            if (!numberedFile.exists()) return numberedFile
            index++
        }
        return File(destinationDir, "$stem (${System.currentTimeMillis()})$extWithDot")
    }

    internal fun splitStemAndExtension(name: String, isDirectory: Boolean): Pair<String, String> {
        if (isDirectory) return name to ""
        val dotIndex = name.lastIndexOf('.')
        // Preserve leading dot for hidden files like `.gitignore` without treating entire name as extension
        if (dotIndex <= 0 || dotIndex == name.length - 1) {
            return name to ""
        }
        return name.substring(0, dotIndex) to name.substring(dotIndex)
    }
}
