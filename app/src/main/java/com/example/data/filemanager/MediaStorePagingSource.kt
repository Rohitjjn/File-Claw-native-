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
import com.example.ui.filemanager.FileManagerCategory
import com.example.ui.filemanager.FileSortOption
import com.example.ui.filemanager.MediaEntry
import com.example.ui.filemanager.PhotoAlbum
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Pure-Kotlin query description for paged MediaStore queries across API 26–34.
 */
data class MediaStorePageQuerySpec(
    val sortColumn: String,
    val ascending: Boolean,
    val selection: String?,
    val selectionArgs: List<String>,
    val limit: Int,
    val offset: Int
)

/**
 * Helper object containing API-level query argument builders that can be unit-tested in JVM.
 */
object MediaStoreQueryBuilder {

    const val DEFAULT_PAGE_SIZE = 120

    fun shouldUseApi30QueryBundle(apiLevel: Int): Boolean = apiLevel >= Build.VERSION_CODES.R

    fun resolveSortColumnAndDirection(sortOption: FileSortOption): Pair<String, Boolean> = when (sortOption) {
        FileSortOption.NAME_ASC -> MediaStore.MediaColumns.DISPLAY_NAME to true
        FileSortOption.DATE_DESC, FileSortOption.FILENAME_MIXED -> MediaStore.MediaColumns.DATE_MODIFIED to false
        FileSortOption.DATE_ASC -> MediaStore.MediaColumns.DATE_MODIFIED to true
        FileSortOption.SIZE_DESC -> MediaStore.MediaColumns.SIZE to false
        FileSortOption.TYPE -> MediaStore.MediaColumns.MIME_TYPE to true
    }

    fun buildSortColumns(sortColumn: String): List<String> {
        val idCol = MediaStore.MediaColumns._ID
        return if (sortColumn == idCol) listOf(idCol) else listOf(sortColumn, idCol)
    }

    fun buildLegacySortOrderWithLimit(
        sortColumn: String,
        ascending: Boolean,
        limit: Int,
        offset: Int
    ): String {
        val dir = if (ascending) "ASC" else "DESC"
        val safeLimit = limit.coerceAtLeast(1)
        val safeOffset = offset.coerceAtLeast(0)
        val idCol = MediaStore.MediaColumns._ID
        val sortExpr = if (sortColumn == idCol) "$idCol $dir" else "$sortColumn $dir, $idCol ASC"
        return "$sortExpr LIMIT $safeLimit OFFSET $safeOffset"
    }

    fun buildSqlSortClause(sortColumn: String, ascending: Boolean): String {
        val dir = if (ascending) "ASC" else "DESC"
        val idCol = MediaStore.MediaColumns._ID
        return if (sortColumn == idCol) "$idCol $dir" else "$sortColumn $dir, $idCol $dir"
    }

    @RequiresApi(Build.VERSION_CODES.R)
    fun buildApi30QueryArgsBundle(spec: MediaStorePageQuerySpec): Bundle {
        return Bundle().apply {
            putInt(ContentResolver.QUERY_ARG_LIMIT, spec.limit.coerceAtLeast(1))
            putInt(ContentResolver.QUERY_ARG_OFFSET, spec.offset.coerceAtLeast(0))
            putStringArray(
                ContentResolver.QUERY_ARG_SORT_COLUMNS,
                buildSortColumns(spec.sortColumn).toTypedArray()
            )
            putInt(
                ContentResolver.QUERY_ARG_SORT_DIRECTION,
                if (spec.ascending) {
                    ContentResolver.QUERY_SORT_DIRECTION_ASCENDING
                } else {
                    ContentResolver.QUERY_SORT_DIRECTION_DESCENDING
                }
            )
            putString(
                ContentResolver.QUERY_ARG_SQL_SORT_ORDER,
                buildSqlSortClause(spec.sortColumn, spec.ascending)
            )
            if (!spec.selection.isNullOrBlank()) {
                putString(ContentResolver.QUERY_ARG_SQL_SELECTION, spec.selection)
                if (spec.selectionArgs.isNotEmpty()) {
                    putStringArray(
                        ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS,
                        spec.selectionArgs.toTypedArray()
                    )
                }
            }
        }
    }

    fun buildExtensionAndMimeSelection(
        extensions: Collection<String>,
        mimeTypes: Collection<String> = emptyList()
    ): Pair<String?, List<String>> {
        val clauses = mutableListOf<String>()
        val args = mutableListOf<String>()
        if (mimeTypes.isNotEmpty()) {
            val placeholders = mimeTypes.joinToString(",") { "?" }
            clauses += "${MediaStore.Files.FileColumns.MIME_TYPE} IN ($placeholders)"
            args.addAll(mimeTypes)
        }
        extensions.forEach { ext ->
            val clean = ext.trim().removePrefix(".").lowercase()
            if (clean.isNotEmpty()) {
                clauses += "${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE ?"
                args += "%.$clean"
            }
        }
        if (clauses.isEmpty()) return null to emptyList()
        return "(${clauses.joinToString(" OR ")})" to args
    }

    fun buildAlbumSelection(album: PhotoAlbum): Pair<String?, List<String>> {
        if (album.id == "__ALL_PHOTOS__") return null to emptyList()
        val numericBucket = album.bucketId?.takeIf { it.isNotBlank() }
            ?: album.id.takeIf { it.toLongOrNull() != null }
        if (numericBucket != null) {
            return "${MediaStore.Images.Media.BUCKET_ID} = ?" to listOf(numericBucket)
        }
        val folderPath = album.folderPath.ifBlank { album.id }.trimEnd('/')
        if (folderPath.isNotBlank()) {
            return "${MediaStore.Images.Media.DATA} LIKE ? AND ${MediaStore.Images.Media.DATA} NOT LIKE ?" to
                listOf("$folderPath/%", "$folderPath/%/%")
        }
        return null to emptyList()
    }

    fun computeNextOffsetKey(offset: Int, loadedCount: Int, requestedLimit: Int): Int? {
        if (loadedCount <= 0 || loadedCount < requestedLimit) return null
        return offset + loadedCount
    }
}

/**
 * Pure-Kotlin arrival-aware ordering helper for File Manager categories.
 * Keeps [FileSortOption.DATE_DESC] ("Date modified") compatible with existing APIs while
 * ensuring downloaded/extracted/received files with stale mtime sort by newest arrival.
 */
object CategoryArrivalSortPolicy {
    fun effectiveArrivalTimestampMs(
        dateModifiedMs: Long,
        dateAddedMs: Long,
        firstSeenMs: Long = 0L
    ): Long = maxOf(
        dateModifiedMs.coerceAtLeast(0L),
        dateAddedMs.coerceAtLeast(0L),
        firstSeenMs.coerceAtLeast(0L)
    )

    fun resolveCategorySqlSort(
        sortOption: FileSortOption,
        useArrivalOrdering: Boolean
    ): Pair<String, Boolean> {
        return if (sortOption == FileSortOption.DATE_DESC && useArrivalOrdering) {
            MediaStore.MediaColumns.DATE_ADDED to false
        } else {
            MediaStoreQueryBuilder.resolveSortColumnAndDirection(sortOption)
        }
    }

    fun buildArrivalSortOrderWithLimit(limit: Int, offset: Int): String {
        val safeLimit = limit.coerceAtLeast(1)
        val safeOffset = offset.coerceAtLeast(0)
        return "${buildArrivalSqlSortClause()} LIMIT $safeLimit OFFSET $safeOffset"
    }

    fun buildArrivalSqlSortClause(): String {
        return "${MediaStore.MediaColumns.DATE_ADDED} DESC, " +
            "${MediaStore.MediaColumns.DATE_MODIFIED} DESC, " +
            "${MediaStore.MediaColumns._ID} DESC"
    }

    fun buildStrictDateModifiedSqlSortClause(): String {
        return "${MediaStore.MediaColumns.DATE_MODIFIED} DESC, " +
            "${MediaStore.MediaColumns.DATE_ADDED} DESC, " +
            "${MediaStore.MediaColumns._ID} DESC"
    }

    fun buildStrictDateModifiedSortOrderWithLimit(limit: Int, offset: Int): String {
        val safeLimit = limit.coerceAtLeast(1)
        val safeOffset = offset.coerceAtLeast(0)
        return "${buildStrictDateModifiedSqlSortClause()} LIMIT $safeLimit OFFSET $safeOffset"
    }
}

/**
 * Pure-Kotlin session/persisted tracker of when files were first observed per category.
 * On the very first baseline pass, pre-existing files are recorded using max(mtime, dateAdded)
 * so existing chronology is preserved; on subsequent passes, any newly discovered path gets
 * `max(nowMs, dateModified, dateAdded)` so copied/extracted files with old mtime sort first.
 */
class CategoryArrivalFirstSeenIndex(
    private val maxEntries: Int = 2000
) {
    private val lock = Any()
    private val baselineRecordedCategories = HashSet<String>()
    private val firstSeenByCategory = HashMap<String, LinkedHashMap<String, Long>>()

    fun isBaselineRecorded(categoryKey: String): Boolean = synchronized(lock) {
        categoryKey in baselineRecordedCategories
    }

    fun recordAndResolve(
        categoryKey: String,
        entries: List<MediaEntry>,
        nowMs: Long = System.currentTimeMillis()
    ): Map<String, Long> = synchronized(lock) {
        if (entries.isEmpty()) {
            baselineRecordedCategories.add(categoryKey)
            return emptyMap()
        }
        val map = firstSeenByCategory.getOrPut(categoryKey) {
            object : LinkedHashMap<String, Long>(64, 0.75f, true) {
                override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>?): Boolean {
                    return size > maxEntries
                }
            }
        }
        val isBaseline = !baselineRecordedCategories.contains(categoryKey)
        val result = HashMap<String, Long>(entries.size)
        for (entry in entries) {
            val existing = map[entry.path]
            val resolved = if (existing != null) {
                existing
            } else {
                val baseTs = maxOf(entry.dateModified.coerceAtLeast(0L), entry.dateAdded.coerceAtLeast(0L))
                val ts = if (isBaseline) baseTs else maxOf(nowMs, baseTs)
                map[entry.path] = ts
                ts
            }
            result[entry.path] = resolved
        }
        baselineRecordedCategories.add(categoryKey)
        result
    }

    fun restoreSnapshot(categoryKey: String, entries: Map<String, Long>, baselineDone: Boolean) = synchronized(lock) {
        if (baselineDone) baselineRecordedCategories.add(categoryKey)
        val map = firstSeenByCategory.getOrPut(categoryKey) {
            object : LinkedHashMap<String, Long>(64, 0.75f, true) {
                override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>?): Boolean {
                    return size > maxEntries
                }
            }
        }
        entries.forEach { (path, ts) -> map[path] = ts }
    }

    fun snapshotCategory(categoryKey: String): Map<String, Long> = synchronized(lock) {
        firstSeenByCategory[categoryKey]?.toMap() ?: emptyMap()
    }
}

sealed interface MediaStorePagingTarget {
    data class Album(val album: PhotoAlbum) : MediaStorePagingTarget
    data class Category(
        val category: FileManagerCategory,
        val docFilter: String = "All"
    ) : MediaStorePagingTarget
}

/**
 * Offset-based [PagingSource] querying MediaStore in bounded 120-row pages without calling
 * `File.exists()` inside the cursor loop. Falls back to [fallbackProvider] only if MediaStore
 * returns 0 rows on the initial page.
 */
class MediaStoreEntriesPagingSource(
    private val context: Context,
    private val target: MediaStorePagingTarget,
    private val sortOption: FileSortOption,
    private val useArrivalOrdering: Boolean = false,
    private val firstSeenTimestampProvider: ((List<MediaEntry>) -> Map<String, Long>)? = null,
    private val postProcessPage: (List<MediaEntry>) -> List<MediaEntry> = { it },
    private val fallbackProvider: (suspend () -> List<MediaEntry>)? = null,
    private val pageQueryOverride: ((MediaStorePagingTarget, MediaStorePageQuerySpec) -> PageQueryResult)? = null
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
                if (offset == 0) {
                    seenIds.clear()
                }
                val limit = params.loadSize.coerceIn(30, MediaStoreQueryBuilder.DEFAULT_PAGE_SIZE)
                val (sortCol, ascending) = CategoryArrivalSortPolicy.resolveCategorySqlSort(
                    sortOption = sortOption,
                    useArrivalOrdering = useArrivalOrdering
                )
                val queryConfig = resolveQueryConfig(target)

                val spec = MediaStorePageQuerySpec(
                    sortColumn = sortCol,
                    ascending = ascending,
                    selection = queryConfig.selection,
                    selectionArgs = queryConfig.selectionArgs,
                    limit = limit,
                    offset = offset
                )

                val rawResult = pageQueryOverride?.invoke(target, spec) ?: queryPage(queryConfig, spec)
                if (offset == 0 && rawResult.cursorRowCount == 0 && fallbackProvider != null) {
                    val rawFallback = fallbackProvider.invoke()
                        .filterNot { isExcludedTrashPath(it.path) }
                    val firstSeenMap = if (sortOption == FileSortOption.DATE_DESC && useArrivalOrdering) {
                        firstSeenTimestampProvider?.invoke(rawFallback).orEmpty()
                    } else {
                        emptyMap()
                    }
                    val fallbackRows = sortEntries(rawFallback, sortOption, firstSeenMap)
                    val dedupedFallback = deduplicateById(fallbackRows, seenIds)
                    val processedFallback = postProcessPage(dedupedFallback)
                    return@withContext LoadResult.Page(
                        data = processedFallback,
                        prevKey = null,
                        nextKey = null
                    )
                }

                val dedupedRows = deduplicateById(rawResult.entries, seenIds)
                // MediaStore already orders across the full dataset via SQL LIMIT/OFFSET;
                // never re-sort individual pages in memory or cross-page inversions occur.
                val processed = postProcessPage(dedupedRows)
                val nextKey = MediaStoreQueryBuilder.computeNextOffsetKey(
                    offset = offset,
                    loadedCount = rawResult.cursorRowCount,
                    requestedLimit = limit
                )
                LoadResult.Page(
                    data = processed,
                    prevKey = if (offset == 0) null else (offset - limit).coerceAtLeast(0),
                    nextKey = nextKey
                )
            }.getOrElse { err ->
                LoadResult.Error(err)
            }
        }

    private data class QueryConfig(
        val contentUri: Uri?,
        val baseItemUri: Uri?,
        val projection: Array<String>,
        val selection: String?,
        val selectionArgs: List<String>,
        val defaultAlbumLabel: String,
        val hasDuration: Boolean,
        val hasBucket: Boolean,
        val hasArtist: Boolean
    )

    private fun resolveQueryConfig(target: MediaStorePagingTarget): QueryConfig {
        return when (target) {
            is MediaStorePagingTarget.Album -> {
                val (sel, args) = MediaStoreQueryBuilder.buildAlbumSelection(target.album)
                QueryConfig(
                    contentUri = MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    baseItemUri = MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    projection = arrayOf(
                        MediaStore.Images.Media._ID,
                        MediaStore.Images.Media.DISPLAY_NAME,
                        MediaStore.Images.Media.DATA,
                        MediaStore.Images.Media.SIZE,
                        MediaStore.Images.Media.DATE_MODIFIED,
                        MediaStore.Images.Media.DATE_ADDED,
                        MediaStore.Images.Media.BUCKET_DISPLAY_NAME
                    ),
                    selection = sel,
                    selectionArgs = args,
                    defaultAlbumLabel = "Photos",
                    hasDuration = false,
                    hasBucket = true,
                    hasArtist = false
                )
            }
            is MediaStorePagingTarget.Category -> when (target.category) {
                FileManagerCategory.PHOTOS -> QueryConfig(
                    contentUri = MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    baseItemUri = MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    projection = arrayOf(
                        MediaStore.Images.Media._ID,
                        MediaStore.Images.Media.DISPLAY_NAME,
                        MediaStore.Images.Media.DATA,
                        MediaStore.Images.Media.SIZE,
                        MediaStore.Images.Media.DATE_MODIFIED,
                        MediaStore.Images.Media.DATE_ADDED,
                        MediaStore.Images.Media.BUCKET_DISPLAY_NAME
                    ),
                    selection = null,
                    selectionArgs = emptyList(),
                    defaultAlbumLabel = "Photos",
                    hasDuration = false,
                    hasBucket = true,
                    hasArtist = false
                )
                FileManagerCategory.VIDEOS -> QueryConfig(
                    contentUri = MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                    baseItemUri = MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                    projection = arrayOf(
                        MediaStore.Video.Media._ID,
                        MediaStore.Video.Media.DISPLAY_NAME,
                        MediaStore.Video.Media.DATA,
                        MediaStore.Video.Media.SIZE,
                        MediaStore.Video.Media.DATE_MODIFIED,
                        MediaStore.Video.Media.DATE_ADDED,
                        MediaStore.Video.Media.DURATION,
                        MediaStore.Video.Media.BUCKET_DISPLAY_NAME
                    ),
                    selection = null,
                    selectionArgs = emptyList(),
                    defaultAlbumLabel = "Videos",
                    hasDuration = true,
                    hasBucket = true,
                    hasArtist = false
                )
                FileManagerCategory.AUDIO -> QueryConfig(
                    contentUri = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    baseItemUri = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    projection = arrayOf(
                        MediaStore.Audio.Media._ID,
                        MediaStore.Audio.Media.DISPLAY_NAME,
                        MediaStore.Audio.Media.DATA,
                        MediaStore.Audio.Media.SIZE,
                        MediaStore.Audio.Media.DATE_MODIFIED,
                        MediaStore.Audio.Media.DATE_ADDED,
                        MediaStore.Audio.Media.DURATION,
                        MediaStore.Audio.Media.ARTIST
                    ),
                    selection = null,
                    selectionArgs = emptyList(),
                    defaultAlbumLabel = "Audio",
                    hasDuration = true,
                    hasBucket = false,
                    hasArtist = true
                )
                FileManagerCategory.DOCUMENTS -> {
                    val (exts, mimes) = documentFilterSpecs(target.docFilter)
                    val (sel, args) = MediaStoreQueryBuilder.buildExtensionAndMimeSelection(exts, mimes)
                    QueryConfig(
                        contentUri = MediaStore.Files.getContentUri("external"),
                        baseItemUri = MediaStore.Files.getContentUri("external"),
                        projection = arrayOf(
                            MediaStore.Files.FileColumns._ID,
                            MediaStore.Files.FileColumns.DISPLAY_NAME,
                            MediaStore.Files.FileColumns.DATA,
                            MediaStore.Files.FileColumns.SIZE,
                            MediaStore.Files.FileColumns.DATE_MODIFIED,
                            MediaStore.Files.FileColumns.DATE_ADDED
                        ),
                        selection = sel,
                        selectionArgs = args,
                        defaultAlbumLabel = "Documents",
                        hasDuration = false,
                        hasBucket = false,
                        hasArtist = false
                    )
                }
                FileManagerCategory.APKS -> {
                    val (sel, args) = MediaStoreQueryBuilder.buildExtensionAndMimeSelection(
                        extensions = APK_EXTS,
                        mimeTypes = listOf("application/vnd.android.package-archive")
                    )
                    QueryConfig(
                        contentUri = MediaStore.Files.getContentUri("external"),
                        baseItemUri = MediaStore.Files.getContentUri("external"),
                        projection = arrayOf(
                            MediaStore.Files.FileColumns._ID,
                            MediaStore.Files.FileColumns.DISPLAY_NAME,
                            MediaStore.Files.FileColumns.DATA,
                            MediaStore.Files.FileColumns.SIZE,
                            MediaStore.Files.FileColumns.DATE_MODIFIED,
                            MediaStore.Files.FileColumns.DATE_ADDED
                        ),
                        selection = sel,
                        selectionArgs = args,
                        defaultAlbumLabel = "APKs",
                        hasDuration = false,
                        hasBucket = false,
                        hasArtist = false
                    )
                }
                FileManagerCategory.ARCHIVES -> {
                    val (sel, args) = MediaStoreQueryBuilder.buildExtensionAndMimeSelection(
                        extensions = ARCHIVE_EXTS,
                        mimeTypes = ARCHIVE_MIME_TYPES
                    )
                    QueryConfig(
                        contentUri = MediaStore.Files.getContentUri("external"),
                        baseItemUri = MediaStore.Files.getContentUri("external"),
                        projection = arrayOf(
                            MediaStore.Files.FileColumns._ID,
                            MediaStore.Files.FileColumns.DISPLAY_NAME,
                            MediaStore.Files.FileColumns.DATA,
                            MediaStore.Files.FileColumns.SIZE,
                            MediaStore.Files.FileColumns.DATE_MODIFIED,
                            MediaStore.Files.FileColumns.DATE_ADDED
                        ),
                        selection = sel,
                        selectionArgs = args,
                        defaultAlbumLabel = "Archives",
                        hasDuration = false,
                        hasBucket = false,
                        hasArtist = false
                    )
                }
            }
        }
    }

    data class PageQueryResult(
        val entries: List<MediaEntry>,
        val cursorRowCount: Int
    )

    private fun queryPage(config: QueryConfig, spec: MediaStorePageQuerySpec): PageQueryResult {
        val queryUri = config.contentUri ?: return PageQueryResult(emptyList(), 0)
        val rows = ArrayList<MediaEntry>(spec.limit)
        var cursorRowCount = 0
        val isArrivalOrder = spec.sortColumn == MediaStore.MediaColumns.DATE_ADDED && !spec.ascending
        val isStrictDateModified = spec.sortColumn == MediaStore.MediaColumns.DATE_MODIFIED && !spec.ascending
        val cursor = if (MediaStoreQueryBuilder.shouldUseApi30QueryBundle(Build.VERSION.SDK_INT)) {
            val bundle = MediaStoreQueryBuilder.buildApi30QueryArgsBundle(spec).apply {
                when {
                    isArrivalOrder -> {
                        putStringArray(
                            ContentResolver.QUERY_ARG_SORT_COLUMNS,
                            arrayOf(
                                MediaStore.MediaColumns.DATE_ADDED,
                                MediaStore.MediaColumns.DATE_MODIFIED,
                                MediaStore.MediaColumns._ID
                            )
                        )
                        putString(
                            ContentResolver.QUERY_ARG_SQL_SORT_ORDER,
                            CategoryArrivalSortPolicy.buildArrivalSqlSortClause()
                        )
                    }
                    isStrictDateModified -> {
                        putStringArray(
                            ContentResolver.QUERY_ARG_SORT_COLUMNS,
                            arrayOf(
                                MediaStore.MediaColumns.DATE_MODIFIED,
                                MediaStore.MediaColumns.DATE_ADDED,
                                MediaStore.MediaColumns._ID
                            )
                        )
                        putString(
                            ContentResolver.QUERY_ARG_SQL_SORT_ORDER,
                            CategoryArrivalSortPolicy.buildStrictDateModifiedSqlSortClause()
                        )
                    }
                }
            }
            try {
                context.contentResolver.query(queryUri, config.projection, bundle, null)
            } catch (_: IllegalArgumentException) {
                bundle.remove(ContentResolver.QUERY_ARG_SQL_SORT_ORDER)
                context.contentResolver.query(queryUri, config.projection, bundle, null)
            }
        } else {
            val sortOrder = when {
                isArrivalOrder -> CategoryArrivalSortPolicy.buildArrivalSortOrderWithLimit(
                    limit = spec.limit,
                    offset = spec.offset
                )
                isStrictDateModified -> CategoryArrivalSortPolicy.buildStrictDateModifiedSortOrderWithLimit(
                    limit = spec.limit,
                    offset = spec.offset
                )
                else -> MediaStoreQueryBuilder.buildLegacySortOrderWithLimit(
                    sortColumn = spec.sortColumn,
                    ascending = spec.ascending,
                    limit = spec.limit,
                    offset = spec.offset
                )
            }
            context.contentResolver.query(
                queryUri,
                config.projection,
                config.selection,
                spec.selectionArgs.takeIf { it.isNotEmpty() }?.toTypedArray(),
                sortOrder
            )
        }

        cursor?.use { c ->
            val idCol = c.getColumnIndex(MediaStore.MediaColumns._ID)
            val nameCol = c.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
            val dataCol = c.getColumnIndex(MediaStore.MediaColumns.DATA)
            val sizeCol = c.getColumnIndex(MediaStore.MediaColumns.SIZE)
            val dateCol = c.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED)
            val dateAddedCol = c.getColumnIndex(MediaStore.MediaColumns.DATE_ADDED)
            val durCol = if (config.hasDuration) c.getColumnIndex("duration") else -1
            val bucketCol = if (config.hasBucket) c.getColumnIndex("bucket_display_name") else -1
            val artistCol = if (config.hasArtist) c.getColumnIndex(MediaStore.Audio.AudioColumns.ARTIST) else -1

            while (c.moveToNext()) {
                cursorRowCount++
                val id = if (idCol >= 0) c.getLong(idCol) else 0L
                val path = if (dataCol >= 0) c.getString(dataCol) else null
                if (path.isNullOrBlank() || isExcludedTrashPath(path)) continue
                val name = (if (nameCol >= 0) c.getString(nameCol) else null)
                    ?.takeIf { it.isNotBlank() }
                    ?: path.substringAfterLast('/')
                val folderPath = path.substringBeforeLast('/', "")
                val folderName = folderPath.substringAfterLast('/', config.defaultAlbumLabel)
                val albumName = if (bucketCol >= 0) {
                    c.getString(bucketCol)?.takeIf { it.isNotBlank() } ?: folderName
                } else {
                    folderName
                }
                val artist = if (artistCol >= 0) {
                    c.getString(artistCol).orEmpty().takeIf { it != "<unknown>" }.orEmpty()
                } else {
                    ""
                }
                val size = if (sizeCol >= 0) c.getLong(sizeCol).coerceAtLeast(0L) else 0L
                val modSec = if (dateCol >= 0) c.getLong(dateCol).coerceAtLeast(0L) else 0L
                val addedSec = if (dateAddedCol >= 0) c.getLong(dateAddedCol).coerceAtLeast(0L) else 0L
                val dateModified = (if (modSec > 0L) modSec else addedSec) * 1000L
                val dateAdded = addedSec * 1000L
                val durationMs = if (durCol >= 0) c.getLong(durCol).coerceAtLeast(0L) else 0L
                val baseItemUri = config.baseItemUri
                val itemUri = if (id > 0L && baseItemUri != null) {
                    ContentUris.withAppendedId(baseItemUri, id).toString()
                } else {
                    null
                }
                rows.add(
                    MediaEntry(
                        id = id,
                        name = name,
                        path = path,
                        contentUri = itemUri,
                        size = size,
                        dateModified = dateModified,
                        durationMs = durationMs,
                        albumName = albumName,
                        folderPath = folderPath,
                        artist = artist,
                        dateAdded = dateAdded
                    )
                )
            }
        }
        return PageQueryResult(entries = rows, cursorRowCount = cursorRowCount)
    }

    private fun sortEntries(
        entries: List<MediaEntry>,
        sortOption: FileSortOption,
        firstSeenMap: Map<String, Long> = emptyMap()
    ): List<MediaEntry> {
        if (entries.size <= 1) return entries
        return when (sortOption) {
            FileSortOption.NAME_ASC -> entries.sortedWith(
                compareBy<MediaEntry> { it.name.lowercase() }.thenBy { it.id }
            )
            FileSortOption.DATE_DESC, FileSortOption.FILENAME_MIXED -> if (useArrivalOrdering) {
                entries.sortedWith(
                    compareByDescending<MediaEntry> {
                        CategoryArrivalSortPolicy.effectiveArrivalTimestampMs(
                            dateModifiedMs = it.dateModified,
                            dateAddedMs = it.dateAdded,
                            firstSeenMs = firstSeenMap[it.path] ?: 0L
                        )
                    }
                        .thenByDescending { it.dateModified }
                        .thenByDescending { it.id }
                )
            } else {
                entries.sortedWith(
                    compareByDescending<MediaEntry> { it.dateModified }
                        .thenByDescending { it.dateAdded }
                        .thenByDescending { it.id }
                )
            }
            FileSortOption.DATE_ASC -> entries.sortedWith(
                compareBy<MediaEntry> { it.dateModified }
                    .thenBy { it.dateAdded }
                    .thenBy { it.id }
            )
            FileSortOption.SIZE_DESC -> entries.sortedWith(
                compareByDescending<MediaEntry> { it.size }
                    .thenByDescending { it.dateModified }
                    .thenBy { it.name.lowercase() }
            )
            FileSortOption.TYPE -> entries.sortedWith(
                compareBy<MediaEntry>({ it.extension }, { it.name.lowercase() }, { it.id })
            )
        }
    }

    companion object {
        fun deduplicateById(
            entries: List<MediaEntry>,
            seenIds: MutableSet<Long> = HashSet()
        ): List<MediaEntry> {
            if (entries.isEmpty()) return entries
            val deduped = ArrayList<MediaEntry>(entries.size)
            for (entry in entries) {
                if (entry.id <= 0L || seenIds.add(entry.id)) {
                    deduped.add(entry)
                }
            }
            return deduped
        }

        fun isExcludedTrashPath(path: String?): Boolean = TrashVaultPolicy.isTrashPath(path)

        val APK_EXTS = setOf("apk", "aab", "apks", "xapk")
        val ARCHIVE_EXTS = setOf("zip", "rar", "7z", "tar", "gz", "bz2", "xz", "cbz", "jar")
        val ARCHIVE_MIME_TYPES = listOf(
            "application/zip",
            "application/x-zip-compressed",
            "application/x-rar-compressed",
            "application/vnd.rar",
            "application/x-7z-compressed",
            "application/x-tar",
            "application/gzip",
            "application/x-gzip",
            "application/x-bzip2",
            "application/x-xz",
            "application/java-archive"
        )

        fun documentFilterSpecs(docFilter: String): Pair<Set<String>, List<String>> = when (docFilter) {
            "PDF" -> setOf("pdf") to listOf("application/pdf")
            "Word" -> setOf("doc", "docx", "docm", "dotx", "dotm", "rtf", "odt") to listOf(
                "application/msword",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                "application/vnd.oasis.opendocument.text",
                "application/rtf"
            )
            "Sheets" -> setOf("xls", "xlsx", "xlsm", "csv", "tsv", "ods") to listOf(
                "application/vnd.ms-excel",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                "application/vnd.oasis.opendocument.spreadsheet",
                "text/csv"
            )
            "Slides" -> setOf("ppt", "pptx", "odp") to listOf(
                "application/vnd.ms-powerpoint",
                "application/vnd.openxmlformats-officedocument.presentationml.presentation",
                "application/vnd.oasis.opendocument.presentation"
            )
            "Text" -> setOf("txt", "md", "markdown", "log", "json", "xml", "html", "htm") to listOf(
                "text/plain",
                "text/markdown",
                "application/json",
                "application/xml"
            )
            else -> setOf(
                "pdf", "doc", "docx", "docm", "dotx", "dotm",
                "xls", "xlsx", "xlsm", "csv", "tsv",
                "ppt", "pptx", "odp", "odt", "ods",
                "txt", "md", "markdown", "rtf", "epub", "log",
                "json", "xml", "html", "htm"
            ) to listOf(
                "application/pdf",
                "application/msword",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                "application/vnd.ms-excel",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                "application/vnd.ms-powerpoint",
                "application/vnd.openxmlformats-officedocument.presentationml.presentation",
                "application/vnd.oasis.opendocument.text",
                "application/vnd.oasis.opendocument.spreadsheet",
                "application/vnd.oasis.opendocument.presentation",
                "application/rtf",
                "application/epub+zip",
                "application/json",
                "application/xml",
                "text/csv",
                "text/markdown",
                "text/plain"
            )
        }
    }
}
