package com.example.p2p

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap

/**
 * Lightweight same-Wi-Fi (LAN / Router) peer discovery and TCP session helper.
 *
 * Uses periodic UDP broadcast beacons on port [DISCOVERY_PORT] (strictly skipping Wi-Fi Direct
 * `p2p` / `192.168.49.x` interfaces) and accepts direct TCP connections on [LAN_TCP_PORT].
 * All packets reuse the exact same [RelayPacket] framing so messaging, receipts, reactions,
 * files, photos, profile sync, and calls work identically over a shared Wi-Fi router.
 */
class LanMeshEngine(
    context: Context,
    private val localNodeIdProvider: () -> String,
    private val localNameProvider: () -> String,
    private val localPubKeyProvider: () -> String,
    private val onPeersChanged: (List<DiscoveredPeer>) -> Unit,
    private val onIncomingSocket: (Socket, String) -> Unit,
) {
    private val appContext = context.applicationContext
    private val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    private val wifiManager = appContext.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager

    private var scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var multicastLock: WifiManager.MulticastLock? = null
    private var udpSendJob: Job? = null
    private var udpListenJob: Job? = null
    private var tcpServerJob: Job? = null
    private var tcpServerSocket: ServerSocket? = null
    private var udpListenSocket: DatagramSocket? = null
    private var running = false

    private data class LanEntry(
        val nodeId: String,
        val displayName: String,
        val host: String,
        val port: Int,
        val publicKeyBase64: String,
        val lastSeenMillis: Long,
    )

    private val entries = ConcurrentHashMap<String, LanEntry>()

    fun start() {
        if (running) return
        if (!scope.isActive) {
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        }
        running = true
        acquireMulticastLock()
        startTcpServer()
        startUdpListener()
        startUdpBroadcaster()
    }

    fun stop() {
        running = false
        udpSendJob?.cancel()
        udpSendJob = null
        udpListenJob?.cancel()
        udpListenJob = null
        tcpServerJob?.cancel()
        tcpServerJob = null
        runCatching { udpListenSocket?.close() }
        udpListenSocket = null
        runCatching { tcpServerSocket?.close() }
        tcpServerSocket = null
        releaseMulticastLock()
        entries.clear()
        onPeersChanged(emptyList())
        scope.cancel()
    }

    fun getLocalLanIp(): InetAddress? {
        return runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return@runCatching null
            var fallback: InetAddress? = null
            for (intf in interfaces) {
                if (!intf.isUp || intf.isLoopback) continue
                val name = intf.name?.lowercase().orEmpty()
                if (name.contains("p2p") || name.contains("rmnet") || name.contains("ccmni") || name.contains("tun")) {
                    continue
                }
                val isWlan = name.contains("wlan") || name.contains("eth") || name.contains("ap")
                val addrs = intf.inetAddresses ?: continue
                for (addr in addrs) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress) {
                        val ip = addr.hostAddress.orEmpty()
                        if (ip.startsWith("192.168.49.")) continue
                        if (isWlan) return@runCatching addr
                        if (fallback == null) fallback = addr
                    }
                }
            }
            fallback
        }.getOrNull()
    }

    private fun isWifiConnected(): Boolean {
        val manager = cm ?: return getLocalLanIp() != null
        return runCatching {
            val active = manager.activeNetwork ?: return@runCatching getLocalLanIp() != null
            val caps = manager.getNetworkCapabilities(active)
            caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true || getLocalLanIp() != null
        }.getOrDefault(false)
    }

    fun openLanSocket(host: String, port: Int, connectTimeoutMs: Int = 3_500): Socket? {
        val targetPort = if (port > 0) port else LAN_TCP_PORT
        return runCatching {
            val sock = Socket()
            sock.tcpNoDelay = true
            sock.keepAlive = true
            val localIp = getLocalLanIp()
            if (localIp != null) {
                runCatching { sock.bind(InetSocketAddress(localIp, 0)) }
            }
            sock.connect(InetSocketAddress(host, targetPort), connectTimeoutMs)
            sock
        }.getOrNull()
    }

    private fun startTcpServer() {
        tcpServerJob = scope.launch {
            while (isActive && running) {
                val ok = runCatching {
                    val ss = ServerSocket().apply {
                        reuseAddress = true
                        bind(InetSocketAddress(LAN_TCP_PORT))
                    }
                    tcpServerSocket = ss
                    while (isActive && running && !ss.isClosed) {
                        val client = ss.accept()
                        val remoteHost = client.inetAddress?.hostAddress?.substringBefore("%").orEmpty()
                        val selfIp = getLocalLanIp()?.hostAddress
                        if (remoteHost.isNotBlank() &&
                            remoteHost != "127.0.0.1" &&
                            remoteHost != selfIp &&
                            !remoteHost.startsWith("192.168.49.")
                        ) {
                            onIncomingSocket(client, remoteHost)
                        } else {
                            runCatching { client.close() }
                        }
                    }
                    true
                }.getOrDefault(false)
                if (!ok && running) delay(2_500L) else break
            }
        }
    }

    private fun startUdpListener() {
        udpListenJob = scope.launch {
            val buf = ByteArray(2048)
            while (isActive && running) {
                runCatching {
                    val ds = DatagramSocket(null).apply {
                        reuseAddress = true
                        broadcast = true
                        bind(InetSocketAddress(DISCOVERY_PORT))
                        soTimeout = 4_000
                    }
                    udpListenSocket = ds
                    while (isActive && running && !ds.isClosed) {
                        val pkt = DatagramPacket(buf, buf.size)
                        try {
                            ds.receive(pkt)
                        } catch (_: java.net.SocketTimeoutException) {
                            pruneStaleEntries()
                            continue
                        }
                        val host = pkt.address?.hostAddress?.substringBefore("%").orEmpty()
                        if (host.isBlank() || host.startsWith("192.168.49.")) continue
                        val selfIp = getLocalLanIp()?.hostAddress
                        if (host == selfIp) continue

                        val raw = String(pkt.data, pkt.offset, pkt.length, Charsets.UTF_8)
                        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: continue
                        if (obj.optString("app") != BEACON_APP_TAG) continue
                        val nodeId = obj.optString("nodeId").trim()
                        if (nodeId.isBlank() || nodeId == localNodeIdProvider()) continue
                        val displayName = obj.optString("name").trim().ifBlank { "Same Wi-Fi User" }
                        val port = obj.optInt("port", LAN_TCP_PORT)
                        val pubKey = obj.optString("pubKey")

                        val prev = entries[nodeId]
                        val updated = LanEntry(
                            nodeId = nodeId,
                            displayName = displayName,
                            host = host,
                            port = port,
                            publicKeyBase64 = pubKey,
                            lastSeenMillis = System.currentTimeMillis(),
                        )
                        entries[nodeId] = updated
                        if (prev == null || prev.displayName != displayName || prev.host != host) {
                            publishPeers()
                        }
                        pruneStaleEntries()
                    }
                }
                if (running) delay(2_500L)
            }
        }
    }

    private fun startUdpBroadcaster() {
        udpSendJob = scope.launch {
            while (isActive && running) {
                val nodeId = localNodeIdProvider()
                val localIp = getLocalLanIp()
                if (nodeId.isNotBlank() && localIp != null && isWifiConnected()) {
                    sendBeacon(localIp, nodeId)
                }
                pruneStaleEntries()
                delay(3_500L)
            }
        }
    }

    private fun sendBeacon(localIp: InetAddress, nodeId: String) {
        runCatching {
            val payload = JSONObject().apply {
                put("app", BEACON_APP_TAG)
                put("nodeId", nodeId)
                put("name", localNameProvider().ifBlank { "OF Chat User" })
                put("port", LAN_TCP_PORT)
                put("pubKey", localPubKeyProvider())
            }.toString().toByteArray(Charsets.UTF_8)

            DatagramSocket().use { ds ->
                ds.broadcast = true
                // 1) Limited broadcast
                runCatching {
                    ds.send(DatagramPacket(payload, payload.size, InetAddress.getByName("255.255.255.255"), DISCOVERY_PORT))
                }
                // 2) Directed subnet broadcast (works on routers that drop 255.255.255.255)
                val ipBytes = localIp.address
                if (ipBytes.size == 4) {
                    val bcast = byteArrayOf(ipBytes[0], ipBytes[1], ipBytes[2], 0xFF.toByte())
                    runCatching {
                        ds.send(DatagramPacket(payload, payload.size, InetAddress.getByAddress(bcast), DISCOVERY_PORT))
                    }
                }
            }
        }
    }

    private fun pruneStaleEntries() {
        val cutoff = System.currentTimeMillis() - STALE_TIMEOUT_MS
        var removed = false
        val it = entries.entries.iterator()
        while (it.hasNext()) {
            if (it.next().value.lastSeenMillis < cutoff) {
                it.remove()
                removed = true
            }
        }
        if (removed) publishPeers()
    }

    private fun publishPeers() {
        val list = entries.values
            .sortedBy { it.displayName.lowercase() }
            .map { e ->
                DiscoveredPeer(
                    deviceAddress = "lan:${e.host}:${e.port}",
                    deviceName = e.displayName,
                    statusLabel = "Same Wi-Fi",
                    isConnected = false,
                    isLan = true,
                    nodeId = e.nodeId,
                    lanHost = e.host,
                    lanPort = e.port,
                    publicKeyBase64 = e.publicKeyBase64,
                )
            }
        onPeersChanged(list)
    }

    private fun acquireMulticastLock() {
        if (multicastLock?.isHeld == true) return
        multicastLock = runCatching {
            wifiManager?.createMulticastLock("OFChat:LanDiscovery")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        }.getOrNull()
    }

    private fun releaseMulticastLock() {
        runCatching {
            if (multicastLock?.isHeld == true) multicastLock?.release()
        }
        multicastLock = null
    }

    companion object {
        private const val BEACON_APP_TAG = "OFCHAT_LAN_V1"
        const val DISCOVERY_PORT = 47896
        const val LAN_TCP_PORT = 47895
        private const val STALE_TIMEOUT_MS = 14_000L
    }
}
