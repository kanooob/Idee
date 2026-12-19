package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.ProjectWithCount
import com.example.ui.components.ProjectAvatar
import com.example.ui.components.ProjectEditTarget
import com.example.ui.components.ProjectOptionsSheet
import com.example.ui.formatRelativeDateTime

private fun pickRandomGreeting(pseudo: String): String {
    val cleanPseudo = pseudo.trim()
    if (cleanPseudo.isEmpty()) {
        val fallback = listOf(
            "Salut ! Prêt à noter ?",
            "Bonjour ! Une idée en tête ?",
            "Bienvenue dans votre espace de notes",
            "À vos idées !",
        )
        return fallback.random()
    }
    val templates = listOf(
        "Salut %s !",
        "Bonjour %s",
        "Coucou %s, prêt à noter ?",
        "Ravi de vous revoir, %s",
        "Une idée en tête, %s ?",
        "Quoi de neuf aujourd'hui, %s ?",
        "Bonne inspiration, %s !",
        "À vos notes, %s !",
        "C'est parti, %s !",
        "Toujours inspiré, %s ?",
        "Bienvenue dans vos idées, %s",
        "On écrit quoi aujourd'hui, %s ?",
    )
    return templates.random().format(cleanPseudo)
}

@Composable
fun HomeScreen(
    pseudo: String,
    nostrEnabled: Boolean,
    isSyncing: Boolean,
    projects: List<ProjectWithCount>,
    onProjectClick: (Long) -> Unit,
    onNewNoteClick: () -> Unit,
    onSyncClick: () -> Unit,
    onSettingsClick: () -> Unit,
    onRenameProject: (projectId: Long, newName: String, onResult: (Result<Unit>) -> Unit) -> Unit,
    onUpdateProjectIcon: (projectId: Long, iconKey: String) -> Unit,
    onUpdateProjectImage: (projectId: Long, imageBase64: String) -> Unit,
    onDeleteProject: (projectId: Long) -> Unit,
    availableUpdateVersion: String? = null,
    onOpenUpdateClick: () -> Unit = {},
    onDismissUpdateClick: () -> Unit = {},
) {
    val greeting = remember(pseudo) { pickRandomGreeting(pseudo) }
    val haptics = LocalHapticFeedback.current
    var editingProject by remember { mutableStateOf<ProjectWithCount?>(null) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        floatingActionButton = {
            FloatingActionButton(
                onClick = onNewNoteClick,
                shape = RoundedCornerShape(18.dp),
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 4.dp),
                modifier = Modifier
                    .navigationBarsPadding()
                    .testTag("fab_new_note"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.EditNote,
                    contentDescription = stringResource(R.string.cd_new_note),
                    modifier = Modifier.size(28.dp),
                )
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .statusBarsPadding(),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 720.dp),
            ) {
                // Samsung Notes-inspired top header with creative greeting & settings
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 24.dp, end = 12.dp, top = 18.dp, bottom = 14.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.displaySmall,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = greeting,
                            style = MaterialTheme.typography.bodyLarge.copy(
                                fontWeight = FontWeight.Medium,
                            ),
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("home_greeting_subtitle"),
                        )
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (nostrEnabled) {
                            IconButton(
                                enabled = !isSyncing,
                                onClick = onSyncClick,
                                modifier = Modifier.testTag("home_sync_button"),
                            ) {
                                if (isSyncing) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(20.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Outlined.CloudUpload,
                                        contentDescription = stringResource(R.string.cd_sync_nostr),
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(24.dp),
                                    )
                                }
                            }
                        }

                        IconButton(
                            onClick = onSettingsClick,
                            modifier = Modifier.testTag("home_settings_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Settings,
                                contentDescription = stringResource(R.string.cd_settings),
                                tint = MaterialTheme.colorScheme.onBackground,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                    }
                }

                if (!availableUpdateVersion.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .padding(bottom = 10.dp)
                            .testTag("home_update_banner"),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.SystemUpdate,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = stringResource(
                                    R.string.home_update_banner_title,
                                    availableUpdateVersion,
                                ),
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(
                                onClick = onDismissUpdateClick,
                                modifier = Modifier.testTag("home_update_dismiss_button"),
                            ) {
                                Text(stringResource(R.string.home_update_banner_later))
                            }
                            TextButton(
                                onClick = onOpenUpdateClick,
                                modifier = Modifier.testTag("home_update_open_button"),
                            ) {
                                Text(
                                    text = stringResource(R.string.home_update_banner_action),
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                    }
                }

                if (projects.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(32.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Folder,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                                modifier = Modifier.size(56.dp),
                            )
                            Text(
                                text = stringResource(R.string.empty_projects_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onBackground,
                            )
                            Text(
                                text = stringResource(R.string.empty_projects_hint),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("projects_list"),
                        contentPadding = PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = 4.dp,
                            bottom = 96.dp,
                        ),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(
                            items = projects,
                            key = { it.id },
                        ) { project ->
                            ProjectListItem(
                                project = project,
                                onClick = { onProjectClick(project.id) },
                                onLongClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    editingProject = project
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    val activeTarget = editingProject?.let { target ->
        projects.firstOrNull { it.id == target.id } ?: target
    }
    if (activeTarget != null) {
        ProjectOptionsSheet(
            project = ProjectEditTarget(
                id = activeTarget.id,
                name = activeTarget.name,
                iconKey = activeTarget.iconKey,
                imageBase64 = activeTarget.imageBase64,
                isDefaultOther = activeTarget.isDefaultOther,
            ),
            onDismiss = { editingProject = null },
            onRename = { newName, onError ->
                onRenameProject(activeTarget.id, newName) { result ->
                    result.onSuccess {
                        editingProject = null
                    }.onFailure { err ->
                        onError(err.message ?: "Nom invalide")
                    }
                }
            },
            onSelectIcon = { iconKey ->
                onUpdateProjectIcon(activeTarget.id, iconKey)
            },
            onUpdateImage = { imageBase64 ->
                onUpdateProjectImage(activeTarget.id, imageBase64)
            },
            onDeleteConfirmed = {
                editingProject = null
                onDeleteProject(activeTarget.id)
            },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ProjectListItem(
    project: ProjectWithCount,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val countLabel = when (project.noteCount) {
        0 -> stringResource(R.string.project_notes_count_zero)
        1 -> stringResource(R.string.project_notes_count_one)
        else -> stringResource(R.string.project_notes_count_many, project.noteCount)
    }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        tonalElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            )
            .testTag("project_card_${project.id}"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ProjectAvatar(
                iconKey = project.iconKey,
                imageBase64 = project.imageBase64,
                isDefaultOther = project.isDefaultOther,
                size = 46.dp,
                cornerRadius = 14.dp,
                iconSize = 24.dp,
            )

            Spacer(modifier = Modifier.width(16.dp))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = project.name,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (project.isDefaultOther) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                        ) {
                            Text(
                                text = stringResource(R.string.default_project_badge),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                        }
                    }
                }

                Text(
                    text = "$countLabel  •  ${formatRelativeDateTime(project.updatedAt)}",
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Spacer(modifier = Modifier.width(8.dp))

            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = stringResource(R.string.cd_open_project),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}
