package com.example.core.audio

import kotlin.math.abs
import kotlin.math.roundToInt

/** Snapshot of a single equalizer frequency band for UI rendering and persistence. */
data class EqualizerBandState(
    val index: Int,
    val centerFreqHz: Int,
    val percent: Int,
    val label: String
)

/** Immutable UI state exposed by [EqualizerEngine] to Compose screens. */
data class EqualizerUiState(
    val enabled: Boolean = false,
    val activePresetName: String = EqualizerStatePolicy.PRESET_FLAT,
    val bands: List<EqualizerBandState> = EqualizerStatePolicy.defaultBands(),
    val minLevelMb: Int = EqualizerStatePolicy.DEFAULT_MIN_MB,
    val maxLevelMb: Int = EqualizerStatePolicy.DEFAULT_MAX_MB,
    val deviceSupported: Boolean = true,
    val isAttached: Boolean = false
) {
    val bandCount: Int
        get() = bands.size

    val bandLevelsPercent: List<Int>
        get() = bands.map { it.percent }

    val isCustom: Boolean
        get() = EqualizerStatePolicy.isCustom(bandLevelsPercent, bandCount)

    val statusLabel: String
        get() = when {
            !deviceSupported -> "Unavailable on this device"
            !enabled -> "Off"
            else -> activePresetName
        }
}

/** Pure-Kotlin equalizer preset definitions, math conversions, and CSV serialization. */
object EqualizerStatePolicy {

    const val BAND_COUNT_FALLBACK = 5
    const val MIN_PERCENT = -100
    const val MAX_PERCENT = 100
    const val DEFAULT_MIN_MB = -1500
    const val DEFAULT_MAX_MB = 1500

    const val PRESET_FLAT = "Flat"
    const val PRESET_BASS_BOOST = "Bass Boost"
    const val PRESET_VOCAL = "Vocal"
    const val PRESET_TREBLE_BOOST = "Treble Boost"
    const val PRESET_ROCK = "Rock"
    const val PRESET_ELECTRONIC = "Electronic"
    const val PRESET_CUSTOM = "Custom"

    private val DEFAULT_CENTER_FREQ_HZ = listOf(60, 230, 910, 3600, 14000)

    /**
     * Exact preset order and percent values required by the Round 20 spec.
     * Kept in a [LinkedHashMap] so UI chip order is deterministic.
     */
    val PRESETS: Map<String, List<Int>> = linkedMapOf(
        PRESET_FLAT to listOf(0, 0, 0, 0, 0),
        PRESET_BASS_BOOST to listOf(90, 60, 20, 0, 0),
        PRESET_VOCAL to listOf(-20, 25, 70, 35, 0),
        PRESET_TREBLE_BOOST to listOf(0, 0, 10, 55, 90),
        PRESET_ROCK to listOf(65, 35, -15, 45, 60),
        PRESET_ELECTRONIC to listOf(80, 45, -5, 20, 70)
    )

    val PRESET_NAMES: List<String> = PRESETS.keys.toList()

    fun defaultBands(levels: List<Int> = PRESETS.getValue(PRESET_FLAT)): List<EqualizerBandState> =
        DEFAULT_CENTER_FREQ_HZ.mapIndexed { index, hz ->
            val pct = clampPercent(levels.getOrElse(index) { 0 })
            EqualizerBandState(
                index = index,
                centerFreqHz = hz,
                percent = pct,
                label = formatFrequencyHz(hz)
            )
        }

    fun clampPercent(value: Int): Int = value.coerceIn(MIN_PERCENT, MAX_PERCENT)

    /**
     * Converts a normalized band percent (`-100..100`) to device millibels (`minMb..maxMb`).
     * Supports asymmetric ranges around 0 mB (e.g., `-1500..1200`) safely.
     */
    fun percentToMillibel(percent: Int, minMb: Int, maxMb: Int): Int {
        val safeMin = minOf(minMb, maxMb)
        val safeMax = maxOf(minMb, maxMb)
        if (safeMin == safeMax) return safeMin

        val clamped = clampPercent(percent)
        val mapped = when {
            safeMin < 0 && safeMax > 0 -> {
                if (clamped >= 0) {
                    (clamped / 100.0) * safeMax
                } else {
                    (abs(clamped) / 100.0) * safeMin
                }
            }
            else -> {
                val fraction = (clamped - MIN_PERCENT) / 200.0
                safeMin + fraction * (safeMax - safeMin)
            }
        }
        return mapped.roundToInt().coerceIn(safeMin, safeMax)
    }

    /**
     * Converts a device millibel value (`minMb..maxMb`) back to normalized percent (`-100..100`).
     */
    fun millibelToPercent(millibel: Int, minMb: Int, maxMb: Int): Int {
        val safeMin = minOf(minMb, maxMb)
        val safeMax = maxOf(minMb, maxMb)
        if (safeMin == safeMax) return 0

        val clampedMb = millibel.coerceIn(safeMin, safeMax)
        val mapped = when {
            safeMin < 0 && safeMax > 0 -> {
                if (clampedMb >= 0) {
                    (clampedMb.toDouble() / safeMax) * 100.0
                } else {
                    -(clampedMb.toDouble() / safeMin) * 100.0
                }
            }
            else -> {
                val fraction = (clampedMb - safeMin).toDouble() / (safeMax - safeMin)
                MIN_PERCENT + fraction * 200.0
            }
        }
        return clampPercent(mapped.roundToInt())
    }

    /** Resamples a 5-band preset curve onto any device band count via linear interpolation. */
    fun resampleLevels(source: List<Int>, targetBandCount: Int): List<Int> {
        val safeCount = targetBandCount.coerceAtLeast(1)
        if (source.isEmpty()) return List(safeCount) { 0 }
        if (source.size == safeCount) return source.map(::clampPercent)
        if (safeCount == 1) return listOf(clampPercent(source[source.size / 2]))
        if (source.size == 1) return List(safeCount) { clampPercent(source.first()) }

        return List(safeCount) { idx ->
            val pos = idx.toDouble() * (source.size - 1) / (safeCount - 1)
            val low = pos.toInt().coerceIn(0, source.lastIndex)
            val high = (low + 1).coerceIn(0, source.lastIndex)
            val frac = pos - low
            val interpolated = source[low] + (source[high] - source[low]) * frac
            clampPercent(interpolated.roundToInt())
        }
    }

    fun presetLevelsFor(presetName: String, bandCount: Int = BAND_COUNT_FALLBACK): List<Int> {
        val base = PRESETS[presetName] ?: PRESETS.getValue(PRESET_FLAT)
        return resampleLevels(base, bandCount)
    }

    /** Returns the matching named preset for [levels], or [PRESET_CUSTOM] if none match. */
    fun presetFor(levels: List<Int>, bandCount: Int = levels.size.coerceAtLeast(1)): String {
        val normalized = resampleLevels(levels, bandCount)
        for ((name, preset) in PRESETS) {
            if (resampleLevels(preset, bandCount) == normalized) {
                return name
            }
        }
        return PRESET_CUSTOM
    }

    fun isCustom(levels: List<Int>, bandCount: Int = levels.size.coerceAtLeast(1)): Boolean =
        presetFor(levels, bandCount) == PRESET_CUSTOM

    fun formatFrequencyMilliHz(milliHz: Int): String =
        formatFrequencyHz((milliHz.coerceAtLeast(0) / 1000.0).roundToInt())

    fun formatFrequencyHz(hz: Int): String {
        val safeHz = hz.coerceAtLeast(0)
        return if (safeHz >= 1000) {
            val khz = safeHz / 1000.0
            if (safeHz % 1000 == 0) {
                "${safeHz / 1000} kHz"
            } else {
                val formatted = String.format(java.util.Locale.US, "%.1f", khz)
                val trimmed = if (formatted.endsWith(".0")) formatted.dropLast(2) else formatted
                "$trimmed kHz"
            }
        } else {
            "$safeHz Hz"
        }
    }

    fun formatPercentLabel(percent: Int): String {
        val clamped = clampPercent(percent)
        return if (clamped > 0) "+$clamped%" else "$clamped%"
    }

    fun presetTestTag(presetName: String): String =
        "equalizer_preset_" + presetName.trim().lowercase(java.util.Locale.US).replace(' ', '_')

    fun encodeBandLevelsCsv(levels: List<Int>): String =
        levels.joinToString(",") { clampPercent(it).toString() }

    fun parseBandLevelsCsv(csv: String?, targetBandCount: Int): List<Int> {
        val safeCount = targetBandCount.coerceAtLeast(1)
        if (csv.isNullOrBlank()) return List(safeCount) { 0 }
        val parsed = csv.split(',')
            .mapNotNull { it.trim().toIntOrNull()?.let(::clampPercent) }
        return if (parsed.isEmpty()) List(safeCount) { 0 } else resampleLevels(parsed, safeCount)
    }
}

/** Pure-Kotlin decision summary for background playback transitions and notifications. */
data class BackgroundPlaybackDecision(
    val shouldStartService: Boolean,
    val shouldPauseOnAppHidden: Boolean,
    val shouldRequestNotificationPermission: Boolean,
    val toastMessage: String
)

/**
 * Pure-Kotlin policy defining background playback behavior, permission prompts,
 * and exact toast copy for Round 20.
 */
object BackgroundPlaybackPolicy {

    const val ANDROID_TIRAMISU_API = 33

    const val TOAST_ON = "Background play on — notification and lock-screen controls added"
    const val TOAST_OFF = "Background play off — music pauses when you leave the app"
    const val TOAST_NOTIFICATION_BLOCKED =
        "Notification blocked — playback continues but without controls"

    fun notificationNeeded(
        backgroundPlayEnabled: Boolean,
        sdkInt: Int,
        hasPostNotificationsPermission: Boolean
    ): Boolean = backgroundPlayEnabled && sdkInt >= ANDROID_TIRAMISU_API && !hasPostNotificationsPermission

    fun shouldPauseWhenAppHidden(backgroundPlayEnabled: Boolean): Boolean =
        !backgroundPlayEnabled

    /**
     * When the user navigates back out of the player screen:
     * - Background play ON -> keep playing (return false).
     * - Background play OFF -> pause while keeping queue and position (return true).
     */
    fun shouldPauseOnPlayerExit(backgroundPlayEnabled: Boolean): Boolean =
        !backgroundPlayEnabled

    fun toastFor(backgroundPlayEnabled: Boolean): String =
        if (backgroundPlayEnabled) TOAST_ON else TOAST_OFF

    fun toastForNotificationBlocked(): String = TOAST_NOTIFICATION_BLOCKED

    fun evaluateToggle(
        targetEnabled: Boolean,
        sdkInt: Int,
        hasPostNotificationsPermission: Boolean
    ): BackgroundPlaybackDecision = BackgroundPlaybackDecision(
        shouldStartService = targetEnabled,
        shouldPauseOnAppHidden = shouldPauseWhenAppHidden(targetEnabled),
        shouldRequestNotificationPermission = notificationNeeded(
            backgroundPlayEnabled = targetEnabled,
            sdkInt = sdkInt,
            hasPostNotificationsPermission = hasPostNotificationsPermission
        ),
        toastMessage = toastFor(targetEnabled)
    )
}

/**
 * Pure-Kotlin policy governing whether the MediaSession foreground service should run.
 * Round 21: active playback ALWAYS exposes a live media notification regardless of the
 * background-play toggle; the toggle controls survival on leaving the screen/app.
 */
object PlaybackForegroundPolicy {
    fun shouldRunForeground(isPlaying: Boolean): Boolean = isPlaying

    /**
     * Mirrors whether an internal stop request should be dispatched via
     * `startForegroundService` (app hidden / background-restricted) vs foreground path.
     */
    fun shouldSendStopFromForeground(shouldUseStartForegroundService: Boolean): Boolean =
        shouldUseStartForegroundService

    /**
     * Idempotence guard for exiting the player screen when background play is OFF:
     * only pause/stop when playback is active or the service is still running.
     */
    fun shouldPauseAndStop(isPlaying: Boolean, serviceRunning: Boolean): Boolean =
        isPlaying || serviceRunning

    /** Cancels any in-flight track prepare/load when leaving the player with background play OFF. */
    fun shouldForceStopPendingLoad(backgroundPlayEnabled: Boolean): Boolean =
        !backgroundPlayEnabled
}

/** Pure-Kotlin defaults & parsing for persisted shuffle/repeat settings (`player_session_prefs`). */
object PlayerSessionPrefsPolicy {
    const val PREFS_NAME = "player_session_prefs"
    const val KEY_SHUFFLE_ENABLED = "shuffle_enabled"
    const val KEY_REPEAT_MODE = "repeat_mode"
    const val KEY_LAST_TRACK_PATH = "last_track_path"
    const val KEY_LAST_POSITION_MS = "last_position_ms"
    const val KEY_LAST_DURATION_MS = "last_duration_ms"

    fun parseRepeatMode(raw: String?): RepeatMode = when (raw?.trim()?.uppercase(java.util.Locale.US)) {
        "OFF" -> RepeatMode.OFF
        "ONE" -> RepeatMode.ONE
        "ALL" -> RepeatMode.ALL
        else -> RepeatMode.ALL
    }

    fun encodeRepeatMode(mode: RepeatMode): String = mode.name

    /** Prevents tearing down or blanking out a valid saved position with a bogus 0ms write. */
    fun shouldPersistPosition(newPositionMs: Long, existingSavedMs: Long, isPlayerPrepared: Boolean): Boolean {
        if (!isPlayerPrepared) return false
        return newPositionMs > 0L || existingSavedMs <= 0L
    }
}
