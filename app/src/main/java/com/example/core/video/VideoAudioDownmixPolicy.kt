package com.example.core.video

/**
 * Pure ITU-R BS.775 downmix coefficients for mapping multichannel (5.1 / 7.1) PCM
 * audio cleanly to stereo when the Android output device cannot play > 2 channels.
 */
object VideoAudioDownmixPolicy {

    /** Returns true when output device supports fewer than 6 channels (needs stereo downmix). */
    fun shouldDownmixToStereo(maxDeviceChannels: Int): Boolean =
        maxDeviceChannels in 1..5

    /**
     * Row-major `inputChannels (6) x outputChannels (2)` coefficients for 5.1 -> 2.0,
     * matching Media3 `ChannelMixingMatrix` (`coefficients[input * outputCount + output]`).
     * Input order (standard Android/WAV/FLAC/Media3): FL, FR, FC, LFE, BL, BR.
     * Normalized so peaks avoid harsh clipping while preserving center dialog clarity.
     */
    fun matrix51ToStereo(): FloatArray = floatArrayOf(
        //       L       R
        0.585f, 0.000f, // FL
        0.000f, 0.585f, // FR
        0.414f, 0.414f, // FC
        0.000f, 0.000f, // LFE
        0.414f, 0.000f, // BL
        0.000f, 0.414f  // BR
    )

    /**
     * Row-major `inputChannels (8) x outputChannels (2)` coefficients for 7.1 -> 2.0,
     * matching Media3 `ChannelMixingMatrix` (`coefficients[input * outputCount + output]`).
     * Input order: FL, FR, FC, LFE, BL, BR, SL, SR.
     */
    fun matrix71ToStereo(): FloatArray = floatArrayOf(
        //       L       R
        0.480f, 0.000f, // FL
        0.000f, 0.480f, // FR
        0.340f, 0.340f, // FC
        0.000f, 0.000f, // LFE
        0.340f, 0.000f, // BL
        0.000f, 0.340f, // BR
        0.340f, 0.000f, // SL
        0.000f, 0.340f  // SR
    )
}
