package com.example.core.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceQueueOrderPolicyTest {

    private fun track(path: String, modifiedMs: Long = 1000L): AudioTrack {
        val name = path.substringAfterLast('/')
        return AudioTrack(
            id = path,
            path = path,
            fileName = name,
            title = AudioFilePolicy.cleanTitleFromFileName(name),
            artist = "Artist",
            lastModifiedMs = modifiedMs
        )
    }

    @Test
    fun sort_orderIsStableRegardlessOfTappedTrack() {
        val candidates = listOf(
            track("/storage/Music/Zebra/z1.mp3", modifiedMs = 3000L),
            track("/storage/Music/Rock/track10.mp3", modifiedMs = 2000L),
            track("/storage/Music/Ambient/a2.mp3", modifiedMs = 5000L),
            track("/storage/Music/Rock/track2.mp3", modifiedMs = 2000L),
            track("/storage/Music/Rock/track1.mp3", modifiedMs = 2000L),
            track("/storage/Music/Ambient/a1.mp3", modifiedMs = 1000L)
        )

        val fromFirst = DeviceQueueOrderPolicy.sort(candidates, "/storage/Music/Rock/track2.mp3")
        val fromSecond = DeviceQueueOrderPolicy.sort(candidates, "/storage/Music/Ambient/a1.mp3")
        val fromThird = DeviceQueueOrderPolicy.sort(candidates, "/storage/Music/Zebra/z1.mp3")

        assertEquals(fromFirst.map { it.path }, fromSecond.map { it.path })
        assertEquals(fromFirst.map { it.path }, fromThird.map { it.path })
        assertEquals(
            listOf(
                "/storage/Music/Ambient/a2.mp3",
                "/storage/Music/Zebra/z1.mp3",
                "/storage/Music/Rock/track1.mp3",
                "/storage/Music/Rock/track2.mp3",
                "/storage/Music/Rock/track10.mp3",
                "/storage/Music/Ambient/a1.mp3"
            ),
            fromFirst.map { it.path }
        )
    }

    @Test
    fun sort_usesNaturalOrderTieBreakerForSameTimestamp() {
        val candidates = listOf(
            track("/storage/Books/ch12.mp3", modifiedMs = 5000L),
            track("/storage/Books/ch2.mp3", modifiedMs = 5000L),
            track("/storage/Books/ch1.mp3", modifiedMs = 5000L),
            track("/storage/Books/ch10.mp3", modifiedMs = 5000L)
        )

        val ordered = DeviceQueueOrderPolicy.sort(candidates, "/storage/Books/ch10.mp3")
        assertEquals(
            listOf("ch1.mp3", "ch2.mp3", "ch10.mp3", "ch12.mp3"),
            ordered.map { it.fileName }
        )
    }

    @Test
    fun sort_deduplicatesByAbsolutePath() {
        val candidates = listOf(
            track("/storage/Music/a.mp3", modifiedMs = 2000L),
            track("/storage/Music/a.mp3", modifiedMs = 2000L),
            track("/storage/Music/b.mp3", modifiedMs = 1000L),
            track("/storage/Music/b.mp3", modifiedMs = 1000L)
        )

        val ordered = DeviceQueueOrderPolicy.sort(candidates, "/storage/Music/b.mp3")
        assertEquals(listOf("/storage/Music/a.mp3", "/storage/Music/b.mp3"), ordered.map { it.path })
    }

    @Test
    fun sort_excludesTrashPaths() {
        val candidates = listOf(
            track("/storage/Music/keep.mp3", modifiedMs = 2000L),
            track("/storage/.trash/deleted.mp3", modifiedMs = 9000L),
            track("/storage/Downloads/other.mp3", modifiedMs = 1000L)
        )

        val ordered = DeviceQueueOrderPolicy.sort(
            candidates = candidates,
            targetPath = "/storage/Music/keep.mp3",
            isTrashPath = { it.contains("/.trash/") }
        )
        assertEquals(
            listOf("/storage/Music/keep.mp3", "/storage/Downloads/other.mp3"),
            ordered.map { it.path }
        )
    }

    @Test
    fun sort_includesUnindexedTargetTrackInStablePosition() {
        val candidates = listOf(
            track("/storage/Music/newer.mp3", modifiedMs = 9000L),
            track("/storage/Music/older.mp3", modifiedMs = 1000L)
        )
        val unindexed = track("/storage/Downloads/voice_note.flac", modifiedMs = 5000L)

        val ordered = DeviceQueueOrderPolicy.sort(
            candidates = candidates,
            targetPath = unindexed.path,
            targetFallback = unindexed
        )
        assertEquals(
            listOf(
                "/storage/Music/newer.mp3",
                "/storage/Downloads/voice_note.flac",
                "/storage/Music/older.mp3"
            ),
            ordered.map { it.path }
        )
    }

    @Test
    fun sort_emptyLibraryFallsBackToSingleTargetTrack() {
        val target = track("/storage/Recordings/memo.m4a")
        val ordered = DeviceQueueOrderPolicy.sort(
            candidates = emptyList(),
            targetPath = target.path,
            targetFallback = target
        )
        assertEquals(1, ordered.size)
        assertEquals(target.path, ordered.single().path)
    }

    @Test
    fun sort_trashTargetIsExcludedEvenWhenPassedAsTarget() {
        val ordered = DeviceQueueOrderPolicy.sort(
            candidates = emptyList(),
            targetPath = "/storage/.trash/secret.mp3",
            isTrashPath = { it.contains("/.trash/") }
        )
        assertTrue(ordered.isEmpty())
    }
}
