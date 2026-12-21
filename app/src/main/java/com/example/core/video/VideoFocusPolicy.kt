package com.example.core.video

/** Single-owner audio-focus action executed by `VideoPlaybackController`. */
enum class FocusAction {
    PAUSE,
    DUCK,
    RESUME,
    NONE
}

/**
 * Pure-Kotlin audio-focus mapping for video playback.
 * Uses Android `AudioManager.AUDIOFOCUS_*` integer constants so all branches are JVM-testable.
 */
object VideoFocusPolicy {
    const val AUDIOFOCUS_GAIN = 1
    const val AUDIOFOCUS_LOSS = -1
    const val AUDIOFOCUS_LOSS_TRANSIENT = -2
    const val AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK = -3

    const val DUCK_VOLUME = 0.25f
    const val FULL_VOLUME = 1.0f

    fun mapFocusChange(focusChange: Int): FocusAction = when (focusChange) {
        AUDIOFOCUS_LOSS,
        AUDIOFOCUS_LOSS_TRANSIENT -> FocusAction.PAUSE
        AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> FocusAction.DUCK
        AUDIOFOCUS_GAIN -> FocusAction.RESUME
        else -> FocusAction.NONE
    }

    fun shouldAutoResume(wasPlayingBeforeFocusLoss: Boolean, action: FocusAction): Boolean =
        action == FocusAction.RESUME && wasPlayingBeforeFocusLoss
}
