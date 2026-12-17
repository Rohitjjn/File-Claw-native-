package com.example.core.filemanager

import android.content.ContextWrapper
import androidx.paging.PagingSource
import com.example.core.archive.ArchiveActionHelper
import com.example.data.filemanager.MediaStoreEntriesPagingSource
import com.example.data.filemanager.MediaStorePagingTarget
import com.example.ui.component.FileTypeIconPaletteRegistry
import com.example.ui.component.VideoThumbnailCachePolicy
import com.example.ui.component.resolveFileIconFamily
import com.example.ui.filemanager.ApkInstallTab
import com.example.ui.filemanager.FileManagerCategory
import com.example.ui.filemanager.FileSortOption
import com.example.ui.filemanager.MediaEntry
import com.example.ui.filemanager.PermanentDeleteDialogPolicy
import com.example.ui.filemanager.SystemAppEntry
import com.example.ui.filemanager.SystemAppsPolicy
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class Round12FeaturesTest {

    @Rule
    @JvmField
    val tempFolder = TemporaryFolder()

    @Test
    fun `Package B - all 6 categories sort newest-first via MediaStoreEntriesPagingSource before and after refresh`() = runBlocking {
        val dummyContext = ContextWrapper(null)
        for (category in FileManagerCategory.entries) {
            val ext = when (category) {
                FileManagerCategory.PHOTOS -> "jpg"
                FileManagerCategory.VIDEOS -> "mp4"
                FileManagerCategory.AUDIO -> "mp3"
                FileManagerCategory.DOCUMENTS -> "pdf"
                FileManagerCategory.APKS -> "apk"
                FileManagerCategory.ARCHIVES -> "zip"
            }
            val unsortedSeed = listOf(
                MediaEntry(
                    id = 101L,
                    name = "oldest.$ext",
                    path = "/storage/emulated/0/Download/oldest.$ext",
                    contentUri = "content://media/external/file/101",
                    size = 100L,
                    dateModified = 1_000L
                ),
                MediaEntry(
                    id = 102L,
                    name = "newest.$ext",
                    path = "/storage/emulated/0/Download/newest.$ext",
                    contentUri = "content://media/external/file/102",
                    size = 200L,
                    dateModified = 3_000L
                ),
                MediaEntry(
                    id = 103L,
                    name = "middle.$ext",
                    path = "/storage/emulated/0/Download/middle.$ext",
                    contentUri = "content://media/external/file/103",
                    size = 150L,
                    dateModified = 2_000L
                )
            )

            val initialSource = MediaStoreEntriesPagingSource(
                context = dummyContext,
                target = MediaStorePagingTarget.Category(category),
                sortOption = FileSortOption.DATE_DESC,
                pageQueryOverride = { _, spec ->
                    assertFalse("DATE_DESC must request descending order for $category", spec.ascending)
                    val sqlSorted = unsortedSeed.sortedByDescending { it.dateModified }
                    MediaStoreEntriesPagingSource.PageQueryResult(
                        entries = sqlSorted,
                        cursorRowCount = sqlSorted.size
                    )
                }
            )

            val initialPage = initialSource.load(
                PagingSource.LoadParams.Refresh(key = null, loadSize = 120, placeholdersEnabled = false)
            ) as PagingSource.LoadResult.Page
            assertEquals(
                "Initial DATE_DESC order mismatch for $category",
                listOf(3_000L, 2_000L, 1_000L),
                initialPage.data.map { it.dateModified }
            )

            initialSource.invalidate()

            val updatedSeed = unsortedSeed + MediaEntry(
                id = 104L,
                name = "just_added.$ext",
                path = "/storage/emulated/0/Download/just_added.$ext",
                contentUri = "content://media/external/file/104",
                size = 300L,
                dateModified = 4_000L
            )
            val refreshedSource = MediaStoreEntriesPagingSource(
                context = dummyContext,
                target = MediaStorePagingTarget.Category(category),
                sortOption = FileSortOption.DATE_DESC,
                pageQueryOverride = { _, spec ->
                    assertFalse("DATE_DESC must remain descending after refresh for $category", spec.ascending)
                    val sqlSorted = updatedSeed.sortedByDescending { it.dateModified }
                    MediaStoreEntriesPagingSource.PageQueryResult(
                        entries = sqlSorted,
                        cursorRowCount = sqlSorted.size
                    )
                }
            )
            val refreshedPage = refreshedSource.load(
                PagingSource.LoadParams.Refresh(key = null, loadSize = 120, placeholdersEnabled = false)
            ) as PagingSource.LoadResult.Page
            assertEquals(
                "Post-refresh DATE_DESC order mismatch for $category",
                listOf(4_000L, 3_000L, 2_000L, 1_000L),
                refreshedPage.data.map { it.dateModified }
            )
        }
    }

    @Test
    fun `Package C - VideoThumbnailCachePolicy produces deterministic keys, invalidates on mtime, and avoids orange`() {
        val key1 = VideoThumbnailCachePolicy.cacheKey(
            contentUri = "content://media/external/video/media/42",
            path = "/storage/emulated/0/Movies/clip.mp4",
            lastModifiedMs = 1_700_000_000_000L
        )
        val key2 = VideoThumbnailCachePolicy.cacheKey(
            contentUri = "content://media/external/video/media/42",
            path = "/storage/emulated/0/Movies/clip.mp4",
            lastModifiedMs = 1_700_000_000_000L
        )
        assertEquals(key1, key2)

        val keyModified = VideoThumbnailCachePolicy.cacheKey(
            contentUri = "content://media/external/video/media/42",
            path = "/storage/emulated/0/Movies/clip.mp4",
            lastModifiedMs = 1_700_000_099_000L
        )
        assertNotEquals(key1, keyModified)

        val pathFallbackKey = VideoThumbnailCachePolicy.cacheKey(
            contentUri = null,
            path = "/storage/emulated/0/Movies/offline.mp4",
            lastModifiedMs = 5000L
        )
        assertTrue(pathFallbackKey.contains("/storage/emulated/0/Movies/offline.mp4"))
        assertEquals(0xFF1E293B.toInt(), VideoThumbnailCachePolicy.VIDEO_PLACEHOLDER_ARGB)
    }

    @Test
    fun `Package F - FileTypeIconPaletteRegistry classifies common extensions cleanly with zero orange hexes`() {
        val expectedFamilies = mapOf(
            "pdf" to "ADOBE_PDF",
            "doc" to "MS_WORD",
            "docx" to "MS_WORD",
            "xls" to "MS_EXCEL",
            "xlsx" to "MS_EXCEL",
            "csv" to "MS_EXCEL",
            "ppt" to "MS_POWERPOINT",
            "pptx" to "MS_POWERPOINT",
            "md" to "MARKDOWN",
            "txt" to "TEXT",
            "apk" to "APK",
            "zip" to "ARCHIVE",
            "rar" to "ARCHIVE",
            "7z" to "ARCHIVE",
            "tar.gz" to "ARCHIVE",
            "jpg" to "IMAGE",
            "png" to "IMAGE",
            "webp" to "IMAGE",
            "gif" to "IMAGE",
            "json" to "CODE",
            "xml" to "CODE",
            "html" to "CODE",
            "css" to "CODE",
            "js" to "CODE",
            "kt" to "CODE",
            "mp3" to "AUDIO",
            "wav" to "AUDIO",
            "flac" to "AUDIO",
            "m4a" to "AUDIO",
            "ogg" to "AUDIO",
            "mp4" to "VIDEO",
            "mkv" to "VIDEO",
            "avi" to "VIDEO",
            "unknownext" to "OTHER"
        )
        expectedFamilies.forEach { (ext, family) ->
            assertEquals("Unexpected family for .$ext", family, resolveFileIconFamily(ext))
        }

        val forbiddenOrangeHexes = setOf(
            0xFFFF9A00L, 0xFFFF8F6BL, 0xFFD24726L, 0xFFC43E1CL,
            0xFFCC785CL, 0xFFE86C3AL, 0xFF8D6E4EL, 0xFFFDD663L,
            0xFFFF9800L, 0xFFE65100L, 0xFFF97316L, 0xFFEA580CL
        )
        val paletteHexes = FileTypeIconPaletteRegistry.allPaletteHexValues()
        assertTrue(paletteHexes.none { it in forbiddenOrangeHexes })
    }

    @Test
    fun `Package G - SystemAppsPolicy classifies, formats, and sorts system apps cleanly`() {
        assertEquals(listOf(ApkInstallTab.NOT_INSTALLED, ApkInstallTab.INSTALLED, ApkInstallTab.SYSTEM), ApkInstallTab.entries)
        assertTrue(SystemAppsPolicy.isSystemAppFlags(SystemAppsPolicy.FLAG_SYSTEM_MASK))
        assertFalse(SystemAppsPolicy.isSystemAppFlags(0))
        assertEquals("package:com.android.settings", SystemAppsPolicy.buildAppInfoSettingsUriString("com.android.settings"))

        val apps = listOf(
            SystemAppEntry(packageName = "com.android.z", label = "Zebra", versionName = "2.0", sizeBytes = 500L, lastUpdateTimeMs = 10L),
            SystemAppEntry(packageName = "com.android.a", label = "Alpha", versionName = "1.0", sizeBytes = 1500L, lastUpdateTimeMs = 30L),
            SystemAppEntry(packageName = "com.android.m", label = "Middle", versionName = "1.5", sizeBytes = 1000L, lastUpdateTimeMs = 20L)
        )
        assertEquals(
            listOf("Alpha", "Middle", "Zebra"),
            SystemAppsPolicy.sortSystemApps(apps, FileSortOption.NAME_ASC).map { it.label }
        )
        assertEquals(
            listOf("Alpha", "Middle", "Zebra"),
            SystemAppsPolicy.sortSystemApps(apps, FileSortOption.DATE_DESC).map { it.label }
        )
        assertEquals(
            listOf("Alpha", "Middle", "Zebra"),
            SystemAppsPolicy.sortSystemApps(apps, FileSortOption.SIZE_DESC).map { it.label }
        )
        val shareText = SystemAppsPolicy.buildSystemAppShareText(apps[1])
        assertTrue(shareText.contains("Alpha v1.0"))
        assertTrue(shareText.contains("com.android.a"))
    }

    @Test
    fun `Package H - ArchiveActionHelper resolves quick parent root and extract progress percent`() {
        val parentDir = tempFolder.newFolder("Downloads")
        val archive = File(parentDir, "bundle.zip").apply { writeText("zip") }
        val quickRoot = ArchiveActionHelper.resolveQuickExtractParentRoot(archiveFile = archive)
        assertEquals("Parent folder" to parentDir, quickRoot)
        assertEquals(null, ArchiveActionHelper.resolveQuickExtractParentRoot(archiveFile = null))

        assertEquals(
            50,
            ArchiveActionHelper.computeExtractProgressPercent(
                processedEntries = 1,
                totalEntries = 4,
                bytesExtracted = 512L,
                totalBytes = 1024L
            )
        )
        assertEquals(
            75,
            ArchiveActionHelper.computeExtractProgressPercent(
                processedEntries = 3,
                totalEntries = 4,
                bytesExtracted = 0L,
                totalBytes = 0L
            )
        )
    }

    @Test
    fun `Package I - PermanentDeleteDialogPolicy formats single, multi-file, and empty trash copy`() {
        assertEquals("Delete 1 file permanently?", PermanentDeleteDialogPolicy.formatTitle(1, isEmptyTrash = false))
        assertEquals("Delete 4 files permanently?", PermanentDeleteDialogPolicy.formatTitle(4, isEmptyTrash = false))
        assertEquals("Empty Trash?", PermanentDeleteDialogPolicy.formatTitle(0, isEmptyTrash = true))

        assertEquals("This is permanent and cannot be undone.", PermanentDeleteDialogPolicy.formatSubtitle(isEmptyTrash = false))
        assertEquals(
            "All items in Recently deleted will be removed permanently.",
            PermanentDeleteDialogPolicy.formatSubtitle(isEmptyTrash = true)
        )
        assertEquals("Delete forever", PermanentDeleteDialogPolicy.confirmLabel(isEmptyTrash = false))
        assertEquals("Empty Trash", PermanentDeleteDialogPolicy.confirmLabel(isEmptyTrash = true))
        assertEquals(listOf("jpg", "docx", "mp3", "zip"), PermanentDeleteDialogPolicy.cyclingExtensions)
    }
}
