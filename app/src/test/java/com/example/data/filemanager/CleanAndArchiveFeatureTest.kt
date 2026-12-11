package com.example.data.filemanager

import com.example.core.archive.ArchiveLimitExceededException
import com.example.domain.filemanager.CleanCandidateItem
import com.example.domain.filemanager.CleanCategoryType
import com.example.domain.filemanager.CleanScanRules
import com.example.domain.filemanager.DuplicateGroup
import com.example.domain.filemanager.DuplicateKeepRule
import com.example.domain.filemanager.JunkGroupType
import com.example.domain.filemanager.LargeFileTypeFilter
import net.lingala.zip4j.ZipFile
import net.lingala.zip4j.model.ZipParameters
import net.lingala.zip4j.model.enums.EncryptionMethod
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.archivers.tar.TarConstants
import org.apache.commons.compress.compressors.gzip.GzipCompressorOutputStream
import org.apache.commons.compress.compressors.xz.XZCompressorOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class CleanAndArchiveFeatureTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    // ---------------- CleanScanRules Tests ----------------

    @Test
    fun protectedPaths_blockAndroidDataObbTrashAndWhatsAppBackups() {
        assertTrue(CleanScanRules.isProtectedPath("/storage/emulated/0/Android/data/com.foo/cache/a.log"))
        assertTrue(CleanScanRules.isProtectedPath("/storage/emulated/0/Android/obb/com.bar/main.obb"))
        assertTrue(CleanScanRules.isProtectedPath("/storage/emulated/0/.FileClawTrash/deleted.pdf"))
        assertTrue(CleanScanRules.isProtectedPath("/storage/emulated/0/WhatsApp/Databases/msgstore.db.crypt14"))
        assertTrue(CleanScanRules.isProtectedPath("/storage/emulated/0/WhatsApp/Backups/wa.db.crypt14"))
        assertTrue(CleanScanRules.isProtectedPath("/storage/emulated/0/DCIM/.nomedia"))

        // .thumbnails is only allowed when explicitly toggled for junk scanning
        assertTrue(CleanScanRules.isProtectedPath("/storage/emulated/0/DCIM/.thumbnails/thumb.jpg", allowThumbnailsDir = false))
        assertFalse(CleanScanRules.isProtectedPath("/storage/emulated/0/DCIM/.thumbnails/thumb.jpg", allowThumbnailsDir = true))

        assertFalse(CleanScanRules.isProtectedPath("/storage/emulated/0/Download/report.pdf"))
    }

    @Test
    fun junkClassification_respects24hWindowAndSafetyTiers() {
        val now = 1_750_000_000_000L
        val old = now - (CleanScanRules.ONE_DAY_MS + 60_000L)
        val fresh = now - (2L * 60L * 60L * 1000L) // 2 hours ago

        // Modified in last 24h -> never junk
        assertNull(
            CleanScanRules.classifyJunkFile(
                path = "/storage/emulated/0/Download/recent.tmp",
                fileName = "recent.tmp",
                isDirectory = false,
                isEmptyDirectory = false,
                sizeBytes = 1024L,
                lastModifiedMs = fresh,
                nowMs = now
            )
        )

        assertEquals(
            JunkGroupType.TEMP_LOGS,
            CleanScanRules.classifyJunkFile(
                path = "/storage/emulated/0/Download/old.log",
                fileName = "old.log",
                isDirectory = false,
                isEmptyDirectory = false,
                sizeBytes = 2048L,
                lastModifiedMs = old,
                nowMs = now
            )
        )
        assertEquals(
            JunkGroupType.ZERO_BYTE,
            CleanScanRules.classifyJunkFile(
                path = "/storage/emulated/0/Download/corrupt.pdf",
                fileName = "corrupt.pdf",
                isDirectory = false,
                isEmptyDirectory = false,
                sizeBytes = 0L,
                lastModifiedMs = old,
                nowMs = now
            )
        )
        assertEquals(
            JunkGroupType.THUMBNAILS,
            CleanScanRules.classifyJunkFile(
                path = "/storage/emulated/0/DCIM/.thumbnails/1234.jpg",
                fileName = "1234.jpg",
                isDirectory = false,
                isEmptyDirectory = false,
                sizeBytes = 4096L,
                lastModifiedMs = old,
                nowMs = now
            )
        )
        assertEquals(
            JunkGroupType.OS_CLUTTER,
            CleanScanRules.classifyJunkFile(
                path = "/storage/emulated/0/Documents/Thumbs.db",
                fileName = "Thumbs.db",
                isDirectory = false,
                isEmptyDirectory = false,
                sizeBytes = 512L,
                lastModifiedMs = old,
                nowMs = now
            )
        )
        val partial = CleanScanRules.classifyJunkFile(
            path = "/storage/emulated/0/Download/movie.crdownload",
            fileName = "movie.crdownload",
            isDirectory = false,
            isEmptyDirectory = false,
            sizeBytes = 50_000L,
            lastModifiedMs = old,
            nowMs = now
        )
        assertEquals(JunkGroupType.PARTIAL_DOWNLOADS, partial)
        assertFalse(partial!!.isSafestQuickClean)

        // Empty custom folder is flagged, while standard top-level DCIM/Downloads are skipped
        assertEquals(
            JunkGroupType.EMPTY_FOLDERS,
            CleanScanRules.classifyJunkFile(
                path = "/storage/emulated/0/MyOldProject",
                fileName = "MyOldProject",
                isDirectory = true,
                isEmptyDirectory = true,
                sizeBytes = 0L,
                lastModifiedMs = old,
                nowMs = now
            )
        )
        assertNull(
            CleanScanRules.classifyJunkFile(
                path = "/storage/emulated/0/DCIM",
                fileName = "DCIM",
                isDirectory = true,
                isEmptyDirectory = true,
                sizeBytes = 0L,
                lastModifiedMs = old,
                nowMs = now
            )
        )
    }

    @Test
    fun largeFilesApkAndScreenshotRules_behaveAccurately() {
        val sixtyMb = 60L * 1024L * 1024L
        assertTrue(CleanScanRules.matchesLargeFileFilter(sixtyMb, 50, "mp4", "video/mp4", LargeFileTypeFilter.ALL))
        assertTrue(CleanScanRules.matchesLargeFileFilter(sixtyMb, 50, "mp4", "video/mp4", LargeFileTypeFilter.VIDEOS))
        assertFalse(CleanScanRules.matchesLargeFileFilter(sixtyMb, 100, "mp4", "video/mp4", LargeFileTypeFilter.ALL))
        assertFalse(CleanScanRules.matchesLargeFileFilter(sixtyMb, 50, "mp4", "video/mp4", LargeFileTypeFilter.DOCS))

        // Installed APK check: keep only when installedVersionCode >= apkVersionCode
        assertTrue(CleanScanRules.shouldSuggestInstalledApk("com.example.app", 120L, 120L))
        assertTrue(CleanScanRules.shouldSuggestInstalledApk("com.example.app", 120L, 135L))
        assertFalse(CleanScanRules.shouldSuggestInstalledApk("com.example.app", 150L, 120L))
        assertFalse(CleanScanRules.shouldSuggestInstalledApk("com.example.app", 120L, null))

        // Screenshots & WhatsApp media vs WhatsApp DBs
        assertTrue(CleanScanRules.matchesScreenshotOrWhatsAppMedia("/storage/emulated/0/Pictures/Screenshots/shot.png", "shot.png"))
        assertTrue(CleanScanRules.matchesScreenshotOrWhatsAppMedia("/storage/emulated/0/WhatsApp/Media/WhatsApp Images/IMG-1.jpg", "IMG-1.jpg"))
        assertFalse(CleanScanRules.matchesScreenshotOrWhatsAppMedia("/storage/emulated/0/WhatsApp/Databases/msgstore.db.crypt14", "msgstore.db.crypt14"))
    }

    @Test
    fun duplicateThreeStagePipelineAndKeepRules_preserveChosenOriginal() {
        data class Dummy(val path: String, val size: Long, val qh: String, val sha: String, val mod: Long)

        val candidates = listOf(
            Dummy("/a/1.bin", 20_000L, "q1", "sha_a", 1000L),
            Dummy("/b/1_copy.bin", 20_000L, "q1", "sha_a", 3000L),
            Dummy("/a/diff_same_qh.bin", 20_000L, "q1", "sha_b", 2000L),
            Dummy("/a/too_small.bin", 512L, "qs", "sha_s", 1000L),
            Dummy("/b/too_small_2.bin", 512L, "qs", "sha_s", 2000L)
        )

        var quickCalls = 0
        var fullCalls = 0
        val grouped = CleanScanRules.findDuplicateGroupsStagePipeline(
            candidates = candidates,
            sizeSelector = { it.size },
            quickHashProvider = { quickCalls++; it.qh },
            sha256Provider = { fullCalls++; it.sha }
        )

        // Small files never enter quick/full hash; only 1 duplicate group with sha_a remains
        assertEquals(3, quickCalls)
        assertEquals(3, fullCalls)
        assertEquals(1, grouped.size)
        val groupItems = grouped.values.first()
        assertEquals(2, groupItems.size)

        val cleanItems = groupItems.map {
            CleanCandidateItem(
                name = File(it.path).name,
                path = it.path,
                sizeBytes = it.size,
                lastModifiedMs = it.mod,
                category = CleanCategoryType.DUPLICATES
            )
        }
        val group = DuplicateGroup("g1", "sha_a", 20_000L, cleanItems, originalPath = "/a/1.bin")

        assertEquals(setOf("/b/1_copy.bin"), CleanScanRules.selectExtraDuplicatePaths(listOf(group), DuplicateKeepRule.OLDEST))
        assertEquals(setOf("/a/1.bin"), CleanScanRules.selectExtraDuplicatePaths(listOf(group), DuplicateKeepRule.NEWEST))
        assertEquals(setOf("/a/1.bin"), CleanScanRules.selectExtraDuplicatePaths(listOf(group), DuplicateKeepRule.IN_FOLDER, "/b"))
    }

    // ---------------- ArchiveExtractor Tests ----------------

    @Test
    fun archiveFormatSupport_rejectsRarAndStripsCompoundExtensions() {
        assertTrue(ArchiveExtractor.isSupportedArchiveName("backup.zip"))
        assertTrue(ArchiveExtractor.isSupportedArchiveName("bundle.7z"))
        assertTrue(ArchiveExtractor.isSupportedArchiveName("files.tar"))
        assertTrue(ArchiveExtractor.isSupportedArchiveName("logs.tar.gz"))
        assertTrue(ArchiveExtractor.isSupportedArchiveName("logs.tgz"))
        assertTrue(ArchiveExtractor.isSupportedArchiveName("release.tar.xz"))
        assertTrue(ArchiveExtractor.isSupportedArchiveName("data.gz"))
        assertTrue(ArchiveExtractor.isSupportedArchiveName("image.xz"))
        assertFalse(ArchiveExtractor.isSupportedArchiveName("legacy.rar"))
        assertFalse(ArchiveExtractor.isSupportedArchiveName("document.pdf"))

        assertEquals("logs", ArchiveExtractor.baseNameWithoutArchiveExtension("logs.tar.gz"))
        assertEquals("release", ArchiveExtractor.baseNameWithoutArchiveExtension("release.tar.xz"))
        assertEquals("logs", ArchiveExtractor.baseNameWithoutArchiveExtension("logs.tgz"))
        assertEquals("backup", ArchiveExtractor.baseNameWithoutArchiveExtension("backup.zip"))

        assertEquals(4L * 1024L * 1024L * 1024L, ArchiveExtractor.MAX_UNCOMPRESSED_BYTES)
        assertEquals(100_000, ArchiveExtractor.MAX_ENTRIES)
    }

    @Test
    fun extractZip_blocksZipSlipPathTraversal() {
        val archive = tempFolder.newFile("evil.zip")
        ZipOutputStream(FileOutputStream(archive)).use { zos ->
            zos.putNextEntry(ZipEntry("../../outside.txt"))
            zos.write("pwned".toByteArray())
            zos.closeEntry()
        }
        val destDir = tempFolder.newFolder("extract_target")
        val outside = File(destDir.parentFile, "outside.txt")
        assertFalse(outside.exists())

        try {
            ArchiveExtractor.extractArchive(archive, File(destDir, "evil"))
            fail("Expected ArchiveUnsafePathException for zip-slip entry")
        } catch (_: ArchiveUnsafePathException) {
            // Expected
        }
        assertFalse(outside.exists())
    }

    @Test
    fun extractZip_highCompressionRatioFlaggedOnInspect() {
        val archive = tempFolder.newFile("sparse.zip")
        val payload = ByteArray(256 * 1024) { 'A'.code.toByte() } // Compresses >100:1 cleanly
        ZipOutputStream(FileOutputStream(archive)).use { zos ->
            zos.putNextEntry(ZipEntry("big_zeros.txt"))
            zos.write(payload)
            zos.closeEntry()
        }
        val inspection = ArchiveExtractor.inspectArchive(archive)
        assertTrue("Expected ratio > 100, got ${inspection.maxCompressionRatio}", inspection.requiresRatioConfirmation)
    }

    @Test
    fun extractEncryptedZip_verifiesPasswordAndExtractsSafely() {
        val srcFile = tempFolder.newFile("secret_doc.txt").apply { writeText("top-secret-payload") }
        val archive = File(tempFolder.root, "protected.zip")
        ZipFile(archive, "hunter2".toCharArray()).use { zf ->
            val params = ZipParameters().apply {
                isEncryptFiles = true
                encryptionMethod = EncryptionMethod.AES
            }
            zf.addFile(srcFile, params)
        }

        val inspected = ArchiveExtractor.inspectArchive(archive)
        assertTrue(inspected.requiresPassword)
        assertFalse(ArchiveExtractor.verifyZipPassword(archive, "wrong"))
        assertTrue(ArchiveExtractor.verifyZipPassword(archive, "hunter2"))

        val outFolder = ArchiveExtractor.resolveExtractHereFolder(archive)
        val result = ArchiveExtractor.extractArchive(archive, outFolder, password = "hunter2")
        assertEquals(1, result.extractedFiles.size)
        assertEquals("top-secret-payload", File(outFolder, "secret_doc.txt").readText())
    }

    @Test
    fun extractTarGzAndTarXzAndSingleStreams_succeedsAndSkipsSymlinks() {
        val tarGz = tempFolder.newFile("bundle.tar.gz")
        FileOutputStream(tarGz).use { fos ->
            GzipCompressorOutputStream(fos).use { gzos ->
                TarArchiveOutputStream(gzos).use { tos ->
                    val content = "hello tar.gz".toByteArray()
                    val fileEntry = TarArchiveEntry("sub/hello.txt").apply { size = content.size.toLong() }
                    tos.putArchiveEntry(fileEntry)
                    tos.write(content)
                    tos.closeArchiveEntry()

                    val symEntry = TarArchiveEntry("sub/evil_link", TarConstants.LF_SYMLINK).apply {
                        linkName = "/etc/passwd"
                    }
                    tos.putArchiveEntry(symEntry)
                    tos.closeArchiveEntry()
                }
            }
        }

        val outTarGz = ArchiveExtractor.resolveExtractHereFolder(tarGz)
        val resTarGz = ArchiveExtractor.extractArchive(tarGz, outTarGz)
        assertEquals(1, resTarGz.skippedSymlinks)
        assertEquals("hello tar.gz", File(outTarGz, "sub/hello.txt").readText())
        assertFalse(File(outTarGz, "sub/evil_link").exists())

        // .tar.xz
        val tarXz = tempFolder.newFile("pkg.tar.xz")
        FileOutputStream(tarXz).use { fos ->
            XZCompressorOutputStream(fos).use { xzos ->
                TarArchiveOutputStream(xzos).use { tos ->
                    val data = "xz-tar-content".toByteArray()
                    val entry = TarArchiveEntry("readme.md").apply { size = data.size.toLong() }
                    tos.putArchiveEntry(entry)
                    tos.write(data)
                    tos.closeArchiveEntry()
                }
            }
        }
        val outTarXz = ArchiveExtractor.resolveExtractHereFolder(tarXz)
        ArchiveExtractor.extractArchive(tarXz, outTarXz)
        assertEquals("xz-tar-content", File(outTarXz, "readme.md").readText())

        // Single .gz stream
        val singleGz = tempFolder.newFile("notes.txt.gz")
        FileOutputStream(singleGz).use { fos ->
            GzipCompressorOutputStream(fos).use { it.write("plain gzip stream".toByteArray()) }
        }
        val outGz = ArchiveExtractor.resolveExtractHereFolder(singleGz)
        ArchiveExtractor.extractArchive(singleGz, outGz)
        assertEquals("plain gzip stream", File(outGz, "notes.txt").readText())

        // Conflict folder suffix when extracting again to same location
        val conflictFolder = ArchiveExtractor.resolveExtractHereFolder(singleGz)
        assertTrue(conflictFolder.absolutePath != outGz.absolutePath)
    }

    @Test
    fun monotonicVersionCodeFormula_exceedsHardcoded4() {
        val code = (System.currentTimeMillis() / 60_000L).toInt()
        assertTrue("versionCode ($code) must exceed 4", code > 4)
        assertTrue(code < Int.MAX_VALUE)
    }

    @Test
    fun protectedPaths_allowAndroidMediaAndBlockSystemRoots() {
        assertFalse(CleanScanRules.isProtectedPath("/storage/emulated/0/Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images/IMG-1.jpg"))
        assertTrue(CleanScanRules.isProtectedPath("/storage/emulated/0/Android"))
        assertTrue(CleanScanRules.isProtectedPath("/system/framework/framework.jar"))
        assertTrue(CleanScanRules.isProtectedPath("/storage/emulated/0/private_safe/vault.fcv"))
    }

    @Test
    fun extractArchive_blocksProtectedAndroidDataDestinationAndCleansUpOnCancel() {
        val archive = tempFolder.newFile("sample.zip")
        ZipOutputStream(FileOutputStream(archive)).use { zos ->
            zos.putNextEntry(ZipEntry("folder/doc.txt"))
            zos.write(ByteArray(32 * 1024) { 'Z'.code.toByte() })
            zos.closeEntry()
        }

        val protectedDest = File(tempFolder.root, "Android/data/com.foo/extract")
        var blocked = false
        try {
            ArchiveExtractor.extractArchive(archive, protectedDest)
        } catch (_: SecurityException) {
            blocked = true
        }
        assertTrue("Extracting into Android/data must throw SecurityException", blocked)

        val cancelledDest = File(tempFolder.root, "cancelled_extract")
        var cancelled = false
        try {
            ArchiveExtractor.extractArchive(
                archiveFile = archive,
                destinationFolder = cancelledDest,
                isCancelled = { true }
            )
            fail("Expected InterruptedException when cancelled")
        } catch (_: InterruptedException) {
            cancelled = true
        }
        assertTrue(cancelled)
        assertFalse("Cancelled extract folder should be cleaned up", cancelledDest.exists())
    }
}

