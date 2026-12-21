package com.example.core.audio

/**
 * Pure-Kotlin policy deciding when to prompt for Android 13+ `POST_NOTIFICATIONS`
 * on first playback so live shade/lock-screen controls become visible without nagging.
 */
object NotificationPermissionPolicy {
    const val ANDROID_TIRAMISU_API = 33
    const val KEY_PLAYBACK_NOTIF_ASKED = "playback_notif_asked"
    const val KEY_PLAYBACK_NOTIF_DENIED_PERMANENTLY = "playback_notif_denied_permanently"

    /** True only on Android 13+ when `POST_NOTIFICATIONS` is not currently granted. */
    fun needsRuntimeRequest(sdkInt: Int, granted: Boolean): Boolean =
        sdkInt >= ANDROID_TIRAMISU_API && !granted

    /**
     * Asks only on an active playing session when we have not asked before and the user
     * has not permanently denied notifications.
     */
    fun shouldAskNow(
        hasAskedBefore: Boolean,
        deniedPermanently: Boolean,
        isPlaying: Boolean
    ): Boolean = isPlaying && !hasAskedBefore && !deniedPermanently
}
