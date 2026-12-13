package com.example.ui.mascot

import android.app.ActivityManager
import android.content.Context
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.core.content.ContextCompat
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
    GUARDIAN("guardian"),
    SMILEY("smiley"),
    BIN("bin")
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
        val safeUsedFraction = if (input.usedStorageFraction.isFinite()) {
            input.usedStorageFraction.coerceIn(0f, 1f)
        } else {
            0f
        }
        val safeTotalCleanable = input.totalCleanableBytes.coerceAtLeast(0L)
        val safeLastFreed = input.lastFreedBytes.coerceAtLeast(0L)

        // Detect newly freed space (> 0 B)
        val freedIncreased = safeLastFreed > 0L && (
            (input.lastFreedAtMs > 0L && input.lastFreedAtMs != lastObservedFreedAtMs) ||
                safeLastFreed > lastObservedFreedBytes
            )
        if (freedIncreased) {
            lastObservedFreedAtMs = input.lastFreedAtMs
            lastObservedFreedBytes = safeLastFreed
            joyfulUntilMs = now + joyfulDurationMs
            joyfulIntensity = if (safeLastFreed > ONE_GB_BYTES) 2.0f else 1.0f
            lastInteractionAtMs = now
        } else {
            lastObservedFreedAtMs = input.lastFreedAtMs
            lastObservedFreedBytes = safeLastFreed
        }

        // Detect transition into RESULTS with cleanable items -> transient SURPRISED -> DETERMINED
        val enteredResults = input.heroState == CleanHeroState.RESULTS &&
            lastObservedHeroState != CleanHeroState.RESULTS &&
            safeTotalCleanable > 0L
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

        val idleMs = (now - lastInteractionAtMs).coerceAtLeast(0L)
        if (idleMs >= sleepyTimeoutMs) {
            return MascotEmotionUpdate(MascotEmotion.SLEEPY)
        }

        val untilSleepyMs = (sleepyTimeoutMs - idleMs).coerceAtLeast(16L)

        if (safeUsedFraction >= WORRIED_STORAGE_THRESHOLD) {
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

/**
 * Deterministic fixed-seed PRNG (Mulberry32-compatible 32-bit LCG/hash) matching mascot.js
 * so rest cycles, micro-jitters, and blink intervals are repeatable and unit-testable.
 */
class MascotDeterministicRng(seed: Long = DEFAULT_SEED) {
    private var state: Int = (seed and 0xFFFFFFFFL).toInt().let { if (it == 0) 0x6D2B79F5 else it }

    fun nextFloat(): Float {
        state = state + 0x6D2B79F5
        var t = state
        t = (t xor (t ushr 15)) * (t or 1)
        t = t xor (t + ((t xor (t ushr 7)) * (t or 61)))
        val unsigned = (t xor (t ushr 14)).toLong() and 0xFFFFFFFFL
        return unsigned.toFloat() / 4294967296f
    }

    fun nextRange(min: Float, max: Float): Float = min + (max - min) * nextFloat()

    companion object {
        const val DEFAULT_SEED = 0x434C4157L // "CLAW"
    }
}

object MascotEasing {
    fun clamp01(t: Float): Float = if (t.isFinite()) t.coerceIn(0f, 1f) else 0f

    fun easeInOutCubic(t: Float): Float {
        val x = clamp01(t)
        return if (x < 0.5f) 4f * x * x * x else 1f - ((-2f * x + 2f).let { it * it * it } / 2f)
    }

    fun easeInOutSine(t: Float): Float {
        val x = clamp01(t)
        return (-(kotlin.math.cos(Math.PI * x)) + 1.0).toFloat() * 0.5f
    }

    fun easeOutBack(t: Float): Float {
        val x = clamp01(t)
        val c1 = 1.70158f
        val c3 = c1 + 1f
        val xm1 = x - 1f
        return 1f + c3 * xm1 * xm1 * xm1 + c1 * xm1 * xm1
    }
}

/**
 * Zero-allocation reusable scalar tween over 300–600ms (or custom duration such as 1000ms fill morph).
 */
class MascotScalarTween(
    initialValue: Float,
    private val defaultDurationMs: Float = 420f
) {
    var startValue: Float = initialValue
        private set
    var targetValue: Float = initialValue
        private set
    var currentValue: Float = initialValue
        private set
    var startTimeMs: Long = 0L
        private set
    var durationMs: Float = defaultDurationMs
        private set
    var isActive: Boolean = false
        private set

    fun retarget(newTarget: Float, nowMs: Long, newDurationMs: Float = defaultDurationMs) {
        val safeTarget = if (newTarget.isFinite()) newTarget else targetValue
        if (kotlin.math.abs(safeTarget - targetValue) < 1e-4f) return
        startValue = currentValue
        targetValue = safeTarget
        startTimeMs = nowMs
        durationMs = newDurationMs.coerceAtLeast(1f)
        isActive = true
    }

    fun snapTo(value: Float) {
        val safe = if (value.isFinite()) value else currentValue
        startValue = safe
        targetValue = safe
        currentValue = safe
        isActive = false
    }

    fun sample(nowMs: Long): Float {
        if (!isActive) return currentValue
        val elapsed = (nowMs - startTimeMs).coerceAtLeast(0L).toFloat()
        val rawT = (elapsed / durationMs).coerceIn(0f, 1f)
        val eased = MascotEasing.easeInOutCubic(rawT)
        currentValue = startValue + (targetValue - startValue) * eased
        if (rawT >= 1f) {
            currentValue = targetValue
            isActive = false
        }
        return currentValue
    }
}

enum class MascotRestCyclePhase {
    ACTIVE,
    REST
}

data class MascotRestCycleFrame(
    val phase: MascotRestCyclePhase,
    val breathingAmplitudeScale: Float,
    val swayAmplitudeScale: Float,
    val lookOffset: Float,
    val phaseProgress: Float
)

/**
 * Deterministic ACTIVE (3–6s) -> REST (2–4s) -> ACTIVE controller matching mascot.js.
 * During REST, sway stops completely (0f) and breathing drops to ~30% (0.30f).
 */
class MascotRestCycleController(
    seed: Long = MascotDeterministicRng.DEFAULT_SEED,
    private val initialClockMs: Long = 0L
) {
    private val rng = MascotDeterministicRng(seed)
    var phase: MascotRestCyclePhase = MascotRestCyclePhase.ACTIVE
        private set
    private var phaseStartedMs: Long = initialClockMs
    private var phaseDurationMs: Long = pickDurationMs(MascotRestCyclePhase.ACTIVE)
    private var targetLookOffset: Float = rng.nextRange(-0.08f, 0.08f)

    private fun pickDurationMs(p: MascotRestCyclePhase): Long = when (p) {
        MascotRestCyclePhase.ACTIVE -> rng.nextRange(3_000f, 6_000f).toLong()
        MascotRestCyclePhase.REST -> rng.nextRange(2_000f, 4_000f).toLong()
    }

    fun update(nowMs: Long): MascotRestCycleFrame {
        var elapsed = (nowMs - phaseStartedMs).coerceAtLeast(0L)
        while (elapsed >= phaseDurationMs) {
            phaseStartedMs += phaseDurationMs
            elapsed = (nowMs - phaseStartedMs).coerceAtLeast(0L)
            phase = if (phase == MascotRestCyclePhase.ACTIVE) {
                MascotRestCyclePhase.REST
            } else {
                targetLookOffset = rng.nextRange(-0.10f, 0.10f)
                MascotRestCyclePhase.ACTIVE
            }
            phaseDurationMs = pickDurationMs(phase)
        }
        val progress = (elapsed.toFloat() / phaseDurationMs.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
        // Smooth edge blend in first/last 15% of phase transitions so sway/breathing never snap
        val edge = when {
            progress < 0.15f -> MascotEasing.easeInOutSine(progress / 0.15f)
            progress > 0.85f -> MascotEasing.easeInOutSine((1f - progress) / 0.15f)
            else -> 1f
        }
        return if (phase == MascotRestCyclePhase.ACTIVE) {
            MascotRestCycleFrame(
                phase = MascotRestCyclePhase.ACTIVE,
                breathingAmplitudeScale = 0.30f + 0.70f * edge,
                swayAmplitudeScale = edge,
                lookOffset = targetLookOffset * kotlin.math.sin(progress * Math.PI).toFloat(),
                phaseProgress = progress
            )
        } else {
            MascotRestCycleFrame(
                phase = MascotRestCyclePhase.REST,
                breathingAmplitudeScale = 0.30f,
                swayAmplitudeScale = 0f,
                lookOffset = 0f,
                phaseProgress = progress
            )
        }
    }
}

data class MascotZzzBubbleSample(
    val index: Int,
    val progress: Float,
    val offsetX: Float,
    val offsetY: Float,
    val scale: Float,
    val opacity: Float
)

/**
 * Continuous 3-bubble staggered Zzz lifecycle (~0.6s offset, y +0.25/s, x sine wobble,
 * scale 0.4 -> 0.9, opacity 1 -> 0) synchronized with lockout countdown cadence.
 */
object MascotZzzLifecycle {
    const val BUBBLE_COUNT = 3
    const val STAGGER_SEC = 0.6f
    const val BASE_CYCLE_SEC = 2.4f
    const val RISE_SPEED_Y = 0.25f

    fun cadenceMultiplier(lockoutSeconds: Long): Float = when {
        lockoutSeconds <= 0L -> 1.0f
        lockoutSeconds > 20L -> 0.78f
        lockoutSeconds > 8L -> 0.95f
        else -> 1.18f
    }

    fun sampleBubble(index: Int, timeSec: Float, lockoutSeconds: Long = 0L): MascotZzzBubbleSample {
        val cycleSec = BASE_CYCLE_SEC / cadenceMultiplier(lockoutSeconds)
        val shifted = (timeSec + index * STAGGER_SEC).coerceAtLeast(0f)
        val progress = ((shifted % cycleSec) / cycleSec).coerceIn(0f, 1f)
        val travelSec = progress * BASE_CYCLE_SEC
        val offsetY = travelSec * RISE_SPEED_Y
        val offsetX = progress * 0.18f + kotlin.math.sin((progress * Math.PI * 2.0) + index).toFloat() * 0.045f
        val scale = 0.4f + 0.5f * progress
        val fadeIn = (progress / 0.15f).coerceIn(0f, 1f)
        val opacity = fadeIn * (1f - progress).coerceIn(0f, 1f)
        return MascotZzzBubbleSample(
            index = index,
            progress = progress,
            offsetX = offsetX,
            offsetY = offsetY,
            scale = scale,
            opacity = opacity
        )
    }

    fun sleepyMouthOpenFactor(timeSec: Float, periodSec: Float = 1.5f): Float {
        val safePeriod = periodSec.coerceIn(1.2f, 1.8f)
        val phase = ((timeSec % safePeriod) / safePeriod).coerceIn(0f, 1f)
        val pingPong = if (phase < 0.5f) phase * 2f else (1f - phase) * 2f
        return MascotEasing.easeInOutSine(pingPong)
    }
}

object MascotBlinkPolicy {
    fun blinkIntervalSec(emotion: MascotEmotion, restPhase: MascotRestCyclePhase): Float? = when (emotion) {
        MascotEmotion.SLEEPY -> null // Eyes closed while sleeping
        MascotEmotion.SURPRISED -> 1.25f // Fast surprised blink rate
        else -> if (restPhase == MascotRestCyclePhase.REST) 5.4f else 4.0f
    }
}

object MascotMotionCurves {
    const val WRONG_PIN_AMPLITUDE_RAD = 0.22f
    const val WRONG_PIN_OSCILLATIONS = 3f
    const val UNLOCK_HOLD_DURATION_MS = 1_200L

    /**
     * Wrong PIN head shake: ±0.22 rad over 3 damped oscillations with decay.
     */
    fun wrongPinHeadYaw(progress01: Float): Float {
        val p = MascotEasing.clamp01(progress01)
        val decay = 1f - p
        return kotlin.math.sin(p * Math.PI * 2.0 * WRONG_PIN_OSCILLATIONS).toFloat() *
            WRONG_PIN_AMPLITUDE_RAD * decay
    }

    /**
     * Scan shake decaying envelope (0 -> max -> 0) per scan pulse cycle.
     */
    fun scanShakeEnvelope(cycleProgress01: Float): Float {
        val p = MascotEasing.clamp01(cycleProgress01)
        val bell = kotlin.math.sin(p * Math.PI).toFloat().coerceAtLeast(0f)
        return bell * (1f - 0.35f * p)
    }

    /**
     * Tap lid pop angle in radians using easeOutBack overshoot.
     */
    fun tapLidPopAngleRad(progress01: Float, peakRad: Float = -0.85f): Float {
        val p = MascotEasing.clamp01(progress01)
        return if (p < 0.45f) {
            peakRad * MascotEasing.easeOutBack(p / 0.45f)
        } else {
            val settle = (p - 0.45f) / 0.55f
            peakRad * (1f - MascotEasing.easeInOutCubic(settle))
        }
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
        isLockedOut -> MascotEmotion.SLEEPY
        hasError -> MascotEmotion.ERROR_SHAKE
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
    fillLevel: Float = 0.35f,
    lockoutSeconds: Long = 0L,
    contentDescription: String? = null,
    onTap: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val systemAnimationsEnabled = rememberCleanAnimationsEnabled()
    val isDark = MaterialTheme.colorScheme.background == ClaudeOnyx
    val isLowRam = remember(context) { MascotFallbackPolicy.isLowRamEnvironment(context) }
    val latestOnTap by rememberUpdatedState(onTap)
    val clampedFill = if (fillLevel.isFinite()) fillLevel.coerceIn(0f, 1f) else 0.35f
    val safeLockout = lockoutSeconds.coerceAtLeast(0L)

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

    LaunchedEffect(
        webViewRef,
        isWebGlReady,
        scene,
        emotion,
        intensity,
        clampedFill,
        safeLockout,
        isDark,
        useStaticFallback
    ) {
        if (!useStaticFallback && isWebGlReady) {
            val safeIntensity = if (intensity.isFinite()) intensity.coerceIn(0.25f, 3.0f) else 1.0f
            runCatching {
                webViewRef?.evaluateJavascript(
                    "window.MascotBridge?.setScene('${scene.wireName}');" +
                        "window.MascotBridge?.setEmotion('${emotion.wireName}', $safeIntensity);" +
                        "window.MascotBridge?.setFillLevel($clampedFill);" +
                        "window.MascotBridge?.setLockoutSeconds($safeLockout);" +
                        "window.MascotBridge?.setDarkTheme(${if (isDark) "true" else "false"});",
                    null
                )
            }
        }
    }

    if (!useStaticFallback) {
        DisposableEffect(lifecycleOwner, webViewRef) {
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> {
                        runCatching {
                            webViewRef?.evaluateJavascript("window.MascotBridge?.pause();", null)
                            webViewRef?.onPause()
                        }
                    }
                    Lifecycle.Event.ON_RESUME -> {
                        runCatching {
                            webViewRef?.onResume()
                            webViewRef?.evaluateJavascript("window.MascotBridge?.resume();", null)
                        }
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
                                runCatching {
                                    webViewRef?.evaluateJavascript("window.MascotBridge?.triggerTap();", null)
                                }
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
                fillLevel = clampedFill,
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
            val startUrl = remember(scene, emotion, intensity, clampedFill, safeLockout, isDark, isLowRam, systemAnimationsEnabled) {
                val safeIntensity = if (intensity.isFinite()) intensity.coerceIn(0.25f, 3.0f) else 1.0f
                Uri.Builder()
                    .scheme("https")
                    .authority("appassets.androidplatform.net")
                    .path("/assets/mascot3d/index.html")
                    .appendQueryParameter("scene", scene.wireName)
                    .appendQueryParameter("emotion", emotion.wireName)
                    .appendQueryParameter("intensity", safeIntensity.toString())
                    .appendQueryParameter("fill", clampedFill.toString())
                    .appendQueryParameter("lockout", safeLockout.toString())
                    .appendQueryParameter("dark", if (isDark) "1" else "0")
                    .appendQueryParameter("aa", if (isLowRam) "0" else "1")
                    .appendQueryParameter("static", if (systemAnimationsEnabled) "0" else "1")
                    .build()
                    .toString()
            }

            AndroidView(
                factory = { ctx ->
                    runCatching<View> {
                        WebView(ctx).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                            setBackgroundColor(AndroidColor.TRANSPARENT)
                            setLayerType(View.LAYER_TYPE_HARDWARE, null)
                            isVerticalScrollBarEnabled = false
                            isHorizontalScrollBarEnabled = false
                            overScrollMode = View.OVER_SCROLL_NEVER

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

                                override fun onRenderProcessGone(
                                    view: WebView,
                                    detail: RenderProcessGoneDetail
                                ): Boolean {
                                    runCatching {
                                        view.stopLoading()
                                        view.removeJavascriptInterface("AndroidMascotCallback")
                                        view.destroy()
                                    }
                                    if (webViewRef === view) {
                                        webViewRef = null
                                    }
                                    webGlFailed = true
                                    return true
                                }
                            }

                            loadUrl(startUrl)
                        }.also { created ->
                            webViewRef = created
                        }
                    }.getOrElse {
                        View(ctx).apply {
                            post { webGlFailed = true }
                        }
                    }
                },
                update = { },
                onRelease = { view ->
                    runCatching {
                        (view as? WebView)?.let { webView ->
                            webView.evaluateJavascript("window.MascotBridge?.dispose();", null)
                            webView.removeJavascriptInterface("AndroidMascotCallback")
                            webView.stopLoading()
                            webView.destroy()
                        }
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
    fillLevel: Float,
    animationsEnabled: Boolean,
    systemAnimationsEnabled: Boolean,
    isDark: Boolean,
    contentDescription: String?,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val drawableRes: Int? = when {
        scene == MascotScene.GUARDIAN && (emotion == MascotEmotion.IDLE || emotion == MascotEmotion.INVITING_WAVE) ->
            R.drawable.safe_3d_guardian
        scene == MascotScene.CLAWY && emotion == MascotEmotion.CURIOUS_SCANNING ->
            if (animationsEnabled && systemAnimationsEnabled) R.drawable.clean_3d_scanning_anim else R.drawable.clean_3d_scanning
        scene == MascotScene.CLAWY && emotion == MascotEmotion.PROUD ->
            if (animationsEnabled && systemAnimationsEnabled) R.drawable.clean_3d_all_clean_anim else R.drawable.clean_3d_all_clean
        else -> null
    }
    val canLoadDrawable = remember(context, drawableRes) {
        drawableRes != null && runCatching {
            ContextCompat.getDrawable(context, drawableRes) != null
        }.getOrDefault(false)
    }

    if (drawableRes != null && canLoadDrawable) {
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
            fillLevel = fillLevel,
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
    intensity: Float = 1.0f,
    fillLevel: Float = 0.35f
) {
    val bobOffset = if (animationsEnabled && emotion != MascotEmotion.SLEEPY) {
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

    // Orange-free palette: Emoji Yellow #FFD966 (smiley face only), Cobalt Blue, Emerald Green, Crimson Red, Gunmetal/Slate
    val lobsterRed = Color(0xFFD32F2F)
    val lobsterDeep = Color(0xFFB71C1C)
    val smileyYellow = Color(0xFFFFD966)
    val smileyRim = Color(0xFFE5B842)
    val smileyBlush = Color(0xFFFDA4AF)
    val smileyInk = Color(0xFF1F2937)
    val cobalt = if (isDark) Color(0xFF60A5FA) else Color(0xFF2563EB)
    val cobaltDeep = if (isDark) Color(0xFF2563EB) else Color(0xFF1D4ED8)
    val emerald = if (isDark) Color(0xFF4ADE80) else Color(0xFF2E7D5B)
    val crimson = if (isDark) Color(0xFFF87171) else Color(0xFFC62828)
    val sweatBlue = Color(0xFF38BDF8)
    val slateMuted = if (isDark) Color(0xFF94A3B8) else Color(0xFF64748B)
    val gunmetal = if (isDark) Color(0xFF334155) else Color(0xFF1E293B)
    val visorBg = if (isDark) Color(0xFF1E293B) else Color(0xFF0F172A)
    val eyeWhite = Color(0xFFFFFFFF)
    val pupilInk = Color(0xFF0F172A)
    val clampedFill = if (fillLevel.isFinite()) fillLevel.coerceIn(0f, 1f) else 0.35f

    val accent = when (emotion) {
        MascotEmotion.ERROR_SHAKE, MascotEmotion.WORRIED -> crimson
        MascotEmotion.JOYFUL, MascotEmotion.PROUD, MascotEmotion.UNLOCKED -> emerald
        MascotEmotion.SAD, MascotEmotion.SLEEPY -> slateMuted
        else -> cobalt
    }

    val dimmedAlpha = if (emotion == MascotEmotion.SLEEPY) 0.72f else 1f

    Canvas(
        modifier = modifier
            .alpha(dimmedAlpha)
            .graphicsLayer {
                translationY = bobOffset
            }
    ) {
        val w = this.size.width
        val h = this.size.height
        val cx = w / 2f
        val cy = h / 2f

        when (scene) {
            MascotScene.SMILEY -> {
                val headOffsetY = if (emotion == MascotEmotion.SLEEPY) h * 0.05f else 0f
                val headR = w * 0.36f
                // Soft rim and single rounded emoji head (#FFD966)
                drawCircle(
                    color = smileyYellow,
                    radius = headR,
                    center = Offset(cx, cy + headOffsetY)
                )
                drawCircle(
                    color = smileyRim,
                    radius = headR,
                    center = Offset(cx, cy + headOffsetY),
                    style = Stroke(width = w * 0.03f)
                )
                // Subtle rose blush cheeks
                drawOval(
                    color = smileyBlush.copy(alpha = 0.42f),
                    topLeft = Offset(cx - w * 0.25f, cy + headOffsetY + h * 0.02f),
                    size = Size(w * 0.12f, h * 0.07f)
                )
                drawOval(
                    color = smileyBlush.copy(alpha = 0.42f),
                    topLeft = Offset(cx + w * 0.13f, cy + headOffsetY + h * 0.02f),
                    size = Size(w * 0.12f, h * 0.07f)
                )

                val eyeY = cy + headOffsetY - h * 0.06f
                val eyeStroke = w * 0.042f
                when (emotion) {
                    MascotEmotion.UNLOCKED -> {
                        // Happy ^^ curved eyes
                        listOf(-0.12f, 0.12f).forEach { dx ->
                            drawArc(
                                color = smileyInk,
                                startAngle = 200f,
                                sweepAngle = 140f,
                                useCenter = false,
                                topLeft = Offset(cx + w * dx - w * 0.065f, eyeY - h * 0.035f),
                                size = Size(w * 0.13f, h * 0.10f),
                                style = Stroke(width = eyeStroke, cap = StrokeCap.Round)
                            )
                        }
                        // Big celebratory smile
                        drawArc(
                            color = smileyInk,
                            startAngle = 15f,
                            sweepAngle = 150f,
                            useCenter = false,
                            topLeft = Offset(cx - w * 0.17f, cy + headOffsetY - h * 0.01f),
                            size = Size(w * 0.34f, h * 0.21f),
                            style = Stroke(width = eyeStroke * 1.1f, cap = StrokeCap.Round)
                        )
                    }
                    MascotEmotion.SLEEPY -> {
                        // Closed downward eyelids
                        listOf(-0.12f, 0.12f).forEach { dx ->
                            drawArc(
                                color = smileyInk,
                                startAngle = 20f,
                                sweepAngle = 140f,
                                useCenter = false,
                                topLeft = Offset(cx + w * dx - w * 0.065f, eyeY - h * 0.02f),
                                size = Size(w * 0.13f, h * 0.07f),
                                style = Stroke(width = eyeStroke * 0.9f, cap = StrokeCap.Round)
                            )
                        }
                        // Soft resting mouth
                        drawLine(
                            color = smileyInk,
                            start = Offset(cx - w * 0.07f, cy + headOffsetY + h * 0.13f),
                            end = Offset(cx + w * 0.07f, cy + headOffsetY + h * 0.13f),
                            strokeWidth = eyeStroke * 0.85f,
                            cap = StrokeCap.Round
                        )
                        // Floating Zzz bubbles
                        drawCircle(color = slateMuted, radius = w * 0.032f, center = Offset(cx + w * 0.28f, cy - h * 0.22f))
                        drawCircle(color = slateMuted, radius = w * 0.044f, center = Offset(cx + w * 0.36f, cy - h * 0.32f))
                    }
                    MascotEmotion.ERROR_SHAKE -> {
                        // Disapprove eyes + furrowed brows + frown
                        listOf(-0.12f, 0.12f).forEach { dx ->
                            drawCircle(
                                color = smileyInk,
                                radius = w * 0.044f,
                                center = Offset(cx + w * dx, eyeY)
                            )
                        }
                        drawLine(
                            color = smileyInk,
                            start = Offset(cx - w * 0.19f, eyeY - h * 0.10f),
                            end = Offset(cx - w * 0.06f, eyeY - h * 0.05f),
                            strokeWidth = eyeStroke * 0.85f,
                            cap = StrokeCap.Round
                        )
                        drawLine(
                            color = smileyInk,
                            start = Offset(cx + w * 0.19f, eyeY - h * 0.10f),
                            end = Offset(cx + w * 0.06f, eyeY - h * 0.05f),
                            strokeWidth = eyeStroke * 0.85f,
                            cap = StrokeCap.Round
                        )
                        drawArc(
                            color = smileyInk,
                            startAngle = 205f,
                            sweepAngle = 130f,
                            useCenter = false,
                            topLeft = Offset(cx - w * 0.15f, cy + headOffsetY + h * 0.09f),
                            size = Size(w * 0.30f, h * 0.16f),
                            style = Stroke(width = eyeStroke, cap = StrokeCap.Round)
                        )
                    }
                    else -> {
                        // Neutral / typing attentive eyes + subtle warm smile
                        val lookOffsetX = if (emotion == MascotEmotion.TYPING) w * 0.015f else 0f
                        val lookOffsetY = if (emotion == MascotEmotion.TYPING) h * 0.02f else 0f
                        listOf(-0.12f, 0.12f).forEach { dx ->
                            drawCircle(
                                color = smileyInk,
                                radius = w * 0.048f,
                                center = Offset(cx + w * dx + lookOffsetX, eyeY + lookOffsetY)
                            )
                            drawCircle(
                                color = Color.White,
                                radius = w * 0.016f,
                                center = Offset(cx + w * dx + lookOffsetX - w * 0.015f, eyeY + lookOffsetY - h * 0.015f)
                            )
                        }
                        drawArc(
                            color = smileyInk,
                            startAngle = 22f,
                            sweepAngle = 136f,
                            useCenter = false,
                            topLeft = Offset(cx - w * 0.14f, cy + headOffsetY + h * 0.03f),
                            size = Size(w * 0.28f, h * 0.14f),
                            style = Stroke(width = eyeStroke * 0.95f, cap = StrokeCap.Round)
                        )
                    }
                }
            }

            MascotScene.BIN -> {
                // Cobalt + Gunmetal cylindrical recycle bin (orange-free)
                val binLeft = cx - w * 0.23f
                val binWidth = w * 0.46f
                val binTop = cy - h * 0.11f
                val binHeight = h * 0.44f
                val effectiveFill = when (emotion) {
                    MascotEmotion.PROUD -> 0.02f
                    MascotEmotion.JOYFUL -> 0.05f
                    else -> clampedFill
                }
                val lidTiltedOpen = effectiveFill < 0.10f ||
                    emotion == MascotEmotion.PROUD ||
                    emotion == MascotEmotion.JOYFUL ||
                    emotion == MascotEmotion.CURIOUS_SCANNING ||
                    effectiveFill >= 0.90f

                // Crumpled papers inside/at rim based on fillLevel
                val paperLight = if (isDark) Color(0xFFE2E8F0) else Color(0xFFF8FAFC)
                val paperMid = if (isDark) Color(0xFFCBD5E1) else Color(0xFFDBEAFE)
                val paperCount = when {
                    effectiveFill < 0.10f -> 0
                    effectiveFill < 0.40f -> 2
                    effectiveFill < 0.70f -> 4
                    effectiveFill < 0.90f -> 6
                    else -> 8
                }
                val paperOffsets = listOf(
                    Offset(-0.09f, 0.21f),
                    Offset(0.08f, 0.22f),
                    Offset(-0.10f, 0.11f),
                    Offset(0.09f, 0.10f),
                    Offset(0.00f, 0.01f),
                    Offset(-0.11f, -0.04f),
                    Offset(0.09f, -0.10f),
                    Offset(-0.02f, -0.14f)
                )
                for (i in 0 until paperCount) {
                    val off = paperOffsets[i]
                    drawCircle(
                        color = if (i % 2 == 0) paperLight else paperMid,
                        radius = w * 0.068f,
                        center = Offset(cx + w * off.x, cy + h * off.y)
                    )
                }

                // Bin body (tapered rounded canister)
                val bodyPath = Path().apply {
                    moveTo(binLeft, binTop)
                    lineTo(binLeft + binWidth, binTop)
                    lineTo(binLeft + binWidth * 0.90f, binTop + binHeight)
                    lineTo(binLeft + binWidth * 0.10f, binTop + binHeight)
                    close()
                }
                drawPath(path = bodyPath, color = cobalt)
                drawPath(
                    path = bodyPath,
                    color = cobaltDeep,
                    style = Stroke(width = w * 0.028f)
                )

                // Front recycle emblem on bin (three clean chevrons / circle ring)
                drawCircle(
                    color = Color.White.copy(alpha = 0.90f),
                    radius = w * 0.095f,
                    center = Offset(cx, binTop + binHeight * 0.54f),
                    style = Stroke(width = w * 0.026f, cap = StrokeCap.Round)
                )
                drawCircle(
                    color = emerald,
                    radius = w * 0.032f,
                    center = Offset(cx, binTop + binHeight * 0.54f)
                )

                // Bin rim collar
                drawRoundRect(
                    color = gunmetal,
                    topLeft = Offset(binLeft - w * 0.025f, binTop - h * 0.03f),
                    size = Size(binWidth + w * 0.05f, h * 0.055f),
                    cornerRadius = CornerRadius(w * 0.03f, w * 0.03f)
                )

                // Lid (open/tilted vs closed)
                val lidShiftY = if (lidTiltedOpen) -h * 0.14f else -h * 0.045f
                val lidShiftX = if (lidTiltedOpen) -w * 0.04f else 0f
                drawRoundRect(
                    color = gunmetal,
                    topLeft = Offset(binLeft - w * 0.03f + lidShiftX, binTop + lidShiftY),
                    size = Size(binWidth + w * 0.06f, h * 0.06f),
                    cornerRadius = CornerRadius(w * 0.03f, w * 0.03f)
                )
                drawRoundRect(
                    color = cobalt,
                    topLeft = Offset(cx - w * 0.07f + lidShiftX, binTop + lidShiftY - h * 0.038f),
                    size = Size(w * 0.14f, h * 0.04f),
                    cornerRadius = CornerRadius(w * 0.02f, w * 0.02f)
                )

                // Sparkles when empty / proud / joyful
                if (effectiveFill < 0.10f || emotion == MascotEmotion.PROUD || emotion == MascotEmotion.JOYFUL) {
                    drawCircle(color = emerald, radius = w * 0.032f, center = Offset(cx - w * 0.28f, cy - h * 0.26f))
                    drawCircle(color = cobalt, radius = w * 0.028f, center = Offset(cx + w * 0.29f, cy - h * 0.24f))
                }

                // Overflow alert dot when >= 90% or worried
                if (effectiveFill >= 0.90f || emotion == MascotEmotion.WORRIED) {
                    drawCircle(color = crimson, radius = w * 0.048f, center = Offset(cx + w * 0.27f, cy - h * 0.26f))
                }

                // Zzz indicator when sleepy
                if (emotion == MascotEmotion.SLEEPY) {
                    drawCircle(color = slateMuted, radius = w * 0.028f, center = Offset(cx + w * 0.26f, cy - h * 0.24f))
                    drawCircle(color = slateMuted, radius = w * 0.038f, center = Offset(cx + w * 0.33f, cy - h * 0.32f))
                }
            }

            MascotScene.CLAWY -> {
                val clawLift = when (emotion) {
                    MascotEmotion.JOYFUL, MascotEmotion.PROUD, MascotEmotion.SURPRISED -> -h * 0.08f
                    MascotEmotion.SAD, MascotEmotion.SLEEPY -> h * 0.05f
                    else -> 0f
                }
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
                drawCircle(
                    color = lobsterRed,
                    radius = w * 0.25f,
                    center = Offset(cx, cy + h * 0.04f)
                )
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
                if (emotion == MascotEmotion.WORRIED) {
                    drawCircle(
                        color = sweatBlue,
                        radius = w * 0.042f,
                        center = Offset(cx + w * 0.23f, cy - h * 0.14f)
                    )
                }
                if (emotion == MascotEmotion.SLEEPY) {
                    drawCircle(color = slateMuted, radius = w * 0.028f, center = Offset(cx + w * 0.26f, cy - h * 0.24f))
                    drawCircle(color = slateMuted, radius = w * 0.038f, center = Offset(cx + w * 0.33f, cy - h * 0.32f))
                }
                drawCircle(
                    color = accent,
                    radius = w * 0.052f,
                    center = Offset(cx + w * 0.26f, cy - h * 0.26f)
                )
            }

            MascotScene.GUARDIAN -> {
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
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.08f),
                    topLeft = Offset(cx - w * 0.18f, cy - h * 0.11f),
                    size = Size(w * 0.36f, h * 0.18f),
                    cornerRadius = CornerRadius(w * 0.09f, w * 0.09f)
                )
                val eyeR = if (emotion == MascotEmotion.SLEEPY) w * 0.022f else w * 0.040f
                drawCircle(color = accent, radius = eyeR, center = Offset(cx - w * 0.075f, cy - h * 0.02f))
                drawCircle(color = accent, radius = eyeR, center = Offset(cx + w * 0.075f, cy - h * 0.02f))
                drawCircle(color = accent.copy(alpha = 0.9f), radius = w * 0.045f, center = Offset(cx, cy + h * 0.16f))
            }
        }
    }
}
