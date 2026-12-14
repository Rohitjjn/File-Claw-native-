package com.example.core.filemanager

import com.example.core.archive.ArchiveActionHelper
import com.example.ui.component.FileTypeIconPaletteRegistry
import com.example.ui.component.resolveFileIconFamily
import com.example.ui.filemanager.MediaGridVisualPolicy
import com.example.ui.filemanager.PermanentDeleteDialogPolicy
import com.example.ui.filemanager.QuickDestinationIconSizes
import com.example.ui.filemanager.SystemAppsPolicy
import com.example.ui.filemanager.TrashShatterPhase
import com.example.ui.filemanager.TrashShatterStateMachine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class Round13FeaturesTest {

    @Rule
    @JvmField
    val tempFolder = TemporaryFolder()

    @Test
    fun `Package A - resolveQuickExtractParentRoot and computeExtractProgressPercent work deterministically`() {
        val downloadsDir = tempFolder.newFolder("Downloads")
        val appCacheDir = tempFolder.newFolder("app_cache")
        val externalArchive = File(downloadsDir, "docs.zip").apply { writeText("stub") }
        val cachedArchive = File(appCacheDir, "temp.zip").apply { writeText("stub") }

        val externalRoot = ArchiveActionHelper.resolveQuickExtractParentRoot(
            archiveFile = externalArchive,
            downloadsDir = downloadsDir,
            appCacheDir = appCacheDir
        )
        assertNotNull(externalRoot)
        assertEquals("Parent folder", externalRoot?.first)
        assertEquals(downloadsDir, externalRoot?.second)

        val internalFallbackRoot = ArchiveActionHelper.resolveQuickExtractParentRoot(
            archiveFile = cachedArchive,
            downloadsDir = downloadsDir,
            appCacheDir = appCacheDir
        )
        assertEquals("Parent folder" to downloadsDir, internalFallbackRoot)
        assertNull(ArchiveActionHelper.resolveQuickExtractParentRoot(null))

        assertEquals(0, ArchiveActionHelper.computeExtractProgressPercent(0, 0, 0L, 0L))
        assertEquals(100, ArchiveActionHelper.computeExtractProgressPercent(5, 5, 2048L, 1024L))
        assertEquals(25, ArchiveActionHelper.computeExtractProgressPercent(1, 4, 0L, 0L))
    }

    @Test
    fun `Package B, C & H - MediaGridVisualPolicy and QuickDestinationIconSizes match exact specs`() {
        assertEquals(28, QuickDestinationIconSizes.ROW_ICON_DP)
        assertEquals(18, QuickDestinationIconSizes.PILL_ICON_DP)

        assertEquals("0 photos", MediaGridVisualPolicy.formatAlbumPhotoCount(-3))
        assertEquals("1 photo", MediaGridVisualPolicy.formatAlbumPhotoCount(1))
        assertEquals("4047 photos", MediaGridVisualPolicy.formatAlbumPhotoCount(4047))

        assertEquals("MP4 · 2.0 MB", MediaGridVisualPolicy.formatVideoMicroCaption(2L * 1024L * 1024L, "mp4"))
        assertEquals("MKV · 512 KB", MediaGridVisualPolicy.formatVideoMicroCaption(512L * 1024L, ".mkv"))
        assertEquals("VIDEO · 0 B", MediaGridVisualPolicy.formatVideoMicroCaption(-10L, ""))

        assertEquals(0, MediaGridVisualPolicy.computeStaggeredFadeDelayMs(0))
        assertEquals(144, MediaGridVisualPolicy.computeStaggeredFadeDelayMs(8))
        assertEquals(0, MediaGridVisualPolicy.computeStaggeredFadeDelayMs(9))
    }

    @Test
    fun `Package E - FileTypeIconPaletteRegistry covers every requested extension with zero orange hexes`() {
        val expected = mapOf(
            "doc" to ("MS_WORD" to "DOC"),
            "docx" to ("MS_WORD" to "DOCX"),
            "xls" to ("MS_EXCEL" to "XLS"),
            "xlsx" to ("MS_EXCEL" to "XLSX"),
            "ppt" to ("MS_POWERPOINT" to "PPT"),
            "pptx" to ("MS_POWERPOINT" to "PPTX"),
            "7z" to ("ARCHIVE" to "7Z"),
            "tar.gz" to ("ARCHIVE" to "TGZ"),
            "rar" to ("ARCHIVE" to "RAR"),
            "mp3" to ("AUDIO" to "MP3"),
            "wav" to ("AUDIO" to "WAV"),
            "flac" to ("AUDIO" to "FLAC"),
            "m4a" to ("AUDIO" to "M4A"),
            "mp4" to ("VIDEO" to "MP4"),
            "mkv" to ("VIDEO" to "MKV"),
            "avi" to ("VIDEO" to "AVI"),
            "jpg" to ("IMAGE" to "JPG"),
            "png" to ("IMAGE" to "PNG"),
            "webp" to ("IMAGE" to "WEBP"),
            "gif" to ("IMAGE" to "GIF"),
            "json" to ("CODE" to "JSON"),
            "xml" to ("CODE" to "XML"),
            "html" to ("CODE" to "HTML"),
            "js" to ("CODE" to "JS"),
            "kt" to ("CODE" to "KT"),
            "apk" to ("APK" to "APK"),
            "" to ("OTHER" to "FILE")
        )
        val allowedHexes = FileTypeIconPaletteRegistry.allPaletteHexValues().toSet()
        expected.forEach { (ext, pair) ->
            val (family, tag) = pair
            val spec = FileTypeIconPaletteRegistry.specForExtension(ext)
            assertEquals("Family mismatch for '$ext'", family, resolveFileIconFamily(ext))
            assertEquals("Tag mismatch for '$ext'", tag, spec.tagText)
            assertTrue("Non-registry light hex for '$ext'", spec.accentLightHex in allowedHexes)
            assertTrue("Non-registry deep hex for '$ext'", spec.accentDeepHex in allowedHexes)
            assertTrue("Non-registry dark hex for '$ext'", spec.darkAccentHex in allowedHexes)
        }
    }

    @Test
    fun `Package F - SystemAppsPolicy disables multi-selection inside System Apps tab`() {
        assertFalse(SystemAppsPolicy.isSelectableInSystemTab())
    }

    @Test
    fun `Package G - TrashShatterStateMachine steps deterministically through IDLE, RISE, and SHATTER without orange`() {
        val totalDurationMs = TrashShatterStateMachine.RISE_DURATION_MS + TrashShatterStateMachine.SHATTER_DURATION_MS
        assertTrue("Total sequence must stay snappy (~1.2s)", totalDurationMs <= 1250L)

        val idle = TrashShatterStateMachine.evaluate(
            phase = TrashShatterPhase.IDLE,
            elapsedMs = 0L,
            extensions = listOf("pdf", "docx", "zip")
        )
        assertEquals(0f, idle.riseAmount, 0.001f)
        assertEquals(0f, idle.cardAlpha, 0.001f)
        assertTrue(idle.fragmentStates.isEmpty())

        val riseMid = TrashShatterStateMachine.evaluate(
            phase = TrashShatterPhase.RISE,
            elapsedMs = TrashShatterStateMachine.RISE_DURATION_MS / 2L,
            extensions = listOf("pdf", "docx", "zip")
        )
        assertTrue(riseMid.riseAmount > 0.5f)
        assertEquals(1f, riseMid.cardAlpha, 0.001f)
        assertTrue(riseMid.fragmentStates.isEmpty())

        val riseEnd = TrashShatterStateMachine.evaluate(
            phase = TrashShatterPhase.RISE,
            elapsedMs = TrashShatterStateMachine.RISE_DURATION_MS,
            extensions = listOf("pdf", "docx", "zip")
        )
        assertEquals(1f, riseEnd.riseAmount, 0.001f)

        val shatterStart = TrashShatterStateMachine.evaluate(
            phase = TrashShatterPhase.SHATTER,
            elapsedMs = 180L,
            extensions = listOf("pdf", "docx", "zip")
        )
        val shatterLate = TrashShatterStateMachine.evaluate(
            phase = TrashShatterPhase.SHATTER,
            elapsedMs = TrashShatterStateMachine.SHATTER_DURATION_MS,
            extensions = listOf("pdf", "docx", "zip")
        )
        assertEquals(0f, shatterStart.cardAlpha, 0.001f)
        assertTrue(shatterStart.fragmentStates.size >= 20)
        assertEquals(shatterStart.fragmentStates.size, shatterLate.fragmentStates.size)

        // Physics progression: fragments spin and drop downward while alpha fades to 0
        assertTrue(shatterLate.fragmentStates.first().alpha <= 0.01f)
        assertTrue(shatterStart.fragmentStates.first().alpha > shatterLate.fragmentStates.first().alpha)
        assertTrue(shatterLate.fragmentStates.first().yFrac > shatterStart.fragmentStates.first().yFrac)

        // Strictly zero orange hexes in shatter shards
        val allowedHexes = FileTypeIconPaletteRegistry.allPaletteHexValues().toSet()
        assertTrue(shatterStart.fragmentStates.all { it.colorHex in allowedHexes })

        // Preserves existing PermanentDeleteDialogPolicy text rules
        assertEquals("Delete forever", PermanentDeleteDialogPolicy.confirmLabel(isEmptyTrash = false))
        assertEquals("Empty Trash", PermanentDeleteDialogPolicy.confirmLabel(isEmptyTrash = true))
    }
}
