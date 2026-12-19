package com.example

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.backup.CloudedBackupManager
import com.example.data.UserPreferencesRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Handles scheduled automatic backup requests sent by Clouded (fr.galaxie.clouded)
 * via [CloudedBackupManager.ACTION_REQUEST_BACKUP].
 *
 * Contract:
 * - Validates action == com.backupvault.action.REQUEST_BACKUP.
 * - Requires a non-blank, single-use EXTRA_REQUEST_TOKEN (never cached or logged).
 * - Resolves EXTRA_CLOUDED_PACKAGE (fallback fr.galaxie.clouded) and restricts delivery
 *   strictly to the official Clouded package.
 * - Uses goAsync() + IO coroutine so database reading and ZIP compression never block
 *   the main thread.
 * - Replies via sendBroadcast with com.backupvault.action.DEPOSIT_BACKUP, FileProvider URI,
 *   EXTRA_REQUEST_TOKEN, EXTRA_APP_NAME, EXTRA_EXTENSION, EXTRA_SYSTEM, and read URI grant.
 */
class CloudedBackupRequestReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent == null || intent.action != CloudedBackupManager.ACTION_REQUEST_BACKUP) {
            return
        }

        val requestToken = intent.getStringExtra(CloudedBackupManager.EXTRA_REQUEST_TOKEN)
            ?.takeIf { it.isNotBlank() }
            ?: return

        val requestedPkg = intent.getStringExtra(CloudedBackupManager.EXTRA_CLOUDED_PACKAGE)
            ?.takeIf { it.isNotBlank() }
            ?: CloudedBackupManager.CLOUDED_PACKAGE

        // Refuse untrusted redirect targets to avoid leaking backup archives to other apps.
        if (requestedPkg != CloudedBackupManager.CLOUDED_PACKAGE) {
            return
        }

        val appContext = context.applicationContext
        val pendingResult = goAsync()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        scope.launch {
            try {
                val backupFile = CloudedBackupManager.createCurrentBackupSnapshotFile(appContext)
                val responseIntent = CloudedBackupManager.buildBroadcastDepositIntent(
                    context = appContext,
                    backupFile = backupFile,
                    cloudedPackage = requestedPkg,
                    requestToken = requestToken,
                    appName = appContext.getString(R.string.app_name),
                )
                appContext.sendBroadcast(responseIntent)
                UserPreferencesRepository(appContext)
                    .updateLastCloudedBackupAt(System.currentTimeMillis())
            } catch (_: Exception) {
                // Swallow exceptions so the receiver never crashes the host process.
                // Stale temporary ZIP files are cleaned up on the next backup creation.
            } finally {
                pendingResult.finish()
            }
        }
    }
}
