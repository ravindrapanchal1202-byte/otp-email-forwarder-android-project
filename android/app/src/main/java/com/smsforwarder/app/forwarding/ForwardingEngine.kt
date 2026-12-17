package com.smsforwarder.app.forwarding

import android.content.Context
import com.smsforwarder.app.data.model.DiagnosticEvent
import com.smsforwarder.app.data.model.ForwardingConfig
import com.smsforwarder.app.data.model.ForwardingState
import com.smsforwarder.app.data.repository.DiagnosticRepository
import com.smsforwarder.app.data.repository.PreferencesRepository
import com.smsforwarder.app.email.EmailAdapter
import com.smsforwarder.app.email.SmtpEmailAdapter
import com.smsforwarder.app.permissions.PermissionManager
import com.smsforwarder.app.security.AndroidCryptoEngine
import com.smsforwarder.app.security.OtpClassifier
import com.smsforwarder.app.sms.parser.ParsedSmsMessage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Hardened Zero-Knowledge OTP-to-Email Forwarding Engine.
 *
 * Security Guarantees:
 * - Intercepts incoming SMS, strictly filters for OTP & bank security messages.
 * - Mandatory AES-256-GCM encryption (SEC-SMS-V2) before email dispatch — plaintext OTP emails are blocked.
 * - Zero-metadata email subject ("[Secure Vault] Encrypted OTP Package") prevents bank/sender leakage
 *   in inbox previews, mail server headers, or lock-screen notifications.
 * - Fail-closed Keystore & trusted TLS SMTP transport strictly locked to panchal.ravindra@yahoo.com.
 */
class ForwardingEngine(
    private val context: Context,
    private val prefsRepo: PreferencesRepository = PreferencesRepository.getInstance(context),
    private val diagRepo: DiagnosticRepository = DiagnosticRepository.getInstance(),
    private val permissionManager: PermissionManager = PermissionManager(context),
    private val emailAdapter: EmailAdapter = SmtpEmailAdapter(),
    private val duplicateDetector: DuplicateDetector = DuplicateDetector()
) {
    private val isStopping = AtomicBoolean(false)

    private val _engineState = MutableStateFlow(computeCurrentState())
    val engineState: StateFlow<ForwardingState> = _engineState.asStateFlow()

    fun refreshState(): ForwardingState {
        val state = computeCurrentState()
        _engineState.value = state
        return state
    }

    fun computeCurrentState(): ForwardingState {
        if (!prefsRepo.hasSecureStore()) {
            return ForwardingState.BLOCKED
        }

        val config = prefsRepo.getConfig()

        if (!permissionManager.hasTelephonyHardware()) {
            return ForwardingState.BLOCKED
        }

        if (!config.isEmailReady) {
            return ForwardingState.UNCONFIGURED
        }

        if (!permissionManager.hasAllRequiredPermissions()) {
            return ForwardingState.PERMISSIONS_REQUIRED
        }

        if (!config.userConsented) {
            return ForwardingState.READY_TO_ENABLE
        }

        return if (config.isEnabled) {
            ForwardingState.ENABLED
        } else {
            ForwardingState.DISABLED
        }
    }

    @Synchronized
    fun enableForwarding(allowOtpEmail: Boolean): Result<Unit> {
        if (!prefsRepo.hasSecureStore()) {
            return Result.failure(IllegalStateException("Hardware encrypted storage is unavailable."))
        }

        val config = prefsRepo.getConfig()
        if (!config.smtpConfig.isConfigured) {
            return Result.failure(IllegalStateException("Configure a trusted SMTP provider (port 465/587) and App Password first."))
        }

        if (!ForwardingConfig.isValidAes256KeyHex(config.sharedKeyHex)) {
            return Result.failure(IllegalStateException("Valid 256-bit AES encryption key is required."))
        }

        val permResult = permissionManager.validatePrerequisites()
        if (permResult !is PermissionManager.ValidationResult.Valid) {
            return Result.failure(IllegalStateException("Missing required permissions: $permResult"))
        }

        prefsRepo.setAllowOtpEmailForwarding(allowOtpEmail)
        prefsRepo.setUserConsented(true)
        prefsRepo.setEnabled(true)
        isStopping.set(false)

        diagRepo.log(
            type = DiagnosticEvent.EventType.STATE_CHANGED,
            summary = "Zero-knowledge OTP Email forwarding enabled (AES-256-GCM + TLS)",
            rawSender = ForwardingConfig.STATIC_DESTINATION_EMAIL
        )

        refreshState()
        return Result.success(Unit)
    }

    @Synchronized
    fun stopForwarding() {
        isStopping.set(true)
        prefsRepo.setEnabled(false)

        diagRepo.log(
            type = DiagnosticEvent.EventType.STATE_CHANGED,
            summary = "OTP Email forwarding stopped by user."
        )

        refreshState()
    }

    fun processIncomingSms(message: ParsedSmsMessage): Boolean {
        diagRepo.log(
            type = DiagnosticEvent.EventType.SMS_DETECTED,
            summary = "SMS received (${message.segmentCount} part(s))",
            rawSender = message.sender
        )

        if (!prefsRepo.hasSecureStore()) {
            diagRepo.log(
                type = DiagnosticEvent.EventType.ERROR,
                summary = "Aborted: Hardware encrypted storage unavailable",
                isError = true
            )
            return false
        }

        val config = prefsRepo.getConfig()
        if (!config.isEnabled || isStopping.get()) {
            diagRepo.log(
                type = DiagnosticEvent.EventType.PARSED,
                summary = "Ignored SMS: Email forwarding is disabled",
                rawSender = message.sender
            )
            return false
        }

        // Gate 1: OTP / Bank Security Code classification
        val classification = OtpClassifier.classify(message.sender, message.body)
        if (!classification.isOtpOrFinancial) {
            diagRepo.log(
                type = DiagnosticEvent.EventType.NON_OTP_SKIPPED,
                summary = "Skipped non-OTP message (only OTP & bank security messages are emailed)",
                rawSender = message.sender
            )
            return false
        }

        if (!config.allowOtpEmailForwarding) {
            diagRepo.log(
                type = DiagnosticEvent.EventType.PARSED,
                summary = "Blocked OTP message: User denied OTP forwarding policy",
                rawSender = message.sender
            )
            return false
        }

        diagRepo.log(
            type = DiagnosticEvent.EventType.OTP_MATCHED,
            summary = "OTP / Security SMS matched (details withheld from log)",
            rawSender = message.sender
        )

        // Gate 2: Mandatory AES-256 key, SMTP config & Network check
        if (!ForwardingConfig.isValidAes256KeyHex(config.sharedKeyHex)) {
            diagRepo.log(
                type = DiagnosticEvent.EventType.ERROR,
                summary = "Aborted: Missing or invalid 256-bit AES encryption key (plaintext email forbidden)",
                isError = true
            )
            return false
        }

        if (!config.smtpConfig.isConfigured) {
            diagRepo.log(
                type = DiagnosticEvent.EventType.ERROR,
                summary = "Aborted: Trusted SMTP sender credentials not configured",
                isError = true
            )
            return false
        }

        if (!permissionManager.hasActiveNetworkConnection()) {
            prefsRepo.updateForwardingOutcome(
                receivedTimestamp = message.timestampMillis,
                status = "Offline - Email Not Sent",
                errorMessage = "No active internet connection available for SMTP"
            )
            diagRepo.log(
                type = DiagnosticEvent.EventType.EMAIL_FAILURE,
                summary = "Aborted: Device is offline (no internet access)",
                isError = true
            )
            return false
        }

        // Gate 3: Privacy-preserving SHA-256 Deduplication filter
        if (duplicateDetector.isDuplicate(message.sender, message.body, message.timestampMillis)) {
            diagRepo.log(
                type = DiagnosticEvent.EventType.PARSED,
                summary = "Dropped duplicate OTP SMS broadcast",
                rawSender = message.sender
            )
            return false
        }

        // Gate 4: Mandatory AES-256-GCM Encryption (Zero-Knowledge Email Body — NO plaintext fallback)
        val standardText = MessageFormatter.format(
            sender = message.sender,
            timestampMillis = message.timestampMillis,
            body = message.body
        )

        val targetSim = if (config.verifyReceiverSim && config.trustedSimIdentifier.isNotBlank()) {
            config.trustedSimIdentifier
        } else {
            null
        }

        val encrypted = try {
            AndroidCryptoEngine.encrypt(
                plaintext = standardText,
                keyHex = config.sharedKeyHex,
                targetSimIdentifier = targetSim,
                boundRecipientEmail = ForwardingConfig.STATIC_DESTINATION_EMAIL
            )
        } catch (_: Exception) {
            diagRepo.log(
                type = DiagnosticEvent.EventType.ERROR,
                summary = "Aborted: AES-256-GCM encryption failed; plaintext dispatch refused",
                isError = true
            )
            return false
        }

        diagRepo.log(
            type = DiagnosticEvent.EventType.ENCRYPTED,
            summary = "OTP payload encrypted (SEC-SMS-V2 AES-256-GCM) before SMTP dispatch"
        )

        val emailBody = buildString {
            append("Encrypted OTP Vault Package (AES-256-GCM / SEC-SMS-V2)\n")
            append("Decrypt using your private 256-bit key in the Receiver Vault:\n\n")
            append(encrypted.formattedSmsPayload)
        }

        if (!prefsRepo.getConfig().isEnabled || isStopping.get()) {
            return false
        }

        // Zero-metadata email subject: never leaks bank/service sender name in unencrypted email headers
        val subject = ZERO_METADATA_SUBJECT
        diagRepo.log(
            type = DiagnosticEvent.EventType.EMAIL_DISPATCHED,
            summary = "Sending encrypted OTP email via TLS SMTP",
            rawSender = ForwardingConfig.STATIC_DESTINATION_EMAIL
        )

        val result = emailAdapter.sendOtpEmail(
            smtpConfig = config.smtpConfig,
            subject = subject,
            body = emailBody,
            recipientEmail = ForwardingConfig.STATIC_DESTINATION_EMAIL
        )

        return when (result) {
            is EmailAdapter.SendResult.Sent -> {
                prefsRepo.updateForwardingOutcome(
                    receivedTimestamp = message.timestampMillis,
                    attemptTimestamp = result.timestampMillis,
                    status = "Encrypted OTP emailed to ${ForwardingConfig.STATIC_DESTINATION_EMAIL}",
                    errorMessage = null
                )
                diagRepo.log(
                    type = DiagnosticEvent.EventType.EMAIL_SENT,
                    summary = "Encrypted OTP email delivered via TLS SMTP",
                    rawSender = ForwardingConfig.STATIC_DESTINATION_EMAIL
                )
                true
            }
            is EmailAdapter.SendResult.Failed -> {
                prefsRepo.updateForwardingOutcome(
                    receivedTimestamp = message.timestampMillis,
                    attemptTimestamp = System.currentTimeMillis(),
                    status = "Email Delivery Failed",
                    errorMessage = result.reason
                )
                diagRepo.log(
                    type = DiagnosticEvent.EventType.EMAIL_FAILURE,
                    summary = result.reason,
                    rawSender = ForwardingConfig.STATIC_DESTINATION_EMAIL,
                    isError = true
                )
                false
            }
        }
    }

    companion object {
        const val ZERO_METADATA_SUBJECT = "[Secure Vault] Encrypted OTP Package"

        @Volatile
        private var instance: ForwardingEngine? = null

        fun getInstance(context: Context): ForwardingEngine {
            return instance ?: synchronized(this) {
                instance ?: ForwardingEngine(context.applicationContext).also { instance = it }
            }
        }
    }
}
