package com.aura.relay.fcm

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PersistableBundle
import android.widget.Toast
import com.aura.relay.crypto.KeystoreVault
import com.aura.relay.data.NtfyRelayRepository

class NotificationActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val docId = intent.getStringExtra(EXTRA_DOC_ID)
        val notifId = intent.getIntExtra(EXTRA_NOTIF_ID, -1)
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        when (intent.action) {
            ACTION_COPY_OTP -> {
                val otp = intent.getStringExtra(EXTRA_OTP_CODE).orEmpty()
                if (otp.isNotBlank()) {
                    copySensitiveOtp(context, otp)
                    Toast.makeText(context, "OTP $otp copied", Toast.LENGTH_SHORT).show()
                }
                if (notifId != -1) manager.cancel(notifId)

                val vault = KeystoreVault(context)
                if (vault.burnAfterCopy && !docId.isNullOrBlank()) {
                    NtfyRelayRepository.burnOtp(vault, docId)
                }
            }

            ACTION_BURN_OTP -> {
                if (notifId != -1) manager.cancel(notifId)
                if (!docId.isNullOrBlank()) {
                    NtfyRelayRepository.burnOtp(KeystoreVault(context), docId)
                }
            }
        }
    }

    companion object {
        const val ACTION_COPY_OTP = "com.aura.relay.action.COPY_OTP"
        const val ACTION_BURN_OTP = "com.aura.relay.action.BURN_OTP"
        const val EXTRA_OTP_CODE = "extra_otp_code"
        const val EXTRA_DOC_ID = "extra_doc_id"
        const val EXTRA_NOTIF_ID = "extra_notif_id"

        fun copySensitiveOtp(context: Context, otp: String) {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = ClipData.newPlainText("AuraRelay OTP", otp)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                clip.description.extras = PersistableBundle().apply {
                    putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
                }
            }
            clipboard.setPrimaryClip(clip)
        }
    }
}
