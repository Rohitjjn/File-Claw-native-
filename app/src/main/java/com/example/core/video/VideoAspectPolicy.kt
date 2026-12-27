package com.example.core.video

/** Supported video aspect/fit modes mirroring VLC mobile. */
enum class VideoAspectMode(val label: String) {
    FIT("Fit"),
    FILL("Fill"),
    STRETCH("Stretch"),
    RATIO_16_9("16:9"),
    RATIO_4_3("4:3");

    fun next(): VideoAspectMode {
        val values = entries
        return values[(ordinal + 1) % values.size]
    }

    /** Returns the VLC `MediaPlayer.setAspectRatio(String?)` value for forced-ratio modes. */
    fun toVlcAspectRatio(): String? = when (this) {
        RATIO_16_9 -> "16:9"
        RATIO_4_3 -> "4:3"
        else -> null
    }

    /** Returns the numeric aspect ratio override for Compose framing (`null` = natural video ratio). */
    fun toRatioOrNull(): Float? = when (this) {
        RATIO_16_9 -> 16f / 9f
        RATIO_4_3 -> 4f / 3f
        else -> null
    }

    companion object {
        fun fromNameOrFit(raw: String?): VideoAspectMode =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: FIT
    }
}
