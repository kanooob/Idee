package com.example.backup

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import com.example.BuildConfig
import com.example.data.AppDatabase
import com.example.data.JsonBackupSerializer
import com.example.data.UserPreferencesRepository
import kotlinx.coroutines.flow.firstOrNull
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class CloudedAvailability(
    val isInstalled: Boolean,
    val supportsDeposit: Boolean,
    val supportsFetch: Boolean,
    val supportsRegister: Boolean,
) {
    val isReady: Boolean get() = isInstalled && (supportsDeposit || supportsFetch || supportsRegister)
}

sealed interface CloudedDepositResult {
    data class Deposited(val filename: String?) : CloudedDepositResult
    data class PendingValidation(
        val filename: String?,
        val message: String?,
    ) : CloudedDepositResult
    data class Cancelled(val errorMessage: String?) : CloudedDepositResult
}

sealed interface CloudedRegisterResult {
    data class Registered(val isRegistered: Boolean) : CloudedRegisterResult
    data class Cancelled(val errorMessage: String?) : CloudedRegisterResult
}

object CloudedBackupManager {
    const val CLOUDED_PACKAGE = "fr.galaxie.clouded"

    const val ACTION_DEPOSIT_BACKUP = "com.backupvault.action.DEPOSIT_BACKUP"
    const val ACTION_FETCH_BACKUP = "com.backupvault.action.FETCH_BACKUP"
    const val ACTION_REGISTER_APP = "com.backupvault.action.REGISTER_APP"
    const val ACTION_REQUEST_BACKUP = "com.backupvault.action.REQUEST_BACKUP"

    const val EXTRA_APP_NAME = "EXTRA_APP_NAME"
    const val EXTRA_EXTENSION = "EXTRA_EXTENSION"
    const val EXTRA_SYSTEM = "EXTRA_SYSTEM"
    const val EXTRA_FILENAME = "EXTRA_FILENAME"
    const val EXTRA_LIST_ONLY = "EXTRA_LIST_ONLY"
    const val EXTRA_TARGET_FILENAME = "EXTRA_TARGET_FILENAME"
    const val EXTRA_BACKUP_LIST = "EXTRA_BACKUP_LIST"
    const val EXTRA_REGISTERED = "EXTRA_REGISTERED"
    const val EXTRA_ERROR = "EXTRA_ERROR"
    const val EXTRA_REQUEST_TOKEN = "EXTRA_REQUEST_TOKEN"
    const val EXTRA_CLOUDED_PACKAGE = "EXTRA_CLOUDED_PACKAGE"

    private const val EXTRA_STATUS = "EXTRA_STATUS"
    private const val EXTRA_PENDING = "EXTRA_PENDING"
    private const val EXTRA_MESSAGE = "EXTRA_MESSAGE"

    const val BACKUP_EXTENSION = "zip"
    const val SYSTEM_ID = "android"

    private const val BACKUPS_DIR_NAME = "backups"
    private const val ZIP_JSON_ENTRY_NAME = "mes_idee_backup.json"
    private const val MAX_EXTRACTED_JSON_BYTES = 50 * 1024 * 1024
    private const val STALE_BACKUP_AGE_MS = 60 * 60 * 1000L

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
        } catch (_: PackageManager.NameNotFoundException) {
            false
        } catch (_: Exception) {
            false
        }

        val depositIntent = Intent(ACTION_DEPOSIT_BACKUP).setPackage(CLOUDED_PACKAGE)
        val fetchIntent = Intent(ACTION_FETCH_BACKUP).setPackage(CLOUDED_PACKAGE)
        val registerIntent = Intent(ACTION_REGISTER_APP).setPackage(CLOUDED_PACKAGE)

        val supportsDeposit = isInstalled && resolveIntent(pm, depositIntent)
        val supportsFetch = isInstalled && resolveIntent(pm, fetchIntent)
        val supportsRegister = isInstalled && resolveIntent(pm, registerIntent)

        return CloudedAvailability(
            isInstalled = isInstalled,
            supportsDeposit = supportsDeposit,
            supportsFetch = supportsFetch,
            supportsRegister = supportsRegister,
        )
    }

    private fun resolveIntent(pm: PackageManager, intent: Intent): Boolean {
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

    fun getBackupsDir(context: Context, useFilesDir: Boolean = false): File {
        val baseDir = if (useFilesDir) context.filesDir else context.cacheDir
        return File(baseDir, BACKUPS_DIR_NAME).apply {
            if (!exists()) {
                mkdirs()
            }
        }
    }

    fun createZipBackupFile(
        context: Context,
        jsonContent: String,
        timestampMillis: Long = System.currentTimeMillis(),
    ): File {
        cleanupStaleBackups(context)
        val backupsDir = getBackupsDir(context, useFilesDir = false)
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
        return archiveFile
    }

    suspend fun createCurrentBackupSnapshotFile(context: Context): File {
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
        return createZipBackupFile(appContext, jsonContent)
    }

    fun getBackupUri(context: Context, backupFile: File): Uri {
        return FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            backupFile,
        )
    }

    fun buildRegisterIntent(appName: String): Intent {
        return Intent(ACTION_REGISTER_APP).apply {
            setPackage(CLOUDED_PACKAGE)
            putExtra(EXTRA_APP_NAME, appName)
        }
    }

    fun buildDepositIntent(
        context: Context,
        backupFile: File,
        appName: String,
    ): Intent {
        val uri = getBackupUri(context, backupFile)
        return Intent(ACTION_DEPOSIT_BACKUP).apply {
            setPackage(CLOUDED_PACKAGE)
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(EXTRA_APP_NAME, appName)
            putExtra(EXTRA_EXTENSION, BACKUP_EXTENSION)
            putExtra(EXTRA_SYSTEM, SYSTEM_ID)
            clipData = ClipData.newRawUri(backupFile.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun buildBroadcastDepositIntent(
        context: Context,
        backupFile: File,
        cloudedPackage: String,
        requestToken: String,
        appName: String,
    ): Intent {
        val uri = getBackupUri(context, backupFile)
        context.grantUriPermission(
            cloudedPackage,
            uri,
            Intent.FLAG_GRANT_READ_URI_PERMISSION,
        )
        return Intent(ACTION_DEPOSIT_BACKUP).apply {
            setPackage(cloudedPackage)
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(EXTRA_REQUEST_TOKEN, requestToken)
            putExtra(EXTRA_APP_NAME, appName)
            putExtra(EXTRA_EXTENSION, BACKUP_EXTENSION)
            putExtra(EXTRA_SYSTEM, SYSTEM_ID)
            clipData = ClipData.newRawUri(backupFile.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun buildFetchIntent(
        listOnly: Boolean = false,
        targetFilename: String? = null,
    ): Intent {
        return Intent(ACTION_FETCH_BACKUP).apply {
            setPackage(CLOUDED_PACKAGE)
            putExtra(EXTRA_SYSTEM, SYSTEM_ID)
            if (listOnly) {
                putExtra(EXTRA_LIST_ONLY, true)
            }
            if (!targetFilename.isNullOrBlank()) {
                putExtra(EXTRA_TARGET_FILENAME, targetFilename)
            }
        }
    }

    fun parseRegisterResult(resultCode: Int, data: Intent?): CloudedRegisterResult {
        return if (resultCode == Activity.RESULT_OK) {
            val registered = data?.getBooleanExtra(EXTRA_REGISTERED, true) ?: true
            CloudedRegisterResult.Registered(isRegistered = registered)
        } else {
            val error = data?.getStringExtra(EXTRA_ERROR)?.takeIf { it.isNotBlank() }
                ?: data?.getStringExtra(EXTRA_MESSAGE)?.takeIf { it.isNotBlank() }
            CloudedRegisterResult.Cancelled(errorMessage = error)
        }
    }

    fun parseDepositResult(resultCode: Int, data: Intent?): CloudedDepositResult {
        val filename = data?.getStringExtra(EXTRA_FILENAME)?.takeIf { it.isNotBlank() }
        val error = data?.getStringExtra(EXTRA_ERROR)?.takeIf { it.isNotBlank() }
        val status = data?.getStringExtra(EXTRA_STATUS)?.trim().orEmpty()
        val message = data?.getStringExtra(EXTRA_MESSAGE)?.takeIf { it.isNotBlank() }
        val isPendingFlag = data?.getBooleanExtra(EXTRA_PENDING, false) == true
        val combinedText = listOfNotNull(status.takeIf { it.isNotBlank() }, message, error)
            .joinToString(" ")
        val looksPending = isPendingFlag ||
            combinedText.contains("pending", ignoreCase = true) ||
            combinedText.contains("wait", ignoreCase = true) ||
            combinedText.contains("attente", ignoreCase = true) ||
            combinedText.contains("quarantine", ignoreCase = true) ||
            combinedText.contains("strict", ignoreCase = true)

        return when (resultCode) {
            Activity.RESULT_OK -> {
                if (looksPending) {
                    CloudedDepositResult.PendingValidation(
                        filename = filename,
                        message = message ?: error,
                    )
                } else {
                    CloudedDepositResult.Deposited(filename = filename)
                }
            }
            else -> {
                if (looksPending) {
                    CloudedDepositResult.PendingValidation(
                        filename = filename,
                        message = message ?: error,
                    )
                } else {
                    CloudedDepositResult.Cancelled(errorMessage = error ?: message)
                }
            }
        }
    }

    fun readBackupJsonFromStream(inputStream: InputStream): String {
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
                    val lower = entryName.lowercase(Locale.ROOT)
                    if (lower.endsWith(".json")) {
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
        if (name.contains("..")) return false
        if (name.contains('\\')) return false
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
                throw IllegalArgumentException("Archive de sauvegarde trop volumineuse")
            }
            out.write(buffer, 0, read)
        }
        return out.toString(Charsets.UTF_8.name())
    }

    fun cleanupBackupFile(context: Context, file: File?) {
        if (file == null) return
        try {
            val cacheBackups = File(context.cacheDir, BACKUPS_DIR_NAME).canonicalFile
            val filesBackups = File(context.filesDir, BACKUPS_DIR_NAME).canonicalFile
            val target = file.canonicalFile
            val isInsideAllowedDir = target.path.startsWith(cacheBackups.path + File.separator) ||
                target.path.startsWith(filesBackups.path + File.separator)
            if (isInsideAllowedDir && target.exists() && target.isFile) {
                target.delete()
            }
        } catch (_: Exception) {
            // Best-effort cleanup only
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
}
