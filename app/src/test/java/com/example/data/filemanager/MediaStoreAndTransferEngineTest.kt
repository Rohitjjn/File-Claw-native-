package com.example.data.filemanager

import android.provider.MediaStore
import com.example.domain.filemanager.CachedCategoryStats
import com.example.domain.filemanager.CategoryStat
import com.example.domain.filemanager.ConflictPolicy
import com.example.domain.filemanager.FileItem
import com.example.domain.filemanager.FileOperationProgress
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
import java.util.concurrent.atomic.AtomicBoolean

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

    @Test
    fun fileTransferExecutor_spaceCheck_skipsLargeCopyAndCrossVolumeMoveWithClearError() {
        val srcDir = tempFolder.newFolder("space_src")
        val dstDir = tempFolder.newFolder("space_dst")

        val largeFolder = File(srcDir, "heavy_folder").apply { mkdirs() }
        File(largeFolder, "chunk_a.bin").writeBytes(ByteArray(3_000) { 1 })
        File(File(largeFolder, "sub").apply { mkdirs() }, "chunk_b.bin").writeBytes(ByteArray(3_000) { 2 })
        val smallFile = File(srcDir, "small.txt").apply { writeBytes(ByteArray(512) { 3 }) }

        // 1. COPY with 1,000 bytes free -> skips heavy_folder (6,000 bytes), copies small.txt (512 bytes)
        val copySummary = FileTransferExecutor.executeBatch(
            type = FileOperationType.COPY,
            sources = listOf(largeFolder, smallFile),
            destinationDir = dstDir,
            conflictPolicy = ConflictPolicy.KEEP_BOTH,
            availableSpaceProvider = { 1_000L }
        )
        assertEquals(1, copySummary.skippedCount)
        assertEquals(1, copySummary.successfulCount)
        assertEquals(0, copySummary.failedCount)
        assertFalse(File(dstDir, "heavy_folder").exists())
        assertTrue(File(dstDir, "small.txt").exists())
        assertTrue(
            copySummary.errors.any {
                it.contains("Not enough space (need ") && it.contains(", free ")
            }
        )

        // 2. Cross-volume MOVE with insufficient space -> skips and preserves source intact
        val moveFile = File(srcDir, "video.mp4").apply { writeBytes(ByteArray(4_096) { 4 }) }
        val crossMoveSummary = FileTransferExecutor.executeBatch(
            type = FileOperationType.MOVE,
            sources = listOf(moveFile),
            destinationDir = dstDir,
            conflictPolicy = ConflictPolicy.KEEP_BOTH,
            availableSpaceProvider = { 1_024L },
            sameVolumeChecker = { _, _ -> false }
        )
        assertEquals(1, crossMoveSummary.skippedCount)
        assertEquals(0, crossMoveSummary.successfulCount)
        assertTrue(moveFile.exists())
        assertFalse(File(dstDir, "video.mp4").exists())
        assertTrue(
            crossMoveSummary.errors.first().contains("Not enough space (need ")
        )

        // 3. Same-volume atomic MOVE bypasses copy space requirement
        val sameVolSummary = FileTransferExecutor.executeBatch(
            type = FileOperationType.MOVE,
            sources = listOf(moveFile),
            destinationDir = dstDir,
            conflictPolicy = ConflictPolicy.KEEP_BOTH,
            availableSpaceProvider = { 10L },
            sameVolumeChecker = { _, _ -> true }
        )
        assertEquals(1, sameVolSummary.successfulCount)
        assertFalse(moveFile.exists())
        assertTrue(File(dstDir, "video.mp4").exists())
    }

    @Test
    fun fileTransferExecutor_cancelledFileAndFolderCopies_deletePartialTargetsAndPreserveSources() {
        val srcDir = tempFolder.newFolder("cancel_src")
        val dstDir = tempFolder.newFolder("cancel_dst")

        // Single-file cross-volume MOVE cancelled after first 64KB chunk
        val bigFile = File(srcDir, "archive.bin").apply {
            writeBytes(ByteArray(260_000) { idx -> (idx % 97).toByte() })
        }
        val cancelSingle = AtomicBoolean(false)
        val singleMoveSummary = FileTransferExecutor.executeBatch(
            type = FileOperationType.MOVE,
            sources = listOf(bigFile),
            destinationDir = dstDir,
            conflictPolicy = ConflictPolicy.KEEP_BOTH,
            isCancelled = { cancelSingle.get() },
            sameVolumeChecker = { _, _ -> false },
            onByteProgress = { copiedBytes, _, _, _, _ ->
                if (copiedBytes > 0L) {
                    cancelSingle.set(true)
                }
            }
        )
        assertTrue(singleMoveSummary.isCancelled)
        assertEquals(0, singleMoveSummary.successfulCount)
        assertFalse("Partial target file should be deleted", File(dstDir, "archive.bin").exists())
        assertTrue("Source must remain intact when move copy cancels", bigFile.exists())
        assertEquals(260_000L, bigFile.length())

        // Folder COPY cancelled partway through copying nested files -> partial files and created dirs cleaned up
        val folderSrc = File(srcDir, "album").apply { mkdirs() }
        val firstPhoto = File(folderSrc, "01_first.jpg").apply { writeBytes(ByteArray(12_000) { 5 }) }
        val nestedDir = File(folderSrc, "raw").apply { mkdirs() }
        val secondPhoto = File(nestedDir, "02_second.dng").apply { writeBytes(ByteArray(180_000) { 6 }) }

        val cancelFolder = AtomicBoolean(false)
        val folderCopySummary = FileTransferExecutor.executeBatch(
            type = FileOperationType.COPY,
            sources = listOf(folderSrc),
            destinationDir = dstDir,
            conflictPolicy = ConflictPolicy.KEEP_BOTH,
            isCancelled = { cancelFolder.get() },
            onByteProgress = { copiedBytes, _, _, _, _ ->
                if (copiedBytes >= 20_000L) {
                    cancelFolder.set(true)
                }
            }
        )
        assertTrue(folderCopySummary.isCancelled)
        assertEquals(0, folderCopySummary.successfulCount)
        assertFalse("Partial folder copy files and empty created dirs should be cleaned up", File(dstDir, "album").exists())
        assertTrue(firstPhoto.exists())
        assertTrue(secondPhoto.exists())
    }

    @Test
    fun fileTransferExecutor_reportsByteBasedProgressAndExpandsIndividualPaths() {
        val srcDir = tempFolder.newFolder("progress_src")
        val dstDir = tempFolder.newFolder("progress_dst")

        val tinyFile = File(srcDir, "notes.txt").apply { writeBytes(ByteArray(10_000) { 1 }) }
        val subFolder = File(srcDir, "media").apply { mkdirs() }
        val largeFile = File(subFolder, "clip.bin").apply { writeBytes(ByteArray(300_000) { 2 }) }

        val recordedPercents = mutableListOf<Pair<Long, Int>>()
        val summary = FileTransferExecutor.executeBatch(
            type = FileOperationType.COPY,
            sources = listOf(tinyFile, subFolder),
            destinationDir = dstDir,
            conflictPolicy = ConflictPolicy.KEEP_BOTH,
            onByteProgress = { copiedBytes, totalBytes, completed, total, _ ->
                val pct = FileTransferExecutor.computePercent(copiedBytes, totalBytes, completed, total)
                recordedPercents.add(copiedBytes to pct)
            }
        )

        assertEquals(2, summary.successfulCount)
        assertEquals(310_000L, recordedPercents.last().first)
        assertEquals(100, recordedPercents.last().second)

        // When first 10KB item finishes (around 10_000 bytes out of 310_000), byte % is ~3%, NOT 50%
        val afterFirstSmallItem = recordedPercents.first { it.first >= 10_000L }
        assertTrue("Expected byte-weighted pct <= 10, got ${afterFirstSmallItem.second}", afterFirstSmallItem.second <= 10)

        // Check FileOperationProgress defaults & formatting helpers
        val progress = FileOperationProgress(
            workId = "w1",
            operationType = FileOperationType.COPY,
            totalCount = 2,
            completedCount = 1,
            copiedBytes = 5_242_880L,
            totalBytes = 10_485_760L,
            currentFileName = "clip.bin",
            progressPercent = 50,
            isRunning = true,
            isFinished = false
        )
        assertEquals(5_242_880L, progress.copiedBytes)
        assertEquals(10_485_760L, progress.totalBytes)
        assertEquals("5.0 MB of 10.0 MB", FileTransferExecutor.formatMbProgress(progress.copiedBytes, progress.totalBytes))

        // Both source and destination individual file paths are collected (not directories)
        assertTrue(summary.scannedPaths.contains(tinyFile.absolutePath))
        assertTrue(summary.scannedPaths.contains(largeFile.absolutePath))
        assertTrue(summary.scannedPaths.contains(File(dstDir, "notes.txt").absolutePath))
        assertTrue(summary.scannedPaths.contains(File(File(dstDir, "media"), "clip.bin").absolutePath))
        assertFalse(summary.scannedPaths.contains(subFolder.absolutePath))
    }

    @Test
    fun buildSqlSortClause_includesDirectionOnEveryColumn() {
        assertEquals(
            "date_modified DESC, _id DESC",
            MediaStoreQueryBuilder.buildSqlSortClause(MediaStore.MediaColumns.DATE_MODIFIED, ascending = false)
        )
        assertEquals(
            "date_modified ASC, _id ASC",
            MediaStoreQueryBuilder.buildSqlSortClause(MediaStore.MediaColumns.DATE_MODIFIED, ascending = true)
        )
        assertEquals(
            "_display_name COLLATE NOCASE ASC, _id ASC",
            MediaStoreQueryBuilder.buildSqlSortClause(MediaStore.MediaColumns.DISPLAY_NAME, ascending = true)
        )
        assertEquals(
            "_id DESC",
            MediaStoreQueryBuilder.buildSqlSortClause(MediaStore.MediaColumns._ID, ascending = false)
        )
    }
}
