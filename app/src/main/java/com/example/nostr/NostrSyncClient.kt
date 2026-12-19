package com.example.nostr

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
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
    val timestampSec: Long = 0L,
    val message: String,
)

data class RelayHealth(
    val url: String,
    val reachable: Boolean,
    val latencyMs: Long,
)

class NostrSyncClient(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .writeTimeout(6, TimeUnit.SECONDS)
        .pingInterval(15, TimeUnit.SECONDS)
        .build(),
) {
    /**
     * Strict NIP-01 JSON string escaper that never escapes forward slashes ('/'),
     * avoiding SHA-256 event ID mismatches on strict Nostr relays.
     */
    private fun escapeNip01String(value: String): String {
        val sb = StringBuilder(value.length + 2)
        sb.append('"')
        for (ch in value) {
            when (ch) {
                '\\' -> sb.append("\\\\")
                '"' -> sb.append("\\\"")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                else -> {
                    if (ch.code < 0x20) {
                        sb.append("\\u%04x".format(ch.code))
                    } else {
                        sb.append(ch)
                    }
                }
            }
        }
        sb.append('"')
        return sb.toString()
    }

    private fun buildCanonicalNip01Event(
        pubKeyHex: String,
        createdAtSec: Long,
        kind: Int,
        tags: JSONArray,
        content: String,
    ): String {
        val tagsJson = buildString {
            append('[')
            for (i in 0 until tags.length()) {
                if (i > 0) append(',')
                val tag = tags.getJSONArray(i)
                append('[')
                for (j in 0 until tag.length()) {
                    if (j > 0) append(',')
                    append(escapeNip01String(tag.getString(j)))
                }
                append(']')
            }
            append(']')
        }
        return "[0,${escapeNip01String(pubKeyHex)},$createdAtSec,$kind,$tagsJson,${escapeNip01String(content)}]"
    }

    fun buildSignedEventJson(
        kind: Int,
        tags: JSONArray,
        content: String,
        privKey32: ByteArray,
        createdAtSec: Long = System.currentTimeMillis() / 1000L,
    ): JSONObject {
        val pubKey32 = NostrCrypto.derivePublicKeyXOnly(privKey32)
        val pubKeyHex = NostrCrypto.toHex(pubKey32)
        val canonical = buildCanonicalNip01Event(pubKeyHex, createdAtSec, kind, tags, content)
        val idBytes = NostrCrypto.sha256(canonical.toByteArray(Charsets.UTF_8))
        val idHex = NostrCrypto.toHex(idBytes)
        val sigHex = NostrCrypto.toHex(NostrCrypto.signSchnorrBip340(idBytes, privKey32))

        return JSONObject().apply {
            put("id", idHex)
            put("pubkey", pubKeyHex)
            put("created_at", createdAtSec)
            put("kind", kind)
            put("tags", tags)
            put("content", content)
            put("sig", sigHex)
        }
    }

    fun buildSignedBackupEventJson(
        plainBackupJson: String,
        privKey32: ByteArray,
        createdAtSec: Long = System.currentTimeMillis() / 1000L,
    ): JSONObject {
        val tags = JSONArray().apply {
            put(JSONArray().apply {
                put("d")
                put(BACKUP_D_TAG)
            })
            put(JSONArray().apply {
                put("client")
                put("mes-idee")
            })
            put(JSONArray().apply {
                put("enc")
                put("aes-256-gcm-hkdf-v2")
            })
        }
        val encryptedContent = NostrCrypto.encryptBackupPayload(plainBackupJson, privKey32)
        return buildSignedEventJson(
            kind = NOSTR_APP_DATA_KIND,
            tags = tags,
            content = encryptedContent,
            privKey32 = privKey32,
            createdAtSec = createdAtSec,
        )
    }

    private fun buildNip42AuthFrame(
        relayUrl: String,
        challenge: String,
        privKey32: ByteArray,
    ): String {
        val tags = JSONArray().apply {
            put(JSONArray().apply {
                put("relay")
                put(relayUrl)
            })
            put(JSONArray().apply {
                put("challenge")
                put(challenge)
            })
        }
        val authEvent = buildSignedEventJson(
            kind = NIP42_AUTH_KIND,
            tags = tags,
            content = "",
            privKey32 = privKey32,
        )
        return JSONArray().apply {
            put("AUTH")
            put(authEvent)
        }.toString()
    }

    private fun verifyEventAuthenticity(ev: JSONObject, expectedPubKeyHex: String): Boolean {
        return try {
            val evPubKey = ev.optString("pubkey", "").lowercase()
            if (evPubKey != expectedPubKeyHex.lowercase()) return false
            val evId = ev.optString("id", "").lowercase()
            val evSig = ev.optString("sig", "").lowercase()
            val kind = ev.optInt("kind", -1)
            if (kind != NOSTR_APP_DATA_KIND) return false
            val createdAt = ev.optLong("created_at", -1L)
            if (createdAt <= 0L) return false
            val tags = ev.optJSONArray("tags") ?: JSONArray()
            val content = ev.optString("content", "")

            val canonical = buildCanonicalNip01Event(evPubKey, createdAt, kind, tags, content)
            val computedId = NostrCrypto.sha256(canonical.toByteArray(Charsets.UTF_8))
            if (NostrCrypto.toHex(computedId) != evId) return false

            val pubBytes = NostrCrypto.fromHexOrNull(evPubKey) ?: return false
            val sigBytes = hexToBytesOrNull(evSig, 64) ?: return false
            NostrCrypto.verifySchnorrBip340(computedId, pubBytes, sigBytes)
        } catch (_: Exception) {
            false
        }
    }

    private fun hexToBytesOrNull(hex: String, expectedBytes: Int): ByteArray? {
        if (hex.length != expectedBytes * 2) return null
        if (!hex.all { it in '0'..'9' || it in 'a'..'f' }) return null
        return ByteArray(expectedBytes) { i ->
            hex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }

    suspend fun publishBackup(
        plainBackupJson: String,
        privKey32: ByteArray,
        relays: List<String> = DEFAULT_RELAYS,
    ): NostrSyncResult = withContext(Dispatchers.IO) {
        val validRelays = relays.mapNotNull(::sanitizeRelayUrl).distinct()
        if (validRelays.isEmpty()) {
            return@withContext NostrSyncResult(
                success = false,
                relaySuccessCount = 0,
                totalRelays = 0,
                message = "Aucun relais Nostr valide configuré",
            )
        }
        val eventObj = buildSignedBackupEventJson(plainBackupJson, privKey32)
        val eventId = eventObj.getString("id")
        val frame = JSONArray().apply {
            put("EVENT")
            put(eventObj)
        }.toString()

        val results = coroutineScope {
            validRelays.map { relayUrl ->
                async { publishToSingleRelay(relayUrl, eventId, frame, privKey32) }
            }.awaitAll()
        }
        val okCount = results.count { it }

        if (okCount > 0) {
            NostrSyncResult(
                success = true,
                relaySuccessCount = okCount,
                totalRelays = validRelays.size,
                message = "Sauvegarde chiffrée (AES-256) envoyée sur $okCount/${validRelays.size} relais Nostr",
            )
        } else {
            NostrSyncResult(
                success = false,
                relaySuccessCount = 0,
                totalRelays = validRelays.size,
                message = "Aucun relais Nostr n'a répondu (vérifiez la connexion Internet)",
            )
        }
    }

    suspend fun fetchLatestBackup(
        privKey32: ByteArray,
        relays: List<String> = DEFAULT_RELAYS,
    ): NostrRestoreResult = withContext(Dispatchers.IO) {
        val validRelays = relays.mapNotNull(::sanitizeRelayUrl).distinct()
        if (validRelays.isEmpty()) {
            return@withContext NostrRestoreResult(
                success = false,
                payloadJson = null,
                message = "Aucun relais Nostr valide configuré",
            )
        }
        val pubKeyHex = NostrCrypto.toHex(NostrCrypto.derivePublicKeyXOnly(privKey32))

        val candidates = coroutineScope {
            validRelays.map { relayUrl ->
                async { fetchFromSingleRelay(relayUrl, pubKeyHex, privKey32) }
            }.awaitAll()
        }

        val best = candidates.filterNotNull().maxByOrNull { it.first }
        if (best == null) {
            return@withContext NostrRestoreResult(
                success = false,
                payloadJson = null,
                message = "Aucune sauvegarde trouvée sur les relais Nostr pour cette clé",
            )
        }

        return@withContext try {
            val decrypted = NostrCrypto.decryptBackupPayload(best.second, privKey32)
            NostrRestoreResult(
                success = true,
                payloadJson = decrypted,
                timestampSec = best.first,
                message = "Sauvegarde vérifiée et déchiffrée depuis Nostr",
            )
        } catch (_: Exception) {
            NostrRestoreResult(
                success = false,
                payloadJson = null,
                message = "Impossible de déchiffrer la sauvegarde Nostr (clé incorrecte ou données altérées)",
            )
        }
    }

    suspend fun checkRelayAvailability(
        relays: List<String> = DEFAULT_RELAYS,
    ): List<RelayHealth> = withContext(Dispatchers.IO) {
        val validRelays = relays.mapNotNull(::sanitizeRelayUrl).distinct()
        coroutineScope {
            validRelays.map { relayUrl ->
                async { pingSingleRelay(relayUrl) }
            }.awaitAll()
        }
    }

    private suspend fun pingSingleRelay(relayUrl: String): RelayHealth {
        val startMs = System.currentTimeMillis()
        val done = CompletableDeferred<Boolean>()
        val request = Request.Builder().url(relayUrl).build()
        var ws: WebSocket? = null
        try {
            ws = client.newWebSocket(
                request,
                object : WebSocketListener() {
                    override fun onOpen(webSocket: WebSocket, response: Response) {
                        done.complete(true)
                    }

                    override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                        done.complete(false)
                    }
                },
            )
            val reachable = withTimeoutOrNull(5_000L) { done.await() } ?: false
            val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            return RelayHealth(url = relayUrl, reachable = reachable, latencyMs = elapsed)
        } catch (_: Exception) {
            return RelayHealth(url = relayUrl, reachable = false, latencyMs = 0L)
        } finally {
            ws?.close(1000, "ping")
        }
    }

    private suspend fun publishToSingleRelay(
        relayUrl: String,
        eventId: String,
        frame: String,
        privKey32: ByteArray,
    ): Boolean {
        val result = CompletableDeferred<Boolean>()
        val request = Request.Builder().url(relayUrl).build()
        var ws: WebSocket? = null
        var sentAuth = false
        var retriedAfterAuth = false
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
                            when (arr.optString(0)) {
                                "AUTH" -> {
                                    if (!sentAuth) {
                                        val challenge = arr.optString(1, "")
                                        if (challenge.isNotBlank()) {
                                            sentAuth = true
                                            webSocket.send(buildNip42AuthFrame(relayUrl, challenge, privKey32))
                                        }
                                    }
                                }
                                "OK" -> {
                                    if (arr.optString(1) == eventId) {
                                        val accepted = arr.optBoolean(2, false)
                                        val reason = arr.optString(3, "")
                                        if (!accepted && sentAuth && !retriedAfterAuth && reason.contains("auth-required", ignoreCase = true)) {
                                            retriedAfterAuth = true
                                            webSocket.send(frame)
                                        } else {
                                            result.complete(accepted)
                                        }
                                    }
                                }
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
            return withTimeoutOrNull(8_000L) { result.await() } ?: false
        } catch (_: Exception) {
            return false
        } finally {
            ws?.close(1000, "done")
        }
    }

    private suspend fun fetchFromSingleRelay(
        relayUrl: String,
        pubKeyHex: String,
        privKey32: ByteArray,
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
        var sentAuth = false
        var retriedAfterAuth = false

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
                                "AUTH" -> {
                                    if (!sentAuth) {
                                        val challenge = arr.optString(1, "")
                                        if (challenge.isNotBlank()) {
                                            sentAuth = true
                                            webSocket.send(buildNip42AuthFrame(relayUrl, challenge, privKey32))
                                        }
                                    }
                                }
                                "EVENT" -> {
                                    if (arr.optString(1) == subId) {
                                        val ev = arr.optJSONObject(2) ?: return
                                        if (!verifyEventAuthenticity(ev, pubKeyHex)) return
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
                                "CLOSED" -> {
                                    if (arr.optString(1) == subId) {
                                        val reason = arr.optString(2, "")
                                        if (sentAuth && !retriedAfterAuth && reason.contains("auth-required", ignoreCase = true)) {
                                            retriedAfterAuth = true
                                            webSocket.send(reqFrame)
                                        } else {
                                            done.complete(bestContent?.let { bestTs to it })
                                        }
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
            return withTimeoutOrNull(8_000L) { done.await() }
                ?: bestContent?.let { bestTs to it }
        } catch (_: Exception) {
            return null
        } finally {
            ws?.close(1000, "done")
        }
    }

    companion object {
        const val NOSTR_APP_DATA_KIND = 30078
        const val NIP42_AUTH_KIND = 22242
        const val BACKUP_D_TAG = "fr.galaxie.idee.backup"

        /**
         * High-availability relays supporting NIP-78 (kind 30078) app data.
         */
        val DEFAULT_RELAYS = listOf(
            "wss://relay.damus.io",
            "wss://nos.lol",
            "wss://relay.primal.net",
            "wss://nostr.oxtr.dev",
        )

        /**
         * Validates and normalizes a user-provided custom relay URL.
         * Only permits TLS WebSocket (wss://) on public hosts.
         */
        fun sanitizeRelayUrl(raw: String): String? {
            val trimmed = raw.trim().removeSuffix("/")
            if (trimmed.isEmpty()) return null
            return try {
                val uri = URI(trimmed)
                if (!uri.scheme.equals("wss", ignoreCase = true)) return null
                val host = uri.host?.lowercase() ?: return null
                if (host.isBlank()) return null
                // Block loopback / link-local / private network targets
                if (
                    host == "localhost" ||
                    host == "127.0.0.1" ||
                    host == "::1" ||
                    host == "0.0.0.0" ||
                    host.startsWith("10.") ||
                    host.startsWith("192.168.") ||
                    host.startsWith("169.254.") ||
                    Regex("^172\\.(1[6-9]|2[0-9]|3[0-1])\\.").containsMatchIn(host)
                ) {
                    return null
                }
                trimmed
            } catch (_: Exception) {
                null
            }
        }

        fun buildRelayList(customRelay: String): List<String> {
            val cleanCustom = sanitizeRelayUrl(customRelay)
            return if (cleanCustom != null) {
                (listOf(cleanCustom) + DEFAULT_RELAYS).distinct()
            } else {
                DEFAULT_RELAYS
            }
        }
    }
}
