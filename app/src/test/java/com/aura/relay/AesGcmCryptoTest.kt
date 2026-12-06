package com.aura.relay

import com.aura.relay.crypto.AesGcmCrypto
import com.aura.relay.crypto.OtpSecretPayload
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AesGcmCryptoTest {

    @Test
    fun generateRandomKeyProducesValid256BitBase64Key() {
        val code = AesGcmCrypto.generatePairingCode()
        assertEquals(8, code.length)
        val formatted = AesGcmCrypto.formatPairingCode(code)
        assertEquals(9, formatted.length)
        assertEquals('-', formatted[4])
        val key = AesGcmCrypto.parseKeyInput(formatted).getOrThrow()
        assertTrue(key.isNotBlank())
    }

    @Test
    fun encryptAndDecryptRoundtripWithRandomKey() {
        val code = AesGcmCrypto.generatePairingCode()
        val key = AesGcmCrypto.parseKeyInput(code).getOrThrow()
        val payload = OtpSecretPayload(
            sender = "SBIINB",
            body = "Your OTP is 651209 for login.",
            extractedOtp = "651209",
            simLabel = "SIM 2 • Jio",
            subscriptionId = 2,
            receivedAtMs = 1_764_850_000_000L
        )

        val cipher1 = AesGcmCrypto.encryptPayload(payload, key).getOrThrow()
        val cipher2 = AesGcmCrypto.encryptPayload(payload, key).getOrThrow()

        assertNotEquals(cipher1, cipher2)
        assertTrue(cipher1.startsWith("v1:"))

        val decrypted = AesGcmCrypto.decryptPayload(cipher1, key).getOrThrow()
        assertEquals("651209", decrypted.extractedOtp)
        assertEquals("SBIINB", decrypted.sender)
        assertEquals("SIM 2 • Jio", decrypted.simLabel)
    }

    @Test
    fun wrongKeyFailsAuthenticationTag() {
        val keyA = AesGcmCrypto.parseKeyInput(AesGcmCrypto.generatePairingCode()).getOrThrow()
        val keyB = AesGcmCrypto.parseKeyInput(AesGcmCrypto.generatePairingCode()).getOrThrow()
        val payload = OtpSecretPayload("AUTH", "Code 1234", "1234", "SIM 1", 1, 100L)

        val cipher = AesGcmCrypto.encryptPayload(payload, keyA).getOrThrow()
        val result = AesGcmCrypto.decryptPayload(cipher, keyB)
        assertTrue(result.isFailure)
    }

    @Test
    fun passphraseAndTopicDerivationIsDeterministicAcrossDevices() {
        val key1 = AesGcmCrypto.parseKeyInput("k7m9-p2xq").getOrThrow()
        val qrUri = AesGcmCrypto.toQrUri("K7M9P2XQ", "https://notify.example.com/")
        val parsed = AesGcmCrypto.parsePairUri(qrUri).getOrThrow()

        assertEquals(key1, parsed.normalizedKey)
        assertEquals("K7M9P2XQ", parsed.normalizedCode)
        assertEquals("https://notify.example.com", parsed.serverUrl)

        val topic1 = AesGcmCrypto.deriveTopicBase(key1)
        val topic2 = AesGcmCrypto.deriveTopicBase(parsed.normalizedKey)
        assertEquals(topic1, topic2)
        assertTrue(topic1.startsWith("ar2-"))

        val otherTopic = AesGcmCrypto.deriveTopicBase(AesGcmCrypto.parseKeyInput("4829abcd").getOrThrow())
        assertNotEquals(topic1, otherTopic)
    }

    @Test
    fun qrUriRoundTripsPrimaryAndBackupServers() {
        val uri = AesGcmCrypto.toQrUri(
            pairingCodeOrKey = "K7M9P2XQ",
            serverUrl = "https://ntfy.sh",
            backupServerUrl = "backup.relay.example.com/"
        )
        val parsed = AesGcmCrypto.parsePairUri(uri).getOrThrow()
        assertEquals("K7M9P2XQ", parsed.normalizedCode)
        assertEquals(null, parsed.serverUrl)
        assertEquals("https://backup.relay.example.com", parsed.backupServerUrl)
        assertEquals(null, AesGcmCrypto.normalizeOptionalServerUrl("   "))
    }
}
