package com.example.p2p

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.NetworkInfo
import android.net.wifi.WpsInfo
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pDevice
import android.net.wifi.p2p.WifiP2pInfo
import android.net.wifi.p2p.WifiP2pManager
import android.os.Build
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.Inet4Address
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
    val hopCount: Int = 1,
    val linkMode: String = "Direct Wi-Fi P2P",
)

@Immutable
data class PeerHandshake(
    val nodeId: String,
    val displayName: String,
    val publicKeyBase64: String,
    val deviceAddress: String,
    val remoteIp: String,
)

@Immutable
data class P2pEngineState(
    val isP2pEnabled: Boolean = false,
    val isDiscovering: Boolean = false,
    val continuousScanActive: Boolean = false,
    val isConnected: Boolean = false,
    val isGroupOwner: Boolean = false,
    val groupOwnerAddress: String? = null,
    val connectedPeerSummary: String? = null,
    val connectedPeerNodeId: String? = null,
    val connectedPeerName: String? = null,
    val statusMessage: String = "Tap the radar button to scan nearby phones.",
    val fallbackWarning: String? = null,
    val discoveredPeers: List<DiscoveredPeer> = emptyList(),
    val relayedPacketCount: Int = 0,
    val socketServerActive: Boolean = false,
)

/**
 * Native Android Wi-Fi Direct + low-latency TCP Relay & Signaling engine.
 * Fixes peer-to-peer delivery in BOTH directions (Group Owner <-> Group Client):
 *  - Filters out local machine IPs so GO never routes packets to itself.
 *  - Performs automatic HELLO handshake when Wi-Fi Direct group forms to exchange
 *    real nodeId, displayName, P-256 public key, and socket IP.
 *  - Sends delivery ACKs and real CALL_INVITE / ACCEPT / REJECT / END signaling.
 *  - Runs continuous background peer discovery while idle until stopped/removed.
 */
class WifiDirectRelayEngine(private val context: Context) {

    private val appContext = context.applicationContext
    private var scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val manager: WifiP2pManager? =
        appContext.getSystemService(Context.WIFI_P2P_SERVICE) as? WifiP2pManager
    private var channel: WifiP2pManager.Channel? = null

    private val _state = MutableStateFlow(P2pEngineState())
    val state: StateFlow<P2pEngineState> = _state.asStateFlow()

    private val _incomingPackets = MutableSharedFlow<RelayPacket>(extraBufferCapacity = 64)
    val incomingPackets: SharedFlow<RelayPacket> = _incomingPackets.asSharedFlow()

    private val _incomingCallSignals = MutableSharedFlow<RelayPacket>(extraBufferCapacity = 32)
    val incomingCallSignals: SharedFlow<RelayPacket> = _incomingCallSignals.asSharedFlow()

    private val _peerHandshakes = MutableSharedFlow<PeerHandshake>(extraBufferCapacity = 16)
    val peerHandshakes: SharedFlow<PeerHandshake> = _peerHandshakes.asSharedFlow()

    private val _deliveredAcks = MutableSharedFlow<String>(extraBufferCapacity = 64)
    val deliveredAcks: SharedFlow<String> = _deliveredAcks.asSharedFlow()

    private val seenPackets: MutableSet<String> = Collections.newSetFromMap(
        object : LinkedHashMap<String, Boolean>(256, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Boolean>?): Boolean =
                size > 512
        },
    )

    private val knownRemoteHosts = Collections.synchronizedSet(mutableSetOf<String>())
    private val peerIpByNodeId = ConcurrentHashMap<String, String>()

    private var serverSocket: ServerSocket? = null
    private var receiverRegistered = false
    private var relayForwardingEnabled: Boolean = true
    private var scanLoopJob: Job? = null
    private var handshakeJob: Job? = null
    private var callActive: Boolean = false

    private var localNodeId: String = ""
    private var localDisplayName: String = "Relay Peer"
    private var localPublicKeyBase64: String = ""
    private var localDeviceAddress: String = ""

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
                    _state.value = _state.value.copy(
                        isP2pEnabled = enabled,
                        statusMessage = if (enabled) {
                            "Wi-Fi Direct radio active."
                        } else {
                            "Wi-Fi Direct is currently off."
                        },
                    )
                }

                WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION -> {
                    requestPeers()
                }

                WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION -> {
                    val networkInfo: NetworkInfo? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra(WifiP2pManager.EXTRA_NETWORK_INFO, NetworkInfo::class.java)
                    } else {
                        intent.getParcelableExtra(WifiP2pManager.EXTRA_NETWORK_INFO)
                    }
                    if (networkInfo?.isConnected == true) {
                        requestConnectionInfo()
                    } else {
                        handshakeJob?.cancel()
                        knownRemoteHosts.clear()
                        _state.value = _state.value.copy(
                            isConnected = false,
                            isGroupOwner = false,
                            groupOwnerAddress = null,
                            connectedPeerSummary = null,
                            connectedPeerNodeId = null,
                            connectedPeerName = null,
                            statusMessage = "Disconnected from P2P group. Scanning again…",
                        )
                    }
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
        relayEnabled: Boolean,
    ) {
        if (!scope.isActive) {
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        }
        localNodeId = nodeId
        if (displayName.isNotBlank()) localDisplayName = displayName.trim()
        if (publicKeyBase64.isNotBlank()) localPublicKeyBase64 = publicKeyBase64
        relayForwardingEnabled = relayEnabled

        val mgr = manager
        if (mgr == null) {
            _state.value = _state.value.copy(
                fallbackWarning = "This device does not expose Android Wi-Fi Direct services.",
                statusMessage = "Wi-Fi Direct unavailable on this hardware.",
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

        startSocketServer()
        startContinuousScanning()

        // If already inside a group after Activity recreation, re-sync connection info
        requestConnectionInfo()
    }

    fun updateIdentity(displayName: String, publicKeyBase64: String) {
        if (displayName.isNotBlank()) localDisplayName = displayName.trim()
        if (publicKeyBase64.isNotBlank()) localPublicKeyBase64 = publicKeyBase64
        if (_state.value.isConnected) {
            scope.launch { broadcastHello() }
        }
    }

    fun setRelayForwardingEnabled(enabled: Boolean) {
        relayForwardingEnabled = enabled
    }

    fun setCallActive(active: Boolean) {
        callActive = active
    }

    fun resolvePeerHost(peerNodeId: String?): String? {
        if (!peerNodeId.isNullOrBlank()) {
            peerIpByNodeId[peerNodeId]?.let { return it }
        }
        val selfIps = getLocalIpAddresses()
        val remote = knownRemoteHosts.firstOrNull { it !in selfIps }
        if (remote != null) return remote
        val owner = _state.value.groupOwnerAddress
        return if (!owner.isNullOrBlank() && owner !in selfIps) owner else null
    }

    fun startContinuousScanning() {
        if (scanLoopJob?.isActive == true) return
        _state.value = _state.value.copy(continuousScanActive = true)
        scanLoopJob = scope.launch {
            while (isActive) {
                val gate = EnvironmentMonitor.check(appContext)
                if (gate.isReadyForDiscovery && gate.wifiDirectHardwareSupported && !callActive) {
                    triggerSingleDiscovery(silent = true)
                }
                delay(if (_state.value.discoveredPeers.isEmpty()) 8_000L else 15_000L)
            }
        }
    }

    fun stop() {
        scanLoopJob?.cancel()
        scanLoopJob = null
        handshakeJob?.cancel()
        handshakeJob = null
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
        )
        scope.cancel()
    }

    fun disconnectAndStop() {
        val mgr = manager
        val ch = channel
        if (mgr != null && ch != null) {
            runCatching {
                mgr.stopPeerDiscovery(ch, null)
                mgr.removeGroup(ch, null)
            }
        }
        knownRemoteHosts.clear()
        peerIpByNodeId.clear()
        _state.value = _state.value.copy(
            isConnected = false,
            isGroupOwner = false,
            isDiscovering = false,
            groupOwnerAddress = null,
            connectedPeerSummary = null,
            connectedPeerNodeId = null,
            connectedPeerName = null,
            statusMessage = "Disconnected — app closed from background.",
        )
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
                    fallbackWarning = "Wi-Fi Direct discovery is unavailable on this device/emulator.",
                    statusMessage = "Hardware fallback active — no Wi-Fi P2P adapter.",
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
                            WifiP2pManager.BUSY -> "Radio busy — retrying automatically in background…"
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
                    deviceName = device.deviceName.orEmpty().ifBlank { "Nearby Android Phone" },
                    statusLabel = statusToText(device.status),
                    isConnected = device.status == WifiP2pDevice.CONNECTED,
                    hopCount = 1,
                    linkMode = "Direct Wi-Fi P2P",
                )
            }
            val foundAny = mapped.isNotEmpty()
            _state.value = _state.value.copy(
                discoveredPeers = mapped,
                // Keep spinner active until at least one peer signal is found!
                isDiscovering = if (foundAny) false else _state.value.continuousScanActive && gate.isReadyForDiscovery,
                statusMessage = when {
                    _state.value.isConnected && !_state.value.connectedPeerName.isNullOrBlank() ->
                        "Connected to ${_state.value.connectedPeerName}"
                    foundAny ->
                        "Found ${mapped.size} nearby signal${if (mapped.size == 1) "" else "s"} — tap to connect."
                    else ->
                        "Searching nearby signals… keep Relay open on both phones."
                },
            )
        }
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

        val config = WifiP2pConfig().apply {
            this.deviceAddress = deviceAddress
            wps.setup = WpsInfo.PBC
        }

        _state.value = _state.value.copy(
            statusMessage = "Inviting $deviceName… Approve the system pairing prompt on the other phone.",
        )

        mgr.connect(
            ch,
            config,
            object : WifiP2pManager.ActionListener {
                override fun onSuccess() {
                    _state.value = _state.value.copy(
                        statusMessage = "Invitation sent to $deviceName. Waiting for pairing…",
                    )
                }

                override fun onFailure(reason: Int) {
                    _state.value = _state.value.copy(
                        fallbackWarning = "Pairing invite failed (code $reason). Tap again or ensure both phones are nearby.",
                        statusMessage = "Connect failed (code $reason).",
                    )
                }
            },
        )
    }

    fun disconnect() {
        val mgr = manager ?: return
        val ch = channel ?: return
        handshakeJob?.cancel()
        knownRemoteHosts.clear()
        peerIpByNodeId.clear()
        mgr.removeGroup(
            ch,
            object : WifiP2pManager.ActionListener {
                override fun onSuccess() {
                    _state.value = _state.value.copy(
                        isConnected = false,
                        isGroupOwner = false,
                        groupOwnerAddress = null,
                        connectedPeerSummary = null,
                        connectedPeerNodeId = null,
                        connectedPeerName = null,
                        statusMessage = "Left Wi-Fi Direct group.",
                    )
                }

                override fun onFailure(reason: Int) {
                    _state.value = _state.value.copy(
                        statusMessage = "Disconnect failed (code $reason).",
                    )
                }
            },
        )
    }

    private fun requestConnectionInfo() {
        val mgr = manager ?: return
        val ch = channel ?: return
        mgr.requestConnectionInfo(ch) { info: WifiP2pInfo? ->
            val ownerIp = info?.groupOwnerAddress?.hostAddress
            if (info?.groupFormed == true && !ownerIp.isNullOrBlank()) {
                val selfIps = getLocalIpAddresses()
                if (!info.isGroupOwner && ownerIp !in selfIps) {
                    knownRemoteHosts.add(ownerIp)
                }
                _state.value = _state.value.copy(
                    isConnected = true,
                    isDiscovering = false,
                    isGroupOwner = info.isGroupOwner,
                    groupOwnerAddress = ownerIp,
                    connectedPeerSummary = if (info.isGroupOwner) {
                        "Group Owner • waiting for peer handshake"
                    } else {
                        "Connected to Group Owner ($ownerIp)"
                    },
                    statusMessage = "Direct link formed — exchanging identity keys…",
                )
                startSocketServer()
                scheduleHandshake(isGroupOwner = info.isGroupOwner, ownerIp = ownerIp)
            }
        }
    }

    private fun scheduleHandshake(isGroupOwner: Boolean, ownerIp: String) {
        handshakeJob?.cancel()
        handshakeJob = scope.launch {
            // Group Client initiates TCP HELLO to Group Owner so GO immediately learns GC's real IP.
            repeat(8) { attempt ->
                if (!isActive || !_state.value.isConnected) return@launch
                if (!isGroupOwner) {
                    sendRawToHost(ownerIp, buildHelloPacket())
                } else {
                    broadcastHello()
                }
                if (_state.value.connectedPeerNodeId != null && attempt >= 1) {
                    // Handshake completed! Keepalive every 10s so IP stays fresh.
                    delay(10_000L)
                } else {
                    delay(900L)
                }
            }
        }
    }

    private fun buildHelloPacket(): RelayPacket = RelayPacket(
        packetId = "hello_${UUID.randomUUID().toString().take(8)}",
        kind = PacketKind.HELLO,
        senderId = localNodeId,
        senderName = localDisplayName,
        senderPublicKeyBase64 = localPublicKeyBase64,
        senderDeviceAddress = localDeviceAddress,
        recipientId = "BROADCAST",
        hopCount = 1,
        ttl = 1,
        visitedNodes = listOf(localNodeId),
    )

    private fun broadcastHello() {
        val hello = buildHelloPacket()
        val selfIps = getLocalIpAddresses()
        val targets = knownRemoteHosts.filter { it !in selfIps }
        targets.forEach { host -> sendRawToHost(host, hello) }
    }

    private fun startSocketServer() {
        if (serverSocket != null && serverSocket?.isClosed == false) return
        scope.launch {
            runCatching {
                val ss = ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(MESH_PORT))
                }
                serverSocket = ss
                _state.value = _state.value.copy(socketServerActive = true)
                while (!ss.isClosed) {
                    val client = ss.accept()
                    val remoteHost = client.inetAddress?.hostAddress?.substringBefore("%")
                    val selfIps = getLocalIpAddresses()
                    if (!remoteHost.isNullOrBlank() && remoteHost !in selfIps && remoteHost != "127.0.0.1") {
                        knownRemoteHosts.add(remoteHost)
                    }
                    handleIncomingSocket(client, remoteHost)
                }
            }.onFailure {
                _state.value = _state.value.copy(socketServerActive = false)
            }
        }
    }

    private fun handleIncomingSocket(socket: Socket, remoteHost: String?) {
        scope.launch {
            socket.use { s ->
                runCatching {
                    s.tcpNoDelay = true
                    val reader = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.UTF_8))
                    val line = reader.readLine() ?: return@use
                    val packet = RelayPacket.fromJsonLine(line) ?: return@use

                    // Always remember sender's real IP if valid non-self IP
                    val selfIps = getLocalIpAddresses()
                    val validRemote = !remoteHost.isNullOrBlank() &&
                        remoteHost !in selfIps &&
                        remoteHost != "127.0.0.1" &&
                        packet.senderId != localNodeId

                    if (validRemote) {
                        knownRemoteHosts.add(remoteHost!!)
                        if (packet.senderId.isNotBlank()) {
                            peerIpByNodeId[packet.senderId] = remoteHost
                        }
                    }

                    // Drop echoes of our own packets
                    if (packet.senderId == localNodeId) return@use

                    when (packet.kind) {
                        PacketKind.HELLO -> {
                            if (validRemote) {
                                _state.value = _state.value.copy(
                                    isConnected = true,
                                    connectedPeerNodeId = packet.senderId,
                                    connectedPeerName = packet.senderName,
                                    connectedPeerSummary = "${packet.senderName} • Direct Wi-Fi P2P",
                                    statusMessage = "Connected to ${packet.senderName} — E2EE ready.",
                                )
                                _peerHandshakes.tryEmit(
                                    PeerHandshake(
                                        nodeId = packet.senderId,
                                        displayName = packet.senderName,
                                        publicKeyBase64 = packet.senderPublicKeyBase64,
                                        deviceAddress = packet.senderDeviceAddress,
                                        remoteIp = remoteHost!!,
                                    ),
                                )
                                // Deduplicate HELLO replies using seenPackets
                                val replyNeeded = synchronized(seenPackets) { seenPackets.add(packet.packetId) }
                                if (replyNeeded) {
                                    sendRawToHost(remoteHost, buildHelloPacket())
                                }
                            }
                            return@use
                        }

                        PacketKind.ACK -> {
                            _deliveredAcks.tryEmit(packet.packetId)
                            return@use
                        }

                        PacketKind.CALL_INVITE,
                        PacketKind.CALL_ACCEPT,
                        PacketKind.CALL_REJECT,
                        PacketKind.CALL_END,
                        -> {
                            val isNew = synchronized(seenPackets) { seenPackets.add(packet.packetId) }
                            if (isNew) _incomingCallSignals.tryEmit(packet)
                            return@use
                        }
                    }

                    // CHAT packet deduplication
                    synchronized(seenPackets) {
                        if (!seenPackets.add(packet.packetId)) return@use
                    }

                    val addressedToMe = packet.recipientId == localNodeId ||
                        packet.recipientId == "BROADCAST" ||
                        packet.recipientId == "DIRECT" ||
                        packet.recipientId.isBlank()

                    if (addressedToMe) {
                        _incomingPackets.tryEmit(packet)
                        // Send instant delivery ACK back to sender!
                        if (validRemote) {
                            val ack = RelayPacket(
                                packetId = packet.packetId,
                                kind = PacketKind.ACK,
                                senderId = localNodeId,
                                senderName = localDisplayName,
                                senderPublicKeyBase64 = localPublicKeyBase64,
                                recipientId = packet.senderId,
                            )
                            sendRawToHost(remoteHost!!, ack)
                        }
                    } else if (relayForwardingEnabled && packet.ttl > 1 && localNodeId !in packet.visitedNodes) {
                        val forwarded = packet.copy(
                            hopCount = packet.hopCount + 1,
                            ttl = packet.ttl - 1,
                            visitedNodes = packet.visitedNodes + localNodeId,
                        )
                        val targets = knownRemoteHosts.filter { it != remoteHost && it !in selfIps }
                        targets.forEach { host -> sendRawToHost(host, forwarded) }
                        if (targets.isNotEmpty()) {
                            _state.value = _state.value.copy(
                                relayedPacketCount = _state.value.relayedPacketCount + 1,
                            )
                        }
                    }
                }
            }
        }
    }

    suspend fun transmitPacket(packet: RelayPacket): Boolean {
        if (packet.kind != PacketKind.ACK && packet.kind != PacketKind.HELLO) {
            synchronized(seenPackets) { seenPackets.add(packet.packetId) }
        }
        val selfIps = getLocalIpAddresses()
        val directTarget = peerIpByNodeId[packet.recipientId]
        val targets = buildSet {
            if (!directTarget.isNullOrBlank() && directTarget !in selfIps) add(directTarget)
            knownRemoteHosts.filterTo(this) { it !in selfIps }
            val owner = _state.value.groupOwnerAddress
            if (!owner.isNullOrBlank() && owner !in selfIps) add(owner)
        }
        if (targets.isEmpty()) return false
        var anyDelivered = false
        for (host in targets) {
            if (sendRawToHost(host, packet)) anyDelivered = true
        }
        return anyDelivered
    }

    private fun sendRawToHost(host: String, packet: RelayPacket): Boolean {
        return runCatching {
            Socket().use { socket ->
                socket.tcpNoDelay = true
                socket.connect(InetSocketAddress(host, MESH_PORT), 2_000)
                socket.getOutputStream().use { out ->
                    out.write(packet.toJsonLine().toByteArray(Charsets.UTF_8))
                    out.flush()
                }
            }
            true
        }.getOrDefault(false)
    }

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
