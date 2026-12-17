package com.smsforwarder.app.security

import java.util.regex.Pattern

data class OtpClassification(
    val isOtpOrFinancial: Boolean,
    val matchedKeywords: List<String>,
    val extractedCode: String? = null
)

/**
 * Intelligent regex and heuristic rule classifier for detecting OTP, 2FA,
 * bank debit/credit notifications, and transaction verifications.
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

    private val CODE_PATTERN = Pattern.compile("\\b(?:\\d{4,8}|[A-Z0-9]{6,8})\\b", Pattern.CASE_INSENSITIVE)
    private val URGENCY_PATTERN = Pattern.compile("(valid for|expires in|within \\d+ min|do not share|never share)", Pattern.CASE_INSENSITIVE)
    private val FINANCIAL_PATTERN = Pattern.compile("(credited|debited|balance|transaction|atm|wire|usd|inr|eur|\\$|\\₹)", Pattern.CASE_INSENSITIVE)

    fun classify(sender: String, body: String): OtpClassification {
        val combined = "$sender $body".lowercase()
        val matched = KEYWORDS.filter { combined.contains(it) }

        val codeMatcher = CODE_PATTERN.matcher(body)
        val extractedCode = if (codeMatcher.find()) codeMatcher.group() else null

        val hasUrgency = URGENCY_PATTERN.matcher(body).find()
        val hasFinancial = FINANCIAL_PATTERN.matcher(body).find()

        val isOtp = (matched.size >= 2) || (matched.isNotEmpty() && extractedCode != null) || (hasUrgency && extractedCode != null)
        val isFinancialAlert = hasFinancial && (matched.isNotEmpty() || extractedCode != null)

        val isOtpOrFinancial = isOtp || isFinancialAlert

        return OtpClassification(
            isOtpOrFinancial = isOtpOrFinancial,
            matchedKeywords = matched,
            extractedCode = extractedCode
        )
    }
}
