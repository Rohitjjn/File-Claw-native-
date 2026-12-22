package com.example.core.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoQueueMutationPolicyTest {

    private fun item(id: String) = VideoQueueItem(
        id = id,
        path = "/v/$id.mp4",
        fileName = "$id.mp4",
        title = id,
        folderName = "Videos",
        sizeBytes = 100L,
        lastModifiedMs = 1000L
    )

    @Test
    fun playNext_movesItemDirectlyAfterCurrentAndPreservesCurrent() {
        val q = listOf(item("a"), item("b"), item("c"), item("d"))
        val res = VideoQueueMutationPolicy.playNext(q, currentIndex = 0, targetId = "d")
        assertEquals(listOf("a", "d", "b", "c"), res.items.map { it.id })
        assertEquals(0, res.currentIndex)
        assertFalse(res.shouldExitPlayer)
    }

    @Test
    fun playNext_movingEarlierItemShiftsCurrentIndexCorrectly() {
        val q = listOf(item("a"), item("b"), item("c"), item("d"))
        val res = VideoQueueMutationPolicy.playNext(q, currentIndex = 2, targetId = "a")
        assertEquals(listOf("b", "c", "a", "d"), res.items.map { it.id })
        assertEquals(1, res.currentIndex)
    }

    @Test
    fun addToQueueEnd_movesTargetToTailAndPreservesCurrent() {
        val q = listOf(item("a"), item("b"), item("c"))
        val res = VideoQueueMutationPolicy.addToQueueEnd(q, currentIndex = 1, targetId = "a")
        assertEquals(listOf("b", "c", "a"), res.items.map { it.id })
        assertEquals(0, res.currentIndex)
    }

    @Test
    fun removeItem_beforeCurrentDecrementsIndexWithoutExit() {
        val q = listOf(item("a"), item("b"), item("c"))
        val res = VideoQueueMutationPolicy.removeItem(q, currentIndex = 2, targetId = "a")
        assertEquals(listOf("b", "c"), res.items.map { it.id })
        assertEquals(1, res.currentIndex)
        assertFalse(res.shouldExitPlayer)
    }

    @Test
    fun removeItem_afterCurrentKeepsIndexWithoutExit() {
        val q = listOf(item("a"), item("b"), item("c"))
        val res = VideoQueueMutationPolicy.removeItem(q, currentIndex = 0, targetId = "c")
        assertEquals(listOf("a", "b"), res.items.map { it.id })
        assertEquals(0, res.currentIndex)
        assertFalse(res.shouldExitPlayer)
    }

    @Test
    fun removeItem_currentTriggersExitPlayer() {
        val q = listOf(item("a"), item("b"))
        val res = VideoQueueMutationPolicy.removeItem(q, currentIndex = 0, targetId = "a")
        assertEquals(listOf("b"), res.items.map { it.id })
        assertTrue(res.shouldExitPlayer)
    }
}
