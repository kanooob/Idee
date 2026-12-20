package com.example.ui.components

import android.content.ActivityNotFoundException
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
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
import com.example.clouded.BackupArtifact
import com.example.clouded.CloudedConnectResult
import com.example.clouded.CloudedDepositResult
import com.example.clouded.CloudedFetchResult
import com.example.clouded.CloudedVaultClient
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
    val userPrefs by viewModel.userPreferences.collectAsStateWithLifecycle()

    var availability by remember {
        mutableStateOf(
            com.example.clouded.CloudedAvailability(
                isInstalled = false,
                supportsConnect = false,
                supportsDeposit = false,
                supportsFetch = false,
            )
        )
    }
    var pinnedCert by remember { mutableStateOf<String?>(null) }
    var lastBackupAt by remember { mutableLongStateOf(0L) }

    var isWorking by remember { mutableStateOf(false) }
    var activeAction by remember { mutableStateOf<String?>(null) }
    var activeRequestIsListOnly by remember { mutableStateOf(false) }
    var pendingTempArtifact by remember { mutableStateOf<BackupArtifact?>(null) }
    var backupListToShow by remember { mutableStateOf<List<String>?>(null) }
    var showEmptyListDialog by remember { mutableStateOf(false) }
    var showUnpairDialog by remember { mutableStateOf(false) }

    val refreshCloudedState: () -> Unit = {
        scope.launch {
            val snapshot = withContext(Dispatchers.IO) {
                Triple(
                    CloudedVaultClient.checkAvailability(context),
                    CloudedVaultClient.getPinnedCertSha256(context),
                    CloudedVaultClient.getLastBackupAt(context),
                )
            }
            availability = snapshot.first
            pinnedCert = snapshot.second
            lastBackupAt = snapshot.third
        }
    }

    val lastBackupLabel = remember(lastBackupAt) {
        if (lastBackupAt > 0L) {
            SimpleDateFormat("dd/MM 'à' HH:mm", Locale.FRANCE).format(Date(lastBackupAt))
        } else {
            null
        }
    }

    DisposableEffect(lifecycleOwner, context) {
        refreshCloudedState()
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshCloudedState()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val connectLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        isWorking = false
        activeAction = null
        when (val outcome = CloudedVaultClient.parseConnectResult(context, result.resultCode, result.data)) {
            is CloudedConnectResult.Connected -> {
                pinnedCert = outcome.certSha256
                Toast.makeText(
                    context,
                    context.getString(R.string.settings_clouded_connect_success),
                    Toast.LENGTH_LONG,
                ).show()
            }
            is CloudedConnectResult.Error -> {
                val msg = CloudedVaultClient.formatErrorMessage(
                    context = context,
                    errorCode = outcome.errorCode,
                    errorMessage = outcome.errorMessage,
                )
                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
            }
        }
    }

    val depositLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val artifactToDelete = pendingTempArtifact
        pendingTempArtifact = null
        CloudedVaultClient.cleanupTempFile(context, artifactToDelete?.file)
        isWorking = false
        activeAction = null

        when (val outcome = CloudedVaultClient.parseDepositResult(context, result.resultCode, result.data)) {
            is CloudedDepositResult.Deposited -> {
                val now = System.currentTimeMillis()
                CloudedVaultClient.recordLastBackupAt(context, now)
                lastBackupAt = now
                pinnedCert = outcome.certSha256
                val msg = if (!outcome.filename.isNullOrBlank()) {
                    context.getString(R.string.settings_clouded_export_success, outcome.filename)
                } else {
                    context.getString(R.string.settings_clouded_export_success_no_name)
                }
                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
            }
            is CloudedDepositResult.Error -> {
                val msg = CloudedVaultClient.formatErrorMessage(
                    context = context,
                    errorCode = outcome.errorCode,
                    errorMessage = outcome.errorMessage,
                )
                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
            }
        }
    }

    val fetchLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val wasListOnly = activeRequestIsListOnly
        activeRequestIsListOnly = false

        val outcome = CloudedVaultClient.parseFetchResult(
            context = context,
            resultCode = result.resultCode,
            data = result.data,
            listOnly = wasListOnly,
        )
        when (outcome) {
            is CloudedFetchResult.BackupAvailable -> {
                pinnedCert = outcome.certSha256
                scope.launch {
                    var tempFile: File? = null
                    try {
                        val jsonContent = withContext(Dispatchers.IO) {
                            tempFile = CloudedVaultClient.copyUriAndVerifyIntegrity(
                                context = context,
                                sourceUri = outcome.uri,
                                expectedSha256 = outcome.sha256Hex,
                            )
                            CloudedVaultClient.readBackupJsonFromFile(tempFile!!)
                        }
                        viewModel.restoreFromCloudedJson(rawJson = jsonContent)
                            .onSuccess { count ->
                                CloudedVaultClient.markInitialRestoreCheckDone(context)
                                val msg = if (count > 0) {
                                    context.getString(R.string.settings_clouded_restore_success, count)
                                } else {
                                    context.getString(R.string.settings_clouded_restore_uptodate)
                                }
                                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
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
                    } catch (e: SecurityException) {
                        val msg = CloudedVaultClient.formatErrorMessage(
                            context = context,
                            errorCode = e.message,
                            errorMessage = null,
                        )
                        Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                    } catch (_: Exception) {
                        Toast.makeText(
                            context,
                            context.getString(R.string.settings_clouded_restore_error),
                            Toast.LENGTH_LONG,
                        ).show()
                    } finally {
                        CloudedVaultClient.cleanupTempFile(context, tempFile)
                        isWorking = false
                        activeAction = null
                    }
                }
            }
            is CloudedFetchResult.NoBackupYet -> {
                pinnedCert = outcome.certSha256
                CloudedVaultClient.markInitialRestoreCheckDone(context)
                isWorking = false
                activeAction = null
                Toast.makeText(
                    context,
                    context.getString(R.string.settings_clouded_restore_empty),
                    Toast.LENGTH_LONG,
                ).show()
            }
            is CloudedFetchResult.BackupList -> {
                pinnedCert = outcome.certSha256
                isWorking = false
                activeAction = null
                if (outcome.backups.isEmpty()) {
                    showEmptyListDialog = true
                } else {
                    backupListToShow = outcome.backups
                }
            }
            is CloudedFetchResult.Error -> {
                isWorking = false
                activeAction = null
                val msg = CloudedVaultClient.formatErrorMessage(
                    context = context,
                    errorCode = outcome.errorCode,
                    errorMessage = outcome.errorMessage,
                )
                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
            }
        }
    }

    val launchConnect: () -> Unit = {
        if (!availability.isInstalled || !availability.supportsConnect) {
            Toast.makeText(
                context,
                context.getString(R.string.settings_clouded_not_installed_toast),
                Toast.LENGTH_LONG,
            ).show()
        } else if (!isWorking) {
            try {
                isWorking = true
                activeAction = "connect"
                val intent = CloudedVaultClient.buildConnectIntent(
                    appName = context.getString(R.string.app_name),
                )
                connectLauncher.launch(intent)
            } catch (_: ActivityNotFoundException) {
                isWorking = false
                activeAction = null
                refreshCloudedState()
                Toast.makeText(
                    context,
                    context.getString(R.string.settings_clouded_not_installed_toast),
                    Toast.LENGTH_LONG,
                ).show()
            } catch (_: Exception) {
                isWorking = false
                activeAction = null
                Toast.makeText(
                    context,
                    context.getString(R.string.clouded_err_internal),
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
                activeAction = "deposit"
                var artifact: BackupArtifact? = null
                try {
                    val jsonContent = viewModel.buildJsonExport()
                    artifact = withContext(Dispatchers.IO) {
                        CloudedVaultClient.createBackupZipFile(
                            context = context,
                            jsonContent = jsonContent,
                        )
                    }
                    val intent = CloudedVaultClient.buildDepositIntent(
                        context = context,
                        artifact = artifact,
                        appName = context.getString(R.string.app_name),
                    )
                    pendingTempArtifact = artifact
                    depositLauncher.launch(intent)
                } catch (_: ActivityNotFoundException) {
                    pendingTempArtifact = null
                    CloudedVaultClient.cleanupTempFile(context, artifact?.file)
                    refreshCloudedState()
                    isWorking = false
                    activeAction = null
                    Toast.makeText(
                        context,
                        context.getString(R.string.settings_clouded_not_installed_toast),
                        Toast.LENGTH_LONG,
                    ).show()
                } catch (_: Exception) {
                    pendingTempArtifact = null
                    CloudedVaultClient.cleanupTempFile(context, artifact?.file)
                    isWorking = false
                    activeAction = null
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
                activeAction = if (listOnly) "list" else "restore"
                activeRequestIsListOnly = listOnly
                val intent = CloudedVaultClient.buildFetchIntent(
                    targetFilename = targetFilename,
                    listOnly = listOnly,
                    includeBackupList = listOnly,
                )
                fetchLauncher.launch(intent)
            } catch (_: ActivityNotFoundException) {
                isWorking = false
                activeAction = null
                activeRequestIsListOnly = false
                refreshCloudedState()
                Toast.makeText(
                    context,
                    context.getString(R.string.settings_clouded_not_installed_toast),
                    Toast.LENGTH_LONG,
                ).show()
            } catch (_: Exception) {
                isWorking = false
                activeAction = null
                activeRequestIsListOnly = false
                Toast.makeText(
                    context,
                    context.getString(R.string.settings_clouded_restore_error),
                    Toast.LENGTH_LONG,
                ).show()
            }
        }
    }

    val canConnect = availability.isInstalled && availability.supportsConnect && !isWorking
    val canDeposit = availability.isInstalled && availability.supportsDeposit && !isWorking
    val canFetch = availability.isInstalled && availability.supportsFetch && !isWorking
    val isPaired = !pinnedCert.isNullOrBlank()

    SettingsGroup(title = stringResource(R.string.settings_group_clouded)) {
        if (!availability.isReady) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_clouded_missing_banner"),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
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
                    TextButton(
                        onClick = {
                            if (!CloudedVaultClient.openReleasesPage(context)) {
                                Toast.makeText(
                                    context,
                                    context.getString(R.string.settings_clouded_browser_error),
                                    Toast.LENGTH_SHORT,
                                ).show()
                            }
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("settings_clouded_download_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.settings_clouded_download_button),
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = FontWeight.SemiBold,
                            ),
                        )
                    }
                }
            }
            HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SettingsIconBadge(
                    icon = if (isPaired) Icons.Outlined.Shield else Icons.Outlined.Link,
                    containerColor = if (availability.isReady) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
                    tint = if (availability.isReady) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isPaired) {
                            stringResource(
                                R.string.settings_clouded_cert_pinned,
                                pinnedCert.orEmpty().take(12),
                            )
                        } else {
                            stringResource(R.string.settings_clouded_connect_desc)
                        },
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = FontWeight.Medium,
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (lastBackupLabel != null) {
                        Text(
                            text = stringResource(
                                R.string.settings_clouded_last_backup,
                                lastBackupLabel,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (availability.isReady) {
                    Spacer(modifier = Modifier.width(8.dp))
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = if (isPaired) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                    ) {
                        Text(
                            text = if (isPaired) {
                                stringResource(R.string.settings_clouded_paired_badge)
                            } else {
                                stringResource(R.string.settings_clouded_unpaired_badge)
                            },
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = if (isPaired) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = launchDeposit,
                    enabled = canDeposit,
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("settings_clouded_export_button"),
                ) {
                    if (activeAction == "deposit") {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Outlined.Archive,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.settings_clouded_export_button),
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = FontWeight.SemiBold,
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                FilledTonalButton(
                    onClick = { launchFetch(false, null) },
                    enabled = canFetch,
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("settings_clouded_restore_button"),
                ) {
                    if (activeAction == "restore") {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Outlined.Restore,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.settings_clouded_restore_button),
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = FontWeight.SemiBold,
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = launchConnect,
                    enabled = canConnect,
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("settings_clouded_connect_button"),
                ) {
                    if (activeAction == "connect") {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Outlined.Link,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (isPaired) {
                            stringResource(R.string.settings_clouded_reconnect_button)
                        } else {
                            stringResource(R.string.settings_clouded_connect_button)
                        },
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = FontWeight.SemiBold,
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                OutlinedButton(
                    onClick = { launchFetch(true, null) },
                    enabled = canFetch,
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("settings_clouded_list_button"),
                ) {
                    if (activeAction == "list") {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Outlined.History,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.settings_clouded_list_button),
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = FontWeight.SemiBold,
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        SettingsDivider()
        val autoBackupEnabled = userPrefs?.autoCloudedBackupAfterNote ?: false
        val canToggleAutoBackup = availability.isInstalled && availability.supportsDeposit
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .alpha(if (canToggleAutoBackup || autoBackupEnabled) 1f else 0.5f)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SettingsIconBadge(
                icon = Icons.Outlined.CloudUpload,
                containerColor = if (canToggleAutoBackup || autoBackupEnabled) {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                } else {
                    MaterialTheme.colorScheme.surfaceVariant
                },
                tint = if (canToggleAutoBackup || autoBackupEnabled) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.settings_clouded_auto_backup_title),
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontWeight = FontWeight.Medium,
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = if (canToggleAutoBackup) {
                        stringResource(R.string.settings_clouded_auto_backup_desc)
                    } else {
                        stringResource(R.string.settings_clouded_auto_backup_requires_app)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Switch(
                checked = autoBackupEnabled,
                enabled = canToggleAutoBackup || autoBackupEnabled,
                onCheckedChange = { enabled ->
                    viewModel.setAutoCloudedBackupAfterNote(enabled)
                },
                modifier = Modifier.testTag("settings_clouded_auto_backup_switch"),
            )
        }

        if (isPaired) {
            HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(
                    onClick = { showUnpairDialog = true },
                    enabled = !isWorking,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("settings_clouded_unpair_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.LinkOff,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.settings_clouded_unpair_button),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }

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

    if (showUnpairDialog) {
        AlertDialog(
            onDismissRequest = { showUnpairDialog = false },
            title = { Text(stringResource(R.string.settings_clouded_unpair_dialog_title)) },
            text = { Text(stringResource(R.string.settings_clouded_unpair_dialog_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        CloudedVaultClient.clearPairing(context)
                        pinnedCert = null
                        showUnpairDialog = false
                        Toast.makeText(
                            context,
                            context.getString(R.string.settings_clouded_unpaired_toast),
                            Toast.LENGTH_SHORT,
                        ).show()
                    },
                    modifier = Modifier.testTag("settings_clouded_unpair_confirm"),
                ) {
                    Text(
                        text = stringResource(R.string.settings_clouded_action_reset),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showUnpairDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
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
