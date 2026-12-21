package com.example.ui.video

import android.app.PictureInPictureParams
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Build
import android.util.Rational
import android.view.ViewConfiguration
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.core.util.Consumer
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.example.core.video.VideoGesturePolicy
import com.example.core.video.VideoSeekDirection
import com.example.core.video.VideoTouchZone
import com.example.viewmodel.VideoPlayerViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

private const val CONTROLS_AUTO_HIDE_MS = 3_000L
private const val DOUBLE_TAP_WINDOW_MS = 260L
private const val SEEK_RIPPLE_VISIBLE_MS = 750L
private const val MIN_PIP_RATIO = 0.418f
private const val MAX_PIP_RATIO = 2.39f

private enum class ActiveVideoSheet {
    NONE,
    PLAYLIST,
    MENU,
    AUDIO_TRACKS,
    SUBTITLES,
    PROPERTIES
}

/**
 * Full-screen Editorial Video Player backed by Media3 `PlayerView` (`useController = false`)
 * and a dedicated `VideoPlaybackController` ExoPlayer instance.
 */
@Composable
fun EditorialVideoPlayerScreen(
    videoPlayerViewModel: VideoPlayerViewModel,
    initialVideoPath: String?,
    onBackClick: () -> Unit,
    onOpenEqualizer: () -> Unit
) {
    val state by videoPlayerViewModel.uiState.collectAsState()
    val context = LocalContext.current
    val activity = context as? ComponentActivity
    val lifecycleOwner = LocalLifecycleOwner.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    val audioManager = remember(context) {
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    }

    var controlsVisible by remember { mutableStateOf(true) }
    var interactionNonce by remember { mutableStateOf(0) }
    var activeSheet by remember { mutableStateOf(ActiveVideoSheet.NONE) }
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubPositionMs by remember { mutableStateOf(0L) }
    var surfaceSize by remember { mutableStateOf(IntSize.Zero) }
    var isInPipMode by remember { mutableStateOf(false) }

    // Transient gesture & feedback overlays
    var showBrightnessPill by remember { mutableStateOf(false) }
    var brightnessFraction by remember { mutableFloatStateOf(0.5f) }
    var showVolumePill by remember { mutableStateOf(false) }
    var volumeFraction by remember { mutableFloatStateOf(0.5f) }
    var seekRippleDirection by remember { mutableStateOf<VideoSeekDirection?>(null) }
    var centerFlashVisible by remember { mutableStateOf(false) }
    var centerFlashPlaying by remember { mutableStateOf(false) }

    var pendingSingleTapJob by remember { mutableStateOf<Job?>(null) }
    var seekRippleJob by remember { mutableStateOf<Job?>(null) }
    var centerFlashJob by remember { mutableStateOf<Job?>(null) }
    var pillHideJob by remember { mutableStateOf<Job?>(null) }

    // Initial brightness capture + restoration on dispose
    val initialBrightness = remember(activity) {
        activity?.window?.attributes?.screenBrightness ?: -1f
    }

    LaunchedEffect(initialVideoPath) {
        if (!initialVideoPath.isNullOrBlank()) {
            videoPlayerViewModel.openVideo(initialVideoPath)
        }
    }

    // Track PiP mode changes cleanly via ComponentActivity listener
    DisposableEffect(activity) {
        if (activity != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            isInPipMode = activity.isInPictureInPictureMode
            val pipListener = Consumer<PictureInPictureModeChangedInfo> { info ->
                isInPipMode = info.isInPictureInPictureMode
                if (info.isInPictureInPictureMode) {
                    activeSheet = ActiveVideoSheet.NONE
                    controlsVisible = false
                }
            }
            activity.addOnPictureInPictureModeChangedListener(pipListener)
            onDispose {
                activity.removeOnPictureInPictureModeChangedListener(pipListener)
            }
        } else {
            onDispose {}
        }
    }

    // Restore original brightness & orientation when leaving the player screen
    DisposableEffect(activity) {
        onDispose {
            activity?.window?.let { win ->
                val attrs = win.attributes
                attrs.screenBrightness = initialBrightness
                win.attributes = attrs
            }
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            videoPlayerViewModel.setLandscapeLocked(false)
        }
    }

    // Sync screen orientation with landscape lock state
    LaunchedEffect(state.isLandscapeLocked, activity) {
        activity?.requestedOrientation = if (state.isLandscapeLocked) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    // Pause and persist position on ON_STOP unless currently in PiP
    DisposableEffect(lifecycleOwner, activity) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                val currentlyPip = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                    activity?.isInPictureInPictureMode == true
                if (!currentlyPip) {
                    videoPlayerViewModel.onAppBackgrounded()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Auto-hide controls after 3s of inactivity while playing
    LaunchedEffect(controlsVisible, state.isPlaying, activeSheet, isScrubbing, interactionNonce, isInPipMode) {
        if (controlsVisible && state.isPlaying && activeSheet == ActiveVideoSheet.NONE && !isScrubbing && !isInPipMode) {
            delay(CONTROLS_AUTO_HIDE_MS)
            controlsVisible = false
        }
    }

    // Auto-dismiss transient toasts
    LaunchedEffect(state.toastId) {
        if (state.toastMessage != null) {
            val id = state.toastId
            delay(2_100L)
            videoPlayerViewModel.consumeToast(id)
        }
    }
    LaunchedEffect(state.resumeToastId) {
        if (state.resumeToastMessage != null) {
            val id = state.resumeToastId
            delay(2_800L)
            videoPlayerViewModel.consumeResumeToast(id)
        }
    }

    val bumpControls = {
        controlsVisible = true
        interactionNonce++
    }

    val enterPip = {
        val supported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            activity != null &&
            activity.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
        if (!supported) {
            videoPlayerViewModel.showToast("Pop-up player unavailable on this device")
        } else {
            val clamped = state.aspectRatio.coerceIn(MIN_PIP_RATIO, MAX_PIP_RATIO)
            val rational = Rational((clamped * 1000f).toInt().coerceAtLeast(100), 1000)
            val entered = runCatching {
                val params = PictureInPictureParams.Builder()
                    .setAspectRatio(rational)
                    .build()
                activity?.enterPictureInPictureMode(params) == true
            }.getOrDefault(false)
            if (!entered) {
                videoPlayerViewModel.showToast("Pop-up player unavailable on this device")
            }
        }
    }

    val handleBack: () -> Unit = {
        when {
            activeSheet != ActiveVideoSheet.NONE -> activeSheet = ActiveVideoSheet.NONE
            state.isLandscapeLocked -> videoPlayerViewModel.setLandscapeLocked(false)
            else -> {
                videoPlayerViewModel.saveCurrentPositionNow()
                onBackClick()
            }
        }
    }

    BackHandler(onBack = handleBack)

    val latestControlsVisible by rememberUpdatedState(controlsVisible)
    val latestSheet by rememberUpdatedState(activeSheet)
    val latestInPip by rememberUpdatedState(isInPipMode)
    val latestIsPlaying by rememberUpdatedState(state.isPlaying)
    val touchSlopPx = remember(context) { ViewConfiguration.get(context).scaledTouchSlop.toFloat() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onSizeChanged { surfaceSize = it }
            .testTag("video_player_screen")
    ) {
        // Dedicated Media3 PlayerView surface (useController = false)
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    keepScreenOn = true
                    player = videoPlayerViewModel.getPlayer()
                }
            },
            update = { view ->
                val target = videoPlayerViewModel.getPlayer()
                if (view.player !== target) {
                    view.player = target
                }
            },
            modifier = Modifier
                .fillMaxSize()
                .testTag("video_surface")
        )

        // Gesture layer (disabled while any sheet/menu/dialog is open or in PiP)
        if (!isInPipMode && activeSheet == ActiveVideoSheet.NONE) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(surfaceSize, activity, audioManager) {
                        var lastTapTimeMs = 0L
                        var lastTapX = 0f

                        awaitEachGesture {
                            if (latestInPip || latestSheet != ActiveVideoSheet.NONE) return@awaitEachGesture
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
                            var accumulatedDragDp = 0f
                            var startBrightness = (activity?.window?.attributes?.screenBrightness ?: -1f)
                                .let { if (it < 0f) 0.5f else it }
                            var startVolume = audioManager?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 0
                            val maxVolume = audioManager?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: 1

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
                                        gestureMode = GestureMode.SPEED_BOOST
                                        videoPlayerViewModel.startSpeedBoost()
                                    }
                                    continue
                                }

                                val change = event.changes.firstOrNull { it.id == down.id }
                                if (change == null || !change.pressed) {
                                    break
                                }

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
                                            brightnessFraction = startBrightness
                                            showBrightnessPill = true
                                            showVolumePill = false
                                        } else if (gestureMode == GestureMode.VOLUME) {
                                            startVolume = audioManager?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 0
                                            volumeFraction = if (maxVolume > 0) startVolume.toFloat() / maxVolume else 0f
                                            showVolumePill = true
                                            showBrightnessPill = false
                                        }
                                    } else if (abs(totalDx) > touchSlopPx) {
                                        gestureMode = GestureMode.IGNORED
                                    }
                                }

                                when (gestureMode) {
                                    GestureMode.BRIGHTNESS -> {
                                        val deltaDp = with(density) { (-delta.y).toDp().value }
                                        accumulatedDragDp += deltaDp
                                        val next = VideoGesturePolicy.nextBrightness(startBrightness, accumulatedDragDp)
                                        brightnessFraction = next
                                        activity?.window?.let { win ->
                                            val attrs = win.attributes
                                            attrs.screenBrightness = next
                                            win.attributes = attrs
                                        }
                                        change.consume()
                                    }
                                    GestureMode.VOLUME -> {
                                        val deltaDp = with(density) { (-delta.y).toDp().value }
                                        accumulatedDragDp += deltaDp
                                        val nextVol = VideoGesturePolicy.nextVolumeStep(
                                            currentVolume = startVolume,
                                            maxVolume = maxVolume,
                                            deltaDp = accumulatedDragDp
                                        )
                                        audioManager?.setStreamVolume(AudioManager.STREAM_MUSIC, nextVol, 0)
                                        volumeFraction = if (maxVolume > 0) nextVol.toFloat() / maxVolume else 0f
                                        change.consume()
                                    }
                                    GestureMode.SPEED_BOOST -> change.consume()
                                    else -> Unit
                                }
                            }

                            when (gestureMode) {
                                GestureMode.SPEED_BOOST -> {
                                    videoPlayerViewModel.stopSpeedBoost()
                                }
                                GestureMode.BRIGHTNESS, GestureMode.VOLUME -> {
                                    pillHideJob?.cancel()
                                    pillHideJob = scope.launch {
                                        delay(900L)
                                        showBrightnessPill = false
                                        showVolumePill = false
                                    }
                                }
                                GestureMode.PENDING -> {
                                    val upTime = System.currentTimeMillis()
                                    val isDoubleTap = (upTime - lastTapTimeMs) <= DOUBLE_TAP_WINDOW_MS &&
                                        abs(down.position.x - lastTapX) < surfaceSize.width * 0.45f
                                    if (isDoubleTap) {
                                        pendingSingleTapJob?.cancel()
                                        lastTapTimeMs = 0L
                                        val dir = VideoGesturePolicy.doubleTapAction(
                                            x = down.position.x,
                                            width = surfaceSize.width.toFloat()
                                        )
                                        videoPlayerViewModel.seekBy(dir.deltaMs)
                                        seekRippleDirection = dir
                                        seekRippleJob?.cancel()
                                        seekRippleJob = scope.launch {
                                            delay(SEEK_RIPPLE_VISIBLE_MS)
                                            seekRippleDirection = null
                                        }
                                    } else {
                                        lastTapTimeMs = upTime
                                        lastTapX = down.position.x
                                        pendingSingleTapJob?.cancel()
                                        pendingSingleTapJob = scope.launch {
                                            delay(DOUBLE_TAP_WINDOW_MS)
                                            val showNext = !latestControlsVisible
                                            controlsVisible = showNext
                                            if (showNext) {
                                                interactionNonce++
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

        // Controls chrome (hidden completely in PiP)
        if (!isInPipMode) {
            AnimatedVisibility(
                visible = controlsVisible,
                enter = fadeIn(tween(160)),
                exit = fadeOut(tween(180)),
                modifier = Modifier.align(Alignment.TopCenter)
            ) {
                VideoTopBar(
                    title = state.currentItem?.title ?: "",
                    folderName = state.folderName,
                    onBackClick = handleBack,
                    onPlaylistClick = {
                        bumpControls()
                        activeSheet = ActiveVideoSheet.PLAYLIST
                    },
                    onMenuClick = {
                        bumpControls()
                        activeSheet = ActiveVideoSheet.MENU
                    }
                )
            }

            AnimatedVisibility(
                visible = controlsVisible,
                enter = fadeIn(tween(160)),
                exit = fadeOut(tween(180)),
                modifier = Modifier.align(Alignment.BottomCenter)
            ) {
                VideoBottomControls(
                    positionMs = if (isScrubbing) scrubPositionMs else state.positionMs,
                    durationMs = state.durationMs,
                    bufferedMs = state.bufferedMs,
                    isPlaying = state.isPlaying,
                    isLandscapeLocked = state.isLandscapeLocked,
                    hasActiveSubtitle = !state.subtitlesDisabled,
                    hasMultipleAudioTracks = state.audioTracks.size > 1,
                    onSeekStart = {
                        isScrubbing = true
                        interactionNonce++
                    },
                    onSeekChange = { pos ->
                        scrubPositionMs = pos
                    },
                    onSeekFinish = { pos ->
                        isScrubbing = false
                        videoPlayerViewModel.seekTo(pos)
                        bumpControls()
                    },
                    onOpenSubtitles = {
                        bumpControls()
                        activeSheet = ActiveVideoSheet.SUBTITLES
                    },
                    onOpenAudioTracks = {
                        bumpControls()
                        activeSheet = ActiveVideoSheet.AUDIO_TRACKS
                    },
                    onPreviousClick = {
                        bumpControls()
                        videoPlayerViewModel.previousVideo()
                    },
                    onPlayPauseClick = {
                        val willPlay = !latestIsPlaying
                        videoPlayerViewModel.togglePlayPause()
                        centerFlashPlaying = willPlay
                        centerFlashVisible = true
                        centerFlashJob?.cancel()
                        centerFlashJob = scope.launch {
                            delay(550L)
                            centerFlashVisible = false
                        }
                        bumpControls()
                    },
                    onToggleOrientation = {
                        bumpControls()
                        videoPlayerViewModel.setLandscapeLocked(!state.isLandscapeLocked)
                    }
                )
            }

            // Transient overlays: speed boost, seek ripple, gesture pills, toasts
            AnimatedVisibility(
                visible = state.isSpeedBoosted,
                enter = fadeIn(tween(100)),
                exit = fadeOut(tween(120)),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 62.dp)
            ) {
                VideoSpeedBoostPill()
            }

            seekRippleDirection?.let { dir ->
                VideoSeekRipple(
                    direction = dir,
                    modifier = Modifier
                        .align(if (dir == VideoSeekDirection.SEEK_BACK) Alignment.CenterStart else Alignment.CenterEnd)
                        .padding(horizontal = 36.dp)
                )
            }

            if (showBrightnessPill) {
                VideoGesturePill(
                    isBrightness = true,
                    fraction = brightnessFraction,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .statusBarsPadding()
                        .padding(top = 68.dp)
                )
            } else if (showVolumePill) {
                VideoGesturePill(
                    isBrightness = false,
                    fraction = volumeFraction,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .statusBarsPadding()
                        .padding(top = 68.dp)
                )
            }

            VideoCenterPlayFlash(
                visible = centerFlashVisible,
                isPlaying = centerFlashPlaying,
                modifier = Modifier.align(Alignment.Center)
            )

            VideoStateOverlay(
                isBuffering = state.isBuffering && !state.isLoading,
                errorMessage = state.errorMessage,
                onBackClick = handleBack,
                modifier = Modifier.align(Alignment.Center)
            )

            val activeToast = state.resumeToastMessage ?: state.toastMessage
            val isResumeToast = state.resumeToastMessage != null
            if (!activeToast.isNullOrBlank()) {
                VideoResumeToast(
                    message = activeToast,
                    isResume = isResumeToast,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = if (controlsVisible) 136.dp else 44.dp)
                )
            }

            // Bottom sheets & dialogs
            VideoPlaylistSheet(
                visible = activeSheet == ActiveVideoSheet.PLAYLIST,
                folderName = state.folderName,
                items = state.queue,
                currentIndex = state.currentIndex,
                onSelectIndex = { videoPlayerViewModel.switchToIndex(it) },
                onDismiss = { activeSheet = ActiveVideoSheet.NONE }
            )

            VideoOverflowMenuSheet(
                visible = activeSheet == ActiveVideoSheet.MENU,
                userSpeed = state.userSpeed,
                loopMode = state.loopMode,
                onOpenEqualizer = onOpenEqualizer,
                onPopPlayer = enterPip,
                onSelectSpeed = { videoPlayerViewModel.setPlaybackSpeed(it) },
                onCycleLoopMode = { videoPlayerViewModel.cycleLoopMode() },
                onOpenProperties = { activeSheet = ActiveVideoSheet.PROPERTIES },
                onDismiss = { activeSheet = ActiveVideoSheet.NONE }
            )

            VideoTrackPickerSheet(
                visible = activeSheet == ActiveVideoSheet.AUDIO_TRACKS,
                title = "Audio track",
                emptyMessage = "No selectable audio tracks found.",
                options = state.audioTracks,
                onSelect = { videoPlayerViewModel.selectAudioTrack(it) },
                onDismiss = { activeSheet = ActiveVideoSheet.NONE }
            )

            VideoTrackPickerSheet(
                visible = activeSheet == ActiveVideoSheet.SUBTITLES,
                title = "Subtitles",
                emptyMessage = "No subtitles found.",
                options = state.subtitleTracks,
                onSelect = { videoPlayerViewModel.selectSubtitleOption(it) },
                onDismiss = { activeSheet = ActiveVideoSheet.NONE }
            )

            if (activeSheet == ActiveVideoSheet.PROPERTIES) {
                VideoPropertiesDialog(
                    state = state,
                    onDismiss = { activeSheet = ActiveVideoSheet.NONE }
                )
            }
        }
    }
}

private enum class GestureMode {
    PENDING,
    BRIGHTNESS,
    VOLUME,
    SPEED_BOOST,
    IGNORED
}
