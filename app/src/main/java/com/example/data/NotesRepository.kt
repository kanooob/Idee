package com.example.data

import kotlinx.coroutines.flow.Flow

class NotesRepository(private val dao: NotesDao) {

    val projectsWithCount: Flow<List<ProjectWithCount>> = dao.observeProjectsWithCount()
    val allProjects: Flow<List<ProjectEntity>> = dao.observeAllProjects()

    fun observeProject(projectId: Long): Flow<ProjectEntity?> = dao.observeProjectById(projectId)

    fun observeNotesForProject(projectId: Long): Flow<List<NoteEntity>> =
        dao.observeNotesForProject(projectId)

    suspend fun getProjectById(projectId: Long): ProjectEntity? = dao.getProjectById(projectId)

    suspend fun getNoteById(noteId: Long): NoteEntity? = dao.getNoteById(noteId)

    @Volatile
    private var cachedOtherProjectId: Long? = null

    suspend fun ensureOtherProject(): ProjectEntity {
        cachedOtherProjectId?.let { cachedId ->
            dao.getProjectById(cachedId)?.let { return it }
            cachedOtherProjectId = null
        }
        dao.getDefaultOtherProject()?.let {
            cachedOtherProjectId = it.id
            return it
        }
        dao.getProjectByName(DEFAULT_OTHER_PROJECT_NAME)?.let {
            cachedOtherProjectId = it.id
            return it
        }
        val now = System.currentTimeMillis()
        val id = dao.insertProject(
            ProjectEntity(
                name = DEFAULT_OTHER_PROJECT_NAME,
                isDefaultOther = true,
                createdAt = now,
                updatedAt = now,
            )
        )
        cachedOtherProjectId = id
        return ProjectEntity(
            id = id,
            name = DEFAULT_OTHER_PROJECT_NAME,
            isDefaultOther = true,
            createdAt = now,
            updatedAt = now,
        )
    }

    suspend fun createProject(rawName: String): ProjectEntity {
        val trimmed = rawName.trim()
        require(trimmed.isNotEmpty()) { "Le nom du projet ne peut pas être vide." }
        dao.getProjectByName(trimmed)?.let { existing ->
            val now = System.currentTimeMillis()
            dao.touchProject(existing.id, now)
            return existing.copy(updatedAt = now)
        }
        val now = System.currentTimeMillis()
        val id = dao.insertProject(
            ProjectEntity(
                name = trimmed,
                isDefaultOther = trimmed.equals(DEFAULT_OTHER_PROJECT_NAME, ignoreCase = true),
                createdAt = now,
                updatedAt = now,
            )
        )
        return ProjectEntity(
            id = id,
            name = trimmed,
            isDefaultOther = trimmed.equals(DEFAULT_OTHER_PROJECT_NAME, ignoreCase = true),
            createdAt = now,
            updatedAt = now,
        )
    }

    suspend fun saveNote(
        existingNoteId: Long?,
        targetProjectId: Long?,
        title: String,
        content: String,
    ): NoteEntity {
        val now = System.currentTimeMillis()
        val resolvedProjectId = targetProjectId ?: ensureOtherProject().id
        val existing = existingNoteId?.takeIf { it > 0L }?.let { dao.getNoteById(it) }

        return if (existing != null) {
            val updated = existing.copy(
                projectId = resolvedProjectId,
                title = title,
                content = content,
                updatedAt = now,
            )
            dao.updateNote(updated)
            dao.touchProject(resolvedProjectId, now)
            if (existing.projectId != resolvedProjectId) {
                dao.touchProject(existing.projectId, now)
            }
            updated
        } else {
            val newNote = NoteEntity(
                projectId = resolvedProjectId,
                title = title,
                content = content,
                createdAt = now,
                updatedAt = now,
            )
            val generatedId = dao.insertNote(newNote)
            dao.touchProject(resolvedProjectId, now)
            newNote.copy(id = generatedId)
        }
    }

    suspend fun renameProject(projectId: Long, rawName: String): Result<Unit> {
        val trimmed = rawName.trim()
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException("Le nom du projet ne peut pas être vide."))
        }
        val existingWithName = dao.getProjectByName(trimmed)
        if (existingWithName != null && existingWithName.id != projectId) {
            return Result.failure(IllegalArgumentException("Un projet portant ce nom existe déjà."))
        }
        dao.renameProject(projectId, trimmed, System.currentTimeMillis())
        return Result.success(Unit)
    }

    suspend fun updateProjectIcon(projectId: Long, iconKey: String) {
        dao.updateProjectIcon(projectId, iconKey, System.currentTimeMillis())
    }

    suspend fun updateProjectImage(projectId: Long, imageBase64: String) {
        dao.updateProjectImage(projectId, imageBase64, System.currentTimeMillis())
    }

    suspend fun renameNote(noteId: Long, newTitle: String): NoteEntity? {
        val note = dao.getNoteById(noteId) ?: return null
        val now = System.currentTimeMillis()
        val trimmed = newTitle.trim()
        dao.renameNote(noteId, trimmed, now)
        dao.touchProject(note.projectId, now)
        return note.copy(title = trimmed, updatedAt = now)
    }

    suspend fun updateNoteReminder(noteId: Long, reminderAt: Long?): NoteEntity? {
        val note = dao.getNoteById(noteId) ?: return null
        val now = System.currentTimeMillis()
        dao.updateNoteReminder(noteId, reminderAt, now)
        dao.touchProject(note.projectId, now)
        return note.copy(reminderAt = reminderAt, updatedAt = now)
    }

    suspend fun updateNoteNotDone(noteId: Long, isNotDone: Boolean): NoteEntity? {
        val note = dao.getNoteById(noteId) ?: return null
        val now = System.currentTimeMillis()
        dao.updateNoteNotDone(noteId, isNotDone, now)
        dao.touchProject(note.projectId, now)
        return note.copy(isNotDone = isNotDone, updatedAt = now)
    }

    suspend fun getNotesWithReminder(): List<NoteEntity> = dao.getNotesWithReminder()

    suspend fun deleteProject(projectId: Long) {
        if (cachedOtherProjectId == projectId) {
            cachedOtherProjectId = null
        }
        dao.deleteProjectById(projectId)
    }

    suspend fun deleteNote(noteId: Long) {
        dao.deleteNoteById(noteId)
    }

    suspend fun getAllProjectsSnapshot(): List<ProjectEntity> = dao.getAllProjectsSnapshot()

    suspend fun getAllNotesSnapshot(): List<NoteEntity> = dao.getAllNotesSnapshot()

    suspend fun mergeBackup(
        projects: List<ProjectEntity>,
        notes: List<NoteEntity>,
    ): Int {
        val oldProjectIdToNewId = mutableMapOf<Long, Long>()
        for (remoteProj in projects) {
            val resolved = if (remoteProj.isDefaultOther) {
                val other = ensureOtherProject()
                if (remoteProj.iconKey.isNotBlank() && other.iconKey.isBlank()) {
                    dao.updateProjectIcon(other.id, remoteProj.iconKey, remoteProj.updatedAt)
                }
                if (remoteProj.imageBase64 != other.imageBase64 && (other.imageBase64.isBlank() || remoteProj.updatedAt > other.updatedAt)) {
                    dao.updateProjectImage(other.id, remoteProj.imageBase64, maxOf(other.updatedAt, remoteProj.updatedAt))
                }
                other
            } else {
                val existing = dao.getProjectByName(remoteProj.name)
                if (existing != null) {
                    if (remoteProj.iconKey.isNotBlank() && (existing.iconKey.isBlank() || remoteProj.updatedAt > existing.updatedAt)) {
                        dao.updateProjectIcon(existing.id, remoteProj.iconKey, maxOf(existing.updatedAt, remoteProj.updatedAt))
                    }
                    if (remoteProj.imageBase64 != existing.imageBase64 && (existing.imageBase64.isBlank() || remoteProj.updatedAt > existing.updatedAt)) {
                        dao.updateProjectImage(existing.id, remoteProj.imageBase64, maxOf(existing.updatedAt, remoteProj.updatedAt))
                    }
                    existing
                } else {
                    val insertedId = dao.insertProject(
                        ProjectEntity(
                            name = remoteProj.name,
                            iconKey = remoteProj.iconKey,
                            imageBase64 = remoteProj.imageBase64,
                            isDefaultOther = false,
                            createdAt = remoteProj.createdAt,
                            updatedAt = remoteProj.updatedAt,
                        )
                    )
                    ProjectEntity(
                        id = insertedId,
                        name = remoteProj.name,
                        iconKey = remoteProj.iconKey,
                        imageBase64 = remoteProj.imageBase64,
                        isDefaultOther = false,
                        createdAt = remoteProj.createdAt,
                        updatedAt = remoteProj.updatedAt,
                    )
                }
            }
            oldProjectIdToNewId[remoteProj.id] = resolved.id
        }

        val existingNotes = dao.getAllNotesSnapshot()
        var importedCount = 0
        for (remoteNote in notes) {
            val targetProjectId = oldProjectIdToNewId[remoteNote.projectId] ?: ensureOtherProject().id
            val match = existingNotes.firstOrNull { local ->
                local.projectId == targetProjectId &&
                    local.createdAt == remoteNote.createdAt &&
                    local.title == remoteNote.title
            } ?: existingNotes.firstOrNull { local ->
                local.projectId == targetProjectId &&
                    local.createdAt == remoteNote.createdAt &&
                    local.content == remoteNote.content
            }
            if (match == null) {
                dao.insertNote(
                    NoteEntity(
                        projectId = targetProjectId,
                        title = remoteNote.title,
                        content = remoteNote.content,
                        reminderAt = remoteNote.reminderAt,
                        isNotDone = remoteNote.isNotDone,
                        createdAt = remoteNote.createdAt,
                        updatedAt = remoteNote.updatedAt,
                    )
                )
                dao.touchProject(targetProjectId, maxOf(remoteNote.updatedAt, System.currentTimeMillis()))
                importedCount++
            } else if (remoteNote.updatedAt > match.updatedAt) {
                dao.updateNote(
                    match.copy(
                        title = remoteNote.title,
                        content = remoteNote.content,
                        reminderAt = remoteNote.reminderAt,
                        isNotDone = remoteNote.isNotDone,
                        updatedAt = remoteNote.updatedAt,
                    )
                )
                dao.touchProject(targetProjectId, remoteNote.updatedAt)
                importedCount++
            }
        }
        return importedCount
    }

    companion object {
        const val DEFAULT_OTHER_PROJECT_NAME = "Autres"
    }
}
