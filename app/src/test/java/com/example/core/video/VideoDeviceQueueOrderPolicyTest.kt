package com.example.core.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoDeviceQueueOrderPolicyTest {

    private fun video(path: String, modifiedMs: Long = 1000L): VideoQueueItem {
        val name = path.substringAfterLast('/')
        return VideoQueueItem(
            id = path,
            path = path,
            fileName = name,
            title = name.substringBeforeLast('.'),
            folderName = path.substringBeforeLast('/').substringAfterLast('/'),
            sizeBytes = 1024L,
            lastModifiedMs = modifiedMs
        )
    }

    @Test
    fun sort_isStableAcrossDifferentTargetPaths() {
        val items = listOf(
            video("/Movies/clip1.mp4", 3000L),
            video("/Camera/vid10.mp4", 2000L),
            video("/Camera/vid2.mp4", 2000L),
            video("/Downloads/new.mp4", 5000L)
        )
        val a = VideoDeviceQueueOrderPolicy.sort(items, "/Camera/vid2.mp4")
        val b = VideoDeviceQueueOrderPolicy.sort(items, "/Downloads/new.mp4")
        assertEquals(a.map { it.path }, b.map { it.path })
        assertEquals(
            listOf("/Downloads/new.mp4", "/Movies/clip1.mp4", "/Camera/vid2.mp4", "/Camera/vid10.mp4"),
            a.map { it.path }
        )
    }

    @Test
    fun sort_excludesTrashAndHiddenPaths() {
        val items = listOf(
            video("/Movies/ok.mp4", 1000L),
            video("/.trash/deleted.mp4", 9000L),
            video("/Movies/.secret.mp4", 8000L)
        )
        val ordered = VideoDeviceQueueOrderPolicy.sort(
            candidates = items,
            targetPath = "/Movies/ok.mp4",
            isTrashPath = { it.contains("/.trash/") },
            isHiddenPath = { it.split('/').any { seg -> seg.startsWith(".") } }
        )
        assertEquals(listOf("/Movies/ok.mp4"), ordered.map { it.path })
    }

    @Test
    fun sort_deduplicatesByAbsolutePath() {
        val items = listOf(video("/a/x.mp4", 2000L), video("/a/x.mp4", 2000L))
        val ordered = VideoDeviceQueueOrderPolicy.sort(items, "/a/x.mp4")
        assertEquals(1, ordered.size)
    }

    @Test
    fun sort_guaranteesUnindexedTargetPresent() {
        val items = listOf(video("/a/one.mp4", 5000L))
        val unindexed = video("/b/two.mp4", 1000L)
        val ordered = VideoDeviceQueueOrderPolicy.sort(items, unindexed.path, targetFallback = unindexed)
        assertEquals(listOf("/a/one.mp4", "/b/two.mp4"), ordered.map { it.path })
    }

    @Test
    fun sort_trashTargetReturnsEmptyWhenNoValidItems() {
        val ordered = VideoDeviceQueueOrderPolicy.sort(
            candidates = emptyList(),
            targetPath = "/.trash/dead.mp4",
            isTrashPath = { it.contains("/.trash/") }
        )
        assertTrue(ordered.isEmpty())
    }
}
