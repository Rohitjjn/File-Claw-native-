package com.example.ui.preview.chrome

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.format.PdfRotationPolicy
import kotlinx.coroutines.delay
import kotlin.math.abs

/**
 * Google-Drive-style continuous right-edge fast scroller shared by PDF and DOCX previews.
 *
 * Scrolls the underlying document live in real time during vertical drags and preserves the exact
 * released vertical fraction rather than snapping back to page centers or waiting for release.
 */
@Composable
fun DocumentFastScroller(
    scrollFraction: Float,
    currentPage: Int,
    pageCount: Int,
    onScrubFraction: (Float) -> Unit,
    testTag: String,
    showApproximateTotal: Boolean = false,
    modifier: Modifier = Modifier
) {
    val pageTotal = pageCount.coerceAtLeast(1)
    val safeExternalFraction = if (scrollFraction.isNaN()) 0f else scrollFraction.coerceIn(0f, 1f)
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(safeExternalFraction) }
    var releasedLatchUntilMs by remember { mutableLongStateOf(0L) }
    var isThumbVisible by remember { mutableStateOf(true) }
    var activityNonce by remember { mutableLongStateOf(0L) }
    var lastObservedExternalFraction by remember { mutableFloatStateOf(safeExternalFraction) }
    val density = LocalDensity.current

    // Keep the released thumb pinned at dragFraction briefly so the WebView scroll event can
    // catch up without visibly snapping back and forth.
    val nowMs = System.currentTimeMillis()
    val useDraggedFraction = isDragging || (nowMs < releasedLatchUntilMs && abs(safeExternalFraction - dragFraction) > 0.015f)
    val displayFraction = if (useDraggedFraction) dragFraction else safeExternalFraction
    val displayPage = if (isDragging) {
        PdfRotationPolicy.pageFromFraction(dragFraction, pageTotal)
    } else {
        currentPage.coerceIn(1, pageTotal)
    }

    LaunchedEffect(safeExternalFraction) {
        if (abs(safeExternalFraction - lastObservedExternalFraction) > 0.002f) {
            lastObservedExternalFraction = safeExternalFraction
            activityNonce++
        }
    }

    LaunchedEffect(activityNonce, isDragging) {
        isThumbVisible = true
        if (!isDragging) {
            delay(1700L)
            isThumbVisible = false
        }
    }

    val thumbAlpha by animateFloatAsState(
        targetValue = if (isDragging || isThumbVisible) 1f else 0f,
        animationSpec = tween(durationMillis = 220),
        label = "fast_scroller_alpha"
    )

    BoxWithConstraints(
        modifier = modifier
            .testTag(testTag)
            .fillMaxHeight()
            .width(220.dp)
            .semantics {
                contentDescription = "Document fast scroller. Page $displayPage of $pageTotal."
            },
        contentAlignment = Alignment.TopEnd
    ) {
        val handleHeight = 42.dp
        val handleHeightPx = with(density) { handleHeight.toPx() }
        val usableHeight = (maxHeight - handleHeight).coerceAtLeast(0.dp)
        val handleY = usableHeight * displayFraction.coerceIn(0f, 1f)
        val totalLabel = if (showApproximateTotal) "of ~$pageTotal" else "of $pageTotal"

        AnimatedVisibility(
            visible = isDragging,
            enter = fadeIn(tween(110)) + slideInHorizontally(tween(120)) { it / 3 },
            exit = fadeOut(tween(140)) + slideOutHorizontally(tween(120)) { it / 3 },
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset(y = (handleY - 2.dp).coerceAtLeast(0.dp))
                .padding(end = 44.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.inverseSurface.copy(alpha = 0.94f),
                shadowElevation = 6.dp,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(
                        text = "Page $displayPage",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.inverseOnSurface
                    )
                    Text(
                        text = totalLabel,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Normal,
                        color = MaterialTheme.colorScheme.inverseOnSurface.copy(alpha = 0.78f)
                    )
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(topStart = 21.dp, bottomStart = 21.dp),
            color = if (isDragging) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.surface.copy(alpha = 0.96f)
            },
            border = BorderStroke(
                width = 1.dp,
                color = if (isDragging) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                }
            ),
            shadowElevation = if (isDragging) 6.dp else 3.dp,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset(y = handleY)
                .width(if (isDragging) 34.dp else 26.dp)
                .height(handleHeight)
                .graphicsLayer { alpha = thumbAlpha }
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Filled.UnfoldMore,
                    contentDescription = null,
                    tint = if (isDragging) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                    },
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        // Always keep the 48.dp right-edge drag target responsive even when the capsule faded out.
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .width(48.dp)
                .align(Alignment.TopEnd)
                .pointerInput(pageTotal, maxHeight) {
                    detectVerticalDragGestures(
                        onDragStart = { offset ->
                            isDragging = true
                            activityNonce++
                            val available = (size.height - handleHeightPx).coerceAtLeast(1f)
                            val f = ((offset.y - handleHeightPx / 2f) / available).coerceIn(0f, 1f)
                            dragFraction = f
                            onScrubFraction(f)
                        },
                        onVerticalDrag = { change, _ ->
                            change.consume()
                            val available = (size.height - handleHeightPx).coerceAtLeast(1f)
                            val f = ((change.position.y - handleHeightPx / 2f) / available).coerceIn(0f, 1f)
                            if (abs(f - dragFraction) >= 0.001f) {
                                dragFraction = f
                                onScrubFraction(f)
                            }
                        },
                        onDragEnd = {
                            releasedLatchUntilMs = System.currentTimeMillis() + 300L
                            isDragging = false
                            activityNonce++
                            onScrubFraction(dragFraction)
                        },
                        onDragCancel = {
                            releasedLatchUntilMs = System.currentTimeMillis() + 300L
                            isDragging = false
                            activityNonce++
                        }
                    )
                }
        )
    }
}
