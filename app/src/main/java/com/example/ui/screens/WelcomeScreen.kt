package com.example.ui.screens

import android.content.ActivityNotFoundException
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.clouded.CloudedConnectResult
import com.example.clouded.CloudedFetchResult
import com.example.clouded.CloudedVaultClient
import com.example.notifications.NoteReminderScheduler
import com.example.ui.NotesViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun WelcomeScreen(
    viewModel: NotesViewModel,
    onCompleted: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    var pseudo by remember { mutableStateOf("") }
    var pseudoError by remember { mutableStateOf<String?>(null) }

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
    var statusBanner by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var isBusy by remember { mutableStateOf(false) }

    val refreshCloudedState: () -> Unit = {
        scope.launch {
            val (nextAvailability, nextPinned) = withContext(Dispatchers.IO) {
                CloudedVaultClient.checkAvailability(context) to
                    CloudedVaultClient.getPinnedCertSha256(context)
            }
            availability = nextAvailability
            pinnedCert = nextPinned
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
        isBusy = false
        when (val outcome = CloudedVaultClient.parseConnectResult(context, result.resultCode, result.data)) {
            is CloudedConnectResult.Connected -> {
                pinnedCert = outcome.certSha256
                val syncStatus = CloudedVaultClient.evaluateRemoteBackupSync(context, outcome.remoteBackup)
                CloudedVaultClient.recordLastSyncCheck(context, syncStatus)
                statusBanner = false to context.getString(R.string.settings_clouded_connect_success)
            }
            is CloudedConnectResult.Error -> {
                val msg = CloudedVaultClient.formatErrorMessage(
                    context = context,
                    errorCode = outcome.errorCode,
                    errorMessage = outcome.errorMessage,
                )
                statusBanner = true to msg
            }
        }
    }

    val fetchLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val outcome = CloudedVaultClient.parseFetchResult(
            context = context,
            resultCode = result.resultCode,
            data = result.data,
            listOnly = false,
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
                        viewModel.restoreFromCloudedJson(
                            rawJson = jsonContent,
                            preferredPseudo = pseudo,
                            completeOnboardingIfBlank = true,
                        ).onSuccess { count ->
                            CloudedVaultClient.recordLastSyncedBackup(
                                context = context,
                                sha256Hex = outcome.sha256Hex,
                                filename = outcome.filename,
                                sizeBytes = outcome.sizeBytes,
                                timestampSeconds = outcome.timestampSeconds,
                            )
                            CloudedVaultClient.markInitialRestoreCheckDone(context)
                            val msg = if (count > 0) {
                                context.getString(R.string.settings_clouded_restore_success, count)
                            } else {
                                context.getString(R.string.settings_clouded_restore_uptodate)
                            }
                            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                            val reminderNotes = viewModel.getNotesWithReminder()
                            NoteReminderScheduler.syncAll(context, reminderNotes)
                            onCompleted()
                        }.onFailure {
                            statusBanner = true to context.getString(R.string.settings_clouded_restore_error)
                        }
                    } catch (e: SecurityException) {
                        statusBanner = true to CloudedVaultClient.formatErrorMessage(
                            context = context,
                            errorCode = e.message,
                            errorMessage = null,
                        )
                    } catch (_: Exception) {
                        statusBanner = true to context.getString(R.string.settings_clouded_restore_error)
                    } finally {
                        CloudedVaultClient.cleanupTempFile(context, tempFile)
                        isBusy = false
                    }
                }
            }
            is CloudedFetchResult.NoBackupYet -> {
                pinnedCert = outcome.certSha256
                CloudedVaultClient.markInitialRestoreCheckDone(context)
                isBusy = false
                statusBanner = false to context.getString(R.string.settings_clouded_restore_empty)
            }
            is CloudedFetchResult.BackupList -> {
                pinnedCert = outcome.certSha256
                CloudedVaultClient.markInitialRestoreCheckDone(context)
                isBusy = false
                statusBanner = false to context.getString(R.string.settings_clouded_connect_success)
            }
            is CloudedFetchResult.Error -> {
                isBusy = false
                statusBanner = true to CloudedVaultClient.formatErrorMessage(
                    context = context,
                    errorCode = outcome.errorCode,
                    errorMessage = outcome.errorMessage,
                )
            }
        }
    }

    val isPaired = !pinnedCert.isNullOrBlank()
    val canFetch = availability.isInstalled && availability.supportsFetch && !isBusy
    val canConnect = availability.isInstalled && availability.supportsConnect && !isBusy

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        modifier = Modifier
            .fillMaxSize()
            .imePadding(),
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                            MaterialTheme.colorScheme.background,
                            MaterialTheme.colorScheme.background,
                        ),
                    ),
                )
                .padding(innerPadding)
                .statusBarsPadding()
                .navigationBarsPadding(),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 600.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 24.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                // Brand header
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(58.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.EditNote,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(32.dp),
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = stringResource(R.string.welcome_title),
                            style = MaterialTheme.typography.headlineSmall.copy(
                                fontWeight = FontWeight.Bold,
                            ),
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        Text(
                            text = stringResource(R.string.welcome_subtitle),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                // Pseudo input card
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    tonalElevation = 1.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                    ) {
                        OutlinedTextField(
                            value = pseudo,
                            onValueChange = {
                                pseudo = it
                                pseudoError = null
                            },
                            label = { Text(stringResource(R.string.welcome_pseudo_label)) },
                            placeholder = { Text(stringResource(R.string.welcome_pseudo_placeholder)) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Outlined.Person,
                                    contentDescription = null,
                                )
                            },
                            singleLine = true,
                            isError = pseudoError != null,
                            supportingText = pseudoError?.let { msg ->
                                { Text(msg, color = MaterialTheme.colorScheme.error) }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("welcome_pseudo_input"),
                        )
                    }
                }

                // Clouded IPC v3 card
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                    tonalElevation = 2.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(13.dp))
                                    .background(
                                        if (availability.isReady) {
                                            MaterialTheme.colorScheme.primaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.surfaceVariant
                                        },
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = if (availability.isReady) {
                                        Icons.Outlined.Shield
                                    } else {
                                        Icons.Outlined.CloudOff
                                    },
                                    contentDescription = null,
                                    tint = if (availability.isReady) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = stringResource(R.string.welcome_clouded_section_title),
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            fontWeight = FontWeight.Bold,
                                        ),
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    if (isPaired) {
                                        Surface(
                                            shape = RoundedCornerShape(50),
                                            color = MaterialTheme.colorScheme.primaryContainer,
                                        ) {
                                            Text(
                                                text = stringResource(R.string.settings_clouded_paired_badge),
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontWeight = FontWeight.SemiBold,
                                                ),
                                                color = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.padding(
                                                    horizontal = 8.dp,
                                                    vertical = 2.dp,
                                                ),
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = if (isPaired) {
                                        stringResource(
                                            R.string.settings_clouded_cert_pinned,
                                            pinnedCert.orEmpty().take(12),
                                        )
                                    } else {
                                        stringResource(R.string.welcome_clouded_section_desc)
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        if (!availability.isReady) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("welcome_clouded_missing_banner"),
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = stringResource(R.string.settings_clouded_missing_body),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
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
                                            .testTag("welcome_clouded_download_button"),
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
                        }

                        statusBanner?.let { (isError, message) ->
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (isError) {
                                    MaterialTheme.colorScheme.errorContainer
                                } else {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("welcome_clouded_status_banner"),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.padding(12.dp),
                                ) {
                                    if (!isError) {
                                        Icon(
                                            imageVector = Icons.Outlined.CheckCircle,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                    Text(
                                        text = message,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (isError) {
                                            MaterialTheme.colorScheme.onErrorContainer
                                        } else {
                                            MaterialTheme.colorScheme.onPrimaryContainer
                                        },
                                    )
                                }
                            }
                        }

                        FilledTonalButton(
                            enabled = canFetch,
                            onClick = {
                                statusBanner = null
                                try {
                                    isBusy = true
                                    val intent = CloudedVaultClient.buildFetchIntent(
                                        includeBackupList = false,
                                    )
                                    fetchLauncher.launch(intent)
                                } catch (_: ActivityNotFoundException) {
                                    isBusy = false
                                    refreshCloudedState()
                                    statusBanner = true to context.getString(
                                        R.string.settings_clouded_not_installed_toast,
                                    )
                                } catch (_: Exception) {
                                    isBusy = false
                                    statusBanner = true to context.getString(
                                        R.string.settings_clouded_restore_error,
                                    )
                                }
                            },
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp)
                                .testTag("welcome_clouded_restore_button"),
                        ) {
                            if (isBusy) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.dp,
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Outlined.CloudDownload,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp),
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = stringResource(R.string.welcome_clouded_restore_button),
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                )
                            }
                        }

                        OutlinedButton(
                            enabled = canConnect,
                            onClick = {
                                statusBanner = null
                                try {
                                    isBusy = true
                                    val intent = CloudedVaultClient.buildConnectIntent(
                                        appName = context.getString(R.string.app_name),
                                    )
                                    connectLauncher.launch(intent)
                                } catch (_: ActivityNotFoundException) {
                                    isBusy = false
                                    refreshCloudedState()
                                    statusBanner = true to context.getString(
                                        R.string.settings_clouded_not_installed_toast,
                                    )
                                } catch (_: Exception) {
                                    isBusy = false
                                    statusBanner = true to context.getString(
                                        R.string.clouded_err_internal,
                                    )
                                }
                            },
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("welcome_clouded_connect_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Link,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.welcome_clouded_connect_button),
                                style = MaterialTheme.typography.titleSmall,
                            )
                        }
                    }
                }

                // Primary enter app CTA
                Button(
                    enabled = !isBusy,
                    onClick = {
                        val trimmedPseudo = pseudo.trim()
                        if (trimmedPseudo.isEmpty()) {
                            pseudoError = context.getString(R.string.welcome_pseudo_error)
                            return@Button
                        }
                        isBusy = true
                        scope.launch {
                            CloudedVaultClient.markInitialRestoreCheckDone(context)
                            viewModel.completeOnboarding(trimmedPseudo)
                            isBusy = false
                            onCompleted()
                        }
                    },
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .testTag("welcome_enter_app_button"),
                ) {
                    Text(
                        text = if (isPaired) {
                            stringResource(R.string.welcome_enter_app_button)
                        } else {
                            stringResource(R.string.welcome_continue_without_clouded_button)
                        },
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontWeight = FontWeight.SemiBold,
                        ),
                    )
                }

                Text(
                    text = stringResource(R.string.welcome_clouded_footer_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}
