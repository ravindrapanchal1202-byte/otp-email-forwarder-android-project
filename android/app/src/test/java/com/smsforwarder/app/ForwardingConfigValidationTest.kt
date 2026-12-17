package com.smsforwarder.app

import com.smsforwarder.app.data.model.ForwardingConfig
import com.smsforwarder.app.data.model.SmtpEmailConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ForwardingConfigValidationTest {

    private val validTestKey = "a1b2c3d4e5f60718293a4b5c6d7e8f90112233445566778899aabbccddeeff00"

    @Test
    fun testStaticDestinationEmailIsLocked() {
        val config = ForwardingConfig(sharedKeyHex = validTestKey)
        assertEquals("panchal.ravindra@yahoo.com", config.destinationEmail)
        assertTrue(ForwardingConfig.isValidEmail(config.destinationEmail))
    }

    @Test
    fun testValidAndInvalidEmailAddresses() {
        assertTrue(ForwardingConfig.isValidEmail("panchal.ravindra@yahoo.com"))
        assertTrue(ForwardingConfig.isValidEmail("alerts.security+otp@gmail.com"))
        assertFalse(ForwardingConfig.isValidEmail(""))
        assertFalse(ForwardingConfig.isValidEmail("not-an-email"))
        assertFalse(ForwardingConfig.isValidEmail("+15551234567"))
        // Reject CRLF header injection attempts
        assertFalse(ForwardingConfig.isValidEmail("user@yahoo.com\r\nBcc: attacker@evil.com"))
    }

    @Test
    fun testTrustedSmtpHostAndPortEnforcement() {
        assertTrue(ForwardingConfig.isTrustedSmtpHost("smtp.mail.yahoo.com"))
        assertTrue(ForwardingConfig.isTrustedSmtpHost("smtp.gmail.com"))
        // Block rogue hosts, loopback, and private network addresses
        assertFalse(ForwardingConfig.isTrustedSmtpHost("evil-smtp.attacker.com"))
        assertFalse(ForwardingConfig.isTrustedSmtpHost("127.0.0.1"))
        assertFalse(ForwardingConfig.isTrustedSmtpHost("localhost"))
        assertFalse(ForwardingConfig.isTrustedSmtpHost("192.168.1.1"))

        val insecurePortConfig = SmtpEmailConfig(
            smtpHost = "smtp.mail.yahoo.com",
            smtpPort = 25,
            useSsl = false,
            senderEmail = "panchal.ravindra@yahoo.com",
            appPassword = "sample-app-password-token"
        )
        assertFalse(insecurePortConfig.isConfigured)
    }

    @Test
    fun testAes256KeyValidationAndEmailReadiness() {
        assertFalse(ForwardingConfig.isValidAes256KeyHex(""))
        assertFalse(ForwardingConfig.isValidAes256KeyHex("shortkey"))
        assertFalse(ForwardingConfig.isValidAes256KeyHex("0".repeat(64)))
        assertTrue(ForwardingConfig.isValidAes256KeyHex(validTestKey))

        val unconfigured = ForwardingConfig(
            sharedKeyHex = validTestKey,
            smtpConfig = SmtpEmailConfig(appPassword = "")
        )
        assertFalse(unconfigured.isEmailReady)

        val configured = ForwardingConfig(
            sharedKeyHex = validTestKey,
            smtpConfig = SmtpEmailConfig(
                smtpHost = "smtp.mail.yahoo.com",
                smtpPort = 465,
                useSsl = true,
                senderEmail = "panchal.ravindra@yahoo.com",
                appPassword = "sample-app-password-token"
            )
        )
        assertTrue(configured.isEmailReady)
    }

    @Test
    fun testHeaderSanitizationStripsCrlf() {
        val malicious = "Alert\r\nBcc: attacker@evil.com\nX-Injected: yes"
        val sanitized = ForwardingConfig.sanitizeHeaderValue(malicious)
        assertFalse(sanitized.contains("\r"))
        assertFalse(sanitized.contains("\n"))
    }
}
