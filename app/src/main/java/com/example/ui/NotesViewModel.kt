package com.example.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.data.JsonBackupSerializer
import com.example.data.NoteEntity
import com.example.data.NotesRepository
import com.example.data.ProjectEntity
import com.example.data.ProjectWithCount
import com.example.data.UserPreferences
import com.example.data.UserPreferencesRepository
import com.example.update.GitHubUpdateChecker
import com.example.update.UpdateCheckResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class UpdateStatusUi(
    val isChecking: Boolean = false,
    val result: UpdateCheckResult? = null,
)

class NotesViewModel(
    private val repository: NotesRepository,
    private val prefsRepository: UserPreferencesRepository,
    private val updateChecker: GitHubUpdateChecker = GitHubUpdateChecker(),
) : ViewModel() {

    val projectsWithCount: StateFlow<List<ProjectWithCount>> =
        repository.projectsWithCount.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList(),
        )

    val allProjects: StateFlow<List<ProjectEntity>> =
        repository.allProjects.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList(),
        )

    val userPreferences: StateFlow<UserPreferences?> =
        prefsRepository.preferences.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = null,
        )

    private val _updateStatus = MutableStateFlow(UpdateStatusUi())
    val updateStatus: StateFlow<UpdateStatusUi> = _updateStatus.asStateFlow()

    init {
        viewModelScope.launch(Dispatchers.IO) {
            repository.ensureOtherProject()
            val prefs = prefsRepository.preferences.first()
            if (prefs.onboardingCompleted && prefs.autoUpdateEnabled) {
                delay(2_500L)
                checkForAppUpdate(silent = true)
            }
        }
    }

    fun observeProject(projectId: Long): Flow<ProjectEntity?> = repository.observeProject(projectId)

    fun observeNotesForProject(projectId: Long): Flow<List<NoteEntity>> =
        repository.observeNotesForProject(projectId)

    suspend fun completeOnboarding(pseudo: String): Result<Unit> {
        val cleanPseudo = pseudo.trim()
        if (cleanPseudo.isEmpty()) {
            return Result.failure(IllegalArgumentException("Pseudo requis"))
        }
        prefsRepository.completeOnboarding(cleanPseudo)
        return Result.success(Unit)
    }

    fun updatePseudo(newPseudo: String) {
        val trimmed = newPseudo.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            prefsRepository.updatePseudo(trimmed)
        }
    }

    suspend fun buildJsonExport(): String {
        val prefs = prefsRepository.preferences.first()
        val projects = repository.getAllProjectsSnapshot()
        val notes = repository.getAllNotesSnapshot()
        return JsonBackupSerializer.toJsonString(
            pseudo = prefs.pseudo,
            appVersion = BuildConfig.VERSION_NAME,
            projects = projects,
            notes = notes,
        )
    }

    suspend fun importFromJson(rawJson: String): Result<Int> {
        return try {
            val snapshot = JsonBackupSerializer.fromJsonString(rawJson)
            val count = repository.mergeBackup(snapshot.projects, snapshot.notes)
            val currentPrefs = prefsRepository.preferences.first()
            if (currentPrefs.pseudo.isBlank() && snapshot.pseudo.isNotBlank()) {
                prefsRepository.updatePseudo(snapshot.pseudo)
            }
            Result.success(count)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun hasAnyLocalNotes(): Boolean = repository.getAllNotesSnapshot().isNotEmpty()

    suspend fun restoreFromCloudedJson(
        rawJson: String,
        preferredPseudo: String = "",
        completeOnboardingIfBlank: Boolean = false,
    ): Result<Int> {
        return try {
            val snapshot = JsonBackupSerializer.fromJsonString(rawJson)
            val count = repository.mergeBackup(snapshot.projects, snapshot.notes)
            val currentPrefs = prefsRepository.preferences.first()
            val resolvedPseudo = preferredPseudo.trim()
                .ifBlank { snapshot.pseudo.trim() }
                .ifBlank { currentPrefs.pseudo.trim() }
                .ifBlank { "Mes Idée" }
            if (completeOnboardingIfBlank && !currentPrefs.onboardingCompleted) {
                prefsRepository.completeOnboarding(resolvedPseudo)
            } else if (currentPrefs.pseudo.isBlank() && snapshot.pseudo.isNotBlank()) {
                prefsRepository.updatePseudo(snapshot.pseudo)
            }
            Result.success(count)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun renameProject(projectId: Long, newName: String): Result<Unit> {
        return repository.renameProject(projectId, newName)
    }

    fun updateProjectIcon(projectId: Long, iconKey: String) {
        viewModelScope.launch {
            repository.updateProjectIcon(projectId, iconKey)
        }
    }

    fun updateProjectImage(projectId: Long, imageBase64: String) {
        viewModelScope.launch {
            repository.updateProjectImage(projectId, imageBase64)
        }
    }

    fun renameNote(noteId: Long, newTitle: String, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            repository.renameNote(noteId, newTitle)
            onDone()
        }
    }

    fun updateNoteReminder(noteId: Long, reminderAt: Long?, onDone: (NoteEntity?) -> Unit = {}) {
        viewModelScope.launch {
            val updated = repository.updateNoteReminder(noteId, reminderAt)
            onDone(updated)
        }
    }

    fun updateNoteNotDone(noteId: Long, isNotDone: Boolean, onDone: (NoteEntity?) -> Unit = {}) {
        viewModelScope.launch {
            val updated = repository.updateNoteNotDone(noteId, isNotDone)
            onDone(updated)
        }
    }

    fun deleteNote(noteId: Long, onDeleted: () -> Unit = {}) {
        viewModelScope.launch {
            repository.deleteNote(noteId)
            onDeleted()
        }
    }

    fun deleteProject(projectId: Long, onDeleted: () -> Unit = {}) {
        viewModelScope.launch {
            repository.deleteProject(projectId)
            onDeleted()
        }
    }

    fun setAutoUpdateEnabled(enabled: Boolean) {
        viewModelScope.launch {
            prefsRepository.setAutoUpdateEnabled(enabled)
            if (enabled) {
                checkForAppUpdate(silent = true)
            }
        }
    }

    fun updateReminderTime(hour: Int, minute: Int) {
        viewModelScope.launch {
            prefsRepository.updateReminderTime(hour, minute)
        }
    }

    fun setAutoCloudedBackupAfterNote(enabled: Boolean) {
        viewModelScope.launch {
            prefsRepository.setAutoCloudedBackupAfterNote(enabled)
        }
    }

    fun setCheckCloudSyncOnStartup(enabled: Boolean) {
        viewModelScope.launch {
            prefsRepository.setCheckCloudSyncOnStartup(enabled)
        }
    }

    suspend fun getNotesWithReminder(): List<NoteEntity> = repository.getNotesWithReminder()

    fun checkForAppUpdate(silent: Boolean = false) {
        viewModelScope.launch {
            if (!silent) {
                _updateStatus.update { it.copy(isChecking = true) }
            }
            val result = updateChecker.checkForUpdate(BuildConfig.VERSION_NAME)
            _updateStatus.update {
                it.copy(
                    isChecking = false,
                    result = if (silent && result !is UpdateCheckResult.UpdateAvailable) {
                        it.result
                    } else {
                        result
                    },
                )
            }
        }
    }

    fun dismissUpdateBanner(version: String) {
        viewModelScope.launch {
            prefsRepository.setDismissedUpdateVersion(version)
        }
    }

    companion object {
        fun provideFactory(
            repository: NotesRepository,
            prefsRepository: UserPreferencesRepository,
        ): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return NotesViewModel(
                        repository = repository,
                        prefsRepository = prefsRepository,
                    ) as T
                }
            }
    }
}
