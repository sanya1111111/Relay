package com.example.data

import android.content.Context
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

enum class RequestStatus {
    PENDING_INCOMING,
    PENDING_OUTGOING,
    ACCEPTED,
    REJECTED,
}

@Immutable
data class ConnectionRequestItem(
    val peerId: String,
    val peerName: String,
    val deviceAddress: String = "",
    val publicKeyBase64: String = "",
    val status: RequestStatus,
    val timestampMillis: Long = System.currentTimeMillis(),
)

/**
 * Lightweight persisted store for peer connection requests and Accept/Reject approval statuses.
 * Backed by SharedPreferences JSON so no Room schema migration or database wipe is required,
 * and both [com.example.p2p.RelayMeshService] and [com.example.ui.RelayViewModel] share live state.
 */
class ConnectionRequestStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val lock = Any()
    private val itemsByPeerId = LinkedHashMap<String, ConnectionRequestItem>()

    private val _requests = MutableStateFlow<List<ConnectionRequestItem>>(emptyList())
    val requests: StateFlow<List<ConnectionRequestItem>> = _requests.asStateFlow()

    init {
        loadFromPrefs()
    }

    fun upsertIncomingRequest(
        peerId: String,
        peerName: String,
        deviceAddress: String,
        publicKeyBase64: String,
    ): ConnectionRequestItem = updateItem(
        peerId = peerId,
        peerName = peerName,
        deviceAddress = deviceAddress,
        publicKeyBase64 = publicKeyBase64,
        status = RequestStatus.PENDING_INCOMING,
    )

    fun upsertOutgoingRequest(
        peerId: String,
        peerName: String,
        deviceAddress: String,
        publicKeyBase64: String = "",
    ): ConnectionRequestItem = updateItem(
        peerId = peerId,
        peerName = peerName,
        deviceAddress = deviceAddress,
        publicKeyBase64 = publicKeyBase64,
        status = RequestStatus.PENDING_OUTGOING,
    )

    fun markAccepted(
        peerId: String,
        peerName: String = "",
        deviceAddress: String = "",
        publicKeyBase64: String = "",
    ): ConnectionRequestItem = updateItem(
        peerId = peerId,
        peerName = peerName,
        deviceAddress = deviceAddress,
        publicKeyBase64 = publicKeyBase64,
        status = RequestStatus.ACCEPTED,
    )

    fun markRejected(
        peerId: String,
        peerName: String = "",
        deviceAddress: String = "",
        publicKeyBase64: String = "",
    ): ConnectionRequestItem = updateItem(
        peerId = peerId,
        peerName = peerName,
        deviceAddress = deviceAddress,
        publicKeyBase64 = publicKeyBase64,
        status = RequestStatus.REJECTED,
    )

    fun remove(peerId: String) {
        synchronized(lock) {
            if (itemsByPeerId.remove(peerId) != null) {
                publishAndPersistLocked()
            }
        }
    }

    /** Merges any temporary `p2p_<MAC>` entry into the canonical `node-*` peerId on handshake. */
    fun migratePeerKey(
        nodeId: String,
        displayName: String,
        deviceAddress: String,
        publicKeyBase64: String,
    ) {
        if (nodeId.isBlank()) return
        val cleanAddr = cleanMac(deviceAddress)
        synchronized(lock) {
            val matchingOldKeys = itemsByPeerId.values
                .filter { item ->
                    item.peerId != nodeId &&
                        item.peerId.startsWith("p2p_") &&
                        cleanAddr != null &&
                        cleanMac(item.deviceAddress)?.equals(cleanAddr, ignoreCase = true) == true
                }
                .map { it.peerId }

            if (matchingOldKeys.isEmpty()) {
                val existing = itemsByPeerId[nodeId]
                if (existing != null) {
                    val updated = existing.copy(
                        peerName = displayName.ifBlank { existing.peerName },
                        deviceAddress = cleanAddr ?: existing.deviceAddress,
                        publicKeyBase64 = publicKeyBase64.ifBlank { existing.publicKeyBase64 },
                    )
                    if (updated != existing) {
                        itemsByPeerId[nodeId] = updated
                        publishAndPersistLocked()
                    }
                }
                return
            }

            var base = itemsByPeerId[nodeId]
            for (oldKey in matchingOldKeys) {
                val old = itemsByPeerId.remove(oldKey) ?: continue
                if (base == null) {
                    base = old.copy(
                        peerId = nodeId,
                        peerName = displayName.ifBlank { old.peerName },
                        deviceAddress = cleanAddr ?: old.deviceAddress,
                        publicKeyBase64 = publicKeyBase64.ifBlank { old.publicKeyBase64 },
                    )
                } else {
                    val keepOldStatus = base.status != RequestStatus.ACCEPTED && old.status == RequestStatus.ACCEPTED
                    base = base.copy(
                        peerName = displayName.ifBlank { base.peerName.ifBlank { old.peerName } },
                        deviceAddress = cleanAddr ?: base.deviceAddress.ifBlank { old.deviceAddress },
                        publicKeyBase64 = publicKeyBase64.ifBlank { base.publicKeyBase64.ifBlank { old.publicKeyBase64 } },
                        status = if (keepOldStatus) old.status else base.status,
                    )
                }
            }
            if (base != null) {
                itemsByPeerId[nodeId] = base
            }
            publishAndPersistLocked()
        }
    }

    fun findForPeer(peerId: String, deviceAddress: String = ""): ConnectionRequestItem? {
        val cleanAddr = cleanMac(deviceAddress)
        synchronized(lock) {
            if (peerId.isNotBlank()) {
                itemsByPeerId[peerId]?.let { return it }
            }
            if (cleanAddr != null) {
                itemsByPeerId.values.firstOrNull {
                    cleanMac(it.deviceAddress)?.equals(cleanAddr, ignoreCase = true) == true
                }?.let { return it }
            }
            return null
        }
    }

    fun getStatus(peerId: String, deviceAddress: String = ""): RequestStatus? =
        findForPeer(peerId, deviceAddress)?.status

    fun isAccepted(peerId: String, deviceAddress: String = ""): Boolean =
        getStatus(peerId, deviceAddress) == RequestStatus.ACCEPTED

    fun pendingIncomingCount(): Int =
        _requests.value.count { it.status == RequestStatus.PENDING_INCOMING }

    private fun updateItem(
        peerId: String,
        peerName: String,
        deviceAddress: String,
        publicKeyBase64: String,
        status: RequestStatus,
    ): ConnectionRequestItem {
        val cleanAddr = cleanMac(deviceAddress).orEmpty()
        val key = peerId.ifBlank {
            if (cleanAddr.isNotBlank()) "p2p_${cleanAddr.replace(":", "")}" else "unknown_${System.currentTimeMillis()}"
        }
        synchronized(lock) {
            val existing = itemsByPeerId[key]
                ?: if (cleanAddr.isNotBlank()) {
                    itemsByPeerId.values.firstOrNull {
                        cleanMac(it.deviceAddress)?.equals(cleanAddr, ignoreCase = true) == true
                    }?.also { found ->
                        if (found.peerId != key) itemsByPeerId.remove(found.peerId)
                    }
                } else null

            val updated = ConnectionRequestItem(
                peerId = key,
                peerName = peerName.ifBlank { existing?.peerName.orEmpty().ifBlank { "OF Chat Peer" } },
                deviceAddress = cleanAddr.ifBlank { existing?.deviceAddress.orEmpty() },
                publicKeyBase64 = publicKeyBase64.ifBlank { existing?.publicKeyBase64.orEmpty() },
                status = status,
                timestampMillis = System.currentTimeMillis(),
            )
            itemsByPeerId[key] = updated
            publishAndPersistLocked()
            return updated
        }
    }

    private fun publishAndPersistLocked() {
        val sorted = itemsByPeerId.values.sortedByDescending { it.timestampMillis }
        _requests.value = sorted
        val arr = JSONArray()
        for (item in sorted) {
            arr.put(
                JSONObject().apply {
                    put("peerId", item.peerId)
                    put("peerName", item.peerName)
                    put("deviceAddress", item.deviceAddress)
                    put("publicKeyBase64", item.publicKeyBase64)
                    put("status", item.status.name)
                    put("timestampMillis", item.timestampMillis)
                },
            )
        }
        prefs.edit().putString(KEY_REQUESTS_JSON, arr.toString()).apply()
    }

    private fun loadFromPrefs() {
        val raw = prefs.getString(KEY_REQUESTS_JSON, null).orEmpty()
        if (raw.isBlank()) return
        runCatching {
            val arr = JSONArray(raw)
            synchronized(lock) {
                itemsByPeerId.clear()
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val peerId = obj.optString("peerId").takeIf { it.isNotBlank() } ?: continue
                    val statusName = obj.optString("status")
                    val status = RequestStatus.entries.firstOrNull { it.name == statusName } ?: continue
                    itemsByPeerId[peerId] = ConnectionRequestItem(
                        peerId = peerId,
                        peerName = obj.optString("peerName", "OF Chat Peer"),
                        deviceAddress = obj.optString("deviceAddress"),
                        publicKeyBase64 = obj.optString("publicKeyBase64"),
                        status = status,
                        timestampMillis = obj.optLong("timestampMillis", System.currentTimeMillis()),
                    )
                }
                _requests.value = itemsByPeerId.values.sortedByDescending { it.timestampMillis }
            }
        }
    }

    private fun cleanMac(addr: String?): String? {
        val trimmed = addr?.trim().orEmpty()
        return if (trimmed.isBlank() || trimmed == "02:00:00:00:00:00") null else trimmed
    }

    companion object {
        private const val PREFS_NAME = "ofchat_connection_requests"
        private const val KEY_REQUESTS_JSON = "requests_json"
    }
}
