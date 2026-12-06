package com.aura.relay.service

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.aura.relay.BuildConfig
import com.aura.relay.crypto.KeystoreVault
import com.aura.relay.data.NtfyRelayRepository

/**
 * WorkManager periodic background sync (15-min window):
 * - Main: catches up missed OTPs even if the app/service was closed or WebSocket died on 4G CGNAT.
 * - Spare: sends an encrypted heartbeat beacon and tries to restore the foreground stream if killed.
 */
class RelaySyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val vault = KeystoreVault(applicationContext)
        if (!RelayKeepaliveScheduler.shouldRunForVault(vault)) {
            RelayKeepaliveScheduler.cancelAll(applicationContext)
            return Result.success()
        }

        val isSpare = BuildConfig.IS_SPARE_VARIANT

        // Best-effort foreground service revive (may be restricted on Android 12+ unless Battery Unrestricted)
        runCatching { RelayForegroundService.syncServiceState(applicationContext) }

        NtfyRelayRepository.catchUpPoll(
            context = applicationContext,
            vault = vault,
            isSpareRole = isSpare
        )

        val armed = if (isSpare) {
            RelayForegroundService.computeSpareArmed(applicationContext, vault)
        } else {
            false
        }

        val now = System.currentTimeMillis()
        if ((now - vault.lastKeepaliveMs) >= 12 * 60_000L) {
            NtfyRelayRepository.publishBeacon(
                context = applicationContext,
                vault = vault,
                networkLabel = RelayForegroundService.resolveCurrentNetworkLabel(applicationContext),
                relayArmed = armed,
                online = true,
                forceImmediate = true
            )
            vault.lastKeepaliveMs = now
        }

        return Result.success()
    }
}
