package com.example.core.filemanager

import android.provider.MediaStore
import com.example.core.archive.ArchiveActionHelper
import com.example.core.search.StorageSearchIndex
import com.example.data.SettingEntity
import com.example.data.filemanager.MediaStoreQueryBuilder
import com.example.ui.component.FilePropertiesMetadataHelper
import com.example.ui.filemanager.FileManagerCategory
import com.example.ui.filemanager.FileSortOption
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.MessageDigest

class Round11FeaturesTest {

    @Rule
    @JvmField
    val tempFolder = TemporaryFolder()

    @Test
    fun `C1 SettingEntity defaults to System theme on fresh install`() {
        val defaults = SettingEntity()
        assertEquals("System", defaults.theme)
    }

    @Test
    fun `B1 all 6 categories default to DATE_DESC newest first while folder browser stays NAME_ASC`() {
        assertEquals(FileSortOption.NAME_ASC, FileManagerRepository.resolveSortOption(null))
        for (category in FileManagerCategory.entries) {
            val resolved = FileManagerRepository.resolveCategorySortOption(null)
            assertEquals("Category $category should default to DATE_DESC", FileSortOption.DATE_DESC, resolved)
        }
        val (sortCol, ascending) = MediaStoreQueryBuilder.resolveSortColumnAndDirection(FileSortOption.DATE_DESC)
        assertEquals(MediaStore.MediaColumns.DATE_MODIFIED, sortCol)
        assertFalse(ascending)
    }

    @Test
    fun `G1 StorageSearchIndex seeds once, supports incremental updates and multi-token search`() {
        val index = StorageSearchIndex()
        assertFalse(index.hasCompletedInitialBuild)

        index.seedFromCache(
            listOf(
                "/storage/emulated/0/Download/Q4_Budget_Report_2025.pdf",
                "/storage/emulated/0/Documents/meeting_notes.txt"
            )
        )
        assertTrue(index.hasCompletedInitialBuild)
        assertEquals(2, index.size())

        assertTrue(index.addOrUpdate("/storage/emulated/0/Download/alpha_invoice.pdf"))
        assertEquals(3, index.size())

        val (multiTokenHits, _) = index.search("budget report", filterExists = false)
        assertEquals(listOf("Q4_Budget_Report_2025.pdf"), multiTokenHits.map { it.name })

        val (substringHits, _) = index.search("port", filterExists = false)
        assertTrue(substringHits.any { it.name == "Q4_Budget_Report_2025.pdf" })

        assertTrue(index.remove("/storage/emulated/0/Download/alpha_invoice.pdf"))
        val (afterDelete, _) = index.search("alpha", filterExists = false)
        assertTrue(afterDelete.isEmpty())
    }

    @Test
    fun `D1 D2 ArchiveActionHelper detects APKs, prevents traversal, resolves writable destination`() {
        assertTrue(ArchiveActionHelper.isApkEntryName("release/App-Universal.APK"))
        assertFalse(ArchiveActionHelper.isApkEntryName("readme.txt"))

        val writableParent = tempFolder.newFolder("writableParent")
        val downloadsDir = tempFolder.newFolder("downloads")
        val appCacheDir = tempFolder.newFolder("appCache")
        val appFilesDir = tempFolder.newFolder("appFiles")

        val externalArchive = File(writableParent, "bundle.zip").apply { writeText("zip") }
        assertEquals(
            writableParent,
            ArchiveActionHelper.resolveArchiveExtractParentDir(
                archiveFile = externalArchive,
                downloadsDir = downloadsDir,
                appCacheDir = appCacheDir,
                appFilesDir = appFilesDir
            )
        )

        val internalArchive = File(appCacheDir, "cached.zip").apply { writeText("zip") }
        assertEquals(
            downloadsDir,
            ArchiveActionHelper.resolveArchiveExtractParentDir(
                archiveFile = internalArchive,
                downloadsDir = downloadsDir,
                appCacheDir = appCacheDir,
                appFilesDir = appFilesDir
            )
        )

        val dest1 = ArchiveActionHelper.resolveSingleEntryDestinationFile("../../evil/secret.txt", writableParent)
        assertEquals(writableParent, dest1.parentFile)
        assertFalse(dest1.name.contains(".."))
        dest1.writeText("first")

        val dest2 = ArchiveActionHelper.resolveSingleEntryDestinationFile("secret.txt", writableParent)
        assertEquals(writableParent, dest2.parentFile)
        assertTrue(dest2.name != dest1.name)

        val staging = ArchiveActionHelper.resolveApkStagingFile(
            cacheDir = appCacheDir,
            archiveId = 42,
            entryPath = "dist/sample.apk",
            entryName = "sample.apk"
        )
        assertEquals(File(appCacheDir, "zip_extracts"), staging.parentFile)
        assertTrue(staging.name.startsWith("42_"))
        assertTrue(staging.name.endsWith("sample.apk"))
    }

    @Test
    fun `F1 FilePropertiesMetadataHelper formats sizes, duration, mime and computes MD5 and SHA-256`() = runBlocking {
        assertEquals(0L, FilePropertiesMetadataHelper.computeSizeOnDisk(0L, 4096L))
        assertEquals(4096L, FilePropertiesMetadataHelper.computeSizeOnDisk(1L, 4096L))
        assertEquals(8192L, FilePropertiesMetadataHelper.computeSizeOnDisk(4097L, 4096L))

        val formattedSize = FilePropertiesMetadataHelper.formatExactByteSize(2048L)
        assertTrue(formattedSize.contains("2,048 bytes") || formattedSize.contains("2048 bytes"))

        assertEquals("01:05", FilePropertiesMetadataHelper.formatDuration(65_000L))
        assertEquals("1:01:05", FilePropertiesMetadataHelper.formatDuration(3_665_000L))

        assertEquals(
            "application/vnd.android.package-archive",
            FilePropertiesMetadataHelper.resolveMimeType("app.apk", "apk")
        )
        assertEquals(
            "text/markdown",
            FilePropertiesMetadataHelper.resolveMimeType("notes.md", "md")
        )
        assertEquals(
            "image/png",
            FilePropertiesMetadataHelper.resolveMimeType("pic.bin", "bin", contentResolverType = "image/png")
        )

        val payload = "file-claw-digest-check".toByteArray()
        val tempFile = tempFolder.newFile("digest_sample.txt").apply { writeBytes(payload) }
        val digests = FilePropertiesMetadataHelper.computeDigests(tempFile)
        assertNotNull(digests)

        val expectedMd5 = MessageDigest.getInstance("MD5").digest(payload).joinToString("") { "%02x".format(it) }
        val expectedSha256 = MessageDigest.getInstance("SHA-256").digest(payload).joinToString("") { "%02x".format(it) }
        assertEquals(expectedMd5, digests?.md5)
        assertEquals(expectedSha256, digests?.sha256)
    }
}
