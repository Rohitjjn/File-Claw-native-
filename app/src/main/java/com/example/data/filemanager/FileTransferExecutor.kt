package com.example.data.filemanager

import android.os.StatFs
import com.example.core.security.PathGuard
import com.example.core.security.PathMutationOp
import com.example.domain.filemanager.ConflictNameResolver
import com.example.domain.filemanager.ConflictPolicy
import com.example.domain.filemanager.FileOperationType
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.Locale

/**
 * Memory-safe file transfer executor (64KB buffered I/O, recursive destination space checks,
 * partial target cleanup on failure/cancellation, byte-accurate progress reporting,
 * atomic rename first, byte-size verification before cross-volume source deletion, and
 * individual file path collection for MediaStore scanning).
 */
object FileTransferExecutor {

    private const val BUFFER_SIZE_BYTES = 64 * 1024 // 64KB within 8KB-64KB target
    private const val CHUNK_EMIT_BYTES = 256 * 1024L // 256KB throttle for smooth byte progress
    private const val CHUNK_EMIT_INTERVAL_MS = 120L

    private class OperationCancelledException : RuntimeException("Operation cancelled")

    data class ExecutionSummary(
        val totalCount: Int,
        val successfulCount: Int,
        val skippedCount: Int,
        val failedCount: Int,
        val affectedFiles: List<File>,
        val errors: List<String>,
        val isCancelled: Boolean = false,
        val scannedPaths: List<String> = emptyList(),
        val movedPairs: List<Pair<String, String>> = emptyList()
    )

    fun executeBatch(
        type: FileOperationType,
        sources: List<File>,
        destinationDir: File?,
        conflictPolicy: ConflictPolicy,
        isTrashMove: Boolean = false,
        isCancelled: () -> Boolean = { false },
        availableSpaceProvider: (File) -> Long = ::defaultAvailableBytes,
        sameVolumeChecker: (File, File) -> Boolean = ::areSameStorageVolume,
        onByteProgress: (
            copiedBytes: Long,
            totalBytes: Long,
            completedItems: Int,
            totalItems: Int,
            currentName: String
        ) -> Unit = { _, _, _, _, _ -> },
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

        if (destinationDir != null && (type == FileOperationType.COPY || (type == FileOperationType.MOVE && !isTrashMove) || type == FileOperationType.EXTRACT || type == FileOperationType.COMPRESS)) {
            val destOp = when (type) {
                FileOperationType.COPY -> PathMutationOp.COPY_DEST
                FileOperationType.MOVE -> PathMutationOp.MOVE_DEST
                FileOperationType.EXTRACT -> PathMutationOp.EXTRACT_DEST
                FileOperationType.COMPRESS -> PathMutationOp.COMPRESS_DEST
                FileOperationType.DELETE -> PathMutationOp.DELETE
            }
            val destVerdict = PathGuard.evaluateMutationTarget(destinationDir, destOp)
            if (!destVerdict.allowed) {
                return ExecutionSummary(
                    totalCount = total,
                    successfulCount = 0,
                    skippedCount = 0,
                    failedCount = total,
                    affectedFiles = emptyList(),
                    errors = listOf(destVerdict.reason ?: "Destination folder is protected")
                )
            }
        }

        val itemSizes = sources.map { computeRecursiveSize(it) }
        var totalBytes = itemSizes.sum()
        var copiedBytes = 0L
        var lastEmitBytes = 0L
        var lastEmitTimeMs = 0L
        var lastEmitPercent = -1

        var completed = 0
        var succeeded = 0
        var skipped = 0
        var failed = 0
        var wasCancelled = false
        val affected = mutableListOf<File>()
        val movedPairs = mutableListOf<Pair<String, String>>()
        val errors = mutableListOf<String>()
        val scannedPaths = LinkedHashSet<String>()

        fun emitProgress(completedItems: Int, currentName: String, force: Boolean) {
            val now = System.currentTimeMillis()
            val pct = computePercent(copiedBytes, totalBytes, completedItems, total)
            if (force ||
                pct != lastEmitPercent ||
                (copiedBytes - lastEmitBytes) >= CHUNK_EMIT_BYTES ||
                (now - lastEmitTimeMs) >= CHUNK_EMIT_INTERVAL_MS
            ) {
                lastEmitPercent = pct
                lastEmitBytes = copiedBytes
                lastEmitTimeMs = now
                val boundedCopied = if (totalBytes > 0L) copiedBytes.coerceAtMost(totalBytes) else copiedBytes
                onByteProgress(boundedCopied, totalBytes, completedItems, total, currentName)
                onProgress(completedItems, total, currentName)
            }
        }

        for ((index, source) in sources.withIndex()) {
            if (isCancelled()) {
                wasCancelled = true
                break
            }
            val itemSize = itemSizes[index]
            emitProgress(completed, source.name, force = true)

            val preSourceFilePaths = collectIndividualFilePaths(listOf(source))

            try {
                if (!source.exists()) {
                    failed++
                    errors.add("${source.name}: File not found")
                    totalBytes = (totalBytes - itemSize).coerceAtLeast(copiedBytes)
                    completed++
                    emitProgress(completed, source.name, force = true)
                    continue
                }

                when (type) {
                    FileOperationType.DELETE -> {
                        val deleteOp = if (TrashVaultPolicy.isTrashPath(source.absolutePath)) {
                            PathMutationOp.PURGE_TRASH_ITEM
                        } else {
                            PathMutationOp.DELETE
                        }
                        val verdict = PathGuard.evaluateMutationTarget(source, deleteOp)
                        if (!verdict.allowed) {
                            failed++
                            errors.add("${source.name}: ${verdict.reason ?: "Protected path"}")
                        } else if (deleteRecursively(source, isCancelled)) {
                            succeeded++
                            affected.add(source)
                            scannedPaths.addAll(preSourceFilePaths)
                            copiedBytes += itemSize
                        } else if (isCancelled()) {
                            wasCancelled = true
                            break
                        } else {
                            failed++
                            errors.add("${source.name}: Could not delete")
                        }
                    }

                    FileOperationType.COPY -> {
                        val copyVerdict = PathGuard.evaluateMutationTarget(source, PathMutationOp.COPY_SOURCE)
                        if (!copyVerdict.allowed) {
                            failed++
                            errors.add("${source.name}: ${copyVerdict.reason ?: "Protected path"}")
                            totalBytes = (totalBytes - itemSize).coerceAtLeast(copiedBytes)
                            completed++
                            emitProgress(completed, source.name, force = true)
                            continue
                        }
                        val dest = destinationDir!!
                        if (source.isDirectory && PathGuard.isInside(source, dest)) {
                            failed++
                            errors.add("${source.name}: Cannot copy folder into itself")
                            totalBytes = (totalBytes - itemSize).coerceAtLeast(copiedBytes)
                            completed++
                            emitProgress(completed, source.name, force = true)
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
                            totalBytes = (totalBytes - itemSize).coerceAtLeast(copiedBytes)
                            completed++
                            emitProgress(completed, source.name, force = true)
                            continue
                        }
                        if (conflictPolicy == ConflictPolicy.REPLACE && target.exists()) {
                            val srcCanon = runCatching { source.canonicalPath }.getOrElse { source.absolutePath }
                            val tgtCanon = runCatching { target.canonicalPath }.getOrElse { target.absolutePath }
                            if (srcCanon == tgtCanon) {
                                skipped++
                                totalBytes = (totalBytes - itemSize).coerceAtLeast(copiedBytes)
                                completed++
                                emitProgress(completed, source.name, force = true)
                                continue
                            }
                        }

                        // Space check before COPY
                        val freeBytes = availableSpaceProvider(dest)
                        if (itemSize > freeBytes) {
                            skipped++
                            errors.add(
                                "${source.name}: Not enough space (need ${formatHumanBytes(itemSize)}, free ${formatHumanBytes(freeBytes)})"
                            )
                            totalBytes = (totalBytes - itemSize).coerceAtLeast(copiedBytes)
                            completed++
                            emitProgress(completed, source.name, force = true)
                            continue
                        }

                        if (conflictPolicy == ConflictPolicy.REPLACE && target.exists() &&
                            (!target.isDirectory || !source.isDirectory)
                        ) {
                            deleteRecursively(target, isCancelled)
                        }

                        val byteListener: (Long) -> Unit = { delta ->
                            copiedBytes += delta
                            emitProgress(completed, source.name, force = false)
                        }
                        if (source.isDirectory) {
                            copyDirectoryVerified(
                                sourceDir = source,
                                targetDir = target,
                                conflictPolicy = conflictPolicy,
                                isCancelled = isCancelled,
                                onBytesCopied = byteListener
                            )
                        } else {
                            copyFileVerified(
                                source = source,
                                target = target,
                                isCancelled = isCancelled,
                                onBytesCopied = byteListener
                            )
                        }
                        succeeded++
                        affected.add(target)
                        scannedPaths.addAll(preSourceFilePaths)
                        scannedPaths.addAll(collectIndividualFilePaths(listOf(target)))
                    }

                    FileOperationType.MOVE -> {
                        val moveVerdict = PathGuard.evaluateMutationTarget(source, PathMutationOp.MOVE_SOURCE)
                        if (!moveVerdict.allowed) {
                            failed++
                            errors.add("${source.name}: ${moveVerdict.reason ?: "Protected path"}")
                            totalBytes = (totalBytes - itemSize).coerceAtLeast(copiedBytes)
                            completed++
                            emitProgress(completed, source.name, force = true)
                            continue
                        }
                        val dest = destinationDir!!
                        if (source.parentFile?.canonicalPath == dest.canonicalPath &&
                            conflictPolicy != ConflictPolicy.KEEP_BOTH
                        ) {
                            skipped++
                            totalBytes = (totalBytes - itemSize).coerceAtLeast(copiedBytes)
                            completed++
                            emitProgress(completed, source.name, force = true)
                            continue
                        }
                        if (source.isDirectory && PathGuard.isInside(source, dest)) {
                            failed++
                            errors.add("${source.name}: Cannot move folder into itself")
                            totalBytes = (totalBytes - itemSize).coerceAtLeast(copiedBytes)
                            completed++
                            emitProgress(completed, source.name, force = true)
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
                            totalBytes = (totalBytes - itemSize).coerceAtLeast(copiedBytes)
                            completed++
                            emitProgress(completed, source.name, force = true)
                            continue
                        }

                        // Fast atomic rename when on same volume and target does not block directory merge
                        var movedByAtomicRename = false
                        if (!target.exists() && sameVolumeChecker(source, dest)) {
                            target.parentFile?.mkdirs()
                            if (source.renameTo(target)) {
                                movedByAtomicRename = true
                                copiedBytes += itemSize
                            }
                        }

                        if (!movedByAtomicRename) {
                            // Cross-volume or directory-merge copy needed -> check destination free space first
                            val freeBytes = availableSpaceProvider(dest)
                            if (itemSize > freeBytes) {
                                skipped++
                                errors.add(
                                    "${source.name}: Not enough space (need ${formatHumanBytes(itemSize)}, free ${formatHumanBytes(freeBytes)})"
                                )
                                totalBytes = (totalBytes - itemSize).coerceAtLeast(copiedBytes)
                                completed++
                                emitProgress(completed, source.name, force = true)
                                continue
                            }

                            if (conflictPolicy == ConflictPolicy.REPLACE && target.exists() &&
                                !(target.isDirectory && source.isDirectory)
                            ) {
                                deleteRecursively(target, isCancelled)
                            }

                            val byteListener: (Long) -> Unit = { delta ->
                                copiedBytes += delta
                                emitProgress(completed, source.name, force = false)
                            }
                            if (source.isDirectory) {
                                copyDirectoryVerified(
                                    sourceDir = source,
                                    targetDir = target,
                                    conflictPolicy = conflictPolicy,
                                    isCancelled = isCancelled,
                                    onBytesCopied = byteListener
                                )
                                if (isCancelled()) throw OperationCancelledException()
                                if (!deleteRecursively(source)) {
                                    throw IOException("Copied folder to destination, but could not remove original ${source.name}")
                                }
                            } else {
                                copyFileVerified(
                                    source = source,
                                    target = target,
                                    isCancelled = isCancelled,
                                    onBytesCopied = byteListener
                                )
                                if (isCancelled()) throw OperationCancelledException()
                                if (!source.delete()) {
                                    throw IOException("Copied file to destination, but could not remove original ${source.name}")
                                }
                            }
                        }

                        succeeded++
                        affected.add(target)
                        movedPairs.add(source.absolutePath to target.absolutePath)
                        scannedPaths.addAll(preSourceFilePaths)
                        scannedPaths.addAll(collectIndividualFilePaths(listOf(target)))
                    }

                    FileOperationType.EXTRACT -> {
                        val destFolder = if (destinationDir != null) {
                            ArchiveExtractor.resolveDestinationSubfolder(source, destinationDir)
                        } else {
                            ArchiveExtractor.resolveExtractHereFolder(source)
                        }
                        val extractRes = ArchiveExtractor.extractArchive(
                            archiveFile = source,
                            destinationFolder = destFolder,
                            isCancelled = isCancelled,
                            onByteProgress = { bytesExtracted, _, _, _, entryName ->
                                onByteProgress(
                                    copiedBytes + bytesExtracted,
                                    maxOf(totalBytes, copiedBytes + bytesExtracted),
                                    completed,
                                    total,
                                    entryName
                                )
                            }
                        )
                        copiedBytes += extractRes.totalBytesExtracted
                        succeeded++
                        affected.addAll(extractRes.extractedFiles)
                        scannedPaths.addAll(extractRes.extractedFiles.map { it.absolutePath })
                    }

                    FileOperationType.COMPRESS -> {
                        val dest = destinationDir!!
                        val compressRes = ArchiveCompressor.compressToZip(
                            sources = listOf(source),
                            destinationDir = dest,
                            isCancelled = isCancelled,
                            onByteProgress = { bytesProcessed, _, _, _, entryName ->
                                onByteProgress(
                                    copiedBytes + bytesProcessed,
                                    maxOf(totalBytes, copiedBytes + bytesProcessed),
                                    completed,
                                    total,
                                    entryName
                                )
                            }
                        )
                        copiedBytes += compressRes.totalBytesProcessed
                        succeeded++
                        affected.add(compressRes.archiveFile)
                        scannedPaths.add(compressRes.archiveFile.absolutePath)
                    }
                }
            } catch (_: OperationCancelledException) {
                wasCancelled = true
                break
            } catch (_: InterruptedException) {
                wasCancelled = true
                break
            } catch (e: Exception) {
                failed++
                errors.add("${source.name}: ${e.message ?: "Operation failed"}")
            }

            completed++
            emitProgress(completed, source.name, force = true)
        }

        return ExecutionSummary(
            totalCount = total,
            successfulCount = succeeded,
            skippedCount = skipped,
            failedCount = failed,
            affectedFiles = affected,
            errors = errors,
            isCancelled = wasCancelled,
            scannedPaths = scannedPaths.toList(),
            movedPairs = movedPairs
        )
    }

    /**
     * Attempts atomic `renameTo` first. If across volumes / mount points, falls back to
     * 64KB buffered stream copy + strict byte-size verification before deleting source.
     * Never deletes [source] unless copy fully succeeded.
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
            if (isCancelled()) throw OperationCancelledException()
            if (!deleteRecursively(source)) {
                throw IOException("Copied folder to destination, but could not remove original ${source.name}")
            }
        } else {
            copyFileVerified(source, target, isCancelled = isCancelled)
            if (isCancelled()) throw OperationCancelledException()
            if (!source.delete()) {
                throw IOException("Copied file to destination, but could not remove original ${source.name}")
            }
        }
    }

    /**
     * Buffered 64KB copy followed by exact byte-size verification.
     * Deletes any partial [target] file if cancelled or if an I/O / verification error occurs.
     */
    fun copyFileVerified(
        source: File,
        target: File,
        isCancelled: () -> Boolean = { false },
        onBytesCopied: (Long) -> Unit = {}
    ) {
        if (!source.exists() || !source.isFile) {
            throw IOException("Source file does not exist: ${source.name}")
        }
        val expectedBytes = source.length()
        target.parentFile?.mkdirs()

        val buffer = ByteArray(BUFFER_SIZE_BYTES)
        var completedCleanly = false
        try {
            source.inputStream().use { input ->
                target.outputStream().use { output ->
                    while (true) {
                        if (isCancelled()) {
                            throw OperationCancelledException()
                        }
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        onBytesCopied(read.toLong())
                    }
                    output.flush()
                }
            }

            if (isCancelled()) {
                throw OperationCancelledException()
            }

            val writtenBytes = target.length()
            if (writtenBytes != expectedBytes) {
                throw IOException(
                    "Byte verification failed for ${source.name}: expected $expectedBytes, wrote $writtenBytes"
                )
            }
            val mod = source.lastModified()
            if (mod > 0L) target.setLastModified(mod)
            completedCleanly = true
        } finally {
            if (!completedCleanly && target.exists()) {
                runCatching { target.delete() }
            }
        }
    }

    private fun copyDirectoryVerified(
        sourceDir: File,
        targetDir: File,
        conflictPolicy: ConflictPolicy,
        isCancelled: () -> Boolean,
        onBytesCopied: (Long) -> Unit = {}
    ) {
        val createdFiles = mutableListOf<File>()
        val createdDirs = mutableListOf<File>()
        try {
            copyDirectoryRecursiveTracked(
                sourceDir = sourceDir,
                targetDir = targetDir,
                conflictPolicy = conflictPolicy,
                isCancelled = isCancelled,
                onBytesCopied = onBytesCopied,
                createdFiles = createdFiles,
                createdDirs = createdDirs
            )
        } catch (t: Throwable) {
            // Remove all partial/created files & newly created subdirectories from this failed folder copy
            for (file in createdFiles.asReversed()) {
                runCatching { if (file.exists()) file.delete() }
            }
            for (dir in createdDirs.asReversed()) {
                runCatching {
                    if (dir.exists() && dir.listFiles().isNullOrEmpty()) {
                        dir.delete()
                    }
                }
            }
            throw t
        }
    }

    private fun copyDirectoryRecursiveTracked(
        sourceDir: File,
        targetDir: File,
        conflictPolicy: ConflictPolicy,
        isCancelled: () -> Boolean,
        onBytesCopied: (Long) -> Unit,
        createdFiles: MutableList<File>,
        createdDirs: MutableList<File>
    ) {
        if (isCancelled()) throw OperationCancelledException()
        if (!targetDir.exists()) {
            if (!targetDir.mkdirs()) {
                throw IOException("Unable to create folder ${targetDir.name}")
            }
            createdDirs.add(targetDir)
        }
        val children = sourceDir.listFiles() ?: return
        for (child in children) {
            if (isCancelled()) throw OperationCancelledException()
            val destChild = ConflictNameResolver.resolveTargetFile(
                destinationDir = targetDir,
                originalName = child.name,
                policy = conflictPolicy,
                isDirectory = child.isDirectory
            ) ?: continue

            if (child.isDirectory) {
                copyDirectoryRecursiveTracked(
                    sourceDir = child,
                    targetDir = destChild,
                    conflictPolicy = conflictPolicy,
                    isCancelled = isCancelled,
                    onBytesCopied = onBytesCopied,
                    createdFiles = createdFiles,
                    createdDirs = createdDirs
                )
            } else {
                if (conflictPolicy == ConflictPolicy.REPLACE && destChild.exists()) {
                    destChild.delete()
                }
                val didExist = destChild.exists()
                copyFileVerified(
                    source = child,
                    target = destChild,
                    isCancelled = isCancelled,
                    onBytesCopied = onBytesCopied
                )
                if (!didExist && destChild.exists()) {
                    createdFiles.add(destChild)
                }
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
                    if (!deleteRecursively(child, isCancelled)) return false
                }
            }
        }
        return file.delete()
    }

    fun computeRecursiveSize(file: File): Long {
        if (!file.exists()) return 0L
        if (file.isFile) return file.length().coerceAtLeast(0L)
        var total = 0L
        val stack = ArrayDeque<File>()
        stack.addLast(file)
        while (stack.isNotEmpty()) {
            val current = stack.removeLast()
            val children = current.listFiles() ?: continue
            for (child in children) {
                if (child.isDirectory) {
                    stack.addLast(child)
                } else if (child.isFile) {
                    total += child.length().coerceAtLeast(0L)
                }
            }
        }
        return total
    }

    /**
     * Expands directories recursively into individual regular file paths so
     * `MediaScannerConnection.scanFile` updates MediaStore entries accurately.
     */
    fun collectIndividualFilePaths(files: List<File>): List<String> {
        if (files.isEmpty()) return emptyList()
        val paths = LinkedHashSet<String>()
        val stack = ArrayDeque<File>()
        for (item in files) {
            if (item.isDirectory) {
                stack.addLast(item)
            } else {
                paths.add(item.absolutePath)
            }
        }
        while (stack.isNotEmpty()) {
            val dir = stack.removeLast()
            val children = dir.listFiles() ?: continue
            for (child in children) {
                if (child.isDirectory) {
                    stack.addLast(child)
                } else {
                    paths.add(child.absolutePath)
                }
            }
        }
        return paths.toList()
    }

    fun defaultAvailableBytes(destDir: File): Long {
        val statFsFree = runCatching { StatFs(destDir.absolutePath).availableBytes }.getOrDefault(0L)
        if (statFsFree > 0L) return statFsFree
        return runCatching { destDir.usableSpace }.getOrDefault(0L)
    }

    fun areSameStorageVolume(source: File, destDir: File): Boolean {
        return runCatching {
            Files.getFileStore(source.toPath()) == Files.getFileStore(destDir.toPath())
        }.getOrDefault(false)
    }

    fun computePercent(
        copiedBytes: Long,
        totalBytes: Long,
        completedItems: Int,
        totalItems: Int
    ): Int {
        return if (totalBytes > 0L) {
            ((copiedBytes.coerceAtMost(totalBytes) * 100.0) / totalBytes.toDouble()).toInt().coerceIn(0, 100)
        } else if (totalItems > 0) {
            ((completedItems * 100f) / totalItems).toInt().coerceIn(0, 100)
        } else {
            100
        }
    }

    fun formatHumanBytes(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        if (safe < 1024L) return "$safe B"
        val kb = safe / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
        val gb = mb / 1024.0
        return String.format(Locale.US, "%.2f GB", gb)
    }

    fun formatMbProgress(copiedBytes: Long, totalBytes: Long): String {
        val safeTotal = totalBytes.coerceAtLeast(0L)
        val safeCopied = copiedBytes.coerceIn(0L, safeTotal.coerceAtLeast(copiedBytes))
        val copiedMb = safeCopied / (1024.0 * 1024.0)
        val totalMb = safeTotal / (1024.0 * 1024.0)
        return if (safeTotal in 1L until 102_400L) {
            String.format(Locale.US, "%.2f MB of %.2f MB", copiedMb, totalMb)
        } else {
            String.format(Locale.US, "%.1f MB of %.1f MB", copiedMb, totalMb)
        }
    }
}
