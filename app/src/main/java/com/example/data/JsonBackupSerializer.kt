package com.example.data

import org.json.JSONArray
import org.json.JSONObject

data class NotesBackupSnapshot(
    val pseudo: String,
    val exportedAt: Long,
    val projects: List<ProjectEntity>,
    val notes: List<NoteEntity>,
)

object JsonBackupSerializer {

    fun toJsonString(
        pseudo: String,
        appVersion: String,
        projects: List<ProjectEntity>,
        notes: List<NoteEntity>,
        exportedAt: Long = System.currentTimeMillis(),
    ): String {
        val root = JSONObject().apply {
            put("app", "Mes Idée")
            put("package", "fr.galaxie.idee")
            put("schemaVersion", 3)
            put("appVersion", appVersion)
            put("exportedAt", exportedAt)
            put("pseudo", pseudo)

            val projectsArray = JSONArray()
            projects.forEach { p ->
                projectsArray.put(
                    JSONObject().apply {
                        put("id", p.id)
                        put("name", p.name)
                        put("iconKey", p.iconKey)
                        put("imageBase64", p.imageBase64)
                        put("isDefaultOther", p.isDefaultOther)
                        put("createdAt", p.createdAt)
                        put("updatedAt", p.updatedAt)
                    }
                )
            }
            put("projects", projectsArray)

            val notesArray = JSONArray()
            notes.forEach { n ->
                notesArray.put(
                    JSONObject().apply {
                        put("id", n.id)
                        put("projectId", n.projectId)
                        put("title", n.title)
                        put("content", n.content)
                        if (n.reminderAt != null && n.reminderAt > 0L) {
                            put("reminderAt", n.reminderAt)
                        }
                        if (n.isNotDone) {
                            put("isNotDone", true)
                        }
                        put("createdAt", n.createdAt)
                        put("updatedAt", n.updatedAt)
                    }
                )
            }
            put("notes", notesArray)
        }
        return root.toString(2)
    }

    fun fromJsonString(json: String): NotesBackupSnapshot {
        val root = JSONObject(json)
        if (!root.has("projects") && !root.has("notes")) {
            throw IllegalArgumentException("Structure JSON non reconnue")
        }
        val pseudo = root.optString("pseudo", "")
        val exportedAt = root.optLong("exportedAt", System.currentTimeMillis())

        val projects = mutableListOf<ProjectEntity>()
        val projectsArray = root.optJSONArray("projects") ?: JSONArray()
        for (i in 0 until projectsArray.length()) {
            val obj = projectsArray.getJSONObject(i)
            projects.add(
                ProjectEntity(
                    id = obj.optLong("id", (i + 1).toLong()),
                    name = obj.getString("name"),
                    iconKey = obj.optString("iconKey", ""),
                    imageBase64 = obj.optString("imageBase64", ""),
                    isDefaultOther = obj.optBoolean("isDefaultOther", false),
                    createdAt = obj.optLong("createdAt", exportedAt),
                    updatedAt = obj.optLong("updatedAt", exportedAt),
                )
            )
        }

        val notes = mutableListOf<NoteEntity>()
        val notesArray = root.optJSONArray("notes") ?: JSONArray()
        for (i in 0 until notesArray.length()) {
            val obj = notesArray.getJSONObject(i)
            val rawReminder = if (obj.has("reminderAt") && !obj.isNull("reminderAt")) {
                obj.optLong("reminderAt", 0L).takeIf { it > 0L }
            } else {
                null
            }
            notes.add(
                NoteEntity(
                    id = obj.optLong("id", (i + 1).toLong()),
                    projectId = obj.optLong("projectId", 0L),
                    title = obj.optString("title", ""),
                    content = obj.optString("content", ""),
                    reminderAt = rawReminder,
                    isNotDone = obj.optBoolean("isNotDone", false),
                    createdAt = obj.optLong("createdAt", exportedAt),
                    updatedAt = obj.optLong("updatedAt", exportedAt),
                )
            )
        }

        return NotesBackupSnapshot(
            pseudo = pseudo,
            exportedAt = exportedAt,
            projects = projects,
            notes = notes,
        )
    }
}
