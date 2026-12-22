package com.example.core.video

/** Which system insets should be hidden by the video player screen. */
enum class HiddenSystemInsets {
    NONE,
    NAVIGATION_BARS_ONLY
}

/**
 * Pure-Kotlin policy deciding which system bars hide during video playback.
 * Round 25: the status bar ALWAYS stays visible in both portrait and landscape;
 * only the navigation bar may be hidden when landscape-locked outside PiP.
 */
object ImmersivePolicy {
    fun decideHiddenInsets(isLandscapeLocked: Boolean, isInPipMode: Boolean): HiddenSystemInsets =
        if (isLandscapeLocked && !isInPipMode) {
            HiddenSystemInsets.NAVIGATION_BARS_ONLY
        } else {
            HiddenSystemInsets.NONE
        }

    fun shouldHide(isLandscapeLocked: Boolean, isInPipMode: Boolean): Boolean =
        decideHiddenInsets(isLandscapeLocked, isInPipMode) != HiddenSystemInsets.NONE
}
