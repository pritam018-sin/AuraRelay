package com.aura.relay.fcm

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.aura.relay.MainActivity
import com.aura.relay.R
import com.aura.relay.crypto.OtpSecretPayload

object AuraRelayNotificationHelper {

    const val CHANNEL_SERVICE_ID = "aurarelay_service_channel"
    const val CHANNEL_OTP_ID = "aurarelay_otp_channel"

    fun ensureChannels(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val serviceChannel = NotificationChannel(
            CHANNEL_SERVICE_ID,
            context.getString(R.string.channel_service_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = context.getString(R.string.channel_service_desc)
            setShowBadge(false)
        }

        val otpChannel = NotificationChannel(
            CHANNEL_OTP_ID,
            context.getString(R.string.channel_otp_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.channel_otp_desc)
            enableLights(true)
            lightColor = ContextCompat.getColor(context, R.color.aura_cyan)
            enableVibration(true)
        }

        manager.createNotificationChannel(serviceChannel)
        manager.createNotificationChannel(otpChannel)
    }

    fun showOtpNotification(
        context: Context,
        docId: String,
        payload: OtpSecretPayload,
        ttlMinutes: Int
    ) {
        ensureChannels(context)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        val notificationId = docId.hashCode()
        val codeLabel = payload.extractedOtp ?: "New Message"
        val title = if (payload.extractedOtp != null) {
            "${payload.extractedOtp} • ${payload.sender}"
        } else {
            "SMS • ${payload.sender}"
        }

        val openIntent = PendingIntent.getActivity(
            context,
            notificationId,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_OTP_ID)
            .setSmallIcon(R.drawable.ic_stat_aurarelay)
            .setColor(ContextCompat.getColor(context, R.color.aura_cyan))
            .setContentTitle(title)
            .setContentText("${payload.simLabel} • Auto-deletes in ${ttlMinutes}m")
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText("${payload.body}\n\n${payload.simLabel} • E2EE Verified")
            )
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setAutoCancel(true)
            .setContentIntent(openIntent)

        if (!payload.extractedOtp.isNullOrBlank()) {
            val copyIntent = PendingIntent.getBroadcast(
                context,
                notificationId + 1,
                Intent(context, NotificationActionReceiver::class.java).apply {
                    action = NotificationActionReceiver.ACTION_COPY_OTP
                    putExtra(NotificationActionReceiver.EXTRA_OTP_CODE, payload.extractedOtp)
                    putExtra(NotificationActionReceiver.EXTRA_DOC_ID, docId)
                    putExtra(NotificationActionReceiver.EXTRA_NOTIF_ID, notificationId)
                },
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            builder.addAction(0, "Copy $codeLabel", copyIntent)
        }

        val burnIntent = PendingIntent.getBroadcast(
            context,
            notificationId + 2,
            Intent(context, NotificationActionReceiver::class.java).apply {
                action = NotificationActionReceiver.ACTION_BURN_OTP
                putExtra(NotificationActionReceiver.EXTRA_DOC_ID, docId)
                putExtra(NotificationActionReceiver.EXTRA_NOTIF_ID, notificationId)
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        builder.addAction(0, "Burn Now", burnIntent)

        NotificationManagerCompat.from(context).notify(notificationId, builder.build())
    }
}
