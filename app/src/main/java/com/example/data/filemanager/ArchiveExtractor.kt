package com.example.data.filemanager

import android.os.StatFs
import com.example.core.archive.ArchiveLimitExceededException
import com.example.core.archive.ArchivePaths
import com.example.core.archive.LimitedInputStream
import com.example.core.security.PathGuard
import com.example.core.security.PathMutationOp
import com.example.domain.filemanager.ConflictNameResolver
import com.example.domain.filemanager.ConflictPolicy
import net.lingala.zip4j.ZipFile
import net.lingala.zip4j.exception.ZipException
import net.lingala.zip4j.model.FileHeader
import org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.Collections
import java.util.Locale

enum class SupportedArchiveFormat {
    ZIP,
    SEVEN_Z,
    TAR,
    TAR_GZ,
    TAR_XZ,
    GZ,
    XZ
}

data class ArchiveInspectionResult(
    val archiveFile: File,
    val format: SupportedArchiveFormat,
    val entryCount: Int,
    val declaredUncompressedBytes: Long,
    val maxCompressionRatio: Double,
    val requiresPassword: Boolean,
    val requiresRatioConfirmation: Boolean
)

data class ExtractResult(
    val destinationFolder: File,
    val extractedFiles: List<File>,
    val totalBytesExtracted: Long,
    val entriesExtracted: Int,
    val skippedSymlinks: Int
)

class ArchivePasswordException(message: String) : IOException(message)
class ArchiveUnsafePathException(message: String) : SecurityException(message)

/**
 * Safe multi-format archive inspector and extractor for File Manager.
 * Supports: .zip, .7z, .tar, .tar.gz, .tgz, .tar.xz, .gz, .xz (RAR excluded).
 */
object ArchiveExtractor {

    const val MAX_UNCOMPRESSED_BYTES: Long = 4L * 1024L * 1024L * 1024L // 4 GB
    const val MAX_ENTRIES: Int = 100_000
    const val RATIO_WARNING_THRESHOLD: Double = 100.0
    private const val BUFFER_BYTES = 64 * 1024
    private const val UNIX_SYMLINK_TYPE_MASK = 0xF000
    private const val UNIX_SYMLINK_TYPE_VALUE = 0xA000
    private const val WINDOWS_REPARSE_POINT_ATTR = 0x0400

    fun detectFormat(fileName: String): SupportedArchiveFormat? {
        val lower = fileName.trim().lowercase(Locale.US)
        if (lower.endsWith(".rar")) return null
        return when {
            lower.endsWith(".tar.gz") || lower.endsWith(".tgz") -> SupportedArchiveFormat.TAR_GZ
            lower.endsWith(".tar.xz") || lower.endsWith(".txz") -> SupportedArchiveFormat.TAR_XZ
            lower.endsWith(".zip") -> SupportedArchiveFormat.ZIP
            lower.endsWith(".7z") -> SupportedArchiveFormat.SEVEN_Z
            lower.endsWith(".tar") -> SupportedArchiveFormat.TAR
            lower.endsWith(".gz") -> SupportedArchiveFormat.GZ
            lower.endsWith(".xz") -> SupportedArchiveFormat.XZ
            else -> null
        }
    }

    fun isSupportedArchiveName(fileName: String): Boolean = detectFormat(fileName) != null

    fun isSupportedArchive(file: File): Boolean = file.isFile && isSupportedArchiveName(file.name)

    fun baseNameWithoutArchiveExtension(fileName: String): String {
        val trimmed = fileName.trim()
        val lower = trimmed.lowercase(Locale.US)
        val compoundSuffixes = listOf(".tar.gz", ".tar.xz")
        for (suffix in compoundSuffixes) {
            if (lower.endsWith(suffix) && trimmed.length > suffix.length) {
                return trimmed.dropLast(suffix.length)
            }
        }
        val dot = trimmed.lastIndexOf('.')
        return if (dot > 0) trimmed.substring(0, dot) else trimmed.ifBlank { "extracted" }
    }

    fun resolveExtractHereFolder(archiveFile: File): File {
        val parent = archiveFile.parentFile ?: File(".")
        return resolveDestinationSubfolder(archiveFile, parent)
    }

    fun resolveDestinationSubfolder(archiveFile: File, destinationParent: File): File {
        val base = PathGuard.sanitizeFileName(
            baseNameWithoutArchiveExtension(archiveFile.name),
            "extracted"
        )
        return ConflictNameResolver.resolveTargetFile(
            destinationDir = destinationParent,
            originalName = base,
            policy = ConflictPolicy.KEEP_BOTH,
            isDirectory = true
        ) ?: PathGuard.uniqueFile(destinationParent, base)
    }

    fun isZipSymlink(externalFileAttributes: ByteArray?): Boolean {
        if (externalFileAttributes == null || externalFileAttributes.size < 4) return false
        val attrs = (externalFileAttributes[0].toInt() and 0xFF) or
            ((externalFileAttributes[1].toInt() and 0xFF) shl 8) or
            ((externalFileAttributes[2].toInt() and 0xFF) shl 16) or
            ((externalFileAttributes[3].toInt() and 0xFF) shl 24)
        val unixMode = (attrs ushr 16) and 0xFFFF
        return (unixMode and UNIX_SYMLINK_TYPE_MASK) == UNIX_SYMLINK_TYPE_VALUE
    }

    fun isSevenZSymlink(entry: SevenZArchiveEntry): Boolean {
        if (entry.isAntiItem) return true
        return entry.hasWindowsAttributes && (entry.windowsAttributes and WINDOWS_REPARSE_POINT_ATTR) != 0
    }

    fun verifyZipPassword(archiveFile: File, password: String): Boolean {
        return runCatching {
            ZipFile(archiveFile).use { zf ->
                if (!zf.isEncrypted) return@use true
                if (password.isEmpty()) return@use false
                zf.setPassword(password.toCharArray())
                val firstEncrypted = zf.fileHeaders.firstOrNull { !it.isDirectory && it.isEncrypted }
                    ?: return@use true
                val buf = ByteArray(64)
                zf.getInputStream(firstEncrypted).use { stream ->
                    stream.read(buf)
                }
                true
            }
        }.getOrDefault(false)
    }

    fun inspectArchive(archiveFile: File): ArchiveInspectionResult {
        if (!archiveFile.exists() || !archiveFile.isFile) {
            throw IOException("Archive not found: ${archiveFile.name}")
        }
        val format = detectFormat(archiveFile.name)
            ?: throw UnsupportedOperationException("Unsupported archive format: ${archiveFile.name}")

        return when (format) {
            SupportedArchiveFormat.ZIP -> inspectZip(archiveFile, format)
            SupportedArchiveFormat.SEVEN_Z -> inspectSevenZ(archiveFile, format)
            SupportedArchiveFormat.TAR,
            SupportedArchiveFormat.TAR_GZ,
            SupportedArchiveFormat.TAR_XZ -> inspectTarLike(archiveFile, format)
            SupportedArchiveFormat.GZ,
            SupportedArchiveFormat.XZ -> ArchiveInspectionResult(
                archiveFile = archiveFile,
                format = format,
                entryCount = 1,
                declaredUncompressedBytes = archiveFile.length().coerceAtLeast(0L),
                maxCompressionRatio = 1.0,
                requiresPassword = false,
                requiresRatioConfirmation = false
            )
        }
    }

    private fun inspectZip(archiveFile: File, format: SupportedArchiveFormat): ArchiveInspectionResult {
        var totalUncompressed = 0L
        var count = 0
        var maxRatio = 1.0
        val encrypted: Boolean
        ZipFile(archiveFile).use { zf ->
            encrypted = zf.isEncrypted
            val headers = zf.fileHeaders
            for (h in headers) {
                count++
                if (count > MAX_ENTRIES) {
                    throw ArchiveLimitExceededException("Archive exceeds $MAX_ENTRIES entry limit")
                }
                val u = h.uncompressedSize.coerceAtLeast(0L)
                val c = h.compressedSize.coerceAtLeast(0L)
                totalUncompressed += u
                if (totalUncompressed > MAX_UNCOMPRESSED_BYTES) {
                    throw ArchiveLimitExceededException("Archive exceeds 4 GB uncompressed limit")
                }
                if (c > 0L && u > c) {
                    val ratio = u.toDouble() / c.toDouble()
                    if (ratio > maxRatio) maxRatio = ratio
                }
            }
        }
        return ArchiveInspectionResult(
            archiveFile = archiveFile,
            format = format,
            entryCount = count,
            declaredUncompressedBytes = totalUncompressed,
            maxCompressionRatio = maxRatio,
            requiresPassword = encrypted,
            requiresRatioConfirmation = maxRatio > RATIO_WARNING_THRESHOLD
        )
    }

    private fun inspectSevenZ(archiveFile: File, format: SupportedArchiveFormat): ArchiveInspectionResult {
        var totalUncompressed = 0L
        var count = 0
        val encrypted: Boolean
        val archiveBytes = archiveFile.length().coerceAtLeast(1L)
        encrypted = try {
            SevenZFile.builder().setFile(archiveFile).get().use { sz ->
                while (true) {
                    val e = sz.nextEntry ?: break
                    count++
                    if (count > MAX_ENTRIES) {
                        throw ArchiveLimitExceededException("Archive exceeds $MAX_ENTRIES entry limit")
                    }
                    totalUncompressed += e.size.coerceAtLeast(0L)
                    if (totalUncompressed > MAX_UNCOMPRESSED_BYTES) {
                        throw ArchiveLimitExceededException("Archive exceeds 4 GB uncompressed limit")
                    }
                }
            }
            false
        } catch (e: Exception) {
            if (e is ArchiveLimitExceededException) throw e
            val msg = e.message?.lowercase(Locale.US).orEmpty()
            if (msg.contains("password") || e.javaClass.simpleName.contains("Password")) {
                true
            } else {
                throw e
            }
        }
        val overallRatio = if (!encrypted) totalUncompressed.toDouble() / archiveBytes.toDouble() else 1.0
        return ArchiveInspectionResult(
            archiveFile = archiveFile,
            format = format,
            entryCount = count,
            declaredUncompressedBytes = totalUncompressed,
            maxCompressionRatio = overallRatio,
            requiresPassword = encrypted,
            requiresRatioConfirmation = overallRatio > RATIO_WARNING_THRESHOLD
        )
    }

    private fun inspectTarLike(archiveFile: File, format: SupportedArchiveFormat): ArchiveInspectionResult {
        var count = 0
        var totalUncompressed = 0L
        val archiveBytes = archiveFile.length().coerceAtLeast(1L)
        openTarStream(archiveFile, format).use { tar ->
            while (true) {
                val entry = tar.nextEntry ?: break
                count++
                if (count > MAX_ENTRIES) {
                    throw ArchiveLimitExceededException("Archive exceeds $MAX_ENTRIES entry limit")
                }
                totalUncompressed += entry.size.coerceAtLeast(0L)
                if (totalUncompressed > MAX_UNCOMPRESSED_BYTES) {
                    throw ArchiveLimitExceededException("Archive exceeds 4 GB uncompressed limit")
                }
            }
        }
        val overallRatio = totalUncompressed.toDouble() / archiveBytes.toDouble()
        return ArchiveInspectionResult(
            archiveFile = archiveFile,
            format = format,
            entryCount = count,
            declaredUncompressedBytes = totalUncompressed,
            maxCompressionRatio = overallRatio,
            requiresPassword = false,
            requiresRatioConfirmation = overallRatio > RATIO_WARNING_THRESHOLD
        )
    }

    fun checkFreeSpace(destinationParent: File, requiredBytes: Long) {
        if (requiredBytes <= 0L) return
        var probe: File? = destinationParent
        while (probe != null && !probe.exists()) {
            probe = probe.parentFile
        }
        if (probe == null) return
        val available = runCatching {
            val sf = StatFs(probe.absolutePath)
            if (sf.totalBytes > 0L) sf.availableBytes else probe.usableSpace
        }.getOrElse { probe.usableSpace }
        if (probe.totalSpace > 0L && available < requiredBytes) {
            throw IOException("Not enough free storage space to extract")
        }
    }

    fun extractArchive(
        archiveFile: File,
        destinationFolder: File,
        password: String? = null,
        isCancelled: () -> Boolean = { false },
        onByteProgress: (bytesExtracted: Long, totalEstimatedBytes: Long, entriesDone: Int, totalEntries: Int, currentEntry: String) -> Unit = { _, _, _, _, _ -> }
    ): ExtractResult {
        if (!archiveFile.exists() || !archiveFile.isFile) {
            throw IOException("Archive not found: ${archiveFile.name}")
        }
        PathGuard.requireMutationAllowed(destinationFolder, PathMutationOp.EXTRACT_DEST)
        val format = detectFormat(archiveFile.name)
            ?: throw UnsupportedOperationException("Unsupported archive format: ${archiveFile.name}")

        val inspection = runCatching { inspectArchive(archiveFile) }.getOrNull()
        val requiredBytes = inspection?.declaredUncompressedBytes?.takeIf { it > 0L }
            ?: archiveFile.length().coerceAtLeast(0L)
        val destParent = destinationFolder.parentFile ?: destinationFolder
        checkFreeSpace(destParent, requiredBytes)

        val createdRootHere = !destinationFolder.exists()
        if (!destinationFolder.exists() && !destinationFolder.mkdirs()) {
            throw IOException("Could not create destination folder: ${destinationFolder.name}")
        }

        val estimatedTotalBytes = inspection?.declaredUncompressedBytes?.coerceAtLeast(1L)
            ?: archiveFile.length().coerceAtLeast(1L)
        val estimatedEntries = inspection?.entryCount?.coerceAtLeast(1) ?: 1

        try {
            val result = when (format) {
                SupportedArchiveFormat.ZIP -> extractZip(
                    archiveFile = archiveFile,
                    destRoot = destinationFolder,
                    password = password,
                    estimatedTotalBytes = estimatedTotalBytes,
                    estimatedEntries = estimatedEntries,
                    isCancelled = isCancelled,
                    onByteProgress = onByteProgress
                )
                SupportedArchiveFormat.SEVEN_Z -> extractSevenZ(
                    archiveFile = archiveFile,
                    destRoot = destinationFolder,
                    password = password,
                    estimatedTotalBytes = estimatedTotalBytes,
                    estimatedEntries = estimatedEntries,
                    isCancelled = isCancelled,
                    onByteProgress = onByteProgress
                )
                SupportedArchiveFormat.TAR,
                SupportedArchiveFormat.TAR_GZ,
                SupportedArchiveFormat.TAR_XZ -> extractTarLike(
                    archiveFile = archiveFile,
                    format = format,
                    destRoot = destinationFolder,
                    estimatedTotalBytes = estimatedTotalBytes,
                    estimatedEntries = estimatedEntries,
                    isCancelled = isCancelled,
                    onByteProgress = onByteProgress
                )
                SupportedArchiveFormat.GZ,
                SupportedArchiveFormat.XZ -> extractSingleCompressedStream(
                    archiveFile = archiveFile,
                    format = format,
                    destRoot = destinationFolder,
                    estimatedTotalBytes = estimatedTotalBytes,
                    isCancelled = isCancelled,
                    onByteProgress = onByteProgress
                )
            }
            return result
        } catch (t: Throwable) {
            if (createdRootHere) {
                runCatching { destinationFolder.deleteRecursively() }
            }
            throw t
        }
    }

    private fun extractZip(
        archiveFile: File,
        destRoot: File,
        password: String?,
        estimatedTotalBytes: Long,
        estimatedEntries: Int,
        isCancelled: () -> Boolean,
        onByteProgress: (Long, Long, Int, Int, String) -> Unit
    ): ExtractResult {
        val extracted = ArrayList<File>()
        var totalWritten = 0L
        var entriesDone = 0
        var skippedSymlinks = 0

        try {
            ZipFile(archiveFile).use { zf ->
                if (zf.isEncrypted) {
                    if (password.isNullOrEmpty()) {
                        throw ArchivePasswordException("Password required for ${archiveFile.name}")
                    }
                    zf.setPassword(password.toCharArray())
                }
                val headers: List<FileHeader> = zf.fileHeaders
                val totalEntries = headers.size.coerceAtLeast(estimatedEntries)
                for (header in headers) {
                    if (isCancelled()) throw InterruptedException("Extraction cancelled")
                    if (isZipSymlink(header.externalFileAttributes)) {
                        skippedSymlinks++
                        continue
                    }
                    val target = resolveSafeTarget(destRoot, header.fileName)
                    entriesDone++
                    if (entriesDone > MAX_ENTRIES) {
                        throw ArchiveLimitExceededException("Archive exceeds $MAX_ENTRIES entries")
                    }
                    if (header.isDirectory) {
                        target.mkdirs()
                        continue
                    }
                    target.parentFile?.mkdirs()
                    zf.getInputStream(header).use { rawStream ->
                        val remainingBudget = (MAX_UNCOMPRESSED_BYTES - totalWritten).coerceAtLeast(0L)
                        val limited = LimitedInputStream(rawStream, remainingBudget)
                        val written = copyWithProgress(
                            input = limited,
                            targetFile = target,
                            baseBytes = totalWritten,
                            estimatedTotal = estimatedTotalBytes,
                            entriesDone = entriesDone,
                            totalEntries = totalEntries,
                            entryName = target.name,
                            isCancelled = isCancelled,
                            onByteProgress = onByteProgress
                        )
                        totalWritten += written
                        if (totalWritten > MAX_UNCOMPRESSED_BYTES) {
                            throw ArchiveLimitExceededException("Archive exceeds 4 GB uncompressed limit")
                        }
                    }
                    extracted.add(target)
                }
            }
        } catch (ze: ZipException) {
            val msg = ze.message?.lowercase(Locale.US).orEmpty()
            if (ze.type == ZipException.Type.WRONG_PASSWORD || msg.contains("password")) {
                throw ArchivePasswordException("Incorrect archive password")
            }
            throw ze
        }

        return ExtractResult(
            destinationFolder = destRoot,
            extractedFiles = extracted,
            totalBytesExtracted = totalWritten,
            entriesExtracted = entriesDone,
            skippedSymlinks = skippedSymlinks
        )
    }

    private fun extractSevenZ(
        archiveFile: File,
        destRoot: File,
        password: String?,
        estimatedTotalBytes: Long,
        estimatedEntries: Int,
        isCancelled: () -> Boolean,
        onByteProgress: (Long, Long, Int, Int, String) -> Unit
    ): ExtractResult {
        val extracted = ArrayList<File>()
        var totalWritten = 0L
        var entriesDone = 0
        var skippedSymlinks = 0

        val builder = SevenZFile.builder().setFile(archiveFile)
        if (!password.isNullOrEmpty()) builder.setPassword(password.toCharArray())

        try {
            builder.get().use { sz ->
                while (true) {
                    if (isCancelled()) throw InterruptedException("Extraction cancelled")
                    val entry = sz.nextEntry ?: break
                    if (isSevenZSymlink(entry)) {
                        skippedSymlinks++
                        continue
                    }
                    val target = resolveSafeTarget(destRoot, entry.name ?: "")
                    entriesDone++
                    if (entriesDone > MAX_ENTRIES) {
                        throw ArchiveLimitExceededException("Archive exceeds $MAX_ENTRIES entries")
                    }
                    if (entry.isDirectory) {
                        target.mkdirs()
                        continue
                    }
                    target.parentFile?.mkdirs()
                    val remainingBudget = (MAX_UNCOMPRESSED_BYTES - totalWritten).coerceAtLeast(0L)
                    sz.getInputStream(entry).use { entryStream ->
                        val limited = LimitedInputStream(entryStream, remainingBudget)
                        val written = copyWithProgress(
                            input = limited,
                            targetFile = target,
                            baseBytes = totalWritten,
                            estimatedTotal = estimatedTotalBytes,
                            entriesDone = entriesDone,
                            totalEntries = estimatedEntries,
                            entryName = target.name,
                            isCancelled = isCancelled,
                            onByteProgress = onByteProgress
                        )
                        totalWritten += written
                        if (totalWritten > MAX_UNCOMPRESSED_BYTES) {
                            throw ArchiveLimitExceededException("Archive exceeds 4 GB uncompressed limit")
                        }
                    }
                    extracted.add(target)
                }
            }
        } catch (e: Exception) {
            val msg = e.message?.lowercase(Locale.US).orEmpty()
            if (msg.contains("password") || e.javaClass.simpleName.contains("Password")) {
                throw ArchivePasswordException("Incorrect or missing archive password")
            }
            throw e
        }

        return ExtractResult(
            destinationFolder = destRoot,
            extractedFiles = extracted,
            totalBytesExtracted = totalWritten,
            entriesExtracted = entriesDone,
            skippedSymlinks = skippedSymlinks
        )
    }

    private fun extractTarLike(
        archiveFile: File,
        format: SupportedArchiveFormat,
        destRoot: File,
        estimatedTotalBytes: Long,
        estimatedEntries: Int,
        isCancelled: () -> Boolean,
        onByteProgress: (Long, Long, Int, Int, String) -> Unit
    ): ExtractResult {
        val extracted = ArrayList<File>()
        var totalWritten = 0L
        var entriesDone = 0
        var skippedSymlinks = 0

        openTarStream(archiveFile, format).use { tar ->
            while (true) {
                if (isCancelled()) throw InterruptedException("Extraction cancelled")
                val entry: TarArchiveEntry = tar.nextEntry ?: break
                if (entry.isSymbolicLink || entry.isLink) {
                    skippedSymlinks++
                    continue
                }
                val target = resolveSafeTarget(destRoot, entry.name ?: "")
                entriesDone++
                if (entriesDone > MAX_ENTRIES) {
                    throw ArchiveLimitExceededException("Archive exceeds $MAX_ENTRIES entries")
                }
                if (entry.isDirectory) {
                    target.mkdirs()
                    continue
                }
                target.parentFile?.mkdirs()
                val remainingBudget = (MAX_UNCOMPRESSED_BYTES - totalWritten).coerceAtLeast(0L)
                // Wrap entry bytes with a non-closing bounded reader for current TAR entry
                val entryLimited = BoundedTarEntryInputStream(tar, remainingBudget)
                val written = copyWithProgress(
                    input = entryLimited,
                    targetFile = target,
                    baseBytes = totalWritten,
                    estimatedTotal = estimatedTotalBytes,
                    entriesDone = entriesDone,
                    totalEntries = estimatedEntries,
                    entryName = target.name,
                    isCancelled = isCancelled,
                    onByteProgress = onByteProgress
                )
                totalWritten += written
                if (totalWritten > MAX_UNCOMPRESSED_BYTES) {
                    throw ArchiveLimitExceededException("Archive exceeds 4 GB uncompressed limit")
                }
                extracted.add(target)
            }
        }

        return ExtractResult(
            destinationFolder = destRoot,
            extractedFiles = extracted,
            totalBytesExtracted = totalWritten,
            entriesExtracted = entriesDone,
            skippedSymlinks = skippedSymlinks
        )
    }

    private fun extractSingleCompressedStream(
        archiveFile: File,
        format: SupportedArchiveFormat,
        destRoot: File,
        estimatedTotalBytes: Long,
        isCancelled: () -> Boolean,
        onByteProgress: (Long, Long, Int, Int, String) -> Unit
    ): ExtractResult {
        val rawName = baseNameWithoutArchiveExtension(archiveFile.name)
        val safeTarget = resolveSafeTarget(destRoot, rawName)
        safeTarget.parentFile?.mkdirs()
        val rawStream = BufferedInputStream(FileInputStream(archiveFile), BUFFER_BYTES)
        val decompressedStream: InputStream = try {
            when (format) {
                SupportedArchiveFormat.GZ -> GzipCompressorInputStream(rawStream)
                SupportedArchiveFormat.XZ -> XZCompressorInputStream(rawStream)
                else -> throw UnsupportedOperationException("Unsupported single stream format")
            }
        } catch (t: Throwable) {
            rawStream.close()
            throw t
        }
        val written = decompressedStream.use { stream ->
            val limited = LimitedInputStream(stream, MAX_UNCOMPRESSED_BYTES)
            copyWithProgress(
                input = limited,
                targetFile = safeTarget,
                baseBytes = 0L,
                estimatedTotal = estimatedTotalBytes,
                entriesDone = 1,
                totalEntries = 1,
                entryName = safeTarget.name,
                isCancelled = isCancelled,
                onByteProgress = onByteProgress
            )
        }
        return ExtractResult(
            destinationFolder = destRoot,
            extractedFiles = listOf(safeTarget),
            totalBytesExtracted = written,
            entriesExtracted = 1,
            skippedSymlinks = 0
        )
    }

    private fun openTarStream(archiveFile: File, format: SupportedArchiveFormat): TarArchiveInputStream {
        val raw = BufferedInputStream(FileInputStream(archiveFile), BUFFER_BYTES)
        return try {
            when (format) {
                SupportedArchiveFormat.TAR -> TarArchiveInputStream(raw)
                SupportedArchiveFormat.TAR_GZ -> TarArchiveInputStream(GzipCompressorInputStream(raw))
                SupportedArchiveFormat.TAR_XZ -> TarArchiveInputStream(XZCompressorInputStream(raw))
                else -> throw UnsupportedOperationException("Unsupported tar format")
            }
        } catch (t: Throwable) {
            raw.close()
            throw t
        }
    }

    fun resolveSafeTarget(destRoot: File, rawEntryName: String): File {
        val normalized = ArchivePaths.normalize(rawEntryName)
            ?: throw ArchiveUnsafePathException("Blocked unsafe path in archive: $rawEntryName")
        val target = File(destRoot, normalized)
        if (!PathGuard.isInside(destRoot, target)) {
            throw ArchiveUnsafePathException("Blocked path traversal in archive: $rawEntryName")
        }
        return target
    }

    private fun copyWithProgress(
        input: InputStream,
        targetFile: File,
        baseBytes: Long,
        estimatedTotal: Long,
        entriesDone: Int,
        totalEntries: Int,
        entryName: String,
        isCancelled: () -> Boolean,
        onByteProgress: (Long, Long, Int, Int, String) -> Unit
    ): Long {
        val buf = ByteArray(BUFFER_BYTES)
        var written = 0L
        var lastReportMs = 0L
        try {
            FileOutputStream(targetFile).use { out ->
                while (true) {
                    if (isCancelled()) throw InterruptedException("Extraction cancelled")
                    val n = input.read(buf)
                    if (n <= 0) break
                    out.write(buf, 0, n)
                    written += n
                    val now = System.currentTimeMillis()
                    if (now - lastReportMs >= 150L) {
                        lastReportMs = now
                        val aggregate = baseBytes + written
                        onByteProgress(
                            aggregate,
                            maxOf(estimatedTotal, aggregate),
                            entriesDone,
                            totalEntries,
                            entryName
                        )
                    }
                }
            }
        } catch (t: Throwable) {
            runCatching { if (targetFile.exists()) targetFile.delete() }
            throw t
        }
        val aggregate = baseBytes + written
        onByteProgress(
            aggregate,
            maxOf(estimatedTotal, aggregate),
            entriesDone,
            totalEntries,
            entryName
        )
        return written
    }

    private val entryCountCache: MutableMap<String, Int> = Collections.synchronizedMap(
        object : LinkedHashMap<String, Int>(256, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Int>?): Boolean = size > 256
        }
    )

    /**
     * Off-main-thread cached entry counter for supported archives (.zip, .cbz, .jar, .7z, .tar, .tar.gz, .tgz, .tar.xz, .gz, .xz).
     * Returns null for unsupported/corrupted files (e.g. .rar) and caches negative sentinel to avoid repeated I/O while scrolling.
     */
    fun countArchiveEntriesCached(file: File): Int? {
        if (!file.isFile) return null
        val key = "${file.absolutePath}|${file.length()}|${file.lastModified()}"
        entryCountCache[key]?.let { cached ->
            return if (cached >= 0) cached else null
        }
        val lower = file.name.trim().lowercase(Locale.US)
        val counted = runCatching {
            when {
                lower.endsWith(".cbz") || lower.endsWith(".jar") -> {
                    java.util.zip.ZipFile(file).use { it.size() }
                }
                detectFormat(file.name) == SupportedArchiveFormat.ZIP -> {
                    java.util.zip.ZipFile(file).use { it.size() }
                }
                detectFormat(file.name) != null -> {
                    inspectArchive(file).entryCount
                }
                else -> -1
            }
        }.getOrElse { -1 }
        entryCountCache[key] = counted
        return if (counted >= 0) counted else null
    }

    /** Prevents closing the outer [TarArchiveInputStream] between entries while enforcing [limit]. */
    private class BoundedTarEntryInputStream(
        private val delegate: TarArchiveInputStream,
        private val limit: Long
    ) : InputStream() {
        private var count = 0L
        override fun read(): Int {
            val b = delegate.read()
            if (b >= 0) {
                count++
                if (count > limit) throw ArchiveLimitExceededException("Archive exceeds $limit bytes")
            }
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val n = delegate.read(b, off, len)
            if (n > 0) {
                count += n
                if (count > limit) throw ArchiveLimitExceededException("Archive exceeds $limit bytes")
            }
            return n
        }
    }
}
