package com.smsforwarder.app.sms.parser

import android.content.Intent
import android.provider.Telephony
import android.telephony.SmsMessage

data class ParsedSmsMessage(
    val sender: String,
    val body: String,
    val timestampMillis: Long,
    val segmentCount: Int
)

/**
 * High-reliability SMS parser that reconstructs multipart messages,
 * handles Unicode/emoji characters, and extracts metadata.
 */
object SmsMessageParser {

    fun parse(intent: Intent?): ParsedSmsMessage? {
        if (intent == null) return null

        val messages: Array<SmsMessage>? = try {
            Telephony.Sms.Intents.getMessagesFromIntent(intent)
        } catch (e: Exception) {
            null
        }

        if (messages.isNullOrEmpty()) {
            return null
        }

        // Extract sender from the first segment
        val firstMessage = messages[0]
        val sender = firstMessage.displayOriginatingAddress
            ?: firstMessage.originatingAddress
            ?: "Unknown"

        val timestamp = firstMessage.timestampMillis.takeIf { it > 0 } ?: System.currentTimeMillis()

        // Concatenate all multipart segments in sequence
        val bodyBuilder = StringBuilder()
        for (msg in messages) {
            val bodySegment = msg.displayMessageBody ?: msg.messageBody
            if (bodySegment != null) {
                bodyBuilder.append(bodySegment)
            }
        }

        val fullBody = bodyBuilder.toString()
        if (fullBody.isBlank()) {
            return null
        }

        return ParsedSmsMessage(
            sender = sender,
            body = fullBody,
            timestampMillis = timestamp,
            segmentCount = messages.size
        )
    }
}
