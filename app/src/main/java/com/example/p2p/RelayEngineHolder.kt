package com.example.p2p

import android.content.Context
import com.example.crypto.E2eeCryptoManager
import com.example.data.RelayRepository
import com.example.data.db.AppDatabase
import com.example.data.prefs.LocalProfileStore
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Application-scoped holder ensuring the ViewModel and [RelayMeshService] share the exact same
 * live [WifiDirectRelayEngine], [MediaStreamEngine], and Room-backed [RelayRepository].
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
    var isAppInForeground: Boolean = false

    @Volatile
    var openChatIdFromNotification: MutableStateFlow<String?> = MutableStateFlow(null)

    @Volatile
    var pendingCallAction: MutableStateFlow<Pair<RelayPacket, Boolean>?> = MutableStateFlow(null)

    fun getMediaEngine(): MediaStreamEngine {
        return mediaEngineInstance ?: synchronized(this) {
            mediaEngineInstance ?: MediaStreamEngine().also { mediaEngineInstance = it }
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
