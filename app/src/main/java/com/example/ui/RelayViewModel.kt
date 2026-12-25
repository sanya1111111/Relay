package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.crypto.E2eeCryptoManager
import com.example.data.RelayRepository
import com.example.data.db.ChatThreadEntity
import com.example.data.db.LinkType
import com.example.data.db.MessageEntity
import com.example.data.db.MessageType
import com.example.data.prefs.LocalProfile
import com.example.data.prefs.LocalProfileStore
import com.example.p2p.DiscoveredPeer
import com.example.p2p.EnvironmentGateState
import com.example.p2p.EnvironmentMonitor
import com.example.p2p.P2pEngineState
import com.example.p2p.RelayEngineHolder
import com.example.p2p.RelayMeshService
import com.example.p2p.WifiDirectRelayEngine
import com.example.util.MediaHelper
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class MainTab { CHATS, DISCOVER, SETTINGS }

@Immutable
data class ActiveCallSession(
    val chatId: String,
    val peerName: String,
    val isVideo: Boolean,
    val linkType: String,
    val hopCount: Int,
    val startedAtMillis: Long = System.currentTimeMillis(),
)

@OptIn(ExperimentalCoroutinesApi::class)
class RelayViewModel(application: Application) : AndroidViewModel(application) {

    private val profileStore: LocalProfileStore = RelayEngineHolder.getProfileStore(application)
    private val crypto: E2eeCryptoManager = RelayEngineHolder.getCrypto(application)
    val p2pEngine: WifiDirectRelayEngine = RelayEngineHolder.getEngine(application)
    private val repository: RelayRepository = RelayEngineHolder.getRepository(application)

    val profile: StateFlow<LocalProfile?> = repository.profileFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val chats: StateFlow<List<ChatThreadEntity>> = repository.chatsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val p2pState: StateFlow<P2pEngineState> = p2pEngine.state

    private val _environmentGate = MutableStateFlow(EnvironmentMonitor.check(application))
    val environmentGate: StateFlow<EnvironmentGateState> = _environmentGate.asStateFlow()

    private val _currentTab = MutableStateFlow(MainTab.CHATS)
    val currentTab: StateFlow<MainTab> = _currentTab.asStateFlow()

    private val _openChatId = MutableStateFlow<String?>(null)
    val openChatId: StateFlow<String?> = _openChatId.asStateFlow()

    private val _unlockedChatIds = MutableStateFlow<Set<String>>(emptySet())
    val unlockedChatIds: StateFlow<Set<String>> = _unlockedChatIds.asStateFlow()

    private val _activeCall = MutableStateFlow<ActiveCallSession?>(null)
    val activeCall: StateFlow<ActiveCallSession?> = _activeCall.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _toastMessage = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val toastMessage: SharedFlow<String> = _toastMessage.asSharedFlow()

    val openChat: StateFlow<ChatThreadEntity?> = _openChatId
        .flatMapLatest { id -> if (id == null) flowOf(null) else repository.observeChat(id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val openChatMessages: StateFlow<List<MessageEntity>> = _openChatId
        .flatMapLatest { id -> if (id == null) flowOf(emptyList()) else repository.observeMessages(id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    init {
        viewModelScope.launch {
            val nodeId = profileStore.ensureNodeId()
            val currentProfile = profile.value
            p2pEngine.start(nodeId, currentProfile?.relayServiceEnabled ?: true)
            RelayMeshService.start(getApplication())
            refreshEnvironment()
        }
    }

    fun selectTab(tab: MainTab) {
        _currentTab.value = tab
        if (tab == MainTab.DISCOVER) {
            refreshEnvironment()
        }
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun refreshEnvironment() {
        _environmentGate.value = EnvironmentMonitor.check(getApplication())
    }

    fun completeOnboarding(displayName: String, bio: String, pickedAvatarUri: Uri?) {
        val cleanName = displayName.trim()
        if (cleanName.isEmpty()) {
            _toastMessage.tryEmit("Please enter your name to continue.")
            return
        }
        viewModelScope.launch {
            val savedAvatar = pickedAvatarUri?.let { uri ->
                MediaHelper.copyUriToInternal(getApplication(), uri, "avatars", "jpg")?.internalUri
            }
            profileStore.saveProfile(cleanName, bio.trim(), savedAvatar)
            val nodeId = profileStore.ensureNodeId()
            repository.ensureSelfNoteThread(nodeId, cleanName)
            p2pEngine.start(nodeId, true)
            RelayMeshService.start(getApplication())
            refreshEnvironment()
        }
    }

    fun updateProfile(displayName: String, bio: String, pickedAvatarUri: Uri?, keepExistingAvatar: Boolean) {
        val cleanName = displayName.trim()
        if (cleanName.isEmpty()) {
            _toastMessage.tryEmit("Name cannot be empty.")
            return
        }
        viewModelScope.launch {
            val finalAvatar = when {
                pickedAvatarUri != null ->
                    MediaHelper.copyUriToInternal(getApplication(), pickedAvatarUri, "avatars", "jpg")?.internalUri
                keepExistingAvatar -> profile.value?.avatarUri
                else -> null
            }
            profileStore.saveProfile(cleanName, bio.trim(), finalAvatar)
            _toastMessage.tryEmit("Profile saved locally.")
        }
    }

    fun setRelayServiceEnabled(enabled: Boolean) {
        viewModelScope.launch {
            profileStore.setRelayEnabled(enabled)
            p2pEngine.setRelayForwardingEnabled(enabled)
            _toastMessage.tryEmit(
                if (enabled) "Relay forwarding enabled (encrypted headers only)."
                else "Relay forwarding paused — direct links only.",
            )
        }
    }

    fun discoverPeers() {
        refreshEnvironment()
        RelayMeshService.start(getApplication())
        p2pEngine.discoverPeers()
    }

    fun connectToPeer(peer: DiscoveredPeer) {
        refreshEnvironment()
        RelayMeshService.start(getApplication())
        p2pEngine.connectToPeer(peer.deviceAddress, peer.deviceName)
    }

    fun openPeerChat(peer: DiscoveredPeer) {
        viewModelScope.launch {
            val chatId = repository.openOrCreatePeerChat(
                peerId = "p2p_${peer.deviceAddress.replace(":", "")}",
                peerName = peer.deviceName,
                deviceAddress = peer.deviceAddress,
                hopCount = peer.hopCount,
                linkType = if (peer.hopCount > 1) LinkType.RELAY else LinkType.DIRECT,
            )
            openChat(chatId)
        }
    }

    fun openSelfNotes() {
        viewModelScope.launch {
            val p = profile.value ?: LocalProfile()
            val nodeId = p.nodeId.ifBlank { profileStore.ensureNodeId() }
            repository.ensureSelfNoteThread(nodeId, p.displayName)
            openChat(RelayRepository.SELF_CHAT_ID)
        }
    }

    fun openChat(chatId: String) {
        _openChatId.value = chatId
        viewModelScope.launch {
            repository.clearUnread(chatId)
        }
    }

    fun closeChat() {
        val current = _openChatId.value
        if (current != null) {
            // Re-lock locked chats when leaving so content stays protected
            _unlockedChatIds.value = _unlockedChatIds.value - current
        }
        _openChatId.value = null
    }

    fun unlockChatWithPin(chat: ChatThreadEntity, pin: String): Boolean {
        val ok = repository.verifyChatPin(chat, pin)
        if (ok) {
            _unlockedChatIds.value = _unlockedChatIds.value + chat.chatId
        }
        return ok
    }

    fun unlockChatBiometric(chatId: String) {
        _unlockedChatIds.value = _unlockedChatIds.value + chatId
    }

    fun setChatTheme(chatId: String, themeId: String) {
        viewModelScope.launch {
            repository.setChatTheme(chatId, themeId)
        }
    }

    fun enableChatLock(chatId: String, pin: String, biometricEnabled: Boolean) {
        viewModelScope.launch {
            repository.enableChatLock(chatId, pin, biometricEnabled)
            _unlockedChatIds.value = _unlockedChatIds.value + chatId
            _toastMessage.tryEmit("Chat lock enabled.")
        }
    }

    fun disableChatLock(chatId: String) {
        viewModelScope.launch {
            repository.disableChatLock(chatId)
            _unlockedChatIds.value = _unlockedChatIds.value - chatId
            _toastMessage.tryEmit("Chat lock removed.")
        }
    }

    fun sendText(text: String) {
        val chatId = _openChatId.value ?: return
        val p = profile.value ?: return
        viewModelScope.launch {
            repository.sendTextMessage(
                chatId = chatId,
                text = text,
                senderId = p.nodeId.ifBlank { "self" },
                senderName = p.displayName.ifBlank { "Me" },
            )
        }
    }

    fun sendPickedImage(uri: Uri) {
        val chatId = _openChatId.value ?: return
        val p = profile.value ?: return
        viewModelScope.launch {
            val copied = MediaHelper.copyUriToInternal(getApplication(), uri, "chat_images", "jpg")
            if (copied == null) {
                _toastMessage.tryEmit("Could not attach image.")
                return@launch
            }
            repository.sendMediaMessage(
                chatId = chatId,
                senderId = p.nodeId.ifBlank { "self" },
                type = MessageType.IMAGE,
                label = copied.displayName,
                uri = copied.internalUri,
                displayName = copied.displayName,
                sizeBytes = copied.sizeBytes,
            )
        }
    }

    fun sendPickedFile(uri: Uri) {
        val chatId = _openChatId.value ?: return
        val p = profile.value ?: return
        viewModelScope.launch {
            val copied = MediaHelper.copyUriToInternal(getApplication(), uri, "chat_files", "bin")
            if (copied == null) {
                _toastMessage.tryEmit("Could not attach file.")
                return@launch
            }
            repository.sendMediaMessage(
                chatId = chatId,
                senderId = p.nodeId.ifBlank { "self" },
                type = MessageType.FILE,
                label = copied.displayName,
                uri = copied.internalUri,
                displayName = copied.displayName,
                sizeBytes = copied.sizeBytes,
            )
        }
    }

    fun sendVoiceNote(uri: String, displayName: String, durationSec: Int) {
        val chatId = _openChatId.value ?: return
        val p = profile.value ?: return
        viewModelScope.launch {
            repository.sendMediaMessage(
                chatId = chatId,
                senderId = p.nodeId.ifBlank { "self" },
                type = MessageType.VOICE,
                label = "Voice note",
                uri = uri,
                displayName = displayName,
                sizeBytes = 0L,
                audioDurationSec = durationSec,
            )
        }
    }

    fun startCall(chat: ChatThreadEntity, isVideo: Boolean) {
        if (isVideo && chat.hopCount > 1) {
            _toastMessage.tryEmit("Live video calls are limited to direct 1-hop links. Use voice notes or text over relay.")
            return
        }
        _activeCall.value = ActiveCallSession(
            chatId = chat.chatId,
            peerName = chat.peerName,
            isVideo = isVideo,
            linkType = chat.linkType,
            hopCount = chat.hopCount,
        )
    }

    fun endCall() {
        val call = _activeCall.value ?: return
        val durationSec = ((System.currentTimeMillis() - call.startedAtMillis) / 1000L).toInt().coerceAtLeast(1)
        val senderId = profile.value?.nodeId.orEmpty().ifBlank { "self" }
        _activeCall.value = null
        viewModelScope.launch {
            repository.logCallEvent(call.chatId, senderId, call.isVideo, durationSec)
        }
    }

    fun deleteChat(chatId: String) {
        viewModelScope.launch {
            repository.deleteChat(chatId)
            if (_openChatId.value == chatId) {
                _openChatId.value = null
            }
            _toastMessage.tryEmit("Conversation deleted locally.")
        }
    }

    fun deleteMessage(messageId: String) {
        viewModelScope.launch {
            repository.deleteMessage(messageId)
        }
    }

    fun exportBackup(uri: Uri) {
        val currentProfile = profile.value ?: return
        viewModelScope.launch {
            repository.exportBackup(uri, currentProfile)
                .onSuccess { count ->
                    _toastMessage.tryEmit("Backup saved ($count messages exported).")
                }
                .onFailure { err ->
                    _toastMessage.tryEmit("Backup failed: ${err.message ?: "unknown error"}")
                }
        }
    }

    fun importBackup(uri: Uri) {
        viewModelScope.launch {
            repository.importBackup(uri)
                .onSuccess { msg -> _toastMessage.tryEmit(msg) }
                .onFailure { err -> _toastMessage.tryEmit("Restore failed: ${err.message ?: "invalid file"}") }
        }
    }

    fun getLocalFingerprint(): String {
        val pub = crypto.getLocalPublicKeyBase64()
        return crypto.computeSafetyNumber(pub)
    }

    fun showMessage(msg: String) {
        _toastMessage.tryEmit(msg)
    }

    override fun onCleared() {
        // Intentionally do NOT stop p2pEngine here: the connection stays alive in the background
        // via RelayMeshService until the user swipes the app away from Recents or disconnects.
        super.onCleared()
    }
}
