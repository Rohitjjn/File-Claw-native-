package com.example.data.filemanager

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import androidx.paging.PagingSource
import androidx.paging.PagingState
import com.example.domain.filemanager.CleanDetailSort
import com.example.domain.filemanager.CleanScanRules
import com.example.domain.filemanager.LargeFileTypeFilter
import com.example.ui.filemanager.MediaEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Offset-based [PagingSource] querying MediaStore.Files for large files (`SIZE >= thresholdMb`)
 * with deterministic secondary `_id` ordering and ID de-duplication.
 */
class LargeFilesPagingSource(
    private val context: Context,
    private val thresholdMb: Int,
    private val typeFilter: LargeFileTypeFilter,
    private val sortOption: CleanDetailSort,
    private val ignoredPaths: Set<String>,
    private val privateSafeDirPath: String?,
    private val fallbackProvider: (suspend () -> List<MediaEntry>)? = null
) : PagingSource<Int, MediaEntry>() {

    private val seenIds: MutableSet<Long> = java.util.Collections.synchronizedSet(HashSet())

    override fun getRefreshKey(state: PagingState<Int, MediaEntry>): Int? {
        val anchor = state.anchorPosition ?: return null
        val page = state.closestPageToPosition(anchor)
        return page?.prevKey?.plus(MediaStoreQueryBuilder.DEFAULT_PAGE_SIZE)
            ?: page?.nextKey?.minus(MediaStoreQueryBuilder.DEFAULT_PAGE_SIZE)?.coerceAtLeast(0)
    }

    override suspend fun load(params: LoadParams<Int>): LoadResult<Int, MediaEntry> =
        withContext(Dispatchers.IO) {
            runCatching {
                val offset = (params.key ?: 0).coerceAtLeast(0)
                if (offset == 0) seenIds.clear()
                val limit = params.loadSize.coerceIn(30, MediaStoreQueryBuilder.DEFAULT_PAGE_SIZE)
                val thresholdBytes = thresholdMb.toLong().coerceAtLeast(1L) * 1024L * 1024L

                val (sortCol, ascending) = when (sortOption) {
                    CleanDetailSort.SIZE_DESC -> MediaStore.Files.FileColumns.SIZE to false
                    CleanDetailSort.DATE_ASC -> MediaStore.Files.FileColumns.DATE_MODIFIED to true
                    CleanDetailSort.DATE_DESC -> MediaStore.Files.FileColumns.DATE_MODIFIED to false
                    CleanDetailSort.NAME_ASC -> MediaStore.Files.FileColumns.DISPLAY_NAME to true
                }

                val selection = "${MediaStore.Files.FileColumns.SIZE} >= ?"
                val selectionArgs = listOf(thresholdBytes.toString())
                val spec = MediaStorePageQuerySpec(
                    sortColumn = sortCol,
                    ascending = ascending,
                    selection = selection,
                    selectionArgs = selectionArgs,
                    limit = limit,
                    offset = offset
                )

                val pageResult = queryPage(spec, thresholdBytes)
                if (offset == 0 && pageResult.cursorRowCount == 0 && fallbackProvider != null) {
                    val fallback = fallbackProvider.invoke()
                        .filter { entry ->
                            entry.path !in ignoredPaths &&
                                !CleanScanRules.isProtectedPath(entry.path, false, privateSafeDirPath) &&
                                CleanScanRules.matchesLargeFileFilter(
                                    sizeBytes = entry.size,
                                    thresholdMb = thresholdMb,
                                    extension = entry.extension,
                                    mimeType = entry.artist.takeIf { it.isNotBlank() },
                                    filter = typeFilter
                                )
                        }
                    return@withContext LoadResult.Page(
                        data = MediaStoreEntriesPagingSource.deduplicateById(fallback, seenIds),
                        prevKey = null,
                        nextKey = null
                    )
                }

                val deduped = MediaStoreEntriesPagingSource.deduplicateById(pageResult.entries, seenIds)
                val nextKey = MediaStoreQueryBuilder.computeNextOffsetKey(
                    offset = offset,
                    loadedCount = pageResult.cursorRowCount,
                    requestedLimit = limit
                )
                LoadResult.Page(
                    data = deduped,
                    prevKey = if (offset == 0) null else (offset - limit).coerceAtLeast(0),
                    nextKey = nextKey
                )
            }.getOrElse { err ->
                LoadResult.Error(err)
            }
        }

    private data class LargePageResult(
        val entries: List<MediaEntry>,
        val cursorRowCount: Int
    )

    private fun queryPage(spec: MediaStorePageQuerySpec, thresholdBytes: Long): LargePageResult {
        val contentUri = MediaStore.Files.getContentUri("external")
        val projection = arrayOf(
            MediaStore.Files.FileColumns._ID,
            MediaStore.Files.FileColumns.DISPLAY_NAME,
            MediaStore.Files.FileColumns.DATA,
            MediaStore.Files.FileColumns.SIZE,
            MediaStore.Files.FileColumns.DATE_MODIFIED,
            MediaStore.Files.FileColumns.MIME_TYPE,
            MediaStore.Files.FileColumns.MEDIA_TYPE
        )
        val rows = ArrayList<MediaEntry>(spec.limit)
        var cursorRowCount = 0

        val cursor = if (MediaStoreQueryBuilder.shouldUseApi30QueryBundle(Build.VERSION.SDK_INT)) {
            context.contentResolver.query(
                contentUri,
                projection,
                buildApi30Bundle(spec),
                null
            )
        } else {
            val sortOrder = MediaStoreQueryBuilder.buildLegacySortOrderWithLimit(
                sortColumn = spec.sortColumn,
                ascending = spec.ascending,
                limit = spec.limit,
                offset = spec.offset
            )
            context.contentResolver.query(
                contentUri,
                projection,
                spec.selection,
                spec.selectionArgs.toTypedArray(),
                sortOrder
            )
        }

        cursor?.use { c ->
            val idCol = c.getColumnIndex(MediaStore.Files.FileColumns._ID)
            val nameCol = c.getColumnIndex(MediaStore.Files.FileColumns.DISPLAY_NAME)
            val dataCol = c.getColumnIndex(MediaStore.Files.FileColumns.DATA)
            val sizeCol = c.getColumnIndex(MediaStore.Files.FileColumns.SIZE)
            val dateCol = c.getColumnIndex(MediaStore.Files.FileColumns.DATE_MODIFIED)
            val mimeCol = c.getColumnIndex(MediaStore.Files.FileColumns.MIME_TYPE)
            val mediaTypeCol = c.getColumnIndex(MediaStore.Files.FileColumns.MEDIA_TYPE)

            while (c.moveToNext()) {
                cursorRowCount++
                val id = if (idCol >= 0) c.getLong(idCol) else 0L
                val path = if (dataCol >= 0) c.getString(dataCol) else null
                if (path.isNullOrBlank()) continue
                if (path in ignoredPaths) continue
                if (CleanScanRules.isProtectedPath(path, allowThumbnailsDir = false, privateSafeDirPath = privateSafeDirPath)) {
                    continue
                }
                val size = if (sizeCol >= 0) c.getLong(sizeCol).coerceAtLeast(0L) else 0L
                if (size < thresholdBytes) continue

                val name = (if (nameCol >= 0) c.getString(nameCol) else null)
                    ?.takeIf { it.isNotBlank() }
                    ?: path.substringAfterLast('/')
                val mime = if (mimeCol >= 0) c.getString(mimeCol) else null
                val ext = name.substringAfterLast('.', "").lowercase()
                if (!CleanScanRules.matchesLargeFileFilter(size, thresholdMb, ext, mime, typeFilter)) {
                    continue
                }

                val mediaType = if (mediaTypeCol >= 0) c.getInt(mediaTypeCol) else MediaStore.Files.FileColumns.MEDIA_TYPE_NONE
                val baseUri = resolveThumbnailBaseUri(mediaType)
                val itemUri = if (id > 0L) ContentUris.withAppendedId(baseUri, id).toString() else null
                val folderPath = path.substringBeforeLast('/', "")
                val dateMod = if (dateCol >= 0) c.getLong(dateCol).coerceAtLeast(0L) * 1000L else 0L

                rows.add(
                    MediaEntry(
                        id = id,
                        name = name,
                        path = path,
                        contentUri = itemUri,
                        size = size,
                        dateModified = dateMod,
                        albumName = folderPath.substringAfterLast('/', "Storage"),
                        folderPath = folderPath,
                        artist = mime.orEmpty()
                    )
                )
            }
        }
        return LargePageResult(entries = rows, cursorRowCount = cursorRowCount)
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun buildApi30Bundle(spec: MediaStorePageQuerySpec): Bundle {
        return MediaStoreQueryBuilder.buildApi30QueryArgsBundle(spec)
    }

    private fun resolveThumbnailBaseUri(mediaType: Int): Uri = when (mediaType) {
        MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        MediaStore.Files.FileColumns.MEDIA_TYPE_AUDIO -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        else -> MediaStore.Files.getContentUri("external")
    }

    companion object {
        data class LargeFilesSummaryResult(
            val count: Int,
            val totalBytes: Long,
            val allPaths: List<String>
        )

        fun scanLargeFilesSummary(
            context: Context,
            thresholdMb: Int,
            typeFilter: LargeFileTypeFilter,
            ignoredPaths: Set<String>,
            privateSafeDirPath: String?,
            mountedRoots: List<File>,
            collectPaths: Boolean = false
        ): LargeFilesSummaryResult {
            val thresholdBytes = thresholdMb.toLong().coerceAtLeast(1L) * 1024L * 1024L
            val contentUri = MediaStore.Files.getContentUri("external")
            val projection = arrayOf(
                MediaStore.Files.FileColumns._ID,
                MediaStore.Files.FileColumns.DISPLAY_NAME,
                MediaStore.Files.FileColumns.DATA,
                MediaStore.Files.FileColumns.SIZE,
                MediaStore.Files.FileColumns.MIME_TYPE
            )
            var count = 0
            var totalBytes = 0L
            val paths = if (collectPaths) ArrayList<String>() else null
            var hadAnyCursorRow = false

            runCatching {
                context.contentResolver.query(
                    contentUri,
                    projection,
                    "${MediaStore.Files.FileColumns.SIZE} >= ?",
                    arrayOf(thresholdBytes.toString()),
                    null
                )?.use { c ->
                    val dataCol = c.getColumnIndex(MediaStore.Files.FileColumns.DATA)
                    val nameCol = c.getColumnIndex(MediaStore.Files.FileColumns.DISPLAY_NAME)
                    val sizeCol = c.getColumnIndex(MediaStore.Files.FileColumns.SIZE)
                    val mimeCol = c.getColumnIndex(MediaStore.Files.FileColumns.MIME_TYPE)
                    while (c.moveToNext()) {
                        hadAnyCursorRow = true
                        val path = if (dataCol >= 0) c.getString(dataCol) else null
                        if (path.isNullOrBlank() || path in ignoredPaths) continue
                        if (CleanScanRules.isProtectedPath(path, false, privateSafeDirPath)) continue
                        val size = if (sizeCol >= 0) c.getLong(sizeCol).coerceAtLeast(0L) else 0L
                        val name = (if (nameCol >= 0) c.getString(nameCol) else null)
                            ?.takeIf { it.isNotBlank() }
                            ?: path.substringAfterLast('/')
                        val mime = if (mimeCol >= 0) c.getString(mimeCol) else null
                        val ext = name.substringAfterLast('.', "").lowercase()
                        if (CleanScanRules.matchesLargeFileFilter(size, thresholdMb, ext, mime, typeFilter)) {
                            count++
                            totalBytes += size
                            paths?.add(path)
                        }
                    }
                }
            }

            if (!hadAnyCursorRow) {
                val seen = HashSet<String>()
                for (root in mountedRoots) {
                    if (!root.exists() || !root.isDirectory) continue
                    runCatching {
                        root.walkTopDown()
                            .maxDepth(8)
                            .onEnter { dir ->
                                !CleanScanRules.isProtectedPath(dir.absolutePath, false, privateSafeDirPath)
                            }
                            .filter { it.isFile }
                            .forEach { file ->
                                val canon = runCatching { file.canonicalPath }.getOrElse { file.absolutePath }
                                if (!seen.add(canon)) return@forEach
                                if (file.absolutePath in ignoredPaths) return@forEach
                                val size = file.length().coerceAtLeast(0L)
                                if (CleanScanRules.matchesLargeFileFilter(
                                        sizeBytes = size,
                                        thresholdMb = thresholdMb,
                                        extension = file.extension,
                                        mimeType = null,
                                        filter = typeFilter
                                    )
                                ) {
                                    count++
                                    totalBytes += size
                                    paths?.add(file.absolutePath)
                                }
                            }
                    }
                }
            }

            return LargeFilesSummaryResult(
                count = count,
                totalBytes = totalBytes,
                allPaths = paths ?: emptyList()
            )
        }
    }
}
