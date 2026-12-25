package com.example.core.video

import androidx.media3.common.PlaybackException

/**
 * Pure policy for deciding when a Media3 decode error should trigger a single
 * muted retry (disabling the audio track so video continues playing).
 */
object VideoPlaybackErrorPolicy {

    const val MUTED_FALLBACK_TOAST = "Audio codec not supported — playing muted"

    val AUDIO_DECODE_ERROR_CODES: Set<Int> = setOf(
        PlaybackException.ERROR_CODE_DECODING_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
        PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED
    )

    fun isAudioDecodeFallbackCandidate(errorCode: Int): Boolean =
        errorCode in AUDIO_DECODE_ERROR_CODES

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
