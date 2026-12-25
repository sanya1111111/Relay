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
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Collections
import java.util.LinkedHashMap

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
data class P2pEngineState(
    val isP2pEnabled: Boolean = false,
    val isDiscovering: Boolean = false,
    val isConnected: Boolean = false,
    val isGroupOwner: Boolean = false,
    val groupOwnerAddress: String? = null,
    val connectedPeerSummary: String? = null,
    val statusMessage: String = "Idle — ready when environment gate passes.",
    val fallbackWarning: String? = null,
    val discoveredPeers: List<DiscoveredPeer> = emptyList(),
    val relayedPacketCount: Int = 0,
    val socketServerActive: Boolean = false,
)

/**
 * Native Android Wi-Fi Direct + TCP Relay transport engine.
 * - Uses stock Android WifiP2pManager (star-based GO/GC topology).
 * - Multi-hop forwarding (A -> B -> C) runs ONLY when intermediate devices run Relay with
 *   user-approved permissions and Relay Mode enabled; never bypasses OS pairing prompts.
 * - Live video calls remain strictly restricted to direct 1-hop links.
 */
class WifiDirectRelayEngine(private val context: Context) {

    private val appContext = context.applicationContext
    private var scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val manager: WifiP2pManager? =
        appContext.getSystemService(Context.WIFI_P2P_SERVICE) as? WifiP2pManager
    private var channel: WifiP2pManager.Channel? = null

    private val _state = MutableStateFlow(P2pEngineState())
    val state: StateFlow<P2pEngineState> = _state.asStateFlow()

    private val _incomingPackets = MutableSharedFlow<RelayPacket>(extraBufferCapacity = 32)
    val incomingPackets: SharedFlow<RelayPacket> = _incomingPackets.asSharedFlow()

    // Bounded LRU cache to prevent relay forwarding loops
    private val seenPackets: MutableSet<String> = Collections.newSetFromMap(
        object : LinkedHashMap<String, Boolean>(128, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Boolean>?): Boolean =
                size > 256
        },
    )

    private val knownRemoteHosts = Collections.synchronizedSet(mutableSetOf<String>())
    private var serverSocket: ServerSocket? = null
    private var receiverRegistered = false
    private var relayForwardingEnabled: Boolean = true
    private var localNodeId: String = ""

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
                        _state.value = _state.value.copy(
                            isConnected = false,
                            isGroupOwner = false,
                            groupOwnerAddress = null,
                            connectedPeerSummary = null,
                            statusMessage = "Disconnected from P2P group.",
                        )
                    }
                }
            }
        }
    }

    fun start(nodeId: String, relayEnabled: Boolean) {
        if (!scope.isActive) {
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        }
        localNodeId = nodeId
        relayForwardingEnabled = relayEnabled

        val mgr = manager
        if (mgr == null) {
            _state.value = _state.value.copy(
                fallbackWarning = "This device does not expose Android Wi-Fi Direct services. Local E2EE notes, themes, locks, and JSON backup remain fully active.",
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
    }

    fun setRelayForwardingEnabled(enabled: Boolean) {
        relayForwardingEnabled = enabled
    }

    fun stop() {
        if (receiverRegistered) {
            runCatching { appContext.unregisterReceiver(receiver) }
            receiverRegistered = false
        }
        runCatching { serverSocket?.close() }
        serverSocket = null
        _state.value = _state.value.copy(
            socketServerActive = false,
            isDiscovering = false,
        )
        scope.cancel()
    }

    /**
     * Explicitly tears down the Wi-Fi Direct group, clears peer cache, unregisters receivers,
     * and closes the local relay socket server. Called on task swipe-removal or user Disconnect.
     */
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
        _state.value = _state.value.copy(
            isConnected = false,
            isGroupOwner = false,
            isDiscovering = false,
            groupOwnerAddress = null,
            connectedPeerSummary = null,
            statusMessage = "Disconnected — app closed from background.",
        )
        stop()
    }

    @SuppressLint("MissingPermission")
    fun discoverPeers() {
        val gate = EnvironmentMonitor.check(appContext)
        if (!gate.isReadyForDiscovery) {
            _state.value = _state.value.copy(
                statusMessage = "Enable ${gate.missingItems.joinToString(", ")} first.",
            )
            return
        }

        val mgr = manager
        val ch = channel
        if (mgr == null || ch == null || !gate.wifiDirectHardwareSupported) {
            _state.value = _state.value.copy(
                isDiscovering = false,
                fallbackWarning = "Wi-Fi Direct discovery is unavailable on this device/emulator. Test full encryption, jumbo emojis, themes, locks, voice notes, and backups in your local Self-Note thread.",
                statusMessage = "Hardware fallback active — no Wi-Fi P2P adapter.",
            )
            return
        }

        _state.value = _state.value.copy(
            isDiscovering = true,
            fallbackWarning = null,
            statusMessage = "Scanning nearby Wi-Fi Direct peers…",
        )

        mgr.discoverPeers(
            ch,
            object : WifiP2pManager.ActionListener {
                override fun onSuccess() {
                    _state.value = _state.value.copy(
                        isDiscovering = true,
                        statusMessage = "Discovery active. Keep both devices on the Discover screen with Relay open.",
                    )
                    requestPeers()
                }

                override fun onFailure(reasonCode: Int) {
                    val reason = when (reasonCode) {
                        WifiP2pManager.P2P_UNSUPPORTED -> "Wi-Fi Direct unsupported on this hardware."
                        WifiP2pManager.BUSY -> "Radio busy — wait a moment and try again."
                        else -> "Discovery failed (code $reasonCode). Ensure Wi-Fi and Location are enabled."
                    }
                    _state.value = _state.value.copy(
                        isDiscovering = false,
                        fallbackWarning = reason,
                        statusMessage = reason,
                    )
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
                    deviceName = device.deviceName.orEmpty().ifBlank { "Unnamed Android Peer" },
                    statusLabel = statusToText(device.status),
                    isConnected = device.status == WifiP2pDevice.CONNECTED,
                    hopCount = 1,
                    linkMode = "Direct Wi-Fi P2P",
                )
            }
            _state.value = _state.value.copy(
                discoveredPeers = mapped,
                isDiscovering = false,
                statusMessage = if (mapped.isEmpty()) {
                    "No peers found yet. Stock Wi-Fi Direct only discovers devices with Relay or Wi-Fi Direct active."
                } else {
                    "Found ${mapped.size} nearby peer${if (mapped.size == 1) "" else "s"}."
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
            statusMessage = "Sending OS pairing invite to $deviceName… Approve the system dialog on the other device.",
        )

        mgr.connect(
            ch,
            config,
            object : WifiP2pManager.ActionListener {
                override fun onSuccess() {
                    _state.value = _state.value.copy(
                        statusMessage = "Pairing invitation sent to $deviceName. Waiting for Android OS acceptance…",
                    )
                }

                override fun onFailure(reason: Int) {
                    _state.value = _state.value.copy(
                        fallbackWarning = "Connection invite declined or failed (code $reason). Android OS never allows silent bypass of pairing prompts.",
                        statusMessage = "Connect failed (code $reason).",
                    )
                }
            },
        )
    }

    fun disconnect() {
        val mgr = manager ?: return
        val ch = channel ?: return
        mgr.removeGroup(
            ch,
            object : WifiP2pManager.ActionListener {
                override fun onSuccess() {
                    _state.value = _state.value.copy(
                        isConnected = false,
                        isGroupOwner = false,
                        groupOwnerAddress = null,
                        connectedPeerSummary = null,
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
                knownRemoteHosts.add(ownerIp)
                _state.value = _state.value.copy(
                    isConnected = true,
                    isGroupOwner = info.isGroupOwner,
                    groupOwnerAddress = ownerIp,
                    connectedPeerSummary = if (info.isGroupOwner) {
                        "Group Owner • $ownerIp:$MESH_PORT"
                    } else {
                        "Group Client → $ownerIp:$MESH_PORT"
                    },
                    statusMessage = "Direct 1-hop link established. Live chat, files, and direct calls ready.",
                )
            }
        }
    }

    private fun startSocketServer() {
        if (serverSocket != null) return
        scope.launch {
            runCatching {
                val ss = ServerSocket(MESH_PORT)
                serverSocket = ss
                _state.value = _state.value.copy(socketServerActive = true)
                while (!ss.isClosed) {
                    val client = ss.accept()
                    val remoteHost = client.inetAddress?.hostAddress
                    if (!remoteHost.isNullOrBlank()) knownRemoteHosts.add(remoteHost)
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
                    val reader = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.UTF_8))
                    val line = reader.readLine() ?: return@use
                    val packet = RelayPacket.fromJsonLine(line) ?: return@use
                    synchronized(seenPackets) {
                        if (!seenPackets.add(packet.packetId)) return@use
                    }

                    if (packet.recipientId == localNodeId || packet.recipientId == "BROADCAST") {
                        _incomingPackets.tryEmit(packet)
                    } else if (relayForwardingEnabled && packet.ttl > 1 && localNodeId !in packet.visitedNodes) {
                        // Forward encrypted envelope untouched (blind relay)
                        val forwarded = packet.copy(
                            hopCount = packet.hopCount + 1,
                            ttl = packet.ttl - 1,
                            visitedNodes = packet.visitedNodes + localNodeId,
                        )
                        val targets = knownRemoteHosts.filter { it != remoteHost }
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
        synchronized(seenPackets) { seenPackets.add(packet.packetId) }
        val ownerIp = _state.value.groupOwnerAddress
        val targets = buildSet {
            if (!ownerIp.isNullOrBlank()) add(ownerIp)
            addAll(knownRemoteHosts)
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
                socket.connect(InetSocketAddress(host, MESH_PORT), 2_500)
                socket.getOutputStream().use { out ->
                    out.write(packet.toJsonLine().toByteArray(Charsets.UTF_8))
                    out.flush()
                }
            }
            true
        }.getOrDefault(false)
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
    }
}
