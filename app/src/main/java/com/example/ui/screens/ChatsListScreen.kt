package com.example.ui.screens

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
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material.icons.rounded.WifiTetheringOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.db.ChatThreadEntity
import com.example.data.db.LinkType
import com.example.data.prefs.LocalProfile
import com.example.p2p.EnvironmentGateState
import com.example.p2p.P2pEngineState
import com.example.ui.components.GlassCard
import com.example.ui.components.MonogramAvatar
import com.example.ui.components.StatusPill
import com.example.ui.theme.AccentIce
import com.example.ui.theme.ChatThemes
import com.example.ui.theme.GlassHairline
import com.example.ui.theme.StatusReady
import com.example.ui.theme.StatusRelay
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
    onOpenChat: (String) -> Unit,
    onOpenDiscover: () -> Unit,
    onOpenSelfNotes: () -> Unit,
    onNotify: (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val filteredChats by remember(chats, searchQuery) {
        derivedStateOf {
            val q = searchQuery.trim().lowercase()
            if (q.isEmpty()) chats
            else chats.filter {
                it.peerName.lowercase().contains(q) || it.lastMessagePreview.lowercase().contains(q)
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
                    name = profile.displayName.ifBlank { "R" },
                    avatarUri = profile.avatarUri,
                    size = 44.dp,
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Relay",
                        style = MaterialTheme.typography.headlineMedium,
                        color = TextPrimary,
                    )
                    Text(
                        text = profile.displayName.ifBlank { "Local node" },
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )
                }
                IconButton(
                    onClick = onOpenSelfNotes,
                    modifier = Modifier.testTag("open_self_notes_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.EditNote,
                        contentDescription = stringResource(R.string.cd_new_note),
                        tint = AccentIce,
                    )
                }
            }
        }

        item(key = "env_strip") {
            val ready = gate.isReadyForDiscovery
            val statusColor = when {
                p2pState.isConnected -> StatusReady
                ready -> StatusRelay
                else -> StatusWarning
            }
            val statusText = when {
                p2pState.isConnected -> "Direct P2P Connected • ${p2pState.connectedPeerSummary ?: "1 hop"}"
                ready -> "Environment ready • Tap to discover peers"
                else -> "Setup needed: ${gate.missingItems.joinToString(", ")}"
            }
            GlassCard(
                shape = RoundedCornerShape(18.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                borderColor = statusColor.copy(alpha = 0.28f),
                onClick = onOpenDiscover,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("env_status_strip"),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = if (ready || p2pState.isConnected) {
                            Icons.Rounded.WifiTethering
                        } else {
                            Icons.Rounded.WifiTetheringOff
                        },
                        contentDescription = null,
                        tint = statusColor,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = if (ready) "Find" else "Fix",
                        style = MaterialTheme.typography.labelMedium,
                        color = statusColor,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }

        item(key = "search") {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchChange,
                placeholder = { Text("Search encrypted threads", color = TextTertiary) },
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

        if (filteredChats.isEmpty()) {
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
                            text = if (searchQuery.isBlank()) "No peer conversations yet" else "No matches found",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Discover nearby Android devices on Wi-Fi Direct, or open Saved Notes to try E2EE loopback messaging.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            StatusPill(
                                label = "Open Discover",
                                tint = AccentIce,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(100.dp))
                                    .clickable(onClick = onOpenDiscover),
                            )
                            StatusPill(
                                label = "Self Notes",
                                tint = StatusReady,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(100.dp))
                                    .clickable(onClick = onOpenSelfNotes),
                            )
                        }
                    }
                }
            }
        } else {
            items(items = filteredChats, key = { it.chatId }) { chat ->
                ChatThreadCard(
                    chat = chat,
                    onClick = { onOpenChat(chat.chatId) },
                )
            }
        }

        item(key = "developer_contact_footer") {
            Spacer(modifier = Modifier.height(6.dp))
            com.example.ui.components.DeveloperContactCard(
                onOpenFailed = { onNotify("Could not open browser for Facebook profile.") },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("chats_developer_contact_button"),
            )
        }
    }
}

@Composable
private fun ChatThreadCard(
    chat: ChatThreadEntity,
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
                // Per-chat theme indicator dot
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
                    Text(
                        text = if (chat.lockEnabled) "Locked conversation" else chat.lastMessagePreview,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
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

                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val linkLabel = when (chat.linkType) {
                        LinkType.SELF -> "SELF • E2EE"
                        LinkType.RELAY -> "${chat.hopCount} HOPS • RELAY"
                        else -> "DIRECT • 1 HOP"
                    }
                    val linkTint = when (chat.linkType) {
                        LinkType.SELF -> AccentIce
                        LinkType.RELAY -> StatusRelay
                        else -> StatusReady
                    }
                    StatusPill(
                        label = linkLabel,
                        tint = linkTint,
                        icon = Icons.Rounded.Shield,
                    )
                    if (chat.themeId != "obsidian_slate") {
                        Text(
                            text = palette.name,
                            style = MaterialTheme.typography.labelSmall,
                            color = TextTertiary,
                        )
                    }
                }
            }
        }
    }
}
