package com.example.data.filemanager

import androidx.paging.PagingSource
import androidx.paging.PagingState
import com.example.ui.filemanager.MediaEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Pure-Kotlin logic and Paging 3 source powering the drawer's Recent Files view.
 */
object RecentDeviceFilesHelper {

    const val DEFAULT_RECENT_PAGE_SIZE = 60

    fun resolveDrawerSectionHeader(showRecentFilesMode: Boolean): String =
        if (showRecentFilesMode) "RECENT FILES" else "OPENED HISTORY"

    fun effectiveTimestampMs(
        dateModifiedSec: Long,
        dateAddedSec: Long,
        fileLastModifiedMs: Long
    ): Long {
        val modMs = if (dateModifiedSec > 0L) dateModifiedSec * 1000L else 0L
        val addMs = if (dateAddedSec > 0L) dateAddedSec * 1000L else 0L
        val fileMs = fileLastModifiedMs.coerceAtLeast(0L)
        return maxOf(modMs, addMs, fileMs)
    }

    fun normalizePathKey(path: String): String =
        path.replace('\\', '/').trimEnd('/').lowercase(Locale.US)

    fun isEligibleRecentFile(
        path: String,
        sizeBytes: Long = 0L,
        isDirectory: Boolean = false
    ): Boolean {
        if (isDirectory || path.isBlank()) return false
        if (TrashVaultPolicy.isTrashPath(path)) return false
        val normalized = path.replace('\\', '/')
        val lower = normalized.lowercase(Locale.US)
        if ("/android/data/" in lower || "/android/obb/" in lower) return false
        val segments = normalized.split('/')
        for (segment in segments) {
            if (segment.startsWith(".") && segment.length > 1) {
                return false
            }
        }
        return sizeBytes >= 0L
    }

    /**
     * Merges MediaStore entries and common user-folder scans, deduplicates by normalized
     * path (preferring non-null contentUri and latest timestamp/size), and sorts newest-first
     * with no item cap.
     */
    fun mergeAndDeduplicateRecentFiles(
        mediaStoreEntries: List<MediaEntry>,
        commonDirEntries: List<MediaEntry>
    ): List<MediaEntry> {
        val merged = LinkedHashMap<String, MediaEntry>(mediaStoreEntries.size + commonDirEntries.size)

        fun ingest(entry: MediaEntry) {
            if (!isEligibleRecentFile(entry.path, entry.size)) return
            val key = normalizePathKey(entry.path)
            val existing = merged[key]
            if (existing == null) {
                merged[key] = entry
            } else {
                val chosenUri = existing.contentUri ?: entry.contentUri
                val chosenId = if (existing.id > 0L) existing.id else entry.id
                val chosenDate = maxOf(existing.dateModified, entry.dateModified)
                val chosenSize = maxOf(existing.size, entry.size)
                val chosenName = existing.name.ifBlank { entry.name }
                merged[key] = existing.copy(
                    id = chosenId,
                    name = chosenName,
                    contentUri = chosenUri,
                    size = chosenSize,
                    dateModified = chosenDate
                )
            }
        }

        for (entry in mediaStoreEntries) {
            ingest(entry)
        }
        for (entry in commonDirEntries) {
            ingest(entry)
        }

        return merged.values.sortedWith(
            compareByDescending<MediaEntry> { it.dateModified }
                .thenBy { it.name.lowercase(Locale.US) }
        )
    }

    fun formatAddedAgo(timestampMs: Long, nowMs: Long = System.currentTimeMillis()): String {
        if (timestampMs <= 0L) return "Added recently"
        val diff = (nowMs - timestampMs).coerceAtLeast(0L)
        return when {
            diff < 60_000L -> "Added just now"
            diff < 3_600_000L -> "Added ${diff / 60_000L}m ago"
            diff < 86_400_000L -> "Added ${diff / 3_600_000L}h ago"
            diff < 7L * 86_400_000L -> "Added ${diff / 86_400_000L}d ago"
            else -> {
                val formatted = SimpleDateFormat("MMM d", Locale.getDefault()).format(Date(timestampMs))
                "Added $formatted"
            }
        }
    }
}

/**
 * Uncapped Paging 3 source serving merged, newest-first device files for the drawer's
 * Recent Files mode. Snapshots the merged list once per generation for smooth incremental
 * page slicing across large libraries.
 */
class RecentDeviceFilesPagingSource(
    private val loadMergedEntries: suspend () -> List<MediaEntry>
) : PagingSource<Int, MediaEntry>() {

    private val snapshotMutex = Mutex()
    @Volatile
    private var snapshot: List<MediaEntry>? = null

    override fun getRefreshKey(state: PagingState<Int, MediaEntry>): Int? {
        val anchor = state.anchorPosition ?: return null
        val page = state.closestPageToPosition(anchor)
        return page?.prevKey?.plus(RecentDeviceFilesHelper.DEFAULT_RECENT_PAGE_SIZE)
            ?: page?.nextKey?.minus(RecentDeviceFilesHelper.DEFAULT_RECENT_PAGE_SIZE)?.coerceAtLeast(0)
    }

    override suspend fun load(params: LoadParams<Int>): LoadResult<Int, MediaEntry> =
        withContext(Dispatchers.IO) {
            runCatching {
                val allEntries = snapshotMutex.withLock {
                    snapshot ?: loadMergedEntries().also { snapshot = it }
                }
                val offset = (params.key ?: 0).coerceAtLeast(0)
                if (offset >= allEntries.size) {
                    return@withContext LoadResult.Page(
                        data = emptyList(),
                        prevKey = if (offset > 0 && allEntries.isNotEmpty()) {
                            (offset - params.loadSize).coerceAtLeast(0)
                        } else {
                            null
                        },
                        nextKey = null
                    )
                }
                val limit = params.loadSize.coerceIn(20, RecentDeviceFilesHelper.DEFAULT_RECENT_PAGE_SIZE)
                val endIndex = (offset + limit).coerceAtMost(allEntries.size)
                val slice = allEntries.subList(offset, endIndex).toList()
                val nextKey = if (endIndex < allEntries.size) endIndex else null
                val prevKey = if (offset > 0) (offset - limit).coerceAtLeast(0) else null
                LoadResult.Page(
                    data = slice,
                    prevKey = prevKey,
                    nextKey = nextKey
                )
            }.getOrElse { err ->
                LoadResult.Error(err)
            }
        }
}
