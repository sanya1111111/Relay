package com.example.data

import android.content.Context
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

@Immutable
data class MessageMeta(
    val reactions: Map<String, String> = emptyMap(), // senderId -> emoji
    val replyToMessageId: String = "",
    val replyToSenderName: String = "",
    val replyToPreview: String = "",
    val albumId: String = "",
    val albumIndex: Int = 0,
    val albumTotal: Int = 0,
) {
    val hasReply: Boolean get() = replyToMessageId.isNotBlank() || replyToPreview.isNotBlank()
    val isAlbumItem: Boolean get() = albumId.isNotBlank() && albumTotal >= 2
}

/**
 * Persisted SharedPreferences JSON store for message-level reactions, reply quotes,
 * and multi-photo album metadata — avoids any Room schema migration or chat wipe.
 */
class MessageMetaStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val lock = Any()
    private val map = LinkedHashMap<String, MessageMeta>()

    private val _metaFlow = MutableStateFlow<Map<String, MessageMeta>>(emptyMap())
    val metaFlow: StateFlow<Map<String, MessageMeta>> = _metaFlow.asStateFlow()

    init {
        load()
    }

    fun getMeta(messageId: String): MessageMeta? = synchronized(lock) { map[messageId] }

    fun setReaction(messageId: String, senderId: String, emoji: String) {
        if (messageId.isBlank() || senderId.isBlank()) return
        synchronized(lock) {
            val cur = map[messageId] ?: MessageMeta()
            val updatedReactions = cur.reactions.toMutableMap()
            if (emoji.isBlank()) {
                updatedReactions.remove(senderId)
            } else {
                updatedReactions[senderId] = emoji
            }
            map[messageId] = cur.copy(reactions = updatedReactions)
            publishAndPersistLocked()
        }
    }

    fun setReplyAndAlbum(
        messageId: String,
        replyToMessageId: String = "",
        replyToSenderName: String = "",
        replyToPreview: String = "",
        albumId: String = "",
        albumIndex: Int = 0,
        albumTotal: Int = 0,
    ) {
        if (messageId.isBlank()) return
        if (replyToMessageId.isBlank() && replyToPreview.isBlank() && albumId.isBlank()) return
        synchronized(lock) {
            val cur = map[messageId] ?: MessageMeta()
            map[messageId] = cur.copy(
                replyToMessageId = replyToMessageId.ifBlank { cur.replyToMessageId },
                replyToSenderName = replyToSenderName.ifBlank { cur.replyToSenderName },
                replyToPreview = replyToPreview.ifBlank { cur.replyToPreview },
                albumId = albumId.ifBlank { cur.albumId },
                albumIndex = if (albumId.isNotBlank()) albumIndex else cur.albumIndex,
                albumTotal = if (albumId.isNotBlank()) albumTotal else cur.albumTotal,
            )
            publishAndPersistLocked()
        }
    }

    fun removeMessage(messageId: String) {
        synchronized(lock) {
            if (map.remove(messageId) != null) publishAndPersistLocked()
        }
    }

    private fun publishAndPersistLocked() {
        val snapshot = map.toMap()
        _metaFlow.value = snapshot
        val root = JSONObject()
        for ((msgId, meta) in snapshot) {
            val obj = JSONObject()
            if (meta.reactions.isNotEmpty()) {
                val rObj = JSONObject()
                meta.reactions.forEach { (k, v) -> rObj.put(k, v) }
                obj.put("reactions", rObj)
            }
            if (meta.replyToMessageId.isNotBlank()) obj.put("replyToMessageId", meta.replyToMessageId)
            if (meta.replyToSenderName.isNotBlank()) obj.put("replyToSenderName", meta.replyToSenderName)
            if (meta.replyToPreview.isNotBlank()) obj.put("replyToPreview", meta.replyToPreview)
            if (meta.albumId.isNotBlank()) {
                obj.put("albumId", meta.albumId)
                obj.put("albumIndex", meta.albumIndex)
                obj.put("albumTotal", meta.albumTotal)
            }
            root.put(msgId, obj)
        }
        prefs.edit().putString(KEY_META_JSON, root.toString()).apply()
    }

    private fun load() {
        val raw = prefs.getString(KEY_META_JSON, null).orEmpty()
        if (raw.isBlank()) return
        runCatching {
            val root = JSONObject(raw)
            synchronized(lock) {
                map.clear()
                val keys = root.keys()
                while (keys.hasNext()) {
                    val msgId = keys.next()
                    val obj = root.optJSONObject(msgId) ?: continue
                    val reactions = mutableMapOf<String, String>()
                    obj.optJSONObject("reactions")?.let { rObj ->
                        val rk = rObj.keys()
                        while (rk.hasNext()) {
                            val sender = rk.next()
                            val emoji = rObj.optString(sender)
                            if (emoji.isNotBlank()) reactions[sender] = emoji
                        }
                    }
                    map[msgId] = MessageMeta(
                        reactions = reactions,
                        replyToMessageId = obj.optString("replyToMessageId"),
                        replyToSenderName = obj.optString("replyToSenderName"),
                        replyToPreview = obj.optString("replyToPreview"),
                        albumId = obj.optString("albumId"),
                        albumIndex = obj.optInt("albumIndex", 0),
                        albumTotal = obj.optInt("albumTotal", 0),
                    )
                }
                _metaFlow.value = map.toMap()
            }
        }
    }

    companion object {
        private const val PREFS_NAME = "ofchat_message_meta"
        private const val KEY_META_JSON = "meta_json"
    }
}
