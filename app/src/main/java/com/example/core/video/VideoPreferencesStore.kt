package com.example.core.video

import android.content.Context
import android.content.SharedPreferences

/**
 * Persists per-video decoder mode, remembered audio/subtitle tracks, global subtitle
 * appearance/timing/encoding settings, aspect mode, and audio sync delay.
 */
class VideoPreferencesStore(context: Context) {

    private companion object {
        const val PREFS_NAME = "video_player_prefs"
        const val PREFIX_DECODER = "decoder:"
        const val PREFIX_AUDIO_TRACK = "audio_track:"
        const val PREFIX_SUB_TRACK = "sub_track:"
        const val KEY_ASPECT_MODE = "aspect_mode"
        const val KEY_AUDIO_DELAY_MS = "audio_delay_ms"
        const val KEY_SUB_FONT_SIZE = "sub_font_size_sp"
        const val KEY_SUB_COLOR = "sub_color"
        const val KEY_SUB_BG_STYLE = "sub_bg_style"
        const val KEY_SUB_BOTTOM_OFFSET = "sub_bottom_offset_dp"
        const val KEY_SUB_DELAY_MS = "sub_delay_ms"
        const val KEY_SUB_ENCODING = "sub_encoding"
    }

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadDecoderMode(videoPath: String): VideoDecoderMode {
        if (videoPath.isBlank()) return VideoDecoderMode.AUTO
        return VideoDecoderMode.fromNameOrAuto(prefs.getString(PREFIX_DECODER + videoPath, null))
    }

    fun saveDecoderMode(videoPath: String, mode: VideoDecoderMode) {
        if (videoPath.isBlank()) return
        prefs.edit().putString(PREFIX_DECODER + videoPath, mode.name).apply()
    }

    fun loadRememberedAudioTrackKey(videoPath: String): String? {
        if (videoPath.isBlank()) return null
        return prefs.getString(PREFIX_AUDIO_TRACK + videoPath, null)?.takeIf { it.isNotBlank() }
    }

    fun saveRememberedAudioTrackKey(videoPath: String, trackKey: String) {
        if (videoPath.isBlank() || trackKey.isBlank()) return
        prefs.edit().putString(PREFIX_AUDIO_TRACK + videoPath, trackKey).apply()
    }

    fun loadRememberedSubtitleTrackKey(videoPath: String): String? {
        if (videoPath.isBlank()) return null
        return prefs.getString(PREFIX_SUB_TRACK + videoPath, null)?.takeIf { it.isNotBlank() }
    }

    fun saveRememberedSubtitleTrackKey(videoPath: String, trackKey: String) {
        if (videoPath.isBlank() || trackKey.isBlank()) return
        prefs.edit().putString(PREFIX_SUB_TRACK + videoPath, trackKey).apply()
    }

    fun clearSavedAspectMode() {
        if (prefs.contains(KEY_ASPECT_MODE)) {
            prefs.edit().remove(KEY_ASPECT_MODE).apply()
        }
    }

    fun loadAspectMode(): VideoAspectMode {
        clearSavedAspectMode()
        return VideoAspectMode.FIT
    }

    fun saveAspectMode(mode: VideoAspectMode) {
        clearSavedAspectMode()
    }

    fun loadAudioDelayMs(): Long =
        VideoDecoderPolicy.clampAudioDelayMs(prefs.getLong(KEY_AUDIO_DELAY_MS, 0L))

    fun saveAudioDelayMs(delayMs: Long) {
        prefs.edit().putLong(KEY_AUDIO_DELAY_MS, VideoDecoderPolicy.clampAudioDelayMs(delayMs)).apply()
    }

    fun loadSubtitleSettings(): VideoSubtitleSettings = VideoSubtitleSettingsPolicy.sanitize(
        VideoSubtitleSettings(
            fontSizeSp = prefs.getFloat(KEY_SUB_FONT_SIZE, 18f),
            colorPreset = SubtitleColorPreset.fromNameOrDefault(prefs.getString(KEY_SUB_COLOR, null)),
            backgroundStyle = SubtitleBackgroundStyle.fromNameOrDefault(prefs.getString(KEY_SUB_BG_STYLE, null)),
            bottomOffsetDp = prefs.getFloat(KEY_SUB_BOTTOM_OFFSET, 16f),
            delayMs = prefs.getLong(KEY_SUB_DELAY_MS, 0L),
            encoding = SubtitleEncodingPreset.fromNameOrDefault(prefs.getString(KEY_SUB_ENCODING, null))
        )
    )

    fun saveSubtitleSettings(settings: VideoSubtitleSettings) {
        val clean = VideoSubtitleSettingsPolicy.sanitize(settings)
        prefs.edit()
            .putFloat(KEY_SUB_FONT_SIZE, clean.fontSizeSp)
            .putString(KEY_SUB_COLOR, clean.colorPreset.name)
            .putString(KEY_SUB_BG_STYLE, clean.backgroundStyle.name)
            .putFloat(KEY_SUB_BOTTOM_OFFSET, clean.bottomOffsetDp)
            .putLong(KEY_SUB_DELAY_MS, clean.delayMs)
            .putString(KEY_SUB_ENCODING, clean.encoding.name)
            .apply()
    }
}
