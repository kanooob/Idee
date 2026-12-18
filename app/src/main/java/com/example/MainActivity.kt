package com.example

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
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
import com.example.ui.NoteEditorViewModel
import com.example.ui.NotesViewModel
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.NoteEditorScreen
import com.example.ui.screens.ProjectNotesScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.WelcomeScreen
import com.example.ui.theme.MesIdeeTheme
import kotlinx.coroutines.launch

const val ROUTE_HOME = "home"
const val ROUTE_PROJECT = "project/{projectId}"
const val ROUTE_EDITOR = "editor?noteId={noteId}&projectId={projectId}"
const val ROUTE_SETTINGS = "settings"

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MesIdeeTheme {
                MesIdeeApp()
            }
        }
    }
}

@Composable
fun MesIdeeApp() {
    val context = LocalContext.current.applicationContext
    val repository = remember {
        NotesRepository(AppDatabase.getInstance(context).notesDao())
    }
    val prefsRepository = remember {
        UserPreferencesRepository(context)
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
    val nostrStatus by notesViewModel.nostrStatus.collectAsStateWithLifecycle()
    val toastContext = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    LaunchedEffect(nostrStatus.lastMessage) {
        val msg = nostrStatus.lastMessage
        if (msg != null && navController.currentDestination?.route == ROUTE_HOME) {
            Toast.makeText(toastContext, msg, Toast.LENGTH_SHORT).show()
            notesViewModel.clearNostrStatusMessage()
        }
    }

    NavHost(
        navController = navController,
        startDestination = ROUTE_HOME,
    ) {
        composable(route = ROUTE_HOME) {
            val projects by notesViewModel.projectsWithCount.collectAsStateWithLifecycle()
            HomeScreen(
                pseudo = prefs.pseudo,
                nostrEnabled = prefs.nostrEnabled,
                isSyncing = nostrStatus.isSyncing,
                projects = projects,
                onProjectClick = { projectId ->
                    navController.navigate("project/$projectId")
                },
                onNewNoteClick = {
                    navController.navigate("editor")
                },
                onSyncClick = {
                    notesViewModel.syncToNostrNow(silent = false)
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
                onDeleteProject = { projectId ->
                    notesViewModel.deleteProject(projectId) {
                        Toast.makeText(
                            toastContext,
                            toastContext.getString(R.string.project_deleted_toast),
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                },
            )
        }

        composable(route = ROUTE_SETTINGS) {
            SettingsScreen(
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
                onDeleteProject = { id ->
                    notesViewModel.deleteProject(id) {
                        Toast.makeText(
                            toastContext,
                            toastContext.getString(R.string.project_deleted_toast),
                            Toast.LENGTH_SHORT,
                        ).show()
                        navController.popBackStack()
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
                onNoteSaved = {
                    notesViewModel.syncToNostrNow(silent = true)
                },
                onNavigateBack = { navController.popBackStack() },
            )
        }
    }
}
