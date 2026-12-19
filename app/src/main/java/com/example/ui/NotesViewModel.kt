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
import com.example.data.SyncFrequency
import com.example.data.UserPreferences
import com.example.data.UserPreferencesRepository
import com.example.nostr.NostrCrypto
import com.example.nostr.NostrSyncClient
import com.example.nostr.RelayHealth
import com.example.update.GitHubUpdateChecker
import com.example.update.UpdateCheckResult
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
    val isCheckingRelays: Boolean = false,
    val relayHealth: List<RelayHealth> = emptyList(),
)

data class UpdateStatusUi(
    val isChecking: Boolean = false,
    val result: UpdateCheckResult? = null,
)

data class GeneratedNostrAccount(
    val privKeyHex: String,
    val nsec: String,
    val npub: String,
)

class NotesViewModel(
    private val repository: NotesRepository,
    private val prefsRepository: UserPreferencesRepository,
    private val nostrClient: NostrSyncClient = NostrSyncClient(),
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

    private val _nostrStatus = MutableStateFlow(NostrStatusUi())
    val nostrStatus: StateFlow<NostrStatusUi> = _nostrStatus.asStateFlow()

    private val _updateStatus = MutableStateFlow(UpdateStatusUi())
    val updateStatus: StateFlow<UpdateStatusUi> = _updateStatus.asStateFlow()

    init {
        viewModelScope.launch {
            repository.ensureOtherProject()
            val prefs = prefsRepository.preferences.first()
            if (prefs.onboardingCompleted) {
                if (prefs.autoUpdateEnabled) {
                    checkForAppUpdate(silent = true)
                }
                val intervalMs = prefs.syncFrequency.intervalMillis
                if (prefs.nostrEnabled && intervalMs != null) {
                    val elapsed = System.currentTimeMillis() - prefs.lastNostrSyncAt
                    if (elapsed >= intervalMs) {
                        syncToNostrNow(silent = true)
                    }
                }
            }
        }
    }

    fun observeProject(projectId: Long): Flow<ProjectEntity?> = repository.observeProject(projectId)

    fun observeNotesForProject(projectId: Long): Flow<List<NoteEntity>> =
        repository.observeNotesForProject(projectId)

    fun generateNewAccountKey(): GeneratedNostrAccount {
        val privBytes = NostrCrypto.generatePrivateKey()
        val privHex = NostrCrypto.toHex(privBytes)
        val nsec = NostrCrypto.encodeNsec(privBytes)
        val npub = NostrCrypto.encodeNpub(NostrCrypto.derivePublicKeyXOnly(privBytes))
        return GeneratedNostrAccount(
            privKeyHex = privHex,
            nsec = nsec,
            npub = npub,
        )
    }

    suspend fun finalizeCreatedCloudAccount(
        pseudo: String,
        privKeyHex: String,
    ) {
        val cleanPseudo = pseudo.trim().ifBlank { "Mes Idée" }
        prefsRepository.completeOnboarding(
            pseudo = cleanPseudo,
            nostrEnabled = true,
            nostrPrivKeyHex = privKeyHex,
        )
    }

    suspend fun completeLocalOnboarding(pseudo: String): Result<Unit> {
        val cleanPseudo = pseudo.trim()
        if (cleanPseudo.isEmpty()) {
            return Result.failure(IllegalArgumentException("Pseudo requis"))
        }
        prefsRepository.completeOnboarding(
            pseudo = cleanPseudo,
            nostrEnabled = false,
            nostrPrivKeyHex = "",
        )
        return Result.success(Unit)
    }

    /**
     * Connects an existing Nostr account (from Password Manager or manual entry),
     * pulls the latest encrypted backup from high-availability relays if available,
     * and marks onboarding completed.
     */
    suspend fun signInWithNostrKey(
        pseudoInput: String,
        rawKeyInput: String,
    ): Result<String> {
        val keyBytes = NostrCrypto.parsePrivateKeyInput(rawKeyInput)
            ?: return Result.failure(IllegalArgumentException("Clé Nostr invalide"))
        val privHex = NostrCrypto.toHex(keyBytes)
        val prefs = prefsRepository.preferences.first()
        val relays = NostrSyncClient.buildRelayList(prefs.nostrCustomRelay)

        var restoredPseudo = pseudoInput.trim()
        val statusSummary: String
        val restoreResult = nostrClient.fetchLatestBackup(keyBytes, relays)
        val payload = restoreResult.payloadJson
        if (restoreResult.success && payload != null) {
            statusSummary = try {
                val snapshot = JsonBackupSerializer.fromJsonString(payload)
                val count = repository.mergeBackup(snapshot.projects, snapshot.notes)
                if (restoredPseudo.isBlank() && snapshot.pseudo.isNotBlank()) {
                    restoredPseudo = snapshot.pseudo.trim()
                }
                prefsRepository.updateLastNostrSync()
                if (count > 0) {
                    "Connecté : $count note(s) restaurée(s) depuis Nostr"
                } else {
                    "Connecté au cloud Nostr"
                }
            } catch (_: Exception) {
                "Connecté (sauvegarde distante illisible)"
            }
        } else {
            statusSummary = "Connecté au cloud Nostr (aucune sauvegarde distante trouvée)"
        }

        prefsRepository.completeOnboarding(
            pseudo = restoredPseudo.ifBlank { "Mes Idée" },
            nostrEnabled = true,
            nostrPrivKeyHex = privHex,
        )
        return Result.success(statusSummary)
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

    fun updateSyncFrequency(frequency: SyncFrequency) {
        viewModelScope.launch {
            prefsRepository.updateSyncFrequency(frequency)
        }
    }

    suspend fun updateCustomRelay(rawUrl: String): Result<String> {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) {
            prefsRepository.updateCustomRelay("")
            return Result.success("")
        }
        val clean = NostrSyncClient.sanitizeRelayUrl(trimmed)
            ?: return Result.failure(IllegalArgumentException("URL invalide (attendu wss://relais.exemple.com)"))
        prefsRepository.updateCustomRelay(clean)
        return Result.success(clean)
    }

    fun checkRelaysHealth() {
        viewModelScope.launch {
            val prefs = prefsRepository.preferences.first()
            val relays = NostrSyncClient.buildRelayList(prefs.nostrCustomRelay)
            _nostrStatus.update { it.copy(isCheckingRelays = true) }
            val health = nostrClient.checkRelayAvailability(relays)
            _nostrStatus.update {
                it.copy(
                    isCheckingRelays = false,
                    relayHealth = health,
                )
            }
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

    suspend fun renameProject(projectId: Long, newName: String): Result<Unit> {
        return repository.renameProject(projectId, newName)
    }

    fun updateProjectIcon(projectId: Long, iconKey: String) {
        viewModelScope.launch {
            repository.updateProjectIcon(projectId, iconKey)
            onNoteSaved()
        }
    }

    fun updateProjectImage(projectId: Long, imageBase64: String) {
        viewModelScope.launch {
            repository.updateProjectImage(projectId, imageBase64)
            onNoteSaved()
        }
    }

    fun renameNote(noteId: Long, newTitle: String, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            repository.renameNote(noteId, newTitle)
            onNoteSaved()
            onDone()
        }
    }

    fun updateNoteReminder(noteId: Long, reminderAt: Long?, onDone: (NoteEntity?) -> Unit = {}) {
        viewModelScope.launch {
            val updated = repository.updateNoteReminder(noteId, reminderAt)
            onNoteSaved()
            onDone(updated)
        }
    }

    fun deleteNote(noteId: Long, onDeleted: () -> Unit = {}) {
        viewModelScope.launch {
            repository.deleteNote(noteId)
            onNoteSaved()
            onDeleted()
        }
    }

    fun deleteProject(projectId: Long, onDeleted: () -> Unit = {}) {
        viewModelScope.launch {
            repository.deleteProject(projectId)
            onNoteSaved()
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

    fun setCloudedAutoBackupAllowed(allowed: Boolean) {
        viewModelScope.launch {
            prefsRepository.setCloudedAutoBackupAllowed(allowed)
        }
    }

    fun recordCloudedBackupCompleted(timestamp: Long = System.currentTimeMillis()) {
        viewModelScope.launch {
            prefsRepository.updateLastCloudedBackupAt(timestamp)
        }
    }

    suspend fun getNotesWithReminder(): List<NoteEntity> = repository.getNotesWithReminder()

    fun onNoteSaved() {
        viewModelScope.launch {
            val prefs = prefsRepository.preferences.first()
            if (prefs.nostrEnabled && prefs.syncFrequency == SyncFrequency.ON_NOTE_SAVE) {
                syncToNostrNow(silent = true)
            }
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
            val relays = NostrSyncClient.buildRelayList(prefs.nostrCustomRelay)
            val result = nostrClient.publishBackup(json, privBytes, relays)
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
            val relays = NostrSyncClient.buildRelayList(prefs.nostrCustomRelay)
            val result = nostrClient.fetchLatestBackup(privBytes, relays)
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
            } catch (_: Exception) {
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
