package com.example.services

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
import com.example.R
import com.example.core.audio.NotificationArtworkPolicy
import com.example.core.audio.PlaybackNotificationMetadataPolicy
import com.example.core.audio.PlaybackNotificationPostPolicy
import com.example.ui.player.PlayerArtworkPaletteExtractor
import com.google.common.collect.ImmutableList

/**
 * Custom Media3 [MediaNotification.Provider] rendering a rich `MediaStyle` notification
 * for the shade and lock screen with embedded artwork (or per-track Editorial gradient +
 * monogram fallback), Media3-native [MediaNotification.ActionFactory] transport actions,
 * and a close action that pauses and clears the queue.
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
        const val ACTION_NOTIFICATION_CLOSE = ACTION_CLOSE
        private const val REQ_CODE_CLOSE = 2014
    }

    @Volatile
    var lastActionFactory: MediaNotification.ActionFactory? = null
        private set

    private var cachedArtBytesHash: Int = 0
    private var cachedArtBitmap: Bitmap? = null
    private var cachedArtAccentColor: Int = PlaybackNotificationMetadataPolicy.DEFAULT_ACCENT_COLOR_ARGB
    private var cachedFallbackMediaId: String = ""
    private var cachedFallbackAccentColor: Int = PlaybackNotificationMetadataPolicy.DEFAULT_ACCENT_COLOR_ARGB

    override fun createNotification(
        mediaSession: MediaSession,
        customLayout: ImmutableList<CommandButton>,
        actionFactory: MediaNotification.ActionFactory,
        onNotificationChangedCallback: MediaNotification.Provider.Callback
    ): MediaNotification {
        lastActionFactory = actionFactory
        val notification = buildMediaStyleNotification(mediaSession, actionFactory)
        return MediaNotification(NOTIFICATION_ID, notification)
    }

    /**
     * Builds the full rich `MediaStyle` notification directly from [mediaSession].
     * Uses Media3's [actionFactory] for transport buttons so every tap routes natively
     * through [MediaSession] / `QueueAwareForwardingPlayer` without manual broadcast intents.
     */
    fun buildMediaStyleNotification(
        mediaSession: MediaSession,
        actionFactory: MediaNotification.ActionFactory? = lastActionFactory
    ): Notification {
        ensureNotificationChannel()

        val player = mediaSession.player
        val metadata = player.mediaMetadata
        val rawTitle = metadata.title?.toString()
        val mediaId = player.currentMediaItem?.mediaId.orEmpty()
        val folderName = metadata.extras?.getString(PlaybackNotificationMetadataPolicy.EXTRA_FOLDER_NAME)

        val title = PlaybackNotificationMetadataPolicy.formatContentTitle(rawTitle)
        val contentText = PlaybackNotificationMetadataPolicy.formatContentText(
            artist = metadata.artist?.toString(),
            album = metadata.albumTitle?.toString(),
            folderName = folderName,
            title = rawTitle
        )

        val artBytes = metadata.artworkData
        val largeIcon = resolveLargeIconBitmap(artBytes, mediaId, title)
        val accentColor = resolveAccentColor(artBytes, mediaId, largeIcon)

        val isPlaying = player.isPlaying
        val hasActiveItem = player.currentMediaItem != null
        val ongoing = PlaybackNotificationPostPolicy.isOngoing(
            isPlaying = isPlaying,
            hasActiveItem = hasActiveItem,
            backgroundPlayEnabled = isBackgroundPlayEnabled()
        )
        val actions = PlaybackNotificationPostPolicy.decideTransportAction(
            isPlaying = isPlaying,
            hasQueue = hasActiveItem
        )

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

        var addedTransportCount = 0
        for (action in actions) {
            when (action) {
                PlaybackNotificationPostPolicy.TransportAction.PREVIOUS -> {
                    val intent = actionFactory?.createMediaActionPendingIntent(
                        mediaSession,
                        Player.COMMAND_SEEK_TO_PREVIOUS.toLong()
                    ) ?: continue
                    builder.addAction(
                        NotificationCompat.Action.Builder(
                            android.R.drawable.ic_media_previous,
                            "Previous",
                            intent
                        ).build()
                    )
                    addedTransportCount++
                }
                PlaybackNotificationPostPolicy.TransportAction.PLAY -> {
                    val intent = actionFactory?.createMediaActionPendingIntent(
                        mediaSession,
                        Player.COMMAND_PLAY_PAUSE.toLong()
                    ) ?: continue
                    builder.addAction(
                        NotificationCompat.Action.Builder(
                            android.R.drawable.ic_media_play,
                            "Play",
                            intent
                        ).build()
                    )
                    addedTransportCount++
                }
                PlaybackNotificationPostPolicy.TransportAction.PAUSE -> {
                    val intent = actionFactory?.createMediaActionPendingIntent(
                        mediaSession,
                        Player.COMMAND_PLAY_PAUSE.toLong()
                    ) ?: continue
                    builder.addAction(
                        NotificationCompat.Action.Builder(
                            android.R.drawable.ic_media_pause,
                            "Pause",
                            intent
                        ).build()
                    )
                    addedTransportCount++
                }
                PlaybackNotificationPostPolicy.TransportAction.NEXT -> {
                    val intent = actionFactory?.createMediaActionPendingIntent(
                        mediaSession,
                        Player.COMMAND_SEEK_TO_NEXT.toLong()
                    ) ?: continue
                    builder.addAction(
                        NotificationCompat.Action.Builder(
                            android.R.drawable.ic_media_next,
                            "Next",
                            intent
                        ).build()
                    )
                    addedTransportCount++
                }
                PlaybackNotificationPostPolicy.TransportAction.CLOSE -> {
                    val closeAction = actionFactory?.createCustomAction(
                        mediaSession,
                        IconCompat.createWithResource(context, android.R.drawable.ic_menu_close_clear_cancel),
                        "Close",
                        ACTION_CLOSE,
                        Bundle.EMPTY
                    ) ?: NotificationCompat.Action.Builder(
                        android.R.drawable.ic_menu_close_clear_cancel,
                        "Close",
                        buildClosePendingIntent()
                    ).build()
                    builder.addAction(closeAction)
                }
            }
        }

        val mediaStyle = MediaStyleNotificationHelper.MediaStyle(mediaSession)
        if (addedTransportCount >= 3) {
            mediaStyle.setShowActionsInCompactView(0, 1, 2)
        }
        builder.setStyle(mediaStyle)

        if (!ongoing) {
            builder.setAutoCancel(false)
        }

        Log.i("PLAYER_BG", "media notification posted")
        return builder.build()
    }

    private fun buildClosePendingIntent(): PendingIntent {
        val intent = Intent(context, PlayerPlaybackService::class.java).apply {
            action = ACTION_NOTIFICATION_CLOSE
        }
        return PendingIntent.getService(
            context,
            REQ_CODE_CLOSE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    override fun handleCustomCommand(
        session: MediaSession,
        action: String,
        extras: Bundle
    ): Boolean {
        if (action == ACTION_CLOSE || action == ACTION_NOTIFICATION_CLOSE) {
            onCloseCommand()
            return true
        }
        return false
    }

    /** Clears transient [MediaNotification.ActionFactory] and decoded artwork references on service destroy. */
    fun clearCachedState() {
        lastActionFactory = null
        cachedArtBytesHash = 0
        cachedArtBitmap = null
        cachedArtAccentColor = PlaybackNotificationMetadataPolicy.DEFAULT_ACCENT_COLOR_ARGB
        cachedFallbackMediaId = ""
        cachedFallbackAccentColor = PlaybackNotificationMetadataPolicy.DEFAULT_ACCENT_COLOR_ARGB
    }

    /**
     * Minimal placeholder notification used ONLY when `player.currentMediaItem == null`,
     * satisfying Android's `startForeground()` contract until a track loads.
     */
    fun createMinimalPausedNotification(): Notification {
        ensureNotificationChannel()
        val placeholderIcon = NotificationArtworkPolicy.getOrCreateFallbackBitmap("fileclaw_idle", "F")
        return NotificationCompat.Builder(context, PlaybackNotificationMetadataPolicy.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setLargeIcon(placeholderIcon)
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

    private fun resolveLargeIconBitmap(artBytes: ByteArray?, mediaId: String, title: String): Bitmap {
        if (artBytes != null && artBytes.isNotEmpty()) {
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
                cachedArtAccentColor = triplet.getOrElse(0) {
                    PlaybackNotificationMetadataPolicy.DEFAULT_ACCENT_COLOR_ARGB
                }
                return decoded
            }
        }
        return NotificationArtworkPolicy.getOrCreateFallbackBitmap(mediaId, title)
    }

    private fun resolveAccentColor(artBytes: ByteArray?, mediaId: String, largeIcon: Bitmap): Int {
        if (artBytes != null && artBytes.isNotEmpty() && largeIcon === cachedArtBitmap) {
            return cachedArtAccentColor
        }
        if (cachedFallbackMediaId != mediaId) {
            val fallbackSeed = NotificationArtworkPolicy.selectGradientColors(mediaId).second
            val triplet = PlayerArtworkPaletteExtractor.extractArgbTriplet("fallback_$mediaId", largeIcon)
            cachedFallbackAccentColor = triplet.getOrElse(0) { fallbackSeed }
            cachedFallbackMediaId = mediaId
        }
        return cachedFallbackAccentColor
    }
}
