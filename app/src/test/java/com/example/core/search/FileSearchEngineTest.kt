package com.example.core.search

import com.example.data.filemanager.StorageVolumeInfo
import com.example.ui.filemanager.SearchDateRange
import com.example.ui.filemanager.SearchFilters
import com.example.ui.filemanager.SearchLocationScope
import com.example.ui.filemanager.SearchSizeRange
import com.example.ui.filemanager.SearchSortOption
import com.example.ui.filemanager.SearchTypeFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class FileSearchEngineTest {

    @Test
    fun `tokenizeQuery splits whitespace and distinguishes extension tokens`() {
        val tokens = FileSearchEngine.tokenizeQuery("  budget   .PDF  q4  ")
        assertEquals(3, tokens.size)
        assertEquals(FileSearchEngine.QueryToken.Text("budget", "budget"), tokens[0])
        assertEquals(FileSearchEngine.QueryToken.Extension("pdf", ".PDF"), tokens[1])
        assertEquals(FileSearchEngine.QueryToken.Text("q4", "q4"), tokens[2])
    }

    @Test
    fun `escapeSqlLike escapes percent underscore and backslash`() {
        assertEquals("100\\%\\_real\\\\file", FileSearchEngine.escapeSqlLike("100%_real\\file"))
    }

    @Test
    fun `buildMediaStoreQuerySpec pushes extension date size location without SQL LIMIT`() {
        val filters = SearchFilters(
            type = SearchTypeFilter.DOCUMENTS,
            dateRange = SearchDateRange.LAST_7_DAYS,
            sizeRange = SearchSizeRange.FROM_1_TO_10_MB,
            locationScope = SearchLocationScope.DOWNLOADS,
            locationPath = "/storage/emulated/0/Download",
            locationLabel = "Downloads",
            includeHidden = false,
            sort = SearchSortOption.DATE_DESC
        )
        val spec = FileSearchEngine.buildMediaStoreQuerySpec(
            query = "100%_tax .pdf",
            filters = filters,
            nowMs = 1_700_000_000_000L
        )
        val sel = spec.selection.orEmpty()
        assertTrue(sel.contains("ESCAPE '\\'"))
        assertTrue(spec.selectionArgs!!.any { it == "%100\\%\\_tax%" })
        assertTrue(spec.selectionArgs!!.any { it == "%.pdf" })
        assertTrue(spec.selectionArgs!!.any { it == "/storage/emulated/0/Download/%" })
        assertFalse(spec.sortOrder.contains("LIMIT", ignoreCase = true))
        assertTrue(spec.sortOrder.contains("DESC"))
    }

    @Test
    fun `matchesCandidate enforces multi-word AND semantics across name and parent folder`() {
        val tokens = FileSearchEngine.tokenizeQuery("budget report .pdf")
        val matchingFile = FileSearchEngine.SearchCandidate(
            file = File("/storage/emulated/0/Download/2026 Budget/Annual Report.pdf"),
            name = "Annual Report.pdf",
            parentName = "2026 Budget",
            path = "/storage/emulated/0/Download/2026 Budget/Annual Report.pdf",
            sizeBytes = 250_000L,
            lastModifiedMs = 1_700_000_000_000L,
            isDirectory = false,
            isHidden = false
        )
        val missingToken = matchingFile.copy(
            parentName = "Invoices",
            name = "Annual Report.pdf"
        )
        assertTrue(FileSearchEngine.matchesCandidate(matchingFile, tokens, SearchFilters(), 1_700_000_000_000L))
        assertFalse(FileSearchEngine.matchesCandidate(missingToken, tokens, SearchFilters(), 1_700_000_000_000L))
    }

    @Test
    fun `findTokenHighlightRanges merges overlapping ranges for multiple tokens`() {
        val merged = FileSearchEngine.findTokenHighlightRanges("report port .pdf", "Quarterly_Report.pdf")
        assertEquals(1, merged.size)
        assertEquals(10, merged.first().start)
        assertEquals(20, merged.first().end)

        val separate = FileSearchEngine.findTokenHighlightRanges("quarterly .pdf", "Quarterly_Report.pdf")
        assertEquals(2, separate.size)
        assertEquals(0, separate[0].start)
        assertEquals(9, separate[0].end)
        assertEquals(16, separate[1].start)
        assertEquals(20, separate[1].end)
    }

    @Test
    fun `formatReadableBreadcrumb shortens deep internal and external volume paths`() {
        val sdVol = StorageVolumeInfo(
            id = "SD123",
            label = "SD Card",
            rootPath = "/storage/1234-5678",
            isPrimary = false,
            isRemovable = true,
            isMounted = true
        )
        val internalFile = File("/storage/emulated/0/Download/Work/Q4/Reports/summary.pdf")
        assertEquals(
            "Internal storage › … › Q4 › Reports",
            FileSearchEngine.formatReadableBreadcrumb(internalFile, "/storage/emulated/0", listOf(sdVol))
        )
        val sdFile = File("/storage/1234-5678/Music/album.mp3")
        assertEquals(
            "SD Card › Music",
            FileSearchEngine.formatReadableBreadcrumb(sdFile, "/storage/emulated/0", listOf(sdVol))
        )
    }

    @Test
    fun `slicePage paginates 100 items per page without a 150-item cap`() {
        val files = (1..250).map { File("/storage/emulated/0/Download/item_$it.txt") }
        val page1 = FileSearchEngine.slicePage(files, pagesLoaded = 1)
        assertEquals(100, page1.visibleFiles.size)
        assertEquals(250, page1.totalMatchedCount)
        assertTrue(page1.hasMore)

        val page2 = FileSearchEngine.slicePage(files, pagesLoaded = 2)
        assertEquals(200, page2.visibleFiles.size)
        assertTrue(page2.hasMore)

        val page3 = FileSearchEngine.slicePage(files, pagesLoaded = 3)
        assertEquals(250, page3.visibleFiles.size)
        assertFalse(page3.hasMore)
    }

    @Test
    fun `SearchFilters JSON serialization round-trips all fields`() {
        val original = SearchFilters(
            type = SearchTypeFilter.ARCHIVES,
            dateRange = SearchDateRange.CUSTOM,
            customDateFromMs = 1_690_000_000_000L,
            customDateToMs = 1_700_000_000_000L,
            sizeRange = SearchSizeRange.CUSTOM,
            customMinSizeBytes = 2L * 1024L * 1024L,
            customMaxSizeBytes = 50L * 1024L * 1024L,
            locationScope = SearchLocationScope.CUSTOM_FOLDER,
            locationPath = "/storage/emulated/0/Work \"2026\"",
            locationLabel = "Work \"2026\"",
            includeHidden = true,
            sort = SearchSortOption.SIZE_DESC
        )
        val restored = SearchFilters.fromJsonString(original.toJsonString())
        assertEquals(original, restored)
    }
}
