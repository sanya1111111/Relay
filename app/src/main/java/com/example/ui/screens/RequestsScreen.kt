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
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Refresh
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.ConnectionRequestItem
import com.example.data.RequestStatus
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
import com.example.ui.theme.StatusDanger
import com.example.ui.theme.StatusReady
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TextTertiary
import com.example.util.MediaHelper

@Composable
fun RequestsScreen(
    requests: List<ConnectionRequestItem>,
    gate: EnvironmentGateState,
    p2pState: P2pEngineState,
    onRefreshEnvironment: () -> Unit,
    onFindPeers: () -> Unit,
    onAcceptRequest: (ConnectionRequestItem) -> Unit,
    onRejectRequest: (ConnectionRequestItem) -> Unit,
    onOpenAcceptedChat: (ConnectionRequestItem) -> Unit,
    onRetryRequest: (ConnectionRequestItem) -> Unit,
    onRemoveRequest: (String) -> Unit,
    onSendRequestToPeer: (DiscoveredPeer) -> Unit,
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

    val incomingRequests by remember(requests) {
        derivedStateOf { requests.filter { it.status == RequestStatus.PENDING_INCOMING } }
    }
    val otherRequests by remember(requests) {
        derivedStateOf { requests.filter { it.status != RequestStatus.PENDING_INCOMING } }
    }

    val availablePeers by remember(
        p2pState.discoveredPeers,
        p2pState.lanPeers,
        p2pState.connectedDeviceAddress,
        p2pState.connectedPeerTransports,
    ) {
        derivedStateOf {
            val connAddr = p2pState.connectedDeviceAddress
                ?.takeIf { it.isNotBlank() && it != "02:00:00:00:00:00" }
            val lan = p2pState.lanPeers.filter { peer ->
                peer.nodeId.isBlank() || !p2pState.connectedPeerTransports.containsKey(peer.nodeId)
            }
            val direct = p2pState.discoveredPeers.filter { peer ->
                !peer.isConnected &&
                    (connAddr == null || !peer.deviceAddress.equals(connAddr, ignoreCase = true)) &&
                    lan.none { it.deviceName.equals(peer.deviceName, ignoreCase = true) }
            }
            lan + direct
        }
    }

    val scanning = gate.isReadyForDiscovery &&
        (p2pState.isDiscovering || (p2pState.continuousScanActive && availablePeers.isEmpty() && !p2pState.isConnected))

    val infiniteTransition = rememberInfiniteTransition(label = "req_radar")
    val pulse by infiniteTransition.animateFloat(
        initialValue = 0.9f,
        targetValue = 1.45f,
        animationSpec = infiniteRepeatable(tween(1700, easing = LinearEasing), RepeatMode.Restart),
        label = "req_pulse",
    )
    val spin by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(2600, easing = LinearEasing), RepeatMode.Restart),
        label = "req_spin",
    )

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(key = "header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Requests",
                        style = MaterialTheme.typography.headlineMedium,
                        color = TextPrimary,
                    )
                    Text(
                        text = "Approve incoming requests before chatting or calling.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )
                }
                if (incomingRequests.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color(0xFFE53935))
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = if (incomingRequests.size > 9) "9+" else incomingRequests.size.toString(),
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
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

        // Incoming Pending Requests (Accept / Reject)
        if (incomingRequests.isNotEmpty()) {
            item(key = "incoming_header") {
                SectionHeader("Incoming Requests (${incomingRequests.size})")
            }
            items(items = incomingRequests, key = { "in_${it.peerId}" }) { req ->
                IncomingRequestCard(
                    item = req,
                    onAccept = { onAcceptRequest(req) },
                    onReject = { onRejectRequest(req) },
                )
            }
        }

        // Sent / Accepted / Rejected History
        if (otherRequests.isNotEmpty()) {
            item(key = "sent_header") {
                SectionHeader("Sent & Recent (${otherRequests.size})")
            }
            items(items = otherRequests, key = { "hist_${it.peerId}" }) { req ->
                HistoryRequestCard(
                    item = req,
                    onOpenChat = { onOpenAcceptedChat(req) },
                    onRetry = { onRetryRequest(req) },
                    onRemove = { onRemoveRequest(req.peerId) },
                )
            }
        }

        if (incomingRequests.isEmpty() && otherRequests.isEmpty()) {
            item(key = "empty_requests") {
                GlassCard(
                    contentPadding = PaddingValues(20.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "No requests yet",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Send a request to a nearby phone below. Messaging and calls stay locked until accepted.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )
                }
            }
        }

        // Compact Nearby Phone Scanner so discovery stays effortless inside Requests
        item(key = "nearby_scan_header") {
            SectionHeader("Nearby Phones")
        }

        item(key = "compact_radar") {
            GlassCard(
                contentPadding = PaddingValues(16.dp),
                borderColor = if (p2pState.isConnected) StatusReady.copy(alpha = 0.35f) else GlassHairline,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Box(
                        modifier = Modifier.size(64.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (scanning) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .graphicsLayer {
                                        scaleX = pulse
                                        scaleY = pulse
                                        alpha = (1.45f - pulse).coerceIn(0f, 0.45f)
                                    }
                                    .clip(CircleShape)
                                    .border(1.4.dp, AccentIce, CircleShape),
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(54.dp)
                                .clip(CircleShape)
                                .background(
                                    Brush.radialGradient(
                                        listOf(
                                            when {
                                                p2pState.isConnected -> StatusReady.copy(alpha = 0.45f)
                                                p2pState.isConnecting -> StatusWarning.copy(alpha = 0.40f)
                                                gate.isReadyForDiscovery -> AccentIce.copy(alpha = 0.35f)
                                                else -> Color(0xFF1A1F2C)
                                            },
                                            Color(0xFF0E131E),
                                        ),
                                    ),
                                )
                                .border(
                                    1.2.dp,
                                    when {
                                        p2pState.isConnected -> StatusReady
                                        p2pState.isConnecting -> StatusWarning
                                        gate.isReadyForDiscovery -> AccentIce.copy(alpha = 0.7f)
                                        else -> GlassHairline
                                    },
                                    CircleShape,
                                )
                                .clickable(enabled = gate.isReadyForDiscovery, onClick = onFindPeers)
                                .testTag("find_peers_button"),
                            contentAlignment = Alignment.Center,
                        ) {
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
                                    .size(26.dp)
                                    .graphicsLayer {
                                        rotationZ = if ((scanning || p2pState.isConnecting) && !p2pState.isConnected) spin else 0f
                                    },
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = when {
                                !gate.isReadyForDiscovery -> "Enable Wi-Fi & Location"
                                p2pState.isConnected -> p2pState.connectedPeerName?.let { "Linked with $it" } ?: "Connected"
                                p2pState.isConnecting -> "Connecting…"
                                scanning -> "Scanning nearby…"
                                else -> "Tap radar to scan"
                            },
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary,
                        )
                        Text(
                            text = p2pState.statusMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Start,
                        )
                    }

                    if (p2pState.isConnected || p2pState.isConnecting || p2pState.groupFormed || p2pState.connectedPeerTransports.isNotEmpty()) {
                        TextButton(
                            onClick = onDisconnect,
                            modifier = Modifier.testTag("requests_disconnect_button"),
                        ) {
                            Text(
                                text = if (p2pState.isConnecting && !p2pState.isConnected && p2pState.connectedPeerTransports.isEmpty()) "Cancel" else "Disconnect",
                                color = StatusWarning,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }
        }

        if (availablePeers.isNotEmpty()) {
            items(items = availablePeers, key = { "peer_${it.deviceAddress}" }) { peer ->
                GlassCard(
                    contentPadding = PaddingValues(14.dp),
                    borderColor = AccentIce.copy(alpha = 0.25f),
                    onClick = { onSendRequestToPeer(peer) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("request_peer_${peer.deviceAddress}"),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        MonogramAvatar(name = peer.deviceName, size = 46.dp, accentColor = AccentIce)
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = peer.deviceName,
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(modifier = Modifier.height(3.dp))
                            StatusPill(
                                label = if (peer.isLan) "SAME WI-FI • ROUTER" else peer.statusLabel.uppercase(),
                                tint = if (peer.isLan) StatusReady else AccentIce,
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = { onSendRequestToPeer(peer) },
                            enabled = peer.isLan || gate.isReadyForDiscovery,
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (peer.isLan) StatusReady else AccentIce,
                                contentColor = ObsidianBg,
                            ),
                            modifier = Modifier.testTag("send_request_btn_${peer.deviceAddress}"),
                        ) {
                            Icon(Icons.Rounded.PersonAdd, null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Request", fontWeight = FontWeight.SemiBold)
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

@Composable
private fun IncomingRequestCard(
    item: ConnectionRequestItem,
    onAccept: () -> Unit,
    onReject: () -> Unit,
) {
    GlassCard(
        shape = RoundedCornerShape(20.dp),
        borderColor = StatusWarning.copy(alpha = 0.45f),
        contentPadding = PaddingValues(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("incoming_request_${item.peerId}"),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                MonogramAvatar(name = item.peerName, size = 48.dp, accentColor = StatusWarning)
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.peerName,
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "Wants to connect • ${MediaHelper.formatDayOrTime(item.timestampMillis)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )
                }
                StatusPill(label = "PENDING", tint = StatusWarning, icon = Icons.Rounded.HourglassTop)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = onReject,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("reject_request_${item.peerId}"),
                ) {
                    Icon(Icons.Rounded.Close, null, tint = StatusDanger, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Reject", color = StatusDanger, fontWeight = FontWeight.SemiBold)
                }

                Button(
                    onClick = onAccept,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = StatusReady,
                        contentColor = ObsidianBg,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("accept_request_${item.peerId}"),
                ) {
                    Icon(Icons.Rounded.Check, null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Accept", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun HistoryRequestCard(
    item: ConnectionRequestItem,
    onOpenChat: () -> Unit,
    onRetry: () -> Unit,
    onRemove: () -> Unit,
) {
    val (statusLabel, statusTint, statusIcon) = when (item.status) {
        RequestStatus.ACCEPTED -> Triple("ACCEPTED", StatusReady, Icons.Rounded.CheckCircle)
        RequestStatus.REJECTED -> Triple("REJECTED", StatusDanger, Icons.Rounded.Cancel)
        else -> Triple("PENDING…", StatusWarning, Icons.Rounded.HourglassTop)
    }

    GlassCard(
        shape = RoundedCornerShape(20.dp),
        borderColor = statusTint.copy(alpha = 0.28f),
        contentPadding = PaddingValues(14.dp),
        onClick = if (item.status == RequestStatus.ACCEPTED) onOpenChat else null,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("history_request_${item.peerId}"),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MonogramAvatar(name = item.peerName, size = 46.dp, accentColor = statusTint)
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.peerName,
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(4.dp))
                StatusPill(label = statusLabel, tint = statusTint, icon = statusIcon)
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = when (item.status) {
                        RequestStatus.ACCEPTED -> "Chat and calls enabled"
                        RequestStatus.REJECTED -> "Request rejected — messaging blocked"
                        else -> "Waiting for approval…"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = TextTertiary,
                )
            }
            Spacer(modifier = Modifier.width(6.dp))
            when (item.status) {
                RequestStatus.ACCEPTED -> {
                    TextButton(
                        onClick = onOpenChat,
                        modifier = Modifier.testTag("open_accepted_chat_${item.peerId}"),
                    ) {
                        Text("Chat", color = StatusReady, fontWeight = FontWeight.SemiBold)
                    }
                }

                RequestStatus.REJECTED -> {
                    TextButton(
                        onClick = onRetry,
                        modifier = Modifier.testTag("retry_request_${item.peerId}"),
                    ) {
                        Icon(Icons.Rounded.Refresh, null, tint = AccentIce, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Retry", color = AccentIce, fontWeight = FontWeight.SemiBold)
                    }
                }

                else -> {
                    TextButton(
                        onClick = onRemove,
                        modifier = Modifier.testTag("cancel_request_${item.peerId}"),
                    ) {
                        Text("Cancel", color = TextSecondary)
                    }
                }
            }
        }
    }
}
