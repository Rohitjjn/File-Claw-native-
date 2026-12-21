package com.example.core.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoProbeCachePolicyTest {

    @Test
    fun shouldProbe_missingOrModifiedEntry_returnsTrue() {
        assertTrue(VideoProbeCachePolicy.shouldProbe(cached = null, currentModifiedMs = 100L))
        assertTrue(
            VideoProbeCachePolicy.shouldProbe(
                cached = VideoProbeCachePolicy.CachedProbe(durationMs = 5_000L, lastModifiedMs = 100L),
                currentModifiedMs = 200L
            )
        )
    }

    @Test
    fun shouldProbe_matchingTimestamp_returnsFalseAndKeysByPathAndMtime() {
        assertFalse(
            VideoProbeCachePolicy.shouldProbe(
                cached = VideoProbeCachePolicy.CachedProbe(durationMs = 5_000L, lastModifiedMs = 100L),
                currentModifiedMs = 100L
            )
        )
        assertEquals(128, VideoProbeCachePolicy.MAX_CACHE_ENTRIES)
        assertEquals("/v/a.mp4|1234", VideoProbeCachePolicy.cacheKey("/v/a.mp4", 1234L))
    }

    @Test
    fun cacheKey_differsWhenTimestampChanges() {
        assertFalse(
            VideoProbeCachePolicy.cacheKey("/v/a.mp4", 100L) ==
                VideoProbeCachePolicy.cacheKey("/v/a.mp4", 101L)
        )
    }

    @Test
    fun cacheKey_differsWhenPathChanges() {
        assertFalse(
            VideoProbeCachePolicy.cacheKey("/v/a.mp4", 100L) ==
                VideoProbeCachePolicy.cacheKey("/v/b.mp4", 100L)
        )
    }

    @Test
    fun shouldProbe_zeroMtimeMatchesZeroCached() {
        assertFalse(
            VideoProbeCachePolicy.shouldProbe(
                cached = VideoProbeCachePolicy.CachedProbe(durationMs = 0L, lastModifiedMs = 0L),
                currentModifiedMs = 0L
            )
        )
    }
}
