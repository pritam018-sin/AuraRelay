package com.aura.relay.crypto

import android.annotation.SuppressLint
import android.content.Context
import android.provider.Settings
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.aura.relay.data.DecryptedOtpItem
import com.aura.relay.data.DeviceRole
import com.aura.relay.data.DiagnosticLogEntry
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import java.security.MessageDigest
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Hardware-backed Android Keystore wrapper for storing the E2EE key, pairing code,
 * ntfy relay settings, and encrypted local OTP inbox without external auth/DB SDKs.
 */
class KeystoreVault(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    companion object {
        private const val PREFS_NAME = "aurarelay_secure_vault"
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val MASTER_KEY_ALIAS = "aurarelay_keystore_master_v1"
        private const val KEY_WRAPPED_SECRET = "wrapped_e2ee_key"
        private const val KEY_WRAPPED_PAIR_CODE = "wrapped_pair_code"
        private const val KEY_NTFY_SERVER_URL = "ntfy_server_url"
        private const val KEY_BACKUP_NTFY_SERVER_URL = "backup_ntfy_server_url"
        private const val KEY_LAST_NTFY_CURSOR = "last_ntfy_cursor_sec"
        private const val KEY_LAST_KEEPALIVE_AT = "last_keepalive_at"
        private const val KEY_INBOX_OTPS_WRAPPED = "inbox_otps_wrapped"
        private const val KEY_BURNED_IDS_WRAPPED = "burned_otp_ids_wrapped"
        private const val KEY_FALLBACK_UUID = "device_fallback_uuid"
        private const val KEY_DEVICE_ROLE = "device_role"
        private const val KEY_TARGET_SUB_ID = "target_sub_id"
        private const val KEY_TARGET_SIM_LABEL = "target_sim_label"
        private const val KEY_FILTER_ENABLED = "filter_enabled"
        private const val KEY_CUSTOM_KEYWORDS = "custom_keywords"
        private const val KEY_TTL_MINUTES = "ttl_minutes"
        private const val KEY_BURN_AFTER_COPY = "burn_after_copy"
        private const val KEY_BIOMETRIC_LOCK = "biometric_lock"
        private const val KEY_RELAY_ACTIVE = "relay_active"
        private const val KEY_DIAGNOSTICS_JSON = "diagnostics_json"
    }

    /**
     * Deterministic per-device-and-role ID derived from ANDROID_ID so reinstalling the APK
     * preserves identity across sessions.
     */
    @SuppressLint("HardwareIds")
    fun getOrCreateDeviceId(role: DeviceRole = deviceRole): String {
        val androidId = runCatching {
            Settings.Secure.getString(appContext.contentResolver, Settings.Secure.ANDROID_ID)
        }.getOrNull()?.takeIf { it.isNotBlank() }

        val seed = if (androidId != null) {
            "$androidId:${role.name}"
        } else {
            val fallback = prefs.getString(KEY_FALLBACK_UUID, null) ?: UUID.randomUUID().toString().also {
                prefs.edit().putString(KEY_FALLBACK_UUID, it).apply()
            }
            "$fallback:${role.name}"
        }
        val digest = MessageDigest.getInstance("SHA-256").digest(seed.toByteArray(Charsets.UTF_8))
        return digest.take(10).joinToString("") { "%02x".format(it) }
    }

    fun saveSecretKey(base64Key: String, pairingCode: String? = null) {
        val editor = prefs.edit()
            .putString(KEY_WRAPPED_SECRET, encryptPrefString(base64Key.trim()))
        if (pairingCode != null) {
            editor.putString(
                KEY_WRAPPED_PAIR_CODE,
                encryptPrefString(AesGcmCrypto.normalizePairingCode(pairingCode))
            )
        } else {
            editor.remove(KEY_WRAPPED_PAIR_CODE)
        }
        editor.apply()
    }

    fun getSecretKey(): String? {
        val stored = prefs.getString(KEY_WRAPPED_SECRET, null) ?: return null
        return decryptPrefString(stored)
    }

    fun getPairingCode(): String? {
        val stored = prefs.getString(KEY_WRAPPED_PAIR_CODE, null) ?: return null
        return decryptPrefString(stored)
    }

    fun getTopicBase(): String? {
        val key = getSecretKey() ?: return null
        return AesGcmCrypto.deriveTopicBase(key)
    }

    fun hasSecretKey(): Boolean = !getSecretKey().isNullOrBlank()

    /** Fast non-blocking check for initial screen routing without invoking Keystore Cipher on frame 1. */
    fun hasSecretKeyFast(): Boolean = !prefs.getString(KEY_WRAPPED_SECRET, null).isNullOrBlank()

    fun getKeyFingerprint(): String {
        val key = getSecretKey() ?: return ""
        return AesGcmCrypto.computeFingerprint(key)
    }

    fun clearPairingState() {
        prefs.edit()
            .remove(KEY_WRAPPED_SECRET)
            .remove(KEY_WRAPPED_PAIR_CODE)
            .remove(KEY_INBOX_OTPS_WRAPPED)
            .remove(KEY_BURNED_IDS_WRAPPED)
            .remove(KEY_LAST_NTFY_CURSOR)
            .apply()
    }

    var ntfyServerUrl: String
        get() = AesGcmCrypto.normalizeServerUrl(prefs.getString(KEY_NTFY_SERVER_URL, AesGcmCrypto.DEFAULT_NTFY_SERVER))
        set(value) = prefs.edit().putString(KEY_NTFY_SERVER_URL, AesGcmCrypto.normalizeServerUrl(value)).apply()

    var backupNtfyServerUrl: String?
        get() = AesGcmCrypto.normalizeOptionalServerUrl(prefs.getString(KEY_BACKUP_NTFY_SERVER_URL, null))
            ?.takeIf { it != ntfyServerUrl }
        set(value) {
            val normalized = AesGcmCrypto.normalizeOptionalServerUrl(value)
            prefs.edit().putString(KEY_BACKUP_NTFY_SERVER_URL, normalized).apply()
        }

    var lastNtfyCursorSec: Long
        get() = prefs.getLong(KEY_LAST_NTFY_CURSOR, 0L)
        set(value) = prefs.edit().putLong(KEY_LAST_NTFY_CURSOR, value).apply()

    var lastKeepaliveMs: Long
        get() = prefs.getLong(KEY_LAST_KEEPALIVE_AT, 0L)
        set(value) = prefs.edit().putLong(KEY_LAST_KEEPALIVE_AT, value).apply()

    var deviceRole: DeviceRole
        get() = DeviceRole.fromStorage(prefs.getString(KEY_DEVICE_ROLE, DeviceRole.UNSET.name))
        set(value) = prefs.edit().putString(KEY_DEVICE_ROLE, value.name).apply()

    var targetSubscriptionId: Int
        get() = prefs.getInt(KEY_TARGET_SUB_ID, -1)
        set(value) = prefs.edit().putInt(KEY_TARGET_SUB_ID, value).apply()

    var targetSimLabel: String
        get() = prefs.getString(KEY_TARGET_SIM_LABEL, "") ?: ""
        set(value) = prefs.edit().putString(KEY_TARGET_SIM_LABEL, value).apply()

    var keywordFilterEnabled: Boolean
        get() = prefs.getBoolean(KEY_FILTER_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_FILTER_ENABLED, value).apply()

    var customKeywordsCsv: String
        get() = prefs.getString(KEY_CUSTOM_KEYWORDS, "otp,verification,code,pin,passcode,mpin") ?: ""
        set(value) = prefs.edit().putString(KEY_CUSTOM_KEYWORDS, value).apply()

    var ttlMinutes: Int
        get() = prefs.getInt(KEY_TTL_MINUTES, 10).coerceIn(2, 30)
        set(value) = prefs.edit().putInt(KEY_TTL_MINUTES, value.coerceIn(2, 30)).apply()

    var burnAfterCopy: Boolean
        get() = prefs.getBoolean(KEY_BURN_AFTER_COPY, false)
        set(value) = prefs.edit().putBoolean(KEY_BURN_AFTER_COPY, value).apply()

    var biometricLockEnabled: Boolean
        get() = prefs.getBoolean(KEY_BIOMETRIC_LOCK, false)
        set(value) = prefs.edit().putBoolean(KEY_BIOMETRIC_LOCK, value).apply()

    var relayEnabled: Boolean
        get() = prefs.getBoolean(KEY_RELAY_ACTIVE, true)
        set(value) = prefs.edit().putBoolean(KEY_RELAY_ACTIVE, value).apply()

    @Synchronized
    fun isOtpSeenOrBurned(docId: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (docId in getBurnedOtpIds()) return true
        return getActiveInboxOtps(nowMs).any { it.docId == docId }
    }

    @Synchronized
    fun saveOrUpdateInboxOtp(item: DecryptedOtpItem, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (item.docId in getBurnedOtpIds() || item.expireAtMs <= nowMs) return false
        val current = getActiveInboxOtps(nowMs).toMutableList()
        if (current.any { it.docId == item.docId }) return false
        current.add(0, item)
        writeInboxList(current.take(50))
        return true
    }

    @Synchronized
    fun getActiveInboxOtps(nowMs: Long = System.currentTimeMillis()): List<DecryptedOtpItem> {
        val raw = prefs.getString(KEY_INBOX_OTPS_WRAPPED, null) ?: return emptyList()
        val json = decryptPrefString(raw) ?: return emptyList()
        val parsed = runCatching {
            val arr = JSONArray(json)
            (0 until arr.length()).map { i ->
                val obj = arr.getJSONObject(i)
                DecryptedOtpItem(
                    docId = obj.optString("id"),
                    sender = obj.optString("sender", "Unknown"),
                    body = obj.optString("body", ""),
                    extractedOtp = obj.optString("otp", "").takeIf { it.isNotBlank() },
                    simLabel = obj.optString("sim", "SIM"),
                    receivedAtMs = obj.optLong("rxAt", 0L),
                    expireAtMs = obj.optLong("expAt", 0L),
                    decryptionError = obj.optString("err", "").takeIf { it.isNotBlank() }
                )
            }
        }.getOrDefault(emptyList())

        val valid = parsed.filter { it.expireAtMs > nowMs && it.docId.isNotBlank() }
        if (valid.size != parsed.size) {
            writeInboxList(valid)
        }
        return valid.sortedByDescending { it.receivedAtMs }
    }

    @Synchronized
    fun burnOtp(docId: String) {
        val current = getActiveInboxOtps().filterNot { it.docId == docId }
        writeInboxList(current)
        addBurnedIds(listOf(docId))
    }

    @Synchronized
    fun purgeAllOtps() {
        val ids = getActiveInboxOtps().map { it.docId }
        writeInboxList(emptyList())
        if (ids.isNotEmpty()) {
            addBurnedIds(ids)
        }
    }

    private fun writeInboxList(items: List<DecryptedOtpItem>) {
        val arr = JSONArray()
        items.forEach { item ->
            arr.put(JSONObject().apply {
                put("id", item.docId)
                put("sender", item.sender)
                put("body", item.body)
                put("otp", item.extractedOtp ?: "")
                put("sim", item.simLabel)
                put("rxAt", item.receivedAtMs)
                put("expAt", item.expireAtMs)
                put("err", item.decryptionError ?: "")
            })
        }
        prefs.edit().putString(KEY_INBOX_OTPS_WRAPPED, encryptPrefString(arr.toString())).apply()
    }

    private fun getBurnedOtpIds(): Set<String> {
        val raw = prefs.getString(KEY_BURNED_IDS_WRAPPED, null) ?: return emptySet()
        val json = decryptPrefString(raw) ?: return emptySet()
        return runCatching {
            val arr = JSONArray(json)
            (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { id -> id.isNotBlank() } }.toSet()
        }.getOrDefault(emptySet())
    }

    private fun addBurnedIds(ids: List<String>) {
        val existing = getBurnedOtpIds().toMutableList()
        ids.forEach { id ->
            if (id !in existing) existing.add(0, id)
        }
        val arr = JSONArray()
        existing.take(200).forEach { arr.put(it) }
        prefs.edit().putString(KEY_BURNED_IDS_WRAPPED, encryptPrefString(arr.toString())).apply()
    }

    @Synchronized
    fun appendDiagnostic(entry: DiagnosticLogEntry) {
        val current = getDiagnostics().toMutableList()
        current.add(0, entry)
        val trimmed = current.take(25)
        val arr = JSONArray()
        trimmed.forEach { item ->
            arr.put(JSONObject().apply {
                put("ts", item.timestampMs)
                put("event", item.event)
                put("detail", item.detail)
                put("ok", item.success)
            })
        }
        prefs.edit().putString(KEY_DIAGNOSTICS_JSON, arr.toString()).apply()
    }

    @Synchronized
    fun getDiagnostics(): List<DiagnosticLogEntry> {
        val raw = prefs.getString(KEY_DIAGNOSTICS_JSON, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val obj = arr.getJSONObject(i)
                DiagnosticLogEntry(
                    timestampMs = obj.optLong("ts"),
                    event = obj.optString("event"),
                    detail = obj.optString("detail"),
                    success = obj.optBoolean("ok", true)
                )
            }
        }.getOrDefault(emptyList())
    }

    @Synchronized
    fun clearDiagnostics() {
        prefs.edit().remove(KEY_DIAGNOSTICS_JSON).apply()
    }

    private fun encryptPrefString(value: String): String {
        val masterKey = getOrCreateMasterKey()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, masterKey)
        val iv = cipher.iv
        val encrypted = cipher.doFinal(value.toByteArray(Charsets.UTF_8))

        val combined = ByteArray(1 + iv.size + encrypted.size)
        combined[0] = iv.size.toByte()
        System.arraycopy(iv, 0, combined, 1, iv.size)
        System.arraycopy(encrypted, 0, combined, 1 + iv.size, encrypted.size)
        return Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    private fun decryptPrefString(stored: String): String? {
        return runCatching {
            val combined = Base64.decode(stored, Base64.NO_WRAP)
            val ivLen = combined[0].toInt() and 0xFF
            val iv = combined.copyOfRange(1, 1 + ivLen)
            val encrypted = combined.copyOfRange(1 + ivLen, combined.size)

            val masterKey = getOrCreateMasterKey()
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, masterKey, GCMParameterSpec(128, iv))
            cipher.doFinal(encrypted).toString(Charsets.UTF_8)
        }.getOrNull()
    }

    private fun getOrCreateMasterKey(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = ks.getKey(MASTER_KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            MASTER_KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }
}
