package com.example.ui.filemanager

import com.example.BuildConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class FileManagerDragAndSkeletonTest {

    @Rule
    @JvmField
    val tempFolder = TemporaryFolder()

    @Test
    fun buildConfig_preservesApplicationIdAndVersionMetadata() {
        assertEquals("com.aistudio.filesclaw.apxqzy", BuildConfig.APPLICATION_ID)
        assertTrue(BuildConfig.VERSION_NAME.isNotBlank())
        assertTrue(BuildConfig.VERSION_CODE >= 4)
    }

    @Test
    fun cacheMissSkeletonPolicy_applies500msFloorOnlyForCacheMissOnTargetRoutes() {
        assertTrue(
            CacheMissSkeletonPolicy.isDownloadsPath(
                "/storage/emulated/0/Download",
                "/storage/emulated/0/Download"
            )
        )
        assertTrue(CacheMissSkeletonPolicy.isDownloadsPath("/storage/emulated/0/Downloads/", null))
        assertFalse(
            CacheMissSkeletonPolicy.isDownloadsPath(
                "/storage/emulated/0/Documents",
                "/storage/emulated/0/Download"
            )
        )

        assertEquals(
            380L,
            CacheMissSkeletonPolicy.remainingSkeletonDelayMs(
                isTargetRoute = true,
                wasCacheMiss = true,
                elapsedMs = 120L
            )
        )
        assertEquals(
            0L,
            CacheMissSkeletonPolicy.remainingSkeletonDelayMs(
                isTargetRoute = true,
                wasCacheMiss = true,
                elapsedMs = 620L
            )
        )
        assertEquals(
            0L,
            CacheMissSkeletonPolicy.remainingSkeletonDelayMs(
                isTargetRoute = true,
                wasCacheMiss = false,
                elapsedMs = 10L
            )
        )
        assertEquals(
            0L,
            CacheMissSkeletonPolicy.remainingSkeletonDelayMs(
                isTargetRoute = false,
                wasCacheMiss = true,
                elapsedMs = 10L
            )
        )
    }

    @Test
    fun dragSelectionRangeHelper_reversesCleanlyWhilePreservingPreGestureSelection() {
        val items = listOf("/a", "/b", "/c", "/d", "/e", "/f", "/g")
        val preGesture = setOf("/f")

        // Drag forward from index 1 (/b) to index 4 (/e)
        val forward = DragSelectionRangeHelper.computeSelectionForRange(
            preGestureSelection = preGesture,
            anchorIndex = 1,
            hoveredIndex = 4,
            itemPathAt = { idx -> items.getOrNull(idx) }
        )
        assertEquals(setOf("/f", "/b", "/c", "/d", "/e"), forward)

        // Reverse backward to index 2 (/c): /d and /e must unselect while /f stays selected
        val reversed = DragSelectionRangeHelper.computeSelectionForRange(
            preGestureSelection = preGesture,
            anchorIndex = 1,
            hoveredIndex = 2,
            itemPathAt = { idx -> items.getOrNull(idx) }
        )
        assertEquals(setOf("/f", "/b", "/c"), reversed)

        // Cross anchor backward to index 0 (/a): only /a, /b and pre-gesture /f stay selected
        val crossedAnchor = DragSelectionRangeHelper.computeSelectionForRange(
            preGestureSelection = preGesture,
            anchorIndex = 1,
            hoveredIndex = 0,
            itemPathAt = { idx -> items.getOrNull(idx) }
        )
        assertEquals(setOf("/f", "/a", "/b"), crossedAnchor)

        // Negative index safely restores pre-gesture selection
        val invalid = DragSelectionRangeHelper.computeSelectionForRange(
            preGestureSelection = preGesture,
            anchorIndex = -1,
            hoveredIndex = 2,
            itemPathAt = { idx -> items.getOrNull(idx) }
        )
        assertEquals(preGesture, invalid)
    }

    @Test
    fun internalFolderDropPolicy_validatesValidSelfDescendantSameParentAndRestrictedDrops() {
        val root = tempFolder.newFolder("storage")
        val folderA = File(root, "FolderA").apply { mkdirs() }
        val subOfA = File(folderA, "Nested").apply { mkdirs() }
        val folderB = File(root, "FolderB").apply { mkdirs() }
        val fileInA = File(folderA, "report.pdf").apply { writeText("pdf") }
        val fileAlreadyInB = File(folderB, "notes.txt").apply { writeText("txt") }

        // Self-drop of FolderA onto FolderA is rejected
        val selfDrop = InternalFolderDropPolicy.evaluate(
            sourcePaths = listOf(folderA.absolutePath),
            destinationDir = folderA,
            canWriteDestination = true
        )
        assertFalse(selfDrop.allowed)

        // Descendant drop of FolderA into FolderA/Nested is rejected
        val descendantDrop = InternalFolderDropPolicy.evaluate(
            sourcePaths = listOf(folderA.absolutePath),
            destinationDir = subOfA,
            canWriteDestination = true
        )
        assertFalse(descendantDrop.allowed)

        // Mixed batch where one item is already in FolderB filters out same-parent no-op
        val mixedDrop = InternalFolderDropPolicy.evaluate(
            sourcePaths = listOf(fileInA.absolutePath, fileAlreadyInB.absolutePath),
            destinationDir = folderB,
            canWriteDestination = true
        )
        assertTrue(mixedDrop.allowed)
        assertEquals(listOf(fileInA.absolutePath), mixedDrop.movablePaths)

        // Same-parent-only drop is rejected cleanly
        val sameParentOnly = InternalFolderDropPolicy.evaluate(
            sourcePaths = listOf(fileAlreadyInB.absolutePath),
            destinationDir = folderB,
            canWriteDestination = true
        )
        assertFalse(sameParentOnly.allowed)

        // Trash, SAF, restricted Android/data, and read-only destinations are rejected
        val trashDir = File("/storage/emulated/0/.FileClawTrash")
        assertFalse(
            InternalFolderDropPolicy.evaluate(
                sourcePaths = listOf(fileInA.absolutePath),
                destinationDir = trashDir,
                canWriteDestination = true
            ).allowed
        )
        assertFalse(
            InternalFolderDropPolicy.evaluate(
                sourcePaths = listOf(fileInA.absolutePath),
                destinationDir = folderB,
                isSafDirectory = true,
                canWriteDestination = true
            ).allowed
        )
        assertFalse(
            InternalFolderDropPolicy.evaluate(
                sourcePaths = listOf(fileInA.absolutePath),
                destinationDir = File("/storage/emulated/0/Android/data"),
                canWriteDestination = true,
                sdkInt = android.os.Build.VERSION_CODES.R
            ).allowed
        )
        assertFalse(
            InternalFolderDropPolicy.evaluate(
                sourcePaths = listOf(fileInA.absolutePath),
                destinationDir = folderB,
                canWriteDestination = false
            ).allowed
        )

        // Cross-app drag helper excludes folders and respects allowCrossAppDrop flag
        assertEquals(
            listOf(fileInA),
            InternalFolderDropPolicy.filterCrossAppShareableFiles(
                files = listOf(folderA, fileInA),
                allowCrossAppDrop = true
            )
        )
        assertTrue(
            InternalFolderDropPolicy.filterCrossAppShareableFiles(
                files = listOf(fileInA),
                allowCrossAppDrop = false
            ).isEmpty()
        )
    }

    @Test
    fun dragPreviewClassifier_assignsExpectedKindsAndMultiItemPreview() {
        val dir = tempFolder.newFolder("Albums")
        val doc = tempFolder.newFile("readme.md")
        val img = tempFolder.newFile("photo.jpg")
        val vid = tempFolder.newFile("clip.mp4")
        val aud = tempFolder.newFile("song.mp3")
        val apk = tempFolder.newFile("app.apk")

        assertEquals(DragPreviewKind.DOCUMENT, DragPreviewClassifier.classify(emptyList()).kind)
        assertEquals(DragPreviewKind.FOLDER, DragPreviewClassifier.classify(listOf(dir)).kind)
        assertEquals(DragPreviewKind.IMAGE, DragPreviewClassifier.classify(listOf(img)).kind)
        assertEquals(DragPreviewKind.VIDEO, DragPreviewClassifier.classify(listOf(vid)).kind)
        assertEquals(DragPreviewKind.AUDIO, DragPreviewClassifier.classify(listOf(aud)).kind)
        assertEquals(DragPreviewKind.APK, DragPreviewClassifier.classify(listOf(apk)).kind)
        assertEquals(DragPreviewKind.DOCUMENT, DragPreviewClassifier.classify(listOf(doc)).kind)

        val multi = DragPreviewClassifier.classify(listOf(doc, img, vid))
        assertEquals(DragPreviewKind.MULTI_STACK, multi.kind)
        assertEquals(3, multi.itemCount)
        assertNotNull(multi.previewFile)
        assertEquals(img.absolutePath, multi.previewFile?.absolutePath)
    }
}
