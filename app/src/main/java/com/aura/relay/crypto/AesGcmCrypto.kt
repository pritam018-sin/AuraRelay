package com.aura.relay.crypto

import org.json.JSONObject
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

data class OtpSecretPayload(
    val sender: String,
    val body: String,
    val extractedOtp: String?,
    val simLabel: String,
    val subscriptionId: Int,
    val receivedAtMs: Long
)

data class ParsedPairInput(
    val normalizedKey: String,
    val normalizedCode: String?,
    val serverUrl: String?,
    val backupServerUrl: String? = null
)

/**
 * Authenticated AES-256-GCM encryption engine + deterministic ntfy topic derivation.
 * Zero backend accounts required: an 8-character pairing code / QR generates BOTH
 * an unguessable ntfy relay topic hash AND a 256-bit E2EE encryption key.
 */
object AesGcmCrypto {
    const val DEFAULT_NTFY_SERVER = "https://ntfy.sh"
    private const val ALGORITHM = "AES/GCM/NoPadding"
    private const val IV_LENGTH_BYTES = 12
    private const val TAG_LENGTH_BITS = 128
    private const val KEY_LENGTH_BITS = 256
    private const val PBKDF2_ITERATIONS = 100_000
    private const val ENVELOPE_PREFIX = "v1:"
    private const val QR_PAIR_PREFIX = "aurarelay://pair/"
    private const val QR_KEY_PREFIX = "aurarelay://key/v1/"
    private const val CODE_ALPHABET = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ"

    private val secureRandom = SecureRandom()

    fun generatePairingCode(length: Int = 8): String {
        val sb = StringBuilder(length)
        repeat(length) {
            sb.append(CODE_ALPHABET[secureRandom.nextInt(CODE_ALPHABET.length)])
        }
        return sb.toString()
    }

    fun formatPairingCode(code: String): String {
        val norm = normalizePairingCode(code)
        return if (norm.length == 8) "${norm.substring(0, 4)}-${norm.substring(4)}" else norm
    }

    fun normalizePairingCode(raw: String): String {
        val withoutQuery = raw.trim().substringBefore("?")
        return withoutQuery
            .removePrefix(QR_PAIR_PREFIX)
            .removePrefix(QR_KEY_PREFIX)
            .replace(Regex("[\\s-]"), "")
            .uppercase()
    }

    fun normalizeServerUrl(url: String?): String {
        val trimmed = url.orEmpty().trim().trimEnd('/')
        if (trimmed.isBlank()) return DEFAULT_NTFY_SERVER
        return if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            trimmed
        } else {
            "https://$trimmed"
        }
    }

    fun normalizeOptionalServerUrl(url: String?): String? {
        val trimmed = url.orEmpty().trim().trimEnd('/')
        if (trimmed.isBlank()) return null
        return if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            trimmed
        } else {
            "https://$trimmed"
        }
    }

    fun toQrUri(
        pairingCodeOrKey: String,
        serverUrl: String = DEFAULT_NTFY_SERVER,
        backupServerUrl: String? = null
    ): String {
        val trimmed = pairingCodeOrKey.trim().substringBefore("?")
        val decoded = runCatching { Base64.getDecoder().decode(trimmed) }.getOrNull()
        val base = if (decoded != null && decoded.size == 32) {
            "$QR_KEY_PREFIX$trimmed"
        } else {
            "$QR_PAIR_PREFIX${formatPairingCode(trimmed)}"
        }
        val queryParts = mutableListOf<String>()
        val normServer = normalizeServerUrl(serverUrl)
        if (normServer != DEFAULT_NTFY_SERVER) {
            queryParts += "server=${URLEncoder.encode(normServer, Charsets.UTF_8.name())}"
        }
        val normBackup = normalizeOptionalServerUrl(backupServerUrl)
        if (normBackup != null && normBackup != normServer) {
            queryParts += "backup=${URLEncoder.encode(normBackup, Charsets.UTF_8.name())}"
        }
        return if (queryParts.isEmpty()) base else "$base?${queryParts.joinToString("&")}"
    }

    private fun extractQueryParam(rawInput: String, keyName: String): String? {
        val queryIdx = rawInput.indexOf('?')
        if (queryIdx == -1) return null
        val query = rawInput.substring(queryIdx + 1)
        val rawValue = query.split('&')
            .firstOrNull { it.startsWith("$keyName=") }
            ?.removePrefix("$keyName=")
            ?.takeIf { it.isNotBlank() } ?: return null
        return runCatching {
            normalizeOptionalServerUrl(URLDecoder.decode(rawValue, Charsets.UTF_8.name()))
        }.getOrNull()
    }

    fun extractServerUrl(rawInput: String): String? = extractQueryParam(rawInput, "server")

    fun extractBackupServerUrl(rawInput: String): String? = extractQueryParam(rawInput, "backup")

    fun parsePairUri(rawInput: String): Result<ParsedPairInput> = runCatching {
        val server = extractServerUrl(rawInput)
        val backup = extractBackupServerUrl(rawInput)
        val key = parseKeyInput(rawInput).getOrThrow()
        val normCode = normalizePairingCode(rawInput).takeIf { it.length in 4..16 }
        ParsedPairInput(
            normalizedKey = key,
            normalizedCode = normCode,
            serverUrl = server,
            backupServerUrl = backup
        )
    }

    fun parseKeyInput(rawInput: String): Result<String> = runCatching {
        val cleaned = rawInput.trim().substringBefore("?")
        require(cleaned.isNotEmpty()) { "Enter pairing code or scan QR" }

        val candidate = when {
            cleaned.startsWith(QR_KEY_PREFIX) -> cleaned.removePrefix(QR_KEY_PREFIX).trim()
            cleaned.startsWith(QR_PAIR_PREFIX) -> cleaned.removePrefix(QR_PAIR_PREFIX).trim()
            else -> cleaned
        }

        val decoded = runCatching { Base64.getDecoder().decode(candidate) }.getOrNull()
        if (decoded != null && decoded.size == 32) {
            Base64.getEncoder().encodeToString(decoded)
        } else {
            val normalizedCode = normalizePairingCode(candidate)
            require(normalizedCode.length >= 4) {
                "Code must be at least 4 characters"
            }
            deriveBase64KeyFromPassphrase(normalizedCode)
        }
    }

    fun deriveBase64KeyFromPassphrase(passphrase: String): String {
        val salt = "AuraRelay::E2EE::Salt::v1".toByteArray(Charsets.UTF_8)
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, PBKDF2_ITERATIONS, KEY_LENGTH_BITS)
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val derived = factory.generateSecret(spec).encoded
        return Base64.getEncoder().encodeToString(derived)
    }

    /**
     * Derives an unguessable ntfy topic identifier directly from the shared 256-bit E2EE key.
     */
    fun deriveTopicBase(base64Key: String): String {
        val seed = "AuraRelay::NtfyTopic::v2::${base64Key.trim()}"
        val digest = MessageDigest.getInstance("SHA-256").digest(seed.toByteArray(Charsets.UTF_8))
        return "ar2-" + digest.take(12).joinToString("") { "%02x".format(it) }
    }

    fun computeFingerprint(base64Key: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(base64Key.trim().toByteArray(Charsets.UTF_8))
        return digest.take(4).joinToString("") { "%02X".format(it) }
    }

    fun encryptJson(json: JSONObject, base64Key: String): Result<String> = runCatching {
        val key = decodeKey(base64Key)
        val iv = ByteArray(IV_LENGTH_BYTES).also { secureRandom.nextBytes(it) }
        val cipher = Cipher.getInstance(ALGORITHM)
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_LENGTH_BITS, iv))
        val ciphertext = cipher.doFinal(json.toString().toByteArray(Charsets.UTF_8))

        val combined = ByteArray(iv.size + ciphertext.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(ciphertext, 0, combined, iv.size, ciphertext.size)
        ENVELOPE_PREFIX + Base64.getEncoder().encodeToString(combined)
    }

    fun decryptJson(envelope: String, base64Key: String): Result<JSONObject> = runCatching {
        val trimmed = envelope.trim()
        require(trimmed.startsWith(ENVELOPE_PREFIX)) { "Unsupported cipher envelope version." }
        val raw = Base64.getDecoder().decode(trimmed.removePrefix(ENVELOPE_PREFIX))
        require(raw.size > IV_LENGTH_BYTES + 16) { "Corrupted cipher payload." }

        val iv = raw.copyOfRange(0, IV_LENGTH_BYTES)
        val ciphertext = raw.copyOfRange(IV_LENGTH_BYTES, raw.size)

        val key = decodeKey(base64Key)
        val cipher = Cipher.getInstance(ALGORITHM)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_LENGTH_BITS, iv))
        val plaintext = cipher.doFinal(ciphertext).toString(Charsets.UTF_8)
        JSONObject(plaintext)
    }

    fun encryptPayload(payload: OtpSecretPayload, base64Key: String): Result<String> {
        val json = JSONObject().apply {
            put("sender", payload.sender)
            put("body", payload.body)
            put("otp", payload.extractedOtp ?: "")
            put("simLabel", payload.simLabel)
            put("subId", payload.subscriptionId)
            put("ts", payload.receivedAtMs)
        }
        return encryptJson(json, base64Key)
    }

    fun decryptPayload(envelope: String, base64Key: String): Result<OtpSecretPayload> = runCatching {
        val json = decryptJson(envelope, base64Key).getOrThrow()
        val otpRaw = json.optString("otp", "").takeIf { it.isNotBlank() }
        OtpSecretPayload(
            sender = json.optString("sender", "Unknown"),
            body = json.optString("body", ""),
            extractedOtp = otpRaw,
            simLabel = json.optString("simLabel", "SIM"),
            subscriptionId = json.optInt("subId", -1),
            receivedAtMs = json.optLong("ts", System.currentTimeMillis())
        )
    }

    private fun decodeKey(base64Key: String): SecretKey {
        val raw = Base64.getDecoder().decode(base64Key.trim())
        require(raw.size == 32) { "Expected 256-bit AES key." }
        return SecretKeySpec(raw, "AES")
    }
}
