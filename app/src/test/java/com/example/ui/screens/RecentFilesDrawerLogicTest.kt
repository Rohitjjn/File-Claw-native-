package com.example.ui.screens

import androidx.paging.PagingSource
import com.example.data.AppRepository
import com.example.data.RecentFileDao
import com.example.data.RecentFileEntity
import com.example.data.SettingDao
import com.example.data.SettingEntity
import com.example.data.filemanager.RecentDeviceFilesHelper
import com.example.data.filemanager.RecentDeviceFilesPagingSource
import com.example.ui.filemanager.MediaEntry
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecentFilesDrawerLogicTest {

    private class FakeRecentFileDao : RecentFileDao {
        private val items = linkedMapOf<Int, RecentFileEntity>()
        private val itemsFlow = MutableStateFlow<List<RecentFileEntity>>(emptyList())
        private var nextId = 1

        private fun emit() {
            itemsFlow.value = items.values.sortedByDescending { it.lastOpened }
        }

        override fun getAllRecentFiles(): Flow<List<RecentFileEntity>> = itemsFlow

        override suspend fun insertRecentFile(file: RecentFileEntity): Long {
            val id = if (file.id > 0) file.id else nextId++
            items[id] = file.copy(id = id)
            emit()
            return id.toLong()
        }

        override suspend fun deleteRecentFileById(id: Int) {
            items.remove(id)
            emit()
        }

        override suspend fun deleteRecentFileByPath(path: String) {
            val keys = items.values.filter { it.path == path }.map { it.id }
            keys.forEach { items.remove(it) }
            emit()
        }

        override suspend fun getRecentFileByPath(path: String): RecentFileEntity? {
            return items.values.firstOrNull { it.path == path }
        }

        override suspend fun getAllRecentFilesDirect(): List<RecentFileEntity> {
            return items.values.toList()
        }

        override suspend fun clearAllRecentFiles() {
            items.clear()
            emit()
        }

        override suspend fun deleteSampleFiles() {
            val keys = items.values.filter { it.isSample }.map { it.id }
            keys.forEach { items.remove(it) }
            emit()
        }

        override suspend fun getRecentFileCount(): Int = items.size

        override suspend fun getOldestFiles(limit: Int): List<RecentFileEntity> {
            return items.values.sortedBy { it.lastOpened }.take(limit)
        }
    }

    private class FakeSettingDao(initial: SettingEntity = SettingEntity(historyLimit = 20)) : SettingDao {
        private val flow = MutableStateFlow<SettingEntity?>(initial)

        override fun getSettingsFlow(): Flow<SettingEntity?> = flow

        override suspend fun getSettingsDirect(): SettingEntity? = flow.value

        override suspend fun insertSettings(settings: SettingEntity) {
            flow.value = settings
        }
    }

    @Test
    fun appRepository_insertRecentFile_isUnlimitedRegardlessOfHistoryLimit() = runBlocking {
        val recentDao = FakeRecentFileDao()
        val settingDao = FakeSettingDao(SettingEntity(historyLimit = 10))
        val repository = AppRepository(recentDao, settingDao)

        for (i in 1..35) {
            repository.insertRecentFile(
                RecentFileEntity(
                    path = "/storage/emulated/0/Download/file_$i.pdf",
                    name = "file_$i.pdf",
                    size = i * 1024L,
                    extension = "pdf",
                    lastOpened = 1_000_000L + i
                )
            )
        }

        val stored = repository.getAllRecentFilesDirect()
        assertEquals(35, stored.size)

        // Updating an existing path preserves stable row without creating a duplicate
        repository.insertRecentFile(
            RecentFileEntity(
                path = "/storage/emulated/0/Download/file_1.pdf",
                name = "file_1.pdf",
                size = 2048L,
                extension = "pdf",
                lastOpened = 9_999_999L
            )
        )
        assertEquals(35, repository.getAllRecentFilesDirect().size)
        assertEquals(9_999_999L, repository.getRecentFileByPath("/storage/emulated/0/Download/file_1.pdf")?.lastOpened)
    }

    @Test
    fun resolveDrawerSectionHeader_switchesCleanlyBetweenModes() {
        assertEquals("OPENED HISTORY", RecentDeviceFilesHelper.resolveDrawerSectionHeader(false))
        assertEquals("RECENT FILES", RecentDeviceFilesHelper.resolveDrawerSectionHeader(true))
    }

    @Test
    fun mergeAndDeduplicateRecentFiles_filtersTrashHiddenSortsDescendingAndUncapped() {
        val mediaRows = mutableListOf<MediaEntry>()
        for (i in 1..220) {
            mediaRows.add(
                MediaEntry(
                    id = i.toLong(),
                    name = "photo_$i.jpg",
                    path = "/storage/emulated/0/Pictures/photo_$i.jpg",
                    contentUri = "content://media/external/images/media/$i",
                    size = 4096L,
                    dateModified = 10_000L + i
                )
            )
        }
        // Trash and hidden items must be excluded
        mediaRows.add(
            MediaEntry(
                id = 999L,
                name = "trashed.pdf",
                path = "/storage/emulated/0/.FileClawTrash/trashed.pdf",
                contentUri = null,
                size = 100L,
                dateModified = 999_999_999L
            )
        )
        mediaRows.add(
            MediaEntry(
                id = 998L,
                name = "secret.txt",
                path = "/storage/emulated/0/.hidden/secret.txt",
                contentUri = null,
                size = 100L,
                dateModified = 999_999_999L
            )
        )
        mediaRows.add(
            MediaEntry(
                id = 997L,
                name = "cache.bin",
                path = "/storage/emulated/0/Android/data/com.other/cache.bin",
                contentUri = null,
                size = 100L,
                dateModified = 999_999_999L
            )
        )

        val commonRows = listOf(
            // Duplicate of photo_5 with older URI-less common scan -> should merge and keep contentUri
            MediaEntry(
                id = -1L,
                name = "photo_5.jpg",
                path = "/storage/emulated/0/Pictures/photo_5.jpg",
                contentUri = null,
                size = 5000L,
                dateModified = 20_000L
            ),
            // New non-indexed file in Downloads -> should rank at top
            MediaEntry(
                id = -2L,
                name = "invoice_latest.docx",
                path = "/storage/emulated/0/Download/invoice_latest.docx",
                contentUri = null,
                size = 24_000L,
                dateModified = 500_000L
            )
        )

        val merged = RecentDeviceFilesHelper.mergeAndDeduplicateRecentFiles(mediaRows, commonRows)

        // 220 media + 1 unique common = 221 (uncapped!)
        assertEquals(221, merged.size)
        assertEquals("invoice_latest.docx", merged.first().name)
        val mergedPhoto5 = merged.first { it.name == "photo_5.jpg" }
        assertEquals("content://media/external/images/media/5", mergedPhoto5.contentUri)
        assertEquals(20_000L, mergedPhoto5.dateModified)
        assertEquals(5000L, mergedPhoto5.size)
        assertFalse(merged.any { it.name == "trashed.pdf" || it.name == "secret.txt" || it.name == "cache.bin" })
    }

    @Test
    fun effectiveTimestampAndAddedAgoFormatting_coverExpectedRanges() {
        assertEquals(
            1_700_005_000_000L,
            RecentDeviceFilesHelper.effectiveTimestampMs(
                dateModifiedSec = 1_700_000_000L,
                dateAddedSec = 1_700_005_000L,
                fileLastModifiedMs = 1_699_000_000_000L
            )
        )

        val now = 2_000_000_000_000L
        assertEquals("Added just now", RecentDeviceFilesHelper.formatAddedAgo(now - 15_000L, now))
        assertEquals("Added 12m ago", RecentDeviceFilesHelper.formatAddedAgo(now - 12L * 60_000L, now))
        assertEquals("Added 3h ago", RecentDeviceFilesHelper.formatAddedAgo(now - 3L * 3_600_000L, now))
        assertEquals("Added 2d ago", RecentDeviceFilesHelper.formatAddedAgo(now - 2L * 86_400_000L, now))
        assertEquals("Added recently", RecentDeviceFilesHelper.formatAddedAgo(0L, now))
    }

    @Test
    fun recentDeviceFilesPagingSource_pagesIncrementallyAcrossLargeListWithoutCap() = runBlocking {
        val sample = (1..150).map { idx ->
            MediaEntry(
                id = idx.toLong(),
                name = "doc_$idx.pdf",
                path = "/storage/emulated/0/Download/doc_$idx.pdf",
                contentUri = null,
                size = 1024L,
                dateModified = 1_000_000L - idx
            )
        }
        val source = RecentDeviceFilesPagingSource { sample }

        val page1 = source.load(
            PagingSource.LoadParams.Refresh(key = null, loadSize = 60, placeholdersEnabled = false)
        ) as PagingSource.LoadResult.Page
        assertEquals(60, page1.data.size)
        assertNull(page1.prevKey)
        assertEquals(60, page1.nextKey)

        val page2 = source.load(
            PagingSource.LoadParams.Append(key = 60, loadSize = 60, placeholdersEnabled = false)
        ) as PagingSource.LoadResult.Page
        assertEquals(60, page2.data.size)
        assertEquals(0, page2.prevKey)
        assertEquals(120, page2.nextKey)

        val page3 = source.load(
            PagingSource.LoadParams.Append(key = 120, loadSize = 60, placeholdersEnabled = false)
        ) as PagingSource.LoadResult.Page
        assertEquals(30, page3.data.size)
        assertEquals(60, page3.prevKey)
        assertNull(page3.nextKey)
        assertNotNull(page3.data.lastOrNull())
        assertEquals("doc_150.pdf", page3.data.last().name)
    }
}
