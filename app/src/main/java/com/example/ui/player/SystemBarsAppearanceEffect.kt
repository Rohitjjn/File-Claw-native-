package com.example.ui.player

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

private tailrec fun Context.findHostActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findHostActivity()
    else -> null
}

/**
 * Keeps status-bar and navigation-bar icon contrast matched to the active screen canvas
 * (dark canvas -> light icons; light canvas -> dark icons) and restores the prior setting
 * when leaving the destination.
 */
@Composable
fun SystemBarsAppearanceEffect(isDarkCanvas: Boolean) {
    val context = LocalContext.current
    val view = LocalView.current
    DisposableEffect(isDarkCanvas, view) {
        val window = context.findHostActivity()?.window
        if (window == null) {
            return@DisposableEffect onDispose {}
        }
        val controller = WindowCompat.getInsetsController(window, view)
        val prevLightStatus = controller.isAppearanceLightStatusBars
        val prevLightNav = controller.isAppearanceLightNavigationBars
        controller.isAppearanceLightStatusBars = !isDarkCanvas
        controller.isAppearanceLightNavigationBars = !isDarkCanvas
        onDispose {
            controller.isAppearanceLightStatusBars = prevLightStatus
            controller.isAppearanceLightNavigationBars = prevLightNav
        }
    }
}
