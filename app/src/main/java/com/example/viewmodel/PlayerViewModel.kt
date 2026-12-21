package com.example.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import com.example.FileClawApp
import com.example.core.audio.AudioTrack
import com.example.core.audio.EqualizerUiState
import com.example.core.audio.PlayerController
import com.example.core.audio.PlayerUiState
import kotlinx.coroutines.flow.StateFlow

/**
 * Thin ViewModel exposing the process-wide [PlayerController] owned by [FileClawApp].
 * Keeps playback alive when navigating back or rotating the device.
 */
class PlayerViewModel(application: Application) : AndroidViewModel(application) {

    private val controller: PlayerController = (application as FileClawApp).playerController

    val uiState: StateFlow<PlayerUiState> = controller.uiState
    val equalizerState: StateFlow<EqualizerUiState> = controller.equalizerState

    fun openTrack(path: String) = controller.openTrack(path)
    fun togglePlayPause() = controller.togglePlayPause()
    fun playTrackAtIndex(index: Int) = controller.playTrackAtIndex(index)
    fun nextTrack() = controller.nextTrack()
    fun previousTrack() = controller.previousTrack()
    fun toggleShuffle() = controller.toggleShuffle()
    fun cycleRepeat() = controller.cycleRepeat()
    fun playNextInQueue(trackId: String) = controller.playNextInQueue(trackId)
    fun addToQueue(trackId: String) = controller.addToQueue(trackId)
    fun retryCurrentTrack() = controller.retryCurrentTrack()
    fun skipFromError() = controller.skipFromError()
    fun startScrubbing(positionMs: Long) = controller.startScrubbing(positionMs)
    fun updateScrubPosition(positionMs: Long) = controller.updateScrubPosition(positionMs)
    fun finishScrubbing(positionMs: Long) = controller.finishScrubbing(positionMs)
    fun setSleepTimerMinutes(minutes: Int) = controller.setSleepTimerMinutes(minutes)
    fun shareTrack(track: AudioTrack) = controller.shareTrack(track)
    fun requestSetAsRingtone(track: AudioTrack) = controller.requestSetAsRingtone(track)
    fun dismissRingtonePermissionDialog() = controller.dismissRingtonePermissionDialog()
    fun retryPendingRingtoneIfPermitted() = controller.retryPendingRingtoneIfPermitted()
    fun moveTrackToTrash(track: AudioTrack) = controller.moveTrackToTrash(track)
    fun enrichTrackForProperties(track: AudioTrack) = controller.enrichTrackForProperties(track)
    fun consumeToast(toastId: Long) = controller.consumeToast(toastId)

    fun setEqualizerEnabled(enabled: Boolean) = controller.setEqualizerEnabled(enabled)
    fun setEqualizerBandPercent(bandIndex: Int, percent: Int) =
        controller.setEqualizerBandPercent(bandIndex, percent)
    fun applyEqualizerPreset(presetName: String) = controller.applyEqualizerPreset(presetName)
    fun resetEqualizer() = controller.resetEqualizer()

    fun consumeEntryRequest() = controller.consumeEntryRequest()
    fun shouldOpenEntry(path: String?): Boolean = controller.shouldOpenEntry(path)
    fun onPlayerScreenExit() = controller.onPlayerScreenExit()
    fun setBackgroundPlayEnabled(enabled: Boolean, notificationBlocked: Boolean = false) =
        controller.setBackgroundPlayEnabled(enabled, notificationBlocked)
    fun onAppHidden(isChangingConfigurations: Boolean) =
        controller.onAppHidden(isChangingConfigurations)
    fun ensurePlaybackServiceRunning() = controller.ensurePlaybackServiceRunning()
    fun hasAskedPlaybackNotificationPermission(): Boolean =
        controller.hasAskedPlaybackNotificationPermission()
    fun isPlaybackNotificationDeniedPermanently(): Boolean =
        controller.isPlaybackNotificationDeniedPermanently()
    fun markPlaybackNotificationPermissionResult(granted: Boolean, permanentlyDenied: Boolean) =
        controller.markPlaybackNotificationPermissionResult(granted, permanentlyDenied)
    fun showNotificationBlockedToast() = controller.showNotificationBlockedToast()
    fun reattachEqualizerToAudioPlayer() = controller.reattachEqualizerToAudioPlayer()
}
