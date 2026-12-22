package com.example.core.video

/** Pure-Kotlin cache validity policy for `VideoQueueRepository.probeDurationMs` LRU entries. */
object VideoProbeCachePolicy {
    const val MAX_CACHE_ENTRIES = 128

    data class CachedProbe(
        val durationMs: Long,
        val lastModifiedMs: Long
    )

    fun shouldProbe(cached: CachedProbe?, currentModifiedMs: Long): Boolean =
        cached == null || cached.lastModifiedMs != currentModifiedMs

    fun cacheKey(path: String, lastModifiedMs: Long): String = "$path|$lastModifiedMs"
}

/** Pure-Kotlin buffer bounds for video ExoPlayer `DefaultLoadControl`. */
object DefaultLoadControlPolicy {
    data class Params(
        val minBufferMs: Int,
        val maxBufferMs: Int,
        val bufferForPlaybackMs: Int,
        val bufferForPlaybackAfterRebufferMs: Int
    )

    val VIDEO_DEFAULT = Params(
        minBufferMs = 15_000,
        maxBufferMs = 50_000,
        bufferForPlaybackMs = 2_500,
        bufferForPlaybackAfterRebufferMs = 5_000
    )

    fun params(): Params = VIDEO_DEFAULT
}

/** Pure-Kotlin precision policy: exact seeks only when finishing a slider scrub. */
object VideoSeekPolicy {
    fun useExactForSlider(targetMs: Long, isScrubFinish: Boolean): Boolean =
        isScrubFinish && targetMs >= 0L
}

/** Pure-Kotlin emission guard preventing redundant ticker state updates while paused/unchanged. */
object VideoTickerPolicy {
    data class Snapshot(
        val positionMs: Long,
        val durationMs: Long,
        val bufferedMs: Long
    )

    fun shouldEmit(prev: Snapshot, next: Snapshot, isScrubbing: Boolean = false): Boolean =
        !isScrubbing && prev != next
}
