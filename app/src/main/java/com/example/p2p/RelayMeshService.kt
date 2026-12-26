package com.example.p2p

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import androidx.core.app.ServiceCompat
import com.example.MainActivity
import com.example.R
import com.example.util.MediaHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Foreground service that keeps Wi-Fi Direct connections and the direct P2P socket alive
 * when the user minimizes or switches to another app while Wi-Fi remains enabled.
 *
 * Handles:
 * - WifiLock + partial WakeLock for reliable background operation
 * - Inline RemoteInput direct reply on message notifications
 * - Real looping call ringtone notification with Green Accept / Red Reject actions
 * - Auto-dismissal of notifications when opening the app or when calls end
 */
class RelayMeshService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var wifiLock: WifiManager.WifiLock? = null
    private var cpuWakeLock: PowerManager.WakeLock? = null
    private var listenersStarted = false
    private var lastNotifiedConnectedNodeId: String? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Respect user tapping Disconnect in the notification — never silently restart in background!
        if (intent == null && RelayEngineHolder.stoppedByUser) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        when (intent?.action) {
            ACTION_DISCONNECT_AND_STOP -> {
                disconnectAndShutdown()
                return START_NOT_STICKY
            }

            ACTION_ACCEPT_CALL -> {
                handleNotificationCallAction(intent, accepted = true)
                return START_STICKY
            }

            ACTION_DECLINE_CALL -> {
                handleNotificationCallAction(intent, accepted = false)
                return START_STICKY
            }

            ACTION_ACCEPT_REQUEST -> {
                handleNotificationRequestAction(intent, accepted = true)
                return START_STICKY
            }

            ACTION_REJECT_REQUEST -> {
                handleNotificationRequestAction(intent, accepted = false)
                return START_STICKY
            }

            ACTION_REPLY_MESSAGE -> {
                handleNotificationReplyAction(intent)
                return START_STICKY
            }

            ACTION_START -> {
                RelayEngineHolder.stoppedByUser = false
            }
        }

        val initialState = RelayEngineHolder.getEngine(applicationContext).state.value
        startInForegroundCompat(buildNotification(initialState))
        acquireKeepAliveLocks()

        if (!listenersStarted) {
            listenersStarted = true
            startEngineAndObservers()
        }

        return START_STICKY
    }

    private fun handleNotificationReplyAction(intent: Intent) {
        val chatId = intent.getStringExtra(EXTRA_OPEN_CHAT_ID).orEmpty()
        val replyText = RemoteInput.getResultsFromIntent(intent)
            ?.getCharSequence(KEY_REPLY_TEXT)
            ?.toString()
            ?.trim()
            .orEmpty()
        if (chatId.isBlank() || replyText.isBlank()) return

        val repository = RelayEngineHolder.getRepository(applicationContext)
        val profileStore = RelayEngineHolder.getProfileStore(applicationContext)
        val notifId = MESSAGE_NOTIFICATION_BASE + (chatId.hashCode() and 0x0FFF)

        serviceScope.launch {
            val profile = profileStore.profileFlow.first()
            val localId = profile.nodeId.ifBlank { profileStore.ensureNodeId() }
            val localName = profile.displayName.ifBlank { "OF Chat User" }

            repository.sendTextMessage(
                chatId = chatId,
                text = replyText,
                senderId = localId,
                senderName = localName,
            )

            // Update notification cleanly to confirm reply was sent, then dismissable
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            val repliedNotif = NotificationCompat.Builder(applicationContext, CHANNEL_ALERTS)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("Reply sent")
                .setContentText(replyText)
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .setTimeoutAfter(2_500L)
                .setContentIntent(buildOpenChatPendingIntent(chatId, notifId))
                .build()
            nm?.notify(notifId, repliedNotif)
            activeMessageNotifIds.remove(notifId)
        }
    }

    private fun handleNotificationCallAction(intent: Intent, accepted: Boolean) {
        stopCallRingtoneAndDismissNotification(applicationContext)
        RelayEngineHolder.activeIncomingCallId = null

        val callId = intent.getStringExtra(EXTRA_CALL_ID).orEmpty()
        val senderId = intent.getStringExtra(EXTRA_SENDER_ID).orEmpty()
        val senderName = intent.getStringExtra(EXTRA_SENDER_NAME).orEmpty().ifBlank { "OF Chat Peer" }
        val senderKey = intent.getStringExtra(EXTRA_SENDER_KEY).orEmpty()
        val senderAddr = intent.getStringExtra(EXTRA_SENDER_ADDR).orEmpty()
        val isVideo = intent.getBooleanExtra(EXTRA_IS_VIDEO, false)

        val repository = RelayEngineHolder.getRepository(applicationContext)
        val profileStore = RelayEngineHolder.getProfileStore(applicationContext)

        val packet = RelayPacket(
            packetId = "sig_notif_$callId",
            kind = PacketKind.CALL_INVITE,
            senderId = senderId,
            senderName = senderName,
            senderPublicKeyBase64 = senderKey,
            senderDeviceAddress = senderAddr,
            recipientId = "DIRECT",
            callId = callId,
            isVideoCall = isVideo,
            hopCount = 1,
            ttl = 1,
        )

        serviceScope.launch {
            val profile = profileStore.profileFlow.first()
            val localId = profile.nodeId.ifBlank { profileStore.ensureNodeId() }
            val localName = profile.displayName.ifBlank { "OF Chat User" }

            if (accepted) {
                repository.sendCallSignal(
                    kind = PacketKind.CALL_ACCEPT,
                    callId = callId,
                    senderId = localId,
                    senderName = localName,
                    recipientPeerId = senderId,
                    isVideo = isVideo,
                )
                RelayEngineHolder.pendingCallAction.value = Pair(packet, true)
                val openIntent = Intent(applicationContext, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                }
                runCatching { startActivity(openIntent) }
            } else {
                repository.sendCallSignal(
                    kind = PacketKind.CALL_REJECT,
                    callId = callId,
                    senderId = localId,
                    senderName = localName,
                    recipientPeerId = senderId,
                    isVideo = isVideo,
                )
                val chatId = repository.openOrCreatePeerChat(
                    peerId = senderId,
                    peerName = senderName,
                    deviceAddress = senderAddr,
                    peerPubKey = senderKey,
                    preferIncomingDisplayName = true,
                )
                repository.logCallEvent(chatId, localId, isVideo, 0, "Declined call")
                RelayEngineHolder.pendingCallAction.value = null
            }
        }
    }

    private fun handleNotificationRequestAction(intent: Intent, accepted: Boolean) {
        val senderId = intent.getStringExtra(EXTRA_SENDER_ID).orEmpty()
        val senderName = intent.getStringExtra(EXTRA_SENDER_NAME).orEmpty().ifBlank { "OF Chat Peer" }
        val senderKey = intent.getStringExtra(EXTRA_SENDER_KEY).orEmpty()
        val senderAddr = intent.getStringExtra(EXTRA_SENDER_ADDR).orEmpty()
        cancelRequestNotification(senderId)

        val engine = RelayEngineHolder.getEngine(applicationContext)
        val repository = RelayEngineHolder.getRepository(applicationContext)
        val requestStore = RelayEngineHolder.getRequestStore(applicationContext)

        serviceScope.launch {
            if (accepted) {
                // Explicitly unblocks the peer ONLY when the blocker taps Accept!
                RelayEngineHolder.getChatPrefsStore(applicationContext).unblock(senderId, senderAddr)
                requestStore.markAccepted(
                    peerId = senderId,
                    peerName = senderName,
                    deviceAddress = senderAddr,
                    publicKeyBase64 = senderKey,
                )
                engine.sendConnectionSignalSuspend(PacketKind.CONNECT_ACCEPT, senderId)
                val chatId = repository.openOrCreatePeerChat(
                    peerId = senderId,
                    peerName = senderName,
                    deviceAddress = senderAddr,
                    peerPubKey = senderKey,
                    preferIncomingDisplayName = true,
                )
                serviceScope.launch { repository.flushPendingOutboxForPeer(senderId, senderAddr) }
                val openIntent = Intent(applicationContext, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    putExtra(EXTRA_OPEN_CHAT_ID, chatId)
                }
                runCatching { startActivity(openIntent) }
            } else {
                requestStore.markRejected(
                    peerId = senderId,
                    peerName = senderName,
                    deviceAddress = senderAddr,
                    publicKeyBase64 = senderKey,
                )
                engine.sendConnectionSignalSuspend(PacketKind.CONNECT_REJECT, senderId)
            }
        }
    }

    private fun startEngineAndObservers() {
        val engine = RelayEngineHolder.getEngine(applicationContext)
        val repository = RelayEngineHolder.getRepository(applicationContext)
        val requestStore = RelayEngineHolder.getRequestStore(applicationContext)
        val chatPrefs = RelayEngineHolder.getChatPrefsStore(applicationContext)
        val profileStore = RelayEngineHolder.getProfileStore(applicationContext)
        val crypto = RelayEngineHolder.getCrypto(applicationContext)

        serviceScope.launch {
            repository.deduplicateChats()
            val nodeId = profileStore.ensureNodeId()
            val profile = profileStore.profileFlow.first()
            val avatarB64 = MediaHelper.encodeAvatarThumbnailBase64(profile.avatarUri)
            engine.start(
                nodeId = nodeId,
                displayName = profile.displayName.ifBlank { "OF Chat User" },
                publicKeyBase64 = crypto.getLocalPublicKeyBase64(),
                bio = profile.bio,
                avatarBase64 = avatarB64,
            )
        }

        serviceScope.launch {
            engine.incomingPackets.collect { packet ->
                if (chatPrefs.isBlocked(packet.senderId, packet.senderDeviceAddress)) return@collect
                if (!requestStore.isAccepted(packet.senderId, packet.senderDeviceAddress)) return@collect
                val info = repository.handleIncomingPacket(packet)
                val viewingThisChat = RelayEngineHolder.isAppInForeground &&
                    RelayEngineHolder.activeOpenChatId == info.chatId
                if (!RelayEngineHolder.isAppInForeground && !viewingThisChat) {
                    showIncomingMessageNotification(info.chatId, info.senderName, info.previewText)
                }
            }
        }

        serviceScope.launch {
            engine.incomingFileSignals.collect { signal ->
                if (chatPrefs.isBlocked(signal.senderId, signal.senderDeviceAddress)) return@collect
                if (!requestStore.isAccepted(signal.senderId, signal.senderDeviceAddress)) return@collect
                val completedInfo = repository.handleIncomingFileSignal(signal)
                if (completedInfo != null && !RelayEngineHolder.isAppInForeground) {
                    showIncomingMessageNotification(
                        completedInfo.chatId,
                        completedInfo.senderName,
                        completedInfo.previewText,
                    )
                }
            }
        }

        serviceScope.launch {
            engine.incomingReactions.collect { packet ->
                if (chatPrefs.isBlocked(packet.senderId, packet.senderDeviceAddress)) return@collect
                if (!requestStore.isAccepted(packet.senderId, packet.senderDeviceAddress)) return@collect
                val info = repository.handleIncomingReaction(packet)
                if (info != null && !RelayEngineHolder.isAppInForeground) {
                    showIncomingMessageNotification(info.chatId, info.senderName, info.previewText)
                }
            }
        }

        serviceScope.launch {
            engine.peerHandshakes.collect { handshake ->
                // Ignore dying packets from a peer the user just blocked while tearing down
                if (RelayEngineHolder.isPeerInBlockCooldown(handshake.nodeId, handshake.deviceAddress)) {
                    return@collect
                }

                val peerName = handshake.displayName.ifBlank { "OF Chat Peer" }
                val isBlocked = chatPrefs.isBlocked(handshake.nodeId, handshake.deviceAddress)

                requestStore.migratePeerKey(
                    nodeId = handshake.nodeId,
                    displayName = peerName,
                    deviceAddress = handshake.deviceAddress,
                    publicKeyBase64 = handshake.publicKeyBase64,
                )

                // Always keep profile photo & bio synced in Room (same row across LAN & Wi-Fi Direct!)
                val chatId = repository.handlePeerHandshake(handshake)

                if (isBlocked) {
                    // NEVER auto-accept or auto-unblock a blocked peer!
                    // Keep them blocked and require the blocker to explicitly tap Accept.
                    val existingReq = requestStore.findForPeer(handshake.nodeId, handshake.deviceAddress)
                    if (existingReq?.status != com.example.data.RequestStatus.PENDING_INCOMING) {
                        requestStore.upsertIncomingRequest(
                            peerId = handshake.nodeId,
                            peerName = peerName,
                            deviceAddress = handshake.deviceAddress,
                            publicKeyBase64 = handshake.publicKeyBase64,
                        )
                    }
                    showConnectionRequestNotification(
                        RelayPacket(
                            packetId = "blkreq_${handshake.nodeId}",
                            kind = PacketKind.CONNECT_REQUEST,
                            senderId = handshake.nodeId,
                            senderName = peerName,
                            senderPublicKeyBase64 = handshake.publicKeyBase64,
                            senderDeviceAddress = handshake.deviceAddress,
                            recipientId = "DIRECT",
                        ),
                    )
                    return@collect
                }

                if (handshake.transport == "LAN") {
                    // Over same-Wi-Fi router, already-accepted peers reconnect silently & flush outbox;
                    // new/pending peers wait for explicit CONNECT_REQUEST Accept/Reject!
                    if (requestStore.isAccepted(handshake.nodeId, handshake.deviceAddress)) {
                        cancelRequestNotification(handshake.nodeId)
                        serviceScope.launch {
                            repository.flushPendingOutboxForPeer(handshake.nodeId, handshake.deviceAddress)
                        }
                    }
                    return@collect
                }

                // For non-blocked Wi-Fi Direct peers, allowing the system Wi-Fi Direct popup approves automatically
                cancelRequestNotification(handshake.nodeId)
                requestStore.markAccepted(
                    peerId = handshake.nodeId,
                    peerName = peerName,
                    deviceAddress = handshake.deviceAddress,
                    publicKeyBase64 = handshake.publicKeyBase64,
                )
                engine.consumeConnectInitiatedByUs()

                serviceScope.launch {
                    repository.flushPendingOutboxForPeer(handshake.nodeId, handshake.deviceAddress)
                }
                if (!RelayEngineHolder.isAppInForeground && handshake.nodeId != lastNotifiedConnectedNodeId) {
                    lastNotifiedConnectedNodeId = handshake.nodeId
                    showConnectedNotification(chatId, peerName)
                } else if (handshake.nodeId != lastNotifiedConnectedNodeId) {
                    lastNotifiedConnectedNodeId = handshake.nodeId
                }
            }
        }

        serviceScope.launch {
            engine.incomingConnectionSignals.collect { signal ->
                if (RelayEngineHolder.isPeerInBlockCooldown(signal.senderId, signal.senderDeviceAddress)) {
                    return@collect
                }
                val peerName = signal.senderName.ifBlank { "OF Chat Peer" }
                val isBlocked = chatPrefs.isBlocked(signal.senderId, signal.senderDeviceAddress)
                val isLanTransport = engine.getPeerTransport(signal.senderId) == "LAN"

                when (signal.kind) {
                    PacketKind.CONNECT_REQUEST -> {
                        if (isBlocked) {
                            // Blocked peer sent a request: keep blocked & require blocker to Accept!
                            requestStore.upsertIncomingRequest(
                                peerId = signal.senderId,
                                peerName = peerName,
                                deviceAddress = signal.senderDeviceAddress,
                                publicKeyBase64 = signal.senderPublicKeyBase64,
                            )
                            showConnectionRequestNotification(signal)
                            return@collect
                        }

                        if (isLanTransport && !requestStore.isAccepted(signal.senderId, signal.senderDeviceAddress)) {
                            // Same-Wi-Fi request from a new peer asks Accept/Reject cleanly
                            requestStore.upsertIncomingRequest(
                                peerId = signal.senderId,
                                peerName = peerName,
                                deviceAddress = signal.senderDeviceAddress,
                                publicKeyBase64 = signal.senderPublicKeyBase64,
                            )
                            showConnectionRequestNotification(signal)
                            return@collect
                        }

                        // Wi-Fi Direct system permission was already granted or peer is already accepted
                        cancelRequestNotification(signal.senderId)
                        requestStore.markAccepted(
                            peerId = signal.senderId,
                            peerName = peerName,
                            deviceAddress = signal.senderDeviceAddress,
                            publicKeyBase64 = signal.senderPublicKeyBase64,
                        )
                        engine.sendConnectionSignalSuspend(PacketKind.CONNECT_ACCEPT, signal.senderId)
                        repository.openOrCreatePeerChat(
                            peerId = signal.senderId,
                            peerName = peerName,
                            deviceAddress = signal.senderDeviceAddress,
                            peerPubKey = signal.senderPublicKeyBase64,
                            preferIncomingDisplayName = true,
                        )
                        serviceScope.launch {
                            repository.flushPendingOutboxForPeer(signal.senderId, signal.senderDeviceAddress)
                        }
                    }

                    PacketKind.CONNECT_ACCEPT -> {
                        if (isBlocked) return@collect
                        cancelRequestNotification(signal.senderId)
                        requestStore.markAccepted(
                            peerId = signal.senderId,
                            peerName = peerName,
                            deviceAddress = signal.senderDeviceAddress,
                            publicKeyBase64 = signal.senderPublicKeyBase64,
                        )
                        val chatId = repository.openOrCreatePeerChat(
                            peerId = signal.senderId,
                            peerName = peerName,
                            deviceAddress = signal.senderDeviceAddress,
                            peerPubKey = signal.senderPublicKeyBase64,
                            preferIncomingDisplayName = true,
                        )
                        serviceScope.launch {
                            repository.flushPendingOutboxForPeer(signal.senderId, signal.senderDeviceAddress)
                        }
                        if (!RelayEngineHolder.isAppInForeground) {
                            showRequestDecisionNotification(
                                chatId = chatId,
                                title = "Accepted • $peerName",
                                body = "Tap to start chatting securely.",
                                openRequestsTab = false,
                                notificationId = REQUEST_NOTIFICATION_BASE + (signal.senderId.hashCode() and 0x0FFF),
                            )
                        }
                    }

                    PacketKind.CONNECT_REJECT -> {
                        if (isBlocked) return@collect
                        cancelRequestNotification(signal.senderId)
                        requestStore.markRejected(
                            peerId = signal.senderId,
                            peerName = peerName,
                            deviceAddress = signal.senderDeviceAddress,
                            publicKeyBase64 = signal.senderPublicKeyBase64,
                        )
                        if (!RelayEngineHolder.isAppInForeground) {
                            showRequestDecisionNotification(
                                chatId = null,
                                title = "Rejected • $peerName",
                                body = "$peerName rejected your connection request.",
                                openRequestsTab = true,
                                notificationId = REQUEST_NOTIFICATION_BASE + (signal.senderId.hashCode() and 0x0FFF),
                            )
                        }
                    }
                }
            }
        }

        serviceScope.launch {
            engine.incomingCallSignals.collect { signal ->
                when (signal.kind) {
                    PacketKind.CALL_INVITE -> {
                        if (chatPrefs.isBlocked(signal.senderId, signal.senderDeviceAddress) ||
                            !requestStore.isAccepted(signal.senderId, signal.senderDeviceAddress)
                        ) {
                            val profile = profileStore.profileFlow.first()
                            repository.sendCallSignal(
                                kind = PacketKind.CALL_REJECT,
                                callId = signal.callId,
                                senderId = profile.nodeId.ifBlank { profileStore.ensureNodeId() },
                                senderName = profile.displayName.ifBlank { "OF Chat User" },
                                recipientPeerId = signal.senderId,
                                isVideo = signal.isVideoCall,
                            )
                            return@collect
                        }
                        RelayEngineHolder.activeIncomingCallId = signal.callId
                        if (!RelayEngineHolder.isAppInForeground) {
                            showIncomingCallNotification(signal)
                        }
                    }

                    PacketKind.CALL_END, PacketKind.CALL_REJECT -> {
                        if (RelayEngineHolder.activeIncomingCallId == signal.callId ||
                            RelayEngineHolder.activeIncomingCallId != null
                        ) {
                            RelayEngineHolder.activeIncomingCallId = null
                        }
                        stopCallRingtoneAndDismissNotification(applicationContext)
                    }
                }
            }
        }

        serviceScope.launch {
            engine.deliveredAcks.collect { packetId ->
                repository.markMessageDelivered(packetId)
            }
        }

        serviceScope.launch {
            engine.incomingReadReceipts.collect { (senderId, upToTs) ->
                repository.handleIncomingReadReceipt(senderId, upToTs)
            }
        }

        serviceScope.launch {
            engine.state.collect { state ->
                if (!state.isConnected && state.connectedPeerTransports.isEmpty()) {
                    lastNotifiedConnectedNodeId = null
                    RelayEngineHolder.activeIncomingCallId = null
                    stopCallRingtoneAndDismissNotification(applicationContext)
                }
                if (!RelayEngineHolder.stoppedByUser) {
                    val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                    nm?.notify(NOTIFICATION_ID, buildNotification(state))
                }
            }
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        disconnectAndShutdown()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        stopCallRingtoneAndDismissNotification(applicationContext)
        releaseKeepAliveLocks()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun disconnectAndShutdown() {
        RelayEngineHolder.stoppedByUser = true
        listenersStarted = false
        stopCallRingtoneAndDismissNotification(applicationContext)
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        nm?.cancelAll()
        val engine = RelayEngineHolder.getEngine(applicationContext)
        engine.disconnectAndStop()
        releaseKeepAliveLocks()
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

        val lanCount = state.connectedPeerTransports.values.count { it == "LAN" }
        val hasAnyConnection = state.isConnected || state.connectedPeerTransports.isNotEmpty()
        val title = if (hasAnyConnection) {
            getString(R.string.notif_connected_title)
        } else {
            getString(R.string.notif_standby_title)
        }
        val body = when {
            state.isConnected && lanCount > 0 ->
                "${state.connectedPeerName ?: "Direct P2P"} + $lanCount Same Wi-Fi • Tap Disconnect to stop"
            state.isConnected ->
                "${state.connectedPeerName ?: state.connectedPeerSummary ?: "Direct P2P link active"} • Tap Disconnect to stop"
            lanCount > 0 ->
                "$lanCount peer(s) connected via Same Wi-Fi • Tap Disconnect to stop"
            state.socketServerActive ->
                "Wi-Fi Direct & Same Wi-Fi listener active in background"
            else ->
                "Tap to return to OF Chat"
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

    private fun buildOpenChatPendingIntent(chatId: String, requestCode: Int): PendingIntent {
        return PendingIntent.getActivity(
            this,
            requestCode,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_OPEN_CHAT_ID, chatId)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun showIncomingMessageNotification(chatId: String, senderName: String, preview: String) {
        val notifId = MESSAGE_NOTIFICATION_BASE + (chatId.hashCode() and 0x0FFF)
        val openChatIntent = buildOpenChatPendingIntent(chatId, notifId + 100)

        // Inline direct reply from notification shade
        val remoteInput = RemoteInput.Builder(KEY_REPLY_TEXT)
            .setLabel("Reply to $senderName…")
            .build()

        val replyIntent = Intent(this, RelayMeshService::class.java).apply {
            action = ACTION_REPLY_MESSAGE
            putExtra(EXTRA_OPEN_CHAT_ID, chatId)
        }
        val replyFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val replyPendingIntent = PendingIntent.getService(
            this,
            notifId + 300,
            replyIntent,
            replyFlags,
        )
        val replyAction = NotificationCompat.Action.Builder(
            0,
            getString(R.string.notif_action_reply),
            replyPendingIntent,
        )
            .addRemoteInput(remoteInput)
            .setAllowGeneratedReplies(true)
            .build()

        val notif = NotificationCompat.Builder(this, CHANNEL_ALERTS)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(senderName)
            .setContentText(preview)
            .setStyle(NotificationCompat.BigTextStyle().bigText(preview))
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setContentIntent(openChatIntent)
            .addAction(replyAction)
            .build()

        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        nm?.notify(notifId, notif)
        activeMessageNotifIds.add(notifId)
    }

    private fun showConnectedNotification(chatId: String, peerName: String) {
        val openChatIntent = buildOpenChatPendingIntent(chatId, (chatId.hashCode() and 0x7FFF) + 200)
        val notif = NotificationCompat.Builder(this, CHANNEL_ALERTS)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Connected • $peerName")
            .setContentText("Tap to open encrypted OF Chat")
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setContentIntent(openChatIntent)
            .build()

        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        nm?.notify(CONNECTED_NOTIFICATION_ID, notif)
    }

    private fun showIncomingCallNotification(signal: RelayPacket) {
        val callLabel = if (signal.isVideoCall) "Incoming video call" else "Incoming audio call"
        val peerName = signal.senderName.ifBlank { "OF Chat Peer" }

        val fullIntent = PendingIntent.getActivity(
            this,
            301,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val acceptIntent = PendingIntent.getService(
            this,
            302,
            Intent(this, RelayMeshService::class.java).apply {
                action = ACTION_ACCEPT_CALL
                putExtra(EXTRA_CALL_ID, signal.callId)
                putExtra(EXTRA_SENDER_ID, signal.senderId)
                putExtra(EXTRA_SENDER_NAME, peerName)
                putExtra(EXTRA_SENDER_KEY, signal.senderPublicKeyBase64)
                putExtra(EXTRA_SENDER_ADDR, signal.senderDeviceAddress)
                putExtra(EXTRA_IS_VIDEO, signal.isVideoCall)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val declineIntent = PendingIntent.getService(
            this,
            303,
            Intent(this, RelayMeshService::class.java).apply {
                action = ACTION_DECLINE_CALL
                putExtra(EXTRA_CALL_ID, signal.callId)
                putExtra(EXTRA_SENDER_ID, signal.senderId)
                putExtra(EXTRA_SENDER_NAME, peerName)
                putExtra(EXTRA_SENDER_KEY, signal.senderPublicKeyBase64)
                putExtra(EXTRA_SENDER_ADDR, signal.senderDeviceAddress)
                putExtra(EXTRA_IS_VIDEO, signal.isVideoCall)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val acceptLabel = SpannableString(getString(R.string.notif_action_accept)).apply {
            setSpan(ForegroundColorSpan(0xFF22C55E.toInt()), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        val declineLabel = SpannableString(getString(R.string.notif_action_reject)).apply {
            setSpan(ForegroundColorSpan(0xFFEF4444.toInt()), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }

        val builder = NotificationCompat.Builder(this, CHANNEL_CALLS)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(peerName)
            .setContentText(callLabel)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(true)
            .setContentIntent(fullIntent)
            .setFullScreenIntent(fullIntent, true)
            .setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE))
            .setVibrate(longArrayOf(0, 1000, 600, 1000, 600, 1000))

        // Android 12+ CallStyle natively renders bright RED Decline & GREEN Accept call buttons!
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val caller = Person.Builder()
                .setName(peerName)
                .setImportant(true)
                .build()
            builder.setStyle(
                NotificationCompat.CallStyle.forIncomingCall(caller, declineIntent, acceptIntent)
                    .setIsVideo(signal.isVideoCall),
            )
        } else {
            builder
                .addAction(0, declineLabel, declineIntent)
                .addAction(0, acceptLabel, acceptIntent)
        }

        val notif = builder.build().apply {
            flags = flags or Notification.FLAG_INSISTENT
        }

        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        nm?.notify(CALL_NOTIFICATION_ID, notif)
        startCallRingtone(applicationContext)
    }

    private fun showConnectionRequestNotification(signal: RelayPacket) {
        val peerName = signal.senderName.ifBlank { "OF Chat Peer" }
        val reqCode = (signal.senderId.hashCode() and 0x0FFF)
        val openRequestsIntent = PendingIntent.getActivity(
            this,
            600 + reqCode,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_OPEN_REQUESTS_TAB, true)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val acceptIntent = PendingIntent.getService(
            this,
            700 + reqCode,
            Intent(this, RelayMeshService::class.java).apply {
                action = ACTION_ACCEPT_REQUEST
                putExtra(EXTRA_SENDER_ID, signal.senderId)
                putExtra(EXTRA_SENDER_NAME, peerName)
                putExtra(EXTRA_SENDER_KEY, signal.senderPublicKeyBase64)
                putExtra(EXTRA_SENDER_ADDR, signal.senderDeviceAddress)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val rejectIntent = PendingIntent.getService(
            this,
            800 + reqCode,
            Intent(this, RelayMeshService::class.java).apply {
                action = ACTION_REJECT_REQUEST
                putExtra(EXTRA_SENDER_ID, signal.senderId)
                putExtra(EXTRA_SENDER_NAME, peerName)
                putExtra(EXTRA_SENDER_KEY, signal.senderPublicKeyBase64)
                putExtra(EXTRA_SENDER_ADDR, signal.senderDeviceAddress)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val acceptLabel = SpannableString(getString(R.string.notif_action_accept)).apply {
            setSpan(ForegroundColorSpan(0xFF22C55E.toInt()), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        val rejectLabel = SpannableString(getString(R.string.notif_action_reject)).apply {
            setSpan(ForegroundColorSpan(0xFFEF4444.toInt()), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }

        val notif = NotificationCompat.Builder(this, CHANNEL_ALERTS)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Connection Request")
            .setContentText("$peerName wants to chat on OF Chat")
            .setStyle(NotificationCompat.BigTextStyle().bigText("$peerName wants to connect and chat with you. Accept to allow messages and calls."))
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_SOCIAL)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setContentIntent(openRequestsIntent)
            .addAction(0, rejectLabel, rejectIntent)
            .addAction(0, acceptLabel, acceptIntent)
            .build()

        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        nm?.notify(REQUEST_NOTIFICATION_BASE + reqCode, notif)
    }

    private fun showRequestDecisionNotification(
        chatId: String?,
        title: String,
        body: String,
        openRequestsTab: Boolean,
        notificationId: Int,
    ) {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (!chatId.isNullOrBlank()) putExtra(EXTRA_OPEN_CHAT_ID, chatId)
            if (openRequestsTab) putExtra(EXTRA_OPEN_REQUESTS_TAB, true)
        }
        val pi = PendingIntent.getActivity(
            this,
            notificationId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notif = NotificationCompat.Builder(this, CHANNEL_ALERTS)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setContentIntent(pi)
            .build()

        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        nm?.notify(notificationId, notif)
    }

    private fun cancelRequestNotification(peerId: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        nm?.cancel(REQUEST_NOTIFICATION_BASE + (peerId.hashCode() and 0x0FFF))
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return

            val keepAliveChannel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notif_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = getString(R.string.notif_channel_desc)
                setShowBadge(false)
            }

            val alertsChannel = NotificationChannel(
                CHANNEL_ALERTS,
                getString(R.string.notif_alerts_channel_name),
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = getString(R.string.notif_alerts_channel_desc)
                enableVibration(true)
                lockscreenVisibility = Notification.VISIBILITY_PRIVATE
            }

            val ringtoneUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            val ringtoneAttrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val callsChannel = NotificationChannel(
                CHANNEL_CALLS,
                getString(R.string.notif_calls_channel_name),
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = getString(R.string.notif_calls_channel_desc)
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 1000, 600, 1000)
                setSound(ringtoneUri, ringtoneAttrs)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }

            nm.createNotificationChannel(keepAliveChannel)
            nm.createNotificationChannel(alertsChannel)
            nm.createNotificationChannel(callsChannel)
        }
    }

    private fun acquireKeepAliveLocks() {
        if (wifiLock?.isHeld != true) {
            val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            val lockMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                WifiManager.WIFI_MODE_FULL_LOW_LATENCY
            } else {
                @Suppress("DEPRECATION")
                WifiManager.WIFI_MODE_FULL_HIGH_PERF
            }
            wifiLock = runCatching {
                wm?.createWifiLock(lockMode, "OFChat:KeepAliveLock")?.apply {
                    setReferenceCounted(false)
                    acquire()
                }
            }.getOrNull()
        }

        if (cpuWakeLock?.isHeld != true) {
            val pm = applicationContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
            cpuWakeLock = runCatching {
                pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "OFChat:SocketKeepAlive")?.apply {
                    setReferenceCounted(false)
                    // 4-hour renewable safety cap
                    acquire(4 * 60 * 60 * 1000L)
                }
            }.getOrNull()
        }
    }

    private fun releaseKeepAliveLocks() {
        runCatching {
            if (wifiLock?.isHeld == true) wifiLock?.release()
        }
        wifiLock = null
        runCatching {
            if (cpuWakeLock?.isHeld == true) cpuWakeLock?.release()
        }
        cpuWakeLock = null
    }

    companion object {
        const val CHANNEL_ID = "relay_mesh_keepalive"
        const val CHANNEL_ALERTS = "ofchat_alerts"
        const val CHANNEL_CALLS = "ofchat_incoming_calls"
        const val NOTIFICATION_ID = 4789
        const val CALL_NOTIFICATION_ID = 4790
        const val CONNECTED_NOTIFICATION_ID = 4791
        const val MESSAGE_NOTIFICATION_BASE = 5000
        const val REQUEST_NOTIFICATION_BASE = 6000

        const val ACTION_START = "com.example.p2p.action.START_RELAY"
        const val ACTION_DISCONNECT_AND_STOP = "com.example.p2p.action.DISCONNECT_STOP"
        const val ACTION_ACCEPT_CALL = "com.example.p2p.action.ACCEPT_CALL"
        const val ACTION_DECLINE_CALL = "com.example.p2p.action.DECLINE_CALL"
        const val ACTION_ACCEPT_REQUEST = "com.example.p2p.action.ACCEPT_REQUEST"
        const val ACTION_REJECT_REQUEST = "com.example.p2p.action.REJECT_REQUEST"
        const val ACTION_REPLY_MESSAGE = "com.example.p2p.action.REPLY_MESSAGE"

        const val KEY_REPLY_TEXT = "key_reply_text"

        const val EXTRA_OPEN_CHAT_ID = "extra_open_chat_id"
        const val EXTRA_OPEN_REQUESTS_TAB = "extra_open_requests_tab"
        const val EXTRA_CALL_ID = "extra_call_id"
        const val EXTRA_SENDER_ID = "extra_sender_id"
        const val EXTRA_SENDER_NAME = "extra_sender_name"
        const val EXTRA_SENDER_KEY = "extra_sender_key"
        const val EXTRA_SENDER_ADDR = "extra_sender_addr"
        const val EXTRA_IS_VIDEO = "extra_is_video"

        @Volatile
        private var activeRingtone: Ringtone? = null

        private val activeMessageNotifIds = java.util.Collections.synchronizedSet(mutableSetOf<Int>())

        private fun startCallRingtone(context: Context) {
            stopCallRingtone()
            runCatching {
                val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                val rt = RingtoneManager.getRingtone(context, uri)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    rt.isLooping = true
                }
                rt.play()
                activeRingtone = rt
            }
        }

        fun stopCallRingtone() {
            runCatching { activeRingtone?.stop() }
            activeRingtone = null
        }

        fun stopCallRingtoneAndDismissNotification(context: Context) {
            stopCallRingtone()
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.cancel(CALL_NOTIFICATION_ID)
        }

        fun cancelMessageNotification(context: Context, chatId: String) {
            val notifId = MESSAGE_NOTIFICATION_BASE + (chatId.hashCode() and 0x0FFF)
            activeMessageNotifIds.remove(notifId)
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.cancel(notifId)
        }

        /** Called when user opens/resumes OF Chat — dismisses all popups & ringing immediately. */
        fun cancelActiveAlertsOnForeground(context: Context) {
            stopCallRingtoneAndDismissNotification(context)
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            nm.cancel(CONNECTED_NOTIFICATION_ID)
            synchronized(activeMessageNotifIds) {
                activeMessageNotifIds.forEach { nm.cancel(it) }
                activeMessageNotifIds.clear()
            }
        }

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
