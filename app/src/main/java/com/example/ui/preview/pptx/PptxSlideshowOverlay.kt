package com.example.ui.preview.pptx

import android.content.pm.ActivityInfo
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.ScreenRotation
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.example.core.format.DeckZoomPolicy
import com.example.core.format.PresentationSlideExtractor
import com.example.ui.screens.findHostActivity
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlin.math.abs

private val StageObsidianBg = Color(0xFF0B0F17)
private val HudPillBg = Color(0xFF1E293B)
private val HudPillBorder = Color(0xFF334155)
private val HudInk = Color(0xFFF8FAFC)
private val StageCobaltAccent = Color(0xFF60A5FA)
private val StageCobaltPrimary = Color(0xFF2563EB)
private val StageCrimsonError = Color(0xFFF87171)

/**
 * Full-screen "Atelier Stage" slideshow presenter supporting portrait and landscape aspect fitting,
 * 3-second idle HUD fade, auto-advance playback (`3s`/`5s`/`10s` with active-dot countdown),
 * bottom-left landscape + immersive bar toggle, directional tap navigation, and 2.2x focal zoom.
 */
@Composable
fun PresentationSlideshowOverlay(
    deck: PresentationSlideExtractor.PresentationDeck,
    initialSlide: Int,
    onSlideChanged: (Int) -> Unit,
    onDismiss: () -> Unit,
    viewerState: PptxViewerState = rememberPptxViewerState(deck.sourceFilePath),
    mediaLoader: PptxSlideMediaLoader? = null,
    onRetryExtract: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val view = LocalView.current
    val activity = remember(context) { context.findHostActivity() }
    val initialActivityOrientation = remember(activity) {
        activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }

    val exitCleanly: () -> Unit = {
        viewerState.exitSlideshow()
        onDismiss()
    }

    BackHandler { exitCleanly() }

    DisposableEffect(activity, viewerState.isLandscapeFullscreen) {
        val window = activity?.window
        val insetsController = window?.let { WindowCompat.getInsetsController(it, view) }
        if (viewerState.isLandscapeFullscreen) {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            insetsController?.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            insetsController?.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            activity?.requestedOrientation = initialActivityOrientation
            insetsController?.show(WindowInsetsCompat.Type.systemBars())
        }
        onDispose { }
    }

    DisposableEffect(activity) {
        onDispose {
            val window = activity?.window
            val insetsController = window?.let { WindowCompat.getInsetsController(it, view) }
            insetsController?.show(WindowInsetsCompat.Type.systemBars())
            activity?.requestedOrientation = initialActivityOrientation
        }
    }

    val slides = deck.slides
    if (slides.isEmpty()) {
        SlideshowEmptyErrorStage(
            message = deck.note ?: "Could not open slides from this presentation.",
            onRetry = onRetryExtract,
            onDismiss = exitCleanly,
            modifier = modifier
        )
        return
    }

    val initialIdx = (initialSlide - 1).coerceIn(0, slides.lastIndex)
    val pagerState = rememberPagerState(initialPage = initialIdx) { slides.size }
    val scope = rememberCoroutineScope()

    var showHud by rememberSaveable { mutableStateOf(true) }
    var lastObservedPage by rememberSaveable { mutableIntStateOf(initialIdx) }
    var hudInteractionTick by remember { mutableIntStateOf(0) }
    var activePageZoom by remember { mutableFloatStateOf(1f) }
    var countdownProgress by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(showHud, hudInteractionTick) {
        if (showHud) {
            delay(3000L)
            showHud = false
        }
    }

    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.currentPage }
            .distinctUntilChanged()
            .collect { page ->
                if (page != lastObservedPage) {
                    lastObservedPage = page
                    activePageZoom = 1f
                    viewerState.resetAutoAdvanceTimer()
                }
                val slideNumber = slides.getOrNull(page)?.slideNumber ?: (page + 1)
                mediaLoader?.updateFocusSlide(slideNumber)
                onSlideChanged(page + 1)
            }
    }

    LaunchedEffect(pagerState.isScrollInProgress) {
        if (pagerState.isScrollInProgress && viewerState.isAutoAdvanceEnabled) {
            viewerState.resetAutoAdvanceTimer()
        }
    }

    LaunchedEffect(
        viewerState.isAutoAdvanceEnabled,
        viewerState.autoAdvanceSeconds,
        pagerState.currentPage,
        viewerState.autoAdvanceResetToken,
        slides.size
    ) {
        if (!viewerState.isAutoAdvanceEnabled || pagerState.currentPage >= slides.lastIndex) {
            countdownProgress = 0f
            if (viewerState.isAutoAdvanceEnabled && pagerState.currentPage >= slides.lastIndex) {
                viewerState.updateAutoAdvanceEnabled(false)
            }
            return@LaunchedEffect
        }
        val totalMs = viewerState.autoAdvanceSeconds * 1000L
        val stepMs = 50L
        var elapsed = viewerState.autoAdvanceElapsedMs.coerceIn(0L, totalMs)
        countdownProgress = (elapsed.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f)
        while (elapsed < totalMs) {
            delay(stepMs)
            elapsed += stepMs
            viewerState.updateAutoAdvanceElapsedMs(elapsed)
            countdownProgress = (elapsed.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f)
        }
        viewerState.updateAutoAdvanceElapsedMs(0L)
        if (pagerState.currentPage < slides.lastIndex) {
            pagerState.animateScrollToPage(pagerState.currentPage + 1)
        } else {
            viewerState.updateAutoAdvanceEnabled(false)
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(StageObsidianBg)
            .testTag("pptx_premium_slideshow")
    ) {
        val isCompactWidth = maxWidth < 480.dp

        HorizontalPager(
            state = pagerState,
            userScrollEnabled = activePageZoom <= 1.05f,
            modifier = Modifier.fillMaxSize()
        ) { pageIdx ->
            val slide = slides[pageIdx]
            val isActive = pagerState.currentPage == pageIdx
            val shouldDecodeImages = abs(pageIdx - pagerState.currentPage) <= 1

            var targetScale by remember(pageIdx) { mutableFloatStateOf(DeckZoomPolicy.MIN_ZOOM) }
            var targetOffsetX by remember(pageIdx) { mutableFloatStateOf(0f) }
            var targetOffsetY by remember(pageIdx) { mutableFloatStateOf(0f) }
            var stageContainerSize by remember(pageIdx) { mutableStateOf(IntSize.Zero) }

            LaunchedEffect(pagerState.currentPage) {
                if (pagerState.currentPage != pageIdx && targetScale != DeckZoomPolicy.MIN_ZOOM) {
                    targetScale = DeckZoomPolicy.MIN_ZOOM
                    targetOffsetX = 0f
                    targetOffsetY = 0f
                }
            }

            LaunchedEffect(targetScale, isActive) {
                if (isActive) {
                    activePageZoom = targetScale
                }
            }

            val animatedScale by animateFloatAsState(
                targetValue = targetScale,
                animationSpec = tween(durationMillis = 200),
                label = "slide_zoom_scale"
            )
            val animatedOffsetX by animateFloatAsState(
                targetValue = targetOffsetX,
                animationSpec = tween(durationMillis = 160),
                label = "slide_zoom_pan_x"
            )
            val animatedOffsetY by animateFloatAsState(
                targetValue = targetOffsetY,
                animationSpec = tween(durationMillis = 160),
                label = "slide_zoom_pan_y"
            )

            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 12.dp, vertical = 12.dp)
                    .onSizeChanged { stageContainerSize = it }
                    .pointerInput(pageIdx, slides.size) {
                        detectTapGestures(
                            onDoubleTap = { tap ->
                                val vpW = stageContainerSize.width.toFloat().coerceAtLeast(size.width.toFloat()).coerceAtLeast(1f)
                                val vpH = stageContainerSize.height.toFloat().coerceAtLeast(size.height.toFloat()).coerceAtLeast(1f)
                                val next = DeckZoomPolicy.computeDoubleTapState(
                                    current = DeckZoomPolicy.DeckTransformState(targetScale, targetOffsetX, targetOffsetY),
                                    tapX = tap.x,
                                    tapY = tap.y,
                                    viewportWidthPx = vpW,
                                    viewportHeightPx = vpH
                                )
                                targetScale = next.scale
                                targetOffsetX = next.panX
                                targetOffsetY = next.panY
                                hudInteractionTick++
                                viewerState.resetAutoAdvanceTimer()
                            },
                            onTap = { tap ->
                                viewerState.resetAutoAdvanceTimer()
                                if (targetScale > DeckZoomPolicy.ZOOM_ACTIVE_THRESHOLD) {
                                    showHud = !showHud
                                    if (showHud) hudInteractionTick++
                                } else {
                                    val third = size.width / 3f
                                    when {
                                        tap.x < third && pageIdx > 0 -> {
                                            scope.launch { pagerState.animateScrollToPage(pageIdx - 1) }
                                            if (showHud) hudInteractionTick++
                                        }
                                        tap.x > third * 2f && pageIdx < slides.lastIndex -> {
                                            scope.launch { pagerState.animateScrollToPage(pageIdx + 1) }
                                            if (showHud) hudInteractionTick++
                                        }
                                        else -> {
                                            showHud = !showHud
                                            if (showHud) hudInteractionTick++
                                        }
                                    }
                                }
                            }
                        )
                    }
                    .pointerInput(pageIdx) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            do {
                                val event = awaitPointerEvent()
                                val pointerCount = event.changes.count { it.pressed }
                                val isActivelyZoomed = targetScale > DeckZoomPolicy.ZOOM_ACTIVE_THRESHOLD
                                if (pointerCount >= 2 || isActivelyZoomed) {
                                    val zoomChange = event.calculateZoom()
                                    val panChange = event.calculatePan()
                                    val centroid = event.calculateCentroid(useCurrent = false)
                                    val vpW = stageContainerSize.width.toFloat().coerceAtLeast(size.width.toFloat()).coerceAtLeast(1f)
                                    val vpH = stageContainerSize.height.toFloat().coerceAtLeast(size.height.toFloat()).coerceAtLeast(1f)
                                    val next = DeckZoomPolicy.applyTransformGesture(
                                        current = DeckZoomPolicy.DeckTransformState(targetScale, targetOffsetX, targetOffsetY),
                                        zoomChange = zoomChange,
                                        panChangeX = panChange.x,
                                        panChangeY = panChange.y,
                                        centroidX = if (centroid.x.isFinite()) centroid.x else vpW / 2f,
                                        centroidY = if (centroid.y.isFinite()) centroid.y else vpH / 2f,
                                        viewportWidthPx = vpW,
                                        viewportHeightPx = vpH
                                    )
                                    targetScale = next.scale
                                    targetOffsetX = next.panX
                                    targetOffsetY = next.panY
                                    viewerState.resetAutoAdvanceTimer()
                                    if (pointerCount >= 2 || next.isZoomed) {
                                        event.changes.forEach { change ->
                                            if (change.positionChanged()) {
                                                change.consume()
                                            }
                                        }
                                    }
                                }
                            } while (event.changes.any { it.pressed })
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                val slideAspect = remember(slide.slideWidthEmu, slide.slideHeightEmu) {
                    val w = slide.slideWidthEmu.coerceAtLeast(1L).toFloat()
                    val h = slide.slideHeightEmu.coerceAtLeast(1L).toFloat()
                    (w / h).coerceIn(0.6f, 2.4f)
                }
                val fittedByWidthH = maxWidth / slideAspect
                val (stageW, stageH) = if (fittedByWidthH <= maxHeight) {
                    maxWidth to fittedByWidthH
                } else {
                    (maxHeight * slideAspect) to maxHeight
                }

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Color.White,
                    shadowElevation = 14.dp,
                    modifier = Modifier
                        .size(width = stageW, height = stageH)
                        .graphicsLayer {
                            scaleX = animatedScale
                            scaleY = animatedScale
                            translationX = animatedOffsetX
                            translationY = animatedOffsetY
                        }
                        .clip(RoundedCornerShape(14.dp))
                ) {
                    PptxSlideCanvas(
                        slide = slide,
                        mediaLoader = mediaLoader,
                        shouldDecodeImages = shouldDecodeImages,
                        isDarkSurfaceFallback = false,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = showHud,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(240)),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                val activeSlide = slides.getOrNull(pagerState.currentPage)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = CircleShape,
                        color = HudPillBg.copy(alpha = 0.9f),
                        border = BorderStroke(1.dp, HudPillBorder),
                        modifier = Modifier.weight(1f, fill = false)
                    ) {
                        Text(
                            text = "Slide ${pagerState.currentPage + 1} · ${activeSlide?.title.orEmpty().ifBlank { deck.formatLabel }}",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = HudInk,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Surface(
                        onClick = exitCleanly,
                        shape = CircleShape,
                        color = HudPillBg.copy(alpha = 0.9f),
                        border = BorderStroke(1.dp, HudPillBorder),
                        modifier = Modifier
                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            .testTag("pptx_slideshow_close_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "Exit slideshow", tint = HudInk, modifier = Modifier.size(18.dp))
                            Text("Exit", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = HudInk)
                        }
                    }
                }

                // Bottom-left Rotate button (48dp+ touch target), positioned clear of bottom-center pill on compact screens
                Surface(
                    onClick = {
                        hudInteractionTick++
                        viewerState.toggleLandscapeFullscreen()
                    },
                    shape = CircleShape,
                    color = if (viewerState.isLandscapeFullscreen) StageCobaltPrimary else HudPillBg.copy(alpha = 0.92f),
                    border = BorderStroke(
                        1.dp,
                        if (viewerState.isLandscapeFullscreen) StageCobaltAccent else HudPillBorder
                    ),
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .navigationBarsPadding()
                        .padding(start = 16.dp, bottom = if (isCompactWidth) 78.dp else 18.dp)
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .testTag("pptx_present_rotate")
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(48.dp)) {
                        Icon(
                            imageVector = Icons.Outlined.ScreenRotation,
                            contentDescription = if (viewerState.isLandscapeFullscreen) {
                                "Exit landscape fullscreen"
                            } else {
                                "Rotate to landscape fullscreen"
                            },
                            tint = HudInk,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                Surface(
                    shape = CircleShape,
                    color = HudPillBg.copy(alpha = 0.92f),
                    border = BorderStroke(1.dp, HudPillBorder),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 18.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)
                    ) {
                        IconButton(
                            onClick = {
                                if (pagerState.currentPage > 0) {
                                    hudInteractionTick++
                                    viewerState.resetAutoAdvanceTimer()
                                    scope.launch { pagerState.animateScrollToPage(pagerState.currentPage - 1) }
                                }
                            },
                            enabled = pagerState.currentPage > 0
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                                contentDescription = "Previous slide",
                                tint = if (pagerState.currentPage > 0) HudInk else HudInk.copy(alpha = 0.35f)
                            )
                        }

                        IconButton(
                            onClick = {
                                hudInteractionTick++
                                viewerState.toggleAutoAdvance()
                            },
                            modifier = Modifier.testTag("pptx_present_autoplay_toggle")
                        ) {
                            Icon(
                                imageVector = if (viewerState.isAutoAdvanceEnabled) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = if (viewerState.isAutoAdvanceEnabled) "Pause auto-advance" else "Start auto-advance",
                                tint = if (viewerState.isAutoAdvanceEnabled) StageCobaltAccent else HudInk
                            )
                        }

                        Box(
                            modifier = Modifier
                                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                .clip(CircleShape)
                                .clickable {
                                    hudInteractionTick++
                                    viewerState.cycleAutoAdvanceMode()
                                }
                                .testTag("pptx_present_autoplay_interval"),
                            contentAlignment = Alignment.Center
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = if (viewerState.isAutoAdvanceEnabled) {
                                    StageCobaltPrimary.copy(alpha = 0.25f)
                                } else {
                                    Color.Transparent
                                },
                                border = BorderStroke(
                                    1.dp,
                                    if (viewerState.isAutoAdvanceEnabled) StageCobaltAccent else HudPillBorder
                                )
                            ) {
                                Text(
                                    text = if (viewerState.isAutoAdvanceEnabled) {
                                        "${viewerState.autoAdvanceSeconds}s"
                                    } else {
                                        "Pause"
                                    },
                                    color = if (viewerState.isAutoAdvanceEnabled) StageCobaltAccent else HudInk,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                                )
                            }
                        }

                        SlideshowProgressDots(
                            totalCount = slides.size,
                            currentIndex = pagerState.currentPage,
                            isAutoAdvancing = viewerState.isAutoAdvanceEnabled,
                            countdownProgress = countdownProgress
                        )

                        Text(
                            text = "${pagerState.currentPage + 1} / ${slides.size}",
                            color = HudInk,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .padding(horizontal = 4.dp)
                                .testTag("pptx_slideshow_counter")
                        )

                        IconButton(
                            onClick = {
                                if (pagerState.currentPage < slides.lastIndex) {
                                    hudInteractionTick++
                                    viewerState.resetAutoAdvanceTimer()
                                    scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
                                }
                            },
                            enabled = pagerState.currentPage < slides.lastIndex
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = "Next slide",
                                tint = if (pagerState.currentPage < slides.lastIndex) HudInk else HudInk.copy(alpha = 0.35f)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SlideshowProgressDots(
    totalCount: Int,
    currentIndex: Int,
    isAutoAdvancing: Boolean,
    countdownProgress: Float
) {
    if (totalCount <= 1) return
    val windowIndices = remember(totalCount, currentIndex) {
        if (totalCount <= 12) (0 until totalCount).toList()
        else {
            val start = (currentIndex - 3).coerceIn(0, (totalCount - 7).coerceAtLeast(0))
            (start until (start + 7).coerceAtMost(totalCount)).toList()
        }
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        modifier = Modifier.padding(horizontal = 4.dp)
    ) {
        windowIndices.forEach { idx ->
            val isCurrent = idx == currentIndex
            val targetWidth = when {
                isCurrent && isAutoAdvancing -> 22.dp
                isCurrent -> 14.dp
                else -> 6.dp
            }
            val dotWidth by animateDpAsState(targetWidth, tween(180), label = "dot_width")
            if (isCurrent && isAutoAdvancing) {
                Box(
                    modifier = Modifier
                        .height(6.dp)
                        .width(dotWidth)
                        .clip(CircleShape)
                        .background(Color(0xFF475569))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(countdownProgress.coerceIn(0.08f, 1f))
                            .clip(CircleShape)
                            .background(StageCobaltAccent)
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .height(6.dp)
                        .width(dotWidth)
                        .clip(CircleShape)
                        .background(if (isCurrent) StageCobaltAccent else Color(0xFF64748B))
                )
            }
        }
    }
}

@Composable
private fun SlideshowEmptyErrorStage(
    message: String,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(StageObsidianBg)
            .padding(24.dp)
            .testTag("pptx_premium_slideshow"),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = HudPillBg,
            border = BorderStroke(1.dp, HudPillBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(Icons.Outlined.ErrorOutline, contentDescription = "Presentation load error", tint = StageCrimsonError, modifier = Modifier.size(34.dp))
                Text("Unable to present slides", color = HudInk, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                Text(message, color = Color(0xFF94A3B8), fontSize = 13.sp, textAlign = TextAlign.Center)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 6.dp)) {
                    OutlinedButton(
                        onClick = onDismiss,
                        border = BorderStroke(1.dp, HudPillBorder),
                        modifier = Modifier.heightIn(min = 48.dp).testTag("pptx_slideshow_close_button")
                    ) { Text("Exit", color = HudInk) }
                    Button(
                        onClick = onRetry,
                        colors = ButtonDefaults.buttonColors(containerColor = StageCobaltPrimary, contentColor = Color.White),
                        modifier = Modifier.heightIn(min = 48.dp).testTag("pptx_slideshow_retry_button")
                    ) { Text("Retry") }
                }
            }
        }
    }
}
