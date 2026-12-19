package com.example.clouded

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.work.Data
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager

/**
 * Exported receiver listening exclusively to Clouded IPC v3 automatic backup requests
 * ([CloudedVaultClient.ACTION_REQUEST_BACKUP]).
 *
 * All authenticity checks are enforced before enqueueing [CloudedBackupWorker]:
 * - EXTRA_PROTOCOL_VERSION == 3
 * - EXTRA_CLOUDED_PROOF (PendingIntent) creatorPackage == fr.galaxie.clouded
 * - sentFromPackage (API 34+, if non-null) == fr.galaxie.clouded
 * - Active signing certificate SHA-256 equals pinned fingerprint (constant-time)
 * - Request not expired (EXTRA_EXPIRES_AT_MILLIS > now)
 *
 * Never logs EXTRA_REQUEST_TOKEN.
 */
class CloudedBackupRequestReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val senderPackage = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            sentFromPackage
        } else {
            null
        }

        val validation = CloudedVaultClient.validateBackupRequest(
            context = context,
            intent = intent,
            sentFromPackage = senderPackage,
        )
        if (validation !is CloudedRequestValidation.Valid) {
            return
        }

        val workData = Data.Builder()
            .putString(CloudedBackupWorker.KEY_REQUEST_TOKEN, validation.requestToken)
            .putLong(CloudedBackupWorker.KEY_EXPIRES_AT_MILLIS, validation.expiresAtMillis)
            .build()

        val request = OneTimeWorkRequestBuilder<CloudedBackupWorker>()
            .setInputData(workData)
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .build()

        WorkManager.getInstance(context.applicationContext).enqueue(request)
    }
}
