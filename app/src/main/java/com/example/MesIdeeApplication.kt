package com.example

import android.app.Application
import androidx.work.Configuration
import com.example.data.AppDatabase
import com.example.data.NotesRepository
import com.example.data.UserPreferencesRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class MesIdeeApplication : Application(), Configuration.Provider {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val database: AppDatabase by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        AppDatabase.getInstance(this)
    }

    val notesRepository: NotesRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        NotesRepository(database.notesDao())
    }

    val userPreferencesRepository: UserPreferencesRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        UserPreferencesRepository(this)
    }

    /**
     * Lazy on-demand WorkManager configuration so WorkManager's SQLite database and dispatcher
     * are not initialized synchronously on the main thread during every cold app launch.
     */
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().build()

    override fun onCreate() {
        super.onCreate()
        // Warm up DataStore and Room database in parallel off the main thread while Activity draws.
        appScope.launch {
            runCatching { userPreferencesRepository.preferences.first() }
        }
        appScope.launch {
            runCatching {
                database.openHelper.readableDatabase
                notesRepository.ensureOtherProject()
            }
        }
    }
}
