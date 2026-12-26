package com.example.p2p

import android.content.Context
import com.example.crypto.E2eeCryptoManager
import com.example.data.ChatPrefsStore
import com.example.data.ConnectionRequestStore
import com.example.data.MessageMetaStore
import com.example.data.RelayRepository
import com.example.data.db.AppDatabase
import com.example.data.prefs.LocalProfileStore
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

@Immutable
data class TransferProgress(
    val messageId: String,
    val bytesTransferred: Long,
    val totalBytes: Long,
    val percent: Int,
    val isOutgoing: Boolean,
    val isComplete: Boolean = false,
)

/**
 * Application-scoped holder ensuring the ViewModel and [RelayMeshService] share the exact same
 * live [WifiDirectRelayEngine], [MediaStreamEngine], [ConnectionRequestStore], [MessageMetaStore],
 * and Room-backed [RelayRepository].
 */
object RelayEngineHolder {

    @Volatile
    private var engineInstance: WifiDirectRelayEngine? = null

    @Volatile
    private var repositoryInstance: RelayRepository? = null

    @Volatile
    private var profileStoreInstance: LocalProfileStore? = null

    @Volatile
    private var cryptoInstance: E2eeCryptoManager? = null

    @Volatile
    private var mediaEngineInstance: MediaStreamEngine? = null

    @Volatile
    private var requestStoreInstance: ConnectionRequestStore? = null

    @Volatile
    private var messageMetaStoreInstance: MessageMetaStore? = null

    @Volatile
    private var chatPrefsStoreInstance: ChatPrefsStore? = null

    @Volatile
    var isAppInForeground: Boolean = false

    @Volatile
    var activeOpenChatId: String? = null

    @Volatile
    var stoppedByUser: Boolean = false

    @Volatile
    var isRequestsTabVisible: Boolean = false

    @Volatile
    var activeIncomingCallId: String? = null

    private val blockCooldownUntilMs = java.util.concurrent.ConcurrentHashMap<String, Long>()

    fun markPeerBlockedNow(peerId: String?, deviceAddress: String?) {
        val until = System.currentTimeMillis() + 6_000L
        if (!peerId.isNullOrBlank()) blockCooldownUntilMs[peerId.trim()] = until
        if (!deviceAddress.isNullOrBlank() && deviceAddress != "02:00:00:00:00:00") {
            blockCooldownUntilMs[deviceAddress.trim().lowercase()] = until
        }
    }

    fun isPeerInBlockCooldown(peerId: String?, deviceAddress: String?): Boolean {
        val now = System.currentTimeMillis()
        val pidUntil = peerId?.trim()?.let { blockCooldownUntilMs[it] } ?: 0L
        val addrUntil = deviceAddress?.trim()?.lowercase()?.let { blockCooldownUntilMs[it] } ?: 0L
        return pidUntil > now || addrUntil > now
    }

    @Volatile
    var openChatIdFromNotification: MutableStateFlow<String?> = MutableStateFlow(null)

    @Volatile
    var openRequestsTabFromNotification: MutableStateFlow<Boolean> = MutableStateFlow(false)

    @Volatile
    var pendingCallAction: MutableStateFlow<Pair<RelayPacket, Boolean>?> = MutableStateFlow(null)

    val transferProgress: MutableStateFlow<Map<String, TransferProgress>> = MutableStateFlow(emptyMap())

    fun updateTransferProgress(progress: TransferProgress) {
        transferProgress.update { current -> current + (progress.messageId to progress) }
    }

    fun clearTransferProgress(messageId: String) {
        transferProgress.update { current ->
            if (current.containsKey(messageId)) current - messageId else current
        }
    }

    fun getMediaEngine(): MediaStreamEngine {
        return mediaEngineInstance ?: synchronized(this) {
            mediaEngineInstance ?: MediaStreamEngine().also { mediaEngineInstance = it }
        }
    }

    fun getRequestStore(context: Context): ConnectionRequestStore {
        val appCtx = context.applicationContext
        return requestStoreInstance ?: synchronized(this) {
            requestStoreInstance ?: ConnectionRequestStore(appCtx).also { requestStoreInstance = it }
        }
    }

    fun getMessageMetaStore(context: Context): MessageMetaStore {
        val appCtx = context.applicationContext
        return messageMetaStoreInstance ?: synchronized(this) {
            messageMetaStoreInstance ?: MessageMetaStore(appCtx).also { messageMetaStoreInstance = it }
        }
    }

    fun getChatPrefsStore(context: Context): ChatPrefsStore {
        val appCtx = context.applicationContext
        return chatPrefsStoreInstance ?: synchronized(this) {
            chatPrefsStoreInstance ?: ChatPrefsStore(appCtx).also { chatPrefsStoreInstance = it }
        }
    }

    fun getEngine(context: Context): WifiDirectRelayEngine {
        val appCtx = context.applicationContext
        return engineInstance ?: synchronized(this) {
            engineInstance ?: WifiDirectRelayEngine(appCtx).also { engineInstance = it }
        }
    }

    fun getProfileStore(context: Context): LocalProfileStore {
        val appCtx = context.applicationContext
        return profileStoreInstance ?: synchronized(this) {
            profileStoreInstance ?: LocalProfileStore(appCtx).also { profileStoreInstance = it }
        }
    }

    fun getCrypto(context: Context): E2eeCryptoManager {
        val appCtx = context.applicationContext
        return cryptoInstance ?: synchronized(this) {
            cryptoInstance ?: E2eeCryptoManager(appCtx).also { cryptoInstance = it }
        }
    }

    fun getRepository(context: Context): RelayRepository {
        val appCtx = context.applicationContext
        return repositoryInstance ?: synchronized(this) {
            repositoryInstance ?: RelayRepository(
                context = appCtx,
                dao = AppDatabase.getInstance(appCtx).relayDao(),
                profileStore = getProfileStore(appCtx),
                crypto = getCrypto(appCtx),
                p2pEngine = getEngine(appCtx),
            ).also { repositoryInstance = it }
        }
    }
}
