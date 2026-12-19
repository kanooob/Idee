package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.AppDatabase
import com.example.data.JsonBackupSerializer
import com.example.data.NotesRepository
import com.example.nostr.NostrCrypto
import com.example.nostr.NostrSyncClient
import com.example.ui.markdown.MarkdownBlock
import com.example.ui.markdown.markdownExcerpt
import com.example.ui.markdown.parseMarkdownBlocks
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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
    fun `nostr crypto keys bech32 schnorr signature and aes encryption roundtrip`() {
        val priv = NostrCrypto.generatePrivateKey()
        val pub = NostrCrypto.derivePublicKeyXOnly(priv)
        val nsec = NostrCrypto.encodeNsec(priv)
        val npub = NostrCrypto.encodeNpub(pub)

        assertTrue(nsec.startsWith("nsec1"))
        assertTrue(npub.startsWith("npub1"))
        assertArrayEquals(priv, NostrCrypto.parsePrivateKeyInput(nsec))
        assertArrayEquals(priv, NostrCrypto.parsePrivateKeyInput(NostrCrypto.toHex(priv)))

        val msg = NostrCrypto.sha256("hello nostr".toByteArray())
        val sig = NostrCrypto.signSchnorrBip340(msg, priv)
        assertTrue(NostrCrypto.verifySchnorrBip340(msg, pub, sig))

        val encrypted = NostrCrypto.encryptBackupPayload("{\"test\":true}", priv)
        assertEquals("{\"test\":true}", NostrCrypto.decryptBackupPayload(encrypted, priv))

        val event = NostrSyncClient().buildSignedBackupEventJson("{\"ok\":1}", priv, 1766040000L)
        val evIdBytes = NostrCrypto.fromHexOrNull(event.getString("id"))
        val evSigBytes = event.getString("sig").let { hex ->
            ByteArray(64) { i -> hex.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
        }
        assertNotNull(evIdBytes)
        assertTrue(NostrCrypto.verifySchnorrBip340(evIdBytes!!, pub, evSigBytes))
    }

    @Test
    fun `json backup serialization and merge restore preserve projects and notes`() = runTest {
        val proj = repository.createProject("Nostr Projet")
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
            assertEquals("Nostr Projet", restoredProjects.first().name)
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
}
