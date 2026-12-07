package com.example.ui.filemanager

import android.content.ClipData
import android.content.ClipDescription
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.Point
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.view.View
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.max
import kotlin.math.min

private const val DRAG_SELECT_HOLD_MS = 260L
private const val CROSS_APP_HOLD_MS = 580L
private const val MAX_CROSS_APP_DRAG_FILES = 40

private fun LazyListState.findItemIndexAt(position: Offset): Int? {
    val visible = layoutInfo.visibleItemsInfo
    if (visible.isEmpty()) return null
    val y = position.y.toInt()
    for (info in visible) {
        if (y >= info.offset && y <= info.offset + info.size) {
            return info.index
        }
    }
    return when {
        y < visible.first().offset -> visible.first().index
        y > visible.last().offset + visible.last().size -> visible.last().index
        else -> null
    }
}

private fun LazyGridState.findItemIndexAt(position: Offset): Int? {
    val visible = layoutInfo.visibleItemsInfo
    if (visible.isEmpty()) return null
    val x = position.x.toInt()
    val y = position.y.toInt()
    for (info in visible) {
        val left = info.offset.x
        val top = info.offset.y
        val right = left + info.size.width
        val bottom = top + info.size.height
        if (x in left..right && y in top..bottom) {
            return info.index
        }
    }
    var bestIndex: Int? = null
    var bestDist = Long.MAX_VALUE
    for (info in visible) {
        val cx = info.offset.x + info.size.width / 2
        val cy = info.offset.y + info.size.height / 2
        val dx = (x - cx).toLong()
        val dy = (y - cy).toLong()
        val dist = dx * dx + dy * dy
        if (dist < bestDist) {
            bestDist = dist
            bestIndex = info.index
        }
    }
    return bestIndex
}

/**
 * Enables two-stage tactile multi-select & cross-app drag on a [LazyColumn]:
 * 1. Short hold (~260ms) selects the anchor item with haptic feedback; sliding the finger
 *    vertically continuously selects the swept range with subtle haptic ticks & edge auto-scroll.
 * 2. Extended stationary hold (~580ms additional) on shareable file(s) enters cross-app drag mode,
 *    calling [View.startDragAndDrop] with [View.DRAG_FLAG_GLOBAL] and [View.DRAG_FLAG_GLOBAL_URI_READ]
 *    and [FileProvider] URIs so selected files can be dropped directly into other apps.
 */
fun Modifier.dragMultiSelectAndCrossAppDrop(
    listState: LazyListState,
    itemCount: Int,
    itemPathAt: (Int) -> String?,
    selectedPaths: Set<String>,
    allowCrossAppDrop: Boolean = true,
    onEnsurePathsSelected: (List<String>) -> Unit,
    onDragBannerChange: (Int?) -> Unit = {}
): Modifier = composed {
    val context = LocalContext.current
    val view = LocalView.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val edgeThresholdPx = with(LocalDensity.current) { 52.dp.toPx() }
    val scrollStepPx = with(LocalDensity.current) { 14.dp.toPx() }

    val currentSelected by rememberUpdatedState(selectedPaths)
    val currentItemPathAt by rememberUpdatedState(itemPathAt)
    val currentEnsureSelected by rememberUpdatedState(onEnsurePathsSelected)
    val currentBannerChange by rememberUpdatedState(onDragBannerChange)

    this.pointerInput(listState, itemCount, allowCrossAppDrop) {
        if (itemCount <= 0) return@pointerInput
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Main)
            val pointerId = down.id
            val startPos = down.position
            val touchSlop = viewConfiguration.touchSlop

            var movedBeforeHold = false
            var liftedBeforeHold = false
            val startTime = System.currentTimeMillis()

            while (System.currentTimeMillis() - startTime < DRAG_SELECT_HOLD_MS) {
                val remaining = DRAG_SELECT_HOLD_MS - (System.currentTimeMillis() - startTime)
                val event = withTimeoutOrNull(max(1L, remaining)) {
                    awaitPointerEvent(PointerEventPass.Initial)
                } ?: break
                val change = event.changes.firstOrNull { it.id == pointerId } ?: event.changes.firstOrNull()
                if (change == null || !change.pressed) {
                    liftedBeforeHold = true
                    break
                }
                if ((change.position - startPos).getDistance() > touchSlop) {
                    movedBeforeHold = true
                    break
                }
            }

            if (liftedBeforeHold || movedBeforeHold) {
                return@awaitEachGesture
            }

            val anchorIndex = listState.findItemIndexAt(startPos) ?: return@awaitEachGesture
            val anchorPath = currentItemPathAt(anchorIndex) ?: return@awaitEachGesture

            runCatching { haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
            currentEnsureSelected(listOf(anchorPath))

            var lastAppliedIndex = anchorIndex
            var lastHapticTime = System.currentTimeMillis()
            var currentPointerPos = startPos
            var enteredSlideSelect = false
            val holdStageStart = System.currentTimeMillis()

            while (true) {
                val elapsedHold = System.currentTimeMillis() - holdStageStart
                if (!enteredSlideSelect && allowCrossAppDrop && elapsedHold >= CROSS_APP_HOLD_MS) {
                    val activeSelection = if (currentSelected.contains(anchorPath)) {
                        currentSelected.toList()
                    } else {
                        (currentSelected + anchorPath).toList()
                    }
                    val shareableFiles = activeSelection.map(::File).filter { it.exists() && it.isFile }
                    if (shareableFiles.isNotEmpty()) {
                        currentBannerChange(shareableFiles.size)
                        runCatching { haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
                        val launched = startCrossAppFileDrag(context, view, shareableFiles)
                        scope.launch {
                            delay(if (launched) 450L else 1200L)
                            currentBannerChange(null)
                        }
                        return@awaitEachGesture
                    }
                }

                val waitMs = if (!enteredSlideSelect && allowCrossAppDrop) {
                    min(32L, max(1L, CROSS_APP_HOLD_MS - elapsedHold))
                } else {
                    28L
                }

                val event = withTimeoutOrNull(waitMs) {
                    awaitPointerEvent(PointerEventPass.Initial)
                }

                if (event != null) {
                    val change = findMatchingChange(event.changes, pointerId)
                    if (change == null || !change.pressed) {
                        change?.consume()
                        break
                    }
                    currentPointerPos = change.position
                    if (!enteredSlideSelect && (currentPointerPos - startPos).getDistance() > touchSlop) {
                        enteredSlideSelect = true
                    }
                    change.consume()
                }

                if (enteredSlideSelect) {
                    val containerHeight = size.height.toFloat()
                    if (currentPointerPos.y < edgeThresholdPx) {
                        listState.dispatchRawDelta(-scrollStepPx)
                    } else if (currentPointerPos.y > containerHeight - edgeThresholdPx) {
                        listState.dispatchRawDelta(scrollStepPx)
                    }

                    val hoveredIndex = listState.findItemIndexAt(currentPointerPos)
                    if (hoveredIndex != null && hoveredIndex != lastAppliedIndex) {
                        val rangeStart = min(anchorIndex, hoveredIndex)
                        val rangeEnd = max(anchorIndex, hoveredIndex)
                        val paths = (rangeStart..rangeEnd).mapNotNull { idx -> currentItemPathAt(idx) }
                        val hasNew = paths.any { !currentSelected.contains(it) }
                        if (paths.isNotEmpty()) {
                            currentEnsureSelected(paths)
                            val now = System.currentTimeMillis()
                            if (hasNew && now - lastHapticTime >= 45L) {
                                lastHapticTime = now
                                runCatching { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
                            }
                        }
                        lastAppliedIndex = hoveredIndex
                    }
                }
            }
            currentBannerChange(null)
        }
    }
}

/**
 * Grid variant of continuous tactile drag-select & extended-hold cross-app drag for [LazyVerticalGrid].
 */
fun Modifier.dragMultiSelectAndCrossAppDrop(
    gridState: LazyGridState,
    itemCount: Int,
    itemPathAt: (Int) -> String?,
    selectedPaths: Set<String>,
    allowCrossAppDrop: Boolean = true,
    onEnsurePathsSelected: (List<String>) -> Unit,
    onDragBannerChange: (Int?) -> Unit = {}
): Modifier = composed {
    val context = LocalContext.current
    val view = LocalView.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val edgeThresholdPx = with(LocalDensity.current) { 52.dp.toPx() }
    val scrollStepPx = with(LocalDensity.current) { 14.dp.toPx() }

    val currentSelected by rememberUpdatedState(selectedPaths)
    val currentItemPathAt by rememberUpdatedState(itemPathAt)
    val currentEnsureSelected by rememberUpdatedState(onEnsurePathsSelected)
    val currentBannerChange by rememberUpdatedState(onDragBannerChange)

    this.pointerInput(gridState, itemCount, allowCrossAppDrop) {
        if (itemCount <= 0) return@pointerInput
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Main)
            val pointerId = down.id
            val startPos = down.position
            val touchSlop = viewConfiguration.touchSlop

            var movedBeforeHold = false
            var liftedBeforeHold = false
            val startTime = System.currentTimeMillis()

            while (System.currentTimeMillis() - startTime < DRAG_SELECT_HOLD_MS) {
                val remaining = DRAG_SELECT_HOLD_MS - (System.currentTimeMillis() - startTime)
                val event = withTimeoutOrNull(max(1L, remaining)) {
                    awaitPointerEvent(PointerEventPass.Initial)
                } ?: break
                val change = event.changes.firstOrNull { it.id == pointerId } ?: event.changes.firstOrNull()
                if (change == null || !change.pressed) {
                    liftedBeforeHold = true
                    break
                }
                if ((change.position - startPos).getDistance() > touchSlop) {
                    movedBeforeHold = true
                    break
                }
            }

            if (liftedBeforeHold || movedBeforeHold) {
                return@awaitEachGesture
            }

            val anchorIndex = gridState.findItemIndexAt(startPos) ?: return@awaitEachGesture
            val anchorPath = currentItemPathAt(anchorIndex) ?: return@awaitEachGesture

            runCatching { haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
            currentEnsureSelected(listOf(anchorPath))

            var lastAppliedIndex = anchorIndex
            var lastHapticTime = System.currentTimeMillis()
            var currentPointerPos = startPos
            var enteredSlideSelect = false
            val holdStageStart = System.currentTimeMillis()

            while (true) {
                val elapsedHold = System.currentTimeMillis() - holdStageStart
                if (!enteredSlideSelect && allowCrossAppDrop && elapsedHold >= CROSS_APP_HOLD_MS) {
                    val activeSelection = if (currentSelected.contains(anchorPath)) {
                        currentSelected.toList()
                    } else {
                        (currentSelected + anchorPath).toList()
                    }
                    val shareableFiles = activeSelection.map(::File).filter { it.exists() && it.isFile }
                    if (shareableFiles.isNotEmpty()) {
                        currentBannerChange(shareableFiles.size)
                        runCatching { haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
                        val launched = startCrossAppFileDrag(context, view, shareableFiles)
                        scope.launch {
                            delay(if (launched) 450L else 1200L)
                            currentBannerChange(null)
                        }
                        return@awaitEachGesture
                    }
                }

                val waitMs = if (!enteredSlideSelect && allowCrossAppDrop) {
                    min(32L, max(1L, CROSS_APP_HOLD_MS - elapsedHold))
                } else {
                    28L
                }

                val event = withTimeoutOrNull(waitMs) {
                    awaitPointerEvent(PointerEventPass.Initial)
                }

                if (event != null) {
                    val change = findMatchingChange(event.changes, pointerId)
                    if (change == null || !change.pressed) {
                        change?.consume()
                        break
                    }
                    currentPointerPos = change.position
                    if (!enteredSlideSelect && (currentPointerPos - startPos).getDistance() > touchSlop) {
                        enteredSlideSelect = true
                    }
                    change.consume()
                }

                if (enteredSlideSelect) {
                    val containerHeight = size.height.toFloat()
                    if (currentPointerPos.y < edgeThresholdPx) {
                        gridState.dispatchRawDelta(-scrollStepPx)
                    } else if (currentPointerPos.y > containerHeight - edgeThresholdPx) {
                        gridState.dispatchRawDelta(scrollStepPx)
                    }

                    val hoveredIndex = gridState.findItemIndexAt(currentPointerPos)
                    if (hoveredIndex != null && hoveredIndex != lastAppliedIndex) {
                        val rangeStart = min(anchorIndex, hoveredIndex)
                        val rangeEnd = max(anchorIndex, hoveredIndex)
                        val paths = (rangeStart..rangeEnd).mapNotNull { idx -> currentItemPathAt(idx) }
                        val hasNew = paths.any { !currentSelected.contains(it) }
                        if (paths.isNotEmpty()) {
                            currentEnsureSelected(paths)
                            val now = System.currentTimeMillis()
                            if (hasNew && now - lastHapticTime >= 45L) {
                                lastHapticTime = now
                                runCatching { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
                            }
                        }
                        lastAppliedIndex = hoveredIndex
                    }
                }
            }
            currentBannerChange(null)
        }
    }
}

private fun findMatchingChange(
    changes: List<PointerInputChange>,
    pointerId: PointerId
): PointerInputChange? = changes.firstOrNull { it.id == pointerId } ?: changes.firstOrNull()

/**
 * Initiates a system cross-app drag-and-drop session containing [FileProvider] content URIs
 * and [View.DRAG_FLAG_GLOBAL] + [View.DRAG_FLAG_GLOBAL_URI_READ] flags (Android 15/16 split-screen /
 * multi-window drop compatible).
 */
fun startCrossAppFileDrag(
    context: Context,
    view: View,
    files: List<File>
): Boolean {
    val validFiles = files.filter { it.exists() && it.isFile }.take(MAX_CROSS_APP_DRAG_FILES)
    if (validFiles.isEmpty()) return false

    val authority = "${context.packageName}.fileprovider"
    val uris = ArrayList<Uri>(validFiles.size)
    for (file in validFiles) {
        val uri = runCatching {
            FileProvider.getUriForFile(context, authority, file)
        }.getOrNull()
        if (uri != null) uris.add(uri)
    }
    if (uris.isEmpty()) return false

    val label = if (validFiles.size == 1) {
        validFiles.first().name
    } else {
        "${validFiles.size} files"
    }

    val clipDescription = ClipDescription(label, arrayOf(ClipDescription.MIMETYPE_TEXT_URILIST, "*/*"))
    val clipData = ClipData(clipDescription, ClipData.Item(uris.first()))
    for (i in 1 until uris.size) {
        clipData.addItem(ClipData.Item(uris[i]))
    }

    val shadowBuilder = FileDragPillShadowBuilder(view, label, validFiles.size)
    val dragFlags = View.DRAG_FLAG_GLOBAL or View.DRAG_FLAG_GLOBAL_URI_READ

    return runCatching {
        view.startDragAndDrop(clipData, shadowBuilder, null, dragFlags)
    }.getOrDefault(false)
}

private class FileDragPillShadowBuilder(
    view: View,
    private val label: String,
    private val count: Int
) : View.DragShadowBuilder(view) {

    private val density = view.resources.displayMetrics.density
    private val displayLabel = if (count > 1) "Drop $count files" else label.take(24)

    private val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = AndroidColor.parseColor("#CC785C")
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
        color = AndroidColor.parseColor("#55FFFFFF")
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = AndroidColor.WHITE
        textSize = 13.5f * density
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    private val widthPx: Int
    private val heightPx: Int

    init {
        val textW = textPaint.measureText(displayLabel)
        widthPx = (textW + 38f * density).toInt().coerceIn((110 * density).toInt(), (240 * density).toInt())
        heightPx = (42f * density).toInt()
    }

    override fun onProvideShadowMetrics(outShadowSize: Point, outShadowTouchPoint: Point) {
        outShadowSize.set(widthPx, heightPx)
        outShadowTouchPoint.set(widthPx / 2, (heightPx * 0.85f).toInt())
    }

    override fun onDrawShadow(canvas: Canvas) {
        val r = RectF(2f * density, 2f * density, widthPx - 2f * density, heightPx - 2f * density)
        val corner = heightPx / 2f
        canvas.drawRoundRect(r, corner, corner, pillPaint)
        canvas.drawRoundRect(r, corner, corner, borderPaint)

        val baseline = r.centerY() - (textPaint.descent() + textPaint.ascent()) / 2f
        val textW = textPaint.measureText(displayLabel)
        val x = ((widthPx - textW) / 2f).coerceAtLeast(14f * density)
        canvas.drawText(displayLabel, x, baseline, textPaint)
    }
}

@Composable
fun CrossAppDragFloatingBanner(
    fileCount: Int?,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = fileCount != null && fileCount > 0,
        enter = fadeIn() + scaleIn(initialScale = 0.92f),
        exit = fadeOut() + scaleOut(targetScale = 0.92f),
        modifier = modifier
    ) {
        val count = fileCount ?: 0
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primary,
            contentColor = Color.White,
            shadowElevation = 8.dp,
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.28f)),
            modifier = Modifier.testTag("fm_cross_app_drag_pill")
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = if (count <= 1) "Drag into another app" else "Dragging $count files to another app",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White
                )
            }
        }
    }
}
