package com.example.p2p

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.net.wifi.WpsInfo
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pDevice
import android.net.wifi.p2p.WifiP2pGroup
import android.net.wifi.p2p.WifiP2pInfo
import android.net.wifi.p2p.WifiP2pManager
import android.os.Build
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.Collections
import java.util.LinkedHashMap
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

@Immutable
data class DiscoveredPeer(
    val deviceAddress: String,
    val deviceName: String,
    val statusLabel: String,
    val isConnected: Boolean,
    val isLan: Boolean = false,
    val nodeId: String = "",
    val lanHost: String = "",
    val lanPort: Int = 0,
    val publicKeyBase64: String = "",
)

@Immutable
data class PeerHandshake(
    val nodeId: String,
    val displayName: String,
    val publicKeyBase64: String,
    val deviceAddress: String,
    val remoteIp: String,
    val bio: String = "",
    val avatarBase64: String = "",
    val transport: String = "DIRECT",
)

@Immutable
data class P2pEngineState(
    val isP2pEnabled: Boolean = false,
    val isDiscovering: Boolean = false,
    val continuousScanActive: Boolean = false,
    val isConnecting: Boolean = false,
    val groupFormed: Boolean = false,
    val isConnected: Boolean = false,
    val isGroupOwner: Boolean = false,
    val groupOwnerAddress: String? = null,
    val connectedPeerSummary: String? = null,
    val connectedPeerNodeId: String? = null,
    val connectedPeerName: String? = null,
    val connectedDeviceAddress: String? = null,
    val statusMessage: String = "Tap the radar button to scan nearby phones.",
    val fallbackWarning: String? = null,
    val lastDisconnectReason: String? = null,
    val discoveredPeers: List<DiscoveredPeer> = emptyList(),
    val lanPeers: List<DiscoveredPeer> = emptyList(),
    val connectedPeerTransports: Map<String, String> = emptyMap(),
    val socketServerActive: Boolean = false,
)

/**
 * Direct 1-to-1 Wi-Fi Direct P2P engine for OF Chat.
 *
 * Uses a single persistent, full-duplex TCP session bound to the Android Wi-Fi Direct (p2p)
 * network/interface so messages and call signals flow reliably in BOTH directions even when
 * mobile data or a home Wi-Fi router is active. Live PING/PONG heartbeats detect real
 * disconnects in seconds so the UI never displays a stale "Connected" state.
 */
class WifiDirectRelayEngine(private val context: Context) {

    private val appContext = context.applicationContext
    private var scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val manager: WifiP2pManager? =
        appContext.getSystemService(Context.WIFI_P2P_SERVICE) as? WifiP2pManager
    private val connectivityManager: ConnectivityManager? =
        appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    private var channel: WifiP2pManager.Channel? = null

    private val _state = MutableStateFlow(P2pEngineState())
    val state: StateFlow<P2pEngineState> = _state.asStateFlow()

    private val _incomingPackets = MutableSharedFlow<RelayPacket>(extraBufferCapacity = 64)
    val incomingPackets: SharedFlow<RelayPacket> = _incomingPackets.asSharedFlow()

    private val _incomingCallSignals = MutableSharedFlow<RelayPacket>(extraBufferCapacity = 32)
    val incomingCallSignals: SharedFlow<RelayPacket> = _incomingCallSignals.asSharedFlow()

    private val _incomingConnectionSignals = MutableSharedFlow<RelayPacket>(extraBufferCapacity = 32)
    val incomingConnectionSignals: SharedFlow<RelayPacket> = _incomingConnectionSignals.asSharedFlow()

    private val _incomingFileSignals = MutableSharedFlow<RelayPacket>(
        extraBufferCapacity = 128,
        onBufferOverflow = BufferOverflow.SUSPEND,
    )
    val incomingFileSignals: SharedFlow<RelayPacket> = _incomingFileSignals.asSharedFlow()

    private val _peerHandshakes = MutableSharedFlow<PeerHandshake>(extraBufferCapacity = 16)
    val peerHandshakes: SharedFlow<PeerHandshake> = _peerHandshakes.asSharedFlow()

    private val _deliveredAcks = MutableSharedFlow<String>(extraBufferCapacity = 64)
    val deliveredAcks: SharedFlow<String> = _deliveredAcks.asSharedFlow()

    private val _incomingReadReceipts = MutableSharedFlow<Pair<String, Long>>(extraBufferCapacity = 32)
    val incomingReadReceipts: SharedFlow<Pair<String, Long>> = _incomingReadReceipts.asSharedFlow()

    private val _incomingTyping = MutableSharedFlow<Pair<String, Boolean>>(extraBufferCapacity = 16)
    val incomingTyping: SharedFlow<Pair<String, Boolean>> = _incomingTyping.asSharedFlow()

    private val _incomingActivity = MutableSharedFlow<Triple<String, Boolean, String>>(extraBufferCapacity = 16)
    val incomingActivity: SharedFlow<Triple<String, Boolean, String>> = _incomingActivity.asSharedFlow()

    private val _incomingReactions = MutableSharedFlow<RelayPacket>(extraBufferCapacity = 32)
    val incomingReactions: SharedFlow<RelayPacket> = _incomingReactions.asSharedFlow()

    private val seenPackets: MutableSet<String> = Collections.newSetFromMap(
        object : LinkedHashMap<String, Boolean>(256, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Boolean>?): Boolean =
                size > 512
        },
    )

    private val knownRemoteHosts = Collections.synchronizedSet(mutableSetOf<String>())
    private val peerIpByNodeId = ConcurrentHashMap<String, String>()
    private val peerLanIpByNodeId = ConcurrentHashMap<String, String>()
    private val lanSessionsByNodeId = ConcurrentHashMap<String, ActiveSession>()
    private val lanHeartbeatJobs = ConcurrentHashMap<String, Job>()
    private val allLanSessions = Collections.synchronizedSet(mutableSetOf<ActiveSession>())

    private class ActiveSession(
        val socket: Socket,
        val writer: BufferedWriter,
        val remoteHost: String,
        val transport: String = "DIRECT",
    ) {
        val writeLock = Any()
        @Volatile var lastInboundMillis: Long = System.currentTimeMillis()
        @Volatile var closed: Boolean = false
        @Volatile var peerNodeId: String? = null
        val helloSent = java.util.concurrent.atomic.AtomicBoolean(false)

        fun writePacket(packet: RelayPacket): Boolean {
            if (closed || socket.isClosed || !socket.isConnected) return false
            return runCatching {
                val line = packet.toJsonLine()
                synchronized(writeLock) {
                    writer.write(line)
                    writer.flush()
                }
                true
            }.onFailure {
                closed = true
            }.getOrDefault(false)
        }

        fun closeQuietly() {
            closed = true
            runCatching { socket.shutdownInput() }
            runCatching { socket.shutdownOutput() }
            runCatching { socket.close() }
        }
    }

    @Volatile
    private var activeSession: ActiveSession? = null

    private val lanEngine: LanMeshEngine by lazy {
        LanMeshEngine(
            context = appContext,
            localNodeIdProvider = { localNodeId },
            localNameProvider = { localDisplayName },
            localPubKeyProvider = { localPublicKeyBase64 },
            onPeersChanged = { peers ->
                _state.value = _state.value.copy(lanPeers = peers)
            },
            onIncomingSocket = { socket, host ->
                attachLanSession(socket, host, sendInitialHello = true, sendConnectRequestAfterHello = false)
            },
        )
    }

    private var serverSocket: ServerSocket? = null
    private var serverJob: Job? = null
    private var receiverRegistered = false
    private var scanLoopJob: Job? = null
    private var connectorJob: Job? = null
    private var groupMonitorJob: Job? = null
    private var connectingTimeoutJob: Job? = null
    private var heartbeatJob: Job? = null
    private var callActive: Boolean = false
    private var pendingTargetAddress: String? = null
    private var pendingTargetName: String? = null
    private var pendingAutoConnectAddress: String? = null
    private var pendingAutoConnectName: String? = null
    private val initiatedConnectByUs = java.util.concurrent.atomic.AtomicBoolean(false)

    private var localNodeId: String = ""
    private var localDisplayName: String = "OF Chat User"
    private var localPublicKeyBase64: String = ""
    private var localDeviceAddress: String = ""
    private var localBio: String = ""
    private var localAvatarBase64: String = ""

    private val intentFilter = IntentFilter().apply {
        addAction(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION)
        addAction(WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION)
        addAction(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION)
        addAction(WifiP2pManager.WIFI_P2P_THIS_DEVICE_CHANGED_ACTION)
    }

    private val receiver = object : BroadcastReceiver() {
        @Suppress("DEPRECATION")
        override fun onReceive(ctx: Context?, intent: Intent?) {
            when (intent?.action) {
                WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION -> {
                    val enabled = intent.getIntExtra(
                        WifiP2pManager.EXTRA_WIFI_STATE,
                        WifiP2pManager.WIFI_P2P_STATE_DISABLED,
                    ) == WifiP2pManager.WIFI_P2P_STATE_ENABLED
                    if (!enabled) {
                        handleGroupLost("Wi-Fi Direct turned off.")
                    }
                    _state.value = _state.value.copy(
                        isP2pEnabled = enabled,
                        statusMessage = if (enabled) {
                            if (_state.value.isConnected) _state.value.statusMessage else "Wi-Fi Direct ready."
                        } else {
                            "Wi-Fi Direct is off."
                        },
                    )
                }

                WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION -> {
                    requestPeers()
                }

                WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION -> {
                    requestConnectionInfo()
                }

                WifiP2pManager.WIFI_P2P_THIS_DEVICE_CHANGED_ACTION -> {
                    val device: WifiP2pDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra(WifiP2pManager.EXTRA_WIFI_P2P_DEVICE, WifiP2pDevice::class.java)
                    } else {
                        intent.getParcelableExtra(WifiP2pManager.EXTRA_WIFI_P2P_DEVICE)
                    }
                    if (device != null && !device.deviceAddress.isNullOrBlank()) {
                        localDeviceAddress = device.deviceAddress
                    }
                }
            }
        }
    }

    fun start(
        nodeId: String,
        displayName: String,
        publicKeyBase64: String,
        bio: String = localBio,
        avatarBase64: String = localAvatarBase64,
    ) {
        if (!scope.isActive) {
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        }
        localNodeId = nodeId
        if (displayName.isNotBlank()) localDisplayName = displayName.trim()
        if (publicKeyBase64.isNotBlank()) localPublicKeyBase64 = publicKeyBase64
        localBio = bio.trim()
        localAvatarBase64 = avatarBase64

        val mgr = manager
        if (mgr == null) {
            _state.value = _state.value.copy(
                fallbackWarning = "This device does not support Android Wi-Fi Direct.",
                statusMessage = "Wi-Fi Direct unavailable.",
            )
            return
        }

        if (channel == null) {
            channel = runCatching {
                mgr.initialize(appContext, appContext.mainLooper, null)
            }.getOrNull()
        }

        if (!receiverRegistered) {
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    appContext.registerReceiver(receiver, intentFilter, Context.RECEIVER_NOT_EXPORTED)
                } else {
                    @Suppress("UnspecifiedRegisterReceiverFlag")
                    appContext.registerReceiver(receiver, intentFilter)
                }
                receiverRegistered = true
            }
        }

        ensureSocketServerRunning()
        enableListenModeIfSupported()
        startContinuousScanning()
        requestConnectionInfo()
        lanEngine.start()
    }

    @SuppressLint("MissingPermission")
    private fun enableListenModeIfSupported() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val mgr = manager ?: return
        val ch = channel ?: return
        val gate = EnvironmentMonitor.check(appContext)
        if (!gate.requiredPermissionsGranted || !gate.wifiEnabled) return
        runCatching { mgr.startListening(ch, null) }
    }

    fun consumeConnectInitiatedByUs(): Boolean = initiatedConnectByUs.getAndSet(false)

    suspend fun sendConnectionSignalSuspend(
        kind: String,
        recipientPeerId: String = "DIRECT",
    ): Boolean {
        val packet = RelayPacket(
            packetId = "req_${UUID.randomUUID().toString().take(8)}",
            kind = kind,
            senderId = localNodeId,
            senderName = localDisplayName,
            senderPublicKeyBase64 = localPublicKeyBase64,
            senderDeviceAddress = localDeviceAddress,
            recipientId = recipientPeerId,
            hopCount = 1,
            ttl = 1,
        )
        return transmitPacket(packet)
    }

    fun isSessionLive(peerId: String = ""): Boolean {
        if (peerId.isNotBlank()) {
            val st = _state.value
            val p2pSess = activeSession
            if (st.isConnected && p2pSess != null && !p2pSess.closed &&
                (st.connectedPeerNodeId == peerId || st.connectedPeerNodeId.isNullOrBlank())
            ) {
                return true
            }
            val lanSess = lanSessionsByNodeId[peerId]
            if (lanSess != null && !lanSess.closed) return true
            return false
        }
        val sess = activeSession
        if (_state.value.isConnected && sess != null && !sess.closed) return true
        return lanSessionsByNodeId.values.any { !it.closed }
    }

    fun getPeerTransport(peerId: String): String? {
        if (peerId.isBlank()) return null
        val st = _state.value
        val p2pSess = activeSession
        if (st.isConnected && p2pSess != null && !p2pSess.closed && st.connectedPeerNodeId == peerId) {
            return "DIRECT"
        }
        val lanSess = lanSessionsByNodeId[peerId]
        if (lanSess != null && !lanSess.closed) return "LAN"
        return null
    }

    fun getLocalIpForPeer(peerId: String?): String? {
        if (!peerId.isNullOrBlank() && getPeerTransport(peerId) == "LAN") {
            return lanEngine.getLocalLanIp()?.hostAddress
        }
        return findP2pLocalAddress()?.hostAddress ?: lanEngine.getLocalLanIp()?.hostAddress
    }

    suspend fun sendAck(packetId: String, recipientPeerId: String = "DIRECT"): Boolean {
        val ack = RelayPacket(
            packetId = packetId,
            kind = PacketKind.ACK,
            senderId = localNodeId,
            senderName = localDisplayName,
            senderPublicKeyBase64 = localPublicKeyBase64,
            recipientId = recipientPeerId,
            hopCount = 1,
            ttl = 1,
        )
        return transmitPacket(ack)
    }

    suspend fun sendReadReceipt(recipientPeerId: String, upToTimestampMillis: Long): Boolean {
        if (upToTimestampMillis <= 0L) return false
        val readPacket = RelayPacket(
            packetId = "rd_${UUID.randomUUID().toString().take(8)}",
            kind = PacketKind.READ,
            senderId = localNodeId,
            senderName = localDisplayName,
            senderPublicKeyBase64 = localPublicKeyBase64,
            recipientId = recipientPeerId,
            timestampMillis = upToTimestampMillis,
            hopCount = 1,
            ttl = 1,
        )
        return transmitPacket(readPacket)
    }

    fun sendTyping(isTyping: Boolean, activityType: String = "TYPING", recipientPeerId: String = "DIRECT") {
        val target = resolveSessionForRecipient(recipientPeerId) ?: return
        if (target.closed) return
        scope.launch {
            target.writePacket(
                RelayPacket(
                    packetId = "act_${UUID.randomUUID().toString().take(6)}",
                    kind = PacketKind.TYPING,
                    senderId = localNodeId,
                    senderName = localDisplayName,
                    senderPublicKeyBase64 = localPublicKeyBase64,
                    recipientId = recipientPeerId,
                    isTyping = isTyping,
                    activityType = activityType,
                    hopCount = 1,
                    ttl = 1,
                ),
            )
        }
    }

    suspend fun sendReaction(
        targetMessageId: String,
        emoji: String,
        recipientPeerId: String = "DIRECT",
    ): Boolean {
        val packet = RelayPacket(
            packetId = "rxn_${UUID.randomUUID().toString().take(8)}",
            kind = PacketKind.REACT,
            senderId = localNodeId,
            senderName = localDisplayName,
            senderPublicKeyBase64 = localPublicKeyBase64,
            senderDeviceAddress = localDeviceAddress,
            recipientId = recipientPeerId,
            targetMessageId = targetMessageId,
            reactionEmoji = emoji,
            hopCount = 1,
            ttl = 1,
        )
        return transmitPacket(packet)
    }

    fun updateIdentity(
        displayName: String,
        publicKeyBase64: String,
        bio: String = localBio,
        avatarBase64: String = localAvatarBase64,
    ) {
        if (displayName.isNotBlank()) localDisplayName = displayName.trim()
        if (publicKeyBase64.isNotBlank()) localPublicKeyBase64 = publicKeyBase64
        localBio = bio.trim()
        localAvatarBase64 = avatarBase64
        val hello = buildHelloPacket()
        val session = activeSession
        if (session != null && !session.closed) {
            scope.launch { session.writePacket(hello) }
        }
        lanSessionsByNodeId.values.filter { !it.closed }.forEach { lanSess ->
            scope.launch { lanSess.writePacket(hello) }
        }
    }

    fun setCallActive(active: Boolean) {
        callActive = active
    }

    fun getLocalP2pIp(): String? = findP2pLocalAddress()?.hostAddress

    fun resolvePeerHost(peerNodeId: String?): String? {
        if (!peerNodeId.isNullOrBlank()) {
            val lanSess = lanSessionsByNodeId[peerNodeId]
            if (lanSess != null && !lanSess.closed && lanSess.remoteHost.isNotBlank() &&
                getPeerTransport(peerNodeId) == "LAN"
            ) {
                return lanSess.remoteHost
            }
            val p2pSess = activeSession
            if (p2pSess != null && !p2pSess.closed && _state.value.connectedPeerNodeId == peerNodeId &&
                p2pSess.remoteHost.isNotBlank()
            ) {
                return p2pSess.remoteHost
            }
            peerIpByNodeId[peerNodeId]?.let { return it }
            peerLanIpByNodeId[peerNodeId]?.let { return it }
        }
        activeSession?.let { sess ->
            if (!sess.closed && sess.remoteHost.isNotBlank()) return sess.remoteHost
        }
        val selfIps = getLocalIpAddresses()
        val remote = knownRemoteHosts.firstOrNull { it !in selfIps }
        if (remote != null) return remote
        val owner = _state.value.groupOwnerAddress
        return if (!owner.isNullOrBlank() && owner !in selfIps) owner else null
    }

    fun isPeerCurrentlyConnected(peerId: String, deviceAddress: String): Boolean {
        if (peerId.isNotBlank()) {
            val lanSess = lanSessionsByNodeId[peerId]
            if (lanSess != null && !lanSess.closed) return true
        }
        val st = _state.value
        val sess = activeSession
        if (!st.isConnected || sess == null || sess.closed) return false
        if (peerId.isNotBlank() && st.connectedPeerNodeId != null && st.connectedPeerNodeId == peerId) return true
        if (peerId.isNotBlank() && peerIpByNodeId.containsKey(peerId) && st.connectedPeerNodeId == peerId) return true
        val realAddr = cleanMac(deviceAddress)
        val connectedRealAddr = cleanMac(st.connectedDeviceAddress)
        if (realAddr != null && connectedRealAddr != null && realAddr.equals(connectedRealAddr, ignoreCase = true)) {
            return true
        }
        return false
    }

    fun isPeerConnecting(peerId: String, deviceAddress: String): Boolean {
        if (peerId.isNotBlank() && lanSessionsByNodeId[peerId]?.closed == false) return false
        val st = _state.value
        if (st.isConnected) return false
        if (!st.isConnecting && !st.groupFormed) return false
        val realAddr = cleanMac(deviceAddress)
        val targetAddr = cleanMac(pendingTargetAddress) ?: cleanMac(st.connectedDeviceAddress)
        if (realAddr != null && targetAddr != null && realAddr.equals(targetAddr, ignoreCase = true)) return true
        if (peerId.isNotBlank() && st.connectedPeerNodeId == peerId) return true
        return st.isConnecting && targetAddr == null
    }

    fun connectToLanPeer(peer: DiscoveredPeer) {
        if (peer.lanHost.isBlank()) return
        if (!scope.isActive) {
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        }
        initiatedConnectByUs.set(true)
        scope.launch {
            val existing = if (peer.nodeId.isNotBlank()) lanSessionsByNodeId[peer.nodeId] else null
            if (existing != null && !existing.closed) {
                existing.writePacket(
                    RelayPacket(
                        packetId = "req_${UUID.randomUUID().toString().take(8)}",
                        kind = PacketKind.CONNECT_REQUEST,
                        senderId = localNodeId,
                        senderName = localDisplayName,
                        senderPublicKeyBase64 = localPublicKeyBase64,
                        senderDeviceAddress = localDeviceAddress,
                        recipientId = peer.nodeId.ifBlank { "DIRECT" },
                        hopCount = 1,
                        ttl = 1,
                    ),
                )
                return@launch
            }
            val sock = lanEngine.openLanSocket(peer.lanHost, peer.lanPort)
            if (sock != null) {
                attachLanSession(
                    socket = sock,
                    remoteHost = peer.lanHost,
                    sendInitialHello = true,
                    sendConnectRequestAfterHello = true,
                )
            }
        }
    }

    fun disconnectLanPeer(peerId: String) {
        lanHeartbeatJobs.remove(peerId)?.cancel()
        val old = lanSessionsByNodeId.remove(peerId)
        peerLanIpByNodeId.remove(peerId)
        if (old != null) {
            allLanSessions.remove(old)
            old.closeQuietly()
        }
        refreshTransportMap()
    }

    private fun refreshTransportMap() {
        val map = LinkedHashMap<String, String>()
        lanSessionsByNodeId.forEach { (pid, sess) ->
            if (!sess.closed) map[pid] = "LAN"
        }
        val st = _state.value
        val p2pSess = activeSession
        val p2pPeer = st.connectedPeerNodeId
        if (st.isConnected && p2pSess != null && !p2pSess.closed && !p2pPeer.isNullOrBlank()) {
            map[p2pPeer] = "DIRECT"
        }
        _state.value = _state.value.copy(connectedPeerTransports = map)
    }

    private fun resolveSessionForRecipient(recipientId: String): ActiveSession? {
        if (recipientId.isNotBlank() && recipientId != "DIRECT") {
            val p2pSess = activeSession
            if (_state.value.isConnected && p2pSess != null && !p2pSess.closed &&
                _state.value.connectedPeerNodeId == recipientId
            ) {
                return p2pSess
            }
            val lanSess = lanSessionsByNodeId[recipientId]
            if (lanSess != null && !lanSess.closed) return lanSess
        }
        val p2pSess = activeSession
        if (_state.value.isConnected && p2pSess != null && !p2pSess.closed) return p2pSess
        return lanSessionsByNodeId.values.firstOrNull { !it.closed }
    }

    private fun attachLanSession(
        socket: Socket,
        remoteHost: String,
        sendInitialHello: Boolean,
        sendConnectRequestAfterHello: Boolean,
    ) {
        val writer = runCatching {
            socket.tcpNoDelay = true
            socket.keepAlive = true
            socket.soTimeout = 12_000
            BufferedWriter(OutputStreamWriter(socket.getOutputStream(), Charsets.UTF_8))
        }.getOrNull() ?: run {
            runCatching { socket.close() }
            return
        }

        val session = ActiveSession(socket, writer, remoteHost, transport = "LAN")
        allLanSessions.add(session)

        scope.launch {
            try {
                if (sendInitialHello && session.helloSent.compareAndSet(false, true)) {
                    session.writePacket(buildHelloPacket())
                    if (sendConnectRequestAfterHello) {
                        session.writePacket(
                            RelayPacket(
                                packetId = "req_${UUID.randomUUID().toString().take(8)}",
                                kind = PacketKind.CONNECT_REQUEST,
                                senderId = localNodeId,
                                senderName = localDisplayName,
                                senderPublicKeyBase64 = localPublicKeyBase64,
                                senderDeviceAddress = localDeviceAddress,
                                recipientId = "DIRECT",
                                hopCount = 1,
                                ttl = 1,
                            ),
                        )
                    }
                }
                val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8))
                while (isActive && !session.closed && !socket.isClosed) {
                    val line = reader.readLine() ?: break
                    session.lastInboundMillis = System.currentTimeMillis()
                    val packet = RelayPacket.fromJsonLine(line) ?: continue
                    if (packet.senderId == localNodeId) continue
                    handleIncomingPacketOnSession(session, packet)
                }
            } catch (_: Throwable) {
                // LAN peer disconnected
            } finally {
                session.closeQuietly()
                allLanSessions.remove(session)
                val pid = session.peerNodeId
                if (!pid.isNullOrBlank()) {
                    lanHeartbeatJobs.remove(pid)?.cancel()
                    if (lanSessionsByNodeId[pid] === session) {
                        lanSessionsByNodeId.remove(pid)
                        peerLanIpByNodeId.remove(pid)
                    }
                    refreshTransportMap()
                }
            }
        }
    }

    private fun startLanHeartbeat(peerId: String, session: ActiveSession) {
        lanHeartbeatJobs.remove(peerId)?.cancel()
        lanHeartbeatJobs[peerId] = scope.launch {
            while (isActive && lanSessionsByNodeId[peerId] === session && !session.closed) {
                delay(3_000L)
                if (lanSessionsByNodeId[peerId] !== session || session.closed) break
                val silenceMs = System.currentTimeMillis() - session.lastInboundMillis
                if (silenceMs > 11_000L) {
                    session.closeQuietly()
                    break
                }
                if (!session.writePacket(buildControlPacket(PacketKind.PING))) {
                    session.closeQuietly()
                    break
                }
            }
        }
    }

    fun startContinuousScanning() {
        if (scanLoopJob?.isActive == true) return
        _state.value = _state.value.copy(continuousScanActive = true)
        scanLoopJob = scope.launch {
            while (isActive) {
                val st = _state.value
                val gate = EnvironmentMonitor.check(appContext)
                // Keep Android 13+ passive listen mode active when idle so incoming connect requests show the system popup!
                if (
                    gate.isReadyForDiscovery &&
                    gate.wifiDirectHardwareSupported &&
                    !callActive &&
                    !st.isConnecting &&
                    !st.groupFormed &&
                    !st.isConnected
                ) {
                    enableListenModeIfSupported()
                    triggerSingleDiscovery(silent = true)
                }
                delay(if (st.discoveredPeers.isEmpty()) 9_000L else 15_000L)
            }
        }
    }

    fun stop() {
        scanLoopJob?.cancel()
        scanLoopJob = null
        connectorJob?.cancel()
        connectorJob = null
        groupMonitorJob?.cancel()
        groupMonitorJob = null
        connectingTimeoutJob?.cancel()
        connectingTimeoutJob = null
        heartbeatJob?.cancel()
        heartbeatJob = null
        serverJob?.cancel()
        serverJob = null
        closeActiveSession("Stopped.")
        lanHeartbeatJobs.values.forEach { it.cancel() }
        lanHeartbeatJobs.clear()
        allLanSessions.toList().forEach { it.closeQuietly() }
        allLanSessions.clear()
        lanSessionsByNodeId.clear()
        peerLanIpByNodeId.clear()
        lanEngine.stop()
        if (receiverRegistered) {
            runCatching { appContext.unregisterReceiver(receiver) }
            receiverRegistered = false
        }
        runCatching { serverSocket?.close() }
        serverSocket = null
        _state.value = _state.value.copy(
            socketServerActive = false,
            isDiscovering = false,
            continuousScanActive = false,
            connectedPeerTransports = emptyMap(),
            lanPeers = emptyList(),
        )
        scope.cancel()
    }

    fun disconnectAndStop() {
        closeActiveSession("Disconnected.")
        val mgr = manager
        val ch = channel
        if (mgr != null && ch != null) {
            runCatching {
                mgr.cancelConnect(ch, null)
                mgr.stopPeerDiscovery(ch, null)
                mgr.removeGroup(ch, null)
            }
        }
        clearConnectionState("Disconnected.")
        stop()
    }

    fun discoverPeers() {
        val gate = EnvironmentMonitor.check(appContext)
        if (!gate.isReadyForDiscovery) {
            _state.value = _state.value.copy(
                statusMessage = "Enable ${gate.missingItems.joinToString(", ")} first.",
            )
            return
        }
        if (_state.value.isConnecting) {
            _state.value = _state.value.copy(
                statusMessage = "Pairing in progress… tap Disconnect to cancel.",
            )
            return
        }
        if (_state.value.groupFormed && !_state.value.isConnected) {
            requestConnectionInfo()
            return
        }
        startContinuousScanning()
        triggerSingleDiscovery(silent = false)
    }

    @SuppressLint("MissingPermission")
    private fun triggerSingleDiscovery(silent: Boolean) {
        val mgr = manager
        val ch = channel
        val gate = EnvironmentMonitor.check(appContext)
        if (mgr == null || ch == null || !gate.wifiDirectHardwareSupported) {
            if (!silent) {
                _state.value = _state.value.copy(
                    isDiscovering = false,
                    fallbackWarning = "Wi-Fi Direct is unavailable on this device/emulator.",
                    statusMessage = "Hardware fallback active.",
                )
            }
            return
        }

        if (!silent) {
            _state.value = _state.value.copy(
                isDiscovering = true,
                fallbackWarning = null,
                statusMessage = "Scanning for nearby phones…",
            )
        } else if (!_state.value.isConnected && _state.value.discoveredPeers.isEmpty()) {
            _state.value = _state.value.copy(isDiscovering = true)
        }

        mgr.discoverPeers(
            ch,
            object : WifiP2pManager.ActionListener {
                override fun onSuccess() {
                    requestPeers()
                }

                override fun onFailure(reasonCode: Int) {
                    if (!silent) {
                        val reason = when (reasonCode) {
                            WifiP2pManager.P2P_UNSUPPORTED -> "Wi-Fi Direct unsupported on this hardware."
                            WifiP2pManager.BUSY -> "Radio busy — retrying automatically…"
                            else -> "Discovery failed (code $reasonCode). Ensure Wi-Fi and Location are ON."
                        }
                        _state.value = _state.value.copy(
                            isDiscovering = reasonCode == WifiP2pManager.BUSY,
                            fallbackWarning = if (reasonCode == WifiP2pManager.BUSY) null else reason,
                            statusMessage = reason,
                        )
                    }
                }
            },
        )
    }

    @SuppressLint("MissingPermission")
    fun requestPeers() {
        val mgr = manager ?: return
        val ch = channel ?: return
        val gate = EnvironmentMonitor.check(appContext)
        if (!gate.requiredPermissionsGranted) return

        mgr.requestPeers(ch) { peerList ->
            val mapped = peerList.deviceList.map { device ->
                DiscoveredPeer(
                    deviceAddress = device.deviceAddress ?: "",
                    deviceName = device.deviceName.orEmpty().ifBlank { "Nearby Phone" },
                    statusLabel = statusToText(device.status),
                    isConnected = device.status == WifiP2pDevice.CONNECTED,
                )
            }
            val unconnected = mapped.filter { !it.isConnected }
            val connectedDev = mapped.firstOrNull { it.isConnected }
            val current = _state.value
            _state.value = current.copy(
                discoveredPeers = mapped,
                connectedDeviceAddress = connectedDev?.deviceAddress ?: current.connectedDeviceAddress,
                isDiscovering = if (unconnected.isNotEmpty() || connectedDev != null || current.isConnecting || current.isConnected) {
                    false
                } else {
                    current.continuousScanActive && gate.isReadyForDiscovery
                },
                statusMessage = when {
                    current.isConnected && !current.connectedPeerName.isNullOrBlank() ->
                        "Connected to ${current.connectedPeerName}"
                    current.isConnecting -> current.statusMessage
                    unconnected.isNotEmpty() ->
                        "Found ${unconnected.size} available phone${if (unconnected.size == 1) "" else "s"} — tap to connect."
                    else ->
                        "Searching nearby phones… keep OF Chat open on both devices."
                },
            )

            // Auto-connect if the user tapped Reconnect on a saved chat and we just found the fresh live MAC
            val autoAddr = cleanMac(pendingAutoConnectAddress)
            val autoName = pendingAutoConnectName
            if (!current.isConnected && !current.groupFormed && (autoAddr != null || !autoName.isNullOrBlank())) {
                val match = mapped.firstOrNull { peer ->
                    !peer.isConnected && (
                        (autoAddr != null && peer.deviceAddress.equals(autoAddr, ignoreCase = true)) ||
                            (!autoName.isNullOrBlank() && peer.deviceName.equals(autoName, ignoreCase = true))
                        )
                }
                if (match != null) {
                    pendingAutoConnectAddress = null
                    pendingAutoConnectName = null
                    connectToPeer(match.deviceAddress, match.deviceName)
                }
            }
        }
    }

    /**
     * Reconnects quickly: if the Wi-Fi Direct OS group is still formed, immediately reopens
     * the persistent TCP session; otherwise triggers a clean Wi-Fi Direct pairing attempt.
     */
    fun reconnect(deviceAddress: String, deviceName: String) {
        if (_state.value.isConnected && activeSession?.closed == false) return
        initiatedConnectByUs.set(true)
        val st = _state.value
        if (st.groupFormed && !st.groupOwnerAddress.isNullOrBlank()) {
            _state.value = st.copy(
                isConnecting = true,
                statusMessage = "Reconnecting to $deviceName…",
                lastDisconnectReason = null,
            )
            ensureSocketServerRunning()
            if (!st.isGroupOwner) {
                startClientSessionConnector(st.groupOwnerAddress)
            } else {
                requestConnectionInfo()
            }
            startConnectingTimeout()
            return
        }

        // Always prefer a freshly discovered live peer entry over a stale saved MAC
        val cleanSaved = cleanMac(deviceAddress)
        val liveMatch = st.discoveredPeers.firstOrNull { peer ->
            (cleanSaved != null && peer.deviceAddress.equals(cleanSaved, ignoreCase = true)) ||
                (deviceName.isNotBlank() && peer.deviceName.equals(deviceName, ignoreCase = true))
        }
        if (liveMatch != null) {
            pendingAutoConnectAddress = null
            pendingAutoConnectName = null
            connectToPeer(liveMatch.deviceAddress, liveMatch.deviceName)
            return
        }

        // Not currently in peer cache — scan fresh & auto-connect the instant it appears!
        pendingAutoConnectAddress = cleanSaved
        pendingAutoConnectName = deviceName.ifBlank { null }
        _state.value = st.copy(
            isConnecting = true,
            statusMessage = "Searching for $deviceName to send pairing popup…",
            lastDisconnectReason = null,
        )
        startConnectingTimeout()
        triggerSingleDiscovery(silent = false)
    }

    @SuppressLint("MissingPermission")
    fun connectToPeer(deviceAddress: String, deviceName: String) {
        val gate = EnvironmentMonitor.check(appContext)
        if (!gate.isReadyForDiscovery) {
            _state.value = _state.value.copy(
                statusMessage = "Missing: ${gate.missingItems.joinToString(", ")}.",
            )
            return
        }
        val mgr = manager ?: return
        val ch = channel ?: return

        val livePeer = _state.value.discoveredPeers.firstOrNull {
            it.deviceAddress.equals(deviceAddress, ignoreCase = true) ||
                (deviceName.isNotBlank() && it.deviceName.equals(deviceName, ignoreCase = true))
        }
        val resolvedAddress = livePeer?.deviceAddress?.ifBlank { deviceAddress } ?: deviceAddress
        val resolvedName = livePeer?.deviceName?.ifBlank { deviceName } ?: deviceName
        val wasStuckInvited = livePeer?.statusLabel == "Invited" || _state.value.isConnecting

        initiatedConnectByUs.set(true)
        pendingAutoConnectAddress = null
        pendingAutoConnectName = null
        pendingTargetAddress = resolvedAddress
        pendingTargetName = resolvedName

        _state.value = _state.value.copy(
            isConnecting = true,
            isDiscovering = false,
            fallbackWarning = null,
            lastDisconnectReason = null,
            statusMessage = "Sending pairing popup to $resolvedName…",
        )
        startConnectingTimeout()

        // If a previous invite was left stuck in INVITED state, cancel it cleanly first.
        // Otherwise call mgr.connect() DIRECTLY (without stopPeerDiscovery!) so Android keeps the
        // live peer cache entry and triggers the OS Accept popup on the other phone immediately.
        if (wasStuckInvited) {
            runCatching {
                mgr.cancelConnect(
                    ch,
                    object : WifiP2pManager.ActionListener {
                        override fun onSuccess() {
                            scope.launch {
                                delay(220L)
                                attemptOsConnect(mgr, ch, resolvedAddress, resolvedName, attempt = 1)
                            }
                        }

                        override fun onFailure(reason: Int) {
                            attemptOsConnect(mgr, ch, resolvedAddress, resolvedName, attempt = 1)
                        }
                    },
                )
            }.onFailure {
                attemptOsConnect(mgr, ch, resolvedAddress, resolvedName, attempt = 1)
            }
        } else {
            attemptOsConnect(mgr, ch, resolvedAddress, resolvedName, attempt = 1)
        }
    }

    @SuppressLint("MissingPermission")
    private fun attemptOsConnect(
        mgr: WifiP2pManager,
        ch: WifiP2pManager.Channel,
        deviceAddress: String,
        deviceName: String,
        attempt: Int,
    ) {
        val config = WifiP2pConfig().apply {
            this.deviceAddress = deviceAddress
            wps.setup = WpsInfo.PBC
        }

        mgr.connect(
            ch,
            config,
            object : WifiP2pManager.ActionListener {
                override fun onSuccess() {
                    _state.value = _state.value.copy(
                        isConnecting = true,
                        statusMessage = "Accept the Wi-Fi Direct popup on $deviceName…",
                    )
                    scope.launch {
                        delay(1_200L)
                        requestConnectionInfo()
                    }
                }

                override fun onFailure(reason: Int) {
                    if (reason == WifiP2pManager.BUSY && attempt < 3) {
                        scope.launch {
                            runCatching { mgr.stopPeerDiscovery(ch, null) }
                            delay(550L)
                            if (_state.value.isConnecting && !_state.value.isConnected) {
                                attemptOsConnect(mgr, ch, deviceAddress, deviceName, attempt + 1)
                            }
                        }
                    } else {
                        connectingTimeoutJob?.cancel()
                        _state.value = _state.value.copy(
                            isConnecting = false,
                            fallbackWarning = "Connect failed (code $reason). Keep OF Chat open on both phones & try Reconnect.",
                            statusMessage = "Disconnected — tap Reconnect.",
                            lastDisconnectReason = "Connection request failed ($reason)",
                        )
                    }
                }
            },
        )
    }

    private fun startConnectingTimeout() {
        connectingTimeoutJob?.cancel()
        connectingTimeoutJob = scope.launch {
            delay(25_000L)
            if (!_state.value.isConnected && _state.value.isConnecting) {
                _state.value = _state.value.copy(
                    isConnecting = false,
                    statusMessage = "Connection timed out — tap Reconnect.",
                    lastDisconnectReason = "Timed out waiting for peer",
                )
            }
        }
    }

    /** Manual disconnect triggered by the user from ChatScreen or DiscoverScreen. */
    fun disconnect() {
        val mgr = manager
        val ch = channel
        closeActiveSession("Disconnected.")
        clearConnectionState("Disconnected.")
        if (mgr != null && ch != null) {
            runCatching { mgr.cancelConnect(ch, null) }
            runCatching {
                mgr.removeGroup(
                    ch,
                    object : WifiP2pManager.ActionListener {
                        override fun onSuccess() {
                            clearConnectionState("Disconnected.")
                        }

                        override fun onFailure(reason: Int) {
                            clearConnectionState("Disconnected.")
                        }
                    },
                )
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun requestConnectionInfo() {
        val mgr = manager ?: return
        val ch = channel ?: return
        mgr.requestConnectionInfo(ch) { info: WifiP2pInfo? ->
            val ownerIp = info?.groupOwnerAddress?.hostAddress
            if (info?.groupFormed == true && !ownerIp.isNullOrBlank()) {
                val selfIps = getLocalIpAddresses()
                if (!info.isGroupOwner && ownerIp !in selfIps) {
                    knownRemoteHosts.add(ownerIp)
                }
                val alreadyLive = _state.value.isConnected && activeSession?.closed == false
                _state.value = _state.value.copy(
                    groupFormed = true,
                    isDiscovering = false,
                    isConnecting = !alreadyLive,
                    isGroupOwner = info.isGroupOwner,
                    groupOwnerAddress = ownerIp,
                    lastDisconnectReason = null,
                    statusMessage = if (alreadyLive) {
                        _state.value.statusMessage
                    } else {
                        "Wi-Fi link ready — opening chat channel…"
                    },
                )

                // Query group peers so we know peer MAC/name immediately
                runCatching {
                    mgr.requestGroupInfo(ch) { group: WifiP2pGroup? ->
                        if (group != null) {
                            val peerDev = if (group.isGroupOwner) {
                                group.clientList?.firstOrNull()
                            } else {
                                group.owner
                            }
                            if (peerDev != null) {
                                val current = _state.value
                                _state.value = current.copy(
                                    connectedDeviceAddress = cleanMac(peerDev.deviceAddress) ?: current.connectedDeviceAddress,
                                    connectedPeerName = current.connectedPeerName ?: peerDev.deviceName?.takeIf { it.isNotBlank() },
                                )
                            }
                        }
                    }
                }

                ensureSocketServerRunning()
                startGroupMonitor()

                if (!info.isGroupOwner) {
                    if (!alreadyLive) {
                        startClientSessionConnector(ownerIp)
                    }
                } else if (!alreadyLive) {
                    // Group owner listens on ServerSocket for the client's persistent socket
                    connectingTimeoutJob?.cancel()
                    startConnectingTimeout()
                }
            } else if (_state.value.groupFormed || _state.value.isConnected || activeSession != null) {
                handleGroupLost("Disconnected — peer left Wi-Fi Direct group.")
            }
        }
    }

    private fun startGroupMonitor() {
        if (groupMonitorJob?.isActive == true) return
        groupMonitorJob = scope.launch {
            while (isActive && (_state.value.groupFormed || _state.value.isConnected)) {
                delay(4_000L)
                requestConnectionInfo()
            }
        }
    }

    private fun handleGroupLost(reason: String) {
        closeActiveSession(reason)
        clearConnectionState(reason)
    }

    private fun clearConnectionState(reason: String) {
        connectorJob?.cancel()
        connectorJob = null
        groupMonitorJob?.cancel()
        groupMonitorJob = null
        connectingTimeoutJob?.cancel()
        connectingTimeoutJob = null
        heartbeatJob?.cancel()
        heartbeatJob = null
        initiatedConnectByUs.set(false)
        pendingTargetAddress = null
        pendingTargetName = null
        pendingAutoConnectAddress = null
        pendingAutoConnectName = null
        knownRemoteHosts.clear()
        peerIpByNodeId.clear()
        _state.value = _state.value.copy(
            groupFormed = false,
            isConnecting = false,
            isConnected = false,
            isGroupOwner = false,
            groupOwnerAddress = null,
            connectedPeerSummary = null,
            connectedPeerNodeId = null,
            connectedPeerName = null,
            connectedDeviceAddress = null,
            lastDisconnectReason = reason,
            statusMessage = reason,
        )
        refreshTransportMap()
    }

    private fun closeActiveSession(reason: String) {
        heartbeatJob?.cancel()
        heartbeatJob = null
        val old = activeSession
        activeSession = null
        old?.closeQuietly()
        if (_state.value.isConnected) {
            _state.value = _state.value.copy(
                isConnected = false,
                isConnecting = false,
                lastDisconnectReason = reason,
                statusMessage = reason,
            )
        }
    }

    private fun startClientSessionConnector(ownerIp: String) {
        if (connectorJob?.isActive == true) return
        connectorJob = scope.launch {
            while (isActive && _state.value.groupFormed && !_state.value.isGroupOwner) {
                val cur = activeSession
                if (cur != null && !cur.closed) {
                    delay(1_500L)
                    continue
                }
                val sock = openP2pSocket(ownerIp, MESH_PORT, connectTimeoutMs = 3_000)
                if (sock != null) {
                    attachSession(sock, ownerIp, sendInitialHello = true)
                    break
                }
                delay(1_100L)
            }
        }
    }

    private fun ensureSocketServerRunning() {
        if (serverSocket != null && serverSocket?.isClosed == false && serverJob?.isActive == true) return
        serverJob?.cancel()
        serverJob = scope.launch {
            while (isActive) {
                val ok = runCatching {
                    val ss = ServerSocket().apply {
                        reuseAddress = true
                        bind(InetSocketAddress(MESH_PORT))
                    }
                    serverSocket = ss
                    _state.value = _state.value.copy(socketServerActive = true)
                    while (isActive && !ss.isClosed) {
                        val client = ss.accept()
                        val remoteHost = client.inetAddress?.hostAddress?.substringBefore("%").orEmpty()
                        val selfIps = getLocalIpAddresses()
                        if (remoteHost.isNotBlank() && remoteHost !in selfIps && remoteHost != "127.0.0.1") {
                            knownRemoteHosts.add(remoteHost)
                            attachSession(client, remoteHost, sendInitialHello = true)
                        } else {
                            runCatching { client.close() }
                        }
                    }
                    true
                }.onFailure {
                    _state.value = _state.value.copy(socketServerActive = false)
                }.getOrDefault(false)
                if (!ok) {
                    delay(2_000L)
                } else {
                    break
                }
            }
        }
    }

    private fun attachSession(socket: Socket, remoteHost: String, sendInitialHello: Boolean) {
        val writer = runCatching {
            socket.tcpNoDelay = true
            socket.keepAlive = true
            socket.soTimeout = 9_000
            BufferedWriter(OutputStreamWriter(socket.getOutputStream(), Charsets.UTF_8))
        }.getOrNull() ?: run {
            runCatching { socket.close() }
            return
        }

        val session = ActiveSession(socket, writer, remoteHost)
        val previous = activeSession
        activeSession = session
        if (previous != null && previous !== session) {
            previous.closeQuietly()
        }

        startHeartbeat(session)

        scope.launch {
            try {
                if (sendInitialHello && session.helloSent.compareAndSet(false, true)) {
                    session.writePacket(buildHelloPacket())
                }
                val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8))
                while (isActive && !session.closed && !socket.isClosed) {
                    val line = reader.readLine() ?: break
                    session.lastInboundMillis = System.currentTimeMillis()
                    val packet = RelayPacket.fromJsonLine(line) ?: continue
                    if (packet.senderId == localNodeId) continue
                    handleIncomingPacketOnSession(session, packet)
                }
            } catch (_: Throwable) {
                // Socket dropped, timed out, or peer disconnected
            } finally {
                session.closeQuietly()
                if (activeSession === session) {
                    activeSession = null
                    heartbeatJob?.cancel()
                    heartbeatJob = null
                    val stillGrouped = _state.value.groupFormed
                    _state.value = _state.value.copy(
                        isConnected = false,
                        isConnecting = false,
                        lastDisconnectReason = "Disconnected",
                        statusMessage = if (stillGrouped) {
                            "Disconnected — tap Reconnect."
                        } else {
                            "Disconnected."
                        },
                    )
                    refreshTransportMap()
                    // Check OS group state immediately
                    requestConnectionInfo()
                    // If OS group is still alive on client side, auto-reopen TCP socket cleanly
                    val owner = _state.value.groupOwnerAddress
                    if (_state.value.groupFormed && !_state.value.isGroupOwner && !owner.isNullOrBlank()) {
                        delay(800L)
                        if (activeSession == null && _state.value.groupFormed) {
                            startClientSessionConnector(owner)
                        }
                    }
                }
            }
        }
    }

    private fun startHeartbeat(session: ActiveSession) {
        heartbeatJob?.cancel()
        heartbeatJob = scope.launch {
            while (isActive && activeSession === session && !session.closed) {
                delay(2_500L)
                if (activeSession !== session || session.closed) break
                val silenceMs = System.currentTimeMillis() - session.lastInboundMillis
                if (silenceMs > 8_000L) {
                    // Peer stopped responding — close dead socket immediately so UI updates to Disconnected
                    session.closeQuietly()
                    break
                }
                val pingOk = session.writePacket(buildControlPacket(PacketKind.PING))
                if (!pingOk) {
                    session.closeQuietly()
                    break
                }
            }
        }
    }

    private suspend fun handleIncomingPacketOnSession(session: ActiveSession, packet: RelayPacket) {
        val remoteHost = session.remoteHost
        if (remoteHost.isNotBlank()) {
            if (session.transport == "LAN") {
                if (packet.senderId.isNotBlank()) {
                    peerLanIpByNodeId[packet.senderId] = remoteHost
                }
            } else {
                knownRemoteHosts.add(remoteHost)
                if (packet.senderId.isNotBlank()) {
                    peerIpByNodeId[packet.senderId] = remoteHost
                }
            }
        }

        when (packet.kind) {
            PacketKind.PING -> {
                session.writePacket(buildControlPacket(PacketKind.PONG))
                return
            }

            PacketKind.PONG -> {
                if (session.transport != "LAN" && !_state.value.isConnected && _state.value.connectedPeerNodeId != null) {
                    _state.value = _state.value.copy(
                        isConnected = true,
                        isConnecting = false,
                        groupFormed = true,
                        lastDisconnectReason = null,
                    )
                    refreshTransportMap()
                }
                return
            }

            PacketKind.HELLO -> {
                val peerName = packet.senderName.ifBlank {
                    if (session.transport == "LAN") "Same Wi-Fi Peer" else _state.value.connectedPeerName ?: "OF Chat Peer"
                }
                val realAddr = if (session.transport == "LAN") {
                    ""
                } else {
                    cleanMac(packet.senderDeviceAddress) ?: cleanMac(_state.value.connectedDeviceAddress).orEmpty()
                }

                if (session.transport == "LAN") {
                    session.peerNodeId = packet.senderId
                    val prev = lanSessionsByNodeId.put(packet.senderId, session)
                    if (prev != null && prev !== session) prev.closeQuietly()
                    startLanHeartbeat(packet.senderId, session)
                    refreshTransportMap()
                } else {
                    connectingTimeoutJob?.cancel()
                    session.peerNodeId = packet.senderId
                    _state.value = _state.value.copy(
                        groupFormed = true,
                        isConnecting = false,
                        isConnected = true,
                        connectedPeerNodeId = packet.senderId,
                        connectedPeerName = peerName,
                        connectedDeviceAddress = realAddr.ifBlank { _state.value.connectedDeviceAddress },
                        connectedPeerSummary = peerName,
                        lastDisconnectReason = null,
                        fallbackWarning = null,
                        statusMessage = "Connected to $peerName",
                    )
                    refreshTransportMap()
                }

                _peerHandshakes.tryEmit(
                    PeerHandshake(
                        nodeId = packet.senderId,
                        displayName = peerName,
                        publicKeyBase64 = packet.senderPublicKeyBase64,
                        deviceAddress = realAddr,
                        remoteIp = remoteHost,
                        bio = packet.senderBio,
                        avatarBase64 = packet.senderAvatarBase64,
                        transport = session.transport,
                    ),
                )
                if (session.helloSent.compareAndSet(false, true)) {
                    session.writePacket(buildHelloPacket())
                }
                return
            }

            PacketKind.TYPING -> {
                val act = packet.activityType.ifBlank { "TYPING" }
                _incomingActivity.tryEmit(Triple(packet.senderId, packet.isTyping, act))
                _incomingTyping.tryEmit(Pair(packet.senderId, packet.isTyping))
                return
            }

            PacketKind.REACT -> {
                _incomingReactions.tryEmit(packet)
                return
            }

            PacketKind.ACK -> {
                _deliveredAcks.tryEmit(packet.packetId)
                return
            }

            PacketKind.READ -> {
                _incomingReadReceipts.tryEmit(Pair(packet.senderId, packet.timestampMillis))
                return
            }

            PacketKind.CALL_INVITE,
            PacketKind.CALL_ACCEPT,
            PacketKind.CALL_REJECT,
            PacketKind.CALL_END,
            -> {
                val isNew = synchronized(seenPackets) { seenPackets.add(packet.packetId) }
                if (isNew) _incomingCallSignals.tryEmit(packet)
                return
            }

            PacketKind.CONNECT_REQUEST,
            PacketKind.CONNECT_ACCEPT,
            PacketKind.CONNECT_REJECT,
            -> {
                val isNew = synchronized(seenPackets) { seenPackets.add(packet.packetId) }
                if (isNew) _incomingConnectionSignals.tryEmit(packet)
                return
            }

            PacketKind.FILE_START,
            PacketKind.FILE_CHUNK,
            PacketKind.FILE_COMPLETE,
            -> {
                // Suspend-emit guarantees zero dropped chunks even for large multi-MB photos/files
                _incomingFileSignals.emit(packet)
                return
            }
        }

        // Direct CHAT packet
        val isNew = synchronized(seenPackets) { seenPackets.add(packet.packetId) }
        if (!isNew) return
        _incomingPackets.tryEmit(packet)

        val ack = RelayPacket(
            packetId = packet.packetId,
            kind = PacketKind.ACK,
            senderId = localNodeId,
            senderName = localDisplayName,
            senderPublicKeyBase64 = localPublicKeyBase64,
            recipientId = packet.senderId,
        )
        session.writePacket(ack)
    }

    suspend fun transmitPacket(packet: RelayPacket): Boolean = withContext(Dispatchers.IO) {
        if (packet.kind != PacketKind.ACK &&
            packet.kind != PacketKind.READ &&
            packet.kind != PacketKind.HELLO &&
            packet.kind != PacketKind.PING &&
            packet.kind != PacketKind.PONG &&
            packet.kind != PacketKind.TYPING &&
            packet.kind != PacketKind.REACT &&
            packet.kind != PacketKind.FILE_CHUNK
        ) {
            synchronized(seenPackets) { seenPackets.add(packet.packetId) }
        }

        // Fast path: route directly to the target peer's active Wi-Fi Direct OR Same-Wi-Fi LAN session
        val live = resolveSessionForRecipient(packet.recipientId)
        if (live != null && !live.closed) {
            if (live.writePacket(packet)) return@withContext true
            live.closeQuietly()
            if (live.transport == "LAN") {
                live.peerNodeId?.let { lanSessionsByNodeId.remove(it, live) }
                allLanSessions.remove(live)
                refreshTransportMap()
            } else if (activeSession === live) {
                activeSession = null
                _state.value = _state.value.copy(
                    isConnected = false,
                    isConnecting = false,
                    lastDisconnectReason = "Disconnected",
                    statusMessage = "Disconnected — tap Reconnect.",
                )
                refreshTransportMap()
            }
        }

        // Recovery path if OS group is still active on Client: try to establish a fresh session once
        val owner = _state.value.groupOwnerAddress
        if (_state.value.groupFormed && !_state.value.isGroupOwner && !owner.isNullOrBlank()) {
            val sock = openP2pSocket(owner, MESH_PORT, connectTimeoutMs = 2_500)
            if (sock != null) {
                attachSession(sock, owner, sendInitialHello = true)
                delay(150L)
                val retrySess = activeSession
                if (retrySess != null && !retrySess.closed && retrySess.writePacket(packet)) {
                    return@withContext true
                }
            }
        }

        false
    }

    /**
     * Opens a TCP socket explicitly bound to Android's Wi-Fi Direct (p2p) Network or local
     * `192.168.49.x` IPv4 address so mobile data / home Wi-Fi cannot hijack P2P routing.
     */
    private fun openP2pSocket(host: String, port: Int, connectTimeoutMs: Int): Socket? {
        // 1) Bind to ConnectivityManager Network whose interface is p2p* or 192.168.49.*
        val p2pNetwork = findP2pNetwork()
        if (p2pNetwork != null) {
            val s = runCatching {
                p2pNetwork.socketFactory.createSocket().apply {
                    tcpNoDelay = true
                    connect(InetSocketAddress(host, port), connectTimeoutMs)
                }
            }.getOrNull()
            if (s != null) return s
        }

        // 2) Bind directly to local p2p IPv4 interface address
        val localP2p = findP2pLocalAddress()
        if (localP2p != null) {
            val s = runCatching {
                Socket().apply {
                    tcpNoDelay = true
                    bind(InetSocketAddress(localP2p, 0))
                    connect(InetSocketAddress(host, port), connectTimeoutMs)
                }
            }.getOrNull()
            if (s != null) return s
        }

        // 3) Plain unbound fallback
        return runCatching {
            Socket().apply {
                tcpNoDelay = true
                connect(InetSocketAddress(host, port), connectTimeoutMs)
            }
        }.getOrNull()
    }

    private fun findP2pNetwork(): Network? {
        val cm = connectivityManager ?: return null
        return runCatching {
            cm.allNetworks.firstOrNull { net ->
                val lp = cm.getLinkProperties(net) ?: return@firstOrNull false
                val ifName = lp.interfaceName?.lowercase().orEmpty()
                if (ifName.contains("p2p")) return@firstOrNull true
                lp.linkAddresses.any { la ->
                    la.address is Inet4Address && la.address.hostAddress?.startsWith("192.168.49.") == true
                }
            }
        }.getOrNull()
    }

    private fun findP2pLocalAddress(): InetAddress? {
        return runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return@runCatching null
            var fallback49: InetAddress? = null
            for (intf in interfaces) {
                if (!intf.isUp || intf.isLoopback) continue
                val isP2pName = intf.name?.lowercase()?.contains("p2p") == true
                val addrs = intf.inetAddresses ?: continue
                for (addr in addrs) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val ip = addr.hostAddress.orEmpty()
                        if (isP2pName) return@runCatching addr
                        if (ip.startsWith("192.168.49.")) fallback49 = addr
                    }
                }
            }
            fallback49
        }.getOrNull()
    }

    private fun buildHelloPacket(): RelayPacket = RelayPacket(
        packetId = "hello_${UUID.randomUUID().toString().take(8)}",
        kind = PacketKind.HELLO,
        senderId = localNodeId,
        senderName = localDisplayName,
        senderPublicKeyBase64 = localPublicKeyBase64,
        senderDeviceAddress = localDeviceAddress,
        senderBio = localBio,
        senderAvatarBase64 = localAvatarBase64,
        recipientId = "DIRECT",
        hopCount = 1,
        ttl = 1,
        visitedNodes = listOf(localNodeId),
    )

    private fun buildControlPacket(kind: String): RelayPacket = RelayPacket(
        packetId = "${kind.lowercase()}_${UUID.randomUUID().toString().take(6)}",
        kind = kind,
        senderId = localNodeId,
        senderName = localDisplayName,
        senderPublicKeyBase64 = localPublicKeyBase64,
        recipientId = "DIRECT",
        hopCount = 1,
        ttl = 1,
    )

    private fun getLocalIpAddresses(): Set<String> {
        val result = mutableSetOf("127.0.0.1", "0.0.0.0")
        runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return@runCatching
            for (intf in interfaces) {
                val addrs = intf.inetAddresses ?: continue
                for (addr in addrs) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        addr.hostAddress?.let { result.add(it) }
                    }
                }
            }
        }
        return result
    }

    private fun cleanMac(addr: String?): String? {
        val trimmed = addr?.trim().orEmpty()
        return if (trimmed.isBlank() || trimmed == "02:00:00:00:00:00") null else trimmed
    }

    private fun statusToText(status: Int): String = when (status) {
        WifiP2pDevice.CONNECTED -> "Connected"
        WifiP2pDevice.INVITED -> "Invited"
        WifiP2pDevice.FAILED -> "Failed"
        WifiP2pDevice.AVAILABLE -> "Available"
        WifiP2pDevice.UNAVAILABLE -> "Unavailable"
        else -> "Nearby"
    }

    companion object {
        const val MESH_PORT = 47892
        const val AUDIO_PORT = 47893
        const val VIDEO_PORT = 47894
    }
}
