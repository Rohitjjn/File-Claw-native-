package com.example.core.video

import java.util.Locale

enum class SubtitleColorPreset(val label: String, val argbHex: Long) {
    WHITE("White", 0xFFFFFFFFL),
    YELLOW("Yellow", 0xFFFFE066L),
    CYAN("Cyan", 0xFF67E8F9L),
    GREEN("Green", 0xFF86EFACL);

    fun toVlcRgbInt(): Int = (argbHex and 0x00FFFFFFL).toInt()

    companion object {
        fun fromNameOrDefault(raw: String?): SubtitleColorPreset =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: WHITE
    }
}

enum class SubtitleBackgroundStyle(val label: String) {
    OUTLINE("Outline"),
    SHADOW("Shadow"),
    TRANSLUCENT_BOX("Soft Box"),
    SOLID_BOX("Solid Box");

    companion object {
        fun fromNameOrDefault(raw: String?): SubtitleBackgroundStyle =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: OUTLINE
    }
}

enum class SubtitleEncodingPreset(val label: String, val charsetName: String?, val vlcValue: String) {
    AUTO("Auto (UTF-8)", null, "UTF-8"),
    UTF_8("UTF-8", "UTF-8", "UTF-8"),
    UTF_16("UTF-16", "UTF-16", "UTF-16"),
    WINDOWS_1252("Windows-1252", "windows-1252", "CP1252"),
    ISO_8859_1("ISO-8859-1", "ISO-8859-1", "ISO-8859-1"),
    WINDOWS_1256("Arabic (Win-1256)", "windows-1256", "CP1256"),
    WINDOWS_1251("Cyrillic (Win-1251)", "windows-1251", "CP1251");

    companion object {
        fun fromNameOrDefault(raw: String?): SubtitleEncodingPreset =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: AUTO
    }
}

/** Remembered subtitle appearance, timing, and encoding preferences shared by both engines. */
data class VideoSubtitleSettings(
    val fontSizeSp: Float = 18f,
    val colorPreset: SubtitleColorPreset = SubtitleColorPreset.WHITE,
    val backgroundStyle: SubtitleBackgroundStyle = SubtitleBackgroundStyle.OUTLINE,
    val bottomOffsetDp: Float = 16f,
    val delayMs: Long = 0L,
    val encoding: SubtitleEncodingPreset = SubtitleEncodingPreset.AUTO
)

/** Pure-Kotlin policy for subtitle format routing, styling clamps, and safe vertical placement. */
object VideoSubtitleSettingsPolicy {
    const val MIN_FONT_SIZE_SP = 12f
    const val MAX_FONT_SIZE_SP = 34f
    const val MIN_BOTTOM_OFFSET_DP = 0f
    const val MAX_BOTTOM_OFFSET_DP = 120f
    const val MIN_DELAY_MS = -10_000L
    const val MAX_DELAY_MS = 10_000L
    const val DELAY_STEP_MS = 250L

    val COMPLEX_SUBTITLE_EXTENSIONS: Set<String> = setOf("sup", "sub", "idx", "ass", "ssa")

    val COMPLEX_SUBTITLE_MIMES: Set<String> = setOf(
        "application/pgs",
        "application/vobsub",
        "application/x-subrip-bitmap",
        "text/x-ssa"
    )

    fun sanitize(settings: VideoSubtitleSettings): VideoSubtitleSettings =
        settings.copy(
            fontSizeSp = settings.fontSizeSp.coerceIn(MIN_FONT_SIZE_SP, MAX_FONT_SIZE_SP),
            bottomOffsetDp = settings.bottomOffsetDp.coerceIn(MIN_BOTTOM_OFFSET_DP, MAX_BOTTOM_OFFSET_DP),
            delayMs = settings.delayMs.coerceIn(MIN_DELAY_MS, MAX_DELAY_MS)
        )

    /**
     * Returns true for subtitle formats that Media3 cannot render faithfully (bitmap PGS/VobSub
     * and styled ASS/SSA), signaling that libVLC should handle rendering.
     */
    fun shouldRouteSubtitleToVlc(mimeType: String?, extension: String?): Boolean {
        val cleanMime = mimeType?.trim()?.lowercase(Locale.US).orEmpty()
        val cleanExt = extension?.trim()?.trimStart('.')?.lowercase(Locale.US).orEmpty()
        return cleanMime in COMPLEX_SUBTITLE_MIMES || cleanExt in COMPLEX_SUBTITLE_EXTENSIONS
    }

    /**
     * Computes bottom padding (dp) keeping subtitles bottom-centered inside the video area,
     * never under the controls bar or navigation bar, and compact in PiP.
     */
    fun computeBottomPaddingDp(
        controlsVisible: Boolean,
        isInPip: Boolean,
        userBottomOffsetDp: Float
    ): Float {
        if (isInPip) return 8f
        val safeBase = if (controlsVisible) 144f else 24f
        return safeBase + userBottomOffsetDp.coerceIn(MIN_BOTTOM_OFFSET_DP, MAX_BOTTOM_OFFSET_DP)
    }

    /** Converts desired subtitle size in sp to VLC `--freetype-rel-fontsize` (smaller number = bigger text). */
    fun toVlcRelFontSize(fontSizeSp: Float): Int = when {
        fontSizeSp >= 30f -> 12
        fontSizeSp >= 25f -> 14
        fontSizeSp >= 21f -> 16
        fontSizeSp >= 17f -> 18
        fontSizeSp >= 14f -> 20
        else -> 22
    }

    fun toVlcBackgroundOpacity(style: SubtitleBackgroundStyle): Int = when (style) {
        SubtitleBackgroundStyle.OUTLINE -> 0
        SubtitleBackgroundStyle.SHADOW -> 0
        SubtitleBackgroundStyle.TRANSLUCENT_BOX -> 140
        SubtitleBackgroundStyle.SOLID_BOX -> 225
    }
}
