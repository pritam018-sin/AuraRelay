package com.aura.relay.sms

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.SubscriptionInfo
import android.telephony.SubscriptionManager
import androidx.core.content.ContextCompat

data class SimSlotInfo(
    val subscriptionId: Int,
    val slotNumber: Int,
    val carrierName: String,
    val displayName: String,
    val phoneNumberMasked: String
) {
    val label: String
        get() = "SIM $slotNumber • $carrierName"
}

/**
 * Reads active SIM subscriptions and resolves target subscription ID from incoming SMS intents.
 */
object SimInspector {

    fun hasPhoneStatePermission(context: Context): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_PHONE_STATE
        ) == PackageManager.PERMISSION_GRANTED
    }

    @Suppress("MissingPermission")
    fun getActiveSims(context: Context): List<SimSlotInfo> {
        if (!hasPhoneStatePermission(context)) return emptyList()
        val subManager = context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as? SubscriptionManager
            ?: return emptyList()

        val list: List<SubscriptionInfo> = runCatching {
            subManager.activeSubscriptionInfoList.orEmpty()
        }.getOrDefault(emptyList())

        return list.sortedBy { it.simSlotIndex }.map { info ->
            val rawNumber = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                runCatching { subManager.getPhoneNumber(info.subscriptionId) }.getOrDefault("")
            } else {
                @Suppress("DEPRECATION")
                info.number.orEmpty()
            }

            val masked = maskPhoneNumber(rawNumber)
            val carrier = info.carrierName?.toString()?.takeIf { it.isNotBlank() }
                ?: info.displayName?.toString()?.takeIf { it.isNotBlank() }
                ?: "Carrier"
            val display = info.displayName?.toString()?.takeIf { it.isNotBlank() } ?: carrier

            SimSlotInfo(
                subscriptionId = info.subscriptionId,
                slotNumber = info.simSlotIndex + 1,
                carrierName = carrier,
                displayName = display,
                phoneNumberMasked = masked
            )
        }
    }

    /**
     * Extracts subscription ID reliably across AOSP, Samsung, Xiaomi, OnePlus, and MediaTek devices.
     */
    fun extractSubscriptionId(context: Context, intent: Intent): Int {
        val extras = intent.extras ?: return SubscriptionManager.INVALID_SUBSCRIPTION_ID

        val candidateKeys = listOf(
            SubscriptionManager.EXTRA_SUBSCRIPTION_INDEX,
            "subscription",
            "android.telephony.extra.SUBSCRIPTION_INDEX",
            "simId",
            "sub_id"
        )
        for (key in candidateKeys) {
            if (extras.containsKey(key)) {
                val value = extras.getInt(key, SubscriptionManager.INVALID_SUBSCRIPTION_ID)
                if (value >= 0) return value
            }
        }

        // Fallback via slot index if an OEM only populates "slot" / "phone"
        val slotKeys = listOf("slot", "phone", "simSlot")
        for (slotKey in slotKeys) {
            if (extras.containsKey(slotKey)) {
                val slotIndex = extras.getInt(slotKey, -1)
                if (slotIndex >= 0) {
                    val matched = getActiveSims(context).firstOrNull { it.slotNumber == slotIndex + 1 }
                    if (matched != null) return matched.subscriptionId
                }
            }
        }

        return SubscriptionManager.INVALID_SUBSCRIPTION_ID
    }

    private fun maskPhoneNumber(number: String): String {
        val digits = number.filter { it.isDigit() }
        return if (digits.length >= 4) {
            "•••• ${digits.takeLast(4)}"
        } else {
            "Number private"
        }
    }
}
