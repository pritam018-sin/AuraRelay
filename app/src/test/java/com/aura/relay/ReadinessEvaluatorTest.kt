package com.aura.relay

import com.aura.relay.data.DeviceRole
import com.aura.relay.data.PeerDeviceHealth
import com.aura.relay.data.PeerLinkState
import com.aura.relay.data.ReadinessEvaluator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadinessEvaluatorTest {

    private val now = 1_764_900_000_000L

    private fun sampleSpare(
        ageMs: Long = 30_000L,
        online: Boolean = true,
        armed: Boolean = true,
        keyFp: String = "AABB1122"
    ) = PeerDeviceHealth(
        deviceId = "spare1",
        role = DeviceRole.SPARE_TRANSMITTER,
        deviceName = "Xiaomi Spare",
        networkType = "Wi-Fi",
        batteryPct = 85,
        lastHeartbeatMs = now - ageMs,
        simLabel = "SIM 2 • Jio",
        online = online,
        relayArmed = armed,
        socketConnected = true,
        keyFingerprint = keyFp
    )

    private fun sampleMain(
        ageMs: Long = 45_000L,
        online: Boolean = true,
        socketConnected: Boolean = true,
        keyFp: String = "AABB1122"
    ) = PeerDeviceHealth(
        deviceId = "main1",
        role = DeviceRole.MAIN_RECEIVER,
        deviceName = "Pixel Main",
        networkType = "Wi-Fi",
        batteryPct = 70,
        lastHeartbeatMs = now - ageMs,
        simLabel = "",
        online = online,
        relayArmed = false,
        socketConnected = socketConnected,
        keyFingerprint = keyFp
    )

    @Test
    fun readyOnlyWhenBothOnlineArmedAndKeysMatch() {
        val res = ReadinessEvaluator.evaluatePairReadiness(
            isSpareRole = false,
            myKeyFingerprint = "AABB1122",
            localPermissionsOk = true,
            hasSelectedSim = true,
            localNotificationsOk = true,
            spare = sampleSpare(),
            main = sampleMain(),
            nowMs = now
        )
        assertTrue(res.isReady)
        assertEquals("CONNECTED", res.bannerTitle)
        assertEquals(PeerLinkState.CONNECTED, res.spareState)
        assertEquals(PeerLinkState.CONNECTED, res.mainState)
        assertTrue(res.keysMatch)
    }

    @Test
    fun showsAwaitingSenderWhenSpareOfflineOrMissing() {
        val res = ReadinessEvaluator.evaluatePairReadiness(
            isSpareRole = false,
            myKeyFingerprint = "AABB1122",
            localPermissionsOk = true,
            hasSelectedSim = true,
            localNotificationsOk = true,
            spare = null,
            main = sampleMain(),
            nowMs = now
        )
        assertFalse(res.isReady)
        assertEquals("AWAITING SENDER", res.bannerTitle)
        assertEquals(PeerLinkState.OFFLINE, res.spareState)
    }

    @Test
    fun detectsStaleSpareWhenHeartbeatOlderThanFreshWindow() {
        val res = ReadinessEvaluator.evaluatePairReadiness(
            isSpareRole = false,
            myKeyFingerprint = "AABB1122",
            localPermissionsOk = true,
            hasSelectedSim = true,
            localNotificationsOk = true,
            spare = sampleSpare(ageMs = 45 * 60_000L),
            main = sampleMain(),
            nowMs = now
        )
        assertFalse(res.isReady)
        assertEquals(PeerLinkState.STALE, res.spareState)
    }

    @Test
    fun detectsKeyMismatchClearly() {
        val res = ReadinessEvaluator.evaluatePairReadiness(
            isSpareRole = false,
            myKeyFingerprint = "AABB1122",
            localPermissionsOk = true,
            hasSelectedSim = true,
            localNotificationsOk = true,
            spare = sampleSpare(keyFp = "DEADBEEF"),
            main = sampleMain(keyFp = "AABB1122"),
            nowMs = now
        )
        assertFalse(res.isReady)
        assertFalse(res.keysMatch)
        assertEquals("KEY MISMATCH", res.bannerTitle)
    }
}
