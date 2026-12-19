package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.userPreferencesDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "mes_idee_prefs",
)

enum class SyncFrequency(
    val storageKey: String,
    val intervalHours: Long?,
) {
    ON_NOTE_SAVE(storageKey = "on_note_save", intervalHours = null),
    HOURLY(storageKey = "hourly", intervalHours = 1L),
    EVERY_6_HOURS(storageKey = "every_6_hours", intervalHours = 6L),
    DAILY(storageKey = "daily", intervalHours = 24L);

    val intervalMillis: Long?
        get() = intervalHours?.let { it * 60L * 60L * 1000L }

    companion object {
        fun fromStorageKey(key: String?): SyncFrequency =
            entries.firstOrNull { it.storageKey == key } ?: ON_NOTE_SAVE
    }
}

data class UserPreferences(
    val onboardingCompleted: Boolean = false,
    val pseudo: String = "",
    val nostrEnabled: Boolean = false,
    val nostrPrivKeyHex: String = "",
    val lastNostrSyncAt: Long = 0L,
    val syncFrequency: SyncFrequency = SyncFrequency.ON_NOTE_SAVE,
    val nostrCustomRelay: String = "",
    val dismissedUpdateVersion: String = "",
    val autoUpdateEnabled: Boolean = true,
    val reminderHour: Int = 9,
    val reminderMinute: Int = 0,
    val cloudedAutoBackupAllowed: Boolean = false,
    val lastCloudedBackupAt: Long = 0L,
)

class UserPreferencesRepository(private val context: Context) {

    private object Keys {
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        val PSEUDO = stringPreferencesKey("pseudo")
        val NOSTR_ENABLED = booleanPreferencesKey("nostr_enabled")
        val NOSTR_PRIV_KEY_HEX = stringPreferencesKey("nostr_priv_key_hex")
        val LAST_NOSTR_SYNC_AT = longPreferencesKey("last_nostr_sync_at")
        val SYNC_FREQUENCY = stringPreferencesKey("nostr_sync_frequency")
        val NOSTR_CUSTOM_RELAY = stringPreferencesKey("nostr_custom_relay")
        val DISMISSED_UPDATE_VERSION = stringPreferencesKey("dismissed_update_version")
        val AUTO_UPDATE_ENABLED = booleanPreferencesKey("auto_update_enabled")
        val REMINDER_HOUR = intPreferencesKey("reminder_hour")
        val REMINDER_MINUTE = intPreferencesKey("reminder_minute")
        val CLOUDED_AUTO_BACKUP_ALLOWED = booleanPreferencesKey("clouded_auto_backup_allowed")
        val LAST_CLOUDED_BACKUP_AT = longPreferencesKey("last_clouded_backup_at")
    }

    val preferences: Flow<UserPreferences> = context.userPreferencesDataStore.data.map { prefs ->
        UserPreferences(
            onboardingCompleted = prefs[Keys.ONBOARDING_COMPLETED] ?: false,
            pseudo = prefs[Keys.PSEUDO] ?: "",
            nostrEnabled = prefs[Keys.NOSTR_ENABLED] ?: false,
            nostrPrivKeyHex = prefs[Keys.NOSTR_PRIV_KEY_HEX] ?: "",
            lastNostrSyncAt = prefs[Keys.LAST_NOSTR_SYNC_AT] ?: 0L,
            syncFrequency = SyncFrequency.fromStorageKey(prefs[Keys.SYNC_FREQUENCY]),
            nostrCustomRelay = prefs[Keys.NOSTR_CUSTOM_RELAY] ?: "",
            dismissedUpdateVersion = prefs[Keys.DISMISSED_UPDATE_VERSION] ?: "",
            autoUpdateEnabled = prefs[Keys.AUTO_UPDATE_ENABLED] ?: true,
            reminderHour = (prefs[Keys.REMINDER_HOUR] ?: 9).coerceIn(0, 23),
            reminderMinute = (prefs[Keys.REMINDER_MINUTE] ?: 0).coerceIn(0, 59),
            cloudedAutoBackupAllowed = prefs[Keys.CLOUDED_AUTO_BACKUP_ALLOWED] ?: false,
            lastCloudedBackupAt = prefs[Keys.LAST_CLOUDED_BACKUP_AT] ?: 0L,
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

    suspend fun updateSyncFrequency(frequency: SyncFrequency) {
        context.userPreferencesDataStore.edit { prefs ->
            prefs[Keys.SYNC_FREQUENCY] = frequency.storageKey
        }
    }

    suspend fun updateCustomRelay(relayUrl: String) {
        context.userPreferencesDataStore.edit { prefs ->
            prefs[Keys.NOSTR_CUSTOM_RELAY] = relayUrl.trim()
        }
    }

    suspend fun setDismissedUpdateVersion(version: String) {
        context.userPreferencesDataStore.edit { prefs ->
            prefs[Keys.DISMISSED_UPDATE_VERSION] = version.trim()
        }
    }

    suspend fun setAutoUpdateEnabled(enabled: Boolean) {
        context.userPreferencesDataStore.edit { prefs ->
            prefs[Keys.AUTO_UPDATE_ENABLED] = enabled
        }
    }

    suspend fun updateReminderTime(hour: Int, minute: Int) {
        context.userPreferencesDataStore.edit { prefs ->
            prefs[Keys.REMINDER_HOUR] = hour.coerceIn(0, 23)
            prefs[Keys.REMINDER_MINUTE] = minute.coerceIn(0, 59)
        }
    }

    suspend fun setCloudedAutoBackupAllowed(allowed: Boolean) {
        context.userPreferencesDataStore.edit { prefs ->
            prefs[Keys.CLOUDED_AUTO_BACKUP_ALLOWED] = allowed
        }
    }

    suspend fun updateLastCloudedBackupAt(timestamp: Long = System.currentTimeMillis()) {
        context.userPreferencesDataStore.edit { prefs ->
            prefs[Keys.LAST_CLOUDED_BACKUP_AT] = timestamp
        }
    }
}
