package com.example.ui

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.camera.core.ImageProxy
import androidx.compose.runtime.Immutable
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.crypto.E2eeCryptoManager
import com.example.data.AppThemeMode
import com.example.data.ChatPrefsStore
import com.example.data.ConnectionRequestItem
import com.example.data.ConnectionRequestStore
import com.example.data.MessageMeta
import com.example.data.MessageMetaStore
import com.example.data.RelayRepository
import com.example.data.RequestStatus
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
import com.example.p2p.TransferProgress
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

enum class MainTab { CHATS, REQUESTS, SETTINGS }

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
    val requestStore: ConnectionRequestStore = RelayEngineHolder.getRequestStore(application)
    private val metaStore: MessageMetaStore = RelayEngineHolder.getMessageMetaStore(application)
    private val chatPrefs: ChatPrefsStore = RelayEngineHolder.getChatPrefsStore(application)

    val profile: StateFlow<LocalProfile?> = repository.profileFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val chats: StateFlow<List<ChatThreadEntity>> = repository.chatsFlow
        .map { list -> list.filter { it.chatId != RelayRepository.LEGACY_SELF_CHAT_ID } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val connectionRequests: StateFlow<List<ConnectionRequestItem>> = requestStore.requests

    val pendingRequestCount: StateFlow<Int> = requestStore.requests
        .map { list -> list.count { it.status == RequestStatus.PENDING_INCOMING } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, 0)

    val p2pState: StateFlow<P2pEngineState> = p2pEngine.state
    val remoteVideoFrame: StateFlow<Bitmap?> = mediaEngine.remoteVideoFrame
    val transferProgress: StateFlow<Map<String, TransferProgress>> = RelayEngineHolder.transferProgress
    val messageMeta: StateFlow<Map<String, MessageMeta>> = metaStore.metaFlow
    val blockedPeerKeys: StateFlow<Set<String>> = chatPrefs.blockedFlow
    val chatWallpapers: StateFlow<Map<String, String>> = chatPrefs.wallpapersFlow
    val wallpaperBlurs: StateFlow<Map<String, Float>> = chatPrefs.wallpaperBlurFlow
    val quickLikeEmojis: StateFlow<Map<String, String>> = chatPrefs.quickEmojisFlow
    val themeMode: StateFlow<AppThemeMode> = chatPrefs.themeModeFlow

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

    private val _peerActivities = MutableStateFlow<Map<String, String>>(emptyMap())
    val peerActivities: StateFlow<Map<String, String>> = _peerActivities.asStateFlow()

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
            val avatarB64 = withContext(Dispatchers.IO) {
                MediaHelper.encodeAvatarThumbnailBase64(p.avatarUri)
            }
            p2pEngine.start(
                nodeId = nodeId,
                displayName = p.displayName.ifBlank { "OF Chat User" },
                publicKeyBase64 = crypto.getLocalPublicKeyBase64(),
                bio = p.bio,
                avatarBase64 = avatarB64,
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

        // Listen for live peer typing & voice recording status with safety timeout
        viewModelScope.launch {
            p2pEngine.incomingActivity.collect { (senderId, isActive, activityType) ->
                typingTimeoutJobs.remove(senderId)?.cancel()
                if (isActive) {
                    val normalized = if (activityType.equals("RECORDING", ignoreCase = true)) "RECORDING" else "TYPING"
                    _peerActivities.value = _peerActivities.value + (senderId to normalized)
                    if (normalized == "TYPING") {
                        _typingPeerIds.value = _typingPeerIds.value + senderId
                    } else {
                        _typingPeerIds.value = _typingPeerIds.value - senderId
                    }
                    val timeoutMs = if (normalized == "RECORDING") 10_000L else 4_000L
                    typingTimeoutJobs[senderId] = viewModelScope.launch {
                        delay(timeoutMs)
                        _peerActivities.value = _peerActivities.value - senderId
                        _typingPeerIds.value = _typingPeerIds.value - senderId
                    }
                } else {
                    _peerActivities.value = _peerActivities.value - senderId
                    _typingPeerIds.value = _typingPeerIds.value - senderId
                }
            }
        }

        // Clear typing/recording indicators immediately when a real message arrives or all connections drop
        viewModelScope.launch {
            p2pEngine.incomingPackets.collect { packet ->
                typingTimeoutJobs.remove(packet.senderId)?.cancel()
                _peerActivities.value = _peerActivities.value - packet.senderId
                _typingPeerIds.value = _typingPeerIds.value - packet.senderId
            }
        }
        viewModelScope.launch {
            p2pEngine.incomingFileSignals.collect { packet ->
                if (packet.kind == PacketKind.FILE_COMPLETE && packet.messageType == MessageType.VOICE) {
                    typingTimeoutJobs.remove(packet.senderId)?.cancel()
                    _peerActivities.value = _peerActivities.value - packet.senderId
                    _typingPeerIds.value = _typingPeerIds.value - packet.senderId
                }
            }
        }
        viewModelScope.launch {
            p2pEngine.state.collect { st ->
                if (!st.isConnected && st.connectedPeerTransports.isEmpty() &&
                    (_typingPeerIds.value.isNotEmpty() || _peerActivities.value.isNotEmpty())
                ) {
                    typingTimeoutJobs.values.forEach { it.cancel() }
                    typingTimeoutJobs.clear()
                    _typingPeerIds.value = emptySet()
                    _peerActivities.value = emptyMap()
                }
            }
        }

        // Automatically clear unread & send SEEN read receipts whenever incoming messages arrive in an open chat
        viewModelScope.launch {
            openChatMessages.collect { msgs ->
                val openId = _openChatId.value ?: return@collect
                if (RelayEngineHolder.isAppInForeground && RelayEngineHolder.activeOpenChatId == openId) {
                    val hasIncoming = msgs.any { !it.isOutgoing }
                    if (hasIncoming) {
                        repository.markChatReadAndNotifyPeer(openId)
                    } else {
                        repository.clearUnread(openId)
                    }
                    RelayMeshService.cancelMessageNotification(getApplication(), openId)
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

        // Open Requests tab requested by tapping a connection request notification
        viewModelScope.launch {
            RelayEngineHolder.openRequestsTabFromNotification.collect { shouldOpen ->
                if (shouldOpen) {
                    RelayEngineHolder.openRequestsTabFromNotification.value = false
                    closeChat()
                    _currentTab.value = MainTab.REQUESTS
                }
            }
        }

        // Surface in-app toast feedback for live Accepted / Rejected updates
        viewModelScope.launch {
            p2pEngine.incomingConnectionSignals.collect { signal ->
                val name = signal.senderName.ifBlank { "OF Chat Peer" }
                when (signal.kind) {
                    PacketKind.CONNECT_REQUEST ->
                        _toastMessage.tryEmit("Connection request from $name")
                    PacketKind.CONNECT_ACCEPT ->
                        _toastMessage.tryEmit("Accepted! You can now chat with $name.")
                    PacketKind.CONNECT_REJECT ->
                        _toastMessage.tryEmit("$name rejected your connection request.")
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
                                localBindIp = p2pEngine.getLocalIpForPeer(packet.senderId),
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
                if (chatPrefs.isBlocked(signal.senderId, signal.senderDeviceAddress)) {
                    return
                }
                if (!requestStore.isAccepted(signal.senderId, signal.senderDeviceAddress)) {
                    return
                }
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
                            localBindIp = p2pEngine.getLocalIpForPeer(signal.senderId),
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

    fun getChatApprovalStatus(chat: ChatThreadEntity): RequestStatus? =
        requestStore.getStatus(chat.peerId, chat.deviceAddress)

    fun isChatApproved(chat: ChatThreadEntity): Boolean =
        requestStore.isAccepted(chat.peerId, chat.deviceAddress)

    fun isChatBlocked(chat: ChatThreadEntity): Boolean =
        chatPrefs.isBlocked(chat.peerId, chat.deviceAddress)

    fun getChatTransport(chat: ChatThreadEntity): String? =
        p2pEngine.getPeerTransport(chat.peerId)

    fun cycleThemeMode() {
        val next = chatPrefs.cycleThemeMode()
        val label = when (next) {
            AppThemeMode.SYSTEM -> "Theme: System default"
            AppThemeMode.LIGHT -> "Theme: Light mode"
            AppThemeMode.DARK -> "Theme: Dark mode"
        }
        _toastMessage.tryEmit(label)
    }

    fun setChatWallpaperBlur(chatId: String, blurDp: Float) {
        chatPrefs.setWallpaperBlur(chatId, blurDp)
    }

    fun resumeServiceIfStopped() {
        if (!RelayEngineHolder.stoppedByUser) return
        RelayEngineHolder.stoppedByUser = false
        viewModelScope.launch {
            val nodeId = profileStore.ensureNodeId()
            val p = profileStore.profileFlow.first()
            val avatarB64 = withContext(Dispatchers.IO) {
                MediaHelper.encodeAvatarThumbnailBase64(p.avatarUri)
            }
            p2pEngine.start(
                nodeId = nodeId,
                displayName = p.displayName.ifBlank { "OF Chat User" },
                publicKeyBase64 = crypto.getLocalPublicKeyBase64(),
                bio = p.bio,
                avatarBase64 = avatarB64,
            )
            RelayMeshService.start(getApplication())
            refreshEnvironment()
        }
    }

    fun toggleBlockChat(chat: ChatThreadEntity) {
        val nowBlocked = chatPrefs.toggleBlock(chat.peerId, chat.deviceAddress)
        if (nowBlocked) {
            RelayEngineHolder.markPeerBlockedNow(chat.peerId, chat.deviceAddress)
            // End any active call with the blocked peer immediately
            if (_activeCall.value?.peerId == chat.peerId) {
                endCall()
            }
            // Sever Same Wi-Fi LAN session if active
            if (p2pEngine.getPeerTransport(chat.peerId) == "LAN") {
                p2pEngine.disconnectLanPeer(chat.peerId)
            }
            // Sever socket and delete the Wi-Fi Direct group from Android system settings
            if (p2pState.value.groupFormed || p2pState.value.isConnected || p2pState.value.isConnecting) {
                val p2pPeer = p2pState.value.connectedPeerNodeId
                val addrMatch = chat.deviceAddress.isNotBlank() &&
                    chat.deviceAddress.equals(p2pState.value.connectedDeviceAddress, ignoreCase = true)
                if (p2pPeer == chat.peerId || addrMatch || p2pPeer.isNullOrBlank()) {
                    p2pEngine.disconnect()
                }
            }
            _toastMessage.tryEmit("Blocked ${chat.peerName}. Connection closed.")
        } else {
            _toastMessage.tryEmit("Unblocked ${chat.peerName}.")
        }
    }

    fun setChatWallpaper(chatId: String, uri: Uri) {
        viewModelScope.launch {
            val copied = withContext(Dispatchers.IO) {
                MediaHelper.copyUriToInternal(
                    context = getApplication(),
                    sourceUri = uri,
                    subdir = "chat_wallpapers",
                    defaultExt = "jpg",
                )
            }
            if (copied != null) {
                chatPrefs.setWallpaper(chatId, copied.internalUri)
                _toastMessage.tryEmit("Chat wallpaper updated.")
            } else {
                _toastMessage.tryEmit("Could not load wallpaper image.")
            }
        }
    }

    fun clearChatWallpaper(chatId: String) {
        chatPrefs.setWallpaper(chatId, null)
        _toastMessage.tryEmit("Wallpaper removed.")
    }

    fun setQuickLikeEmoji(chatId: String, emoji: String) {
        chatPrefs.setQuickEmoji(chatId, emoji)
        _toastMessage.tryEmit("Quick button set to $emoji")
    }

    fun acceptConnectionRequest(item: ConnectionRequestItem) {
        val nm = getApplication<Application>().getSystemService(android.content.Context.NOTIFICATION_SERVICE)
            as? android.app.NotificationManager
        nm?.cancel(RelayMeshService.REQUEST_NOTIFICATION_BASE + (item.peerId.hashCode() and 0x0FFF))

        // Explicit Accept by the blocker unblocks the peer and unlocks chat
        chatPrefs.unblock(item.peerId, item.deviceAddress)
        requestStore.markAccepted(
            peerId = item.peerId,
            peerName = item.peerName,
            deviceAddress = item.deviceAddress,
            publicKeyBase64 = item.publicKeyBase64,
        )
        viewModelScope.launch {
            p2pEngine.sendConnectionSignalSuspend(PacketKind.CONNECT_ACCEPT, item.peerId)
            val chatId = repository.openOrCreatePeerChat(
                peerId = item.peerId,
                peerName = item.peerName,
                deviceAddress = item.deviceAddress,
                peerPubKey = item.publicKeyBase64,
                preferIncomingDisplayName = true,
            )
            _toastMessage.tryEmit("Accepted ${item.peerName}. Chat unlocked.")
            _currentTab.value = MainTab.CHATS
            openChat(chatId)
        }
    }

    fun rejectConnectionRequest(item: ConnectionRequestItem) {
        val nm = getApplication<Application>().getSystemService(android.content.Context.NOTIFICATION_SERVICE)
            as? android.app.NotificationManager
        nm?.cancel(RelayMeshService.REQUEST_NOTIFICATION_BASE + (item.peerId.hashCode() and 0x0FFF))

        requestStore.markRejected(
            peerId = item.peerId,
            peerName = item.peerName,
            deviceAddress = item.deviceAddress,
            publicKeyBase64 = item.publicKeyBase64,
        )
        viewModelScope.launch {
            p2pEngine.sendConnectionSignalSuspend(PacketKind.CONNECT_REJECT, item.peerId)
            _toastMessage.tryEmit("Rejected request from ${item.peerName}.")
        }
    }

    fun acceptChatRequest(chat: ChatThreadEntity) {
        val item = requestStore.findForPeer(chat.peerId, chat.deviceAddress)
            ?: ConnectionRequestItem(
                peerId = chat.peerId,
                peerName = chat.peerName,
                deviceAddress = chat.deviceAddress,
                publicKeyBase64 = chat.peerPublicKeyBase64,
                status = RequestStatus.PENDING_INCOMING,
            )
        acceptConnectionRequest(item)
    }

    fun rejectChatRequest(chat: ChatThreadEntity) {
        val item = requestStore.findForPeer(chat.peerId, chat.deviceAddress)
            ?: ConnectionRequestItem(
                peerId = chat.peerId,
                peerName = chat.peerName,
                deviceAddress = chat.deviceAddress,
                publicKeyBase64 = chat.peerPublicKeyBase64,
                status = RequestStatus.PENDING_INCOMING,
            )
        rejectConnectionRequest(item)
    }

    fun sendConnectionRequestForPeer(
        peerId: String,
        peerName: String,
        deviceAddress: String,
        publicKeyBase64: String = "",
    ) {
        refreshEnvironment()
        val gate = _environmentGate.value
        if (!gate.isReadyForDiscovery) {
            _toastMessage.tryEmit("Turn on ${gate.missingItems.joinToString(", ")} first.")
            return
        }
        RelayMeshService.start(getApplication())

        requestStore.upsertOutgoingRequest(
            peerId = peerId,
            peerName = peerName,
            deviceAddress = deviceAddress,
            publicKeyBase64 = publicKeyBase64,
        )

        if (p2pEngine.isPeerCurrentlyConnected(peerId, deviceAddress)) {
            viewModelScope.launch {
                val sent = p2pEngine.sendConnectionSignalSuspend(PacketKind.CONNECT_REQUEST, peerId)
                _toastMessage.tryEmit(
                    if (sent) "Connection request sent to $peerName." else "Not connected — tap Reconnect first.",
                )
            }
        } else {
            val realAddr = deviceAddress.takeIf { it.isNotBlank() && it != RelayRepository.PLACEHOLDER_MAC }
            val live = p2pState.value.discoveredPeers.firstOrNull { peer ->
                (realAddr != null && peer.deviceAddress.equals(realAddr, ignoreCase = true)) ||
                    peer.deviceName.equals(peerName, ignoreCase = true)
            }
            p2pEngine.reconnect(live?.deviceAddress ?: realAddr.orEmpty(), peerName)
            _toastMessage.tryEmit("Sending connection request to $peerName…")
        }
    }

    fun openChatForRequest(item: ConnectionRequestItem) {
        viewModelScope.launch {
            val chatId = repository.openOrCreatePeerChat(
                peerId = item.peerId,
                peerName = item.peerName,
                deviceAddress = item.deviceAddress,
                peerPubKey = item.publicKeyBase64,
                preferIncomingDisplayName = true,
            )
            _currentTab.value = MainTab.CHATS
            openChat(chatId)
        }
    }

    fun removeRequest(peerId: String) {
        requestStore.remove(peerId)
    }

    fun disconnectPeer(peerId: String? = null) {
        if (_activeCall.value != null) {
            endCall()
        }
        if (!peerId.isNullOrBlank() && p2pEngine.getPeerTransport(peerId) == "LAN") {
            p2pEngine.disconnectLanPeer(peerId)
            _toastMessage.tryEmit("Same Wi-Fi connection closed.")
            return
        }
        if (peerId.isNullOrBlank()) {
            p2pState.value.connectedPeerTransports.forEach { (pid, t) ->
                if (t == "LAN") p2pEngine.disconnectLanPeer(pid)
            }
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
                withContext(Dispatchers.IO) {
                    MediaHelper.copyUriToInternal(getApplication(), uri, "avatars", "jpg")?.internalUri
                }
            }
            val avatarB64 = withContext(Dispatchers.IO) {
                MediaHelper.encodeAvatarThumbnailBase64(savedAvatar)
            }
            profileStore.saveProfile(cleanName, bio.trim(), savedAvatar)
            val nodeId = profileStore.ensureNodeId()
            p2pEngine.start(
                nodeId = nodeId,
                displayName = cleanName,
                publicKeyBase64 = crypto.getLocalPublicKeyBase64(),
                bio = bio.trim(),
                avatarBase64 = avatarB64,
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
                pickedAvatarUri != null -> withContext(Dispatchers.IO) {
                    MediaHelper.copyUriToInternal(getApplication(), pickedAvatarUri, "avatars", "jpg")?.internalUri
                }
                keepExistingAvatar -> profile.value?.avatarUri
                else -> null
            }
            val avatarB64 = withContext(Dispatchers.IO) {
                MediaHelper.encodeAvatarThumbnailBase64(finalAvatar)
            }
            profileStore.saveProfile(cleanName, bio.trim(), finalAvatar)
            p2pEngine.updateIdentity(
                displayName = cleanName,
                publicKeyBase64 = crypto.getLocalPublicKeyBase64(),
                bio = bio.trim(),
                avatarBase64 = avatarB64,
            )
            _toastMessage.tryEmit("Profile updated.")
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
        RelayMeshService.start(getApplication())
        // Prefer Same Wi-Fi router link if peer is currently reachable on the same Wi-Fi network
        val matchingLan = p2pState.value.lanPeers.firstOrNull { peer ->
            (chat.peerId.isNotBlank() && peer.nodeId == chat.peerId) ||
                peer.deviceName.equals(chat.peerName, ignoreCase = true)
        }
        if (matchingLan != null) {
            p2pEngine.connectToLanPeer(matchingLan)
            _toastMessage.tryEmit("Connecting to ${chat.peerName} via Same Wi-Fi…")
            return
        }
        val gate = _environmentGate.value
        if (!gate.isReadyForDiscovery) {
            _toastMessage.tryEmit("Turn on ${gate.missingItems.joinToString(", ")} first.")
            return
        }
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
        if (peer.isLan) {
            val targetPeerId = peer.nodeId.ifBlank { "lan_${peer.lanHost}" }
            requestStore.upsertOutgoingRequest(
                peerId = targetPeerId,
                peerName = peer.deviceName,
                deviceAddress = "",
                publicKeyBase64 = peer.publicKeyBase64,
            )
            p2pEngine.connectToLanPeer(peer)
            viewModelScope.launch {
                val chatId = repository.openOrCreatePeerChat(
                    peerId = targetPeerId,
                    peerName = peer.deviceName,
                    deviceAddress = "",
                    peerPubKey = peer.publicKeyBase64,
                    preferIncomingDisplayName = true,
                )
                openChat(chatId)
                _toastMessage.tryEmit("Sending Same Wi-Fi request to ${peer.deviceName}…")
            }
            return
        }
        val tempPeerId = "p2p_${peer.deviceAddress.replace(":", "")}"
        viewModelScope.launch {
            if (!peer.isConnected) {
                p2pEngine.connectToPeer(peer.deviceAddress, peer.deviceName)
            }
            val chatId = repository.openOrCreatePeerChat(
                peerId = tempPeerId,
                peerName = peer.deviceName,
                deviceAddress = peer.deviceAddress,
            )
            openChat(chatId)
            _toastMessage.tryEmit("Allow the system Wi-Fi Direct popup to connect.")
        }
    }

    fun openPeerChat(peer: DiscoveredPeer) {
        viewModelScope.launch {
            val pid = if (peer.isLan && peer.nodeId.isNotBlank()) peer.nodeId else "p2p_${peer.deviceAddress.replace(":", "")}"
            val addr = if (peer.isLan) "" else peer.deviceAddress
            val chatId = repository.openOrCreatePeerChat(
                peerId = pid,
                peerName = peer.deviceName,
                deviceAddress = addr,
                peerPubKey = peer.publicKeyBase64,
            )
            openChat(chatId)
        }
    }

    fun openChat(chatId: String) {
        _openChatId.value = chatId
        RelayEngineHolder.activeOpenChatId = chatId
        viewModelScope.launch {
            repository.markChatReadAndNotifyPeer(chatId)
        }
    }

    fun closeChat() {
        sendLocalTypingImmediate(false)
        val current = _openChatId.value
        if (current != null) {
            _unlockedChatIds.value = _unlockedChatIds.value - current
        }
        _openChatId.value = null
        RelayEngineHolder.activeOpenChatId = null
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
        p2pEngine.sendTyping(isTyping, "TYPING", openChat.value?.peerId ?: "DIRECT")
    }

    fun setLocalRecording(isRecording: Boolean) {
        localTypingIdleJob?.cancel()
        localTypingActive = false
        p2pEngine.sendTyping(isRecording, "RECORDING", openChat.value?.peerId ?: "DIRECT")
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

    private fun requireChatApprovedOrToast(): Boolean {
        val chat = openChat.value ?: return false
        val status = getChatApprovalStatus(chat)
        if (status == RequestStatus.ACCEPTED) return true
        val msg = when (status) {
            RequestStatus.REJECTED -> "Request was rejected. Send a new request to chat."
            RequestStatus.PENDING_INCOMING -> "Accept the connection request first to send messages."
            else -> "Waiting for ${chat.peerName} to accept your request."
        }
        _toastMessage.tryEmit(msg)
        return false
    }

    private fun buildReplyMeta(replyTo: MessageEntity?): Triple<String, String, String> {
        if (replyTo == null) return Triple("", "", "")
        val senderName = if (replyTo.isOutgoing) {
            "You"
        } else {
            openChat.value?.peerName?.ifBlank { "Peer" } ?: "Peer"
        }
        val preview = when (replyTo.type) {
            MessageType.IMAGE -> "Photo"
            MessageType.VIDEO -> "Video"
            MessageType.VOICE -> "Voice note"
            MessageType.FILE -> replyTo.mediaName ?: "File"
            else -> replyTo.textContent.take(90)
        }
        return Triple(replyTo.messageId, senderName, preview)
    }

    fun sendText(text: String, replyTo: MessageEntity? = null) {
        if (!requireChatApprovedOrToast()) return
        localTypingIdleJob?.cancel()
        if (localTypingActive) sendLocalTypingImmediate(false)
        val chat = openChat.value ?: return
        val chatId = chat.chatId
        val p = profile.value ?: return
        val (replyId, replySender, replyPreview) = buildReplyMeta(replyTo)
        val connected = isChatPeerConnected(chat)
        viewModelScope.launch {
            val ok = repository.sendTextMessage(
                chatId = chatId,
                text = text,
                senderId = p.nodeId.ifBlank { "node-local" },
                senderName = p.displayName.ifBlank { "OF Chat User" },
                replyToMessageId = replyId,
                replyToSenderName = replySender,
                replyToPreview = replyPreview,
            )
            if (!connected && ok) {
                _toastMessage.tryEmit("Queued — will send automatically when connected.")
            } else if (!ok) {
                _toastMessage.tryEmit("Queued — waiting for connection.")
            }
        }
    }

    fun sendPickedMediaBatch(uris: List<Uri>, replyTo: MessageEntity? = null) {
        if (uris.isEmpty()) return
        if (!requireChatApprovedOrToast()) return
        val chat = openChat.value ?: return
        val chatId = chat.chatId
        val p = profile.value ?: return
        val (replyId, replySender, replyPreview) = buildReplyMeta(replyTo)
        val connected = isChatPeerConnected(chat)

        viewModelScope.launch {
            val copiedItems = withContext(Dispatchers.IO) {
                uris.mapNotNull { uri ->
                    val isVideo = MediaHelper.isVideoUri(getApplication(), uri)
                    val copied = if (isVideo) {
                        MediaHelper.copyUriToInternal(getApplication(), uri, "chat_videos", "mp4")
                    } else {
                        MediaHelper.copyUriToInternal(getApplication(), uri, "chat_images", "jpg")
                    }
                    copied?.let { Pair(if (isVideo) MessageType.VIDEO else MessageType.IMAGE, it) }
                }
            }
            if (copiedItems.isEmpty()) {
                _toastMessage.tryEmit("Could not attach selected media.")
                return@launch
            }

            val imageCount = copiedItems.count { it.first == MessageType.IMAGE }
            val albumId = if (imageCount >= 2) "alb_${UUID.randomUUID().toString().take(8)}" else ""
            var imgIdx = 0

            copiedItems.forEach { (type, copied) ->
                val isAlbumImg = type == MessageType.IMAGE && albumId.isNotEmpty()
                val curIdx = if (isAlbumImg) imgIdx++ else 0
                repository.sendMediaMessage(
                    chatId = chatId,
                    senderId = p.nodeId.ifBlank { "node-local" },
                    senderName = p.displayName.ifBlank { "OF Chat User" },
                    type = type,
                    label = copied.displayName,
                    uri = copied.internalUri,
                    displayName = copied.displayName,
                    sizeBytes = copied.sizeBytes,
                    replyToMessageId = if (curIdx == 0) replyId else "",
                    replyToSenderName = if (curIdx == 0) replySender else "",
                    replyToPreview = if (curIdx == 0) replyPreview else "",
                    albumId = if (isAlbumImg) albumId else "",
                    albumIndex = curIdx,
                    albumTotal = if (isAlbumImg) imageCount else 0,
                )
            }
            if (!connected) {
                _toastMessage.tryEmit("Queued ${copiedItems.size} item(s) — will send when connected.")
            }
        }
    }

    fun sendPickedFilesBatch(uris: List<Uri>, replyTo: MessageEntity? = null) {
        if (uris.isEmpty()) return
        if (!requireChatApprovedOrToast()) return
        val chat = openChat.value ?: return
        val chatId = chat.chatId
        val p = profile.value ?: return
        val (replyId, replySender, replyPreview) = buildReplyMeta(replyTo)
        val connected = isChatPeerConnected(chat)

        viewModelScope.launch {
            val copiedList = withContext(Dispatchers.IO) {
                uris.mapNotNull { uri ->
                    MediaHelper.copyUriToInternal(getApplication(), uri, "chat_files", "bin")
                }
            }
            if (copiedList.isEmpty()) {
                _toastMessage.tryEmit("Could not attach selected file(s).")
                return@launch
            }
            copiedList.forEachIndexed { idx, copied ->
                repository.sendMediaMessage(
                    chatId = chatId,
                    senderId = p.nodeId.ifBlank { "node-local" },
                    senderName = p.displayName.ifBlank { "OF Chat User" },
                    type = MessageType.FILE,
                    label = copied.displayName,
                    uri = copied.internalUri,
                    displayName = copied.displayName,
                    sizeBytes = copied.sizeBytes,
                    replyToMessageId = if (idx == 0) replyId else "",
                    replyToSenderName = if (idx == 0) replySender else "",
                    replyToPreview = if (idx == 0) replyPreview else "",
                )
            }
            if (!connected) {
                _toastMessage.tryEmit("Queued ${copiedList.size} file(s) — will send when connected.")
            }
        }
    }

    fun sendPickedImage(uri: Uri) = sendPickedMediaBatch(listOf(uri))

    fun sendPickedFile(uri: Uri) = sendPickedFilesBatch(listOf(uri))

    fun sendVoiceNote(uri: String, displayName: String, durationSec: Int, replyTo: MessageEntity? = null) {
        if (!requireChatApprovedOrToast()) return
        val chat = openChat.value ?: return
        val chatId = chat.chatId
        val p = profile.value ?: return
        val (replyId, replySender, replyPreview) = buildReplyMeta(replyTo)
        val connected = isChatPeerConnected(chat)
        viewModelScope.launch {
            repository.sendMediaMessage(
                chatId = chatId,
                senderId = p.nodeId.ifBlank { "node-local" },
                senderName = p.displayName.ifBlank { "OF Chat User" },
                type = MessageType.VOICE,
                label = "Voice note",
                uri = uri,
                displayName = displayName,
                sizeBytes = 0L,
                audioDurationSec = durationSec,
                replyToMessageId = replyId,
                replyToSenderName = replySender,
                replyToPreview = replyPreview,
            )
            if (!connected) {
                _toastMessage.tryEmit("Voice note queued — will send when connected.")
            }
        }
    }

    fun toggleReaction(chatId: String, messageId: String, emoji: String) {
        val p = profile.value ?: return
        val localId = p.nodeId.ifBlank { "node-local" }
        val existing = metaStore.getMeta(messageId)?.reactions?.get(localId).orEmpty()
        val nextEmoji = if (existing == emoji) "" else emoji
        viewModelScope.launch {
            repository.sendReaction(chatId = chatId, messageId = messageId, emoji = nextEmoji, senderId = localId)
        }
    }

    fun forwardMessage(targetChatId: String, message: MessageEntity) {
        val targetChat = chats.value.firstOrNull { it.chatId == targetChatId } ?: return
        if (!isChatApproved(targetChat)) {
            _toastMessage.tryEmit("Accept connection with ${targetChat.peerName} first.")
            return
        }
        val p = profile.value ?: return
        val localId = p.nodeId.ifBlank { "node-local" }
        val localName = p.displayName.ifBlank { "OF Chat User" }
        val connected = isChatPeerConnected(targetChat)
        viewModelScope.launch {
            when (message.type) {
                MessageType.TEXT -> {
                    repository.sendTextMessage(
                        chatId = targetChatId,
                        text = message.textContent,
                        senderId = localId,
                        senderName = localName,
                    )
                }

                MessageType.IMAGE, MessageType.VIDEO, MessageType.FILE, MessageType.VOICE -> {
                    val uri = message.mediaUri ?: return@launch
                    repository.sendMediaMessage(
                        chatId = targetChatId,
                        senderId = localId,
                        senderName = localName,
                        type = message.type,
                        label = message.textContent,
                        uri = uri,
                        displayName = message.mediaName ?: "attachment",
                        sizeBytes = message.mediaSizeBytes,
                        audioDurationSec = message.audioDurationSec,
                    )
                }
            }
            _toastMessage.tryEmit(
                if (connected) "Forwarded to ${targetChat.peerName}."
                else "Queued forward to ${targetChat.peerName}.",
            )
        }
    }

    fun startCall(chat: ChatThreadEntity, isVideo: Boolean) {
        if (isChatBlocked(chat)) {
            _toastMessage.tryEmit("Unblock ${chat.peerName} first to start a call.")
            return
        }
        if (!isChatApproved(chat)) {
            val status = getChatApprovalStatus(chat)
            _toastMessage.tryEmit(
                if (status == RequestStatus.REJECTED) "Request was rejected. Cannot call."
                else "Accept the connection request first to call.",
            )
            return
        }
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
                    localBindIp = p2pEngine.getLocalIpForPeer(call.peerId),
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
        RelayEngineHolder.activeIncomingCallId = null
        RelayMeshService.stopCallRingtoneAndDismissNotification(getApplication())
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
