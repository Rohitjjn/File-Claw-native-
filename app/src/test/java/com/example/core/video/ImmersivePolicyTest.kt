package com.example.core.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImmersivePolicyTest {

    @Test
    fun decideHiddenInsets_landscapeUnlockedPiPFalse_hidesNavigationBarsOnly() {
        assertEquals(
            HiddenSystemInsets.NAVIGATION_BARS_ONLY,
            ImmersivePolicy.decideHiddenInsets(isLandscapeLocked = true, isInPipMode = false)
        )
    }

    @Test
    fun decideHiddenInsets_inPip_hidesNothing() {
        assertEquals(
            HiddenSystemInsets.NONE,
            ImmersivePolicy.decideHiddenInsets(isLandscapeLocked = true, isInPipMode = true)
        )
    }

    @Test
    fun decideHiddenInsets_portrait_hidesNothing() {
        assertEquals(
            HiddenSystemInsets.NONE,
            ImmersivePolicy.decideHiddenInsets(isLandscapeLocked = false, isInPipMode = false)
        )
        assertEquals(
            HiddenSystemInsets.NONE,
            ImmersivePolicy.decideHiddenInsets(isLandscapeLocked = false, isInPipMode = true)
        )
    }

    @Test
    fun shouldHide_matchesDecideHiddenInsets() {
        assertTrue(ImmersivePolicy.shouldHide(isLandscapeLocked = true, isInPipMode = false))
        assertFalse(ImmersivePolicy.shouldHide(isLandscapeLocked = true, isInPipMode = true))
        assertFalse(ImmersivePolicy.shouldHide(isLandscapeLocked = false, isInPipMode = false))
        assertFalse(ImmersivePolicy.shouldHide(isLandscapeLocked = false, isInPipMode = true))
    }
}
