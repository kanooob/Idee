package com.example.clouded

import android.app.Activity
import android.app.PendingIntent
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import androidx.core.content.IntentCompat
import com.example.BuildConfig
import com.example.R
import com.example.data.AppDatabase
import com.example.data.JsonBackupSerializer
import com.example.data.UserPreferencesRepository
import kotlinx.coroutines.flow.firstOrNull
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class CloudedAvailability(
    val isInstalled: Boolean,
    val supportsConnect: Boolean,
    val supportsDeposit: Boolean,
    val supportsFetch: Boolean,
) {
    val isReady: Boolean get() = isInstalled && (supportsConnect || supportsDeposit || supportsFetch)
}

data class BackupArtifact(
    val file: File,
    val sha256Hex: String,
    val sizeBytes: Long,
)

data class CloudedRemoteBackupInfo(
    val hasBackup: Boolean = false,
    val filename: String? = null,
    val sha256Hex: String? = null,
    val sizeBytes: Long = 0L,
    val timestampSeconds: Long = 0L,
    val backupCount: Int = 0,
    val backupList: List<String> = emptyList(),
)

enum class CloudedSyncStatus {
    UP_TO_DATE,
    OUTDATED,
    NO_BACKUP,
    MISSING_REMOTE_SHA256,
    NO_LOCAL_BASELINE,
    UNKNOWN;

    val needsFullFetch: Boolean
        get() = this == OUTDATED || this == MISSING_REMOTE_SHA256 || this == NO_LOCAL_BASELINE
}

sealed interface CloudedConnectResult {
    data class Connected(
        val certSha256: String,
        val remoteBackup: CloudedRemoteBackupInfo = CloudedRemoteBackupInfo(),
    ) : CloudedConnectResult

    data class Error(val errorCode: String?, val errorMessage: String?) : CloudedConnectResult
}

sealed interface CloudedDepositResult {
    data class Deposited(
        val filename: String?,
        val sizeBytes: Long,
        val timestampSeconds: Long,
        val certSha256: String,
        val sha256Hex: String? = null,
    ) : CloudedDepositResult

    data class Error(
        val errorCode: String?,
        val errorMessage: String?,
    ) : CloudedDepositResult
}

sealed interface CloudedFetchResult {
    data class BackupAvailable(
        val uri: Uri,
        val sha256Hex: String?,
        val filename: String?,
        val sizeBytes: Long,
        val timestampSeconds: Long,
        val certSha256: String,
        val backupList: List<String>,
    ) : CloudedFetchResult

    data class NoBackupYet(
        val certSha256: String,
        val backupCount: Int,
        val backupList: List<String>,
    ) : CloudedFetchResult

    data class BackupList(
        val certSha256: String,
        val backupCount: Int,
        val backups: List<String>,
        val remoteBackup: CloudedRemoteBackupInfo = CloudedRemoteBackupInfo(
            hasBackup = backups.isNotEmpty(),
            backupCount = backupCount,
            backupList = backups,
        ),
    ) : CloudedFetchResult

    data class Error(
        val errorCode: String?,
        val errorMessage: String?,
    ) : CloudedFetchResult
}

sealed interface CloudedRequestValidation {
    data class Valid(
        val requestToken: String,
        val expiresAtMillis: Long,
        val reason: String?,
    ) : CloudedRequestValidation

    data class Rejected(val reasonCode: String) : CloudedRequestValidation
}

/**
 * Definitive Clouded IPC v3 client helper (no backward compatibility).
 *
 * Security invariants enforced by this helper:
 * - Always checks EXTRA_PROTOCOL_VERSION == 3.
 * - Verifies Clouded's active signing certificate SHA-256 against both the returned
 *   EXTRA_CLOUDED_CERT_SHA256 and the pinned fingerprint using constant-time comparison.
 * - Never uses FLAG_ACTIVITY_NEW_TASK on outgoing ActivityResult intents.
 * - Never logs EXTRA_REQUEST_TOKEN.
 * - Never requests broad storage permissions; uses FileProvider content:// URIs exclusively.
 */
object CloudedVaultClient {
    const val CLOUDED_PACKAGE = "fr.galaxie.clouded"
    const val CLOUDED_RELEASES_URL = "https://github.com/kanooob/Clouded/releases"
    const val PROTOCOL_VERSION = 3

    // ActivityResult actions
    const val ACTION_CONNECT = "fr.galaxie.clouded.ipc.v3.ACTION_CONNECT"
    const val ACTION_DEPOSIT = "fr.galaxie.clouded.ipc.v3.ACTION_DEPOSIT"
    const val ACTION_FETCH = "fr.galaxie.clouded.ipc.v3.ACTION_FETCH"

    // Broadcast actions
    const val ACTION_REQUEST_BACKUP = "fr.galaxie.clouded.ipc.v3.ACTION_REQUEST_BACKUP"
    const val ACTION_BACKGROUND_DEPOSIT = "fr.galaxie.clouded.ipc.v3.ACTION_BACKGROUND_DEPOSIT"

    // Protocol extras
    const val EXTRA_PROTOCOL_VERSION = "EXTRA_PROTOCOL_VERSION"

    // Deposit extras
    const val EXTRA_APP_NAME = "EXTRA_APP_NAME"
    const val EXTRA_EXTENSION = "EXTRA_EXTENSION"
    const val EXTRA_SYSTEM = "EXTRA_SYSTEM"
    const val EXTRA_SHA256 = "EXTRA_SHA256"

    // Fetch extras
    const val EXTRA_TARGET_FILENAME = "EXTRA_TARGET_FILENAME"
    const val EXTRA_LIST_ONLY = "EXTRA_LIST_ONLY"
    const val EXTRA_INCLUDE_BACKUP_LIST = "EXTRA_INCLUDE_BACKUP_LIST"

    // Output extras
    const val EXTRA_CONNECTED = "EXTRA_CONNECTED"
    const val EXTRA_HAS_BACKUP = "EXTRA_HAS_BACKUP"
    const val EXTRA_BACKUP_COUNT = "EXTRA_BACKUP_COUNT"
    const val EXTRA_BACKUP_LIST = "EXTRA_BACKUP_LIST"
    const val EXTRA_FILENAME = "EXTRA_FILENAME"
    const val EXTRA_SIZE_BYTES = "EXTRA_SIZE_BYTES"
    const val EXTRA_TIMESTAMP_SECONDS = "EXTRA_TIMESTAMP_SECONDS"
    const val EXTRA_CLOUDED_PACKAGE = "EXTRA_CLOUDED_PACKAGE"
    const val EXTRA_CLOUDED_CERT_SHA256 = "EXTRA_CLOUDED_CERT_SHA256"

    // Request / response extras
    const val EXTRA_REQUEST_TOKEN = "EXTRA_REQUEST_TOKEN"
    const val EXTRA_REASON = "EXTRA_REASON"
    const val EXTRA_EXPIRES_AT_MILLIS = "EXTRA_EXPIRES_AT_MILLIS"
    const val EXTRA_CLOUDED_PROOF = "EXTRA_CLOUDED_PROOF"
    const val EXTRA_CALLER_PROOF = "EXTRA_CALLER_PROOF"

    // Error extras
    const val EXTRA_ERROR_CODE = "EXTRA_ERROR_CODE"
    const val EXTRA_ERROR = "EXTRA_ERROR"

    // Canonical error codes
    const val ERR_PROTOCOL_MISMATCH = "PROTOCOL_MISMATCH"
    const val ERR_CALLER_UNVERIFIED = "CALLER_UNVERIFIED"
    const val ERR_UNSUPPORTED_ACTION = "UNSUPPORTED_ACTION"
    const val ERR_ACCESS_DENIED = "ACCESS_DENIED"
    const val ERR_SIGNATURE_MISMATCH = "SIGNATURE_MISMATCH"
    const val ERR_INVALID_URI = "INVALID_URI"
    const val ERR_INTEGRITY_FAILED = "INTEGRITY_FAILED"
    const val ERR_BACKUP_NOT_FOUND = "BACKUP_NOT_FOUND"
    const val ERR_STORAGE_UNAVAILABLE = "STORAGE_UNAVAILABLE"
    const val ERR_SIZE_LIMIT_EXCEEDED = "SIZE_LIMIT_EXCEEDED"
    const val ERR_INTERNAL_ERROR = "INTERNAL_ERROR"

    const val BACKUP_EXTENSION = "zip"
    const val SYSTEM_ID = "android"

    private const val PREFS_NAME = "clouded_ipc_v3_prefs"
    private const val KEY_PINNED_CERT_SHA256 = "pinned_clouded_cert_sha256"
    private const val KEY_INITIAL_RESTORE_CHECK_DONE = "initial_restore_check_done"
    private const val KEY_LAST_BACKUP_AT = "last_backup_at_millis"
    private const val KEY_LAST_SYNCED_SHA256 = "last_synced_sha256"
    private const val KEY_LAST_SYNCED_FILENAME = "last_synced_filename"
    private const val KEY_LAST_SYNCED_SIZE_BYTES = "last_synced_size_bytes"
    private const val KEY_LAST_SYNCED_TIMESTAMP_SECONDS = "last_synced_timestamp_seconds"
    private const val KEY_LAST_SYNC_CHECK_AT = "last_sync_check_at_millis"
    private const val KEY_LAST_CLOUD_STATUS = "last_cloud_status"

    private const val BACKUPS_DIR_NAME = "backups"
    private const val ZIP_JSON_ENTRY_NAME = "mes_idee_backup.json"
    private const val MAX_ARCHIVE_BYTES = 50L * 1024L * 1024L
    private const val MAX_EXTRACTED_JSON_BYTES = 50 * 1024 * 1024
    private const val STALE_BACKUP_AGE_MS = 60L * 60L * 1000L

    private val SHA256_HEX_REGEX = Regex("^[0-9a-f]{64}$")

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getPinnedCertSha256(context: Context): String? {
        val raw = prefs(context).getString(KEY_PINNED_CERT_SHA256, null)
        return raw?.lowercase(Locale.ROOT)?.takeIf { isValidSha256Hex(it) }
    }

    fun pinCertSha256(context: Context, certSha256: String): Boolean {
        val normalized = normalizeSha256(certSha256) ?: return false
        prefs(context).edit().putString(KEY_PINNED_CERT_SHA256, normalized).apply()
        return true
    }

    fun clearPairing(context: Context) {
        prefs(context).edit()
            .remove(KEY_PINNED_CERT_SHA256)
            .remove(KEY_LAST_SYNC_CHECK_AT)
            .remove(KEY_LAST_CLOUD_STATUS)
            .apply()
    }

    fun hasCompletedInitialRestoreCheck(context: Context): Boolean {
        return prefs(context).getBoolean(KEY_INITIAL_RESTORE_CHECK_DONE, false)
    }

    fun markInitialRestoreCheckDone(context: Context) {
        prefs(context).edit().putBoolean(KEY_INITIAL_RESTORE_CHECK_DONE, true).apply()
    }

    fun getLastBackupAt(context: Context): Long {
        return prefs(context).getLong(KEY_LAST_BACKUP_AT, 0L)
    }

    fun recordLastBackupAt(context: Context, timestampMillis: Long = System.currentTimeMillis()) {
        prefs(context).edit().putLong(KEY_LAST_BACKUP_AT, timestampMillis).apply()
    }

    fun getLastSyncedSha256(context: Context): String? {
        val raw = prefs(context).getString(KEY_LAST_SYNCED_SHA256, null)
        return normalizeSha256(raw)
    }

    fun getLastSyncedFilename(context: Context): String? {
        return prefs(context).getString(KEY_LAST_SYNCED_FILENAME, null)?.takeIf { it.isNotBlank() }
    }

    fun getLastSyncCheckAt(context: Context): Long {
        return prefs(context).getLong(KEY_LAST_SYNC_CHECK_AT, 0L)
    }

    fun getLastCloudStatus(context: Context): CloudedSyncStatus {
        val raw = prefs(context).getString(KEY_LAST_CLOUD_STATUS, null) ?: return CloudedSyncStatus.UNKNOWN
        return CloudedSyncStatus.entries.firstOrNull { it.name == raw } ?: CloudedSyncStatus.UNKNOWN
    }

    fun recordLastSyncedBackup(
        context: Context,
        sha256Hex: String?,
        filename: String? = null,
        sizeBytes: Long = 0L,
        timestampSeconds: Long = 0L,
        syncedAtMillis: Long = System.currentTimeMillis(),
    ) {
        val editor = prefs(context).edit()
            .putLong(KEY_LAST_BACKUP_AT, syncedAtMillis)
            .putLong(KEY_LAST_SYNC_CHECK_AT, syncedAtMillis)
            .putString(KEY_LAST_CLOUD_STATUS, CloudedSyncStatus.UP_TO_DATE.name)
        val normalizedSha = normalizeSha256(sha256Hex)
        if (normalizedSha != null) {
            editor.putString(KEY_LAST_SYNCED_SHA256, normalizedSha)
        }
        if (!filename.isNullOrBlank()) {
            editor.putString(KEY_LAST_SYNCED_FILENAME, filename)
        }
        if (sizeBytes > 0L) {
            editor.putLong(KEY_LAST_SYNCED_SIZE_BYTES, sizeBytes)
        }
        if (timestampSeconds > 0L) {
            editor.putLong(KEY_LAST_SYNCED_TIMESTAMP_SECONDS, timestampSeconds)
        }
        editor.apply()
    }

    fun recordLastSyncCheck(
        context: Context,
        status: CloudedSyncStatus,
        checkedAtMillis: Long = System.currentTimeMillis(),
    ) {
        prefs(context).edit()
            .putLong(KEY_LAST_SYNC_CHECK_AT, checkedAtMillis)
            .putString(KEY_LAST_CLOUD_STATUS, status.name)
            .apply()
    }

    fun checkAvailability(context: Context): CloudedAvailability {
        val pm = context.packageManager
        val isInstalled = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(CLOUDED_PACKAGE, PackageManager.PackageInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(CLOUDED_PACKAGE, 0)
            }
            true
        } catch (_: Exception) {
            false
        }

        val supportsConnect = isInstalled && resolveActivityIntent(pm, Intent(ACTION_CONNECT).setPackage(CLOUDED_PACKAGE))
        val supportsDeposit = isInstalled && resolveActivityIntent(pm, Intent(ACTION_DEPOSIT).setPackage(CLOUDED_PACKAGE))
        val supportsFetch = isInstalled && resolveActivityIntent(pm, Intent(ACTION_FETCH).setPackage(CLOUDED_PACKAGE))

        return CloudedAvailability(
            isInstalled = isInstalled,
            supportsConnect = supportsConnect,
            supportsDeposit = supportsDeposit,
            supportsFetch = supportsFetch,
        )
    }

    private fun resolveActivityIntent(pm: PackageManager, intent: Intent): Boolean {
        return try {
            val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.resolveActivity(intent, PackageManager.ResolveInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.resolveActivity(intent, 0)
            }
            resolved != null
        } catch (_: Exception) {
            false
        }
    }

    fun normalizeSha256(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val normalized = raw.trim().replace(":", "").lowercase(Locale.ROOT)
        return normalized.takeIf { SHA256_HEX_REGEX.matches(it) }
    }

    fun isValidSha256Hex(raw: String?): Boolean = normalizeSha256(raw) != null

    fun constantTimeEquals(a: String, b: String): Boolean {
        return MessageDigest.isEqual(
            a.toByteArray(Charsets.UTF_8),
            b.toByteArray(Charsets.UTF_8),
        )
    }

    /**
     * Case-insensitive constant-time comparison of two SHA-256 hex digests.
     * Returns false if either digest is null, blank, or not a valid 64-char hex string.
     */
    fun sha256EqualsConstantTime(a: String?, b: String?): Boolean {
        val normA = normalizeSha256(a) ?: return false
        val normB = normalizeSha256(b) ?: return false
        return constantTimeEquals(normA, normB)
    }

    /**
     * Evaluates whether the local state matches the remote backup metadata returned by
     * ACTION_CONNECT or ACTION_FETCH(EXTRA_LIST_ONLY = true) without downloading the archive.
     */
    fun evaluateRemoteBackupSync(
        localSha256Hex: String?,
        remote: CloudedRemoteBackupInfo,
    ): CloudedSyncStatus {
        if (!remote.hasBackup) {
            return CloudedSyncStatus.NO_BACKUP
        }
        val remoteSha = normalizeSha256(remote.sha256Hex)
            ?: return CloudedSyncStatus.MISSING_REMOTE_SHA256
        val localSha = normalizeSha256(localSha256Hex)
            ?: return CloudedSyncStatus.NO_LOCAL_BASELINE
        return if (constantTimeEquals(localSha, remoteSha)) {
            CloudedSyncStatus.UP_TO_DATE
        } else {
            CloudedSyncStatus.OUTDATED
        }
    }

    fun evaluateRemoteBackupSync(
        context: Context,
        remote: CloudedRemoteBackupInfo,
    ): CloudedSyncStatus {
        return evaluateRemoteBackupSync(
            localSha256Hex = getLastSyncedSha256(context),
            remote = remote,
        )
    }

    fun getInstalledCloudedCertSha256s(context: Context): List<String> {
        val pm = context.packageManager
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val flags = PackageManager.GET_SIGNING_CERTIFICATES.toLong()
                val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageInfo(CLOUDED_PACKAGE, PackageManager.PackageInfoFlags.of(flags))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(CLOUDED_PACKAGE, PackageManager.GET_SIGNING_CERTIFICATES)
                }
                val signingInfo = info.signingInfo ?: return emptyList()
                val signers = if (signingInfo.hasMultipleSigners()) {
                    signingInfo.apkContentsSigners
                } else {
                    signingInfo.signingCertificateHistory
                } ?: emptyArray()
                signers.map { sha256Hex(it.toByteArray()) }
            } else {
                @Suppress("DEPRECATION")
                val info = pm.getPackageInfo(CLOUDED_PACKAGE, PackageManager.GET_SIGNATURES)
                @Suppress("DEPRECATION")
                val signatures = info.signatures ?: emptyArray()
                signatures.map { sha256Hex(it.toByteArray()) }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun isInstalledCertMatching(context: Context, expectedCertSha256: String): Boolean {
        val expected = normalizeSha256(expectedCertSha256) ?: return false
        val activeCerts = getInstalledCloudedCertSha256s(context)
        if (activeCerts.isEmpty()) return false
        return activeCerts.any { constantTimeEquals(it, expected) }
    }

    private fun verifyAndPinReturnedCert(
        context: Context,
        reportedCertRaw: String?,
        reportedPackage: String?,
    ): Pair<String?, String?> {
        if (!reportedPackage.isNullOrBlank() && reportedPackage != CLOUDED_PACKAGE) {
            return null to ERR_CALLER_UNVERIFIED
        }
        val reportedCert = normalizeSha256(reportedCertRaw)
            ?: return null to ERR_SIGNATURE_MISMATCH
        if (!isInstalledCertMatching(context, reportedCert)) {
            return null to ERR_SIGNATURE_MISMATCH
        }
        val pinned = getPinnedCertSha256(context)
        if (pinned != null && !constantTimeEquals(pinned, reportedCert)) {
            return null to ERR_SIGNATURE_MISMATCH
        }
        if (pinned == null) {
            pinCertSha256(context, reportedCert)
        }
        return reportedCert to null
    }

    // ---- Intent builders (strictly v3, never FLAG_ACTIVITY_NEW_TASK) ----

    fun buildConnectIntent(appName: String): Intent {
        return Intent(ACTION_CONNECT).apply {
            setPackage(CLOUDED_PACKAGE)
            putExtra(EXTRA_PROTOCOL_VERSION, PROTOCOL_VERSION)
            putExtra(EXTRA_APP_NAME, appName)
        }
    }

    fun buildDepositIntent(
        context: Context,
        artifact: BackupArtifact,
        appName: String,
    ): Intent {
        val uri = getBackupUri(context, artifact.file)
        return Intent(ACTION_DEPOSIT).apply {
            setPackage(CLOUDED_PACKAGE)
            putExtra(EXTRA_PROTOCOL_VERSION, PROTOCOL_VERSION)
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(EXTRA_APP_NAME, appName)
            putExtra(EXTRA_EXTENSION, BACKUP_EXTENSION)
            putExtra(EXTRA_SYSTEM, SYSTEM_ID)
            putExtra(EXTRA_SHA256, artifact.sha256Hex)
            clipData = ClipData.newRawUri(artifact.file.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun buildFetchIntent(
        targetFilename: String? = null,
        listOnly: Boolean = false,
        includeBackupList: Boolean = false,
    ): Intent {
        return Intent(ACTION_FETCH).apply {
            setPackage(CLOUDED_PACKAGE)
            putExtra(EXTRA_PROTOCOL_VERSION, PROTOCOL_VERSION)
            if (!targetFilename.isNullOrBlank()) {
                putExtra(EXTRA_TARGET_FILENAME, targetFilename)
            }
            if (listOnly) {
                putExtra(EXTRA_LIST_ONLY, true)
            }
            if (includeBackupList) {
                putExtra(EXTRA_INCLUDE_BACKUP_LIST, true)
            }
        }
    }

    fun buildBackgroundDepositIntent(
        context: Context,
        artifact: BackupArtifact,
        requestToken: String,
        appName: String,
    ): Intent {
        val uri = getBackupUri(context, artifact.file)
        context.grantUriPermission(
            CLOUDED_PACKAGE,
            uri,
            Intent.FLAG_GRANT_READ_URI_PERMISSION,
        )
        val callerProof = PendingIntent.getBroadcast(
            context.applicationContext,
            0,
            Intent(),
            PendingIntent.FLAG_IMMUTABLE,
        )
        return Intent(ACTION_BACKGROUND_DEPOSIT).apply {
            setPackage(CLOUDED_PACKAGE)
            putExtra(EXTRA_PROTOCOL_VERSION, PROTOCOL_VERSION)
            putExtra(EXTRA_CALLER_PROOF, callerProof)
            putExtra(EXTRA_REQUEST_TOKEN, requestToken)
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(EXTRA_SHA256, artifact.sha256Hex)
            putExtra(EXTRA_APP_NAME, appName)
            putExtra(EXTRA_EXTENSION, BACKUP_EXTENSION)
            putExtra(EXTRA_SYSTEM, SYSTEM_ID)
            clipData = ClipData.newRawUri(artifact.file.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    // ---- Incoming request validation (ACTION_REQUEST_BACKUP) ----

    fun validateBackupRequest(
        context: Context,
        intent: Intent?,
        sentFromPackage: String?,
    ): CloudedRequestValidation {
        if (intent == null || intent.action != ACTION_REQUEST_BACKUP) {
            return CloudedRequestValidation.Rejected(ERR_UNSUPPORTED_ACTION)
        }
        val protocolVersion = intent.getIntExtra(EXTRA_PROTOCOL_VERSION, -1)
        if (protocolVersion != PROTOCOL_VERSION) {
            return CloudedRequestValidation.Rejected(ERR_PROTOCOL_MISMATCH)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
            sentFromPackage != null &&
            sentFromPackage != CLOUDED_PACKAGE
        ) {
            return CloudedRequestValidation.Rejected(ERR_CALLER_UNVERIFIED)
        }
        val proof = IntentCompat.getParcelableExtra(
            intent,
            EXTRA_CLOUDED_PROOF,
            PendingIntent::class.java,
        )
        if (proof == null || proof.creatorPackage != CLOUDED_PACKAGE) {
            return CloudedRequestValidation.Rejected(ERR_CALLER_UNVERIFIED)
        }
        val pinnedCert = getPinnedCertSha256(context)
            ?: return CloudedRequestValidation.Rejected(ERR_ACCESS_DENIED)
        if (!isInstalledCertMatching(context, pinnedCert)) {
            return CloudedRequestValidation.Rejected(ERR_SIGNATURE_MISMATCH)
        }
        val expiresAtMillis = intent.getLongExtra(EXTRA_EXPIRES_AT_MILLIS, 0L)
        if (expiresAtMillis <= System.currentTimeMillis()) {
            return CloudedRequestValidation.Rejected(ERR_ACCESS_DENIED)
        }
        val requestToken = intent.getStringExtra(EXTRA_REQUEST_TOKEN)?.takeIf { it.isNotBlank() }
            ?: return CloudedRequestValidation.Rejected(ERR_CALLER_UNVERIFIED)
        val reason = intent.getStringExtra(EXTRA_REASON)?.takeIf { it.isNotBlank() }

        return CloudedRequestValidation.Valid(
            requestToken = requestToken,
            expiresAtMillis = expiresAtMillis,
            reason = reason,
        )
    }

    // ---- ActivityResult parsers ----

    private fun extractRemoteBackupInfo(
        data: Intent,
        defaultHasBackup: Boolean,
    ): CloudedRemoteBackupInfo {
        val backupList = data.getStringArrayListExtra(EXTRA_BACKUP_LIST)?.toList().orEmpty()
        val backupCount = data.getIntExtra(EXTRA_BACKUP_COUNT, backupList.size)
        val hasBackup = data.getBooleanExtra(EXTRA_HAS_BACKUP, defaultHasBackup)
        return CloudedRemoteBackupInfo(
            hasBackup = hasBackup,
            filename = data.getStringExtra(EXTRA_FILENAME)?.takeIf { it.isNotBlank() },
            sha256Hex = normalizeSha256(data.getStringExtra(EXTRA_SHA256)),
            sizeBytes = data.getLongExtra(EXTRA_SIZE_BYTES, 0L),
            timestampSeconds = data.getLongExtra(EXTRA_TIMESTAMP_SECONDS, 0L),
            backupCount = backupCount,
            backupList = backupList,
        )
    }

    fun parseConnectResult(
        context: Context,
        resultCode: Int,
        data: Intent?,
    ): CloudedConnectResult {
        if (resultCode != Activity.RESULT_OK) {
            return CloudedConnectResult.Error(
                errorCode = data?.getStringExtra(EXTRA_ERROR_CODE),
                errorMessage = data?.getStringExtra(EXTRA_ERROR),
            )
        }
        if (data?.getIntExtra(EXTRA_PROTOCOL_VERSION, -1) != PROTOCOL_VERSION) {
            return CloudedConnectResult.Error(ERR_PROTOCOL_MISMATCH, null)
        }
        val isConnected = data.getBooleanExtra(EXTRA_CONNECTED, false)
        if (!isConnected) {
            return CloudedConnectResult.Error(ERR_ACCESS_DENIED, null)
        }
        val (verifiedCert, errCode) = verifyAndPinReturnedCert(
            context = context,
            reportedCertRaw = data.getStringExtra(EXTRA_CLOUDED_CERT_SHA256),
            reportedPackage = data.getStringExtra(EXTRA_CLOUDED_PACKAGE),
        )
        if (verifiedCert == null) {
            return CloudedConnectResult.Error(errCode ?: ERR_SIGNATURE_MISMATCH, null)
        }
        val remoteInfo = extractRemoteBackupInfo(data = data, defaultHasBackup = false)
        return CloudedConnectResult.Connected(
            certSha256 = verifiedCert,
            remoteBackup = remoteInfo,
        )
    }

    fun parseDepositResult(
        context: Context,
        resultCode: Int,
        data: Intent?,
    ): CloudedDepositResult {
        if (resultCode != Activity.RESULT_OK) {
            return CloudedDepositResult.Error(
                errorCode = data?.getStringExtra(EXTRA_ERROR_CODE),
                errorMessage = data?.getStringExtra(EXTRA_ERROR),
            )
        }
        if (data?.getIntExtra(EXTRA_PROTOCOL_VERSION, -1) != PROTOCOL_VERSION) {
            return CloudedDepositResult.Error(ERR_PROTOCOL_MISMATCH, null)
        }
        val (verifiedCert, errCode) = verifyAndPinReturnedCert(
            context = context,
            reportedCertRaw = data.getStringExtra(EXTRA_CLOUDED_CERT_SHA256),
            reportedPackage = data.getStringExtra(EXTRA_CLOUDED_PACKAGE),
        )
        if (verifiedCert == null) {
            return CloudedDepositResult.Error(errCode ?: ERR_SIGNATURE_MISMATCH, null)
        }
        return CloudedDepositResult.Deposited(
            filename = data.getStringExtra(EXTRA_FILENAME)?.takeIf { it.isNotBlank() },
            sizeBytes = data.getLongExtra(EXTRA_SIZE_BYTES, 0L),
            timestampSeconds = data.getLongExtra(EXTRA_TIMESTAMP_SECONDS, 0L),
            certSha256 = verifiedCert,
            sha256Hex = normalizeSha256(data.getStringExtra(EXTRA_SHA256)),
        )
    }

    fun parseFetchResult(
        context: Context,
        resultCode: Int,
        data: Intent?,
        listOnly: Boolean,
    ): CloudedFetchResult {
        if (resultCode != Activity.RESULT_OK) {
            return CloudedFetchResult.Error(
                errorCode = data?.getStringExtra(EXTRA_ERROR_CODE),
                errorMessage = data?.getStringExtra(EXTRA_ERROR),
            )
        }
        if (data?.getIntExtra(EXTRA_PROTOCOL_VERSION, -1) != PROTOCOL_VERSION) {
            return CloudedFetchResult.Error(ERR_PROTOCOL_MISMATCH, null)
        }
        val (verifiedCert, errCode) = verifyAndPinReturnedCert(
            context = context,
            reportedCertRaw = data.getStringExtra(EXTRA_CLOUDED_CERT_SHA256),
            reportedPackage = data.getStringExtra(EXTRA_CLOUDED_PACKAGE),
        )
        if (verifiedCert == null) {
            return CloudedFetchResult.Error(errCode ?: ERR_SIGNATURE_MISMATCH, null)
        }

        val remoteInfo = extractRemoteBackupInfo(
            data = data,
            defaultHasBackup = if (listOnly) false else data.data != null,
        )

        if (listOnly) {
            return CloudedFetchResult.BackupList(
                certSha256 = verifiedCert,
                backupCount = remoteInfo.backupCount,
                backups = remoteInfo.backupList,
                remoteBackup = remoteInfo,
            )
        }

        if (!remoteInfo.hasBackup) {
            return CloudedFetchResult.NoBackupYet(
                certSha256 = verifiedCert,
                backupCount = remoteInfo.backupCount,
                backupList = remoteInfo.backupList,
            )
        }

        val uri = data.data
            ?: return CloudedFetchResult.Error(ERR_INVALID_URI, null)

        return CloudedFetchResult.BackupAvailable(
            uri = uri,
            sha256Hex = remoteInfo.sha256Hex,
            filename = remoteInfo.filename,
            sizeBytes = remoteInfo.sizeBytes,
            timestampSeconds = remoteInfo.timestampSeconds,
            certSha256 = verifiedCert,
            backupList = remoteInfo.backupList,
        )
    }

    // ---- FileProvider, archive creation & SHA-256 integrity ----

    fun getBackupsDir(context: Context): File {
        return File(context.cacheDir, BACKUPS_DIR_NAME).apply {
            if (!exists()) {
                mkdirs()
            }
        }
    }

    fun getBackupUri(context: Context, backupFile: File): Uri {
        return FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            backupFile,
        )
    }

    fun computeSha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).buffered().use { input ->
            val buffer = ByteArray(8 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read == -1) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().toHexLower()
    }

    private fun sha256Hex(bytes: ByteArray): String {
        return MessageDigest.getInstance("SHA-256").digest(bytes).toHexLower()
    }

    private fun ByteArray.toHexLower(): String {
        val hexChars = "0123456789abcdef"
        val out = CharArray(size * 2)
        for (i in indices) {
            val v = this[i].toInt() and 0xFF
            out[i * 2] = hexChars[v ushr 4]
            out[i * 2 + 1] = hexChars[v and 0x0F]
        }
        return String(out)
    }

    fun createBackupZipFile(
        context: Context,
        jsonContent: String,
        timestampMillis: Long = System.currentTimeMillis(),
    ): BackupArtifact {
        cleanupStaleBackups(context)
        val backupsDir = getBackupsDir(context)
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(timestampMillis))
        val archiveFile = File(backupsDir, "mes_idee_$stamp.$BACKUP_EXTENSION")
        val jsonBytes = jsonContent.toByteArray(Charsets.UTF_8)

        ZipOutputStream(FileOutputStream(archiveFile).buffered()).use { zipOut ->
            val entry = ZipEntry(ZIP_JSON_ENTRY_NAME).apply {
                time = timestampMillis
            }
            zipOut.putNextEntry(entry)
            zipOut.write(jsonBytes)
            zipOut.closeEntry()
        }
        val sha256 = computeSha256Hex(archiveFile)
        return BackupArtifact(
            file = archiveFile,
            sha256Hex = sha256,
            sizeBytes = archiveFile.length(),
        )
    }

    suspend fun createCurrentBackupArtifact(context: Context): BackupArtifact {
        val appContext = context.applicationContext
        val prefsRepository = UserPreferencesRepository(appContext)
        val prefs = prefsRepository.preferences.firstOrNull()
        val dao = AppDatabase.getInstance(appContext).notesDao()
        val projects = dao.getAllProjectsSnapshot()
        val notes = dao.getAllNotesSnapshot()
        val jsonContent = JsonBackupSerializer.toJsonString(
            pseudo = prefs?.pseudo.orEmpty(),
            appVersion = BuildConfig.VERSION_NAME,
            projects = projects,
            notes = notes,
        )
        return createBackupZipFile(appContext, jsonContent)
    }

    fun copyUriAndVerifyIntegrity(
        context: Context,
        sourceUri: Uri,
        expectedSha256: String?,
    ): File {
        val tempFile = File(getBackupsDir(context), "restore_${System.currentTimeMillis()}.tmp")
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            var totalBytes = 0L
            context.contentResolver.openInputStream(sourceUri)?.use { rawIn ->
                FileOutputStream(tempFile).buffered().use { out ->
                    val buffer = ByteArray(8 * 1024)
                    while (true) {
                        val read = rawIn.read(buffer)
                        if (read == -1) break
                        totalBytes += read
                        if (totalBytes > MAX_ARCHIVE_BYTES) {
                            throw SecurityException(ERR_SIZE_LIMIT_EXCEEDED)
                        }
                        digest.update(buffer, 0, read)
                        out.write(buffer, 0, read)
                    }
                }
            } ?: throw IllegalStateException(ERR_INVALID_URI)

            val actualSha256 = digest.digest().toHexLower()
            val normalizedExpected = normalizeSha256(expectedSha256)
                ?: throw SecurityException(ERR_INTEGRITY_FAILED)
            if (!constantTimeEquals(actualSha256, normalizedExpected)) {
                throw SecurityException(ERR_INTEGRITY_FAILED)
            }
            return tempFile
        } catch (e: Exception) {
            cleanupTempFile(context, tempFile)
            throw e
        }
    }

    fun readBackupJsonFromFile(file: File): String {
        FileInputStream(file).use { input ->
            return readBackupJsonFromStream(input)
        }
    }

    private fun readBackupJsonFromStream(inputStream: InputStream): String {
        val buffered = BufferedInputStream(inputStream)
        buffered.mark(4)
        val header = ByteArray(4)
        val readCount = buffered.read(header)
        buffered.reset()

        val isZipHeader = readCount >= 4 &&
            header[0] == 0x50.toByte() &&
            header[1] == 0x4B.toByte() &&
            (header[2] == 0x03.toByte() || header[2] == 0x05.toByte() || header[2] == 0x07.toByte())

        return if (isZipHeader) {
            extractJsonFromZip(buffered)
        } else {
            readBoundedUtf8(buffered)
        }
    }

    private fun extractJsonFromZip(inputStream: InputStream): String {
        var fallbackJson: String? = null
        ZipInputStream(inputStream).use { zipIn ->
            var entry = zipIn.nextEntry
            while (entry != null) {
                val entryName = entry.name
                if (!entry.isDirectory && isSafeEntryName(entryName)) {
                    if (entryName.lowercase(Locale.ROOT).endsWith(".json")) {
                        val content = readBoundedUtf8(zipIn)
                        if (entryName.substringAfterLast('/') == ZIP_JSON_ENTRY_NAME) {
                            return content
                        }
                        if (fallbackJson == null) {
                            fallbackJson = content
                        }
                    }
                }
                zipIn.closeEntry()
                entry = zipIn.nextEntry
            }
        }
        return fallbackJson
            ?: throw IllegalArgumentException("Aucun fichier JSON trouvé dans l'archive ZIP")
    }

    private fun isSafeEntryName(name: String): Boolean {
        if (name.isBlank()) return false
        if (name.startsWith("/") || name.startsWith("\\")) return false
        if (name.contains("..") || name.contains('\\')) return false
        return true
    }

    private fun readBoundedUtf8(inputStream: InputStream): String {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        var total = 0
        while (true) {
            val read = inputStream.read(buffer)
            if (read == -1) break
            total += read
            if (total > MAX_EXTRACTED_JSON_BYTES) {
                throw IllegalArgumentException(ERR_SIZE_LIMIT_EXCEEDED)
            }
            out.write(buffer, 0, read)
        }
        return out.toString(Charsets.UTF_8.name())
    }

    fun cleanupTempFile(context: Context, file: File?) {
        if (file == null) return
        try {
            val cacheBackups = File(context.cacheDir, BACKUPS_DIR_NAME).canonicalFile
            val filesBackups = File(context.filesDir, BACKUPS_DIR_NAME).canonicalFile
            val target = file.canonicalFile
            val insideAllowed = target.path.startsWith(cacheBackups.path + File.separator) ||
                target.path.startsWith(filesBackups.path + File.separator)
            if (insideAllowed && target.exists() && target.isFile) {
                target.delete()
            }
        } catch (_: Exception) {
            // Best-effort cleanup
        }
    }

    fun cleanupStaleBackups(context: Context, maxAgeMillis: Long = STALE_BACKUP_AGE_MS) {
        val cutoff = System.currentTimeMillis() - maxAgeMillis
        listOf(
            File(context.cacheDir, BACKUPS_DIR_NAME),
            File(context.filesDir, BACKUPS_DIR_NAME),
        ).forEach { dir ->
            if (!dir.exists() || !dir.isDirectory) return@forEach
            dir.listFiles()?.forEach { child ->
                if (child.isFile && child.lastModified() < cutoff) {
                    try {
                        child.delete()
                    } catch (_: Exception) {
                        // Best-effort cleanup
                    }
                }
            }
        }
    }

    fun formatErrorMessage(
        context: Context,
        errorCode: String?,
        errorMessage: String?,
    ): String {
        val label = when (errorCode) {
            ERR_PROTOCOL_MISMATCH -> context.getString(R.string.clouded_err_protocol_mismatch)
            ERR_CALLER_UNVERIFIED -> context.getString(R.string.clouded_err_caller_unverified)
            ERR_UNSUPPORTED_ACTION -> context.getString(R.string.clouded_err_unsupported_action)
            ERR_ACCESS_DENIED -> context.getString(R.string.clouded_err_access_denied)
            ERR_SIGNATURE_MISMATCH -> context.getString(R.string.clouded_err_signature_mismatch)
            ERR_INVALID_URI -> context.getString(R.string.clouded_err_invalid_uri)
            ERR_INTEGRITY_FAILED -> context.getString(R.string.clouded_err_integrity_failed)
            ERR_BACKUP_NOT_FOUND -> context.getString(R.string.clouded_err_backup_not_found)
            ERR_STORAGE_UNAVAILABLE -> context.getString(R.string.clouded_err_storage_unavailable)
            ERR_SIZE_LIMIT_EXCEEDED -> context.getString(R.string.clouded_err_size_limit)
            ERR_INTERNAL_ERROR -> context.getString(R.string.clouded_err_internal)
            else -> null
        }
        return when {
            !label.isNullOrBlank() && !errorMessage.isNullOrBlank() -> "$label ($errorMessage)"
            !label.isNullOrBlank() -> label
            !errorMessage.isNullOrBlank() -> errorMessage
            else -> context.getString(R.string.clouded_err_cancelled)
        }
    }

    fun openReleasesPage(context: Context): Boolean {
        return try {
            val viewIntent = Intent(Intent.ACTION_VIEW, Uri.parse(CLOUDED_RELEASES_URL))
            context.startActivity(viewIntent)
            true
        } catch (_: Exception) {
            false
        }
    }
}
