package com.example.ui.mascot

import android.app.ActivityManager
import android.content.Context
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.webkit.WebViewAssetLoader
import com.example.domain.filemanager.CleanHeroState
import com.example.ui.filemanager.rememberCleanAnimationsEnabled
import com.example.ui.theme.ClaudeOnyx
import androidx.compose.material3.MaterialTheme
import java.io.InputStream
import java.security.MessageDigest

enum class MascotScene(val wireName: String) {
    CLAWY("clawy"),
    GUARDIAN("guardian")
}

enum class MascotEmotion(val wireName: String) {
    IDLE("idle"),
    SCANNING("scanning"),
    HAPPY("happy"),
    CELEBRATING("celebrating"),
    WORRIED("worried"),
    TYPING("typing"),
    ERROR_SHAKE("error_shake"),
    UNLOCKED("unlocked"),
    SLEEPY("sleepy")
}

object MascotEmotionMapper {
    fun fromCleanHeroState(
        heroState: CleanHeroState,
        totalCleanableBytes: Long = 0L
    ): MascotEmotion = when (heroState) {
        CleanHeroState.IDLE -> MascotEmotion.IDLE
        CleanHeroState.SCANNING -> MascotEmotion.SCANNING
        CleanHeroState.RESULTS -> if (totalCleanableBytes > 250L * 1024L * 1024L) {
            MascotEmotion.WORRIED
        } else {
            MascotEmotion.HAPPY
        }
        CleanHeroState.ALL_CLEAN -> MascotEmotion.CELEBRATING
    }

    fun fromSafePinState(
        enteredDigits: Int,
        hasError: Boolean,
        isLockedOut: Boolean,
        isUnlocked: Boolean
    ): MascotEmotion = when {
        isUnlocked -> MascotEmotion.UNLOCKED
        hasError || isLockedOut -> MascotEmotion.ERROR_SHAKE
        enteredDigits > 0 -> MascotEmotion.TYPING
        else -> MascotEmotion.IDLE
    }
}

object ThreeAssetChecksumVerifier {
    const val THREE_JS_ASSET_PATH = "mascot3d/three.module.min.js"
    const val EXPECTED_THREE_JS_SHA256 =
        "3e690ac7d180b0aadf0891bea39eec643e29e2d3e75c99b18689518665f69ba6"

    fun sha256Hex(stream: InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(16 * 1024)
        while (true) {
            val read = stream.read(buf)
            if (read <= 0) break
            digest.update(buf, 0, read)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun verifyExpectedThreeJs(stream: InputStream): Boolean =
        sha256Hex(stream).equals(EXPECTED_THREE_JS_SHA256, ignoreCase = true)
}

object MascotFallbackPolicy {
    fun shouldUseStaticFallback(
        systemAnimationsEnabled: Boolean,
        user3dEnabled: Boolean,
        isLowRamDevice: Boolean,
        webGlFailed: Boolean
    ): Boolean = !systemAnimationsEnabled || !user3dEnabled || isLowRamDevice || webGlFailed

    fun isLowRamEnvironment(context: Context): Boolean = runCatching {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            ?: return@runCatching false
        am.isLowRamDevice || am.memoryClass <= 192
    }.getOrDefault(false)
}

private class MascotJsBridge(
    private val onReadyCallback: () -> Unit,
    private val onErrorCallback: () -> Unit
) {
    @JavascriptInterface
    fun onReady(@Suppress("UNUSED_PARAMETER") triangleCount: Int) {
        onReadyCallback()
    }

    @JavascriptInterface
    fun onError(@Suppress("UNUSED_PARAMETER") message: String?) {
        onErrorCallback()
    }
}

@Composable
fun MascotView(
    scene: MascotScene,
    emotion: MascotEmotion,
    is3dEnabled: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = 84.dp,
    contentDescription: String? = null,
    onTap: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val systemAnimationsEnabled = rememberCleanAnimationsEnabled()
    val isDark = MaterialTheme.colorScheme.background == ClaudeOnyx
    val isLowRam = remember(context) { MascotFallbackPolicy.isLowRamEnvironment(context) }

    var webGlFailed by remember { mutableStateOf(false) }
    var isWebGlReady by remember { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    val useStaticFallback = MascotFallbackPolicy.shouldUseStaticFallback(
        systemAnimationsEnabled = systemAnimationsEnabled,
        user3dEnabled = is3dEnabled,
        isLowRamDevice = isLowRam,
        webGlFailed = webGlFailed
    )

    LaunchedEffect(useStaticFallback) {
        if (useStaticFallback) {
            isWebGlReady = false
        }
    }

    LaunchedEffect(webViewRef, isWebGlReady, scene, emotion, isDark, useStaticFallback) {
        if (!useStaticFallback && isWebGlReady) {
            webViewRef?.evaluateJavascript(
                "window.MascotBridge?.setScene('${scene.wireName}');" +
                    "window.MascotBridge?.setEmotion('${emotion.wireName}');" +
                    "window.MascotBridge?.setDarkTheme(${if (isDark) "true" else "false"});",
                null
            )
        }
    }

    if (!useStaticFallback) {
        DisposableEffect(lifecycleOwner, webViewRef) {
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> {
                        webViewRef?.evaluateJavascript("window.MascotBridge?.pause();", null)
                        webViewRef?.onPause()
                    }
                    Lifecycle.Event.ON_RESUME -> {
                        webViewRef?.onResume()
                        webViewRef?.evaluateJavascript("window.MascotBridge?.resume();", null)
                    }
                    else -> Unit
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose {
                lifecycleOwner.lifecycle.removeObserver(observer)
            }
        }
    }

    Box(
        modifier = modifier
            .size(size)
            .semantics {
                if (!contentDescription.isNullOrBlank()) {
                    this.contentDescription = contentDescription
                }
            }
            .then(
                if (onTap != null) {
                    Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {
                            if (!useStaticFallback && isWebGlReady) {
                                webViewRef?.evaluateJavascript("window.MascotBridge?.triggerTap();", null)
                            }
                            onTap()
                        }
                    )
                } else {
                    Modifier
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        if (useStaticFallback || !isWebGlReady) {
            MascotStaticCanvasFallback(
                scene = scene,
                emotion = emotion,
                animationsEnabled = systemAnimationsEnabled && is3dEnabled,
                isDark = isDark,
                modifier = Modifier.fillMaxSize()
            )
        }

        if (!useStaticFallback) {
            val assetLoader = remember(context) {
                WebViewAssetLoader.Builder()
                    .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(context))
                    .build()
            }
            val startUrl = remember(scene, emotion, isDark) {
                Uri.Builder()
                    .scheme("https")
                    .authority("appassets.androidplatform.net")
                    .path("/assets/mascot3d/index.html")
                    .appendQueryParameter("scene", scene.wireName)
                    .appendQueryParameter("emotion", emotion.wireName)
                    .appendQueryParameter("dark", if (isDark) "1" else "0")
                    .build()
                    .toString()
            }

            AndroidView(
                factory = { ctx ->
                    WebView(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        setBackgroundColor(AndroidColor.TRANSPARENT)
                        setLayerType(android.view.View.LAYER_TYPE_HARDWARE, null)
                        isVerticalScrollBarEnabled = false
                        isHorizontalScrollBarEnabled = false
                        overScrollMode = android.view.View.OVER_SCROLL_NEVER

                        settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = false
                            allowFileAccess = false
                            allowContentAccess = false
                            @Suppress("DEPRECATION")
                            allowFileAccessFromFileURLs = false
                            @Suppress("DEPRECATION")
                            allowUniversalAccessFromFileURLs = false
                            cacheMode = WebSettings.LOAD_NO_CACHE
                            mediaPlaybackRequiresUserGesture = true
                        }

                        addJavascriptInterface(
                            MascotJsBridge(
                                onReadyCallback = {
                                    post { isWebGlReady = true }
                                },
                                onErrorCallback = {
                                    post { webGlFailed = true }
                                }
                            ),
                            "AndroidMascotCallback"
                        )

                        webViewClient = object : WebViewClient() {
                            override fun shouldInterceptRequest(
                                view: WebView,
                                request: WebResourceRequest
                            ): WebResourceResponse? {
                                val uri = request.url
                                return if (uri.scheme == "https" &&
                                    uri.host == "appassets.androidplatform.net" &&
                                    (uri.path?.startsWith("/assets/mascot3d/") == true)
                                ) {
                                    assetLoader.shouldInterceptRequest(uri)
                                } else {
                                    WebResourceResponse(
                                        "text/plain",
                                        "UTF-8",
                                        403,
                                        "Blocked",
                                        emptyMap(),
                                        "".byteInputStream()
                                    )
                                }
                            }
                        }

                        loadUrl(startUrl)
                    }.also { created ->
                        webViewRef = created
                    }
                },
                update = { },
                onRelease = { view ->
                    runCatching {
                        view.evaluateJavascript("window.MascotBridge?.dispose();", null)
                        view.removeJavascriptInterface("AndroidMascotCallback")
                        view.stopLoading()
                        view.destroy()
                    }
                    if (webViewRef === view) {
                        webViewRef = null
                    }
                },
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(if (isWebGlReady) 1f else 0f)
            )
        }
    }
}

@Composable
fun MascotStaticCanvasFallback(
    scene: MascotScene,
    emotion: MascotEmotion,
    animationsEnabled: Boolean,
    isDark: Boolean,
    modifier: Modifier = Modifier
) {
    val bobOffset = if (animationsEnabled) {
        val infinite = rememberInfiniteTransition(label = "mascot_fallback_bob")
        val value by infinite.animateFloat(
            initialValue = -2.5f,
            targetValue = 2.5f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1700, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "mascot_bob_y"
        )
        value
    } else {
        0f
    }

    val terracotta = Color(0xFFCC785C)
    val terracottaDeep = Color(0xFFA9583E)
    val sage = if (isDark) Color(0xFF56C288) else Color(0xFF2E7D5B)
    val crimson = if (isDark) Color(0xFFEF9A9A) else Color(0xFFC62828)
    val ink = if (isDark) Color(0xFFFAF9F5) else Color(0xFF1C1B18)
    val visorBg = if (isDark) Color(0xFF252320) else Color(0xFF1C1B18)

    val accent = when (emotion) {
        MascotEmotion.ERROR_SHAKE, MascotEmotion.WORRIED -> crimson
        MascotEmotion.CELEBRATING, MascotEmotion.UNLOCKED, MascotEmotion.HAPPY -> sage
        else -> terracotta
    }

    Canvas(
        modifier = modifier.graphicsLayer {
            translationY = bobOffset
        }
    ) {
        val w = this.size.width
        val h = this.size.height
        val cx = w / 2f
        val cy = h / 2f

        if (scene == MascotScene.CLAWY) {
            // Left & right claws
            drawCircle(
                color = terracottaDeep,
                radius = w * 0.14f,
                center = Offset(cx - w * 0.30f, cy - h * 0.04f)
            )
            drawCircle(
                color = terracottaDeep,
                radius = w * 0.14f,
                center = Offset(cx + w * 0.30f, cy - h * 0.04f)
            )
            // Body dome
            drawCircle(
                color = terracotta,
                radius = w * 0.25f,
                center = Offset(cx, cy + h * 0.04f)
            )
            // Antennae
            drawLine(
                color = terracottaDeep,
                start = Offset(cx - w * 0.10f, cy - h * 0.16f),
                end = Offset(cx - w * 0.20f, cy - h * 0.34f),
                strokeWidth = w * 0.035f,
                cap = StrokeCap.Round
            )
            drawLine(
                color = terracottaDeep,
                start = Offset(cx + w * 0.10f, cy - h * 0.16f),
                end = Offset(cx + w * 0.20f, cy - h * 0.34f),
                strokeWidth = w * 0.035f,
                cap = StrokeCap.Round
            )
            // Eyes
            val eyeScaleY = if (emotion == MascotEmotion.SLEEPY) 0.35f else 1f
            listOf(-0.09f, 0.09f).forEach { dx ->
                drawOval(
                    color = Color(0xFFFAF9F5),
                    topLeft = Offset(cx + w * dx - w * 0.055f, cy - h * 0.06f * eyeScaleY),
                    size = Size(w * 0.11f, w * 0.11f * eyeScaleY)
                )
                drawCircle(
                    color = Color(0xFF1C1B18),
                    radius = w * 0.028f * eyeScaleY,
                    center = Offset(cx + w * dx, cy - h * 0.01f)
                )
            }
            // Status badge dot
            drawCircle(
                color = accent,
                radius = w * 0.055f,
                center = Offset(cx + w * 0.26f, cy - h * 0.26f)
            )
        } else {
            // Guardian geometric shield
            val shield = Path().apply {
                moveTo(cx, cy - h * 0.36f)
                lineTo(cx + w * 0.30f, cy - h * 0.22f)
                lineTo(cx + w * 0.26f, cy + h * 0.10f)
                quadraticBezierTo(cx + w * 0.16f, cy + h * 0.31f, cx, cy + h * 0.39f)
                quadraticBezierTo(cx - w * 0.16f, cy + h * 0.31f, cx - w * 0.26f, cy + h * 0.10f)
                lineTo(cx - w * 0.30f, cy - h * 0.22f)
                close()
            }
            drawPath(path = shield, color = visorBg)
            drawPath(
                path = shield,
                color = terracotta,
                style = Stroke(width = w * 0.045f, cap = StrokeCap.Round)
            )
            // Inner visor pill
            drawRoundRect(
                color = ink.copy(alpha = 0.08f),
                topLeft = Offset(cx - w * 0.18f, cy - h * 0.11f),
                size = Size(w * 0.36f, h * 0.18f),
                cornerRadius = CornerRadius(w * 0.09f, w * 0.09f)
            )
            // Glowing Guardian eyes
            val eyeR = if (emotion == MascotEmotion.SLEEPY) w * 0.022f else w * 0.040f
            drawCircle(color = accent, radius = eyeR, center = Offset(cx - w * 0.075f, cy - h * 0.02f))
            drawCircle(color = accent, radius = eyeR, center = Offset(cx + w * 0.075f, cy - h * 0.02f))
            // Core gem
            drawCircle(color = accent.copy(alpha = 0.9f), radius = w * 0.045f, center = Offset(cx, cy + h * 0.16f))
        }
    }
}
