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
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.webkit.WebViewAssetLoader
import com.example.R
import com.example.domain.filemanager.CleanHeroState
import com.example.ui.filemanager.rememberCleanAnimationsEnabled
import com.example.ui.theme.ClaudeOnyx
import kotlinx.coroutines.delay
import java.io.InputStream
import java.security.MessageDigest

enum class MascotScene(val wireName: String) {
    CLAWY("clawy"),
    GUARDIAN("guardian")
}

enum class MascotEmotion(val wireName: String) {
    IDLE("idle"),
    CURIOUS_SCANNING("curious_scanning"),
    WORRIED("worried"),
    SURPRISED("surprised"),
    DETERMINED("determined"),
    JOYFUL("joyful"),
    PROUD("proud"),
    SAD("sad"),
    SLEEPY("sleepy"),
    TYPING("typing"),
    ERROR_SHAKE("error_shake"),
    UNLOCKED("unlocked"),
    INVITING_WAVE("inviting_wave")
}

data class MascotEmotionUpdate(
    val emotion: MascotEmotion,
    val intensity: Float = 1.0f,
    val nextTransitionInMs: Long? = null
)

data class CleanMascotInput(
    val heroState: CleanHeroState,
    val usedStorageFraction: Float = 0.35f,
    val totalCleanableBytes: Long = 0L,
    val lastFreedBytes: Long = 0L,
    val lastFreedAtMs: Long = 0L,
    val hasStoragePermission: Boolean = true,
    val hasScanError: Boolean = false
)

/**
 * Pure, deterministic state machine for Clawy's Clean-screen emotions:
 * - SAD when permission is denied or a scan error occurred
 * - CURIOUS_SCANNING during active scan
 * - JOYFUL for ~3s after freeing space (intensity 2.0f -> heart eyes if > 1 GB freed)
 * - SURPRISED (750ms) -> DETERMINED when cleanable items are newly found
 * - SLEEPY after 20s of no touch interaction (woken immediately by any touch)
 * - WORRIED when device storage usage >= 90%
 * - PROUD when all clean
 * - IDLE otherwise
 */
class CleanMascotStateMachine(
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val surprisedDurationMs: Long = DEFAULT_SURPRISED_DURATION_MS,
    private val joyfulDurationMs: Long = DEFAULT_JOYFUL_DURATION_MS,
    private val sleepyTimeoutMs: Long = DEFAULT_SLEEPY_TIMEOUT_MS
) {
    private var lastInteractionAtMs: Long = clockMs()
    private var surprisedUntilMs: Long = 0L
    private var joyfulUntilMs: Long = 0L
    private var joyfulIntensity: Float = 1.0f
    private var lastObservedHeroState: CleanHeroState? = null
    private var lastObservedFreedAtMs: Long = 0L
    private var lastObservedFreedBytes: Long = 0L

    fun recordInteraction() {
        lastInteractionAtMs = clockMs()
    }

    fun evaluate(input: CleanMascotInput): MascotEmotionUpdate {
        val now = clockMs()

        // Detect newly freed space (> 0 B)
        val freedIncreased = input.lastFreedBytes > 0L && (
            (input.lastFreedAtMs > 0L && input.lastFreedAtMs != lastObservedFreedAtMs) ||
                input.lastFreedBytes > lastObservedFreedBytes
            )
        if (freedIncreased) {
            lastObservedFreedAtMs = input.lastFreedAtMs
            lastObservedFreedBytes = input.lastFreedBytes
            joyfulUntilMs = now + joyfulDurationMs
            joyfulIntensity = if (input.lastFreedBytes > ONE_GB_BYTES) 2.0f else 1.0f
            lastInteractionAtMs = now
        } else {
            lastObservedFreedAtMs = input.lastFreedAtMs
            lastObservedFreedBytes = input.lastFreedBytes
        }

        // Detect transition into RESULTS with cleanable items -> transient SURPRISED -> DETERMINED
        val enteredResults = input.heroState == CleanHeroState.RESULTS &&
            lastObservedHeroState != CleanHeroState.RESULTS &&
            input.totalCleanableBytes > 0L
        if (enteredResults && !freedIncreased) {
            surprisedUntilMs = now + surprisedDurationMs
        }
        if (input.heroState != CleanHeroState.RESULTS) {
            surprisedUntilMs = 0L
        }
        lastObservedHeroState = input.heroState

        if (!input.hasStoragePermission || input.hasScanError) {
            return MascotEmotionUpdate(MascotEmotion.SAD)
        }

        if (input.heroState == CleanHeroState.SCANNING) {
            lastInteractionAtMs = now
            return MascotEmotionUpdate(MascotEmotion.CURIOUS_SCANNING)
        }

        if (now < joyfulUntilMs) {
            return MascotEmotionUpdate(
                emotion = MascotEmotion.JOYFUL,
                intensity = joyfulIntensity,
                nextTransitionInMs = (joyfulUntilMs - now).coerceAtLeast(16L)
            )
        }

        if (now < surprisedUntilMs) {
            return MascotEmotionUpdate(
                emotion = MascotEmotion.SURPRISED,
                intensity = 1.0f,
                nextTransitionInMs = (surprisedUntilMs - now).coerceAtLeast(16L)
            )
        }

        val idleMs = now - lastInteractionAtMs
        if (idleMs >= sleepyTimeoutMs) {
            return MascotEmotionUpdate(MascotEmotion.SLEEPY)
        }

        val untilSleepyMs = (sleepyTimeoutMs - idleMs).coerceAtLeast(16L)

        if (input.usedStorageFraction >= WORRIED_STORAGE_THRESHOLD) {
            return MascotEmotionUpdate(
                emotion = MascotEmotion.WORRIED,
                nextTransitionInMs = untilSleepyMs
            )
        }

        return when (input.heroState) {
            CleanHeroState.ALL_CLEAN -> MascotEmotionUpdate(
                emotion = MascotEmotion.PROUD,
                nextTransitionInMs = untilSleepyMs
            )
            CleanHeroState.RESULTS -> MascotEmotionUpdate(
                emotion = MascotEmotion.DETERMINED,
                nextTransitionInMs = untilSleepyMs
            )
            CleanHeroState.IDLE -> MascotEmotionUpdate(
                emotion = MascotEmotion.IDLE,
                nextTransitionInMs = untilSleepyMs
            )
            CleanHeroState.SCANNING -> MascotEmotionUpdate(MascotEmotion.CURIOUS_SCANNING)
        }
    }

    companion object {
        const val ONE_GB_BYTES = 1024L * 1024L * 1024L
        const val WORRIED_STORAGE_THRESHOLD = 0.90f
        const val DEFAULT_SURPRISED_DURATION_MS = 750L
        const val DEFAULT_JOYFUL_DURATION_MS = 3_000L
        const val DEFAULT_SLEEPY_TIMEOUT_MS = 20_000L
    }
}

object MascotEmotionMapper {
    fun fromCleanState(
        heroState: CleanHeroState,
        usedStorageFraction: Float = 0.35f,
        totalCleanableBytes: Long = 0L,
        lastFreedBytes: Long = 0L,
        hasStoragePermission: Boolean = true,
        hasScanError: Boolean = false
    ): MascotEmotion = when {
        !hasStoragePermission || hasScanError -> MascotEmotion.SAD
        heroState == CleanHeroState.SCANNING -> MascotEmotion.CURIOUS_SCANNING
        lastFreedBytes > 0L && heroState == CleanHeroState.ALL_CLEAN -> MascotEmotion.PROUD
        usedStorageFraction >= CleanMascotStateMachine.WORRIED_STORAGE_THRESHOLD -> MascotEmotion.WORRIED
        heroState == CleanHeroState.ALL_CLEAN -> MascotEmotion.PROUD
        heroState == CleanHeroState.RESULTS && totalCleanableBytes > 0L -> MascotEmotion.DETERMINED
        else -> MascotEmotion.IDLE
    }

    fun fromSafePinState(
        enteredDigits: Int,
        hasError: Boolean,
        isLockedOut: Boolean,
        isUnlocked: Boolean,
        isVaultEmpty: Boolean = false
    ): MascotEmotion = when {
        isUnlocked && isVaultEmpty -> MascotEmotion.INVITING_WAVE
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
    const val WEBGL_READY_TIMEOUT_MS = 6_000L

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
    private val onErrorCallback: () -> Unit,
    private val onTapCallback: () -> Unit
) {
    @JavascriptInterface
    fun onReady(@Suppress("UNUSED_PARAMETER") triangleCount: Int) {
        onReadyCallback()
    }

    @JavascriptInterface
    fun onError(@Suppress("UNUSED_PARAMETER") message: String?) {
        onErrorCallback()
    }

    @JavascriptInterface
    fun onTap() {
        onTapCallback()
    }
}

@Composable
fun MascotView(
    scene: MascotScene,
    emotion: MascotEmotion,
    is3dEnabled: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = 84.dp,
    intensity: Float = 1.0f,
    contentDescription: String? = null,
    onTap: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val systemAnimationsEnabled = rememberCleanAnimationsEnabled()
    val isDark = MaterialTheme.colorScheme.background == ClaudeOnyx
    val isLowRam = remember(context) { MascotFallbackPolicy.isLowRamEnvironment(context) }
    val latestOnTap by rememberUpdatedState(onTap)

    var webGlFailed by remember { mutableStateOf(false) }
    var isWebGlReady by remember { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    val useStaticFallback = MascotFallbackPolicy.shouldUseStaticFallback(
        systemAnimationsEnabled = systemAnimationsEnabled,
        user3dEnabled = is3dEnabled,
        isLowRamDevice = isLowRam,
        webGlFailed = webGlFailed
    )

    // 6-second WebGL onReady watchdog
    LaunchedEffect(useStaticFallback, webGlFailed, isWebGlReady, scene) {
        if (!useStaticFallback && !webGlFailed && !isWebGlReady) {
            delay(MascotFallbackPolicy.WEBGL_READY_TIMEOUT_MS)
            if (!isWebGlReady) {
                webGlFailed = true
            }
        }
    }

    LaunchedEffect(useStaticFallback) {
        if (useStaticFallback) {
            isWebGlReady = false
        }
    }

    LaunchedEffect(webViewRef, isWebGlReady, scene, emotion, intensity, isDark, useStaticFallback) {
        if (!useStaticFallback && isWebGlReady) {
            val safeIntensity = intensity.coerceIn(0.25f, 3.0f)
            webViewRef?.evaluateJavascript(
                "window.MascotBridge?.setScene('${scene.wireName}');" +
                    "window.MascotBridge?.setEmotion('${emotion.wireName}', $safeIntensity);" +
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
                            latestOnTap?.invoke()
                        }
                    )
                } else {
                    Modifier
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        if (useStaticFallback || !isWebGlReady) {
            MascotStaticFallback(
                scene = scene,
                emotion = emotion,
                intensity = intensity,
                animationsEnabled = systemAnimationsEnabled && is3dEnabled,
                systemAnimationsEnabled = systemAnimationsEnabled,
                isDark = isDark,
                contentDescription = contentDescription,
                modifier = Modifier.fillMaxSize()
            )
        }

        if (!useStaticFallback) {
            val assetLoader = remember(context) {
                WebViewAssetLoader.Builder()
                    .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(context))
                    .build()
            }
            val startUrl = remember(scene, emotion, intensity, isDark, isLowRam, systemAnimationsEnabled) {
                Uri.Builder()
                    .scheme("https")
                    .authority("appassets.androidplatform.net")
                    .path("/assets/mascot3d/index.html")
                    .appendQueryParameter("scene", scene.wireName)
                    .appendQueryParameter("emotion", emotion.wireName)
                    .appendQueryParameter("intensity", intensity.coerceIn(0.25f, 3.0f).toString())
                    .appendQueryParameter("dark", if (isDark) "1" else "0")
                    .appendQueryParameter("aa", if (isLowRam) "0" else "1")
                    .appendQueryParameter("static", if (systemAnimationsEnabled) "0" else "1")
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
                                },
                                onTapCallback = {
                                    post { latestOnTap?.invoke() }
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
private fun MascotStaticFallback(
    scene: MascotScene,
    emotion: MascotEmotion,
    intensity: Float,
    animationsEnabled: Boolean,
    systemAnimationsEnabled: Boolean,
    isDark: Boolean,
    contentDescription: String?,
    modifier: Modifier = Modifier
) {
    // Use pre-bundled WebP/PNG drawables for calm standard states and Guardian inviting wave,
    // and orange-free Compose Canvas vectors for rich emotion states (worried, joyful, sleepy, sad, etc.).
    val drawableRes: Int? = when {
        scene == MascotScene.GUARDIAN && (emotion == MascotEmotion.IDLE || emotion == MascotEmotion.INVITING_WAVE) ->
            R.drawable.safe_3d_guardian
        scene == MascotScene.CLAWY && emotion == MascotEmotion.CURIOUS_SCANNING ->
            if (animationsEnabled && systemAnimationsEnabled) R.drawable.clean_3d_scanning_anim else R.drawable.clean_3d_scanning
        scene == MascotScene.CLAWY && emotion == MascotEmotion.PROUD ->
            if (animationsEnabled && systemAnimationsEnabled) R.drawable.clean_3d_all_clean_anim else R.drawable.clean_3d_all_clean
        else -> null
    }

    if (drawableRes != null) {
        val bobOffset = if (animationsEnabled && systemAnimationsEnabled) {
            val infinite = rememberInfiniteTransition(label = "mascot_drawable_bob")
            val value by infinite.animateFloat(
                initialValue = -2.0f,
                targetValue = 2.0f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 1700, easing = FastOutSlowInEasing),
                    repeatMode = RepeatMode.Reverse
                ),
                label = "mascot_drawable_y"
            )
            value
        } else {
            0f
        }
        Image(
            painter = painterResource(id = drawableRes),
            contentDescription = contentDescription,
            contentScale = ContentScale.Fit,
            modifier = modifier.graphicsLayer {
                translationY = bobOffset
            }
        )
    } else {
        MascotStaticCanvasFallback(
            scene = scene,
            emotion = emotion,
            intensity = intensity,
            animationsEnabled = animationsEnabled && systemAnimationsEnabled,
            isDark = isDark,
            modifier = modifier
        )
    }
}

@Composable
fun MascotStaticCanvasFallback(
    scene: MascotScene,
    emotion: MascotEmotion,
    animationsEnabled: Boolean,
    isDark: Boolean,
    modifier: Modifier = Modifier,
    intensity: Float = 1.0f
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

    // Orange-free palette: Clawy lobster red, Cobalt Blue, Emerald Green, Crimson Red, Neutral Greys
    val lobsterRed = Color(0xFFD32F2F)
    val lobsterDeep = Color(0xFFB71C1C)
    val cobalt = if (isDark) Color(0xFF60A5FA) else Color(0xFF2563EB)
    val emerald = if (isDark) Color(0xFF4ADE80) else Color(0xFF2E7D5B)
    val crimson = if (isDark) Color(0xFFF87171) else Color(0xFFDC2626)
    val sweatBlue = Color(0xFF38BDF8)
    val slateMuted = if (isDark) Color(0xFF94A3B8) else Color(0xFF64748B)
    val visorBg = if (isDark) Color(0xFF1E293B) else Color(0xFF0F172A)
    val eyeWhite = Color(0xFFFFFFFF)
    val pupilInk = Color(0xFF0F172A)

    val accent = when (emotion) {
        MascotEmotion.ERROR_SHAKE, MascotEmotion.WORRIED -> crimson
        MascotEmotion.JOYFUL, MascotEmotion.PROUD, MascotEmotion.UNLOCKED -> emerald
        MascotEmotion.SAD, MascotEmotion.SLEEPY -> slateMuted
        else -> cobalt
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
            val clawLift = when (emotion) {
                MascotEmotion.JOYFUL, MascotEmotion.PROUD, MascotEmotion.SURPRISED -> -h * 0.08f
                MascotEmotion.SAD, MascotEmotion.SLEEPY -> h * 0.05f
                else -> 0f
            }
            // Left & right claws
            drawCircle(
                color = lobsterDeep,
                radius = w * 0.14f,
                center = Offset(cx - w * 0.30f, cy - h * 0.04f + clawLift)
            )
            drawCircle(
                color = lobsterDeep,
                radius = w * 0.14f,
                center = Offset(cx + w * 0.30f, cy - h * 0.04f + clawLift)
            )
            // Body dome
            drawCircle(
                color = lobsterRed,
                radius = w * 0.25f,
                center = Offset(cx, cy + h * 0.04f)
            )
            // Antennae
            drawLine(
                color = lobsterDeep,
                start = Offset(cx - w * 0.10f, cy - h * 0.16f),
                end = Offset(cx - w * 0.20f, cy - h * 0.34f),
                strokeWidth = w * 0.035f,
                cap = StrokeCap.Round
            )
            drawLine(
                color = lobsterDeep,
                start = Offset(cx + w * 0.10f, cy - h * 0.16f),
                end = Offset(cx + w * 0.20f, cy - h * 0.34f),
                strokeWidth = w * 0.035f,
                cap = StrokeCap.Round
            )
            // Eyes / heart eyes
            val isHeartEyes = emotion == MascotEmotion.JOYFUL && intensity >= 2.0f
            val eyeScaleY = when (emotion) {
                MascotEmotion.SLEEPY -> 0.28f
                MascotEmotion.SURPRISED -> 1.22f
                MascotEmotion.SAD -> 0.72f
                else -> 1.0f
            }
            listOf(-0.09f, 0.09f).forEach { dx ->
                if (isHeartEyes) {
                    drawCircle(
                        color = Color(0xFFE11D48),
                        radius = w * 0.048f,
                        center = Offset(cx + w * dx, cy - h * 0.01f)
                    )
                } else {
                    drawOval(
                        color = eyeWhite,
                        topLeft = Offset(cx + w * dx - w * 0.055f, cy - h * 0.06f * eyeScaleY),
                        size = Size(w * 0.11f, w * 0.11f * eyeScaleY)
                    )
                    drawCircle(
                        color = pupilInk,
                        radius = w * 0.028f * eyeScaleY.coerceAtMost(1f),
                        center = Offset(cx + w * dx, cy - h * 0.01f)
                    )
                }
            }

            // Sweat drop for WORRIED
            if (emotion == MascotEmotion.WORRIED) {
                drawCircle(
                    color = sweatBlue,
                    radius = w * 0.042f,
                    center = Offset(cx + w * 0.23f, cy - h * 0.14f)
                )
            }
            // Zzz indicator for SLEEPY
            if (emotion == MascotEmotion.SLEEPY) {
                drawCircle(color = slateMuted, radius = w * 0.028f, center = Offset(cx + w * 0.26f, cy - h * 0.24f))
                drawCircle(color = slateMuted, radius = w * 0.038f, center = Offset(cx + w * 0.33f, cy - h * 0.32f))
            }
            // Status badge dot
            drawCircle(
                color = accent,
                radius = w * 0.052f,
                center = Offset(cx + w * 0.26f, cy - h * 0.26f)
            )
        } else {
            // Guardian geometric shield (orange-free cobalt + gunmetal + emerald/crimson)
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
                color = cobalt,
                style = Stroke(width = w * 0.045f, cap = StrokeCap.Round)
            )
            // Inner visor pill
            drawRoundRect(
                color = Color.White.copy(alpha = 0.08f),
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
