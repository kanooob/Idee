package com.example.clouded

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.R

/**
 * Generates the ZIP backup archive and replies to Clouded via explicit
 * ACTION_BACKGROUND_DEPOSIT broadcast without blocking the BroadcastReceiver timeout.
 *
 * Security:
 * - Never logs EXTRA_REQUEST_TOKEN.
 * - Re-checks expiration and pinned certificate SHA-256 before generating and sending data.
 */
class CloudedBackupWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val requestToken = inputData.getString(KEY_REQUEST_TOKEN)
            ?.takeIf { it.isNotBlank() }
            ?: return Result.failure()

        val expiresAtMillis = inputData.getLong(KEY_EXPIRES_AT_MILLIS, 0L)
        if (expiresAtMillis <= System.currentTimeMillis()) {
            return Result.failure()
        }

        val pinnedCert = CloudedVaultClient.getPinnedCertSha256(applicationContext)
            ?: return Result.failure()
        if (!CloudedVaultClient.isInstalledCertMatching(applicationContext, pinnedCert)) {
            return Result.failure()
        }

        return try {
            val artifact = CloudedVaultClient.createCurrentBackupArtifact(applicationContext)

            // Re-check expiration right before sending the broadcast in case compression took long.
            if (expiresAtMillis <= System.currentTimeMillis()) {
                CloudedVaultClient.cleanupTempFile(applicationContext, artifact.file)
                return Result.failure()
            }

            val responseIntent = CloudedVaultClient.buildBackgroundDepositIntent(
                context = applicationContext,
                artifact = artifact,
                requestToken = requestToken,
                appName = applicationContext.getString(R.string.app_name),
            )
            applicationContext.sendBroadcast(responseIntent)
            CloudedVaultClient.recordLastSyncedBackup(
                context = applicationContext,
                sha256Hex = artifact.sha256Hex,
                filename = artifact.file.name,
                sizeBytes = artifact.sizeBytes,
                timestampSeconds = System.currentTimeMillis() / 1000L,
            )
            Result.success()
        } catch (_: SecurityException) {
            Result.failure()
        } catch (_: Exception) {
            Result.retry()
        }
    }

    companion object {
        const val KEY_REQUEST_TOKEN = "request_token"
        const val KEY_EXPIRES_AT_MILLIS = "expires_at_millis"
    }
}
