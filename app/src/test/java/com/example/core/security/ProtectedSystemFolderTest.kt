package com.example.core.security

import com.example.domain.filemanager.CleanScanRules
import com.example.ui.filemanager.InternalFolderDropPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ProtectedSystemFolderTest {

    @Rule
    @JvmField
    val tempFolder = TemporaryFolder()

    @Test
    fun standardTopLevelFoldersAreProtectedButTheirContentsAreMutable() {
        val protectedTopNames = listOf(
            "DCIM", "Pictures", "Movies", "Music", "Download", "Downloads",
            "Documents", "Alarms", "Notifications", "Ringtones",
            "Podcasts", "Audiobooks", "Recordings"
        )
        for (name in protectedTopNames) {
            val topDir = File("/storage/emulated/0/$name")
            assertTrue("Expected protected: $name", PathGuard.isProtectedFolder(topDir))
            assertFalse(PathGuard.evaluateMutationTarget(topDir, PathMutationOp.DELETE).allowed)
            assertFalse(PathGuard.evaluateMutationTarget(topDir, PathMutationOp.TRASH).allowed)
            assertFalse(PathGuard.evaluateMutationTarget(topDir, PathMutationOp.RENAME).allowed)
            assertFalse(PathGuard.evaluateMutationTarget(topDir, PathMutationOp.MOVE_SOURCE).allowed)
            assertFalse(PathGuard.evaluateMutationTarget(topDir, PathMutationOp.MOVE_TO_SAFE).allowed)
            assertFalse(PathGuard.evaluateMutationTarget(topDir, PathMutationOp.COMPRESS_SOURCE).allowed)
            // Copy OUT is allowed
            assertTrue(
                "Expected copy-out allowed for $name",
                PathGuard.evaluateMutationTarget(topDir, PathMutationOp.COPY_SOURCE).allowed
            )

            // Contents inside standard folders must remain editable
            val innerFile = File("/storage/emulated/0/$name/vacation.jpg")
            val innerDir = File("/storage/emulated/0/$name/MyAlbum")
            assertFalse(PathGuard.isProtectedFolder(innerFile))
            assertFalse(PathGuard.isProtectedFolder(innerDir))
            assertTrue(PathGuard.evaluateMutationTarget(innerFile, PathMutationOp.DELETE).allowed)
            assertTrue(PathGuard.evaluateMutationTarget(innerFile, PathMutationOp.RENAME).allowed)
            assertTrue(PathGuard.evaluateMutationTarget(innerDir, PathMutationOp.MOVE_SOURCE).allowed)
        }
    }

    @Test
    fun androidRootDataObbAndSystemJunkFoldersAreProtectedWhileAndroidMediaIsAllowed() {
        val androidRoot = File("/storage/emulated/0/Android")
        val androidData = File("/storage/emulated/0/Android/data")
        val androidObb = File("/storage/emulated/0/Android/obb")
        val androidMedia = File("/storage/emulated/0/Android/media")
        val androidMediaSub = File("/storage/emulated/0/Android/media/com.whatsapp/WhatsApp")

        assertTrue(PathGuard.isProtectedFolder(androidRoot))
        assertTrue(PathGuard.isProtectedFolder(androidData))
        assertTrue(PathGuard.isProtectedFolder(androidObb))
        assertFalse(PathGuard.isProtectedFolder(androidMedia))
        assertFalse(PathGuard.isProtectedFolder(androidMediaSub))

        // Copy out from Android, Android/data, Android/obb must stay blocked
        assertFalse(PathGuard.evaluateMutationTarget(androidRoot, PathMutationOp.COPY_SOURCE).allowed)
        assertFalse(PathGuard.evaluateMutationTarget(androidData, PathMutationOp.COPY_SOURCE).allowed)
        assertFalse(PathGuard.evaluateMutationTarget(androidObb, PathMutationOp.COPY_SOURCE).allowed)
        // Android/media stays mutable
        assertTrue(PathGuard.evaluateMutationTarget(androidMediaSub, PathMutationOp.DELETE).allowed)

        val junkFolders = listOf(
            "LOST.DIR",
            ".android_secure",
            "System Volume Information",
            "\$RECYCLE.BIN",
            ".Trashes",
            ".Spotlight-V100"
        )
        for (junk in junkFolders) {
            val dir = File("/storage/emulated/0/$junk")
            assertTrue("Expected junk protected: $junk", PathGuard.isProtectedFolder(dir))
            assertFalse(PathGuard.evaluateMutationTarget(dir, PathMutationOp.DELETE).allowed)
            assertFalse(PathGuard.evaluateMutationTarget(dir, PathMutationOp.COPY_SOURCE).allowed)
            assertEquals(
                null,
                CleanScanRules.classifyJunkFile(
                    path = dir.absolutePath,
                    fileName = junk,
                    isDirectory = true,
                    isEmptyDirectory = true,
                    sizeBytes = 0L,
                    lastModifiedMs = 1_000L,
                    nowMs = 1_000_000_000L
                )
            )
        }
    }

    @Test
    fun volumeRootsAndSdCardTopFoldersAreProtectedAndDropPolicyRejectsSystemFolders() {
        assertTrue(PathGuard.isProtectedFolder(File("/storage/emulated/0")))
        assertTrue(PathGuard.isProtectedFolder(File("/sdcard")))
        assertTrue(PathGuard.isProtectedFolder(File("/storage/1234-5678")))
        assertTrue(PathGuard.isProtectedFolder(File("/storage/1234-5678/Pictures")))
        assertTrue(PathGuard.isProtectedFolder(File("/sdcard/Recordings")))

        // Dropping a protected folder (e.g. DCIM) is blocked with expected reason
        val dest = tempFolder.newFolder("Target")
        val dropProtectedSrc = InternalFolderDropPolicy.evaluate(
            sourcePaths = listOf("/storage/emulated/0/DCIM"),
            destinationDir = dest,
            canWriteDestination = true
        )
        assertFalse(dropProtectedSrc.allowed)
        assertEquals("System folders are protected", dropProtectedSrc.reason)

        // Dropping into Android/data or LOST.DIR is blocked
        val sampleFile = tempFolder.newFile("note.txt")
        val dropIntoAndroid = InternalFolderDropPolicy.evaluate(
            sourcePaths = listOf(sampleFile.absolutePath),
            destinationDir = File("/storage/emulated/0/Android"),
            canWriteDestination = true
        )
        assertFalse(dropIntoAndroid.allowed)
        assertEquals("System folders are protected", dropIntoAndroid.reason)

        val dropIntoJunk = InternalFolderDropPolicy.evaluate(
            sourcePaths = listOf(sampleFile.absolutePath),
            destinationDir = File("/storage/emulated/0/LOST.DIR"),
            canWriteDestination = true
        )
        assertFalse(dropIntoJunk.allowed)
        assertEquals("System folders are protected", dropIntoJunk.reason)

        assertEquals(
            "Download is a protected system folder and can't be changed.",
            PathGuard.protectedBlockedDialogMessage(File("/storage/emulated/0/Download"))
        )
    }

    @Test
    fun cleanScanRulesExcludesRecordingsFromEmptyFolderCleanup() {
        val recordingsDir = File("/storage/emulated/0/Recordings")
        assertEquals(
            null,
            CleanScanRules.classifyJunkFile(
                path = recordingsDir.absolutePath,
                fileName = "Recordings",
                isDirectory = true,
                isEmptyDirectory = true,
                sizeBytes = 0L,
                lastModifiedMs = 1_000L,
                nowMs = 1_000_000_000L
            )
        )
    }
}
