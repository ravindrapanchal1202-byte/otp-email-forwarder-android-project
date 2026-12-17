package com.smsforwarder.app.data.model

/**
 * SMTP configuration for authenticating with the user's outgoing mail server (Yahoo/Gmail/Trusted Providers).
 * Credentials are stored locally in hardware-backed EncryptedSharedPreferences and never hardcoded.
 */
data class SmtpEmailConfig(
    val smtpHost: String = "smtp.mail.yahoo.com",
    val smtpPort: Int = 465,
    val useSsl: Boolean = true,
    val senderEmail: String = ForwardingConfig.STATIC_DESTINATION_EMAIL,
    val appPassword: String = ""
) {
    val isConfigured: Boolean
        get() = ForwardingConfig.isTrustedSmtpHost(smtpHost) &&
            smtpPort in ForwardingConfig.ALLOWED_SMTP_PORTS &&
            ForwardingConfig.isValidEmail(senderEmail) &&
            appPassword.isNotBlank() &&
            !ForwardingConfig.containsControlChars(appPassword)
}

/**
 * Immutable configuration and runtime state for OTP Email Forwarding.
 * Destination email is locked statically to panchal.ravindra@yahoo.com.
 * AES-256-GCM end-to-end payload encryption is mandatory (fail-closed) so no email provider
 * or mailbox compromise can expose plaintext OTP codes.
 */
data class ForwardingConfig(
    val destinationEmail: String = STATIC_DESTINATION_EMAIL,
    val isEnabled: Boolean = false,
    val userConsented: Boolean = false,
    val allowOtpEmailForwarding: Boolean = true,
    val encryptionEnabled: Boolean = true,
    val sharedKeyHex: String = "",
    val verifyReceiverSim: Boolean = true,
    val trustedSimIdentifier: String = "",
    val smtpConfig: SmtpEmailConfig = SmtpEmailConfig(),
    val lastReceivedTimestamp: Long = 0L,
    val lastForwardAttemptTimestamp: Long = 0L,
    val lastForwardStatus: String = "Ready to forward encrypted OTP packages to $STATIC_DESTINATION_EMAIL",
    val lastErrorMessage: String? = null
) {
    val isEmailReady: Boolean
        get() = destinationEmail == STATIC_DESTINATION_EMAIL &&
            smtpConfig.isConfigured &&
            isValidAes256KeyHex(sharedKeyHex)

    companion object {
        const val STATIC_DESTINATION_EMAIL = "panchal.ravindra@yahoo.com"

        /** Strictly permit only TLS-capable SMTP submission ports (Implicit SSL 465, Mandatory STARTTLS 587). */
        val ALLOWED_SMTP_PORTS: Set<Int> = setOf(465, 587)

        /** Allowlisted public TLS mail providers to prevent SMTP credential exfiltration to rogue servers. */
        val TRUSTED_SMTP_HOSTS: Set<String> = setOf(
            "smtp.mail.yahoo.com",
            "smtp.gmail.com",
            "smtp-mail.outlook.com",
            "smtp.office365.com",
            "smtp.fastmail.com",
            "smtp.zoho.com",
            "smtp.mail.me.com",
            "smtp.protonmail.ch"
        )

        private val EMAIL_REGEX = Regex("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")
        private val HEX_256_REGEX = Regex("^[0-9a-fA-F]{64}$")

        fun containsControlChars(input: String): Boolean {
            return input.any { it == '\r' || it == '\n' || it.code < 0x20 || it.code == 0x7F }
        }

        fun sanitizeHeaderValue(input: String): String {
            return input.replace(Regex("[\\r\\n\\u0000-\\u001F\\u007F]"), "").trim()
        }

        fun isValidEmail(email: String): Boolean {
            if (containsControlChars(email)) return false
            val cleaned = email.trim()
            return cleaned.length <= 254 && EMAIL_REGEX.matches(cleaned)
        }

        fun isTrustedSmtpHost(host: String): Boolean {
            if (containsControlChars(host)) return false
            val normalized = host.trim().lowercase()
            return normalized in TRUSTED_SMTP_HOSTS
        }

        fun isValidAes256KeyHex(keyHex: String): Boolean {
            val cleaned = keyHex.trim()
            if (!HEX_256_REGEX.matches(cleaned)) return false
            // Reject degenerate all-identical hex keys (e.g., all zeros)
            return cleaned.lowercase().toSet().size >= 4
        }
    }
}
