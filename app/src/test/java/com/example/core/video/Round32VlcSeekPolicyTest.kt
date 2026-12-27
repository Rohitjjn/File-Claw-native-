package com.example.core.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Round32VlcSeekPolicyTest {

    @Test
    fun seekAppliesImmediatelyOnlyWhenPreparedAndVoutFired() {
        assertFalse(VlcSeekPolicy.canApplySeekImmediately(isPreparedReady = false, hasVout = false))
        assertFalse(VlcSeekPolicy.canApplySeekImmediately(isPreparedReady = true, hasVout = false))
        assertFalse(VlcSeekPolicy.canApplySeekImmediately(isPreparedReady = false, hasVout = true))
        assertTrue(VlcSeekPolicy.canApplySeekImmediately(isPreparedReady = true, hasVout = true))
    }

    @Test
    fun clampSeekTargetHandlesKnownAndUnknownDuration() {
        assertEquals(0L, VlcSeekPolicy.clampSeekTarget(-500L, 120_000L))
        assertEquals(50_000L, VlcSeekPolicy.clampSeekTarget(50_000L, 120_000L))
        assertEquals(120_000L, VlcSeekPolicy.clampSeekTarget(200_000L, 120_000L))
        assertEquals(0L, VlcSeekPolicy.clampSeekTarget(-10L, 0L))
        assertEquals(25_000L, VlcSeekPolicy.clampSeekTarget(25_000L, 0L))
    }

    @Test
    fun resolveSeekFractionReturnsNormalizedFloatOrNullWhenDurationUnknown() {
        assertEquals(0f, VlcSeekPolicy.resolveSeekFraction(0L, 100_000L)!!, 0.0001f)
        assertEquals(0.25f, VlcSeekPolicy.resolveSeekFraction(25_000L, 100_000L)!!, 0.0001f)
        assertEquals(1f, VlcSeekPolicy.resolveSeekFraction(150_000L, 100_000L)!!, 0.0001f)
        assertNull(VlcSeekPolicy.resolveSeekFraction(25_000L, 0L))
    }

    @Test
    fun pendingUserSeekWinsOverPendingStartPosition() {
        assertEquals(42_000L, VlcSeekPolicy.resolvePendingSeek(pendingSeekMs = 42_000L, pendingStartMs = 10_000L))
        assertEquals(0L, VlcSeekPolicy.resolvePendingSeek(pendingSeekMs = 0L, pendingStartMs = 10_000L))
        assertEquals(10_000L, VlcSeekPolicy.resolvePendingSeek(pendingSeekMs = null, pendingStartMs = 10_000L))
        assertNull(VlcSeekPolicy.resolvePendingSeek(pendingSeekMs = null, pendingStartMs = 0L))
    }
}
