package com.example.ui.screens

import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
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
import com.example.ui.theme.StatusRelay
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TextTertiary

@Composable
fun DiscoverScreen(
    gate: EnvironmentGateState,
    p2pState: P2pEngineState,
    relayEnabled: Boolean,
    onRefreshEnvironment: () -> Unit,
    onFindPeers: () -> Unit,
    onConnectPeer: (DiscoveredPeer) -> Unit,
    onOpenPeerChat: (DiscoveredPeer) -> Unit,
    onDisconnect: () -> Unit,
    onToggleRelay: (Boolean) -> Unit,
    onNotify: (String) -> Unit = {},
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

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(key = "header") {
            Column {
                Text(
                    text = "Discover",
                    style = MaterialTheme.typography.headlineMedium,
                    color = TextPrimary,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "Nearby Wi-Fi Direct peers & app-based relay nodes.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )
            }
        }

        // Environment Gate Card — prompts ONLY for what is missing
        item(key = "env_gate") {
            SectionHeader("Environment Gate")
            GlassCard(
                contentPadding = PaddingValues(16.dp),
                borderColor = if (gate.isReadyForDiscovery) StatusReady.copy(alpha = 0.35f) else StatusWarning.copy(alpha = 0.35f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (gate.isReadyForDiscovery) "All systems ready" else "${gate.missingItems.size} requirement${if (gate.missingItems.size == 1) "" else "s"} missing",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = onRefreshEnvironment,
                        modifier = Modifier.testTag("env_refresh_button"),
                    ) {
                        Text("Recheck", color = AccentIce)
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                GateRequirementRow(
                    icon = Icons.Rounded.Wifi,
                    title = "Wi-Fi Radio",
                    detail = if (gate.wifiEnabled) "Enabled" else "Required for Wi-Fi Direct discovery",
                    isReady = gate.wifiEnabled,
                    actionLabel = "Enable",
                    onAction = openWifiSettings,
                    testTag = "gate_wifi_action",
                )
                Spacer(modifier = Modifier.height(8.dp))
                GateRequirementRow(
                    icon = Icons.Rounded.LocationOn,
                    title = "Location Services",
                    detail = if (gate.locationEnabled) "Enabled" else "Required by Android P2P radio stack",
                    isReady = gate.locationEnabled,
                    actionLabel = "Turn On",
                    onAction = openLocationSettings,
                    testTag = "gate_location_action",
                )
                Spacer(modifier = Modifier.height(8.dp))
                GateRequirementRow(
                    icon = Icons.Rounded.Security,
                    title = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        "Nearby Wi-Fi Permission"
                    } else {
                        "Location Permission"
                    },
                    detail = if (gate.requiredPermissionsGranted) {
                        "Granted (no nagging)"
                    } else {
                        "Needed to list nearby peers on API ${gate.sdkInt}"
                    },
                    isReady = gate.requiredPermissionsGranted,
                    actionLabel = "Grant",
                    onAction = {
                        permissionLauncher.launch(EnvironmentMonitor.requiredDiscoveryPermissions())
                    },
                    testTag = "gate_permission_action",
                )
            }
        }

        // Actions Card: Find button disabled until gate is completely ready
        item(key = "actions") {
            GlassCard(
                contentPadding = PaddingValues(16.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Button(
                        onClick = onFindPeers,
                        enabled = gate.isReadyForDiscovery && !p2pState.isDiscovering,
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AccentIce,
                            contentColor = ObsidianBg,
                            disabledContainerColor = Color(0x16FFFFFF),
                            disabledContentColor = TextTertiary,
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .testTag("find_peers_button"),
                    ) {
                        if (p2pState.isDiscovering) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                color = ObsidianBg,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Scanning…")
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Radar,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Find Nearby Peers")
                        }
                    }

                    if (p2pState.isConnected) {
                        Spacer(modifier = Modifier.width(10.dp))
                        OutlinedButton(
                            onClick = onDisconnect,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.height(50.dp),
                        ) {
                            Text("Leave", color = StatusWarning)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = p2pState.statusMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )

                if (!gate.isReadyForDiscovery) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Find and Connect stay disabled until Wi-Fi, Location, and required permissions are active.",
                        style = MaterialTheme.typography.labelSmall,
                        color = StatusWarning,
                    )
                }
            }
        }

        // Relay Node Toggle
        item(key = "relay_toggle") {
            GlassCard(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Hub,
                        contentDescription = null,
                        tint = if (relayEnabled) StatusRelay else TextTertiary,
                        modifier = Modifier.size(22.dp),
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "App-to-App Relay Forwarding",
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary,
                        )
                        Text(
                            text = "Forward encrypted packets for nearby Relay users (${p2pState.relayedPacketCount} relayed). Text, jumbo emojis, voice notes, and small files only.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Switch(
                        checked = relayEnabled,
                        onCheckedChange = onToggleRelay,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = ObsidianBg,
                            checkedTrackColor = AccentIce,
                        ),
                        modifier = Modifier.testTag("relay_forwarding_switch"),
                    )
                }
            }
        }

        // Fallback warning banner if hardware / OS blocks P2P or discovery fails
        p2pState.fallbackWarning?.let { warning ->
            item(key = "fallback") {
                GlassCard(
                    borderColor = StatusWarning.copy(alpha = 0.4f),
                    contentPadding = PaddingValues(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(verticalAlignment = Alignment.Top) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = StatusWarning,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = warning,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                        )
                    }
                }
            }
        }

        item(key = "peers_header") {
            SectionHeader("Nearby Peers (${p2pState.discoveredPeers.size})")
        }

        if (p2pState.discoveredPeers.isEmpty()) {
            item(key = "no_peers") {
                GlassCard(
                    contentPadding = PaddingValues(20.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = if (gate.isReadyForDiscovery) {
                            "No Wi-Fi Direct peers detected yet."
                        } else {
                            "Complete the Environment Gate above to scan for nearby phones."
                        },
                        style = MaterialTheme.typography.titleSmall,
                        color = TextPrimary,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Android Wi-Fi Direct lists devices that actively run Relay or expose Wi-Fi Direct. An app-less third phone cannot act as a silent relay bridge.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )
                }
            }
        } else {
            items(items = p2pState.discoveredPeers, key = { it.deviceAddress }) { peer ->
                GlassCard(
                    contentPadding = PaddingValues(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        MonogramAvatar(name = peer.deviceName, size = 46.dp, accentColor = StatusRelay)
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = peer.deviceName,
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary,
                            )
                            Text(
                                text = "${peer.statusLabel} • ${peer.linkMode}",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            StatusPill(
                                label = "${peer.hopCount} HOP • ${if (peer.isConnected) "PAIRED" else "OS PROMPT"}",
                                tint = if (peer.isConnected) StatusReady else AccentIce,
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        if (peer.isConnected) {
                            Button(
                                onClick = { onOpenPeerChat(peer) },
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = StatusReady, contentColor = ObsidianBg),
                            ) {
                                Text("Chat")
                            }
                        } else {
                            Button(
                                onClick = { onConnectPeer(peer) },
                                enabled = gate.isReadyForDiscovery,
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = AccentIce, contentColor = ObsidianBg),
                            ) {
                                Text("Connect")
                            }
                        }
                    }
                }
            }
        }

        // Honest Android Reality Check card
        item(key = "reality_check") {
            GlassCard(
                contentPadding = PaddingValues(16.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Info,
                        contentDescription = null,
                        tint = AccentIce,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Android Topology Reality Check",
                        style = MaterialTheme.typography.titleSmall,
                        color = TextPrimary,
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "• Stock Android Wi-Fi Direct is star-based (Group Owner / Client) and always prompts for user approval when pairing.\n" +
                        "• Connections stay active in the background via Relay's foreground service as long as Wi-Fi remains ON — they disconnect only if you move out of range, tap Leave, or swipe the app away from Recents.\n" +
                        "• Multi-hop relay (A → B → C) works only when device B also runs Relay with approved permissions.\n" +
                        "• Live video calls stay limited to direct 1-hop links; multi-hop handles text, jumbo emojis, voice notes, and small files.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )
            }
        }

        item(key = "developer_contact_discover") {
            com.example.ui.components.DeveloperContactCard(
                onOpenFailed = { onNotify("Could not open browser for Facebook profile.") },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("discover_developer_contact_button"),
            )
        }
    }
}

@Composable
private fun GateRequirementRow(
    icon: ImageVector,
    title: String,
    detail: String,
    isReady: Boolean,
    actionLabel: String,
    onAction: () -> Unit,
    testTag: String,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0x0DFFFFFF))
            .border(0.6.dp, GlassHairline, RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background((if (isReady) StatusReady else StatusWarning).copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (isReady) Icons.Rounded.CheckCircle else icon,
                contentDescription = null,
                tint = if (isReady) StatusReady else StatusWarning,
                modifier = Modifier.size(18.dp),
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
            Text(text = detail, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        }
        if (!isReady) {
            Spacer(modifier = Modifier.width(8.dp))
            TextButton(
                onClick = onAction,
                modifier = Modifier.testTag(testTag),
            ) {
                Text(actionLabel, color = AccentIce, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
