package com.smsforwarder.app.forwarding

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Standardized SMS forwarding message formatter using thread-safe java.time DateTimeFormatter.
 * Strictly preserves Unicode, emojis, multiline text, and verification tokens.
 */
object MessageFormatter {

    private val DATE_FORMATTER: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.US)
            .withZone(ZoneId.systemDefault())

    fun format(
        sender: String,
        timestampMillis: Long,
        body: String
    ): String {
        val formattedDate = DATE_FORMATTER.format(Instant.ofEpochMilli(timestampMillis))

        return buildString(body.length + 96) {
            append("Forwarded SMS\n")
            append("Original sender: ")
            append(sender.trim())
            append("\nReceived: ")
            append(formattedDate)
            append("\nMessage:\n")
            append(body)
        }
    }
}
