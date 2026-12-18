package com.example.nostr

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.TimeUnit

data class NostrSyncResult(
    val success: Boolean,
    val relaySuccessCount: Int,
    val totalRelays: Int,
    val message: String,
)

data class NostrRestoreResult(
    val success: Boolean,
    val payloadJson: String?,
    val message: String,
)

class NostrSyncClient(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build(),
) {
    fun buildSignedBackupEventJson(
        plainBackupJson: String,
        privKey32: ByteArray,
        createdAtSec: Long = System.currentTimeMillis() / 1000L,
    ): JSONObject {
        val pubKey32 = NostrCrypto.derivePublicKeyXOnly(privKey32)
        val pubKeyHex = NostrCrypto.toHex(pubKey32)
        val kind = NOSTR_APP_DATA_KIND
        val tags = JSONArray().apply {
            put(JSONArray().apply {
                put("d")
                put(BACKUP_D_TAG)
            })
            put(JSONArray().apply {
                put("client")
                put("mes-idee")
            })
        }
        val encryptedContent = NostrCrypto.encryptBackupPayload(plainBackupJson, privKey32)

        val canonical = JSONArray().apply {
            put(0)
            put(pubKeyHex)
            put(createdAtSec)
            put(kind)
            put(tags)
            put(encryptedContent)
        }.toString()

        val idBytes = NostrCrypto.sha256(canonical.toByteArray(Charsets.UTF_8))
        val idHex = NostrCrypto.toHex(idBytes)
        val sigHex = NostrCrypto.toHex(NostrCrypto.signSchnorrBip340(idBytes, privKey32))

        return JSONObject().apply {
            put("id", idHex)
            put("pubkey", pubKeyHex)
            put("created_at", createdAtSec)
            put("kind", kind)
            put("tags", tags)
            put("content", encryptedContent)
            put("sig", sigHex)
        }
    }

    suspend fun publishBackup(
        plainBackupJson: String,
        privKey32: ByteArray,
        relays: List<String> = DEFAULT_RELAYS,
    ): NostrSyncResult = withContext(Dispatchers.IO) {
        val eventObj = buildSignedBackupEventJson(plainBackupJson, privKey32)
        val eventId = eventObj.getString("id")
        val frame = JSONArray().apply {
            put("EVENT")
            put(eventObj)
        }.toString()

        var okCount = 0
        for (relayUrl in relays) {
            val accepted = publishToSingleRelay(relayUrl, eventId, frame)
            if (accepted) okCount++
        }

        if (okCount > 0) {
            NostrSyncResult(
                success = true,
                relaySuccessCount = okCount,
                totalRelays = relays.size,
                message = "Sauvegarde chiffrée envoyée sur $okCount/${relays.size} relais Nostr",
            )
        } else {
            NostrSyncResult(
                success = false,
                relaySuccessCount = 0,
                totalRelays = relays.size,
                message = "Aucun relais Nostr n'a répondu (vérifiez la connexion Internet)",
            )
        }
    }

    suspend fun fetchLatestBackup(
        privKey32: ByteArray,
        relays: List<String> = DEFAULT_RELAYS,
    ): NostrRestoreResult = withContext(Dispatchers.IO) {
        val pubKeyHex = NostrCrypto.toHex(NostrCrypto.derivePublicKeyXOnly(privKey32))
        var newestTimestamp = -1L
        var newestCiphertext: String? = null

        for (relayUrl in relays) {
            val candidate = fetchFromSingleRelay(relayUrl, pubKeyHex)
            if (candidate != null && candidate.first > newestTimestamp) {
                newestTimestamp = candidate.first
                newestCiphertext = candidate.second
            }
        }

        val cipherText = newestCiphertext
        if (cipherText == null) {
            return@withContext NostrRestoreResult(
                success = false,
                payloadJson = null,
                message = "Aucune sauvegarde trouvée sur les relais Nostr pour cette clé",
            )
        }

        return@withContext try {
            val decrypted = NostrCrypto.decryptBackupPayload(cipherText, privKey32)
            NostrRestoreResult(
                success = true,
                payloadJson = decrypted,
                message = "Sauvegarde récupérée et déchiffrée depuis Nostr",
            )
        } catch (e: Exception) {
            NostrRestoreResult(
                success = false,
                payloadJson = null,
                message = "Impossible de déchiffrer la sauvegarde Nostr",
            )
        }
    }

    private suspend fun publishToSingleRelay(
        relayUrl: String,
        eventId: String,
        frame: String,
    ): Boolean {
        val result = CompletableDeferred<Boolean>()
        val request = Request.Builder().url(relayUrl).build()
        var ws: WebSocket? = null
        try {
            ws = client.newWebSocket(
                request,
                object : WebSocketListener() {
                    override fun onOpen(webSocket: WebSocket, response: Response) {
                        webSocket.send(frame)
                    }

                    override fun onMessage(webSocket: WebSocket, text: String) {
                        try {
                            val arr = JSONArray(text)
                            if (arr.optString(0) == "OK" && arr.optString(1) == eventId) {
                                result.complete(arr.optBoolean(2, false))
                            }
                        } catch (_: Exception) {
                        }
                    }

                    override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                        result.complete(false)
                    }

                    override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                        if (!result.isCompleted) result.complete(false)
                    }
                },
            )
            return withTimeoutOrNull(7_000L) { result.await() } ?: false
        } catch (_: Exception) {
            return false
        } finally {
            ws?.close(1000, "done")
        }
    }

    private suspend fun fetchFromSingleRelay(
        relayUrl: String,
        pubKeyHex: String,
    ): Pair<Long, String>? {
        val subId = UUID.randomUUID().toString().take(12)
        val filter = JSONObject().apply {
            put("kinds", JSONArray().apply { put(NOSTR_APP_DATA_KIND) })
            put("authors", JSONArray().apply { put(pubKeyHex) })
            put("#d", JSONArray().apply { put(BACKUP_D_TAG) })
            put("limit", 5)
        }
        val reqFrame = JSONArray().apply {
            put("REQ")
            put(subId)
            put(filter)
        }.toString()

        val done = CompletableDeferred<Pair<Long, String>?>()
        var bestTs = -1L
        var bestContent: String? = null

        val request = Request.Builder().url(relayUrl).build()
        var ws: WebSocket? = null
        try {
            ws = client.newWebSocket(
                request,
                object : WebSocketListener() {
                    override fun onOpen(webSocket: WebSocket, response: Response) {
                        webSocket.send(reqFrame)
                    }

                    override fun onMessage(webSocket: WebSocket, text: String) {
                        try {
                            val arr = JSONArray(text)
                            when (arr.optString(0)) {
                                "EVENT" -> {
                                    if (arr.optString(1) == subId) {
                                        val ev = arr.optJSONObject(2) ?: return
                                        val ts = ev.optLong("created_at", 0L)
                                        val content = ev.optString("content", "")
                                        if (content.isNotBlank() && ts > bestTs) {
                                            bestTs = ts
                                            bestContent = content
                                        }
                                    }
                                }
                                "EOSE" -> {
                                    if (arr.optString(1) == subId) {
                                        done.complete(bestContent?.let { bestTs to it })
                                    }
                                }
                            }
                        } catch (_: Exception) {
                        }
                    }

                    override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                        done.complete(bestContent?.let { bestTs to it })
                    }

                    override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                        if (!done.isCompleted) done.complete(bestContent?.let { bestTs to it })
                    }
                },
            )
            return withTimeoutOrNull(7_000L) { done.await() }
                ?: bestContent?.let { bestTs to it }
        } catch (_: Exception) {
            return null
        } finally {
            ws?.close(1000, "done")
        }
    }

    companion object {
        const val NOSTR_APP_DATA_KIND = 30078
        const val BACKUP_D_TAG = "fr.galaxie.idee.backup"
        val DEFAULT_RELAYS = listOf(
            "wss://relay.damus.io",
            "wss://nos.lol",
            "wss://relay.primal.net",
        )
    }
}
