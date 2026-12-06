package com.aura.relay.service

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.aura.relay.BuildConfig
import com.aura.relay.MainActivity
import com.aura.relay.R
import com.aura.relay.crypto.KeystoreVault
import com.aura.relay.data.DeviceRole
import com.aura.relay.data.DiagnosticLogEntry
import com.aura.relay.data.NtfyRelayRepository
import com.aura.relay.fcm.AuraRelayNotificationHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Dual-role ForegroundService modeled on ntfy-android & SmsForwarder:
 * - Spare: keeps control WebSocket open to answer Main's live PINGs in <1s and sends 25-min beacons.
 * - Main: keeps persistent WebSocket open to <topic>-otp,<topic>-ctrl for instant zero-FCM OTP alerts.
 */
class RelayForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var beaconLoopJob: Job? = null
    @Volatile
    private var lastNetworkSignature: String = "Offline"
    @Volatile
    private var lastReconnectTriggerMs: Long = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        AuraRelayNotificationHelper.ensureChannels(this)
        registerNetworkObserver()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val vault = KeystoreVault(this)
        val shouldRun = if (BuildConfig.IS_SPARE_VARIANT) {
            intent?.action != ACTION_STOP && vault.relayEnabled
        } else {
            intent?.action != ACTION_STOP && vault.hasSecretKey()
        }

        if (!shouldRun) {
            isServiceRunningState.value = false
            NtfyRelayRepository.stopWebSocket()
            serviceScope.launch {
                val armed = false
                NtfyRelayRepository.publishBeacon(
                    context = applicationContext,
                    vault = vault,
                    networkLabel = resolveCurrentNetworkLabel(applicationContext),
                    relayArmed = armed,
                    online = false,
                    forceImmediate = true
                )
            }
            stopSelf()
            return START_NOT_STICKY
        }

        val notification = buildPersistentNotification(vault)
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            notification,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            } else {
                0
            }
        )
        isServiceRunningState.value = true
        startRelayStreams(vault)
        return START_STICKY
    }

    override fun onDestroy() {
        isServiceRunningState.value = false
        beaconLoopJob?.cancel()
        NtfyRelayRepository.stopWebSocket()
        networkCallback?.let { cb ->
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            runCatching { cm?.unregisterNetworkCallback(cb) }
        }
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun startRelayStreams(vault: KeystoreVault) {
        val isSpare = BuildConfig.IS_SPARE_VARIANT
        if (vault.hasSecretKey()) {
            NtfyRelayRepository.ensureWebSocketRunning(
                context = applicationContext,
                vault = vault,
                isSpareRole = isSpare,
                onPingReceived = if (isSpare) {
                    { pingId ->
                        serviceScope.launch {
                            pushBeacon(pongForPingId = pingId, forceImmediate = true)
                        }
                    }
                } else {
                    null
                }
            )
            serviceScope.launch {
                NtfyRelayRepository.catchUpPoll(applicationContext, vault, isSpare)
            }
        }

        beaconLoopJob?.cancel()
        beaconLoopJob = serviceScope.launch {
            while (isActive) {
                val freshVault = KeystoreVault(applicationContext)
                if (freshVault.hasSecretKey()) {
                    val now = System.currentTimeMillis()
                    val netLabel = resolveCurrentNetworkLabel(applicationContext)
                    if (netLabel != "Offline" && !NtfyRelayRepository.isSocketHealthy(now)) {
                        NtfyRelayRepository.ensureWebSocketRunning(
                            context = applicationContext,
                            vault = freshVault,
                            isSpareRole = isSpare,
                            onPingReceived = if (isSpare) {
                                { pingId ->
                                    serviceScope.launch {
                                        pushBeacon(pongForPingId = pingId, forceImmediate = true)
                                    }
                                }
                            } else null
                        )
                        NtfyRelayRepository.catchUpPoll(applicationContext, freshVault, isSpare)
                    }
                    if ((now - freshVault.lastKeepaliveMs) >= BEACON_INTERVAL_MS) {
                        pushBeacon(forceImmediate = false)
                        freshVault.lastKeepaliveMs = now
                    }
                }
                delay(WATCHDOG_INTERVAL_MS)
            }
        }
    }

    private suspend fun pushBeacon(pongForPingId: String? = null, forceImmediate: Boolean = false) {
        val vault = KeystoreVault(applicationContext)
        if (!vault.hasSecretKey()) return
        val armed = computeSpareArmed(applicationContext, vault)
        NtfyRelayRepository.publishBeacon(
            context = applicationContext,
            vault = vault,
            networkLabel = resolveCurrentNetworkLabel(applicationContext),
            relayArmed = armed,
            online = true,
            pongForPingId = pongForPingId,
            forceImmediate = forceImmediate
        )
    }

    private fun buildPersistentNotification(vault: KeystoreVault): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val title = if (BuildConfig.IS_SPARE_VARIANT) {
            "AuraRelay • ${vault.targetSimLabel.ifBlank { "No SIM" }}"
        } else {
            "AuraRelay Receiver"
        }
        val detail = if (BuildConfig.IS_SPARE_VARIANT) {
            val keyStatus = if (vault.hasSecretKey()) "AES-256" else "Key Missing"
            "$keyStatus • ${networkStatusState.value}"
        } else {
            val wsStatus = if (NtfyRelayRepository.socketConnected.value) "Live Stream" else "Connecting"
            "$wsStatus • ${networkStatusState.value}"
        }

        return NotificationCompat.Builder(this, AuraRelayNotificationHelper.CHANNEL_SERVICE_ID)
            .setSmallIcon(R.drawable.ic_stat_aurarelay)
            .setColor(ContextCompat.getColor(this, R.color.aura_cyan))
            .setContentTitle(title)
            .setContentText(detail)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openIntent)
            .build()
    }

    private fun registerNetworkObserver() {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val initialLabel = resolveCurrentNetworkLabel(this)
        networkStatusState.value = initialLabel
        lastNetworkSignature = "$initialLabel|${isNetworkValidated(cm)}"

        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = updateNetwork(reconnected = true)
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                val label = labelFromCapabilities(capabilities)
                val validated = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                val sig = "$label|$validated"
                val changed = sig != lastNetworkSignature
                lastNetworkSignature = sig
                updateNetwork(reconnected = changed && validated)
            }
            override fun onLost(network: Network) {
                lastNetworkSignature = "Offline|false"
                updateNetwork(reconnected = false)
            }
        }
        networkCallback = callback
        runCatching { cm.registerDefaultNetworkCallback(callback) }
    }

    private fun updateNetwork(reconnected: Boolean) {
        val label = resolveCurrentNetworkLabel(this)
        networkStatusState.value = label
        val vault = KeystoreVault(this)
        if (isServiceRunningState.value) {
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.notify(NOTIFICATION_ID, buildPersistentNotification(vault))
            val now = System.currentTimeMillis()
            val needsSocketRecovery = label != "Offline" &&
                (reconnected || !NtfyRelayRepository.isSocketHealthy(now)) &&
                (now - lastReconnectTriggerMs) > 2_500L
            if (needsSocketRecovery && vault.hasSecretKey()) {
                lastReconnectTriggerMs = now
                val isSpare = BuildConfig.IS_SPARE_VARIANT
                NtfyRelayRepository.reconnectNow(
                    context = applicationContext,
                    vault = vault,
                    isSpareRole = isSpare,
                    onPingReceived = if (isSpare) {
                        { pingId -> serviceScope.launch { pushBeacon(pongForPingId = pingId, forceImmediate = true) } }
                    } else null
                )
                serviceScope.launch {
                    NtfyRelayRepository.catchUpPoll(applicationContext, vault, isSpare)
                    pushBeacon(forceImmediate = false)
                }
            }
        }
    }

    companion object {
        private const val NOTIFICATION_ID = 4101
        private const val WATCHDOG_INTERVAL_MS = 75_000L
        // 20 min interval keeps daily beacons (~72/day) safely within ntfy.sh free tier (250/day)
        private const val BEACON_INTERVAL_MS = 20 * 60_000L
        private const val ACTION_START = "com.aura.relay.action.START_SERVICE"
        private const val ACTION_STOP = "com.aura.relay.action.STOP_SERVICE"

        private val isServiceRunningState = MutableStateFlow(false)
        val isServiceRunning = isServiceRunningState.asStateFlow()

        private val networkStatusState = MutableStateFlow("Offline")
        val networkStatus = networkStatusState.asStateFlow()

        private fun isNetworkValidated(cm: ConnectivityManager): Boolean {
            val net = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(net) ?: return false
            return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        }

        private fun labelFromCapabilities(caps: NetworkCapabilities): String {
            return when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Mobile Data"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
                else -> "Online"
            }
        }

        fun computeSpareArmed(context: Context, vault: KeystoreVault): Boolean {
            if (!BuildConfig.IS_SPARE_VARIANT) return false
            val smsOk = ContextCompat.checkSelfPermission(context, Manifest.permission.RECEIVE_SMS) ==
                PackageManager.PERMISSION_GRANTED &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) ==
                PackageManager.PERMISSION_GRANTED &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) ==
                PackageManager.PERMISSION_GRANTED
            val hasSim = vault.targetSubscriptionId >= 0
            return vault.deviceRole == DeviceRole.SPARE_TRANSMITTER &&
                vault.relayEnabled &&
                isServiceRunningState.value &&
                smsOk &&
                hasSim &&
                vault.hasSecretKey()
        }

        fun resolveCurrentNetworkLabel(context: Context): String {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return "Offline"
            val network = cm.activeNetwork ?: return "Offline"
            val caps = cm.getNetworkCapabilities(network) ?: return "Offline"
            return labelFromCapabilities(caps)
        }

        fun syncServiceState(context: Context) {
            RelayKeepaliveScheduler.syncSchedule(context)
            val vault = KeystoreVault(context)
            val shouldRun = if (BuildConfig.IS_SPARE_VARIANT) {
                vault.deviceRole == DeviceRole.SPARE_TRANSMITTER && vault.relayEnabled
            } else {
                vault.hasSecretKey()
            }
            if (shouldRun) {
                start(context)
            } else {
                stop(context)
            }
        }

        fun start(context: Context) {
            val intent = Intent(context, RelayForegroundService::class.java).apply {
                action = ACTION_START
            }
            runCatching {
                ContextCompat.startForegroundService(context, intent)
            }.onFailure { err ->
                KeystoreVault(context).appendDiagnostic(
                    DiagnosticLogEntry(
                        timestampMs = System.currentTimeMillis(),
                        event = "Service Deferred",
                        detail = err.message ?: "Battery Unrestricted needed",
                        success = false
                    )
                )
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, RelayForegroundService::class.java).apply {
                action = ACTION_STOP
            }
            runCatching { context.startService(intent) }
        }
    }
}
