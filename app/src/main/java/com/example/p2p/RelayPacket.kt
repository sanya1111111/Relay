package com.example.p2p

import org.json.JSONArray
import org.json.JSONObject

object PacketKind {
    const val HELLO = "HELLO"
    const val PING = "PING"
    const val PONG = "PONG"
    const val TYPING = "TYPING"
    const val CHAT = "CHAT"
    const val ACK = "ACK"
    const val READ = "READ"
    const val CALL_INVITE = "CALL_INVITE"
    const val CALL_ACCEPT = "CALL_ACCEPT"
    const val CALL_REJECT = "CALL_REJECT"
    const val CALL_END = "CALL_END"
    const val CONNECT_REQUEST = "CONNECT_REQUEST"
    const val CONNECT_ACCEPT = "CONNECT_ACCEPT"
    const val CONNECT_REJECT = "CONNECT_REJECT"
    const val FILE_START = "FILE_START"
    const val FILE_CHUNK = "FILE_CHUNK"
    const val FILE_COMPLETE = "FILE_COMPLETE"
    const val REACT = "REACT"
}

/**
 * Wire envelope sent over direct Wi-Fi Direct TCP sockets and multi-hop app-to-app relay links.
 * Intermediate relay nodes inspect ONLY routing headers (packetId, recipientId, ttl, visitedNodes)
 * and forward [ciphertextBase64] + [ivBase64] untouched without access to message plaintext.
 */
data class RelayPacket(
    val packetId: String,
    val kind: String = PacketKind.CHAT,
    val senderId: String,
    val senderName: String,
    val senderPublicKeyBase64: String,
    val senderDeviceAddress: String = "",
    val senderBio: String = "",
    val senderAvatarBase64: String = "",
    val recipientId: String,
    val messageType: String = "TEXT",
    val ciphertextBase64: String = "",
    val ivBase64: String = "",
    val callId: String = "",
    val isVideoCall: Boolean = false,
    val mediaDataBase64: String = "",
    val mediaName: String = "",
    val mediaSizeBytes: Long = 0L,
    val audioDurationSec: Int = 0,
    val hopCount: Int = 1,
    val ttl: Int = 4,
    val visitedNodes: List<String> = emptyList(),
    val isTyping: Boolean = false,
    val activityType: String = "TYPING",
    val targetMessageId: String = "",
    val reactionEmoji: String = "",
    val replyToMessageId: String = "",
    val replyToSenderName: String = "",
    val replyToPreview: String = "",
    val albumId: String = "",
    val albumIndex: Int = 0,
    val albumTotal: Int = 0,
    val transferId: String = "",
    val chunkIndex: Int = 0,
    val totalChunks: Int = 0,
    val timestampMillis: Long = System.currentTimeMillis(),
) {
    fun toJsonLine(): String {
        val obj = JSONObject().apply {
            put("packetId", packetId)
            put("kind", kind)
            put("senderId", senderId)
            put("senderName", senderName)
            put("senderPublicKeyBase64", senderPublicKeyBase64)
            put("senderDeviceAddress", senderDeviceAddress)
            put("senderBio", senderBio)
            put("senderAvatarBase64", senderAvatarBase64)
            put("recipientId", recipientId)
            put("messageType", messageType)
            put("ciphertextBase64", ciphertextBase64)
            put("ivBase64", ivBase64)
            put("callId", callId)
            put("isVideoCall", isVideoCall)
            put("mediaDataBase64", mediaDataBase64)
            put("mediaName", mediaName)
            put("mediaSizeBytes", mediaSizeBytes)
            put("audioDurationSec", audioDurationSec)
            put("hopCount", hopCount)
            put("ttl", ttl)
            put("visitedNodes", JSONArray(visitedNodes))
            put("isTyping", isTyping)
            put("activityType", activityType)
            put("targetMessageId", targetMessageId)
            put("reactionEmoji", reactionEmoji)
            put("replyToMessageId", replyToMessageId)
            put("replyToSenderName", replyToSenderName)
            put("replyToPreview", replyToPreview)
            put("albumId", albumId)
            put("albumIndex", albumIndex)
            put("albumTotal", albumTotal)
            put("transferId", transferId)
            put("chunkIndex", chunkIndex)
            put("totalChunks", totalChunks)
            put("timestampMillis", timestampMillis)
        }
        return obj.toString() + "\n"
    }

    companion object {
        fun fromJsonLine(line: String): RelayPacket? = runCatching {
            val obj = JSONObject(line.trim())
            val arr = obj.optJSONArray("visitedNodes") ?: JSONArray()
            val visited = buildList {
                for (i in 0 until arr.length()) add(arr.getString(i))
            }
            RelayPacket(
                packetId = obj.getString("packetId"),
                kind = obj.optString("kind", PacketKind.CHAT),
                senderId = obj.getString("senderId"),
                senderName = obj.optString("senderName", "Peer"),
                senderPublicKeyBase64 = obj.optString("senderPublicKeyBase64"),
                senderDeviceAddress = obj.optString("senderDeviceAddress"),
                senderBio = obj.optString("senderBio"),
                senderAvatarBase64 = obj.optString("senderAvatarBase64"),
                recipientId = obj.getString("recipientId"),
                messageType = obj.optString("messageType", "TEXT"),
                ciphertextBase64 = obj.optString("ciphertextBase64"),
                ivBase64 = obj.optString("ivBase64"),
                callId = obj.optString("callId"),
                isVideoCall = obj.optBoolean("isVideoCall", false),
                mediaDataBase64 = obj.optString("mediaDataBase64"),
                mediaName = obj.optString("mediaName"),
                mediaSizeBytes = obj.optLong("mediaSizeBytes", 0L),
                audioDurationSec = obj.optInt("audioDurationSec", 0),
                hopCount = obj.optInt("hopCount", 1),
                ttl = obj.optInt("ttl", 4),
                visitedNodes = visited,
                isTyping = obj.optBoolean("isTyping", false),
                activityType = obj.optString("activityType", "TYPING"),
                targetMessageId = obj.optString("targetMessageId"),
                reactionEmoji = obj.optString("reactionEmoji"),
                replyToMessageId = obj.optString("replyToMessageId"),
                replyToSenderName = obj.optString("replyToSenderName"),
                replyToPreview = obj.optString("replyToPreview"),
                albumId = obj.optString("albumId"),
                albumIndex = obj.optInt("albumIndex", 0),
                albumTotal = obj.optInt("albumTotal", 0),
                transferId = obj.optString("transferId"),
                chunkIndex = obj.optInt("chunkIndex", 0),
                totalChunks = obj.optInt("totalChunks", 0),
                timestampMillis = obj.optLong("timestampMillis", System.currentTimeMillis()),
            )
        }.getOrNull()
    }
}
