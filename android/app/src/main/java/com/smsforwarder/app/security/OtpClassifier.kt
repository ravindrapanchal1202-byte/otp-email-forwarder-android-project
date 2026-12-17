package com.smsforwarder.app.security

data class OtpClassification(
    val isOtpOrFinancial: Boolean,
    val matchedKeywords: List<String>,
    val extractedCode: String? = null
)

/**
 * Single-pass precompiled Regex classifier for detecting OTP, 2FA,
 * bank debit/credit notifications, and transaction verifications with minimal allocations.
 */
object OtpClassifier {

    private val KEYWORDS = listOf(
        "otp", "verification code", "security code", "passcode", "one time password",
        "one-time password", "auth code", "authorization code", "2fa", "mfa",
        "pin", "login code", "confirmation code", "temporary password", "valid for",
        "expires in", "do not share", "never share", "secret code", "bank",
        "credited", "debited", "txn", "transaction", "atm", "card ending",
        "acct ending", "account ending", "upi", "cvv", "wire transfer"
    )

    // Precompiled single-pass regex replaces 31 sequential String.contains() scans
    private val KEYWORD_REGEX = Regex(
        KEYWORDS.joinToString("|") { Regex.escape(it) },
        RegexOption.IGNORE_CASE
    )
    private val CODE_REGEX = Regex("\\b(?:\\d{4,8}|[A-Z0-9]{6,8})\\b", RegexOption.IGNORE_CASE)
    private val URGENCY_REGEX = Regex("(valid for|expires in|within \\d+ min|do not share|never share)", RegexOption.IGNORE_CASE)
    private val FINANCIAL_REGEX = Regex("(credited|debited|balance|transaction|atm|wire|usd|inr|eur|\\$|\\₹)", RegexOption.IGNORE_CASE)

    fun classify(sender: String, body: String): OtpClassification {
        val combined = "$sender $body"
        val matched = KEYWORD_REGEX.findAll(combined)
            .map { it.value.lowercase() }
            .distinct()
            .toList()

        val extractedCode = CODE_REGEX.find(body)?.value
        val hasUrgency = URGENCY_REGEX.containsMatchIn(body)
        val hasFinancial = FINANCIAL_REGEX.containsMatchIn(body)

        val isOtp = (matched.size >= 2) ||
            (matched.isNotEmpty() && extractedCode != null) ||
            (hasUrgency && extractedCode != null)
        val isFinancialAlert = hasFinancial && (matched.isNotEmpty() || extractedCode != null)

        return OtpClassification(
            isOtpOrFinancial = isOtp || isFinancialAlert,
            matchedKeywords = matched,
            extractedCode = extractedCode
        )
    }
}
