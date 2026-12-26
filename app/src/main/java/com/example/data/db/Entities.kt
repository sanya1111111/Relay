package com.example.data.db

import androidx.compose.runtime.Immutable
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

object MessageType {
    const val TEXT = "TEXT"
    const val IMAGE = "IMAGE"
    const val VIDEO = "VIDEO"
    const val FILE = "FILE"
    const val VOICE = "VOICE"
    const val CALL_AUDIO = "CALL_AUDIO"
    const val CALL_VIDEO = "CALL_VIDEO"
    const val SYSTEM = "SYSTEM"
}

object DeliveryState {
    const val QUEUED = "QUEUED"
    const val SENDING = "SENDING"
    const val SENT = "SENT"
    const val RELAYED = "RELAYED"
    const val DELIVERED = "DELIVERED"
    const val SEEN = "SEEN"
    const val LOCAL = "LOCAL"
    const val FAILED = "FAILED"
}

object LinkType {
    const val SELF = "SELF"
    const val DIRECT = "DIRECT"
    const val LAN = "LAN"
    const val RELAY = "RELAY"
}

@Immutable
@Entity(tableName = "peers")
data class PeerEntity(
    @PrimaryKey val peerId: String,
    val deviceAddress: String = "",
    val displayName: String,
    val bio: String = "",
    val avatarUri: String? = null,
    val publicKeyBase64: String = "",
    val hopCount: Int = 1,
    val relayViaPeerId: String? = null,
    val linkType: String = LinkType.DIRECT,
    val isConnected: Boolean = false,
    val lastSeenMillis: Long = System.currentTimeMillis(),
)

@Immutable
@Entity(tableName = "chat_threads")
data class ChatThreadEntity(
    @PrimaryKey val chatId: String,
    val peerId: String,
    val peerName: String,
    val peerBio: String = "",
    val peerAvatarUri: String? = null,
    val themeId: String = "obsidian_slate",
    val lockEnabled: Boolean = false,
    val pinSaltHex: String = "",
    val pinHashHex: String = "",
    val biometricEnabled: Boolean = false,
    val lastMessagePreview: String = "",
    val lastMessageTime: Long = System.currentTimeMillis(),
    val unreadCount: Int = 0,
    val linkType: String = LinkType.DIRECT,
    val hopCount: Int = 1,
    val safetyNumber: String = "",
    val peerPublicKeyBase64: String = "",
    val deviceAddress: String = "",
)

@Immutable
@Entity(
    tableName = "messages",
    indices = [Index(value = ["chatId", "timestampMillis"])],
)
data class MessageEntity(
    @PrimaryKey val messageId: String,
    val chatId: String,
    val senderId: String,
    val isOutgoing: Boolean,
    val type: String = MessageType.TEXT,
    val textContent: String = "",
    val mediaUri: String? = null,
    val mediaName: String? = null,
    val mediaSizeBytes: Long = 0L,
    val audioDurationSec: Int = 0,
    val isJumboEmoji: Boolean = false,
    val hopCount: Int = 0,
    val relayPath: String = "",
    val encryptedPreview: String = "",
    val deliveryState: String = DeliveryState.SENT,
    val timestampMillis: Long = System.currentTimeMillis(),
)
