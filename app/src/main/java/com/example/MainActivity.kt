package com.example

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.data.AppDatabase
import com.example.data.NotesRepository
import com.example.data.UserPreferencesRepository
import com.example.notifications.NoteReminderScheduler
import com.example.ui.NoteEditorViewModel
import com.example.ui.NotesViewModel
import com.example.ui.formatRelativeDateTime
import com.example.ui.components.CloudedFirstLaunchRestoreHost
import com.example.ui.components.CloudedStartupSyncHost
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.NoteEditorScreen
import com.example.ui.screens.ProjectNotesScreen
import com.example.ui.screens.SettingsDataScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.WelcomeScreen
import com.example.ui.theme.MesIdeeTheme
import com.example.clouded.BackupArtifact
import com.example.clouded.CloudedDepositResult
import com.example.clouded.CloudedVaultClient
import com.example.update.GitHubUpdateChecker
import com.example.update.UpdateCheckResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

const val ROUTE_HOME = "home"
const val ROUTE_PROJECT = "project/{projectId}"
const val ROUTE_EDITOR = "editor?noteId={noteId}&projectId={projectId}"
const val ROUTE_SETTINGS = "settings"
const val ROUTE_SETTINGS_DATA = "settings/data"

data class NotificationOpenTarget(
    val noteId: Long,
    val projectId: Long,
    val eventId: Long = System.nanoTime(),
)

class MainActivity : ComponentActivity() {
    private val _pendingNotificationTarget = MutableStateFlow<NotificationOpenTarget?>(null)
    private val pendingNotificationTarget: StateFlow<NotificationOpenTarget?> =
        _pendingNotificationTarget.asStateFlow()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleNotificationIntent(intent)
        setContent {
            MesIdeeTheme {
                MesIdeeApp(
                    pendingNotificationTarget = pendingNotificationTarget,
                    onConsumeNotificationTarget = { _pendingNotificationTarget.value = null },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleNotificationIntent(intent)
    }

    private fun handleNotificationIntent(intent: Intent?) {
        if (intent == null) return
        val noteId = intent.getLongExtra(NoteReminderScheduler.EXTRA_NOTE_ID, -1L)
        val projectId = intent.getLongExtra(NoteReminderScheduler.EXTRA_PROJECT_ID, -1L)
        if (noteId > 0L) {
            _pendingNotificationTarget.value = NotificationOpenTarget(
                noteId = noteId,
                projectId = projectId,
            )
            intent.removeExtra(NoteReminderScheduler.EXTRA_NOTE_ID)
            intent.removeExtra(NoteReminderScheduler.EXTRA_PROJECT_ID)
        }
    }
}

@Composable
fun MesIdeeApp(
    pendingNotificationTarget: StateFlow<NotificationOpenTarget?> = remember { MutableStateFlow(null) },
    onConsumeNotificationTarget: () -> Unit = {},
) {
    val context = LocalContext.current.applicationContext
    val app = context as? MesIdeeApplication
    val repository = remember(app) {
        app?.notesRepository ?: NotesRepository(AppDatabase.getInstance(context).notesDao())
    }
    val prefsRepository = remember(app) {
        app?.userPreferencesRepository ?: UserPreferencesRepository(context)
    }
    val notesViewModel: NotesViewModel = viewModel(
        factory = NotesViewModel.provideFactory(
            repository = repository,
            prefsRepository = prefsRepository,
        ),
    )

    val userPrefs by notesViewModel.userPreferences.collectAsStateWithLifecycle()
    val prefs = userPrefs

    if (prefs == null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
        )
        return
    }

    if (!prefs.onboardingCompleted) {
        WelcomeScreen(
            viewModel = notesViewModel,
            onCompleted = {},
        )
        return
    }

    val navController = rememberNavController()
    val updateStatus by notesViewModel.updateStatus.collectAsStateWithLifecycle()
    val notificationTarget by pendingNotificationTarget.collectAsStateWithLifecycle()
    val toastContext = LocalContext.current
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            NoteReminderScheduler.ensureChannel(context)
            val reminderNotes = notesViewModel.getNotesWithReminder()
            if (reminderNotes.isNotEmpty()) {
                NoteReminderScheduler.syncAll(context, reminderNotes)
            }
        }
    }

    LaunchedEffect(notificationTarget) {
        val target = notificationTarget ?: return@LaunchedEffect
        val route = if (target.projectId > 0L) {
            "editor?noteId=${target.noteId}&projectId=${target.projectId}"
        } else {
            "editor?noteId=${target.noteId}"
        }
        navController.navigate(route) {
            launchSingleTop = true
        }
        onConsumeNotificationTarget()
    }

    val availableUpdate = (updateStatus.result as? UpdateCheckResult.UpdateAvailable)
        ?.takeIf { it.latestVersion != prefs.dismissedUpdateVersion }

    var pendingAutoBackupArtifact by remember { mutableStateOf<BackupArtifact?>(null) }
    var isAutoBackupRunning by remember { mutableStateOf(false) }

    val autoCloudedDepositLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val artifactToDelete = pendingAutoBackupArtifact
        pendingAutoBackupArtifact = null
        CloudedVaultClient.cleanupTempFile(context, artifactToDelete?.file)
        isAutoBackupRunning = false

        when (val outcome = CloudedVaultClient.parseDepositResult(context, result.resultCode, result.data)) {
            is CloudedDepositResult.Deposited -> {
                CloudedVaultClient.recordLastSyncedBackup(
                    context = context,
                    sha256Hex = outcome.sha256Hex ?: artifactToDelete?.sha256Hex,
                    filename = outcome.filename ?: artifactToDelete?.file?.name,
                    sizeBytes = if (outcome.sizeBytes > 0L) outcome.sizeBytes else (artifactToDelete?.sizeBytes ?: 0L),
                    timestampSeconds = if (outcome.timestampSeconds > 0L) outcome.timestampSeconds else (System.currentTimeMillis() / 1000L),
                )
                val msg = if (!outcome.filename.isNullOrBlank()) {
                    toastContext.getString(R.string.settings_clouded_export_success, outcome.filename)
                } else {
                    toastContext.getString(R.string.settings_clouded_export_success_no_name)
                }
                Toast.makeText(toastContext, msg, Toast.LENGTH_SHORT).show()
            }
            is CloudedDepositResult.Error -> {
                if (!outcome.errorCode.isNullOrBlank() || !outcome.errorMessage.isNullOrBlank()) {
                    val msg = CloudedVaultClient.formatErrorMessage(
                        context = toastContext,
                        errorCode = outcome.errorCode,
                        errorMessage = outcome.errorMessage,
                    )
                    Toast.makeText(toastContext, msg, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    val triggerAutoCloudedBackup: () -> Unit = {
        if (prefs.autoCloudedBackupAfterNote && !isAutoBackupRunning) {
            isAutoBackupRunning = true
            scope.launch {
                val availability = withContext(Dispatchers.IO) {
                    CloudedVaultClient.checkAvailability(context)
                }
                if (!availability.isInstalled || !availability.supportsDeposit) {
                    isAutoBackupRunning = false
                    return@launch
                }
                var artifact: BackupArtifact? = null
                try {
                    val jsonContent = notesViewModel.buildJsonExport()
                    artifact = withContext(Dispatchers.IO) {
                        CloudedVaultClient.createBackupZipFile(
                            context = context,
                            jsonContent = jsonContent,
                        )
                    }
                    val depositIntent = CloudedVaultClient.buildDepositIntent(
                        context = context,
                        artifact = artifact,
                        appName = context.getString(R.string.app_name),
                    )
                    pendingAutoBackupArtifact = artifact
                    autoCloudedDepositLauncher.launch(depositIntent)
                } catch (_: ActivityNotFoundException) {
                    pendingAutoBackupArtifact = null
                    CloudedVaultClient.cleanupTempFile(context, artifact?.file)
                    isAutoBackupRunning = false
                } catch (_: Exception) {
                    pendingAutoBackupArtifact = null
                    CloudedVaultClient.cleanupTempFile(context, artifact?.file)
                    isAutoBackupRunning = false
                    Toast.makeText(
                        toastContext,
                        toastContext.getString(R.string.settings_clouded_export_error),
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
        }
    }

    CloudedFirstLaunchRestoreHost(
        viewModel = notesViewModel,
        completeOnboardingIfBlank = false,
    )

    CloudedStartupSyncHost(
        viewModel = notesViewModel,
        enabled = prefs.checkCloudSyncOnStartup,
    )

    NavHost(
        navController = navController,
        startDestination = ROUTE_HOME,
    ) {
        composable(route = ROUTE_HOME) {
            val projects by notesViewModel.projectsWithCount.collectAsStateWithLifecycle()
            HomeScreen(
                pseudo = prefs.pseudo,
                projects = projects,
                onProjectClick = { projectId ->
                    navController.navigate("project/$projectId")
                },
                onNewNoteClick = {
                    navController.navigate("editor")
                },
                onSettingsClick = {
                    navController.navigate(ROUTE_SETTINGS)
                },
                onRenameProject = { projectId, newName, onResult ->
                    scope.launch {
                        val res = notesViewModel.renameProject(projectId, newName)
                        if (res.isSuccess) {
                            Toast.makeText(
                                toastContext,
                                toastContext.getString(R.string.project_renamed_toast),
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                        onResult(res)
                    }
                },
                onUpdateProjectIcon = { projectId, iconKey ->
                    notesViewModel.updateProjectIcon(projectId, iconKey)
                },
                onUpdateProjectImage = { projectId, imageBase64 ->
                    notesViewModel.updateProjectImage(projectId, imageBase64)
                    if (imageBase64.isNotBlank()) {
                        Toast.makeText(
                            toastContext,
                            toastContext.getString(R.string.project_image_saved_toast),
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                },
                onDeleteProject = { projectId ->
                    scope.launch {
                        val notesWithReminder = notesViewModel.getNotesWithReminder()
                            .filter { it.projectId == projectId }
                        notesWithReminder.forEach { NoteReminderScheduler.cancel(context, it.id) }
                        notesViewModel.deleteProject(projectId) {
                            Toast.makeText(
                                toastContext,
                                toastContext.getString(R.string.project_deleted_toast),
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                    }
                },
                availableUpdateVersion = availableUpdate?.latestVersion,
                onOpenUpdateClick = {
                    val safeUrl = availableUpdate?.releaseUrl
                        ?.let { GitHubUpdateChecker.sanitizeGitHubUrl(it) }
                        ?: GitHubUpdateChecker.REPO_RELEASES_URL
                    try {
                        toastContext.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(safeUrl)))
                    } catch (_: Exception) {
                        Toast.makeText(
                            toastContext,
                            "Impossible d'ouvrir le navigateur",
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                },
                onDismissUpdateClick = {
                    availableUpdate?.latestVersion?.let { notesViewModel.dismissUpdateBanner(it) }
                },
            )
        }

        composable(route = ROUTE_SETTINGS) {
            SettingsScreen(
                viewModel = notesViewModel,
                onBackClick = { navController.popBackStack() },
                onOpenDataMenu = { navController.navigate(ROUTE_SETTINGS_DATA) },
            )
        }

        composable(route = ROUTE_SETTINGS_DATA) {
            SettingsDataScreen(
                viewModel = notesViewModel,
                onBackClick = { navController.popBackStack() },
            )
        }

        composable(
            route = ROUTE_PROJECT,
            arguments = listOf(
                navArgument("projectId") { type = NavType.LongType },
            ),
        ) { backStackEntry ->
            val projectId = backStackEntry.arguments?.getLong("projectId") ?: return@composable
            val project by remember(projectId) {
                notesViewModel.observeProject(projectId)
            }.collectAsStateWithLifecycle(initialValue = null)
            val notes by remember(projectId) {
                notesViewModel.observeNotesForProject(projectId)
            }.collectAsStateWithLifecycle(initialValue = emptyList())

            ProjectNotesScreen(
                project = project,
                notes = notes,
                reminderHour = prefs.reminderHour,
                reminderMinute = prefs.reminderMinute,
                onBackClick = { navController.popBackStack() },
                onNoteClick = { noteId ->
                    navController.navigate("editor?noteId=$noteId&projectId=$projectId")
                },
                onNewNoteClick = {
                    navController.navigate("editor?projectId=$projectId")
                },
                onRenameProject = { id, newName, onResult ->
                    scope.launch {
                        val res = notesViewModel.renameProject(id, newName)
                        if (res.isSuccess) {
                            Toast.makeText(
                                toastContext,
                                toastContext.getString(R.string.project_renamed_toast),
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                        onResult(res)
                    }
                },
                onUpdateProjectIcon = { id, iconKey ->
                    notesViewModel.updateProjectIcon(id, iconKey)
                },
                onUpdateProjectImage = { id, imageBase64 ->
                    notesViewModel.updateProjectImage(id, imageBase64)
                    if (imageBase64.isNotBlank()) {
                        Toast.makeText(
                            toastContext,
                            toastContext.getString(R.string.project_image_saved_toast),
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                },
                onDeleteProject = { id ->
                    scope.launch {
                        val notesWithReminder = notesViewModel.getNotesWithReminder()
                            .filter { it.projectId == id }
                        notesWithReminder.forEach { NoteReminderScheduler.cancel(context, it.id) }
                        notesViewModel.deleteProject(id) {
                            Toast.makeText(
                                toastContext,
                                toastContext.getString(R.string.project_deleted_toast),
                                Toast.LENGTH_SHORT,
                            ).show()
                            navController.popBackStack()
                        }
                    }
                },
                onRenameNote = { noteId, newTitle ->
                    notesViewModel.renameNote(noteId, newTitle) {
                        Toast.makeText(
                            toastContext,
                            toastContext.getString(R.string.note_renamed_toast),
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                },
                onToggleNoteNotDone = { noteId, isNotDone ->
                    notesViewModel.updateNoteNotDone(noteId, isNotDone) {
                        val msgRes = if (isNotDone) {
                            R.string.note_marked_not_done_toast
                        } else {
                            R.string.note_marked_done_toast
                        }
                        Toast.makeText(
                            toastContext,
                            toastContext.getString(msgRes),
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                },
                onScheduleNoteReminder = { note, triggerAtMillis ->
                    notesViewModel.updateNoteReminder(note.id, triggerAtMillis) {
                        NoteReminderScheduler.schedule(
                            context = context,
                            noteId = note.id,
                            projectId = note.projectId,
                            triggerAtMillis = triggerAtMillis,
                        )
                        Toast.makeText(
                            toastContext,
                            toastContext.getString(
                                R.string.note_reminder_scheduled_toast,
                                formatRelativeDateTime(triggerAtMillis),
                            ),
                            Toast.LENGTH_LONG,
                        ).show()
                    }
                },
                onCancelNoteReminder = { noteId ->
                    NoteReminderScheduler.cancel(context, noteId)
                    notesViewModel.updateNoteReminder(noteId, null) {
                        Toast.makeText(
                            toastContext,
                            toastContext.getString(R.string.note_reminder_cancelled_toast),
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                },
                onDeleteNote = { noteId ->
                    NoteReminderScheduler.cancel(context, noteId)
                    notesViewModel.deleteNote(noteId) {
                        Toast.makeText(
                            toastContext,
                            toastContext.getString(R.string.note_deleted_toast),
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                },
            )
        }

        composable(
            route = ROUTE_EDITOR,
            arguments = listOf(
                navArgument("noteId") {
                    type = NavType.LongType
                    defaultValue = -1L
                },
                navArgument("projectId") {
                    type = NavType.LongType
                    defaultValue = -1L
                },
            ),
        ) { backStackEntry ->
            val rawNoteId = backStackEntry.arguments?.getLong("noteId") ?: -1L
            val rawProjectId = backStackEntry.arguments?.getLong("projectId") ?: -1L
            val noteId = rawNoteId.takeIf { it > 0L }
            val projectId = rawProjectId.takeIf { it > 0L }

            val editorViewModel: NoteEditorViewModel = viewModel(
                key = "editor_${noteId ?: -1L}_${projectId ?: -1L}",
                factory = NoteEditorViewModel.provideFactory(
                    repository = repository,
                    initialNoteId = noteId,
                    initialProjectId = projectId,
                ),
            )

            NoteEditorScreen(
                viewModel = editorViewModel,
                onNoteSaved = { triggerAutoCloudedBackup() },
                onNavigateBack = { targetProjectId ->
                    if (targetProjectId != null && targetProjectId > 0L) {
                        val previousEntry = navController.previousBackStackEntry
                        val prevRoute = previousEntry?.destination?.route
                        val prevProjectId = previousEntry?.arguments?.getLong("projectId")
                        if (prevRoute == ROUTE_PROJECT && prevProjectId == targetProjectId) {
                            navController.popBackStack()
                        } else {
                            navController.navigate("project/$targetProjectId") {
                                popUpTo(ROUTE_HOME) { inclusive = false }
                                launchSingleTop = true
                            }
                        }
                    } else {
                        navController.popBackStack()
                    }
                },
            )
        }
    }
}
