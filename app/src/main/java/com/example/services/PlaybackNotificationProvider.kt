package com.example.services

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.annotation.OptIn
import androidx.core.app.NotificationCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaNotification
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaStyleNotificationHelper
import androidx.media3.session.SessionCommand
import com.example.R
import com.example.core.audio.PlaybackNotificationMetadataPolicy
import com.example.ui.player.PlayerArtworkPaletteExtractor
import com.google.common.collect.ImmutableList

/**
 * Custom Media3 [MediaNotification.Provider] rendering a rich `MediaStyle` notification
 * for the shade and lock screen with embedded artwork (or branded vinyl fallback),
 * previous/play-pause/next controls, and a close action that pauses and clears the queue.
 */
@OptIn(UnstableApi::class)
class PlaybackNotificationProvider(
    private val context: Context,
    private val isBackgroundPlayEnabled: () -> Boolean,
    private val onCloseCommand: () -> Unit
) : MediaNotification.Provider {

    companion object {
        const val NOTIFICATION_ID = 2001
        const val ACTION_CLOSE = "com.example.action.PLAYER_NOTIFICATION_CLOSE"
    }

    private var cachedArtBytesHash: Int = 0
    private var cachedArtBitmap: Bitmap? = null
    private var cachedAccentColor: Int = PlaybackNotificationMetadataPolicy.DEFAULT_ACCENT_COLOR_ARGB
    private val fallbackVinylBitmap: Bitmap by lazy { createBrandedVinylFallbackBitmap() }

    override fun createNotification(
        mediaSession: MediaSession,
        customLayout: ImmutableList<CommandButton>,
        actionFactory: MediaNotification.ActionFactory,
        onNotificationChangedCallback: MediaNotification.Provider.Callback
    ): MediaNotification {
        ensureNotificationChannel()

        val player = mediaSession.player
        val metadata = player.mediaMetadata
        val title = PlaybackNotificationMetadataPolicy.formatContentTitle(metadata.title?.toString())
        val contentText = PlaybackNotificationMetadataPolicy.formatContentText(
            artist = metadata.artist?.toString(),
            album = metadata.albumTitle?.toString()
        )

        val artBytes = metadata.artworkData
        val largeIcon = resolveLargeIconBitmap(artBytes)
        val accentColor = resolveAccentColor(artBytes, largeIcon)

        val prevAction = actionFactory.createMediaAction(
            mediaSession,
            IconCompat.createWithResource(context, android.R.drawable.ic_media_previous),
            "Previous",
            Player.COMMAND_SEEK_TO_PREVIOUS
        )
        val playPauseAction = actionFactory.createMediaAction(
            mediaSession,
            IconCompat.createWithResource(
                context,
                if (player.isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
            ),
            if (player.isPlaying) "Pause" else "Play",
            Player.COMMAND_PLAY_PAUSE
        )
        val nextAction = actionFactory.createMediaAction(
            mediaSession,
            IconCompat.createWithResource(context, android.R.drawable.ic_media_next),
            "Next",
            Player.COMMAND_SEEK_TO_NEXT
        )
        val closeAction = actionFactory.createCustomAction(
            mediaSession,
            IconCompat.createWithResource(context, android.R.drawable.ic_menu_close_clear_cancel),
            "Close",
            ACTION_CLOSE,
            Bundle.EMPTY
        )

        val mediaStyle = MediaStyleNotificationHelper.MediaStyle(mediaSession)
            .setShowActionsInCompactView(0, 1, 2)

        val isPlaying = player.isPlaying
        val isQueueEmpty = player.currentMediaItem == null
        val ongoing = isPlaying || (isBackgroundPlayEnabled() && !isQueueEmpty)

        val builder = NotificationCompat.Builder(context, PlaybackNotificationMetadataPolicy.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setLargeIcon(largeIcon)
            .setContentTitle(title)
            .setContentText(contentText)
            .setSubText(PlaybackNotificationMetadataPolicy.SUB_TEXT)
            .setColor(accentColor)
            .setColorized(true)
            .setShowWhen(false)
            .setOngoing(ongoing)
            .setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(mediaSession.sessionActivity)
            .setStyle(mediaStyle)
            .addAction(prevAction)
            .addAction(playPauseAction)
            .addAction(nextAction)
            .addAction(closeAction)

        // Attach a cancellable delete intent when not strictly ongoing.
        if (!ongoing) {
            builder.setAutoCancel(false)
        }

        Log.i("PLAYER_BG", "media notification posted")
        return MediaNotification(NOTIFICATION_ID, builder.build())
    }

    override fun handleCustomCommand(
        session: MediaSession,
        action: String,
        extras: Bundle
    ): Boolean {
        if (action == ACTION_CLOSE) {
            onCloseCommand()
            return true
        }
        return false
    }

    /**
     * Minimal paused notification posted synchronously on `onStartCommand` before
     * Media3 builds the full MediaStyle card, satisfying the foreground-service contract.
     */
    fun createMinimalPausedNotification(): Notification {
        ensureNotificationChannel()
        return NotificationCompat.Builder(context, PlaybackNotificationMetadataPolicy.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setLargeIcon(fallbackVinylBitmap)
            .setContentTitle(PlaybackNotificationMetadataPolicy.SUB_TEXT)
            .setContentText("Preparing playback…")
            .setColor(PlaybackNotificationMetadataPolicy.DEFAULT_ACCENT_COLOR_ARGB)
            .setShowWhen(false)
            .setOnlyAlertOnce(true)
            .setOngoing(false)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (nm.getNotificationChannel(PlaybackNotificationMetadataPolicy.CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            PlaybackNotificationMetadataPolicy.CHANNEL_ID,
            PlaybackNotificationMetadataPolicy.CHANNEL_NAME,
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Playback controls and now-playing artwork for File Claw"
            setShowBadge(false)
            lockscreenVisibility = NotificationCompat.VISIBILITY_PUBLIC
        }
        nm.createNotificationChannel(channel)
    }

    private fun resolveLargeIconBitmap(artBytes: ByteArray?): Bitmap {
        if (artBytes == null || artBytes.isEmpty()) {
            cachedArtBytesHash = 0
            cachedArtBitmap = null
            cachedAccentColor = PlaybackNotificationMetadataPolicy.DEFAULT_ACCENT_COLOR_ARGB
            return fallbackVinylBitmap
        }
        val hash = artBytes.contentHashCode()
        if (hash == cachedArtBytesHash) {
            cachedArtBitmap?.takeIf { !it.isRecycled }?.let { return it }
        }
        val decoded = runCatching {
            BitmapFactory.decodeByteArray(artBytes, 0, artBytes.size)
        }.getOrNull()
        if (decoded != null) {
            cachedArtBytesHash = hash
            cachedArtBitmap = decoded
            val triplet = PlayerArtworkPaletteExtractor.extractArgbTriplet(hash.toString(), decoded)
            cachedAccentColor = triplet.getOrElse(0) {
                PlaybackNotificationMetadataPolicy.DEFAULT_ACCENT_COLOR_ARGB
            }
            return decoded
        }
        return fallbackVinylBitmap
    }

    private fun resolveAccentColor(artBytes: ByteArray?, largeIcon: Bitmap): Int {
        if (artBytes == null || artBytes.isEmpty() || largeIcon === fallbackVinylBitmap) {
            return PlaybackNotificationMetadataPolicy.DEFAULT_ACCENT_COLOR_ARGB
        }
        return cachedAccentColor
    }

    /** Draws a branded editorial vinyl disc bitmap when the active track has no embedded cover art. */
    private fun createBrandedVinylFallbackBitmap(): Bitmap {
        val size = 256
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val center = size / 2f

        // Warm paper background
        canvas.drawColor(0xFFEDE7DC.toInt())

        // Vinyl disc radial body
        val discPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                center,
                center,
                size * 0.44f,
                intArrayOf(0xFF292725.toInt(), 0xFF171615.toInt(), 0xFF2E2C29.toInt(), 0xFF141312.toInt()),
                floatArrayOf(0f, 0.58f, 0.60f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(center, center, size * 0.44f, discPaint)

        // Concentric groove hints
        val groovePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
            color = 0x18FFFFFF
        }
        canvas.drawCircle(center, center, size * 0.36f, groovePaint)
        canvas.drawCircle(center, center, size * 0.30f, groovePaint)

        // Editorial terracotta center label
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = PlaybackNotificationMetadataPolicy.DEFAULT_ACCENT_COLOR_ARGB
        }
        canvas.drawCircle(center, center, size * 0.17f, labelPaint)

        // Spindle dot
        val spindlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF1A1918.toInt()
        }
        canvas.drawCircle(center, center, size * 0.035f, spindlePaint)
        return bmp
    }
}
