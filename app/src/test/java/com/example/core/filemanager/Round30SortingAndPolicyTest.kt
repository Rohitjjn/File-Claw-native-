package com.example.core.filemanager

import android.content.ContextWrapper
import android.provider.MediaStore
import androidx.paging.PagingSource
import com.example.data.filemanager.MediaStoreEntriesPagingSource
import com.example.data.filemanager.MediaStorePageQuerySpec
import com.example.data.filemanager.MediaStorePagingTarget
import com.example.data.filemanager.MediaStoreQueryBuilder
import com.example.ui.filemanager.FileManagerCategory
import com.example.ui.filemanager.FileSortOption
import com.example.ui.filemanager.FolderBrowserSortPolicy
import com.example.ui.filemanager.MediaEntry
import com.example.ui.filemanager.TrashSortOption
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class Round30SortingAndPolicyTest {

    @Rule
    @JvmField
    val tempFolder = TemporaryFolder()

    private fun entry(id: Long, name: String, dateModified: Long) = MediaEntry(
        id = id,
        name = name,
        path = "/storage/emulated/0/Documents/$name",
        contentUri = "content://media/external/file/$id",
        size = 1024L,
        dateModified = dateModified
    )

    @Test
    fun allowedSortMenus_matchRound30SpecificationExactly() {
        assertEquals(
            listOf(FileSortOption.DATE_DESC, FileSortOption.DATE_ASC, FileSortOption.NAME_ASC),
            FileSortPolicy.allowedSortOptionsForCategory()
        )
        assertEquals(
            listOf(FileSortOption.FILENAME_MIXED, FileSortOption.NAME_ASC, FileSortOption.DATE_DESC, FileSortOption.DATE_ASC),
            FileSortPolicy.allowedSortOptionsForFolders()
        )
        assertEquals(
            listOf(FileSortOption.NAME_ASC),
            FileSortPolicy.allowedSortOptionsForSystemApps()
        )
        assertEquals(
            listOf(
                TrashSortOption.DATE_DESC,
                TrashSortOption.DATE_ASC,
                TrashSortOption.NAME_ASC,
                TrashSortOption.TIME_TO_DELETION
            ),
            FileSortPolicy.allowedSortOptionsForTrash()
        )
        assertEquals(
            listOf(FileSortOption.DATE_DESC, FileSortOption.DATE_ASC),
            FileSortPolicy.allowedSortOptionsForAlbum()
        )

        assertFalse(FileSortPolicy.allowedSortOptionsForCategory().contains(FileSortOption.SIZE_DESC))
        assertFalse(FileSortPolicy.allowedSortOptionsForCategory().contains(FileSortOption.TYPE))
        assertTrue(FileSortPolicy.allowedSortOptionsForFolders().contains(FileSortOption.FILENAME_MIXED))
        assertFalse(FileSortPolicy.allowedSortOptionsForTrash().contains(TrashSortOption.SIZE_DESC))
        assertTrue(FileSortPolicy.allowedSortOptionsForTrash().contains(TrashSortOption.TIME_TO_DELETION))
    }

    @Test
    fun legacyPreferences_migrateSafelyToRetainedOptions() {
        assertEquals(31, FileSortPolicy.SORT_PREFS_SCHEMA_VERSION)

        assertEquals(FileSortOption.DATE_DESC, FileSortPolicy.normalizeCategorySortOption(FileSortOption.SIZE_DESC))
        assertEquals(FileSortOption.DATE_DESC, FileSortPolicy.normalizeCategorySortOption(FileSortOption.TYPE))
        assertEquals(FileSortOption.DATE_DESC, FileSortPolicy.normalizeCategorySortOption(FileSortOption.FILENAME_MIXED))
        assertEquals(FileSortOption.DATE_ASC, FileSortPolicy.normalizeCategorySortOption(FileSortOption.DATE_ASC))
        assertEquals(FileSortOption.NAME_ASC, FileSortPolicy.normalizeCategorySortOption(FileSortOption.NAME_ASC))

        assertEquals(FileSortOption.NAME_ASC, FileSortPolicy.normalizeFolderSortOption(FileSortOption.SIZE_DESC))
        assertEquals(FileSortOption.NAME_ASC, FileSortPolicy.normalizeFolderSortOption(FileSortOption.TYPE))
        assertEquals(FileSortOption.FILENAME_MIXED, FileSortPolicy.normalizeFolderSortOption(FileSortOption.FILENAME_MIXED))
        assertEquals(FileSortOption.DATE_DESC, FileSortPolicy.normalizeFolderSortOption(FileSortOption.DATE_DESC))
        assertEquals(FileSortOption.DATE_ASC, FileSortPolicy.normalizeFolderSortOption(FileSortOption.DATE_ASC))

        assertEquals(TrashSortOption.DATE_DESC, FileSortPolicy.normalizeTrashSortOption(TrashSortOption.SIZE_DESC))
        assertEquals(TrashSortOption.TIME_TO_DELETION, FileSortPolicy.normalizeTrashSortOption(TrashSortOption.TIME_TO_DELETION))
        assertEquals(TrashSortOption.NAME_ASC, FileSortPolicy.normalizeTrashSortOption(TrashSortOption.NAME_ASC))

        assertEquals(FileSortOption.NAME_ASC, FolderBrowserSortPolicy.resolveDefaultFolderSort(isRootStorage = true))
        assertEquals(FileSortOption.FILENAME_MIXED, FolderBrowserSortPolicy.resolveDefaultFolderSort(isRootStorage = false))
    }

    @Test
    fun requiredPdfDataset_ordersStrictlyForDateDescDateAscAndNameAsc() {
        val docs = listOf(
            entry(id = 1L, name = "alpha.pdf", dateModified = 1_000L),
            entry(id = 2L, name = "beta.pdf", dateModified = 5_000L),
            entry(id = 3L, name = "gamma.pdf", dateModified = 3_000L),
            entry(id = 4L, name = "delta.pdf", dateModified = 9_000L)
        )

        assertEquals(
            listOf("delta.pdf", "beta.pdf", "gamma.pdf", "alpha.pdf"),
            FileSortPolicy.sortMediaEntries(docs, FileSortOption.DATE_DESC).map { it.name }
        )
        assertEquals(
            listOf("alpha.pdf", "gamma.pdf", "beta.pdf", "delta.pdf"),
            FileSortPolicy.sortMediaEntries(docs, FileSortOption.DATE_ASC).map { it.name }
        )
        assertEquals(
            listOf("alpha.pdf", "beta.pdf", "delta.pdf", "gamma.pdf"),
            FileSortPolicy.sortMediaEntries(docs, FileSortOption.NAME_ASC).map { it.name }
        )
    }

    @Test
    fun nameAscSqlClause_usesCaseInsensitiveCollationForCrossPageAlphabeticalOrder() {
        val clause = MediaStoreQueryBuilder.buildSqlSortClause(MediaStore.MediaColumns.DISPLAY_NAME, ascending = true)
        assertEquals("${MediaStore.MediaColumns.DISPLAY_NAME} COLLATE NOCASE ASC, ${MediaStore.MediaColumns._ID} ASC", clause)

        val legacy = MediaStoreQueryBuilder.buildLegacySortOrderWithLimit(
            sortColumn = MediaStore.MediaColumns.DISPLAY_NAME,
            ascending = true,
            limit = 60,
            offset = 120
        )
        assertEquals("${MediaStore.MediaColumns.DISPLAY_NAME} COLLATE NOCASE ASC, ${MediaStore.MediaColumns._ID} ASC LIMIT 60 OFFSET 120", legacy)
    }

    @Test
    fun paginationAndFilterChanges_preserveGlobalOrderingWithZeroAndEqualTimestamps() = runBlocking {
        val dataset = listOf(
            entry(id = 10L, name = "alpha.pdf", dateModified = 1_000L),
            entry(id = 20L, name = "Beta.pdf", dateModified = 5_000L),
            entry(id = 30L, name = "gamma.pdf", dateModified = 3_000L),
            entry(id = 40L, name = "delta.pdf", dateModified = 9_000L),
            entry(id = 50L, name = "zero_b.pdf", dateModified = 0L),
            entry(id = 60L, name = "zero_a.pdf", dateModified = 0L),
            entry(id = 70L, name = "tie_1.pdf", dateModified = 5_000L),
            entry(id = 80L, name = "notes.txt", dateModified = 12_000L)
        )

        val queryOverride: (MediaStorePagingTarget, MediaStorePageQuerySpec) -> MediaStoreEntriesPagingSource.PageQueryResult =
            { target, spec ->
                val filtered = if (target is MediaStorePagingTarget.Category && target.docFilter == "PDF") {
                    dataset.filter { it.name.endsWith(".pdf", ignoreCase = true) }
                } else {
                    dataset
                }
                val comparator = when (spec.sortColumn) {
                    MediaStore.MediaColumns.DISPLAY_NAME ->
                        compareBy<MediaEntry> { it.name.lowercase() }.thenBy { it.id }
                    else -> if (spec.ascending) {
                        compareBy<MediaEntry> { it.dateModified }.thenBy { it.id }
                    } else {
                        compareByDescending<MediaEntry> { it.dateModified }.thenByDescending { it.id }
                    }
                }
                val page = filtered.sortedWith(comparator).drop(spec.offset).take(spec.limit)
                MediaStoreEntriesPagingSource.PageQueryResult(page, page.size)
            }

        val pdfDesc = MediaStoreEntriesPagingSource(
            context = ContextWrapper(null),
            target = MediaStorePagingTarget.Category(FileManagerCategory.DOCUMENTS, docFilter = "PDF"),
            sortOption = FileSortOption.DATE_DESC,
            pageQueryOverride = queryOverride
        )
        val descPage = pdfDesc.load(PagingSource.LoadParams.Refresh(null, 30, false)) as PagingSource.LoadResult.Page
        assertEquals(7, descPage.data.size)
        assertEquals("delta.pdf", descPage.data.first().name)
        assertEquals(listOf(0L, 0L), descPage.data.takeLast(2).map { it.dateModified })

        val pdfName = MediaStoreEntriesPagingSource(
            context = ContextWrapper(null),
            target = MediaStorePagingTarget.Category(FileManagerCategory.DOCUMENTS, docFilter = "PDF"),
            sortOption = FileSortOption.NAME_ASC,
            pageQueryOverride = queryOverride
        )
        val namePage = pdfName.load(PagingSource.LoadParams.Refresh(null, 30, false)) as PagingSource.LoadResult.Page
        assertEquals(
            listOf("alpha.pdf", "Beta.pdf", "delta.pdf", "gamma.pdf", "tie_1.pdf", "zero_a.pdf", "zero_b.pdf"),
            namePage.data.map { it.name }
        )

        val (pdfSel, pdfArgs) = MediaStoreQueryBuilder.buildExtensionAndMimeSelection(
            MediaStoreEntriesPagingSource.documentFilterSpecs("PDF").first,
            MediaStoreEntriesPagingSource.documentFilterSpecs("PDF").second
        )
        assertNotNull(pdfSel)
        assertTrue(pdfArgs.contains("application/pdf"))
    }

    @Test
    fun trashTimeToDeletion_remainsFunctionalAndDeterministic() {
        val soon = tempFolder.newFile("soon.txt").apply { writeText("1"); setLastModified(9_000L) }
        val mid = tempFolder.newFile("mid.txt").apply { writeText("2"); setLastModified(1_000L) }
        val later = tempFolder.newFile("later.txt").apply { writeText("3"); setLastModified(5_000L) }

        val entries = listOf(
            FileManagerRepository.TrashItemEntry(later, "/later.txt", trashedAtMs = 300_000L),
            FileManagerRepository.TrashItemEntry(soon, "/soon.txt", trashedAtMs = 100_000L),
            FileManagerRepository.TrashItemEntry(mid, "/mid.txt", trashedAtMs = 200_000L)
        )
        assertEquals(
            listOf("soon.txt", "mid.txt", "later.txt"),
            FileManagerRepository.sortTrashEntries(entries, TrashSortOption.TIME_TO_DELETION).map { it.file.name }
        )
    }
}
