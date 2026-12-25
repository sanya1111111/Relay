package com.example.data.backup

import android.content.Context
import android.net.Uri
import com.example.data.db.ChatThreadEntity
import com.example.data.db.MessageEntity
import com.example.data.db.PeerEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class BackupPayload(
    val version: Int = 1,
    val exportedAtMillis: Long,
    val displayName: String,
    val bio: String,
    val nodeId: String,
    val peers: List<PeerEntity>,
    val chats: List<ChatThreadEntity>,
    val messages: List<MessageEntity>,
)

object BackupManager {

    suspend fun exportToUri(context: Context, uri: Uri, payload: BackupPayload): Result<Int> =
        withContext(Dispatchers.IO) {
            runCatching {
                val root = JSONObject().apply {
                    put("format", "relay_mesh_backup")
                    put("version", payload.version)
                    put("exportedAtMillis", payload.exportedAtMillis)
                    put("note", "Chat lock PIN hashes are omitted for security; re-enable per-chat locks after restore.")

                    put(
                        "profile",
                        JSONObject().apply {
                            put("displayName", payload.displayName)
                            put("bio", payload.bio)
                            put("nodeId", payload.nodeId)
                        },
                    )

                    put(
                        "peers",
                        JSONArray().apply {
                            payload.peers.forEach { p ->
                                put(
                                    JSONObject().apply {
                                        put("peerId", p.peerId)
                                        put("deviceAddress", p.deviceAddress)
                                        put("displayName", p.displayName)
                                        put("bio", p.bio)
                                        put("publicKeyBase64", p.publicKeyBase64)
                                        put("hopCount", p.hopCount)
                                        put("linkType", p.linkType)
                                        put("lastSeenMillis", p.lastSeenMillis)
                                    },
                                )
                            }
                        },
                    )

                    put(
                        "chats",
                        JSONArray().apply {
                            payload.chats.forEach { c ->
                                put(
                                    JSONObject().apply {
                                        put("chatId", c.chatId)
                                        put("peerId", c.peerId)
                                        put("peerName", c.peerName)
                                        put("peerBio", c.peerBio)
                                        put("themeId", c.themeId)
                                        put("lastMessagePreview", c.lastMessagePreview)
                                        put("lastMessageTime", c.lastMessageTime)
                                        put("linkType", c.linkType)
                                        put("hopCount", c.hopCount)
                                        put("safetyNumber", c.safetyNumber)
                                        put("peerPublicKeyBase64", c.peerPublicKeyBase64)
                                        put("deviceAddress", c.deviceAddress)
                                    },
                                )
                            }
                        },
                    )

                    put(
                        "messages",
                        JSONArray().apply {
                            payload.messages.forEach { m ->
                                put(
                                    JSONObject().apply {
                                        put("messageId", m.messageId)
                                        put("chatId", m.chatId)
                                        put("senderId", m.senderId)
                                        put("isOutgoing", m.isOutgoing)
                                        put("type", m.type)
                                        put("textContent", m.textContent)
                                        put("mediaName", m.mediaName ?: "")
                                        put("mediaSizeBytes", m.mediaSizeBytes)
                                        put("audioDurationSec", m.audioDurationSec)
                                        put("isJumboEmoji", m.isJumboEmoji)
                                        put("hopCount", m.hopCount)
                                        put("relayPath", m.relayPath)
                                        put("encryptedPreview", m.encryptedPreview)
                                        put("deliveryState", m.deliveryState)
                                        put("timestampMillis", m.timestampMillis)
                                    },
                                )
                            }
                        },
                    )
                }

                context.contentResolver.openOutputStream(uri)?.use { stream ->
                    stream.write(root.toString(2).toByteArray(Charsets.UTF_8))
                } ?: error("Unable to open destination file.")

                payload.messages.size
            }
        }

    suspend fun importFromUri(context: Context, uri: Uri): Result<BackupPayload> =
        withContext(Dispatchers.IO) {
            runCatching {
                val jsonText = context.contentResolver.openInputStream(uri)?.use { stream ->
                    stream.bufferedReader(Charsets.UTF_8).readText()
                } ?: error("Unable to read selected file.")

                val root = JSONObject(jsonText)
                val format = root.optString("format", "")
                if (format != "relay_mesh_backup") {
                    error("Unrecognized backup format. Choose a Relay JSON export.")
                }

                val profileObj = root.optJSONObject("profile")
                val peersArray = root.optJSONArray("peers") ?: JSONArray()
                val chatsArray = root.optJSONArray("chats") ?: JSONArray()
                val messagesArray = root.optJSONArray("messages") ?: JSONArray()

                val peers = buildList {
                    for (i in 0 until peersArray.length()) {
                        val o = peersArray.getJSONObject(i)
                        add(
                            PeerEntity(
                                peerId = o.getString("peerId"),
                                deviceAddress = o.optString("deviceAddress"),
                                displayName = o.optString("displayName", "Peer"),
                                bio = o.optString("bio"),
                                publicKeyBase64 = o.optString("publicKeyBase64"),
                                hopCount = o.optInt("hopCount", 1),
                                linkType = o.optString("linkType", "DIRECT"),
                                isConnected = false,
                                lastSeenMillis = o.optLong("lastSeenMillis", System.currentTimeMillis()),
                            ),
                        )
                    }
                }

                val chats = buildList {
                    for (i in 0 until chatsArray.length()) {
                        val o = chatsArray.getJSONObject(i)
                        add(
                            ChatThreadEntity(
                                chatId = o.getString("chatId"),
                                peerId = o.getString("peerId"),
                                peerName = o.optString("peerName", "Peer"),
                                peerBio = o.optString("peerBio"),
                                themeId = o.optString("themeId", "obsidian_slate"),
                                lastMessagePreview = o.optString("lastMessagePreview"),
                                lastMessageTime = o.optLong("lastMessageTime", System.currentTimeMillis()),
                                linkType = o.optString("linkType", "DIRECT"),
                                hopCount = o.optInt("hopCount", 1),
                                safetyNumber = o.optString("safetyNumber"),
                                peerPublicKeyBase64 = o.optString("peerPublicKeyBase64"),
                                deviceAddress = o.optString("deviceAddress"),
                            ),
                        )
                    }
                }

                val messages = buildList {
                    for (i in 0 until messagesArray.length()) {
                        val o = messagesArray.getJSONObject(i)
                        add(
                            MessageEntity(
                                messageId = o.getString("messageId"),
                                chatId = o.getString("chatId"),
                                senderId = o.optString("senderId"),
                                isOutgoing = o.optBoolean("isOutgoing", true),
                                type = o.optString("type", "TEXT"),
                                textContent = o.optString("textContent"),
                                mediaName = o.optString("mediaName").ifBlank { null },
                                mediaSizeBytes = o.optLong("mediaSizeBytes", 0L),
                                audioDurationSec = o.optInt("audioDurationSec", 0),
                                isJumboEmoji = o.optBoolean("isJumboEmoji", false),
                                hopCount = o.optInt("hopCount", 0),
                                relayPath = o.optString("relayPath"),
                                encryptedPreview = o.optString("encryptedPreview"),
                                deliveryState = o.optString("deliveryState", "LOCAL"),
                                timestampMillis = o.optLong("timestampMillis", System.currentTimeMillis()),
                            ),
                        )
                    }
                }

                BackupPayload(
                    version = root.optInt("version", 1),
                    exportedAtMillis = root.optLong("exportedAtMillis", System.currentTimeMillis()),
                    displayName = profileObj?.optString("displayName").orEmpty(),
                    bio = profileObj?.optString("bio").orEmpty(),
                    nodeId = profileObj?.optString("nodeId").orEmpty(),
                    peers = peers,
                    chats = chats,
                    messages = messages,
                )
            }
        }
}
