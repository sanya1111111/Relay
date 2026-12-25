package com.example.p2p

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.example.MainActivity
import com.example.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Foreground service that keeps Wi-Fi Direct connections and the TCP relay socket alive
 * when the user minimizes or exits the app UI while Wi-Fi remains enabled.
 *
 * Disconnects cleanly ONLY when:
 *  - The user removes/swipes the app from Recents ([onTaskRemoved]),
 *  - The user taps "Disconnect" in the app or notification, or
 *  - The devices move out of Wi-Fi Direct range / Wi-Fi turns off.
 */
class RelayMeshService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var wifiLock: WifiManager.WifiLock? = null
    private var listenersStarted = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_DISCONNECT_AND_STOP) {
            disconnectAndShutdown()
            return START_NOT_STICKY
        }

        val initialState = RelayEngineHolder.getEngine(applicationContext).state.value
        startInForegroundCompat(buildNotification(initialState))
        acquireWifiLock()

        if (!listenersStarted) {
            listenersStarted = true
            startEngineAndObservers()
        }

        return START_STICKY
    }

    private fun startEngineAndObservers() {
        val engine = RelayEngineHolder.getEngine(applicationContext)
        val repository = RelayEngineHolder.getRepository(applicationContext)
        val profileStore = RelayEngineHolder.getProfileStore(applicationContext)
        val crypto = RelayEngineHolder.getCrypto(applicationContext)

        serviceScope.launch {
            val nodeId = profileStore.ensureNodeId()
            val profile = profileStore.profileFlow.first()
            engine.start(
                nodeId = nodeId,
                displayName = profile.displayName.ifBlank { "Relay Peer" },
                publicKeyBase64 = crypto.getLocalPublicKeyBase64(),
                relayEnabled = profile.relayServiceEnabled,
            )
        }

        serviceScope.launch {
            engine.incomingPackets.collect { packet ->
                repository.handleIncomingPacket(packet)
            }
        }

        serviceScope.launch {
            engine.peerHandshakes.collect { handshake ->
                repository.handlePeerHandshake(handshake)
            }
        }

        serviceScope.launch {
            engine.deliveredAcks.collect { packetId ->
                repository.markMessageDelivered(packetId)
            }
        }

        serviceScope.launch {
            engine.state.collect { state ->
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                nm?.notify(NOTIFICATION_ID, buildNotification(state))
            }
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // User explicitly swiped the app away from Recents — disconnect & stop now.
        disconnectAndShutdown()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        releaseWifiLock()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun disconnectAndShutdown() {
        val engine = RelayEngineHolder.getEngine(applicationContext)
        engine.disconnectAndStop()
        releaseWifiLock()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun startInForegroundCompat(notification: Notification) {
        val serviceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        } else {
            0
        }
        runCatching {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, serviceType)
        }
    }

    private fun buildNotification(state: P2pEngineState): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val disconnectIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, RelayMeshService::class.java).apply {
                action = ACTION_DISCONNECT_AND_STOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val title = if (state.isConnected) {
            getString(R.string.notif_connected_title)
        } else {
            getString(R.string.notif_standby_title)
        }
        val body = when {
            state.isConnected ->
                "${state.connectedPeerSummary ?: "Direct P2P link active"} • Swipe app from Recents to disconnect"
            state.socketServerActive ->
                "Relay socket active in background • Keeps Wi-Fi Direct ready"
            else ->
                "Tap to return to Relay"
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openAppIntent)
            .addAction(0, getString(R.string.notif_action_disconnect), disconnectIntent)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notif_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = getString(R.string.notif_channel_desc)
                setShowBadge(false)
            }
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.createNotificationChannel(channel)
        }
    }

    private fun acquireWifiLock() {
        if (wifiLock?.isHeld == true) return
        val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return
        val lockMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            WifiManager.WIFI_MODE_FULL_LOW_LATENCY
        } else {
            @Suppress("DEPRECATION")
            WifiManager.WIFI_MODE_FULL_HIGH_PERF
        }
        wifiLock = runCatching {
            wm.createWifiLock(lockMode, "RelayMesh:KeepAliveLock").apply {
                setReferenceCounted(false)
                acquire()
            }
        }.getOrNull()
    }

    private fun releaseWifiLock() {
        runCatching {
            if (wifiLock?.isHeld == true) wifiLock?.release()
        }
        wifiLock = null
    }

    companion object {
        const val CHANNEL_ID = "relay_mesh_keepalive"
        const val NOTIFICATION_ID = 4789
        const val ACTION_START = "com.example.p2p.action.START_RELAY"
        const val ACTION_DISCONNECT_AND_STOP = "com.example.p2p.action.DISCONNECT_STOP"

        fun start(context: Context) {
            val intent = Intent(context, RelayMeshService::class.java).apply {
                action = ACTION_START
            }
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }
        }

        fun stopAndDisconnect(context: Context) {
            val intent = Intent(context, RelayMeshService::class.java).apply {
                action = ACTION_DISCONNECT_AND_STOP
            }
            runCatching {
                context.startService(intent)
            }
        }
    }
}
