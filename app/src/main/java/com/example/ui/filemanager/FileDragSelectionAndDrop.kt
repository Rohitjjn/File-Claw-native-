package com.example.ui.filemanager

import android.content.ClipData
import android.content.ClipDescription
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Point
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.view.View
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.draganddrop.dragAndDropTarget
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.mimeTypes
import androidx.compose.ui.draganddrop.toAndroidDragEvent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import android.graphics.drawable.BitmapDrawable
import androidx.compose.ui.composed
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
import coil.Coil
import coil.request.ImageRequest
import coil.request.SuccessResult
import coil.request.videoFrameMillis
import com.example.core.security.PathGuard
import com.example.core.security.PathMutationOp
import com.example.data.filemanager.TrashVaultPolicy
import com.example.domain.filemanager.StoragePermissionManager
import com.example.ui.component.MediaThumbKind
import com.example.ui.component.MediaThumbnailClassifier
import com.example.utils.ApkIconModel
import com.example.utils.AudioAlbumArtModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import kotlin.math.max
import kotlin.math.min

private const val DRAG_SELECT_HOLD_MS = 260L
private const val CROSS_APP_HOLD_MS = 580L
private const val MAX_CROSS_APP_DRAG_FILES = 40
private const val DRAG_THUMB_MAX_PX = 192

/**
 * Pure range-selection helper supporting reversal while preserving items selected before the gesture.
 */
object DragSelectionRangeHelper {
    fun computeSelectionForRange(
        preGestureSelection: Set<String>,
        anchorIndex: Int,
        hoveredIndex: Int,
        itemPathAt: (Int) -> String?
    ): Set<String> {
        val rangeStart = min(anchorIndex, hoveredIndex)
        val rangeEnd = max(anchorIndex, hoveredIndex)
        if (rangeStart < 0 || rangeEnd < rangeStart) return preGestureSelection
        val rangePaths = HashSet<String>(rangeEnd - rangeStart + 1)
        for (idx in rangeStart..rangeEnd) {
            itemPathAt(idx)?.let { rangePaths.add(it) }
        }
        return preGestureSelection + rangePaths
    }
}

enum class DragPreviewKind {
    IMAGE,
    VIDEO,
    AUDIO,
    APK,
    FOLDER,
    DOCUMENT,
    MULTI_STACK
}

data class DragPreviewSpec(
    val kind: DragPreviewKind,
    val primaryLabel: String,
    val badgeText: String,
    val itemCount: Int,
    val previewFile: File?
)

object DragPreviewClassifier {
    fun classify(files: List<File>): DragPreviewSpec {
        if (files.isEmpty()) {
            return DragPreviewSpec(
                kind = DragPreviewKind.DOCUMENT,
                primaryLabel = "0 items",
                badgeText = "FILE",
                itemCount = 0,
                previewFile = null
            )
        }
        if (files.size > 1) {
            val leadMedia = files.firstOrNull {
                !it.isDirectory && MediaThumbnailClassifier.classify(it.extension) != MediaThumbKind.NONE
            } ?: files.firstOrNull()
            return DragPreviewSpec(
                kind = DragPreviewKind.MULTI_STACK,
                primaryLabel = "${files.size} items",
                badgeText = "${files.size}",
                itemCount = files.size,
                previewFile = leadMedia
            )
        }
        val single = files.first()
        if (single.isDirectory) {
            return DragPreviewSpec(
                kind = DragPreviewKind.FOLDER,
                primaryLabel = single.name,
                badgeText = "DIR",
                itemCount = 1,
                previewFile = single
            )
        }
        val thumbKind = MediaThumbnailClassifier.classify(single.extension)
        val kind = when (thumbKind) {
            MediaThumbKind.IMAGE -> DragPreviewKind.IMAGE
            MediaThumbKind.VIDEO -> DragPreviewKind.VIDEO
            MediaThumbKind.AUDIO -> DragPreviewKind.AUDIO
            MediaThumbKind.APK -> DragPreviewKind.APK
            MediaThumbKind.NONE -> DragPreviewKind.DOCUMENT
        }
        val badge = single.extension.uppercase().take(4).ifBlank { "FILE" }
        return DragPreviewSpec(
            kind = kind,
            primaryLabel = single.name,
            badgeText = badge,
            itemCount = 1,
            previewFile = single
        )
    }
}

data class InternalFileDragPayload(
    val sourcePaths: List<String>,
    val hasDirectories: Boolean
)

data class FolderDropEligibility(
    val allowed: Boolean,
    val reason: String? = null,
    val movablePaths: List<String> = emptyList()
)

object InternalFolderDropPolicy {
    const val INTERNAL_DRAG_MIME = "application/x-fileclaw-internal-drag"

    fun filterCrossAppShareableFiles(
        files: List<File>,
        allowCrossAppDrop: Boolean,
        maxCount: Int = MAX_CROSS_APP_DRAG_FILES
    ): List<File> {
        if (!allowCrossAppDrop) return emptyList()
        return files.asSequence()
            .filter { it.exists() && it.isFile }
            .take(maxCount)
            .toList()
    }

    fun evaluate(
        sourcePaths: List<String>,
        destinationDir: File,
        isSafDirectory: Boolean = false,
        canWriteDestination: Boolean = destinationDir.exists() && destinationDir.isDirectory && destinationDir.canWrite(),
        sdkInt: Int = android.os.Build.VERSION.SDK_INT
    ): FolderDropEligibility {
        if (sourcePaths.isEmpty()) {
            return FolderDropEligibility(allowed = false, reason = "Nothing to move")
        }
        if (isSafDirectory) {
            return FolderDropEligibility(allowed = false, reason = "Cannot drop into SAF-restricted folder")
        }
        val destPath = destinationDir.absolutePath
        if (TrashVaultPolicy.isTrashPath(destPath)) {
            return FolderDropEligibility(allowed = false, reason = "Use Delete to move items to Trash")
        }
        if (StoragePermissionManager.isScopedRestrictedDirectoryPath(destPath, sdkInt)) {
            return FolderDropEligibility(allowed = false, reason = "System folders are protected")
        }
        val destGuardVerdict = PathGuard.evaluateMutationTarget(destinationDir, PathMutationOp.DROP_DEST)
        if (!destGuardVerdict.allowed) {
            return FolderDropEligibility(
                allowed = false,
                reason = "System folders are protected"
            )
        }
        if (!canWriteDestination) {
            return FolderDropEligibility(allowed = false, reason = "Destination folder is read-only")
        }

        val destCanonical = runCatching { destinationDir.canonicalPath }.getOrElse { destinationDir.absolutePath }
        val movable = ArrayList<String>(sourcePaths.size)
        for (rawSrc in sourcePaths) {
            val src = File(rawSrc)
            if (PathGuard.isProtectedFolder(src)) {
                return FolderDropEligibility(
                    allowed = false,
                    reason = "System folders are protected"
                )
            }
            val srcVerdict = PathGuard.evaluateMutationTarget(src, PathMutationOp.MOVE_SOURCE)
            if (!srcVerdict.allowed) {
                return FolderDropEligibility(
                    allowed = false,
                    reason = "System folders are protected"
                )
            }
            if (PathGuard.isInside(root = src, candidate = destinationDir)) {
                val msg = if (src.isDirectory) {
                    "Cannot move a folder into itself or its subfolder"
                } else {
                    "Invalid destination folder"
                }
                return FolderDropEligibility(allowed = false, reason = msg)
            }
            val parentCanonical = src.parentFile?.let { p ->
                runCatching { p.canonicalPath }.getOrElse { p.absolutePath }
            }
            if (parentCanonical != null && parentCanonical == destCanonical) {
                continue
            }
            movable.add(rawSrc)
        }

        if (movable.isEmpty()) {
            return FolderDropEligibility(allowed = false, reason = "Already in ${destinationDir.name}")
        }
        return FolderDropEligibility(allowed = true, movablePaths = movable)
    }
}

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
 * Enables two-stage tactile multi-select (with reversal & pre-gesture preservation) and
 * visual internal + cross-app drag-and-drop on a [LazyColumn].
 */
fun Modifier.dragMultiSelectAndCrossAppDrop(
    listState: LazyListState,
    itemCount: Int,
    itemPathAt: (Int) -> String?,
    selectedPaths: Set<String>,
    allowCrossAppDrop: Boolean = true,
    onEnsurePathsSelected: (List<String>) -> Unit,
    onSelectionChanged: ((Set<String>) -> Unit)? = null,
    onDragBannerChange: (Int?) -> Unit = {}
): Modifier = composed {
    val context = LocalContext.current
    val view = LocalView.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val edgeThresholdPx = with(LocalDensity.current) { 52.dp.toPx() }
    val scrollStepPx = with(LocalDensity.current) { 14.dp.toPx() }

    val currentItemCount by rememberUpdatedState(itemCount)
    val currentSelected by rememberUpdatedState(selectedPaths)
    val currentItemPathAt by rememberUpdatedState(itemPathAt)
    val currentEnsureSelected by rememberUpdatedState(onEnsurePathsSelected)
    val currentSelectionChanged by rememberUpdatedState(onSelectionChanged)
    val currentBannerChange by rememberUpdatedState(onDragBannerChange)

    this.pointerInput(listState, allowCrossAppDrop) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Main)
            if (currentItemCount <= 0) return@awaitEachGesture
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
            val preGestureSelection = currentSelected

            val applySelection: (Set<String>, List<String>) -> Unit = { nextSet, fallbackPaths ->
                val handler = currentSelectionChanged
                if (handler != null) {
                    handler(nextSet)
                } else {
                    currentEnsureSelected(fallbackPaths)
                }
            }

            runCatching { haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
            applySelection(preGestureSelection + anchorPath, listOf(anchorPath))

            val dragPreviewCandidates = (preGestureSelection + anchorPath).map(::File)
            val dragSpec = DragPreviewClassifier.classify(dragPreviewCandidates)
            val prefetchThumbJob = scope.async(Dispatchers.IO) {
                fetchBoundedDragThumbnail(context, dragSpec)
            }

            var lastAppliedIndex = anchorIndex
            var lastAppliedSet = preGestureSelection + anchorPath
            var lastHapticTime = System.currentTimeMillis()
            var currentPointerPos = startPos
            var enteredSlideSelect = false
            var committed = false
            val holdStageStart = System.currentTimeMillis()

            try {
                while (true) {
                    val elapsedHold = System.currentTimeMillis() - holdStageStart
                    if (!enteredSlideSelect && elapsedHold >= CROSS_APP_HOLD_MS) {
                        val activeFiles = (preGestureSelection + anchorPath).map(::File)
                        if (activeFiles.isNotEmpty()) {
                            val shareableCount = InternalFolderDropPolicy
                                .filterCrossAppShareableFiles(activeFiles, allowCrossAppDrop)
                                .size
                            if (shareableCount > 0) {
                                currentBannerChange(shareableCount)
                            }
                            runCatching { haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
                            committed = true
                            scope.launch {
                                val thumbBitmap = kotlinx.coroutines.withTimeoutOrNull(140L) {
                                    prefetchThumbJob.await()
                                }
                                val launched = startUnifiedFileDrag(
                                    context = context,
                                    view = view,
                                    files = activeFiles,
                                    allowCrossAppDrop = allowCrossAppDrop,
                                    previewBitmap = thumbBitmap
                                )
                                if (shareableCount > 0) {
                                    delay(if (launched) 450L else 1200L)
                                    currentBannerChange(null)
                                }
                            }
                            return@awaitEachGesture
                        }
                    }

                    val waitMs = if (!enteredSlideSelect) {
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
                            if (change != null && change.isConsumed && !enteredSlideSelect) {
                                currentSelectionChanged?.invoke(preGestureSelection)
                            } else {
                                change?.consume()
                                committed = true
                            }
                            break
                        }
                        currentPointerPos = change.position
                        if (!enteredSlideSelect && (currentPointerPos - startPos).getDistance() > touchSlop) {
                            enteredSlideSelect = true
                            prefetchThumbJob.cancel()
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
                            val updatedSet = DragSelectionRangeHelper.computeSelectionForRange(
                                preGestureSelection = preGestureSelection,
                                anchorIndex = anchorIndex,
                                hoveredIndex = hoveredIndex,
                                itemPathAt = currentItemPathAt
                            )
                            if (updatedSet != lastAppliedSet) {
                                val rangeStart = min(anchorIndex, hoveredIndex)
                                val rangeEnd = max(anchorIndex, hoveredIndex)
                                val rangePaths = (rangeStart..rangeEnd).mapNotNull { currentItemPathAt(it) }
                                applySelection(updatedSet, rangePaths)
                                lastAppliedSet = updatedSet
                                val now = System.currentTimeMillis()
                                if (now - lastHapticTime >= 45L) {
                                    lastHapticTime = now
                                    runCatching { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
                                }
                            }
                            lastAppliedIndex = hoveredIndex
                        }
                    }
                }
            } catch (ce: CancellationException) {
                if (!committed) {
                    currentSelectionChanged?.invoke(preGestureSelection)
                    prefetchThumbJob.cancel()
                    currentBannerChange(null)
                }
                throw ce
            } finally {
                if (!committed) {
                    prefetchThumbJob.cancel()
                }
            }
            if (!committed) {
                currentBannerChange(null)
            }
        }
    }
}

/**
 * Grid variant of continuous tactile drag-select (with reversal & pre-gesture preservation) and
 * visual internal + cross-app drag-and-drop for [LazyVerticalGrid].
 */
fun Modifier.dragMultiSelectAndCrossAppDrop(
    gridState: LazyGridState,
    itemCount: Int,
    itemPathAt: (Int) -> String?,
    selectedPaths: Set<String>,
    allowCrossAppDrop: Boolean = true,
    onEnsurePathsSelected: (List<String>) -> Unit,
    onSelectionChanged: ((Set<String>) -> Unit)? = null,
    onDragBannerChange: (Int?) -> Unit = {}
): Modifier = composed {
    val context = LocalContext.current
    val view = LocalView.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val edgeThresholdPx = with(LocalDensity.current) { 52.dp.toPx() }
    val scrollStepPx = with(LocalDensity.current) { 14.dp.toPx() }

    val currentItemCount by rememberUpdatedState(itemCount)
    val currentSelected by rememberUpdatedState(selectedPaths)
    val currentItemPathAt by rememberUpdatedState(itemPathAt)
    val currentEnsureSelected by rememberUpdatedState(onEnsurePathsSelected)
    val currentSelectionChanged by rememberUpdatedState(onSelectionChanged)
    val currentBannerChange by rememberUpdatedState(onDragBannerChange)

    this.pointerInput(gridState, allowCrossAppDrop) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Main)
            if (currentItemCount <= 0) return@awaitEachGesture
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
            val preGestureSelection = currentSelected

            val applySelection: (Set<String>, List<String>) -> Unit = { nextSet, fallbackPaths ->
                val handler = currentSelectionChanged
                if (handler != null) {
                    handler(nextSet)
                } else {
                    currentEnsureSelected(fallbackPaths)
                }
            }

            runCatching { haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
            applySelection(preGestureSelection + anchorPath, listOf(anchorPath))

            val dragPreviewCandidates = (preGestureSelection + anchorPath).map(::File)
            val dragSpec = DragPreviewClassifier.classify(dragPreviewCandidates)
            val prefetchThumbJob = scope.async(Dispatchers.IO) {
                fetchBoundedDragThumbnail(context, dragSpec)
            }

            var lastAppliedIndex = anchorIndex
            var lastAppliedSet = preGestureSelection + anchorPath
            var lastHapticTime = System.currentTimeMillis()
            var currentPointerPos = startPos
            var enteredSlideSelect = false
            var committed = false
            val holdStageStart = System.currentTimeMillis()

            try {
                while (true) {
                    val elapsedHold = System.currentTimeMillis() - holdStageStart
                    if (!enteredSlideSelect && elapsedHold >= CROSS_APP_HOLD_MS) {
                        val activeFiles = (preGestureSelection + anchorPath).map(::File)
                        if (activeFiles.isNotEmpty()) {
                            val shareableCount = InternalFolderDropPolicy
                                .filterCrossAppShareableFiles(activeFiles, allowCrossAppDrop)
                                .size
                            if (shareableCount > 0) {
                                currentBannerChange(shareableCount)
                            }
                            runCatching { haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
                            committed = true
                            scope.launch {
                                val thumbBitmap = kotlinx.coroutines.withTimeoutOrNull(140L) {
                                    prefetchThumbJob.await()
                                }
                                val launched = startUnifiedFileDrag(
                                    context = context,
                                    view = view,
                                    files = activeFiles,
                                    allowCrossAppDrop = allowCrossAppDrop,
                                    previewBitmap = thumbBitmap
                                )
                                if (shareableCount > 0) {
                                    delay(if (launched) 450L else 1200L)
                                    currentBannerChange(null)
                                }
                            }
                            return@awaitEachGesture
                        }
                    }

                    val waitMs = if (!enteredSlideSelect) {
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
                            if (change != null && change.isConsumed && !enteredSlideSelect) {
                                currentSelectionChanged?.invoke(preGestureSelection)
                            } else {
                                change?.consume()
                                committed = true
                            }
                            break
                        }
                        currentPointerPos = change.position
                        if (!enteredSlideSelect && (currentPointerPos - startPos).getDistance() > touchSlop) {
                            enteredSlideSelect = true
                            prefetchThumbJob.cancel()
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
                            val updatedSet = DragSelectionRangeHelper.computeSelectionForRange(
                                preGestureSelection = preGestureSelection,
                                anchorIndex = anchorIndex,
                                hoveredIndex = hoveredIndex,
                                itemPathAt = currentItemPathAt
                            )
                            if (updatedSet != lastAppliedSet) {
                                val rangeStart = min(anchorIndex, hoveredIndex)
                                val rangeEnd = max(anchorIndex, hoveredIndex)
                                val rangePaths = (rangeStart..rangeEnd).mapNotNull { currentItemPathAt(it) }
                                applySelection(updatedSet, rangePaths)
                                lastAppliedSet = updatedSet
                                val now = System.currentTimeMillis()
                                if (now - lastHapticTime >= 45L) {
                                    lastHapticTime = now
                                    runCatching { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
                                }
                            }
                            lastAppliedIndex = hoveredIndex
                        }
                    }
                }
            } catch (ce: CancellationException) {
                if (!committed) {
                    currentSelectionChanged?.invoke(preGestureSelection)
                    prefetchThumbJob.cancel()
                    currentBannerChange(null)
                }
                throw ce
            } finally {
                if (!committed) {
                    prefetchThumbJob.cancel()
                }
            }
            if (!committed) {
                currentBannerChange(null)
            }
        }
    }
}

/**
 * Attaches a Compose drag-and-drop target to a folder card, row, or ancestor breadcrumb chip
 * so dragged files/folders can be moved directly into [destinationDir].
 */
@OptIn(ExperimentalFoundationApi::class)
fun Modifier.folderDropTarget(
    destinationDir: File,
    enabled: Boolean = true,
    isSafDirectory: Boolean = false,
    onDropHighlightChange: (Boolean) -> Unit = {},
    onDropRejected: (String) -> Unit = {},
    onDropFiles: (sources: List<File>, destinationDir: File) -> Unit
): Modifier = composed {
    if (!enabled) return@composed this

    val currentDest by rememberUpdatedState(destinationDir)
    val currentSaf by rememberUpdatedState(isSafDirectory)
    val currentHighlight by rememberUpdatedState(onDropHighlightChange)
    val currentReject by rememberUpdatedState(onDropRejected)
    val currentDrop by rememberUpdatedState(onDropFiles)

    val callback = remember(currentDest.absolutePath) {
        object : DragAndDropTarget {
            private fun extractPayload(event: DragAndDropEvent): InternalFileDragPayload? {
                return event.toAndroidDragEvent().localState as? InternalFileDragPayload
            }

            override fun onEntered(event: DragAndDropEvent) {
                val payload = extractPayload(event) ?: return
                val eligibility = InternalFolderDropPolicy.evaluate(
                    sourcePaths = payload.sourcePaths,
                    destinationDir = currentDest,
                    isSafDirectory = currentSaf
                )
                currentHighlight(eligibility.allowed)
            }

            override fun onExited(event: DragAndDropEvent) {
                currentHighlight(false)
            }

            override fun onEnded(event: DragAndDropEvent) {
                currentHighlight(false)
            }

            override fun onDrop(event: DragAndDropEvent): Boolean {
                currentHighlight(false)
                val payload = extractPayload(event) ?: return false
                val eligibility = InternalFolderDropPolicy.evaluate(
                    sourcePaths = payload.sourcePaths,
                    destinationDir = currentDest,
                    isSafDirectory = currentSaf
                )
                if (!eligibility.allowed) {
                    currentReject(eligibility.reason ?: "Cannot drop here")
                    return false
                }
                currentDrop(eligibility.movablePaths.map(::File), currentDest)
                return true
            }
        }
    }

    this.dragAndDropTarget(
        shouldStartDragAndDrop = { event ->
            val mimes = event.mimeTypes()
            mimes.contains(InternalFolderDropPolicy.INTERNAL_DRAG_MIME) ||
                event.toAndroidDragEvent().localState is InternalFileDragPayload
        },
        target = callback
    )
}

private fun findMatchingChange(
    changes: List<PointerInputChange>,
    pointerId: PointerId
): PointerInputChange? = changes.firstOrNull { it.id == pointerId } ?: changes.firstOrNull()

private suspend fun fetchBoundedDragThumbnail(
    context: Context,
    spec: DragPreviewSpec
): Bitmap? {
    val file = spec.previewFile ?: return null
    if (file.isDirectory) return null
    val thumbKind = MediaThumbnailClassifier.classify(file.extension)
    if (thumbKind == MediaThumbKind.NONE) return null

    val modelData: Any = when (thumbKind) {
        MediaThumbKind.IMAGE, MediaThumbKind.VIDEO -> file
        MediaThumbKind.AUDIO -> AudioAlbumArtModel(
            path = file.absolutePath,
            contentUri = null,
            lastModifiedMs = file.lastModified()
        )
        MediaThumbKind.APK -> ApkIconModel(
            path = file.absolutePath,
            lastModifiedMs = file.lastModified()
        )
        MediaThumbKind.NONE -> return null
    }

    val request = ImageRequest.Builder(context)
        .data(modelData)
        .size(DRAG_THUMB_MAX_PX)
        .allowHardware(false)
        .apply {
            if (thumbKind == MediaThumbKind.VIDEO) {
                videoFrameMillis(1_000L)
            }
        }
        .build()

    val result = runCatching { Coil.imageLoader(context).execute(request) }.getOrNull()
    val drawable = (result as? SuccessResult)?.drawable as? BitmapDrawable
    return drawable?.bitmap
}

/**
 * Initiates a drag-and-drop session carrying:
 * - [InternalFileDragPayload] in `localState` for in-app folder drop targets, and
 * - [FileProvider] content URIs + [View.DRAG_FLAG_GLOBAL] + [View.DRAG_FLAG_GLOBAL_URI_READ]
 *   ONLY for regular shareable files when [allowCrossAppDrop] is enabled (never exposing directories).
 */
fun startUnifiedFileDrag(
    context: Context,
    view: View,
    files: List<File>,
    allowCrossAppDrop: Boolean = true,
    previewBitmap: Bitmap? = null
): Boolean {
    if (files.isEmpty()) return false
    val existing = files.filter { it.exists() }
    if (existing.isEmpty()) return false

    val shareableFiles = InternalFolderDropPolicy.filterCrossAppShareableFiles(
        files = existing,
        allowCrossAppDrop = allowCrossAppDrop
    )
    val payload = InternalFileDragPayload(
        sourcePaths = existing.map { it.absolutePath },
        hasDirectories = existing.any { it.isDirectory }
    )

    val label = if (existing.size == 1) existing.first().name else "${existing.size} items"
    val authority = "${context.packageName}.fileprovider"

    val uris = ArrayList<Uri>(shareableFiles.size)
    for (file in shareableFiles) {
        val uri = runCatching {
            FileProvider.getUriForFile(context, authority, file)
        }.getOrNull()
        if (uri != null) uris.add(uri)
    }

    val clipData: ClipData
    val dragFlags: Int
    if (uris.isNotEmpty()) {
        val clipDesc = ClipDescription(
            label,
            arrayOf(ClipDescription.MIMETYPE_TEXT_URILIST, "*/*", InternalFolderDropPolicy.INTERNAL_DRAG_MIME)
        )
        clipData = ClipData(clipDesc, ClipData.Item(uris.first()))
        for (i in 1 until uris.size) {
            clipData.addItem(ClipData.Item(uris[i]))
        }
        dragFlags = View.DRAG_FLAG_GLOBAL or View.DRAG_FLAG_GLOBAL_URI_READ
    } else {
        val clipDesc = ClipDescription(label, arrayOf(InternalFolderDropPolicy.INTERNAL_DRAG_MIME))
        clipData = ClipData(clipDesc, ClipData.Item(label))
        dragFlags = 0
    }

    val spec = DragPreviewClassifier.classify(existing)
    val shadowBuilder = VisualFileDragShadowBuilder(view, spec, previewBitmap)

    return runCatching {
        view.startDragAndDrop(clipData, shadowBuilder, payload, dragFlags)
    }.getOrDefault(false)
}

/**
 * Legacy entry-point retained for backwards compatibility.
 */
fun startCrossAppFileDrag(
    context: Context,
    view: View,
    files: List<File>
): Boolean = startUnifiedFileDrag(
    context = context,
    view = view,
    files = files,
    allowCrossAppDrop = true,
    previewBitmap = null
)

private class VisualFileDragShadowBuilder(
    view: View,
    private val spec: DragPreviewSpec,
    private val previewBitmap: Bitmap?
) : View.DragShadowBuilder(view) {

    private val density = view.resources.displayMetrics.density
    private val cardSizePx = (78f * density).toInt()
    private val badgeExtraPx = if (spec.itemCount > 1) (12f * density).toInt() else 0
    private val shadowPadPx = (8f * density).toInt()
    private val stackOffsetPx = if (spec.itemCount > 1) (8f * density).toInt() else 0
    private val widthPx = cardSizePx + shadowPadPx * 2 + stackOffsetPx + badgeExtraPx
    private val heightPx = cardSizePx + shadowPadPx * 2 + stackOffsetPx + badgeExtraPx

    private val backCardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = AndroidColor.parseColor("#E6DDD2")
    }
    private val backCardStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.2f * density
        color = AndroidColor.parseColor("#B8AA9B")
    }
    private val cardBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = AndroidColor.parseColor("#FFFDF9")
    }
    private val cardStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.8f * density
        color = AndroidColor.parseColor("#CC785C")
    }
    private val folderTabPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = AndroidColor.parseColor("#CC785C")
    }
    private val folderBodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = AndroidColor.parseColor("#DA8A6E")
    }
    private val extPillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = resolveExtensionColor(spec.badgeText)
    }
    private val badgeCirclePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = AndroidColor.parseColor("#CC785C")
    }
    private val badgeStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.8f * density
        color = AndroidColor.WHITE
    }
    private val extTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = AndroidColor.WHITE
        textSize = 11.5f * density
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val fileLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = AndroidColor.parseColor("#2B2623")
        textSize = 10f * density
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val countTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = AndroidColor.WHITE
        textSize = 11.5f * density
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val videoBadgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = AndroidColor.parseColor("#AA000000")
    }
    private val playPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = AndroidColor.WHITE
    }

    override fun onProvideShadowMetrics(outShadowSize: Point, outShadowTouchPoint: Point) {
        outShadowSize.set(widthPx, heightPx)
        outShadowTouchPoint.set(widthPx / 2, (heightPx * 0.78f).toInt())
    }

    override fun onDrawShadow(canvas: Canvas) {
        val corner = 14f * density
        val left = shadowPadPx.toFloat()
        val top = shadowPadPx.toFloat() + badgeExtraPx * 0.5f

        if (spec.itemCount > 1) {
            val back2 = RectF(
                left + stackOffsetPx,
                top + stackOffsetPx,
                left + cardSizePx + stackOffsetPx,
                top + cardSizePx + stackOffsetPx
            )
            canvas.drawRoundRect(back2, corner, corner, backCardPaint)
            canvas.drawRoundRect(back2, corner, corner, backCardStroke)

            val back1 = RectF(
                left + stackOffsetPx * 0.5f,
                top + stackOffsetPx * 0.5f,
                left + cardSizePx + stackOffsetPx * 0.5f,
                top + cardSizePx + stackOffsetPx * 0.5f
            )
            canvas.drawRoundRect(back1, corner, corner, backCardPaint)
            canvas.drawRoundRect(back1, corner, corner, backCardStroke)
        }

        val front = RectF(left, top, left + cardSizePx, top + cardSizePx)
        canvas.drawRoundRect(front, corner, corner, cardBgPaint)

        val bmp = previewBitmap?.takeIf { !it.isRecycled && it.width > 0 && it.height > 0 }
        when {
            bmp != null -> {
                val inset = 3f * density
                val imgRect = RectF(
                    front.left + inset,
                    front.top + inset,
                    front.right - inset,
                    front.bottom - inset
                )
                val shader = BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                val scale = max(imgRect.width() / bmp.width, imgRect.height() / bmp.height)
                val dx = imgRect.left + (imgRect.width() - bmp.width * scale) / 2f
                val dy = imgRect.top + (imgRect.height() - bmp.height * scale) / 2f
                val matrix = Matrix().apply {
                    setScale(scale, scale)
                    postTranslate(dx, dy)
                }
                shader.setLocalMatrix(matrix)
                val imgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.shader = shader }
                canvas.drawRoundRect(imgRect, corner - inset, corner - inset, imgPaint)

                if (spec.kind == DragPreviewKind.VIDEO) {
                    val r = 12f * density
                    canvas.drawCircle(front.centerX(), front.centerY(), r, videoBadgePaint)
                    val tri = Path().apply {
                        val s = 5.2f * density
                        moveTo(front.centerX() - s * 0.45f, front.centerY() - s * 0.75f)
                        lineTo(front.centerX() + s * 0.85f, front.centerY())
                        lineTo(front.centerX() - s * 0.45f, front.centerY() + s * 0.75f)
                        close()
                    }
                    canvas.drawPath(tri, playPaint)
                }
            }

            spec.kind == DragPreviewKind.FOLDER -> {
                val fw = cardSizePx * 0.58f
                val fh = cardSizePx * 0.42f
                val fx = front.centerX() - fw / 2f
                val fy = front.centerY() - fh / 2f - 4f * density
                val tabRect = RectF(fx, fy - 6f * density, fx + fw * 0.46f, fy + 6f * density)
                canvas.drawRoundRect(tabRect, 4f * density, 4f * density, folderTabPaint)
                val bodyRect = RectF(fx, fy, fx + fw, fy + fh)
                canvas.drawRoundRect(bodyRect, 7f * density, 7f * density, folderBodyPaint)

                val lbl = spec.primaryLabel.take(10)
                val tw = fileLabelPaint.measureText(lbl)
                canvas.drawText(
                    lbl,
                    (front.centerX() - tw / 2f).coerceAtLeast(front.left + 6f * density),
                    bodyRect.bottom + 14f * density,
                    fileLabelPaint
                )
            }

            else -> {
                val pillW = cardSizePx * 0.64f
                val pillH = 22f * density
                val pill = RectF(
                    front.centerX() - pillW / 2f,
                    front.centerY() - pillH / 2f - 7f * density,
                    front.centerX() + pillW / 2f,
                    front.centerY() + pillH / 2f - 7f * density
                )
                canvas.drawRoundRect(pill, 6f * density, 6f * density, extPillPaint)
                val ext = spec.badgeText.take(4)
                val extW = extTextPaint.measureText(ext)
                val extY = pill.centerY() - (extTextPaint.descent() + extTextPaint.ascent()) / 2f
                canvas.drawText(ext, pill.centerX() - extW / 2f, extY, extTextPaint)

                val lbl = spec.primaryLabel.take(10)
                val tw = fileLabelPaint.measureText(lbl)
                canvas.drawText(
                    lbl,
                    (front.centerX() - tw / 2f).coerceAtLeast(front.left + 6f * density),
                    pill.bottom + 15f * density,
                    fileLabelPaint
                )
            }
        }

        canvas.drawRoundRect(front, corner, corner, cardStrokePaint)

        if (spec.itemCount > 1) {
            val badgeRadius = 12.5f * density
            val cx = front.right - 2f * density
            val cy = front.top + 2f * density
            canvas.drawCircle(cx, cy, badgeRadius, badgeCirclePaint)
            canvas.drawCircle(cx, cy, badgeRadius, badgeStrokePaint)
            val txt = spec.itemCount.toString()
            val tw = countTextPaint.measureText(txt)
            val ty = cy - (countTextPaint.descent() + countTextPaint.ascent()) / 2f
            canvas.drawText(txt, cx - tw / 2f, ty, countTextPaint)
        }
    }

    private fun resolveExtensionColor(ext: String): Int = when (ext.uppercase()) {
        "PDF" -> AndroidColor.parseColor("#D32F2F")
        "DOC", "DOCX", "RTF" -> AndroidColor.parseColor("#1976D2")
        "XLS", "XLSX", "CSV" -> AndroidColor.parseColor("#2E7D32")
        "PPT", "PPTX" -> AndroidColor.parseColor("#E65100")
        "ZIP", "RAR", "7Z", "TAR", "GZ" -> AndroidColor.parseColor("#5D4037")
        "MP3", "M4A", "FLAC", "WAV", "OGG" -> AndroidColor.parseColor("#7B1FA2")
        "APK" -> AndroidColor.parseColor("#00796B")
        else -> AndroidColor.parseColor("#CC785C")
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
                    text = if (count <= 1) "Drag into folder or another app" else "Dragging $count items to folder or app",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White
                )
            }
        }
    }
}
