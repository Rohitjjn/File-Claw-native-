package com.example.ui.video

import android.content.Context
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.os.Build
import android.util.Log
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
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
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.example.core.video.HiddenSystemInsets
import com.example.core.video.ImmersivePolicy
import com.example.core.video.VideoDecoderMode
import com.example.core.video.VideoDecoderPolicy
import com.example.core.video.VideoGestureRailPolicy
import com.example.core.video.VideoPipController
import com.example.core.video.VideoQueueItem
import com.example.core.video.VideoSeekDirection
import com.example.core.video.VideoZoomPolicy
import com.example.ui.preview.viewers.shareFile
import com.example.viewmodel.VideoPlayerViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.videolan.libvlc.util.VLCVideoLayout
import java.io.File

private const val CONTROLS_AUTO_HIDE_MS = 3_000L
private const val SEEK_RIPPLE_VISIBLE_MS = 750L

private enum class ActiveVideoSheet {
    NONE,
    PLAYLIST,
    TRACKS,
    SPEED,
    DECODER,
    AUDIO_DELAY,
    SUBTITLE_SETTINGS,
    PROPERTIES
}

/**
 * Full-screen Editorial Video Player backed by Media3 `PlayerView` (`useController = false`).
 * PiP aspect ratio is clamped via [VideoPipController] (`0.418f..2.39f`) and exiting the
 * screen always pauses playback via `videoPlayerViewModel.pauseForScreenExit()`.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
fun EditorialVideoPlayerScreen(
    videoPlayerViewModel: VideoPlayerViewModel,
    initialVideoPath: String? = null,
    onBackClick: () -> Unit,
    onOpenEqualizer: () -> Unit
) {
    val state by videoPlayerViewModel.uiState.collectAsState()
    val context = LocalContext.current
    val activity = context as? ComponentActivity
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val audioManager = remember(context) { context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager }

    var controlsVisible by remember { mutableStateOf(true) }
    var isScreenLocked by remember { mutableStateOf(false) }
    var showUnlockPill by remember { mutableStateOf(false) }
    var interactionNonce by remember { mutableStateOf(0) }
    var activeSheet by remember { mutableStateOf(ActiveVideoSheet.NONE) }
    var menuExpanded by remember { mutableStateOf(false) }
    var propertiesItem by remember { mutableStateOf<VideoQueueItem?>(null) }
    var deleteTargetItem by remember { mutableStateOf<VideoQueueItem?>(null) }
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubPositionMs by remember { mutableStateOf(0L) }
    var isHorizontalSeeking by remember { mutableStateOf(false) }
    var horizontalSeekDeltaMs by remember { mutableStateOf(0L) }
    var surfaceSize by remember { mutableStateOf(IntSize.Zero) }
    var isInPipMode by remember { mutableStateOf(false) }
    var videoZoom by remember { mutableFloatStateOf(VideoZoomPolicy.MIN_ZOOM) }
    var showZoomPill by remember { mutableStateOf(false) }

    val subtitlePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            videoPlayerViewModel.importExternalSubtitle(uri)
        }
    }

    var showBrightnessRail by remember { mutableStateOf(false) }
    var brightnessFraction by remember { mutableFloatStateOf(0.5f) }
    var showVolumeRail by remember { mutableStateOf(false) }
    var volumeFraction by remember { mutableFloatStateOf(0.5f) }
    var seekRippleDirection by remember { mutableStateOf<VideoSeekDirection?>(null) }
    var seekRippleLabel by remember { mutableStateOf("") }
    var centerFlashVisible by remember { mutableStateOf(false) }
    var centerFlashPlaying by remember { mutableStateOf(false) }

    var seekRippleJob by remember { mutableStateOf<Job?>(null) }
    var centerFlashJob by remember { mutableStateOf<Job?>(null) }
    var railHideJob by remember { mutableStateOf<Job?>(null) }
    var zoomHideJob by remember { mutableStateOf<Job?>(null) }

    val latestControlsVisible by rememberUpdatedState(controlsVisible)
    val latestInPip by rememberUpdatedState(isInPipMode)
    val latestIsPlaying by rememberUpdatedState(state.isPlaying)
    val initialBrightness = remember(activity) { activity?.window?.attributes?.screenBrightness ?: -1f }

    // Track PiP mode changes via ComponentActivity listener (PiP keeps composition alive).
    DisposableEffect(activity) {
        if (activity != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            isInPipMode = activity.isInPictureInPictureMode
            val pipListener = Consumer<PictureInPictureModeChangedInfo> { info ->
                isInPipMode = info.isInPictureInPictureMode
                if (info.isInPictureInPictureMode) {
                    activeSheet = ActiveVideoSheet.NONE
                    menuExpanded = false
                    controlsVisible = false
                    isScreenLocked = false
                    showUnlockPill = false
                    videoZoom = VideoZoomPolicy.MIN_ZOOM
                    showZoomPill = false
                }
                videoPlayerViewModel.onVlcLayoutOrPipChanged(info.isInPictureInPictureMode, reattach = true)
            }
            activity.addOnPictureInPictureModeChangedListener(pipListener)
            onDispose { activity.removeOnPictureInPictureModeChangedListener(pipListener) }
        } else {
            onDispose {}
        }
    }

    LaunchedEffect(isInPipMode, state.isPlaying, state.hasPrev, state.hasNext, state.queue.size, state.videoWidth, state.videoHeight) {
        if (isInPipMode) {
            VideoPipController.updateParams(activity, state.aspectRatio, state.isPlaying, state.hasPrev, state.hasNext, state.queue.isEmpty())
        }
    }

    // Status bar icons ALWAYS visible; hide navigation bars only when landscape-locked outside PiP.
    LaunchedEffect(state.isLandscapeLocked, isInPipMode, activity) {
        val window = activity?.window ?: return@LaunchedEffect
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.isAppearanceLightStatusBars = false
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        when (ImmersivePolicy.decideHiddenInsets(state.isLandscapeLocked, isInPipMode)) {
            HiddenSystemInsets.NAVIGATION_BARS_ONLY -> {
                controller.hide(WindowInsetsCompat.Type.navigationBars())
                controller.show(WindowInsetsCompat.Type.statusBars())
            }
            HiddenSystemInsets.NONE -> controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    // Idempotent exit guard: restore brightness/orientation/bars and stop video on route pop.
    DisposableEffect(videoPlayerViewModel, activity) {
        onDispose {
            if (!latestInPip) videoPlayerViewModel.pauseForScreenExit()
            activity?.window?.let { win ->
                val attrs = win.attributes
                attrs.screenBrightness = initialBrightness
                win.attributes = attrs
                WindowCompat.getInsetsController(win, win.decorView).show(WindowInsetsCompat.Type.systemBars())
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

    LaunchedEffect(initialVideoPath) {
        if (state.currentItem == null && !state.isLoading) {
            videoPlayerViewModel.restorePlaybackIfNeeded(isInPip = isInPipMode, fallbackPath = initialVideoPath)
        }
    }

    LaunchedEffect(state.currentItem?.id) {
        videoZoom = VideoZoomPolicy.MIN_ZOOM
        showZoomPill = false
    }

    LaunchedEffect(activeSheet) {
        if (activeSheet != ActiveVideoSheet.NONE) {
            videoZoom = VideoZoomPolicy.MIN_ZOOM
            showZoomPill = false
        }
        if (activeSheet == ActiveVideoSheet.TRACKS) {
            videoPlayerViewModel.refreshTracks()
        }
    }

    // Save/pause on ON_STOP (unless PiP) and restore surface/mediaItem on ON_RESUME.
    DisposableEffect(lifecycleOwner, activity, initialVideoPath) {
        val observer = LifecycleEventObserver { _, event ->
            val currentlyPip = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && activity?.isInPictureInPictureMode == true
            when (event) {
                Lifecycle.Event.ON_STOP -> if (!currentlyPip) videoPlayerViewModel.onAppBackgrounded()
                Lifecycle.Event.ON_RESUME -> videoPlayerViewModel.restorePlaybackIfNeeded(
                    isInPip = currentlyPip,
                    fallbackPath = initialVideoPath,
                    fromResume = true
                )
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(controlsVisible, isScreenLocked, isInPipMode) {
        videoPlayerViewModel.setSubtitleDisplayContext(controlsVisible && !isScreenLocked, isInPipMode)
    }

    LaunchedEffect(state.usingVlcFallback, videoZoom, surfaceSize, state.videoWidth, state.videoHeight, isInPipMode) {
        if (state.usingVlcFallback) {
            videoPlayerViewModel.applyZoomToVlc(videoZoom)
        }
    }

    LaunchedEffect(showUnlockPill, isScreenLocked) {
        if (showUnlockPill && isScreenLocked) {
            delay(3_000L)
            showUnlockPill = false
        }
    }

    LaunchedEffect(controlsVisible, state.isPlaying, activeSheet, menuExpanded, isScrubbing, interactionNonce, isInPipMode, isScreenLocked) {
        if (controlsVisible && !isScreenLocked && state.isPlaying && activeSheet == ActiveVideoSheet.NONE && !menuExpanded && !isScrubbing && !isInPipMode) {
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

    val bumpControls = { controlsVisible = true; interactionNonce++ }
    val shareItem: (VideoQueueItem) -> Unit = { item ->
        shareFile(context, File(item.path), item.fileName.substringAfterLast('.', "mp4"))
    }
    val enterPip = {
        val entered = VideoPipController.enter(activity, state.aspectRatio, state.isPlaying, state.hasPrev, state.hasNext, state.queue.isEmpty())
        if (!entered) videoPlayerViewModel.showToast("Pop-up player unavailable on this device")
    }
    val exitPlayer: () -> Unit = {
        videoPlayerViewModel.pauseForScreenExit()
        onBackClick()
    }
    val handleBack: () -> Unit = {
        when {
            isScreenLocked -> showUnlockPill = true
            deleteTargetItem != null -> deleteTargetItem = null
            menuExpanded -> menuExpanded = false
            activeSheet != ActiveVideoSheet.NONE -> { activeSheet = ActiveVideoSheet.NONE; propertiesItem = null }
            state.isLandscapeLocked -> videoPlayerViewModel.setLandscapeLocked(false)
            else -> exitPlayer()
        }
    }
    BackHandler(onBack = handleBack)

    val density = LocalDensity.current
    val useResizedSurfaceZoom = VideoZoomPolicy.shouldUseResizedSurfaceZoom(
        usingVlc = state.usingVlcFallback,
        videoDecoderName = state.videoDecoderName
    )
    val activeZoomEngine = when {
        state.usingVlcFallback -> "VLC"
        VideoDecoderPolicy.classifyDecoderKind(state.videoDecoderName) == "FFmpeg SW" -> "FFmpegSW"
        else -> "HW"
    }
    LaunchedEffect(activeZoomEngine, useResizedSurfaceZoom, surfaceSize, isInPipMode, showZoomPill, (videoZoom * 10f).toInt()) {
        if (surfaceSize.width > 0 && surfaceSize.height > 0 && (showZoomPill || videoZoom > 1.01f)) {
            Log.i(
                "VIDEO_ZOOM",
                "engine=$activeZoomEngine mode=${if (useResizedSurfaceZoom) "requiredSize" else "graphicsLayer"} " +
                    "container=${surfaceSize.width}x${surfaceSize.height} " +
                    "view=${(surfaceSize.width * videoZoom).toInt()}x${(surfaceSize.height * videoZoom).toInt()} " +
                    "zoom=${VideoZoomPolicy.formatZoomPercent(videoZoom)} pip=$isInPipMode"
            )
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black).testTag("video_immersive_container")) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clipToBounds()
                .onSizeChanged {
                    surfaceSize = it
                    if (state.usingVlcFallback) {
                        videoPlayerViewModel.onVlcLayoutOrPipChanged(isInPipMode, reattach = false)
                    }
                }
                .testTag("video_player_screen"),
            contentAlignment = Alignment.Center
        ) {
            val zoomedViewModifier = if (useResizedSurfaceZoom && surfaceSize.width > 0 && surfaceSize.height > 0) {
                val targetW = with(density) { (surfaceSize.width * videoZoom).toDp() }
                val targetH = with(density) { (surfaceSize.height * videoZoom).toDp() }
                Modifier.requiredSize(width = targetW, height = targetH)
            } else {
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val composeScale = if (useResizedSurfaceZoom) 1f else videoZoom
                        scaleX = composeScale
                        scaleY = composeScale
                    }
            }
            Box(modifier = zoomedViewModifier) {
                if (state.usingVlcFallback) {
                    var vlcLayoutRef by remember { mutableStateOf<VLCVideoLayout?>(null) }
                    DisposableEffect(videoPlayerViewModel) {
                        onDispose { videoPlayerViewModel.detachVlcLayout() }
                    }
                    AndroidView(
                        factory = { ctx ->
                            VLCVideoLayout(ctx).apply {
                                setBackgroundColor(android.graphics.Color.BLACK)
                                keepScreenOn = true
                                vlcLayoutRef = this
                                videoPlayerViewModel.attachVlcLayout(this)
                            }
                        },
                        update = { view ->
                            view.setBackgroundColor(android.graphics.Color.BLACK)
                            if (vlcLayoutRef !== view) {
                                vlcLayoutRef = view
                                videoPlayerViewModel.attachVlcLayout(view)
                            }
                        },
                        modifier = Modifier.fillMaxSize().testTag("video_surface")
                    )
                } else {
                    AndroidView(
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                useController = false
                                setBackgroundColor(android.graphics.Color.BLACK)
                                subtitleView?.visibility = View.GONE
                                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                                keepScreenOn = true
                                setKeepContentOnPlayerReset(true)
                                player = videoPlayerViewModel.getPlayer()
                            }
                        },
                        update = { view ->
                            val target = videoPlayerViewModel.getPlayer()
                            if (view.player !== target) view.player = target
                            view.subtitleView?.visibility = View.GONE
                            view.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                        },
                        modifier = Modifier.fillMaxSize().testTag("video_surface")
                    )
                }
            }

            // Custom Compose subtitle overlay kept OUTSIDE pinch-zoom graphicsLayer.
            VideoSubtitleOverlay(
                cues = state.activeCues,
                settings = state.subtitleSettings,
                controlsVisible = controlsVisible && !isScreenLocked,
                isInPipMode = isInPipMode,
                modifier = Modifier.align(Alignment.BottomCenter)
            )

            if (!isInPipMode && isScreenLocked) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { showUnlockPill = !showUnlockPill }
                        )
                        .testTag("video_locked_overlay")
                )
                AnimatedVisibility(
                    visible = showUnlockPill,
                    enter = fadeIn(tween(150)),
                    exit = fadeOut(tween(180)),
                    modifier = Modifier.align(Alignment.Center)
                ) {
                    VideoUnlockPill(
                        onUnlockClick = {
                            isScreenLocked = false
                            showUnlockPill = false
                            bumpControls()
                        }
                    )
                }
            }

            if (!isInPipMode && !isScreenLocked && activeSheet == ActiveVideoSheet.NONE && !menuExpanded) {
                VideoGestureLayer(
                    surfaceSize = surfaceSize,
                    activity = activity,
                    audioManager = audioManager,
                    scope = scope,
                    isPlaying = latestIsPlaying,
                    currentPositionMs = state.positionMs,
                    durationMs = state.durationMs,
                    isBlocked = isInPipMode || activeSheet != ActiveVideoSheet.NONE || menuExpanded,
                    onSingleTap = {
                        val showNext = !latestControlsVisible
                        controlsVisible = showNext
                        if (showNext) interactionNonce++
                    },
                    onMultiTapSeek = { dir, targetPos, label ->
                        videoPlayerViewModel.seekTo(targetPos)
                        seekRippleDirection = dir
                        seekRippleLabel = label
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
                        showBrightnessRail = true
                        showVolumeRail = false
                    },
                    onVolumeChange = { next ->
                        volumeFraction = next
                        showVolumeRail = true
                        showBrightnessRail = false
                    },
                    onHorizontalSeekStart = {
                        isHorizontalSeeking = true
                        isScrubbing = true
                        scrubPositionMs = state.positionMs
                        horizontalSeekDeltaMs = 0L
                        videoPlayerViewModel.setScrubbing(true)
                        interactionNonce++
                    },
                    onHorizontalSeekChange = { targetMs, deltaMs ->
                        scrubPositionMs = targetMs
                        horizontalSeekDeltaMs = deltaMs
                    },
                    onHorizontalSeekFinish = { targetMs ->
                        isHorizontalSeeking = false
                        isScrubbing = false
                        horizontalSeekDeltaMs = 0L
                        scrubPositionMs = targetMs
                        videoPlayerViewModel.finishScrubbing(targetMs)
                        bumpControls()
                    },
                    onZoomStart = {
                        zoomHideJob?.cancel()
                        showZoomPill = true
                    },
                    onZoomDelta = { factor ->
                        val next = VideoZoomPolicy.applyZoomDelta(videoZoom, factor)
                        videoZoom = if (VideoZoomPolicy.shouldSnapBackToOne(next)) VideoZoomPolicy.MIN_ZOOM else next
                        showZoomPill = true
                    },
                    onZoomEnd = {
                        if (VideoZoomPolicy.shouldSnapBackToOne(videoZoom)) {
                            videoZoom = VideoZoomPolicy.MIN_ZOOM
                        }
                        zoomHideJob?.cancel()
                        zoomHideJob = scope.launch {
                            delay(700L)
                            showZoomPill = false
                        }
                    },
                    onDragEnded = {
                        railHideJob?.cancel()
                        railHideJob = scope.launch {
                            delay(VideoGestureRailPolicy.HIDE_DELAY_MS)
                            showBrightnessRail = false
                            showVolumeRail = false
                        }
                    }
                )
            }

            if (!isInPipMode && !isScreenLocked) {
                AnimatedVisibility(
                    visible = controlsVisible && !state.isSpeedBoosted,
                    enter = fadeIn(tween(160)),
                    exit = fadeOut(tween(180)),
                    modifier = Modifier.align(Alignment.TopCenter)
                ) {
                    VideoTopBar(
                        title = state.currentItem?.title ?: "",
                        folderName = state.folderName,
                        onBackClick = handleBack,
                        onPlaylistClick = { bumpControls(); activeSheet = ActiveVideoSheet.PLAYLIST },
                        onMenuClick = { bumpControls(); menuExpanded = true },
                        onLockClick = {
                            menuExpanded = false
                            controlsVisible = false
                            isScreenLocked = true
                            showUnlockPill = true
                        },
                        overflowMenu = {
                            VideoOverflowMenuPopup(
                                expanded = menuExpanded,
                                userSpeed = state.userSpeed,
                                loopMode = state.loopMode,
                                decoderMode = state.decoderMode,
                                audioDelayMs = state.audioDelayMs,
                                isAutoPipEnabled = state.isAutoPipEnabled,
                                onOpenEqualizer = onOpenEqualizer,
                                onPopPlayer = enterPip,
                                onToggleAutoPip = { videoPlayerViewModel.toggleAutoPip() },
                                onOpenSpeedSheet = { bumpControls(); activeSheet = ActiveVideoSheet.SPEED },
                                onOpenDecoderSheet = { bumpControls(); activeSheet = ActiveVideoSheet.DECODER },
                                onOpenAudioDelaySheet = { bumpControls(); activeSheet = ActiveVideoSheet.AUDIO_DELAY },
                                onLockScreen = {
                                    controlsVisible = false
                                    isScreenLocked = true
                                    showUnlockPill = true
                                },
                                onCycleLoopMode = { videoPlayerViewModel.cycleLoopMode() },
                                onShare = { state.currentItem?.let(shareItem) },
                                onOpenProperties = {
                                    propertiesItem = state.currentItem
                                    activeSheet = ActiveVideoSheet.PROPERTIES
                                },
                                onDeleteRequest = { deleteTargetItem = state.currentItem },
                                onDismiss = { menuExpanded = false }
                            )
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
                        isScrubbing = isScrubbing,
                        isPlaying = state.isPlaying,
                        isLandscapeLocked = state.isLandscapeLocked,
                        hasActiveTrackCustomization = !state.subtitlesDisabled || state.audioTracks.size > 1,
                        onSeekStart = {
                            if (!isScrubbing) {
                                isScrubbing = true
                                scrubPositionMs = state.positionMs
                                videoPlayerViewModel.setScrubbing(true)
                            }
                            interactionNonce++
                        },
                        onSeekChange = { pos ->
                            scrubPositionMs = pos
                        },
                        onSeekFinish = { pos ->
                            scrubPositionMs = pos
                            isScrubbing = false
                            videoPlayerViewModel.finishScrubbing(pos)
                            bumpControls()
                        },
                        onOpenTracks = { bumpControls(); activeSheet = ActiveVideoSheet.TRACKS },
                        onPreviousClick = { bumpControls(); videoPlayerViewModel.previousVideo() },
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
                        onNextClick = { bumpControls(); videoPlayerViewModel.nextVideo() },
                        onToggleOrientation = { bumpControls(); videoPlayerViewModel.setLandscapeLocked(!state.isLandscapeLocked) }
                    )
                }

                AnimatedVisibility(
                    visible = state.isSpeedBoosted,
                    enter = fadeIn(tween(100)),
                    exit = fadeOut(tween(120)),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .windowInsetsPadding(
                            WindowInsets.statusBars
                                .union(WindowInsets.displayCutout)
                                .only(WindowInsetsSides.Top)
                        )
                        .padding(top = 8.dp)
                ) {
                    VideoSpeedBoostPill()
                }

                AnimatedVisibility(
                    visible = showZoomPill && !state.isSpeedBoosted,
                    enter = fadeIn(tween(100)),
                    exit = fadeOut(tween(160)),
                    modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 62.dp)
                ) {
                    VideoZoomPill(zoom = videoZoom)
                }

                seekRippleDirection?.let { dir ->
                    VideoSeekRipple(
                        direction = dir,
                        label = seekRippleLabel,
                        modifier = Modifier
                            .align(if (dir == VideoSeekDirection.SEEK_BACK) Alignment.CenterStart else Alignment.CenterEnd)
                            .padding(horizontal = 36.dp)
                    )
                }

                if (showBrightnessRail) {
                    VideoGestureRail(
                        isBrightness = true,
                        fraction = brightnessFraction,
                        modifier = Modifier.align(Alignment.CenterEnd).padding(end = 20.dp)
                    )
                } else if (showVolumeRail) {
                    VideoGestureRail(
                        isBrightness = false,
                        fraction = volumeFraction,
                        modifier = Modifier.align(Alignment.CenterStart).padding(start = 20.dp)
                    )
                }

                if (isHorizontalSeeking) {
                    VideoHorizontalSeekPill(
                        targetPositionMs = scrubPositionMs,
                        deltaMs = horizontalSeekDeltaMs,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }

                VideoCenterPlayFlash(visible = centerFlashVisible && !isHorizontalSeeking, isPlaying = centerFlashPlaying, modifier = Modifier.align(Alignment.Center))

                VideoStateOverlay(
                    isBuffering = state.isBuffering && !state.isLoading && !isHorizontalSeeking,
                    errorMessage = state.errorMessage,
                    onBackClick = handleBack,
                    onRetryClick = { videoPlayerViewModel.retryCurrentVideo(initialVideoPath) },
                    onTryAnotherDecoder = { videoPlayerViewModel.tryAnotherDecoder() },
                    alternateDecoderLabel = "Try ${VideoDecoderPolicy.alternateMode(state.usingVlcFallback, state.decoderMode).label}",
                    modifier = Modifier.align(Alignment.Center)
                )

                val activeToast = state.resumeToastMessage ?: state.toastMessage
                if (!activeToast.isNullOrBlank()) {
                    VideoResumeToast(
                        message = activeToast,
                        isResume = state.resumeToastMessage != null,
                        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = if (controlsVisible) 136.dp else 44.dp)
                    )
                }

                VideoPlaylistSheet(
                    visible = activeSheet == ActiveVideoSheet.PLAYLIST,
                    items = state.queue,
                    currentIndex = state.currentIndex,
                    savedPositions = state.savedPositions,
                    onSelectIndex = { videoPlayerViewModel.switchToIndex(it) },
                    onPlayNext = { videoPlayerViewModel.playNextInQueue(it.id) },
                    onAddToQueueEnd = { videoPlayerViewModel.addToQueueEnd(it.id) },
                    onShare = shareItem,
                    onProperties = { propertiesItem = it; activeSheet = ActiveVideoSheet.PROPERTIES },
                    onDeleteRequest = { deleteTargetItem = it },
                    onDismiss = { activeSheet = ActiveVideoSheet.NONE }
                )

                VideoTrackPickerSheet(
                    visible = activeSheet == ActiveVideoSheet.TRACKS,
                    audioOptions = state.audioTracks,
                    subtitleOptions = state.subtitleTracks,
                    onSelectAudio = { videoPlayerViewModel.selectAudioTrack(it) },
                    onSelectSubtitle = { videoPlayerViewModel.selectSubtitleOption(it) },
                    onAddSubtitleFile = {
                        subtitlePickerLauncher.launch(arrayOf("*/*"))
                    },
                    onOpenSubtitleSettings = {
                        activeSheet = ActiveVideoSheet.SUBTITLE_SETTINGS
                    },
                    onRequiresCompatibilityEngine = { option ->
                        videoPlayerViewModel.switchToCompatibilityEngine(option)
                        activeSheet = ActiveVideoSheet.TRACKS
                    },
                    onDismiss = { activeSheet = ActiveVideoSheet.NONE }
                )

                VideoSpeedSheet(
                    visible = activeSheet == ActiveVideoSheet.SPEED,
                    userSpeed = state.userSpeed,
                    onSelectSpeed = { videoPlayerViewModel.setPlaybackSpeed(it) },
                    onDismiss = { activeSheet = ActiveVideoSheet.NONE }
                )

                VideoOptionPickerSheet(
                    visible = activeSheet == ActiveVideoSheet.DECODER,
                    title = "Decoder",
                    subtitle = "Remembered per video",
                    options = VideoDecoderMode.entries,
                    selectedOption = state.decoderMode,
                    optionLabel = { it.label },
                    optionDetail = { mode ->
                        when (mode) {
                            VideoDecoderMode.AUTO -> "Hardware -> FFmpeg SW (NextLib) -> VLC fallback"
                            VideoDecoderMode.HARDWARE -> "Device hardware decoders only"
                            VideoDecoderMode.VLC -> "libVLC compatibility engine"
                        }
                    },
                    optionTestTag = { "video_decoder_option_${it.name.lowercase()}" },
                    onSelect = { videoPlayerViewModel.setDecoderMode(it) },
                    onDismiss = { activeSheet = ActiveVideoSheet.NONE },
                    sheetTestTag = "video_decoder_sheet"
                )

                VideoAudioDelaySheet(
                    visible = activeSheet == ActiveVideoSheet.AUDIO_DELAY,
                    audioDelayMs = state.audioDelayMs,
                    usingVlcFallback = state.usingVlcFallback,
                    onChangeDelay = { videoPlayerViewModel.setAudioDelayMs(it) },
                    onSwitchToVlc = { videoPlayerViewModel.setDecoderMode(VideoDecoderMode.VLC) },
                    onDismiss = { activeSheet = ActiveVideoSheet.NONE }
                )

                VideoSubtitleSettingsSheet(
                    visible = activeSheet == ActiveVideoSheet.SUBTITLE_SETTINGS,
                    settings = state.subtitleSettings,
                    onUpdateSettings = { videoPlayerViewModel.updateSubtitleSettings(it) },
                    onDismiss = { activeSheet = ActiveVideoSheet.NONE }
                )

                val propTarget = propertiesItem ?: state.currentItem
                if (activeSheet == ActiveVideoSheet.PROPERTIES && propTarget != null) {
                    VideoPropertiesDialog(
                        item = propTarget,
                        state = state,
                        onDismiss = { activeSheet = ActiveVideoSheet.NONE; propertiesItem = null }
                    )
                }

                deleteTargetItem?.let { target ->
                    VideoDeleteConfirmDialog(
                        item = target,
                        onConfirm = {
                            deleteTargetItem = null
                            videoPlayerViewModel.moveVideoToTrash(target, onCurrentDeleted = exitPlayer)
                        },
                        onDismiss = { deleteTargetItem = null }
                    )
                }
            }
        }
    }
}
