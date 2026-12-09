package com.example.core.io

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files

class FolderSizeCalculatorTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Before
    fun setUp() {
        FolderSizeSessionCache.clear()
    }

    @After
    fun tearDown() {
        FolderSizeSessionCache.clear()
    }

    @Test
    fun calculateFolderSizeSync_walksDeepTreeAndEmitsLiveProgressEveryInterval() {
        val root = tempFolder.newFolder("deep_tree")
        // Build depth 6 nested directory + > 500 entries
        var current = root
        var expectedFolders = 0
        var expectedFiles = 0
        var expectedBytes = 0L

        for (depth in 1..6) {
            current = File(current, "lvl_$depth").apply { mkdirs() }
            expectedFolders++
            val f = File(current, "deep_$depth.bin")
            val payload = ByteArray(100 + depth) { depth.toByte() }
            f.writeBytes(payload)
            expectedFiles++
            expectedBytes += payload.size
        }

        // Add 520 small files across root & depth 1 so we cross the 500-entry interval cleanly
        val bulkDir = File(root, "bulk").apply { mkdirs() }
        expectedFolders++
        val chunk = ByteArray(37) { 1 }
        repeat(520) { idx ->
            val f = File(bulkDir, "item_$idx.dat")
            f.writeBytes(chunk)
            expectedFiles++
            expectedBytes += chunk.size
        }

        val progressSnapshots = mutableListOf<FolderSizeStats>()
        val finalStats = FolderSizeCalculator.calculateFolderSizeSync(
            dir = root,
            updateIntervalEntries = 500,
            onProgress = { progressSnapshots.add(it) }
        )

        assertTrue(finalStats.isComplete)
        assertEquals(expectedBytes, finalStats.totalBytes)
        assertEquals(expectedFiles, finalStats.fileCount)
        assertEquals(expectedFolders, finalStats.folderCount)
        assertTrue(
            "Expected at least one intermediate progress snapshot for >500 entries",
            progressSnapshots.isNotEmpty()
        )
        assertTrue(progressSnapshots.all { !it.isComplete && it.totalBytes in 1L..expectedBytes })
    }

    @Test
    fun calculateFolderSizeSync_skipsFileAndDirectorySymlinks() {
        val root = tempFolder.newFolder("symlink_root")
        val externalDir = tempFolder.newFolder("external_target")
        File(externalDir, "secret.bin").writeBytes(ByteArray(4096) { 9 })

        val realFile = File(root, "real.bin")
        realFile.writeBytes(ByteArray(256) { 2 })

        val linkToFile = File(root, "link_file.bin").toPath()
        val linkToDir = File(root, "link_loop").toPath()
        val symlinksSupported = runCatching {
            Files.createSymbolicLink(linkToFile, File(externalDir, "secret.bin").toPath())
            Files.createSymbolicLink(linkToDir, root.toPath())
            true
        }.getOrDefault(false)

        if (!symlinksSupported) {
            return
        }

        val stats = FolderSizeCalculator.calculateFolderSizeSync(root)
        assertTrue(stats.isComplete)
        assertEquals(256L, stats.totalBytes)
        assertEquals(1, stats.fileCount)
        assertEquals(0, stats.folderCount)
    }

    @Test
    fun calculateFolderSizeSync_stopsWhenCancelledMidWalk() {
        val root = tempFolder.newFolder("cancel_root")
        repeat(25) { idx ->
            File(root, "f_$idx.txt").writeBytes(ByteArray(64))
        }
        var calls = 0
        val cancelled = try {
            FolderSizeCalculator.calculateFolderSizeSync(
                dir = root,
                updateIntervalEntries = 1,
                isCancelled = {
                    calls++
                    calls >= 5
                }
            )
            false
        } catch (_: CancellationException) {
            true
        }
        assertTrue("Expected CancellationException when isCancelled flips true", cancelled)
    }

    @Test
    fun observeFolderSize_cachesCompletedStatsByPathAndLastModified() = runBlocking {
        val dir = tempFolder.newFolder("cached_dir")
        File(dir, "a.bin").writeBytes(ByteArray(300))

        dir.setLastModified(100_000L)
        val firstEmissions = FolderSizeCalculator.observeFolderSize(dir, updateIntervalEntries = 10).toList()
        val firstFinal = firstEmissions.last()
        assertTrue(firstFinal.isComplete)
        assertEquals(300L, firstFinal.totalBytes)
        assertEquals(1, firstFinal.fileCount)

        // Ensure cached under original timestamp
        val cached = FolderSizeSessionCache.get(dir.absolutePath, 100_000L)
        assertNotNull(cached)
        assertEquals(300L, cached?.totalBytes)

        // Add file directly and pretend cache under old timestamp won't apply once timestamp changes
        File(dir, "b.bin").writeBytes(ByteArray(200))
        dir.setLastModified(200_000L)
        assertNull(FolderSizeSessionCache.get(dir.absolutePath, 200_000L))

        val secondEmissions = FolderSizeCalculator.observeFolderSize(dir, updateIntervalEntries = 10).toList()
        val secondFinal = secondEmissions.last()
        assertTrue(secondFinal.isComplete)
        assertEquals(500L, secondFinal.totalBytes)
        assertEquals(2, secondFinal.fileCount)
        assertFalse(secondEmissions.isEmpty())
    }

    @Test
    fun observeSelectionTotalBytes_sumsFilesDirectoriesAndOverrides() = runBlocking {
        val file1 = tempFolder.newFile("single.dat").apply { writeBytes(ByteArray(120)) }
        val folder = tempFolder.newFolder("sel_folder")
        File(folder, "inside.dat").writeBytes(ByteArray(380))
        val sub = File(folder, "sub").apply { mkdirs() }
        File(sub, "deep.dat").writeBytes(ByteArray(500))
        val vaultFakePath = File(tempFolder.root, "vault_entry.enc").absolutePath

        val emissions = FolderSizeCalculator.observeSelectionTotalBytes(
            paths = listOf(file1.absolutePath, folder.absolutePath, vaultFakePath),
            overrideSizesByPath = mapOf(vaultFakePath to 1000L),
            updateIntervalEntries = 1
        ).toList()

        val finalProgress = emissions.last()
        assertTrue(finalProgress.isComplete)
        assertEquals(2000L, finalProgress.totalBytes)
    }
}
