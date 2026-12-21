package com.example.core.video

import java.util.Locale

/** Video-local loop mode exposed in the video player overflow menu. */
enum class VideoLoopMode(val label: String) {
    OFF("Off"),
    ONE("One"),
    ALL("All");

    fun next(): VideoLoopMode = when (this) {
        OFF -> ONE
        ONE -> ALL
        ALL -> OFF
    }
}

/** Lightweight track descriptor used by both the pure policy layer and Compose sheets. */
data class VideoTrackOption(
    val id: String,
    val groupIndex: Int,
    val trackIndex: Int,
    val label: String,
    val isSelected: Boolean,
    val isDefault: Boolean = false,
    val isOffOption: Boolean = false,
    val isSidecar: Boolean = false,
    val sidecarPath: String? = null
)

/** Raw metadata extracted from Media3 `Tracks.Group` for pure JVM formatting/testing. */
data class RawTrackInfo(
    val groupIndex: Int,
    val trackIndex: Int,
    val language: String?,
    val label: String?,
    val channelCount: Int = 0,
    val isDefault: Boolean = false,
    val isSelected: Boolean = false,
    val isSupported: Boolean = true
)

/**
 * Pure-Kotlin formatter for audio and subtitle track pickers (including the `"Off"` pseudo-entry
 * for subtitles and sidecar source markers).
 */
object TrackSelectionPolicy {
    const val SUBTITLE_OFF_ID = "subtitles_off"

    fun buildAudioOptions(rawTracks: List<RawTrackInfo>): List<VideoTrackOption> =
        rawTracks.filter { it.isSupported }.mapIndexed { idx, info ->
            val baseLabel = formatAudioLabel(info, fallbackIndex = idx + 1)
            VideoTrackOption(
                id = "audio_${info.groupIndex}_${info.trackIndex}",
                groupIndex = info.groupIndex,
                trackIndex = info.trackIndex,
                label = baseLabel,
                isSelected = info.isSelected,
                isDefault = info.isDefault
            )
        }

    fun formatAudioLabel(info: RawTrackInfo, fallbackIndex: Int): String {
        val parts = mutableListOf<String>()
        val lang = displayLanguage(info.language)
        if (lang != null) {
            parts.add(lang)
        } else if (!info.label.isNullOrBlank()) {
            parts.add(info.label.trim())
        } else {
            parts.add("Track $fallbackIndex")
        }
        if (info.channelCount > 0) {
            parts.add(formatChannelLabel(info.channelCount))
        }
        if (info.isDefault) {
            parts.add("Default")
        }
        return parts.joinToString(" • ")
    }

    fun buildSubtitleOptions(
        embeddedTracks: List<RawTrackInfo>,
        sidecars: List<SubtitleSidecarCandidate>,
        selectedSidecarPath: String?,
        subtitlesDisabled: Boolean
    ): List<VideoTrackOption> {
        val anyEmbeddedSelected = !subtitlesDisabled &&
            selectedSidecarPath == null &&
            embeddedTracks.any { it.isSupported && it.isSelected }
        val offSelected = subtitlesDisabled || (selectedSidecarPath == null && !anyEmbeddedSelected)

        val list = mutableListOf(
            VideoTrackOption(
                id = SUBTITLE_OFF_ID,
                groupIndex = -1,
                trackIndex = -1,
                label = "Off",
                isSelected = offSelected,
                isOffOption = true
            )
        )

        embeddedTracks.filter { it.isSupported }.forEachIndexed { idx, info ->
            val base = displayLanguage(info.language)
                ?: info.label?.trim()?.takeIf { it.isNotEmpty() }
                ?: "Subtitle ${idx + 1}"
            list.add(
                VideoTrackOption(
                    id = "text_${info.groupIndex}_${info.trackIndex}",
                    groupIndex = info.groupIndex,
                    trackIndex = info.trackIndex,
                    label = "$base • Embedded",
                    isSelected = !subtitlesDisabled && selectedSidecarPath == null && info.isSelected,
                    isDefault = info.isDefault,
                    isSidecar = false
                )
            )
        }

        sidecars.forEachIndexed { idx, sc ->
            list.add(
                VideoTrackOption(
                    id = "sidecar_$idx",
                    groupIndex = -1,
                    trackIndex = idx,
                    label = "${sc.displayLabel} • Sidecar",
                    isSelected = !subtitlesDisabled && selectedSidecarPath == sc.path,
                    isSidecar = true,
                    sidecarPath = sc.path
                )
            )
        }
        return list
    }

    fun formatChannelLabel(channels: Int): String = when (channels) {
        1 -> "Mono"
        2 -> "Stereo"
        6 -> "5.1"
        8 -> "7.1"
        else -> "${channels}ch"
    }

    fun displayLanguage(raw: String?): String? {
        val clean = raw?.trim()?.takeIf { it.isNotEmpty() && !it.equals("und", ignoreCase = true) }
            ?: return null
        val parsed = runCatching {
            val locale = Locale.forLanguageTag(clean)
            locale.getDisplayLanguage(Locale.ENGLISH)
                .takeIf { it.isNotBlank() && !it.equals(clean, ignoreCase = true) }
        }.getOrNull()
        return parsed ?: SubtitleSidecarPolicy.parseLanguageLabel(clean)
    }
}
