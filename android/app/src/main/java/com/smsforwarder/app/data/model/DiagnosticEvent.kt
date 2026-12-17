package com.smsforwarder.app.data.model

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Privacy-safe operational telemetry record.
 * Never stores or logs OTP codes, SMS message bodies, or SMTP credentials.
 */
data class DiagnosticEvent(
    val id: String = java.util.UUID.randomUUID().toString(),
    val timestamp: Long = System.currentTimeMillis(),
    val eventType: EventType,
    val summary: String,
    val maskedSender: String? = null,
    val isError: Boolean = false
) {
    enum class EventType {
        SMS_DETECTED,
        PARSED,
        OTP_MATCHED,
        NON_OTP_SKIPPED,
        ENCRYPTED,
        EMAIL_DISPATCHED,
        EMAIL_SENT,
        EMAIL_FAILURE,
        SENT_SUCCESS,
        SENT_FAILURE,
        DELIVERY_CONFIRMED,
        DELIVERY_FAILED,
        STATE_CHANGED,
        ERROR
    }

    val formattedTime: String
        get() = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(timestamp))

    companion object {
        fun maskPhoneNumber(number: String?): String {
            if (number.isNullOrBlank()) return "Unknown"
            val trimmed = number.trim()
            if (trimmed.contains("@")) {
                val parts = trimmed.split("@")
                val user = parts[0]
                val domain = parts.getOrElse(1) { "" }
                return if (user.length > 3) "${user.take(3)}***@$domain" else "***@$domain"
            }
            return if (trimmed.length > 5) {
                "${trimmed.take(3)}***${trimmed.takeLast(2)}"
            } else {
                "***"
            }
        }
    }
}
