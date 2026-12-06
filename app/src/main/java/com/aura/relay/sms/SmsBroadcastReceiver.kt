package com.aura.relay.sms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.provider.Telephony
import android.telephony.SubscriptionManager
import android.util.Log
import com.aura.relay.BuildConfig
import com.aura.relay.crypto.AesGcmCrypto
import com.aura.relay.crypto.KeystoreVault
import com.aura.relay.data.DeviceRole
import com.aura.relay.data.DiagnosticLogEntry
import com.aura.relay.data.NtfyRelayRepository
import com.aura.relay.data.OtpUploadWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.util.UUID

/**
 * Listens for incoming SMS broadcasts on Spare Phone, filters by target SIM subscription ID,
 * runs smart OTP matching, encrypts with AES-256-GCM, and relays immediately over ntfy.
 */
class SmsBroadcastReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "AuraRelaySms"
        private const val MAX_INLINE_BODY_CHARS = 1_800
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        if (!BuildConfig.IS_SPARE_VARIANT) return

        val vault = KeystoreVault(context)
        if (!vault.relayEnabled) return

        val parts = Telephony.Sms.Intents.getMessagesFromIntent(intent)
        if (parts.isNullOrEmpty()) return

        val incomingSubId = SimInspector.extractSubscriptionId(context, intent)
        val targetSubId = vault.targetSubscriptionId

        if (targetSubId >= 0) {
            val activeSims = SimInspector.getActiveSims(context)
            val subMismatch = when {
                incomingSubId >= 0 -> incomingSubId != targetSubId
                else -> activeSims.size > 1
            }
            if (subMismatch) {
                if (BuildConfig.DEBUG) {
                    Log.d(TAG, "Ignored SMS on non-target SIM (incomingSubId=$incomingSubId, target=$targetSubId)")
                }
                vault.appendDiagnostic(
                    DiagnosticLogEntry(
                        timestampMs = System.currentTimeMillis(),
                        event = "Ignored Other SIM",
                        detail = "SubID $incomingSubId != target $targetSubId",
                        success = true
                    )
                )
                return
            }
        }

        val groupedBodies = linkedMapOf<String, StringBuilder>()
        var latestTimestamp = System.currentTimeMillis()
        for (sms in parts) {
            val sender = sms.displayOriginatingAddress?.takeIf { it.isNotBlank() } ?: "Unknown"
            val bodyPart = sms.displayMessageBody ?: sms.messageBody.orEmpty()
            groupedBodies.getOrPut(sender) { StringBuilder() }.append(bodyPart)
            if (sms.timestampMillis > 0) latestTimestamp = sms.timestampMillis
        }

        val secretKey = vault.getSecretKey()
        val serverUrl = vault.ntfyServerUrl
        val backupServerUrl = vault.backupNtfyServerUrl

        val pm = context.applicationContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val wakeLock = pm?.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "AuraRelay::SmsDispatch"
        )?.apply {
            setReferenceCounted(false)
            runCatching { acquire(12_000L) }
        }

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                for ((sender, bodyBuilder) in groupedBodies) {
                    val fullBody = bodyBuilder.toString().trim()

                    if (BuildConfig.DEBUG) {
                        Log.i(TAG, "Target SIM (subId=$incomingSubId) SMS from=$sender")
                    }

                    val eval = OtpFilterEngine.evaluate(
                        messageBody = fullBody,
                        filterEnabled = vault.keywordFilterEnabled,
                        customKeywordsCsv = vault.customKeywordsCsv
                    )

                    if (!eval.shouldForward) {
                        vault.appendDiagnostic(
                            DiagnosticLogEntry(
                                timestampMs = System.currentTimeMillis(),
                                event = "Filtered Out",
                                detail = "$sender • ${eval.reason}",
                                success = true
                            )
                        )
                        continue
                    }

                    if (secretKey.isNullOrBlank()) {
                        vault.appendDiagnostic(
                            DiagnosticLogEntry(
                                timestampMs = System.currentTimeMillis(),
                                event = "Missing Pairing Key",
                                detail = "Generate pairing code before forwarding",
                                success = false
                            )
                        )
                        continue
                    }

                    val simLabel = vault.targetSimLabel.ifBlank {
                        if (incomingSubId == SubscriptionManager.INVALID_SUBSCRIPTION_ID) "Primary SIM"
                        else "SIM #$incomingSubId"
                    }

                    val now = System.currentTimeMillis()
                    val expireAtMs = now + vault.ttlMinutes * 60_000L
                    val docId = UUID.randomUUID().toString()
                    val deviceId = vault.getOrCreateDeviceId(DeviceRole.SPARE_TRANSMITTER)
                    val safeBody = if (fullBody.length > MAX_INLINE_BODY_CHARS) {
                        fullBody.take(MAX_INLINE_BODY_CHARS) + "..."
                    } else {
                        fullBody
                    }

                    val envelopeJson = JSONObject().apply {
                        put("t", "otp")
                        put("id", docId)
                        put("from", deviceId)
                        put("sender", sender)
                        put("body", safeBody)
                        put("otp", eval.extractedOtp ?: "")
                        put("sim", simLabel)
                        put("subId", incomingSubId)
                        put("rxAt", latestTimestamp)
                        put("expAt", expireAtMs)
                    }

                    val cipher = AesGcmCrypto.encryptJson(envelopeJson, secretKey).getOrElse { err ->
                        vault.appendDiagnostic(
                            DiagnosticLogEntry(
                                timestampMs = now,
                                event = "Encryption Failed",
                                detail = err.message ?: "AES-GCM error",
                                success = false
                            )
                        )
                        continue
                    }

                    val topic = NtfyRelayRepository.otpTopic(AesGcmCrypto.deriveTopicBase(secretKey))
                    val directUpload = withTimeoutOrNull(8_000L) {
                        NtfyRelayRepository.publishCipherWithFallback(
                            primaryServerUrl = serverUrl,
                            backupServerUrl = backupServerUrl,
                            topic = topic,
                            cipherPayload = cipher,
                            priority = 5
                        )
                    }

                    if (directUpload?.isSuccess == true) {
                        vault.appendDiagnostic(
                            DiagnosticLogEntry(
                                timestampMs = now,
                                event = "Encrypted & Relayed",
                                detail = "$sender • Relayed via $simLabel",
                                success = true
                            )
                        )
                    } else {
                        OtpUploadWorker.enqueue(
                            context = context,
                            docId = docId,
                            serverUrl = serverUrl,
                            backupServerUrl = backupServerUrl,
                            topic = topic,
                            cipherPayload = cipher,
                            expireAtMs = expireAtMs
                        )
                        vault.appendDiagnostic(
                            DiagnosticLogEntry(
                                timestampMs = now,
                                event = "Queued Offline",
                                detail = "$sender • Expedited retry queued",
                                success = true
                            )
                        )
                    }
                }
            } finally {
                runCatching { if (wakeLock?.isHeld == true) wakeLock.release() }
                pendingResult.finish()
            }
        }
    }
}
