package com.example.data.filemanager

import com.example.domain.filemanager.BoundedLruCache
import com.example.domain.filemanager.StorageCategory
import com.example.ui.filemanager.FileManagerCategory
import com.example.ui.filemanager.FileManagerRoute
import com.example.ui.filemanager.FileManagerRouteStackSerializer
import com.example.ui.filemanager.FileSortOption
import com.example.ui.filemanager.MediaEntry
import com.example.ui.filemanager.PhotoAlbum
import com.example.ui.filemanager.resolveBreadcrumbPopStack
import com.example.utils.ApkIconModel
import com.example.utils.AudioAlbumArtModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PagingScrollAndCacheOptimizationTest {

    @Test
    fun mediaStoreQueryBuilder_branchesByApiLevelAndBuildsQueries() {
        assertFalse(MediaStoreQueryBuilder.shouldUseApi30QueryBundle(26))
        assertFalse(MediaStoreQueryBuilder.shouldUseApi30QueryBundle(29))
        assertTrue(MediaStoreQueryBuilder.shouldUseApi30QueryBundle(30))
        assertTrue(MediaStoreQueryBuilder.shouldUseApi30QueryBundle(34))

        val (col, asc) = MediaStoreQueryBuilder.resolveSortColumnAndDirection(FileSortOption.DATE_DESC)
        assertFalse(asc)
        assertEquals(
            "$col DESC, _id DESC LIMIT 120 OFFSET 240",
            MediaStoreQueryBuilder.buildLegacySortOrderWithLimit(col, asc, limit = 120, offset = 240)
        )
        assertEquals(listOf(col, "_id"), MediaStoreQueryBuilder.buildSortColumns(col))
        assertEquals(listOf("_id"), MediaStoreQueryBuilder.buildSortColumns("_id"))

        val (sel, args) = MediaStoreQueryBuilder.buildExtensionAndMimeSelection(
            extensions = listOf("pdf", ".epub"),
            mimeTypes = listOf("application/pdf")
        )
        assertTrue(sel!!.contains("IN (?)"))
        assertTrue(sel.contains("LIKE ?"))
        assertEquals(listOf("application/pdf", "%.pdf", "%.epub"), args)

        assertEquals(120, MediaStoreQueryBuilder.computeNextOffsetKey(offset = 0, loadedCount = 120, requestedLimit = 120))
        assertNull(MediaStoreQueryBuilder.computeNextOffsetKey(offset = 120, loadedCount = 45, requestedLimit = 120))
        assertNull(MediaStoreQueryBuilder.computeNextOffsetKey(offset = 0, loadedCount = 0, requestedLimit = 120))
    }

    @Test
    fun mediaStoreQueryBuilder_buildAlbumSelectionHandlesAllBucketsAndPaths() {
        val allAlbum = PhotoAlbum(
            id = "__ALL_PHOTOS__",
            name = "All Photos",
            folderPath = "",
            coverPath = "",
            coverUri = null,
            count = 10,
            latestModified = 0L
        )
        val (allSel, allArgs) = MediaStoreQueryBuilder.buildAlbumSelection(allAlbum)
        assertNull(allSel)
        assertTrue(allArgs.isEmpty())

        val bucketAlbum = PhotoAlbum(
            id = "98765",
            name = "Camera",
            folderPath = "/storage/emulated/0/DCIM/Camera",
            coverPath = "",
            coverUri = null,
            count = 5,
            latestModified = 0L,
            bucketId = "98765"
        )
        val (bucketSel, bucketArgs) = MediaStoreQueryBuilder.buildAlbumSelection(bucketAlbum)
        assertTrue(bucketSel!!.contains("bucket_id = ?"))
        assertEquals(listOf("98765"), bucketArgs)
    }

    @Test
    fun fileSystemBrowser_nextVisibleChunkLimitAdvancesOnlyNearEndOfSlice() {
        assertEquals(0, FileSystemBrowser.nextVisibleChunkLimit(totalCount = 0, currentLimit = 0, lastVisibleIndex = 0))
        assertEquals(120, FileSystemBrowser.nextVisibleChunkLimit(totalCount = 500, currentLimit = 120, lastVisibleIndex = 40))
        assertEquals(240, FileSystemBrowser.nextVisibleChunkLimit(totalCount = 500, currentLimit = 120, lastVisibleIndex = 100))
        assertEquals(260, FileSystemBrowser.nextVisibleChunkLimit(totalCount = 260, currentLimit = 240, lastVisibleIndex = 230))
    }

    @Test
    fun resolveBreadcrumbPopStack_popsExistingAncestorInsteadOfPushingDuplicate() {
        val root = FileManagerRoute.FolderBrowser("/storage/emulated/0", "Internal Storage")
        val download = FileManagerRoute.FolderBrowser("/storage/emulated/0/Download", "Download")
        val nested = FileManagerRoute.FolderBrowser("/storage/emulated/0/Download/Invoices", "Invoices")
        val stack = listOf(FileManagerRoute.Dashboard, root, download, nested)

        val poppedToDownload = resolveBreadcrumbPopStack(
            currentStack = stack,
            targetPath = "/storage/emulated/0/Download",
            targetTitle = "Download"
        )
        assertEquals(listOf(FileManagerRoute.Dashboard, root, download), poppedToDownload)

        val poppedToRoot = resolveBreadcrumbPopStack(
            currentStack = stack,
            targetPath = "/storage/emulated/0",
            targetTitle = "Internal Storage"
        )
        assertEquals(listOf(FileManagerRoute.Dashboard, root), poppedToRoot)

        // Jumping to an intermediate folder not yet in stack replaces below common ancestor cleanly
        val deepOnlyStack = listOf(FileManagerRoute.Dashboard, root, nested)
        val jumpedToDownload = resolveBreadcrumbPopStack(
            currentStack = deepOnlyStack,
            targetPath = "/storage/emulated/0/Download",
            targetTitle = "Download"
        )
        assertEquals(listOf(FileManagerRoute.Dashboard, root, download), jumpedToDownload)
    }

    @Test
    fun routeSerializationAndStateKeys_preserveBucketIdAndDistinctKeys() {
        val album = PhotoAlbum(
            id = "123",
            name = "Screenshots",
            folderPath = "/storage/emulated/0/Pictures/Screenshots",
            coverPath = "/storage/emulated/0/Pictures/Screenshots/a.png",
            coverUri = "content://media/external/images/media/1",
            count = 12,
            latestModified = 999L,
            bucketId = "123"
        )
        val stack = listOf(
            FileManagerRoute.Dashboard,
            FileManagerRoute.AlbumPhotos(album),
            FileManagerRoute.CategoryList(FileManagerCategory.APKS),
            FileManagerRoute.FolderBrowser("/storage/emulated/0/Download", "Download")
        )
        val roundTripped = FileManagerRouteStackSerializer.fromJson(FileManagerRouteStackSerializer.toJson(stack))
        assertEquals(stack, roundTripped)
        assertEquals(4, stack.map { it.stateKey() }.toSet().size)
    }

    @Test
    fun classifyChangedUri_detectsSpecificMediaCategoriesAndFallsBackWhenUnclear() {
        assertEquals(
            StorageCategory.IMAGES,
            MediaStoreCategoryEngine.classifyChangedUri("content://media/external/images/media/45")
        )
        assertEquals(
            StorageCategory.VIDEOS,
            MediaStoreCategoryEngine.classifyChangedUri("content://media/external/video/media/99")
        )
        assertEquals(
            StorageCategory.AUDIO,
            MediaStoreCategoryEngine.classifyChangedUri("content://media/external/audio/media/12")
        )
        assertNull(MediaStoreCategoryEngine.classifyChangedUri("content://media/external/file/888"))
        assertNull(MediaStoreCategoryEngine.classifyChangedUri(null))
    }

    @Test
    fun coilThumbnailModels_includeLastModifiedInCacheIdentity() {
        val apkA = ApkIconModel(path = "/sdcard/Download/app.apk", lastModifiedMs = 1_000L)
        val apkB = ApkIconModel(path = "/sdcard/Download/app.apk", lastModifiedMs = 2_000L)
        assertNotEquals(apkA, apkB)

        val audioA = AudioAlbumArtModel(
            path = "/sdcard/Music/song.mp3",
            contentUri = "content://media/external/audio/media/5",
            lastModifiedMs = 100L
        )
        val audioB = AudioAlbumArtModel(
            path = "/sdcard/Music/song.mp3",
            contentUri = "content://media/external/audio/media/5",
            lastModifiedMs = 200L
        )
        assertNotEquals(audioA, audioB)
    }

    @Test
    fun mediaStoreEntriesPagingSource_deduplicatesByIdAcrossPages() {
        fun entry(id: Long, name: String) = MediaEntry(
            id = id,
            name = name,
            path = "/storage/emulated/0/Download/$name",
            contentUri = if (id > 0L) "content://media/external/file/$id" else null,
            size = 1024L,
            dateModified = 1000L
        )
        val seenIds = HashSet<Long>()
        val page1 = MediaStoreEntriesPagingSource.deduplicateById(
            listOf(entry(10L, "a.jpg"), entry(11L, "b.jpg"), entry(10L, "a-dup.jpg")),
            seenIds
        )
        assertEquals(listOf(10L, 11L), page1.map { it.id })

        val page2 = MediaStoreEntriesPagingSource.deduplicateById(
            listOf(entry(11L, "b-overlap.jpg"), entry(12L, "c.jpg"), entry(0L, "filesystem-fallback.jpg")),
            seenIds
        )
        assertEquals(listOf(12L, 0L), page2.map { it.id })
    }

    @Test
    fun boundedLruCache_evictsLeastRecentlyUsedAndFiresOnEvictOnCapacityAndRemoval() {
        val evictedKeys = mutableListOf<String>()
        val cache = BoundedLruCache<String, Int>(maxEntries = 6) { key, _ ->
            evictedKeys += key
        }
        (1..6).forEach { i -> cache.put("route_$i", i) }
        // Touch route_1 so route_2 becomes the least recently used entry
        assertEquals(1, cache.get("route_1"))

        // Adding route_7 should evict route_2, not route_1
        cache.put("route_7", 7)
        assertEquals(6, cache.size())
        assertEquals(listOf("route_2"), evictedKeys)
        assertNull(cache.peek("route_2"))
        assertEquals(1, cache.peek("route_1"))

        // Explicit removal on route pop also triggers onEvict (e.g. child scope cancellation)
        cache.remove("route_7")
        assertEquals(listOf("route_2", "route_7"), evictedKeys)
        assertEquals(5, cache.size())
    }
}
