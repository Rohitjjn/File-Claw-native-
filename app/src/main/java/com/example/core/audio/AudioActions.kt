package com.example.core.audio

import android.content.Context
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File

/** Pure-Kotlin sleep timer state & preset definitions (`Off / 5 / 10 / 15 / 30 / 60 min`). */
object SleepTimerPolicy {
    val PRESET_MINUTES: List<Int> = listOf(0, 5, 10, 15, 30, 60)

    fun statusLabel(remainingSeconds: Long?): String {
        val sec = remainingSeconds ?: return "Off"
        if (sec <= 0L) return "Off"
        val mins = (sec + 59L) / 60L
        return "$mins min"
    }

    fun chipLabel(minutes: Int): String = if (minutes <= 0) "Off" else "$minutes min"

    fun toastForSelection(minutes: Int): String =
        if (minutes <= 0) "Sleep timer turned off" else "Sleep timer: $minutes min"

    fun nextRemainingSeconds(currentRemaining: Long?, tickSeconds: Long = 1L): Pair<Long?, Boolean> {
        val current = currentRemaining ?: return null to false
        val next = (current - tickSeconds).coerceAtLeast(0L)
        return if (next <= 0L) null to true else next to false
    }
}

sealed class RingtoneSetResult {
    data object Success : RingtoneSetResult()
    data object NeedsWriteSettingsPermission : RingtoneSetResult()
    data class Failure(val message: String) : RingtoneSetResult()
}

/**
 * Device-side audio actions: FileProvider share intent and Ringtone assignment
 * with safe permission recovery flow.
 */
object AudioActionHelper {

    fun shareAudioTrack(context: Context, track: AudioTrack): Result<Unit> = runCatching {
        val file = File(track.path)
        require(file.exists()) { "File no longer exists" }
        val uri: Uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val mime = track.mimeType.ifBlank { AudioFilePolicy.mimeTypeForExtension(track.extension) }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val chooser = Intent.createChooser(intent, "Share audio").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }

    fun setAsRingtone(context: Context, track: AudioTrack): RingtoneSetResult {
        if (!Settings.System.canWrite(context)) {
            return RingtoneSetResult.NeedsWriteSettingsPermission
        }
        val file = File(track.path)
        if (!file.exists()) {
            return RingtoneSetResult.Failure("Audio file not found")
        }
        val targetUri: Uri = track.contentUri?.let { runCatching { Uri.parse(it) }.getOrNull() }
            ?: runCatching {
                FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    file
                )
            }.getOrElse {
                return RingtoneSetResult.Failure("Unable to prepare ringtone URI")
            }

        return runCatching {
            RingtoneManager.setActualDefaultRingtoneUri(
                context,
                RingtoneManager.TYPE_RINGTONE,
                targetUri
            )
            RingtoneSetResult.Success
        }.getOrElse { err ->
            if (err is SecurityException) {
                RingtoneSetResult.NeedsWriteSettingsPermission
            } else {
                RingtoneSetResult.Failure(err.message ?: "Could not set ringtone")
            }
        }
    }

    fun buildWriteSettingsIntent(context: Context): Intent =
        Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
}
