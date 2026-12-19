package com.example.nostr

import android.util.Base64
import java.math.BigInteger
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Pure-Kotlin secp256k1 / BIP-340 Schnorr signing, Bech32 (npub/nsec),
 * and AES-256-GCM encryption for private Nostr cloud note backups.
 */
object NostrCrypto {
    private val P = BigInteger("FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFEFFFFFC2F", 16)
    private val N = BigInteger("FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFEBAAEDCE6AF48A03BBFD25E8CD0364141", 16)
    private val GX = BigInteger("79BE667EF9DCBBAC55A06295CE870B07029BFCDB2DCE28D959F2815B16F81798", 16)
    private val GY = BigInteger("483ADA7726A3C4655DA4FBFC0E1108A8FD17B448A68554199C47D08FFB10D4B8", 16)
    private val TWO = BigInteger.valueOf(2)
    private val THREE = BigInteger.valueOf(3)
    private val BECH32_CHARSET = "qpzry9x8gf2tvdw0s3jn54khce6mua7l"
    private val secureRandom = SecureRandom()

    private data class Point(val x: BigInteger, val y: BigInteger)

    private fun pointAdd(p1: Point?, p2: Point?): Point? {
        if (p1 == null) return p2
        if (p2 == null) return p1
        if (p1.x == p2.x && p1.y != p2.y) return null
        val slope = if (p1 == p2) {
            val num = p1.x.multiply(p1.x).multiply(THREE).mod(P)
            val den = p1.y.multiply(TWO).modInverse(P)
            num.multiply(den).mod(P)
        } else {
            val num = p2.y.subtract(p1.y).mod(P)
            val den = p2.x.subtract(p1.x).modInverse(P)
            num.multiply(den).mod(P)
        }
        val x3 = slope.multiply(slope).subtract(p1.x).subtract(p2.x).mod(P)
        val y3 = slope.multiply(p1.x.subtract(x3)).subtract(p1.y).mod(P)
        return Point(x3, y3)
    }

    private fun scalarMul(k: BigInteger, base: Point = Point(GX, GY)): Point? {
        var result: Point? = null
        var addend: Point? = base
        var scalar = k.mod(N)
        while (scalar > BigInteger.ZERO) {
            if (scalar.testBit(0)) {
                result = pointAdd(result, addend)
            }
            addend = pointAdd(addend, addend)
            scalar = scalar.shiftRight(1)
        }
        return result
    }

    private fun bigIntTo32Bytes(value: BigInteger): ByteArray {
        val raw = value.toByteArray()
        val out = ByteArray(32)
        if (raw.size <= 32) {
            System.arraycopy(raw, 0, out, 32 - raw.size, raw.size)
        } else {
            System.arraycopy(raw, raw.size - 32, out, 0, 32)
        }
        return out
    }

    private fun hasEvenY(p: Point): Boolean = !p.y.testBit(0)

    fun sha256(bytes: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(bytes)

    private fun taggedHash(tag: String, msg: ByteArray): ByteArray {
        val tagHash = sha256(tag.toByteArray(Charsets.UTF_8))
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(tagHash)
        digest.update(tagHash)
        digest.update(msg)
        return digest.digest()
    }

    fun generatePrivateKey(): ByteArray {
        while (true) {
            val bytes = ByteArray(32)
            secureRandom.nextBytes(bytes)
            val d = BigInteger(1, bytes)
            if (d >= BigInteger.ONE && d < N) {
                return bytes
            }
        }
    }

    fun derivePublicKeyXOnly(privKey32: ByteArray): ByteArray {
        val d = BigInteger(1, privKey32)
        require(d >= BigInteger.ONE && d < N) { "Clé privée invalide" }
        val p = scalarMul(d) ?: error("Point à l'infini")
        return bigIntTo32Bytes(p.x)
    }

    fun signSchnorrBip340(
        msg32: ByteArray,
        privKey32: ByteArray,
        auxRand32: ByteArray = ByteArray(32).also { secureRandom.nextBytes(it) },
    ): ByteArray {
        require(msg32.size == 32)
        require(privKey32.size == 32)
        require(auxRand32.size == 32)

        val d0 = BigInteger(1, privKey32)
        require(d0 >= BigInteger.ONE && d0 < N) { "Clé privée invalide" }
        val pPoint = scalarMul(d0) ?: error("Clé publique invalide")
        val d = if (hasEvenY(pPoint)) d0 else N.subtract(d0)
        val pBytes = bigIntTo32Bytes(pPoint.x)

        val tHash = taggedHash("BIP0340/aux", auxRand32)
        val dBytes = bigIntTo32Bytes(d)
        val t = ByteArray(32) { i -> (dBytes[i].toInt() xor tHash[i].toInt()).toByte() }

        val randInput = ByteArray(32 + 32 + 32)
        System.arraycopy(t, 0, randInput, 0, 32)
        System.arraycopy(pBytes, 0, randInput, 32, 32)
        System.arraycopy(msg32, 0, randInput, 64, 32)
        val k0 = BigInteger(1, taggedHash("BIP0340/nonce", randInput)).mod(N)
        require(k0 != BigInteger.ZERO) { "Nonce nul" }

        val rPoint = scalarMul(k0) ?: error("Point R invalide")
        val k = if (hasEvenY(rPoint)) k0 else N.subtract(k0)
        val rBytes = bigIntTo32Bytes(rPoint.x)

        val challengeInput = ByteArray(32 + 32 + 32)
        System.arraycopy(rBytes, 0, challengeInput, 0, 32)
        System.arraycopy(pBytes, 0, challengeInput, 32, 32)
        System.arraycopy(msg32, 0, challengeInput, 64, 32)
        val e = BigInteger(1, taggedHash("BIP0340/challenge", challengeInput)).mod(N)

        val s = k.add(e.multiply(d)).mod(N)
        val sig = ByteArray(64)
        System.arraycopy(rBytes, 0, sig, 0, 32)
        System.arraycopy(bigIntTo32Bytes(s), 0, sig, 32, 32)
        return sig
    }

    fun verifySchnorrBip340(msg32: ByteArray, pubKeyX32: ByteArray, sig64: ByteArray): Boolean {
        if (msg32.size != 32 || pubKeyX32.size != 32 || sig64.size != 64) return false
        val px = BigInteger(1, pubKeyX32)
        if (px >= P) return false
        val ySquared = px.modPow(THREE, P).add(BigInteger.valueOf(7)).mod(P)
        val y = ySquared.modPow(P.add(BigInteger.ONE).divide(BigInteger.valueOf(4)), P)
        if (y.multiply(y).mod(P) != ySquared) return false
        val pPoint = Point(px, if (!y.testBit(0)) y else P.subtract(y))

        val rBytes = sig64.copyOfRange(0, 32)
        val r = BigInteger(1, rBytes)
        val s = BigInteger(1, sig64.copyOfRange(32, 64))
        if (r >= P || s >= N) return false

        val challengeInput = ByteArray(96)
        System.arraycopy(rBytes, 0, challengeInput, 0, 32)
        System.arraycopy(pubKeyX32, 0, challengeInput, 32, 32)
        System.arraycopy(msg32, 0, challengeInput, 64, 32)
        val e = BigInteger(1, taggedHash("BIP0340/challenge", challengeInput)).mod(N)

        val sG = scalarMul(s)
        val negE = N.subtract(e)
        val negEP = scalarMul(negE, pPoint)
        val rPoint = pointAdd(sG, negEP) ?: return false
        return hasEvenY(rPoint) && rPoint.x == r
    }

    fun toHex(bytes: ByteArray): String =
        bytes.joinToString("") { "%02x".format(it) }

    fun fromHexOrNull(hex: String): ByteArray? {
        val clean = hex.trim().lowercase()
        if (clean.length != 64 || !clean.all { it in '0'..'9' || it in 'a'..'f' }) return null
        return ByteArray(32) { i ->
            clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }

    fun encodeNsec(privKey32: ByteArray): String = encodeBech32("nsec", privKey32)

    fun encodeNpub(pubKeyX32: ByteArray): String = encodeBech32("npub", pubKeyX32)

    fun parsePrivateKeyInput(input: String): ByteArray? {
        val trimmed = input.trim().lowercase()
        if (trimmed.startsWith("nsec1")) {
            val decoded = decodeBech32(trimmed) ?: return null
            if (decoded.first != "nsec" || decoded.second.size != 32) return null
            val d = BigInteger(1, decoded.second)
            return if (d >= BigInteger.ONE && d < N) decoded.second else null
        }
        val hexBytes = fromHexOrNull(trimmed) ?: return null
        val d = BigInteger(1, hexBytes)
        return if (d >= BigInteger.ONE && d < N) hexBytes else null
    }

    private fun polymod(values: List<Int>): Int {
        val gen = intArrayOf(0x3b6a57b2, 0x26508e6d, 0x1ea119fa, 0x3d4233dd, 0x2a1462b3)
        var chk = 1
        for (v in values) {
            val top = chk ushr 25
            chk = ((chk and 0x1ffffff) shl 5) xor v
            for (i in 0 until 5) {
                if (((top ushr i) and 1) != 0) chk = chk xor gen[i]
            }
        }
        return chk
    }

    private fun hrpExpand(hrp: String): List<Int> {
        val ret = ArrayList<Int>(hrp.length * 2 + 1)
        for (c in hrp) ret.add(c.code ushr 5)
        ret.add(0)
        for (c in hrp) ret.add(c.code and 31)
        return ret
    }

    private fun convertBits(data: ByteArray, fromBits: Int, toBits: Int, pad: Boolean): ByteArray? {
        var acc = 0
        var bits = 0
        val out = ArrayList<Byte>()
        val maxv = (1 shl toBits) - 1
        for (b in data) {
            val value = b.toInt() and 0xff
            if ((value ushr fromBits) != 0) return null
            acc = (acc shl fromBits) or value
            bits += fromBits
            while (bits >= toBits) {
                bits -= toBits
                out.add(((acc ushr bits) and maxv).toByte())
            }
        }
        if (pad) {
            if (bits > 0) out.add(((acc shl (toBits - bits)) and maxv).toByte())
        } else if (bits >= fromBits || ((acc shl (toBits - bits)) and maxv) != 0) {
            return null
        }
        return out.toByteArray()
    }

    fun encodeBech32(hrp: String, data: ByteArray): String {
        val fiveBit = convertBits(data, 8, 5, true) ?: error("Bech32 conversion error")
        val combined = ArrayList<Int>()
        combined.addAll(hrpExpand(hrp))
        for (b in fiveBit) combined.add(b.toInt() and 0x1f)
        repeat(6) { combined.add(0) }
        val mod = polymod(combined) xor 1
        val sb = StringBuilder(hrp).append('1')
        for (b in fiveBit) sb.append(BECH32_CHARSET[b.toInt() and 0x1f])
        for (i in 0 until 6) {
            sb.append(BECH32_CHARSET[(mod ushr (5 * (5 - i))) and 31])
        }
        return sb.toString()
    }

    fun decodeBech32(bech: String): Pair<String, ByteArray>? {
        val lower = bech.trim().lowercase()
        val sep = lower.lastIndexOf('1')
        if (sep < 1 || sep + 7 > lower.length) return null
        val hrp = lower.substring(0, sep)
        val dataPart = lower.substring(sep + 1)
        val values = IntArray(dataPart.length)
        for (i in dataPart.indices) {
            val idx = BECH32_CHARSET.indexOf(dataPart[i])
            if (idx == -1) return null
            values[i] = idx
        }
        if (polymod(hrpExpand(hrp) + values.toList()) != 1) return null
        val payloadFiveBit = ByteArray(values.size - 6) { i -> values[i].toByte() }
        val bytes = convertBits(payloadFiveBit, 5, 8, false) ?: return null
        return hrp to bytes
    }

    private fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray {
        val mac = javax.crypto.Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(data)
    }

    /**
     * RFC 5869 HKDF-SHA256 key derivation producing a 32-byte AES-256 key
     * unique to each backup salt and context info.
     */
    private fun hkdfSha256(ikm: ByteArray, salt: ByteArray, info: ByteArray): ByteArray {
        val prk = hmacSha256(salt, ikm)
        return try {
            val t = hmacSha256(prk, info + byteArrayOf(0x01))
            t.copyOf(32)
        } finally {
            prk.fill(0)
        }
    }

    private fun deriveVaultAesKeyV1(privKey32: ByteArray): SecretKeySpec {
        val material = ("mes-idee-nostr-vault-v1:" + toHex(privKey32)).toByteArray(Charsets.UTF_8)
        val keyBytes = sha256(material)
        return try {
            SecretKeySpec(keyBytes, "AES")
        } finally {
            material.fill(0)
            keyBytes.fill(0)
        }
    }

    private fun deriveVaultAesKeyV2(privKey32: ByteArray, salt: ByteArray): SecretKeySpec {
        val keyBytes = hkdfSha256(
            ikm = privKey32,
            salt = salt,
            info = VAULT_V2_INFO,
        )
        return try {
            SecretKeySpec(keyBytes, "AES")
        } finally {
            keyBytes.fill(0)
        }
    }

    private fun gzipCompress(bytes: ByteArray): ByteArray {
        val baos = java.io.ByteArrayOutputStream()
        java.util.zip.GZIPOutputStream(baos).use { it.write(bytes) }
        return baos.toByteArray()
    }

    private fun gzipDecompress(bytes: ByteArray): ByteArray {
        java.util.zip.GZIPInputStream(java.io.ByteArrayInputStream(bytes)).use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(4096)
            var read: Int
            var total = 0
            while (input.read(buffer).also { read = it } != -1) {
                total += read
                // Guard against zip-bomb payloads from untrusted relays (max 16 MB uncompressed)
                require(total <= MAX_DECOMPRESSED_BYTES) { "Sauvegarde décompressée trop volumineuse" }
                out.write(buffer, 0, read)
            }
            return out.toByteArray()
        }
    }

    /**
     * Encrypts backup JSON using:
     * - GZIP compression
     * - Random 32-byte salt + HKDF-SHA256 per-backup key derivation
     * - Random 12-byte IV + AES-256-GCM (128-bit auth tag)
     * - AAD binding header/version/salt to prevent ciphertext tampering
     * - URL-safe Base64 (no '/' or '+' escaping pitfalls on Nostr relays)
     */
    fun encryptBackupPayload(plainJson: String, privKey32: ByteArray): String {
        val salt = ByteArray(VAULT_V2_SALT_BYTES).also { secureRandom.nextBytes(it) }
        val iv = ByteArray(GCM_IV_BYTES).also { secureRandom.nextBytes(it) }
        val keySpec = deriveVaultAesKeyV2(privKey32, salt)
        val compressed = gzipCompress(plainJson.toByteArray(Charsets.UTF_8))

        val aad = VAULT_V2_AAD_PREFIX + salt
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, keySpec, GCMParameterSpec(128, iv))
        cipher.updateAAD(aad)
        val encrypted = cipher.doFinal(compressed)

        val combined = ByteArray(salt.size + iv.size + encrypted.size)
        System.arraycopy(salt, 0, combined, 0, salt.size)
        System.arraycopy(iv, 0, combined, salt.size, iv.size)
        System.arraycopy(encrypted, 0, combined, salt.size + iv.size, encrypted.size)
        return VAULT_V2_PREFIX + Base64.encodeToString(
            combined,
            Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING,
        )
    }

    fun decryptBackupPayload(encoded: String, privKey32: ByteArray): String {
        return when {
            encoded.startsWith(VAULT_V2_PREFIX) -> {
                val payload = encoded.removePrefix(VAULT_V2_PREFIX)
                val combined = Base64.decode(payload, Base64.URL_SAFE or Base64.NO_PADDING)
                require(combined.size > VAULT_V2_SALT_BYTES + GCM_IV_BYTES + 16) {
                    "Charge utile chiffrée v2 invalide"
                }
                val salt = combined.copyOfRange(0, VAULT_V2_SALT_BYTES)
                val iv = combined.copyOfRange(VAULT_V2_SALT_BYTES, VAULT_V2_SALT_BYTES + GCM_IV_BYTES)
                val ciphertext = combined.copyOfRange(VAULT_V2_SALT_BYTES + GCM_IV_BYTES, combined.size)
                val keySpec = deriveVaultAesKeyV2(privKey32, salt)
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, keySpec, GCMParameterSpec(128, iv))
                cipher.updateAAD(VAULT_V2_AAD_PREFIX + salt)
                val compressed = cipher.doFinal(ciphertext)
                val plainBytes = gzipDecompress(compressed)
                String(plainBytes, Charsets.UTF_8)
            }
            encoded.startsWith(VAULT_V1_PREFIX) -> {
                val payload = encoded.removePrefix(VAULT_V1_PREFIX)
                val combined = Base64.decode(payload, Base64.DEFAULT)
                require(combined.size > GCM_IV_BYTES) { "Charge utile chiffrée v1 invalide" }
                val iv = combined.copyOfRange(0, GCM_IV_BYTES)
                val ciphertext = combined.copyOfRange(GCM_IV_BYTES, combined.size)
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, deriveVaultAesKeyV1(privKey32), GCMParameterSpec(128, iv))
                val plainBytes = cipher.doFinal(ciphertext)
                String(plainBytes, Charsets.UTF_8)
            }
            else -> throw IllegalArgumentException("Format de sauvegarde chiffrée non reconnu")
        }
    }

    private const val VAULT_V1_PREFIX = "v1:"
    private const val VAULT_V2_PREFIX = "v2:"
    private const val VAULT_V2_SALT_BYTES = 32
    private const val GCM_IV_BYTES = 12
    private const val MAX_DECOMPRESSED_BYTES = 16 * 1024 * 1024
    private val VAULT_V2_INFO = "fr.galaxie.idee.nostr-vault.v2".toByteArray(Charsets.UTF_8)
    private val VAULT_V2_AAD_PREFIX = "v2|fr.galaxie.idee.backup|".toByteArray(Charsets.UTF_8)
}
