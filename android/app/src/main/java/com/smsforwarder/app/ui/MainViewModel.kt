package com.smsforwarder.app.ui

import android.app.Activity
import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.smsforwarder.app.data.model.DiagnosticEvent
import com.smsforwarder.app.data.model.ForwardingConfig
import com.smsforwarder.app.data.model.ForwardingState
import com.smsforwarder.app.data.repository.DiagnosticRepository
import com.smsforwarder.app.data.repository.PreferencesRepository
import com.smsforwarder.app.forwarding.ForwardingEngine
import com.smsforwarder.app.permissions.AppPermission
import com.smsforwarder.app.permissions.PermissionManager
import com.smsforwarder.app.permissions.PermissionSnapshot
import com.smsforwarder.app.security.AndroidCryptoEngine
import com.smsforwarder.app.sms.parser.ParsedSmsMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class AppTab {
    HOME,
    PERMISSIONS,
    VAULT,
    ABOUT
}

data class MainUiState(
    val currentTab: AppTab = AppTab.HOME,
    val showFirstLaunchOnboarding: Boolean = false,
    val forwardingState: ForwardingState = ForwardingState.UNCONFIGURED,
    val config: ForwardingConfig = ForwardingConfig(),
    val permissionSnapshot: PermissionSnapshot = PermissionSnapshot(
        items = emptyList(),
        hasTelephonyHardware = true,
        hasReadySim = true
    ),
    val isOtpPolicyDialogOpen: Boolean = false,
    val isTestRunning: Boolean = false,
    val isActionBusy: Boolean = false,
    val statusBannerMessage: String? = null,
    val statusBannerIsError: Boolean = false,
    val decryptOutput: String? = null,
    val decryptError: String? = null
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val context = application.applicationContext
    private val prefsRepo = PreferencesRepository.getInstance(context)
    private val diagRepo = DiagnosticRepository.getInstance()
    private val permissionManager = PermissionManager(context)
    private val engine = ForwardingEngine.getInstance(context)

    private val _permissionSnapshot = MutableStateFlow(
        permissionManager.evaluatePermissions(
            activity = null,
            requestedHistory = prefsRepo.getRequestedPermissions()
        )
    )
    private val _navState = MutableStateFlow(
        NavAndUiHolder(
            showOnboarding = !prefsRepo.isOnboardingCompleted() || !permissionManager.hasAllRequiredPermissions()
        )
    )

    val uiState: StateFlow<MainUiState> = combine(
        engine.engineState,
        prefsRepo.configFlow,
        _permissionSnapshot,
        _navState
    ) { state, config, perms, nav ->
        MainUiState(
            currentTab = nav.currentTab,
            showFirstLaunchOnboarding = nav.showOnboarding,
            forwardingState = state,
            config = config,
            permissionSnapshot = perms,
            isOtpPolicyDialogOpen = nav.isOtpPolicyOpen,
            isTestRunning = nav.isTestRunning,
            isActionBusy = nav.isActionBusy,
            statusBannerMessage = nav.bannerMessage,
            statusBannerIsError = nav.bannerIsError,
            decryptOutput = nav.decryptOutput,
            decryptError = nav.decryptError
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

    fun selectTab(tab: AppTab) {
        _navState.value = _navState.value.copy(
            currentTab = tab,
            bannerMessage = null
        )
    }

    fun refreshStatus() {
        engine.refreshState()
    }

    fun refreshPermissions(activity: Activity?) {
        val snapshot = permissionManager.evaluatePermissions(
            activity = activity,
            requestedHistory = prefsRepo.getRequestedPermissions()
        )
        _permissionSnapshot.value = snapshot
        engine.refreshState()

        if (snapshot.allMandatoryGranted && _navState.value.showOnboarding && prefsRepo.isOnboardingCompleted()) {
            _navState.value = _navState.value.copy(showOnboarding = false)
        }
    }

    fun recordPermissionsRequested(permissions: List<String>) {
        prefsRepo.recordPermissionsRequested(permissions)
    }

    fun onPermissionsResult(activity: Activity?, results: Map<String, Boolean>) {
        val snapshot = permissionManager.evaluatePermissions(
            activity = activity,
            requestedHistory = prefsRepo.getRequestedPermissions()
        )
        _permissionSnapshot.value = snapshot
        engine.refreshState()

        val deniedMandatory = results.entries
            .filter { !it.value && (it.key == AppPermission.RECEIVE_SMS.manifestPermission || it.key == AppPermission.SEND_SMS.manifestPermission) }
            .map { it.key }

        if (snapshot.allMandatoryGranted) {
            if (_navState.value.showOnboarding) {
                prefsRepo.markOnboardingCompleted()
                _navState.value = _navState.value.copy(
                    showOnboarding = false,
                    bannerMessage = "Required SMS permissions granted. Ready to enable forwarding.",
                    bannerIsError = false
                )
            } else {
                _navState.value = _navState.value.copy(
                    bannerMessage = "Permissions updated.",
                    bannerIsError = false
                )
            }
        } else if (deniedMandatory.isNotEmpty()) {
            val message = if (snapshot.hasAnyPermanentlyDeniedMandatory) {
                "SMS permission was denied. Tap Open Settings to grant SMS access (on Android 13+, also tap ⋮ -> Allow restricted settings)."
            } else {
                "SMS permissions are required for automatic forwarding. Tap Retry to allow access."
            }
            _navState.value = _navState.value.copy(
                bannerMessage = message,
                bannerIsError = true
            )
            diagRepo.log(
                type = DiagnosticEvent.EventType.ERROR,
                summary = "User denied mandatory SMS permissions (${deniedMandatory.size})",
                isError = true
            )
        }
    }

    fun completeOnboarding() {
        prefsRepo.markOnboardingCompleted()
        _navState.value = _navState.value.copy(
            showOnboarding = false,
            currentTab = AppTab.HOME
        )
    }

    fun getRequestablePermissions(includeOptional: Boolean): Array<String> {
        return permissionManager.getRequestablePermissions(_permissionSnapshot.value, includeOptional)
    }

    fun openOtpPolicyDialog() {
        _navState.value = _navState.value.copy(isOtpPolicyOpen = true)
    }

    fun closeOtpPolicyDialog() {
        _navState.value = _navState.value.copy(isOtpPolicyOpen = false)
    }

    fun confirmEnableWithOtpPolicy(allowOtpSms: Boolean) {
        if (_navState.value.isActionBusy) return
        _navState.value = _navState.value.copy(isActionBusy = true, isOtpPolicyOpen = false)
        val result = engine.enableForwarding(allowOtpSms)
        _navState.value = if (result.isSuccess) {
            _navState.value.copy(
                isActionBusy = false,
                bannerMessage = "SMS forwarding is now active to ${ForwardingConfig.STATIC_DESTINATION_MOBILE}.",
                bannerIsError = false
            )
        } else {
            val msg = result.exceptionOrNull()?.message ?: "Unable to enable SMS forwarding."
            prefsRepo.updateForwardingOutcome(status = "Enable Blocked", errorMessage = msg)
            _navState.value.copy(
                isActionBusy = false,
                bannerMessage = msg,
                bannerIsError = true
            )
        }
    }

    fun updateOtpPolicyOnly(allowOtpSms: Boolean) {
        prefsRepo.setAllowOtpForwarding(allowOtpSms)
        diagRepo.log(
            type = DiagnosticEvent.EventType.STATE_CHANGED,
            summary = if (allowOtpSms) "OTP & bank code forwarding enabled." else "OTP & bank codes blocked (normal SMS only)."
        )
        _navState.value = _navState.value.copy(
            bannerMessage = if (allowOtpSms) "OTP & bank codes will be encrypted and forwarded." else "OTP & bank codes will be blocked.",
            bannerIsError = false
        )
    }

    fun stopForwarding() {
        if (_navState.value.isActionBusy) return
        _navState.value = _navState.value.copy(isActionBusy = true)
        engine.stopForwarding()
        _navState.value = _navState.value.copy(
            isActionBusy = false,
            bannerMessage = "SMS forwarding paused.",
            bannerIsError = false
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
            _navState.value = _navState.value.copy(
                bannerMessage = "Vault key and SIM lock settings saved securely.",
                bannerIsError = false
            )
        } else {
            _navState.value = _navState.value.copy(
                bannerMessage = "Invalid 256-bit key format. Must be 64 high-entropy hex characters.",
                bannerIsError = true
            )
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
        _navState.value = _navState.value.copy(
            bannerMessage = "Generated and sealed a new 256-bit Vault key.",
            bannerIsError = false
        )
        return newKey
    }

    fun decryptSmsPackage(envelope: String, keyHex: String, simIdentifier: String) {
        val result = AndroidCryptoEngine.decrypt(
            encryptedPayload = envelope,
            keyHex = keyHex,
            currentDeviceSimIdentifier = simIdentifier.ifBlank { null },
            boundDestinationNumber = ForwardingConfig.STATIC_DESTINATION_MOBILE
        )
        _navState.value = if (result.success) {
            _navState.value.copy(decryptOutput = result.plaintext, decryptError = null)
        } else {
            _navState.value.copy(decryptOutput = null, decryptError = result.errorMessage)
        }
    }

    fun clearDiagnostics() {
        diagRepo.clear()
        _navState.value = _navState.value.copy(
            bannerMessage = "Activity log cleared.",
            bannerIsError = false
        )
    }

    fun runTestSmsForwardSimulation() {
        if (_navState.value.isTestRunning) return
        viewModelScope.launch(Dispatchers.IO) {
            _navState.update { it.copy(isTestRunning = true, bannerMessage = null) }
            val mockMessage = ParsedSmsMessage(
                sender = "TEST-FORWARD",
                body = "Encrypted SMS forwarding connectivity test from your Android device.",
                timestampMillis = System.currentTimeMillis(),
                segmentCount = 1
            )
            val handled = engine.processIncomingSms(mockMessage)
            _navState.update {
                it.copy(
                    isTestRunning = false,
                    bannerMessage = if (handled) {
                        "Encrypted test SMS sent to ${ForwardingConfig.STATIC_DESTINATION_MOBILE}."
                    } else {
                        "Test SMS could not send. Make sure forwarding is Active and SMS permissions are granted."
                    },
                    bannerIsError = !handled
                )
            }
        }
    }

    private data class NavAndUiHolder(
        val currentTab: AppTab = AppTab.HOME,
        val showOnboarding: Boolean = false,
        val isOtpPolicyOpen: Boolean = false,
        val isTestRunning: Boolean = false,
        val isActionBusy: Boolean = false,
        val bannerMessage: String? = null,
        val bannerIsError: Boolean = false,
        val decryptOutput: String? = null,
        val decryptError: String? = null
    )
}
