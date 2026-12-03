package com.example.ui.preview.pdf

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.format.PdfRotationPolicy

/**
 * Right-edge draggable page scrubber for multi-page PDFs. Shows `Page X of Y` in a
 * floating bubble while dragging and jumps on release through [onJumpRequest].
 */
@Composable
internal fun PdfPageScrubber(
    currentPage: Int,
    pageCount: Int,
    onJumpRequest: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    val density = LocalDensity.current
    val pageTotal = pageCount.coerceAtLeast(1)
    val fraction = if (isDragging) dragFraction else PdfRotationPolicy.fractionForPage(currentPage, pageTotal)
    val displayPage = if (isDragging) {
        PdfRotationPolicy.pageFromFraction(dragFraction, pageTotal)
    } else {
        currentPage.coerceIn(1, pageTotal)
    }

    BoxWithConstraints(
        modifier = modifier
            .testTag("pdf_page_scrubber")
            .fillMaxHeight()
            .width(220.dp)
            .semantics {
                contentDescription = "PDF page scroller. Page $displayPage of $pageTotal."
            },
        contentAlignment = Alignment.TopEnd
    ) {
        val handleHeight = 52.dp
        val usableHeight = (maxHeight - handleHeight).coerceAtLeast(0.dp)
        val handleY = usableHeight * fraction.coerceIn(0f, 1f)

        AnimatedVisibility(
            visible = isDragging,
            enter = fadeIn(tween(140)) + slideInVertically(tween(140)) { it / 2 },
            exit = fadeOut(tween(140)) + slideOutVertically(tween(140)) { it / 2 },
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset(y = handleY - 6.dp)
                .padding(end = 46.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.inverseSurface.copy(alpha = 0.94f),
                shadowElevation = 8.dp,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "Page $displayPage",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.inverseOnSurface
                    )
                    Text(
                        text = "of $pageTotal",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Normal,
                        color = MaterialTheme.colorScheme.inverseOnSurface.copy(alpha = 0.75f)
                    )
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(topStart = 16.dp, bottomStart = 16.dp),
            color = if (isDragging) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.92f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.50f)),
            shadowElevation = if (isDragging) 6.dp else 2.dp,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset(y = handleY)
                .width(if (isDragging) 36.dp else 28.dp)
                .height(handleHeight)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    repeat(3) {
                        Box(
                            modifier = Modifier
                                .width(if (isDragging) 14.dp else 10.dp)
                                .height(2.dp)
                                .background(
                                    if (isDragging) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                    RoundedCornerShape(1.dp)
                                )
                        )
                    }
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxHeight()
                .width(56.dp)
                .align(Alignment.TopEnd)
                .pointerInput(pageTotal, maxHeight) {
                    detectDragGestures(
                        onDragStart = { offset ->
                            isDragging = true
                            val available = (size.height - with(density) { handleHeight.toPx() }).coerceAtLeast(1f)
                            dragFraction = ((offset.y - with(density) { handleHeight.toPx() / 2f }) / available)
                                .coerceIn(0f, 1f)
                        },
                        onDrag = { change, _ ->
                            change.consume()
                            val available = (size.height - with(density) { handleHeight.toPx() }).coerceAtLeast(1f)
                            dragFraction = ((change.position.y - with(density) { handleHeight.toPx() / 2f }) / available)
                                .coerceIn(0f, 1f)
                        },
                        onDragEnd = {
                            val targetPage = PdfRotationPolicy.pageFromFraction(dragFraction, pageTotal)
                            isDragging = false
                            onJumpRequest(targetPage)
                        },
                        onDragCancel = { isDragging = false }
                    )
                }
        )
    }
}
