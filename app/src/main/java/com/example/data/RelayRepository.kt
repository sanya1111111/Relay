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
import com.example.p2p.RelayEngineHolder
import com.example.p2p.RelayPacket
import com.example.p2p.TransferProgress
import com.example.p2p.WifiDirectRelayEngine
import com.example.util.EmojiUtils
import com.example.util.MediaHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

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
    private val metaStore = RelayEngineHolder.getMessageMetaStore(context)
    private val mediaSendMutex = Mutex()
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private class IncomingFileTransfer(
        val transferId: String,
        val chatId: String,
        val senderId: String,
        val senderName: String,
        val messageType: String,
        val displayName: String,
        val totalBytes: Long,
        val audioDurationSec: Int,
        val timestampMillis: Long,
        val tempFile: File,
        val finalFile: File,
        val outStream: BufferedOutputStream,
    ) {
        val lock = Any()
        var receivedBytes: Long = 0L
        var lastPercentPublished: Int = -1
        var closed: Boolean = false
    }

    private val incomingTransfers = ConcurrentHashMap<String, IncomingFileTransfer>()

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
        val isLan = handshake.transport == "LAN"
        val realAddr = if (isLan) {
            ""
        } else {
            cleanDeviceAddress(handshake.deviceAddress)
                .ifBlank { cleanDeviceAddress(p2pEngine.state.value.connectedDeviceAddress) }
        }
        val linkType = if (isLan) LinkType.LAN else LinkType.DIRECT

        val byCanonicalId = dao.getChatById(canonicalChatId)
        val byPeerId = dao.getChatByPeerId(handshake.nodeId)
        val byAddress = if (realAddr.isNotEmpty()) dao.getChatByDeviceAddress(realAddr) else null

        val safety = crypto.computeSafetyNumber(handshake.publicKeyBase64)
        val now = System.currentTimeMillis()
        val displayName = handshake.displayName.ifBlank { "OF Chat Peer" }
        val savedPeerAvatar = if (handshake.avatarBase64.isNotBlank()) {
            MediaHelper.savePeerAvatarFromBase64(context, handshake.nodeId, handshake.avatarBase64)
        } else null
        val peerBio = handshake.bio.trim().ifBlank {
            if (isLan) "Same Wi-Fi • Connected" else "Direct Wi-Fi P2P • Connected"
        }

        // Gather all existing rows referring to this same physical peer
        val matches = listOfNotNull(byCanonicalId, byPeerId, byAddress).distinctBy { it.chatId }

        if (matches.isEmpty()) {
            val chat = ChatThreadEntity(
                chatId = canonicalChatId,
                peerId = handshake.nodeId,
                peerName = displayName,
                peerBio = peerBio,
                peerAvatarUri = savedPeerAvatar,
                themeId = "obsidian_slate",
                lastMessagePreview = "Connected — encrypted link ready",
                lastMessageTime = now,
                linkType = linkType,
                hopCount = 1,
                safetyNumber = safety,
                peerPublicKeyBase64 = handshake.publicKeyBase64,
                deviceAddress = realAddr,
            )
            dao.upsertChat(chat)
            return canonicalChatId
        }

        // Preserve metadata/messages and Wi-Fi Direct MAC address seamlessly across LAN & Wi-Fi Direct!
        val base = byCanonicalId ?: matches.first()
        var merged = base.copy(
            chatId = canonicalChatId,
            peerId = handshake.nodeId,
            peerName = displayName,
            peerBio = if (handshake.bio.isNotBlank()) handshake.bio.trim() else base.peerBio.ifBlank { peerBio },
            peerAvatarUri = savedPeerAvatar ?: base.peerAvatarUri,
            peerPublicKeyBase64 = handshake.publicKeyBase64.ifBlank { base.peerPublicKeyBase64 },
            safetyNumber = safety.ifBlank { base.safetyNumber },
            deviceAddress = cleanDeviceAddress(base.deviceAddress).ifBlank { realAddr },
            linkType = linkType,
            hopCount = 1,
        )

        for (old in matches) {
            if (old.chatId == canonicalChatId) continue
            dao.moveMessagesToChat(old.chatId, canonicalChatId)
            val useOldPreview = old.lastMessageTime > merged.lastMessageTime && old.lastMessagePreview.isNotBlank()
            merged = merged.copy(
                peerAvatarUri = merged.peerAvatarUri ?: old.peerAvatarUri,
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
        replyToMessageId: String = "",
        replyToSenderName: String = "",
        replyToPreview: String = "",
        existingMessageId: String? = null,
    ): Boolean {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return false
        val chat = dao.getChatById(chatId) ?: return false
        val analysis = EmojiUtils.analyze(trimmed)
        val now = System.currentTimeMillis()
        val msgId = existingMessageId ?: UUID.randomUUID().toString()
        val envelope = crypto.encryptForPeer(trimmed, chat.peerPublicKeyBase64)

        if (existingMessageId == null) {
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
                    deliveryState = DeliveryState.QUEUED,
                    timestampMillis = now,
                ),
            )
            metaStore.setReplyAndAlbum(
                messageId = msgId,
                replyToMessageId = replyToMessageId,
                replyToSenderName = replyToSenderName,
                replyToPreview = replyToPreview,
            )
            dao.updateChatPreview(chatId, trimmed, now, 0)
        } else {
            dao.updateMessageState(msgId, DeliveryState.SENDING)
        }

        if (!p2pEngine.isSessionLive(chat.peerId)) {
            // Stay QUEUED (spinning!) until we reconnect with this peer
            dao.updateMessageState(msgId, DeliveryState.QUEUED)
            return true
        }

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
            replyToMessageId = replyToMessageId,
            replyToSenderName = replyToSenderName,
            replyToPreview = replyToPreview,
            hopCount = 1,
            ttl = 1,
            visitedNodes = listOf(senderId),
            timestampMillis = now,
        )
        val sent = p2pEngine.transmitPacket(packet)
        if (sent) {
            // Monotonic update prevents fast ACK/READ arriving before this write from downgrading!
            dao.markMessageSentIfPending(msgId)
        } else {
            dao.updateMessageState(msgId, DeliveryState.QUEUED)
        }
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
        replyToMessageId: String = "",
        replyToSenderName: String = "",
        replyToPreview: String = "",
        albumId: String = "",
        albumIndex: Int = 0,
        albumTotal: Int = 0,
        existingMessageId: String? = null,
    ): Boolean = withContext(Dispatchers.IO) {
        val chat = dao.getChatById(chatId) ?: return@withContext false
        val path = Uri.parse(uri).path ?: return@withContext false
        val file = File(path)
        if (!file.exists() || !file.canRead() || file.length() <= 0L) return@withContext false

        val totalBytes = file.length()
        val now = System.currentTimeMillis()
        val msgId = existingMessageId ?: UUID.randomUUID().toString()
        val envelope = crypto.encryptForPeer("$type:$displayName:$totalBytes", chat.peerPublicKeyBase64)

        if (existingMessageId == null) {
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
                    mediaSizeBytes = totalBytes,
                    audioDurationSec = audioDurationSec,
                    hopCount = 1,
                    relayPath = "direct P2P transfer",
                    encryptedPreview = envelope.previewTag,
                    deliveryState = DeliveryState.QUEUED,
                    timestampMillis = now,
                ),
            )
            metaStore.setReplyAndAlbum(
                messageId = msgId,
                replyToMessageId = replyToMessageId,
                replyToSenderName = replyToSenderName,
                replyToPreview = replyToPreview,
                albumId = albumId,
                albumIndex = albumIndex,
                albumTotal = albumTotal,
            )
            val preview = when (type) {
                MessageType.IMAGE -> if (albumTotal >= 2) "$albumTotal photos" else "Photo • $displayName"
                MessageType.VIDEO -> "Video • $displayName"
                MessageType.VOICE -> "Voice note (${audioDurationSec}s)"
                MessageType.FILE -> "File • $displayName"
                else -> label
            }
            dao.updateChatPreview(chatId, preview, now, 0)
        }

        if (!p2pEngine.isSessionLive(chat.peerId)) {
            // Keep QUEUED (spinning!) until connected to this peer — auto-sends on reconnect
            dao.updateMessageState(msgId, DeliveryState.QUEUED)
            return@withContext true
        }

        val savedMeta = metaStore.getMeta(msgId)
        val effReplyId = replyToMessageId.ifBlank { savedMeta?.replyToMessageId.orEmpty() }
        val effReplyName = replyToSenderName.ifBlank { savedMeta?.replyToSenderName.orEmpty() }
        val effReplyPrev = replyToPreview.ifBlank { savedMeta?.replyToPreview.orEmpty() }
        val effAlbumId = albumId.ifBlank { savedMeta?.albumId.orEmpty() }
        val effAlbumIdx = if (albumId.isNotBlank()) albumIndex else (savedMeta?.albumIndex ?: 0)
        val effAlbumTot = if (albumId.isNotBlank()) albumTotal else (savedMeta?.albumTotal ?: 0)

        mediaSendMutex.withLock {
            if (!p2pEngine.isSessionLive(chat.peerId)) {
                dao.updateMessageState(msgId, DeliveryState.QUEUED)
                return@withLock true
            }
            dao.updateMessageState(msgId, DeliveryState.SENDING)
            val recipientId = if (chat.peerId.startsWith("node-")) chat.peerId else "DIRECT"
            val totalChunks = ((totalBytes + FILE_CHUNK_SIZE - 1) / FILE_CHUNK_SIZE).toInt().coerceAtLeast(1)

            RelayEngineHolder.updateTransferProgress(
                TransferProgress(
                    messageId = msgId,
                    bytesTransferred = 0L,
                    totalBytes = totalBytes,
                    percent = 0,
                    isOutgoing = true,
                ),
            )

            // Start listening for receiver's final ACK BEFORE sending FILE_COMPLETE so we never miss it
            val ackWaiter = async(Dispatchers.IO) {
                withTimeoutOrNull(30_000L) {
                    p2pEngine.deliveredAcks.first { it == msgId }
                }
            }

            try {
                val startPacket = RelayPacket(
                    packetId = "fst_${msgId.take(8)}",
                    kind = PacketKind.FILE_START,
                    senderId = senderId,
                    senderName = senderName,
                    senderPublicKeyBase64 = crypto.getLocalPublicKeyBase64(),
                    recipientId = recipientId,
                    messageType = type,
                    ciphertextBase64 = envelope.ciphertextBase64,
                    ivBase64 = envelope.ivBase64,
                    mediaName = displayName,
                    mediaSizeBytes = totalBytes,
                    audioDurationSec = audioDurationSec,
                    replyToMessageId = effReplyId,
                    replyToSenderName = effReplyName,
                    replyToPreview = effReplyPrev,
                    albumId = effAlbumId,
                    albumIndex = effAlbumIdx,
                    albumTotal = effAlbumTot,
                    transferId = msgId,
                    chunkIndex = 0,
                    totalChunks = totalChunks,
                    hopCount = 1,
                    ttl = 1,
                    timestampMillis = now,
                )
                if (!p2pEngine.transmitPacket(startPacket)) {
                    ackWaiter.cancel()
                    RelayEngineHolder.clearTransferProgress(msgId)
                    dao.updateMessageState(msgId, DeliveryState.QUEUED)
                    return@withLock false
                }

                val buffer = ByteArray(FILE_CHUNK_SIZE)
                var bytesSent = 0L
                var chunkIndex = 0
                var lastPublishedPercent = 0

                FileInputStream(file).use { input ->
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        val chunkBytes = if (read == buffer.size) buffer else buffer.copyOf(read)
                        val encoded = Base64.encodeToString(chunkBytes, Base64.NO_WRAP)

                        val chunkPacket = RelayPacket(
                            packetId = "fck_${msgId.take(8)}_$chunkIndex",
                            kind = PacketKind.FILE_CHUNK,
                            senderId = senderId,
                            senderName = senderName,
                            senderPublicKeyBase64 = crypto.getLocalPublicKeyBase64(),
                            recipientId = recipientId,
                            messageType = type,
                            mediaDataBase64 = encoded,
                            mediaName = displayName,
                            mediaSizeBytes = totalBytes,
                            transferId = msgId,
                            chunkIndex = chunkIndex,
                            totalChunks = totalChunks,
                            hopCount = 1,
                            ttl = 1,
                            timestampMillis = now,
                        )
                        val ok = p2pEngine.transmitPacket(chunkPacket)
                        if (!ok) {
                            ackWaiter.cancel()
                            RelayEngineHolder.clearTransferProgress(msgId)
                            dao.updateMessageState(msgId, DeliveryState.QUEUED)
                            return@withLock false
                        }

                        bytesSent += read
                        chunkIndex++
                        // Cap at 99% until receiver confirms 100% written to disk via ACK!
                        val pct = ((bytesSent * 99L) / totalBytes).toInt().coerceIn(1, 99)
                        if (pct != lastPublishedPercent || bytesSent >= totalBytes) {
                            lastPublishedPercent = pct
                            RelayEngineHolder.updateTransferProgress(
                                TransferProgress(
                                    messageId = msgId,
                                    bytesTransferred = bytesSent,
                                    totalBytes = totalBytes,
                                    percent = pct,
                                    isOutgoing = true,
                                ),
                            )
                        }
                    }
                }

                val completePacket = RelayPacket(
                    packetId = "fcp_${msgId.take(8)}",
                    kind = PacketKind.FILE_COMPLETE,
                    senderId = senderId,
                    senderName = senderName,
                    senderPublicKeyBase64 = crypto.getLocalPublicKeyBase64(),
                    recipientId = recipientId,
                    messageType = type,
                    mediaName = displayName,
                    mediaSizeBytes = totalBytes,
                    audioDurationSec = audioDurationSec,
                    albumId = effAlbumId,
                    albumIndex = effAlbumIdx,
                    albumTotal = effAlbumTot,
                    transferId = msgId,
                    chunkIndex = chunkIndex,
                    totalChunks = totalChunks,
                    hopCount = 1,
                    ttl = 1,
                    timestampMillis = now,
                )
                if (!p2pEngine.transmitPacket(completePacket)) {
                    ackWaiter.cancel()
                    RelayEngineHolder.clearTransferProgress(msgId)
                    dao.updateMessageState(msgId, DeliveryState.QUEUED)
                    return@withLock false
                }

                // Wait strictly for receiver ACK before showing 100% & delivery tick!
                val acked = ackWaiter.await() != null
                if (acked) {
                    RelayEngineHolder.updateTransferProgress(
                        TransferProgress(
                            messageId = msgId,
                            bytesTransferred = totalBytes,
                            totalBytes = totalBytes,
                            percent = 100,
                            isOutgoing = true,
                            isComplete = true,
                        ),
                    )
                    dao.markMessageDeliveredIfNotSeen(msgId)
                    ioScope.launch {
                        delay(900L)
                        RelayEngineHolder.clearTransferProgress(msgId)
                    }
                    true
                } else {
                    RelayEngineHolder.clearTransferProgress(msgId)
                    dao.updateMessageState(msgId, DeliveryState.QUEUED)
                    false
                }
            } catch (_: Throwable) {
                ackWaiter.cancel()
                RelayEngineHolder.clearTransferProgress(msgId)
                dao.updateMessageState(msgId, DeliveryState.QUEUED)
                false
            }
        }
    }

    suspend fun flushPendingOutboxForPeer(peerId: String, deviceAddress: String) {
        if (!p2pEngine.isSessionLive(peerId)) return
        val chat = dao.getChatByPeerId(peerId)
            ?: deviceAddress.takeIf { it.isNotBlank() && it != PLACEHOLDER_MAC }?.let { dao.getChatByDeviceAddress(it) }
            ?: return

        // If user already read this chat while offline, sync READ receipt immediately on reconnect!
        if (chat.unreadCount == 0) {
            val maxIncoming = dao.getMaxIncomingTimestamp(chat.chatId) ?: 0L
            if (maxIncoming > 0L) {
                val targetId = if (chat.peerId.startsWith("node-")) chat.peerId else "DIRECT"
                p2pEngine.sendReadReceipt(targetId, maxIncoming)
            }
        }

        val pending = dao.getPendingOutgoingMessages(chat.chatId)
        if (pending.isEmpty()) return

        val profile = profileStore.profileFlow.first()
        val localId = profile.nodeId.ifBlank { profileStore.ensureNodeId() }
        val localName = profile.displayName.ifBlank { "OF Chat User" }

        for (msg in pending) {
            if (!p2pEngine.isSessionLive(peerId)) break
            val meta = metaStore.getMeta(msg.messageId)
            when (msg.type) {
                MessageType.TEXT -> {
                    sendTextMessage(
                        chatId = msg.chatId,
                        text = msg.textContent,
                        senderId = localId,
                        senderName = localName,
                        replyToMessageId = meta?.replyToMessageId.orEmpty(),
                        replyToSenderName = meta?.replyToSenderName.orEmpty(),
                        replyToPreview = meta?.replyToPreview.orEmpty(),
                        existingMessageId = msg.messageId,
                    )
                }

                MessageType.IMAGE, MessageType.VIDEO, MessageType.FILE, MessageType.VOICE -> {
                    val uri = msg.mediaUri ?: continue
                    sendMediaMessage(
                        chatId = msg.chatId,
                        senderId = localId,
                        senderName = localName,
                        type = msg.type,
                        label = msg.textContent,
                        uri = uri,
                        displayName = msg.mediaName ?: "attachment",
                        sizeBytes = msg.mediaSizeBytes,
                        audioDurationSec = msg.audioDurationSec,
                        replyToMessageId = meta?.replyToMessageId.orEmpty(),
                        replyToSenderName = meta?.replyToSenderName.orEmpty(),
                        replyToPreview = meta?.replyToPreview.orEmpty(),
                        albumId = meta?.albumId.orEmpty(),
                        albumIndex = meta?.albumIndex ?: 0,
                        albumTotal = meta?.albumTotal ?: 0,
                        existingMessageId = msg.messageId,
                    )
                }
            }
        }
    }

    suspend fun sendReaction(
        chatId: String,
        messageId: String,
        emoji: String,
        senderId: String,
    ): Boolean {
        metaStore.setReaction(messageId, senderId, emoji)
        val chat = dao.getChatById(chatId)
        val recipientId = if (chat?.peerId?.startsWith("node-") == true) chat.peerId else "DIRECT"
        return p2pEngine.sendReaction(messageId, emoji, recipientId)
    }

    suspend fun handleIncomingReaction(packet: RelayPacket): IncomingMessageInfo? {
        if (packet.targetMessageId.isBlank()) return null
        metaStore.setReaction(packet.targetMessageId, packet.senderId, packet.reactionEmoji)
        if (packet.reactionEmoji.isBlank()) return null
        val chatId = openOrCreatePeerChat(
            peerId = packet.senderId,
            peerName = packet.senderName,
            deviceAddress = packet.senderDeviceAddress,
            peerPubKey = packet.senderPublicKeyBase64,
            preferIncomingDisplayName = true,
        )
        val existingChat = dao.getChatById(chatId)
        val targetMsg = dao.getMessageById(packet.targetMessageId)
        val snippet = targetMsg?.textContent?.take(36)?.let { " \"$it\"" }.orEmpty()
        val peerName = existingChat?.peerName?.ifBlank { packet.senderName } ?: packet.senderName.ifBlank { "OF Chat Peer" }
        return IncomingMessageInfo(
            chatId = chatId,
            senderName = peerName,
            previewText = "Reacted ${packet.reactionEmoji} to your message$snippet",
            isLocked = existingChat?.lockEnabled == true,
        )
    }

    suspend fun handleIncomingFileSignal(packet: RelayPacket): IncomingMessageInfo? = withContext(Dispatchers.IO) {
        val transferId = packet.transferId.ifBlank { packet.packetId }
        if (transferId.isBlank()) return@withContext null

        when (packet.kind) {
            PacketKind.FILE_START -> {
                val existingTransfer = incomingTransfers.remove(transferId)
                existingTransfer?.let {
                    runCatching { it.outStream.close() }
                    runCatching { it.tempFile.delete() }
                }

                val chatId = openOrCreatePeerChat(
                    peerId = packet.senderId,
                    peerName = packet.senderName,
                    deviceAddress = packet.senderDeviceAddress,
                    peerPubKey = packet.senderPublicKeyBase64,
                    preferIncomingDisplayName = true,
                )

                val folder = when (packet.messageType) {
                    MessageType.IMAGE -> "chat_images"
                    MessageType.VIDEO -> "chat_videos"
                    MessageType.VOICE -> "voice_notes"
                    else -> "chat_files"
                }
                val dir = File(context.filesDir, folder).apply { mkdirs() }
                val fallbackName = when (packet.messageType) {
                    MessageType.IMAGE -> "photo_${transferId.take(6)}.jpg"
                    MessageType.VIDEO -> "video_${transferId.take(6)}.mp4"
                    MessageType.VOICE -> "voice_${transferId.take(6)}.m4a"
                    else -> "file_${transferId.take(6)}.bin"
                }
                val cleanName = MediaHelper.sanitizeOriginalFileName(packet.mediaName, fallbackName)
                // Store inside a unique transfer subfolder so the file itself keeps its EXACT original name
                val rxDir = File(dir, transferId.take(12)).apply { mkdirs() }
                val tempFile = File(rxDir, ".part_$cleanName")
                val finalFile = File(rxDir, cleanName)
                runCatching { tempFile.delete() }
                val outStream = runCatching { BufferedOutputStream(FileOutputStream(tempFile), 64 * 1024) }
                    .getOrNull() ?: return@withContext null

                incomingTransfers[transferId] = IncomingFileTransfer(
                    transferId = transferId,
                    chatId = chatId,
                    senderId = packet.senderId,
                    senderName = packet.senderName.ifBlank { "OF Chat Peer" },
                    messageType = packet.messageType,
                    displayName = cleanName,
                    totalBytes = packet.mediaSizeBytes.coerceAtLeast(1L),
                    audioDurationSec = packet.audioDurationSec,
                    timestampMillis = packet.timestampMillis,
                    tempFile = tempFile,
                    finalFile = finalFile,
                    outStream = outStream,
                )

                val displayText = when (packet.messageType) {
                    MessageType.IMAGE -> "Photo • $cleanName"
                    MessageType.VIDEO -> "Video • $cleanName"
                    MessageType.VOICE -> "Voice note"
                    else -> cleanName
                }
                dao.upsertMessage(
                    MessageEntity(
                        messageId = transferId,
                        chatId = chatId,
                        senderId = packet.senderId,
                        isOutgoing = false,
                        type = packet.messageType,
                        textContent = displayText,
                        mediaUri = null,
                        mediaName = cleanName,
                        mediaSizeBytes = packet.mediaSizeBytes,
                        audioDurationSec = packet.audioDurationSec,
                        hopCount = 1,
                        relayPath = "direct P2P transfer",
                        encryptedPreview = "gcm:${packet.ciphertextBase64.take(14)}…",
                        deliveryState = DeliveryState.SENDING,
                        timestampMillis = packet.timestampMillis,
                    ),
                )
                metaStore.setReplyAndAlbum(
                    messageId = transferId,
                    replyToMessageId = packet.replyToMessageId,
                    replyToSenderName = packet.replyToSenderName,
                    replyToPreview = packet.replyToPreview,
                    albumId = packet.albumId,
                    albumIndex = packet.albumIndex,
                    albumTotal = packet.albumTotal,
                )
                RelayEngineHolder.updateTransferProgress(
                    TransferProgress(
                        messageId = transferId,
                        bytesTransferred = 0L,
                        totalBytes = packet.mediaSizeBytes.coerceAtLeast(1L),
                        percent = 0,
                        isOutgoing = false,
                    ),
                )
                null
            }

            PacketKind.FILE_CHUNK -> {
                val transfer = incomingTransfers[transferId] ?: return@withContext null
                if (packet.mediaDataBase64.isBlank()) return@withContext null
                val chunkBytes = runCatching { Base64.decode(packet.mediaDataBase64, Base64.NO_WRAP) }
                    .getOrNull() ?: return@withContext null

                synchronized(transfer.lock) {
                    if (transfer.closed) return@withContext null
                    runCatching {
                        transfer.outStream.write(chunkBytes)
                        transfer.receivedBytes += chunkBytes.size
                    }.onFailure {
                        transfer.closed = true
                        runCatching { transfer.outStream.close() }
                        runCatching { transfer.tempFile.delete() }
                        incomingTransfers.remove(transferId)
                        RelayEngineHolder.clearTransferProgress(transferId)
                        return@withContext null
                    }
                    val pct = ((transfer.receivedBytes * 99L) / transfer.totalBytes).toInt().coerceIn(1, 99)
                    if (pct != transfer.lastPercentPublished) {
                        transfer.lastPercentPublished = pct
                        RelayEngineHolder.updateTransferProgress(
                            TransferProgress(
                                messageId = transferId,
                                bytesTransferred = transfer.receivedBytes,
                                totalBytes = transfer.totalBytes,
                                percent = pct,
                                isOutgoing = false,
                            ),
                        )
                    }
                }
                null
            }

            PacketKind.FILE_COMPLETE -> {
                val transfer = incomingTransfers.remove(transferId) ?: return@withContext null
                val ok = synchronized(transfer.lock) {
                    if (transfer.closed) return@synchronized false
                    transfer.closed = true
                    runCatching {
                        transfer.outStream.flush()
                        transfer.outStream.close()
                        if (transfer.finalFile.exists()) transfer.finalFile.delete()
                        if (!transfer.tempFile.renameTo(transfer.finalFile)) {
                            transfer.tempFile.copyTo(transfer.finalFile, overwrite = true)
                            transfer.tempFile.delete()
                        }
                        transfer.finalFile.exists() && transfer.finalFile.length() > 0L
                    }.getOrDefault(false)
                }

                if (!ok) {
                    runCatching { transfer.tempFile.delete() }
                    RelayEngineHolder.clearTransferProgress(transferId)
                    dao.updateMessageState(transferId, DeliveryState.FAILED)
                    return@withContext null
                }

                val savedSize = transfer.finalFile.length()
                val savedUri = Uri.fromFile(transfer.finalFile).toString()
                dao.updateMessageMediaCompleted(
                    messageId = transferId,
                    mediaUri = savedUri,
                    sizeBytes = savedSize,
                    state = DeliveryState.DELIVERED,
                )

                val displayText = when (transfer.messageType) {
                    MessageType.IMAGE -> "Photo • ${transfer.displayName}"
                    MessageType.VIDEO -> "Video • ${transfer.displayName}"
                    MessageType.VOICE -> "Voice note"
                    else -> transfer.displayName
                }
                val existing = dao.getChatById(transfer.chatId)
                val viewingThisChat = RelayEngineHolder.isAppInForeground &&
                    RelayEngineHolder.activeOpenChatId == transfer.chatId
                val unread = if (viewingThisChat) 0 else (existing?.unreadCount ?: 0) + 1
                dao.updateChatPreview(transfer.chatId, displayText, transfer.timestampMillis, unread)

                RelayEngineHolder.updateTransferProgress(
                    TransferProgress(
                        messageId = transferId,
                        bytesTransferred = savedSize,
                        totalBytes = savedSize,
                        percent = 100,
                        isOutgoing = false,
                        isComplete = true,
                    ),
                )
                // Send ACK ONLY after the full file is flushed & verified on disk!
                p2pEngine.sendAck(transferId, transfer.senderId)
                if (viewingThisChat) {
                    p2pEngine.sendReadReceipt(transfer.senderId, transfer.timestampMillis)
                }

                ioScope.launch {
                    delay(900L)
                    RelayEngineHolder.clearTransferProgress(transferId)
                }

                IncomingMessageInfo(
                    chatId = transfer.chatId,
                    senderName = existing?.peerName?.ifBlank { transfer.senderName } ?: transfer.senderName,
                    previewText = if (existing?.lockEnabled == true) "Locked attachment" else displayText,
                    isLocked = existing?.lockEnabled == true,
                )
            }

            else -> null
        }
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
        dao.markMessageDeliveredIfNotSeen(messageId)
        val cur = RelayEngineHolder.transferProgress.value[messageId]
        if (cur != null) {
            RelayEngineHolder.updateTransferProgress(
                cur.copy(bytesTransferred = cur.totalBytes, percent = 100, isComplete = true),
            )
        }
    }

    suspend fun handleIncomingReadReceipt(senderId: String, upToTimestampMillis: Long) {
        if (senderId.isBlank() || upToTimestampMillis <= 0L) return
        val chat = dao.getChatByPeerId(senderId) ?: return
        dao.markMessagesSeenUpTo(chat.chatId, upToTimestampMillis)
    }

    suspend fun markChatReadAndNotifyPeer(chatId: String) {
        dao.clearUnread(chatId)
        val chat = dao.getChatById(chatId) ?: return
        val maxIncoming = dao.getMaxIncomingTimestamp(chatId) ?: 0L
        if (maxIncoming > 0L && p2pEngine.isSessionLive(chat.peerId)) {
            val targetId = if (chat.peerId.startsWith("node-")) chat.peerId else "DIRECT"
            p2pEngine.sendReadReceipt(targetId, maxIncoming)
        }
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
                    MessageType.VIDEO -> "chat_videos"
                    MessageType.VOICE -> "voice_notes"
                    else -> "chat_files"
                }
                val dir = File(context.filesDir, folder).apply { mkdirs() }
                val cleanName = MediaHelper.sanitizeOriginalFileName(packet.mediaName, "attachment")
                val rxDir = File(dir, packet.packetId.take(12)).apply { mkdirs() }
                val file = File(rxDir, cleanName)
                file.writeBytes(bytes)
                savedMediaUri = Uri.fromFile(file).toString()
            }
        }

        val displayText = when (packet.messageType) {
            MessageType.IMAGE -> "Photo • ${packet.mediaName}"
            MessageType.VIDEO -> "Video • ${packet.mediaName}"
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
        val viewingThisChat = RelayEngineHolder.isAppInForeground && RelayEngineHolder.activeOpenChatId == chatId
        val unread = if (viewingThisChat) 0 else (existing?.unreadCount ?: 0) + 1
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
                relayPath = if (p2pEngine.getPeerTransport(packet.senderId) == "LAN") "same Wi-Fi" else "direct P2P",
                encryptedPreview = "gcm:${packet.ciphertextBase64.take(14)}…",
                deliveryState = DeliveryState.DELIVERED,
                timestampMillis = packet.timestampMillis,
            ),
        )
        metaStore.setReplyAndAlbum(
            messageId = packet.packetId,
            replyToMessageId = packet.replyToMessageId,
            replyToSenderName = packet.replyToSenderName,
            replyToPreview = packet.replyToPreview,
            albumId = packet.albumId,
            albumIndex = packet.albumIndex,
            albumTotal = packet.albumTotal,
        )
        dao.updateChatPreview(chatId, displayText, packet.timestampMillis, unread)
        if (viewingThisChat) {
            p2pEngine.sendReadReceipt(packet.senderId, packet.timestampMillis)
        }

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

    suspend fun deleteMessage(messageId: String) {
        dao.deleteMessage(messageId)
        metaStore.removeMessage(messageId)
    }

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
        const val FILE_CHUNK_SIZE = 48 * 1024 // 48 KB raw (~64 KB Base64 line)
    }
}
