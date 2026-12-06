package com.aura.relay.data

import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.aura.relay.R
import com.aura.relay.crypto.AesGcmCrypto
import com.aura.relay.crypto.KeystoreVault
import com.aura.relay.fcm.AuraRelayNotificationHelper
import java.util.concurrent.TimeUnit

/**
 * Expedited WorkManager offline retry queue (SmsForwarder / sms-telebot reliability pattern):
 * buffers already-encrypted OTP envelopes if connectivity drops, tries primary + backup relay,
 * runs immediately across Doze via expedited quota fallback, and expires stale OTPs past TTL.
 */
class OtpUploadWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun getForegroundInfo(): ForegroundInfo {
        AuraRelayNotificationHelper.ensureChannels(applicationContext)
        val notif = NotificationCompat.Builder(applicationContext, AuraRelayNotificationHelper.CHANNEL_SERVICE_ID)
            .setSmallIcon(R.drawable.ic_stat_aurarelay)
            .setContentTitle("AuraRelay")
            .setContentText("Relaying encrypted OTP...")
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .build()
        return ForegroundInfo(4198, notif)
    }

    override suspend fun doWork(): Result {
        val docId = inputData.getString(KEY_DOC_ID) ?: return Result.failure()
        val serverUrl = inputData.getString(KEY_SERVER_URL) ?: AesGcmCrypto.DEFAULT_NTFY_SERVER
        val backupServerUrl = inputData.getString(KEY_BACKUP_SERVER_URL)
        val topic = inputData.getString(KEY_TOPIC) ?: return Result.failure()
        val cipher = inputData.getString(KEY_CIPHER) ?: return Result.failure()
        val expireAtMs = inputData.getLong(KEY_EXPIRE_AT, 0L)

        if (System.currentTimeMillis() >= expireAtMs) {
            KeystoreVault(applicationContext).appendDiagnostic(
                DiagnosticLogEntry(
                    timestampMs = System.currentTimeMillis(),
                    event = "Expired in Queue",
                    detail = "Discarded stale OTP past TTL",
                    success = false
                )
            )
            return Result.success()
        }

        val uploadResult = NtfyRelayRepository.publishCipherWithFallback(
            primaryServerUrl = serverUrl,
            backupServerUrl = backupServerUrl,
            topic = topic,
            cipherPayload = cipher,
            priority = 5
        )

        return if (uploadResult.isSuccess) {
            val usedHost = uploadResult.getOrNull()?.removePrefix("https://")?.removePrefix("http://").orEmpty()
            KeystoreVault(applicationContext).appendDiagnostic(
                DiagnosticLogEntry(
                    timestampMs = System.currentTimeMillis(),
                    event = "Queued OTP Sent",
                    detail = if (usedHost.isNotBlank()) "Delivered via $usedHost" else "Delivered after recovery",
                    success = true
                )
            )
            Result.success()
        } else {
            Result.retry()
        }
    }

    companion object {
        private const val KEY_DOC_ID = "doc_id"
        private const val KEY_SERVER_URL = "server_url"
        private const val KEY_BACKUP_SERVER_URL = "backup_server_url"
        private const val KEY_TOPIC = "ntfy_topic"
        private const val KEY_CIPHER = "cipher"
        private const val KEY_EXPIRE_AT = "expire_at"

        fun enqueue(
            context: Context,
            docId: String,
            serverUrl: String,
            backupServerUrl: String?,
            topic: String,
            cipherPayload: String,
            expireAtMs: Long
        ) {
            val input = Data.Builder()
                .putString(KEY_DOC_ID, docId)
                .putString(KEY_SERVER_URL, serverUrl)
                .apply {
                    if (!backupServerUrl.isNullOrBlank()) {
                        putString(KEY_BACKUP_SERVER_URL, backupServerUrl)
                    }
                }
                .putString(KEY_TOPIC, topic)
                .putString(KEY_CIPHER, cipherPayload)
                .putLong(KEY_EXPIRE_AT, expireAtMs)
                .build()

            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val request = OneTimeWorkRequestBuilder<OtpUploadWorker>()
                .setInputData(input)
                .setConstraints(constraints)
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.SECONDS)
                .build()

            WorkManager.getInstance(context).enqueueUniqueWork(
                "otp_upload_$docId",
                ExistingWorkPolicy.KEEP,
                request
            )
        }
    }
}
