package com.example.domain.filemanager

import android.os.Build
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ConflictNameResolverAndPermissionsTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun detectConflicts_findsOnlyDifferentSourceWithMatchingDestinationName() {
        val srcDir = tempFolder.newFolder("src")
        val destDir = tempFolder.newFolder("dest")

        val a = File(srcDir, "report.pdf").apply { writeText("src-a") }
        val b = File(srcDir, "unique.txt").apply { writeText("src-b") }
        File(destDir, "report.pdf").apply { writeText("dst-a") }

        val conflicts = ConflictNameResolver.detectConflicts(listOf(a, b), destDir)
        assertEquals(listOf(a), conflicts)

        val sameDirConflicts = ConflictNameResolver.detectConflicts(listOf(a), srcDir)
        assertTrue(sameDirConflicts.isEmpty())
    }

    @Test
    fun resolveTargetFile_respectsReplaceSkipAndKeepBothPolicies() {
        val destDir = tempFolder.newFolder("resolve_dest")
        File(destDir, "notes.docx").writeText("existing")
        File(destDir, "notes (1).docx").writeText("existing-1")

        val replaced = ConflictNameResolver.resolveTargetFile(destDir, "notes.docx", ConflictPolicy.REPLACE)
        assertEquals(File(destDir, "notes.docx"), replaced)

        val skipped = ConflictNameResolver.resolveTargetFile(destDir, "notes.docx", ConflictPolicy.SKIP)
        assertNull(skipped)

        val keptBoth = ConflictNameResolver.resolveTargetFile(destDir, "notes.docx", ConflictPolicy.KEEP_BOTH)
        assertEquals(File(destDir, "notes (2).docx"), keptBoth)

        val hiddenKept = ConflictNameResolver.nextAvailableName(
            destDir,
            ".gitignore",
            isDirectory = false
        )
        assertEquals(File(destDir, ".gitignore"), hiddenKept)
        hiddenKept.writeText("x")
        val hiddenNext = ConflictNameResolver.nextAvailableName(
            destDir,
            ".gitignore",
            isDirectory = false
        )
        assertEquals(File(destDir, ".gitignore (1)"), hiddenNext)

        val dirWithDot = File(destDir, "backup.v1").apply { mkdirs() }
        assertTrue(dirWithDot.isDirectory)
        val dirKeepBoth = ConflictNameResolver.resolveTargetFile(
            destDir,
            "backup.v1",
            ConflictPolicy.KEEP_BOTH,
            isDirectory = true
        )
        assertEquals(File(destDir, "backup.v1 (1)"), dirKeepBoth)
    }

    @Test
    fun cachedCategoryStats_applyDelta_clampsToZeroAndTracksTotal() {
        val stats = CachedCategoryStats(
            images = CategoryStat(3, 3000L),
            videos = CategoryStat(1, 5000L),
            audio = CategoryStat(2, 1200L),
            documents = CategoryStat(4, 2048L),
            apks = CategoryStat(1, 9000L),
            archives = CategoryStat(2, 4096L)
        )
        assertEquals(13, stats.totalCategoryCount)

        val updated = stats.applyDelta(StorageCategory.IMAGES, -5, -5000L)
        assertEquals(0, updated.statFor(StorageCategory.IMAGES).count)
        assertEquals(0L, updated.statFor(StorageCategory.IMAGES).totalBytes)
        assertEquals(10, updated.totalCategoryCount)

        val addedArchive = updated.applyDelta(StorageCategory.ARCHIVES, 1, 1024L)
        assertEquals(3, addedArchive.statFor(StorageCategory.ARCHIVES).count)
        assertEquals(5120L, addedArchive.statFor(StorageCategory.ARCHIVES).totalBytes)
    }

    @Test
    fun scopedRestrictedPathDetection_distinguishesAndroidDataObbAndApiLevel() {
        val dataRoot = "/storage/emulated/0/Android/data"
        val dataNested = "/storage/emulated/0/Android/data/com.whatsapp/files"
        val obbNested = "/storage/emulated/0/Android/obb/com.game.app"
        val mediaAllowed = "/storage/emulated/0/Android/media/com.whatsapp"
        val downloads = "/storage/emulated/0/Download"

        assertTrue(StoragePermissionManager.isScopedRestrictedDirectoryPath(dataRoot, Build.VERSION_CODES.R))
        assertTrue(StoragePermissionManager.isScopedRestrictedDirectoryPath(dataNested, Build.VERSION_CODES.TIRAMISU))
        assertTrue(StoragePermissionManager.isScopedRestrictedDirectoryPath(obbNested, Build.VERSION_CODES.R))
        assertFalse(StoragePermissionManager.isScopedRestrictedDirectoryPath(dataNested, Build.VERSION_CODES.Q))
        assertFalse(StoragePermissionManager.isScopedRestrictedDirectoryPath(mediaAllowed, Build.VERSION_CODES.TIRAMISU))
        assertFalse(StoragePermissionManager.isScopedRestrictedDirectoryPath(downloads, Build.VERSION_CODES.TIRAMISU))

        assertEquals("Android/data/com.whatsapp/files", StoragePermissionManager.extractRestrictedRelativePath(dataNested))
        assertEquals("Android/obb/com.game.app", StoragePermissionManager.extractRestrictedRelativePath(obbNested))
        assertNull(StoragePermissionManager.extractRestrictedRelativePath(downloads))
    }

    @Test
    fun fileItem_toFileOrNull_returnsNullForSafItems() {
        val diskItem = FileItem(
            id = "1",
            name = "doc.pdf",
            path = "/storage/emulated/0/Download/doc.pdf",
            isDirectory = false,
            sizeBytes = 123L,
            lastModifiedMs = 100L,
            extension = "pdf",
            isSafDocument = false
        )
        assertEquals(File("/storage/emulated/0/Download/doc.pdf"), diskItem.toFileOrNull())

        val safItem = diskItem.copy(
            path = "content://com.android.externalstorage.documents/tree/primary%3AAndroid%2Fdata",
            isSafDocument = true
        )
        assertNull(safItem.toFileOrNull())
    }
}
