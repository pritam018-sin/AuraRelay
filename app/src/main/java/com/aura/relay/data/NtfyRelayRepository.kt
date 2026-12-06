package com.aura.relay.data

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import com.aura.relay.crypto.AesGcmCrypto
import com.aura.relay.crypto.KeystoreVault
import com.aura.relay.crypto.OtpSecretPayload
import com.aura.relay.fcm.AuraRelayNotificationHelper
import com.aura.relay.service.RelayForegroundService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.Collections
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Zero-login E2EE ntfy relay repository modeled on ntfy-android (no-FCM WebSocket stream)
 * and SmsForwarder (reliable REST delivery + local queue).
 */
object NtfyRelayRepository {

    private const val MAX_INLINE_BODY_CHARS = 1_800
    private val PLAIN_TEXT = "text/plain; charset=utf-8".toMediaType()
    private val repoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val restClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    // 25s WebSocket ping stays beneath cellular carrier CGNAT idle drops (~30-60s)
    private val socketClient: OkHttpClient = restClient.newBuilder()
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(25, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private val _spareHealth = MutableStateFlow<PeerDeviceHealth?>(null)
    val spareHealth = _spareHealth.asStateFlow()

    private val _mainHealth = MutableStateFlow<PeerDeviceHealth?>(null)
    val mainHealth = _mainHealth.asStateFlow()

    private val _socketConnected = MutableStateFlow(false)
    val socketConnected = _socketConnected.asStateFlow()

    private val _selfBeaconSynced = MutableStateFlow(false)
    val selfBeaconSynced = _selfBeaconSynced.asStateFlow()

    private val _lastRelayError = MutableStateFlow<String?>(null)
    val lastRelayError = _lastRelayError.asStateFlow()

    private val _activeOtps = MutableStateFlow<List<DecryptedOtpItem>>(emptyList())
    val activeOtps = _activeOtps.asStateFlow()

    private val _latestPong = MutableStateFlow<Pair<String, Long>?>(null)
    val latestPong = _latestPong.asStateFlow()

    private val seenNtfyIds = Collections.synchronizedSet(linkedSetOf<String>())
    private val handledPingIds = Collections.synchronizedSet(linkedSetOf<String>())

    @Volatile
    private var activeSocket: WebSocket? = null

    @Volatile
    private var activeStreamSignature: String? = null

    @Volatile
    private var reconnectJob: Job? = null

    @Volatile
    private var reconnectAttempt = 0

    @Volatile
    private var lastBeaconSentMs = 0L

    @Volatile
    private var lastSocketActivityMs = 0L

    fun ctrlTopic(topicBase: String): String = "${topicBase}-ctrl"
    fun otpTopic(topicBase: String): String = "${topicBase}-otp"

    fun activeServers(vault: KeystoreVault): List<String> =
        listOfNotNull(
            vault.ntfyServerUrl.takeIf { it.isNotBlank() },
            vault.backupNtfyServerUrl?.takeIf { it.isNotBlank() }
        ).distinct()

    fun isSocketHealthy(
        nowMs: Long = System.currentTimeMillis(),
        maxIdleMs: Long = 110_000L
    ): Boolean {
        val opened = activeSocket != null && _socketConnected.value
        if (!opened) return false
        val activityAt = lastSocketActivityMs
        return activityAt == 0L || (nowMs - activityAt) <= maxIdleMs
    }

    fun clearRelayError() {
        _lastRelayError.value = null
    }

    fun resetPeerStates() {
        _spareHealth.value = null
        _mainHealth.value = null
        _selfBeaconSynced.value = false
        _socketConnected.value = false
        _latestPong.value = null
    }

    fun reloadLocalOtps(vault: KeystoreVault) {
        _activeOtps.value = vault.getActiveInboxOtps()
    }

    fun burnOtp(vault: KeystoreVault, docId: String) {
        vault.burnOtp(docId)
        _activeOtps.value = vault.getActiveInboxOtps()
    }

    fun purgeAllOtps(vault: KeystoreVault) {
        vault.purgeAllOtps()
        _activeOtps.value = emptyList()
    }

    suspend fun publishOtp(
        serverUrl: String,
        secretKey: String,
        docId: String,
        senderDeviceId: String,
        sender: String,
        body: String,
        extractedOtp: String?,
        simLabel: String,
        subscriptionId: Int,
        receivedAtMs: Long,
        expireAtMs: Long
    ): Result<Unit> {
        val safeBody = if (body.length > MAX_INLINE_BODY_CHARS) {
            body.take(MAX_INLINE_BODY_CHARS) + "..."
        } else {
            body
        }
        val envelopeJson = JSONObject().apply {
            put("t", "otp")
            put("id", docId)
            put("from", senderDeviceId)
            put("sender", sender)
            put("body", safeBody)
            put("otp", extractedOtp ?: "")
            put("sim", simLabel)
            put("subId", subscriptionId)
            put("rxAt", receivedAtMs)
            put("expAt", expireAtMs)
        }
        val cipher = AesGcmCrypto.encryptJson(envelopeJson, secretKey).getOrElse {
            return Result.failure(it)
        }
        val topic = otpTopic(AesGcmCrypto.deriveTopicBase(secretKey))
        return publishCipher(serverUrl, topic, cipher, priority = 5)
    }

    suspend fun publishCipher(
        serverUrl: String,
        topic: String,
        cipherPayload: String,
        priority: Int = 3
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val base = AesGcmCrypto.normalizeServerUrl(serverUrl)
            val request = Request.Builder()
                .url("$base/$topic")
                .header("X-Priority", priority.toString())
                .post(cipherPayload.toRequestBody(PLAIN_TEXT))
                .build()

            restClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) {
                    val code = resp.code
                    val errText = when (code) {
                        429 -> "Daily relay quota reached (HTTP 429)"
                        else -> "Relay HTTP $code"
                    }
                    _lastRelayError.value = errText
                    throw IllegalStateException(errText)
                }
            }
            _lastRelayError.value = null
        }.onFailure { err ->
            _lastRelayError.value = friendlyNetworkError(err)
        }
    }

    suspend fun publishCipherWithFallback(
        primaryServerUrl: String,
        backupServerUrl: String?,
        topic: String,
        cipherPayload: String,
        priority: Int = 3
    ): Result<String> {
        val primary = AesGcmCrypto.normalizeServerUrl(primaryServerUrl)
        val primaryRes = publishCipher(primary, topic, cipherPayload, priority)
        if (primaryRes.isSuccess) return Result.success(primary)

        val backup = AesGcmCrypto.normalizeOptionalServerUrl(backupServerUrl)
        if (backup != null && backup != primary) {
            val backupRes = publishCipher(backup, topic, cipherPayload, priority)
            if (backupRes.isSuccess) {
                _lastRelayError.value = null
                return Result.success(backup)
            }
            return Result.failure(
                backupRes.exceptionOrNull()
                    ?: primaryRes.exceptionOrNull()
                    ?: IllegalStateException("Relay error")
            )
        }
        return Result.failure(primaryRes.exceptionOrNull() ?: IllegalStateException("Relay error"))
    }

    suspend fun publishBeacon(
        context: Context,
        vault: KeystoreVault,
        networkLabel: String,
        relayArmed: Boolean,
        online: Boolean = true,
        pongForPingId: String? = null,
        forceImmediate: Boolean = false
    ): Result<Unit> {
        val key = vault.getSecretKey() ?: return Result.failure(IllegalStateException("Pairing key missing"))
        val now = System.currentTimeMillis()
        if (!forceImmediate && pongForPingId == null && online && (now - lastBeaconSentMs) < 12_000L) {
            return Result.success(Unit)
        }

        val role = vault.deviceRole
        if (role == DeviceRole.UNSET) return Result.failure(IllegalStateException("Role unset"))

        val deviceId = vault.getOrCreateDeviceId(role)
        val fp = vault.getKeyFingerprint()
        val deviceName = "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}"
        val batteryPct = readBatteryPercent(context)
        val simLabel = if (role == DeviceRole.SPARE_TRANSMITTER) vault.targetSimLabel else ""

        val health = PeerDeviceHealth(
            deviceId = deviceId,
            role = role,
            deviceName = deviceName,
            networkType = networkLabel,
            batteryPct = batteryPct,
            lastHeartbeatMs = now,
            simLabel = simLabel,
            online = online,
            relayArmed = relayArmed,
            socketConnected = _socketConnected.value,
            keyFingerprint = fp
        )

        if (role == DeviceRole.SPARE_TRANSMITTER) {
            _spareHealth.value = health
        } else {
            _mainHealth.value = health
        }

        val json = JSONObject().apply {
            put("t", if (pongForPingId != null) "pong" else "beacon")
            put("id", pongForPingId ?: UUID.randomUUID().toString())
            put("from", deviceId)
            put("role", role.name)
            put("name", deviceName)
            put("net", networkLabel)
            put("bat", batteryPct)
            put("sim", simLabel)
            put("online", online)
            put("armed", relayArmed)
            put("ws", _socketConnected.value)
            put("fp", fp)
            put("ts", now)
        }

        val cipher = AesGcmCrypto.encryptJson(json, key).getOrElse {
            _selfBeaconSynced.value = false
            return Result.failure(it)
        }
        val topic = ctrlTopic(AesGcmCrypto.deriveTopicBase(key))
        val res = publishCipherWithFallback(
            primaryServerUrl = vault.ntfyServerUrl,
            backupServerUrl = vault.backupNtfyServerUrl,
            topic = topic,
            cipherPayload = cipher,
            priority = 3
        ).map { Unit }
        if (res.isSuccess) {
            lastBeaconSentMs = now
            if (online) _selfBeaconSynced.value = true
        } else if (online) {
            _selfBeaconSynced.value = false
        }
        return res
    }

    suspend fun sendPing(
        vault: KeystoreVault,
        targetServerUrl: String = vault.ntfyServerUrl,
        targetKey: String? = vault.getSecretKey(),
        backupServerUrl: String? = vault.backupNtfyServerUrl
    ): Result<Pair<String, Long>> {
        val key = targetKey ?: return Result.failure(IllegalStateException("Pairing key missing"))
        val myDeviceId = vault.getOrCreateDeviceId(vault.deviceRole)
        val pingId = UUID.randomUUID().toString().take(8)
        val sentAtMs = System.currentTimeMillis()
        val json = JSONObject().apply {
            put("t", "ping")
            put("id", pingId)
            put("from", myDeviceId)
            put("role", vault.deviceRole.name)
            put("ts", sentAtMs)
        }
        val cipher = AesGcmCrypto.encryptJson(json, key).getOrElse { return Result.failure(it) }
        val topic = ctrlTopic(AesGcmCrypto.deriveTopicBase(key))
        val res = publishCipherWithFallback(
            primaryServerUrl = targetServerUrl,
            backupServerUrl = backupServerUrl,
            topic = topic,
            cipherPayload = cipher,
            priority = 4
        )
        return res.map { pingId to sentAtMs }
    }

    /**
     * Main-only remote handshake: opens ntfy JSON stream on Spare's derived control topic,
     * sends an encrypted PING, and verifies a matching encrypted BEACON or PONG (with backup server failover).
     */
    suspend fun verifyAndPairWithSender(
        context: Context,
        vault: KeystoreVault,
        rawInput: String
    ): Result<PeerDeviceHealth> = withContext(Dispatchers.IO) {
        val parsed = AesGcmCrypto.parsePairUri(rawInput).getOrElse {
            return@withContext Result.failure(it)
        }
        val primaryServer = parsed.serverUrl ?: vault.ntfyServerUrl
        val backupServer = parsed.backupServerUrl ?: vault.backupNtfyServerUrl
        val candidates = listOfNotNull(primaryServer, backupServer).distinct()
        val topicBase = AesGcmCrypto.deriveTopicBase(parsed.normalizedKey)
        val ctrl = ctrlTopic(topicBase)

        var lastFailure: Throwable? = null
        var resolvedServer: String? = null
        var verified: PeerDeviceHealth? = null

        for (serverUrl in candidates) {
            val probe = probeSenderOnServer(
                vault = vault,
                serverUrl = serverUrl,
                ctrlTopic = ctrl,
                normalizedKey = parsed.normalizedKey
            )
            if (probe.isSuccess) {
                resolvedServer = serverUrl
                verified = probe.getOrNull()
                break
            } else {
                lastFailure = probe.exceptionOrNull()
            }
        }

        val resolvedHealth = verified
        if (resolvedHealth == null || resolvedServer == null) {
            return@withContext Result.failure(
                lastFailure ?: IllegalStateException("Wrong code or Sender not online — check Spare & net")
            )
        }

        vault.ntfyServerUrl = resolvedServer
        if (parsed.backupServerUrl != null) {
            vault.backupNtfyServerUrl = parsed.backupServerUrl
        } else if (backupServer != null && backupServer != resolvedServer) {
            vault.backupNtfyServerUrl = backupServer
        }
        vault.saveSecretKey(parsed.normalizedKey, pairingCode = parsed.normalizedCode)
        _spareHealth.value = resolvedHealth
        _lastRelayError.value = null
        vault.appendDiagnostic(
            DiagnosticLogEntry(
                timestampMs = System.currentTimeMillis(),
                event = "Verified Sender",
                detail = "${resolvedHealth.deviceName} • ID ${vault.getKeyFingerprint()}",
                success = true
            )
        )
        Result.success(resolvedHealth)
    }

    private fun probeSenderOnServer(
        vault: KeystoreVault,
        serverUrl: String,
        ctrlTopic: String,
        normalizedKey: String
    ): Result<PeerDeviceHealth> {
        val streamUrl = "$serverUrl/$ctrlTopic/json?since=12h"
        val verifyClient = restClient.newBuilder()
            .readTimeout(9_000, TimeUnit.MILLISECONDS)
            .callTimeout(10_500, TimeUnit.MILLISECONDS)
            .build()

        var latestCachedSpare: PeerDeviceHealth? = null
        var liveSpare: PeerDeviceHealth? = null
        var sentPing = false
        var seenOpenEvent = false

        val streamResult = runCatching {
            val request = Request.Builder().url(streamUrl).get().build()
            verifyClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IllegalStateException("Relay returned HTTP ${resp.code}")
                }
                val bodyStream = resp.body?.byteStream()
                    ?: throw IllegalStateException("Empty relay stream")
                BufferedReader(InputStreamReader(bodyStream, Charsets.UTF_8)).use { reader ->
                    val deadlineMs = System.currentTimeMillis() + 9_000L
                    var openAtMs = 0L
                    while (System.currentTimeMillis() < deadlineMs) {
                        val line = runCatching { reader.readLine() }.getOrNull() ?: break
                        if (line.isBlank()) continue
                        val eventJson = runCatching { JSONObject(line) }.getOrNull() ?: continue
                        val eventType = eventJson.optString("event")

                        if (eventType == "open") {
                            seenOpenEvent = true
                            openAtMs = System.currentTimeMillis()
                            if (!sentPing) {
                                sentPing = true
                                repoScope.launch {
                                    sendPing(vault, serverUrl, normalizedKey, backupServerUrl = null)
                                }
                            }
                            continue
                        }

                        if (eventType == "keepalive") {
                            if (seenOpenEvent && latestCachedSpare != null &&
                                (System.currentTimeMillis() - openAtMs) > 4_500L
                            ) {
                                break
                            }
                            continue
                        }

                        if (eventType == "message") {
                            val cipher = eventJson.optString("message")
                            val decrypted = AesGcmCrypto.decryptJson(cipher, normalizedKey).getOrNull()
                                ?: continue
                            val msgType = decrypted.optString("t")
                            if (msgType == "beacon" || msgType == "pong") {
                                val health = parsePeerHealth(decrypted)
                                if (health.role == DeviceRole.SPARE_TRANSMITTER) {
                                    if (seenOpenEvent) {
                                        liveSpare = health
                                        break
                                    } else {
                                        if (latestCachedSpare == null || health.lastHeartbeatMs >= latestCachedSpare!!.lastHeartbeatMs) {
                                            latestCachedSpare = health
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (streamResult.isFailure && liveSpare == null && latestCachedSpare == null) {
            return Result.failure(IllegalStateException(friendlyNetworkError(streamResult.exceptionOrNull()!!)))
        }

        val verified = liveSpare ?: latestCachedSpare
            ?: return Result.failure(
                IllegalStateException("Wrong code or Sender not online — check Spare & net")
            )

        if (!verified.online) {
            return Result.failure(
                IllegalStateException("Sender is offline — open AuraRelay Spare")
            )
        }
        return Result.success(verified)
    }

    /**
     * Quick REST poll (?poll=1) across primary and configured backup servers
     * to recover cached OTPs or peer beacons immediately on launch/reconnect/Doze sync.
     */
    suspend fun catchUpPoll(
        context: Context,
        vault: KeystoreVault,
        isSpareRole: Boolean
    ) = withContext(Dispatchers.IO) {
        val key = vault.getSecretKey() ?: return@withContext
        val topicBase = AesGcmCrypto.deriveTopicBase(key)
        val servers = activeServers(vault)
        var anyServerSucceeded = false
        var firstError: String? = null

        for (server in servers) {
            if (isSpareRole) {
                val res = pollTopic(context, vault, server, ctrlTopic(topicBase), key, since = "30m", isSpareRole = true, onPingReceived = null)
                if (res.isSuccess) anyServerSucceeded = true
                else if (firstError == null) firstError = res.exceptionOrNull()?.let(::friendlyNetworkError)
            } else {
                val nowSec = System.currentTimeMillis() / 1000L
                val otpSince = if (vault.lastNtfyCursorSec > 0L) {
                    (vault.lastNtfyCursorSec - 180L).coerceAtLeast(nowSec - 12 * 3600L).toString()
                } else {
                    "2h"
                }
                val ctrlRes = pollTopic(context, vault, server, ctrlTopic(topicBase), key, since = "4h", isSpareRole = false, onPingReceived = null)
                val otpRes = pollTopic(context, vault, server, otpTopic(topicBase), key, since = otpSince, isSpareRole = false, onPingReceived = null)
                if (ctrlRes.isSuccess || otpRes.isSuccess) {
                    anyServerSucceeded = true
                } else if (firstError == null) {
                    firstError = (otpRes.exceptionOrNull() ?: ctrlRes.exceptionOrNull())?.let(::friendlyNetworkError)
                }
            }
        }
        if (!isSpareRole) {
            reloadLocalOtps(vault)
        }
        if (anyServerSucceeded) {
            _lastRelayError.value = null
        } else if (firstError != null) {
            _lastRelayError.value = firstError
        }
    }

    private fun pollTopic(
        context: Context,
        vault: KeystoreVault,
        serverUrl: String,
        topic: String,
        secretKey: String,
        since: String,
        isSpareRole: Boolean,
        onPingReceived: ((String) -> Unit)?
    ): Result<Unit> {
        return runCatching {
            val request = Request.Builder()
                .url("$serverUrl/$topic/json?poll=1&since=$since")
                .get()
                .build()
            restClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) {
                    val err = if (resp.code == 429) {
                        "Daily relay quota reached (HTTP 429)"
                    } else {
                        "Relay HTTP ${resp.code}"
                    }
                    throw IllegalStateException(err)
                }
                val text = resp.body?.string().orEmpty()
                text.lineSequence().forEach { line ->
                    if (line.isNotBlank()) {
                        processNtfyEventLine(context, vault, line, secretKey, isSpareRole, onPingReceived)
                    }
                }
            }
        }
    }

    @Synchronized
    fun ensureWebSocketRunning(
        context: Context,
        vault: KeystoreVault,
        isSpareRole: Boolean,
        onPingReceived: ((String) -> Unit)? = null
    ) {
        val key = vault.getSecretKey() ?: run {
            stopWebSocket()
            return
        }
        val topicBase = AesGcmCrypto.deriveTopicBase(key)
        val servers = activeServers(vault)
        val server = servers.firstOrNull() ?: AesGcmCrypto.DEFAULT_NTFY_SERVER
        val topics = if (isSpareRole) {
            ctrlTopic(topicBase)
        } else {
            "${otpTopic(topicBase)},${ctrlTopic(topicBase)}"
        }
        val signature = "${servers.joinToString(",")}|$topics|$isSpareRole"

        if (activeSocket != null && activeStreamSignature == signature && isSocketHealthy()) {
            return
        }

        stopWebSocketInternal(clearSignature = false)
        activeStreamSignature = signature
        connectWebSocketInternal(
            appContext = context.applicationContext,
            serverUrl = server,
            topicsCsv = topics,
            isSpareRole = isSpareRole,
            expectedSignature = signature,
            onPingReceived = onPingReceived
        )
    }

    fun reconnectNow(
        context: Context,
        vault: KeystoreVault,
        isSpareRole: Boolean,
        onPingReceived: ((String) -> Unit)? = null
    ) {
        reconnectJob?.cancel()
        reconnectAttempt = 0
        stopWebSocket()
        ensureWebSocketRunning(context, vault, isSpareRole, onPingReceived)
    }

    @Synchronized
    fun stopWebSocket() {
        reconnectJob?.cancel()
        reconnectJob = null
        reconnectAttempt = 0
        stopWebSocketInternal(clearSignature = true)
    }

    private fun stopWebSocketInternal(clearSignature: Boolean) {
        runCatching { activeSocket?.close(1000, "Service paused") }
        activeSocket = null
        lastSocketActivityMs = 0L
        _socketConnected.value = false
        if (clearSignature) {
            activeStreamSignature = null
        }
    }

    private fun connectWebSocketInternal(
        appContext: Context,
        serverUrl: String,
        topicsCsv: String,
        isSpareRole: Boolean,
        expectedSignature: String,
        onPingReceived: ((String) -> Unit)?
    ) {
        val vault = KeystoreVault(appContext)
        val key = vault.getSecretKey() ?: return
        val nowSec = System.currentTimeMillis() / 1000L
        val sinceParam = if (isSpareRole) {
            (nowSec - 120L).toString()
        } else {
            val otpCursor = vault.lastNtfyCursorSec
            if (otpCursor > 0L) {
                (otpCursor - 120L).coerceAtMost(nowSec - 1800L).coerceAtLeast(nowSec - 12 * 3600L).toString()
            } else {
                "45m"
            }
        }

        val wsScheme = when {
            serverUrl.startsWith("https://") -> "wss://" + serverUrl.removePrefix("https://")
            serverUrl.startsWith("http://") -> "ws://" + serverUrl.removePrefix("http://")
            else -> "wss://$serverUrl"
        }
        val wsUrl = "$wsScheme/$topicsCsv/ws?since=$sinceParam"
        val request = Request.Builder().url(wsUrl).build()

        val ws = socketClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (activeStreamSignature != expectedSignature) {
                    webSocket.close(1000, "Stale stream")
                    return
                }
                reconnectAttempt = 0
                lastSocketActivityMs = System.currentTimeMillis()
                _socketConnected.value = true
                _lastRelayError.value = null
                repoScope.launch {
                    catchUpPoll(appContext, KeystoreVault(appContext), isSpareRole)
                }
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (activeStreamSignature != expectedSignature) return
                lastSocketActivityMs = System.currentTimeMillis()
                val freshVault = KeystoreVault(appContext)
                val freshKey = freshVault.getSecretKey() ?: return
                if (freshKey != key) return
                processNtfyEventLine(appContext, freshVault, text, freshKey, isSpareRole, onPingReceived)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (activeSocket === webSocket) {
                    activeSocket = null
                    _socketConnected.value = false
                    scheduleReconnect(appContext, expectedSignature, isSpareRole, onPingReceived)
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (activeSocket === webSocket) {
                    activeSocket = null
                    _socketConnected.value = false
                    _lastRelayError.value = friendlyNetworkError(t)
                    scheduleReconnect(appContext, expectedSignature, isSpareRole, onPingReceived)
                }
            }
        })
        activeSocket = ws
    }

    private fun scheduleReconnect(
        appContext: Context,
        expectedSignature: String,
        isSpareRole: Boolean,
        onPingReceived: ((String) -> Unit)?
    ) {
        if (activeStreamSignature != expectedSignature) return
        if (reconnectJob?.isActive == true) return
        val delayMs = when (reconnectAttempt) {
            0 -> 2_000L
            1 -> 4_000L
            2 -> 8_000L
            3 -> 15_000L
            else -> 30_000L
        }
        reconnectAttempt = (reconnectAttempt + 1).coerceAtMost(5)
        reconnectJob = repoScope.launch {
            delay(delayMs)
            val vault = KeystoreVault(appContext)
            if (activeStreamSignature == expectedSignature && vault.hasSecretKey()) {
                val key = vault.getSecretKey() ?: return@launch
                val topicBase = AesGcmCrypto.deriveTopicBase(key)
                val servers = activeServers(vault)
                val topics = if (isSpareRole) ctrlTopic(topicBase) else "${otpTopic(topicBase)},${ctrlTopic(topicBase)}"
                val sig = "${servers.joinToString(",")}|$topics|$isSpareRole"
                if (sig == expectedSignature && servers.isNotEmpty()) {
                    val chosen = servers[reconnectAttempt % servers.size]
                    connectWebSocketInternal(appContext, chosen, topics, isSpareRole, sig, onPingReceived)
                }
            }
        }
    }

    private fun processNtfyEventLine(
        context: Context,
        vault: KeystoreVault,
        line: String,
        secretKey: String,
        isSpareRole: Boolean,
        onPingReceived: ((String) -> Unit)?
    ) {
        val eventJson = runCatching { JSONObject(line) }.getOrNull() ?: return
        val eventType = eventJson.optString("event")
        if (eventType != "message") return

        val ntfyMsgId = eventJson.optString("id")
        val ntfyTime = eventJson.optLong("time", 0L)
        if (ntfyTime > vault.lastNtfyCursorSec) {
            vault.lastNtfyCursorSec = ntfyTime
        }
        if (ntfyMsgId.isNotBlank() && !seenNtfyIds.add(ntfyMsgId)) {
            return
        }
        if (seenNtfyIds.size > 300) {
            val iter = seenNtfyIds.iterator()
            if (iter.hasNext()) {
                iter.next()
                iter.remove()
            }
        }

        val cipher = eventJson.optString("message")
        if (cipher.isBlank()) return
        val payloadJson = AesGcmCrypto.decryptJson(cipher, secretKey).getOrNull() ?: return
        val msgType = payloadJson.optString("t")
        val myDeviceId = vault.getOrCreateDeviceId(vault.deviceRole)
        val fromDeviceId = payloadJson.optString("from")

        when (msgType) {
            "ping" -> {
                if (isSpareRole && fromDeviceId != myDeviceId) {
                    val pingId = payloadJson.optString("id")
                    if (pingId.isNotBlank() && handledPingIds.add(pingId)) {
                        val ageMs = System.currentTimeMillis() - payloadJson.optLong("ts", 0L)
                        if (ageMs <= 90_000L) {
                            if (onPingReceived != null) {
                                onPingReceived.invoke(pingId)
                            } else {
                                val appCtx = context.applicationContext
                                repoScope.launch {
                                    val freshVault = KeystoreVault(appCtx)
                                    publishBeacon(
                                        context = appCtx,
                                        vault = freshVault,
                                        networkLabel = RelayForegroundService.resolveCurrentNetworkLabel(appCtx),
                                        relayArmed = RelayForegroundService.computeSpareArmed(appCtx, freshVault),
                                        online = true,
                                        pongForPingId = pingId,
                                        forceImmediate = true
                                    )
                                }
                            }
                        }
                    }
                }
            }

            "beacon", "pong" -> {
                val health = parsePeerHealth(payloadJson)
                if (health.role == DeviceRole.SPARE_TRANSMITTER) {
                    val existing = _spareHealth.value
                    if (existing == null || health.lastHeartbeatMs >= existing.lastHeartbeatMs) {
                        _spareHealth.value = health
                    }
                } else if (health.role == DeviceRole.MAIN_RECEIVER) {
                    val existing = _mainHealth.value
                    if (existing == null || health.lastHeartbeatMs >= existing.lastHeartbeatMs) {
                        _mainHealth.value = health
                    }
                }
                if (msgType == "pong") {
                    val pingId = payloadJson.optString("id")
                    if (pingId.isNotBlank()) {
                        _latestPong.value = pingId to System.currentTimeMillis()
                    }
                }
            }

            "otp" -> {
                if (isSpareRole) return
                val docId = payloadJson.optString("id").ifBlank { ntfyMsgId }
                val expireAtMs = payloadJson.optLong("expAt", System.currentTimeMillis() + vault.ttlMinutes * 60_000L)
                val now = System.currentTimeMillis()
                if (docId.isBlank() || expireAtMs <= now || vault.isOtpSeenOrBurned(docId, now)) {
                    return
                }

                val sender = payloadJson.optString("sender", "Unknown")
                val body = payloadJson.optString("body", "")
                val otp = payloadJson.optString("otp", "").takeIf { it.isNotBlank() }
                val sim = payloadJson.optString("sim", "SIM")
                val subId = payloadJson.optInt("subId", -1)
                val rxAt = payloadJson.optLong("rxAt", now)

                val item = DecryptedOtpItem(
                    docId = docId,
                    sender = sender,
                    body = body,
                    extractedOtp = otp,
                    simLabel = sim,
                    receivedAtMs = rxAt,
                    expireAtMs = expireAtMs
                )
                val inserted = vault.saveOrUpdateInboxOtp(item, now)
                if (inserted) {
                    _activeOtps.value = vault.getActiveInboxOtps(now)
                    AuraRelayNotificationHelper.showOtpNotification(
                        context = context.applicationContext,
                        docId = docId,
                        payload = OtpSecretPayload(sender, body, otp, sim, subId, rxAt),
                        ttlMinutes = ((expireAtMs - now) / 60_000L).toInt().coerceAtLeast(1)
                    )
                    vault.appendDiagnostic(
                        DiagnosticLogEntry(
                            timestampMs = now,
                            event = "OTP Received",
                            detail = "$sender • ${otp ?: "Message"}",
                            success = true
                        )
                    )
                }
            }
        }
    }

    private fun parsePeerHealth(json: JSONObject): PeerDeviceHealth {
        return PeerDeviceHealth(
            deviceId = json.optString("from"),
            role = DeviceRole.fromStorage(json.optString("role")),
            deviceName = json.optString("name", "Android Device"),
            networkType = json.optString("net", "Online"),
            batteryPct = json.optInt("bat", -1),
            lastHeartbeatMs = json.optLong("ts", System.currentTimeMillis()),
            simLabel = json.optString("sim", ""),
            online = json.optBoolean("online", true),
            relayArmed = json.optBoolean("armed", false),
            socketConnected = json.optBoolean("ws", true),
            keyFingerprint = json.optString("fp", "")
        )
    }

    private fun readBatteryPercent(context: Context): Int {
        return runCatching {
            val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
            if (level >= 0 && scale > 0) (level * 100) / scale else -1
        }.getOrDefault(-1)
    }

    fun friendlyNetworkError(err: Throwable): String {
        val msg = err.message.orEmpty()
        return when {
            msg.contains("UnknownHost", ignoreCase = true) ||
                msg.contains("Unable to resolve host", ignoreCase = true) ->
                "Relay server unreachable — check internet"
            msg.contains("429") -> "Daily relay quota reached (HTTP 429)"
            msg.contains("timeout", ignoreCase = true) -> "Relay connection timed out"
            msg.isNotBlank() -> msg
            else -> "Relay network error"
        }
    }
}
