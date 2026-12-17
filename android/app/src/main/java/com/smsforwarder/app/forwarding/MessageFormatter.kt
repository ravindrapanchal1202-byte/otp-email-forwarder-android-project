package com.smsforwarder.app.forwarding

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Standardized SMS forwarding message formatter.
 * Strictly preserves Unicode, emojis, multiline text, and verification tokens.
 */
object MessageFormatter {

    private const val HEADER_TITLE = "Forwarded SMS"
    private const val HEADER_SENDER = "Original sender:"
    private const val HEADER_RECEIVED = "Received:"
    private const val HEADER_MESSAGE = "Message:"

    fun format(
        sender: String,
        timestampMillis: Long,
        body: String
    ): String {
        val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
        val formattedDate = dateFormat.format(Date(timestampMillis))

        return buildString {
            append(HEADER_TITLE)
            append("\n")
            append(HEADER_SENDER)
            append(" ")
            append(sender.trim())
            append("\n")
            append(HEADER_RECEIVED)
            append(" ")
            append(formattedDate)
            append("\n")
            append(HEADER_MESSAGE)
            append("\n")
            append(body)
        }
    }
}
