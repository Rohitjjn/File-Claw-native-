package com.example.core.filemanager

import android.content.ContextWrapper
import android.provider.MediaStore
import androidx.paging.PagingSource
import com.example.data.filemanager.CategoryArrivalSortPolicy
import com.example.data.filemanager.FileSystemBrowser
import com.example.data.filemanager.MediaStoreEntriesPagingSource
import com.example.data.filemanager.MediaStorePageQuerySpec
import com.example.data.filemanager.MediaStorePagingTarget
import com.example.data.filemanager.MediaStoreQueryBuilder
import com.example.domain.filemanager.FileItem
import com.example.ui.filemanager.FileManagerCategory
import com.example.ui.filemanager.FileSortOption
import com.example.ui.filemanager.FolderBrowserSortPolicy
import com.example.ui.filemanager.MediaEntry
import com.example.ui.filemanager.PhotoAlbumOrderPolicy
import com.example.ui.filemanager.TrashSortOption
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Round29SortingEngineTest {

    private fun entry(
        id: Long,
        name: String,
        dateModified: Long,
        dateAdded: Long = 999_999L,
        size: Long = 100L
    ) = MediaEntry(
        id = id,
        name = name,
        path = "/storage/emulated/0/Download/$name",
        contentUri = "content://media/external/file/$id",
        size = size,
        dateModified = dateModified,
        dateAdded = dateAdded
    )

    private fun fileItem(
        name: String,
        isDir: Boolean,
        lastModifiedMs: Long,
        sizeBytes: Long = 100L
    ) = FileItem(
        id = "/storage/emulated/0/Docs/$name",
        name = name,
        path = "/storage/emulated/0/Docs/$name",
        isDirectory = isDir,
        sizeBytes = if (isDir) 0L else sizeBytes,
        lastModifiedMs = lastModifiedMs,
        extension = if (isDir) "" else name.substringAfterLast('.', "")
    )

    @Test
    fun mixedTimestampsDataset_sortsStrictlyByActualModifiedDateIgnoringDateAdded() {
        val mixed = listOf(
            entry(id = 1L, name = "alpha.pdf", dateModified = 1_000L, dateAdded = 90_000L),
            entry(id = 2L, name = "beta.pdf", dateModified = 5_000L, dateAdded = 10_000L),
            entry(id = 3L, name = "gamma.pdf", dateModified = 3_000L, dateAdded = 80_000L),
            entry(id = 4L, name = "delta.pdf", dateModified = 9_000L, dateAdded = 2_000L)
        )

        val dateDesc = FileSortPolicy.sortMediaEntries(mixed, FileSortOption.DATE_DESC)
        assertEquals(listOf("delta.pdf", "beta.pdf", "gamma.pdf", "alpha.pdf"), dateDesc.map { it.name })

        val dateAsc = FileSortPolicy.sortMediaEntries(mixed, FileSortOption.DATE_ASC)
        assertEquals(listOf("alpha.pdf", "gamma.pdf", "beta.pdf", "delta.pdf"), dateAsc.map { it.name })

        val nameAsc = FileSortPolicy.sortMediaEntries(mixed, FileSortOption.NAME_ASC)
        assertEquals(listOf("alpha.pdf", "beta.pdf", "delta.pdf", "gamma.pdf"), nameAsc.map { it.name })
    }

    @Test
    fun mixedFoldersAndFiles_filenameMixedSortsFoldersAlphabeticallyAndFilesByModifiedDesc() {
        val items = listOf(
            fileItem(name = "zebra_dir", isDir = true, lastModifiedMs = 1_000L),
            fileItem(name = "alpha.pdf", isDir = false, lastModifiedMs = 1_000L),
            fileItem(name = "alpha_dir", isDir = true, lastModifiedMs = 99_000L),
            fileItem(name = "beta.pdf", isDir = false, lastModifiedMs = 5_000L),
            fileItem(name = "mid_dir", isDir = true, lastModifiedMs = 500L),
            fileItem(name = "delta.pdf", isDir = false, lastModifiedMs = 9_000L),
            fileItem(name = "gamma.pdf", isDir = false, lastModifiedMs = 3_000L)
        )

        val mixed = FileSystemBrowser.sortFileItems(items, FileSortOption.FILENAME_MIXED)
        assertEquals(
            listOf("alpha_dir", "mid_dir", "zebra_dir", "delta.pdf", "beta.pdf", "gamma.pdf", "alpha.pdf"),
            mixed.map { it.name }
        )

        val rootNameAsc = FileSystemBrowser.sortFileItems(items, FileSortOption.NAME_ASC)
        assertEquals(
            listOf("alpha_dir", "mid_dir", "zebra_dir", "alpha.pdf", "beta.pdf", "delta.pdf", "gamma.pdf"),
            rootNameAsc.map { it.name }
        )

        val dateDesc = FileSystemBrowser.sortFileItems(items, FileSortOption.DATE_DESC)
        assertEquals(
            listOf("alpha_dir", "zebra_dir", "mid_dir", "delta.pdf", "beta.pdf", "gamma.pdf", "alpha.pdf"),
            dateDesc.map { it.name }
        )

        val dateAsc = FileSystemBrowser.sortFileItems(items, FileSortOption.DATE_ASC)
        assertEquals(
            listOf("mid_dir", "zebra_dir", "alpha_dir", "alpha.pdf", "gamma.pdf", "beta.pdf", "delta.pdf"),
            dateAsc.map { it.name }
        )
    }

    @Test
    fun identicalAndZeroTimestamps_tieBreakStablyWithoutCrashing() {
        val tied = listOf(
            entry(id = 10L, name = "charlie.pdf", dateModified = 5_000L),
            entry(id = 20L, name = "alpha.pdf", dateModified = 5_000L),
            entry(id = 30L, name = "bravo.pdf", dateModified = 0L),
            entry(id = 40L, name = "zero.pdf", dateModified = 0L)
        )

        val desc = FileSortPolicy.sortMediaEntries(tied, FileSortOption.DATE_DESC)
        assertEquals(listOf("alpha.pdf", "charlie.pdf", "bravo.pdf", "zero.pdf"), desc.map { it.name })

        val asc = FileSortPolicy.sortMediaEntries(tied, FileSortOption.DATE_ASC)
        assertEquals(listOf("bravo.pdf", "zero.pdf", "alpha.pdf", "charlie.pdf"), asc.map { it.name })
    }

    @Test
    fun mediaStoreSecondsConversion_andFilesystemReconciliation() {
        // Explicit boundary conversion does not mutate small synthetic millisecond test values
        assertEquals(0L, FileSortPolicy.mediaStoreSecondsToMs(0L))
        assertEquals(0L, FileSortPolicy.mediaStoreSecondsToMs(-5L))
        assertEquals(1_700_000_000_000L, FileSortPolicy.mediaStoreSecondsToMs(1_700_000_000L))

        // Reconcile prefers filesystem lastModifiedMs when available, else MediaStore seconds -> ms
        assertEquals(
            1_700_000_001_234L,
            FileSortPolicy.reconcileModifiedTimestampMs(mediaStoreModifiedSec = 1_700_000_000L, fileLastModifiedMs = 1_700_000_001_234L)
        )
        assertEquals(
            1_700_000_000_000L,
            FileSortPolicy.reconcileModifiedTimestampMs(mediaStoreModifiedSec = 1_700_000_000L, fileLastModifiedMs = 0L)
        )
    }

    @Test
    fun defaultsAndAlbumNormalization_matchRound29SpecificationTable() {
        for (cat in FileManagerCategory.entries) {
            assertEquals(FileSortOption.DATE_DESC, FileSortPolicy.defaultSortForCategory(cat))
        }
        assertEquals(FileSortOption.NAME_ASC, FileSortPolicy.defaultSortForSystemApps())
        assertEquals(FileSortOption.NAME_ASC, FileSortPolicy.defaultSortForInternalStorageRoot())
        assertEquals(FileSortOption.FILENAME_MIXED, FileSortPolicy.defaultSortForSubfolder())
        assertEquals(TrashSortOption.DATE_DESC, FileSortPolicy.defaultSortForTrash())

        assertEquals(FileSortOption.NAME_ASC, FolderBrowserSortPolicy.resolveDefaultFolderSort(isRootStorage = true))
        assertEquals(FileSortOption.FILENAME_MIXED, FolderBrowserSortPolicy.resolveDefaultFolderSort(isRootStorage = false))

        assertEquals(
            listOf(FileSortOption.DATE_DESC, FileSortOption.DATE_ASC),
            FileSortPolicy.allowedSortOptionsForAlbum()
        )
        assertEquals(FileSortOption.DATE_DESC, FileSortPolicy.normalizeAlbumSortOption(FileSortOption.NAME_ASC))
        assertEquals(FileSortOption.DATE_DESC, FileSortPolicy.normalizeAlbumSortOption(FileSortOption.SIZE_DESC))
        assertEquals(FileSortOption.DATE_ASC, FileSortPolicy.normalizeAlbumSortOption(FileSortOption.DATE_ASC))

        assertTrue(FileSortPolicy.shouldMigrateLegacyArrivalPreference(savedArrivalEnabled = true))
        assertFalse(FileSortPolicy.shouldMigrateLegacyArrivalPreference(savedArrivalEnabled = false))

        // Root and subfolder preferences stay independent
        assertEquals(
            FileSortOption.SIZE_DESC,
            FolderBrowserSortPolicy.resolveEffectiveFolderSort(
                inheritedCategory = null,
                isRootStorage = true,
                rootSortOption = FileSortOption.SIZE_DESC,
                subfolderSortOverride = FileSortOption.DATE_ASC,
                categorySortOptions = emptyMap()
            )
        )
        assertEquals(
            FileSortOption.DATE_ASC,
            FolderBrowserSortPolicy.resolveEffectiveFolderSort(
                inheritedCategory = null,
                isRootStorage = false,
                rootSortOption = FileSortOption.SIZE_DESC,
                subfolderSortOverride = FileSortOption.DATE_ASC,
                categorySortOptions = emptyMap()
            )
        )
        assertEquals(
            FileSortOption.FILENAME_MIXED,
            FolderBrowserSortPolicy.resolveEffectiveFolderSort(
                inheritedCategory = null,
                isRootStorage = false,
                rootSortOption = FileSortOption.NAME_ASC,
                subfolderSortOverride = null,
                categorySortOptions = emptyMap()
            )
        )
    }

    @Test
    fun legacyAndApi30SqlQueries_matchDirectionAndMultiPageBoundaries() = runBlocking {
        assertEquals(
            "${MediaStore.MediaColumns.DATE_MODIFIED} DESC, ${MediaStore.MediaColumns._ID} DESC LIMIT 60 OFFSET 60",
            MediaStoreQueryBuilder.buildLegacySortOrderWithLimit(MediaStore.MediaColumns.DATE_MODIFIED, false, 60, 60)
        )
        assertEquals(
            "${MediaStore.MediaColumns.DATE_MODIFIED} ASC, ${MediaStore.MediaColumns._ID} ASC LIMIT 60 OFFSET 60",
            MediaStoreQueryBuilder.buildLegacySortOrderWithLimit(MediaStore.MediaColumns.DATE_MODIFIED, true, 60, 60)
        )
        assertEquals(
            CategoryArrivalSortPolicy.buildStrictDateModifiedSqlSortClause(false),
            MediaStoreQueryBuilder.buildSqlSortClause(MediaStore.MediaColumns.DATE_MODIFIED, false)
        )
        assertEquals(
            CategoryArrivalSortPolicy.buildStrictDateModifiedSqlSortClause(true),
            MediaStoreQueryBuilder.buildSqlSortClause(MediaStore.MediaColumns.DATE_MODIFIED, true)
        )

        val dataset = (1..150).map { i ->
            entry(
                id = i.toLong(),
                name = "doc_${i.toString().padStart(3, '0')}.pdf",
                dateModified = ((i * 29) % 150) * 1_000L,
                dateAdded = (150 - i) * 1_000L
            )
        }
        val querySim: (MediaStorePagingTarget, MediaStorePageQuerySpec) -> MediaStoreEntriesPagingSource.PageQueryResult =
            { _, spec ->
                val sorted = dataset.sortedWith(
                    if (spec.ascending) {
                        compareBy<MediaEntry> { it.dateModified }.thenBy { it.id }
                    } else {
                        compareByDescending<MediaEntry> { it.dateModified }.thenByDescending { it.id }
                    }
                )
                val slice = sorted.drop(spec.offset).take(spec.limit)
                MediaStoreEntriesPagingSource.PageQueryResult(slice, slice.size)
            }

        // Verify Date ↑ across multiple pages even when legacy arrival=true
        val ascSource = MediaStoreEntriesPagingSource(
            context = ContextWrapper(null),
            target = MediaStorePagingTarget.Category(FileManagerCategory.DOCUMENTS),
            sortOption = FileSortOption.DATE_ASC,
            useArrivalOrdering = true,
            pageQueryOverride = querySim
        )
        val p1 = ascSource.load(PagingSource.LoadParams.Refresh(null, 60, false)) as PagingSource.LoadResult.Page
        val p2 = ascSource.load(PagingSource.LoadParams.Append(p1.nextKey!!, 60, false)) as PagingSource.LoadResult.Page
        val p3 = ascSource.load(PagingSource.LoadParams.Append(p2.nextKey!!, 60, false)) as PagingSource.LoadResult.Page
        val combinedAsc = (p1.data + p2.data + p3.data).map { it.dateModified }
        assertEquals(combinedAsc.sorted(), combinedAsc)
        assertEquals(150, combinedAsc.size)

        // Verify PhotoAlbumOrderPolicy keeps common albums pinned first
        assertTrue(PhotoAlbumOrderPolicy.priorityRank("Camera") < PhotoAlbumOrderPolicy.priorityRank("RandomTrip2024"))
    }
}
