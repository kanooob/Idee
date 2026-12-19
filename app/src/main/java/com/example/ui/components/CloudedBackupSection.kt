package com.example.ui.components

import android.app.Activity
import android.content.ActivityNotFoundException
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.backup.CloudedBackupManager
import com.example.backup.CloudedDepositResult
import com.example.backup.CloudedRegisterResult
import com.example.notifications.NoteReminderScheduler
import com.example.ui.NotesViewModel
import com.example.ui.screens.SettingsDivider
import com.example.ui.screens.SettingsGroup
import com.example.ui.screens.SettingsIconBadge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun CloudedBackupSection(
    viewModel: NotesViewModel,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val prefs by viewModel.userPreferences.collectAsStateWithLifecycle()

    var availability by remember { mutableStateOf(CloudedBackupManager.checkAvailability(context)) }
    var isWorking by remember { mutableStateOf(false) }
    var pendingTempBackupFile by remember { mutableStateOf<File?>(null) }
    var pendingValidationMessage by remember { mutableStateOf<String?>(null) }
    var backupListToShow by remember { mutableStateOf<List<String>?>(null) }
    var showEmptyListDialog by remember { mutableStateOf(false) }

    val isRegistered = prefs?.cloudedAutoBackupAllowed == true
    val lastBackupLabel = remember(prefs?.lastCloudedBackupAt) {
        val ts = prefs?.lastCloudedBackupAt ?: 0L
        if (ts > 0L) {
            SimpleDateFormat("dd/MM 'à' HH:mm", Locale.FRANCE).format(Date(ts))
        } else {
            null
        }
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                availability = CloudedBackupManager.checkAvailability(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val handleRestoreUri: (android.net.Uri) -> Unit = { uri ->
        scope.launch {
            isWorking = true
            try {
                val jsonContent = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        CloudedBackupManager.readBackupJsonFromStream(stream)
                    } ?: throw IllegalStateException("Flux de sauvegarde introuvable")
                }
                viewModel.importFromJson(jsonContent)
                    .onSuccess { importedCount ->
                        val message = if (importedCount > 0) {
                            context.getString(R.string.settings_clouded_restore_success, importedCount)
                        } else {
                            context.getString(R.string.settings_clouded_restore_uptodate)
                        }
                        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                        val reminderNotes = viewModel.getNotesWithReminder()
                        NoteReminderScheduler.syncAll(context, reminderNotes)
                    }
                    .onFailure {
                        Toast.makeText(
                            context,
                            context.getString(R.string.settings_clouded_restore_error),
                            Toast.LENGTH_LONG,
                        ).show()
                    }
            } catch (_: Exception) {
                Toast.makeText(
                    context,
                    context.getString(R.string.settings_clouded_restore_error),
                    Toast.LENGTH_LONG,
                ).show()
            } finally {
                isWorking = false
            }
        }
    }

    val registerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        isWorking = false
        when (val outcome = CloudedBackupManager.parseRegisterResult(result.resultCode, result.data)) {
            is CloudedRegisterResult.Registered -> {
                viewModel.setCloudedAutoBackupAllowed(outcome.isRegistered)
                val msg = if (outcome.isRegistered) {
                    context.getString(R.string.settings_clouded_register_success)
                } else {
                    context.getString(R.string.settings_clouded_register_not_confirmed)
                }
                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
            }
            is CloudedRegisterResult.Cancelled -> {
                val msg = outcome.errorMessage
                    ?: context.getString(R.string.settings_clouded_register_cancelled)
                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
            }
        }
    }

    val depositLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val fileToDelete = pendingTempBackupFile
        pendingTempBackupFile = null
        CloudedBackupManager.cleanupBackupFile(context, fileToDelete)
        isWorking = false

        when (val outcome = CloudedBackupManager.parseDepositResult(result.resultCode, result.data)) {
            is CloudedDepositResult.Deposited -> {
                viewModel.recordCloudedBackupCompleted()
                val msg = if (!outcome.filename.isNullOrBlank()) {
                    context.getString(R.string.settings_clouded_export_success, outcome.filename)
                } else {
                    context.getString(R.string.settings_clouded_export_success_no_name)
                }
                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
            }
            is CloudedDepositResult.PendingValidation -> {
                pendingValidationMessage = outcome.message
                    ?: if (!outcome.filename.isNullOrBlank()) {
                        context.getString(
                            R.string.settings_clouded_pending_body_file,
                            outcome.filename,
                        )
                    } else {
                        context.getString(R.string.settings_clouded_pending_body)
                    }
            }
            is CloudedDepositResult.Cancelled -> {
                val msg = outcome.errorMessage
                    ?: context.getString(R.string.settings_clouded_export_cancelled)
                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
            }
        }
    }

    val fetchLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        isWorking = false
        if (result.resultCode != Activity.RESULT_OK) {
            val errorMsg = result.data?.getStringExtra(CloudedBackupManager.EXTRA_ERROR)
                ?.takeIf { it.isNotBlank() }
                ?: context.getString(R.string.settings_clouded_restore_cancelled)
            Toast.makeText(context, errorMsg, Toast.LENGTH_LONG).show()
            return@rememberLauncherForActivityResult
        }

        val dataIntent = result.data
        val backupUri = dataIntent?.data
        val returnedList = dataIntent?.getStringArrayListExtra(CloudedBackupManager.EXTRA_BACKUP_LIST)

        when {
            backupUri != null -> handleRestoreUri(backupUri)
            returnedList != null -> {
                if (returnedList.isEmpty()) {
                    showEmptyListDialog = true
                } else {
                    backupListToShow = returnedList
                }
            }
            else -> {
                Toast.makeText(
                    context,
                    context.getString(R.string.settings_clouded_restore_error),
                    Toast.LENGTH_LONG,
                ).show()
            }
        }
    }

    val launchRegister: () -> Unit = {
        if (!availability.isInstalled || !availability.supportsRegister) {
            Toast.makeText(
                context,
                context.getString(R.string.settings_clouded_not_installed_toast),
                Toast.LENGTH_LONG,
            ).show()
        } else if (!isWorking) {
            try {
                isWorking = true
                val intent = CloudedBackupManager.buildRegisterIntent(
                    appName = context.getString(R.string.app_name),
                )
                registerLauncher.launch(intent)
            } catch (_: ActivityNotFoundException) {
                isWorking = false
                availability = CloudedBackupManager.checkAvailability(context)
                Toast.makeText(
                    context,
                    context.getString(R.string.settings_clouded_not_installed_toast),
                    Toast.LENGTH_LONG,
                ).show()
            } catch (_: Exception) {
                isWorking = false
                Toast.makeText(
                    context,
                    context.getString(R.string.settings_clouded_register_error),
                    Toast.LENGTH_LONG,
                ).show()
            }
        }
    }

    val launchDeposit: () -> Unit = {
        if (!availability.isInstalled || !availability.supportsDeposit) {
            Toast.makeText(
                context,
                context.getString(R.string.settings_clouded_not_installed_toast),
                Toast.LENGTH_LONG,
            ).show()
        } else if (!isWorking) {
            scope.launch {
                isWorking = true
                var createdFile: File? = null
                try {
                    val jsonContent = viewModel.buildJsonExport()
                    createdFile = withContext(Dispatchers.IO) {
                        CloudedBackupManager.createZipBackupFile(
                            context = context,
                            jsonContent = jsonContent,
                        )
                    }
                    val depositIntent = CloudedBackupManager.buildDepositIntent(
                        context = context,
                        backupFile = createdFile,
                        appName = context.getString(R.string.app_name),
                    )
                    pendingTempBackupFile = createdFile
                    depositLauncher.launch(depositIntent)
                } catch (_: ActivityNotFoundException) {
                    pendingTempBackupFile = null
                    CloudedBackupManager.cleanupBackupFile(context, createdFile)
                    availability = CloudedBackupManager.checkAvailability(context)
                    isWorking = false
                    Toast.makeText(
                        context,
                        context.getString(R.string.settings_clouded_not_installed_toast),
                        Toast.LENGTH_LONG,
                    ).show()
                } catch (_: Exception) {
                    pendingTempBackupFile = null
                    CloudedBackupManager.cleanupBackupFile(context, createdFile)
                    isWorking = false
                    Toast.makeText(
                        context,
                        context.getString(R.string.settings_clouded_export_error),
                        Toast.LENGTH_LONG,
                    ).show()
                }
            }
        }
    }

    val launchFetch: (listOnly: Boolean, targetFilename: String?) -> Unit = { listOnly, targetFilename ->
        if (!availability.isInstalled || !availability.supportsFetch) {
            Toast.makeText(
                context,
                context.getString(R.string.settings_clouded_not_installed_toast),
                Toast.LENGTH_LONG,
            ).show()
        } else if (!isWorking) {
            try {
                isWorking = true
                val fetchIntent = CloudedBackupManager.buildFetchIntent(
                    listOnly = listOnly,
                    targetFilename = targetFilename,
                )
                fetchLauncher.launch(fetchIntent)
            } catch (_: ActivityNotFoundException) {
                isWorking = false
                availability = CloudedBackupManager.checkAvailability(context)
                Toast.makeText(
                    context,
                    context.getString(R.string.settings_clouded_not_installed_toast),
                    Toast.LENGTH_LONG,
                ).show()
            } catch (_: Exception) {
                isWorking = false
                Toast.makeText(
                    context,
                    context.getString(R.string.settings_clouded_restore_error),
                    Toast.LENGTH_LONG,
                ).show()
            }
        }
    }

    val canRegister = availability.isInstalled && availability.supportsRegister && !isWorking
    val canDeposit = availability.isInstalled && availability.supportsDeposit && !isWorking
    val canFetch = availability.isInstalled && availability.supportsFetch && !isWorking

    SettingsGroup(title = stringResource(R.string.settings_group_clouded)) {
        if (!availability.isReady) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_clouded_missing_banner"),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CloudOff,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.settings_clouded_missing_title),
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = stringResource(R.string.settings_clouded_missing_body),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
            )
        }

        CloudedActionRow(
            icon = Icons.Outlined.Schedule,
            title = stringResource(R.string.settings_clouded_register_button),
            subtitle = lastBackupLabel?.let {
                stringResource(R.string.settings_clouded_last_backup, it)
            } ?: stringResource(R.string.settings_clouded_register_desc),
            enabled = canRegister,
            isLoading = false,
            trailing = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (isRegistered) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.primaryContainer,
                        ) {
                            Text(
                                text = stringResource(R.string.settings_clouded_registered_badge),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                            )
                        }
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            },
            testTag = "settings_clouded_register_button",
            onClick = launchRegister,
        )
        SettingsDivider()
        CloudedActionRow(
            icon = Icons.Outlined.Archive,
            title = stringResource(R.string.settings_clouded_export_button),
            subtitle = stringResource(R.string.settings_clouded_export_desc),
            enabled = canDeposit,
            isLoading = isWorking && pendingTempBackupFile != null,
            testTag = "settings_clouded_export_button",
            onClick = launchDeposit,
        )
        SettingsDivider()
        CloudedActionRow(
            icon = Icons.Outlined.Restore,
            title = stringResource(R.string.settings_clouded_restore_button),
            subtitle = stringResource(R.string.settings_clouded_restore_desc),
            enabled = canFetch,
            isLoading = false,
            testTag = "settings_clouded_restore_button",
            onClick = { launchFetch(false, null) },
        )
        SettingsDivider()
        CloudedActionRow(
            icon = Icons.Outlined.History,
            title = stringResource(R.string.settings_clouded_list_button),
            subtitle = stringResource(R.string.settings_clouded_list_desc),
            enabled = canFetch,
            isLoading = false,
            testTag = "settings_clouded_list_button",
            onClick = { launchFetch(true, null) },
        )

        if (availability.isReady) {
            HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.22f))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Shield,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = stringResource(R.string.settings_clouded_auto_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    pendingValidationMessage?.let { message ->
        AlertDialog(
            onDismissRequest = { pendingValidationMessage = null },
            icon = {
                Icon(
                    imageVector = Icons.Outlined.Info,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
            },
            title = { Text(stringResource(R.string.settings_clouded_pending_title)) },
            text = { Text(message) },
            confirmButton = {
                TextButton(
                    onClick = { pendingValidationMessage = null },
                    modifier = Modifier.testTag("clouded_pending_ok_button"),
                ) {
                    Text(stringResource(R.string.settings_clouded_action_ok))
                }
            },
        )
    }

    backupListToShow?.let { backups ->
        AlertDialog(
            onDismissRequest = { backupListToShow = null },
            title = { Text(stringResource(R.string.settings_clouded_list_title)) },
            text = {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(backups) { filename ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            border = BorderStroke(
                                1.dp,
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable {
                                    backupListToShow = null
                                    launchFetch(false, filename)
                                }
                                .testTag("clouded_backup_item"),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.FolderZip,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp),
                                )
                                Text(
                                    text = filename,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { backupListToShow = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
            confirmButton = {},
        )
    }

    if (showEmptyListDialog) {
        AlertDialog(
            onDismissRequest = { showEmptyListDialog = false },
            title = { Text(stringResource(R.string.settings_clouded_list_title)) },
            text = { Text(stringResource(R.string.settings_clouded_list_empty)) },
            confirmButton = {
                TextButton(onClick = { showEmptyListDialog = false }) {
                    Text(stringResource(R.string.settings_clouded_action_ok))
                }
            },
        )
    }
}

@Composable
private fun CloudedActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    enabled: Boolean,
    isLoading: Boolean,
    trailing: (@Composable () -> Unit)? = null,
    testTag: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .alpha(if (enabled || isLoading) 1f else 0.5f)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SettingsIconBadge(
            icon = icon,
            containerColor = if (enabled || isLoading) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
            } else {
                MaterialTheme.colorScheme.surfaceVariant
            },
            tint = if (enabled || isLoading) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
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
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        if (isLoading) {
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                strokeWidth = 2.dp,
            )
        } else if (trailing != null) {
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
