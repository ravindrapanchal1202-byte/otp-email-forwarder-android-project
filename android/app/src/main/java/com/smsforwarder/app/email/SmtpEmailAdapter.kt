package com.smsforwarder.app.email

import com.smsforwarder.app.data.model.ForwardingConfig
import com.smsforwarder.app.data.model.SmtpEmailConfig
import com.smsforwarder.app.security.AndroidCryptoEngine
import java.util.Date
import java.util.Properties
import javax.mail.Authenticator
import javax.mail.Message
import javax.mail.PasswordAuthentication
import javax.mail.Session
import javax.mail.Transport
import javax.mail.internet.InternetAddress
import javax.mail.internet.MimeMessage

interface EmailAdapter {
    fun sendOtpEmail(
        smtpConfig: SmtpEmailConfig,
        subject: String,
        body: String,
        recipientEmail: String = ForwardingConfig.STATIC_DESTINATION_EMAIL
    ): SendResult

    sealed class SendResult {
        data class Sent(val recipient: String, val timestampMillis: Long) : SendResult()
        data class Failed(val reason: String, val throwable: Throwable? = null) : SendResult()
    }
}

/**
 * Hardened TLS 1.2/1.3 SMTP Email Transport Adapter.
 * Security invariants enforced fail-closed at the transport boundary:
 *  1. Destination email MUST match locked static recipient (panchal.ravindra@yahoo.com).
 *  2. SMTP host MUST be in the trusted TLS provider allowlist & port MUST be 465 or 587.
 *  3. Plaintext TCP fallback is explicitly disabled (socketFactory.fallback = false, starttls.required = true).
 *  4. Server TLS certificate hostname verification is strictly enforced (checkserveridentity = true).
 *  5. Payload MUST contain an authenticated SEC-SMS-V2 AES-256-GCM ciphertext envelope (no plaintext OTPs).
 *  6. All MIME headers are stripped of CR/LF control characters to prevent SMTP header injection.
 */
class SmtpEmailAdapter : EmailAdapter {

    override fun sendOtpEmail(
        smtpConfig: SmtpEmailConfig,
        subject: String,
        body: String,
        recipientEmail: String
    ): EmailAdapter.SendResult {
        if (!smtpConfig.isConfigured) {
            return EmailAdapter.SendResult.Failed("SMTP configuration is incomplete or uses an untrusted host/port.")
        }

        val normalizedHost = smtpConfig.smtpHost.trim().lowercase()
        if (!ForwardingConfig.isTrustedSmtpHost(normalizedHost)) {
            return EmailAdapter.SendResult.Failed("Security Violation: Untrusted SMTP host blocked.")
        }

        if (smtpConfig.smtpPort !in ForwardingConfig.ALLOWED_SMTP_PORTS) {
            return EmailAdapter.SendResult.Failed("Security Violation: Only TLS SMTP ports 465 or 587 are permitted.")
        }

        val targetEmail = ForwardingConfig.STATIC_DESTINATION_EMAIL
        if (recipientEmail.trim().lowercase() != targetEmail.lowercase()) {
            return EmailAdapter.SendResult.Failed("Security Violation: Recipient must match locked static email.")
        }

        val cleanSender = ForwardingConfig.sanitizeHeaderValue(smtpConfig.senderEmail)
        if (!ForwardingConfig.isValidEmail(cleanSender)) {
            return EmailAdapter.SendResult.Failed("Security Violation: Invalid sender email format.")
        }

        if (ForwardingConfig.containsControlChars(smtpConfig.appPassword)) {
            return EmailAdapter.SendResult.Failed("Security Violation: Invalid control characters in SMTP password.")
        }

        // Fail-closed zero-knowledge guard: refuse to transmit any email body that is not AES-256-GCM encrypted
        if (!body.contains(AndroidCryptoEngine.ENVELOPE_PREFIX_V2 + ":")) {
            return EmailAdapter.SendResult.Failed("Security Violation: Refusing to transmit unencrypted OTP email.")
        }

        val safeSubject = ForwardingConfig.sanitizeHeaderValue(subject)
            .ifBlank { "[Secure Vault] Encrypted Package" }
            .take(120)

        return try {
            val props = Properties().apply {
                put("mail.debug", "false")
                put("mail.smtp.auth", "true")
                put("mail.smtp.host", normalizedHost)
                put("mail.smtp.port", smtpConfig.smtpPort.toString())
                put("mail.smtp.connectiontimeout", "5500")
                put("mail.smtp.timeout", "5500")
                put("mail.smtp.writetimeout", "5500")
                put("mail.smtp.ssl.protocols", "TLSv1.2 TLSv1.3")
                put("mail.smtp.ssl.checkserveridentity", "true")
                put("mail.smtp.socketFactory.fallback", "false")
                put("mail.smtp.quitwait", "false")

                if (smtpConfig.smtpPort == 465) {
                    put("mail.smtp.ssl.enable", "true")
                    put("mail.smtp.socketFactory.port", "465")
                    put("mail.smtp.socketFactory.class", "javax.net.ssl.SSLSocketFactory")
                } else {
                    // Port 587: require STARTTLS upgrade before AUTH or MAIL commands
                    put("mail.smtp.starttls.enable", "true")
                    put("mail.smtp.starttls.required", "true")
                }
            }

            val session = Session.getInstance(props, object : Authenticator() {
                override fun getPasswordAuthentication(): PasswordAuthentication {
                    return PasswordAuthentication(cleanSender, smtpConfig.appPassword)
                }
            })
            session.debug = false

            val mimeMessage = MimeMessage(session).apply {
                setFrom(InternetAddress(cleanSender, "Secure OTP Vault", "UTF-8"))
                setRecipients(Message.RecipientType.TO, InternetAddress.parse(targetEmail, false))
                setSubject(safeSubject, "UTF-8")
                setHeader("Auto-Submitted", "auto-generated")
                setHeader("Sensitivity", "Private")
                setHeader("X-Content-Type-Options", "nosniff")
                sentDate = Date()
                setText(body, "UTF-8")
            }

            Transport.send(mimeMessage)
            EmailAdapter.SendResult.Sent(targetEmail, System.currentTimeMillis())
        } catch (e: Exception) {
            // Return sanitized high-level failure category without echoing raw server/auth transcripts
            val safeCategory = when (e.javaClass.simpleName) {
                "AuthenticationFailedException" -> "SMTP authentication failed. Verify your App Password."
                "MailConnectException", "ConnectException", "UnknownHostException" -> "Could not establish TLS connection to mail server."
                "SSLHandshakeException", "SSLPeerUnverifiedException" -> "TLS certificate verification failed (possible network interception)."
                else -> "Encrypted SMTP delivery failed (${e.javaClass.simpleName})."
            }
            EmailAdapter.SendResult.Failed(reason = safeCategory, throwable = null)
        }
    }
}
