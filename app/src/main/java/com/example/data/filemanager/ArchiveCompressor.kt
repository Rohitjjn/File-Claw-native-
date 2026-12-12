package com.example.data.filemanager

import com.example.core.security.PathGuard
import com.example.domain.filemanager.FileOperationType
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class CompressResult(
    val archiveFile: File,
    val packedEntryCount: Int,
    val totalBytesProcessed: Long,
    val errors: List<String> = emptyList()
)

/**
 * Resolves which folder notification taps should open for completed archive tasks.
 */
object ArchiveNotificationDestinations {
    fun resolveCompletionFolder(
        opType: FileOperationType,
        extractedDestDir: File?,
        destinationParentDir: File?
    ): File? = when (opType) {
        FileOperationType.EXTRACT -> extractedDestDir ?: destinationParentDir
        FileOperationType.COMPRESS -> destinationParentDir
        else -> destinationParentDir
    }
}

/**
 * Memory-bounded streaming ZIP archive compressor with throttled byte-level progress
 * callbacks, cooperative cancellation, and automatic cleanup of partial output files.
 */
object ArchiveCompressor {

    private const val BUFFER_BYTES = 64 * 1024
    private const val PROGRESS_BYTE_STEP = 48L * 1024L
    private const val PROGRESS_TIME_STEP_MS = 100L

    fun computeTotalSourceBytes(sources: List<File>): Long {
        val visitedDirs = HashSet<String>()
        var total = 0L
        fun accumulate(file: File) {
            if (!file.exists()) return
            if (file.isDirectory) {
                val canon = runCatching { file.canonicalPath }.getOrElse { file.absolutePath }
                if (!visitedDirs.add(canon)) return
                file.listFiles()?.forEach { accumulate(it) }
            } else if (file.isFile) {
                total += file.length().coerceAtLeast(0L)
            }
        }
        sources.forEach { accumulate(it) }
        return total
    }

    fun resolveArchiveTargetFile(
        sources: List<File>,
        destinationDir: File,
        archiveBaseName: String? = null
    ): File {
        val explicitBase = archiveBaseName
            ?.trim()
            ?.let { raw ->
                if (raw.endsWith(".zip", ignoreCase = true) && raw.length > 4) {
                    raw.dropLast(4)
                } else {
                    raw
                }
            }
            ?.takeIf { it.isNotBlank() }

        val rawBase = when {
            explicitBase != null -> explicitBase
            sources.size == 1 -> {
                val single = sources.first()
                if (single.isDirectory) single.name else single.nameWithoutExtension.ifBlank { single.name }
            }
            else -> "Archive_${sources.size}_items"
        }
        val safeBase = PathGuard.sanitizeFileName(rawBase, "archive")
        return PathGuard.uniqueFile(destinationDir, "$safeBase.zip")
    }

    fun compressToZip(
        sources: List<File>,
        destinationDir: File,
        archiveBaseName: String? = null,
        plannedTargetFile: File? = null,
        isCancelled: () -> Boolean = { false },
        onByteProgress: ((bytesProcessed: Long, totalBytes: Long, itemsCompleted: Int, itemsTotal: Int, currentEntryName: String) -> Unit)? = null
    ): CompressResult {
        if (!destinationDir.exists() && !destinationDir.mkdirs()) {
            throw IOException("Cannot create destination folder: ${destinationDir.absolutePath}")
        }
        val existingSources = sources.filter { it.exists() }
        if (existingSources.isEmpty()) {
            throw IOException("No existing source files selected for compression")
        }

        val targetZip = plannedTargetFile
            ?.takeIf {
                !it.exists() &&
                    it.parentFile?.absolutePath == destinationDir.absolutePath &&
                    it.name.endsWith(".zip", ignoreCase = true)
            }
            ?: resolveArchiveTargetFile(existingSources, destinationDir, archiveBaseName)

        val totalBytes = computeTotalSourceBytes(existingSources).coerceAtLeast(1L)
        val totalItems = existingSources.size.coerceAtLeast(1)
        val canonicalDest = runCatching { targetZip.canonicalPath }.getOrElse { targetZip.absolutePath }
        val seenEntryPaths = HashSet<String>()
        val errors = ArrayList<String>()
        val buffer = ByteArray(BUFFER_BYTES)

        var bytesProcessed = 0L
        var lastReportedBytes = 0L
        var lastReportMs = 0L
        var packedCount = 0

        fun emitProgress(completedItems: Int, currentName: String, force: Boolean = false) {
            val now = System.currentTimeMillis()
            if (force ||
                bytesProcessed - lastReportedBytes >= PROGRESS_BYTE_STEP ||
                now - lastReportMs >= PROGRESS_TIME_STEP_MS
            ) {
                lastReportedBytes = bytesProcessed
                lastReportMs = now
                onByteProgress?.invoke(
                    bytesProcessed,
                    maxOf(totalBytes, bytesProcessed),
                    completedItems,
                    totalItems,
                    currentName
                )
            }
        }

        fun checkCancel() {
            if (isCancelled() || Thread.currentThread().isInterrupted) {
                throw InterruptedException("Compression cancelled")
            }
        }

        fun writeEntryRecursive(
            source: File,
            entryPath: String,
            zos: ZipOutputStream,
            itemIndex: Int,
            visitedDirs: MutableSet<String>
        ) {
            checkCancel()
            if (!source.exists()) return
            val canonicalChild = runCatching { source.canonicalPath }.getOrElse { source.absolutePath }
            if (canonicalChild == canonicalDest) return

            val normalized = entryPath.trimStart('/')
            if (normalized.isEmpty()) return

            if (source.isDirectory) {
                if (!visitedDirs.add(canonicalChild)) return
                val dirEntryName = if (normalized.endsWith("/")) normalized else "$normalized/"
                if (seenEntryPaths.add(dirEntryName)) {
                    val dirEntry = ZipEntry(dirEntryName).apply {
                        val mod = source.lastModified()
                        if (mod > 0L) time = mod
                    }
                    zos.putNextEntry(dirEntry)
                    zos.closeEntry()
                }
                val children = source.listFiles().orEmpty()
                for (child in children) {
                    writeEntryRecursive(
                        source = child,
                        entryPath = "$normalized/${child.name}",
                        zos = zos,
                        itemIndex = itemIndex,
                        visitedDirs = visitedDirs
                    )
                }
            } else if (source.isFile) {
                if (!seenEntryPaths.add(normalized)) return
                val entry = ZipEntry(normalized).apply {
                    val mod = source.lastModified()
                    if (mod > 0L) time = mod
                }
                zos.putNextEntry(entry)
                emitProgress(itemIndex, source.name, force = true)
                BufferedInputStream(FileInputStream(source), BUFFER_BYTES).use { input ->
                    while (true) {
                        checkCancel()
                        val read = input.read(buffer)
                        if (read <= 0) break
                        zos.write(buffer, 0, read)
                        bytesProcessed += read
                        emitProgress(itemIndex, source.name)
                    }
                }
                zos.closeEntry()
                packedCount++
            }
        }

        val visitedDirs = HashSet<String>()
        try {
            ZipOutputStream(BufferedOutputStream(FileOutputStream(targetZip), BUFFER_BYTES)).use { zos ->
                for ((idx, src) in existingSources.withIndex()) {
                    checkCancel()
                    writeEntryRecursive(
                        source = src,
                        entryPath = src.name,
                        zos = zos,
                        itemIndex = idx,
                        visitedDirs = visitedDirs
                    )
                }
            }
            emitProgress(totalItems, targetZip.name, force = true)
        } catch (ie: InterruptedException) {
            runCatching { targetZip.delete() }
            throw ie
        } catch (t: Throwable) {
            runCatching { targetZip.delete() }
            throw t
        }

        return CompressResult(
            archiveFile = targetZip,
            packedEntryCount = packedCount,
            totalBytesProcessed = bytesProcessed,
            errors = errors
        )
    }
}
