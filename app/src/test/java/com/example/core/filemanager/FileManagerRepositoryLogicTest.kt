package com.example.core.filemanager

import com.example.ui.filemanager.DeviceStorageStats
import com.example.ui.filemanager.FileSortOption
import com.example.ui.filemanager.MediaEntry
import com.example.ui.filemanager.SearchTypeFilter
import com.example.ui.filemanager.StorageBreakdown
import com.example.ui.filemanager.formatMediaDuration
import com.example.ui.filemanager.formatStorageGb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class FileManagerRepositoryLogicTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun sortFileList_keepsDirectoriesFirstAndAppliesRequestedSort() {
        val dirZ = tempFolder.newFolder("z_folder")
        val dirA = tempFolder.newFolder("a_folder")
        val fileSmall = tempFolder.newFile("b_small.txt").apply {
            writeText("hi")
            setLastModified(1_000L)
        }
        val fileLarge = tempFolder.newFile("a_large.pdf").apply {
            writeText("larger payload content for sorting")
            setLastModified(5_000L)
        }

        val byName = FileManagerRepository.sortFileList(
            listOf(fileSmall, dirZ, fileLarge, dirA),
            FileSortOption.NAME_ASC
        )
        assertEquals(listOf("a_folder", "z_folder", "a_large.pdf", "b_small.txt"), byName.map { it.name })

        val bySize = FileManagerRepository.sortFileList(
            listOf(fileSmall, dirZ, fileLarge, dirA),
            FileSortOption.SIZE_DESC
        )
        assertTrue(bySize[0].isDirectory && bySize[1].isDirectory)
        assertEquals("a_large.pdf", bySize[2].name)
        assertEquals("b_small.txt", bySize[3].name)

        val byDate = FileManagerRepository.sortFileList(
            listOf(fileSmall, fileLarge),
            FileSortOption.DATE_DESC
        )
        assertEquals(listOf("a_large.pdf", "b_small.txt"), byDate.map { it.name })
    }

    @Test
    fun groupPhotosIntoAlbums_groupsByFolderAndOrdersNewestAlbumFirst() {
        val photos = listOf(
            MediaEntry(
                id = 1L,
                name = "img1.jpg",
                path = "/storage/emulated/0/DCIM/Camera/img1.jpg",
                contentUri = "content://media/1",
                size = 2000L,
                dateModified = 1_000L,
                albumName = "Camera",
                folderPath = "/storage/emulated/0/DCIM/Camera"
            ),
            MediaEntry(
                id = 2L,
                name = "img2.jpg",
                path = "/storage/emulated/0/DCIM/Camera/img2.jpg",
                contentUri = "content://media/2",
                size = 3000L,
                dateModified = 2_000L,
                albumName = "Camera",
                folderPath = "/storage/emulated/0/DCIM/Camera"
            ),
            MediaEntry(
                id = 3L,
                name = "shot.png",
                path = "/storage/emulated/0/Pictures/Screenshots/shot.png",
                contentUri = "content://media/3",
                size = 1500L,
                dateModified = 9_000L,
                albumName = "Screenshots",
                folderPath = "/storage/emulated/0/Pictures/Screenshots"
            )
        )

        val albums = FileManagerRepository.groupPhotosIntoAlbums(photos)
        assertEquals(2, albums.size)
        assertEquals("Screenshots", albums[0].name)
        assertEquals(1, albums[0].count)
        assertEquals("Camera", albums[1].name)
        assertEquals(2, albums[1].count)
        // Newest photo in Camera becomes its cover
        assertEquals("content://media/2", albums[1].coverUri)
    }

    @Test
    fun storageStatsAndFormatters_computeFractionAndLabelsAccurately() {
        val stats = DeviceStorageStats(
            totalBytes = 64_000_000_000L,
            freeBytes = 6_000_000_000L,
            usedBytes = 58_000_000_000L
        )
        assertEquals(0.90625f, stats.usedFraction, 0.001f)
        assertEquals("58.0 GB", formatStorageGb(stats.usedBytes))
        assertEquals("6.0 GB", formatStorageGb(stats.freeBytes))
        assertEquals("0:05", formatMediaDuration(5_000L))
        assertEquals("1:02:03", formatMediaDuration(3_723_000L))

        val breakdown = StorageBreakdown(
            photosBytes = 2_000_000_000L,
            videosBytes = 4_000_000_000L,
            audioBytes = 500_000_000L,
            docsAndOtherBytes = 1_500_000_000L,
            safeBytes = 250_000_000L
        )
        assertEquals("2.0 GB", formatStorageGb(breakdown.photosBytes))
        assertEquals("500 MB", formatStorageGb(breakdown.audioBytes))
        assertEquals("250 MB", formatStorageGb(breakdown.safeBytes))
    }

    @Test
    fun matchesSearchType_filtersFilesAndFoldersAccurately() {
        val dir = tempFolder.newFolder("projects")
        val pdf = tempFolder.newFile("report.pdf")
        val jpg = tempFolder.newFile("cover.jpg")
        val mp4 = tempFolder.newFile("clip.mp4")
        val mp3 = tempFolder.newFile("track.mp3")
        val apk = tempFolder.newFile("app.apk")
        val zip = tempFolder.newFile("backup.zip")

        assertTrue(FileManagerRepository.matchesSearchType(dir, SearchTypeFilter.FOLDERS))
        assertFalse(FileManagerRepository.matchesSearchType(pdf, SearchTypeFilter.FOLDERS))

        assertTrue(FileManagerRepository.matchesSearchType(pdf, SearchTypeFilter.DOCUMENTS))
        assertTrue(FileManagerRepository.matchesSearchType(jpg, SearchTypeFilter.IMAGES))
        assertTrue(FileManagerRepository.matchesSearchType(mp4, SearchTypeFilter.VIDEOS))
        assertTrue(FileManagerRepository.matchesSearchType(mp3, SearchTypeFilter.AUDIO))
        assertTrue(FileManagerRepository.matchesSearchType(apk, SearchTypeFilter.APKS))
        assertTrue(FileManagerRepository.matchesSearchType(zip, SearchTypeFilter.ARCHIVES))
        assertFalse(FileManagerRepository.matchesSearchType(jpg, SearchTypeFilter.DOCUMENTS))
    }
}
