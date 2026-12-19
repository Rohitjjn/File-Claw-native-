package com.example.services

import android.app.PendingIntent
import android.content.Intent
import android.util.Log
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.example.FileClawApp
import com.example.MainActivity
import com.example.core.audio.PlayerController

/**
 * Media3 [MediaSessionService] backing true background playback, MediaStyle notification,
 * and lock-screen transport controls.
 *
 * Runs in the same process as [FileClawApp] and wraps the single shared [ExoPlayer]
 * owned by [PlayerController]. Releases **only** the [MediaSession] on destroy so the
 * shared player survives service stop/restart cleanly.
 */
class PlayerPlaybackService : MediaSessionService() {

    companion object {
        const val TAG = "PLAYER_BG"
        const val EXTRA_OPEN_PLAYER = "com.example.extra.OPEN_PLAYER"
    }

    private var mediaSession: MediaSession? = null

    private val playerController: PlayerController
        get() = (application as FileClawApp).playerController

    override fun onCreate() {
        super.onCreate()
        Log.i(TAG, "PlayerPlaybackService.onCreate")
        ensureSession()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        Log.d(TAG, "PlayerPlaybackService.onGetSession package=${controllerInfo.packageName}")
        return ensureSession()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureSession()
        return super.onStartCommand(intent, flags, startId)
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        val keepAlive = playerController.isBackgroundPlayEnabled() && (player?.isPlaying == true)
        if (keepAlive) {
            Log.i(TAG, "onTaskRemoved: keeping service alive (background play ON & playing)")
        } else {
            Log.i(TAG, "onTaskRemoved: stopping service (bgEnabled=${playerController.isBackgroundPlayEnabled()} playing=${player?.isPlaying == true})")
            stopSelf()
        }
    }

    override fun onDestroy() {
        Log.i(TAG, "PlayerPlaybackService.onDestroy (releasing MediaSession only)")
        mediaSession?.run {
            release()
        }
        mediaSession = null
        super.onDestroy()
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

        return MediaSession.Builder(this, queueAwarePlayer)
            .setSessionActivity(sessionActivity)
            .build()
            .also {
                mediaSession = it
                Log.i(TAG, "MediaSession created for shared ExoPlayer session=${sharedPlayer.audioSessionId}")
            }
    }

    /**
     * Routes lock-screen / notification Next and Previous commands through
     * [PlayerController]'s parent-folder queue state machine while keeping the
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
                    Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM
                )
                .build()
        }

        override fun isCommandAvailable(command: Int): Boolean {
            return when (command) {
                Player.COMMAND_SEEK_TO_NEXT,
                Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                Player.COMMAND_SEEK_TO_PREVIOUS,
                Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> controller.uiState.value.queue.tracks.isNotEmpty()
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
