package com.example.core.video

import java.util.Locale

/** User-selectable playback decoder preference, persisted per video. */
enum class VideoDecoderMode(val label: String) {
    AUTO("Auto"),
    HARDWARE("Hardware"),
    VLC("VLC");

    fun next(): VideoDecoderMode = when (this) {
        AUTO -> HARDWARE
        HARDWARE -> VLC
        VLC -> AUTO
    }

    companion object {
        fun fromNameOrAuto(raw: String?): VideoDecoderMode =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: AUTO
    }
}

/** Ordered Auto-mode fallback stages: device hardware -> NextLib FFmpeg SW -> libVLC. */
enum class VideoAutoStage {
    HW_THEN_FFMPEG,
    FFMPEG_SW,
    VLC
}

/** Pure-Kotlin policy for decoder classification, error diagnostics, and fallback decisions. */
object VideoDecoderPolicy {

    const val AUDIO_SYNC_MIN_MS = -5_000L
    const val AUDIO_SYNC_MAX_MS = 5_000L
    const val AUDIO_SYNC_STEP_MS = 100L
    const val NO_FRAME_WATCHDOG_MS = 2_500L

    /** Returns the next Auto fallback stage, or null after libVLC (last resort). */
    fun nextAutoStage(current: VideoAutoStage): VideoAutoStage? = when (current) {
        VideoAutoStage.HW_THEN_FFMPEG -> VideoAutoStage.FFMPEG_SW
        VideoAutoStage.FFMPEG_SW -> VideoAutoStage.VLC
        VideoAutoStage.VLC -> null
    }

    /** Detects black video with audio / stuck decoder producing no video frames. */
    fun shouldTriggerNoFrameFallback(
        hasVideoTrack: Boolean,
        isPlaying: Boolean,
        hasRenderedFirstFrame: Boolean,
        elapsedPlayingMs: Long
    ): Boolean =
        hasVideoTrack && isPlaying && !hasRenderedFirstFrame && elapsedPlayingMs >= NO_FRAME_WATCHDOG_MS

    /** Classifies a MediaCodec/Media3/NextLib decoder name as `"HW"`, `"FFmpeg SW"`, or `"SW"`. */
    fun classifyDecoderKind(decoderName: String?): String {
        val lower = decoderName?.trim()?.lowercase(Locale.US).orEmpty()
        if (lower.isEmpty()) return "HW"
        return when {
            lower.contains("ffmpeg") || lower.startsWith("libffmpeg") -> "FFmpeg SW"
            lower.startsWith("c2.android.") ||
                lower.startsWith("omx.google.") ||
                lower.contains("software") ||
                lower.contains(".sw.") ||
                lower.startsWith("lib") -> "SW"
            else -> "HW"
        }
    }

    /** Formats the Properties dialog decoder line: `"HW / FFmpeg SW / VLC + reason"`. */
    fun formatPropertiesDecoderLabel(
        usingVlc: Boolean,
        videoDecoderName: String?,
        audioDecoderName: String?,
        reason: String?
    ): String {
        if (usingVlc) {
            val cleanReason = reason?.trim()?.takeIf { it.isNotEmpty() }
            return if (cleanReason != null) "VLC ($cleanReason)" else "VLC"
        }
        val videoKind = if (!videoDecoderName.isNullOrBlank()) {
            classifyDecoderKind(videoDecoderName)
        } else {
            "HW"
        }
        val parts = mutableListOf(
            if (!videoDecoderName.isNullOrBlank()) "$videoKind ($videoDecoderName)" else videoKind
        )
        if (!audioDecoderName.isNullOrBlank()) {
            val audioKind = classifyDecoderKind(audioDecoderName)
            parts.add("Audio: $audioKind ($audioDecoderName)")
        }
        val cleanReason = reason?.trim()?.takeIf { it.isNotEmpty() }
        if (cleanReason != null) {
            parts.add(cleanReason)
        }
        return parts.joinToString(" · ")
    }

    /** Builds a concise diagnostic string logged on Media3 errors and decoder switches. */
    fun formatDiagnosticSummary(
        errorCodeName: String?,
        videoCodec: String?,
        videoProfile: String?,
        width: Int,
        height: Int,
        audioCodec: String?,
        videoDecoderName: String?,
        audioDecoderName: String?
    ): String = buildString {
        append(errorCodeName?.ifBlank { "UNKNOWN_ERROR" } ?: "UNKNOWN_ERROR")
        val codecs = listOfNotNull(
            videoCodec?.takeIf { it.isNotBlank() }?.let { c ->
                if (!videoProfile.isNullOrBlank()) "$c ($videoProfile)" else c
            },
            audioCodec?.takeIf { it.isNotBlank() }
        )
        if (codecs.isNotEmpty()) {
            append(" · ")
            append(codecs.joinToString(" + "))
        }
        if (width > 0 && height > 0) {
            append(" · ${width}x${height}")
        }
        val decoders = listOfNotNull(
            videoDecoderName?.takeIf { it.isNotBlank() }?.let { "V:$it" },
            audioDecoderName?.takeIf { it.isNotBlank() }?.let { "A:$it" }
        )
        if (decoders.isNotEmpty()) {
            append(" · ")
            append(decoders.joinToString(", "))
        }
    }

    /**
     * Never play silently: returns false when the media declares audio tracks but NONE are
     * playable on the current Media3 decoder chain.
     */
    fun hasPlayableAudioTrack(hasAnyAudioTrack: Boolean, hasSupportedAudioTrack: Boolean): Boolean =
        !hasAnyAudioTrack || hasSupportedAudioTrack

    /** Chooses the alternate decoder mode offered by the `"Try another decoder"` button. */
    fun alternateMode(currentUsingVlc: Boolean, currentMode: VideoDecoderMode): VideoDecoderMode =
        when {
            currentUsingVlc || currentMode == VideoDecoderMode.VLC -> VideoDecoderMode.AUTO
            else -> VideoDecoderMode.VLC
        }

    /** Clamps audio sync delay into `-5000ms..+5000ms`. */
    fun clampAudioDelayMs(delayMs: Long): Long =
        delayMs.coerceIn(AUDIO_SYNC_MIN_MS, AUDIO_SYNC_MAX_MS)

    /** Formats audio or subtitle sync delay like `"+0.3s"`, `"-1.2s"`, or `"0.0s"`. */
    fun formatSyncDelayLabel(delayMs: Long): String {
        if (delayMs == 0L) return "0.0s"
        val sign = if (delayMs > 0L) "+" else "-"
        val absTenths = kotlin.math.abs(delayMs) / 100L
        return "$sign${absTenths / 10}.${absTenths % 10}s"
    }
}
