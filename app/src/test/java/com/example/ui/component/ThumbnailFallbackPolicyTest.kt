package com.example.ui.component

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ThumbnailFallbackPolicyTest {

    @Test
    fun `initialStage prioritizes contentUri then path then exhausted`() {
        assertEquals(
            ThumbnailAttemptStage.CONTENT_URI,
            ThumbnailFallbackPolicy.initialStage(
                contentUri = "content://media/external/images/media/42",
                path = "/storage/emulated/0/DCIM/photo.jpg"
            )
        )

        assertEquals(
            ThumbnailAttemptStage.FILE_PATH,
            ThumbnailFallbackPolicy.initialStage(
                contentUri = "",
                path = "/storage/emulated/0/DCIM/photo.jpg"
            )
        )

        assertEquals(
            ThumbnailAttemptStage.FILE_PATH,
            ThumbnailFallbackPolicy.initialStage(
                contentUri = null,
                path = "/storage/emulated/0/DCIM/photo.jpg"
            )
        )

        assertEquals(
            ThumbnailAttemptStage.EXHAUSTED,
            ThumbnailFallbackPolicy.initialStage(
                contentUri = "   ",
                path = ""
            )
        )
    }

    @Test
    fun `nextStageOnFailure falls back from contentUri to filePath when path is non-blank`() {
        assertEquals(
            ThumbnailAttemptStage.FILE_PATH,
            ThumbnailFallbackPolicy.nextStageOnFailure(
                current = ThumbnailAttemptStage.CONTENT_URI,
                path = "/storage/emulated/0/Movies/clip.mp4"
            )
        )

        assertEquals(
            ThumbnailAttemptStage.EXHAUSTED,
            ThumbnailFallbackPolicy.nextStageOnFailure(
                current = ThumbnailAttemptStage.CONTENT_URI,
                path = "  "
            )
        )

        assertEquals(
            ThumbnailAttemptStage.EXHAUSTED,
            ThumbnailFallbackPolicy.nextStageOnFailure(
                current = ThumbnailAttemptStage.FILE_PATH,
                path = "/storage/emulated/0/Movies/clip.mp4"
            )
        )
    }

    @Test
    fun `buildStableKey produces distinct keys per stage and file version`() {
        val uriKey = ThumbnailFallbackPolicy.buildStableKey(
            prefix = "video_thumb",
            stage = ThumbnailAttemptStage.CONTENT_URI,
            contentUri = "content://media/external/video/media/99",
            path = "/storage/emulated/0/Movies/clip.mp4",
            lastModifiedMs = 1700000000000L,
            sizeBytes = 2048L
        )
        val fileKey = ThumbnailFallbackPolicy.buildStableKey(
            prefix = "video_thumb",
            stage = ThumbnailAttemptStage.FILE_PATH,
            contentUri = "content://media/external/video/media/99",
            path = "/storage/emulated/0/Movies/clip.mp4",
            lastModifiedMs = 1700000000000L,
            sizeBytes = 2048L
        )
        val modifiedKey = ThumbnailFallbackPolicy.buildStableKey(
            prefix = "video_thumb",
            stage = ThumbnailAttemptStage.FILE_PATH,
            contentUri = "content://media/external/video/media/99",
            path = "/storage/emulated/0/Movies/clip.mp4",
            lastModifiedMs = 1700000005000L,
            sizeBytes = 2048L
        )

        assertNotEquals(uriKey, fileKey)
        assertNotEquals(fileKey, modifiedKey)
        assertTrue(uriKey.contains("CONTENT_URI"))
        assertTrue(fileKey.contains("FILE_PATH"))
    }

    @Test
    fun `classifier maps images videos audio apks and documents accurately`() {
        assertEquals(MediaThumbKind.IMAGE, MediaThumbnailClassifier.classify("JPG"))
        assertEquals(MediaThumbKind.IMAGE, MediaThumbnailClassifier.classify(".webp"))
        assertEquals(MediaThumbKind.VIDEO, MediaThumbnailClassifier.classify("mp4"))
        assertEquals(MediaThumbKind.VIDEO, MediaThumbnailClassifier.classify("mkv"))
        assertEquals(MediaThumbKind.AUDIO, MediaThumbnailClassifier.classify("mp3"))
        assertEquals(MediaThumbKind.AUDIO, MediaThumbnailClassifier.classify("m4a"))
        assertEquals(MediaThumbKind.APK, MediaThumbnailClassifier.classify("apk"))
        assertEquals(MediaThumbKind.NONE, MediaThumbnailClassifier.classify("pdf"))
        assertEquals(MediaThumbKind.NONE, MediaThumbnailClassifier.classify("txt"))
    }

    @Test
    fun `VideoThumbnailCachePolicy cacheKey differentiates stale empty uri and modified timestamps`() {
        val k1 = VideoThumbnailCachePolicy.cacheKey(
            contentUri = "content://media/external/video/media/1",
            path = "/storage/emulated/0/Movies/a.mp4",
            lastModifiedMs = 100L
        )
        val k2 = VideoThumbnailCachePolicy.cacheKey(
            contentUri = "",
            path = "/storage/emulated/0/Movies/a.mp4",
            lastModifiedMs = 100L
        )
        val k3 = VideoThumbnailCachePolicy.cacheKey(
            contentUri = "",
            path = "/storage/emulated/0/Movies/a.mp4",
            lastModifiedMs = 200L
        )

        assertNotEquals(k1, k2)
        assertNotEquals(k2, k3)
    }
}
