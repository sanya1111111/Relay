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

    /** Removes the old self-chat loopback thread so only real peer conversations exist. */
    suspend fun removeSelfChat() {
        dao.deleteMessagesForChat(LEGACY_SELF_CHAT_ID)
        dao.deleteChat(LEGACY_SELF_CHAT_ID)
    }

    suspend fun handlePeerHandshake(handshake: PeerHandshake) {
        val chatId = "peer_${handshake.nodeId}"
        val existing = dao.getChatById(chatId)
        val safety = crypto.computeSafetyNumber(handshake.publicKeyBase64)
        val now = System.currentTimeMillis()
        if (existing == null) {
            dao.upsertChat(
                ChatThreadEntity(
                    chatId = chatId,
                    peerId = handshake.nodeId,
                    peerName = handshake.displayName.ifBlank { "Nearby Peer" },
                    peerBio = "Direct Wi-Fi P2P • Connected",
                    themeId = "obsidian_slate",
                    lastMessagePreview = "Connected — encrypted link ready",
                    lastMessageTime = now,
                    linkType = LinkType.DIRECT,
                    hopCount = 1,
                    safetyNumber = safety,
                    peerPublicKeyBase64 = handshake.publicKeyBase64,
                    deviceAddress = handshake.deviceAddress,
                ),
            )
        } else {
            dao.upsertChat(
                existing.copy(
                    peerId = handshake.nodeId,
                    peerName = handshake.displayName.ifBlank { existing.peerName },
                    peerPublicKeyBase64 = handshake.publicKeyBase64.ifBlank { existing.peerPublicKeyBase64 },
                    safetyNumber = safety,
                    deviceAddress = handshake.deviceAddress.ifBlank { existing.deviceAddress },
                    linkType = LinkType.DIRECT,
                    hopCount = 1,
                ),
            )
        }
    }

    suspend fun openOrCreatePeerChat(
        peerId: String,
        peerName: String,
        deviceAddress: String,
        hopCount: Int = 1,
        linkType: String = LinkType.DIRECT,
        peerPubKey: String = "",
    ): String {
        val connectedNodeId = p2pEngine.state.value.connectedPeerNodeId
        val effectivePeerId = connectedNodeId?.takeIf { peerId.startsWith("p2p_") } ?: peerId
        val chatId = if (effectivePeerId.startsWith("node-")) {
            "peer_$effectivePeerId"
        } else {
            "peer_${deviceAddress.ifBlank { effectivePeerId }.replace(":", "")}"
        }
        val existing = dao.getChatById(chatId)
        val safety = crypto.computeSafetyNumber(peerPubKey)
        if (existing == null) {
            dao.upsertChat(
                ChatThreadEntity(
                    chatId = chatId,
                    peerId = effectivePeerId,
                    peerName = peerName,
                    peerBio = if (hopCount == 1) "Direct Wi-Fi P2P peer" else "Relayed peer ($hopCount hops)",
                    themeId = "obsidian_slate",
                    lastMessagePreview = "Peer added — ready to chat",
                    lastMessageTime = System.currentTimeMillis(),
                    linkType = linkType,
                    hopCount = hopCount,
                    safetyNumber = safety,
                    peerPublicKeyBase64 = peerPubKey,
                    deviceAddress = deviceAddress,
                ),
            )
        }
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

        val relayPath = when (chat.linkType) {
            LinkType.RELAY -> "$senderId → relay → ${chat.peerName}"
            else -> "$senderId → direct"
        }

        dao.upsertMessage(
            MessageEntity(
                messageId = msgId,
                chatId = chatId,
                senderId = senderId,
                isOutgoing = true,
                type = MessageType.TEXT,
                textContent = trimmed,
                isJumboEmoji = analysis.isJumbo,
                hopCount = chat.hopCount,
                relayPath = relayPath,
                encryptedPreview = envelope.previewTag,
                deliveryState = DeliveryState.SENDING,
                timestampMillis = now,
            ),
        )
        dao.updateChatPreview(chatId, trimmed, now, 0)

        // If peer hasn't completed node-ID handshake yet, use DIRECT so 1-hop receiver never drops it.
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
            hopCount = chat.hopCount,
            ttl = 4,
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
    ) {
        val chat = dao.getChatById(chatId) ?: return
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
                hopCount = chat.hopCount,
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

        // Inline small files / voice notes / compressed photos (<= 512 KB) for instant P2P delivery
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
            hopCount = chat.hopCount,
            ttl = 4,
            visitedNodes = listOf(senderId),
            timestampMillis = now,
        )
        val sent = p2pEngine.transmitPacket(packet)
        dao.updateMessageState(msgId, if (sent) DeliveryState.SENT else DeliveryState.FAILED)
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

    suspend fun logCallEvent(chatId: String, senderId: String, isVideo: Boolean, durationSec: Int, labelOverride: String? = null) {
        val chat = dao.getChatById(chatId) ?: return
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
                hopCount = chat.hopCount,
                relayPath = "direct 1-hop link",
                encryptedPreview = "udp:pcm-jpeg",
                deliveryState = DeliveryState.DELIVERED,
                timestampMillis = now,
            ),
        )
        dao.updateChatPreview(chatId, label, now, 0)
    }

    suspend fun handleIncomingPacket(packet: RelayPacket) {
        val plaintext = crypto.decryptFromPeer(
            ciphertextBase64 = packet.ciphertextBase64,
            ivBase64 = packet.ivBase64,
            peerPublicKeyBase64 = packet.senderPublicKeyBase64,
        ) ?: "[Encrypted packet — verify keys]"

        val chatId = openOrCreatePeerChat(
            peerId = packet.senderId,
            peerName = packet.senderName,
            deviceAddress = packet.senderDeviceAddress,
            hopCount = packet.hopCount,
            linkType = if (packet.hopCount > 1) LinkType.RELAY else LinkType.DIRECT,
            peerPubKey = packet.senderPublicKeyBase64,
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
                hopCount = packet.hopCount,
                relayPath = (packet.visitedNodes + "you").joinToString(" → "),
                encryptedPreview = "gcm:${packet.ciphertextBase64.take(14)}…",
                deliveryState = DeliveryState.DELIVERED,
                timestampMillis = packet.timestampMillis,
            ),
        )
        dao.updateChatPreview(chatId, displayText, packet.timestampMillis, unread)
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
            "Restored ${payload.chats.count { it.chatId != LEGACY_SELF_CHAT_ID }} chats."
        }
    }

    companion object {
        const val LEGACY_SELF_CHAT_ID = "self_loopback_notes"
    }
}
