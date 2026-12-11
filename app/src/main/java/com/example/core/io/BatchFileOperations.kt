package com.example.core.io

import com.example.core.security.PathGuard
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Pure Kotlin batch file operations engine.
 * Thread-safe, non-destructive safety checks, recursive directory handling,
 * and robust error collection.
 */
object BatchFileOperations {

    enum class BatchAction {
        COPY,
        MOVE,
        DELETE,
        TRASH,
        COMPRESS
    }

    data class BatchOperationResult(
        val action: BatchAction,
        val totalCount: Int,
        val successfulCount: Int,
        val failedCount: Int,
        val errors: List<String>,
        val affectedFiles: List<File>
    ) {
        val isAllSuccessful: Boolean get() = failedCount == 0 && totalCount > 0
        val isPartialFailure: Boolean get() = failedCount > 0 && successfulCount > 0
    }

    /**
     * Deletes multiple files or directories recursively.
     */
    fun deleteFiles(files: List<File>): BatchOperationResult {
        if (files.isEmpty()) {
            return BatchOperationResult(BatchAction.DELETE, 0, 0, 0, emptyList(), emptyList())
        }

        val errors = mutableListOf<String>()
        val deleted = mutableListOf<File>()

        for (file in files) {
            try {
                if (!file.exists()) {
                    errors.add("${file.name}: File does not exist")
                    continue
                }

                val success = deleteRecursively(file)
                if (success) {
                    deleted.add(file)
                } else {
                    errors.add("${file.name}: Could not be deleted")
                }
            } catch (e: Exception) {
                errors.add("${file.name}: ${e.message ?: "Failed to delete"}")
            }
        }

        return BatchOperationResult(
            action = BatchAction.DELETE,
            totalCount = files.size,
            successfulCount = deleted.size,
            failedCount = files.size - deleted.size,
            errors = errors,
            affectedFiles = deleted
        )
    }

    /**
     * Copies multiple files or directories into [destinationDir].
     * Avoids recursive directory copying into itself, uses unique file names to avoid
     * accidental data loss unless [overwrite] is true.
     */
    fun copyFiles(
        files: List<File>,
        destinationDir: File,
        overwrite: Boolean = false
    ): BatchOperationResult {
        if (files.isEmpty()) {
            return BatchOperationResult(BatchAction.COPY, 0, 0, 0, emptyList(), emptyList())
        }

        val errors = mutableListOf<String>()
        val copied = mutableListOf<File>()

        if (!destinationDir.exists() || !destinationDir.isDirectory) {
            return BatchOperationResult(
                action = BatchAction.COPY,
                totalCount = files.size,
                successfulCount = 0,
                failedCount = files.size,
                errors = listOf("Destination directory does not exist or is not a folder: ${destinationDir.path}"),
                affectedFiles = emptyList()
            )
        }

        for (file in files) {
            try {
                if (!file.exists()) {
                    errors.add("${file.name}: Source file does not exist")
                    continue
                }

                if (file.isDirectory && PathGuard.isInside(file, destinationDir)) {
                    errors.add("${file.name}: Cannot copy a directory into itself or its subdirectory")
                    continue
                }

                val targetFile = if (overwrite) {
                    File(destinationDir, file.name)
                } else {
                    PathGuard.uniqueFile(destinationDir, file.name)
                }

                if (file.isDirectory) {
                    copyDirectoryRecursively(file, targetFile)
                } else {
                    copySingleFile(file, targetFile)
                }
                copied.add(targetFile)
            } catch (e: Exception) {
                errors.add("${file.name}: ${e.message ?: "Failed to copy"}")
            }
        }

        return BatchOperationResult(
            action = BatchAction.COPY,
            totalCount = files.size,
            successfulCount = copied.size,
            failedCount = files.size - copied.size,
            errors = errors,
            affectedFiles = copied
        )
    }

    /**
     * Moves multiple files or directories into [destinationDir].
     */
    fun moveFiles(
        files: List<File>,
        destinationDir: File,
        overwrite: Boolean = false
    ): BatchOperationResult {
        if (files.isEmpty()) {
            return BatchOperationResult(BatchAction.MOVE, 0, 0, 0, emptyList(), emptyList())
        }

        val errors = mutableListOf<String>()
        val moved = mutableListOf<File>()

        if (!destinationDir.exists() || !destinationDir.isDirectory) {
            return BatchOperationResult(
                action = BatchAction.MOVE,
                totalCount = files.size,
                successfulCount = 0,
                failedCount = files.size,
                errors = listOf("Destination directory does not exist: ${destinationDir.path}"),
                affectedFiles = emptyList()
            )
        }

        for (file in files) {
            try {
                if (!file.exists()) {
                    errors.add("${file.name}: Source file does not exist")
                    continue
                }

                // If source and destination parent are identical and no overwrite renaming
                if (file.parentFile?.canonicalPath == destinationDir.canonicalPath) {
                    errors.add("${file.name}: Already in the destination directory")
                    continue
                }

                if (file.isDirectory && PathGuard.isInside(file, destinationDir)) {
                    errors.add("${file.name}: Cannot move a directory into its own subdirectory")
                    continue
                }

                val targetFile = if (overwrite) {
                    File(destinationDir, file.name)
                } else {
                    PathGuard.uniqueFile(destinationDir, file.name)
                }

                // Try atomic move first
                try {
                    Files.move(
                        file.toPath(),
                        targetFile.toPath(),
                        StandardCopyOption.REPLACE_EXISTING
                    )
                } catch (e: Exception) {
                    // Fall back to copy + recursive delete (e.g. across mount points)
                    if (file.isDirectory) {
                        copyDirectoryRecursively(file, targetFile)
                        deleteRecursively(file)
                    } else {
                        copySingleFile(file, targetFile)
                        file.delete()
                    }
                }
                moved.add(targetFile)
            } catch (e: Exception) {
                errors.add("${file.name}: ${e.message ?: "Failed to move"}")
            }
        }

        return BatchOperationResult(
            action = BatchAction.MOVE,
            totalCount = files.size,
            successfulCount = moved.size,
            failedCount = files.size - moved.size,
            errors = errors,
            affectedFiles = moved
        )
    }

    /**
     * Moves files into [trashDir] for soft deletion, allowing easy recovery.
     */
    fun moveToTrash(files: List<File>, trashDir: File): BatchOperationResult {
        if (files.isEmpty()) {
            return BatchOperationResult(BatchAction.TRASH, 0, 0, 0, emptyList(), emptyList())
        }

        if (!trashDir.exists()) {
            trashDir.mkdirs()
        }

        val errors = mutableListOf<String>()
        val trashed = mutableListOf<File>()

        for (file in files) {
            try {
                if (!file.exists()) {
                    errors.add("${file.name}: Source file does not exist")
                    continue
                }

                if (file.isDirectory && PathGuard.isInside(file, trashDir)) {
                    errors.add("${file.name}: Cannot trash the trash directory itself")
                    continue
                }

                val targetFile = PathGuard.uniqueFile(trashDir, file.name)
                val success = file.renameTo(targetFile) || runCatching {
                    Files.move(file.toPath(), targetFile.toPath(), StandardCopyOption.ATOMIC_MOVE)
                    true
                }.getOrDefault(false)

                if (success) {
                    trashed.add(targetFile)
                } else {
                    errors.add("${file.name}: Same-volume rename to trash failed")
                }
            } catch (e: Exception) {
                errors.add("${file.name}: ${e.message ?: "Failed to trash"}")
            }
        }

        return BatchOperationResult(
            action = BatchAction.TRASH,
            totalCount = files.size,
            successfulCount = trashed.size,
            failedCount = files.size - trashed.size,
            errors = errors,
            affectedFiles = trashed
        )
    }

    /**
     * Compresses [sources] (files and/or directories recursively) into a unique `.zip`
     * archive inside [destinationDir].
     *
     * Reports real byte progress and supports cancellation. On cancellation/failure the
     * incomplete temp archive is deleted and source files are left untouched.
     */
    fun compressToZip(
        sources: List<File>,
        destinationDir: File,
        archiveBaseName: String? = null,
        isCancelled: () -> Boolean = { false },
        onProgress: (bytesWritten: Long, totalBytes: Long, currentName: String, completedSources: Int, totalSources: Int) -> Unit = { _, _, _, _, _ -> }
    ): BatchOperationResult {
        if (sources.isEmpty()) {
            return BatchOperationResult(BatchAction.COMPRESS, 0, 0, 0, emptyList(), emptyList())
        }

        if (!destinationDir.exists()) {
            destinationDir.mkdirs()
        }
        if (!destinationDir.isDirectory) {
            return BatchOperationResult(
                action = BatchAction.COMPRESS,
                totalCount = sources.size,
                successfulCount = 0,
                failedCount = sources.size,
                errors = listOf("Destination is not a folder: ${destinationDir.path}"),
                affectedFiles = emptyList()
            )
        }

        val rawBase = archiveBaseName?.trim()?.removeSuffix(".zip")?.ifBlank { null }
            ?: if (sources.size == 1) {
                val only = sources.first()
                if (only.isDirectory) only.name else only.nameWithoutExtension.ifBlank { only.name }
            } else {
                val stamp = java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US)
                    .format(java.util.Date())
                "Archive_$stamp"
            }

        val safeBase = PathGuard.sanitizeFileName(rawBase, "Archive")
            .removeSuffix(".zip")
            .ifBlank { "Archive" }
        val targetZip = PathGuard.uniqueFile(destinationDir, "$safeBase.zip")
        val targetCanonical = runCatching { targetZip.canonicalPath }.getOrElse { targetZip.absolutePath }
        val tempZip = File(targetZip.parentFile, "${targetZip.nameWithoutExtension}.tmp-${System.currentTimeMillis()}.zip")

        val totalBytes = sources.sumOf { computeFileTreeBytes(it) }.coerceAtLeast(0L)
        var bytesWritten = 0L
        val errors = mutableListOf<String>()
        var packedCount = 0
        val seenEntryPaths = HashSet<String>()

        fun emitProgress(currentName: String, completedSources: Int) {
            onProgress(bytesWritten.coerceAtLeast(0L), totalBytes.coerceAtLeast(1L), currentName, completedSources, sources.size)
        }

        try {
            emitProgress(sources.firstOrNull()?.name.orEmpty(), 0)
            java.util.zip.ZipOutputStream(tempZip.outputStream().buffered(64 * 1024)).use { zos ->
                for ((index, source) in sources.withIndex()) {
                    if (isCancelled()) throw InterruptedException("Compression cancelled")
                    try {
                        if (!source.exists()) {
                            errors.add("${source.name}: File does not exist")
                            continue
                        }
                        val srcCanonical = runCatching { source.canonicalPath }.getOrElse { source.absolutePath }
                        if (srcCanonical == targetCanonical) {
                            continue
                        }
                        bytesWritten = addToZipRecursive(
                            source = source,
                            entryName = source.name,
                            targetCanonical = targetCanonical,
                            seenEntryPaths = seenEntryPaths,
                            zos = zos,
                            bytesWritten = bytesWritten,
                            totalBytes = totalBytes,
                            completedSources = index,
                            totalSources = sources.size,
                            isCancelled = isCancelled,
                            onProgress = onProgress
                        )
                        packedCount++
                        emitProgress(source.name, packedCount)
                    } catch (ie: InterruptedException) {
                        throw ie
                    } catch (e: Exception) {
                        errors.add("${source.name}: ${e.message ?: "Compression failed"}")
                    }
                }
            }

            if (isCancelled()) {
                runCatching { tempZip.delete() }
                return BatchOperationResult(
                    action = BatchAction.COMPRESS,
                    totalCount = sources.size,
                    successfulCount = 0,
                    failedCount = 0,
                    errors = emptyList(),
                    affectedFiles = emptyList()
                ).copy(failedCount = 0)
            }

            if (packedCount == 0) {
                runCatching { tempZip.delete() }
                return BatchOperationResult(
                    action = BatchAction.COMPRESS,
                    totalCount = sources.size,
                    successfulCount = 0,
                    failedCount = sources.size,
                    errors = errors.ifEmpty { listOf("No valid files to compress") },
                    affectedFiles = emptyList()
                )
            }

            val renamed = tempZip.renameTo(targetZip) || runCatching {
                java.nio.file.Files.move(
                    tempZip.toPath(),
                    targetZip.toPath(),
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE
                )
                true
            }.getOrDefault(false)
            if (!renamed) {
                // fallback copy then delete temp
                runCatching {
                    tempZip.inputStream().buffered(64 * 1024).use { input ->
                        targetZip.outputStream().buffered(64 * 1024).use { output -> input.copyTo(output) }
                    }
                    tempZip.delete()
                }.onFailure {
                    runCatching { tempZip.delete() }
                    runCatching { targetZip.delete() }
                    return BatchOperationResult(
                        action = BatchAction.COMPRESS,
                        totalCount = sources.size,
                        successfulCount = 0,
                        failedCount = sources.size,
                        errors = listOf("Could not finalize archive"),
                        affectedFiles = emptyList()
                    )
                }
            }

            return BatchOperationResult(
                action = BatchAction.COMPRESS,
                totalCount = sources.size,
                successfulCount = packedCount,
                failedCount = sources.size - packedCount,
                errors = errors,
                affectedFiles = listOf(targetZip)
            )
        } catch (_: InterruptedException) {
            runCatching { tempZip.delete() }
            return BatchOperationResult(
                action = BatchAction.COMPRESS,
                totalCount = sources.size,
                successfulCount = 0,
                failedCount = 0,
                errors = emptyList(),
                affectedFiles = emptyList()
            )
        } catch (e: Exception) {
            runCatching { tempZip.delete() }
            return BatchOperationResult(
                action = BatchAction.COMPRESS,
                totalCount = sources.size,
                successfulCount = 0,
                failedCount = sources.size,
                errors = listOf(e.message ?: "Failed to create archive"),
                affectedFiles = emptyList()
            )
        }
    }

    private fun computeFileTreeBytes(file: File): Long {
        if (!file.exists()) return 0L
        if (file.isFile) return file.length().coerceAtLeast(0L)
        var total = 0L
        file.listFiles()?.forEach { child ->
            total += computeFileTreeBytes(child)
        }
        return total
    }

    private fun addToZipRecursive(
        source: File,
        entryName: String,
        targetCanonical: String,
        seenEntryPaths: MutableSet<String>,
        zos: java.util.zip.ZipOutputStream,
        bytesWritten: Long,
        totalBytes: Long,
        completedSources: Int,
        totalSources: Int,
        isCancelled: () -> Boolean,
        onProgress: (bytesWritten: Long, totalBytes: Long, currentName: String, completedSources: Int, totalSources: Int) -> Unit
    ): Long {
        if (isCancelled()) throw InterruptedException("Compression cancelled")
        var written = bytesWritten
        val canonical = runCatching { source.canonicalPath }.getOrElse { source.absolutePath }
        if (canonical == targetCanonical) return written

        val normalizedEntry = entryName.replace('\\', '/').trimStart('/')
        if (source.isDirectory) {
            val dirEntry = if (normalizedEntry.endsWith("/")) normalizedEntry else "$normalizedEntry/"
            val children = source.listFiles()?.sortedBy { it.name.lowercase() }.orEmpty()
            if (children.isEmpty()) {
                if (seenEntryPaths.add(dirEntry)) {
                    zos.putNextEntry(java.util.zip.ZipEntry(dirEntry))
                    zos.closeEntry()
                }
            } else {
                for (child in children) {
                    written = addToZipRecursive(
                        source = child,
                        entryName = "$dirEntry${child.name}",
                        targetCanonical = targetCanonical,
                        seenEntryPaths = seenEntryPaths,
                        zos = zos,
                        bytesWritten = written,
                        totalBytes = totalBytes,
                        completedSources = completedSources,
                        totalSources = totalSources,
                        isCancelled = isCancelled,
                        onProgress = onProgress
                    )
                }
            }
        } else {
            if (!seenEntryPaths.add(normalizedEntry)) return written
            val entry = java.util.zip.ZipEntry(normalizedEntry).apply {
                val mod = source.lastModified()
                if (mod > 0L) time = mod
            }
            zos.putNextEntry(entry)
            source.inputStream().buffered(64 * 1024).use { input ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                while (true) {
                    if (isCancelled()) throw InterruptedException("Compression cancelled")
                    val read = input.read(buffer)
                    if (read <= 0) break
                    zos.write(buffer, 0, read)
                    written += read.toLong()
                    onProgress(written, totalBytes.coerceAtLeast(1L), source.name, completedSources, totalSources)
                }
            }
            zos.closeEntry()
        }
        return written
    }

    private fun copySingleFile(source: File, target: File) {    private fun copySingleFile(source: File, target: File) {
        target.parentFile?.mkdirs()
        source.inputStream().buffered(64 * 1024).use { input ->
            target.outputStream().buffered(64 * 1024).use { output ->
                input.copyTo(output)
            }
        }
        target.setLastModified(source.lastModified())
    }

    private fun copyDirectoryRecursively(sourceDir: File, targetDir: File) {
        if (!targetDir.exists()) {
            targetDir.mkdirs()
        }
        val items = sourceDir.listFiles() ?: return
        for (item in items) {
            val destChild = File(targetDir, item.name)
            if (item.isDirectory) {
                copyDirectoryRecursively(item, destChild)
            } else {
                copySingleFile(item, destChild)
            }
        }
    }

    private fun deleteRecursively(file: File): Boolean {
        if (file.isDirectory) {
            val children = file.listFiles()
            if (children != null) {
                for (child in children) {
                    deleteRecursively(child)
                }
            }
        }
        return file.delete()
    }
}
