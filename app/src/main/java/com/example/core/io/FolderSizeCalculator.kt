package com.example.core.io

import com.example.domain.filemanager.BoundedLruCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import java.io.File
import java.io.IOException
import java.nio.file.FileVisitOption
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.util.EnumSet

data class FolderSizeStats(
    val totalBytes: Long = 0L,
    val fileCount: Int = 0,
    val folderCount: Int = 0,
    val isComplete: Boolean = false
)

data class SelectionSizeProgress(
    val totalBytes: Long = 0L,
    val isComplete: Boolean = false
)

/**
 * Per-session LRU cache storing completed directory size calculations keyed by `path|lastModified`.
 */
object FolderSizeSessionCache {
    private const val MAX_ENTRIES = 64
    private val cache = BoundedLruCache<String, FolderSizeStats>(maxEntries = MAX_ENTRIES)

    fun buildKey(path: String, lastModifiedMs: Long): String =
        "${path.trimEnd('/')}|$lastModifiedMs"

    fun get(path: String, lastModifiedMs: Long): FolderSizeStats? =
        cache.get(buildKey(path, lastModifiedMs))

    fun put(path: String, lastModifiedMs: Long, stats: FolderSizeStats) {
        if (!stats.isComplete) return
        cache.put(buildKey(path, lastModifiedMs), stats)
    }

    fun invalidate(path: String) {
        val clean = path.trimEnd('/')
        val prefix = "$clean|"
        cache.keysSnapshot().filter { it.startsWith(prefix) }.forEach { cache.remove(it) }
    }

    fun clear() {
        cache.clear()
    }
}

/**
 * Recursive, symlink-safe, cancellable folder and selection size calculator running on [Dispatchers.IO].
 */
object FolderSizeCalculator {
    const val DEFAULT_PROGRESS_INTERVAL_ENTRIES = 500

    fun calculateFolderSizeSync(
        dir: File,
        updateIntervalEntries: Int = DEFAULT_PROGRESS_INTERVAL_ENTRIES,
        isCancelled: () -> Boolean = { false },
        onProgress: (FolderSizeStats) -> Unit = {}
    ): FolderSizeStats {
        if (isCancelled()) throw CancellationException("Folder size calculation cancelled")
        if (!dir.exists()) return FolderSizeStats(0L, 0, 0, isComplete = true)
        val rootPath = dir.toPath()
        if (Files.isSymbolicLink(rootPath)) {
            return FolderSizeStats(0L, 0, 0, isComplete = true)
        }
        if (!dir.isDirectory) {
            val len = runCatching { dir.length().coerceAtLeast(0L) }.getOrDefault(0L)
            return FolderSizeStats(len, 1, 0, isComplete = true)
        }

        val interval = updateIntervalEntries.coerceAtLeast(1)
        var totalBytes = 0L
        var fileCount = 0
        var folderCount = 0
        var visitedEntries = 0

        Files.walkFileTree(
            rootPath,
            EnumSet.noneOf(FileVisitOption::class.java),
            Int.MAX_VALUE,
            object : SimpleFileVisitor<Path>() {
                override fun preVisitDirectory(
                    subDir: Path,
                    attrs: BasicFileAttributes
                ): FileVisitResult {
                    if (isCancelled()) return FileVisitResult.TERMINATE
                    if (attrs.isSymbolicLink || Files.isSymbolicLink(subDir)) {
                        return FileVisitResult.SKIP_SUBTREE
                    }
                    if (subDir != rootPath) {
                        folderCount++
                        visitedEntries++
                        if (visitedEntries % interval == 0) {
                            onProgress(
                                FolderSizeStats(
                                    totalBytes = totalBytes,
                                    fileCount = fileCount,
                                    folderCount = folderCount,
                                    isComplete = false
                                )
                            )
                        }
                    }
                    return FileVisitResult.CONTINUE
                }

                override fun visitFile(
                    file: Path,
                    attrs: BasicFileAttributes
                ): FileVisitResult {
                    if (isCancelled()) return FileVisitResult.TERMINATE
                    if (attrs.isSymbolicLink || Files.isSymbolicLink(file)) {
                        return FileVisitResult.CONTINUE
                    }
                    if (attrs.isRegularFile) {
                        totalBytes += attrs.size().coerceAtLeast(0L)
                        fileCount++
                    }
                    visitedEntries++
                    if (visitedEntries % interval == 0) {
                        onProgress(
                            FolderSizeStats(
                                totalBytes = totalBytes,
                                fileCount = fileCount,
                                folderCount = folderCount,
                                isComplete = false
                            )
                        )
                    }
                    return FileVisitResult.CONTINUE
                }

                override fun visitFileFailed(
                    file: Path,
                    exc: IOException?
                ): FileVisitResult {
                    return if (isCancelled()) {
                        FileVisitResult.TERMINATE
                    } else {
                        FileVisitResult.CONTINUE
                    }
                }
            }
        )

        if (isCancelled()) {
            throw CancellationException("Folder size calculation cancelled")
        }

        return FolderSizeStats(
            totalBytes = totalBytes,
            fileCount = fileCount,
            folderCount = folderCount,
            isComplete = true
        )
    }

    fun observeFolderSize(
        dir: File,
        updateIntervalEntries: Int = DEFAULT_PROGRESS_INTERVAL_ENTRIES,
        useSessionCache: Boolean = true
    ): Flow<FolderSizeStats> = callbackFlow {
        if (!dir.exists()) {
            trySend(FolderSizeStats(0L, 0, 0, isComplete = true))
            close()
            awaitClose {}
            return@callbackFlow
        }
        val rootPath = runCatching { dir.toPath() }.getOrNull()
        if (rootPath != null && Files.isSymbolicLink(rootPath)) {
            trySend(FolderSizeStats(0L, 0, 0, isComplete = true))
            close()
            awaitClose {}
            return@callbackFlow
        }
        if (!dir.isDirectory) {
            val size = runCatching { dir.length().coerceAtLeast(0L) }.getOrDefault(0L)
            trySend(FolderSizeStats(size, 1, 0, isComplete = true))
            close()
            awaitClose {}
            return@callbackFlow
        }

        val lastMod = runCatching { dir.lastModified() }.getOrDefault(0L)
        if (useSessionCache) {
            val cached = FolderSizeSessionCache.get(dir.absolutePath, lastMod)
            if (cached != null) {
                trySend(cached)
                close()
                awaitClose {}
                return@callbackFlow
            }
        }

        trySend(FolderSizeStats(0L, 0, 0, isComplete = false))
        val completed = runCatching {
            calculateFolderSizeSync(
                dir = dir,
                updateIntervalEntries = updateIntervalEntries,
                isCancelled = { !isActive },
                onProgress = { progress ->
                    if (isActive) trySend(progress)
                }
            )
        }.getOrNull()

        if (completed != null && completed.isComplete && isActive) {
            if (useSessionCache) {
                FolderSizeSessionCache.put(dir.absolutePath, lastMod, completed)
            }
            trySend(completed)
        }
        close()
        awaitClose {}
    }.conflate().flowOn(Dispatchers.IO)

    fun observeSelectionTotalBytes(
        paths: List<String>,
        overrideSizesByPath: Map<String, Long> = emptyMap(),
        updateIntervalEntries: Int = DEFAULT_PROGRESS_INTERVAL_ENTRIES
    ): Flow<SelectionSizeProgress> = callbackFlow {
        if (paths.isEmpty()) {
            trySend(SelectionSizeProgress(0L, isComplete = true))
            close()
            awaitClose {}
            return@callbackFlow
        }

        val interval = updateIntervalEntries.coerceAtLeast(1)
        var runningTotal = 0L
        var fileChecks = 0
        trySend(SelectionSizeProgress(totalBytes = 0L, isComplete = false))

        for (path in paths) {
            if (!isActive) break
            val overrideBytes = overrideSizesByPath[path]
            if (overrideBytes != null) {
                runningTotal += overrideBytes.coerceAtLeast(0L)
                fileChecks++
                if (fileChecks % interval == 0 && isActive) {
                    trySend(SelectionSizeProgress(runningTotal, isComplete = false))
                }
                continue
            }

            val file = File(path)
            val nioPath = runCatching { file.toPath() }.getOrNull()
            if (nioPath != null && Files.isSymbolicLink(nioPath)) continue
            if (!file.exists()) continue

            if (!file.isDirectory) {
                runningTotal += runCatching { file.length().coerceAtLeast(0L) }.getOrDefault(0L)
                fileChecks++
                if (fileChecks % interval == 0 && isActive) {
                    trySend(SelectionSizeProgress(runningTotal, isComplete = false))
                }
            } else {
                val lastMod = runCatching { file.lastModified() }.getOrDefault(0L)
                val cached = FolderSizeSessionCache.get(file.absolutePath, lastMod)
                if (cached != null) {
                    runningTotal += cached.totalBytes
                    if (isActive) {
                        trySend(SelectionSizeProgress(runningTotal, isComplete = false))
                    }
                } else {
                    val dirResult = runCatching {
                        calculateFolderSizeSync(
                            dir = file,
                            updateIntervalEntries = interval,
                            isCancelled = { !isActive },
                            onProgress = { partial ->
                                if (isActive) {
                                    trySend(
                                        SelectionSizeProgress(
                                            totalBytes = runningTotal + partial.totalBytes,
                                            isComplete = false
                                        )
                                    )
                                }
                            }
                        )
                    }.getOrNull() ?: break
                    if (dirResult.isComplete) {
                        FolderSizeSessionCache.put(file.absolutePath, lastMod, dirResult)
                        runningTotal += dirResult.totalBytes
                        if (isActive) {
                            trySend(SelectionSizeProgress(runningTotal, isComplete = false))
                        }
                    }
                }
            }
        }

        if (isActive) {
            trySend(SelectionSizeProgress(runningTotal, isComplete = true))
        }
        close()
        awaitClose {}
    }.conflate().flowOn(Dispatchers.IO)
}
