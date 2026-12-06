package com.aura.relay.data

/**
 * Pure Kotlin readiness & bidirectional peer connection evaluator.
 * Tuned for low-overhead event-driven + 25-minute keepalive beacons over ntfy.
 */
object ReadinessEvaluator {

    const val SPARE_FRESH_MS = 35 * 60_000L
    const val SPARE_STALE_MS = 90 * 60_000L
    const val MAIN_FRESH_MS = 35 * 60_000L

    fun evaluateSpareState(spare: PeerDeviceHealth?, nowMs: Long): PeerLinkState {
        if (spare == null || !spare.online || spare.lastHeartbeatMs <= 0L) return PeerLinkState.OFFLINE
        val ageMs = (nowMs - spare.lastHeartbeatMs).coerceAtLeast(0L)
        return when {
            ageMs <= SPARE_FRESH_MS && spare.relayArmed -> PeerLinkState.CONNECTED
            ageMs <= SPARE_STALE_MS -> PeerLinkState.STALE
            else -> PeerLinkState.OFFLINE
        }
    }

    fun evaluateMainState(main: PeerDeviceHealth?, nowMs: Long): PeerLinkState {
        if (main == null || !main.online || main.lastHeartbeatMs <= 0L) return PeerLinkState.OFFLINE
        val ageMs = (nowMs - main.lastHeartbeatMs).coerceAtLeast(0L)
        return when {
            ageMs <= MAIN_FRESH_MS -> PeerLinkState.CONNECTED
            ageMs <= SPARE_STALE_MS -> PeerLinkState.STALE
            else -> PeerLinkState.OFFLINE
        }
    }

    fun evaluatePairReadiness(
        isSpareRole: Boolean,
        myKeyFingerprint: String,
        localPermissionsOk: Boolean,
        hasSelectedSim: Boolean,
        localNotificationsOk: Boolean,
        spare: PeerDeviceHealth?,
        main: PeerDeviceHealth?,
        nowMs: Long
    ): PairReadiness {
        val spareState = evaluateSpareState(spare, nowMs)
        val mainState = evaluateMainState(main, nowMs)
        val hasLocalKey = myKeyFingerprint.isNotBlank()

        val spareKeyOk = spare != null && spare.keyFingerprint.isNotBlank()
        val mainKeyOk = main != null && main.keyFingerprint.isNotBlank()
        val keysMatch = hasLocalKey && spareKeyOk && mainKeyOk &&
            spare.keyFingerprint == myKeyFingerprint &&
            main.keyFingerprint == myKeyFingerprint

        val checks = if (isSpareRole) {
            listOf(
                SetupCheckItem("key", "Pairing Key", hasLocalKey, if (hasLocalKey) myKeyFingerprint else "REQUIRED"),
                SetupCheckItem("sim", "Target SIM", hasSelectedSim, if (hasSelectedSim) "ACTIVE" else "SELECT"),
                SetupCheckItem("perms", "SMS Permissions", localPermissionsOk, if (localPermissionsOk) "GRANTED" else "REQUIRED"),
                SetupCheckItem(
                    "main",
                    "Receiver",
                    mainState == PeerLinkState.CONNECTED,
                    when (mainState) {
                        PeerLinkState.CONNECTED -> "ONLINE"
                        PeerLinkState.STALE -> "STANDBY"
                        PeerLinkState.OFFLINE -> "OFFLINE"
                    }
                ),
                SetupCheckItem(
                    "match",
                    "Key Sync",
                    keysMatch,
                    when {
                        keysMatch -> "MATCHED"
                        !hasLocalKey || !mainKeyOk -> "PENDING"
                        else -> "MISMATCH"
                    }
                )
            )
        } else {
            listOf(
                SetupCheckItem("key", "Pairing Key", hasLocalKey, if (hasLocalKey) myKeyFingerprint else "REQUIRED"),
                SetupCheckItem("notif", "Alerts", localNotificationsOk, if (localNotificationsOk) "ACTIVE" else "ENABLE"),
                SetupCheckItem(
                    "spare",
                    "Sender",
                    spareState == PeerLinkState.CONNECTED,
                    when (spareState) {
                        PeerLinkState.CONNECTED -> "ONLINE"
                        PeerLinkState.STALE -> "STANDBY"
                        PeerLinkState.OFFLINE -> "OFFLINE"
                    }
                ),
                SetupCheckItem(
                    "match",
                    "Key Sync",
                    keysMatch,
                    when {
                        keysMatch -> "MATCHED"
                        !hasLocalKey || !spareKeyOk -> "PENDING"
                        else -> "MISMATCH"
                    }
                )
            )
        }

        val localOk = if (isSpareRole) {
            hasLocalKey && hasSelectedSim && localPermissionsOk
        } else {
            hasLocalKey && localNotificationsOk
        }

        val ready = checks.all { it.passed }
        val banner = when {
            ready -> "CONNECTED"
            !keysMatch && spareKeyOk && mainKeyOk -> "KEY MISMATCH"
            !localOk -> "SETUP REQUIRED"
            isSpareRole && mainState != PeerLinkState.CONNECTED -> "AWAITING RECEIVER"
            !isSpareRole && spareState == PeerLinkState.STALE -> "SENDER STANDBY"
            !isSpareRole && spareState == PeerLinkState.OFFLINE -> "AWAITING SENDER"
            else -> "SYNCING"
        }

        return PairReadiness(
            isReady = ready,
            spareState = spareState,
            mainState = mainState,
            keysMatch = keysMatch,
            bannerTitle = banner,
            checks = checks
        )
    }

    fun formatAge(lastMs: Long, nowMs: Long): String {
        if (lastMs <= 0L) return "Never"
        val diffSec = ((nowMs - lastMs) / 1000L).coerceAtLeast(0L)
        return when {
            diffSec < 60L -> "Just now"
            diffSec < 3600L -> "${diffSec / 60L}m ago"
            else -> "${diffSec / 3600L}h ago"
        }
    }
}
