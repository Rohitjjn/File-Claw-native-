package com.example.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.media3.exoplayer.ExoPlayer
import com.example.core.video.VideoPlaybackController
import com.example.core.video.VideoPlayerUiState
import com.example.core.video.VideoTrackOption
import kotlinx.coroutines.flow.StateFlow

/**
 * Thin ViewModel delegating to a dedicated [VideoPlaybackController] scoped separately
 * from the audio player singleton.
 */
class VideoPlayerViewModel(application: Application) : AndroidViewModel(application) {

    private val controller = VideoPlaybackController(application)

    val uiState: StateFlow<VideoPlayerUiState> = controller.uiState

    fun getPlayer(): ExoPlayer = controller.getPlayer()
    fun openVideo(path: String) = controller.openVideo(path)
    fun switchToIndex(index: Int) = controller.switchToIndex(index)
    fun nextVideo() = controller.nextVideo()
    fun previousVideo() = controller.previousVideo()
    fun togglePlayPause() = controller.togglePlayPause()
    fun seekTo(positionMs: Long) = controller.seekTo(positionMs)
    fun setScrubbing(scrubbing: Boolean) = controller.setScrubbing(scrubbing)
    fun finishScrubbing(positionMs: Long) = controller.finishScrubbing(positionMs)
    fun seekBy(deltaMs: Long) = controller.seekBy(deltaMs)
    fun retryCurrentVideo(fallbackPath: String? = null) = controller.retryCurrentVideo(fallbackPath)
    fun attachVlcLayout(layout: org.videolan.libvlc.util.VLCVideoLayout) = controller.attachVlcLayout(layout)
    fun detachVlcLayout() = controller.detachVlcLayout()
    fun onVlcLayoutOrPipChanged(isInPip: Boolean, reattach: Boolean) = controller.onVlcLayoutOrPipChanged(isInPip, reattach)
    fun applyZoomToVlc(zoom: Float) = controller.applyZoomToVlc(zoom)
    fun setSubtitleDisplayContext(controlsVisible: Boolean, isInPip: Boolean) =
        controller.setSubtitleDisplayContext(controlsVisible, isInPip)
    fun setDecoderMode(mode: com.example.core.video.VideoDecoderMode) = controller.setDecoderMode(mode)
    fun tryAnotherDecoder() = controller.tryAnotherDecoder()
    fun setAspectMode(mode: com.example.core.video.VideoAspectMode) = controller.setAspectMode(mode)
    fun setAudioDelayMs(delayMs: Long) = controller.setAudioDelayMs(delayMs)
    fun updateSubtitleSettings(settings: com.example.core.video.VideoSubtitleSettings) = controller.updateSubtitleSettings(settings)
    fun importExternalSubtitle(uri: android.net.Uri) = controller.importExternalSubtitle(uri)
    fun playNextInQueue(itemId: String) = controller.playNextInQueue(itemId)
    fun addToQueueEnd(itemId: String) = controller.addToQueueEnd(itemId)
    fun moveVideoToTrash(item: com.example.core.video.VideoQueueItem, onCurrentDeleted: () -> Unit) =
        controller.moveVideoToTrash(item, onCurrentDeleted)
    fun restorePlaybackIfNeeded(isInPip: Boolean, fallbackPath: String? = null, fromResume: Boolean = false) =
        controller.restorePlaybackIfNeeded(isInPip, fallbackPath, fromResume)
    fun setAutoPipEnabled(enabled: Boolean) = controller.setAutoPipEnabled(enabled)
    fun toggleAutoPip() = controller.toggleAutoPip()
    fun setPlaybackSpeed(speed: Float) = controller.setPlaybackSpeed(speed)
    fun startSpeedBoost() = controller.startSpeedBoost()
    fun stopSpeedBoost() = controller.stopSpeedBoost()
    fun cycleLoopMode() = controller.cycleLoopMode()
    fun setLandscapeLocked(locked: Boolean) = controller.setLandscapeLocked(locked)
    fun refreshTracks() = controller.refreshTracks()
    fun switchToCompatibilityEngine(option: VideoTrackOption) = controller.switchToCompatibilityEngine(option)
    fun selectAudioTrack(option: VideoTrackOption) = controller.selectAudioTrack(option)
    fun selectSubtitleOption(option: VideoTrackOption) = controller.selectSubtitleOption(option)
    fun consumeToast(id: Long) = controller.consumeToast(id)
    fun consumeResumeToast(id: Long) = controller.consumeResumeToast(id)
    fun showToast(message: String) = controller.showToast(message)
    fun onAppBackgrounded() = controller.onAppBackgrounded()
    fun pauseForScreenExit() = controller.pauseForScreenExit()
    fun saveCurrentPositionNow() = controller.saveCurrentPositionNow()

    override fun onCleared() {
        controller.saveAndRelease()
        super.onCleared()
    }
}
