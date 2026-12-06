package com.aura.relay.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import com.aura.relay.BuildConfig
import com.aura.relay.crypto.KeystoreVault
import com.aura.relay.data.NtfyRelayRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Doze-mode wakeup receiver triggered via AlarmManager.setAndAllowWhileIdle().
 * Holds a brief partial WakeLock while refreshing WebSocket health, polling missed OTPs,
 * and publishing heartbeat beacons so unattended phones stay reachable anywhere.
 */
class RelayKeepaliveReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_KEEPALIVE_ALARM = "com.aura.relay.action.KEEPALIVE_ALARM"
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_KEEPALIVE_ALARM) return
        val appCtx = context.applicationContext
        val vault = KeystoreVault(appCtx)
        if (!RelayKeepaliveScheduler.shouldRunForVault(vault)) {
            RelayKeepaliveScheduler.cancelAll(appCtx)
            return
        }

        RelayKeepaliveScheduler.scheduleNextAlarm(appCtx)

        val pm = appCtx.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val wakeLock = pm?.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "AuraRelay::DozeKeepalive"
        )?.apply {
            setReferenceCounted(false)
            runCatching { acquire(25_000L) }
        }

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val isSpare = BuildConfig.IS_SPARE_VARIANT
                val netLabel = RelayForegroundService.resolveCurrentNetworkLabel(appCtx)
                if (netLabel != "Offline") {
                    if (RelayForegroundService.isServiceRunning.value &&
                        !NtfyRelayRepository.isSocketHealthy()
                    ) {
                        NtfyRelayRepository.reconnectNow(
                            context = appCtx,
                            vault = vault,
                            isSpareRole = isSpare
                        )
                    } else if (!RelayForegroundService.isServiceRunning.value) {
                        runCatching { RelayForegroundService.syncServiceState(appCtx) }
                    }

                    NtfyRelayRepository.catchUpPoll(appCtx, vault, isSpare)

                    val now = System.currentTimeMillis()
                    if ((now - vault.lastKeepaliveMs) >= 12 * 60_000L) {
                        val armed = if (isSpare) {
                            RelayForegroundService.computeSpareArmed(appCtx, vault)
                        } else {
                            false
                        }
                        NtfyRelayRepository.publishBeacon(
                            context = appCtx,
                            vault = vault,
                            networkLabel = netLabel,
                            relayArmed = armed,
                            online = true,
                            forceImmediate = true
                        )
                        vault.lastKeepaliveMs = now
                    }
                }
            } finally {
                runCatching { if (wakeLock?.isHeld == true) wakeLock.release() }
                pendingResult.finish()
            }
        }
    }
}
