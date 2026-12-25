package com.example.ui.screens

import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.p2p.DiscoveredPeer
import com.example.p2p.EnvironmentGateState
import com.example.p2p.EnvironmentMonitor
import com.example.p2p.P2pEngineState
import com.example.ui.components.GlassCard
import com.example.ui.components.MonogramAvatar
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.theme.AccentIce
import com.example.ui.theme.GlassHairline
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.StatusReady
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TextTertiary

@Composable
fun DiscoverScreen(
    gate: EnvironmentGateState,
    p2pState: P2pEngineState,
    onRefreshEnvironment: () -> Unit,
    onFindPeers: () -> Unit,
    onConnectPeer: (DiscoveredPeer) -> Unit,
    onDisconnect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        onRefreshEnvironment()
    }

    val openWifiSettings = {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            Intent(Settings.Panel.ACTION_WIFI)
        } else {
            Intent(Settings.ACTION_WIFI_SETTINGS)
        }
        runCatching { context.startActivity(intent) }
        Unit
    }
    val openLocationSettings = {
        runCatching { context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }
        Unit
    }

    // Show ONLY unconnected peers available to connect
    val availablePeers by remember(p2pState.discoveredPeers, p2pState.connectedDeviceAddress) {
        derivedStateOf {
            val connAddr = p2pState.connectedDeviceAddress?.takeIf { it.isNotBlank() && it != "02:00:00:00:00:00" }
            p2pState.discoveredPeers.filter { peer ->
                !peer.isConnected && (connAddr == null || !peer.deviceAddress.equals(connAddr, ignoreCase = true))
            }
        }
    }

    val scanning = gate.isReadyForDiscovery &&
        (p2pState.isDiscovering || (p2pState.continuousScanActive && availablePeers.isEmpty() && !p2pState.isConnected))

    val infiniteTransition = rememberInfiniteTransition(label = "radar_orb")
    val pulse1 by infiniteTransition.animateFloat(
        initialValue = 0.85f,
        targetValue = 1.55f,
        animationSpec = infiniteRepeatable(tween(1800, easing = LinearEasing), RepeatMode.Restart),
        label = "pulse1",
    )
    val pulse2 by infiniteTransition.animateFloat(
        initialValue = 0.85f,
        targetValue = 1.55f,
        animationSpec = infiniteRepeatable(tween(1800, delayMillis = 900, easing = LinearEasing), RepeatMode.Restart),
        label = "pulse2",
    )
    val spin by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(2600, easing = LinearEasing), RepeatMode.Restart),
        label = "radar_spin",
    )

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item(key = "header") {
            Column {
                Text(
                    text = "Discover",
                    style = MaterialTheme.typography.headlineMedium,
                    color = TextPrimary,
                )
                Text(
                    text = "Continuously scanning for available OF Chat phones to connect.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )
            }
        }

        if (!gate.isReadyForDiscovery) {
            item(key = "gate_compact") {
                GlassCard(
                    borderColor = StatusWarning.copy(alpha = 0.4f),
                    contentPadding = PaddingValues(14.dp),
                ) {
                    Text(
                        text = "Required before scanning",
                        style = MaterialTheme.typography.titleSmall,
                        color = TextPrimary,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    if (!gate.wifiEnabled) {
                        TextButton(onClick = openWifiSettings) {
                            Icon(Icons.Rounded.Wifi, null, tint = StatusWarning, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Enable Wi-Fi", color = AccentIce)
                        }
                    }
                    if (!gate.locationEnabled) {
                        TextButton(onClick = openLocationSettings) {
                            Icon(Icons.Rounded.LocationOn, null, tint = StatusWarning, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Turn On Location", color = AccentIce)
                        }
                    }
                    if (!gate.requiredPermissionsGranted) {
                        TextButton(onClick = { permissionLauncher.launch(EnvironmentMonitor.requiredDiscoveryPermissions()) }) {
                            Icon(Icons.Rounded.Security, null, tint = StatusWarning, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Grant Nearby Permission", color = AccentIce)
                        }
                    }
                }
            }
        }

        // Central Circular Radar Button
        item(key = "center_radar_orb") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier.size(220.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    if (scanning) {
                        Box(
                            modifier = Modifier
                                .size(144.dp)
                                .graphicsLayer {
                                    scaleX = pulse1
                                    scaleY = pulse1
                                    alpha = (1.55f - pulse1).coerceIn(0f, 0.45f)
                                }
                                .clip(CircleShape)
                                .border(1.5.dp, AccentIce, CircleShape),
                        )
                        Box(
                            modifier = Modifier
                                .size(144.dp)
                                .graphicsLayer {
                                    scaleX = pulse2
                                    scaleY = pulse2
                                    alpha = (1.55f - pulse2).coerceIn(0f, 0.45f)
                                }
                                .clip(CircleShape)
                                .border(1.5.dp, StatusReady, CircleShape),
                        )
                    }

                    val orbColor = when {
                        p2pState.isConnected -> StatusReady
                        p2pState.isConnecting -> StatusWarning
                        !gate.isReadyForDiscovery -> Color(0xFF1A1F2C)
                        scanning -> AccentIce
                        else -> Color(0xFF22314A)
                    }

                    Box(
                        modifier = Modifier
                            .size(148.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.radialGradient(
                                    listOf(
                                        orbColor.copy(alpha = if (gate.isReadyForDiscovery) 0.45f else 0.25f),
                                        Color(0xFF0E131E),
                                    ),
                                ),
                            )
                            .border(
                                width = 1.4.dp,
                                color = when {
                                    p2pState.isConnected -> StatusReady
                                    p2pState.isConnecting -> StatusWarning
                                    gate.isReadyForDiscovery -> AccentIce.copy(alpha = 0.7f)
                                    else -> GlassHairline
                                },
                                shape = CircleShape,
                            )
                            .clickable(enabled = gate.isReadyForDiscovery, onClick = onFindPeers)
                            .testTag("find_peers_button"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                imageVector = if (p2pState.isConnected) Icons.Rounded.CheckCircle else Icons.Rounded.Radar,
                                contentDescription = "Scan for nearby phones",
                                tint = when {
                                    p2pState.isConnected -> StatusReady
                                    p2pState.isConnecting -> StatusWarning
                                    gate.isReadyForDiscovery -> TextPrimary
                                    else -> TextTertiary
                                },
                                modifier = Modifier
                                    .size(48.dp)
                                    .graphicsLayer {
                                        rotationZ = if ((scanning || p2pState.isConnecting) && !p2pState.isConnected) spin else 0f
                                    },
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = when {
                                    !gate.isReadyForDiscovery -> "LOCKED"
                                    p2pState.isConnected -> "CONNECTED"
                                    p2pState.isConnecting -> "CONNECTING"
                                    scanning -> "SCANNING"
                                    else -> "TAP SCAN"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (gate.isReadyForDiscovery) TextPrimary else TextTertiary,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = if (p2pState.isConnected && !p2pState.connectedPeerName.isNullOrBlank()) {
                        "Connected to ${p2pState.connectedPeerName}"
                    } else {
                        p2pState.statusMessage
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 24.dp),
                )

                if (p2pState.isConnected || p2pState.isConnecting || p2pState.groupFormed) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (!p2pState.isConnected && p2pState.groupFormed) {
                            Button(
                                onClick = onFindPeers,
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = StatusReady,
                                    contentColor = ObsidianBg,
                                ),
                            ) {
                                Text("Reconnect", fontWeight = FontWeight.SemiBold)
                            }
                        }
                        OutlinedButton(
                            onClick = onDisconnect,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.testTag("discover_disconnect_button"),
                        ) {
                            Text(
                                if (p2pState.isConnecting && !p2pState.isConnected) "Cancel" else "Disconnect",
                                color = StatusWarning,
                            )
                        }
                    }
                }
            }
        }

        // Only UNCONNECTED peers available to connect
        if (availablePeers.isNotEmpty()) {
            item(key = "peers_header") {
                SectionHeader("Available to Connect (${availablePeers.size})")
            }
            items(items = availablePeers, key = { it.deviceAddress }) { peer ->
                GlassCard(
                    contentPadding = PaddingValues(14.dp),
                    borderColor = AccentIce.copy(alpha = 0.25f),
                    onClick = { onConnectPeer(peer) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("discover_peer_${peer.deviceAddress}"),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        MonogramAvatar(name = peer.deviceName, size = 48.dp, accentColor = AccentIce)
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = peer.deviceName,
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary,
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            StatusPill(
                                label = peer.statusLabel.uppercase(),
                                tint = AccentIce,
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = { onConnectPeer(peer) },
                            enabled = gate.isReadyForDiscovery,
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = AccentIce,
                                contentColor = ObsidianBg,
                            ),
                        ) {
                            Text("Connect", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }

        p2pState.fallbackWarning?.let { warning ->
            item(key = "fallback") {
                GlassCard(borderColor = StatusWarning.copy(alpha = 0.4f), contentPadding = PaddingValues(14.dp)) {
                    Row(verticalAlignment = Alignment.Top) {
                        Icon(Icons.Rounded.WarningAmber, null, tint = StatusWarning, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(warning, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    }
                }
            }
        }
    }
}
