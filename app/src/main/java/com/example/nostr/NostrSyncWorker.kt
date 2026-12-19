package com.example.nostr

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.BuildConfig
import com.example.data.AppDatabase
import com.example.data.JsonBackupSerializer
import com.example.data.NotesRepository
import com.example.data.SyncFrequency
import com.example.data.UserPreferencesRepository
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

class NostrSyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val prefsRepo = UserPreferencesRepository(applicationContext)
        val prefs = prefsRepo.preferences.first()
        if (!prefs.nostrEnabled || prefs.syncFrequency == SyncFrequency.ON_NOTE_SAVE) {
            return Result.success()
        }
        val privBytes = NostrCrypto.fromHexOrNull(prefs.nostrPrivKeyHex)
            ?: return Result.success()

        val notesRepo = NotesRepository(AppDatabase.getInstance(applicationContext).notesDao())
        val json = JsonBackupSerializer.toJsonString(
            pseudo = prefs.pseudo,
            appVersion = BuildConfig.VERSION_NAME,
            projects = notesRepo.getAllProjectsSnapshot(),
            notes = notesRepo.getAllNotesSnapshot(),
        )
        val relays = NostrSyncClient.buildRelayList(prefs.nostrCustomRelay)
        val syncResult = NostrSyncClient().publishBackup(json, privBytes, relays)
        return if (syncResult.success) {
            prefsRepo.updateLastNostrSync()
            Result.success()
        } else {
            Result.retry()
        }
    }
}

object NostrSyncScheduler {
    private const val UNIQUE_WORK_NAME = "mes_idee_nostr_periodic_sync"

    fun applySchedule(
        context: Context,
        nostrEnabled: Boolean,
        frequency: SyncFrequency,
    ) {
        val workManager = WorkManager.getInstance(context.applicationContext)
        val hours = frequency.intervalHours
        if (!nostrEnabled || hours == null) {
            workManager.cancelUniqueWork(UNIQUE_WORK_NAME)
            return
        }

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = PeriodicWorkRequestBuilder<NostrSyncWorker>(
            repeatInterval = hours,
            repeatIntervalTimeUnit = TimeUnit.HOURS,
        )
            .setConstraints(constraints)
            .setInitialDelay(hours, TimeUnit.HOURS)
            .build()

        workManager.enqueueUniquePeriodicWork(
            UNIQUE_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request,
        )
    }
}
