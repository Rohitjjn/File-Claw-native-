package com.example.services

import android.app.PendingIntent
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.example.FileClawApp
import com.example.MainActivity
import com.example.core.audio.PlayerController
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/**
 * Media3 [MediaSessionService] backing live media notifications, lock-screen transport
 * controls, and true background playback when enabled by the user.
 *
 * Delegates continuous notification updates to Media3's internal `MediaNotificationManager`
 * via [PlaybackNotificationProvider], keeping only a single rich-first foreground guard
 * for plain service starts. Releases **only** the [MediaSession] on destroy so the shared
 * [ExoPlayer] survives service stop/restart cleanly.
 */
@OptIn(UnstableApi::class)
class PlayerPlaybackService : MediaSessionService() {

    companion object {
        const val TAG = "PLAYER_BG"
        const val EXTRA_OPEN_PLAYER = "com.example.extra.OPEN_PLAYER"
        const val ACTION_STOP_SERVICE = "com.example.action.PLAYER_SERVICE_STOP"

        @Volatile
        var isRunning: Boolean = false
            private set
    }

    private var mediaSession: MediaSession? = null

    private val playerController: PlayerController
        get() = (application as FileClawApp).playerController

    private val notificationProvider: PlaybackNotificationProvider by lazy {
        PlaybackNotificationProvider(
            context = this,
            isBackgroundPlayEnabled = { playerController.isBackgroundPlayEnabled() },
            onCloseCommand = { handleCloseCommand() }
        )
    }

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        Log.i(TAG, "PlayerPlaybackService.onCreate")
        setMediaNotificationProvider(notificationProvider)
        ensureSession()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        Log.d(TAG, "PlayerPlaybackService.onGetSession package=${controllerInfo.packageName}")
        return ensureSession()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Rich-first foreground guard satisfies Android's 5s startForeground contract immediately.
        ensureForegroundWithCurrentCard()

        // Explicit notification close button: pause, clear queue, and stop service.
        if (intent?.action == PlaybackNotificationProvider.ACTION_NOTIFICATION_CLOSE) {
            Log.i(TAG, "onStartCommand: ACTION_NOTIFICATION_CLOSE")
            handleCloseCommand()
            return START_NOT_STICKY
        }

        // Explicit internal stop action: remove foreground notification and stop self.
        // MediaSession is released exclusively in onDestroy().
        if (intent?.action == ACTION_STOP_SERVICE) {
            Log.i(TAG, "onStartCommand: ACTION_STOP_SERVICE")
            stopServiceGracefully()
            return START_NOT_STICKY
        }

        // If queue is empty and background play is OFF, route through the graceful stop path.
        if (playerController.uiState.value.queue.tracks.isEmpty() &&
            !playerController.isBackgroundPlayEnabled()
        ) {
            Log.d(TAG, "onStartCommand: empty queue with background play OFF -> graceful stop")
            stopServiceGracefully()
            return START_NOT_STICKY
        }
        ensureSession()
        return super.onStartCommand(intent, flags, startId)
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        Log.i(TAG, "onTaskRemoved: pausing without clearing queue and stopping service")
        ensureForegroundWithCurrentCard()
        playerController.pauseFromTaskRemoved()
        stopServiceGracefully()
    }

    override fun onDestroy() {
        Log.i(TAG, "PlayerPlaybackService.onDestroy (releasing MediaSession only)")
        isRunning = false
        notificationProvider.clearCachedState()
        mediaSession?.run {
            release()
        }
        mediaSession = null
        super.onDestroy()
    }

    /**
     * Posts the rich MediaStyle card immediately whenever an active track exists, falling
     * back to the minimal placeholder ONLY when `currentMediaItem == null`.
     */
    private fun ensureForegroundWithCurrentCard() {
        runCatching {
            val session = mediaSession
            val notification = if (session != null && session.player.currentMediaItem != null) {
                notificationProvider.buildMediaStyleNotification(
                    mediaSession = session,
                    actionFactory = notificationProvider.lastActionFactory
                )
            } else {
                notificationProvider.createMinimalPausedNotification()
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    PlaybackNotificationProvider.NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                )
            } else {
                startForeground(PlaybackNotificationProvider.NOTIFICATION_ID, notification)
            }
        }.onFailure { err ->
            Log.w(TAG, "ensureForegroundWithCurrentCard failed: ${err.message}")
        }
    }

    private fun stopServiceGracefully() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
        }
        isRunning = false
        stopSelf()
    }

    private fun handleCloseCommand() {
        Log.i(TAG, "notification close action received: pausing & clearing queue")
        playerController.stopAndClearFromNotification()
        stopServiceGracefully()
    }

    private fun ensureSession(): MediaSession {
        mediaSession?.let { return it }

        val sharedPlayer = playerController.getOrCreatePlayerForSession()
        val queueAwarePlayer = QueueAwareForwardingPlayer(
            delegate = sharedPlayer,
            controller = playerController
        )

        val openPlayerIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_PLAYER, true)
        }
        val sessionActivity = PendingIntent.getActivity(
            this,
            0,
            openPlayerIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val closeSessionCommand = SessionCommand(PlaybackNotificationProvider.ACTION_CLOSE, Bundle.EMPTY)

        return MediaSession.Builder(this, queueAwarePlayer)
            .setSessionActivity(sessionActivity)
            .setCallback(object : MediaSession.Callback {
                override fun onConnect(
                    session: MediaSession,
                    controller: MediaSession.ControllerInfo
                ): MediaSession.ConnectionResult {
                    val sessionCommands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS
                        .buildUpon()
                        .add(closeSessionCommand)
                        .build()
                    return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                        .setAvailableSessionCommands(sessionCommands)
                        .build()
                }

                override fun onCustomCommand(
                    session: MediaSession,
                    controller: MediaSession.ControllerInfo,
                    customCommand: SessionCommand,
                    args: Bundle
                ): ListenableFuture<SessionResult> {
                    if (customCommand.customAction == PlaybackNotificationProvider.ACTION_CLOSE) {
                        handleCloseCommand()
                        return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                    }
                    return super.onCustomCommand(session, controller, customCommand, args)
                }
            })
            .build()
            .also {
                mediaSession = it
                Log.i(TAG, "MediaSession created for shared ExoPlayer session=${sharedPlayer.audioSessionId}")
            }
    }

    /**
     * Routes lock-screen / notification Next and Previous commands through
     * [PlayerController]'s smart library queue state machine while keeping the
     * single underlying `ExoPlayer` instance intact.
     */
    private class QueueAwareForwardingPlayer(
        delegate: Player,
        private val controller: PlayerController
    ) : ForwardingPlayer(delegate) {

        override fun getAvailableCommands(): Player.Commands {
            val base = super.getAvailableCommands()
            return base.buildUpon()
                .addAll(
                    Player.COMMAND_SEEK_TO_NEXT,
                    Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                    Player.COMMAND_SEEK_TO_PREVIOUS,
                    Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                    Player.COMMAND_SEEK_BACK,
                    Player.COMMAND_SEEK_FORWARD
                )
                .build()
        }

        override fun isCommandAvailable(command: Int): Boolean {
            return when (command) {
                Player.COMMAND_SEEK_TO_NEXT,
                Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                Player.COMMAND_SEEK_TO_PREVIOUS,
                Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> controller.uiState.value.queue.tracks.isNotEmpty()
                Player.COMMAND_SEEK_BACK,
                Player.COMMAND_SEEK_FORWARD -> true
                else -> super.isCommandAvailable(command)
            }
        }

        override fun seekToNext() {
            controller.nextTrack()
        }

        override fun seekToNextMediaItem() {
            controller.nextTrack()
        }

        override fun seekToPrevious() {
            controller.previousTrack()
        }

        override fun seekToPreviousMediaItem() {
            controller.previousTrack()
        }
    }
}
