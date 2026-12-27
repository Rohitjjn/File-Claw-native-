package com.example.core.video

/**
 * Pure-Kotlin policy governing libVLC seek timing and fraction-based positioning
 * so seeks issued before video output is ready are queued rather than dropped or reset.
 */
object VlcSeekPolicy {

    /** Returns true only when libVLC has reached Playing and emitted a Vout surface event. */
    fun canApplySeekImmediately(isPreparedReady: Boolean, hasVout: Boolean): Boolean =
        isPreparedReady && hasVout

    /** Clamps a requested seek target to `0..durationMs` when duration is known, else `>= 0`. */
    fun clampSeekTarget(positionMs: Long, durationMs: Long): Long =
        if (durationMs > 0L) {
            positionMs.coerceIn(0L, durationMs)
        } else {
            positionMs.coerceAtLeast(0L)
        }

    /**
     * Converts a clamped target timestamp into a normalized `0f..1f` fraction for
     * `MediaPlayer.setPosition(float)`. Returns null when duration is unknown so callers
     * fall back to `player.time`.
     */
    fun resolveSeekFraction(targetMs: Long, durationMs: Long): Float? {
        if (durationMs <= 0L) return null
        return (targetMs.toDouble() / durationMs.toDouble()).coerceIn(0.0, 1.0).toFloat()
    }

    /** Resolves which queued seek should be applied once output is ready (`pendingSeekMs` wins). */
    fun resolvePendingSeek(pendingSeekMs: Long?, pendingStartMs: Long): Long? =
        pendingSeekMs?.takeIf { it >= 0L } ?: pendingStartMs.takeIf { it > 0L }
}
