package com.aura.relay.sms

/**
 * Smart OTP detector, spam filter, and 4-8 digit verification code extractor.
 */
object OtpFilterEngine {

    private val defaultKeywords = listOf(
        "otp", "one time", "one-time", "verification", "verify", "code",
        "passcode", "pin", "mpin", "2fa", "auth", "security code", "cvv",
        "txn", "transaction", "login", "sign in", "signin", "confirm"
    )

    private val promoRejectWords = listOf(
        "unsubscribe", "mega sale", "% off", "flat rs", "cashback offer",
        "win prize", "shop now", "book now", "limited period offer", "coupon"
    )

    // Matches 4 to 8 digit codes, optionally prefixed like G-123456 or split like 123-456
    private val googlePrefixedPattern = Regex("""\bG-(\d{6})\b""")
    private val split6Pattern = Regex("""\b(\d{3})[\s-](\d{3})\b""")
    private val contextOtpPattern = Regex(
        """(?i)(?:otp|code|pin|mpin|passcode|verification|verify|auth|is|:)\s*(?:is|:|-)?\s*(\d{4,8})\b"""
    )
    private val genericDigitsPattern = Regex("""(?<!\+)\b(\d{4,8})\b""")

    data class FilterEvaluation(
        val shouldForward: Boolean,
        val extractedOtp: String?,
        val reason: String
    )

    fun evaluate(
        messageBody: String,
        filterEnabled: Boolean,
        customKeywordsCsv: String
    ): FilterEvaluation {
        val normalized = messageBody.trim()
        if (normalized.isEmpty()) {
            return FilterEvaluation(false, null, "Empty message")
        }

        val extracted = extractOtpCode(normalized)
        if (!filterEnabled) {
            return FilterEvaluation(true, extracted, "Filter disabled (Forward all on target SIM)")
        }

        val lower = normalized.lowercase()
        val extraKeywords = customKeywordsCsv
            .split(",")
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }

        val allKeywords = (defaultKeywords + extraKeywords).distinct()
        val matchedKeyword = allKeywords.firstOrNull { kw ->
            Regex("""\b${Regex.escape(kw)}\b""").containsMatchIn(lower) || lower.contains(kw)
        }

        val looksPromotional = promoRejectWords.any { lower.contains(it) }
        val hasStrongOtpKeyword = matchedKeyword != null && matchedKeyword != "pin" && matchedKeyword != "code"
        if (looksPromotional && !hasStrongOtpKeyword) {
            return FilterEvaluation(false, null, "Blocked promotional SMS")
        }

        if (matchedKeyword != null && extracted != null) {
            return FilterEvaluation(true, extracted, "Matched '$matchedKeyword' + code $extracted")
        }

        if (matchedKeyword != null && (matchedKeyword == "otp" || matchedKeyword == "verification" || matchedKeyword == "passcode")) {
            return FilterEvaluation(true, extracted, "Matched high-confidence keyword '$matchedKeyword'")
        }

        if (extracted != null && (lower.contains("do not share") || lower.contains("valid for") || lower.contains("expires"))) {
            return FilterEvaluation(true, extracted, "Matched security warning + code $extracted")
        }

        return FilterEvaluation(false, extracted, "No OTP keyword + 4-8 digit code match")
    }

    fun extractOtpCode(messageBody: String): String? {
        googlePrefixedPattern.find(messageBody)?.let {
            return it.groupValues[1]
        }
        contextOtpPattern.find(messageBody)?.let {
            val candidate = it.groupValues[1]
            if (!looksLikeYearOrDate(candidate, messageBody)) return candidate
        }
        split6Pattern.find(messageBody)?.let {
            return it.groupValues[1] + it.groupValues[2]
        }
        val candidates = genericDigitsPattern.findAll(messageBody)
            .map { it.groupValues[1] }
            .filterNot { looksLikeYearOrDate(it, messageBody) }
            .filterNot { looksLikeMaskedAccountOrAmount(it, messageBody) }
            .toList()

        // Prefer 6-digit codes first, then 4, 5, 7, 8
        return candidates.firstOrNull { it.length == 6 }
            ?: candidates.firstOrNull { it.length == 4 }
            ?: candidates.firstOrNull()
    }

    private fun looksLikeYearOrDate(digits: String, fullText: String): Boolean {
        if (digits.length == 4 && digits.toIntOrNull() in 2020..2035) {
            // If explicitly preceded by OTP/code/pin, still allow it; otherwise treat as year
            val idx = fullText.indexOf(digits)
            if (idx > 0 && fullText[idx - 1] in listOf('/', '-')) return true
        }
        return false
    }

    private fun looksLikeMaskedAccountOrAmount(digits: String, fullText: String): Boolean {
        val idx = fullText.indexOf(digits)
        if (idx <= 0) return false
        val before = fullText.substring(maxOf(0, idx - 4), idx).lowercase()
        return before.endsWith("xx") || before.endsWith("**") || before.contains("rs.") || before.contains("inr")
    }
}
