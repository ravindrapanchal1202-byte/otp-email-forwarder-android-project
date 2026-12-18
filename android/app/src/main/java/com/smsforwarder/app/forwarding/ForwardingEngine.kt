package com.smsforwarder.app.forwarding

import android.content.Context
import android.util.Log
import com.smsforwarder.app.data.model.DiagnosticEvent
import com.smsforwarder.app.data.model.ForwardingConfig
import com.smsforwarder.app.data.model.ForwardingState
import com.smsforwarder.app.data.repository.DiagnosticRepository
import com.smsforwarder.app.data.repository.PreferencesRepository
import com.smsforwarder.app.notifications.ForwardingNotifier
import com.smsforwarder.app.permissions.PermissionManager
import com.smsforwarder.app.security.AndroidCryptoEngine
import com.smsforwarder.app.security.OtpClassifier
import com.smsforwarder.app.sms.parser.ParsedSmsMessage
import com.smsforwarder.app.telephony.AndroidTelephonyAdapter
import com.smsforwarder.app.telephony.TelephonyAdapter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Hardened Zero-Knowledge Encrypted SMS Forwarding Engine.
 *
 * Security Guarantees:
 * - Strictly forwards outgoing SMS only to hardcoded +919396308530.
 * - Mandatory AES-256-GCM encryption (SEC-SMS-V2) before SMS dispatch — plaintext forwarding blocked.
 * - Loop prevention drops SMS originating from +919396308530 or already wrapped in SEC-SMS-V2.
 * - Explicit OTP policy enforcement: forwards OTP/bank messages only if user consented;
 *   if user denied OTP forwarding, only non-OTP normal SMS are encrypted & forwarded.
 */
class ForwardingEngine(
    private val context: Context,
    private val prefsRepo: PreferencesRepository = PreferencesRepository.getInstance(context),
    private val diagRepo: DiagnosticRepository = DiagnosticRepository.getInstance(),
    private val permissionManager: PermissionManager = PermissionManager(context),
    private val telephonyAdapter: TelephonyAdapter = AndroidTelephonyAdapter(context),
    private val duplicateDetector: DuplicateDetector = DuplicateDetector(),
    private val notifier: ForwardingNotifier? = null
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

        if (!config.isForwardingReady) {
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
    fun enableForwarding(allowOtpSms: Boolean): Result<Unit> {
        if (!prefsRepo.hasSecureStore()) {
            return Result.failure(IllegalStateException("Encrypted storage is unavailable on this device."))
        }

        val config = prefsRepo.getConfig()
        if (!ForwardingConfig.isValidAes256KeyHex(config.sharedKeyHex)) {
            return Result.failure(IllegalStateException("A valid 256-bit encryption key is required."))
        }

        when (val permResult = permissionManager.validatePrerequisites()) {
            PermissionManager.ValidationResult.HardwareUnsupported ->
                return Result.failure(IllegalStateException("This device does not support cellular SMS telephony."))
            is PermissionManager.ValidationResult.MissingPermissions ->
                return Result.failure(IllegalStateException("Grant SMS permissions first (${permResult.permissions.size} missing)."))
            PermissionManager.ValidationResult.Valid -> Unit
        }

        prefsRepo.setAllowOtpForwarding(allowOtpSms)
        prefsRepo.setUserConsented(true)
        prefsRepo.setEnabled(true)
        isStopping.set(false)

        val scopeLabel = if (allowOtpSms) "OTP + Normal SMS" else "Normal SMS Only (OTPs Blocked)"
        diagRepo.log(
            type = DiagnosticEvent.EventType.STATE_CHANGED,
            summary = "Encrypted SMS forwarding enabled -> ${ForwardingConfig.STATIC_DESTINATION_MOBILE} ($scopeLabel)",
            rawSender = ForwardingConfig.STATIC_DESTINATION_MOBILE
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
            summary = "SMS forwarding paused by user."
        )

        refreshState()
    }

    fun processIncomingSms(message: ParsedSmsMessage): Boolean {
        diagRepo.log(
            type = DiagnosticEvent.EventType.SMS_DETECTED,
            summary = "Incoming SMS received (${message.segmentCount} part(s))",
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
                summary = "Ignored SMS: Forwarding is paused",
                rawSender = message.sender
            )
            return false
        }

        // Loop Prevention Gate
        if (ForwardingConfig.isSameMobileNumber(message.sender, ForwardingConfig.STATIC_DESTINATION_MOBILE) ||
            message.body.trim().startsWith(AndroidCryptoEngine.ENVELOPE_PREFIX_V2 + ":")
        ) {
            diagRepo.log(
                type = DiagnosticEvent.EventType.SECURITY_FILTERED,
                summary = "Loop protection: Dropped message from destination or already encrypted envelope",
                rawSender = message.sender
            )
            return false
        }

        // Gate 1: OTP / Bank Security Code policy gate
        val classification = OtpClassifier.classify(message.sender, message.body)
        if (classification.isOtpOrFinancial) {
            if (!config.allowOtpForwarding) {
                diagRepo.log(
                    type = DiagnosticEvent.EventType.SECURITY_FILTERED,
                    summary = "Blocked OTP / bank security SMS: OTP forwarding is turned off",
                    rawSender = message.sender
                )
                return false
            }
            diagRepo.log(
                type = DiagnosticEvent.EventType.OTP_MATCHED,
                summary = "OTP / Security SMS authorized by user policy",
                rawSender = message.sender
            )
        } else {
            diagRepo.log(
                type = DiagnosticEvent.EventType.NON_OTP_MATCHED,
                summary = "Standard SMS queued for encrypted forwarding",
                rawSender = message.sender
            )
        }

        // Gate 2: Mandatory AES-256 key & permissions check
        if (!ForwardingConfig.isValidAes256KeyHex(config.sharedKeyHex)) {
            diagRepo.log(
                type = DiagnosticEvent.EventType.ERROR,
                summary = "Aborted: Invalid 256-bit encryption key (plaintext SMS forbidden)",
                isError = true
            )
            return false
        }

        if (!permissionManager.hasAllRequiredPermissions()) {
            val msg = "SMS permissions revoked. Open SMS Forwarder to re-grant RECEIVE_SMS & SEND_SMS."
            diagRepo.log(
                type = DiagnosticEvent.EventType.ERROR,
                summary = msg,
                isError = true
            )
            prefsRepo.updateForwardingOutcome(
                receivedTimestamp = message.timestampMillis,
                status = "Paused — Permissions Missing",
                errorMessage = msg
            )
            notifier?.notifyAlert("SMS Permissions Required", msg)
            refreshState()
            return false
        }

        // Gate 3: Privacy-preserving SHA-256 Deduplication filter
        if (duplicateDetector.isDuplicate(message.sender, message.body, message.timestampMillis)) {
            diagRepo.log(
                type = DiagnosticEvent.EventType.PARSED,
                summary = "Dropped duplicate SMS broadcast",
                rawSender = message.sender
            )
            return false
        }

        // Gate 4: Mandatory AES-256-GCM Encryption (Zero plaintext fallback)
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
                boundDestinationNumber = ForwardingConfig.STATIC_DESTINATION_MOBILE
            )
        } catch (e: Exception) {
            Log.e(TAG, "Encryption failure: ${e.javaClass.simpleName}")
            diagRepo.log(
                type = DiagnosticEvent.EventType.ERROR,
                summary = "Aborted: Encryption failed; plaintext dispatch refused",
                isError = true
            )
            return false
        }

        diagRepo.log(
            type = DiagnosticEvent.EventType.ENCRYPTED,
            summary = "SMS payload encrypted (SEC-SMS-V2 AES-256-GCM) before cellular dispatch"
        )

        if (!prefsRepo.getConfig().isEnabled || isStopping.get()) {
            return false
        }

        val result = telephonyAdapter.sendSms(
            destination = ForwardingConfig.STATIC_DESTINATION_MOBILE,
            messageText = encrypted.formattedSmsPayload
        )

        return when (result) {
            is TelephonyAdapter.SendResult.Submitted -> {
                prefsRepo.updateForwardingOutcome(
                    receivedTimestamp = message.timestampMillis,
                    attemptTimestamp = System.currentTimeMillis(),
                    status = "Encrypted SMS forwarded (${result.partCount} part(s)) to ${ForwardingConfig.STATIC_DESTINATION_MOBILE}",
                    errorMessage = null
                )
                diagRepo.log(
                    type = DiagnosticEvent.EventType.SENT_SUCCESS,
                    summary = "Encrypted SMS submitted (${result.partCount} part(s))",
                    rawSender = ForwardingConfig.STATIC_DESTINATION_MOBILE
                )
                true
            }
            is TelephonyAdapter.SendResult.Failed -> {
                prefsRepo.updateForwardingOutcome(
                    receivedTimestamp = message.timestampMillis,
                    attemptTimestamp = System.currentTimeMillis(),
                    status = "SMS Forwarding Failed",
                    errorMessage = result.reason
                )
                diagRepo.log(
                    type = DiagnosticEvent.EventType.SENT_FAILURE,
                    summary = result.reason,
                    rawSender = ForwardingConfig.STATIC_DESTINATION_MOBILE,
                    isError = true
                )
                notifier?.notifyAlert("SMS Forwarding Failed", result.reason)
                false
            }
        }
    }

    companion object {
        private const val TAG = "ForwardingEngine"

        @Volatile
        private var instance: ForwardingEngine? = null

        fun getInstance(context: Context): ForwardingEngine {
            return instance ?: synchronized(this) {
                val appContext = context.applicationContext
                instance ?: ForwardingEngine(
                    context = appContext,
                    notifier = ForwardingNotifier(appContext)
                ).also { instance = it }
            }
        }
    }
}
