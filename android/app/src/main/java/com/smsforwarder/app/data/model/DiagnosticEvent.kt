package com.smsforwarder.app.data.model

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

/**
 * Privacy-safe operational telemetry record.
 * Uses thread-safe java.time.format.DateTimeFormatter (replaces legacy SimpleDateFormat)
 * and never stores OTP codes, SMS bodies, or SMTP credentials.
 */
data class DiagnosticEvent(
    val id: String = UUID.randomUUID().toString(),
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
        get() = TIME_FORMATTER.format(Instant.ofEpochMilli(timestamp))

    companion object {
        private val TIME_FORMATTER: DateTimeFormatter =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
                .withZone(ZoneId.systemDefault())

        fun maskPhoneNumber(number: String?): String {
            if (number.isNullOrBlank()) return "Unknown"
            val trimmed = number.trim()
            val atIdx = trimmed.indexOf('@')
            if (atIdx >= 0) {
                val user = trimmed.substring(0, atIdx)
                val domain = trimmed.substring(atIdx + 1)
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
