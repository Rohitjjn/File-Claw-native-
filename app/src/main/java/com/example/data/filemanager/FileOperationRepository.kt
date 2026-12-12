package com.example.data.filemanager

import android.content.Context
import android.media.MediaScannerConnection
import androidx.lifecycle.Observer
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.example.core.security.PathGuard
import com.example.core.security.PathMutationOp
import com.example.domain.filemanager.ConflictNameResolver
import com.example.domain.filemanager.ConflictPolicy
import com.example.domain.filemanager.FileOperationProgress
import com.example.domain.filemanager.FileOperationType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File
import java.io.IOException
import java.util.UUID

/**
 * Unified repository for all file mutations:
 * - Fast single-item operations (Rename, Create Folder, Single Delete) execute immediately on [Dispatchers.IO]
 *   with optimistic cache updates, individual-file MediaStore scanning, and `Result<T>` return.
 * - Heavy/batch operations (Copy, Move, Batch Delete) run via [WorkManager] ([FileTransferWorker])
 *   with a Foreground Notification (byte progress + Cancel action) and live [StateFlow] progress updates.
 */
class FileOperationRepository(
    private val context: Context,
    private val categoryEngine: MediaStoreCategoryEngine
) {
    private val workManager: WorkManager? by lazy {
        runCatching { WorkManager.getInstance(context) }.getOrNull()
    }
    private val mainScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _operationProgress = MutableStateFlow<FileOperationProgress?>(null)
    val operationProgress: StateFlow<FileOperationProgress?> = _operationProgress.asStateFlow()

    private val _activeArchiveDisplayName = MutableStateFlow("")
    val activeArchiveDisplayName: StateFlow<String> = _activeArchiveDisplayName.asStateFlow()

    private var activeWorkId: UUID? = null
    @Volatile private var latestEnqueuedWorkId: UUID? = null
    @Volatile private var headlessCancelled: Boolean = false
    private var activeObserver: Observer<WorkInfo?>? = null

    private fun archivePrefs() = context.getSharedPreferences(PREFS_ARCHIVE_JOBS, Context.MODE_PRIVATE)

    private fun persistActiveArchiveJob(
        workId: UUID,
        opType: FileOperationType,
        displayName: String,
        totalCount: Int,
        totalBytes: Long
    ) {
        archivePrefs().edit()
            .putString(KEY_PREF_ARCHIVE_WORK_ID, workId.toString())
            .putString(KEY_PREF_ARCHIVE_OP_TYPE, opType.name)
            .putString(KEY_PREF_ARCHIVE_NAME, displayName)
            .putInt(KEY_PREF_ARCHIVE_TOTAL_COUNT, totalCount)
            .putLong(KEY_PREF_ARCHIVE_TOTAL_BYTES, totalBytes)
            .apply()
    }

    private fun clearPersistedArchiveJob() {
        archivePrefs().edit().clear().apply()
        _activeArchiveDisplayName.value = ""
    }

    fun hasRunningArchiveOperation(): Boolean {
        val current = _operationProgress.value ?: return false
        return current.isRunning &&
            (current.operationType == FileOperationType.EXTRACT || current.operationType == FileOperationType.COMPRESS)
    }

    fun resumeActiveArchiveJobIfNeeded() {
        val wm = workManager ?: return
        val prefs = archivePrefs()
        val rawId = prefs.getString(KEY_PREF_ARCHIVE_WORK_ID, null)?.takeIf { it.isNotBlank() } ?: return
        val savedUuid = runCatching { UUID.fromString(rawId) }.getOrNull() ?: run {
            clearPersistedArchiveJob()
            return
        }
        val opType = prefs.getString(KEY_PREF_ARCHIVE_OP_TYPE, null)?.let { raw ->
            runCatching { FileOperationType.valueOf(raw) }.getOrNull()
        } ?: FileOperationType.EXTRACT
        val displayName = prefs.getString(KEY_PREF_ARCHIVE_NAME, "").orEmpty()
        val totalCount = prefs.getInt(KEY_PREF_ARCHIVE_TOTAL_COUNT, 1).coerceAtLeast(1)
        val totalBytes = prefs.getLong(KEY_PREF_ARCHIVE_TOTAL_BYTES, 1L).coerceAtLeast(1L)

        if (activeWorkId == savedUuid && _operationProgress.value?.isRunning == true) {
            if (displayName.isNotBlank()) {
                _activeArchiveDisplayName.value = displayName
            }
            return
        }

        mainScope.launch(Dispatchers.IO) {
            val info = runCatching { wm.getWorkInfoById(savedUuid).get() }.getOrNull()
            if (info == null || info.state.isFinished) {
                clearPersistedArchiveJob()
            } else {
                latestEnqueuedWorkId = savedUuid
                _activeArchiveDisplayName.value = displayName
                observeWorkOnMain(wm, savedUuid, opType, totalCount, totalBytes, onCompleted = null)
            }
        }
    }

    private fun protectedAppRoots(): List<File> = listOf(
        File(context.filesDir, "private_safe"),
        File(context.filesDir, TrashVaultPolicy.LEGACY_TRASH_DIR_NAME),
        File(context.cacheDir, "safe_preview_tmp"),
        File(context.cacheDir, "saf_preview_tmp")
    )

    suspend fun createFolder(parentDir: File, rawName: String): Result<File> =
        withContext(Dispatchers.IO) {
            runCatching {
                val safeName = PathGuard.sanitizeFileName(rawName, "")
                    .trim()
                    .takeIf { it.isNotBlank() && it != "." && it != ".." }
                    ?: throw IllegalArgumentException("Invalid folder name")
                val target = File(parentDir, safeName)
                PathGuard.requireMutationAllowed(target, PathMutationOp.CREATE_FOLDER, protectedAppRoots())
                if (target.exists()) throw IllegalStateException("Folder already exists")
                if (!target.mkdirs()) throw IOException("Could not create folder")
                target
            }
        }

    suspend fun renameItem(target: File, rawNewName: String): Result<File> =
        withContext(Dispatchers.IO) {
            runCatching {
                if (!target.exists()) throw IllegalStateException("Item does not exist")
                PathGuard.requireMutationAllowed(target, PathMutationOp.RENAME, protectedAppRoots())
                val safeName = PathGuard.sanitizeFileName(rawNewName, "")
                    .trim()
                    .takeIf { it.isNotBlank() && it != "." && it != ".." }
                    ?: throw IllegalArgumentException("Invalid name")
                val parent = target.parentFile ?: throw IllegalStateException("No parent directory")
                val dest = File(parent, safeName)
                if (dest.exists()) throw IllegalStateException("An item named \"$safeName\" already exists")

                val preCat = if (target.isFile) CategoryStatsCache.classifyExtension(target.extension.lowercase()) else null
                val preSize = if (target.isFile) target.length().coerceAtLeast(0L) else 0L
                val prePaths = FileTransferExecutor.collectIndividualFilePaths(listOf(target))
                if (!target.renameTo(dest)) throw IOException("Rename failed")
                val postPaths = FileTransferExecutor.collectIndividualFilePaths(listOf(dest))

                // Optimistic cache sync only when extension category actually changes
                if (dest.isFile) {
                    val postCat = CategoryStatsCache.classifyExtension(dest.extension.lowercase())
                    val postSize = dest.length().coerceAtLeast(0L)
                    if (preCat != postCat) {
                        preCat?.let { categoryEngine.applyOptimisticDelta(it, -1, -preSize) }
                        postCat?.let { categoryEngine.applyOptimisticDelta(it, 1, postSize) }
                    }
                }
                scanPaths((prePaths + postPaths).distinct())
                dest
            }
        }

    suspend fun deleteSingleItem(target: File): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                if (!target.exists()) throw IllegalStateException("Item does not exist")
                val op = if (TrashVaultPolicy.isTrashPath(target.absolutePath)) {
                    PathMutationOp.PURGE_TRASH_ITEM
                } else {
                    PathMutationOp.DELETE
                }
                PathGuard.requireMutationAllowed(target, op, protectedAppRoots())
                val prePaths = FileTransferExecutor.collectIndividualFilePaths(listOf(target))
                if (target.isFile) {
                    categoryEngine.adjustForFiles(listOf(target), isRemoval = true)
                }
                if (!FileTransferExecutor.deleteRecursively(target)) {
                    throw IOException("Could not delete ${target.name}")
                }
                scanPaths(prePaths)
                Unit
            }
        }

    /**
     * Detects name collisions before enqueuing Copy or Move so the UI can show
     * the Conflict Resolution dialog (`REPLACE`, `SKIP`, `KEEP_BOTH`).
     */
    fun detectConflicts(sources: List<File>, destinationDir: File): List<File> =
        ConflictNameResolver.detectConflicts(sources, destinationDir)

    /**
     * Enqueues a batch Copy, Move, or Delete operation via WorkManager and streams
     * live byte progress to [operationProgress]. Returns the enqueued Work UUID.
     */
    suspend fun enqueueBatchOperation(
        type: FileOperationType,
        sources: List<File>,
        destinationDir: File? = null,
        conflictPolicy: ConflictPolicy = ConflictPolicy.KEEP_BOTH,
        isTrashMove: Boolean = false,
        onCompleted: ((FileOperationProgress) -> Unit)? = null
    ): UUID = withContext(Dispatchers.IO) {
        val protected = protectedAppRoots()
        if (destinationDir != null && (
                type == FileOperationType.COPY ||
                    (type == FileOperationType.MOVE && !isTrashMove) ||
                    type == FileOperationType.EXTRACT ||
                    type == FileOperationType.COMPRESS
                )
        ) {
            val destOp = when (type) {
                FileOperationType.COPY -> PathMutationOp.COPY_DEST
                FileOperationType.MOVE -> PathMutationOp.MOVE_DEST
                FileOperationType.EXTRACT -> PathMutationOp.EXTRACT_DEST
                FileOperationType.COMPRESS -> PathMutationOp.COMPRESS_DEST
                FileOperationType.DELETE -> PathMutationOp.DELETE
            }
            PathGuard.requireMutationAllowed(destinationDir, destOp, protected)
        }
        var firstRejectionReason: String? = null
        val safeSources = sources.filter { src ->
            val srcOp = when (type) {
                FileOperationType.DELETE -> if (TrashVaultPolicy.isTrashPath(src.absolutePath)) PathMutationOp.PURGE_TRASH_ITEM else PathMutationOp.DELETE
                FileOperationType.COPY -> PathMutationOp.COPY_SOURCE
                FileOperationType.MOVE -> if (isTrashMove) PathMutationOp.TRASH else PathMutationOp.MOVE_SOURCE
                FileOperationType.EXTRACT -> PathMutationOp.COPY_SOURCE
                FileOperationType.COMPRESS -> PathMutationOp.COMPRESS_SOURCE
            }
            val verdict = PathGuard.evaluateMutationTarget(src, srcOp, protected)
            if (!verdict.allowed && firstRejectionReason == null) {
                firstRejectionReason = verdict.reason
            }
            verdict.allowed
        }
        if (sources.isNotEmpty() && safeSources.isEmpty()) {
            throw SecurityException(firstRejectionReason ?: "Selected items are protected and cannot be modified")
        }

        val manifestFile = writeManifestFile(safeSources)
        val totalBytes = safeSources.sumOf { FileTransferExecutor.computeRecursiveSize(it) }
        val request = OneTimeWorkRequestBuilder<FileTransferWorker>()
            .setInputData(
                workDataOf(
                    FileTransferWorker.KEY_OPERATION_TYPE to type.name,
                    FileTransferWorker.KEY_DEST_DIR to (destinationDir?.absolutePath ?: ""),
                    FileTransferWorker.KEY_CONFLICT_POLICY to conflictPolicy.name,
                    FileTransferWorker.KEY_MANIFEST_PATH to manifestFile.absolutePath,
                    FileTransferWorker.KEY_IS_TRASH_MOVE to isTrashMove
                )
            )
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .build()

        headlessCancelled = false
        latestEnqueuedWorkId = request.id
        val initial = FileOperationProgress(
            workId = request.id.toString(),
            operationType = type,
            totalCount = safeSources.size,
            completedCount = 0,
            copiedBytes = 0L,
            totalBytes = totalBytes,
            currentFileName = safeSources.firstOrNull()?.name.orEmpty(),
            progressPercent = 0,
            isRunning = true,
            isFinished = false
        )
        _operationProgress.value = initial

        // Optimistic UI delta for deletions
        if (type == FileOperationType.DELETE && safeSources.isNotEmpty()) {
            categoryEngine.adjustForFiles(safeSources, isRemoval = true)
        }

        val wm = workManager
        if (wm != null) {
            observeWorkOnMain(wm, request.id, type, safeSources.size, totalBytes, onCompleted)
            wm.enqueueUniqueWork(
                "file_op_${request.id}",
                ExistingWorkPolicy.REPLACE,
                request
            )
        } else {
            // Fallback for headless test environments without WorkManager initialized
            var lastCopied = 0L
            var lastTotal = totalBytes
            val summary = FileTransferExecutor.executeBatch(
                type = type,
                sources = safeSources,
                destinationDir = destinationDir,
                conflictPolicy = conflictPolicy,
                isTrashMove = isTrashMove,
                isCancelled = { headlessCancelled },
                onByteProgress = { copiedBytes, byteTotal, completed, total, name ->
                    lastCopied = copiedBytes
                    lastTotal = byteTotal
                    val pct = FileTransferExecutor.computePercent(copiedBytes, byteTotal, completed, total)
                    _operationProgress.value = initial.copy(
                        completedCount = completed,
                        totalCount = total,
                        copiedBytes = copiedBytes,
                        totalBytes = byteTotal,
                        currentFileName = name,
                        progressPercent = pct
                    )
                }
            )
            if (isTrashMove && summary.movedPairs.isNotEmpty()) {
                TrashVaultPolicy.recordTrashedItems(context, summary.movedPairs)
                categoryEngine.adjustForFiles(summary.affectedFiles, isRemoval = true)
            }
            scanPaths(summary.scannedPaths)
            val finished = initial.copy(
                completedCount = summary.totalCount,
                copiedBytes = lastCopied,
                totalBytes = lastTotal,
                progressPercent = if (summary.isCancelled) {
                    FileTransferExecutor.computePercent(lastCopied, lastTotal, summary.successfulCount, summary.totalCount)
                } else {
                    100
                },
                isRunning = false,
                isFinished = true,
                isCancelled = summary.isCancelled,
                successfulCount = summary.successfulCount,
                skippedCount = summary.skippedCount,
                failedCount = summary.failedCount,
                errorMessage = summary.errors.firstOrNull(),
                affectedPaths = summary.affectedFiles.map { it.absolutePath }
            )
            _operationProgress.value = finished
            onCompleted?.invoke(finished)
        }
        request.id
    }

    suspend fun enqueueExtractOperation(
        archives: List<File>,
        destinationParentDir: File? = null,
        password: String? = null,
        onCompleted: ((FileOperationProgress) -> Unit)? = null
    ): UUID = withContext(Dispatchers.IO) {
        if (destinationParentDir != null) {
            PathGuard.requireMutationAllowed(destinationParentDir, PathMutationOp.EXTRACT_DEST, protectedAppRoots())
        }
        val manifestFile = writeManifestFile(archives)
        val estimatedTotalBytes = archives.sumOf { f ->
            runCatching { ArchiveExtractor.inspectArchive(f).declaredUncompressedBytes }.getOrDefault(f.length())
        }.coerceAtLeast(archives.sumOf { it.length() }.coerceAtLeast(1L))
        val request = OneTimeWorkRequestBuilder<FileTransferWorker>()
            .setInputData(
                workDataOf(
                    FileTransferWorker.KEY_OPERATION_TYPE to FileOperationType.EXTRACT.name,
                    FileTransferWorker.KEY_DEST_DIR to (destinationParentDir?.absolutePath ?: ""),
                    FileTransferWorker.KEY_CONFLICT_POLICY to ConflictPolicy.KEEP_BOTH.name,
                    FileTransferWorker.KEY_MANIFEST_PATH to manifestFile.absolutePath,
                    FileTransferWorker.KEY_ARCHIVE_PASSWORD to (password ?: "")
                )
            )
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .build()

        headlessCancelled = false
        latestEnqueuedWorkId = request.id
        val initial = FileOperationProgress(
            workId = request.id.toString(),
            operationType = FileOperationType.EXTRACT,
            totalCount = archives.size,
            completedCount = 0,
            copiedBytes = 0L,
            totalBytes = estimatedTotalBytes,
            currentFileName = archives.firstOrNull()?.name.orEmpty(),
            progressPercent = 0,
            isRunning = true,
            isFinished = false
        )
        _operationProgress.value = initial

        val displayName = if (archives.size == 1) {
            archives.first().name
        } else {
            "${archives.size} archives (${archives.firstOrNull()?.name.orEmpty()})"
        }
        _activeArchiveDisplayName.value = displayName

        val wm = workManager
        if (wm != null) {
            persistActiveArchiveJob(request.id, FileOperationType.EXTRACT, displayName, archives.size, estimatedTotalBytes)
            observeWorkOnMain(wm, request.id, FileOperationType.EXTRACT, archives.size, estimatedTotalBytes, onCompleted)
            wm.enqueueUniqueWork(
                "file_op_${request.id}",
                ExistingWorkPolicy.REPLACE,
                request
            )
        } else {
            var lastCopied = 0L
            var lastTotal = estimatedTotalBytes
            var succeeded = 0
            var failed = 0
            var cancelled = false
            val extractedFilesAll = ArrayList<File>()
            val destFolders = ArrayList<File>()
            val errors = ArrayList<String>()

            for ((index, archive) in archives.withIndex()) {
                if (headlessCancelled) {
                    cancelled = true
                    break
                }
                val targetFolder = if (destinationParentDir != null) {
                    ArchiveExtractor.resolveDestinationSubfolder(archive, destinationParentDir)
                } else {
                    ArchiveExtractor.resolveExtractHereFolder(archive)
                }
                val baseOffset = lastCopied
                try {
                    val res = ArchiveExtractor.extractArchive(
                        archiveFile = archive,
                        destinationFolder = targetFolder,
                        password = password,
                        isCancelled = { headlessCancelled },
                        onByteProgress = { bytesExtracted, _, _, _, entryName ->
                            lastCopied = baseOffset + bytesExtracted
                            lastTotal = maxOf(estimatedTotalBytes, lastCopied)
                            val pct = FileTransferExecutor.computePercent(lastCopied, lastTotal, index, archives.size)
                            _operationProgress.value = initial.copy(
                                completedCount = index,
                                totalCount = archives.size,
                                copiedBytes = lastCopied,
                                totalBytes = lastTotal,
                                currentFileName = entryName,
                                progressPercent = pct
                            )
                        }
                    )
                    lastCopied = baseOffset + res.totalBytesExtracted
                    lastTotal = maxOf(estimatedTotalBytes, lastCopied)
                    succeeded++
                    extractedFilesAll.addAll(res.extractedFiles)
                    destFolders.add(res.destinationFolder)
                } catch (_: InterruptedException) {
                    cancelled = true
                    break
                } catch (t: Throwable) {
                    failed++
                    errors.add(t.message ?: "Could not extract ${archive.name}")
                }
            }

            runCatching { manifestFile.delete() }
            val extractedPaths = extractedFilesAll.map { it.absolutePath }
            scanPaths(extractedPaths)
            if (extractedFilesAll.isNotEmpty()) {
                categoryEngine.adjustForFiles(extractedFilesAll, isRemoval = false)
            }
            val openDest = destFolders.firstOrNull()?.absolutePath
            val finished = initial.copy(
                completedCount = archives.size,
                copiedBytes = lastCopied,
                totalBytes = lastTotal,
                progressPercent = if (cancelled) {
                    FileTransferExecutor.computePercent(lastCopied, lastTotal, succeeded, archives.size)
                } else {
                    100
                },
                isRunning = false,
                isFinished = true,
                isCancelled = cancelled,
                successfulCount = succeeded,
                skippedCount = 0,
                failedCount = failed,
                errorMessage = errors.firstOrNull(),
                affectedPaths = extractedPaths,
                extractedDestPath = openDest,
                destinationFolderPath = openDest
            )
            clearPersistedArchiveJob()
            _operationProgress.value = finished
            onCompleted?.invoke(finished)
        }
        request.id
    }

    suspend fun enqueueCompressOperation(
        sources: List<File>,
        destinationDir: File,
        archiveBaseName: String? = null,
        onCompleted: ((FileOperationProgress) -> Unit)? = null
    ): UUID = withContext(Dispatchers.IO) {
        val protected = protectedAppRoots()
        PathGuard.requireMutationAllowed(destinationDir, PathMutationOp.COMPRESS_DEST, protected)
        val safeSources = sources.filter { src ->
            PathGuard.evaluateMutationTarget(src, PathMutationOp.COMPRESS_SOURCE, protected).allowed
        }
        if (safeSources.isEmpty()) {
            throw SecurityException("Selected items cannot be compressed")
        }

        val plannedArchive = ArchiveCompressor.resolveArchiveTargetFile(safeSources, destinationDir, archiveBaseName)
        val displayName = plannedArchive.name
        val totalSourceBytes = ArchiveCompressor.computeTotalSourceBytes(safeSources).coerceAtLeast(1L)
        val manifestFile = writeManifestFile(safeSources)

        val request = OneTimeWorkRequestBuilder<FileTransferWorker>()
            .setInputData(
                workDataOf(
                    FileTransferWorker.KEY_OPERATION_TYPE to FileOperationType.COMPRESS.name,
                    FileTransferWorker.KEY_DEST_DIR to destinationDir.absolutePath,
                    FileTransferWorker.KEY_CONFLICT_POLICY to ConflictPolicy.KEEP_BOTH.name,
                    FileTransferWorker.KEY_MANIFEST_PATH to manifestFile.absolutePath,
                    FileTransferWorker.KEY_ARCHIVE_BASE_NAME to plannedArchive.nameWithoutExtension
                )
            )
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .build()

        headlessCancelled = false
        latestEnqueuedWorkId = request.id
        _activeArchiveDisplayName.value = displayName
        val initial = FileOperationProgress(
            workId = request.id.toString(),
            operationType = FileOperationType.COMPRESS,
            totalCount = safeSources.size,
            completedCount = 0,
            copiedBytes = 0L,
            totalBytes = totalSourceBytes,
            currentFileName = safeSources.firstOrNull()?.name.orEmpty(),
            progressPercent = 0,
            isRunning = true,
            isFinished = false
        )
        _operationProgress.value = initial

        val wm = workManager
        if (wm != null) {
            persistActiveArchiveJob(request.id, FileOperationType.COMPRESS, displayName, safeSources.size, totalSourceBytes)
            observeWorkOnMain(wm, request.id, FileOperationType.COMPRESS, safeSources.size, totalSourceBytes, onCompleted)
            wm.enqueueUniqueWork(
                "file_op_${request.id}",
                ExistingWorkPolicy.REPLACE,
                request
            )
        } else {
            var lastCopied = 0L
            var lastTotal = totalSourceBytes
            var succeeded = 0
            var failed = 0
            var cancelled = false
            var errorMessage: String? = null
            var createdArchive: File? = null

            try {
                val res = ArchiveCompressor.compressToZip(
                    sources = safeSources,
                    destinationDir = destinationDir,
                    archiveBaseName = archiveBaseName,
                    plannedTargetFile = plannedArchive,
                    isCancelled = { headlessCancelled },
                    onByteProgress = { bytesProcessed, byteTotal, completedItems, itemCount, entryName ->
                        lastCopied = bytesProcessed
                        lastTotal = byteTotal
                        val pct = FileTransferExecutor.computePercent(bytesProcessed, byteTotal, completedItems, itemCount)
                        _operationProgress.value = initial.copy(
                            completedCount = completedItems,
                            totalCount = itemCount,
                            copiedBytes = bytesProcessed,
                            totalBytes = byteTotal,
                            currentFileName = entryName,
                            progressPercent = pct
                        )
                    }
                )
                createdArchive = res.archiveFile
                lastCopied = maxOf(lastCopied, res.totalBytesProcessed)
                succeeded = 1
            } catch (_: InterruptedException) {
                cancelled = true
            } catch (t: Throwable) {
                failed = 1
                errorMessage = t.message ?: "Compression failed"
            }

            runCatching { manifestFile.delete() }
            val createdList = createdArchive?.let { listOf(it) }.orEmpty()
            val createdPaths = createdList.map { it.absolutePath }
            if (createdList.isNotEmpty()) {
                scanPaths(createdPaths)
                categoryEngine.adjustForFiles(createdList, isRemoval = false)
            }
            val finished = initial.copy(
                completedCount = safeSources.size,
                copiedBytes = lastCopied,
                totalBytes = lastTotal,
                progressPercent = if (cancelled) {
                    FileTransferExecutor.computePercent(lastCopied, lastTotal, succeeded, 1)
                } else {
                    100
                },
                isRunning = false,
                isFinished = true,
                isCancelled = cancelled,
                successfulCount = succeeded,
                skippedCount = 0,
                failedCount = failed,
                errorMessage = errorMessage,
                affectedPaths = createdPaths,
                destinationFolderPath = destinationDir.absolutePath
            )
            clearPersistedArchiveJob()
            _operationProgress.value = finished
            onCompleted?.invoke(finished)
        }
        request.id
    }

    fun cancelActiveOperation() {
        headlessCancelled = true
        val workId = activeWorkId ?: latestEnqueuedWorkId
        if (workId != null) {
            workManager?.cancelWorkById(workId)
        }
        clearPersistedArchiveJob()
        _operationProgress.value = _operationProgress.value?.copy(
            isRunning = false,
            isFinished = true,
            isCancelled = true
        )
    }

    fun dismissProgressBanner() {
        _operationProgress.value = null
    }

    private fun observeWorkOnMain(
        wm: WorkManager,
        workId: UUID,
        opType: FileOperationType,
        totalCount: Int,
        initialTotalBytes: Long,
        onCompleted: ((FileOperationProgress) -> Unit)?
    ) {
        mainScope.launch {
            detachObserver()
            activeWorkId = workId
            val liveData = wm.getWorkInfoByIdLiveData(workId)
            val observer = Observer<WorkInfo?> { info ->
                if (info == null) return@Observer
                val completed = info.progress.getInt(FileTransferWorker.KEY_PROGRESS_COMPLETED, 0)
                val total = info.progress.getInt(FileTransferWorker.KEY_PROGRESS_TOTAL, totalCount)
                val copiedBytes = info.progress.getLong(FileTransferWorker.KEY_COPIED_BYTES, 0L)
                val totalBytes = info.progress.getLong(FileTransferWorker.KEY_TOTAL_BYTES, initialTotalBytes)
                val pct = info.progress.getInt(
                    FileTransferWorker.KEY_PROGRESS_PERCENT,
                    FileTransferExecutor.computePercent(copiedBytes, totalBytes, completed, total)
                )
                val currentFile = info.progress.getString(FileTransferWorker.KEY_CURRENT_FILE).orEmpty()

                when (info.state) {
                    WorkInfo.State.ENQUEUED,
                    WorkInfo.State.RUNNING,
                    WorkInfo.State.BLOCKED -> {
                        _operationProgress.value = FileOperationProgress(
                            workId = workId.toString(),
                            operationType = opType,
                            totalCount = total,
                            completedCount = completed,
                            copiedBytes = copiedBytes,
                            totalBytes = totalBytes,
                            currentFileName = currentFile,
                            progressPercent = pct,
                            isRunning = true,
                            isFinished = false
                        )
                    }

                    WorkInfo.State.SUCCEEDED,
                    WorkInfo.State.FAILED,
                    WorkInfo.State.CANCELLED -> {
                        val succeeded = info.outputData.getInt(FileTransferWorker.KEY_RESULT_SUCCEEDED, 0)
                        val skipped = info.outputData.getInt(FileTransferWorker.KEY_RESULT_SKIPPED, 0)
                        val failed = info.outputData.getInt(FileTransferWorker.KEY_RESULT_FAILED, 0)
                        val err = info.outputData.getString(FileTransferWorker.KEY_RESULT_ERROR)
                            ?.takeIf { it.isNotBlank() }
                        val outCancelled = info.state == WorkInfo.State.CANCELLED ||
                            info.outputData.getBoolean(FileTransferWorker.KEY_RESULT_CANCELLED, false)
                        val finalCopied = info.outputData.getLong(FileTransferWorker.KEY_COPIED_BYTES, copiedBytes)
                        val finalTotal = info.outputData.getLong(FileTransferWorker.KEY_TOTAL_BYTES, totalBytes)
                        val finalPct = if (info.state == WorkInfo.State.SUCCEEDED && !outCancelled) {
                            100
                        } else {
                            FileTransferExecutor.computePercent(finalCopied, finalTotal, completed, totalCount)
                        }
                        val affectedManifestPath = info.outputData.getString(FileTransferWorker.KEY_RESULT_AFFECTED_MANIFEST)
                        val affectedPaths = readAndDeleteAffectedManifest(affectedManifestPath)
                        val extractedDestPath = info.outputData.getString(FileTransferWorker.KEY_RESULT_EXTRACTED_DEST)
                            ?.takeIf { it.isNotBlank() }
                        val destinationFolderPath = info.outputData.getString(FileTransferWorker.KEY_DEST_DIR)
                            ?.takeIf { it.isNotBlank() } ?: extractedDestPath
                        val finished = FileOperationProgress(
                            workId = workId.toString(),
                            operationType = opType,
                            totalCount = totalCount,
                            completedCount = totalCount,
                            copiedBytes = finalCopied,
                            totalBytes = finalTotal,
                            currentFileName = currentFile,
                            progressPercent = finalPct,
                            isRunning = false,
                            isFinished = true,
                            isCancelled = outCancelled,
                            successfulCount = succeeded,
                            skippedCount = skipped,
                            failedCount = failed,
                            errorMessage = err,
                            affectedPaths = affectedPaths,
                            extractedDestPath = extractedDestPath,
                            destinationFolderPath = destinationFolderPath
                        )
                        if (opType == FileOperationType.EXTRACT || opType == FileOperationType.COMPRESS) {
                            clearPersistedArchiveJob()
                        }
                        _operationProgress.value = finished
                        detachObserver()
                        onCompleted?.invoke(finished)
                    }
                }
            }
            activeObserver = observer
            liveData.observeForever(observer)
        }
    }

    private fun detachObserver() {
        val workId = activeWorkId
        val observer = activeObserver
        if (workId != null && observer != null) {
            workManager?.getWorkInfoByIdLiveData(workId)?.removeObserver(observer)
        }
        activeObserver = null
        activeWorkId = null
    }

    private fun writeManifestFile(sources: List<File>): File {
        val dir = File(context.cacheDir, "work_manifests").apply { if (!exists()) mkdirs() }
        val manifest = File(dir, "manifest_${UUID.randomUUID()}.json")
        val array = JSONArray()
        sources.forEach { array.put(it.absolutePath) }
        manifest.writeText(array.toString())
        return manifest
    }

    private fun readAndDeleteAffectedManifest(path: String?): List<String> {
        if (path.isNullOrBlank()) return emptyList()
        val file = File(path)
        if (!file.exists()) return emptyList()
        val parsed = runCatching {
            val arr = JSONArray(file.readText())
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val p = arr.optString(i)
                    if (p.isNotBlank()) add(p)
                }
            }
        }.getOrDefault(emptyList())
        runCatching { file.delete() }
        return parsed
    }

    private fun scanPaths(paths: List<String>) {
        if (paths.isEmpty()) return
        paths.chunked(500).forEach { chunk ->
            runCatching {
                MediaScannerConnection.scanFile(context, chunk.toTypedArray(), null, null)
            }
        }
    }

    private companion object {
        const val PREFS_ARCHIVE_JOBS = "file_op_archive_prefs"
        const val KEY_PREF_ARCHIVE_WORK_ID = "active_archive_work_id"
        const val KEY_PREF_ARCHIVE_OP_TYPE = "active_archive_op_type"
        const val KEY_PREF_ARCHIVE_NAME = "active_archive_name"
        const val KEY_PREF_ARCHIVE_TOTAL_COUNT = "active_archive_total_count"
        const val KEY_PREF_ARCHIVE_TOTAL_BYTES = "active_archive_total_bytes"
    }
}
