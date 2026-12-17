package com.smsforwarder.app

import com.smsforwarder.app.forwarding.MessageFormatter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageFormatterTest {

    @Test
    fun testStandardMessageFormatting() {
        val sender = "+1234567890"
        val timestamp = 1792777500000L // 2026-10-23
        val body = "Hello, your verification code is 492019."

        val formatted = MessageFormatter.format(sender, timestamp, body)

        assertTrue(formatted.startsWith("Forwarded SMS\nOriginal sender: +1234567890\nReceived: "))
        assertTrue(formatted.contains("Message:\nHello, your verification code is 492019."))
    }

    @Test
    fun testUnicodeAndEmojiPreservation() {
        val sender = "+919876543210"
        val timestamp = 1792777500000L
        val body = "OTP है 849201. सुरक्षित रहें! 🚀🔐 Welcome: مرحبا"

        val formatted = MessageFormatter.format(sender, timestamp, body)

        assertTrue(formatted.contains("OTP है 849201. सुरक्षित रहें! 🚀🔐 Welcome: مرحبا"))
    }

    @Test
    fun testMultilineFormattingIntegrity() {
        val sender = "BANK_ALERT"
        val timestamp = 1792777500000L
        val body = "Line 1\nLine 2\n\nLine 4 with   spaces"

        val formatted = MessageFormatter.format(sender, timestamp, body)

        assertTrue(formatted.endsWith("Message:\nLine 1\nLine 2\n\nLine 4 with   spaces"))
    }
}
