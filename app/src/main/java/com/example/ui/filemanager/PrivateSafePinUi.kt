package com.example.ui.filemanager

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material.icons.outlined.VerifiedUser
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.R
import com.example.core.filemanager.PinVerifyResult
import com.example.core.filemanager.VaultAuthManager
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

@Composable
fun SafePinLockView(
    authManager: VaultAuthManager,
    isMaximized: Boolean,
    encryptedCount: Int,
    onUnlocked: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = MaterialTheme.colorScheme.background == ClaudeOnyx
    val errorColor = if (isDark) Color(0xFFEF9A9A) else Color(0xFFC62828)
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    val hasExistingPin = remember(authManager) { authManager.isPinSet() }
    var stage by remember { mutableStateOf(if (hasExistingPin) PinStage.VERIFY_UNLOCK else PinStage.CREATE_NEW) }
    var enteredPin by remember { mutableStateOf("") }
    var pendingNewPin by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var lockoutSeconds by remember { mutableIntStateOf(authManager.remainingLockoutSeconds()) }
    var isBusy by remember { mutableStateOf(false) }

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

    fun onDigitTap(digit: String) {
        if (lockoutSeconds > 0 || isBusy) return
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
                                is PinVerifyResult.Success -> onUnlocked()
                                is PinVerifyResult.Mismatch -> {
                                    triggerShake("Incorrect PIN (${verifyResult.remainingAttempts} left)")
                                }
                                is PinVerifyResult.LockedOut -> {
                                    lockoutSeconds = verifyResult.remainingSeconds
                                    triggerShake("Too many attempts. Try in ${verifyResult.remainingSeconds}s")
                                }
                            }
                        }.onFailure {
                            triggerShake("Could not verify PIN. Try again")
                        }
                    }
                }
                PinStage.CREATE_NEW -> {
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
                                onUnlocked()
                            } else {
                                triggerShake("Could not save PIN. Try again")
                            }
                        }
                    } else {
                        pendingNewPin = ""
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
            "$encryptedCount encrypted ${if (encryptedCount == 1) "file" else "files"} · AES-256 protected"
        } else {
            "Enter your 4-digit PIN to open encrypted storage"
        }
        PinStage.CREATE_NEW -> "Set a 4-digit PIN to guard your AES-256 encrypted files"
        PinStage.CONFIRM_NEW -> "Re-enter your 4-digit PIN to confirm"
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = if (isMaximized) 20.dp else 8.dp, vertical = 12.dp)
            .testTag("fm_safe_pin_lock"),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(if (isMaximized) 24.dp else 20.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)),
            shadowElevation = 2.dp,
            modifier = Modifier.widthIn(max = 380.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = if (isMaximized) 24.dp else 14.dp, vertical = if (isMaximized) 24.dp else 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Offline 3D Guardian Emblem with warm editorial border
                Box(
                    modifier = Modifier
                        .size(if (isMaximized) 76.dp else 60.dp)
                        .clip(RoundedCornerShape(if (isMaximized) 22.dp else 18.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                        .border(
                            1.dp,
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.28f),
                            RoundedCornerShape(if (isMaximized) 22.dp else 18.dp)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.safe_3d_guardian),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(if (isMaximized) 22.dp else 18.dp))
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                Text(
                    text = title,
                    fontFamily = FontFamily.Serif,
                    fontSize = if (isMaximized) 22.sp else 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(4.dp))

                Text(
                    text = subtitle,
                    fontSize = if (isMaximized) 12.5.sp else 11.5.sp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.62f),
                    textAlign = TextAlign.Center,
                    lineHeight = 16.sp
                )

                Spacer(modifier = Modifier.height(18.dp))

                // 4 PIN Dots with shake animation
                Row(
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.offset { IntOffset(shakeOffset.value.roundToInt(), 0) }
                ) {
                    repeat(VaultAuthManager.PIN_LENGTH) { idx ->
                        val filled = idx < enteredPin.length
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
                                .size(if (filled) 15.dp else 13.dp)
                                .clip(CircleShape)
                                .background(dotColor)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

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

                Spacer(modifier = Modifier.height(12.dp))

                // Tactile Numeric Keypad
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
                            horizontalArrangement = Arrangement.spacedBy(if (isMaximized) 16.dp else 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            row.forEach { key ->
                                PinKeypadButton(
                                    label = key,
                                    compact = !isMaximized,
                                    enabled = !isBusy && lockoutSeconds == 0,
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

                Spacer(modifier = Modifier.height(12.dp))

                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.VerifiedUser,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = "AES-256-GCM File Encryption",
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PinKeypadButton(
    label: String,
    compact: Boolean,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val isAction = label == "CLR" || label == "DEL"
    val btnSize = if (compact) 50.dp else 60.dp

    Surface(
        shape = CircleShape,
        color = if (isAction) Color.Transparent else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        border = if (isAction) null else BorderStroke(0.8.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
        modifier = Modifier
            .size(btnSize)
            .clip(CircleShape)
            .clickable(enabled = enabled, onClick = onClick)
            .testTag("fm_pin_key_$label")
    ) {
        Box(contentAlignment = Alignment.Center) {
            when (label) {
                "DEL" -> Icon(
                    imageVector = Icons.AutoMirrored.Outlined.Backspace,
                    contentDescription = "Backspace",
                    tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f),
                    modifier = Modifier.size(if (compact) 18.dp else 20.dp)
                )
                "CLR" -> Text(
                    text = "Clear",
                    fontSize = if (compact) 11.sp else 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.62f)
                )
                else -> Text(
                    text = label,
                    fontSize = if (compact) 18.sp else 21.sp,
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
    onDismiss: () -> Unit,
    onAuthenticated: () -> Unit
) {
    val isDark = MaterialTheme.colorScheme.background == ClaudeOnyx
    val errorColor = if (isDark) Color(0xFFEF9A9A) else Color(0xFFC62828)
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    val hasExistingPin = remember(authManager) { authManager.isPinSet() }
    var stage by remember { mutableStateOf(if (hasExistingPin) PinStage.VERIFY_UNLOCK else PinStage.CREATE_NEW) }
    var enteredPin by remember { mutableStateOf("") }
    var pendingNewPin by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var lockoutSeconds by remember { mutableIntStateOf(authManager.remainingLockoutSeconds()) }
    var isBusy by remember { mutableStateOf(false) }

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

    fun onDigitTap(digit: String) {
        if (lockoutSeconds > 0 || isBusy) return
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
                                is PinVerifyResult.Success -> onAuthenticated()
                                is PinVerifyResult.Mismatch -> {
                                    triggerShake("Incorrect PIN (${verifyResult.remainingAttempts} left)")
                                }
                                is PinVerifyResult.LockedOut -> {
                                    lockoutSeconds = verifyResult.remainingSeconds
                                    triggerShake("Too many attempts. Try in ${verifyResult.remainingSeconds}s")
                                }
                            }
                        }.onFailure {
                            triggerShake("Could not verify PIN. Try again")
                        }
                    }
                }
                PinStage.CREATE_NEW -> {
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
                                onAuthenticated()
                            } else {
                                triggerShake("Could not save PIN. Try again")
                            }
                        }
                    } else {
                        pendingNewPin = ""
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
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                        .border(
                            1.dp,
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.28f),
                            RoundedCornerShape(16.dp)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.safe_3d_guardian),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(16.dp))
                    )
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
                                    enabled = !isBusy && lockoutSeconds == 0,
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

                Spacer(modifier = Modifier.height(8.dp))
                TextButton(
                    onClick = onDismiss,
                    enabled = !isBusy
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
    val scope = rememberCoroutineScope()
    var step by remember { mutableStateOf(0) } // 0 = current, 1 = new, 2 = confirm
    var currentPin by remember { mutableStateOf("") }
    var newPin by remember { mutableStateOf("") }
    var inputPin by remember { mutableStateOf("") }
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
                                                                            errorText = "Wrong PIN (${res.remainingAttempts} left)"
                                                                        }
                                                                        is PinVerifyResult.LockedOut -> {
                                                                            inputPin = ""
                                                                            errorText = "Try again in ${res.remainingSeconds}s"
                                                                        }
                                                                        null -> {
                                                                            inputPin = ""
                                                                            errorText = "Verification error"
                                                                        }
                                                                    }
                                                                }
                                                            }
                                                            1 -> {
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
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        }
    }
}
