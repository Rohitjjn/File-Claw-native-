package com.example.ui.preview.pptx

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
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
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.format.PresentationSlideExtractor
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
 * 3-second idle HUD fade, left/center/right tap navigation, 2.2x focal double-tap zoom + pan,
 * and `±1` lazy media bitmap decoding.
 */
@Composable
fun PresentationSlideshowOverlay(
    deck: PresentationSlideExtractor.PresentationDeck,
    initialSlide: Int,
    onSlideChanged: (Int) -> Unit,
    onDismiss: () -> Unit,
    mediaLoader: PptxSlideMediaLoader? = null,
    onRetryExtract: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    BackHandler { onDismiss() }

    val slides = deck.slides
    if (slides.isEmpty()) {
        SlideshowEmptyErrorStage(
            message = deck.note ?: "Could not open slides from this presentation.",
            onRetry = onRetryExtract,
            onDismiss = onDismiss,
            modifier = modifier
        )
        return
    }

    val initialIdx = (initialSlide - 1).coerceIn(0, slides.lastIndex)
    val pagerState = rememberPagerState(initialPage = initialIdx) { slides.size }
    val scope = rememberCoroutineScope()

    var showHud by rememberSaveable { mutableStateOf(true) }
    var hudInteractionTick by remember { mutableIntStateOf(0) }
    var activePageZoom by remember { mutableFloatStateOf(1f) }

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
                activePageZoom = 1f
                val slideNumber = slides.getOrNull(page)?.slideNumber ?: (page + 1)
                mediaLoader?.updateFocusSlide(slideNumber)
                onSlideChanged(page + 1)
            }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(StageObsidianBg)
            .testTag("pptx_premium_slideshow")
    ) {
        HorizontalPager(
            state = pagerState,
            userScrollEnabled = activePageZoom <= 1.05f,
            modifier = Modifier.fillMaxSize()
        ) { pageIdx ->
            val slide = slides[pageIdx]
            val isActive = pagerState.currentPage == pageIdx
            val shouldDecodeImages = abs(pageIdx - pagerState.currentPage) <= 1

            var targetScale by remember(pageIdx) { mutableFloatStateOf(1f) }
            var targetOffsetX by remember(pageIdx) { mutableFloatStateOf(0f) }
            var targetOffsetY by remember(pageIdx) { mutableFloatStateOf(0f) }

            LaunchedEffect(pagerState.currentPage) {
                if (pagerState.currentPage != pageIdx && targetScale != 1f) {
                    targetScale = 1f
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
                    .pointerInput(pageIdx, slides.size) {
                        detectTapGestures(
                            onDoubleTap = { tap ->
                                if (targetScale > 1.05f) {
                                    targetScale = 1f
                                    targetOffsetX = 0f
                                    targetOffsetY = 0f
                                } else {
                                    val newScale = 2.2f
                                    val centerX = size.width / 2f
                                    val centerY = size.height / 2f
                                    val maxPanX = (size.width * (newScale - 1f)) / 2f
                                    val maxPanY = (size.height * (newScale - 1f)) / 2f
                                    targetScale = newScale
                                    targetOffsetX = ((centerX - tap.x) * (newScale - 1f)).coerceIn(-maxPanX, maxPanX)
                                    targetOffsetY = ((centerY - tap.y) * (newScale - 1f)).coerceIn(-maxPanY, maxPanY)
                                }
                                hudInteractionTick++
                            },
                            onTap = { tap ->
                                if (targetScale > 1.05f) {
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
                    .then(
                        if (targetScale > 1.05f) {
                            Modifier.pointerInput(pageIdx, targetScale) {
                                detectDragGestures { change, dragAmount ->
                                    change.consume()
                                    val maxPanX = (size.width * (targetScale - 1f)) / 2f
                                    val maxPanY = (size.height * (targetScale - 1f)) / 2f
                                    targetOffsetX = (targetOffsetX + dragAmount.x).coerceIn(-maxPanX, maxPanX)
                                    targetOffsetY = (targetOffsetY + dragAmount.y).coerceIn(-maxPanY, maxPanY)
                                }
                            }
                        } else {
                            Modifier
                        }
                    ),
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
                        onClick = onDismiss,
                        shape = CircleShape,
                        color = HudPillBg.copy(alpha = 0.9f),
                        border = BorderStroke(1.dp, HudPillBorder),
                        modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp).testTag("pptx_slideshow_close_button")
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

                Surface(
                    shape = CircleShape,
                    color = HudPillBg.copy(alpha = 0.92f),
                    border = BorderStroke(1.dp, HudPillBorder),
                    modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 18.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        IconButton(
                            onClick = {
                                if (pagerState.currentPage > 0) {
                                    hudInteractionTick++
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
                        SlideshowProgressDots(totalCount = slides.size, currentIndex = pagerState.currentPage)
                        Text(
                            text = "${pagerState.currentPage + 1} / ${slides.size}",
                            color = HudInk,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 6.dp).testTag("pptx_slideshow_counter")
                        )
                        IconButton(
                            onClick = {
                                if (pagerState.currentPage < slides.lastIndex) {
                                    hudInteractionTick++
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
private fun SlideshowProgressDots(totalCount: Int, currentIndex: Int) {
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
            val dotWidth by animateDpAsState(if (idx == currentIndex) 14.dp else 6.dp, tween(180), label = "dot_width")
            Box(
                modifier = Modifier
                    .height(6.dp)
                    .width(dotWidth)
                    .clip(CircleShape)
                    .background(if (idx == currentIndex) StageCobaltAccent else Color(0xFF64748B))
            )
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
        modifier = modifier.fillMaxSize().background(StageObsidianBg).padding(24.dp).testTag("pptx_premium_slideshow"),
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
