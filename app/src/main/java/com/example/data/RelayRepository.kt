package com.example.data

import android.content.Context
import android.net.Uri
import android.util.Base64
import com.example.crypto.E2eeCryptoManager
import com.example.data.backup.BackupManager
import com.example.data.backup.BackupPayload
import com.example.data.db.ChatThreadEntity
import com.example.data.db.DeliveryState
import com.example.data.db.LinkType
import com.example.data.db.MessageEntity
import com.example.data.db.MessageType
import com.example.data.db.PeerEntity
import com.example.data.db.RelayDao
import com.example.data.prefs.LocalProfile
import com.example.data.prefs.LocalProfileStore
import com.example.p2p.PacketKind
import com.example.p2p.PeerHandshake
import com.example.p2p.RelayPacket
import com.example.p2p.WifiDirectRelayEngine
import com.example.util.EmojiUtils
import kotlinx.coroutines.flow.Flow
import java.io.File
import java.util.UUID

data class IncomingMessageInfo(
    val chatId: String,
    val senderName: String,
    val previewText: String,
    val isLocked: Boolean,
)

class RelayRepository(
    private val context: Context,
    private val dao: RelayDao,
    val profileStore: LocalProfileStore,
    val crypto: E2eeCryptoManager,
    val p2pEngine: WifiDirectRelayEngine,
) {
    val profileFlow: Flow<LocalProfile> = profileStore.profileFlow
    val chatsFlow: Flow<List<ChatThreadEntity>> = dao.observeAllChats()
    val peersFlow: Flow<List<PeerEntity>> = dao.observePeers()

    fun observeChat(chatId: String): Flow<ChatThreadEntity?> = dao.observeChat(chatId)
    fun observeMessages(chatId: String): Flow<List<MessageEntity>> = dao.observeMessages(chatId)

    private fun cleanDeviceAddress(addr: String?): String {
        val trimmed = addr?.trim().orEmpty()
        return if (trimmed.isBlank() || trimmed == PLACEHOLDER_MAC) "" else trimmed
    }

    /** Removes legacy self-chat and merges any duplicate chat rows created for the same peer. */
    suspend fun deduplicateChats() {
        dao.deleteMessagesForChat(LEGACY_SELF_CHAT_ID)
        dao.deleteChat(LEGACY_SELF_CHAT_ID)

        val all = dao.getAllChatsSnapshot()
            .filter { it.chatId != LEGACY_SELF_CHAT_ID }
        if (all.size <= 1) return

        val handledIds = mutableSetOf<String>()

        // 1) Merge chats sharing the same real deviceAddress
        val byAddress = all
            .filter { cleanDeviceAddress(it.deviceAddress).isNotEmpty() }
            .groupBy { cleanDeviceAddress(it.deviceAddress).lowercase() }
        for ((_, group) in byAddress) {
            if (group.size <= 1) continue
            val kept = mergeChatGroup(group)
            group.filter { it.chatId != kept.chatId }.forEach { handledIds.add(it.chatId) }
        }

        // 2) Merge chats sharing the same node-ID peerId
        val remaining = dao.getAllChatsSnapshot().filter { it.chatId != LEGACY_SELF_CHAT_ID && it.chatId !in handledIds }
        val byPeerId = remaining
            .filter { it.peerId.startsWith("node-") }
            .groupBy { it.peerId }
        for ((_, group) in byPeerId) {
            if (group.size <= 1) continue
            mergeChatGroup(group)
        }
    }

    private suspend fun mergeChatGroup(group: List<ChatThreadEntity>): ChatThreadEntity {
        val canonical = group
            .sortedWith(
                compareByDescending<ChatThreadEntity> { it.peerId.startsWith("node-") }
                    .thenByDescending { it.peerPublicKeyBase64.isNotBlank() }
                    .thenByDescending { it.lastMessageTime },
            )
            .first()

        var merged = canonical
        for (dup in group) {
            if (dup.chatId == canonical.chatId) continue
            dao.moveMessagesToChat(dup.chatId, canonical.chatId)
            val useDupPreview = dup.lastMessageTime > merged.lastMessageTime && dup.lastMessagePreview.isNotBlank()
            merged = merged.copy(
                peerName = if (merged.peerId.startsWith("node-") && merged.peerName.isNotBlank()) {
                    merged.peerName
                } else {
                    dup.peerName.ifBlank { merged.peerName }
                },
                deviceAddress = cleanDeviceAddress(merged.deviceAddress).ifBlank { cleanDeviceAddress(dup.deviceAddress) },
                peerPublicKeyBase64 = merged.peerPublicKeyBase64.ifBlank { dup.peerPublicKeyBase64 },
                safetyNumber = merged.safetyNumber.ifBlank { dup.safetyNumber },
                themeId = if (merged.themeId != "obsidian_slate") merged.themeId else dup.themeId,
                lockEnabled = merged.lockEnabled || dup.lockEnabled,
                pinSaltHex = merged.pinSaltHex.ifBlank { dup.pinSaltHex },
                pinHashHex = merged.pinHashHex.ifBlank { dup.pinHashHex },
                biometricEnabled = merged.biometricEnabled || dup.biometricEnabled,
                lastMessagePreview = if (useDupPreview) dup.lastMessagePreview else merged.lastMessagePreview,
                lastMessageTime = maxOf(merged.lastMessageTime, dup.lastMessageTime),
                unreadCount = merged.unreadCount + dup.unreadCount,
                linkType = LinkType.DIRECT,
                hopCount = 1,
            )
            dao.deleteChat(dup.chatId)
        }
        dao.upsertChat(merged)
        return merged
    }

    /** Removes the old self-chat loopback thread so only real peer conversations exist. */
    suspend fun removeSelfChat() {
        deduplicateChats()
    }

    /**
     * Handles an incoming direct HELLO handshake, merging any temporary `p2p_<MAC>` row
     * into the single canonical `peer_<nodeId>` chat so duplicate names never appear.
     */
    suspend fun handlePeerHandshake(handshake: PeerHandshake): String {
        val canonicalChatId = "peer_${handshake.nodeId}"
        val realAddr = cleanDeviceAddress(handshake.deviceAddress)
            .ifBlank { cleanDeviceAddress(p2pEngine.state.value.connectedDeviceAddress) }

        val byCanonicalId = dao.getChatById(canonicalChatId)
        val byPeerId = dao.getChatByPeerId(handshake.nodeId)
        val byAddress = if (realAddr.isNotEmpty()) dao.getChatByDeviceAddress(realAddr) else null

        val safety = crypto.computeSafetyNumber(handshake.publicKeyBase64)
        val now = System.currentTimeMillis()
        val displayName = handshake.displayName.ifBlank { "OF Chat Peer" }

        // Gather all existing rows referring to this same physical peer
        val matches = listOfNotNull(byCanonicalId, byPeerId, byAddress).distinctBy { it.chatId }

        if (matches.isEmpty()) {
            val chat = ChatThreadEntity(
                chatId = canonicalChatId,
                peerId = handshake.nodeId,
                peerName = displayName,
                peerBio = "Direct Wi-Fi P2P • Connected",
                themeId = "obsidian_slate",
                lastMessagePreview = "Connected — encrypted link ready",
                lastMessageTime = now,
                linkType = LinkType.DIRECT,
                hopCount = 1,
                safetyNumber = safety,
                peerPublicKeyBase64 = handshake.publicKeyBase64,
                deviceAddress = realAddr,
            )
            dao.upsertChat(chat)
            return canonicalChatId
        }

        // Preserve metadata/messages from every matched row into canonicalChatId
        val base = byCanonicalId ?: matches.first()
        var merged = base.copy(
            chatId = canonicalChatId,
            peerId = handshake.nodeId,
            peerName = displayName,
            peerBio = "Direct Wi-Fi P2P • Connected",
            peerPublicKeyBase64 = handshake.publicKeyBase64.ifBlank { base.peerPublicKeyBase64 },
            safetyNumber = safety.ifBlank { base.safetyNumber },
            deviceAddress = realAddr.ifBlank { cleanDeviceAddress(base.deviceAddress) },
            linkType = LinkType.DIRECT,
            hopCount = 1,
        )

        for (old in matches) {
            if (old.chatId == canonicalChatId) continue
            dao.moveMessagesToChat(old.chatId, canonicalChatId)
            val useOldPreview = old.lastMessageTime > merged.lastMessageTime && old.lastMessagePreview.isNotBlank()
            merged = merged.copy(
                themeId = if (merged.themeId != "obsidian_slate") merged.themeId else old.themeId,
                lockEnabled = merged.lockEnabled || old.lockEnabled,
                pinSaltHex = merged.pinSaltHex.ifBlank { old.pinSaltHex },
                pinHashHex = merged.pinHashHex.ifBlank { old.pinHashHex },
                biometricEnabled = merged.biometricEnabled || old.biometricEnabled,
                lastMessagePreview = if (useOldPreview) old.lastMessagePreview else merged.lastMessagePreview,
                lastMessageTime = maxOf(merged.lastMessageTime, old.lastMessageTime),
                unreadCount = merged.unreadCount + old.unreadCount,
                deviceAddress = merged.deviceAddress.ifBlank { cleanDeviceAddress(old.deviceAddress) },
            )
            dao.deleteChat(old.chatId)
        }

        dao.upsertChat(merged)
        return canonicalChatId
    }

    suspend fun openOrCreatePeerChat(
        peerId: String,
        peerName: String,
        deviceAddress: String,
        peerPubKey: String = "",
        preferIncomingDisplayName: Boolean = false,
    ): String {
        val realAddr = cleanDeviceAddress(deviceAddress)
        val connectedNodeId = p2pEngine.state.value.connectedPeerNodeId
        val connectedAddr = cleanDeviceAddress(p2pEngine.state.value.connectedDeviceAddress)

        // Reuse existing node-ID chat if this device address is already paired with it
        val existingByAddr = if (realAddr.isNotEmpty()) dao.getChatByDeviceAddress(realAddr) else null
        val existingByPeerId = if (peerId.startsWith("node-")) dao.getChatByPeerId(peerId) else null
        val existingByConnected = if (
            peerId.startsWith("p2p_") &&
            connectedNodeId != null &&
            realAddr.isNotEmpty() &&
            realAddr.equals(connectedAddr, ignoreCase = true)
        ) {
            dao.getChatByPeerId(connectedNodeId)
        } else null

        val existing = existingByPeerId ?: existingByConnected ?: existingByAddr
        if (existing != null) {
            val shouldUpdateName = preferIncomingDisplayName && peerName.isNotBlank()
            val updatedAddr = cleanDeviceAddress(existing.deviceAddress).ifBlank { realAddr }
            val updatedKey = existing.peerPublicKeyBase64.ifBlank { peerPubKey }
            val updatedSafety = if (peerPubKey.isNotBlank()) crypto.computeSafetyNumber(peerPubKey) else existing.safetyNumber
            if (shouldUpdateName || updatedAddr != existing.deviceAddress || updatedKey != existing.peerPublicKeyBase64) {
                dao.upsertChat(
                    existing.copy(
                        peerName = if (shouldUpdateName) peerName else existing.peerName,
                        deviceAddress = updatedAddr,
                        peerPublicKeyBase64 = updatedKey,
                        safetyNumber = updatedSafety,
                        linkType = LinkType.DIRECT,
                        hopCount = 1,
                    ),
                )
            }
            return existing.chatId
        }

        val chatId = if (peerId.startsWith("node-")) {
            "peer_$peerId"
        } else {
            val idSeed = realAddr.ifBlank { peerId }.replace(":", "")
            "peer_$idSeed"
        }

        val safety = crypto.computeSafetyNumber(peerPubKey)
        dao.upsertChat(
            ChatThreadEntity(
                chatId = chatId,
                peerId = peerId,
                peerName = peerName.ifBlank { "OF Chat Peer" },
                peerBio = "Direct Wi-Fi P2P peer",
                themeId = "obsidian_slate",
                lastMessagePreview = "Peer added — tap Connect to chat",
                lastMessageTime = System.currentTimeMillis(),
                linkType = LinkType.DIRECT,
                hopCount = 1,
                safetyNumber = safety,
                peerPublicKeyBase64 = peerPubKey,
                deviceAddress = realAddr,
            ),
        )
        return chatId
    }

    suspend fun sendTextMessage(
        chatId: String,
        text: String,
        senderId: String,
        senderName: String,
    ): Boolean {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return false
        val chat = dao.getChatById(chatId) ?: return false
        val analysis = EmojiUtils.analyze(trimmed)
        val now = System.currentTimeMillis()
        val msgId = UUID.randomUUID().toString()
        val envelope = crypto.encryptForPeer(trimmed, chat.peerPublicKeyBase64)

        dao.upsertMessage(
            MessageEntity(
                messageId = msgId,
                chatId = chatId,
                senderId = senderId,
                isOutgoing = true,
                type = MessageType.TEXT,
                textContent = trimmed,
                isJumboEmoji = analysis.isJumbo,
                hopCount = 1,
                relayPath = "direct P2P",
                encryptedPreview = envelope.previewTag,
                deliveryState = DeliveryState.SENDING,
                timestampMillis = now,
            ),
        )
        dao.updateChatPreview(chatId, trimmed, now, 0)

        // Use DIRECT fallback if peer hasn't completed node-ID handshake yet
        val recipientId = if (chat.peerId.startsWith("node-")) chat.peerId else "DIRECT"
        val packet = RelayPacket(
            packetId = msgId,
            kind = PacketKind.CHAT,
            senderId = senderId,
            senderName = senderName,
            senderPublicKeyBase64 = crypto.getLocalPublicKeyBase64(),
            recipientId = recipientId,
            messageType = MessageType.TEXT,
            ciphertextBase64 = envelope.ciphertextBase64,
            ivBase64 = envelope.ivBase64,
            hopCount = 1,
            ttl = 1,
            visitedNodes = listOf(senderId),
            timestampMillis = now,
        )
        val sent = p2pEngine.transmitPacket(packet)
        dao.updateMessageState(
            msgId,
            if (sent) DeliveryState.SENT else DeliveryState.FAILED,
        )
        return sent
    }

    suspend fun sendMediaMessage(
        chatId: String,
        senderId: String,
        senderName: String,
        type: String,
        label: String,
        uri: String,
        displayName: String,
        sizeBytes: Long,
        audioDurationSec: Int = 0,
    ): Boolean {
        val chat = dao.getChatById(chatId) ?: return false
        val now = System.currentTimeMillis()
        val msgId = UUID.randomUUID().toString()
        val envelope = crypto.encryptForPeer("$type:$displayName:$sizeBytes", chat.peerPublicKeyBase64)

        dao.upsertMessage(
            MessageEntity(
                messageId = msgId,
                chatId = chatId,
                senderId = senderId,
                isOutgoing = true,
                type = type,
                textContent = label,
                mediaUri = uri,
                mediaName = displayName,
                mediaSizeBytes = sizeBytes,
                audioDurationSec = audioDurationSec,
                hopCount = 1,
                relayPath = "direct P2P transfer",
                encryptedPreview = envelope.previewTag,
                deliveryState = DeliveryState.SENDING,
                timestampMillis = now,
            ),
        )
        val preview = when (type) {
            MessageType.IMAGE -> "Photo • $displayName"
            MessageType.VOICE -> "Voice note (${audioDurationSec}s)"
            MessageType.FILE -> "File • $displayName"
            else -> label
        }
        dao.updateChatPreview(chatId, preview, now, 0)

        val inlineBase64 = runCatching {
            val path = Uri.parse(uri).path ?: return@runCatching ""
            val file = File(path)
            if (file.exists() && file.length() in 1..524_288L) {
                Base64.encodeToString(file.readBytes(), Base64.NO_WRAP)
            } else {
                ""
            }
        }.getOrDefault("")

        val recipientId = if (chat.peerId.startsWith("node-")) chat.peerId else "DIRECT"
        val packet = RelayPacket(
            packetId = msgId,
            kind = PacketKind.CHAT,
            senderId = senderId,
            senderName = senderName,
            senderPublicKeyBase64 = crypto.getLocalPublicKeyBase64(),
            recipientId = recipientId,
            messageType = type,
            ciphertextBase64 = envelope.ciphertextBase64,
            ivBase64 = envelope.ivBase64,
            mediaDataBase64 = inlineBase64,
            mediaName = displayName,
            mediaSizeBytes = sizeBytes,
            audioDurationSec = audioDurationSec,
            hopCount = 1,
            ttl = 1,
            visitedNodes = listOf(senderId),
            timestampMillis = now,
        )
        val sent = p2pEngine.transmitPacket(packet)
        dao.updateMessageState(msgId, if (sent) DeliveryState.SENT else DeliveryState.FAILED)
        return sent
    }

    suspend fun sendCallSignal(
        kind: String,
        callId: String,
        senderId: String,
        senderName: String,
        recipientPeerId: String,
        isVideo: Boolean,
    ): Boolean {
        val targetId = if (recipientPeerId.startsWith("node-")) recipientPeerId else "DIRECT"
        val packet = RelayPacket(
            packetId = "sig_${UUID.randomUUID().toString().take(8)}",
            kind = kind,
            senderId = senderId,
            senderName = senderName,
            senderPublicKeyBase64 = crypto.getLocalPublicKeyBase64(),
            recipientId = targetId,
            callId = callId,
            isVideoCall = isVideo,
            hopCount = 1,
            ttl = 1,
            visitedNodes = listOf(senderId),
        )
        return p2pEngine.transmitPacket(packet)
    }

    suspend fun markMessageDelivered(messageId: String) {
        dao.updateMessageState(messageId, DeliveryState.DELIVERED)
    }

    suspend fun logCallEvent(
        chatId: String,
        senderId: String,
        isVideo: Boolean,
        durationSec: Int,
        labelOverride: String? = null,
    ) {
        if (dao.getChatById(chatId) == null) return
        val now = System.currentTimeMillis()
        val label = labelOverride ?: if (isVideo) {
            if (durationSec > 0) "Video call • ${durationSec}s" else "Missed video call"
        } else {
            if (durationSec > 0) "Audio call • ${durationSec}s" else "Missed audio call"
        }
        dao.upsertMessage(
            MessageEntity(
                messageId = UUID.randomUUID().toString(),
                chatId = chatId,
                senderId = senderId,
                isOutgoing = true,
                type = if (isVideo) MessageType.CALL_VIDEO else MessageType.CALL_AUDIO,
                textContent = label,
                audioDurationSec = durationSec,
                hopCount = 1,
                relayPath = "direct P2P",
                encryptedPreview = "udp:pcm-jpeg",
                deliveryState = DeliveryState.DELIVERED,
                timestampMillis = now,
            ),
        )
        dao.updateChatPreview(chatId, label, now, 0)
    }

    suspend fun handleIncomingPacket(packet: RelayPacket): IncomingMessageInfo {
        val plaintext = crypto.decryptFromPeer(
            ciphertextBase64 = packet.ciphertextBase64,
            ivBase64 = packet.ivBase64,
            peerPublicKeyBase64 = packet.senderPublicKeyBase64,
        ) ?: "[Encrypted message — verify keys]"

        val chatId = openOrCreatePeerChat(
            peerId = packet.senderId,
            peerName = packet.senderName,
            deviceAddress = packet.senderDeviceAddress,
            peerPubKey = packet.senderPublicKeyBase64,
            preferIncomingDisplayName = true,
        )

        var savedMediaUri: String? = null
        if (packet.mediaDataBase64.isNotBlank() && packet.mediaName.isNotBlank()) {
            runCatching {
                val bytes = Base64.decode(packet.mediaDataBase64, Base64.NO_WRAP)
                val folder = when (packet.messageType) {
                    MessageType.IMAGE -> "chat_images"
                    MessageType.VOICE -> "voice_notes"
                    else -> "chat_files"
                }
                val dir = File(context.filesDir, folder).apply { mkdirs() }
                val safe = packet.mediaName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
                val file = File(dir, "rx_${packet.packetId.take(6)}_$safe")
                file.writeBytes(bytes)
                savedMediaUri = Uri.fromFile(file).toString()
            }
        }

        val displayText = when (packet.messageType) {
            MessageType.IMAGE -> "Photo • ${packet.mediaName}"
            MessageType.VOICE -> "Voice note"
            MessageType.FILE -> packet.mediaName.ifBlank { "File" }
            else -> plaintext
        }
        val analysis = if (packet.messageType == MessageType.TEXT) {
            EmojiUtils.analyze(plaintext)
        } else {
            EmojiUtils.EmojiAnalysis(false, 0)
        }

        val existing = dao.getChatById(chatId)
        val unread = (existing?.unreadCount ?: 0) + 1
        dao.upsertMessage(
            MessageEntity(
                messageId = packet.packetId,
                chatId = chatId,
                senderId = packet.senderId,
                isOutgoing = false,
                type = packet.messageType,
                textContent = displayText,
                mediaUri = savedMediaUri,
                mediaName = packet.mediaName.ifBlank { null },
                mediaSizeBytes = packet.mediaSizeBytes,
                audioDurationSec = packet.audioDurationSec,
                isJumboEmoji = analysis.isJumbo,
                hopCount = 1,
                relayPath = "direct P2P",
                encryptedPreview = "gcm:${packet.ciphertextBase64.take(14)}…",
                deliveryState = DeliveryState.DELIVERED,
                timestampMillis = packet.timestampMillis,
            ),
        )
        dao.updateChatPreview(chatId, displayText, packet.timestampMillis, unread)

        return IncomingMessageInfo(
            chatId = chatId,
            senderName = existing?.peerName?.ifBlank { packet.senderName } ?: packet.senderName.ifBlank { "OF Chat Peer" },
            previewText = if (existing?.lockEnabled == true) "Locked message" else displayText,
            isLocked = existing?.lockEnabled == true,
        )
    }

    suspend fun setChatTheme(chatId: String, themeId: String) = dao.updateChatTheme(chatId, themeId)

    suspend fun enableChatLock(chatId: String, pin: String, biometricEnabled: Boolean) {
        val salt = crypto.generatePinSaltHex()
        val hash = crypto.hashPin(pin, salt)
        dao.updateChatLock(chatId, enabled = true, salt = salt, hash = hash, biometric = biometricEnabled)
    }

    suspend fun disableChatLock(chatId: String) {
        dao.updateChatLock(chatId, enabled = false, salt = "", hash = "", biometric = false)
    }

    fun verifyChatPin(chat: ChatThreadEntity, pin: String): Boolean =
        crypto.verifyPin(pin, chat.pinSaltHex, chat.pinHashHex)

    suspend fun clearUnread(chatId: String) = dao.clearUnread(chatId)

    suspend fun deleteChat(chatId: String) {
        dao.deleteMessagesForChat(chatId)
        dao.deleteChat(chatId)
    }

    suspend fun deleteMessage(messageId: String) = dao.deleteMessage(messageId)

    suspend fun exportBackup(uri: Uri, profile: LocalProfile): Result<Int> {
        val payload = BackupPayload(
            exportedAtMillis = System.currentTimeMillis(),
            displayName = profile.displayName,
            bio = profile.bio,
            nodeId = profile.nodeId,
            peers = dao.getAllPeersSnapshot(),
            chats = dao.getAllChatsSnapshot(),
            messages = dao.getAllMessagesSnapshot(),
        )
        val result = BackupManager.exportToUri(context, uri, payload)
        if (result.isSuccess) {
            profileStore.updateLastBackup(payload.exportedAtMillis)
        }
        return result
    }

    suspend fun importBackup(uri: Uri): Result<String> {
        val parsed = BackupManager.importFromUri(context, uri)
        return parsed.mapCatching { payload ->
            profileStore.restoreProfileFromBackup(payload.displayName, payload.bio, payload.nodeId)
            if (payload.peers.isNotEmpty()) dao.upsertPeers(payload.peers)
            if (payload.chats.isNotEmpty()) dao.upsertChats(payload.chats.filter { it.chatId != LEGACY_SELF_CHAT_ID })
            if (payload.messages.isNotEmpty()) dao.upsertMessages(payload.messages.filter { it.chatId != LEGACY_SELF_CHAT_ID })
            deduplicateChats()
            "Restored ${payload.chats.count { it.chatId != LEGACY_SELF_CHAT_ID }} chats."
        }
    }

    companion object {
        const val LEGACY_SELF_CHAT_ID = "self_loopback_notes"
        const val PLACEHOLDER_MAC = "02:00:00:00:00:00"
    }
}
