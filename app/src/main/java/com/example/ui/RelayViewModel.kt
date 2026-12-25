package com.example.ui

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.camera.core.ImageProxy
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
import com.example.p2p.MediaStreamEngine
import com.example.p2p.P2pEngineState
import com.example.p2p.PacketKind
import com.example.p2p.RelayEngineHolder
import com.example.p2p.RelayMeshService
import com.example.p2p.RelayPacket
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.UUID

enum class MainTab { CHATS, DISCOVER, SETTINGS }

enum class CallPhase {
    OUTGOING_RINGING,
    INCOMING_RINGING,
    CONNECTED,
}

@Immutable
data class ActiveCallSession(
    val callId: String,
    val chatId: String,
    val peerId: String,
    val peerName: String,
    val isVideo: Boolean,
    val linkType: String,
    val hopCount: Int,
    val phase: CallPhase,
    val connectedAtMillis: Long = 0L,
)

@OptIn(ExperimentalCoroutinesApi::class)
class RelayViewModel(application: Application) : AndroidViewModel(application) {

    private val profileStore: LocalProfileStore = RelayEngineHolder.getProfileStore(application)
    private val crypto: E2eeCryptoManager = RelayEngineHolder.getCrypto(application)
    val p2pEngine: WifiDirectRelayEngine = RelayEngineHolder.getEngine(application)
    private val mediaEngine: MediaStreamEngine = RelayEngineHolder.getMediaEngine()
    private val repository: RelayRepository = RelayEngineHolder.getRepository(application)

    val profile: StateFlow<LocalProfile?> = repository.profileFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val chats: StateFlow<List<ChatThreadEntity>> = repository.chatsFlow
        .map { list -> list.filter { it.chatId != RelayRepository.LEGACY_SELF_CHAT_ID } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val p2pState: StateFlow<P2pEngineState> = p2pEngine.state
    val remoteVideoFrame: StateFlow<Bitmap?> = mediaEngine.remoteVideoFrame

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

    private val _typingPeerIds = MutableStateFlow<Set<String>>(emptySet())
    val typingPeerIds: StateFlow<Set<String>> = _typingPeerIds.asStateFlow()

    private val typingTimeoutJobs = mutableMapOf<String, Job>()
    private var localTypingActive = false
    private var lastTypingSentMillis = 0L
    private var localTypingIdleJob: Job? = null

    val openChat: StateFlow<ChatThreadEntity?> = _openChatId
        .flatMapLatest { id -> if (id == null) flowOf(null) else repository.observeChat(id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val openChatMessages: StateFlow<List<MessageEntity>> = _openChatId
        .flatMapLatest { id -> if (id == null) flowOf(emptyList()) else repository.observeMessages(id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    init {
        viewModelScope.launch {
            repository.deduplicateChats()
            val nodeId = profileStore.ensureNodeId()
            val p = profileStore.profileFlow.first()
            p2pEngine.start(
                nodeId = nodeId,
                displayName = p.displayName.ifBlank { "OF Chat User" },
                publicKeyBase64 = crypto.getLocalPublicKeyBase64(),
            )
            RelayMeshService.start(getApplication())
            refreshEnvironment()
        }

        // Listen for real incoming call signaling packets
        viewModelScope.launch {
            p2pEngine.incomingCallSignals.collect { signal ->
                handleCallSignal(signal)
            }
        }

        // Listen for live peer typing status with 4s auto-clear safety timer
        viewModelScope.launch {
            p2pEngine.incomingTyping.collect { (senderId, isTyping) ->
                typingTimeoutJobs.remove(senderId)?.cancel()
                if (isTyping) {
                    _typingPeerIds.value = _typingPeerIds.value + senderId
                    typingTimeoutJobs[senderId] = viewModelScope.launch {
                        delay(4_000L)
                        _typingPeerIds.value = _typingPeerIds.value - senderId
                    }
                } else {
                    _typingPeerIds.value = _typingPeerIds.value - senderId
                }
            }
        }

        // Clear typing indicators immediately when a real message arrives or connection drops
        viewModelScope.launch {
            p2pEngine.incomingPackets.collect { packet ->
                typingTimeoutJobs.remove(packet.senderId)?.cancel()
                _typingPeerIds.value = _typingPeerIds.value - packet.senderId
            }
        }
        viewModelScope.launch {
            p2pEngine.state.collect { st ->
                if (!st.isConnected && _typingPeerIds.value.isNotEmpty()) {
                    typingTimeoutJobs.values.forEach { it.cancel() }
                    typingTimeoutJobs.clear()
                    _typingPeerIds.value = emptySet()
                }
            }
        }

        // Open chat requested by tapping a background message/connection notification
        viewModelScope.launch {
            RelayEngineHolder.openChatIdFromNotification.collect { chatId ->
                if (!chatId.isNullOrBlank()) {
                    RelayEngineHolder.openChatIdFromNotification.value = null
                    _currentTab.value = MainTab.CHATS
                    openChat(chatId)
                }
            }
        }

        // Handle call accepted from background heads-up notification action
        viewModelScope.launch {
            RelayEngineHolder.pendingCallAction.collect { action ->
                if (action != null) {
                    val (packet, accepted) = action
                    RelayEngineHolder.pendingCallAction.value = null
                    if (accepted) {
                        val chatId = repository.openOrCreatePeerChat(
                            peerId = packet.senderId,
                            peerName = packet.senderName.ifBlank { "OF Chat Peer" },
                            deviceAddress = packet.senderDeviceAddress,
                            peerPubKey = packet.senderPublicKeyBase64,
                            preferIncomingDisplayName = true,
                        )
                        p2pEngine.setCallActive(true)
                        _activeCall.value = ActiveCallSession(
                            callId = packet.callId,
                            chatId = chatId,
                            peerId = packet.senderId,
                            peerName = packet.senderName.ifBlank { "OF Chat Peer" },
                            isVideo = packet.isVideoCall,
                            linkType = LinkType.DIRECT,
                            hopCount = 1,
                            phase = CallPhase.CONNECTED,
                            connectedAtMillis = System.currentTimeMillis(),
                        )
                        val host = p2pEngine.resolvePeerHost(packet.senderId)
                        if (!host.isNullOrBlank()) {
                            mediaEngine.startCallMedia(
                                peerHost = host,
                                enableVideo = packet.isVideoCall,
                                localBindIp = p2pEngine.getLocalP2pIp(),
                                context = getApplication(),
                            )
                        }
                    }
                }
            }
        }
    }

    private suspend fun handleCallSignal(signal: RelayPacket) {
        when (signal.kind) {
            PacketKind.CALL_INVITE -> {
                val active = _activeCall.value
                if (active?.callId == signal.callId) return
                if (active != null) {
                    val p = profile.value
                    repository.sendCallSignal(
                        kind = PacketKind.CALL_REJECT,
                        callId = signal.callId,
                        senderId = p?.nodeId.orEmpty(),
                        senderName = p?.displayName.orEmpty(),
                        recipientPeerId = signal.senderId,
                        isVideo = signal.isVideoCall,
                    )
                    return
                }
                val chatId = repository.openOrCreatePeerChat(
                    peerId = signal.senderId,
                    peerName = signal.senderName.ifBlank { "OF Chat Peer" },
                    deviceAddress = signal.senderDeviceAddress,
                    peerPubKey = signal.senderPublicKeyBase64,
                    preferIncomingDisplayName = true,
                )
                p2pEngine.setCallActive(true)
                _activeCall.value = ActiveCallSession(
                    callId = signal.callId,
                    chatId = chatId,
                    peerId = signal.senderId,
                    peerName = signal.senderName.ifBlank { "OF Chat Peer" },
                    isVideo = signal.isVideoCall,
                    linkType = LinkType.DIRECT,
                    hopCount = 1,
                    phase = CallPhase.INCOMING_RINGING,
                )
            }

            PacketKind.CALL_ACCEPT -> {
                val current = _activeCall.value ?: return
                if (current.callId == signal.callId || current.phase == CallPhase.OUTGOING_RINGING) {
                    val host = p2pEngine.resolvePeerHost(signal.senderId)
                    _activeCall.value = current.copy(
                        phase = CallPhase.CONNECTED,
                        connectedAtMillis = System.currentTimeMillis(),
                    )
                    if (!host.isNullOrBlank()) {
                        mediaEngine.startCallMedia(
                            peerHost = host,
                            enableVideo = current.isVideo,
                            localBindIp = p2pEngine.getLocalP2pIp(),
                            context = getApplication(),
                        )
                    } else {
                        _toastMessage.tryEmit("Call accepted, waiting for peer media route…")
                    }
                }
            }

            PacketKind.CALL_REJECT -> {
                val current = _activeCall.value ?: return
                if (current.callId == signal.callId || current.phase == CallPhase.OUTGOING_RINGING) {
                    cleanupCallAndLog(current, overrideLabel = "Call declined")
                    _toastMessage.tryEmit("${current.peerName} declined the call.")
                }
            }

            PacketKind.CALL_END -> {
                val current = _activeCall.value ?: return
                if (current.callId == signal.callId) {
                    cleanupCallAndLog(current, overrideLabel = null)
                    _toastMessage.tryEmit("Call ended.")
                }
            }
        }
    }

    fun isChatPeerConnected(chat: ChatThreadEntity): Boolean =
        p2pEngine.isPeerCurrentlyConnected(chat.peerId, chat.deviceAddress)

    fun isChatPeerConnecting(chat: ChatThreadEntity): Boolean =
        p2pEngine.isPeerConnecting(chat.peerId, chat.deviceAddress)

    fun disconnectPeer() {
        if (_activeCall.value != null) {
            endCall()
        }
        p2pEngine.disconnect()
        _toastMessage.tryEmit("Disconnected.")
    }

    fun selectTab(tab: MainTab) {
        _currentTab.value = tab
        refreshEnvironment()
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
            p2pEngine.start(
                nodeId = nodeId,
                displayName = cleanName,
                publicKeyBase64 = crypto.getLocalPublicKeyBase64(),
            )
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
            p2pEngine.updateIdentity(cleanName, crypto.getLocalPublicKeyBase64())
            _toastMessage.tryEmit("Profile saved locally.")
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

    fun connectToChatPeer(chat: ChatThreadEntity) {
        refreshEnvironment()
        val gate = _environmentGate.value
        if (!gate.isReadyForDiscovery) {
            _toastMessage.tryEmit("Turn on ${gate.missingItems.joinToString(", ")} first.")
            return
        }
        RelayMeshService.start(getApplication())
        val realAddr = chat.deviceAddress.takeIf {
            it.isNotBlank() && it != RelayRepository.PLACEHOLDER_MAC
        }
        val matchingDiscovered = p2pState.value.discoveredPeers.firstOrNull { peer ->
            (realAddr != null && peer.deviceAddress.equals(realAddr, ignoreCase = true)) ||
                peer.deviceName.equals(chat.peerName, ignoreCase = true)
        }
        // Prefer freshly discovered live MAC (Android 10+ randomizes Wi-Fi Direct MACs per session!)
        val targetAddr = matchingDiscovered?.deviceAddress ?: realAddr.orEmpty()
        p2pEngine.reconnect(targetAddr, chat.peerName)
        _toastMessage.tryEmit("Sending pairing request to ${chat.peerName}…")
    }

    fun addAndConnectPeer(peer: DiscoveredPeer) {
        refreshEnvironment()
        RelayMeshService.start(getApplication())
        viewModelScope.launch {
            if (!peer.isConnected) {
                p2pEngine.connectToPeer(peer.deviceAddress, peer.deviceName)
            }
            val chatId = repository.openOrCreatePeerChat(
                peerId = "p2p_${peer.deviceAddress.replace(":", "")}",
                peerName = peer.deviceName,
                deviceAddress = peer.deviceAddress,
            )
            openChat(chatId)
        }
    }

    fun openPeerChat(peer: DiscoveredPeer) {
        viewModelScope.launch {
            val chatId = repository.openOrCreatePeerChat(
                peerId = "p2p_${peer.deviceAddress.replace(":", "")}",
                peerName = peer.deviceName,
                deviceAddress = peer.deviceAddress,
            )
            openChat(chatId)
        }
    }

    fun openChat(chatId: String) {
        _openChatId.value = chatId
        viewModelScope.launch {
            repository.clearUnread(chatId)
        }
    }

    fun closeChat() {
        sendLocalTypingImmediate(false)
        val current = _openChatId.value
        if (current != null) {
            _unlockedChatIds.value = _unlockedChatIds.value - current
        }
        _openChatId.value = null
    }

    fun onComposerTextChanged(text: String) {
        if (text.isBlank()) {
            localTypingIdleJob?.cancel()
            if (localTypingActive) sendLocalTypingImmediate(false)
            return
        }
        val now = System.currentTimeMillis()
        if (!localTypingActive || now - lastTypingSentMillis > 1_800L) {
            sendLocalTypingImmediate(true)
        }
        localTypingIdleJob?.cancel()
        localTypingIdleJob = viewModelScope.launch {
            delay(2_800L)
            if (localTypingActive) sendLocalTypingImmediate(false)
        }
    }

    private fun sendLocalTypingImmediate(isTyping: Boolean) {
        localTypingActive = isTyping
        lastTypingSentMillis = System.currentTimeMillis()
        p2pEngine.sendTyping(isTyping)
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
        viewModelScope.launch { repository.setChatTheme(chatId, themeId) }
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
        localTypingIdleJob?.cancel()
        if (localTypingActive) sendLocalTypingImmediate(false)
        val chatId = _openChatId.value ?: return
        val p = profile.value ?: return
        viewModelScope.launch {
            val sent = repository.sendTextMessage(
                chatId = chatId,
                text = text,
                senderId = p.nodeId.ifBlank { "node-local" },
                senderName = p.displayName.ifBlank { "OF Chat User" },
            )
            if (!sent) {
                _toastMessage.tryEmit("Not connected — tap Connect above to send.")
            }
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
            val sent = repository.sendMediaMessage(
                chatId = chatId,
                senderId = p.nodeId.ifBlank { "node-local" },
                senderName = p.displayName.ifBlank { "OF Chat User" },
                type = MessageType.IMAGE,
                label = copied.displayName,
                uri = copied.internalUri,
                displayName = copied.displayName,
                sizeBytes = copied.sizeBytes,
            )
            if (!sent) _toastMessage.tryEmit("Not connected — tap Connect above to send.")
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
            val sent = repository.sendMediaMessage(
                chatId = chatId,
                senderId = p.nodeId.ifBlank { "node-local" },
                senderName = p.displayName.ifBlank { "OF Chat User" },
                type = MessageType.FILE,
                label = copied.displayName,
                uri = copied.internalUri,
                displayName = copied.displayName,
                sizeBytes = copied.sizeBytes,
            )
            if (!sent) _toastMessage.tryEmit("Not connected — tap Connect above to send.")
        }
    }

    fun sendVoiceNote(uri: String, displayName: String, durationSec: Int) {
        val chatId = _openChatId.value ?: return
        val p = profile.value ?: return
        viewModelScope.launch {
            val sent = repository.sendMediaMessage(
                chatId = chatId,
                senderId = p.nodeId.ifBlank { "node-local" },
                senderName = p.displayName.ifBlank { "OF Chat User" },
                type = MessageType.VOICE,
                label = "Voice note",
                uri = uri,
                displayName = displayName,
                sizeBytes = 0L,
                audioDurationSec = durationSec,
            )
            if (!sent) _toastMessage.tryEmit("Not connected — tap Connect above to send.")
        }
    }

    fun startCall(chat: ChatThreadEntity, isVideo: Boolean) {
        if (!isChatPeerConnected(chat)) {
            _toastMessage.tryEmit("Disconnected — tap Reconnect first.")
            return
        }
        val p = profile.value ?: return
        val callId = "call_${UUID.randomUUID().toString().take(10)}"
        p2pEngine.setCallActive(true)
        _activeCall.value = ActiveCallSession(
            callId = callId,
            chatId = chat.chatId,
            peerId = chat.peerId,
            peerName = chat.peerName,
            isVideo = isVideo,
            linkType = LinkType.DIRECT,
            hopCount = 1,
            phase = CallPhase.OUTGOING_RINGING,
        )
        viewModelScope.launch {
            val sent = repository.sendCallSignal(
                kind = PacketKind.CALL_INVITE,
                callId = callId,
                senderId = p.nodeId,
                senderName = p.displayName.ifBlank { "OF Chat User" },
                recipientPeerId = chat.peerId,
                isVideo = isVideo,
            )
            if (!sent) {
                val cur = _activeCall.value
                if (cur?.callId == callId) {
                    cleanupCallAndLog(cur, overrideLabel = "Call failed — disconnected")
                }
                _toastMessage.tryEmit("Disconnected — tap Reconnect first.")
            }
        }
    }

    fun acceptIncomingCall() {
        val call = _activeCall.value ?: return
        if (call.phase != CallPhase.INCOMING_RINGING) return
        val p = profile.value ?: return
        _activeCall.value = call.copy(
            phase = CallPhase.CONNECTED,
            connectedAtMillis = System.currentTimeMillis(),
        )
        viewModelScope.launch {
            repository.sendCallSignal(
                kind = PacketKind.CALL_ACCEPT,
                callId = call.callId,
                senderId = p.nodeId,
                senderName = p.displayName.ifBlank { "OF Chat User" },
                recipientPeerId = call.peerId,
                isVideo = call.isVideo,
            )
            val host = p2pEngine.resolvePeerHost(call.peerId)
            if (!host.isNullOrBlank()) {
                mediaEngine.startCallMedia(
                    peerHost = host,
                    enableVideo = call.isVideo,
                    localBindIp = p2pEngine.getLocalP2pIp(),
                    context = getApplication(),
                )
            }
        }
    }

    fun declineIncomingCall() {
        val call = _activeCall.value ?: return
        val p = profile.value ?: return
        viewModelScope.launch {
            repository.sendCallSignal(
                kind = PacketKind.CALL_REJECT,
                callId = call.callId,
                senderId = p.nodeId,
                senderName = p.displayName.ifBlank { "OF Chat User" },
                recipientPeerId = call.peerId,
                isVideo = call.isVideo,
            )
        }
        cleanupCallAndLog(call, overrideLabel = "Declined call")
    }

    fun endCall() {
        val call = _activeCall.value ?: return
        val p = profile.value ?: return
        viewModelScope.launch {
            repository.sendCallSignal(
                kind = PacketKind.CALL_END,
                callId = call.callId,
                senderId = p.nodeId,
                senderName = p.displayName.ifBlank { "OF Chat User" },
                recipientPeerId = call.peerId,
                isVideo = call.isVideo,
            )
        }
        cleanupCallAndLog(call, overrideLabel = null)
    }

    private fun cleanupCallAndLog(call: ActiveCallSession, overrideLabel: String?) {
        mediaEngine.stopAll()
        p2pEngine.setCallActive(false)
        _activeCall.value = null
        val durationSec = if (call.connectedAtMillis > 0L) {
            ((System.currentTimeMillis() - call.connectedAtMillis) / 1000L).toInt().coerceAtLeast(1)
        } else {
            0
        }
        val senderId = profile.value?.nodeId.orEmpty().ifBlank { "node-local" }
        viewModelScope.launch {
            repository.logCallEvent(call.chatId, senderId, call.isVideo, durationSec, overrideLabel)
        }
    }

    fun setCallMuted(muted: Boolean) = mediaEngine.setMuted(muted)
    fun setCallSpeaker(enabled: Boolean) = mediaEngine.setSpeakerEnabled(enabled)
    fun sendLocalVideoFrame(image: ImageProxy, mirrorFrontCamera: Boolean) =
        mediaEngine.sendCameraFrame(image, mirrorFrontCamera)

    fun deleteChat(chatId: String) {
        viewModelScope.launch {
            repository.deleteChat(chatId)
            if (_openChatId.value == chatId) _openChatId.value = null
            _toastMessage.tryEmit("Conversation deleted locally.")
        }
    }

    fun deleteMessage(messageId: String) {
        viewModelScope.launch { repository.deleteMessage(messageId) }
    }

    fun exportBackup(uri: Uri) {
        val currentProfile = profile.value ?: return
        viewModelScope.launch {
            repository.exportBackup(uri, currentProfile)
                .onSuccess { count -> _toastMessage.tryEmit("Backup saved ($count messages exported).") }
                .onFailure { err -> _toastMessage.tryEmit("Backup failed: ${err.message ?: "unknown error"}") }
        }
    }

    fun importBackup(uri: Uri) {
        viewModelScope.launch {
            repository.importBackup(uri)
                .onSuccess { msg -> _toastMessage.tryEmit(msg) }
                .onFailure { err -> _toastMessage.tryEmit("Restore failed: ${err.message ?: "invalid file"}") }
        }
    }

    fun getLocalFingerprint(): String =
        crypto.computeSafetyNumber(crypto.getLocalPublicKeyBase64())

    fun showMessage(msg: String) {
        _toastMessage.tryEmit(msg)
    }

    override fun onCleared() {
        // Keep P2P engine alive in background via RelayMeshService
        super.onCleared()
    }
}
