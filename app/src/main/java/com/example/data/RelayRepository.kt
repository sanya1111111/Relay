package com.example.data

import android.content.Context
import android.net.Uri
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
import com.example.p2p.RelayPacket
import com.example.p2p.WifiDirectRelayEngine
import com.example.util.EmojiUtils
import kotlinx.coroutines.flow.Flow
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

    suspend fun ensureSelfNoteThread(localNodeId: String, displayName: String) {
        val existing = dao.getChatById(SELF_CHAT_ID)
        val localPub = crypto.getLocalPublicKeyBase64()
        val safety = crypto.computeSafetyNumber(localPub)
        if (existing == null) {
            val now = System.currentTimeMillis()
            dao.upsertChat(
                ChatThreadEntity(
                    chatId = SELF_CHAT_ID,
                    peerId = localNodeId,
                    peerName = if (displayName.isBlank()) "Saved Notes (Self)" else "$displayName • Self",
                    peerBio = "On-device E2EE loopback thread for testing jumbo emojis, media, voice notes, themes, and locks.",
                    themeId = "obsidian_slate",
                    lastMessagePreview = "Local E2EE loopback ready",
                    lastMessageTime = now,
                    linkType = LinkType.SELF,
                    hopCount = 0,
                    safetyNumber = safety,
                    peerPublicKeyBase64 = localPub,
                ),
            )
            val welcomeEnc = crypto.encryptForPeer(
                "Everything here stays encrypted on your device using AES-256-GCM + Android Keystore. Try sending 1–5 emojis, picking a chat theme, or enabling a PIN lock.",
                localPub,
            )
            dao.upsertMessage(
                MessageEntity(
                    messageId = UUID.randomUUID().toString(),
                    chatId = SELF_CHAT_ID,
                    senderId = localNodeId,
                    isOutgoing = false,
                    type = MessageType.SYSTEM,
                    textContent = "Everything here stays encrypted on your device using AES-256-GCM + Android Keystore. Try sending 1–5 emojis, picking a chat theme, or enabling a PIN lock.",
                    hopCount = 0,
                    relayPath = "on-device loopback",
                    encryptedPreview = welcomeEnc.previewTag,
                    deliveryState = DeliveryState.LOCAL,
                    timestampMillis = now,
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
        val chatId = "peer_${deviceAddress.ifBlank { peerId }.replace(":", "")}"
        val existing = dao.getChatById(chatId)
        val safety = crypto.computeSafetyNumber(peerPubKey)
        if (existing == null) {
            dao.upsertChat(
                ChatThreadEntity(
                    chatId = chatId,
                    peerId = peerId,
                    peerName = peerName,
                    peerBio = if (hopCount == 1) "Direct Wi-Fi P2P peer" else "Relayed peer ($hopCount hops)",
                    themeId = "deep_fjord",
                    lastMessagePreview = "Encrypted link prepared",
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
    ) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        val chat = dao.getChatById(chatId) ?: return
        val analysis = EmojiUtils.analyze(trimmed)
        val now = System.currentTimeMillis()
        val msgId = UUID.randomUUID().toString()
        val envelope = crypto.encryptForPeer(trimmed, chat.peerPublicKeyBase64)

        val isSelf = chat.linkType == LinkType.SELF
        val initialState = if (isSelf) DeliveryState.LOCAL else DeliveryState.SENDING
        val relayPath = when (chat.linkType) {
            LinkType.SELF -> "on-device loopback"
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
                deliveryState = initialState,
                timestampMillis = now,
            ),
        )
        dao.updateChatPreview(chatId, trimmed, now, 0)

        if (!isSelf) {
            val packet = RelayPacket(
                packetId = msgId,
                senderId = senderId,
                senderName = senderName,
                senderPublicKeyBase64 = crypto.getLocalPublicKeyBase64(),
                recipientId = chat.peerId,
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
                if (sent) {
                    if (chat.hopCount > 1) DeliveryState.RELAYED else DeliveryState.DELIVERED
                } else {
                    DeliveryState.SENT
                },
            )
        }
    }

    suspend fun sendMediaMessage(
        chatId: String,
        senderId: String,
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
        val isSelf = chat.linkType == LinkType.SELF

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
                relayPath = if (isSelf) "on-device loopback" else "direct/relay chunk queue",
                encryptedPreview = envelope.previewTag,
                deliveryState = if (isSelf) DeliveryState.LOCAL else DeliveryState.SENT,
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
    }

    suspend fun logCallEvent(chatId: String, senderId: String, isVideo: Boolean, durationSec: Int) {
        val chat = dao.getChatById(chatId) ?: return
        val now = System.currentTimeMillis()
        val label = if (isVideo) {
            if (durationSec > 0) "Direct video call • ${durationSec}s" else "Direct video call session"
        } else {
            if (durationSec > 0) "Audio call • ${durationSec}s" else "Audio call session"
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
                relayPath = if (chat.linkType == LinkType.SELF) "local call pipeline test" else "direct 1-hop link",
                encryptedPreview = "srtp:local-hook",
                deliveryState = DeliveryState.LOCAL,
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
        ) ?: "[Encrypted packet — key mismatch]"

        val chatId = openOrCreatePeerChat(
            peerId = packet.senderId,
            peerName = packet.senderName,
            deviceAddress = "",
            hopCount = packet.hopCount,
            linkType = if (packet.hopCount > 1) LinkType.RELAY else LinkType.DIRECT,
            peerPubKey = packet.senderPublicKeyBase64,
        )
        val analysis = EmojiUtils.analyze(plaintext)
        val existing = dao.getChatById(chatId)
        val unread = (existing?.unreadCount ?: 0) + 1
        dao.upsertMessage(
            MessageEntity(
                messageId = packet.packetId,
                chatId = chatId,
                senderId = packet.senderId,
                isOutgoing = false,
                type = MessageType.TEXT,
                textContent = plaintext,
                isJumboEmoji = analysis.isJumbo,
                hopCount = packet.hopCount,
                relayPath = (packet.visitedNodes + "you").joinToString(" → "),
                encryptedPreview = "gcm:${packet.ciphertextBase64.take(14)}…",
                deliveryState = DeliveryState.DELIVERED,
                timestampMillis = packet.timestampMillis,
            ),
        )
        dao.updateChatPreview(chatId, plaintext, packet.timestampMillis, unread)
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
            if (payload.chats.isNotEmpty()) dao.upsertChats(payload.chats)
            if (payload.messages.isNotEmpty()) dao.upsertMessages(payload.messages)
            "Restored ${payload.chats.size} chats and ${payload.messages.size} messages."
        }
    }

    companion object {
        const val SELF_CHAT_ID = "self_loopback_notes"
    }
}
