package com.example.domain.filemanager

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VaultAutoLockControllerTest {

    @Test
    fun countdownChip_onlyShowsDuringFinalTenSecondsAndLocksAtSixty() {
        var now = 1_000L
        val controller = VaultAutoLockController(clockMs = { now })

        controller.recordInteraction(now)
        assertEquals(60, controller.remainingSeconds())
        assertFalse(controller.shouldShowChip())
        assertFalse(controller.shouldLock())

        // 49 seconds elapsed -> 11s remaining -> chip still hidden
        now = 50_000L
        assertEquals(11, controller.remainingSeconds())
        assertFalse(controller.shouldShowChip())
        assertFalse(controller.shouldLock())

        // 50 seconds elapsed -> 10s remaining -> chip visible
        now = 51_000L
        assertEquals(10, controller.remainingSeconds())
        assertTrue(controller.shouldShowChip())
        assertFalse(controller.shouldLock())

        // 59.5 seconds elapsed -> 1s remaining -> chip visible, not yet locked
        now = 60_500L
        assertEquals(1, controller.remainingSeconds())
        assertTrue(controller.shouldShowChip())
        assertFalse(controller.shouldLock())

        // 60 seconds elapsed -> 0s remaining -> chip hidden, shouldLock true
        now = 61_000L
        assertEquals(0, controller.remainingSeconds())
        assertFalse(controller.shouldShowChip())
        assertTrue(controller.shouldLock())
    }

    @Test
    fun recordInteraction_resetsTimerAndHidesCountdownChip() {
        var now = 10_000L
        val controller = VaultAutoLockController(clockMs = { now })
        controller.recordInteraction()

        now = 64_000L // 54s elapsed -> 6s left
        assertEquals(6, controller.remainingSeconds())
        assertTrue(controller.shouldShowChip())

        controller.recordInteraction()
        assertEquals(60, controller.remainingSeconds())
        assertFalse(controller.shouldShowChip())
        assertFalse(controller.shouldLock())
    }
}
