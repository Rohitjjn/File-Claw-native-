package com.example.core.video

import android.media.MediaMetadataRetriever
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/** Lightweight entry inside a sibling-folder video playlist queue. */
data class VideoQueueItem(
    val id: String,
    val path: String,
    val fileName: String,
    val title: String,
    val folderName: String,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val durationMs: Long = 0L
)

/** Loaded folder playlist containing the tapped video and its natural-sorted siblings. */
data class VideoFolderQueue(
    val folderPath: String,
    val folderName: String,
    val items: List<VideoQueueItem>,
    val initialIndex: Int
)

/**
 * Loads sibling videos from the tapped file's folder in natural A->Z order, excluding hidden
 * and Trash entries, and discovers matching subtitle sidecars in the same directory.
 */
object VideoQueueRepository {

    val VIDEO_EXTENSIONS: Set<String> = setOf(
        "mp4", "mkv", "webm", "avi", "mov", "3gp", "m4v", "ts"
    )

    private val naturalComparator = Comparator<String> { a, b ->
        compareNatural(a, b)
    }

    suspend fun loadSiblingQueue(targetPath: String): VideoFolderQueue = withContext(Dispatchers.IO) {
        val targetFile = File(targetPath)
        val parentDir = targetFile.parentFile
        val folderPath = parentDir?.absolutePath ?: ""
        val folderName = parentDir?.name?.takeIf { it.isNotBlank() } ?: "Videos"

        val siblingFiles = parentDir
            ?.listFiles()
            ?.filter { file ->
                file.isFile &&
                    !file.isHidden &&
                    !isTrashPath(file.absolutePath) &&
                    file.extension.lowercase(Locale.US) in VIDEO_EXTENSIONS
            }
            ?.sortedWith(compareBy(naturalComparator) { it.name })
            .orEmpty()

        val resolvedFiles = when {
            siblingFiles.any { it.absolutePath == targetFile.absolutePath } -> siblingFiles
            targetFile.exists() -> (siblingFiles + targetFile)
                .distinctBy { it.absolutePath }
                .sortedWith(compareBy(naturalComparator) { it.name })
            else -> siblingFiles
        }

        val items = resolvedFiles.map { file ->
            VideoQueueItem(
                id = file.absolutePath,
                path = file.absolutePath,
                fileName = file.name,
                title = file.nameWithoutExtension.ifBlank { file.name },
                folderName = folderName,
                sizeBytes = file.length().coerceAtLeast(0L),
                lastModifiedMs = file.lastModified().coerceAtLeast(0L)
            )
        }

        val initialIndex = items.indexOfFirst { it.path == targetFile.absolutePath }
            .coerceAtLeast(0)

        VideoFolderQueue(
            folderPath = folderPath,
            folderName = folderName,
            items = items,
            initialIndex = initialIndex
        )
    }

    suspend fun findSidecars(videoPath: String): List<SubtitleSidecarCandidate> = withContext(Dispatchers.IO) {
        val file = File(videoPath)
        val parent = file.parentFile ?: return@withContext emptyList()
        val candidatePaths = parent.listFiles()
            ?.filter { it.isFile && !it.isHidden }
            ?.map { it.absolutePath }
            .orEmpty()
        SubtitleSidecarPolicy.rankSidecars(file.name, candidatePaths)
    }

    private val durationCache = object : LinkedHashMap<String, VideoProbeCachePolicy.CachedProbe>(
        32, 0.75f, /* accessOrder = */ true
    ) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, VideoProbeCachePolicy.CachedProbe>?): Boolean =
            size > VideoProbeCachePolicy.MAX_CACHE_ENTRIES
    }

    suspend fun probeDurationMs(path: String): Long = withContext(Dispatchers.IO) {
        val mtime = runCatching { File(path).lastModified() }.getOrDefault(0L)
        val key = VideoProbeCachePolicy.cacheKey(path, mtime)
        val cached = synchronized(durationCache) { durationCache[key] }
        if (!VideoProbeCachePolicy.shouldProbe(cached, mtime)) {
            return@withContext cached!!.durationMs
        }
        val retriever = MediaMetadataRetriever()
        val duration = try {
            retriever.setDataSource(path)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()
                ?.coerceAtLeast(0L)
                ?: 0L
        } catch (_: Throwable) {
            0L
        } finally {
            runCatching { retriever.release() }
        }
        synchronized(durationCache) {
            durationCache[key] = VideoProbeCachePolicy.CachedProbe(duration, mtime)
        }
        duration
    }

    private fun isTrashPath(path: String): Boolean {
        val lower = path.lowercase(Locale.US)
        return lower.contains("/.trash") || lower.contains("/recently_deleted") || lower.contains("/fileclaw_trash")
    }

    private fun compareNatural(a: String, b: String): Int {
        var i = 0
        var j = 0
        val la = a.length
        val lb = b.length
        while (i < la && j < lb) {
            val ca = a[i]
            val cb = b[j]
            if (ca.isDigit() && cb.isDigit()) {
                val startA = i
                while (i < la && a[i].isDigit()) i++
                val startB = j
                while (j < lb && b[j].isDigit()) j++
                val numA = a.substring(startA, i).trimStart('0').ifEmpty { "0" }
                val numB = b.substring(startB, j).trimStart('0').ifEmpty { "0" }
                if (numA.length != numB.length) return numA.length.compareTo(numB.length)
                val cmp = numA.compareTo(numB)
                if (cmp != 0) return cmp
            } else {
                val cmp = ca.lowercaseChar().compareTo(cb.lowercaseChar())
                if (cmp != 0) return cmp
                i++
                j++
            }
        }
        return la.compareTo(lb)
    }
}
