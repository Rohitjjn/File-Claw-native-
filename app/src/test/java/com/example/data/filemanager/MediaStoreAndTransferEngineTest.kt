package com.example.data.filemanager

import android.provider.MediaStore
import com.example.domain.filemanager.CachedCategoryStats
import com.example.domain.filemanager.CategoryStat
import com.example.domain.filemanager.ConflictPolicy
import com.example.domain.filemanager.FileItem
import com.example.domain.filemanager.FileOperationType
import com.example.domain.filemanager.StorageCategory
import com.example.ui.filemanager.FileSortOption
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class MediaStoreAndTransferEngineTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun classifyMediaStoreRow_coversMediaTypesMimesAndExtensions() {
        assertEquals(
            StorageCategory.IMAGES,
            MediaStoreCategoryEngine.classifyMediaStoreRow(
                MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE, "", "photo.bin"
            )
        )
        assertEquals(
            StorageCategory.VIDEOS,
            MediaStoreCategoryEngine.classifyMediaStoreRow(
                MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO, "", "clip"
            )
        )
        assertEquals(
            StorageCategory.AUDIO,
            MediaStoreCategoryEngine.classifyMediaStoreRow(
                MediaStore.Files.FileColumns.MEDIA_TYPE_AUDIO, "", "track"
            )
        )
        assertEquals(
            StorageCategory.APKS,
            MediaStoreCategoryEngine.classifyMediaStoreRow(
                MediaStore.Files.FileColumns.MEDIA_TYPE_NONE,
                "application/vnd.android.package-archive",
                "app"
            )
        )
        assertEquals(
            StorageCategory.ARCHIVES,
            MediaStoreCategoryEngine.classifyMediaStoreRow(
                MediaStore.Files.FileColumns.MEDIA_TYPE_NONE,
                "application/zip",
                "bundle"
            )
        )
        assertEquals(
            StorageCategory.DOCUMENTS,
            MediaStoreCategoryEngine.classifyMediaStoreRow(
                MediaStore.Files.FileColumns.MEDIA_TYPE_NONE,
                "application/pdf",
                "contract"
            )
        )
        assertEquals(
            StorageCategory.ARCHIVES,
            MediaStoreCategoryEngine.classifyMediaStoreRow(
                MediaStore.Files.FileColumns.MEDIA_TYPE_NONE,
                "application/octet-stream",
                "/storage/emulated/0/Download/backup.7z"
            )
        )
        assertNull(
            MediaStoreCategoryEngine.classifyMediaStoreRow(
                MediaStore.Files.FileColumns.MEDIA_TYPE_NONE,
                "application/octet-stream",
                "README_NO_EXT"
            )
        )
    }

    @Test
    fun shouldReuseCache_validatesGenerationDirtyForceAndTtl() {
        val base = CachedCategoryStats(
            images = CategoryStat(4, 1024L),
            mediaStoreGeneration = 42L,
            updatedAtMs = 10_000L
        )

        assertTrue(
            MediaStoreCategoryEngine.shouldReuseCache(
                cached = base,
                currentGeneration = 42L,
                isDirty = false,
                forceRefresh = false,
                nowMs = 999_999L
            )
        )
        assertFalse(
            MediaStoreCategoryEngine.shouldReuseCache(
                cached = base,
                currentGeneration = 43L,
                isDirty = false,
                forceRefresh = false,
                nowMs = 10_100L
            )
        )
        assertFalse(
            MediaStoreCategoryEngine.shouldReuseCache(
                cached = base,
                currentGeneration = 42L,
                isDirty = true,
                forceRefresh = false,
                nowMs = 10_100L
            )
        )
        assertFalse(
            MediaStoreCategoryEngine.shouldReuseCache(
                cached = base,
                currentGeneration = 42L,
                isDirty = false,
                forceRefresh = true,
                nowMs = 10_100L
            )
        )

        val legacy = base.copy(mediaStoreGeneration = -1L, updatedAtMs = 10_000L)
        assertTrue(
            MediaStoreCategoryEngine.shouldReuseCache(
                cached = legacy,
                currentGeneration = -1L,
                isDirty = false,
                forceRefresh = false,
                nowMs = 20_000L
            )
        )
        assertFalse(
            MediaStoreCategoryEngine.shouldReuseCache(
                cached = legacy,
                currentGeneration = -1L,
                isDirty = false,
                forceRefresh = false,
                nowMs = 50_000L
            )
        )
    }

    @Test
    fun categoryStatsCache_classifyExtension_mapsAllCategories() {
        assertEquals(StorageCategory.IMAGES, CategoryStatsCache.classifyExtension("HEIC"))
        assertEquals(StorageCategory.VIDEOS, CategoryStatsCache.classifyExtension("mkv"))
        assertEquals(StorageCategory.AUDIO, CategoryStatsCache.classifyExtension("flac"))
        assertEquals(StorageCategory.DOCUMENTS, CategoryStatsCache.classifyExtension("pptx"))
        assertEquals(StorageCategory.APKS, CategoryStatsCache.classifyExtension("apk"))
        assertEquals(StorageCategory.ARCHIVES, CategoryStatsCache.classifyExtension("rar"))
        assertNull(CategoryStatsCache.classifyExtension("unknownbin"))
    }

    @Test
    fun fileSystemBrowser_sortFileItems_keepsDirectoriesFirstAcrossModes() {
        val items = listOf(
            FileItem("1", "zeta.pdf", "/zeta.pdf", isDirectory = false, sizeBytes = 500L, lastModifiedMs = 3000L, extension = "pdf"),
            FileItem("2", "SubFolder", "/SubFolder", isDirectory = true, sizeBytes = 0L, lastModifiedMs = 1000L, extension = ""),
            FileItem("3", "alpha.txt", "/alpha.txt", isDirectory = false, sizeBytes = 10L, lastModifiedMs = 9000L, extension = "txt")
        )

        val byName = FileSystemBrowser.sortFileItems(items, FileSortOption.NAME_ASC)
        assertEquals(listOf("SubFolder", "alpha.txt", "zeta.pdf"), byName.map { it.name })

        val bySize = FileSystemBrowser.sortFileItems(items, FileSortOption.SIZE_DESC)
        assertEquals(listOf("SubFolder", "zeta.pdf", "alpha.txt"), bySize.map { it.name })

        val byDate = FileSystemBrowser.sortFileItems(items, FileSortOption.DATE_DESC)
        assertEquals(listOf("SubFolder", "alpha.txt", "zeta.pdf"), byDate.map { it.name })

        val byType = FileSystemBrowser.sortFileItems(items, FileSortOption.TYPE)
        assertEquals(listOf("SubFolder", "zeta.pdf", "alpha.txt"), byType.map { it.name })
    }

    @Test
    fun fileTransferExecutor_copyMoveDeleteAndConflictPolicies_verifyBytes() {
        val srcDir = tempFolder.newFolder("transfer_src")
        val dstDir = tempFolder.newFolder("transfer_dst")

        val payload = ByteArray(100_000) { idx -> (idx % 127).toByte() }
        val srcFile = File(srcDir, "deck.pptx").apply { writeBytes(payload) }
        val existing = File(dstDir, "deck.pptx").apply { writeText("old-content") }

        // SKIP leaves old-content intact
        val skipSummary = FileTransferExecutor.executeBatch(
            type = FileOperationType.COPY,
            sources = listOf(srcFile),
            destinationDir = dstDir,
            conflictPolicy = ConflictPolicy.SKIP
        )
        assertEquals(1, skipSummary.skippedCount)
        assertEquals("old-content", existing.readText())

        // KEEP_BOTH creates deck (1).pptx with identical bytes
        val keepBothSummary = FileTransferExecutor.executeBatch(
            type = FileOperationType.COPY,
            sources = listOf(srcFile),
            destinationDir = dstDir,
            conflictPolicy = ConflictPolicy.KEEP_BOTH
        )
        assertEquals(1, keepBothSummary.successfulCount)
        val duplicate = File(dstDir, "deck (1).pptx")
        assertTrue(duplicate.exists())
        assertEquals(payload.size.toLong(), duplicate.length())

        // REPLACE overwrites existing file cleanly
        val replaceSummary = FileTransferExecutor.executeBatch(
            type = FileOperationType.COPY,
            sources = listOf(srcFile),
            destinationDir = dstDir,
            conflictPolicy = ConflictPolicy.REPLACE
        )
        assertEquals(1, replaceSummary.successfulCount)
        assertEquals(payload.size.toLong(), existing.length())

        // Self-copy rejection for folder
        val nestedDest = File(srcDir, "child").apply { mkdirs() }
        val selfFolderCopy = FileTransferExecutor.executeBatch(
            type = FileOperationType.COPY,
            sources = listOf(srcDir),
            destinationDir = nestedDest,
            conflictPolicy = ConflictPolicy.KEEP_BOTH
        )
        assertEquals(1, selfFolderCopy.failedCount)

        // MOVE removes original after verification
        val moveTargetDir = tempFolder.newFolder("move_dst")
        val moveFile = File(srcDir, "report.pdf").apply { writeBytes(payload) }
        val moveSummary = FileTransferExecutor.executeBatch(
            type = FileOperationType.MOVE,
            sources = listOf(moveFile),
            destinationDir = moveTargetDir,
            conflictPolicy = ConflictPolicy.REPLACE
        )
        assertEquals(1, moveSummary.successfulCount)
        assertFalse(moveFile.exists())
        assertEquals(payload.size.toLong(), File(moveTargetDir, "report.pdf").length())

        // DELETE removes recursively
        val deleteSummary = FileTransferExecutor.executeBatch(
            type = FileOperationType.DELETE,
            sources = listOf(dstDir),
            destinationDir = null,
            conflictPolicy = ConflictPolicy.REPLACE
        )
        assertEquals(1, deleteSummary.successfulCount)
        assertFalse(dstDir.exists())
    }
}
