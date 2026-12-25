package com.example.ui.screens

import android.Manifest
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.VideocamOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.db.LinkType
import com.example.p2p.EnvironmentMonitor
import com.example.ui.ActiveCallSession
import com.example.ui.components.GlassCard
import com.example.ui.components.MonogramAvatar
import com.example.ui.components.ObsidianGlassBackground
import com.example.ui.components.StatusPill
import com.example.ui.theme.AccentIce
import com.example.ui.theme.GlassHairline
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.StatusDanger
import com.example.ui.theme.StatusReady
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.util.MediaHelper
import kotlinx.coroutines.delay

@Composable
fun CallOverlayScreen(
    call: ActiveCallSession,
    onEndCall: () -> Unit,
) {
    BackHandler(onBack = onEndCall)

    val context = LocalContext.current
    var muted by remember { mutableStateOf(false) }
    var speakerOn by remember { mutableStateOf(true) }
    var cameraEnabled by remember { mutableStateOf(call.isVideo) }
    var elapsedSec by remember { mutableIntStateOf(0) }
    var permissionsReady by remember {
        mutableStateOf(
            EnvironmentMonitor.hasAudioPermission(context) &&
                (!call.isVideo || EnvironmentMonitor.hasCameraPermission(context)),
        )
    }

    val permLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { result ->
        val mic = result[Manifest.permission.RECORD_AUDIO] ?: EnvironmentMonitor.hasAudioPermission(context)
        val cam = !call.isVideo || (result[Manifest.permission.CAMERA] ?: EnvironmentMonitor.hasCameraPermission(context))
        permissionsReady = mic && cam
    }

    LaunchedEffect(Unit) {
        if (!permissionsReady) {
            val perms = if (call.isVideo) {
                arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)
            } else {
                arrayOf(Manifest.permission.RECORD_AUDIO)
            }
            permLauncher.launch(perms)
        }
        while (true) {
            delay(1_000L)
            elapsedSec++
        }
    }

    ObsidianGlassBackground(
        glowColor = Color(0xFF1A283A),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                StatusPill(
                    label = if (call.isVideo) "DIRECT 1-HOP VIDEO HOOK" else "LOCAL P2P AUDIO HOOK",
                    tint = AccentIce,
                    icon = Icons.Rounded.Shield,
                )
                Spacer(modifier = Modifier.height(34.dp))
                MonogramAvatar(
                    name = call.peerName,
                    size = 112.dp,
                    accentColor = AccentIce,
                )
                Spacer(modifier = Modifier.height(20.dp))
                Text(
                    text = call.peerName,
                    style = MaterialTheme.typography.headlineMedium,
                    color = TextPrimary,
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = MediaHelper.formatDuration(elapsedSec),
                    style = MaterialTheme.typography.titleMedium,
                    color = StatusReady,
                    fontWeight = FontWeight.Medium,
                )
                Spacer(modifier = Modifier.height(16.dp))
                GlassCard(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)) {
                    val statusCopy = when {
                        !permissionsReady -> "Grant microphone${if (call.isVideo) "/camera" else ""} permission to activate media pipeline."
                        call.linkType == LinkType.SELF -> "Local call pipeline check active. Pair two phones on Wi-Fi Direct for live peer-to-peer streaming."
                        else -> "Signaling socket prepared over direct Wi-Fi P2P (1 hop). Multi-hop relay is bypassed for live media."
                    }
                    Text(
                        text = statusCopy,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CallControlButton(
                    icon = if (muted) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                    label = if (muted) "Muted" else "Mic",
                    active = muted,
                    onClick = { muted = !muted },
                )
                if (call.isVideo) {
                    CallControlButton(
                        icon = if (cameraEnabled) Icons.Rounded.Videocam else Icons.Rounded.VideocamOff,
                        label = "Camera",
                        active = !cameraEnabled,
                        onClick = { cameraEnabled = !cameraEnabled },
                    )
                }
                CallControlButton(
                    icon = Icons.AutoMirrored.Rounded.VolumeUp,
                    label = "Speaker",
                    active = speakerOn,
                    onClick = { speakerOn = !speakerOn },
                )
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .clip(CircleShape)
                            .background(StatusDanger)
                            .clickable(onClick = onEndCall)
                            .testTag("end_call_button"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CallEnd,
                            contentDescription = "End call",
                            tint = ObsidianBg,
                            modifier = Modifier.size(28.dp),
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text("End", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                }
            }
        }
    }
}

@Composable
private fun CallControlButton(
    icon: ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .size(58.dp)
                .clip(CircleShape)
                .background(if (active) AccentIce else Color(0x1EFFFFFF))
                .border(0.75.dp, GlassHairline, CircleShape)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (active) ObsidianBg else TextPrimary,
                modifier = Modifier.size(24.dp),
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
    }
}
