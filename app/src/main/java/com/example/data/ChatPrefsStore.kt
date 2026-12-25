package com.example.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * SharedPreferences store for blocked peers, custom per-chat wallpaper photos,
 * and customizable quick-like button emojis. Zero Room schema migration required.
 */
class ChatPrefsStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val lock = Any()

    private val blockedKeys = linkedSetOf<String>()
    private val wallpaperMap = linkedMapOf<String, String>()
    private val quickEmojiMap = linkedMapOf<String, String>()

    private val _blockedFlow = MutableStateFlow<Set<String>>(emptySet())
    val blockedFlow: StateFlow<Set<String>> = _blockedFlow.asStateFlow()

    private val _wallpapersFlow = MutableStateFlow<Map<String, String>>(emptyMap())
    val wallpapersFlow: StateFlow<Map<String, String>> = _wallpapersFlow.asStateFlow()

    private val _quickEmojisFlow = MutableStateFlow<Map<String, String>>(emptyMap())
    val quickEmojisFlow: StateFlow<Map<String, String>> = _quickEmojisFlow.asStateFlow()

    init {
        load()
    }

    private fun cleanAddr(addr: String?): String {
        val t = addr?.trim()?.lowercase().orEmpty()
        return if (t.isBlank() || t == RelayRepository.PLACEHOLDER_MAC.lowercase()) "" else t
    }

    fun isBlocked(peerId: String?, deviceAddress: String?): Boolean = synchronized(lock) {
        val pid = peerId?.trim().orEmpty()
        val addr = cleanAddr(deviceAddress)
        (pid.isNotBlank() && pid in blockedKeys) || (addr.isNotBlank() && addr in blockedKeys)
    }

    fun toggleBlock(peerId: String, deviceAddress: String): Boolean = synchronized(lock) {
        val pid = peerId.trim()
        val addr = cleanAddr(deviceAddress)
        val currentlyBlocked = (pid.isNotBlank() && pid in blockedKeys) || (addr.isNotBlank() && addr in blockedKeys)
        if (currentlyBlocked) {
            if (pid.isNotBlank()) blockedKeys.remove(pid)
            if (addr.isNotBlank()) blockedKeys.remove(addr)
        } else {
            if (pid.isNotBlank()) blockedKeys.add(pid)
            if (addr.isNotBlank()) blockedKeys.add(addr)
        }
        persistBlockedLocked()
        !currentlyBlocked
    }

    fun setWallpaper(chatId: String, internalUri: String?) = synchronized(lock) {
        if (chatId.isBlank()) return@synchronized
        if (internalUri.isNullOrBlank()) {
            wallpaperMap.remove(chatId)
        } else {
            wallpaperMap[chatId] = internalUri
        }
        persistMapLocked(KEY_WALLPAPERS, wallpaperMap)
        _wallpapersFlow.value = wallpaperMap.toMap()
    }

    fun setQuickEmoji(chatId: String, emoji: String) = synchronized(lock) {
        if (chatId.isBlank()) return@synchronized
        val cleaned = emoji.trim().ifBlank { DEFAULT_LIKE_EMOJI }
        quickEmojiMap[chatId] = cleaned
        persistMapLocked(KEY_QUICK_EMOJIS, quickEmojiMap)
        _quickEmojisFlow.value = quickEmojiMap.toMap()
    }

    fun getQuickEmoji(chatId: String): String = synchronized(lock) {
        quickEmojiMap[chatId] ?: DEFAULT_LIKE_EMOJI
    }

    private fun persistBlockedLocked() {
        val arr = JSONArray()
        blockedKeys.forEach { arr.put(it) }
        prefs.edit().putString(KEY_BLOCKED, arr.toString()).apply()
        _blockedFlow.value = blockedKeys.toSet()
    }

    private fun persistMapLocked(key: String, source: Map<String, String>) {
        val obj = JSONObject()
        source.forEach { (k, v) -> obj.put(k, v) }
        prefs.edit().putString(key, obj.toString()).apply()
    }

    private fun load() {
        runCatching {
            val rawBlocked = prefs.getString(KEY_BLOCKED, null).orEmpty()
            if (rawBlocked.isNotBlank()) {
                val arr = JSONArray(rawBlocked)
                synchronized(lock) {
                    blockedKeys.clear()
                    for (i in 0 until arr.length()) {
                        val v = arr.optString(i).trim()
                        if (v.isNotBlank()) blockedKeys.add(v)
                    }
                    _blockedFlow.value = blockedKeys.toSet()
                }
            }
        }
        loadMap(KEY_WALLPAPERS, wallpaperMap, _wallpapersFlow)
        loadMap(KEY_QUICK_EMOJIS, quickEmojiMap, _quickEmojisFlow)
    }

    private fun loadMap(
        key: String,
        target: MutableMap<String, String>,
        flow: MutableStateFlow<Map<String, String>>,
    ) {
        runCatching {
            val raw = prefs.getString(key, null).orEmpty()
            if (raw.isNotBlank()) {
                val obj = JSONObject(raw)
                synchronized(lock) {
                    target.clear()
                    val keys = obj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val v = obj.optString(k)
                        if (v.isNotBlank()) target[k] = v
                    }
                    flow.value = target.toMap()
                }
            }
        }
    }

    companion object {
        const val DEFAULT_LIKE_EMOJI = "👍"
        private const val PREFS_NAME = "ofchat_chat_prefs"
        private const val KEY_BLOCKED = "blocked_keys"
        private const val KEY_WALLPAPERS = "chat_wallpapers"
        private const val KEY_QUICK_EMOJIS = "quick_emojis"
    }
}
