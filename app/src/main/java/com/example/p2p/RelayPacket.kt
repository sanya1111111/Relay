package com.example.p2p

import org.json.JSONArray
import org.json.JSONObject

/**
 * Wire envelope sent over direct Wi-Fi Direct TCP sockets and multi-hop app-to-app relay links.
 * Intermediate relay nodes inspect ONLY routing headers (packetId, recipientId, ttl, visitedNodes)
 * and forward [ciphertextBase64] + [ivBase64] untouched without access to message plaintext.
 */
data class RelayPacket(
    val packetId: String,
    val senderId: String,
    val senderName: String,
    val senderPublicKeyBase64: String,
    val recipientId: String,
    val messageType: String,
    val ciphertextBase64: String,
    val ivBase64: String,
    val hopCount: Int = 1,
    val ttl: Int = 4,
    val visitedNodes: List<String> = emptyList(),
    val timestampMillis: Long = System.currentTimeMillis(),
) {
    fun toJsonLine(): String {
        val obj = JSONObject().apply {
            put("packetId", packetId)
            put("senderId", senderId)
            put("senderName", senderName)
            put("senderPublicKeyBase64", senderPublicKeyBase64)
            put("recipientId", recipientId)
            put("messageType", messageType)
            put("ciphertextBase64", ciphertextBase64)
            put("ivBase64", ivBase64)
            put("hopCount", hopCount)
            put("ttl", ttl)
            put("visitedNodes", JSONArray(visitedNodes))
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
                senderId = obj.getString("senderId"),
                senderName = obj.optString("senderName", "Peer"),
                senderPublicKeyBase64 = obj.optString("senderPublicKeyBase64"),
                recipientId = obj.getString("recipientId"),
                messageType = obj.optString("messageType", "TEXT"),
                ciphertextBase64 = obj.getString("ciphertextBase64"),
                ivBase64 = obj.getString("ivBase64"),
                hopCount = obj.optInt("hopCount", 1),
                ttl = obj.optInt("ttl", 4),
                visitedNodes = visited,
                timestampMillis = obj.optLong("timestampMillis", System.currentTimeMillis()),
            )
        }.getOrNull()
    }
}
