package com.aura.relay.data

enum class DeviceRole {
    UNSET,
    SPARE_TRANSMITTER,
    MAIN_RECEIVER;

    companion object {
        fun fromStorage(raw: String?): DeviceRole {
            return entries.firstOrNull { it.name == raw } ?: UNSET
        }
    }
}

enum class PeerLinkState {
    CONNECTED,
    STALE,
    OFFLINE
}

data class DecryptedOtpItem(
    val docId: String,
    val sender: String,
    val body: String,
    val extractedOtp: String?,
    val simLabel: String,
    val receivedAtMs: Long,
    val expireAtMs: Long,
    val decryptionError: String? = null
)

data class DiagnosticLogEntry(
    val timestampMs: Long,
    val event: String,
    val detail: String,
    val success: Boolean
)

data class PeerDeviceHealth(
    val deviceId: String,
    val role: DeviceRole,
    val deviceName: String,
    val networkType: String,
    val batteryPct: Int,
    val lastHeartbeatMs: Long,
    val simLabel: String,
    val online: Boolean,
    val relayArmed: Boolean,
    val socketConnected: Boolean,
    val keyFingerprint: String
)

data class PingState(
    val pingId: String? = null,
    val sentAtMs: Long = 0L,
    val pongAtMs: Long? = null,
    val latencyMs: Long? = null,
    val isPending: Boolean = false,
    val timedOut: Boolean = false
)

data class SetupCheckItem(
    val id: String,
    val label: String,
    val passed: Boolean,
    val statusText: String
)

data class PairReadiness(
    val isReady: Boolean,
    val spareState: PeerLinkState,
    val mainState: PeerLinkState,
    val keysMatch: Boolean,
    val bannerTitle: String,
    val checks: List<SetupCheckItem>
)
