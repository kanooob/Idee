package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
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
    val dismissedUpdateVersion: String = "",
    val autoUpdateEnabled: Boolean = true,
    val reminderHour: Int = 9,
    val reminderMinute: Int = 0,
    val autoCloudedBackupAfterNote: Boolean = false,
    val checkCloudSyncOnStartup: Boolean = false,
)

class UserPreferencesRepository(private val context: Context) {

    private object Keys {
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        val PSEUDO = stringPreferencesKey("pseudo")
        val DISMISSED_UPDATE_VERSION = stringPreferencesKey("dismissed_update_version")
        val AUTO_UPDATE_ENABLED = booleanPreferencesKey("auto_update_enabled")
        val REMINDER_HOUR = intPreferencesKey("reminder_hour")
        val REMINDER_MINUTE = intPreferencesKey("reminder_minute")
        val AUTO_CLOUDED_BACKUP_AFTER_NOTE = booleanPreferencesKey("auto_clouded_backup_after_note")
        val CHECK_CLOUD_SYNC_ON_STARTUP = booleanPreferencesKey("check_cloud_sync_on_startup")
    }

    val preferences: Flow<UserPreferences> = context.userPreferencesDataStore.data.map { prefs ->
        UserPreferences(
            onboardingCompleted = prefs[Keys.ONBOARDING_COMPLETED] ?: false,
            pseudo = prefs[Keys.PSEUDO] ?: "",
            dismissedUpdateVersion = prefs[Keys.DISMISSED_UPDATE_VERSION] ?: "",
            autoUpdateEnabled = prefs[Keys.AUTO_UPDATE_ENABLED] ?: true,
            reminderHour = (prefs[Keys.REMINDER_HOUR] ?: 9).coerceIn(0, 23),
            reminderMinute = (prefs[Keys.REMINDER_MINUTE] ?: 0).coerceIn(0, 59),
            autoCloudedBackupAfterNote = prefs[Keys.AUTO_CLOUDED_BACKUP_AFTER_NOTE] ?: false,
            checkCloudSyncOnStartup = prefs[Keys.CHECK_CLOUD_SYNC_ON_STARTUP] ?: false,
        )
    }

    suspend fun completeOnboarding(pseudo: String) {
        context.userPreferencesDataStore.edit { prefs ->
            prefs[Keys.ONBOARDING_COMPLETED] = true
            prefs[Keys.PSEUDO] = pseudo.trim()
        }
    }

    suspend fun updatePseudo(pseudo: String) {
        context.userPreferencesDataStore.edit { prefs ->
            prefs[Keys.PSEUDO] = pseudo.trim()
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

    suspend fun setAutoCloudedBackupAfterNote(enabled: Boolean) {
        context.userPreferencesDataStore.edit { prefs ->
            prefs[Keys.AUTO_CLOUDED_BACKUP_AFTER_NOTE] = enabled
        }
    }

    suspend fun setCheckCloudSyncOnStartup(enabled: Boolean) {
        context.userPreferencesDataStore.edit { prefs ->
            prefs[Keys.CHECK_CLOUD_SYNC_ON_STARTUP] = enabled
        }
    }
}
