package com.example.ui.filemanager

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Backspace
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.core.filemanager.PinStrength
import com.example.core.filemanager.PinVerifyResult
import com.example.core.filemanager.VaultAuthManager
import com.example.ui.mascot.MascotEmotionMapper
import com.example.ui.mascot.MascotScene
import com.example.ui.mascot.MascotView
import com.example.ui.theme.ClaudeOnyx
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private enum class PinStage {
    VERIFY_UNLOCK,
    CREATE_NEW,
    CONFIRM_NEW
}

object BiometricVaultHelper {
    fun canUseBiometric(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return false
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val bm = context.getSystemService(BiometricManager::class.java) ?: return false
                val res = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    bm.canAuthenticate(
                        BiometricManager.Authenticators.BIOMETRIC_STRONG or
                            BiometricManager.Authenticators.BIOMETRIC_WEAK
                    )
                } else {
                    @Suppress("DEPRECATION")
                    bm.canAuthenticate()
                }
                res == BiometricManager.BIOMETRIC_SUCCESS
            } else {
                context.packageManager.hasSystemFeature(PackageManager.FEATURE_FINGERPRINT)
            }
        }.getOrDefault(false)
    }

    fun launchPrompt(
        context: Context,
        title: String,
        subtitle: String,
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            onError("Biometric unlock requires Android 9 or newer")
            return
        }
        val activity = context.findActivity() ?: context
        runCatching {
            val executor = activity.mainExecutor
            val prompt = BiometricPrompt.Builder(activity)
                .setTitle(title)
                .setSubtitle(subtitle)
                .setNegativeButton("Use PIN", executor) { _, _ -> }
                .build()
            prompt.authenticate(
                CancellationSignal(),
                executor,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
                        onSuccess()
                    }

                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                        // Error code 13 == BiometricPrompt.BIOMETRIC_ERROR_NEGATIVE_BUTTON (added in API 29)
                        if (errorCode != BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED &&
                            errorCode != BiometricPrompt.BIOMETRIC_ERROR_CANCELED &&
                            errorCode != 13
                        ) {
                            onError(errString?.toString().orEmpty().ifBlank { "Biometric unavailable" })
                        }
                    }

                    override fun onAuthenticationFailed() {
                        onError("Fingerprint not recognized")
                    }
                }
            )
        }.onFailure { err ->
            onError(err.message ?: "Unable to start biometric prompt")
        }
    }

    private tailrec fun Context.findActivity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }
}

@Composable
fun SafePinLockView(
    authManager: VaultAuthManager,
    isMaximized: Boolean,
    encryptedCount: Int,
    onUnlocked: () -> Unit,
    modifier: Modifier = Modifier,
    is3dAnimationsEnabled: Boolean = true
) {
    val context = LocalContext.current
    val isDark = MaterialTheme.colorScheme.background == ClaudeOnyx
    val errorColor = if (isDark) Color(0xFFEF9A9A) else Color(0xFFC62828)
    val warnColor = if (isDark) Color(0xFFE8A55A) else Color(0xFFB57224)
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    val hasExistingPin = remember(authManager) { authManager.isPinSet() }
    val canBiometric = remember(context, authManager) {
        hasExistingPin && BiometricVaultHelper.canUseBiometric(context) && authManager.isBiometricEnabled()
    }
    var stage by remember { mutableStateOf(if (hasExistingPin) PinStage.VERIFY_UNLOCK else PinStage.CREATE_NEW) }
    var enteredPin by remember { mutableStateOf("") }
    var pendingNewPin by remember { mutableStateOf("") }
    var weakPinHint by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var lockoutSeconds by remember { mutableIntStateOf(authManager.remainingLockoutSeconds()) }
    var isBusy by remember { mutableStateOf(false) }
    var isUnlockedMoment by remember { mutableStateOf(false) }
    var showForgotPinDialog by remember { mutableStateOf(false) }

    val shakeOffset = remember { Animatable(0f) }

    LaunchedEffect(lockoutSeconds) {
        if (lockoutSeconds > 0) {
            delay(1000L)
            lockoutSeconds = authManager.remainingLockoutSeconds()
            if (lockoutSeconds == 0) errorMessage = null
        }
    }

    fun triggerShake(message: String) {
        errorMessage = message
        enteredPin = ""
        runCatching { haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
        scope.launch {
            listOf(-18f, 18f, -12f, 12f, -6f, 0f).forEach { target ->
                shakeOffset.animateTo(target, tween(42))
            }
        }
    }

    fun completeUnlock() {
        isUnlockedMoment = true
        scope.launch {
            if (is3dAnimationsEnabled) delay(120L)
            onUnlocked()
        }
    }

    fun onDigitTap(digit: String) {
        if (lockoutSeconds > 0 || isBusy || isUnlockedMoment) return
        if (enteredPin.length >= VaultAuthManager.PIN_LENGTH) return
        runCatching { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
        errorMessage = null
        val next = enteredPin + digit
        enteredPin = next

        if (next.length == VaultAuthManager.PIN_LENGTH) {
            when (stage) {
                PinStage.VERIFY_UNLOCK -> {
                    isBusy = true
                    scope.launch {
                        val result = withContext(Dispatchers.Default) {
                            runCatching { authManager.verifyPin(next) }
                        }
                        isBusy = false
                        result.onSuccess { verifyResult ->
                            when (verifyResult) {
                                is PinVerifyResult.Success -> completeUnlock()
                                is PinVerifyResult.Mismatch -> {
                                    triggerShake("Incorrect PIN (${verifyResult.remainingAttempts} ${if (verifyResult.remainingAttempts == 1) "try" else "tries"} left)")
                                }
                                is PinVerifyResult.LockedOut -> {
                                    lockoutSeconds = verifyResult.remainingSeconds
                                    triggerShake("Locked for ${verifyResult.remainingSeconds}s")
                                }
                            }
                        }.onFailure {
                            triggerShake("Could not verify PIN. Try again")
                        }
                    }
                }
                PinStage.CREATE_NEW -> {
                    weakPinHint = when (authManager.checkPinStrength(next)) {
                        PinStrength.WEAK_REPEATED -> "Tip: Avoid repeated digits like $next"
                        PinStrength.WEAK_SEQUENTIAL -> "Tip: Avoid simple sequences like $next"
                        PinStrength.STRONG -> null
                    }
                    pendingNewPin = next
                    enteredPin = ""
                    stage = PinStage.CONFIRM_NEW
                }
                PinStage.CONFIRM_NEW -> {
                    if (next == pendingNewPin) {
                        isBusy = true
                        scope.launch {
                            val ok = withContext(Dispatchers.Default) {
                                runCatching { authManager.setupPin(next) }.getOrDefault(false)
                            }
                            isBusy = false
                            if (ok) {
                                completeUnlock()
                            } else {
                                triggerShake("Could not save PIN. Try again")
                            }
                        }
                    } else {
                        pendingNewPin = ""
                        weakPinHint = null
                        stage = PinStage.CREATE_NEW
                        triggerShake("PINs did not match. Try again")
                    }
                }
            }
        }
    }

    val title = when (stage) {
        PinStage.VERIFY_UNLOCK -> "Unlock Private Safe"
        PinStage.CREATE_NEW -> "Create Safe PIN"
        PinStage.CONFIRM_NEW -> "Confirm Safe PIN"
    }
    val subtitle = when (stage) {
        PinStage.VERIFY_UNLOCK -> if (encryptedCount > 0) {
            "$encryptedCount ${if (encryptedCount == 1) "item" else "items"} stored inside your encrypted vault"
        } else {
            "Enter your 4-digit PIN to open protected storage"
        }
        PinStage.CREATE_NEW -> "Set a 4-digit PIN to guard your encrypted files"
        PinStage.CONFIRM_NEW -> "Re-enter your 4-digit PIN to confirm"
    }

    val guardianEmotion = remember(enteredPin.length, errorMessage, lockoutSeconds, isUnlockedMoment) {
        MascotEmotionMapper.fromSafePinState(
            enteredDigits = enteredPin.length,
            hasError = errorMessage != null,
            isLockedOut = lockoutSeconds > 0,
            isUnlocked = isUnlockedMoment
        )
    }

    val cardBg = if (isDark) Color(0xFF1E1D1B) else MaterialTheme.colorScheme.surface
    val cardBorder = if (isDark) Color(0xFF33302B) else MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)
    val emblemBg = if (isDark) Color(0xFF282622) else Color(0xFFF6F2EC)

    Box(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = if (isMaximized) 20.dp else 10.dp, vertical = 14.dp)
            .testTag("fm_safe_pin_lock"),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(if (isMaximized) 26.dp else 22.dp),
            color = cardBg,
            border = BorderStroke(1.dp, cardBorder),
            shadowElevation = if (isDark) 0.dp else 3.dp,
            modifier = Modifier.widthIn(max = 384.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = if (isMaximized) 24.dp else 16.dp, vertical = if (isMaximized) 24.dp else 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Surface(
                    shape = RoundedCornerShape(if (isMaximized) 24.dp else 20.dp),
                    color = emblemBg,
                    border = BorderStroke(
                        1.dp,
                        MaterialTheme.colorScheme.primary.copy(alpha = if (isDark) 0.36f else 0.25f)
                    ),
                    modifier = Modifier.size(if (isMaximized) 86.dp else 72.dp)
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                        MascotView(
                            scene = MascotScene.GUARDIAN,
                            emotion = guardianEmotion,
                            is3dEnabled = is3dAnimationsEnabled,
                            size = if (isMaximized) 78.dp else 66.dp,
                            contentDescription = "Private Safe guardian"
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = title,
                    fontFamily = FontFamily.Serif,
                    fontSize = if (isMaximized) 22.sp else 18.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(4.dp))

                Text(
                    text = subtitle,
                    fontSize = if (isMaximized) 12.5.sp else 11.5.sp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.68f),
                    textAlign = TextAlign.Center,
                    lineHeight = 17.sp
                )

                Spacer(modifier = Modifier.height(18.dp))

                // 4 animated PIN Dots with shake animation
                Row(
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.offset { IntOffset(shakeOffset.value.roundToInt(), 0) }
                ) {
                    repeat(VaultAuthManager.PIN_LENGTH) { idx ->
                        val filled = idx < enteredPin.length
                        val dotSize by animateDpAsState(
                            targetValue = if (filled) 16.dp else 13.dp,
                            animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                            label = "pin_dot_size_$idx"
                        )
                        val dotColor by animateColorAsState(
                            targetValue = when {
                                errorMessage != null -> errorColor
                                filled -> MaterialTheme.colorScheme.primary
                                else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
                            },
                            animationSpec = spring(stiffness = Spring.StiffnessMedium),
                            label = "pin_dot_$idx"
                        )
                        Box(
                            modifier = Modifier
                                .size(dotSize)
                                .clip(CircleShape)
                                .background(dotColor)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                if (stage == PinStage.CONFIRM_NEW && weakPinHint != null && errorMessage == null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = weakPinHint!!,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = warnColor
                        )
                        TextButton(
                            onClick = {
                                pendingNewPin = ""
                                enteredPin = ""
                                weakPinHint = null
                                stage = PinStage.CREATE_NEW
                            },
                            modifier = Modifier.heightIn(min = 36.dp)
                        ) {
                            Text("Change", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                } else {
                    Text(
                        text = when {
                            lockoutSeconds > 0 -> "Locked for ${lockoutSeconds}s due to failed attempts"
                            errorMessage != null -> errorMessage!!
                            else -> " "
                        },
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = errorColor,
                        textAlign = TextAlign.Center
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Tactile Numeric Keypad (56dp+ targets)
                val keyRows = listOf(
                    listOf("1", "2", "3"),
                    listOf("4", "5", "6"),
                    listOf("7", "8", "9"),
                    listOf("CLR", "0", "DEL")
                )

                Column(
                    verticalArrangement = Arrangement.spacedBy(if (isMaximized) 10.dp else 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    keyRows.forEach { row ->
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(if (isMaximized) 16.dp else 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            row.forEach { key ->
                                PinKeypadButton(
                                    label = key,
                                    compact = !isMaximized,
                                    enabled = !isBusy && lockoutSeconds == 0 && !isUnlockedMoment,
                                    onClick = {
                                        when (key) {
                                            "CLR" -> {
                                                enteredPin = ""
                                                errorMessage = null
                                            }
                                            "DEL" -> {
                                                if (enteredPin.isNotEmpty()) {
                                                    enteredPin = enteredPin.dropLast(1)
                                                }
                                            }
                                            else -> onDigitTap(key)
                                        }
                                    }
                                )
                            }
                        }
                    }
                }

                if (canBiometric && stage == PinStage.VERIFY_UNLOCK && lockoutSeconds == 0) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Surface(
                        onClick = {
                            BiometricVaultHelper.launchPrompt(
                                context = context,
                                title = "Unlock Private Safe",
                                subtitle = "Verify your fingerprint to open encrypted storage",
                                onSuccess = { completeUnlock() },
                                onError = { msg -> errorMessage = msg }
                            )
                        },
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = if (isDark) 0.16f else 0.10f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("fm_safe_biometric_button")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Fingerprint,
                                contentDescription = "Unlock with fingerprint",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Use biometrics",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }

                if (stage == PinStage.VERIFY_UNLOCK) {
                    Spacer(modifier = Modifier.height(4.dp))
                    TextButton(
                        onClick = { showForgotPinDialog = true },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("fm_safe_forgot_pin_btn")
                    ) {
                        Text(
                            text = "Forgot PIN?",
                            fontSize = 12.5.sp,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f)
                        )
                    }
                } else {
                    Spacer(modifier = Modifier.height(14.dp))
                }

                val badgeTint = if (isDark) Color(0xFF56C288) else Color(0xFF2E7D5B)
                Surface(
                    shape = CircleShape,
                    color = badgeTint.copy(alpha = if (isDark) 0.14f else 0.09f),
                    border = BorderStroke(0.8.dp, badgeTint.copy(alpha = 0.25f))
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.VerifiedUser,
                            contentDescription = null,
                            tint = badgeTint,
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "AES-256-GCM File Encryption",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = badgeTint
                        )
                    }
                }
            }
        }
    }

    if (showForgotPinDialog) {
        AlertDialog(
            onDismissRequest = { showForgotPinDialog = false },
            icon = {
                Icon(
                    imageVector = Icons.Outlined.Info,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
            },
            title = { Text("Forgot your Private Safe PIN?", fontWeight = FontWeight.SemiBold) },
            text = {
                Text(
                    "File Claw hashes your PIN locally with PBKDF2-SHA256 and encrypts every vault file with AES-256-GCM backed by Android Keystore.\n\nFor privacy, there is no plaintext backup or master override PIN. If biometric unlock is enabled on this device, you can still unlock with your fingerprint.",
                    fontSize = 13.5.sp,
                    lineHeight = 19.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = { showForgotPinDialog = false },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                ) {
                    Text("Got it")
                }
            }
        )
    }
}

@Composable
private fun PinKeypadButton(
    label: String,
    compact: Boolean,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val isDark = MaterialTheme.colorScheme.background == ClaudeOnyx
    val isAction = label == "CLR" || label == "DEL"
    val btnSize = if (compact) 56.dp else 64.dp
    val digitBg = if (isDark) Color(0xFF292724) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
    val digitBorder = if (isDark) Color(0xFF3A3631) else MaterialTheme.colorScheme.outline.copy(alpha = 0.50f)

    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale = if (isPressed && enabled) 0.94f else 1f

    Surface(
        shape = CircleShape,
        color = if (isAction) Color.Transparent else digitBg,
        border = if (isAction) null else BorderStroke(0.9.dp, digitBorder),
        modifier = Modifier
            .size(btnSize)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(CircleShape)
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                onClick = onClick
            )
            .testTag("fm_pin_key_$label")
    ) {
        Box(contentAlignment = Alignment.Center) {
            when (label) {
                "DEL" -> Icon(
                    imageVector = Icons.AutoMirrored.Outlined.Backspace,
                    contentDescription = "Backspace",
                    tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.78f),
                    modifier = Modifier.size(if (compact) 18.dp else 20.dp)
                )
                "CLR" -> Text(
                    text = "Clear",
                    fontSize = if (compact) 12.sp else 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.68f)
                )
                else -> Text(
                    text = label,
                    fontSize = if (compact) 19.sp else 22.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

@Composable
fun SafePinAuthDialog(
    authManager: VaultAuthManager,
    title: String = "Unlock Private Safe",
    subtitle: String = "Enter your 4-digit PIN to authorize moving files into encrypted storage",
    is3dAnimationsEnabled: Boolean = true,
    onDismiss: () -> Unit,
    onAuthenticated: () -> Unit
) {
    val context = LocalContext.current
    val isDark = MaterialTheme.colorScheme.background == ClaudeOnyx
    val errorColor = if (isDark) Color(0xFFEF9A9A) else Color(0xFFC62828)
    val warnColor = if (isDark) Color(0xFFE8A55A) else Color(0xFFB57224)
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    val hasExistingPin = remember(authManager) { authManager.isPinSet() }
    val canBiometric = remember(context, authManager) {
        hasExistingPin && BiometricVaultHelper.canUseBiometric(context) && authManager.isBiometricEnabled()
    }
    var stage by remember { mutableStateOf(if (hasExistingPin) PinStage.VERIFY_UNLOCK else PinStage.CREATE_NEW) }
    var enteredPin by remember { mutableStateOf("") }
    var pendingNewPin by remember { mutableStateOf("") }
    var weakPinHint by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var lockoutSeconds by remember { mutableIntStateOf(authManager.remainingLockoutSeconds()) }
    var isBusy by remember { mutableStateOf(false) }
    var isUnlockedMoment by remember { mutableStateOf(false) }

    val shakeOffset = remember { Animatable(0f) }

    LaunchedEffect(lockoutSeconds) {
        if (lockoutSeconds > 0) {
            delay(1000L)
            lockoutSeconds = authManager.remainingLockoutSeconds()
            if (lockoutSeconds == 0) errorMessage = null
        }
    }

    fun triggerShake(message: String) {
        errorMessage = message
        enteredPin = ""
        runCatching { haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
        scope.launch {
            listOf(-16f, 16f, -10f, 10f, -5f, 0f).forEach { target ->
                shakeOffset.animateTo(target, tween(40))
            }
        }
    }

    fun completeAuth() {
        isUnlockedMoment = true
        scope.launch {
            if (is3dAnimationsEnabled) delay(100L)
            onAuthenticated()
        }
    }

    fun onDigitTap(digit: String) {
        if (lockoutSeconds > 0 || isBusy || isUnlockedMoment) return
        if (enteredPin.length >= VaultAuthManager.PIN_LENGTH) return
        runCatching { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
        errorMessage = null
        val next = enteredPin + digit
        enteredPin = next

        if (next.length == VaultAuthManager.PIN_LENGTH) {
            when (stage) {
                PinStage.VERIFY_UNLOCK -> {
                    isBusy = true
                    scope.launch {
                        val result = withContext(Dispatchers.Default) {
                            runCatching { authManager.verifyPin(next) }
                        }
                        isBusy = false
                        result.onSuccess { verifyResult ->
                            when (verifyResult) {
                                is PinVerifyResult.Success -> completeAuth()
                                is PinVerifyResult.Mismatch -> {
                                    triggerShake("Incorrect PIN (${verifyResult.remainingAttempts} ${if (verifyResult.remainingAttempts == 1) "try" else "tries"} left)")
                                }
                                is PinVerifyResult.LockedOut -> {
                                    lockoutSeconds = verifyResult.remainingSeconds
                                    triggerShake("Locked for ${verifyResult.remainingSeconds}s")
                                }
                            }
                        }.onFailure {
                            triggerShake("Could not verify PIN. Try again")
                        }
                    }
                }
                PinStage.CREATE_NEW -> {
                    weakPinHint = when (authManager.checkPinStrength(next)) {
                        PinStrength.WEAK_REPEATED -> "Tip: Avoid repeated digits"
                        PinStrength.WEAK_SEQUENTIAL -> "Tip: Avoid simple sequences"
                        PinStrength.STRONG -> null
                    }
                    pendingNewPin = next
                    enteredPin = ""
                    stage = PinStage.CONFIRM_NEW
                }
                PinStage.CONFIRM_NEW -> {
                    if (next == pendingNewPin) {
                        isBusy = true
                        scope.launch {
                            val ok = withContext(Dispatchers.Default) {
                                runCatching { authManager.setupPin(next) }.getOrDefault(false)
                            }
                            isBusy = false
                            if (ok) {
                                completeAuth()
                            } else {
                                triggerShake("Could not save PIN. Try again")
                            }
                        }
                    } else {
                        pendingNewPin = ""
                        weakPinHint = null
                        stage = PinStage.CREATE_NEW
                        triggerShake("PINs did not match. Try again")
                    }
                }
            }
        }
    }

    val dialogTitle = when (stage) {
        PinStage.VERIFY_UNLOCK -> title
        PinStage.CREATE_NEW -> "Set Private Safe PIN"
        PinStage.CONFIRM_NEW -> "Confirm Safe PIN"
    }
    val dialogSubtitle = when (stage) {
        PinStage.VERIFY_UNLOCK -> subtitle
        PinStage.CREATE_NEW -> "Create a 4-digit PIN before encrypting files into Private Safe"
        PinStage.CONFIRM_NEW -> "Re-enter your 4-digit PIN to confirm"
    }
    val guardianEmotion = remember(enteredPin.length, errorMessage, lockoutSeconds, isUnlockedMoment) {
        MascotEmotionMapper.fromSafePinState(
            enteredDigits = enteredPin.length,
            hasError = errorMessage != null,
            isLockedOut = lockoutSeconds > 0,
            isUnlocked = isUnlockedMoment
        )
    }

    Dialog(onDismissRequest = { if (!isBusy) onDismiss() }) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
            modifier = Modifier
                .widthIn(max = 360.dp)
                .testTag("fm_safe_auth_dialog")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                    border = BorderStroke(
                        1.dp,
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
                    ),
                    modifier = Modifier.size(62.dp)
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                        MascotView(
                            scene = MascotScene.GUARDIAN,
                            emotion = guardianEmotion,
                            is3dEnabled = is3dAnimationsEnabled,
                            size = 56.dp,
                            contentDescription = "Private Safe guardian"
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = dialogTitle,
                    fontFamily = FontFamily.Serif,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = dialogSubtitle,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.66f),
                    textAlign = TextAlign.Center,
                    lineHeight = 16.sp
                )

                Spacer(modifier = Modifier.height(14.dp))

                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.offset { IntOffset(shakeOffset.value.roundToInt(), 0) }
                ) {
                    repeat(VaultAuthManager.PIN_LENGTH) { idx ->
                        val active = idx < enteredPin.length
                        Box(
                            modifier = Modifier
                                .size(14.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        errorMessage != null -> errorColor
                                        active -> MaterialTheme.colorScheme.primary
                                        else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
                                    }
                                )
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                if (stage == PinStage.CONFIRM_NEW && weakPinHint != null && errorMessage == null) {
                    Text(
                        text = weakPinHint!!,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = warnColor,
                        textAlign = TextAlign.Center
                    )
                } else {
                    Text(
                        text = when {
                            lockoutSeconds > 0 -> "Locked for ${lockoutSeconds}s due to failed attempts"
                            errorMessage != null -> errorMessage!!
                            else -> " "
                        },
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = errorColor,
                        textAlign = TextAlign.Center
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                val keyRows = listOf(
                    listOf("1", "2", "3"),
                    listOf("4", "5", "6"),
                    listOf("7", "8", "9"),
                    listOf("CLR", "0", "DEL")
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    keyRows.forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            row.forEach { key ->
                                PinKeypadButton(
                                    label = key,
                                    compact = true,
                                    enabled = !isBusy && lockoutSeconds == 0 && !isUnlockedMoment,
                                    onClick = {
                                        when (key) {
                                            "CLR" -> {
                                                enteredPin = ""
                                                errorMessage = null
                                            }
                                            "DEL" -> if (enteredPin.isNotEmpty()) {
                                                enteredPin = enteredPin.dropLast(1)
                                            }
                                            else -> onDigitTap(key)
                                        }
                                    }
                                )
                            }
                        }
                    }
                }

                if (canBiometric && stage == PinStage.VERIFY_UNLOCK && lockoutSeconds == 0) {
                    Spacer(modifier = Modifier.height(8.dp))
                    TextButton(
                        onClick = {
                            BiometricVaultHelper.launchPrompt(
                                context = context,
                                title = dialogTitle,
                                subtitle = "Verify your fingerprint to authorize vault access",
                                onSuccess = { completeAuth() },
                                onError = { msg -> errorMessage = msg }
                            )
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("fm_safe_dialog_biometric_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Fingerprint,
                            contentDescription = "Use biometrics",
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Use biometrics", fontWeight = FontWeight.SemiBold)
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))
                TextButton(
                    onClick = onDismiss,
                    enabled = !isBusy,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Cancel")
                }
            }
        }
    }
}

@Composable
fun ChangeSafePinDialog(
    authManager: VaultAuthManager,
    onDismiss: () -> Unit,
    onPinUpdated: () -> Unit
) {
    val isDark = MaterialTheme.colorScheme.background == ClaudeOnyx
    val errorColor = if (isDark) Color(0xFFEF9A9A) else Color(0xFFC62828)
    val warnColor = if (isDark) Color(0xFFE8A55A) else Color(0xFFB57224)
    val scope = rememberCoroutineScope()
    var step by remember { mutableStateOf(0) } // 0 = current, 1 = new, 2 = confirm
    var currentPin by remember { mutableStateOf("") }
    var newPin by remember { mutableStateOf("") }
    var inputPin by remember { mutableStateOf("") }
    var weakHint by remember { mutableStateOf<String?>(null) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var isBusy by remember { mutableStateOf(false) }

    val heading = when (step) {
        0 -> "Verify Current PIN"
        1 -> "Enter New 4-Digit PIN"
        else -> "Confirm New PIN"
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = heading,
                    fontFamily = FontFamily.Serif,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(14.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    repeat(VaultAuthManager.PIN_LENGTH) { idx ->
                        val active = idx < inputPin.length
                        Box(
                            modifier = Modifier
                                .size(14.dp)
                                .clip(CircleShape)
                                .background(
                                    if (active) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
                                )
                        )
                    }
                }

                if (errorText != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(errorText!!, fontSize = 12.sp, color = errorColor)
                } else if (step == 2 && weakHint != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(weakHint!!, fontSize = 11.5.sp, color = warnColor)
                }

                Spacer(modifier = Modifier.height(14.dp))

                val keyRows = listOf(
                    listOf("1", "2", "3"),
                    listOf("4", "5", "6"),
                    listOf("7", "8", "9"),
                    listOf("CLR", "0", "DEL")
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    keyRows.forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            row.forEach { key ->
                                PinKeypadButton(
                                    label = key,
                                    compact = true,
                                    enabled = !isBusy,
                                    onClick = {
                                        if (isBusy) return@PinKeypadButton
                                        when (key) {
                                            "CLR" -> {
                                                inputPin = ""
                                                errorText = null
                                            }
                                            "DEL" -> if (inputPin.isNotEmpty()) inputPin = inputPin.dropLast(1)
                                            else -> {
                                                if (inputPin.length < VaultAuthManager.PIN_LENGTH) {
                                                    errorText = null
                                                    val next = inputPin + key
                                                    inputPin = next
                                                    if (next.length == VaultAuthManager.PIN_LENGTH) {
                                                        when (step) {
                                                            0 -> {
                                                                isBusy = true
                                                                scope.launch {
                                                                    val res = withContext(Dispatchers.Default) {
                                                                        runCatching { authManager.verifyPin(next) }.getOrNull()
                                                                    }
                                                                    isBusy = false
                                                                    when (res) {
                                                                        is PinVerifyResult.Success -> {
                                                                            currentPin = next
                                                                            inputPin = ""
                                                                            step = 1
                                                                        }
                                                                        is PinVerifyResult.Mismatch -> {
                                                                            inputPin = ""
                                                                            errorText = "Wrong PIN (${res.remainingAttempts} ${if (res.remainingAttempts == 1) "try" else "tries"} left)"
                                                                        }
                                                                        is PinVerifyResult.LockedOut -> {
                                                                            inputPin = ""
                                                                            errorText = "Locked for ${res.remainingSeconds}s"
                                                                        }
                                                                        null -> {
                                                                            inputPin = ""
                                                                            errorText = "Verification error"
                                                                        }
                                                                    }
                                                                }
                                                            }
                                                            1 -> {
                                                                weakHint = when (authManager.checkPinStrength(next)) {
                                                                    PinStrength.WEAK_REPEATED -> "Tip: Avoid repeated digits"
                                                                    PinStrength.WEAK_SEQUENTIAL -> "Tip: Avoid simple sequences"
                                                                    PinStrength.STRONG -> null
                                                                }
                                                                newPin = next
                                                                inputPin = ""
                                                                step = 2
                                                            }
                                                            else -> {
                                                                if (next == newPin) {
                                                                    isBusy = true
                                                                    scope.launch {
                                                                        val res = withContext(Dispatchers.Default) {
                                                                            runCatching { authManager.changePin(currentPin, newPin) }.getOrNull()
                                                                        }
                                                                        isBusy = false
                                                                        if (res is PinVerifyResult.Success) {
                                                                            onPinUpdated()
                                                                        } else {
                                                                            inputPin = ""
                                                                            errorText = "Could not update PIN"
                                                                        }
                                                                    }
                                                                } else {
                                                                    inputPin = ""
                                                                    newPin = ""
                                                                    weakHint = null
                                                                    step = 1
                                                                    errorText = "PINs did not match"
                                                                }
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Cancel")
                }
            }
        }
    }
}
