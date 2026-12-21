package com.example.core.video

import android.app.Activity
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.os.Build
import android.util.Rational
import androidx.annotation.RequiresApi

/**
 * Shared Picture-in-Picture helper used by both the in-player "Pop player" action and
 * `MainActivity.onUserLeaveHint()` auto-PiP. Keeps aspect clamping, RemoteAction creation,
 * and `video_pip_auto` persistence in one place.
 */
object VideoPipController {
    const val MIN_PIP_RATIO = 0.418f
    const val MAX_PIP_RATIO = 2.39f
    const val UNAVAILABLE_TOAST = "Pop-up player unavailable on this device"

    fun clampAspectRatio(aspectRatio: Float): Float {
        if (!aspectRatio.isFinite() || aspectRatio <= 0f) return 16f / 9f
        return aspectRatio.coerceIn(MIN_PIP_RATIO, MAX_PIP_RATIO)
    }

    fun toRational(aspectRatio: Float): Rational {
        val clamped = clampAspectRatio(aspectRatio)
        return Rational((clamped * 1000f).toInt().coerceAtLeast(100), 1000)
    }

    fun isSupported(activity: Activity?): Boolean =
        activity != null &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            activity.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)

    fun isAutoPipEnabled(context: Context): Boolean =
        context.applicationContext
            .getSharedPreferences(VideoPipPolicy.PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(VideoPipPolicy.KEY_AUTO_PIP, VideoPipPolicy.DEFAULT_AUTO_PIP)

    fun setAutoPipEnabled(context: Context, enabled: Boolean) {
        context.applicationContext
            .getSharedPreferences(VideoPipPolicy.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(VideoPipPolicy.KEY_AUTO_PIP, enabled)
            .apply()
    }

    @RequiresApi(Build.VERSION_CODES.O)
    fun buildParams(
        context: Context,
        aspectRatio: Float,
        isPlaying: Boolean,
        hasPrev: Boolean,
        hasNext: Boolean,
        queueEmpty: Boolean
    ): PictureInPictureParams {
        val actions = VideoPipActionPolicy.buildActions(
            isPlaying = isPlaying,
            hasPrev = hasPrev,
            hasNext = hasNext,
            queueEmpty = queueEmpty
        ).mapIndexed { index, spec ->
            val iconRes = when (spec.kind) {
                VideoPipActionKind.PREV -> android.R.drawable.ic_media_previous
                VideoPipActionKind.PLAY_PAUSE ->
                    if (spec.showPauseIcon) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
                VideoPipActionKind.NEXT -> android.R.drawable.ic_media_next
            }
            val intent = Intent(spec.kind.actionString).setPackage(context.packageName)
            val pendingIntent = PendingIntent.getBroadcast(
                context,
                4200 + index,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            RemoteAction(
                Icon.createWithResource(context, iconRes),
                spec.title,
                spec.title,
                pendingIntent
            ).apply {
                isEnabled = spec.isEnabled
            }
        }
        return PictureInPictureParams.Builder()
            .setAspectRatio(toRational(aspectRatio))
            .setActions(actions)
            .build()
    }

    fun enter(
        activity: Activity?,
        aspectRatio: Float,
        isPlaying: Boolean,
        hasPrev: Boolean,
        hasNext: Boolean,
        queueEmpty: Boolean
    ): Boolean {
        if (activity == null || !isSupported(activity) || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return false
        }
        return runCatching {
            val params = buildParams(
                context = activity,
                aspectRatio = aspectRatio,
                isPlaying = isPlaying,
                hasPrev = hasPrev,
                hasNext = hasNext,
                queueEmpty = queueEmpty
            )
            activity.enterPictureInPictureMode(params)
        }.getOrDefault(false)
    }

    fun updateParams(
        activity: Activity?,
        aspectRatio: Float,
        isPlaying: Boolean,
        hasPrev: Boolean,
        hasNext: Boolean,
        queueEmpty: Boolean
    ) {
        if (activity == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        if (!activity.isInPictureInPictureMode) return
        runCatching {
            val params = buildParams(
                context = activity,
                aspectRatio = aspectRatio,
                isPlaying = isPlaying,
                hasPrev = hasPrev,
                hasNext = hasNext,
                queueEmpty = queueEmpty
            )
            activity.setPictureInPictureParams(params)
        }
    }
}
