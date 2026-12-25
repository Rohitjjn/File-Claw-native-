package com.example.core.video

import android.content.ContentUris
import android.content.Context
import android.media.MediaMetadataRetriever
import android.provider.MediaStore
import com.example.data.filemanager.TrashVaultPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/** Lightweight entry inside the device-wide video playlist queue. */
data class VideoQueueItem(
    val id: String,
    val path: String,
    val fileName: String,
    val title: String,
    val folderName: String,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val durationMs: Long = 0L,
    val contentUri: String = ""
)

/** Loaded device-wide video queue preserving the Videos category order. */
data class VideoFolderQueue(
    val folderPath: String,
    val folderName: String,
    val items: List<VideoQueueItem>,
    val initialIndex: Int
)

/**
 * Loads the device-wide video queue via `MediaStore.Video.Media.EXTERNAL_CONTENT_URI`
 * merged with non-indexed sibling files in the target folder, ordered stably via
 * [VideoDeviceQueueOrderPolicy], and discovers matching subtitle sidecars.
 */
object VideoQueueRepository {

    val VIDEO_EXTENSIONS: Set<String> = setOf(
        "mp4", "mkv", "webm", "avi", "mov", "3gp", "m4v", "ts"
    )

    /**
     * Queries all device videos (`DURATION > 0`), excludes hidden and trash entries,
     * merges any unindexed videos in [targetPath]'s folder, and sorts stably to match
     * the Videos category screen.
     */
    suspend fun loadDeviceVideoQueue(context: Context, targetPath: String): VideoFolderQueue =
        withContext(Dispatchers.IO) {
            val targetFile = File(targetPath)
            val parentDir = targetFile.parentFile
            val folderPath = parentDir?.absolutePath.orEmpty()
            val folderName = parentDir?.name?.takeIf { it.isNotBlank() } ?: "Videos"

            val candidates = ArrayList<VideoQueueItem>(queryDeviceVideosViaMediaStore(context))

            // Merge non-indexed sibling videos in the tapped folder so newly downloaded clips appear.
            if (parentDir != null && parentDir.exists() && parentDir.isDirectory) {
                parentDir.listFiles().orEmpty()
                    .filter { file ->
                        file.isFile &&
                            !file.isHidden &&
                            !file.name.startsWith(".") &&
                            !isTrashPath(file.absolutePath) &&
                            file.extension.lowercase(Locale.US) in VIDEO_EXTENSIONS
                    }
                    .forEach { file ->
                        candidates.add(buildItemFromFile(file, folderName))
                    }
            }

            val fallback = if (targetFile.exists()) buildItemFromFile(targetFile, folderName) else null
            val ordered = VideoDeviceQueueOrderPolicy.sort(
                candidates = candidates,
                targetPath = targetFile.absolutePath,
                targetFallback = fallback,
                isTrashPath = { isTrashPath(it) },
                isHiddenPath = { isHiddenSegmentPath(it) }
            )

            val initialIndex = ordered.indexOfFirst { it.path == targetFile.absolutePath }
                .coerceAtLeast(0)

            VideoFolderQueue(
                folderPath = folderPath,
                folderName = folderName,
                items = ordered,
                initialIndex = initialIndex
            )
        }

    private fun queryDeviceVideosViaMediaStore(context: Context): List<VideoQueueItem> {
        val result = ArrayList<VideoQueueItem>()
        val projection = arrayOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DATA,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.DURATION,
            MediaStore.Video.Media.SIZE,
            MediaStore.Video.Media.DATE_MODIFIED
        )
        val selection = "${MediaStore.Video.Media.DURATION} > 0"
        val sortOrder =
            "${MediaStore.Video.Media.DATE_MODIFIED} DESC, ${MediaStore.Video.Media.DATE_ADDED} DESC, ${MediaStore.Video.Media._ID} DESC"

        runCatching {
            context.contentResolver.query(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                null,
                sortOrder
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val dataIdx = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATA)
                val nameIdx = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                val durIdx = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
                val sizeIdx = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
                val modIdx = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_MODIFIED)

                while (cursor.moveToNext()) {
                    val path = cursor.getString(dataIdx) ?: continue
                    if (isTrashPath(path) || isHiddenSegmentPath(path)) continue
                    val id = cursor.getLong(idIdx)
                    val file = File(path)
                    val fileName = cursor.getString(nameIdx)?.takeIf { it.isNotBlank() } ?: file.name
                    val title = fileName.substringBeforeLast('.').ifBlank { fileName }
                    val folder = file.parentFile?.name?.takeIf { it.isNotBlank() } ?: "Videos"
                    val durationMs = cursor.getLong(durIdx).coerceAtLeast(0L)
                    val sizeBytes = cursor.getLong(sizeIdx).coerceAtLeast(0L)
                    val modifiedMs = cursor.getLong(modIdx).coerceAtLeast(0L) * 1_000L
                    val contentUri = ContentUris.withAppendedId(
                        MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                        id
                    ).toString()

                    result.add(
                        VideoQueueItem(
                            id = path,
                            path = path,
                            fileName = fileName,
                            title = title,
                            folderName = folder,
                            sizeBytes = sizeBytes,
                            lastModifiedMs = modifiedMs,
                            durationMs = durationMs,
                            contentUri = contentUri
                        )
                    )
                }
            }
        }
        return result
    }

    private fun buildItemFromFile(file: File, fallbackFolderName: String): VideoQueueItem =
        VideoQueueItem(
            id = file.absolutePath,
            path = file.absolutePath,
            fileName = file.name,
            title = file.nameWithoutExtension.ifBlank { file.name },
            folderName = file.parentFile?.name?.takeIf { it.isNotBlank() } ?: fallbackFolderName,
            sizeBytes = file.length().coerceAtLeast(0L),
            lastModifiedMs = file.lastModified().coerceAtLeast(0L)
        )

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
        if (cached != null && !VideoProbeCachePolicy.shouldProbe(cached, mtime)) {
            return@withContext cached.durationMs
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
        if (TrashVaultPolicy.isTrashPath(path)) return true
        val lower = path.lowercase(Locale.US)
        return lower.contains("/.trash") || lower.contains("/recently_deleted") || lower.contains("/fileclaw_trash")
    }

    private fun isHiddenSegmentPath(path: String): Boolean =
        path.split('/').any { segment -> segment.startsWith(".") && segment != "." && segment != ".." }
}
