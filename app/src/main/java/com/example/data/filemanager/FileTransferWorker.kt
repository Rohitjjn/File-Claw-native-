package com.example.data.filemanager

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.MediaScannerConnection
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ForegroundInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.MainActivity
import com.example.domain.filemanager.ConflictPolicy
import com.example.domain.filemanager.FileOperationType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File

/**
 * WorkManager [CoroutineWorker] performing heavy/batch Copy, Move, and Delete operations
 * in the background with a Foreground Notification reporting live byte progress ("X MB of Y MB", %),
 * a Cancel notification action, and individual-file MediaStore rescanning.
 */
class FileTransferWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    private val notificationManager =
        appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        ensureNotificationChannel()

        val opType = runCatching {
            FileOperationType.valueOf(
                inputData.getString(KEY_OPERATION_TYPE) ?: FileOperationType.COPY.name
            )
        }.getOrDefault(FileOperationType.COPY)

        val conflictPolicy = runCatching {
            ConflictPolicy.valueOf(
                inputData.getString(KEY_CONFLICT_POLICY) ?: ConflictPolicy.KEEP_BOTH.name
            )
        }.getOrDefault(ConflictPolicy.KEEP_BOTH)

        val destPath = inputData.getString(KEY_DEST_DIR)
        val destDir = destPath?.takeIf { it.isNotBlank() }?.let { File(it) }
        val manifestPath = inputData.getString(KEY_MANIFEST_PATH)
        val sourcePaths = readManifestPaths(manifestPath)
        val sourceFiles = sourcePaths.map { File(it) }

        val notificationId = NOTIFICATION_ID_BASE + (id.hashCode() and 0x0FFF)
        val total = sourceFiles.size.coerceAtLeast(1)
        if (opType == FileOperationType.EXTRACT) {
            val password = inputData.getString(KEY_ARCHIVE_PASSWORD)
            val estTotal = sourceFiles.sumOf { f ->
                runCatching { ArchiveExtractor.inspectArchive(f).declaredUncompressedBytes }.getOrDefault(f.length())
            }.coerceAtLeast(1L)
            var lastCopiedBytes = 0L
            var lastTotalBytes = estTotal

            runCatching {
                setForeground(
                    createForegroundInfo(
                        notificationId = notificationId,
                        opType = opType,
                        copiedBytes = 0L,
                        totalBytes = estTotal,
                        completed = 0,
                        total = total,
                        currentFile = sourceFiles.firstOrNull()?.name.orEmpty()
                    )
                )
            }

            var accumulatedBytes = 0L
            var succeeded = 0
            var failed = 0
            var cancelled = false
            val extractedFilesAll = ArrayList<File>()
            val extractedDestDirs = ArrayList<File>()
            val errors = ArrayList<String>()

            for ((index, archive) in sourceFiles.withIndex()) {
                if (isStopped) {
                    cancelled = true
                    break
                }
                val targetFolder = if (destDir != null) {
                    ArchiveExtractor.resolveDestinationSubfolder(archive, destDir)
                } else {
                    ArchiveExtractor.resolveExtractHereFolder(archive)
                }
                val baseOffset = accumulatedBytes
                try {
                    val res = ArchiveExtractor.extractArchive(
                        archiveFile = archive,
                        destinationFolder = targetFolder,
                        password = password,
                        isCancelled = { isStopped },
                        onByteProgress = { bytesExtracted, _, _, _, entryName ->
                            val currentTotal = baseOffset + bytesExtracted
                            lastCopiedBytes = currentTotal
                            lastTotalBytes = maxOf(estTotal, currentTotal)
                            val pct = FileTransferExecutor.computePercent(
                                lastCopiedBytes,
                                lastTotalBytes,
                                index,
                                total
                            )
                            setProgressAsync(
                                workDataOf(
                                    KEY_PROGRESS_COMPLETED to index,
                                    KEY_PROGRESS_TOTAL to total,
                                    KEY_COPIED_BYTES to lastCopiedBytes,
                                    KEY_TOTAL_BYTES to lastTotalBytes,
                                    KEY_PROGRESS_PERCENT to pct,
                                    KEY_CURRENT_FILE to entryName,
                                    KEY_OPERATION_TYPE to opType.name
                                )
                            )
                            runCatching {
                                setForegroundAsync(
                                    createForegroundInfo(
                                        notificationId = notificationId,
                                        opType = opType,
                                        copiedBytes = lastCopiedBytes,
                                        totalBytes = lastTotalBytes,
                                        completed = index,
                                        total = total,
                                        currentFile = entryName
                                    )
                                )
                            }
                        }
                    )
                    accumulatedBytes += res.totalBytesExtracted
                    lastCopiedBytes = accumulatedBytes
                    lastTotalBytes = maxOf(estTotal, accumulatedBytes)
                    succeeded++
                    extractedFilesAll.addAll(res.extractedFiles)
                    extractedDestDirs.add(res.destinationFolder)
                } catch (ie: InterruptedException) {
                    cancelled = true
                    break
                } catch (t: Throwable) {
                    failed++
                    errors.add(t.message ?: "Could not extract ${archive.name}")
                }
            }

            manifestPath?.let { runCatching { File(it).delete() } }

            val extractedPaths = extractedFilesAll.map { it.absolutePath }
            val affectedManifestPath = if (extractedPaths.isNotEmpty()) {
                writeAffectedManifest(extractedPaths)
            } else {
                ""
            }
            scanIndividualPaths(extractedPaths)
            if (extractedFilesAll.isNotEmpty()) {
                CategoryStatsCache(applicationContext).adjustForFiles(extractedFilesAll, isRemoval = false)
            }

            val openFolder = ArchiveNotificationDestinations.resolveCompletionFolder(
                opType = FileOperationType.EXTRACT,
                extractedDestDir = extractedDestDirs.firstOrNull(),
                destinationParentDir = destDir
            )

            val outputData: Data = workDataOf(
                KEY_RESULT_SUCCEEDED to succeeded,
                KEY_RESULT_SKIPPED to 0,
                KEY_RESULT_FAILED to failed,
                KEY_RESULT_ERROR to errors.firstOrNull().orEmpty(),
                KEY_RESULT_CANCELLED to (cancelled || isStopped),
                KEY_COPIED_BYTES to lastCopiedBytes,
                KEY_TOTAL_BYTES to lastTotalBytes,
                KEY_RESULT_AFFECTED_MANIFEST to affectedManifestPath,
                KEY_RESULT_EXTRACTED_DEST to (extractedDestDirs.firstOrNull()?.absolutePath ?: ""),
                KEY_DEST_DIR to (openFolder?.absolutePath ?: "")
            )

            if (!cancelled && !isStopped && succeeded > 0) {
                val summaryBody = openFolder?.name?.takeIf { it.isNotBlank() }
                    ?: "$succeeded archive(s) extracted"
                postArchiveCompletionNotification(
                    title = "Extraction complete · Tap to open",
                    contentText = summaryBody,
                    openFolder = openFolder
                )
            }

            return@withContext if (failed > 0 && succeeded == 0 && !cancelled) {
                Result.failure(outputData)
            } else {
                Result.success(outputData)
            }
        }

        if (opType == FileOperationType.COMPRESS) {
            val archiveBaseName = inputData.getString(KEY_ARCHIVE_BASE_NAME)
            val targetDestDir = destDir ?: sourceFiles.firstOrNull()?.parentFile
            if (targetDestDir == null) {
                manifestPath?.let { runCatching { File(it).delete() } }
                return@withContext Result.failure(
                    workDataOf(KEY_RESULT_ERROR to "No valid destination folder for archive")
                )
            }
            val totalSourceBytes = ArchiveCompressor.computeTotalSourceBytes(sourceFiles).coerceAtLeast(1L)
            var lastBytesProcessed = 0L
            var lastTotalBytes = totalSourceBytes

            runCatching {
                setForeground(
                    createForegroundInfo(
                        notificationId = notificationId,
                        opType = opType,
                        copiedBytes = 0L,
                        totalBytes = totalSourceBytes,
                        completed = 0,
                        total = total,
                        currentFile = sourceFiles.firstOrNull()?.name.orEmpty()
                    )
                )
            }

            var cancelled = false
            var succeeded = 0
            var failed = 0
            var errorMessage = ""
            var createdArchive: File? = null

            try {
                val result = ArchiveCompressor.compressToZip(
                    sources = sourceFiles,
                    destinationDir = targetDestDir,
                    archiveBaseName = archiveBaseName,
                    isCancelled = { isStopped },
                    onByteProgress = { bytesProcessed, byteTotal, completedItems, itemCount, currentName ->
                        lastBytesProcessed = bytesProcessed
                        lastTotalBytes = byteTotal
                        val pct = FileTransferExecutor.computePercent(
                            bytesProcessed,
                            byteTotal,
                            completedItems,
                            itemCount
                        )
                        setProgressAsync(
                            workDataOf(
                                KEY_PROGRESS_COMPLETED to completedItems,
                                KEY_PROGRESS_TOTAL to itemCount,
                                KEY_COPIED_BYTES to bytesProcessed,
                                KEY_TOTAL_BYTES to byteTotal,
                                KEY_PROGRESS_PERCENT to pct,
                                KEY_CURRENT_FILE to currentName,
                                KEY_OPERATION_TYPE to opType.name
                            )
                        )
                        runCatching {
                            setForegroundAsync(
                                createForegroundInfo(
                                    notificationId = notificationId,
                                    opType = opType,
                                    copiedBytes = bytesProcessed,
                                    totalBytes = byteTotal,
                                    completed = completedItems,
                                    total = itemCount,
                                    currentFile = currentName
                                )
                            )
                        }
                    }
                )
                createdArchive = result.archiveFile
                lastBytesProcessed = maxOf(lastBytesProcessed, result.totalBytesProcessed)
                succeeded = 1
            } catch (_: InterruptedException) {
                cancelled = true
            } catch (t: Throwable) {
                failed = 1
                errorMessage = t.message ?: "Compression failed"
            }

            manifestPath?.let { runCatching { File(it).delete() } }

            val affectedList = createdArchive?.let { listOf(it) }.orEmpty()
            val affectedPaths = affectedList.map { it.absolutePath }
            val affectedManifestPath = if (affectedPaths.isNotEmpty()) {
                writeAffectedManifest(affectedPaths)
            } else {
                ""
            }
            if (affectedPaths.isNotEmpty()) {
                scanIndividualPaths(affectedPaths)
                CategoryStatsCache(applicationContext).adjustForFiles(affectedList, isRemoval = false)
            }

            val openFolder = ArchiveNotificationDestinations.resolveCompletionFolder(
                opType = FileOperationType.COMPRESS,
                extractedDestDir = null,
                destinationParentDir = targetDestDir
            )

            val outputData: Data = workDataOf(
                KEY_RESULT_SUCCEEDED to succeeded,
                KEY_RESULT_SKIPPED to 0,
                KEY_RESULT_FAILED to failed,
                KEY_RESULT_ERROR to errorMessage,
                KEY_RESULT_CANCELLED to (cancelled || isStopped),
                KEY_COPIED_BYTES to lastBytesProcessed,
                KEY_TOTAL_BYTES to lastTotalBytes,
                KEY_RESULT_AFFECTED_MANIFEST to affectedManifestPath,
                KEY_DEST_DIR to (openFolder?.absolutePath ?: "")
            )

            if (!cancelled && !isStopped && succeeded > 0 && createdArchive != null) {
                val folderLabel = openFolder?.name?.takeIf { it.isNotBlank() }.orEmpty()
                val body = if (folderLabel.isNotBlank()) {
                    "${createdArchive.name} in $folderLabel"
                } else {
                    createdArchive.name
                }
                postArchiveCompletionNotification(
                    title = "Compression complete · Tap to open",
                    contentText = body,
                    openFolder = openFolder
                )
            }

            return@withContext if (failed > 0 && succeeded == 0 && !cancelled) {
                Result.failure(outputData)
            } else {
                Result.success(outputData)
            }
        }

        val initialTotalBytes = sourceFiles.sumOf { FileTransferExecutor.computeRecursiveSize(it) }
        var lastCopiedBytes = 0L
        var lastTotalBytes = initialTotalBytes

        runCatching {
            setForeground(
                createForegroundInfo(
                    notificationId = notificationId,
                    opType = opType,
                    copiedBytes = 0L,
                    totalBytes = initialTotalBytes,
                    completed = 0,
                    total = total,
                    currentFile = sourceFiles.firstOrNull()?.name.orEmpty()
                )
            )
        }

        val isTrashMove = inputData.getBoolean(KEY_IS_TRASH_MOVE, false)
        val summary = FileTransferExecutor.executeBatch(
            type = opType,
            sources = sourceFiles,
            destinationDir = destDir,
            conflictPolicy = conflictPolicy,
            isTrashMove = isTrashMove,
            isCancelled = { isStopped },
            onByteProgress = { copiedBytes, totalBytes, completed, count, currentName ->
                lastCopiedBytes = copiedBytes
                lastTotalBytes = totalBytes
                val pct = FileTransferExecutor.computePercent(copiedBytes, totalBytes, completed, count)
                setProgressAsync(
                    workDataOf(
                        KEY_PROGRESS_COMPLETED to completed,
                        KEY_PROGRESS_TOTAL to count,
                        KEY_COPIED_BYTES to copiedBytes,
                        KEY_TOTAL_BYTES to totalBytes,
                        KEY_PROGRESS_PERCENT to pct,
                        KEY_CURRENT_FILE to currentName,
                        KEY_OPERATION_TYPE to opType.name
                    )
                )
                runCatching {
                    setForegroundAsync(
                        createForegroundInfo(
                            notificationId = notificationId,
                            opType = opType,
                            copiedBytes = copiedBytes,
                            totalBytes = totalBytes,
                            completed = completed,
                            total = count,
                            currentFile = currentName
                        )
                    )
                }
            }
        )

        // Clean up temporary manifest file
        manifestPath?.let { runCatching { File(it).delete() } }

        if (isTrashMove && summary.movedPairs.isNotEmpty()) {
            TrashVaultPolicy.recordTrashedItems(applicationContext, summary.movedPairs)
        }

        val affectedManifestPath = if (summary.affectedFiles.isNotEmpty()) {
            writeAffectedManifest(summary.affectedFiles.map { it.absolutePath })
        } else {
            ""
        }

        // Notify MediaStore for all individual source and destination files
        scanIndividualPaths(summary.scannedPaths)

        // Keep MediaStore category cache immediately in sync after background mutations
        val cache = CategoryStatsCache(applicationContext)
        when {
            opType == FileOperationType.DELETE || isTrashMove -> {
                cache.adjustForFiles(summary.affectedFiles, isRemoval = true)
            }
            opType == FileOperationType.COPY -> cache.adjustForFiles(summary.affectedFiles, isRemoval = false)
            opType == FileOperationType.MOVE -> Unit // Moving existing files preserves category totals; MediaStore generation token reconciles
        }

        val outputData: Data = workDataOf(
            KEY_RESULT_SUCCEEDED to summary.successfulCount,
            KEY_RESULT_SKIPPED to summary.skippedCount,
            KEY_RESULT_FAILED to summary.failedCount,
            KEY_RESULT_ERROR to summary.errors.firstOrNull().orEmpty(),
            KEY_RESULT_CANCELLED to (summary.isCancelled || isStopped),
            KEY_COPIED_BYTES to lastCopiedBytes,
            KEY_TOTAL_BYTES to lastTotalBytes,
            KEY_RESULT_AFFECTED_MANIFEST to affectedManifestPath
        )

        if (summary.failedCount > 0 && summary.successfulCount == 0 && summary.skippedCount == 0) {
            Result.failure(outputData)
        } else {
            Result.success(outputData)
        }
    }

    private fun writeAffectedManifest(paths: List<String>): String {
        return runCatching {
            val dir = File(applicationContext.cacheDir, "work_manifests").apply { if (!exists()) mkdirs() }
            val out = File(dir, "affected_${id}.json")
            val arr = JSONArray()
            paths.forEach { arr.put(it) }
            out.writeText(arr.toString())
            out.absolutePath
        }.getOrDefault("")
    }

    private fun scanIndividualPaths(paths: List<String>) {
        if (paths.isEmpty()) return
        paths.chunked(500).forEach { chunk ->
            runCatching {
                MediaScannerConnection.scanFile(
                    applicationContext,
                    chunk.toTypedArray(),
                    null,
                    null
                )
            }
        }
    }

    private fun readManifestPaths(manifestPath: String?): List<String> {
        if (manifestPath.isNullOrBlank()) return emptyList()
        val file = File(manifestPath)
        if (!file.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(file.readText())
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val path = arr.optString(i)
                    if (path.isNotBlank()) add(path)
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (notificationManager.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "File Operations",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Shows progress for file copy, move, delete, and archive tasks"
                    setShowBadge(false)
                }
                notificationManager.createNotificationChannel(channel)
            }
            if (notificationManager.getNotificationChannel(ARCHIVE_COMPLETE_CHANNEL_ID) == null) {
                val doneChannel = NotificationChannel(
                    ARCHIVE_COMPLETE_CHANNEL_ID,
                    "Archive Tasks",
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = "Notifications when archive extraction or compression completes"
                }
                notificationManager.createNotificationChannel(doneChannel)
            }
        }
    }

    private fun buildOpenArchiveModalPendingIntent(notificationId: Int): PendingIntent {
        val intent = Intent(applicationContext, MainActivity::class.java).apply {
            action = "com.example.action.OPEN_ARCHIVE_MODAL"
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_ARCHIVE_MODAL, true)
        }
        return PendingIntent.getActivity(
            applicationContext,
            notificationId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun postArchiveCompletionNotification(
        title: String,
        contentText: String,
        openFolder: File?
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                applicationContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val completeId = NOTIFICATION_COMPLETE_ID_BASE + (id.hashCode() and 0x0FFF)
        val intent = Intent(applicationContext, MainActivity::class.java).apply {
            action = "com.example.action.OPEN_ARCHIVE_FOLDER"
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (openFolder != null) {
                putExtra(EXTRA_OPEN_FOLDER_PATH, openFolder.absolutePath)
            }
        }
        val contentIntent = PendingIntent.getActivity(
            applicationContext,
            completeId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(applicationContext, ARCHIVE_COMPLETE_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(title)
            .setContentText(contentText)
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        runCatching { notificationManager.notify(completeId, notification) }
    }

    private fun createForegroundInfo(
        notificationId: Int,
        opType: FileOperationType,
        copiedBytes: Long,
        totalBytes: Long,
        completed: Int,
        total: Int,
        currentFile: String
    ): ForegroundInfo {
        val pct = FileTransferExecutor.computePercent(copiedBytes, totalBytes, completed, total)
        val title = "${opType.label} · $pct%"
        val content = if (totalBytes > 0L) {
            val mbLabel = FileTransferExecutor.formatMbProgress(copiedBytes, totalBytes)
            if (currentFile.isNotBlank()) "$mbLabel · $currentFile" else mbLabel
        } else {
            if (currentFile.isNotBlank()) "$completed/$total · $currentFile" else "$completed/$total files"
        }

        val cancelIntent = WorkManager.getInstance(applicationContext).createCancelPendingIntent(id)

        val builder = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(content)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, pct, false)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Cancel", cancelIntent)
        if (opType == FileOperationType.EXTRACT || opType == FileOperationType.COMPRESS) {
            builder.setContentIntent(buildOpenArchiveModalPendingIntent(notificationId))
        }
        val notification = builder.build()

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                notificationId,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(notificationId, notification)
        }
    }

    companion object {
        const val CHANNEL_ID = "file_claw_file_ops"
        const val ARCHIVE_COMPLETE_CHANNEL_ID = "file_claw_archive_done"
        private const val NOTIFICATION_ID_BASE = 4100
        private const val NOTIFICATION_COMPLETE_ID_BASE = 5100

        const val EXTRA_OPEN_ARCHIVE_MODAL = "com.example.extra.OPEN_ARCHIVE_MODAL"
        const val EXTRA_OPEN_FOLDER_PATH = "com.example.extra.OPEN_FOLDER_PATH"

        const val KEY_OPERATION_TYPE = "op_type"
        const val KEY_DEST_DIR = "dest_dir"
        const val KEY_CONFLICT_POLICY = "conflict_policy"
        const val KEY_MANIFEST_PATH = "manifest_path"
        const val KEY_IS_TRASH_MOVE = "is_trash_move"
        const val KEY_ARCHIVE_PASSWORD = "archive_password"
        const val KEY_ARCHIVE_BASE_NAME = "archive_base_name"

        const val KEY_PROGRESS_COMPLETED = "progress_completed"
        const val KEY_PROGRESS_TOTAL = "progress_total"
        const val KEY_COPIED_BYTES = "progress_copied_bytes"
        const val KEY_TOTAL_BYTES = "progress_total_bytes"
        const val KEY_PROGRESS_PERCENT = "progress_percent"
        const val KEY_CURRENT_FILE = "current_file"

        const val KEY_RESULT_SUCCEEDED = "result_succeeded"
        const val KEY_RESULT_SKIPPED = "result_skipped"
        const val KEY_RESULT_FAILED = "result_failed"
        const val KEY_RESULT_ERROR = "result_error"
        const val KEY_RESULT_CANCELLED = "result_cancelled"
        const val KEY_RESULT_AFFECTED_MANIFEST = "result_affected_manifest"
        const val KEY_RESULT_EXTRACTED_DEST = "result_extracted_dest"
    }
}
