package com.example.core.audio

import android.content.Context
import android.content.SharedPreferences
import android.media.audiofx.Equalizer
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Thread-safe singleton wrapper around Android's hardware/software [Equalizer] audio effect.
 *
 * Scoped to the music player's single [ExoPlayer] `audioSessionId` (never global session 0),
 * persists settings locally in `player_eq_prefs`, and degrades gracefully when a device
 * omits or denies the effect.
 */
object EqualizerEngine {

    private const val TAG = "PLAYER_EQ"
    private const val PREFS_NAME = "player_eq_prefs"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_PRESET_NAME = "preset_name"
    private const val KEY_BAND_LEVELS_CSV = "band_levels_csv"

    private val lock = Any()
    private var appContext: Context? = null
    private var audioEffect: Equalizer? = null
    private var attachedSessionId: Int = -1
    private var prefsLoaded = false

    private val _uiState = MutableStateFlow(EqualizerUiState())
    val uiState: StateFlow<EqualizerUiState> = _uiState.asStateFlow()

    /** Loads persisted equalizer preferences once so UI renders saved state before playback starts. */
    fun initialize(context: Context) {
        synchronized(lock) {
            appContext = context.applicationContext
            if (prefsLoaded) return
            val prefs = prefs(context.applicationContext)
            val savedEnabled = prefs.getBoolean(KEY_ENABLED, false)
            val savedLevels = EqualizerStatePolicy.parseBandLevelsCsv(
                csv = prefs.getString(KEY_BAND_LEVELS_CSV, null),
                targetBandCount = EqualizerStatePolicy.BAND_COUNT_FALLBACK
            )
            val savedPreset = prefs.getString(KEY_PRESET_NAME, null)
                ?.takeIf { it == EqualizerStatePolicy.PRESET_CUSTOM || it in EqualizerStatePolicy.PRESETS }
                ?: EqualizerStatePolicy.presetFor(savedLevels, savedLevels.size)

            _uiState.value = EqualizerUiState(
                enabled = savedEnabled,
                activePresetName = savedPreset,
                bands = EqualizerStatePolicy.defaultBands(savedLevels),
                deviceSupported = true,
                isAttached = false
            )
            prefsLoaded = true
        }
    }

    /**
     * Attaches the [Equalizer] effect to [audioSessionId]. Re-attaching to the same
     * already-active session is a safe no-op.
     */
    fun attach(context: Context, audioSessionId: Int) {
        initialize(context)
        if (audioSessionId <= 0) {
            Log.d(TAG, "attach skipped: invalid audioSessionId=$audioSessionId")
            return
        }

        synchronized(lock) {
            if (attachedSessionId == audioSessionId && audioEffect != null) {
                Log.d(TAG, "attach skipped: already attached to session=$audioSessionId")
                return
            }

            releaseEffectLocked()

            val current = _uiState.value
            val created = runCatching {
                Equalizer(/* priority = */ 0, audioSessionId)
            }.onFailure { err ->
                Log.w(TAG, "Equalizer unavailable for session=$audioSessionId: ${err.message}")
            }.getOrNull()

            if (created == null) {
                _uiState.value = current.copy(
                    deviceSupported = false,
                    isAttached = false
                )
                return
            }

            val configured = runCatching {
                val bandCount = created.numberOfBands.toInt()
                    .coerceAtLeast(1)
                val range = created.bandLevelRange
                val minMb = range.getOrNull(0)?.toInt() ?: EqualizerStatePolicy.DEFAULT_MIN_MB
                val maxMb = range.getOrNull(1)?.toInt() ?: EqualizerStatePolicy.DEFAULT_MAX_MB

                val resampledLevels = EqualizerStatePolicy.resampleLevels(
                    source = current.bandLevelsPercent,
                    targetBandCount = bandCount
                )
                val bands = List(bandCount) { idx ->
                    val centerMilliHz = runCatching { created.getCenterFreq(idx.toShort()) }.getOrDefault(0)
                    val hz = (centerMilliHz / 1000.0).toInt()
                    EqualizerBandState(
                        index = idx,
                        centerFreqHz = hz,
                        percent = resampledLevels[idx],
                        label = EqualizerStatePolicy.formatFrequencyMilliHz(centerMilliHz)
                    )
                }

                created.enabled = current.enabled
                bands.forEach { band ->
                    val mb = EqualizerStatePolicy.percentToMillibel(band.percent, minMb, maxMb)
                    created.setBandLevel(band.index.toShort(), mb.toShort())
                }

                val presetName = EqualizerStatePolicy.presetFor(resampledLevels, bandCount)
                audioEffect = created
                attachedSessionId = audioSessionId
                _uiState.value = current.copy(
                    activePresetName = presetName,
                    bands = bands,
                    minLevelMb = minMb,
                    maxLevelMb = maxMb,
                    deviceSupported = true,
                    isAttached = true
                )
                persistLocked(_uiState.value)
                Log.i(
                    TAG,
                    "attached session=$audioSessionId bands=$bandCount range=[$minMb,$maxMb]mB enabled=${current.enabled} preset=$presetName"
                )
            }

            if (configured.isFailure) {
                val err = configured.exceptionOrNull()
                Log.w(TAG, "Failed configuring Equalizer for session=$audioSessionId: ${err?.message}")
                runCatching { created.release() }
                audioEffect = null
                attachedSessionId = -1
                _uiState.value = current.copy(
                    deviceSupported = false,
                    isAttached = false
                )
            }
        }
    }

    /** Detaches and releases the native [Equalizer] effect while preserving user preferences. */
    fun detach() {
        synchronized(lock) {
            releaseEffectLocked()
            _uiState.value = _uiState.value.copy(isAttached = false)
            Log.d(TAG, "detached equalizer effect")
        }
    }

    fun setEnabled(enabled: Boolean) {
        synchronized(lock) {
            val current = _uiState.value
            val effect = audioEffect
            if (effect != null) {
                runCatching {
                    effect.enabled = enabled
                }.onFailure { err ->
                    Log.w(TAG, "setEnabled($enabled) failed: ${err.message}")
                    _uiState.value = current.copy(deviceSupported = false, isAttached = false)
                    return
                }
            }
            val updated = current.copy(enabled = enabled)
            _uiState.value = updated
            persistLocked(updated)
            Log.i(TAG, "setEnabled=$enabled attached=${effect != null}")
        }
    }

    fun setBandLevelPercent(bandIndex: Int, percent: Int) {
        synchronized(lock) {
            val current = _uiState.value
            if (bandIndex !in current.bands.indices) return
            val clamped = EqualizerStatePolicy.clampPercent(percent)
            val updatedBands = current.bands.map { band ->
                if (band.index == bandIndex) band.copy(percent = clamped) else band
            }
            val updatedLevels = updatedBands.map { it.percent }
            val updatedPreset = EqualizerStatePolicy.presetFor(updatedLevels, updatedBands.size)

            audioEffect?.let { effect ->
                val mb = EqualizerStatePolicy.percentToMillibel(
                    percent = clamped,
                    minMb = current.minLevelMb,
                    maxMb = current.maxLevelMb
                )
                runCatching {
                    effect.setBandLevel(bandIndex.toShort(), mb.toShort())
                }.onFailure { err ->
                    Log.w(TAG, "setBandLevel($bandIndex, $mb) failed: ${err.message}")
                }
            }

            val updated = current.copy(
                activePresetName = updatedPreset,
                bands = updatedBands
            )
            _uiState.value = updated
            persistLocked(updated)
            Log.d(TAG, "band=$bandIndex percent=$clamped preset=$updatedPreset")
        }
    }

    fun applyPreset(presetName: String) {
        synchronized(lock) {
            val current = _uiState.value
            if (presetName !in EqualizerStatePolicy.PRESETS) return
            val targetLevels = EqualizerStatePolicy.presetLevelsFor(presetName, current.bandCount)
            val updatedBands = current.bands.mapIndexed { idx, band ->
                val pct = targetLevels.getOrElse(idx) { 0 }
                band.copy(percent = pct)
            }

            audioEffect?.let { effect ->
                updatedBands.forEach { band ->
                    val mb = EqualizerStatePolicy.percentToMillibel(
                        percent = band.percent,
                        minMb = current.minLevelMb,
                        maxMb = current.maxLevelMb
                    )
                    runCatching {
                        effect.setBandLevel(band.index.toShort(), mb.toShort())
                    }.onFailure { err ->
                        Log.w(TAG, "applyPreset($presetName) band=${band.index} failed: ${err.message}")
                    }
                }
            }

            val updated = current.copy(
                activePresetName = presetName,
                bands = updatedBands
            )
            _uiState.value = updated
            persistLocked(updated)
            Log.i(TAG, "applyPreset=$presetName levels=$targetLevels")
        }
    }

    fun resetToFlat() {
        applyPreset(EqualizerStatePolicy.PRESET_FLAT)
    }

    private fun releaseEffectLocked() {
        audioEffect?.let { effect ->
            runCatching { effect.release() }
                .onFailure { err -> Log.w(TAG, "release failed: ${err.message}") }
        }
        audioEffect = null
        attachedSessionId = -1
    }

    private fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun persistLocked(state: EqualizerUiState) {
        val ctx = appContext ?: return
        prefs(ctx).edit()
            .putBoolean(KEY_ENABLED, state.enabled)
            .putString(KEY_PRESET_NAME, state.activePresetName)
            .putString(
                KEY_BAND_LEVELS_CSV,
                EqualizerStatePolicy.encodeBandLevelsCsv(state.bandLevelsPercent)
            )
            .apply()
    }
}
