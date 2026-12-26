package com.example.core.video

import androidx.media3.common.PlaybackException

/**
 * Pure policy for deciding when a Media3 decode error should trigger a single
 * muted retry (disabling the audio track so video continues playing).
 */
object VideoPlaybackErrorPolicy {

    const val MUTED_FALLBACK_TOAST = "Audio codec not supported — playing muted"
    const val VLC_FALLBACK_TOAST = "Switched to compatibility decoder"

    val AUDIO_DECODE_ERROR_CODES: Set<Int> = setOf(
        PlaybackException.ERROR_CODE_DECODING_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
        PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED
    )

    val VLC_FALLBACK_ERROR_CODES: Set<Int> = AUDIO_DECODE_ERROR_CODES + setOf(
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
        PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES
    )

    fun isAudioDecodeFallbackCandidate(errorCode: Int): Boolean =
        errorCode in AUDIO_DECODE_ERROR_CODES

    /**
     * Returns true when ExoPlayer cannot parse or decode a video container/codec
     * (e.g. WMV, DivX, AC3/DTS) and playback should automatically fall back to libVLC
     * instead of muting audio or failing.
     */
    fun shouldFallbackToVlc(errorCode: Int, alreadyUsingVlc: Boolean): Boolean =
        !alreadyUsingVlc && errorCode in VLC_FALLBACK_ERROR_CODES

    fun shouldMuteAndRetry(
        errorCode: Int,
        hasVideoTrack: Boolean,
        audioAlreadyDisabled: Boolean,
        alreadyRetriedForMedia: Boolean
    ): Boolean =
        hasVideoTrack &&
            !audioAlreadyDisabled &&
            !alreadyRetriedForMedia &&
            isAudioDecodeFallbackCandidate(errorCode)
}
