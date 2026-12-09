package com.example.data.filemanager

import com.example.core.filemanager.FileManagerRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrashAndStorageVolumeTest {

    @Test
    fun trashVaultPolicy_retentionAndAutoDeleteLabel() {
        val now = 1_700_000_000_000L
        assertEquals(30, TrashVaultPolicy.remainingDays(now, now))
        assertEquals("Auto-deletes in 30 days", TrashVaultPolicy.formatAutoDeleteLabel(now, now))
        assertFalse(TrashVaultPolicy.isExpired(now, now))

        val day29 = now - (29L * TrashVaultPolicy.DAY_MILLIS)
        assertEquals(1, TrashVaultPolicy.remainingDays(day29, now))
        assertEquals("Auto-deletes in 1 day", TrashVaultPolicy.formatAutoDeleteLabel(day29, now))
        assertFalse(TrashVaultPolicy.isExpired(day29, now))

        val day30 = now - (30L * TrashVaultPolicy.DAY_MILLIS)
        assertEquals(0, TrashVaultPolicy.remainingDays(day30, now))
        assertEquals("Auto-deletes today", TrashVaultPolicy.formatAutoDeleteLabel(day30, now))
        assertTrue(TrashVaultPolicy.isExpired(day30, now))

        val day35 = now - (35L * TrashVaultPolicy.DAY_MILLIS)
        assertTrue(TrashVaultPolicy.isExpired(day35, now))
        assertEquals(0, TrashVaultPolicy.remainingDays(day35, now))
    }

    @Test
    fun trashVaultPolicy_metadataRoundtripSupportsLegacyAndStructuredEntries() {
        val rawLegacyAndStructured = """
            {
              "/storage/emulated/0/.FileClawTrash/a.pdf": {
                "originalPath": "/storage/emulated/0/Download/a.pdf",
                "trashedAtMs": 1700000123456
              },
              "/data/user/0/com.example/files/file_trash/legacy.txt": "/storage/emulated/0/Documents/legacy.txt"
            }
        """.trimIndent()

        val parsed = TrashVaultPolicy.parseTrashOriginMap(rawLegacyAndStructured)
        assertEquals(2, parsed.size)
        val structured = parsed["/storage/emulated/0/.FileClawTrash/a.pdf"]!!
        assertEquals("/storage/emulated/0/Download/a.pdf", structured.originalPath)
        assertEquals(1_700_000_123_456L, structured.trashedAtMs)

        val legacy = parsed["/data/user/0/com.example/files/file_trash/legacy.txt"]!!
        assertEquals("/storage/emulated/0/Documents/legacy.txt", legacy.originalPath)
        assertEquals(0L, legacy.trashedAtMs)
        assertEquals(
            999_000L,
            TrashVaultPolicy.effectiveTrashedAtMs(legacy, fileLastModifiedMs = 999_000L, fallbackNowMs = 1234L)
        )

        val encoded = TrashVaultPolicy.encodeTrashOriginMap(parsed)
        val reparsed = TrashVaultPolicy.parseTrashOriginMap(encoded)
        assertEquals(parsed, reparsed)
    }

    @Test
    fun trashVaultPolicy_isTrashPathExcludesVolumeTrashAndLegacyTrash() {
        assertTrue(TrashVaultPolicy.isTrashPath("/storage/emulated/0/.FileClawTrash/photo.jpg"))
        assertTrue(TrashVaultPolicy.isTrashPath("/storage/1234-5678/.FileClawTrash"))
        assertTrue(TrashVaultPolicy.isTrashPath("/data/user/0/com.aistudio.filesclaw.apxqzy/files/file_trash/old.txt"))
        assertTrue(MediaStoreEntriesPagingSource.isExcludedTrashPath("/storage/1234-5678/.FileClawTrash/clip.mp4"))

        // Explicit legacy dir + volume roots
        val legacyDir = "/data/user/0/custom.pkg/files/file_trash"
        val customVolumes = listOf("/mnt/custom_usb/USB0")
        assertTrue(TrashVaultPolicy.isTrashPath("/mnt/custom_usb/USB0/.FileClawTrash/item.bin", legacyDir, customVolumes))
        assertTrue(TrashVaultPolicy.isTrashPath("$legacyDir/nested/item.bin", legacyDir, customVolumes))

        // Normal user folders named file_trash or nested .FileClawTrash must NOT be excluded
        assertFalse(TrashVaultPolicy.isTrashPath("/storage/emulated/0/Download/report.pdf"))
        assertFalse(TrashVaultPolicy.isTrashPath("/storage/emulated/0/Download/file_trash/report.pdf"))
        assertFalse(TrashVaultPolicy.isTrashPath("/storage/emulated/0/file_trash/note.txt"))
        assertFalse(TrashVaultPolicy.isTrashPath("/storage/emulated/0/Backups/.FileClawTrash/photo.jpg"))
        assertFalse(TrashVaultPolicy.isTrashPath("/storage/1234-5678/Projects/.FileClawTrash/file.txt"))
        assertFalse(MediaStoreEntriesPagingSource.isExcludedTrashPath("/storage/emulated/0/Download/file_trash/song.mp3"))
    }

    @Test
    fun trashVaultPolicy_prunePreservesUnmountedVolumeMetadataAndPrunesMountedMissing() {
        val mountedRoots = listOf("/storage/emulated/0")
        val legacyDir = "/data/user/0/com.aistudio.filesclaw.apxqzy/files/file_trash"

        // 1. SD card unmounted & missing on filesystem -> DO NOT prune metadata
        assertFalse(
            TrashVaultPolicy.shouldPruneMissingTrashMetadata(
                trashedPath = "/storage/9C33-6BBD/.FileClawTrash/holiday.jpg",
                mountedVolumeRoots = mountedRoots,
                legacyTrashDirPath = legacyDir,
                fileExists = { false }
            )
        )

        // 2. SD card mounted & missing on filesystem -> prune dangling metadata
        assertTrue(
            TrashVaultPolicy.shouldPruneMissingTrashMetadata(
                trashedPath = "/storage/9C33-6BBD/.FileClawTrash/holiday.jpg",
                mountedVolumeRoots = listOf("/storage/emulated/0", "/storage/9C33-6BBD"),
                legacyTrashDirPath = legacyDir,
                fileExists = { false }
            )
        )

        // 3. SD card mounted & file still exists -> keep metadata
        assertFalse(
            TrashVaultPolicy.shouldPruneMissingTrashMetadata(
                trashedPath = "/storage/9C33-6BBD/.FileClawTrash/holiday.jpg",
                mountedVolumeRoots = listOf("/storage/emulated/0", "/storage/9C33-6BBD"),
                legacyTrashDirPath = legacyDir,
                fileExists = { true }
            )
        )

        // 4. Legacy app-private filesDir/file_trash item missing -> prune
        assertTrue(
            TrashVaultPolicy.shouldPruneMissingTrashMetadata(
                trashedPath = "$legacyDir/old.txt",
                mountedVolumeRoots = mountedRoots,
                legacyTrashDirPath = legacyDir,
                fileExists = { false }
            )
        )
    }

    @Test
    fun storageVolumeResolver_derivesVolumeRootsAndMatchesLongestPrefix() {
        val pkg = "com.aistudio.filesclaw.apxqzy"
        assertEquals(
            "/storage/emulated/0",
            StorageVolumeResolver.deriveVolumeRootFromAppExternalDir(
                "/storage/emulated/0/Android/data/$pkg/files",
                pkg
            )
        )
        assertEquals(
            "/storage/9C33-6BBD",
            StorageVolumeResolver.deriveVolumeRootFromAppExternalDir(
                "/storage/9C33-6BBD/Android/data/$pkg/files",
                pkg
            )
        )

        val mountedRoots = listOf("/storage/emulated/0", "/storage/9C33-6BBD", "/mnt/media_rw/USB1")
        assertEquals(
            "/storage/9C33-6BBD",
            StorageVolumeResolver.matchVolumeRootForPath("/storage/9C33-6BBD/DCIM/Camera/img.jpg", mountedRoots)
        )
        assertEquals(
            "/mnt/media_rw/USB1",
            StorageVolumeResolver.matchVolumeRootForPath("/mnt/media_rw/USB1", mountedRoots)
        )
        assertNull(
            StorageVolumeResolver.matchVolumeRootForPath("/data/user/0/$pkg/files/file_trash/x.pdf", mountedRoots)
        )
    }

    @Test
    fun apkMetadataCache_keysByPathSizeAndTimestampAndChecksInstalledLive() {
        val k1 = FileManagerRepository.buildApkCacheKey("/storage/emulated/0/Download/app.apk", 4096L, 10_000L)
        val k2 = FileManagerRepository.buildApkCacheKey("/storage/emulated/0/Download/app.apk", 4096L, 20_000L)
        val k3 = FileManagerRepository.buildApkCacheKey("/storage/emulated/0/Download/app.apk", 8192L, 10_000L)
        assertNotEquals(k1, k2)
        assertNotEquals(k1, k3)

        val rawMap = linkedMapOf(
            k1 to FileManagerRepository.CachedApkMeta(packageName = "com.example.demo", versionName = "2.1.0")
        )
        val encoded = FileManagerRepository.encodeApkMetaCacheJson(rawMap)
        val decoded = FileManagerRepository.decodeApkMetaCacheJson(encoded)
        assertEquals(rawMap[k1], decoded[k1])

        assertTrue(
            FileManagerRepository.classifyApkInstalledStatus(
                "com.example.demo",
                setOf("com.example.demo", "com.android.settings")
            )
        )
        assertFalse(
            FileManagerRepository.classifyApkInstalledStatus(
                "com.example.demo",
                setOf("com.android.settings")
            )
        )
    }
}
