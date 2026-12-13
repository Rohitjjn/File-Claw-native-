package com.example.domain.filemanager

/**
 * Pure, deterministic inactivity auto-lock controller for Private Safe.
 * Uses an injectable clock so countdown boundaries and resets are unit-testable.
 */
class VaultAutoLockController(
    val timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    val chipWindowSeconds: Int = DEFAULT_CHIP_WINDOW_SECONDS,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    var lastInteractionAtMs: Long = 0L
        private set

    fun startIfNeeded(nowMs: Long = clockMs()) {
        if (lastInteractionAtMs <= 0L) {
            lastInteractionAtMs = nowMs
        }
    }

    fun recordInteraction(nowMs: Long = clockMs()) {
        lastInteractionAtMs = nowMs
    }

    fun reset(nowMs: Long = clockMs()) {
        lastInteractionAtMs = nowMs
    }

    fun remainingMillis(nowMs: Long = clockMs()): Long {
        if (lastInteractionAtMs <= 0L) return timeoutMs
        val elapsed = (nowMs - lastInteractionAtMs).coerceAtLeast(0L)
        return (timeoutMs - elapsed).coerceAtLeast(0L)
    }

    fun remainingSeconds(nowMs: Long = clockMs()): Int {
        val remMs = remainingMillis(nowMs)
        return ((remMs + 999L) / 1000L).toInt().coerceAtLeast(0)
    }

    fun shouldShowChip(nowMs: Long = clockMs()): Boolean {
        val remaining = remainingSeconds(nowMs)
        return remaining in 1..chipWindowSeconds
    }

    fun shouldLock(nowMs: Long = clockMs()): Boolean {
        if (lastInteractionAtMs <= 0L) return false
        return (nowMs - lastInteractionAtMs) >= timeoutMs
    }

    companion object {
        const val DEFAULT_TIMEOUT_MS = 60_000L
        const val DEFAULT_CHIP_WINDOW_SECONDS = 10
    }
}
