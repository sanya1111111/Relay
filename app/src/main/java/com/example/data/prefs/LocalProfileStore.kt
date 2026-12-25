package com.example.data.prefs

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

private val Context.relayDataStore by preferencesDataStore(name = "relay_profile_prefs")

@Immutable
data class LocalProfile(
    val onboardingCompleted: Boolean = false,
    val nodeId: String = "",
    val displayName: String = "",
    val bio: String = "",
    val avatarUri: String? = null,
    val relayServiceEnabled: Boolean = true,
    val lastBackupMillis: Long = 0L,
) {
    val monogram: String
        get() = displayName.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "R"
}

class LocalProfileStore(private val context: Context) {
    private object Keys {
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        val NODE_ID = stringPreferencesKey("node_id")
        val DISPLAY_NAME = stringPreferencesKey("display_name")
        val BIO = stringPreferencesKey("bio")
        val AVATAR_URI = stringPreferencesKey("avatar_uri")
        val RELAY_ENABLED = booleanPreferencesKey("relay_service_enabled")
        val LAST_BACKUP = longPreferencesKey("last_backup_millis")
    }

    val profileFlow: Flow<LocalProfile> = context.relayDataStore.data.map { prefs ->
        LocalProfile(
            onboardingCompleted = prefs[Keys.ONBOARDING_COMPLETED] ?: false,
            nodeId = prefs[Keys.NODE_ID] ?: "",
            displayName = prefs[Keys.DISPLAY_NAME] ?: "",
            bio = prefs[Keys.BIO] ?: "",
            avatarUri = prefs[Keys.AVATAR_URI],
            relayServiceEnabled = prefs[Keys.RELAY_ENABLED] ?: true,
            lastBackupMillis = prefs[Keys.LAST_BACKUP] ?: 0L,
        )
    }

    suspend fun ensureNodeId(): String {
        var assigned = ""
        context.relayDataStore.edit { prefs ->
            val existing = prefs[Keys.NODE_ID]
            if (existing.isNullOrBlank()) {
                val created = "node-" + UUID.randomUUID().toString().replace("-", "").take(10)
                prefs[Keys.NODE_ID] = created
                assigned = created
            } else {
                assigned = existing
            }
        }
        return assigned
    }

    suspend fun saveProfile(displayName: String, bio: String, avatarUri: String?) {
        context.relayDataStore.edit { prefs ->
            if (prefs[Keys.NODE_ID].isNullOrBlank()) {
                prefs[Keys.NODE_ID] = "node-" + UUID.randomUUID().toString().replace("-", "").take(10)
            }
            prefs[Keys.DISPLAY_NAME] = displayName.trim()
            prefs[Keys.BIO] = bio.trim()
            if (avatarUri.isNullOrBlank()) {
                prefs.remove(Keys.AVATAR_URI)
            } else {
                prefs[Keys.AVATAR_URI] = avatarUri
            }
            prefs[Keys.ONBOARDING_COMPLETED] = true
        }
    }

    suspend fun setRelayEnabled(enabled: Boolean) {
        context.relayDataStore.edit { prefs ->
            prefs[Keys.RELAY_ENABLED] = enabled
        }
    }

    suspend fun updateLastBackup(timestampMillis: Long) {
        context.relayDataStore.edit { prefs ->
            prefs[Keys.LAST_BACKUP] = timestampMillis
        }
    }

    suspend fun restoreProfileFromBackup(displayName: String, bio: String, nodeId: String?) {
        context.relayDataStore.edit { prefs ->
            if (!nodeId.isNullOrBlank()) prefs[Keys.NODE_ID] = nodeId
            if (displayName.isNotBlank()) prefs[Keys.DISPLAY_NAME] = displayName.trim()
            prefs[Keys.BIO] = bio.trim()
            prefs[Keys.ONBOARDING_COMPLETED] = true
        }
    }
}
