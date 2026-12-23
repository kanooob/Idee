package com.example

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.example.clouded.CloudedRemoteBackupInfo
import com.example.clouded.CloudedRequestValidation
import com.example.clouded.CloudedSyncStatus
import com.example.clouded.CloudedVaultClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CloudedVaultClientTest {

    private val sampleHashA = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
    private val sampleHashAUpper = sampleHashA.uppercase()
    private val sampleHashB = "fedcba9876543210fedcba9876543210fedcba9876543210fedcba9876543210"

    @Test
    fun `sha256EqualsConstantTime compares case insensitively and rejects invalid inputs`() {
        assertTrue(CloudedVaultClient.sha256EqualsConstantTime(sampleHashA, sampleHashAUpper))
        assertTrue(CloudedVaultClient.sha256EqualsConstantTime("  $sampleHashA  ", sampleHashA))
        assertFalse(CloudedVaultClient.sha256EqualsConstantTime(sampleHashA, sampleHashB))
        assertFalse(CloudedVaultClient.sha256EqualsConstantTime(null, sampleHashA))
        assertFalse(CloudedVaultClient.sha256EqualsConstantTime(sampleHashA, null))
        assertFalse(CloudedVaultClient.sha256EqualsConstantTime("invalid", "invalid"))
    }

    @Test
    fun `evaluateRemoteBackupSync covers all v3 lightweight check outcomes`() {
        assertEquals(
            CloudedSyncStatus.NO_BACKUP,
            CloudedVaultClient.evaluateRemoteBackupSync(
                localSha256Hex = sampleHashA,
                remote = CloudedRemoteBackupInfo(hasBackup = false),
            ),
        )
        assertEquals(
            CloudedSyncStatus.MISSING_REMOTE_SHA256,
            CloudedVaultClient.evaluateRemoteBackupSync(
                localSha256Hex = sampleHashA,
                remote = CloudedRemoteBackupInfo(hasBackup = true, sha256Hex = null),
            ),
        )
        assertEquals(
            CloudedSyncStatus.NO_LOCAL_BASELINE,
            CloudedVaultClient.evaluateRemoteBackupSync(
                localSha256Hex = null,
                remote = CloudedRemoteBackupInfo(hasBackup = true, sha256Hex = sampleHashA),
            ),
        )
        assertEquals(
            CloudedSyncStatus.UP_TO_DATE,
            CloudedVaultClient.evaluateRemoteBackupSync(
                localSha256Hex = sampleHashA,
                remote = CloudedRemoteBackupInfo(hasBackup = true, sha256Hex = sampleHashAUpper),
            ),
        )
        assertEquals(
            CloudedSyncStatus.OUTDATED,
            CloudedVaultClient.evaluateRemoteBackupSync(
                localSha256Hex = sampleHashA,
                remote = CloudedRemoteBackupInfo(hasBackup = true, sha256Hex = sampleHashB),
            ),
        )
        assertFalse(CloudedSyncStatus.UP_TO_DATE.needsFullFetch)
        assertFalse(CloudedSyncStatus.NO_BACKUP.needsFullFetch)
        assertTrue(CloudedSyncStatus.OUTDATED.needsFullFetch)
        assertTrue(CloudedSyncStatus.MISSING_REMOTE_SHA256.needsFullFetch)
        assertTrue(CloudedSyncStatus.NO_LOCAL_BASELINE.needsFullFetch)
    }

    @Test
    fun `recordLastSyncedBackup persists SHA-256 and clearPairing resets check status`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        CloudedVaultClient.pinCertSha256(context, sampleHashA)
        CloudedVaultClient.recordLastSyncedBackup(
            context = context,
            sha256Hex = sampleHashAUpper,
            filename = "mes_idee_20261223.zip",
            sizeBytes = 2048L,
            timestampSeconds = 1_700_000_000L,
        )

        assertEquals(sampleHashA, CloudedVaultClient.getLastSyncedSha256(context))
        assertEquals("mes_idee_20261223.zip", CloudedVaultClient.getLastSyncedFilename(context))
        assertEquals(CloudedSyncStatus.UP_TO_DATE, CloudedVaultClient.getLastCloudStatus(context))
        assertTrue(CloudedVaultClient.getLastSyncCheckAt(context) > 0L)

        CloudedVaultClient.clearPairing(context)
        assertNull(CloudedVaultClient.getPinnedCertSha256(context))
        assertEquals(CloudedSyncStatus.UNKNOWN, CloudedVaultClient.getLastCloudStatus(context))
        assertEquals(0L, CloudedVaultClient.getLastSyncCheckAt(context))
    }

    @Test
    fun `intent builders strictly use v3 protocol without FLAG_ACTIVITY_NEW_TASK`() {
        val connectIntent = CloudedVaultClient.buildConnectIntent("Mes Idée")
        assertEquals(CloudedVaultClient.ACTION_CONNECT, connectIntent.action)
        assertEquals(CloudedVaultClient.CLOUDED_PACKAGE, connectIntent.`package`)
        assertEquals(CloudedVaultClient.PROTOCOL_VERSION, connectIntent.getIntExtra(CloudedVaultClient.EXTRA_PROTOCOL_VERSION, -1))
        assertEquals(0, connectIntent.flags and Intent.FLAG_ACTIVITY_NEW_TASK)

        val listFetchIntent = CloudedVaultClient.buildFetchIntent(
            targetFilename = "mes_idee_latest.zip",
            listOnly = true,
            includeBackupList = true,
        )
        assertEquals(CloudedVaultClient.ACTION_FETCH, listFetchIntent.action)
        assertEquals(CloudedVaultClient.CLOUDED_PACKAGE, listFetchIntent.`package`)
        assertEquals(CloudedVaultClient.PROTOCOL_VERSION, listFetchIntent.getIntExtra(CloudedVaultClient.EXTRA_PROTOCOL_VERSION, -1))
        assertTrue(listFetchIntent.getBooleanExtra(CloudedVaultClient.EXTRA_LIST_ONLY, false))
        assertTrue(listFetchIntent.getBooleanExtra(CloudedVaultClient.EXTRA_INCLUDE_BACKUP_LIST, false))
        assertEquals("mes_idee_latest.zip", listFetchIntent.getStringExtra(CloudedVaultClient.EXTRA_TARGET_FILENAME))
        assertEquals(0, listFetchIntent.flags and Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    @Test
    fun `validateBackupRequest rejects mismatched protocol version and missing proof`() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        val badVersion = Intent(CloudedVaultClient.ACTION_REQUEST_BACKUP).apply {
            putExtra(CloudedVaultClient.EXTRA_PROTOCOL_VERSION, 2)
        }
        val versionResult = CloudedVaultClient.validateBackupRequest(context, badVersion, null)
        assertEquals(
            CloudedRequestValidation.Rejected(CloudedVaultClient.ERR_PROTOCOL_MISMATCH),
            versionResult,
        )

        val missingProof = Intent(CloudedVaultClient.ACTION_REQUEST_BACKUP).apply {
            putExtra(CloudedVaultClient.EXTRA_PROTOCOL_VERSION, 3)
        }
        val proofResult = CloudedVaultClient.validateBackupRequest(
            context,
            missingProof,
            CloudedVaultClient.CLOUDED_PACKAGE,
        )
        assertEquals(
            CloudedRequestValidation.Rejected(CloudedVaultClient.ERR_CALLER_UNVERIFIED),
            proofResult,
        )
    }
}
