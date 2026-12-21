package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.AppDatabase
import com.example.data.JsonBackupSerializer
import com.example.data.NotesRepository
import com.example.ui.markdown.MarkdownBlock
import com.example.ui.markdown.markdownExcerpt
import com.example.ui.markdown.parseMarkdownBlocks
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    private lateinit var database: AppDatabase
    private lateinit var repository: NotesRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = NotesRepository(database.notesDao())
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `app name matches Mes Idee`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("Mes Idée", context.getString(R.string.app_name))
    }

    @Test
    fun `saving note without selected project defaults to Autres`() = runTest {
        val saved = repository.saveNote(
            existingNoteId = null,
            targetProjectId = null,
            title = "Idée rapide",
            content = "# Prototype\n- [ ] Tester",
        )

        val project = repository.getProjectById(saved.projectId)
        assertEquals(NotesRepository.DEFAULT_OTHER_PROJECT_NAME, project?.name)
        assertTrue(project?.isDefaultOther == true)
    }

    @Test
    fun `projects and notes are ordered most recent first and note edits update in place`() = runTest {
        val firstProject = repository.createProject("Projet Alpha")
        Thread.sleep(5)
        val secondProject = repository.createProject("Projet Beta")

        val projectsOrder = repository.projectsWithCount.first()
        assertEquals(secondProject.id, projectsOrder.first().id)

        val firstNote = repository.saveNote(null, firstProject.id, "Note 1", "Contenu 1")
        Thread.sleep(5)
        val secondNote = repository.saveNote(null, firstProject.id, "Note 2", "Contenu 2")

        val notesInFirst = repository.observeNotesForProject(firstProject.id).first()
        assertEquals(listOf(secondNote.id, firstNote.id), notesInFirst.map { it.id })

        Thread.sleep(5)
        repository.saveNote(firstNote.id, firstProject.id, "Note 1 modifiée", "Nouveau contenu")
        val updatedNotes = repository.observeNotesForProject(firstProject.id).first()
        assertEquals(firstNote.id, updatedNotes.first().id)
        assertEquals("Note 1 modifiée", updatedNotes.first().title)

        val updatedProjects = repository.projectsWithCount.first()
        assertEquals(firstProject.id, updatedProjects.first().id)
    }

    @Test
    fun `markdown parser and excerpt handle headings tasks quotes and code`() {
        val md = """
            # Titre Principal
            - [ ] À faire
            - [x] Terminé
            > Une citation
            ```
            val x = 1
            ```
        """.trimIndent()

        val blocks = parseMarkdownBlocks(md)
        assertTrue(blocks[0] is MarkdownBlock.Heading)
        assertTrue(blocks[1] is MarkdownBlock.TaskItem && !(blocks[1] as MarkdownBlock.TaskItem).checked)
        assertTrue(blocks[2] is MarkdownBlock.TaskItem && (blocks[2] as MarkdownBlock.TaskItem).checked)
        assertTrue(blocks[3] is MarkdownBlock.Quote)
        assertTrue(blocks[4] is MarkdownBlock.CodeBlock)

        val excerpt = markdownExcerpt(md, maxLines = 3)
        assertTrue(excerpt.contains("Titre Principal"))
        assertTrue(excerpt.contains("À faire"))
    }

    @Test
    fun `json backup serialization and merge restore preserve projects and notes`() = runTest {
        val proj = repository.createProject("Mon Projet")
        repository.saveNote(null, proj.id, "Ma Note", "# Hello\nLigne 2")

        val json = JsonBackupSerializer.toJsonString(
            pseudo = "Galaxie",
            appVersion = "1.1.0",
            projects = repository.getAllProjectsSnapshot(),
            notes = repository.getAllNotesSnapshot(),
        )

        val snapshot = JsonBackupSerializer.fromJsonString(json)
        assertEquals("Galaxie", snapshot.pseudo)
        assertEquals(1, snapshot.projects.size)
        assertEquals(1, snapshot.notes.size)

        // Importing into a fresh DB restores the project and note
        val context = ApplicationProvider.getApplicationContext<Context>()
        val freshDb = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val freshRepo = NotesRepository(freshDb.notesDao())
            val importedCount = freshRepo.mergeBackup(snapshot.projects, snapshot.notes)
            assertEquals(1, importedCount)
            val restoredProjects = freshRepo.getAllProjectsSnapshot()
            assertEquals("Mon Projet", restoredProjects.first().name)
            val restoredNotes = freshRepo.getAllNotesSnapshot()
            assertEquals("Ma Note", restoredNotes.first().title)
        } finally {
            freshDb.close()
        }
    }

    @Test
    fun `project rename icon update and delete cascade work cleanly`() = runTest {
        val proj = repository.createProject("Brouillon")
        repository.saveNote(null, proj.id, "Note liée", "Contenu")

        val renameOk = repository.renameProject(proj.id, "Idées Finales")
        assertTrue(renameOk.isSuccess)
        repository.updateProjectIcon(proj.id, "idea")

        val updated = repository.getProjectById(proj.id)
        assertEquals("Idées Finales", updated?.name)
        assertEquals("idea", updated?.iconKey)

        val json = JsonBackupSerializer.toJsonString(
            pseudo = "Aidan",
            appVersion = "1.2.0",
            projects = repository.getAllProjectsSnapshot(),
            notes = repository.getAllNotesSnapshot(),
        )
        val parsed = JsonBackupSerializer.fromJsonString(json)
        assertEquals("idea", parsed.projects.first().iconKey)

        repository.deleteProject(proj.id)
        assertEquals(null, repository.getProjectById(proj.id))
        assertTrue(repository.observeNotesForProject(proj.id).first().isEmpty())
    }

    @Test
    fun `editor viewmodel supports undo and redo across edits`() = runTest {
        val vm = com.example.ui.NoteEditorViewModel(
            repository = repository,
            initialNoteId = null,
            initialProjectId = null,
        )
        vm.updateTitle("Titre 1")
        vm.updateContent(
            androidx.compose.ui.text.input.TextFieldValue(
                text = "Bonjour",
                selection = androidx.compose.ui.text.TextRange(7),
            ),
        )
        vm.insertMarkdownSnippet("**", "**")
        assertTrue(vm.uiState.value.canUndo)

        val afterSnippet = vm.uiState.value.content.text
        assertEquals("Bonjour****", afterSnippet)

        vm.undo()
        assertEquals("Bonjour", vm.uiState.value.content.text)
        assertTrue(vm.uiState.value.canRedo)

        vm.redo()
        assertEquals("Bonjour****", vm.uiState.value.content.text)
    }

    @Test
    fun `project custom image and note rename and reminder persist in backup merge`() = runTest {
        val proj = repository.createProject("Voyage")
        repository.updateProjectImage(proj.id, "AQIDBA==")
        val note = repository.saveNote(null, proj.id, "Ancien titre", "Contenu rappel")
        val targetReminder = System.currentTimeMillis() + 3_600_000L

        repository.renameNote(note.id, "Nouveau titre")
        repository.updateNoteReminder(note.id, targetReminder)

        val json = JsonBackupSerializer.toJsonString(
            pseudo = "Galaxie",
            appVersion = "1.4.0",
            projects = repository.getAllProjectsSnapshot(),
            notes = repository.getAllNotesSnapshot(),
        )
        val parsed = JsonBackupSerializer.fromJsonString(json)
        assertEquals("AQIDBA==", parsed.projects.first().imageBase64)
        assertEquals("Nouveau titre", parsed.notes.first().title)
        assertEquals(targetReminder, parsed.notes.first().reminderAt)

        val context = ApplicationProvider.getApplicationContext<Context>()
        val freshDb = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val freshRepo = NotesRepository(freshDb.notesDao())
            freshRepo.mergeBackup(parsed.projects, parsed.notes)
            val restoredProject = freshRepo.getAllProjectsSnapshot().first()
            val restoredNote = freshRepo.getAllNotesSnapshot().first()
            assertEquals("AQIDBA==", restoredProject.imageBase64)
            assertEquals("Nouveau titre", restoredNote.title)
            assertEquals(targetReminder, restoredNote.reminderAt)
        } finally {
            freshDb.close()
        }
    }

    @Test
    fun `reminder next occurrence picks today when future else tomorrow`() {
        val base = java.util.Calendar.getInstance().apply {
            set(2026, java.util.Calendar.DECEMBER, 18, 8, 0, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }.timeInMillis

        val sameDay = com.example.notifications.NoteReminderScheduler.computeNextOccurrence(9, 30, base)
        val sameDayCal = java.util.Calendar.getInstance().apply { timeInMillis = sameDay }
        assertEquals(18, sameDayCal.get(java.util.Calendar.DAY_OF_MONTH))
        assertEquals(9, sameDayCal.get(java.util.Calendar.HOUR_OF_DAY))
        assertEquals(30, sameDayCal.get(java.util.Calendar.MINUTE))

        val nextDay = com.example.notifications.NoteReminderScheduler.computeNextOccurrence(7, 15, base)
        val nextDayCal = java.util.Calendar.getInstance().apply { timeInMillis = nextDay }
        assertEquals(19, nextDayCal.get(java.util.Calendar.DAY_OF_MONTH))
        assertEquals(7, nextDayCal.get(java.util.Calendar.HOUR_OF_DAY))
        assertEquals(15, nextDayCal.get(java.util.Calendar.MINUTE))
    }

    @Test
    fun `clipboard formatter preserves line breaks between first and last text character`() {
        assertEquals(
            "Ligne 1\n\n\nLigne 2",
            com.example.ui.screens.formatNoteTextForClipboard(
                title = "",
                content = "\n\nLigne 1\n\n\nLigne 2\n\n",
            ),
        )
        assertEquals(
            "Titre\n\n\n\nLigne 1\n\nLigne 2",
            com.example.ui.screens.formatNoteTextForClipboard(
                title = "  Titre  ",
                content = "\n\n\nLigne 1\n\nLigne 2\n\n",
            ),
        )
        assertEquals(
            "Titre\n\nLigne 1\n\nLigne 2",
            com.example.ui.screens.formatNoteTextForClipboard(
                title = "Titre",
                content = "Ligne 1\n\nLigne 2\n",
            ),
        )
        assertEquals(
            "",
            com.example.ui.screens.formatNoteTextForClipboard(
                title = "   \n ",
                content = "\n\n  \n",
            ),
        )
    }

    @Test
    fun `sentence caps mode activates on manual newlines and tapped empty lines only`() = runTest {
        val req = android.text.TextUtils.CAP_MODE_SENTENCES

        // Start of note
        val startMode = android.text.TextUtils.getCapsMode("", 0, req)
        assertTrue("Expected uppercase mode at start of note, got $startMode", startMode != 0)

        // After manual Enter key (\n)
        val afterEnter = "Bonjour tout le monde\n"
        val enterMode = android.text.TextUtils.getCapsMode(afterEnter, afterEnter.length, req)
        assertTrue("Expected uppercase mode after manual newline, got $enterMode", enterMode != 0)

        // After tapping an empty line below existing text (jumpToEmptyLine appends \n)
        val vm = com.example.ui.NoteEditorViewModel(
            repository = repository,
            initialNoteId = null,
            initialProjectId = null,
        )
        vm.updateContent(
            androidx.compose.ui.text.input.TextFieldValue(
                text = "Une phrase sans point",
                selection = androidx.compose.ui.text.TextRange(21),
            ),
        )
        vm.jumpToEmptyLine(3)
        val afterJump = vm.uiState.value.content
        assertEquals(afterJump.text.length, afterJump.selection.start)
        val jumpMode = android.text.TextUtils.getCapsMode(afterJump.text, afterJump.selection.start, req)
        assertTrue("Expected uppercase mode after tapping empty line, got $jumpMode", jumpMode != 0)

        // During automatic visual line wrap (long sentence with no \n)
        val softWrapped = "Ceci est une phrase très longue qui continue automatiquement sur la ligne suivante "
        val wrapMode = android.text.TextUtils.getCapsMode(softWrapped, softWrapped.length, req)
        assertEquals("Expected no uppercase mode on soft-wrapped line", 0, wrapMode)
    }

    @Test
    fun `project picker filter is case and accent insensitive and prioritizes prefix matches`() {
        val projects = listOf(
            com.example.data.ProjectEntity(id = 1L, name = "Autres", isDefaultOther = true, createdAt = 1L, updatedAt = 1L),
            com.example.data.ProjectEntity(id = 2L, name = "Mes idées rapides", isDefaultOther = false, createdAt = 2L, updatedAt = 2L),
            com.example.data.ProjectEntity(id = 3L, name = "Idées voyage", isDefaultOther = false, createdAt = 3L, updatedAt = 3L),
            com.example.data.ProjectEntity(id = 4L, name = "Travail", isDefaultOther = false, createdAt = 4L, updatedAt = 4L),
        )

        assertEquals(
            listOf(1L, 2L, 3L, 4L),
            com.example.ui.screens.filterProjectsByQuery(projects, "   ").map { it.id },
        )
        assertEquals(
            listOf(3L, 2L),
            com.example.ui.screens.filterProjectsByQuery(projects, "idee").map { it.id },
        )
        assertEquals(
            listOf(3L, 2L),
            com.example.ui.screens.filterProjectsByQuery(projects, "IDÉ").map { it.id },
        )
        assertTrue(
            com.example.ui.screens.filterProjectsByQuery(projects, "cuisine").isEmpty(),
        )
    }
}
