package com.example.ui.component

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalTextToolbar

/**
 * Dismisses any active floating Paste / Copy / Select-All [TextToolbar], clears focus,
 * and hides the soft keyboard whenever the user touches outside [protectedBoundsInRoot],
 * without consuming the pointer event so child clicks still fire on the first tap.
 */
fun Modifier.dismissTextToolbarOnOutsideTap(
    protectedBoundsInRoot: Rect?,
    extraProtectedBoundsInRoot: Rect? = null,
    enabled: Boolean = true
): Modifier = composed {
    if (!enabled) return@composed this

    val textToolbar = LocalTextToolbar.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    var containerRootOffset by remember { mutableStateOf(Offset.Zero) }

    this
        .onGloballyPositioned { coords ->
            containerRootOffset = coords.positionInRoot()
        }
        .pointerInput(protectedBoundsInRoot, extraProtectedBoundsInRoot) {
            awaitEachGesture {
                val down = awaitFirstDown(
                    requireUnconsumed = false,
                    pass = PointerEventPass.Initial
                )
                val rootPoint = containerRootOffset + down.position
                val insidePrimary = protectedBoundsInRoot?.contains(rootPoint) == true
                val insideExtra = extraProtectedBoundsInRoot?.contains(rootPoint) == true
                if (!insidePrimary && !insideExtra) {
                    runCatching { textToolbar.hide() }
                    runCatching { focusManager.clearFocus(force = true) }
                    runCatching { keyboardController?.hide() }
                }
            }
        }
}
