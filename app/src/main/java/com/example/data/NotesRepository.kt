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

    suspend fun ensureOtherProject(): ProjectEntity {
        dao.getDefaultOtherProject()?.let { return it }
        dao.getProjectByName(DEFAULT_OTHER_PROJECT_NAME)?.let { return it }
        val now = System.currentTimeMillis()
        val id = dao.insertProject(
            ProjectEntity(
                name = DEFAULT_OTHER_PROJECT_NAME,
                isDefaultOther = true,
                createdAt = now,
                updatedAt = now,
            )
        )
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

    suspend fun deleteProject(projectId: Long) {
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
                    dao.updateProjectIcon(other.id, remoteProj.iconKey, other.updatedAt)
                }
                other
            } else {
                val existing = dao.getProjectByName(remoteProj.name)
                if (existing != null) {
                    if (remoteProj.iconKey.isNotBlank() && existing.iconKey.isBlank()) {
                        dao.updateProjectIcon(existing.id, remoteProj.iconKey, existing.updatedAt)
                    }
                    existing
                } else {
                    val insertedId = dao.insertProject(
                        ProjectEntity(
                            name = remoteProj.name,
                            iconKey = remoteProj.iconKey,
                            isDefaultOther = false,
                            createdAt = remoteProj.createdAt,
                            updatedAt = remoteProj.updatedAt,
                        )
                    )
                    ProjectEntity(
                        id = insertedId,
                        name = remoteProj.name,
                        iconKey = remoteProj.iconKey,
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
            }
            if (match == null) {
                dao.insertNote(
                    NoteEntity(
                        projectId = targetProjectId,
                        title = remoteNote.title,
                        content = remoteNote.content,
                        createdAt = remoteNote.createdAt,
                        updatedAt = remoteNote.updatedAt,
                    )
                )
                dao.touchProject(targetProjectId, maxOf(remoteNote.updatedAt, System.currentTimeMillis()))
                importedCount++
            } else if (remoteNote.updatedAt > match.updatedAt) {
                dao.updateNote(
                    match.copy(
                        content = remoteNote.content,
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
