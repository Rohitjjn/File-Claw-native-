package com.example.core.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceQueueOrderPolicyTest {

    private fun track(path: String): AudioTrack {
        val name = path.substringAfterLast('/')
        return AudioTrack(
            id = path,
            path = path,
            fileName = name,
            title = AudioFilePolicy.cleanTitleFromFileName(name),
            artist = "Artist"
        )
    }

    @Test
    fun sort_placesTappedTrackFirstThenSameFolderThenOtherFoldersAlphabetically() {
        val candidates = listOf(
            track("/storage/Music/Zebra/z1.mp3"),
            track("/storage/Music/Rock/track10.mp3"),
            track("/storage/Music/Ambient/a2.mp3"),
            track("/storage/Music/Rock/track2.mp3"),
            track("/storage/Music/Rock/track1.mp3"),
            track("/storage/Music/Ambient/a1.mp3")
        )

        val ordered = DeviceQueueOrderPolicy.sort(
            candidates = candidates,
            targetPath = "/storage/Music/Rock/track2.mp3"
        )

        assertEquals(
            listOf(
                "/storage/Music/Rock/track2.mp3",
                "/storage/Music/Rock/track1.mp3",
                "/storage/Music/Rock/track10.mp3",
                "/storage/Music/Ambient/a1.mp3",
                "/storage/Music/Ambient/a2.mp3",
                "/storage/Music/Zebra/z1.mp3"
            ),
            ordered.map { it.path }
        )
    }

    @Test
    fun sort_keepsSameFolderBlockAdjacentBeforeAnyOtherFolder() {
        val candidates = listOf(
            track("/storage/AAA/alpha.mp3"),
            track("/storage/Mid/m3.mp3"),
            track("/storage/Mid/m1.mp3"),
            track("/storage/Mid/m2.mp3")
        )

        val ordered = DeviceQueueOrderPolicy.sort(candidates, "/storage/Mid/m2.mp3")
        assertEquals(
            listOf("/storage/Mid/m2.mp3", "/storage/Mid/m1.mp3", "/storage/Mid/m3.mp3", "/storage/AAA/alpha.mp3"),
            ordered.map { it.path }
        )
    }

    @Test
    fun sort_groupsOtherFoldersAlphabeticallyCaseInsensitive() {
        val candidates = listOf(
            track("/storage/target/start.mp3"),
            track("/storage/delta/d.mp3"),
            track("/storage/Beta/b.mp3"),
            track("/storage/alpha/a.mp3"),
            track("/storage/Charlie/c.mp3")
        )

        val ordered = DeviceQueueOrderPolicy.sort(candidates, "/storage/target/start.mp3")
        assertEquals(
            listOf(
                "/storage/target/start.mp3",
                "/storage/alpha/a.mp3",
                "/storage/Beta/b.mp3",
                "/storage/Charlie/c.mp3",
                "/storage/delta/d.mp3"
            ),
            ordered.map { it.path }
        )
    }

    @Test
    fun sort_usesNaturalOrderInsideFolders() {
        val candidates = listOf(
            track("/storage/Books/ch12.mp3"),
            track("/storage/Books/ch2.mp3"),
            track("/storage/Books/ch1.mp3"),
            track("/storage/Books/ch10.mp3")
        )

        val ordered = DeviceQueueOrderPolicy.sort(candidates, "/storage/Books/ch1.mp3")
        assertEquals(
            listOf("ch1.mp3", "ch2.mp3", "ch10.mp3", "ch12.mp3"),
            ordered.map { it.fileName }
        )
    }

    @Test
    fun sort_deduplicatesByAbsolutePath() {
        val candidates = listOf(
            track("/storage/Music/a.mp3"),
            track("/storage/Music/a.mp3"),
            track("/storage/Music/b.mp3"),
            track("/storage/Music/b.mp3")
        )

        val ordered = DeviceQueueOrderPolicy.sort(candidates, "/storage/Music/a.mp3")
        assertEquals(listOf("/storage/Music/a.mp3", "/storage/Music/b.mp3"), ordered.map { it.path })
    }

    @Test
    fun sort_excludesTrashPaths() {
        val candidates = listOf(
            track("/storage/Music/keep.mp3"),
            track("/storage/.trash/deleted.mp3"),
            track("/storage/Downloads/other.mp3")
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
    fun sort_includesUnindexedTargetTrackFirst() {
        val candidates = listOf(
            track("/storage/Music/a.mp3"),
            track("/storage/Music/b.mp3")
        )
        val unindexed = track("/storage/Downloads/voice_note.flac")

        val ordered = DeviceQueueOrderPolicy.sort(
            candidates = candidates,
            targetPath = unindexed.path,
            targetFallback = unindexed
        )
        assertEquals(unindexed.path, ordered.first().path)
        assertEquals(3, ordered.size)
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
