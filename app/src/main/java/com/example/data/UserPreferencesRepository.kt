package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.userPreferencesDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "mes_idee_prefs",
)

data class UserPreferences(
    val onboardingCompleted: Boolean = false,
    val pseudo: String = "",
    val nostrEnabled: Boolean = false,
    val nostrPrivKeyHex: String = "",
    val lastNostrSyncAt: Long = 0L,
)

class UserPreferencesRepository(private val context: Context) {

    private object Keys {
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        val PSEUDO = stringPreferencesKey("pseudo")
        val NOSTR_ENABLED = booleanPreferencesKey("nostr_enabled")
        val NOSTR_PRIV_KEY_HEX = stringPreferencesKey("nostr_priv_key_hex")
        val LAST_NOSTR_SYNC_AT = longPreferencesKey("last_nostr_sync_at")
    }

    val preferences: Flow<UserPreferences> = context.userPreferencesDataStore.data.map { prefs ->
        UserPreferences(
            onboardingCompleted = prefs[Keys.ONBOARDING_COMPLETED] ?: false,
            pseudo = prefs[Keys.PSEUDO] ?: "",
            nostrEnabled = prefs[Keys.NOSTR_ENABLED] ?: false,
            nostrPrivKeyHex = prefs[Keys.NOSTR_PRIV_KEY_HEX] ?: "",
            lastNostrSyncAt = prefs[Keys.LAST_NOSTR_SYNC_AT] ?: 0L,
        )
    }

    suspend fun completeOnboarding(
        pseudo: String,
        nostrEnabled: Boolean,
        nostrPrivKeyHex: String,
    ) {
        context.userPreferencesDataStore.edit { prefs ->
            prefs[Keys.ONBOARDING_COMPLETED] = true
            prefs[Keys.PSEUDO] = pseudo.trim()
            prefs[Keys.NOSTR_ENABLED] = nostrEnabled
            if (nostrPrivKeyHex.isNotBlank()) {
                prefs[Keys.NOSTR_PRIV_KEY_HEX] = nostrPrivKeyHex
            }
        }
    }

    suspend fun updatePseudo(pseudo: String) {
        context.userPreferencesDataStore.edit { prefs ->
            prefs[Keys.PSEUDO] = pseudo.trim()
        }
    }

    suspend fun setNostrConfig(enabled: Boolean, privKeyHex: String) {
        context.userPreferencesDataStore.edit { prefs ->
            prefs[Keys.NOSTR_ENABLED] = enabled
            if (privKeyHex.isNotBlank()) {
                prefs[Keys.NOSTR_PRIV_KEY_HEX] = privKeyHex
            }
        }
    }

    suspend fun updateLastNostrSync(timestamp: Long = System.currentTimeMillis()) {
        context.userPreferencesDataStore.edit { prefs ->
            prefs[Keys.LAST_NOSTR_SYNC_AT] = timestamp
        }
    }
}
