package com.smsforwarder.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.smsforwarder.app.data.model.DiagnosticEvent
import com.smsforwarder.app.data.model.ForwardingConfig
import com.smsforwarder.app.data.model.ForwardingState
import com.smsforwarder.app.data.model.SmtpEmailConfig
import com.smsforwarder.app.data.repository.DiagnosticRepository
import com.smsforwarder.app.data.repository.PreferencesRepository
import com.smsforwarder.app.forwarding.ForwardingEngine
import com.smsforwarder.app.permissions.PermissionManager
import com.smsforwarder.app.security.AndroidCryptoEngine
import com.smsforwarder.app.sms.parser.ParsedSmsMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class MainUiState(
    val forwardingState: ForwardingState = ForwardingState.UNCONFIGURED,
    val config: ForwardingConfig = ForwardingConfig(),
    val hasReceivePermission: Boolean = false,
    val hasInternetPermission: Boolean = false,
    val hasNetworkConnection: Boolean = false,
    val hasTelephonyHardware: Boolean = true,
    val isOtpPolicyDialogOpen: Boolean = false,
    val isSmtpDialogOpen: Boolean = false,
    val isVaultDialogOpen: Boolean = false,
    val isDiagnosticsOpen: Boolean = false,
    val isTestRunning: Boolean = false,
    val testOutcomeMessage: String? = null,
    val decryptOutput: String? = null,
    val decryptError: String? = null
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val context = application.applicationContext
    private val prefsRepo = PreferencesRepository.getInstance(context)
    private val diagRepo = DiagnosticRepository.getInstance()
    private val permissionManager = PermissionManager(context)
    private val engine = ForwardingEngine.getInstance(context)

    private val _dialogState = MutableStateFlow(DialogStateHolder())

    val uiState: StateFlow<MainUiState> = combine(
        engine.engineState,
        prefsRepo.configFlow,
        _dialogState
    ) { state, config, dialogs ->
        MainUiState(
            forwardingState = state,
            config = config,
            hasReceivePermission = permissionManager.hasReceiveSmsPermission(),
            hasInternetPermission = permissionManager.hasInternetPermission(),
            hasNetworkConnection = permissionManager.hasActiveNetworkConnection(),
            hasTelephonyHardware = permissionManager.hasTelephonyHardware(),
            isOtpPolicyDialogOpen = dialogs.isOtpPolicyOpen,
            isSmtpDialogOpen = dialogs.isSmtpOpen,
            isVaultDialogOpen = dialogs.isVaultOpen,
            isDiagnosticsOpen = dialogs.isDiagOpen,
            isTestRunning = dialogs.isTestRunning,
            testOutcomeMessage = dialogs.testOutcome,
            decryptOutput = dialogs.decryptOutput,
            decryptError = dialogs.decryptError
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = MainUiState()
    )

    val diagnosticEvents: StateFlow<List<DiagnosticEvent>> = diagRepo.eventsFlow

    init {
        refreshStatus()
    }

    fun refreshStatus() {
        engine.refreshState()
    }

    fun openSmtpDialog() {
        _dialogState.value = _dialogState.value.copy(isSmtpOpen = true)
    }

    fun closeSmtpDialog() {
        _dialogState.value = _dialogState.value.copy(isSmtpOpen = false)
    }

    fun saveSmtpConfig(smtp: SmtpEmailConfig) {
        val cleaned = smtp.copy(
            smtpHost = smtp.smtpHost.trim().lowercase(),
            senderEmail = ForwardingConfig.sanitizeHeaderValue(smtp.senderEmail),
            appPassword = smtp.appPassword.trim()
        )
        val saved = prefsRepo.saveSmtpConfig(cleaned)
        if (saved) {
            prefsRepo.updateForwardingOutcome(
                status = "Encrypted SMTP settings saved (${cleaned.smtpHost}:${cleaned.smtpPort})",
                errorMessage = null
            )
            closeSmtpDialog()
        } else {
            prefsRepo.updateForwardingOutcome(
                status = "SMTP Settings Rejected",
                errorMessage = "Use a trusted TLS SMTP host (Yahoo, Gmail, Outlook, Fastmail, Zoho, iCloud) on port 465 or 587."
            )
        }
        engine.refreshState()
    }

    fun wipeSmtpSecret() {
        prefsRepo.clearSecrets()
        closeSmtpDialog()
        engine.refreshState()
        diagRepo.log(
            type = DiagnosticEvent.EventType.STATE_CHANGED,
            summary = "Stored SMTP App Password wiped and forwarding paused."
        )
    }

    fun openVaultDialog() {
        _dialogState.value = _dialogState.value.copy(
            isVaultOpen = true,
            decryptOutput = null,
            decryptError = null
        )
    }

    fun closeVaultDialog() {
        _dialogState.value = _dialogState.value.copy(
            isVaultOpen = false,
            decryptOutput = null,
            decryptError = null
        )
    }

    fun saveVaultSettings(keyHex: String, verifySim: Boolean, simId: String) {
        val saved = prefsRepo.setEncryptionSettings(keyHex, verifySim, simId)
        if (saved) {
            diagRepo.log(
                type = DiagnosticEvent.EventType.STATE_CHANGED,
                summary = "AES-256-GCM Vault key & SIM binding settings saved."
            )
            engine.refreshState()
        }
    }

    fun rotateVaultKey(): String {
        val newKey = AndroidCryptoEngine.generateRandomKeyHex()
        val current = prefsRepo.getConfig()
        prefsRepo.setEncryptionSettings(newKey, current.verifyReceiverSim, current.trustedSimIdentifier)
        diagRepo.log(
            type = DiagnosticEvent.EventType.STATE_CHANGED,
            summary = "Rotated 256-bit AES Vault key."
        )
        engine.refreshState()
        return newKey
    }

    fun decryptEmailPackage(envelope: String, keyHex: String, simIdentifier: String) {
        val result = AndroidCryptoEngine.decrypt(
            encryptedPayload = envelope,
            keyHex = keyHex,
            currentDeviceSimIdentifier = simIdentifier.ifBlank { null },
            boundRecipientEmail = ForwardingConfig.STATIC_DESTINATION_EMAIL
        )
        _dialogState.value = if (result.success) {
            _dialogState.value.copy(decryptOutput = result.plaintext, decryptError = null)
        } else {
            _dialogState.value.copy(decryptOutput = null, decryptError = result.errorMessage)
        }
    }

    fun openOtpPolicyDialog() {
        _dialogState.value = _dialogState.value.copy(isOtpPolicyOpen = true)
    }

    fun closeOtpPolicyDialog() {
        _dialogState.value = _dialogState.value.copy(isOtpPolicyOpen = false)
    }

    fun confirmEnableWithOtpPolicy(allowOtpEmail: Boolean) {
        closeOtpPolicyDialog()
        val result = engine.enableForwarding(allowOtpEmail)
        if (result.isFailure) {
            prefsRepo.updateForwardingOutcome(
                status = "Enable Failed",
                errorMessage = result.exceptionOrNull()?.message
            )
        }
    }

    fun stopForwarding() {
        engine.stopForwarding()
    }

    fun openDiagnostics() {
        _dialogState.value = _dialogState.value.copy(isDiagOpen = true)
    }

    fun closeDiagnostics() {
        _dialogState.value = _dialogState.value.copy(isDiagOpen = false)
    }

    fun clearDiagnostics() {
        diagRepo.clear()
    }

    fun runTestOtpSimulation() {
        viewModelScope.launch(Dispatchers.IO) {
            _dialogState.value = _dialogState.value.copy(isTestRunning = true, testOutcome = null)
            val mockMessage = ParsedSmsMessage(
                sender = "BANK-VERIFY",
                body = "Your verification OTP code is 492817. Valid for 5 minutes. Do not share.",
                timestampMillis = System.currentTimeMillis(),
                segmentCount = 1
            )
            val handled = engine.processIncomingSms(mockMessage)
            _dialogState.value = _dialogState.value.copy(
                isTestRunning = false,
                testOutcome = if (handled) {
                    "Encrypted test OTP emailed to ${ForwardingConfig.STATIC_DESTINATION_EMAIL}."
                } else {
                    "Test OTP blocked or failed. Check SMTP config & Diagnostics."
                }
            )
        }
    }

    private data class DialogStateHolder(
        val isOtpPolicyOpen: Boolean = false,
        val isSmtpOpen: Boolean = false,
        val isVaultOpen: Boolean = false,
        val isDiagOpen: Boolean = false,
        val isTestRunning: Boolean = false,
        val testOutcome: String? = null,
        val decryptOutput: String? = null,
        val decryptError: String? = null
    )
}
