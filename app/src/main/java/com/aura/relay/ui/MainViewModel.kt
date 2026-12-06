package com.aura.relay.ui

import android.Manifest
import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.aura.relay.BuildConfig
import com.aura.relay.crypto.AesGcmCrypto
import com.aura.relay.crypto.KeystoreVault
import com.aura.relay.data.DecryptedOtpItem
import com.aura.relay.data.DeviceRole
import com.aura.relay.data.DiagnosticLogEntry
import com.aura.relay.data.NtfyRelayRepository
import com.aura.relay.data.PairReadiness
import com.aura.relay.data.PeerDeviceHealth
import com.aura.relay.data.PeerLinkState
import com.aura.relay.data.PingState
import com.aura.relay.data.ReadinessEvaluator
import com.aura.relay.fcm.NotificationActionReceiver
import com.aura.relay.service.RelayForegroundService
import com.aura.relay.sms.OtpFilterEngine
import com.aura.relay.sms.SimInspector
import com.aura.relay.sms.SimSlotInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class PermissionSnapshot(
    val hasReceiveSms: Boolean = false,
    val hasReadSms: Boolean = false,
    val hasPhoneState: Boolean = false,
    val hasNotifications: Boolean = true,
    val isBatteryUnrestricted: Boolean = false
) {
    val allCoreGranted: Boolean
        get() = hasReceiveSms && hasReadSms && hasPhoneState && hasNotifications
}

data class MainUiState(
    val deviceRole: DeviceRole = DeviceRole.UNSET,
    val hasSecretKey: Boolean = false,
    val pairingCode: String = "",
    val formattedPairingCode: String = "",
    val keyFingerprint: String = "",
    val activeSecretKeyPreview: String = "",
    val ntfyServerUrl: String = AesGcmCrypto.DEFAULT_NTFY_SERVER,
    val backupNtfyServerUrl: String = "",
    val sims: List<SimSlotInfo> = emptyList(),
    val targetSubscriptionId: Int = -1,
    val targetSimLabel: String = "",
    val relayEnabled: Boolean = true,
    val serviceRunning: Boolean = false,
    val socketConnected: Boolean = false,
    val networkStatus: String = "Offline",
    val keywordFilterEnabled: Boolean = true,
    val customKeywordsCsv: String = "",
    val ttlMinutes: Int = 10,
    val burnAfterCopy: Boolean = false,
    val biometricLockEnabled: Boolean = false,
    val activeOtps: List<DecryptedOtpItem> = emptyList(),
    val spareHealth: PeerDeviceHealth? = null,
    val mainHealth: PeerDeviceHealth? = null,
    val selfBeaconSynced: Boolean = false,
    val cloudError: String? = null,
    val pingState: PingState = PingState(),
    val diagnostics: List<DiagnosticLogEntry> = emptyList(),
    val permissions: PermissionSnapshot = PermissionSnapshot(),
    val nowMs: Long = System.currentTimeMillis(),
    val readiness: PairReadiness = PairReadiness(
        isReady = false,
        spareState = PeerLinkState.OFFLINE,
        mainState = PeerLinkState.OFFLINE,
        keysMatch = false,
        bannerTitle = "SYNCING",
        checks = emptyList()
    )
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val vault = KeystoreVault(application)
    private val initialRole = if (BuildConfig.IS_SPARE_VARIANT) {
        DeviceRole.SPARE_TRANSMITTER
    } else {
        DeviceRole.MAIN_RECEIVER
    }
    private val _uiState = MutableStateFlow(
        MainUiState(
            deviceRole = initialRole,
            hasSecretKey = vault.hasSecretKeyFast()
        )
    )
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    private var pingWatchJob: Job? = null
    private var refreshJob: Job? = null
    private var lastBeaconSyncMs: Long = 0L

    init {
        refreshAllState(forceHeartbeat = true)
        observeRepositoryAndServiceFlows()
        startExpiryTicker()
    }

    fun refreshAllState(forceHeartbeat: Boolean = false) {
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch(Dispatchers.IO) {
            val ctx = getApplication<Application>()
            val perms = readPermissions(ctx)
            val sims = if (BuildConfig.IS_SPARE_VARIANT) SimInspector.getActiveSims(ctx) else emptyList()

            vault.deviceRole = initialRole

            // Auto-generate an 8-char pairing code + E2EE key on Spare off the main thread
            if (BuildConfig.IS_SPARE_VARIANT && !vault.hasSecretKey()) {
                val code = AesGcmCrypto.generatePairingCode()
                val derived = AesGcmCrypto.parseKeyInput(code).getOrThrow()
                vault.saveSecretKey(derived, pairingCode = code)
            }

            if (BuildConfig.IS_SPARE_VARIANT && vault.targetSubscriptionId == -1 && sims.isNotEmpty()) {
                vault.targetSubscriptionId = sims.first().subscriptionId
                vault.targetSimLabel = sims.first().label
            }

            NtfyRelayRepository.reloadLocalOtps(vault)

            val now = System.currentTimeMillis()
            val rawCode = vault.getPairingCode().orEmpty()
            val formattedCode = AesGcmCrypto.formatPairingCode(rawCode)
            val hasKey = vault.hasSecretKey()
            val fingerprint = vault.getKeyFingerprint()
            val activeKey = vault.getSecretKey().orEmpty()
            val serverUrl = vault.ntfyServerUrl
            val backupServerUrl = vault.backupNtfyServerUrl.orEmpty()
            val diagnostics = vault.getDiagnostics()

            _uiState.update { state ->
                state.copy(
                    deviceRole = vault.deviceRole,
                    hasSecretKey = hasKey,
                    pairingCode = rawCode,
                    formattedPairingCode = formattedCode,
                    keyFingerprint = fingerprint,
                    activeSecretKeyPreview = activeKey,
                    ntfyServerUrl = serverUrl,
                    backupNtfyServerUrl = backupServerUrl,
                    sims = sims,
                    targetSubscriptionId = vault.targetSubscriptionId,
                    targetSimLabel = vault.targetSimLabel,
                    relayEnabled = vault.relayEnabled,
                    keywordFilterEnabled = vault.keywordFilterEnabled,
                    customKeywordsCsv = vault.customKeywordsCsv,
                    ttlMinutes = vault.ttlMinutes,
                    burnAfterCopy = vault.burnAfterCopy,
                    biometricLockEnabled = vault.biometricLockEnabled,
                    diagnostics = diagnostics,
                    permissions = perms,
                    nowMs = now
                ).withComputedReadiness()
            }

            RelayForegroundService.syncServiceState(ctx)

            if (hasKey) {
                val isSpare = BuildConfig.IS_SPARE_VARIANT
                NtfyRelayRepository.ensureWebSocketRunning(
                    context = ctx,
                    vault = vault,
                    isSpareRole = isSpare,
                    onPingReceived = if (isSpare) {
                        { pingId -> replyToPing(pingId) }
                    } else null
                )
                if (forceHeartbeat || (now - lastBeaconSyncMs) > 25_000L) {
                    syncDeviceBeacon(forceImmediate = forceHeartbeat)
                    NtfyRelayRepository.catchUpPoll(ctx, vault, isSpare)
                    if (!isSpare) {
                        NtfyRelayRepository.sendPing(vault)
                    }
                }
            }
        }
    }

    fun forceReconnect() {
        val ctx = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            NtfyRelayRepository.clearRelayError()
            val isSpare = BuildConfig.IS_SPARE_VARIANT
            if (vault.hasSecretKey()) {
                NtfyRelayRepository.reconnectNow(
                    context = ctx,
                    vault = vault,
                    isSpareRole = isSpare,
                    onPingReceived = if (isSpare) {
                        { pingId -> replyToPing(pingId) }
                    } else null
                )
            }
            refreshAllState(forceHeartbeat = true)
        }
    }

    private fun MainUiState.withComputedReadiness(): MainUiState {
        val evaluated = ReadinessEvaluator.evaluatePairReadiness(
            isSpareRole = deviceRole == DeviceRole.SPARE_TRANSMITTER,
            myKeyFingerprint = keyFingerprint,
            localPermissionsOk = permissions.allCoreGranted,
            hasSelectedSim = targetSubscriptionId >= 0,
            localNotificationsOk = permissions.hasNotifications,
            spare = spareHealth,
            main = mainHealth,
            nowMs = nowMs
        )
        return copy(readiness = evaluated)
    }

    private fun observeRepositoryAndServiceFlows() {
        viewModelScope.launch {
            var wasRunning = false
            RelayForegroundService.isServiceRunning.collect { running ->
                _uiState.update { it.copy(serviceRunning = running).withComputedReadiness() }
                if (running && !wasRunning && vault.hasSecretKeyFast()) {
                    syncDeviceBeacon(forceImmediate = false)
                }
                wasRunning = running
            }
        }
        viewModelScope.launch {
            RelayForegroundService.networkStatus.collect { net ->
                _uiState.update { it.copy(networkStatus = net).withComputedReadiness() }
            }
        }
        viewModelScope.launch {
            NtfyRelayRepository.socketConnected.collect { connected ->
                _uiState.update { it.copy(socketConnected = connected) }
            }
        }
        viewModelScope.launch {
            NtfyRelayRepository.lastRelayError.collect { err ->
                _uiState.update { it.copy(cloudError = err) }
            }
        }
        viewModelScope.launch {
            NtfyRelayRepository.selfBeaconSynced.collect { synced ->
                _uiState.update { it.copy(selfBeaconSynced = synced) }
            }
        }
        viewModelScope.launch {
            NtfyRelayRepository.spareHealth.collect { spare ->
                _uiState.update { it.copy(spareHealth = spare).withComputedReadiness() }
            }
        }
        viewModelScope.launch {
            NtfyRelayRepository.mainHealth.collect { main ->
                _uiState.update { it.copy(mainHealth = main).withComputedReadiness() }
            }
        }
        viewModelScope.launch {
            NtfyRelayRepository.activeOtps.collect { items ->
                _uiState.update { it.copy(activeOtps = items) }
            }
        }
    }

    // 15s tick keeps health status & TTL cleanup accurate without causing 1Hz full-screen recomposition lag
    private fun startExpiryTicker() {
        viewModelScope.launch(Dispatchers.Default) {
            while (true) {
                delay(15_000L)
                val now = System.currentTimeMillis()
                NtfyRelayRepository.reloadLocalOtps(vault)
                _uiState.update { state ->
                    state.copy(nowMs = now).withComputedReadiness()
                }
            }
        }
    }

    fun selectTargetSim(sim: SimSlotInfo) {
        viewModelScope.launch(Dispatchers.IO) {
            vault.targetSubscriptionId = sim.subscriptionId
            vault.targetSimLabel = sim.label
            RelayForegroundService.syncServiceState(getApplication())
            refreshAllState(forceHeartbeat = true)
        }
    }

    fun setRelayEnabled(enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            vault.relayEnabled = enabled
            RelayForegroundService.syncServiceState(getApplication())
            refreshAllState(forceHeartbeat = true)
        }
    }

    /**
     * Spare-only: generates a fresh 8-char pairing code (XXXX-XXXX) off the main thread,
     * switches WebSocket stream, and broadcasts an immediate BEACON for Main to verify.
     */
    suspend fun generateAndSaveNewKey(): String = withContext(Dispatchers.IO) {
        val code = AesGcmCrypto.generatePairingCode()
        val key = AesGcmCrypto.parseKeyInput(code).getOrThrow()
        vault.clearPairingState()
        vault.saveSecretKey(key, pairingCode = code)
        NtfyRelayRepository.resetPeerStates()
        vault.appendDiagnostic(
            DiagnosticLogEntry(
                timestampMs = System.currentTimeMillis(),
                event = "Code Generated",
                detail = "ID ${vault.getKeyFingerprint()}",
                success = true
            )
        )
        forceReconnect()
        AesGcmCrypto.formatPairingCode(code)
    }

    /**
     * Main-only: derives candidate ntfy topic + AES key from scanned QR or typed code,
     * runs a live PING/BEACON handshake over ntfy.sh, and refuses to pair unless Spare responds cleanly.
     */
    suspend fun verifyAndPairWithSender(rawInput: String): Result<Unit> {
        val ctx = getApplication<Application>()
        val result = NtfyRelayRepository.verifyAndPairWithSender(ctx, vault, rawInput)
        if (result.isSuccess) {
            RelayForegroundService.syncServiceState(ctx)
            forceReconnect()
        }
        return result.map { }
    }

    fun updateServerUrl(rawUrl: String) {
        updateRelayServers(rawUrl, vault.backupNtfyServerUrl.orEmpty())
    }

    fun updateRelayServers(rawPrimaryUrl: String, rawBackupUrl: String) {
        viewModelScope.launch(Dispatchers.IO) {
            vault.ntfyServerUrl = rawPrimaryUrl
            vault.backupNtfyServerUrl = rawBackupUrl
            forceReconnect()
        }
    }

    fun unpairDevice() {
        val ctx = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            NtfyRelayRepository.publishBeacon(
                context = ctx,
                vault = vault,
                networkLabel = RelayForegroundService.resolveCurrentNetworkLabel(ctx),
                relayArmed = false,
                online = false,
                forceImmediate = true
            )
            NtfyRelayRepository.stopWebSocket()
            RelayForegroundService.stop(ctx)
            vault.clearPairingState()
            NtfyRelayRepository.resetPeerStates()
            NtfyRelayRepository.reloadLocalOtps(vault)
            refreshAllState(forceHeartbeat = false)
        }
    }

    fun updateFilterSettings(enabled: Boolean, customCsv: String) {
        viewModelScope.launch(Dispatchers.IO) {
            vault.keywordFilterEnabled = enabled
            vault.customKeywordsCsv = customCsv
            refreshAllState()
        }
    }

    fun updateSecuritySettings(ttlMin: Int, burnAfterCopy: Boolean, biometricLock: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            vault.ttlMinutes = ttlMin
            vault.burnAfterCopy = burnAfterCopy
            vault.biometricLockEnabled = biometricLock
            refreshAllState()
        }
    }

    fun copyOtp(otp: String, docId: String?) {
        val ctx = getApplication<Application>()
        NotificationActionReceiver.copySensitiveOtp(ctx, otp)
        Toast.makeText(ctx, "Copied $otp", Toast.LENGTH_SHORT).show()
        if (vault.burnAfterCopy && docId != null) {
            deleteOtp(docId)
        }
    }

    fun deleteOtp(docId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            NtfyRelayRepository.burnOtp(vault, docId)
        }
    }

    fun purgeAllOtps() {
        viewModelScope.launch(Dispatchers.IO) {
            NtfyRelayRepository.purgeAllOtps(vault)
        }
    }

    fun pingSparePhone() {
        if (!vault.hasSecretKeyFast()) return
        val ctx = getApplication<Application>()
        pingWatchJob?.cancel()
        pingWatchJob = viewModelScope.launch {
            _uiState.update { it.copy(pingState = PingState(isPending = true)) }
            if (!NtfyRelayRepository.isSocketHealthy()) {
                NtfyRelayRepository.reconnectNow(
                    context = ctx,
                    vault = vault,
                    isSpareRole = BuildConfig.IS_SPARE_VARIANT
                )
            }
            val sent = NtfyRelayRepository.sendPing(vault).getOrElse {
                _uiState.update { it.copy(pingState = PingState(isPending = false, timedOut = true)) }
                return@launch
            }
            val (pingId, sentAtMs) = sent
            _uiState.update { it.copy(pingState = PingState(pingId = pingId, sentAtMs = sentAtMs, isPending = true)) }

            val pollJob = launch(Dispatchers.IO) {
                delay(5_500L)
                if (_uiState.value.pingState.let { it.pingId == pingId && it.isPending }) {
                    NtfyRelayRepository.catchUpPoll(ctx, vault, BuildConfig.IS_SPARE_VARIANT)
                }
            }

            val timeoutJob = launch {
                delay(12_000L)
                _uiState.update { state ->
                    if (state.pingState.pingId == pingId && state.pingState.isPending) {
                        state.copy(pingState = state.pingState.copy(isPending = false, timedOut = true))
                    } else state
                }
            }

            NtfyRelayRepository.latestPong.collect { pong ->
                if (pong != null && pong.first == pingId) {
                    pollJob.cancel()
                    timeoutJob.cancel()
                    val latency = (pong.second - sentAtMs).coerceAtLeast(1L)
                    _uiState.update { state ->
                        if (state.pingState.pingId == pingId) {
                            state.copy(
                                pingState = PingState(
                                    pingId = pingId,
                                    sentAtMs = sentAtMs,
                                    pongAtMs = pong.second,
                                    latencyMs = latency,
                                    isPending = false,
                                    timedOut = false
                                )
                            )
                        } else state
                    }
                }
            }
        }
    }

    private fun replyToPing(pingId: String) {
        val ctx = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            val armed = if (BuildConfig.IS_SPARE_VARIANT && vault.deviceRole == DeviceRole.SPARE_TRANSMITTER) {
                RelayForegroundService.computeSpareArmed(ctx, vault)
            } else false
            NtfyRelayRepository.publishBeacon(
                context = ctx,
                vault = vault,
                networkLabel = RelayForegroundService.resolveCurrentNetworkLabel(ctx),
                relayArmed = armed,
                online = true,
                pongForPingId = pingId,
                forceImmediate = true
            )
        }
    }

    fun testSmsFilter(sampleText: String): OtpFilterEngine.FilterEvaluation {
        return OtpFilterEngine.evaluate(
            messageBody = sampleText,
            filterEnabled = vault.keywordFilterEnabled,
            customKeywordsCsv = vault.customKeywordsCsv
        )
    }

    fun clearDiagnostics() {
        viewModelScope.launch(Dispatchers.IO) {
            vault.clearDiagnostics()
            refreshAllState()
        }
    }

    fun syncDeviceBeacon(forceImmediate: Boolean = false) {
        val ctx = getApplication<Application>()
        if (!vault.hasSecretKeyFast()) return
        lastBeaconSyncMs = System.currentTimeMillis()
        viewModelScope.launch(Dispatchers.IO) {
            val armed = if (BuildConfig.IS_SPARE_VARIANT && vault.deviceRole == DeviceRole.SPARE_TRANSMITTER) {
                RelayForegroundService.computeSpareArmed(ctx, vault)
            } else {
                false
            }
            NtfyRelayRepository.publishBeacon(
                context = ctx,
                vault = vault,
                networkLabel = RelayForegroundService.resolveCurrentNetworkLabel(ctx),
                relayArmed = armed,
                online = true,
                forceImmediate = forceImmediate
            )
        }
    }

    fun openAppDetailsSettings(context: Context) {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    fun requestBatteryUnrestricted(context: Context) {
        val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
            .onFailure { openAppDetailsSettings(context) }
    }

    fun openAutostartSettings(context: Context) {
        val oemIntents = listOf(
            Intent().apply {
                component = ComponentName(
                    "com.miui.securitycenter",
                    "com.miui.permcenter.autostart.AutoStartManagementActivity"
                )
            },
            Intent("miui.intent.action.OP_AUTO_START").addCategory(Intent.CATEGORY_DEFAULT),
            Intent().apply {
                component = ComponentName(
                    "com.coloros.safecenter",
                    "com.coloros.safecenter.permission.startup.StartupAppListActivity"
                )
            },
            Intent().apply {
                component = ComponentName(
                    "com.oplus.safecenter",
                    "com.oplus.safecenter.startupapp.StartupAppListActivity"
                )
            },
            Intent().apply {
                component = ComponentName(
                    "com.vivo.permissionmanager",
                    "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"
                )
            },
            Intent().apply {
                component = ComponentName(
                    "com.iqoo.secure",
                    "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager"
                )
            }
        )

        for (intent in oemIntents) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val launched = runCatching {
                if (intent.resolveActivity(context.packageManager) != null) {
                    context.startActivity(intent)
                    true
                } else false
            }.getOrDefault(false)
            if (launched) return
        }

        Toast.makeText(
            context,
            "Enable Autostart & Battery -> No restrictions in App Info",
            Toast.LENGTH_LONG
        ).show()
        openAppDetailsSettings(context)
    }

    private fun readPermissions(ctx: Context): PermissionSnapshot {
        val smsReceive = ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECEIVE_SMS) ==
            PackageManager.PERMISSION_GRANTED
        val smsRead = ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_SMS) ==
            PackageManager.PERMISSION_GRANTED
        val phone = ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_PHONE_STATE) ==
            PackageManager.PERMISSION_GRANTED
        val notif = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else true
        val pm = ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val batteryFree = pm?.isIgnoringBatteryOptimizations(ctx.packageName) ?: false

        return PermissionSnapshot(
            hasReceiveSms = smsReceive,
            hasReadSms = smsRead,
            hasPhoneState = phone,
            hasNotifications = notif,
            isBatteryUnrestricted = batteryFree
        )
    }
}
