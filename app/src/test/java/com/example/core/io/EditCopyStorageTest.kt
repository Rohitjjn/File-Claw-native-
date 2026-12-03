package com.example.core.io

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class EditCopyStorageTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun markdownSave_createsWorkingCopyInMdFilesAndLeavesOriginalUntouched() {
        val downloadsDir = tempFolder.newFolder("Downloads")
        val primaryRoot = tempFolder.newFolder("InternalStorage")
        val original = File(downloadsDir, "notes.md").apply { writeText("# Original Heading") }

        val target = EditCopyStorage.resolveSaveDestination(
            sourceFile = original,
            extension = "md",
            preferredRoots = listOf(primaryRoot)
        )

        assertTrue(target.isCopyFlow)
        assertTrue(target.createdNewCopy)
        assertEquals("Md Files", target.folderName)
        assertEquals(
            File(File(primaryRoot, "File Claw/Md Files"), "notes.md").canonicalPath,
            target.file.canonicalPath
        )

        TextSaver.save(target.file, "# Edited Heading")
        assertEquals("# Original Heading", original.readText())
        assertEquals("# Edited Heading", target.file.readText())
    }

    @Test
    fun repeatEditOnWorkingCopy_updatesSameCopyWithoutDuplicationOrBackupBesideOriginal() {
        val downloadsDir = tempFolder.newFolder("Downloads")
        val primaryRoot = tempFolder.newFolder("InternalStorage")
        val original = File(downloadsDir, "todo.txt").apply { writeText("Original line 1") }

        val firstTarget = EditCopyStorage.resolveSaveDestination(
            sourceFile = original,
            extension = "txt",
            preferredRoots = listOf(primaryRoot)
        )
        assertEquals("Txt Files", firstTarget.folderName)
        TextSaver.save(firstTarget.file, "Updated line 1")

        // Editing the opened copy updates that same file in place.
        val secondTargetFromCopy = EditCopyStorage.resolveSaveDestination(
            sourceFile = firstTarget.file,
            extension = "txt",
            preferredRoots = listOf(primaryRoot)
        )
        assertFalse(secondTargetFromCopy.createdNewCopy)
        assertEquals(firstTarget.file.canonicalPath, secondTargetFromCopy.file.canonicalPath)

        // Re-opening and editing from the original link also reuses the same working copy.
        val secondTargetFromLink = EditCopyStorage.resolveSaveDestination(
            sourceFile = original,
            extension = "txt",
            preferredRoots = listOf(primaryRoot),
            linkedCopyPath = firstTarget.file.canonicalPath
        )
        assertFalse(secondTargetFromLink.createdNewCopy)
        assertEquals(firstTarget.file.canonicalPath, secondTargetFromLink.file.canonicalPath)

        TextSaver.save(secondTargetFromLink.file, "Updated line 2")
        assertEquals("Original line 1", original.readText())
        assertEquals("Updated line 2", firstTarget.file.readText())
        assertEquals(listOf("todo.txt"), firstTarget.file.parentFile!!.list()?.toList())
        assertEquals(listOf("todo.txt"), downloadsDir.list()?.toList())
    }

    @Test
    fun nameCollisionInManagedFolder_allocatesUniqueNumberedCopy() {
        val sourceDir = tempFolder.newFolder("SourceB")
        val primaryRoot = tempFolder.newFolder("InternalStorage")
        val mdDir = File(primaryRoot, "File Claw/Md Files").apply { mkdirs() }
        File(mdDir, "readme.md").writeText("From Folder A")
        val externalReadme = File(sourceDir, "readme.md").apply { writeText("From Folder B") }

        val target = EditCopyStorage.resolveSaveDestination(
            sourceFile = externalReadme,
            extension = "md",
            preferredRoots = listOf(primaryRoot)
        )

        assertTrue(target.createdNewCopy)
        assertEquals("readme (1).md", target.file.name)
    }

    @Test
    fun readOnlyPrimaryRoot_fallsBackCleanlyToWritableAppStorageRoot() {
        val sourceDir = tempFolder.newFolder("Downloads")
        val readOnlyRoot = tempFolder.newFolder("ReadOnlyRoot")
        val fallbackRoot = tempFolder.newFolder("AppExternalRoot")
        val original = File(sourceDir, "spec.markdown").apply { writeText("v1") }

        val target = EditCopyStorage.resolveSaveDestination(
            sourceFile = original,
            extension = "markdown",
            preferredRoots = listOf(readOnlyRoot, fallbackRoot),
            dirWritableChecker = { dir -> dir.absolutePath.startsWith(fallbackRoot.absolutePath) }
        )

        assertTrue(target.createdNewCopy)
        assertTrue(target.file.absolutePath.startsWith(fallbackRoot.absolutePath))
        assertTrue(target.file.absolutePath.replace('\\', '/').contains("/File Claw/Md Files/spec.markdown"))
    }

    @Test
    fun nonCopyExtension_staysInPlace() {
        val dir = tempFolder.newFolder("Code")
        val jsonFile = File(dir, "config.json").apply { writeText("{}") }

        assertFalse(EditCopyStorage.isNonDestructiveCopyExtension("json"))
        val target = EditCopyStorage.resolveSaveDestination(
            sourceFile = jsonFile,
            extension = "json",
            preferredRoots = listOf(tempFolder.newFolder("Root"))
        )
        assertFalse(target.isCopyFlow)
        assertEquals(jsonFile.canonicalPath, target.file.canonicalPath)
    }

    @Test
    fun workspaceRegistry_exposesFutureFormatSpecsWhenIncludedAndBuildsSourceLinkKeys() {
        assertEquals(null, EditCopyStorage.workspaceSpecFor("docx", includeDisabled = false))
        val futureWord = EditCopyStorage.workspaceSpecFor("docx", includeDisabled = true)
        assertEquals(EditCopyStorage.WORD_FOLDER_NAME, futureWord?.folderName)
        assertFalse(futureWord?.copyOnSaveEnabled == true)

        val futureSpreadsheet = EditCopyStorage.workspaceSpecFor(".CSV", includeDisabled = true)
        assertEquals(EditCopyStorage.SPREADSHEET_FOLDER_NAME, futureSpreadsheet?.folderName)

        val activeMarkdown = EditCopyStorage.workspaceSpecFor("md")
        assertEquals(EditCopyStorage.MD_FOLDER_NAME, activeMarkdown?.folderName)
        assertTrue(activeMarkdown?.copyOnSaveEnabled == true)

        val sampleFile = tempFolder.newFile("draft.md")
        val keys = EditCopyStorage.sourceLinkKeys(sampleFile, "content://docs/123")
        assertTrue(keys.contains("path:${sampleFile.canonicalPath}"))
        assertTrue(keys.contains(sampleFile.canonicalPath))
        assertTrue(keys.contains("uri:content://docs/123"))
    }
}
