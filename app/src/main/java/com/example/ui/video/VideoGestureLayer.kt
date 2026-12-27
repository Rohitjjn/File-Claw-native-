package com.example.ui.video

import android.media.AudioManager
import android.view.ViewConfiguration
import androidx.activity.ComponentActivity
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import com.example.core.video.VideoGesturePolicy
import com.example.core.video.VideoMultiTapSeekPolicy
import com.example.core.video.VideoScrubPolicy
import com.example.core.video.VideoSeekDirection
import com.example.core.video.VideoTouchZone
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.hypot

private enum class GestureMode {
    PENDING,
    BRIGHTNESS,
    VOLUME,
    SEEK,
    PINCH,
    SPEED_BOOST,
    IGNORED
}

/**
 * Isolated touch-gesture overlay for `EditorialVideoPlayerScreen`:
 * - Single tap: toggle controls after [VideoMultiTapSeekPolicy.TAP_WINDOW_MS] expires
 * - Cumulative same-side multi-tap left/right: `-10s/-20s/-30s…` or `+10s/+20s…` (60s cap)
 * - Vertical drag left/right 45%: brightness / volume (feedback rails are mirrored)
 * - Long press `400ms`: `2x` speed boost ONLY when actively playing (paused = no-op)
 */
@Composable
internal fun VideoGestureLayer(
    surfaceSize: IntSize,
    activity: ComponentActivity?,
    audioManager: AudioManager?,
    scope: CoroutineScope,
    isPlaying: Boolean,
    currentPositionMs: Long,
    durationMs: Long,
    isBlocked: Boolean,
    onSingleTap: () -> Unit,
    onMultiTapSeek: (VideoSeekDirection, Long, String) -> Unit,
    onStartSpeedBoost: () -> Unit,
    onStopSpeedBoost: () -> Unit,
    onBrightnessChange: (Float) -> Unit,
    onVolumeChange: (Float) -> Unit,
    onHorizontalSeekStart: () -> Unit = {},
    onHorizontalSeekChange: (targetMs: Long, deltaMs: Long) -> Unit = { _, _ -> },
    onHorizontalSeekFinish: (targetMs: Long) -> Unit = {},
    onZoomStart: () -> Unit = {},
    onZoomDelta: (factor: Float) -> Unit = {},
    onZoomEnd: () -> Unit = {},
    onDragEnded: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val touchSlopPx = remember(context) { ViewConfiguration.get(context).scaledTouchSlop.toFloat() }
    val latestIsPlaying by rememberUpdatedState(isPlaying)
    val latestPosMs by rememberUpdatedState(currentPositionMs)
    val latestDurationMs by rememberUpdatedState(durationMs)
    val latestBlocked by rememberUpdatedState(isBlocked)
    val latestOnSingleTap by rememberUpdatedState(onSingleTap)
    val latestOnMultiTapSeek by rememberUpdatedState(onMultiTapSeek)
    val latestOnStartBoost by rememberUpdatedState(onStartSpeedBoost)
    val latestOnStopBoost by rememberUpdatedState(onStopSpeedBoost)
    val latestOnBrightness by rememberUpdatedState(onBrightnessChange)
    val latestOnVolume by rememberUpdatedState(onVolumeChange)
    val latestOnSeekStart by rememberUpdatedState(onHorizontalSeekStart)
    val latestOnSeekChange by rememberUpdatedState(onHorizontalSeekChange)
    val latestOnSeekFinish by rememberUpdatedState(onHorizontalSeekFinish)
    val latestOnZoomStart by rememberUpdatedState(onZoomStart)
    val latestOnZoomDelta by rememberUpdatedState(onZoomDelta)
    val latestOnZoomEnd by rememberUpdatedState(onZoomEnd)
    val latestOnDragEnded by rememberUpdatedState(onDragEnded)

    val tapJobHolder = remember { arrayOfNulls<Job>(1) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(surfaceSize, activity, audioManager) {
                var tapState = VideoMultiTapSeekPolicy.reset()

                awaitEachGesture {
                    if (latestBlocked) return@awaitEachGesture
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val downTime = System.currentTimeMillis()
                    val zone = VideoGesturePolicy.zoneFor(
                        x = down.position.x,
                        y = down.position.y,
                        width = surfaceSize.width.toFloat(),
                        height = surfaceSize.height.toFloat()
                    )

                    var totalDx = 0f
                    var totalDy = 0f
                    var gestureMode = GestureMode.PENDING
                    var boostStarted = false
                    var accumulatedDragDp = 0f
                    var startBrightness = (activity?.window?.attributes?.screenBrightness ?: -1f)
                        .let { if (it < 0f) 0.5f else it }
                    var startVolume = audioManager?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 0
                    val maxVolume = audioManager?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: 1
                    var seekStartPosMs = latestPosMs
                    var latestSeekTargetMs = latestPosMs
                    var prevPinchSpan = 0f
                    var pinchStarted = false

                    while (true) {
                        val elapsed = System.currentTimeMillis() - downTime
                        val waitMs = if (gestureMode == GestureMode.PENDING) {
                            (VideoGesturePolicy.LONG_PRESS_BOOST_THRESHOLD_MS - elapsed).coerceAtLeast(1L)
                        } else {
                            5_000L
                        }
                        val event = withTimeoutOrNull(waitMs) { awaitPointerEvent() }
                        if (event == null) {
                            if (gestureMode == GestureMode.PENDING) {
                                // Only engage 2x speed boost when video is actively playing.
                                if (latestIsPlaying) {
                                    gestureMode = GestureMode.SPEED_BOOST
                                    boostStarted = true
                                    latestOnStartBoost()
                                } else {
                                    gestureMode = GestureMode.IGNORED
                                }
                            }
                            continue
                        }

                        val pressedChanges = event.changes.filter { it.pressed }
                        if (pressedChanges.size >= 2) {
                            val p0 = pressedChanges[0].position
                            val p1 = pressedChanges[1].position
                            val span = hypot(p1.x - p0.x, p1.y - p0.y)
                            if (gestureMode != GestureMode.PINCH) {
                                if (boostStarted) {
                                    latestOnStopBoost()
                                    boostStarted = false
                                }
                                if (gestureMode == GestureMode.BRIGHTNESS || gestureMode == GestureMode.VOLUME) {
                                    latestOnDragEnded()
                                }
                                if (gestureMode == GestureMode.SEEK) {
                                    latestOnSeekFinish(seekStartPosMs)
                                }
                                gestureMode = GestureMode.PINCH
                                pinchStarted = true
                                prevPinchSpan = span
                                latestOnZoomStart()
                            } else if (prevPinchSpan > 0f && span > 0f) {
                                latestOnZoomDelta(span / prevPinchSpan)
                                prevPinchSpan = span
                            }
                            event.changes.forEach { it.consume() }
                            continue
                        }
                        if (gestureMode == GestureMode.PINCH) {
                            event.changes.forEach { it.consume() }
                            if (pressedChanges.isEmpty()) break
                            continue
                        }

                        val change = event.changes.firstOrNull { it.id == down.id }
                        if (change == null || !change.pressed) break

                        val delta = change.positionChange()
                        totalDx += delta.x
                        totalDy += delta.y

                        if (gestureMode == GestureMode.PENDING) {
                            if (abs(totalDy) > touchSlopPx && abs(totalDy) > abs(totalDx)) {
                                gestureMode = when (zone) {
                                    VideoTouchZone.BRIGHTNESS -> GestureMode.BRIGHTNESS
                                    VideoTouchZone.VOLUME -> GestureMode.VOLUME
                                    VideoTouchZone.CENTER -> GestureMode.IGNORED
                                }
                                if (gestureMode == GestureMode.BRIGHTNESS) {
                                    startBrightness = (activity?.window?.attributes?.screenBrightness ?: -1f)
                                        .let { if (it < 0f) 0.5f else it }
                                    latestOnBrightness(startBrightness)
                                } else if (gestureMode == GestureMode.VOLUME) {
                                    startVolume = audioManager?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 0
                                    latestOnVolume(if (maxVolume > 0) startVolume.toFloat() / maxVolume else 0f)
                                }
                            } else if (abs(totalDx) > touchSlopPx && abs(totalDx) > abs(totalDy)) {
                                if (latestDurationMs > 0L) {
                                    gestureMode = GestureMode.SEEK
                                    seekStartPosMs = latestPosMs
                                    latestSeekTargetMs = latestPosMs
                                    latestOnSeekStart()
                                } else {
                                    gestureMode = GestureMode.IGNORED
                                }
                            }
                        }

                        when (gestureMode) {
                            GestureMode.SEEK -> {
                                val target = VideoScrubPolicy.resolveHorizontalSeekMs(
                                    startPosMs = seekStartPosMs,
                                    deltaX = totalDx,
                                    widthPx = surfaceSize.width.toFloat().coerceAtLeast(1f),
                                    durationMs = latestDurationMs
                                )
                                latestSeekTargetMs = target
                                latestOnSeekChange(target, target - seekStartPosMs)
                                change.consume()
                            }
                            GestureMode.BRIGHTNESS -> {
                                accumulatedDragDp += with(density) { (-delta.y).toDp().value }
                                val next = VideoGesturePolicy.nextBrightness(startBrightness, accumulatedDragDp)
                                activity?.window?.let { win ->
                                    val attrs = win.attributes
                                    attrs.screenBrightness = next
                                    win.attributes = attrs
                                }
                                latestOnBrightness(next)
                                change.consume()
                            }
                            GestureMode.VOLUME -> {
                                accumulatedDragDp += with(density) { (-delta.y).toDp().value }
                                val nextVol = VideoGesturePolicy.nextVolumeStep(
                                    currentVolume = startVolume,
                                    maxVolume = maxVolume,
                                    deltaDp = accumulatedDragDp
                                )
                                audioManager?.setStreamVolume(AudioManager.STREAM_MUSIC, nextVol, 0)
                                latestOnVolume(if (maxVolume > 0) nextVol.toFloat() / maxVolume else 0f)
                                change.consume()
                            }
                            GestureMode.SPEED_BOOST -> change.consume()
                            else -> Unit
                        }
                    }

                    when (gestureMode) {
                        GestureMode.PINCH -> if (pinchStarted) latestOnZoomEnd()
                        GestureMode.SEEK -> latestOnSeekFinish(latestSeekTargetMs)
                        GestureMode.SPEED_BOOST -> if (boostStarted) latestOnStopBoost()
                        GestureMode.BRIGHTNESS, GestureMode.VOLUME -> latestOnDragEnded()
                        GestureMode.PENDING -> {
                            val now = System.currentTimeMillis()
                            val side = VideoGesturePolicy.doubleTapAction(
                                x = down.position.x,
                                width = surfaceSize.width.toFloat()
                            )
                            val result = VideoMultiTapSeekPolicy.onTap(
                                state = tapState,
                                direction = side,
                                currentPositionMs = latestPosMs,
                                nowMs = now,
                                durationMs = latestDurationMs
                            )
                            tapState = result.nextState
                            tapJobHolder[0]?.cancel()
                            if (result.isMultiTapSeek) {
                                latestOnMultiTapSeek(result.direction, result.targetPositionMs, result.label)
                                tapJobHolder[0] = scope.launch {
                                    delay(VideoMultiTapSeekPolicy.TAP_WINDOW_MS)
                                    tapState = VideoMultiTapSeekPolicy.reset()
                                }
                            } else {
                                tapJobHolder[0] = scope.launch {
                                    delay(VideoMultiTapSeekPolicy.TAP_WINDOW_MS)
                                    if (VideoMultiTapSeekPolicy.shouldToggleControlsOnTimeout(tapState)) {
                                        tapState = VideoMultiTapSeekPolicy.reset()
                                        latestOnSingleTap()
                                    }
                                }
                            }
                        }
                        GestureMode.IGNORED -> Unit
                    }
                }
            }
    )
}
