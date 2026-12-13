package com.example.ui.filemanager

import com.example.data.filemanager.ArchiveExtractor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class FileManagerCategoryGridLogicTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun documentClassificationAndAccentColors_areAccurateAndOrangeFree() {
        assertEquals(DocTileKind.PDF, CategoryGridVisualLogic.classifyDocumentTileKind("pdf", "report.pdf"))
        assertEquals(DocTileKind.WORD, CategoryGridVisualLogic.classifyDocumentTileKind("docx", "notes.docx"))
        assertEquals(DocTileKind.SHEETS, CategoryGridVisualLogic.classifyDocumentTileKind("", "budget.csv"))
        assertEquals(DocTileKind.SLIDES, CategoryGridVisualLogic.classifyDocumentTileKind("pptx", "deck.pptx"))
        assertEquals(DocTileKind.TEXT, CategoryGridVisualLogic.classifyDocumentTileKind("md", "readme.md"))

        // Allowed palette hexes only (Crimson, Cobalt, Emerald, Deep Cobalt, Slate)
        val allowedHexes = setOf(
            0xFFC62828L, 0xFFF87171L,
            0xFF2563EBL, 0xFF60A5FAL,
            0xFF2E7D5BL, 0xFF4ADE80L,
            0xFF1E40AFL, 0xFF3B82F6L,
            0xFF475569L, 0xFF94A3B8L
        )
        DocTileKind.entries.forEach { kind ->
            assertTrue(allowedHexes.contains(CategoryGridVisualLogic.documentAccentHex(kind, isDark = false)))
            assertTrue(allowedHexes.contains(CategoryGridVisualLogic.documentAccentHex(kind, isDark = true)))
        }
    }

    @Test
    fun apkAndArchiveGridFormatters_formatVersionSizeBadgeAndItemCount() {
        assertEquals("v2.4.1 · 1.0 MB", CategoryGridVisualLogic.formatApkGridSubtitle("2.4.1", 1024L * 1024L))
        assertEquals("1.0 MB", CategoryGridVisualLogic.formatApkGridSubtitle("", 1024L * 1024L))

        assertEquals("ZIP", CategoryGridVisualLogic.formatArchiveGridBadge("zip", "backup.zip"))
        assertEquals("TGZ", CategoryGridVisualLogic.formatArchiveGridBadge("gz", "logs.tar.gz"))
        assertEquals("7Z", CategoryGridVisualLogic.formatArchiveGridBadge("", "bundle.7z"))

        assertEquals("2.0 KB · 1 item", CategoryGridVisualLogic.formatArchiveGridSubtitle(2048L, 1))
        assertEquals("2.0 KB · 14 items", CategoryGridVisualLogic.formatArchiveGridSubtitle(2048L, 14))
        assertEquals("2.0 KB", CategoryGridVisualLogic.formatArchiveGridSubtitle(2048L, null))
    }

    @Test
    fun archiveEntryCounter_countsRealZipAndReturnsNullForUnsupported() {
        val zipFile = File(tempFolder.root, "sample.zip")
        ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
            zos.putNextEntry(ZipEntry("a.txt"))
            zos.write("hello".toByteArray())
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("folder/b.txt"))
            zos.write("world".toByteArray())
            zos.closeEntry()
        }
        assertEquals(2, ArchiveExtractor.countArchiveEntriesCached(zipFile))
        // Second call serves cached count
        assertEquals(2, ArchiveExtractor.countArchiveEntriesCached(zipFile))

        val rarFile = File(tempFolder.root, "unsupported.rar").apply { writeText("stub") }
        assertNull(ArchiveExtractor.countArchiveEntriesCached(rarFile))
    }
}
