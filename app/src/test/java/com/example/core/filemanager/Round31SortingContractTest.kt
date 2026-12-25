package com.example.core.filemanager

import com.example.domain.filemanager.FileItem
import com.example.ui.filemanager.FileManagerCategory
import com.example.ui.filemanager.FileSortOption
import com.example.ui.filemanager.FolderBrowserSortPolicy
import com.example.ui.filemanager.PhotoAlbum
import com.example.ui.filemanager.PhotoAlbumOrderPolicy
import com.example.ui.filemanager.TrashSortOption
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Round31SortingContractTest {

    @Test
    fun sortingContractTable_matchesEveryScreenExactly() {
        // Album detail: Date ↓ (default), [Date ↓, Date ↑]
        assertEquals(FileSortOption.DATE_DESC, FileSortPolicy.normalizeAlbumSortOption(FileSortOption.NAME_ASC))
        assertEquals(listOf(FileSortOption.DATE_DESC, FileSortOption.DATE_ASC), FileSortPolicy.allowedSortOptionsForAlbum())

        // Videos, Audio, Documents, APKs, Archives: Date ↓ (default), [Date ↓, Date ↑, Name A–Z]
        for (cat in FileManagerCategory.entries) {
            assertEquals(FileSortOption.DATE_DESC, FileSortPolicy.defaultSortForCategory(cat))
        }
        assertEquals(
            listOf(FileSortOption.DATE_DESC, FileSortOption.DATE_ASC, FileSortOption.NAME_ASC),
            FileSortPolicy.allowedSortOptionsForCategory()
        )

        // System Apps: Name A–Z only
        assertEquals(FileSortOption.NAME_ASC, FileSortPolicy.defaultSortForSystemApps())
        assertEquals(listOf(FileSortOption.NAME_ASC), FileSortPolicy.allowedSortOptionsForSystemApps())
        assertEquals(FileSortOption.NAME_ASC, FileSortPolicy.normalizeSystemAppsSortOption(FileSortOption.DATE_DESC))
        assertEquals(FileSortOption.NAME_ASC, FileSortPolicy.normalizeSystemAppsSortOption(FileSortOption.SIZE_DESC))

        // Trash: Date ↓ (default), [Date ↓, Date ↑, Name A–Z, Time to deletion]
        assertEquals(TrashSortOption.DATE_DESC, FileSortPolicy.defaultSortForTrash())
        assertEquals(
            listOf(
                TrashSortOption.DATE_DESC,
                TrashSortOption.DATE_ASC,
                TrashSortOption.NAME_ASC,
                TrashSortOption.TIME_TO_DELETION
            ),
            FileSortPolicy.allowedSortOptionsForTrash()
        )

        // Internal Storage root: Name A–Z default; Subfolders: FILENAME_MIXED (↓filename) default
        assertEquals(FileSortOption.NAME_ASC, FileSortPolicy.defaultSortForInternalStorageRoot())
        assertEquals(FileSortOption.FILENAME_MIXED, FileSortPolicy.defaultSortForSubfolder())
        assertEquals(FileSortOption.NAME_ASC, FolderBrowserSortPolicy.resolveDefaultFolderSort(isRootStorage = true))
        assertEquals(FileSortOption.FILENAME_MIXED, FolderBrowserSortPolicy.resolveDefaultFolderSort(isRootStorage = false))
        assertEquals(
            listOf(FileSortOption.FILENAME_MIXED, FileSortOption.NAME_ASC, FileSortOption.DATE_DESC, FileSortOption.DATE_ASC),
            FileSortPolicy.allowedSortOptionsForFolders()
        )
        assertEquals(FileSortOption.FILENAME_MIXED, FileSortPolicy.normalizeFolderSortOption(FileSortOption.FILENAME_MIXED))
        assertEquals(FileSortOption.NAME_ASC, FileSortPolicy.normalizeFolderSortOption(FileSortOption.SIZE_DESC))
        assertEquals(FileSortOption.NAME_ASC, FileSortPolicy.normalizeFolderSortOption(FileSortOption.TYPE))
        assertEquals(31, FileSortPolicy.SORT_PREFS_SCHEMA_VERSION)
        assertEquals("↓filename", FileSortOption.FILENAME_MIXED.label)
        assertFalse(FileSortPolicy.allowedSortOptionsForCategory().contains(FileSortOption.SIZE_DESC))
        assertFalse(FileSortPolicy.allowedSortOptionsForCategory().contains(FileSortOption.TYPE))
    }

    @Test
    fun filenameMixedComparator_keepsFoldersAlphabeticalAndFilesNewestFirst() {
        val items = listOf(
            FileItem(id = "1", name = "old.txt", path = "/s/old.txt", isDirectory = false, sizeBytes = 10L, lastModifiedMs = 1_000L, extension = "txt"),
            FileItem(id = "2", name = "Zeta", path = "/s/Zeta", isDirectory = true, sizeBytes = 0L, lastModifiedMs = 9_000L, extension = ""),
            FileItem(id = "3", name = "new.txt", path = "/s/new.txt", isDirectory = false, sizeBytes = 10L, lastModifiedMs = 5_000L, extension = "txt"),
            FileItem(id = "4", name = "Alpha", path = "/s/Alpha", isDirectory = true, sizeBytes = 0L, lastModifiedMs = 1_000L, extension = "")
        )
        assertEquals(
            listOf("Alpha", "Zeta", "new.txt", "old.txt"),
            FileSortPolicy.sortFileItems(items, FileSortOption.FILENAME_MIXED).map { it.name }
        )
    }

    @Test
    fun photoAlbumOrderPolicy_sortsMostOpenedFirstThenBreaksTiesAndFallsBackToCommonOrder() {
        val camera = PhotoAlbum("b1", "Camera", "/DCIM/Camera", "", null, count = 50, latestModified = 100L)
        val screenshots = PhotoAlbum("b2", "Screenshots", "/Pictures/Screenshots", "", null, count = 20, latestModified = 200L)
        val memes = PhotoAlbum("b3", "Memes", "/Pictures/Memes", "", null, count = 5, latestModified = 50L)
        val trips = PhotoAlbum("", "Trips", "/Pictures/Trips", "", null, count = 12, latestModified = 300L)

        // Empty counts falls back to static priority order
        assertEquals(
            listOf("Camera", "Screenshots", "Trips", "Memes"),
            PhotoAlbumOrderPolicy.sortMostOpenedFirst(listOf(memes, trips, screenshots, camera), emptyMap()).map { it.name }
        )

        // Open counts elevate opened albums first, breaking ties with priorityRank
        val counts = mapOf(
            "b3" to 5,
            "/Pictures/Trips" to 5,
            "b2" to 2
        )
        assertEquals(
            listOf("Trips", "Memes", "Screenshots", "Camera"),
            PhotoAlbumOrderPolicy.sortMostOpenedFirst(listOf(camera, screenshots, memes, trips), counts).map { it.name }
        )
        assertTrue(PhotoAlbumOrderPolicy.albumCountKey(trips) == "/Pictures/Trips")
        assertTrue(PhotoAlbumOrderPolicy.albumCountKey(camera) == "b1")
    }
}
