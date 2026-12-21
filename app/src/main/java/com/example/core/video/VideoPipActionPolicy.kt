package com.example.core.video

/** Supported remote action kinds shown inside the Android PiP window. */
enum class VideoPipActionKind(val actionString: String) {
    PREV(VideoPipActionPolicy.ACTION_PREV),
    PLAY_PAUSE(VideoPipActionPolicy.ACTION_PLAY_PAUSE),
    NEXT(VideoPipActionPolicy.ACTION_NEXT)
}

/** Pure descriptor mapped into an Android `RemoteAction` by `VideoPipController`. */
data class VideoPipActionSpec(
    val kind: VideoPipActionKind,
    val title: String,
    val isEnabled: Boolean,
    val showPauseIcon: Boolean = false
)

/**
 * Pure-Kotlin action list builder for PiP controls: `[Previous, Play/Pause, Next]`.
 * Returns an empty list when no queue items are loaded.
 */
object VideoPipActionPolicy {
    const val ACTION_PREV = "com.example.action.VIDEO_PIP_PREV"
    const val ACTION_PLAY_PAUSE = "com.example.action.VIDEO_PIP_PLAY_PAUSE"
    const val ACTION_NEXT = "com.example.action.VIDEO_PIP_NEXT"

    fun buildActions(
        isPlaying: Boolean,
        hasPrev: Boolean,
        hasNext: Boolean,
        queueEmpty: Boolean = false
    ): List<VideoPipActionSpec> {
        if (queueEmpty) return emptyList()
        return listOf(
            VideoPipActionSpec(
                kind = VideoPipActionKind.PREV,
                title = "Previous",
                isEnabled = hasPrev
            ),
            VideoPipActionSpec(
                kind = VideoPipActionKind.PLAY_PAUSE,
                title = if (isPlaying) "Pause" else "Play",
                isEnabled = true,
                showPauseIcon = isPlaying
            ),
            VideoPipActionSpec(
                kind = VideoPipActionKind.NEXT,
                title = "Next",
                isEnabled = hasNext
            )
        )
    }
}
