package com.example.ui.components

import android.content.ActivityNotFoundException
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.example.R
import com.example.clouded.CloudedFetchResult
import com.example.clouded.CloudedSyncStatus
import com.example.clouded.CloudedVaultClient
import com.example.notifications.NoteReminderScheduler
import com.example.ui.NotesViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Lightweight startup Clouded sync verification host (IPC v3).
 *
 * When enabled in settings and the app is already paired and past its first-launch check,
 * this launches ACTION_FETCH with EXTRA_LIST_ONLY = true once per session, compares
 * EXTRA_SHA256 in constant time (case-insensitive) against the last locally synced digest,
 * and triggers a full ACTION_FETCH only when the remote digest differs or is missing.
 */
@Composable
fun CloudedStartupSyncHost(
    viewModel: NotesViewModel,
    enabled: Boolean,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var hasRunThisSession by rememberSaveable { mutableStateOf(false) }
    var pendingFullFetchFilename by remember { mutableStateOf<String?>(null) }
    var shouldLaunchPendingFullFetch by remember { mutableStateOf(false) }

    val fullFetchLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        when (
            val outcome = CloudedVaultClient.parseFetchResult(
                context = context,
                resultCode = result.resultCode,
                data = result.data,
                listOnly = false,
            )
        ) {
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
                        viewModel.restoreFromCloudedJson(rawJson = jsonContent)
                            .onSuccess { count ->
                                CloudedVaultClient.recordLastSyncedBackup(
                                    context = context,
                                    sha256Hex = outcome.sha256Hex,
                                    filename = outcome.filename,
                                    sizeBytes = outcome.sizeBytes,
                                    timestampSeconds = outcome.timestampSeconds,
                                )
                                val msg = if (count > 0) {
                                    context.getString(R.string.settings_clouded_restore_success, count)
                                } else {
                                    context.getString(R.string.settings_clouded_sync_up_to_date)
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
                    }
                }
            }
            is CloudedFetchResult.NoBackupYet -> {
                CloudedVaultClient.recordLastSyncCheck(context, CloudedSyncStatus.NO_BACKUP)
            }
            is CloudedFetchResult.BackupList -> Unit
            is CloudedFetchResult.Error -> {
                if (!outcome.errorCode.isNullOrBlank() || !outcome.errorMessage.isNullOrBlank()) {
                    val msg = CloudedVaultClient.formatErrorMessage(
                        context = context,
                        errorCode = outcome.errorCode,
                        errorMessage = outcome.errorMessage,
                    )
                    Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    LaunchedEffect(shouldLaunchPendingFullFetch) {
        if (!shouldLaunchPendingFullFetch) return@LaunchedEffect
        shouldLaunchPendingFullFetch = false
        val target = pendingFullFetchFilename
        pendingFullFetchFilename = null
        try {
            val intent = CloudedVaultClient.buildFetchIntent(
                targetFilename = target,
                listOnly = false,
                includeBackupList = false,
            )
            fullFetchLauncher.launch(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(
                context,
                context.getString(R.string.settings_clouded_not_installed_toast),
                Toast.LENGTH_LONG,
            ).show()
        } catch (_: Exception) {
            Toast.makeText(
                context,
                context.getString(R.string.settings_clouded_restore_error),
                Toast.LENGTH_LONG,
            ).show()
        }
    }

    val listOnlyLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        when (
            val outcome = CloudedVaultClient.parseFetchResult(
                context = context,
                resultCode = result.resultCode,
                data = result.data,
                listOnly = true,
            )
        ) {
            is CloudedFetchResult.BackupList -> {
                val remote = outcome.remoteBackup
                val syncStatus = CloudedVaultClient.evaluateRemoteBackupSync(context, remote)
                CloudedVaultClient.recordLastSyncCheck(context, syncStatus)

                when (syncStatus) {
                    CloudedSyncStatus.UP_TO_DATE -> {
                        Toast.makeText(
                            context,
                            context.getString(R.string.settings_clouded_sync_up_to_date),
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                    CloudedSyncStatus.NO_BACKUP -> {
                        Toast.makeText(
                            context,
                            context.getString(R.string.settings_clouded_sync_no_backup),
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                    CloudedSyncStatus.OUTDATED,
                    CloudedSyncStatus.MISSING_REMOTE_SHA256,
                    CloudedSyncStatus.NO_LOCAL_BASELINE,
                    -> {
                        val hintRes = if (syncStatus == CloudedSyncStatus.MISSING_REMOTE_SHA256) {
                            R.string.settings_clouded_sync_missing_sha
                        } else {
                            R.string.settings_clouded_sync_downloading
                        }
                        Toast.makeText(context, context.getString(hintRes), Toast.LENGTH_SHORT).show()
                        pendingFullFetchFilename = remote.filename
                        shouldLaunchPendingFullFetch = true
                    }
                    CloudedSyncStatus.UNKNOWN -> Unit
                }
            }
            is CloudedFetchResult.NoBackupYet -> {
                CloudedVaultClient.recordLastSyncCheck(context, CloudedSyncStatus.NO_BACKUP)
            }
            is CloudedFetchResult.BackupAvailable -> Unit
            is CloudedFetchResult.Error -> {
                if (!outcome.errorCode.isNullOrBlank() || !outcome.errorMessage.isNullOrBlank()) {
                    val msg = CloudedVaultClient.formatErrorMessage(
                        context = context,
                        errorCode = outcome.errorCode,
                        errorMessage = outcome.errorMessage,
                    )
                    Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    LaunchedEffect(enabled) {
        if (!enabled || hasRunThisSession) return@LaunchedEffect
        val shouldCheck = withContext(Dispatchers.IO) {
            if (!CloudedVaultClient.hasCompletedInitialRestoreCheck(context)) {
                return@withContext false
            }
            if (CloudedVaultClient.getPinnedCertSha256(context).isNullOrBlank()) {
                return@withContext false
            }
            val availability = CloudedVaultClient.checkAvailability(context)
            availability.isInstalled && availability.supportsFetch
        }
        if (!shouldCheck) return@LaunchedEffect
        hasRunThisSession = true
        try {
            val intent = CloudedVaultClient.buildFetchIntent(
                listOnly = true,
                includeBackupList = false,
            )
            listOnlyLauncher.launch(intent)
        } catch (_: Exception) {
            // Non-blocking startup check
        }
    }
}
