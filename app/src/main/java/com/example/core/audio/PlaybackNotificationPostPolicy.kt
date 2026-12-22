package com.example.core.audio

/**
 * Pure-Kotlin policy deciding when [com.example.services.PlayerPlaybackService] should
 * directly post the rich MediaStyle notification card and which transport actions to show.
 */
object PlaybackNotificationPostPolicy {

    enum class TransportAction {
        PREVIOUS,
        PLAY,
        PAUSE,
        NEXT,
        CLOSE
    }

    /**
     * Returns true whenever the service has an active queue item to display as a full
     * MediaStyle card (whether playing, paused, or buffering).
     */
    fun decidePostMediaCard(
        hasActiveItem: Boolean,
        isPlaying: Boolean,
        isBuffering: Boolean,
        backgroundPlayEnabled: Boolean
    ): Boolean {
        if (!hasActiveItem) return false
        return isPlaying || isBuffering || backgroundPlayEnabled || hasActiveItem
    }

    /**
     * Returns the ordered transport action list rendered on the MediaStyle notification.
     * Compact view shows indices 0, 1, 2 (PREVIOUS, PLAY/PAUSE, NEXT) with CLOSE in expanded view.
     */
    fun decideTransportAction(
        isPlaying: Boolean,
        hasQueue: Boolean
    ): List<TransportAction> {
        if (!hasQueue) return listOf(TransportAction.CLOSE)
        return listOf(
            TransportAction.PREVIOUS,
            if (isPlaying) TransportAction.PAUSE else TransportAction.PLAY,
            TransportAction.NEXT,
            TransportAction.CLOSE
        )
    }

    /** True when the notification should be marked ongoing (non-dismissible). */
    fun isOngoing(isPlaying: Boolean, hasActiveItem: Boolean, backgroundPlayEnabled: Boolean): Boolean =
        hasActiveItem && (isPlaying || backgroundPlayEnabled)

    /** True when clearing the task from Recents should pause without clearing the queue. */
    fun shouldPauseOnTaskRemoved(hasActiveItem: Boolean): Boolean = hasActiveItem
}
