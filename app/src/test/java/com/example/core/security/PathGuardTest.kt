package com.example.core.security

import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class PathGuardTest {
    private lateinit var dir: File

    @Before fun setUp() { dir = Files.createTempDirectory("pg").toFile() }
    @After fun tearDown() { dir.deleteRecursively() }

    @Test fun sanitizeStripsSeparatorsControlsAndDots() {
        assertEquals("c.txt", PathGuard.sanitizeFileName("a/b\\c.txt"))
        assertEquals("passwd", PathGuard.sanitizeFileName("../../passwd"))
        assertEquals("fallback", PathGuard.sanitizeFileName("..", "fallback"))
        assertEquals("fallback", PathGuard.sanitizeFileName("", "fallback"))
        assertEquals("fallback", PathGuard.sanitizeFileName(null, "fallback"))
        assertEquals("fallback", PathGuard.sanitizeFileName("///", "fallback"))
        assertEquals("a_b.txt", PathGuard.sanitizeFileName("a\u0000b.txt"))
        assertEquals("report.pdf", PathGuard.sanitizeFileName("  report.pdf  "))
        assertEquals("a_b_.txt", PathGuard.sanitizeFileName("a:b*.txt"))
    }

    @Test fun sanitizeBoundsLengthKeepingExtension() {
        val s = PathGuard.sanitizeFileName("x".repeat(400) + ".pdf")
        assertEquals(120, s.length)
        assertTrue(s.endsWith(".pdf"))
        val noExt = PathGuard.sanitizeFileName("y".repeat(400))
        assertEquals(120, noExt.length)
    }

    @Test fun uniqueFileAddsCounter() {
        assertEquals("a.txt", PathGuard.uniqueFile(dir, "a.txt").name)
        File(dir, "a.txt").writeText("1")
        assertEquals("a (1).txt", PathGuard.uniqueFile(dir, "a.txt").name)
        File(dir, "a (1).txt").writeText("1")
        assertEquals("a (2).txt", PathGuard.uniqueFile(dir, "a.txt").name)
        File(dir, "noext").writeText("1")
        assertEquals("noext (1)", PathGuard.uniqueFile(dir, "noext").name)
    }

    @Test fun isInsideResolvesDotDotAndSymlinks() {
        val sub = File(dir, "sub").also { it.mkdirs() }
        assertTrue(PathGuard.isInside(dir, File(sub, "f.txt")))
        assertTrue(PathGuard.isInside(dir, dir))
        assertFalse(PathGuard.isInside(sub, File(sub, "../outside.txt")))
        assertFalse(PathGuard.isInside(sub, dir))
        val sibling = File(dir, "sub2").also { it.mkdirs() }
        assertFalse("prefix match must not count", PathGuard.isInside(sub, sibling))
        val link = File(sub, "link")
        try {
            Files.createSymbolicLink(link.toPath(), dir.toPath())
            assertFalse(PathGuard.isInside(sub, File(link, "x")))
        } catch (e: UnsupportedOperationException) {
            // platform without symlinks
        }
    }

    @Test fun cacheKeysAreStableAndDistinct() {
        assertEquals(PathGuard.cacheKey("/a/b"), PathGuard.cacheKey("/a/b"))
        assertFalse(PathGuard.cacheKey("/a/b") == PathGuard.cacheKey("/a/c"))
        assertEquals(24, PathGuard.cacheKey("x").length)
    }

    @Test fun evaluateMutationTargetBlocksSystemAndScopedRestrictedRootsButAllowsAndroidMedia() {
        assertFalse(PathGuard.evaluateMutationTarget(File("/"), PathMutationOp.DELETE).allowed)
        assertFalse(PathGuard.evaluateMutationTarget(File("/system/bin/sh"), PathMutationOp.DELETE).allowed)
        assertFalse(PathGuard.evaluateMutationTarget(File("/data/data/com.example/files/a.txt"), PathMutationOp.DELETE).allowed)

        assertFalse(PathGuard.evaluateMutationTarget(File("/storage/emulated/0/Android"), PathMutationOp.CREATE_FOLDER).allowed)
        assertFalse(PathGuard.evaluateMutationTarget(File("/storage/emulated/0/Android/data/com.foo/files/doc.pdf"), PathMutationOp.DELETE).allowed)
        assertFalse(PathGuard.evaluateMutationTarget(File("/storage/emulated/0/Android/obb/com.foo/main.obb"), PathMutationOp.EXTRACT_DEST).allowed)
        assertFalse(PathGuard.evaluateMutationTarget(File("/storage/emulated/0/Android/custom"), PathMutationOp.CREATE_FOLDER).allowed)

        assertTrue(
            PathGuard.evaluateMutationTarget(
                File("/storage/emulated/0/Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images/IMG-1.jpg"),
                PathMutationOp.DELETE
            ).allowed
        )
        assertTrue(
            PathGuard.evaluateMutationTarget(
                File("/storage/emulated/0/Android/media"),
                PathMutationOp.CREATE_FOLDER
            ).allowed
        )
    }

    @Test fun evaluateMutationTargetEnforcesPrivateSafeAndTrashOpScope() {
        val safeRoot = File(dir, "private_safe")
        val trashRoot = File(dir, "file_trash")
        val trashItem = File(trashRoot, "deleted.pdf")
        val hiddenTrashRoot = File("/storage/emulated/0/.FileClawTrash")
        val hiddenTrashItem = File("/storage/emulated/0/.FileClawTrash/photo.jpg")
        val protected = listOf(safeRoot, trashRoot)

        assertFalse(PathGuard.evaluateMutationTarget(File(safeRoot, "secret.fcv"), PathMutationOp.DELETE, protected).allowed)
        assertFalse(PathGuard.evaluateMutationTarget(File(dir, "safe_preview_tmp/a.pdf"), PathMutationOp.MOVE_TO_SAFE, protected).allowed)

        assertFalse(PathGuard.evaluateMutationTarget(trashRoot, PathMutationOp.DELETE, protected).allowed)
        assertFalse(PathGuard.evaluateMutationTarget(trashItem, PathMutationOp.DELETE, protected).allowed)
        assertFalse(PathGuard.evaluateMutationTarget(trashRoot, PathMutationOp.PURGE_TRASH_ITEM, protected).allowed)
        assertFalse(PathGuard.evaluateMutationTarget(hiddenTrashRoot, PathMutationOp.RESTORE_TRASH_ITEM, protected).allowed)

        assertTrue(PathGuard.evaluateMutationTarget(trashItem, PathMutationOp.PURGE_TRASH_ITEM, protected).allowed)
        assertTrue(PathGuard.evaluateMutationTarget(trashItem, PathMutationOp.RESTORE_TRASH_ITEM, protected).allowed)
        assertTrue(PathGuard.evaluateMutationTarget(hiddenTrashItem, PathMutationOp.PURGE_TRASH_ITEM, protected).allowed)
        assertTrue(PathGuard.evaluateMutationTarget(hiddenTrashItem, PathMutationOp.RESTORE_TRASH_ITEM, protected).allowed)

        var threwSecurity = false
        try {
            PathGuard.requireMutationAllowed(File("/storage/emulated/0/Android/data/com.foo"), PathMutationOp.EXTRACT_DEST)
        } catch (_: SecurityException) {
            threwSecurity = true
        }
        assertTrue(threwSecurity)
    }
}

