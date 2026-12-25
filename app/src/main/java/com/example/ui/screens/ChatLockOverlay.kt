package com.example.ui.screens

import android.content.Context
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.keyframes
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.ui.components.ObsidianGlassBackground
import com.example.ui.theme.ChatThemePalette
import com.example.ui.theme.GlassHairline
import com.example.ui.theme.StatusDanger
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun ChatLockOverlay(
    chatName: String,
    palette: ChatThemePalette,
    biometricEnabled: Boolean,
    onVerifyPin: (String) -> Boolean,
    onBiometricSuccess: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var enteredPin by remember { mutableStateOf("") }
    var errorText by remember { mutableStateOf<String?>(null) }
    val shakeOffset = remember { Animatable(0f) }

    val triggerBiometric = {
        showSystemBiometricPrompt(
            context = context,
            title = "Unlock $chatName",
            subtitle = "Verify your identity to view messages",
            onSuccess = onBiometricSuccess,
            onError = { msg -> errorText = msg },
        )
    }

    LaunchedEffect(biometricEnabled) {
        if (biometricEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            triggerBiometric()
        }
    }

    ObsidianGlassBackground(
        baseColor = palette.backgroundBase,
        glowColor = palette.ambientGlow,
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(12.dp)
                    .testTag("lock_back_button"),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(R.string.cd_back),
                    tint = TextPrimary,
                )
            }

            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .size(62.dp)
                        .clip(CircleShape)
                        .background(palette.accent.copy(alpha = 0.14f))
                        .border(0.75.dp, palette.accent.copy(alpha = 0.35f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = palette.accent,
                        modifier = Modifier.size(28.dp),
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = chatName,
                    style = MaterialTheme.typography.titleLarge,
                    color = TextPrimary,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Enter 4-digit PIN to unlock",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )

                Spacer(modifier = Modifier.height(26.dp))

                // PIN Dots
                Row(
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                    modifier = Modifier.offset { IntOffset(shakeOffset.value.roundToInt(), 0) },
                ) {
                    repeat(4) { idx ->
                        val filled = idx < enteredPin.length
                        Box(
                            modifier = Modifier
                                .size(15.dp)
                                .clip(CircleShape)
                                .background(
                                    if (filled) palette.accent else Color(0x1CFFFFFF),
                                )
                                .border(
                                    width = 1.dp,
                                    color = if (filled) palette.accent else GlassHairline,
                                    shape = CircleShape,
                                ),
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = errorText.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = StatusDanger,
                    modifier = Modifier.height(20.dp),
                )

                Spacer(modifier = Modifier.height(22.dp))

                PinKeypad(
                    accentColor = palette.accent,
                    showBiometric = biometricEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P,
                    onDigit = { d ->
                        if (enteredPin.length < 4) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            errorText = null
                            val next = enteredPin + d
                            enteredPin = next
                            if (next.length == 4) {
                                val ok = onVerifyPin(next)
                                if (!ok) {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    errorText = "Incorrect PIN. Try again."
                                    enteredPin = ""
                                    scope.launch {
                                        shakeOffset.animateTo(
                                            targetValue = 0f,
                                            animationSpec = keyframes {
                                                durationMillis = 280
                                                (-16f) at 40
                                                16f at 100
                                                (-10f) at 160
                                                10f at 220
                                                0f at 280
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    },
                    onBackspace = {
                        if (enteredPin.isNotEmpty()) {
                            enteredPin = enteredPin.dropLast(1)
                            errorText = null
                        }
                    },
                    onBiometric = triggerBiometric,
                )
            }
        }
    }
}

@Composable
fun PinKeypad(
    accentColor: Color,
    showBiometric: Boolean = false,
    onDigit: (String) -> Unit,
    onBackspace: () -> Unit,
    onBiometric: () -> Unit = {},
) {
    val rows = listOf(
        listOf("1", "2", "3"),
        listOf("4", "5", "6"),
        listOf("7", "8", "9"),
    )
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        rows.forEach { row ->
            Row(
                horizontalArrangement = Arrangement.spacedBy(22.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                row.forEach { digit ->
                    KeypadButton(
                        label = digit,
                        onClick = { onDigit(digit) },
                        testTag = "pin_key_$digit",
                    )
                }
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(22.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showBiometric) {
                Box(
                    modifier = Modifier
                        .size(70.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onBiometric)
                        .testTag("pin_biometric_button"),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Fingerprint,
                        contentDescription = "Unlock with biometrics",
                        tint = accentColor,
                        modifier = Modifier.size(30.dp),
                    )
                }
            } else {
                Spacer(modifier = Modifier.size(70.dp))
            }

            KeypadButton(
                label = "0",
                onClick = { onDigit("0") },
                testTag = "pin_key_0",
            )

            Box(
                modifier = Modifier
                    .size(70.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onBackspace)
                    .testTag("pin_backspace_button"),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Backspace,
                    contentDescription = "Delete digit",
                    tint = TextSecondary,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
    }
}

@Composable
private fun KeypadButton(
    label: String,
    onClick: () -> Unit,
    testTag: String,
) {
    Box(
        modifier = Modifier
            .size(70.dp)
            .clip(CircleShape)
            .background(Color(0x14FFFFFF))
            .border(0.7.dp, GlassHairline, CircleShape)
            .clickable(onClick = onClick)
            .testTag(testTag),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontSize = 24.sp,
            fontWeight = FontWeight.Medium,
            color = TextPrimary,
        )
    }
}

private fun showSystemBiometricPrompt(
    context: Context,
    title: String,
    subtitle: String,
    onSuccess: () -> Unit,
    onError: (String) -> Unit,
) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
        onError("Use your 4-digit PIN on this Android version.")
        return
    }
    runCatching {
        val executor = ContextCompat.getMainExecutor(context)
        val prompt = BiometricPrompt.Builder(context)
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
                    if (errorCode != BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED &&
                        errorCode != BiometricPrompt.BIOMETRIC_ERROR_CANCELED
                    ) {
                        onError(errString?.toString() ?: "Biometrics unavailable — use PIN.")
                    }
                }
            },
        )
    }.onFailure {
        onError("Biometrics unavailable on this device — use PIN.")
    }
}
