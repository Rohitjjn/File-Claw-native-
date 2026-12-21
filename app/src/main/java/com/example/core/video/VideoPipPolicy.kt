package com.example.core.video

/** Pure-Kotlin policy governing auto-PiP eligibility and persistence key constants. */
object VideoPipPolicy {
    const val PREFS_NAME = "video_pip_prefs"
    const val KEY_AUTO_PIP = "video_pip_auto"
    const val DEFAULT_AUTO_PIP = true

    /**
     * Auto-PiP is allowed only when the video route is active, user preference is enabled,
     * playback is actively playing, and there is no active error or buffering-only stall.
     */
    fun decideAutoPip(
        isPlaying: Boolean,
        enabled: Boolean,
        routeActive: Boolean,
        hasError: Boolean = false,
        isBufferingOnly: Boolean = false
    ): Boolean = isPlaying && enabled && routeActive && !hasError && !isBufferingOnly
}
