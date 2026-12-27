package com.example.core.video

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Tracks
import androidx.media3.common.text.Cue
import java.io.File

/** Immutable snapshot rendered by `EditorialVideoPlayerScreen` and its overlays/sheets. */
data class VideoPlayerUiState(
    val queue: List<VideoQueueItem> = emptyList(),
    val folderName: String = "",
    val currentIndex: Int = 0,
    val isLoading: Boolean = false,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val bufferedMs: Long = 0L,
    val userSpeed: Float = PlaybackSpeedPolicy.DEFAULT_SPEED,
    val activeSpeed: Float = PlaybackSpeedPolicy.DEFAULT_SPEED,
    val isSpeedBoosted: Boolean = false,
    val loopMode: VideoLoopMode = VideoLoopMode.OFF,
    val aspectMode: VideoAspectMode = VideoAspectMode.FIT,
    val decoderMode: VideoDecoderMode = VideoDecoderMode.AUTO,
    val videoDecoderName: String? = null,
    val audioDecoderName: String? = null,
    val decoderReason: String? = null,
    val audioDelayMs: Long = 0L,
    val subtitleSettings: VideoSubtitleSettings = VideoSubtitleSettings(),
    val activeCues: List<Cue> = emptyList(),
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
    val audioTracks: List<VideoTrackOption> = emptyList(),
    val subtitleTracks: List<VideoTrackOption> = emptyList(),
    val sidecars: List<SubtitleSidecarCandidate> = emptyList(),
    val selectedSidecarPath: String? = null,
    val subtitlesDisabled: Boolean = true,
    val toastMessage: String? = null,
    val toastId: Long = 0L,
    val resumeToastMessage: String? = null,
    val resumeToastId: Long = 0L,
    val errorMessage: String? = null,
    val isLandscapeLocked: Boolean = false,
    val isAutoPipEnabled: Boolean = VideoPipPolicy.DEFAULT_AUTO_PIP,
    val savedPositions: Map<String, Long> = emptyMap(),
    val isScrubbing: Boolean = false,
    val usingVlcFallback: Boolean = false
) {
    val currentItem: VideoQueueItem?
        get() = queue.getOrNull(currentIndex)
    val hasPrev: Boolean get() = queue.size > 1
    val hasNext: Boolean get() = queue.size > 1

    val aspectRatio: Float
        get() = aspectMode.toRatioOrNull() ?: if (videoWidth > 0 && videoHeight > 0) {
            videoWidth.toFloat() / videoHeight.toFloat()
        } else {
            16f / 9f
        }

    val decoderSummaryLabel: String
        get() = VideoDecoderPolicy.formatPropertiesDecoderLabel(
            usingVlc = usingVlcFallback,
            videoDecoderName = videoDecoderName,
            audioDecoderName = audioDecoderName,
            reason = decoderReason
        )
}

/** Extracts audio/subtitle pickers and sidecar `SubtitleConfiguration` from Media3 tracks. */
internal object VideoTrackHelper {
    fun buildTrackOptions(
        tracks: Tracks,
        sidecars: List<SubtitleSidecarCandidate>,
        selectedSidecarPath: String?,
        subtitlesDisabled: Boolean
    ): Pair<List<VideoTrackOption>, List<VideoTrackOption>> {
        val audioRaw = mutableListOf<RawTrackInfo>()
        val textRaw = mutableListOf<RawTrackInfo>()
        tracks.groups.forEachIndexed { gIdx, group ->
            for (tIdx in 0 until group.length) {
                val format = group.getTrackFormat(tIdx)
                val info = RawTrackInfo(
                    groupIndex = gIdx,
                    trackIndex = tIdx,
                    language = format.language,
                    label = format.label,
                    channelCount = format.channelCount.coerceAtLeast(0),
                    isDefault = (format.selectionFlags and C.SELECTION_FLAG_DEFAULT) != 0,
                    isSelected = group.isTrackSelected(tIdx),
                    isSupported = group.isTrackSupported(tIdx),
                    mimeType = format.sampleMimeType
                )
                when (group.type) {
                    C.TRACK_TYPE_AUDIO -> audioRaw.add(info)
                    C.TRACK_TYPE_TEXT -> textRaw.add(info)
                }
            }
        }
        return TrackSelectionPolicy.buildAudioOptions(audioRaw) to
            TrackSelectionPolicy.buildSubtitleOptions(
                embeddedTracks = textRaw,
                sidecars = sidecars,
                selectedSidecarPath = selectedSidecarPath,
                subtitlesDisabled = subtitlesDisabled
            )
    }

    fun buildSubtitleConfig(candidate: SubtitleSidecarCandidate): MediaItem.SubtitleConfiguration {
        val mime = when (candidate.extension) {
            "vtt" -> MimeTypes.TEXT_VTT
            "ass", "ssa" -> MimeTypes.TEXT_SSA
            "ttml", "xml" -> MimeTypes.APPLICATION_TTML
            "tx3g" -> MimeTypes.APPLICATION_TX3G
            else -> MimeTypes.APPLICATION_SUBRIP
        }
        return MediaItem.SubtitleConfiguration.Builder(Uri.fromFile(File(candidate.path)))
            .setMimeType(mime)
            .setLanguage(candidate.languageCode)
            .setLabel(candidate.displayLabel)
            .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
            .build()
    }
}
