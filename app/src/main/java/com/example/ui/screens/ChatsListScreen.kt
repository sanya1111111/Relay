package com.example.ui.screens

import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.heightIn
import com.example.ui.theme.GlassSurface
import com.example.R
import com.example.data.AppThemeMode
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
    blockedPeerKeys: Set<String> = emptySet(),
    connectionRequests: List<ConnectionRequestItem> = emptyList(),
    themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    onCycleThemeMode: () -> Unit = {},
    onUpdateProfile: (name: String, bio: String, pickedAvatar: android.net.Uri?, keepExisting: Boolean) -> Unit = { _, _, _, _ -> },
    onToggleBlockChat: (ChatThreadEntity) -> Unit = {},
    onEnableLockChat: (chatId: String, pin: String, biometric: Boolean) -> Unit = { _, _, _ -> },
    onDisableLockChat: (chatId: String) -> Unit = {},
    onDeleteChat: (chatId: String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var longPressTargetChat by remember { mutableStateOf<ChatThreadEntity?>(null) }
    var lockConfigTargetChat by remember { mutableStateOf<ChatThreadEntity?>(null) }
    var deleteConfirmTargetChat by remember { mutableStateOf<ChatThreadEntity?>(null) }
    var showEditProfileDialog by remember { mutableStateOf(false) }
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

    // Nearby unconnected signals discovered in background (Wi-Fi Direct + Same Wi-Fi LAN) NOT yet added as chats
    val newNearbyPeers by remember(
        p2pState.discoveredPeers,
        p2pState.lanPeers,
        p2pState.connectedDeviceAddress,
        p2pState.connectedPeerTransports,
        chats,
    ) {
        derivedStateOf {
            val existingPeerIds = chats.map { it.peerId }.filter { it.isNotBlank() }.toSet()
            val existingAddresses = chats
                .map { it.deviceAddress }
                .filter { it.isNotBlank() && it != RelayRepository.PLACEHOLDER_MAC }
                .map { it.lowercase() }
                .toSet()
            val existingNames = chats.map { it.peerName.lowercase() }.toSet()
            val connectedAddr = p2pState.connectedDeviceAddress
                ?.takeIf { it.isNotBlank() && it != RelayRepository.PLACEHOLDER_MAC }
                ?.lowercase()

            val lanCandidates = p2pState.lanPeers.filter { peer ->
                val nid = peer.nodeId
                (nid.isBlank() || (nid !in existingPeerIds && !p2pState.connectedPeerTransports.containsKey(nid))) &&
                    peer.deviceName.lowercase() !in existingNames
            }
            val directCandidates = p2pState.discoveredPeers.filter { peer ->
                val addr = peer.deviceAddress.lowercase()
                !peer.isConnected &&
                    addr != connectedAddr &&
                    addr !in existingAddresses &&
                    peer.deviceName.lowercase() !in existingNames &&
                    lanCandidates.none { it.deviceName.equals(peer.deviceName, ignoreCase = true) }
            }
            lanCandidates + directCandidates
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
                IconButton(
                    onClick = onCycleThemeMode,
                    modifier = Modifier.testTag("home_theme_toggle_button"),
                ) {
                    val (icon, desc) = when (themeMode) {
                        AppThemeMode.SYSTEM -> Icons.Rounded.BrightnessAuto to "Theme: System default (tap for Light)"
                        AppThemeMode.LIGHT -> Icons.Rounded.LightMode to "Theme: Light (tap for Dark)"
                        AppThemeMode.DARK -> Icons.Rounded.DarkMode to "Theme: Dark (tap for System)"
                    }
                    Icon(
                        imageVector = icon,
                        contentDescription = desc,
                        tint = AccentIce,
                    )
                }
                IconButton(
                    onClick = { showEditProfileDialog = true },
                    modifier = Modifier.testTag("home_edit_profile_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Edit,
                        contentDescription = "Edit profile",
                        tint = AccentIce,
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
                val lanCount = p2pState.connectedPeerTransports.values.count { it == "LAN" }
                val anyConnected = p2pState.isConnected || lanCount > 0
                val activeColor = when {
                    anyConnected -> StatusReady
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
                        if (anyConnected) {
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
                                p2pState.isConnected && lanCount > 0 ->
                                    "Connected • ${p2pState.connectedPeerName ?: "Direct P2P"} + $lanCount Same Wi-Fi"
                                p2pState.isConnected ->
                                    "Connected • ${p2pState.connectedPeerName ?: p2pState.connectedPeerSummary ?: "Direct P2P"}"
                                lanCount > 0 ->
                                    "Connected • $lanCount on Same Wi-Fi (Router)"
                                p2pState.isConnecting ->
                                    p2pState.statusMessage
                                else ->
                                    "Scanning nearby & Same Wi-Fi…"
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
                                text = if (peer.isLan) "Same Wi-Fi • Router" else "${peer.statusLabel} • Nearby Wi-Fi Direct",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (peer.isLan) AccentIce else StatusReady,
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
                val transport = p2pState.connectedPeerTransports[chat.peerId]
                val connecting = !connected && isChatConnecting(chat, p2pState)
                val approval = findApprovalStatus(chat, connectionRequests)
                val activity = if (connected) peerActivities[chat.peerId] else null
                val blocked = isChatBlocked(chat, blockedPeerKeys)
                ChatThreadCard(
                    chat = chat,
                    isConnected = connected,
                    isConnecting = connecting,
                    transport = transport,
                    isTyping = connected && chat.peerId in typingPeerIds,
                    peerActivity = activity,
                    isBlocked = blocked,
                    approvalStatus = approval,
                    onClick = { onOpenChat(chat.chatId) },
                    onLongClick = { longPressTargetChat = chat },
                )
            }
        }
    }

    // Long-press action overlay tied visually to the selected chat
    longPressTargetChat?.let { target ->
        val blocked = isChatBlocked(target, blockedPeerKeys)
        ChatThreadActionDialog(
            chat = target,
            isBlocked = blocked,
            onDismiss = { longPressTargetChat = null },
            onLockAction = {
                longPressTargetChat = null
                lockConfigTargetChat = target
            },
            onBlockToggle = {
                longPressTargetChat = null
                onToggleBlockChat(target)
            },
            onDelete = {
                longPressTargetChat = null
                deleteConfirmTargetChat = target
            },
        )
    }

    // Lock / Unlock PIN dialog triggered straight from Home long-press
    lockConfigTargetChat?.let { target ->
        var pin by remember(target.chatId) { mutableStateOf("") }
        var bio by remember(target.chatId) { mutableStateOf(target.biometricEnabled) }
        val supportsBio = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
        AlertDialog(
            onDismissRequest = { lockConfigTargetChat = null },
            containerColor = GlassSurface,
            titleContentColor = TextPrimary,
            textContentColor = TextSecondary,
            title = { Text(if (target.lockEnabled) "Manage Lock • ${target.peerName}" else "Lock Chat • ${target.peerName}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Set a 4-digit PIN to protect this conversation.", style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(
                        value = pin,
                        onValueChange = { if (it.length <= 4 && it.all { ch -> ch.isDigit() }) pin = it },
                        label = { Text("4-digit PIN") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        colors = glassTextFieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (supportsBio) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Text("Allow biometric unlock", style = MaterialTheme.typography.bodyMedium, color = TextPrimary, modifier = Modifier.weight(1f))
                            Switch(
                                checked = bio,
                                onCheckedChange = { bio = it },
                                colors = SwitchDefaults.colors(checkedThumbColor = ObsidianBg, checkedTrackColor = AccentIce),
                            )
                        }
                    }
                }
            },
            dismissButton = {
                if (target.lockEnabled) {
                    TextButton(onClick = {
                        onDisableLockChat(target.chatId)
                        lockConfigTargetChat = null
                    }) {
                        Text("Remove Lock", color = StatusDanger)
                    }
                } else {
                    TextButton(onClick = { lockConfigTargetChat = null }) {
                        Text("Cancel", color = TextSecondary)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onEnableLockChat(target.chatId, pin, bio)
                        lockConfigTargetChat = null
                    },
                    enabled = pin.length == 4,
                    colors = ButtonDefaults.buttonColors(containerColor = AccentIce, contentColor = ObsidianBg),
                ) {
                    Text("Save Lock", fontWeight = FontWeight.SemiBold)
                }
            },
        )
    }

    // Confirm chat deletion dialog
    deleteConfirmTargetChat?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteConfirmTargetChat = null },
            containerColor = GlassSurface,
            titleContentColor = TextPrimary,
            textContentColor = TextSecondary,
            title = { Text("Delete chat with ${target.peerName}?") },
            text = { Text("This removes the local conversation and messages from this phone.") },
            dismissButton = {
                TextButton(onClick = { deleteConfirmTargetChat = null }) {
                    Text("Cancel", color = TextSecondary)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteChat(target.chatId)
                        deleteConfirmTargetChat = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = StatusDanger, contentColor = Color.White),
                ) {
                    Text("Delete", fontWeight = FontWeight.SemiBold)
                }
            },
        )
    }

    if (showEditProfileDialog) {
        EditProfileDialog(
            profile = profile,
            onDismiss = { showEditProfileDialog = false },
            onSave = { name, bio, picked, keepExisting ->
                onUpdateProfile(name, bio, picked, keepExisting)
                showEditProfileDialog = false
            },
        )
    }
}

private fun isChatBlocked(chat: ChatThreadEntity, blockedKeys: Set<String>): Boolean {
    if (blockedKeys.isEmpty()) return false
    if (chat.peerId.isNotBlank() && chat.peerId in blockedKeys) return true
    val addr = chat.deviceAddress.trim().lowercase()
    return addr.isNotBlank() && addr != RelayRepository.PLACEHOLDER_MAC.lowercase() && addr in blockedKeys
}

@Composable
private fun ChatThreadActionDialog(
    chat: ChatThreadEntity,
    isBlocked: Boolean,
    onDismiss: () -> Unit,
    onLockAction: () -> Unit,
    onBlockToggle: () -> Unit,
    onDelete: () -> Unit,
) {
    val palette = ChatThemes.byId(chat.themeId)
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xA6030408))
                .clickable(onClick = onDismiss),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .padding(horizontal = 24.dp)
                    .clickable(enabled = false, onClick = {}),
            ) {
                // Highlighted chat header card so the user clearly sees which chat is selected
                GlassCard(
                    shape = RoundedCornerShape(22.dp),
                    borderColor = palette.accent.copy(alpha = 0.55f),
                    contentPadding = PaddingValues(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        MonogramAvatar(
                            name = chat.peerName,
                            avatarUri = chat.peerAvatarUri,
                            size = 46.dp,
                            accentColor = palette.accent,
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = chat.peerName,
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = if (isBlocked) "Blocked" else chat.lastMessagePreview,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (isBlocked) StatusDanger else TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                // Action menu right underneath the selected chat card
                GlassCard(
                    shape = RoundedCornerShape(22.dp),
                    borderColor = GlassHairline,
                    contentPadding = PaddingValues(vertical = 6.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    ChatActionRow(
                        icon = if (chat.lockEnabled) Icons.Rounded.LockOpen else Icons.Rounded.Lock,
                        label = if (chat.lockEnabled) "Manage Chat Lock" else "Lock Chat",
                        tint = StatusWarning,
                        testTag = "chat_lp_lock",
                        onClick = onLockAction,
                    )
                    HorizontalDivider(color = GlassHairline, thickness = 0.5.dp)
                    ChatActionRow(
                        icon = Icons.Rounded.Block,
                        label = if (isBlocked) "Unblock ${chat.peerName}" else "Block ${chat.peerName}",
                        tint = StatusWarning,
                        testTag = "chat_lp_block",
                        onClick = onBlockToggle,
                    )
                    HorizontalDivider(color = GlassHairline, thickness = 0.5.dp)
                    ChatActionRow(
                        icon = Icons.Rounded.DeleteOutline,
                        label = "Delete Chat",
                        tint = StatusDanger,
                        testTag = "chat_lp_delete",
                        onClick = onDelete,
                    )
                }
            }
        }
    }
}

@Composable
private fun ChatActionRow(
    icon: ImageVector,
    label: String,
    tint: Color,
    testTag: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 12.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
        Spacer(modifier = Modifier.width(14.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall,
            color = if (tint == StatusDanger) StatusDanger else TextPrimary,
            fontWeight = FontWeight.Medium,
        )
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
    if (chat.peerId.isNotBlank() && p2pState.connectedPeerTransports.containsKey(chat.peerId)) return true
    if (!p2pState.isConnected) return false
    if (chat.peerId.isNotBlank() && p2pState.connectedPeerNodeId == chat.peerId) return true
    val chatAddr = chat.deviceAddress.takeIf { it.isNotBlank() && it != RelayRepository.PLACEHOLDER_MAC }
    val connAddr = p2pState.connectedDeviceAddress?.takeIf { it.isNotBlank() && it != RelayRepository.PLACEHOLDER_MAC }
    return chatAddr != null && connAddr != null && chatAddr.equals(connAddr, ignoreCase = true)
}

private fun isChatConnecting(chat: ChatThreadEntity, p2pState: P2pEngineState): Boolean {
    if (chat.peerId.isNotBlank() && p2pState.connectedPeerTransports.containsKey(chat.peerId)) return false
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChatThreadCard(
    chat: ChatThreadEntity,
    isConnected: Boolean,
    isConnecting: Boolean,
    transport: String? = null,
    isTyping: Boolean,
    peerActivity: String?,
    isBlocked: Boolean,
    approvalStatus: RequestStatus?,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val palette = ChatThemes.byId(chat.themeId)
    GlassCard(
        shape = RoundedCornerShape(20.dp),
        borderColor = if (isBlocked) StatusDanger.copy(alpha = 0.45f) else GlassHairline,
        contentPadding = PaddingValues(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            )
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
                        isBlocked -> "BLOCKED"
                        approvalStatus == RequestStatus.REJECTED -> "REJECTED"
                        approvalStatus == RequestStatus.PENDING_INCOMING -> "REQUEST • ACCEPT/REJECT"
                        approvalStatus == RequestStatus.PENDING_OUTGOING -> "PENDING APPROVAL"
                        isConnected && transport == "LAN" && approvalStatus == RequestStatus.ACCEPTED -> "CONNECTED • SAME WI-FI"
                        isConnected && transport == "LAN" -> "SAME WI-FI • APPROVAL REQ"
                        isConnected && approvalStatus == RequestStatus.ACCEPTED -> "ACCEPTED • CONNECTED"
                        isConnected -> "CONNECTED • DIRECT"
                        isConnecting -> "CONNECTING…"
                        else -> "DISCONNECTED • RECONNECT"
                    },
                    tint = when {
                        isBlocked -> StatusDanger
                        approvalStatus == RequestStatus.REJECTED -> StatusDanger
                        approvalStatus == RequestStatus.PENDING_INCOMING ||
                            approvalStatus == RequestStatus.PENDING_OUTGOING -> StatusWarning
                        isConnected -> StatusReady
                        isConnecting -> StatusWarning
                        else -> StatusDanger
                    },
                    icon = if (isBlocked) Icons.Rounded.Block else Icons.Rounded.Shield,
                )
            }
        }
    }
}
