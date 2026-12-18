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
import com.example.nostr.NostrCrypto
import com.example.nostr.NostrSyncClient
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class NostrStatusUi(
    val isSyncing: Boolean = false,
    val lastMessage: String? = null,
    val isError: Boolean = false,
)

class NotesViewModel(
    private val repository: NotesRepository,
    private val prefsRepository: UserPreferencesRepository,
    private val nostrClient: NostrSyncClient = NostrSyncClient(),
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

    private val _nostrStatus = MutableStateFlow(NostrStatusUi())
    val nostrStatus: StateFlow<NostrStatusUi> = _nostrStatus.asStateFlow()

    init {
        viewModelScope.launch {
            repository.ensureOtherProject()
        }
    }

    fun observeProject(projectId: Long): Flow<ProjectEntity?> = repository.observeProject(projectId)

    fun observeNotesForProject(projectId: Long): Flow<List<NoteEntity>> =
        repository.observeNotesForProject(projectId)

    suspend fun completeOnboarding(
        pseudo: String,
        nostrEnabled: Boolean,
        customKeyInput: String?,
    ): Result<String?> {
        val cleanPseudo = pseudo.trim()
        if (cleanPseudo.isEmpty()) {
            return Result.failure(IllegalArgumentException("Pseudo requis"))
        }

        val privKeyHex: String
        val nsecToSave: String?
        if (nostrEnabled) {
            val keyBytes = if (!customKeyInput.isNullOrBlank()) {
                NostrCrypto.parsePrivateKeyInput(customKeyInput)
                    ?: return Result.failure(IllegalArgumentException("Clé Nostr invalide"))
            } else {
                NostrCrypto.generatePrivateKey()
            }
            privKeyHex = NostrCrypto.toHex(keyBytes)
            nsecToSave = NostrCrypto.encodeNsec(keyBytes)
        } else {
            privKeyHex = ""
            nsecToSave = null
        }

        prefsRepository.completeOnboarding(
            pseudo = cleanPseudo,
            nostrEnabled = nostrEnabled,
            nostrPrivKeyHex = privKeyHex,
        )
        return Result.success(nsecToSave)
    }

    fun updatePseudo(newPseudo: String) {
        val trimmed = newPseudo.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            prefsRepository.updatePseudo(trimmed)
        }
    }

    suspend fun toggleNostrCloud(enabled: Boolean): String? {
        val current = prefsRepository.preferences.first()
        var privHex = current.nostrPrivKeyHex
        if (enabled && NostrCrypto.fromHexOrNull(privHex) == null) {
            val generated = NostrCrypto.generatePrivateKey()
            privHex = NostrCrypto.toHex(generated)
        }
        prefsRepository.setNostrConfig(enabled = enabled, privKeyHex = privHex)
        val bytes = NostrCrypto.fromHexOrNull(privHex)
        return bytes?.let { NostrCrypto.encodeNsec(it) }
    }

    suspend fun importNostrKey(rawKeyInput: String, enableCloud: Boolean = true): Result<String> {
        val keyBytes = NostrCrypto.parsePrivateKeyInput(rawKeyInput)
            ?: return Result.failure(IllegalArgumentException("Clé Nostr invalide"))
        val hex = NostrCrypto.toHex(keyBytes)
        val nsec = NostrCrypto.encodeNsec(keyBytes)
        prefsRepository.setNostrConfig(enabled = enableCloud, privKeyHex = hex)
        return Result.success(nsec)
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

    suspend fun renameProject(projectId: Long, newName: String): Result<Unit> {
        return repository.renameProject(projectId, newName)
    }

    fun updateProjectIcon(projectId: Long, iconKey: String) {
        viewModelScope.launch {
            repository.updateProjectIcon(projectId, iconKey)
        }
    }

    fun deleteProject(projectId: Long, onDeleted: () -> Unit = {}) {
        viewModelScope.launch {
            repository.deleteProject(projectId)
            onDeleted()
        }
    }

    fun syncToNostrNow(silent: Boolean = false) {
        viewModelScope.launch {
            val prefs = prefsRepository.preferences.first()
            val privBytes = NostrCrypto.fromHexOrNull(prefs.nostrPrivKeyHex)
            if (!prefs.nostrEnabled || privBytes == null) {
                if (!silent) {
                    _nostrStatus.update {
                        it.copy(
                            isSyncing = false,
                            lastMessage = "Activez d'abord la sauvegarde Nostr",
                            isError = true,
                        )
                    }
                }
                return@launch
            }

            _nostrStatus.update { it.copy(isSyncing = true, lastMessage = null, isError = false) }
            val json = buildJsonExport()
            val result = nostrClient.publishBackup(json, privBytes)
            if (result.success) {
                prefsRepository.updateLastNostrSync()
            }
            _nostrStatus.update {
                it.copy(
                    isSyncing = false,
                    lastMessage = if (silent && !result.success) null else result.message,
                    isError = !result.success,
                )
            }
        }
    }

    fun restoreFromNostrNow() {
        viewModelScope.launch {
            val prefs = prefsRepository.preferences.first()
            val privBytes = NostrCrypto.fromHexOrNull(prefs.nostrPrivKeyHex)
            if (privBytes == null) {
                _nostrStatus.update {
                    it.copy(
                        isSyncing = false,
                        lastMessage = "Aucune clé Nostr configurée",
                        isError = true,
                    )
                }
                return@launch
            }

            _nostrStatus.update { it.copy(isSyncing = true, lastMessage = null, isError = false) }
            val result = nostrClient.fetchLatestBackup(privBytes)
            val payload = result.payloadJson
            if (!result.success || payload == null) {
                _nostrStatus.update {
                    it.copy(isSyncing = false, lastMessage = result.message, isError = true)
                }
                return@launch
            }

            try {
                val snapshot = JsonBackupSerializer.fromJsonString(payload)
                val count = repository.mergeBackup(snapshot.projects, snapshot.notes)
                if (prefs.pseudo.isBlank() && snapshot.pseudo.isNotBlank()) {
                    prefsRepository.updatePseudo(snapshot.pseudo)
                }
                prefsRepository.updateLastNostrSync()
                _nostrStatus.update {
                    it.copy(
                        isSyncing = false,
                        lastMessage = if (count > 0) {
                            "$count note(s) restaurée(s) depuis Nostr"
                        } else {
                            "Notes déjà à jour avec Nostr"
                        },
                        isError = false,
                    )
                }
            } catch (e: Exception) {
                _nostrStatus.update {
                    it.copy(
                        isSyncing = false,
                        lastMessage = "Format de sauvegarde Nostr invalide",
                        isError = true,
                    )
                }
            }
        }
    }

    fun clearNostrStatusMessage() {
        _nostrStatus.update { it.copy(lastMessage = null, isError = false) }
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
