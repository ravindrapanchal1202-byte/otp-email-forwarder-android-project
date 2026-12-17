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
    val isDiagnosticsOpen: Boolean = false,
    val isTestRunning: Boolean = false,
    val testOutcomeMessage: String? = null
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val context = application.applicationContext
    private val prefsRepo = PreferencesRepository.getInstance(context)
    private val diagRepo = DiagnosticRepository.getInstance()
    private val permissionManager = PermissionManager(context)
    private val engine = ForwardingEngine.getInstance(context)

    private val _dialogState = MutableStateFlow(
        DialogStateHolder(
            isOtpPolicyOpen = false,
            isSmtpOpen = false,
            isDiagOpen = false,
            isTestRunning = false,
            testOutcome = null
        )
    )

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
            isDiagnosticsOpen = dialogs.isDiagOpen,
            isTestRunning = dialogs.isTestRunning,
            testOutcomeMessage = dialogs.testOutcome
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
        val saved = prefsRepo.saveSmtpConfig(smtp)
        if (saved) {
            prefsRepo.updateForwardingOutcome(
                status = "Encrypted SMTP settings saved (${smtp.smtpHost.trim().lowercase()}:${smtp.smtpPort})",
                errorMessage = null
            )
            closeSmtpDialog()
        } else {
            prefsRepo.updateForwardingOutcome(
                status = "SMTP Settings Rejected",
                errorMessage = "Use a trusted TLS SMTP host (e.g. smtp.mail.yahoo.com or smtp.gmail.com) on port 465 or 587."
            )
        }
        engine.refreshState()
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
                    "Test OTP emailed to ${ForwardingConfig.STATIC_DESTINATION_EMAIL}."
                } else {
                    "Test OTP blocked or failed. Check SMTP config & Diagnostics."
                }
            )
        }
    }

    private data class DialogStateHolder(
        val isOtpPolicyOpen: Boolean,
        val isSmtpOpen: Boolean,
        val isDiagOpen: Boolean,
        val isTestRunning: Boolean,
        val testOutcome: String?
    )
}
