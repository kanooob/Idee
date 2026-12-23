package com.example.ui.components

import android.content.ActivityNotFoundException
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.clouded.CloudedFetchResult
import com.example.clouded.CloudedVaultClient
import com.example.notifications.NoteReminderScheduler
import com.example.ui.NotesViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * First-launch restore verification prompt for Clouded IPC v3.
 *
 * Shown only when:
 * - The initial Clouded restore check has not been completed yet,
 * - No local notes exist in Room, and
 * - Clouded (fr.galaxie.clouded) is installed and supports ACTION_FETCH (IPC v3).
 *
 * Never blocks app usage: strict-mode refusals, cancellations, and errors show a clear message
 * and let the user continue immediately.
 */
@Composable
fun CloudedFirstLaunchRestoreHost(
    viewModel: NotesViewModel,
    completeOnboardingIfBlank: Boolean,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var shouldShowPrompt by remember { mutableStateOf(false) }
    var isBusy by remember { mutableStateOf(false) }
    var errorDialogMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        val shouldPrompt = withContext(Dispatchers.IO) {
            if (CloudedVaultClient.hasCompletedInitialRestoreCheck(context)) {
                return@withContext false
            }
            val availability = CloudedVaultClient.checkAvailability(context)
            if (!availability.isInstalled || !availability.supportsFetch) {
                return@withContext false
            }
            if (viewModel.hasAnyLocalNotes()) {
                CloudedVaultClient.markInitialRestoreCheckDone(context)
                false
            } else {
                true
            }
        }
        if (shouldPrompt) {
            shouldShowPrompt = true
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
                            completeOnboardingIfBlank = completeOnboardingIfBlank,
                        ).onSuccess { count ->
                            CloudedVaultClient.recordLastSyncedBackup(
                                context = context,
                                sha256Hex = outcome.sha256Hex,
                                filename = outcome.filename,
                                sizeBytes = outcome.sizeBytes,
                                timestampSeconds = outcome.timestampSeconds,
                            )
                            CloudedVaultClient.markInitialRestoreCheckDone(context)
                            shouldShowPrompt = false
                            val msg = if (count > 0) {
                                context.getString(R.string.settings_clouded_restore_success, count)
                            } else {
                                context.getString(R.string.settings_clouded_restore_uptodate)
                            }
                            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                            val reminderNotes = viewModel.getNotesWithReminder()
                            NoteReminderScheduler.syncAll(context, reminderNotes)
                        }.onFailure {
                            errorDialogMessage = context.getString(R.string.settings_clouded_restore_error)
                        }
                    } catch (e: SecurityException) {
                        errorDialogMessage = CloudedVaultClient.formatErrorMessage(
                            context = context,
                            errorCode = e.message,
                            errorMessage = null,
                        )
                    } catch (_: Exception) {
                        errorDialogMessage = context.getString(R.string.settings_clouded_restore_error)
                    } finally {
                        CloudedVaultClient.cleanupTempFile(context, tempFile)
                        isBusy = false
                    }
                }
            }

            is CloudedFetchResult.NoBackupYet -> {
                // App is now paired with Clouded and its cert is pinned; blank first launch.
                CloudedVaultClient.markInitialRestoreCheckDone(context)
                isBusy = false
                shouldShowPrompt = false
                Toast.makeText(
                    context,
                    context.getString(R.string.settings_clouded_restore_empty),
                    Toast.LENGTH_LONG,
                ).show()
            }

            is CloudedFetchResult.BackupList -> {
                CloudedVaultClient.markInitialRestoreCheckDone(context)
                isBusy = false
                shouldShowPrompt = false
            }

            is CloudedFetchResult.Error -> {
                isBusy = false
                // Do not block startup: display a clear message and let user continue or retry.
                errorDialogMessage = CloudedVaultClient.formatErrorMessage(
                    context = context,
                    errorCode = outcome.errorCode,
                    errorMessage = outcome.errorMessage,
                )
            }
        }
    }

    if (shouldShowPrompt && errorDialogMessage == null) {
        AlertDialog(
            onDismissRequest = {
                if (!isBusy) {
                    CloudedVaultClient.markInitialRestoreCheckDone(context)
                    shouldShowPrompt = false
                }
            },
            icon = {
                Icon(
                    imageVector = Icons.Outlined.CloudDownload,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
            },
            title = { Text(stringResource(R.string.clouded_first_launch_title)) },
            text = { Text(stringResource(R.string.clouded_first_launch_body)) },
            confirmButton = {
                Button(
                    enabled = !isBusy,
                    onClick = {
                        try {
                            isBusy = true
                            val intent = CloudedVaultClient.buildFetchIntent(
                                includeBackupList = false,
                            )
                            fetchLauncher.launch(intent)
                        } catch (_: ActivityNotFoundException) {
                            isBusy = false
                            shouldShowPrompt = false
                            Toast.makeText(
                                context,
                                context.getString(R.string.settings_clouded_not_installed_toast),
                                Toast.LENGTH_LONG,
                            ).show()
                        } catch (_: Exception) {
                            isBusy = false
                            errorDialogMessage = context.getString(R.string.settings_clouded_restore_error)
                        }
                    },
                    modifier = Modifier.testTag("clouded_first_launch_confirm"),
                ) {
                    if (isBusy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                    } else {
                        Text(stringResource(R.string.clouded_first_launch_confirm))
                    }
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !isBusy,
                    onClick = {
                        CloudedVaultClient.markInitialRestoreCheckDone(context)
                        shouldShowPrompt = false
                    },
                    modifier = Modifier.testTag("clouded_first_launch_skip"),
                ) {
                    Text(stringResource(R.string.clouded_first_launch_skip))
                }
            },
        )
    }

    errorDialogMessage?.let { message ->
        AlertDialog(
            onDismissRequest = {
                errorDialogMessage = null
                CloudedVaultClient.markInitialRestoreCheckDone(context)
                shouldShowPrompt = false
            },
            icon = {
                Icon(
                    imageVector = Icons.Outlined.Info,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                )
            },
            title = { Text(stringResource(R.string.clouded_first_launch_error_title)) },
            text = { Text(message) },
            confirmButton = {
                TextButton(
                    onClick = {
                        errorDialogMessage = null
                        CloudedVaultClient.markInitialRestoreCheckDone(context)
                        shouldShowPrompt = false
                    },
                    modifier = Modifier.testTag("clouded_first_launch_error_ok"),
                ) {
                    Text(stringResource(R.string.settings_clouded_action_ok))
                }
            },
        )
    }
}
