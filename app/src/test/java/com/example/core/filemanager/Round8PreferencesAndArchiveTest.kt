package com.example.core.filemanager

import com.example.data.filemanager.ArchiveCompressor
import com.example.data.filemanager.ArchiveNotificationDestinations
import com.example.domain.filemanager.FileOperationType
import com.example.ui.filemanager.FileManagerCategory
import com.example.ui.filemanager.FileSortOption
import com.example.ui.filemanager.TrashSortOption
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipFile

class Round8PreferencesAndArchiveTest {

    @Rule
    @JvmField
    val tempFolder = TemporaryFolder()

    @Test
    fun `internal storage keeps NAME_ASC default while categories default to DATE_DESC and photos grid`() {
        assertEquals(FileSortOption.NAME_ASC, FileManagerRepository.resolveSortOption(null))
        assertEquals(FileSortOption.DATE_DESC, FileManagerRepository.resolveCategorySortOption(null))
        assertEquals("Date modified", FileSortOption.DATE_DESC.label)

        assertTrue(FileManagerRepository.defaultCategoryIsGrid(FileManagerCategory.PHOTOS))
        assertFalse(FileManagerRepository.defaultCategoryIsGrid(FileManagerCategory.VIDEOS))
        assertFalse(FileManagerRepository.defaultCategoryIsGrid(FileManagerCategory.AUDIO))
        assertFalse(FileManagerRepository.defaultCategoryIsGrid(FileManagerCategory.DOCUMENTS))
        assertFalse(FileManagerRepository.defaultCategoryIsGrid(FileManagerCategory.APKS))
        assertFalse(FileManagerRepository.defaultCategoryIsGrid(FileManagerCategory.ARCHIVES))
    }

    @Test
    fun `trash default sort is TIME_TO_DELETION ordered by fewest remaining days first`() {
        assertEquals(TrashSortOption.TIME_TO_DELETION, FileManagerRepository.resolveTrashSortOption(null))
        assertEquals("Time to deletion", TrashSortOption.TIME_TO_DELETION.label)

        val alpha = tempFolder.newFile("alpha.txt").apply {
            writeText("a")
            setLastModified(3_000L)
        }
        val beta = tempFolder.newFile("beta.txt").apply {
            writeText("bbbbbbbbbb")
            setLastModified(1_000L)
        }
        val gamma = tempFolder.newFile("gamma.txt").apply {
            writeText("cccc")
            setLastModified(5_000L)
        }

        val entries = listOf(
            FileManagerRepository.TrashItemEntry(file = alpha, originalPath = "/a", trashedAtMs = 300_000L),
            FileManagerRepository.TrashItemEntry(file = beta, originalPath = "/b", trashedAtMs = 100_000L),
            FileManagerRepository.TrashItemEntry(file = gamma, originalPath = "/c", trashedAtMs = 200_000L)
        )

        val byExpiry = FileManagerRepository.sortTrashEntries(entries, TrashSortOption.TIME_TO_DELETION)
        assertEquals(listOf("beta.txt", "gamma.txt", "alpha.txt"), byExpiry.map { it.file.name })

        val byModified = FileManagerRepository.sortTrashEntries(entries, TrashSortOption.DATE_DESC)
        assertEquals(listOf("gamma.txt", "alpha.txt", "beta.txt"), byModified.map { it.file.name })

        val bySize = FileManagerRepository.sortTrashEntries(entries, TrashSortOption.SIZE_DESC)
        assertEquals(listOf("beta.txt", "gamma.txt", "alpha.txt"), bySize.map { it.file.name })

        val byName = FileManagerRepository.sortTrashEntries(entries, TrashSortOption.NAME_ASC)
        assertEquals(listOf("alpha.txt", "beta.txt", "gamma.txt"), byName.map { it.file.name })
    }

    @Test
    fun `archive compressor packs nested folders with byte progress and unique collision names`() {
        val srcDir = tempFolder.newFolder("docs")
        val nested = File(srcDir, "sub").apply { mkdirs() }
        val file1 = File(srcDir, "notes.txt").apply { writeText("hello ".repeat(500)) }
        val file2 = File(nested, "spec.md").apply { writeText("world ".repeat(500)) }
        val destDir = tempFolder.newFolder("out")

        val progressEvents = mutableListOf<Long>()
        val result1 = ArchiveCompressor.compressToZip(
            sources = listOf(srcDir),
            destinationDir = destDir,
            onByteProgress = { bytes, _, _, _, _ -> progressEvents.add(bytes) }
        )

        assertTrue(result1.archiveFile.exists())
        assertEquals("docs.zip", result1.archiveFile.name)
        assertEquals(2, result1.packedEntryCount)
        assertTrue(result1.totalBytesProcessed > 0L)
        assertTrue(progressEvents.isNotEmpty())
        assertEquals(file1.length() + file2.length(), result1.totalBytesProcessed)

        ZipFile(result1.archiveFile).use { zip ->
            assertTrue(zip.getEntry("docs/notes.txt") != null)
            assertTrue(zip.getEntry("docs/sub/spec.md") != null)
        }

        val result2 = ArchiveCompressor.compressToZip(
            sources = listOf(srcDir),
            destinationDir = destDir
        )
        assertEquals("docs (1).zip", result2.archiveFile.name)
    }

    @Test
    fun `archive compressor deletes partial zip file when cancelled`() {
        val bigFile = tempFolder.newFile("large.bin").apply {
            writeBytes(ByteArray(256 * 1024) { 7 })
        }
        val destDir = tempFolder.newFolder("cancelled_out")

        var callbacks = 0
        var cancelled = false
        var threwInterrupt = false
        try {
            ArchiveCompressor.compressToZip(
                sources = listOf(bigFile),
                destinationDir = destDir,
                isCancelled = { cancelled },
                onByteProgress = { _, _, _, _, _ ->
                    callbacks++
                    if (callbacks >= 1) {
                        cancelled = true
                    }
                }
            )
        } catch (_: InterruptedException) {
            threwInterrupt = true
        }

        assertTrue(threwInterrupt)
        assertEquals(emptyList<File>(), destDir.listFiles()?.toList().orEmpty())
    }

    @Test
    fun `notification destination resolves extracted folder for EXTRACT and parent folder for COMPRESS`() {
        val parent = tempFolder.newFolder("Downloads")
        val extracted = File(parent, "MyArchive").apply { mkdirs() }

        assertEquals(
            extracted,
            ArchiveNotificationDestinations.resolveCompletionFolder(
                opType = FileOperationType.EXTRACT,
                extractedDestDir = extracted,
                destinationParentDir = parent
            )
        )
        assertEquals(
            parent,
            ArchiveNotificationDestinations.resolveCompletionFolder(
                opType = FileOperationType.COMPRESS,
                extractedDestDir = null,
                destinationParentDir = parent
            )
        )
    }
}
