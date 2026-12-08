package com.example.data.filemanager

import com.example.core.security.PathGuard
import com.example.domain.filemanager.ConflictNameResolver
import com.example.domain.filemanager.ConflictPolicy
import com.example.domain.filemanager.FileOperationType
import java.io.File
import java.io.IOException

/**
 * Memory-safe file transfer executor (64KB buffered I/O, atomic rename first,
 * byte-size verification before cross-volume source deletion, conflict resolution).
 */
object FileTransferExecutor {

    private const val BUFFER_SIZE_BYTES = 64 * 1024 // 64KB within 8KB-64KB target

    data class ExecutionSummary(
        val totalCount: Int,
        val successfulCount: Int,
        val skippedCount: Int,
        val failedCount: Int,
        val affectedFiles: List<File>,
        val errors: List<String>
    )

    fun executeBatch(
        type: FileOperationType,
        sources: List<File>,
        destinationDir: File?,
        conflictPolicy: ConflictPolicy,
        isCancelled: () -> Boolean = { false },
        onProgress: (completed: Int, total: Int, currentName: String) -> Unit = { _, _, _ -> }
    ): ExecutionSummary {
        val total = sources.size
        if (total == 0) {
            return ExecutionSummary(0, 0, 0, 0, emptyList(), emptyList())
        }

        if (type != FileOperationType.DELETE &&
            (destinationDir == null || !destinationDir.exists() || !destinationDir.isDirectory)
        ) {
            return ExecutionSummary(
                totalCount = total,
                successfulCount = 0,
                skippedCount = 0,
                failedCount = total,
                affectedFiles = emptyList(),
                errors = listOf("Destination folder is unavailable")
            )
        }

        var completed = 0
        var succeeded = 0
        var skipped = 0
        var failed = 0
        val affected = mutableListOf<File>()
        val errors = mutableListOf<String>()

        for (source in sources) {
            if (isCancelled()) break
            onProgress(completed, total, source.name)

            try {
                if (!source.exists()) {
                    failed++
                    errors.add("${source.name}: File not found")
                    completed++
                    continue
                }

                when (type) {
                    FileOperationType.DELETE -> {
                        if (deleteRecursively(source, isCancelled)) {
                            succeeded++
                            affected.add(source)
                        } else {
                            failed++
                            errors.add("${source.name}: Could not delete")
                        }
                    }

                    FileOperationType.COPY -> {
                        val dest = destinationDir!!
                        if (source.isDirectory && PathGuard.isInside(source, dest)) {
                            failed++
                            errors.add("${source.name}: Cannot copy folder into itself")
                            completed++
                            continue
                        }
                        val target = ConflictNameResolver.resolveTargetFile(
                            destinationDir = dest,
                            originalName = source.name,
                            policy = conflictPolicy,
                            isDirectory = source.isDirectory
                        )
                        if (target == null) {
                            skipped++
                            completed++
                            continue
                        }
                        if (conflictPolicy == ConflictPolicy.REPLACE && target.exists()) {
                            val srcCanon = runCatching { source.canonicalPath }.getOrElse { source.absolutePath }
                            val tgtCanon = runCatching { target.canonicalPath }.getOrElse { target.absolutePath }
                            if (srcCanon == tgtCanon) {
                                skipped++
                                completed++
                                continue
                            }
                            if (!target.isDirectory || !source.isDirectory) {
                                deleteRecursively(target, isCancelled)
                            }
                        }
                        if (source.isDirectory) {
                            copyDirectoryVerified(source, target, conflictPolicy, isCancelled)
                        } else {
                            copyFileVerified(source, target)
                        }
                        succeeded++
                        affected.add(target)
                    }

                    FileOperationType.MOVE -> {
                        val dest = destinationDir!!
                        if (source.parentFile?.canonicalPath == dest.canonicalPath &&
                            conflictPolicy != ConflictPolicy.KEEP_BOTH
                        ) {
                            skipped++
                            completed++
                            continue
                        }
                        if (source.isDirectory && PathGuard.isInside(source, dest)) {
                            failed++
                            errors.add("${source.name}: Cannot move folder into itself")
                            completed++
                            continue
                        }
                        val target = ConflictNameResolver.resolveTargetFile(
                            destinationDir = dest,
                            originalName = source.name,
                            policy = conflictPolicy,
                            isDirectory = source.isDirectory
                        )
                        if (target == null) {
                            skipped++
                            completed++
                            continue
                        }
                        moveWithCrossVolumeFallback(source, target, conflictPolicy, isCancelled)
                        succeeded++
                        affected.add(target)
                    }
                }
            } catch (e: Exception) {
                failed++
                errors.add("${source.name}: ${e.message ?: "Operation failed"}")
            }

            completed++
            onProgress(completed, total, source.name)
        }

        return ExecutionSummary(
            totalCount = total,
            successfulCount = succeeded,
            skippedCount = skipped,
            failedCount = failed,
            affectedFiles = affected,
            errors = errors
        )
    }

    /**
     * Attempts atomic `renameTo` first. If across volumes / mount points, falls back to
     * 64KB buffered stream copy + strict byte-size verification before deleting source.
     */
    fun moveWithCrossVolumeFallback(
        source: File,
        target: File,
        conflictPolicy: ConflictPolicy = ConflictPolicy.KEEP_BOTH,
        isCancelled: () -> Boolean = { false }
    ) {
        if (conflictPolicy == ConflictPolicy.REPLACE && target.exists() && !(target.isDirectory && source.isDirectory)) {
            deleteRecursively(target, isCancelled)
        }
        target.parentFile?.mkdirs()

        // Fast path: same-volume atomic rename when target doesn't block directory merge
        if (!target.exists() && source.renameTo(target)) {
            return
        }

        // Cross-volume or directory-merge fallback: copy with byte verification then delete source
        if (source.isDirectory) {
            copyDirectoryVerified(source, target, conflictPolicy, isCancelled)
            if (!deleteRecursively(source, isCancelled)) {
                throw IOException("Copied folder to destination, but could not remove original ${source.name}")
            }
        } else {
            copyFileVerified(source, target)
            if (!source.delete()) {
                throw IOException("Copied file to destination, but could not remove original ${source.name}")
            }
        }
    }

    /**
     * Buffered 64KB copy followed by exact byte-size verification.
     */
    fun copyFileVerified(source: File, target: File) {
        if (!source.exists() || !source.isFile) {
            throw IOException("Source file does not exist: ${source.name}")
        }
        val expectedBytes = source.length()
        target.parentFile?.mkdirs()

        val buffer = ByteArray(BUFFER_SIZE_BYTES)
        source.inputStream().use { input ->
            target.outputStream().use { output ->
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    output.write(buffer, 0, read)
                }
                output.flush()
            }
        }

        val writtenBytes = target.length()
        if (writtenBytes != expectedBytes) {
            target.delete()
            throw IOException(
                "Byte verification failed for ${source.name}: expected $expectedBytes, wrote $writtenBytes"
            )
        }
        val mod = source.lastModified()
        if (mod > 0L) target.setLastModified(mod)
    }

    private fun copyDirectoryVerified(
        sourceDir: File,
        targetDir: File,
        conflictPolicy: ConflictPolicy,
        isCancelled: () -> Boolean
    ) {
        if (!targetDir.exists() && !targetDir.mkdirs()) {
            throw IOException("Unable to create folder ${targetDir.name}")
        }
        val children = sourceDir.listFiles() ?: return
        for (child in children) {
            if (isCancelled()) return
            val destChild = ConflictNameResolver.resolveTargetFile(
                destinationDir = targetDir,
                originalName = child.name,
                policy = conflictPolicy,
                isDirectory = child.isDirectory
            ) ?: continue

            if (child.isDirectory) {
                copyDirectoryVerified(child, destChild, conflictPolicy, isCancelled)
            } else {
                if (conflictPolicy == ConflictPolicy.REPLACE && destChild.exists()) {
                    destChild.delete()
                }
                copyFileVerified(child, destChild)
            }
        }
    }

    fun deleteRecursively(file: File, isCancelled: () -> Boolean = { false }): Boolean {
        if (isCancelled()) return false
        if (file.isDirectory) {
            val children = file.listFiles()
            if (children != null) {
                for (child in children) {
                    if (isCancelled()) return false
                    deleteRecursively(child, isCancelled)
                }
            }
        }
        return file.delete()
    }
}
