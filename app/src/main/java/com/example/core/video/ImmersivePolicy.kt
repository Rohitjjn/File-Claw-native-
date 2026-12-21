package com.example.core.video

/** Pure-Kotlin policy deciding whether system bars should hide for immersive landscape mode. */
object ImmersivePolicy {
    fun shouldHide(isLandscapeLocked: Boolean, isInPipMode: Boolean): Boolean =
        isLandscapeLocked && !isInPipMode
}
