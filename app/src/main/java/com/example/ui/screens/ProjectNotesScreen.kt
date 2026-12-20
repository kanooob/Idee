package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.PendingActions
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import com.example.data.NoteEntity
import com.example.data.ProjectEntity
import com.example.ui.components.NoteOptionsSheet
import com.example.ui.components.ProjectAvatar
import com.example.ui.components.ProjectEditTarget
import com.example.ui.components.ProjectOptionsSheet
import com.example.ui.formatRelativeDateTime
import com.example.ui.markdown.markdownExcerpt

@Composable
fun ProjectNotesScreen(
    project: ProjectEntity?,
    notes: List<NoteEntity>,
    reminderHour: Int,
    reminderMinute: Int,
    onBackClick: () -> Unit,
    onNoteClick: (Long) -> Unit,
    onNewNoteClick: () -> Unit,
    onRenameProject: (projectId: Long, newName: String, onResult: (Result<Unit>) -> Unit) -> Unit,
    onUpdateProjectIcon: (projectId: Long, iconKey: String) -> Unit,
    onUpdateProjectImage: (projectId: Long, imageBase64: String) -> Unit,
    onDeleteProject: (projectId: Long) -> Unit,
    onRenameNote: (noteId: Long, newTitle: String) -> Unit,
    onToggleNoteNotDone: (noteId: Long, isNotDone: Boolean) -> Unit,
    onScheduleNoteReminder: (note: NoteEntity, triggerAtMillis: Long) -> Unit,
    onCancelNoteReminder: (noteId: Long) -> Unit,
    onDeleteNote: (noteId: Long) -> Unit,
) {
    val countLabel = when (notes.size) {
        0 -> stringResource(R.string.project_notes_count_zero)
        1 -> stringResource(R.string.project_notes_count_one)
        else -> stringResource(R.string.project_notes_count_many, notes.size)
    }
    val notDoneCount = remember(notes) { notes.count { it.isNotDone } }
    val subtitleLabel = when (notDoneCount) {
        0 -> countLabel
        1 -> "$countLabel  •  ${stringResource(R.string.project_not_done_count_one)}"
        else -> "$countLabel  •  ${stringResource(R.string.project_not_done_count_many, notDoneCount)}"
    }
    var showProjectOptions by remember { mutableStateOf(false) }
    var selectedNoteForOptions by remember { mutableStateOf<NoteEntity?>(null) }
    val haptics = LocalHapticFeedback.current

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
                    .testTag("fab_new_project_note"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.EditNote,
                    contentDescription = stringResource(R.string.cd_new_note),
                    modifier = Modifier.size(28.dp),
                )
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .statusBarsPadding(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = onBackClick,
                    modifier = Modifier.testTag("project_back_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back),
                        tint = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.size(24.dp),
                    )
                }

                Spacer(modifier = Modifier.width(4.dp))

                if (project != null) {
                    ProjectAvatar(
                        iconKey = project.iconKey,
                        imageBase64 = project.imageBase64,
                        isDefaultOther = project.isDefaultOther,
                        size = 38.dp,
                        cornerRadius = 11.dp,
                        iconSize = 20.dp,
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = project?.name ?: "",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = subtitleLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (notDoneCount > 0) {
                            MaterialTheme.colorScheme.tertiary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (project != null) {
                    IconButton(
                        onClick = { showProjectOptions = true },
                        modifier = Modifier.testTag("project_edit_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Edit,
                            contentDescription = stringResource(R.string.cd_edit_project),
                            tint = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }

            if (notes.isEmpty()) {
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
                            imageVector = Icons.Outlined.Description,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                            modifier = Modifier.size(56.dp),
                        )
                        Text(
                            text = stringResource(R.string.project_empty_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        Text(
                            text = stringResource(R.string.project_empty_hint),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                LazyVerticalStaggeredGrid(
                    columns = StaggeredGridCells.Adaptive(minSize = 158.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("project_notes_grid"),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 6.dp,
                        bottom = 96.dp,
                    ),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalItemSpacing = 12.dp,
                ) {
                    items(
                        items = notes,
                        key = { it.id },
                    ) { note ->
                        NoteFrameCard(
                            note = note,
                            onClick = { onNoteClick(note.id) },
                            onLongClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                selectedNoteForOptions = note
                            },
                        )
                    }
                }
            }
        }
    }

    if (showProjectOptions && project != null) {
        ProjectOptionsSheet(
            project = ProjectEditTarget(
                id = project.id,
                name = project.name,
                iconKey = project.iconKey,
                imageBase64 = project.imageBase64,
                isDefaultOther = project.isDefaultOther,
            ),
            onDismiss = { showProjectOptions = false },
            onRename = { newName, onError ->
                onRenameProject(project.id, newName) { result ->
                    result.onSuccess {
                        showProjectOptions = false
                    }.onFailure { err ->
                        onError(err.message ?: "Nom invalide")
                    }
                }
            },
            onSelectIcon = { iconKey ->
                onUpdateProjectIcon(project.id, iconKey)
            },
            onUpdateImage = { imageBase64 ->
                onUpdateProjectImage(project.id, imageBase64)
            },
            onDeleteConfirmed = {
                showProjectOptions = false
                onDeleteProject(project.id)
            },
        )
    }

    val activeNote = selectedNoteForOptions?.let { target ->
        notes.firstOrNull { it.id == target.id } ?: target
    }
    if (activeNote != null) {
        NoteOptionsSheet(
            note = activeNote,
            reminderHour = reminderHour,
            reminderMinute = reminderMinute,
            onDismiss = { selectedNoteForOptions = null },
            onOpen = {
                selectedNoteForOptions = null
                onNoteClick(activeNote.id)
            },
            onRename = { newTitle ->
                selectedNoteForOptions = null
                onRenameNote(activeNote.id, newTitle)
            },
            onToggleNotDone = { isNotDone ->
                selectedNoteForOptions = null
                onToggleNoteNotDone(activeNote.id, isNotDone)
            },
            onScheduleReminder = { triggerAt ->
                selectedNoteForOptions = null
                onScheduleNoteReminder(activeNote, triggerAt)
            },
            onCancelReminder = {
                selectedNoteForOptions = null
                onCancelNoteReminder(activeNote.id)
            },
            onDelete = {
                selectedNoteForOptions = null
                onDeleteNote(activeNote.id)
            },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
private fun NoteFrameCard(
    note: NoteEntity,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val excerpt = remember(note.content) { markdownExcerpt(note.content, maxLines = 6) }
    val hasTitle = note.title.isNotBlank()
    val hasActiveReminder = remember(note.reminderAt) {
        note.reminderAt != null && note.reminderAt > System.currentTimeMillis()
    }
    val updatedAtLabel = remember(note.updatedAt) { formatRelativeDateTime(note.updatedAt) }
    val reminderLabel = remember(note.reminderAt) {
        note.reminderAt?.let { formatRelativeDateTime(it) }
    }
    val borderColor = if (note.isNotDone) {
        MaterialTheme.colorScheme.tertiary.copy(alpha = 0.65f)
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(if (note.isNotDone) 1.5.dp else 1.dp, borderColor),
        tonalElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            )
            .testTag("note_frame_${note.id}"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = if (hasTitle) note.title else stringResource(R.string.editor_untitled_note),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = if (hasTitle) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            if (excerpt.isNotBlank()) {
                Text(
                    text = excerpt,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 6,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (note.isNotDone || hasActiveReminder) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (note.isNotDone) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.16f),
                            modifier = Modifier.testTag("note_not_done_badge_${note.id}"),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.PendingActions,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.tertiary,
                                    modifier = Modifier.size(13.dp),
                                )
                                Text(
                                    text = stringResource(R.string.note_not_done_badge),
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                    color = MaterialTheme.colorScheme.tertiary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }

                    if (hasActiveReminder) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.NotificationsActive,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(13.dp),
                                )
                                Text(
                                    text = reminderLabel.orEmpty(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(2.dp))

            Text(
                text = updatedAtLabel,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
