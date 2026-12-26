package com.example.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

enum class AppThemeMode {
    SYSTEM,
    LIGHT,
    DARK,
}

/**
 * SharedPreferences store for blocked peers, custom per-chat wallpaper photos & blur,
 * customizable quick-like button emojis, dark/light/system theme preference, and
 * saved-once media tracking. Zero Room schema migration required.
 */
class ChatPrefsStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val lock = Any()

    private val blockedKeys = linkedSetOf<String>()
    private val wallpaperMap = linkedMapOf<String, String>()
    private val wallpaperBlurMap = linkedMapOf<String, Float>()
    private val quickEmojiMap = linkedMapOf<String, String>()
    private val savedMediaKeys = linkedSetOf<String>()

    private val _blockedFlow = MutableStateFlow<Set<String>>(emptySet())
    val blockedFlow: StateFlow<Set<String>> = _blockedFlow.asStateFlow()

    private val _wallpapersFlow = MutableStateFlow<Map<String, String>>(emptyMap())
    val wallpapersFlow: StateFlow<Map<String, String>> = _wallpapersFlow.asStateFlow()

    private val _wallpaperBlurFlow = MutableStateFlow<Map<String, Float>>(emptyMap())
    val wallpaperBlurFlow: StateFlow<Map<String, Float>> = _wallpaperBlurFlow.asStateFlow()

    private val _quickEmojisFlow = MutableStateFlow<Map<String, String>>(emptyMap())
    val quickEmojisFlow: StateFlow<Map<String, String>> = _quickEmojisFlow.asStateFlow()

    private val _themeModeFlow = MutableStateFlow(AppThemeMode.SYSTEM)
    val themeModeFlow: StateFlow<AppThemeMode> = _themeModeFlow.asStateFlow()

    private val _savedMediaFlow = MutableStateFlow<Set<String>>(emptySet())
    val savedMediaFlow: StateFlow<Set<String>> = _savedMediaFlow.asStateFlow()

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
        persistSetLocked(KEY_BLOCKED, blockedKeys, _blockedFlow)
        !currentlyBlocked
    }

    /** Clears block state ONLY when the user explicitly unblocks or accepts a new request. */
    fun unblock(peerId: String?, deviceAddress: String?): Boolean = synchronized(lock) {
        val pid = peerId?.trim().orEmpty()
        val addr = cleanAddr(deviceAddress)
        var removed = false
        if (pid.isNotBlank() && blockedKeys.remove(pid)) removed = true
        if (addr.isNotBlank() && blockedKeys.remove(addr)) removed = true
        if (removed) {
            persistSetLocked(KEY_BLOCKED, blockedKeys, _blockedFlow)
        }
        removed
    }

    fun setThemeMode(mode: AppThemeMode) {
        prefs.edit().putString(KEY_THEME_MODE, mode.name).apply()
        _themeModeFlow.value = mode
    }

    fun cycleThemeMode(): AppThemeMode {
        val next = when (_themeModeFlow.value) {
            AppThemeMode.SYSTEM -> AppThemeMode.LIGHT
            AppThemeMode.LIGHT -> AppThemeMode.DARK
            AppThemeMode.DARK -> AppThemeMode.SYSTEM
        }
        setThemeMode(next)
        return next
    }

    fun setWallpaper(chatId: String, internalUri: String?) = synchronized(lock) {
        if (chatId.isBlank()) return@synchronized
        if (internalUri.isNullOrBlank()) {
            wallpaperMap.remove(chatId)
            wallpaperBlurMap.remove(chatId)
            persistFloatMapLocked(KEY_WALLPAPER_BLUR, wallpaperBlurMap)
            _wallpaperBlurFlow.value = wallpaperBlurMap.toMap()
        } else {
            wallpaperMap[chatId] = internalUri
        }
        persistMapLocked(KEY_WALLPAPERS, wallpaperMap)
        _wallpapersFlow.value = wallpaperMap.toMap()
    }

    fun setWallpaperBlur(chatId: String, blurDp: Float) = synchronized(lock) {
        if (chatId.isBlank()) return@synchronized
        val clamped = blurDp.coerceIn(0f, 25f)
        wallpaperBlurMap[chatId] = clamped
        persistFloatMapLocked(KEY_WALLPAPER_BLUR, wallpaperBlurMap)
        _wallpaperBlurFlow.value = wallpaperBlurMap.toMap()
    }

    fun getWallpaperBlur(chatId: String): Float = synchronized(lock) {
        wallpaperBlurMap[chatId] ?: 0f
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

    private fun buildMediaKey(messageId: String?, displayName: String, sizeBytes: Long): String {
        val mid = messageId?.trim().orEmpty()
        if (mid.isNotBlank()) return "id:$mid"
        return "meta:${displayName.trim().lowercase()}|$sizeBytes"
    }

    private fun buildMetaKey(displayName: String, sizeBytes: Long): String =
        "meta:${displayName.trim().lowercase()}|$sizeBytes"

    fun isMediaSaved(messageId: String?, displayName: String, sizeBytes: Long): Boolean = synchronized(lock) {
        val idKey = buildMediaKey(messageId, displayName, sizeBytes)
        if (idKey in savedMediaKeys) return@synchronized true
        if (displayName.isNotBlank() && sizeBytes > 0L && buildMetaKey(displayName, sizeBytes) in savedMediaKeys) {
            return@synchronized true
        }
        false
    }

    fun markMediaSaved(messageId: String?, displayName: String, sizeBytes: Long) = synchronized(lock) {
        val mid = messageId?.trim().orEmpty()
        if (mid.isNotBlank()) savedMediaKeys.add("id:$mid")
        if (displayName.isNotBlank() && sizeBytes > 0L) {
            savedMediaKeys.add(buildMetaKey(displayName, sizeBytes))
        }
        persistSetLocked(KEY_SAVED_MEDIA, savedMediaKeys, _savedMediaFlow)
    }

    private fun persistSetLocked(
        key: String,
        source: Set<String>,
        flow: MutableStateFlow<Set<String>>,
    ) {
        val arr = JSONArray()
        source.forEach { arr.put(it) }
        prefs.edit().putString(key, arr.toString()).apply()
        flow.value = source.toSet()
    }

    private fun persistMapLocked(key: String, source: Map<String, String>) {
        val obj = JSONObject()
        source.forEach { (k, v) -> obj.put(k, v) }
        prefs.edit().putString(key, obj.toString()).apply()
    }

    private fun persistFloatMapLocked(key: String, source: Map<String, Float>) {
        val obj = JSONObject()
        source.forEach { (k, v) -> obj.put(k, v.toDouble()) }
        prefs.edit().putString(key, obj.toString()).apply()
    }

    private fun load() {
        val savedMode = prefs.getString(KEY_THEME_MODE, null)
        _themeModeFlow.value = AppThemeMode.entries.firstOrNull { it.name == savedMode } ?: AppThemeMode.SYSTEM
        loadSet(KEY_BLOCKED, blockedKeys, _blockedFlow)
        loadSet(KEY_SAVED_MEDIA, savedMediaKeys, _savedMediaFlow)
        loadMap(KEY_WALLPAPERS, wallpaperMap, _wallpapersFlow)
        loadFloatMap(KEY_WALLPAPER_BLUR, wallpaperBlurMap, _wallpaperBlurFlow)
        loadMap(KEY_QUICK_EMOJIS, quickEmojiMap, _quickEmojisFlow)
    }

    private fun loadFloatMap(
        key: String,
        target: MutableMap<String, Float>,
        flow: MutableStateFlow<Map<String, Float>>,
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
                        val v = obj.optDouble(k, 0.0).toFloat().coerceIn(0f, 25f)
                        if (v > 0f) target[k] = v
                    }
                    flow.value = target.toMap()
                }
            }
        }
    }

    private fun loadSet(
        key: String,
        target: MutableSet<String>,
        flow: MutableStateFlow<Set<String>>,
    ) {
        runCatching {
            val raw = prefs.getString(key, null).orEmpty()
            if (raw.isNotBlank()) {
                val arr = JSONArray(raw)
                synchronized(lock) {
                    target.clear()
                    for (i in 0 until arr.length()) {
                        val v = arr.optString(i).trim()
                        if (v.isNotBlank()) target.add(v)
                    }
                    flow.value = target.toSet()
                }
            }
        }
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
        private const val KEY_WALLPAPER_BLUR = "chat_wallpaper_blur"
        private const val KEY_QUICK_EMOJIS = "quick_emojis"
        private const val KEY_THEME_MODE = "app_theme_mode"
        private const val KEY_SAVED_MEDIA = "saved_media_keys"
    }
}
