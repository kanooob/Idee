package com.example.ui.screens

import android.content.Intent
import android.net.Uri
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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.Autorenew
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
import com.example.R
import com.example.notifications.NoteReminderScheduler
import com.example.ui.NotesViewModel
import com.example.update.GitHubUpdateChecker
import com.example.update.UpdateCheckResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: NotesViewModel,
    onBackClick: () -> Unit,
    onOpenCloudSettings: () -> Unit,
) {
    val prefs by viewModel.userPreferences.collectAsStateWithLifecycle()
    val updateStatus by viewModel.updateStatus.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val currentPrefs = prefs

    var showPseudoDialog by remember { mutableStateOf(false) }
    var showTimePickerDialog by remember { mutableStateOf(false) }

    val openGitHubUrl: (String) -> Unit = { url ->
        val safeUrl = GitHubUpdateChecker.sanitizeGitHubUrl(url) ?: GitHubUpdateChecker.REPO_RELEASES_URL
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(safeUrl)))
        } catch (_: Exception) {
            Toast.makeText(context, "Impossible d'ouvrir le navigateur", Toast.LENGTH_SHORT).show()
        }
    }

    val createJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                try {
                    val jsonContent = viewModel.buildJsonExport()
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri)?.use { stream ->
                            stream.write(jsonContent.toByteArray(Charsets.UTF_8))
                        }
                    }
                    Toast.makeText(
                        context,
                        context.getString(R.string.settings_export_success),
                        Toast.LENGTH_SHORT,
                    ).show()
                } catch (_: Exception) {
                    Toast.makeText(
                        context,
                        context.getString(R.string.settings_export_error),
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
        }
    }

    val openJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                try {
                    val rawJson = withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)
                            ?.use { it.readText() }
                    }
                    if (rawJson.isNullOrBlank()) {
                        Toast.makeText(
                            context,
                            context.getString(R.string.settings_import_error),
                            Toast.LENGTH_SHORT,
                        ).show()
                        return@launch
                    }
                    viewModel.importFromJson(rawJson)
                        .onSuccess { importedCount ->
                            val msg = if (importedCount > 0) {
                                context.getString(R.string.settings_import_success, importedCount)
                            } else {
                                context.getString(R.string.settings_import_uptodate)
                            }
                            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                            val reminderNotes = viewModel.getNotesWithReminder()
                            NoteReminderScheduler.syncAll(context, reminderNotes)
                        }
                        .onFailure {
                            Toast.makeText(
                                context,
                                context.getString(R.string.settings_import_error),
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                } catch (_: Exception) {
                    Toast.makeText(
                        context,
                        context.getString(R.string.settings_import_error),
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
        }
    }

    val isNostrEnabled = currentPrefs?.nostrEnabled == true
    val reminderHour = currentPrefs?.reminderHour ?: 9
    val reminderMinute = currentPrefs?.reminderMinute ?: 0
    val reminderTimeLabel = remember(reminderHour, reminderMinute) {
        NoteReminderScheduler.formatTime(reminderHour, reminderMinute)
    }
    val lastSyncLabel = remember(currentPrefs?.lastNostrSyncAt) {
        val ts = currentPrefs?.lastNostrSyncAt ?: 0L
        if (ts > 0L) {
            SimpleDateFormat("dd/MM 'à' HH:mm", Locale.FRANCE).format(Date(ts))
        } else {
            null
        }
    }
    val displayPseudo = currentPrefs?.pseudo?.takeIf { it.isNotBlank() } ?: "Mes Idée"
    val pseudoInitial = remember(displayPseudo) {
        displayPseudo.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "M"
    }

    val updateSubtitle = when (val res = updateStatus.result) {
        is UpdateCheckResult.UpdateAvailable -> stringResource(
            R.string.settings_update_available_title,
            res.latestVersion,
        )
        is UpdateCheckResult.UpToDate -> stringResource(
            R.string.settings_update_uptodate,
            res.currentVersion,
        )
        is UpdateCheckResult.NoReleasesYet -> stringResource(R.string.settings_update_no_releases)
        is UpdateCheckResult.Error -> res.message
        null -> if (updateStatus.isChecking) {
            stringResource(R.string.settings_update_checking)
        } else {
            "v${BuildConfig.VERSION_NAME}"
        }
    }
    val updateSubtitleColor = when (updateStatus.result) {
        is UpdateCheckResult.UpdateAvailable -> MaterialTheme.colorScheme.primary
        is UpdateCheckResult.Error -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        modifier = Modifier.fillMaxSize(),
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .statusBarsPadding()
                .navigationBarsPadding(),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 720.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = onBackClick,
                        modifier = Modifier.testTag("settings_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back),
                            tint = MaterialTheme.colorScheme.onBackground,
                        )
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.settings_title),
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                }

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(24.dp))
                            .clickable { showPseudoDialog = true }
                            .testTag("settings_profile_card"),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(18.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(54.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = pseudoInitial,
                                    style = MaterialTheme.typography.headlineSmall.copy(
                                        fontWeight = FontWeight.Bold,
                                    ),
                                    color = MaterialTheme.colorScheme.onPrimary,
                                )
                            }
                            Spacer(modifier = Modifier.width(16.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = displayPseudo,
                                    style = MaterialTheme.typography.titleLarge.copy(
                                        fontWeight = FontWeight.Bold,
                                    ),
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = stringResource(R.string.settings_profile_edit_hint),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f),
                                )
                            }
                            Icon(
                                imageVector = Icons.Outlined.Edit,
                                contentDescription = stringResource(R.string.settings_profile_dialog_title),
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }

                    SettingsGroup(title = stringResource(R.string.settings_group_sync_reminders)) {
                        SettingsActionRow(
                            icon = if (isNostrEnabled) Icons.Outlined.Cloud else Icons.Outlined.CloudOff,
                            iconContainerColor = if (isNostrEnabled) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            },
                            iconTint = if (isNostrEnabled) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            title = stringResource(R.string.settings_cloud_menu_title),
                            subtitle = if (isNostrEnabled) {
                                lastSyncLabel?.let { stringResource(R.string.settings_nostr_last_sync, it) }
                                    ?: stringResource(R.string.settings_nostr_never_synced)
                            } else {
                                stringResource(R.string.settings_cloud_menu_desc_off)
                            },
                            trailing = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(50),
                                        color = if (isNostrEnabled) {
                                            MaterialTheme.colorScheme.primaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.surfaceVariant
                                        },
                                    ) {
                                        Text(
                                            text = if (isNostrEnabled) {
                                                stringResource(R.string.settings_cloud_status_on)
                                            } else {
                                                stringResource(R.string.settings_cloud_status_off)
                                            },
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontWeight = FontWeight.SemiBold,
                                            ),
                                            color = if (isNostrEnabled) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                                        )
                                    }
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            },
                            testTag = "settings_cloud_menu_row",
                            onClick = onOpenCloudSettings,
                        )
                        SettingsDivider()
                        SettingsActionRow(
                            icon = Icons.Outlined.Alarm,
                            title = stringResource(R.string.settings_reminder_time_title),
                            subtitle = stringResource(R.string.settings_reminder_time_desc),
                            trailing = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                    ) {
                                        Text(
                                            text = reminderTimeLabel,
                                            style = MaterialTheme.typography.labelLarge.copy(
                                                fontWeight = FontWeight.Bold,
                                            ),
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                        )
                                    }
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            },
                            testTag = "settings_reminder_time_row",
                            onClick = { showTimePickerDialog = true },
                        )
                    }

                    SettingsGroup(title = stringResource(R.string.settings_group_data)) {
                        SettingsActionRow(
                            icon = Icons.Outlined.Download,
                            title = stringResource(R.string.settings_export_json_button),
                            subtitle = stringResource(R.string.settings_export_json_desc),
                            testTag = "settings_export_json_button",
                            onClick = {
                                val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
                                createJsonLauncher.launch("mes_idee_$stamp.json")
                            },
                        )
                        SettingsDivider()
                        SettingsActionRow(
                            icon = Icons.Outlined.UploadFile,
                            title = stringResource(R.string.settings_import_json_button),
                            subtitle = stringResource(R.string.settings_import_json_desc),
                            testTag = "settings_import_json_button",
                            onClick = {
                                openJsonLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                            },
                        )
                        SettingsDivider()
                        SettingsActionRow(
                            icon = Icons.Outlined.Share,
                            title = stringResource(R.string.settings_share_json_button),
                            subtitle = stringResource(R.string.settings_share_json_desc),
                            testTag = "settings_share_json_button",
                            onClick = {
                                scope.launch {
                                    val jsonContent = viewModel.buildJsonExport()
                                    val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "application/json"
                                        putExtra(Intent.EXTRA_SUBJECT, "Mes Idée - Export JSON")
                                        putExtra(Intent.EXTRA_TEXT, jsonContent)
                                    }
                                    context.startActivity(Intent.createChooser(sendIntent, "Partager JSON"))
                                }
                            },
                        )
                    }

                    SettingsGroup(title = stringResource(R.string.settings_group_app)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 64.dp)
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            SettingsIconBadge(icon = Icons.Outlined.Autorenew)
                            Spacer(modifier = Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.settings_auto_update_title),
                                    style = MaterialTheme.typography.bodyLarge.copy(
                                        fontWeight = FontWeight.Medium,
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = stringResource(R.string.settings_auto_update_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Switch(
                                checked = currentPrefs?.autoUpdateEnabled ?: true,
                                onCheckedChange = { enabled ->
                                    viewModel.setAutoUpdateEnabled(enabled)
                                },
                                modifier = Modifier.testTag("settings_auto_update_switch"),
                            )
                        }
                        SettingsDivider()
                        SettingsActionRow(
                            icon = Icons.Outlined.SystemUpdate,
                            title = stringResource(R.string.settings_update_check_button),
                            subtitle = updateSubtitle,
                            subtitleColor = updateSubtitleColor,
                            trailing = {
                                if (updateStatus.isChecking) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(20.dp),
                                        strokeWidth = 2.dp,
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            },
                            testTag = "settings_check_update_button",
                            onClick = {
                                val available = updateStatus.result as? UpdateCheckResult.UpdateAvailable
                                if (available != null) {
                                    openGitHubUrl(available.releaseUrl)
                                } else if (!updateStatus.isChecking) {
                                    viewModel.checkForAppUpdate(silent = false)
                                }
                            },
                        )
                        SettingsDivider()
                        SettingsActionRow(
                            icon = Icons.AutoMirrored.Rounded.OpenInNew,
                            title = stringResource(R.string.settings_github_repo_title),
                            subtitle = stringResource(R.string.settings_github_repo_desc),
                            testTag = "settings_open_repo_button",
                            onClick = { openGitHubUrl(GitHubUpdateChecker.REPO_RELEASES_URL) },
                        )
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp, bottom = 18.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                        ) {
                            Text(
                                text = stringResource(
                                    R.string.settings_version_label,
                                    BuildConfig.VERSION_NAME,
                                ),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
            }
        }
    }

    if (showPseudoDialog) {
        var pseudoInput by remember(currentPrefs?.pseudo) {
            mutableStateOf(currentPrefs?.pseudo ?: "")
        }
        AlertDialog(
            onDismissRequest = { showPseudoDialog = false },
            title = { Text(stringResource(R.string.settings_profile_dialog_title)) },
            text = {
                OutlinedTextField(
                    value = pseudoInput,
                    onValueChange = { pseudoInput = it },
                    label = { Text(stringResource(R.string.settings_pseudo_label)) },
                    leadingIcon = { Icon(Icons.Outlined.Person, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_pseudo_input"),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (pseudoInput.isNotBlank()) {
                            viewModel.updatePseudo(pseudoInput)
                            Toast.makeText(
                                context,
                                context.getString(R.string.settings_pseudo_saved),
                                Toast.LENGTH_SHORT,
                            ).show()
                            showPseudoDialog = false
                        }
                    },
                    modifier = Modifier.testTag("settings_save_pseudo_button"),
                ) {
                    Text(stringResource(R.string.action_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { showPseudoDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    if (showTimePickerDialog) {
        val timePickerState = rememberTimePickerState(
            initialHour = reminderHour,
            initialMinute = reminderMinute,
            is24Hour = true,
        )
        AlertDialog(
            onDismissRequest = { showTimePickerDialog = false },
            title = { Text(stringResource(R.string.settings_reminder_time_title)) },
            text = {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    TimePicker(state = timePickerState)
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.updateReminderTime(timePickerState.hour, timePickerState.minute)
                        val formatted = NoteReminderScheduler.formatTime(
                            timePickerState.hour,
                            timePickerState.minute,
                        )
                        Toast.makeText(
                            context,
                            context.getString(R.string.settings_reminder_time_saved, formatted),
                            Toast.LENGTH_SHORT,
                        ).show()
                        showTimePickerDialog = false
                    },
                    modifier = Modifier.testTag("settings_reminder_time_confirm"),
                ) {
                    Text(stringResource(R.string.action_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { showTimePickerDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

@Composable
internal fun SettingsGroup(
    title: String,
    content: @Composable () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 8.dp),
        )
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            tonalElevation = 1.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                content()
            }
        }
    }
}

@Composable
internal fun SettingsDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(start = 66.dp, end = 16.dp),
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
    )
}

@Composable
internal fun SettingsIconBadge(
    icon: ImageVector,
    containerColor: Color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
    tint: Color = MaterialTheme.colorScheme.primary,
) {
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(containerColor),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
private fun SettingsActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    subtitleColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    iconContainerColor: Color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
    iconTint: Color = MaterialTheme.colorScheme.primary,
    trailing: (@Composable () -> Unit)? = null,
    testTag: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SettingsIconBadge(
            icon = icon,
            containerColor = iconContainerColor,
            tint = iconTint,
        )
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(1.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = subtitleColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(modifier = Modifier.width(8.dp))
        if (trailing != null) {
            trailing()
        } else {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}
