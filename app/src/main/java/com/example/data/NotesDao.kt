package com.example.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface NotesDao {
    @Query(
        """
        SELECT p.id, p.name, p.iconKey, p.imageBase64, p.isDefaultOther, p.createdAt, p.updatedAt,
               COUNT(n.id) AS noteCount,
               COALESCE(SUM(CASE WHEN n.reminderAt IS NOT NULL AND n.reminderAt > (strftime('%s','now') * 1000) THEN 1 ELSE 0 END), 0) AS activeReminderCount
        FROM projects p
        LEFT JOIN notes n ON p.id = n.projectId
        GROUP BY p.id
        ORDER BY p.updatedAt DESC
        """
    )
    fun observeProjectsWithCount(): Flow<List<ProjectWithCount>>

    @Query("SELECT * FROM projects ORDER BY updatedAt DESC")
    fun observeAllProjects(): Flow<List<ProjectEntity>>

    @Query("SELECT * FROM projects WHERE id = :projectId LIMIT 1")
    fun observeProjectById(projectId: Long): Flow<ProjectEntity?>

    @Query("SELECT * FROM projects WHERE id = :projectId LIMIT 1")
    suspend fun getProjectById(projectId: Long): ProjectEntity?

    @Query("SELECT * FROM projects WHERE isDefaultOther = 1 LIMIT 1")
    suspend fun getDefaultOtherProject(): ProjectEntity?

    @Query("SELECT * FROM projects WHERE LOWER(TRIM(name)) = LOWER(TRIM(:name)) LIMIT 1")
    suspend fun getProjectByName(name: String): ProjectEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertProject(project: ProjectEntity): Long

    @Query("UPDATE projects SET updatedAt = :timestamp WHERE id = :projectId")
    suspend fun touchProject(projectId: Long, timestamp: Long)

    @Query("UPDATE projects SET name = :newName, updatedAt = :timestamp WHERE id = :projectId")
    suspend fun renameProject(projectId: Long, newName: String, timestamp: Long)

    @Query("UPDATE projects SET iconKey = :iconKey, updatedAt = :timestamp WHERE id = :projectId")
    suspend fun updateProjectIcon(projectId: Long, iconKey: String, timestamp: Long)

    @Query("UPDATE projects SET imageBase64 = :imageBase64, updatedAt = :timestamp WHERE id = :projectId")
    suspend fun updateProjectImage(projectId: Long, imageBase64: String, timestamp: Long)

    @Query("DELETE FROM projects WHERE id = :projectId")
    suspend fun deleteProjectById(projectId: Long)

    @Query("SELECT * FROM notes WHERE projectId = :projectId ORDER BY updatedAt DESC")
    fun observeNotesForProject(projectId: Long): Flow<List<NoteEntity>>

    @Query("SELECT * FROM notes WHERE id = :noteId LIMIT 1")
    suspend fun getNoteById(noteId: Long): NoteEntity?

    @Query("SELECT * FROM notes WHERE reminderAt IS NOT NULL")
    suspend fun getNotesWithReminder(): List<NoteEntity>

    @Query("UPDATE notes SET title = :newTitle, updatedAt = :timestamp WHERE id = :noteId")
    suspend fun renameNote(noteId: Long, newTitle: String, timestamp: Long)

    @Query("UPDATE notes SET reminderAt = :reminderAt, updatedAt = :timestamp WHERE id = :noteId")
    suspend fun updateNoteReminder(noteId: Long, reminderAt: Long?, timestamp: Long)

    @Query("UPDATE notes SET isNotDone = :isNotDone, updatedAt = :timestamp WHERE id = :noteId")
    suspend fun updateNoteNotDone(noteId: Long, isNotDone: Boolean, timestamp: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertNote(note: NoteEntity): Long

    @Update
    suspend fun updateNote(note: NoteEntity)

    @Query("SELECT * FROM projects ORDER BY updatedAt DESC")
    suspend fun getAllProjectsSnapshot(): List<ProjectEntity>

    @Query("SELECT * FROM notes ORDER BY updatedAt DESC")
    suspend fun getAllNotesSnapshot(): List<NoteEntity>

    @Query("DELETE FROM notes WHERE id = :noteId")
    suspend fun deleteNoteById(noteId: Long)
}
