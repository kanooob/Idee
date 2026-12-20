package com.example.ui.components

import android.Manifest
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.AlarmOff
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.CheckCircleOutline
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.Nightlight
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.PendingActions
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.NoteEntity
import com.example.notifications.NoteReminderScheduler
import com.example.ui.formatRelativeDateTime

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NoteOptionsSheet(
    note: NoteEntity,
    reminderHour: Int,
    reminderMinute: Int,
    onDismiss: () -> Unit,
    onOpen: () -> Unit,
    onRename: (String) -> Unit,
    onToggleNotDone: (Boolean) -> Unit,
    onScheduleReminder: (Long) -> Unit,
    onCancelReminder: () -> Unit,
    onDelete: () -> Unit,
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showRenameDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showReminderOptions by remember { mutableStateOf(false) }
    var showCustomReminderPicker by remember { mutableStateOf(false) }
    var showNotificationsDisabledDialog by remember { mutableStateOf(false) }
    var pendingReminderAt by remember { mutableStateOf<Long?>(null) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val target = pendingReminderAt
        pendingReminderAt = null
        if (granted && target != null) {
            if (NoteReminderScheduler.areNotificationsEnabled(context)) {
                onScheduleReminder(target)
            } else {
                showNotificationsDisabledDialog = true
            }
        } else if (!granted) {
            Toast.makeText(
                context,
                context.getString(R.string.notification_permission_denied),
                Toast.LENGTH_LONG,
            ).show()
            showNotificationsDisabledDialog = true
        }
    }

    val requestSchedule: (Long) -> Unit = { triggerAt ->
        NoteReminderScheduler.ensureChannel(context)
        when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                NoteReminderScheduler.needsRuntimeNotificationPermission(context) -> {
                pendingReminderAt = triggerAt
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            !NoteReminderScheduler.areNotificationsEnabled(context) -> {
                pendingReminderAt = triggerAt
                showNotificationsDisabledDialog = true
            }
            else -> onScheduleReminder(triggerAt)
        }
    }

    val displayTitle = note.title.ifBlank { stringResource(R.string.editor_untitled_note) }
    val activeReminder = note.reminderAt?.takeIf { it > System.currentTimeMillis() }
    val configuredTimeLabel = NoteReminderScheduler.formatTime(reminderHour, reminderMinute)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = displayTitle,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(bottom = 4.dp),
            )

            if (note.isNotDone) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.PendingActions,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = stringResource(R.string.note_not_done_badge),
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.tertiary,
                        )
                    }
                }
            }

            if (activeReminder != null) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.NotificationsActive,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = stringResource(
                                R.string.note_reminder_active_label,
                                formatRelativeDateTime(activeReminder),
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.background,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    NoteOptionRow(
                        icon = Icons.AutoMirrored.Outlined.OpenInNew,
                        label = stringResource(R.string.note_option_open),
                        testTag = "note_option_open",
                        onClick = onOpen,
                    )
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                    )
                    NoteOptionRow(
                        icon = Icons.Outlined.DriveFileRenameOutline,
                        label = stringResource(R.string.note_option_rename),
                        testTag = "note_option_rename",
                        onClick = { showRenameDialog = true },
                    )
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                    )
                    NoteOptionRow(
                        icon = if (note.isNotDone) {
                            Icons.Outlined.CheckCircleOutline
                        } else {
                            Icons.Outlined.PendingActions
                        },
                        label = if (note.isNotDone) {
                            stringResource(R.string.note_option_mark_done)
                        } else {
                            stringResource(R.string.note_option_mark_not_done)
                        },
                        tint = if (note.isNotDone) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.tertiary
                        },
                        testTag = "note_option_toggle_not_done",
                        onClick = { onToggleNotDone(!note.isNotDone) },
                    )
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                    )
                    NoteOptionRow(
                        icon = Icons.Outlined.Alarm,
                        label = stringResource(R.string.note_option_remind_later),
                        subtitle = if (activeReminder != null) {
                            formatRelativeDateTime(activeReminder)
                        } else {
                            stringResource(R.string.note_option_remind_subtitle, configuredTimeLabel)
                        },
                        testTag = "note_option_remind",
                        onClick = { showReminderOptions = true },
                    )
                    if (activeReminder != null) {
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                        )
                        NoteOptionRow(
                            icon = Icons.Outlined.AlarmOff,
                            label = stringResource(R.string.note_option_cancel_reminder),
                            testTag = "note_option_cancel_reminder",
                            onClick = onCancelReminder,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.size(4.dp))

            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.error.copy(alpha = 0.08f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.2f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                NoteOptionRow(
                    icon = Icons.Outlined.Delete,
                    label = stringResource(R.string.note_option_delete),
                    tint = MaterialTheme.colorScheme.error,
                    testTag = "note_option_delete",
                    onClick = { showDeleteConfirm = true },
                )
            }
        }
    }

    if (showRenameDialog) {
        var titleInput by remember(note.id, note.title) { mutableStateOf(note.title) }
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            title = { Text(stringResource(R.string.note_rename_dialog_title)) },
            text = {
                OutlinedTextField(
                    value = titleInput,
                    onValueChange = { titleInput = it },
                    label = { Text(stringResource(R.string.editor_title_placeholder)) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("note_rename_input"),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showRenameDialog = false
                        onRename(titleInput)
                    },
                    modifier = Modifier.testTag("note_rename_confirm_button"),
                ) {
                    Text(stringResource(R.string.action_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    if (showReminderOptions) {
        val now = remember { System.currentTimeMillis() }
        val nextConfigured = remember(reminderHour, reminderMinute, now) {
            NoteReminderScheduler.computeNextOccurrence(reminderHour, reminderMinute, now)
        }
        val tomorrowConfigured = remember(reminderHour, reminderMinute, now) {
            NoteReminderScheduler.computeTomorrowOccurrence(reminderHour, reminderMinute, now)
        }
        val inOneHour = remember(now) { now + 60L * 60L * 1000L }
        val tonightAt20 = remember(now) { NoteReminderScheduler.computeTodayAt(20, 0, now) }
        val showTonight = tonightAt20 > now + 30L * 60L * 1000L

        AlertDialog(
            onDismissRequest = { showReminderOptions = false },
            title = { Text(stringResource(R.string.note_remind_dialog_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ReminderChoiceCard(
                        icon = Icons.Outlined.CalendarMonth,
                        title = stringResource(R.string.note_remind_custom_choice),
                        subtitle = stringResource(R.string.note_remind_custom_choice_desc),
                        highlighted = true,
                        testTag = "note_remind_custom_option",
                        onClick = {
                            showReminderOptions = false
                            showCustomReminderPicker = true
                        },
                    )
                    ReminderChoiceCard(
                        icon = Icons.Outlined.Schedule,
                        title = stringResource(R.string.note_remind_in_one_hour),
                        subtitle = formatRelativeDateTime(inOneHour),
                        onClick = {
                            showReminderOptions = false
                            requestSchedule(inOneHour)
                        },
                    )
                    if (showTonight) {
                        ReminderChoiceCard(
                            icon = Icons.Outlined.Nightlight,
                            title = stringResource(R.string.note_remind_tonight),
                            subtitle = formatRelativeDateTime(tonightAt20),
                            onClick = {
                                showReminderOptions = false
                                requestSchedule(tonightAt20)
                            },
                        )
                    }
                    ReminderChoiceCard(
                        icon = Icons.Outlined.NotificationsActive,
                        title = stringResource(R.string.note_remind_at_configured, configuredTimeLabel),
                        subtitle = formatRelativeDateTime(nextConfigured),
                        onClick = {
                            showReminderOptions = false
                            requestSchedule(nextConfigured)
                        },
                    )
                    if (tomorrowConfigured != nextConfigured) {
                        ReminderChoiceCard(
                            icon = Icons.Outlined.Alarm,
                            title = stringResource(R.string.note_remind_tomorrow, configuredTimeLabel),
                            subtitle = formatRelativeDateTime(tomorrowConfigured),
                            onClick = {
                                showReminderOptions = false
                                requestSchedule(tomorrowConfigured)
                            },
                        )
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showReminderOptions = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    if (showCustomReminderPicker) {
        CustomReminderScheduleDialog(
            initialHour = reminderHour,
            initialMinute = reminderMinute,
            existingReminderAt = activeReminder,
            onDismiss = { showCustomReminderPicker = false },
            onConfirm = { triggerAt ->
                showCustomReminderPicker = false
                requestSchedule(triggerAt)
            },
        )
    }

    if (showNotificationsDisabledDialog) {
        AlertDialog(
            onDismissRequest = {
                showNotificationsDisabledDialog = false
                pendingReminderAt = null
            },
            title = { Text(stringResource(R.string.notification_permission_dialog_title)) },
            text = { Text(stringResource(R.string.notification_permission_dialog_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showNotificationsDisabledDialog = false
                        pendingReminderAt = null
                        NoteReminderScheduler.openNotificationSettings(context)
                    },
                ) {
                    Text(stringResource(R.string.notification_permission_open_settings))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showNotificationsDisabledDialog = false
                        pendingReminderAt = null
                    },
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text(stringResource(R.string.delete_note_dialog_title)) },
            text = { Text(stringResource(R.string.delete_note_dialog_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirm = false
                        onDelete()
                    },
                    modifier = Modifier.testTag("confirm_delete_note_option_button"),
                ) {
                    Text(
                        text = stringResource(R.string.action_delete),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

@Composable
private fun NoteOptionRow(
    icon: ImageVector,
    label: String,
    subtitle: String? = null,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    testTag: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 54.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(22.dp),
        )
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                color = tint,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ReminderChoiceCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    highlighted: Boolean = false,
    testTag: String? = null,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (highlighted) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        } else {
            MaterialTheme.colorScheme.background
        },
        border = BorderStroke(
            1.dp,
            if (highlighted) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
            } else {
                MaterialTheme.colorScheme.outlineVariant
            },
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .let { if (testTag != null) it.testTag(testTag) else it },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        if (highlighted) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.primaryContainer
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (highlighted) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                    modifier = Modifier.size(20.dp),
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
