package com.aura.relay.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.aura.relay.BuildConfig
import com.aura.relay.crypto.KeystoreVault
import com.aura.relay.data.DeviceRole
import java.util.concurrent.TimeUnit

/**
 * Schedules both:
 * 1) PeriodicWorkRequest (15 min) surviving process death / swipe-close
 * 2) AlarmManager.setAndAllowWhileIdle (18 min) waking CPU through Android Doze
 *    without requiring SCHEDULE_EXACT_ALARM permission.
 */
object RelayKeepaliveScheduler {

    private const val PERIODIC_WORK_NAME = "aurarelay_periodic_sync"
    private const val ALARM_REQUEST_CODE = 4199
    private const val ALARM_INTERVAL_MS = 18 * 60_000L

    fun shouldRunForVault(vault: KeystoreVault): Boolean {
        return if (BuildConfig.IS_SPARE_VARIANT) {
            vault.deviceRole == DeviceRole.SPARE_TRANSMITTER &&
                vault.relayEnabled &&
                vault.hasSecretKeyFast()
        } else {
            vault.hasSecretKeyFast()
        }
    }

    fun syncSchedule(context: Context) {
        val appCtx = context.applicationContext
        val vault = KeystoreVault(appCtx)
        if (shouldRunForVault(vault)) {
            schedulePeriodicWork(appCtx)
            scheduleNextAlarm(appCtx)
        } else {
            cancelAll(appCtx)
        }
    }

    fun schedulePeriodicWork(context: Context) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val work = PeriodicWorkRequestBuilder<RelaySyncWorker>(15, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .build()

        WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
            PERIODIC_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            work
        )
    }

    fun scheduleNextAlarm(context: Context, delayMs: Long = ALARM_INTERVAL_MS) {
        val appCtx = context.applicationContext
        val alarmManager = appCtx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pi = alarmPendingIntent(appCtx)
        val triggerAt = SystemClock.elapsedRealtime() + delayMs

        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                alarmManager.setAndAllowWhileIdle(
                    AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    triggerAt,
                    pi
                )
            } else {
                alarmManager.set(
                    AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    triggerAt,
                    pi
                )
            }
        }
    }

    fun cancelAll(context: Context) {
        val appCtx = context.applicationContext
        WorkManager.getInstance(appCtx).cancelUniqueWork(PERIODIC_WORK_NAME)
        val alarmManager = appCtx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        runCatching { alarmManager.cancel(alarmPendingIntent(appCtx)) }
    }

    private fun alarmPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, RelayKeepaliveReceiver::class.java).apply {
            action = RelayKeepaliveReceiver.ACTION_KEEPALIVE_ALARM
        }
        return PendingIntent.getBroadcast(
            context,
            ALARM_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }
}
