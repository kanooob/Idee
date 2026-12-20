package com.example.ui

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.NotesRepository
import com.example.data.ProjectEntity
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class EditorSnapshot(
    val title: String,
    val content: TextFieldValue,
)

data class NoteEditorUiState(
    val noteId: Long? = null,
    val title: String = "",
    val content: TextFieldValue = TextFieldValue(""),
    val selectedProjectId: Long? = null,
    val selectedProjectName: String? = null,
    val selectedProjectIconKey: String = "",
    val selectedProjectImageBase64: String = "",
    val selectedProjectIsDefaultOther: Boolean = false,
    val isPreviewMode: Boolean = false,
    val isNotDone: Boolean = false,
    val isLoaded: Boolean = false,
    val hasUnsavedChanges: Boolean = false,
    val isSaving: Boolean = false,
    val projectError: String? = null,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
)

class NoteEditorViewModel(
    private val repository: NotesRepository,
    private val initialNoteId: Long?,
    private val initialProjectId: Long?,
) : ViewModel() {

    private val _uiState = MutableStateFlow(NoteEditorUiState())
    val uiState: StateFlow<NoteEditorUiState> = _uiState.asStateFlow()

    private val undoStack = ArrayDeque<EditorSnapshot>()
    private val redoStack = ArrayDeque<EditorSnapshot>()

    val allProjects: StateFlow<List<ProjectEntity>> =
        repository.allProjects.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList(),
        )

    init {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            if (initialNoteId != null && initialNoteId > 0L) {
                val note = repository.getNoteById(initialNoteId)
                if (note != null) {
                    val project = repository.getProjectById(note.projectId)
                    _uiState.update {
                        it.copy(
                            noteId = note.id,
                            title = note.title,
                            content = TextFieldValue(
                                text = note.content,
                                selection = TextRange(note.content.length),
                            ),
                            selectedProjectId = note.projectId,
                            selectedProjectName = project?.name ?: NotesRepository.DEFAULT_OTHER_PROJECT_NAME,
                            selectedProjectIconKey = project?.iconKey ?: "",
                            selectedProjectImageBase64 = project?.imageBase64 ?: "",
                            selectedProjectIsDefaultOther = project?.isDefaultOther ?: false,
                            isNotDone = note.isNotDone,
                            isLoaded = true,
                            hasUnsavedChanges = false,
                        )
                    }
                    return@launch
                }
            }

            if (initialProjectId != null && initialProjectId > 0L) {
                val project = repository.getProjectById(initialProjectId)
                _uiState.update {
                    it.copy(
                        selectedProjectId = project?.id,
                        selectedProjectName = project?.name,
                        selectedProjectIconKey = project?.iconKey ?: "",
                        selectedProjectImageBase64 = project?.imageBase64 ?: "",
                        selectedProjectIsDefaultOther = project?.isDefaultOther ?: false,
                        isLoaded = true,
                    )
                }
            } else {
                _uiState.update { it.copy(isLoaded = true) }
            }
        }
    }

    private fun pushUndoSnapshot(snapshot: EditorSnapshot) {
        if (undoStack.lastOrNull()?.let { it.title == snapshot.title && it.content.text == snapshot.content.text } == true) {
            return
        }
        undoStack.addLast(snapshot)
        if (undoStack.size > MAX_HISTORY_SIZE) {
            undoStack.removeFirst()
        }
        redoStack.clear()
    }

    fun updateTitle(newTitle: String) {
        _uiState.update { current ->
            if (newTitle != current.title) {
                pushUndoSnapshot(EditorSnapshot(current.title, current.content))
            }
            current.copy(
                title = newTitle,
                hasUnsavedChanges = true,
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty(),
            )
        }
    }

    fun updateContent(newContent: TextFieldValue) {
        _uiState.update { current ->
            val textChanged = newContent.text != current.content.text
            if (textChanged) {
                pushUndoSnapshot(EditorSnapshot(current.title, current.content))
            }
            current.copy(
                content = newContent,
                hasUnsavedChanges = current.hasUnsavedChanges || textChanged,
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty(),
            )
        }
    }

    fun jumpToEmptyLine(extraLines: Int) {
        val count = extraLines.coerceIn(1, 50)
        _uiState.update { current ->
            pushUndoSnapshot(EditorSnapshot(current.title, current.content))
            val updatedText = current.content.text + "\n".repeat(count)
            current.copy(
                content = TextFieldValue(
                    text = updatedText,
                    selection = TextRange(updatedText.length),
                ),
                hasUnsavedChanges = true,
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty(),
            )
        }
    }

    fun undo() {
        val previous = undoStack.removeLastOrNull() ?: return
        _uiState.update { current ->
            redoStack.addLast(EditorSnapshot(current.title, current.content))
            current.copy(
                title = previous.title,
                content = previous.content,
                hasUnsavedChanges = true,
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty(),
            )
        }
    }

    fun redo() {
        val next = redoStack.removeLastOrNull() ?: return
        _uiState.update { current ->
            undoStack.addLast(EditorSnapshot(current.title, current.content))
            current.copy(
                title = next.title,
                content = next.content,
                hasUnsavedChanges = true,
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty(),
            )
        }
    }

    fun togglePreviewMode() {
        _uiState.update { it.copy(isPreviewMode = !it.isPreviewMode) }
    }

    fun toggleNotDone(onToggled: (Boolean) -> Unit = {}) {
        val currentState = _uiState.value
        val newValue = !currentState.isNotDone
        val existingId = currentState.noteId
        _uiState.update { it.copy(isNotDone = newValue) }
        if (existingId != null && existingId > 0L) {
            viewModelScope.launch {
                repository.updateNoteNotDone(existingId, newValue)
                onToggled(newValue)
            }
        } else {
            onToggled(newValue)
        }
    }

    fun insertMarkdownSnippet(prefix: String, suffix: String = "", linePrefix: Boolean = false) {
        _uiState.update { current ->
            pushUndoSnapshot(EditorSnapshot(current.title, current.content))
            val tfv = current.content
            val text = tfv.text
            val start = tfv.selection.min.coerceIn(0, text.length)
            val end = tfv.selection.max.coerceIn(0, text.length)

            val updatedTfv = if (linePrefix) {
                val lineStart = text.lastIndexOf('\n', (start - 1).coerceAtLeast(0))
                    .let { if (it == -1 || start == 0) 0 else it + 1 }
                val newText = text.substring(0, lineStart) + prefix + text.substring(lineStart)
                val newCursor = start + prefix.length
                TextFieldValue(text = newText, selection = TextRange(newCursor))
            } else if (start != end) {
                val selected = text.substring(start, end)
                val replacement = "$prefix$selected$suffix"
                val newText = text.replaceRange(start, end, replacement)
                TextFieldValue(
                    text = newText,
                    selection = TextRange(start + prefix.length, start + prefix.length + selected.length),
                )
            } else {
                val replacement = "$prefix$suffix"
                val newText = text.substring(0, start) + replacement + text.substring(end)
                val newCursor = start + prefix.length
                TextFieldValue(text = newText, selection = TextRange(newCursor))
            }

            current.copy(
                content = updatedTfv,
                hasUnsavedChanges = true,
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty(),
            )
        }
    }

    fun selectProject(project: ProjectEntity) {
        _uiState.update {
            it.copy(
                selectedProjectId = project.id,
                selectedProjectName = project.name,
                selectedProjectIconKey = project.iconKey,
                selectedProjectImageBase64 = project.imageBase64,
                selectedProjectIsDefaultOther = project.isDefaultOther,
                hasUnsavedChanges = true,
                projectError = null,
            )
        }
        val existingId = _uiState.value.noteId
        if (existingId != null && existingId > 0L) {
            viewModelScope.launch {
                val state = _uiState.value
                repository.saveNote(
                    existingNoteId = existingId,
                    targetProjectId = project.id,
                    title = state.title.trim(),
                    content = state.content.text,
                )
                _uiState.update { it.copy(hasUnsavedChanges = false) }
            }
        }
    }

    fun createAndSelectProject(rawName: String, onSuccess: () -> Unit) {
        val trimmed = rawName.trim()
        if (trimmed.isEmpty()) {
            _uiState.update { it.copy(projectError = "Entrez un nom de projet") }
            return
        }
        viewModelScope.launch {
            val project = repository.createProject(trimmed)
            selectProject(project)
            onSuccess()
        }
    }

    fun clearProjectError() {
        _uiState.update { it.copy(projectError = null) }
    }

    fun autoSaveOnBackground() {
        val state = _uiState.value
        val hasContent = state.title.isNotBlank() || state.content.text.isNotBlank()
        if (!state.isLoaded || !state.hasUnsavedChanges || !hasContent) return

        viewModelScope.launch {
            persistCurrentDraft()
        }
    }

    fun saveAndExit(onFinished: (savedProjectName: String?, resolvedProjectId: Long?) -> Unit) {
        val state = _uiState.value
        val hasContent = state.title.isNotBlank() || state.content.text.isNotBlank()
        if (!hasContent && state.noteId == null) {
            onFinished(null, state.selectedProjectId)
            return
        }
        if (!state.hasUnsavedChanges && state.noteId != null) {
            onFinished(null, state.selectedProjectId)
            return
        }
        viewModelScope.launch {
            val savedProjectName = persistCurrentDraft()
            onFinished(savedProjectName, _uiState.value.selectedProjectId)
        }
    }

    fun deleteNote(onDeleted: (projectId: Long?) -> Unit) {
        val state = _uiState.value
        val id = state.noteId
        val projectId = state.selectedProjectId
        if (id == null || id <= 0L) {
            onDeleted(projectId)
            return
        }
        viewModelScope.launch {
            withContext(NonCancellable) {
                repository.deleteNote(id)
            }
            _uiState.update { it.copy(hasUnsavedChanges = false) }
            onDeleted(projectId)
        }
    }

    private suspend fun persistCurrentDraft(): String? {
        val state = _uiState.value
        if (state.isSaving) return null
        val hasContent = state.title.isNotBlank() || state.content.text.isNotBlank()
        if (!hasContent && state.noteId == null) return null

        _uiState.update { it.copy(isSaving = true) }
        return withContext(NonCancellable) {
            val resolvedTitle = state.title.trim()
            val saved = repository.saveNote(
                existingNoteId = state.noteId,
                targetProjectId = state.selectedProjectId,
                title = resolvedTitle,
                content = state.content.text,
            )
            if (saved.isNotDone != state.isNotDone) {
                repository.updateNoteNotDone(saved.id, state.isNotDone)
            }
            val resolvedProject = repository.getProjectById(saved.projectId)
            val resolvedName = resolvedProject?.name ?: NotesRepository.DEFAULT_OTHER_PROJECT_NAME
            _uiState.update {
                it.copy(
                    noteId = saved.id,
                    selectedProjectId = saved.projectId,
                    selectedProjectName = resolvedName,
                    hasUnsavedChanges = false,
                    isSaving = false,
                )
            }
            resolvedName
        }
    }

    companion object {
        private const val MAX_HISTORY_SIZE = 100

        fun provideFactory(
            repository: NotesRepository,
            initialNoteId: Long?,
            initialProjectId: Long?,
        ): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return NoteEditorViewModel(
                        repository = repository,
                        initialNoteId = initialNoteId,
                        initialProjectId = initialProjectId,
                    ) as T
                }
            }
    }
}
