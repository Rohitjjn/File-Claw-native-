package com.example.core.video

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink

/**
 * Builds Media3 renderers with Jellyfin FFmpeg audio decoder preference (in AUTO mode)
 * and ITU-R BS.775 5.1/7.1 -> stereo downmixing when the output device supports < 6 channels.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal object VideoRenderersSupport {

    fun probeMaxOutputChannels(context: Context): Int {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return 2
        val devices = runCatching { am.getDevices(AudioManager.GET_DEVICES_OUTPUTS) }.getOrNull().orEmpty()
        var maxChannels = 2
        for (device in devices) {
            when (device.type) {
                AudioDeviceInfo.TYPE_HDMI,
                AudioDeviceInfo.TYPE_HDMI_ARC,
                AudioDeviceInfo.TYPE_HDMI_EARC,
                AudioDeviceInfo.TYPE_USB_DEVICE,
                AudioDeviceInfo.TYPE_USB_HEADSET,
                AudioDeviceInfo.TYPE_LINE_DIGITAL -> {
                    val deviceMax = device.channelCounts.maxOrNull() ?: 2
                    if (deviceMax > maxChannels) maxChannels = deviceMax
                }
                else -> Unit
            }
        }
        return maxChannels
    }

    fun buildRenderersFactory(
        context: Context,
        decoderMode: VideoDecoderMode,
        forceAudioExtension: Boolean = false
    ): DefaultRenderersFactory {
        val extensionMode = when {
            forceAudioExtension -> DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
            decoderMode == VideoDecoderMode.HARDWARE -> DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF
            else -> DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
        }
        val shouldDownmix = VideoAudioDownmixPolicy.shouldDownmixToStereo(probeMaxOutputChannels(context))
        return object : DefaultRenderersFactory(context) {
            override fun buildAudioSink(
                ctx: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): AudioSink? {
                val builder = DefaultAudioSink.Builder(ctx)
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                if (shouldDownmix) {
                    val mixer = ChannelMixingAudioProcessor().apply {
                        putChannelMixingMatrix(
                            ChannelMixingMatrix(6, 2, VideoAudioDownmixPolicy.matrix51ToStereo())
                        )
                        putChannelMixingMatrix(
                            ChannelMixingMatrix(8, 2, VideoAudioDownmixPolicy.matrix71ToStereo())
                        )
                    }
                    builder.setAudioProcessors(arrayOf(mixer))
                }
                return builder.build()
            }
        }.apply {
            setEnableDecoderFallback(true)
            setExtensionRendererMode(extensionMode)
        }
    }
}
