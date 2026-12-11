package com.example.core.filemanager

import com.example.core.io.BatchFileOperations
import com.example.ui.component.MediaThumbKind
import com.example.ui.component.MediaThumbnailClassifier
import com.example.ui.component.resolveFileIconFamily
import com.example.ui.filemanager.CategoryCounts
import com.example.ui.filemanager.DashboardSnapshot
import com.example.ui.filemanager.DEFAULT_FILE_TAGS
import com.example.ui.filemanager.DeviceStorageStats
import com.example.ui.filemanager.FileManagerRoute
import com.example.ui.filemanager.FileManagerRouteStackSerializer
import com.example.ui.filemanager.FileSortOption
import com.example.ui.filemanager.MediaEntry
import com.example.ui.filemanager.computeSelectionMoreMenuPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipFile

class FileManagerEnhancementsTest {

    @Rule
    @JvmField
    val tempFolder = TemporaryFolder()

    @Test
    fun `dashboard snapshot freshness respects 45s TTL and valid storage totals`() {
        val now = 1_700_000_000_000L
        val valid = DashboardSnapshot(
            storageStats = DeviceStorageStats(totalBytes = 64_000_000_000L, freeBytes = 12_000_000_000L, usedBytes = 52_000_000_000L),
            categoryCounts = CategoryCounts(photos = 42, apks = 5),
            updatedAtMs = now - 15_000L
        )
        assertTrue(valid.isFresh(nowMs = now))

        val expired = valid.copy(updatedAtMs = now - 60_000L)
        assertFalse(expired.isFresh(nowMs = now))

        val emptyTotals = valid.copy(storageStats = DeviceStorageStats())
        assertFalse(emptyTotals.isFresh(nowMs = now))

        val zeroTimestamp = valid.copy(updatedAtMs = 0L)
        assertFalse(zeroTimestamp.isFresh(nowMs = now))
    }

    @Test
    fun `classifyApkInstalledStatus matches only non-blank installed packages`() {
        val installed = setOf("com.example.alpha", "org.sample.reader")

        assertTrue(FileManagerRepository.classifyApkInstalledStatus("com.example.alpha", installed))
        assertFalse(FileManagerRepository.classifyApkInstalledStatus("com.example.uninstalled", installed))
        assertFalse(FileManagerRepository.classifyApkInstalledStatus("", installed))
        assertFalse(FileManagerRepository.classifyApkInstalledStatus(null, installed))
    }

    @Test
    fun `partitionApkEntries splits not installed and installed packages cleanly`() {
        val entries = listOf(
            MediaEntry(
                id = 1L,
                name = "pending_1.apk",
                path = "/storage/Download/pending_1.apk",
                contentUri = null,
                size = 10_000L,
                dateModified = 100L,
                packageName = "com.pending.one",
                isPackageInstalled = false
            ),
            MediaEntry(
                id = 2L,
                name = "installed_1.apk",
                path = "/storage/Download/installed_1.apk",
                contentUri = null,
                size = 20_000L,
                dateModified = 200L,
                packageName = "com.installed.one",
                isPackageInstalled = true
            ),
            MediaEntry(
                id = 3L,
                name = "unknown_pkg.apk",
                path = "/storage/Download/unknown_pkg.apk",
                contentUri = null,
                size = 5_000L,
                dateModified = 300L,
                packageName = "",
                isPackageInstalled = null
            )
        )

        val (notInstalled, installed) = FileManagerRepository.partitionApkEntries(entries)
        assertEquals(listOf("pending_1.apk", "unknown_pkg.apk"), notInstalled.map { it.name })
        assertEquals(listOf("installed_1.apk"), installed.map { it.name })
    }

    @Test
    fun `computeSelectionMoreMenuPolicy enforces Rename OpenWith and Properties rules`() {
        val singleFile = tempFolder.newFile("notes.md")
        val secondFile = tempFolder.newFile("draft.txt")
        val folderA = tempFolder.newFolder("FolderA")
        val folderB = tempFolder.newFolder("FolderB")

        val singleFilePolicy = computeSelectionMoreMenuPolicy(listOf(singleFile))
        assertTrue(singleFilePolicy.showCopy)
        assertTrue(singleFilePolicy.showRename)
        assertTrue(singleFilePolicy.showCompress)
        assertTrue(singleFilePolicy.showOpenWith)
        assertTrue(singleFilePolicy.showProperties)

        val singleFolderPolicy = computeSelectionMoreMenuPolicy(listOf(folderA))
        assertTrue(singleFolderPolicy.showCopy)
        assertTrue(singleFolderPolicy.showRename)
        assertTrue(singleFolderPolicy.showCompress)
        assertFalse(singleFolderPolicy.showOpenWith)
        assertTrue(singleFolderPolicy.showProperties)

        val twoFoldersPolicy = computeSelectionMoreMenuPolicy(listOf(folderA, folderB))
        assertTrue(twoFoldersPolicy.showCopy)
        assertFalse(twoFoldersPolicy.showRename)
        assertTrue(twoFoldersPolicy.showCompress)
        assertFalse(twoFoldersPolicy.showOpenWith)
        assertFalse(twoFoldersPolicy.showProperties)

        val twoFilesPolicy = computeSelectionMoreMenuPolicy(listOf(singleFile, secondFile))
        assertTrue(twoFilesPolicy.showCopy)
        assertFalse(twoFilesPolicy.showRename)
        assertTrue(twoFilesPolicy.showCompress)
        assertFalse(twoFilesPolicy.showOpenWith)
        assertFalse(twoFilesPolicy.showProperties)
    }

    @Test
    fun `compressToZip packs files and recursive directories into valid archive`() {
        val srcRoot = tempFolder.newFolder("src")
        val subDir = File(srcRoot, "docs").apply { mkdirs() }
        val f1 = File(srcRoot, "hello.txt").apply { writeText("hello files claw") }
        File(subDir, "readme.md").apply { writeText("# Readme") }
        val destDir = tempFolder.newFolder("out")

        val result = BatchFileOperations.compressToZip(
            sources = listOf(f1, subDir),
            destinationDir = destDir,
            archiveBaseName = "bundle"
        )

        assertTrue(result.isAllSuccessful)
        assertEquals(2, result.successfulCount)
        val zipOut = result.affectedFiles.single()
        assertTrue(zipOut.exists())
        assertEquals("bundle.zip", zipOut.name)

        ZipFile(zipOut).use { zip ->
            val names = zip.entries().asSequence().map { it.name }.toSet()
            assertTrue("hello.txt" in names)
            assertTrue("docs/readme.md" in names)
        }
    }

    @Test
    fun `default tags and route stack serializer round-trip Tags route cleanly`() {
        assertEquals(listOf("Important", "Work", "Study"), DEFAULT_FILE_TAGS.map { it.name })

        val stack = listOf(
            FileManagerRoute.Dashboard,
            FileManagerRoute.Tags(selectedTagId = "work")
        )
        val json = FileManagerRouteStackSerializer.toJson(stack)
        val restored = FileManagerRouteStackSerializer.fromJson(json)
        assertEquals(2, restored.size)
        assertEquals(FileManagerRoute.Dashboard, restored[0])
        assertEquals(FileManagerRoute.Tags(selectedTagId = "work"), restored[1])
    }

    @Test
    fun `resolveSortOption defaults to NAME_ASC and restores persisted values`() {
        assertEquals(FileSortOption.NAME_ASC, FileManagerRepository.resolveSortOption(null))
        assertEquals(FileSortOption.NAME_ASC, FileManagerRepository.resolveSortOption(""))
        assertEquals(FileSortOption.NAME_ASC, FileManagerRepository.resolveSortOption("UNKNOWN_VALUE"))
        assertEquals(FileSortOption.DATE_DESC, FileManagerRepository.resolveSortOption(FileSortOption.DATE_DESC.name))
        assertEquals(FileSortOption.SIZE_DESC, FileManagerRepository.resolveSortOption(FileSortOption.SIZE_DESC.name))
        assertEquals(FileSortOption.TYPE, FileManagerRepository.resolveSortOption(FileSortOption.TYPE.name))
    }

    @Test
    fun `MediaThumbnailClassifier classifies image video audio and falls back otherwise`() {
        assertEquals(MediaThumbKind.IMAGE, MediaThumbnailClassifier.classify("jpg"))
        assertEquals(MediaThumbKind.IMAGE, MediaThumbnailClassifier.classify(".PNG"))
        assertEquals(MediaThumbKind.IMAGE, MediaThumbnailClassifier.classify("heic"))

        assertEquals(MediaThumbKind.VIDEO, MediaThumbnailClassifier.classify("mp4"))
        assertEquals(MediaThumbKind.VIDEO, MediaThumbnailClassifier.classify("mkv"))
        assertEquals(MediaThumbKind.VIDEO, MediaThumbnailClassifier.classify("mov"))

        assertEquals(MediaThumbKind.AUDIO, MediaThumbnailClassifier.classify("mp3"))
        assertEquals(MediaThumbKind.AUDIO, MediaThumbnailClassifier.classify("m4a"))
        assertEquals(MediaThumbKind.AUDIO, MediaThumbnailClassifier.classify("flac"))

        assertEquals(MediaThumbKind.NONE, MediaThumbnailClassifier.classify("docx"))
        assertEquals(MediaThumbKind.NONE, MediaThumbnailClassifier.classify("pdf"))
        assertEquals(MediaThumbKind.NONE, MediaThumbnailClassifier.classify("psd"))
    }

    @Test
    fun `resolveFileIconFamily maps MS Office and Adobe formats accurately`() {
        assertEquals("MS_WORD", resolveFileIconFamily("docx"))
        assertEquals("MS_WORD", resolveFileIconFamily("doc"))
        assertEquals("MS_EXCEL", resolveFileIconFamily("xlsx"))
        assertEquals("MS_EXCEL", resolveFileIconFamily("xlsm"))
        assertEquals("MS_POWERPOINT", resolveFileIconFamily("pptx"))
        assertEquals("MS_POWERPOINT", resolveFileIconFamily("ppsx"))
        assertEquals("MS_OFFICE_OTHER", resolveFileIconFamily("msg"))
        assertEquals("MS_OFFICE_OTHER", resolveFileIconFamily("vsdx"))

        assertEquals("ADOBE_PDF", resolveFileIconFamily("pdf"))
        assertEquals("ADOBE_PSD", resolveFileIconFamily("psd"))
        assertEquals("ADOBE_AI", resolveFileIconFamily("ai"))
        assertEquals("ADOBE_AI", resolveFileIconFamily("eps"))
        assertEquals("RAW_DNG", resolveFileIconFamily("dng"))
    }

    @Test
    fun `isWhatsAppFolderPath matches scoped and legacy WhatsApp paths only`() {
        assertTrue(com.example.ui.filemanager.isWhatsAppFolderPath("/storage/emulated/0/Android/media/com.whatsapp/WhatsApp"))
        assertTrue(com.example.ui.filemanager.isWhatsAppFolderPath("/storage/emulated/0/Android/media/com.whatsapp/WhatsApp/Media/.Statuses"))
        assertTrue(com.example.ui.filemanager.isWhatsAppFolderPath("/storage/emulated/0/Android/media/com.whatsapp.w4b/WhatsApp Business"))
        assertTrue(com.example.ui.filemanager.isWhatsAppFolderPath("/storage/emulated/0/WhatsApp"))
        assertTrue(com.example.ui.filemanager.isWhatsAppFolderPath("/storage/emulated/0/WhatsApp Business/Media"))

        assertFalse(com.example.ui.filemanager.isWhatsAppFolderPath("/storage/emulated/0/Download"))
        assertFalse(com.example.ui.filemanager.isWhatsAppFolderPath("/storage/emulated/0/Pictures/Screenshots"))
        assertFalse(com.example.ui.filemanager.isWhatsAppFolderPath(""))
        assertFalse(com.example.ui.filemanager.isWhatsAppFolderPath(null))
    }
}

