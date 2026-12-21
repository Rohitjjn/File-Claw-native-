package com.example.core.video

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImmersivePolicyTest {

    @Test
    fun shouldHide_onlyWhenLandscapeLockedAndNotInPip() {
        assertTrue(ImmersivePolicy.shouldHide(isLandscapeLocked = true, isInPipMode = false))
        assertFalse(ImmersivePolicy.shouldHide(isLandscapeLocked = true, isInPipMode = true))
        assertFalse(ImmersivePolicy.shouldHide(isLandscapeLocked = false, isInPipMode = false))
        assertFalse(ImmersivePolicy.shouldHide(isLandscapeLocked = false, isInPipMode = true))
    }
}
