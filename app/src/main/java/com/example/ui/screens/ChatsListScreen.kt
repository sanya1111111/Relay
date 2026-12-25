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
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.ConnectionRequestItem
import com.example.data.RelayRepository
import com.example.data.RequestStatus
import com.example.data.db.ChatThreadEntity
import com.example.data.prefs.LocalProfile
import com.example.p2p.DiscoveredPeer
import com.example.p2p.EnvironmentGateState
import com.example.p2p.EnvironmentMonitor
import com.example.p2p.P2pEngineState
import com.example.ui.components.GlassCard
import com.example.ui.components.MonogramAvatar
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.theme.AccentIce
import com.example.ui.theme.ChatThemes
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
fun ChatsListScreen(
    profile: LocalProfile,
    chats: List<ChatThreadEntity>,
    searchQuery: String,
    gate: EnvironmentGateState,
    p2pState: P2pEngineState,
    onSearchChange: (String) -> Unit,
    onRefreshEnvironment: () -> Unit,
    onOpenChat: (String) -> Unit,
    onAddPeer: (DiscoveredPeer) -> Unit,
    onOpenDiscover: () -> Unit,
    typingPeerIds: Set<String> = emptySet(),
    peerActivities: Map<String, String> = emptyMap(),
    connectionRequests: List<ConnectionRequestItem> = emptyList(),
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

    val filteredChats by remember(chats, searchQuery) {
        derivedStateOf {
            val q = searchQuery.trim().lowercase()
            if (q.isEmpty()) chats
            else chats.filter {
                it.peerName.lowercase().contains(q) || it.lastMessagePreview.lowercase().contains(q)
            }
        }
    }

    // Nearby unconnected signals discovered in background that are NOT yet added as chats
    val newNearbyPeers by remember(p2pState.discoveredPeers, p2pState.connectedDeviceAddress, chats) {
        derivedStateOf {
            val existingAddresses = chats
                .map { it.deviceAddress }
                .filter { it.isNotBlank() && it != RelayRepository.PLACEHOLDER_MAC }
                .map { it.lowercase() }
                .toSet()
            val existingNames = chats.map { it.peerName.lowercase() }.toSet()
            val connectedAddr = p2pState.connectedDeviceAddress
                ?.takeIf { it.isNotBlank() && it != RelayRepository.PLACEHOLDER_MAC }
                ?.lowercase()
            p2pState.discoveredPeers.filter { peer ->
                val addr = peer.deviceAddress.lowercase()
                !peer.isConnected &&
                    addr != connectedAddr &&
                    addr !in existingAddresses &&
                    peer.deviceName.lowercase() !in existingNames
            }
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MonogramAvatar(
                    name = profile.displayName.ifBlank { "O" },
                    avatarUri = profile.avatarUri,
                    size = 44.dp,
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "OF Chat",
                        style = MaterialTheme.typography.headlineMedium,
                        color = TextPrimary,
                    )
                    Text(
                        text = profile.displayName.ifBlank { "Local profile" },
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )
                }
            }
        }

        // Inline Environment Gate INSIDE Chats — disappears automatically once everything is ON!
        if (!gate.isReadyForDiscovery) {
            item(key = "inline_env_gate") {
                GlassCard(
                    borderColor = StatusWarning.copy(alpha = 0.42f),
                    contentPadding = PaddingValues(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "Turn these ON to find nearby phones",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                    )
                    Spacer(modifier = Modifier.height(10.dp))

                    if (!gate.wifiEnabled) {
                        InlineGateRow(
                            icon = Icons.Rounded.Wifi,
                            title = "Wi-Fi Radio",
                            actionLabel = "Turn On",
                            onAction = openWifiSettings,
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                    }
                    if (!gate.locationEnabled) {
                        InlineGateRow(
                            icon = Icons.Rounded.LocationOn,
                            title = "Location Services",
                            actionLabel = "Turn On",
                            onAction = openLocationSettings,
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                    }
                    if (!gate.requiredPermissionsGranted) {
                        InlineGateRow(
                            icon = Icons.Rounded.Security,
                            title = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                "Nearby Wi-Fi Permission"
                            } else {
                                "Location Permission"
                            },
                            actionLabel = "Allow",
                            onAction = {
                                permissionLauncher.launch(EnvironmentMonitor.requiredDiscoveryPermissions())
                            },
                        )
                    }
                }
            }
        } else {
            // Live scanning / connected status pill once environment gate passes!
            item(key = "live_status_pill") {
                val activeColor = when {
                    p2pState.isConnected -> StatusReady
                    p2pState.isConnecting -> StatusWarning
                    else -> AccentIce
                }
                GlassCard(
                    shape = RoundedCornerShape(18.dp),
                    borderColor = activeColor.copy(alpha = 0.30f),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                    onClick = onOpenDiscover,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (p2pState.isConnected) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = StatusReady,
                                modifier = Modifier.size(18.dp),
                            )
                        } else {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                color = activeColor,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = when {
                                p2pState.isConnected ->
                                    "Connected • ${p2pState.connectedPeerName ?: p2pState.connectedPeerSummary ?: "Direct P2P"}"
                                p2pState.isConnecting ->
                                    p2pState.statusMessage
                                else ->
                                    "Scanning nearby phones in background…"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = "Requests",
                            style = MaterialTheme.typography.labelMedium,
                            color = activeColor,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }

        // Newly discovered signals appear directly inside Chats with an "Add" button!
        if (newNearbyPeers.isNotEmpty()) {
            item(key = "new_peers_header") {
                SectionHeader("Nearby Signal Found • Add to Chats")
            }
            items(items = newNearbyPeers, key = { "new_${it.deviceAddress}" }) { peer ->
                GlassCard(
                    shape = RoundedCornerShape(20.dp),
                    borderColor = StatusReady.copy(alpha = 0.4f),
                    contentPadding = PaddingValues(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        MonogramAvatar(name = peer.deviceName, size = 46.dp, accentColor = StatusReady)
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = peer.deviceName,
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${peer.statusLabel} • Nearby Wi-Fi Direct",
                                style = MaterialTheme.typography.bodySmall,
                                color = StatusReady,
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = { onAddPeer(peer) },
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = StatusReady,
                                contentColor = ObsidianBg,
                            ),
                            modifier = Modifier.testTag("add_peer_chat_${peer.deviceAddress}"),
                        ) {
                            Icon(Icons.Rounded.PersonAdd, null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Request", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }

        if (chats.isNotEmpty()) {
            item(key = "search") {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = onSearchChange,
                    placeholder = { Text("Search chats", color = TextTertiary) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = stringResource(R.string.cd_search),
                            tint = TextSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    colors = glassTextFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("chats_search_input"),
                )
            }
        }

        if (filteredChats.isEmpty() && newNearbyPeers.isEmpty()) {
            item(key = "empty") {
                GlassCard(
                    contentPadding = PaddingValues(28.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(54.dp)
                                .clip(CircleShape)
                                .background(Color(0x16FFFFFF))
                                .border(0.75.dp, GlassHairline, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.WifiTethering,
                                contentDescription = null,
                                tint = AccentIce,
                                modifier = Modifier.size(26.dp),
                            )
                        }
                        Spacer(modifier = Modifier.height(14.dp))
                        Text(
                            text = if (gate.isReadyForDiscovery) "Waiting for nearby phones…" else "Complete setup above",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "When another phone running OF Chat comes in range, it will appear right here so you can tap Add to chat.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                        )
                        if (gate.isReadyForDiscovery) {
                            Spacer(modifier = Modifier.height(14.dp))
                            Button(
                                onClick = onOpenDiscover,
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = AccentIce, contentColor = ObsidianBg),
                            ) {
                                Text("Open Requests", fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        } else {
            items(items = filteredChats, key = { it.chatId }) { chat ->
                val connected = isChatConnected(chat, p2pState)
                val connecting = !connected && isChatConnecting(chat, p2pState)
                val approval = findApprovalStatus(chat, connectionRequests)
                val activity = if (connected) peerActivities[chat.peerId] else null
                ChatThreadCard(
                    chat = chat,
                    isConnected = connected,
                    isConnecting = connecting,
                    isTyping = connected && chat.peerId in typingPeerIds,
                    peerActivity = activity,
                    approvalStatus = approval,
                    onClick = { onOpenChat(chat.chatId) },
                )
            }
        }
    }
}

@Composable
private fun InlineGateRow(
    icon: ImageVector,
    title: String,
    actionLabel: String,
    onAction: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0x10FFFFFF))
            .border(0.6.dp, GlassHairline, RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = StatusWarning, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = TextPrimary,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onAction) {
            Text(actionLabel, color = AccentIce, fontWeight = FontWeight.SemiBold)
        }
    }
}

private fun isChatConnected(chat: ChatThreadEntity, p2pState: P2pEngineState): Boolean {
    if (!p2pState.isConnected) return false
    if (chat.peerId.isNotBlank() && p2pState.connectedPeerNodeId == chat.peerId) return true
    val chatAddr = chat.deviceAddress.takeIf { it.isNotBlank() && it != RelayRepository.PLACEHOLDER_MAC }
    val connAddr = p2pState.connectedDeviceAddress?.takeIf { it.isNotBlank() && it != RelayRepository.PLACEHOLDER_MAC }
    return chatAddr != null && connAddr != null && chatAddr.equals(connAddr, ignoreCase = true)
}

private fun isChatConnecting(chat: ChatThreadEntity, p2pState: P2pEngineState): Boolean {
    if (p2pState.isConnected) return false
    if (!p2pState.isConnecting && !p2pState.groupFormed) return false
    if (chat.peerId.isNotBlank() && p2pState.connectedPeerNodeId == chat.peerId) return true
    val chatAddr = chat.deviceAddress.takeIf { it.isNotBlank() && it != RelayRepository.PLACEHOLDER_MAC }
    val connAddr = p2pState.connectedDeviceAddress?.takeIf { it.isNotBlank() && it != RelayRepository.PLACEHOLDER_MAC }
    return chatAddr != null && connAddr != null && chatAddr.equals(connAddr, ignoreCase = true)
}

private fun findApprovalStatus(
    chat: ChatThreadEntity,
    requests: List<ConnectionRequestItem>,
): RequestStatus? {
    requests.firstOrNull { it.peerId == chat.peerId }?.let { return it.status }
    val chatAddr = chat.deviceAddress.takeIf { it.isNotBlank() && it != RelayRepository.PLACEHOLDER_MAC }
    if (chatAddr != null) {
        requests.firstOrNull {
            it.deviceAddress.isNotBlank() && it.deviceAddress.equals(chatAddr, ignoreCase = true)
        }?.let { return it.status }
    }
    return null
}

@Composable
private fun ChatThreadCard(
    chat: ChatThreadEntity,
    isConnected: Boolean,
    isConnecting: Boolean,
    isTyping: Boolean,
    peerActivity: String?,
    approvalStatus: RequestStatus?,
    onClick: () -> Unit,
) {
    val palette = ChatThemes.byId(chat.themeId)
    GlassCard(
        shape = RoundedCornerShape(20.dp),
        borderColor = GlassHairline,
        contentPadding = PaddingValues(14.dp),
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("chat_item_${chat.chatId}"),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(contentAlignment = Alignment.BottomEnd) {
                MonogramAvatar(
                    name = chat.peerName,
                    avatarUri = chat.peerAvatarUri,
                    size = 50.dp,
                    accentColor = palette.accent,
                )
                Box(
                    modifier = Modifier
                        .size(13.dp)
                        .clip(CircleShape)
                        .background(palette.swatch)
                        .border(1.5.dp, Color(0xFF0A0D14), CircleShape),
                )
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = chat.peerName,
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = MediaHelper.formatDayOrTime(chat.lastMessageTime),
                        style = MaterialTheme.typography.labelSmall,
                        color = TextTertiary,
                    )
                }

                Spacer(modifier = Modifier.height(4.dp))

                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (chat.lockEnabled) {
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = stringResource(R.string.cd_lock_badge),
                            tint = StatusWarning,
                            modifier = Modifier.size(13.dp),
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                    }
                    val isRecordingVoice = peerActivity == "RECORDING"
                    val isTypingNow = peerActivity == "TYPING" || (peerActivity == null && isTyping)
                    val isActive = isRecordingVoice || isTypingNow
                    Text(
                        text = when {
                            isRecordingVoice -> "Recording voice…"
                            isTypingNow -> "Typing…"
                            chat.lockEnabled -> "Locked conversation"
                            else -> chat.lastMessagePreview
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isActive) palette.accent else TextSecondary,
                        fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (chat.unreadCount > 0) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(palette.accent)
                                .padding(horizontal = 7.dp, vertical = 2.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = chat.unreadCount.toString(),
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFF06070B),
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                StatusPill(
                    label = when {
                        approvalStatus == RequestStatus.REJECTED -> "REJECTED"
                        approvalStatus == RequestStatus.PENDING_INCOMING -> "REQUEST • ACCEPT/REJECT"
                        approvalStatus == RequestStatus.PENDING_OUTGOING -> "PENDING APPROVAL"
                        isConnected && approvalStatus == RequestStatus.ACCEPTED -> "ACCEPTED • CONNECTED"
                        isConnected -> "CONNECTED • DIRECT"
                        isConnecting -> "CONNECTING…"
                        else -> "DISCONNECTED • RECONNECT"
                    },
                    tint = when {
                        approvalStatus == RequestStatus.REJECTED -> StatusDanger
                        approvalStatus == RequestStatus.PENDING_INCOMING ||
                            approvalStatus == RequestStatus.PENDING_OUTGOING -> StatusWarning
                        isConnected -> StatusReady
                        isConnecting -> StatusWarning
                        else -> StatusDanger
                    },
                    icon = Icons.Rounded.Shield,
                )
            }
        }
    }
}
