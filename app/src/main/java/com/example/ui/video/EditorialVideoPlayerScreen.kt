package com.example.ui.video

import android.content.Context
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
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
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.core.util.Consumer
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.example.core.video.ImmersivePolicy
import com.example.core.video.VideoPipController
import com.example.core.video.VideoSeekDirection
import com.example.viewmodel.VideoPlayerViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val CONTROLS_AUTO_HIDE_MS = 3_000L
private const val SEEK_RIPPLE_VISIBLE_MS = 750L

private enum class ActiveVideoSheet {
    NONE,
    PLAYLIST,
    MENU,
    AUDIO_TRACKS,
    SUBTITLES,
    PROPERTIES
}

/**
 * Full-screen Editorial Video Player backed by Media3 `PlayerView` (`useController = false`).
 * PiP aspect ratio is clamped via [VideoPipController] (`0.418f..2.39f`) and exiting the
 * screen always pauses playback via `videoPlayerViewModel.pauseForScreenExit()`.
 */
@Composable
fun EditorialVideoPlayerScreen(
    videoPlayerViewModel: VideoPlayerViewModel,
    onBackClick: () -> Unit,
    onOpenEqualizer: () -> Unit
) {
    val state by videoPlayerViewModel.uiState.collectAsState()
    val context = LocalContext.current
    val activity = context as? ComponentActivity
    val lifecycleOwner = LocalLifecycleOwner.current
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

    var showBrightnessPill by remember { mutableStateOf(false) }
    var brightnessFraction by remember { mutableFloatStateOf(0.5f) }
    var showVolumePill by remember { mutableStateOf(false) }
    var volumeFraction by remember { mutableFloatStateOf(0.5f) }
    var seekRippleDirection by remember { mutableStateOf<VideoSeekDirection?>(null) }
    var centerFlashVisible by remember { mutableStateOf(false) }
    var centerFlashPlaying by remember { mutableStateOf(false) }

    var seekRippleJob by remember { mutableStateOf<Job?>(null) }
    var centerFlashJob by remember { mutableStateOf<Job?>(null) }
    var pillHideJob by remember { mutableStateOf<Job?>(null) }

    val latestControlsVisible by rememberUpdatedState(controlsVisible)
    val latestInPip by rememberUpdatedState(isInPipMode)
    val latestIsPlaying by rememberUpdatedState(state.isPlaying)

    val initialBrightness = remember(activity) {
        activity?.window?.attributes?.screenBrightness ?: -1f
    }

    // Track PiP mode changes via ComponentActivity listener (PiP keeps composition alive).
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

    // Keep PiP RemoteActions (play/pause icon, prev/next) and aspect ratio in sync while in PiP.
    LaunchedEffect(
        isInPipMode,
        state.isPlaying,
        state.hasPrev,
        state.hasNext,
        state.queue.size,
        state.videoWidth,
        state.videoHeight
    ) {
        if (isInPipMode) {
            VideoPipController.updateParams(
                activity = activity,
                aspectRatio = state.aspectRatio,
                isPlaying = state.isPlaying,
                hasPrev = state.hasPrev,
                hasNext = state.hasNext,
                queueEmpty = state.queue.isEmpty()
            )
        }
    }

    // Immersive landscape bars via WindowInsetsControllerCompat (restored on unlock or exit).
    LaunchedEffect(state.isLandscapeLocked, isInPipMode, activity) {
        val window = activity?.window ?: return@LaunchedEffect
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (ImmersivePolicy.shouldHide(state.isLandscapeLocked, isInPipMode)) {
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    // Idempotent exit guard: restore brightness/orientation/bars and stop video on route pop.
    DisposableEffect(videoPlayerViewModel, activity) {
        onDispose {
            if (!latestInPip) {
                videoPlayerViewModel.pauseForScreenExit()
            }
            activity?.window?.let { win ->
                val attrs = win.attributes
                attrs.screenBrightness = initialBrightness
                win.attributes = attrs
                WindowCompat.getInsetsController(win, win.decorView)
                    .show(WindowInsetsCompat.Type.systemBars())
            }
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            videoPlayerViewModel.setLandscapeLocked(false)
        }
    }

    LaunchedEffect(state.isLandscapeLocked, activity) {
        activity?.requestedOrientation = if (state.isLandscapeLocked) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    // Pause and persist position on ON_STOP unless currently in PiP.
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

    // Auto-hide controls after 3s of inactivity while playing.
    LaunchedEffect(controlsVisible, state.isPlaying, activeSheet, isScrubbing, interactionNonce, isInPipMode) {
        if (controlsVisible && state.isPlaying && activeSheet == ActiveVideoSheet.NONE && !isScrubbing && !isInPipMode) {
            delay(CONTROLS_AUTO_HIDE_MS)
            controlsVisible = false
        }
    }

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
        val entered = VideoPipController.enter(
            activity = activity,
            aspectRatio = state.aspectRatio,
            isPlaying = state.isPlaying,
            hasPrev = state.hasPrev,
            hasNext = state.hasNext,
            queueEmpty = state.queue.isEmpty()
        )
        if (!entered) {
            videoPlayerViewModel.showToast("Pop-up player unavailable on this device")
        }
    }

    val handleBack: () -> Unit = {
        when {
            activeSheet != ActiveVideoSheet.NONE -> activeSheet = ActiveVideoSheet.NONE
            state.isLandscapeLocked -> videoPlayerViewModel.setLandscapeLocked(false)
            else -> {
                videoPlayerViewModel.pauseForScreenExit()
                onBackClick()
            }
        }
    }

    BackHandler(onBack = handleBack)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .testTag("video_immersive_container")
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged { surfaceSize = it }
                .testTag("video_player_screen")
        ) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = false
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                        keepScreenOn = true
                        setKeepContentOnPlayerReset(true)
                        player = videoPlayerViewModel.getPlayer()
                    }
                },
                update = { view ->
                    val target = videoPlayerViewModel.getPlayer()
                    if (view.player !== target) {
                        view.player = target
                    }
                    view.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                },
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("video_surface")
            )

            if (!isInPipMode && activeSheet == ActiveVideoSheet.NONE) {
                VideoGestureLayer(
                    surfaceSize = surfaceSize,
                    activity = activity,
                    audioManager = audioManager,
                    scope = scope,
                    isPlaying = latestIsPlaying,
                    isBlocked = isInPipMode || activeSheet != ActiveVideoSheet.NONE,
                    onSingleTap = {
                        val showNext = !latestControlsVisible
                        controlsVisible = showNext
                        if (showNext) interactionNonce++
                    },
                    onDoubleTapSeek = { dir ->
                        videoPlayerViewModel.seekBy(dir.deltaMs)
                        seekRippleDirection = dir
                        seekRippleJob?.cancel()
                        seekRippleJob = scope.launch {
                            delay(SEEK_RIPPLE_VISIBLE_MS)
                            seekRippleDirection = null
                        }
                    },
                    onStartSpeedBoost = { videoPlayerViewModel.startSpeedBoost() },
                    onStopSpeedBoost = { videoPlayerViewModel.stopSpeedBoost() },
                    onBrightnessChange = { next ->
                        brightnessFraction = next
                        showBrightnessPill = true
                        showVolumePill = false
                    },
                    onVolumeChange = { next ->
                        volumeFraction = next
                        showVolumePill = true
                        showBrightnessPill = false
                    },
                    onDragEnded = {
                        pillHideJob?.cancel()
                        pillHideJob = scope.launch {
                            delay(900L)
                            showBrightnessPill = false
                            showVolumePill = false
                        }
                    }
                )
            }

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
                        onSeekChange = { pos -> scrubPositionMs = pos },
                        onSeekFinish = { pos ->
                            isScrubbing = false
                            videoPlayerViewModel.finishScrubbing(pos)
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
                if (!activeToast.isNullOrBlank()) {
                    VideoResumeToast(
                        message = activeToast,
                        isResume = state.resumeToastMessage != null,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = if (controlsVisible) 136.dp else 44.dp)
                    )
                }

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
                    isAutoPipEnabled = state.isAutoPipEnabled,
                    onOpenEqualizer = onOpenEqualizer,
                    onPopPlayer = enterPip,
                    onToggleAutoPip = { videoPlayerViewModel.toggleAutoPip() },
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
}
