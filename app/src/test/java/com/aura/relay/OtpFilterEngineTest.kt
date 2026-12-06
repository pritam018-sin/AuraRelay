package com.aura.relay

import com.aura.relay.sms.OtpFilterEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OtpFilterEngineTest {

    @Test
    fun matchesStandardBankOtpAndExtractsCode() {
        val sms = "482910 is your One Time Password (OTP) for HDFC NetBanking. Do not share with anyone."
        val res = OtpFilterEngine.evaluate(sms, filterEnabled = true, customKeywordsCsv = "")
        assertTrue(res.shouldForward)
        assertEquals("482910", res.extractedOtp)
    }

    @Test
    fun matchesGooglePrefixedCode() {
        val sms = "G-739204 is your Google verification code."
        val res = OtpFilterEngine.evaluate(sms, filterEnabled = true, customKeywordsCsv = "")
        assertTrue(res.shouldForward)
        assertEquals("739204", res.extractedOtp)
    }

    @Test
    fun blocksPromotionalSpam() {
        val sms = "Mega Sale! Flat 50% OFF on shoes. Use coupon 4590 before midnight. Click to unsubscribe."
        val res = OtpFilterEngine.evaluate(sms, filterEnabled = true, customKeywordsCsv = "")
        assertFalse(res.shouldForward)
    }

    @Test
    fun respectsCustomKeywordWhenFilterEnabled() {
        val sms = "Your AcmeGate token is 918273 valid for 5 mins."
        val res = OtpFilterEngine.evaluate(sms, filterEnabled = true, customKeywordsCsv = "acmegate,token")
        assertTrue(res.shouldForward)
        assertEquals("918273", res.extractedOtp)
    }
}
