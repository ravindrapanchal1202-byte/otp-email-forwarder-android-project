package com.smsforwarder.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smsforwarder.app.BuildConfig
import com.smsforwarder.app.data.model.DiagnosticEvent
import com.smsforwarder.app.data.model.ForwardingConfig
import com.smsforwarder.app.data.model.ForwardingState
import com.smsforwarder.app.ui.theme.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val SHORT_TIME_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("HH:mm:ss", Locale.getDefault())
        .withZone(ZoneId.systemDefault())

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    viewModel: MainViewModel,
    onRequestPermissions: (Array<String>) -> Unit,
    onOpenAppSettings: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsState()
    val diagEvents by viewModel.diagnosticEvents.collectAsState()

    if (uiState.showFirstLaunchOnboarding) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("Setup Permissions", fontWeight = FontWeight.Bold) },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background
                    )
                )
            }
        ) { paddingValues ->
            PermissionOnboardingScreen(
                isFirstLaunch = true,
                snapshot = uiState.permissionSnapshot,
                bannerMessage = uiState.statusBannerMessage,
                bannerIsError = uiState.statusBannerIsError,
                onRequestPermissions = onRequestPermissions,
                onOpenAppSettings = onOpenAppSettings,
                onContinue = { viewModel.completeOnboarding() },
                modifier = Modifier.padding(paddingValues)
            )
        }
        return
    }

    // Predictive-back compliant: return to Home from secondary tabs
    BackHandler(enabled = uiState.currentTab != AppTab.HOME) {
        viewModel.selectTab(AppTab.HOME)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Sms,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = when (uiState.currentTab) {
                                AppTab.HOME -> "SMS Forwarder"
                                AppTab.PERMISSIONS -> "Permissions"
                                AppTab.VAULT -> "Vault & Rules"
                                AppTab.ABOUT -> "Activity & About"
                            },
                            fontWeight = FontWeight.Bold,
                            fontSize = 20.sp
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = uiState.currentTab == AppTab.HOME,
                    onClick = { viewModel.selectTab(AppTab.HOME) },
                    icon = { Icon(Icons.Default.Home, contentDescription = "Home") },
                    label = { Text("Home") }
                )
                NavigationBarItem(
                    selected = uiState.currentTab == AppTab.PERMISSIONS,
                    onClick = { viewModel.selectTab(AppTab.PERMISSIONS) },
                    icon = {
                        BadgedBox(
                            badge = {
                                if (!uiState.permissionSnapshot.allMandatoryGranted) {
                                    Badge { Text("!") }
                                }
                            }
                        ) {
                            Icon(Icons.Default.VerifiedUser, contentDescription = "Permissions")
                        }
                    },
                    label = { Text("Access") }
                )
                NavigationBarItem(
                    selected = uiState.currentTab == AppTab.VAULT,
                    onClick = { viewModel.selectTab(AppTab.VAULT) },
                    icon = { Icon(Icons.Default.VpnKey, contentDescription = "Vault & Settings") },
                    label = { Text("Vault") }
                )
                NavigationBarItem(
                    selected = uiState.currentTab == AppTab.ABOUT,
                    onClick = { viewModel.selectTab(AppTab.ABOUT) },
                    icon = { Icon(Icons.Default.Info, contentDescription = "Activity and About") },
                    label = { Text("About") }
                )
            }
        }
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            when (uiState.currentTab) {
                AppTab.HOME -> HomeTabContent(
                    uiState = uiState,
                    recentEvents = diagEvents.take(3),
                    onEnable = {
                        if (!uiState.permissionSnapshot.allMandatoryGranted) {
                            viewModel.selectTab(AppTab.PERMISSIONS)
                        } else {
                            viewModel.openOtpPolicyDialog()
                        }
                    },
                    onStop = { viewModel.stopForwarding() },
                    onOpenPermissions = { viewModel.selectTab(AppTab.PERMISSIONS) },
                    onOpenVault = { viewModel.selectTab(AppTab.VAULT) },
                    onRunTest = { viewModel.runTestSmsForwardSimulation() }
                )

                AppTab.PERMISSIONS -> PermissionOnboardingScreen(
                    isFirstLaunch = false,
                    snapshot = uiState.permissionSnapshot,
                    bannerMessage = uiState.statusBannerMessage,
                    bannerIsError = uiState.statusBannerIsError,
                    onRequestPermissions = onRequestPermissions,
                    onOpenAppSettings = onOpenAppSettings,
                    onContinue = { viewModel.selectTab(AppTab.HOME) }
                )

                AppTab.VAULT -> VaultAndSettingsTab(
                    uiState = uiState,
                    onSaveSettings = { key, verifySim, simId ->
                        viewModel.saveVaultSettings(key, verifySim, simId)
                    },
                    onRotateKey = { viewModel.rotateVaultKey() },
                    onUpdateOtpPolicy = { viewModel.updateOtpPolicyOnly(it) },
                    onDecrypt = { envelope, key, simId ->
                        viewModel.decryptSmsPackage(envelope, key, simId)
                    }
                )

                AppTab.ABOUT -> AboutAndActivityTab(
                    events = diagEvents,
                    onClearLog = { viewModel.clearDiagnostics() }
                )
            }
        }
    }

    if (uiState.isOtpPolicyDialogOpen) {
        OtpSmsConsentDialog(
            destinationNumber = ForwardingConfig.STATIC_DESTINATION_MOBILE,
            onDismiss = { viewModel.closeOtpPolicyDialog() },
            onAllowOtp = { viewModel.confirmEnableWithOtpPolicy(true) },
            onDenyOtp = { viewModel.confirmEnableWithOtpPolicy(false) }
        )
    }
}

@Composable
private fun HomeTabContent(
    uiState: MainUiState,
    recentEvents: List<DiagnosticEvent>,
    onEnable: () -> Unit,
    onStop: () -> Unit,
    onOpenPermissions: () -> Unit,
    onOpenVault: () -> Unit,
    onRunTest: () -> Unit
) {
    val isEnabled = uiState.forwardingState == ForwardingState.ENABLED
    val mandatoryGranted = uiState.permissionSnapshot.allMandatoryGranted

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Primary Status Hero Card
        Card(
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier
                .fillMaxWidth()
                .border(
                    1.5.dp,
                    if (isEnabled) SuccessGreen else MaterialTheme.colorScheme.outline,
                    RoundedCornerShape(14.dp)
                )
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "STATUS",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = Slate400
                    )
                    val (label, bg) = when {
                        !uiState.permissionSnapshot.hasTelephonyHardware -> "NO SIM HARDWARE" to ErrorRed
                        !mandatoryGranted -> "PERMISSIONS NEEDED" to WarningAmber
                        isEnabled -> "ACTIVE" to SuccessGreen
                        else -> "PAUSED" to Slate700
                    }
                    Box(
                        modifier = Modifier
                            .background(bg, RoundedCornerShape(6.dp))
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = label,
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                Column {
                    Text(text = "Forwarding To (Locked)", fontSize = 12.sp, color = Slate400)
                    Spacer(modifier = Modifier.height(2.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = "Locked destination",
                            tint = SuccessGreen,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = ForwardingConfig.STATIC_DESTINATION_MOBILE,
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text(text = "Message Scope", fontSize = 11.sp, color = Slate400)
                        Text(
                            text = if (uiState.config.allowOtpForwarding) "OTP + Normal SMS" else "Normal SMS Only",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(text = "Encryption", fontSize = 11.sp, color = Slate400)
                        Text(
                            text = "AES-256-GCM",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = PrimaryBlue
                        )
                    }
                }

                Text(
                    text = uiState.config.lastForwardStatus,
                    fontSize = 12.sp,
                    color = Slate400
                )
            }
        }

        if (!uiState.statusBannerMessage.isNullOrBlank()) {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = if (uiState.statusBannerIsError) ErrorRed.copy(alpha = 0.14f) else PrimaryBlue.copy(alpha = 0.14f)
                ),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (uiState.statusBannerIsError) Icons.Default.ErrorOutline else Icons.Default.Info,
                        contentDescription = null,
                        tint = if (uiState.statusBannerIsError) ErrorRed else PrimaryBlue
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = uiState.statusBannerMessage,
                        fontSize = 12.sp,
                        color = if (uiState.statusBannerIsError) ErrorRed else MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }

        if (!mandatoryGranted) {
            Card(
                colors = CardDefaults.cardColors(containerColor = WarningAmber.copy(alpha = 0.15f)),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.Warning, contentDescription = null, tint = WarningAmber)
                    Spacer(modifier = Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("SMS Access Missing", fontWeight = FontWeight.Bold, color = WarningAmber, fontSize = 13.sp)
                        Text("Grant Read & Send SMS permissions to activate forwarding.", fontSize = 12.sp)
                    }
                    TextButton(
                        onClick = onOpenPermissions,
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("Fix")
                    }
                }
            }
        }

        // Primary Action Button
        if (isEnabled) {
            Button(
                onClick = onStop,
                enabled = !uiState.isActionBusy,
                colors = ButtonDefaults.buttonColors(containerColor = ErrorRed),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 54.dp),
                shape = RoundedCornerShape(10.dp)
            ) {
                Icon(Icons.Default.Stop, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Pause SMS Forwarding", fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }
        } else {
            Button(
                onClick = onEnable,
                enabled = !uiState.isActionBusy,
                colors = ButtonDefaults.buttonColors(containerColor = PrimaryBlue),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 54.dp),
                shape = RoundedCornerShape(10.dp)
            ) {
                Icon(Icons.Default.PlayArrow, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Enable SMS Forwarding", fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = onRunTest,
                enabled = !uiState.isTestRunning && isEnabled,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp),
                shape = RoundedCornerShape(10.dp)
            ) {
                if (uiState.isTestRunning) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Sending...", maxLines = 1)
                } else {
                    Icon(Icons.Default.Speed, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Test SMS", maxLines = 1)
                }
            }

            OutlinedButton(
                onClick = onOpenVault,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp),
                shape = RoundedCornerShape(10.dp)
            ) {
                Icon(Icons.Default.LockOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Decrypt SMS", maxLines = 1)
            }
        }

        // Recent Activity Summary (with clean Empty State)
        Text(
            text = "Recent Activity",
            fontWeight = FontWeight.SemiBold,
            fontSize = 14.sp,
            modifier = Modifier.semantics { heading() }
        )

        if (recentEvents.isEmpty()) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "No forwarding activity yet. Enable forwarding to monitor incoming SMS.",
                    fontSize = 12.sp,
                    color = Slate400,
                    modifier = Modifier.padding(14.dp)
                )
            }
        } else {
            recentEvents.forEach { event ->
                DiagnosticRow(event = event)
            }
        }
    }
}

@Composable
private fun VaultAndSettingsTab(
    uiState: MainUiState,
    onSaveSettings: (keyHex: String, verifySim: Boolean, simId: String) -> Unit,
    onRotateKey: () -> String,
    onUpdateOtpPolicy: (Boolean) -> Unit,
    onDecrypt: (envelope: String, keyHex: String, simId: String) -> Unit
) {
    var keyHex by remember(uiState.config.sharedKeyHex) { mutableStateOf(uiState.config.sharedKeyHex) }
    var showKey by remember { mutableStateOf(false) }
    var verifySim by remember(uiState.config.verifyReceiverSim) { mutableStateOf(uiState.config.verifyReceiverSim) }
    var simId by remember(uiState.config.trustedSimIdentifier) { mutableStateOf(uiState.config.trustedSimIdentifier) }
    var envelopeInput by remember { mutableStateOf("") }
    var showRotateConfirm by remember { mutableStateOf(false) }

    val isKeyValid = ForwardingConfig.isValidAes256KeyHex(keyHex)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (!uiState.statusBannerMessage.isNullOrBlank()) {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = if (uiState.statusBannerIsError) ErrorRed.copy(alpha = 0.14f) else SuccessGreen.copy(alpha = 0.14f)
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = uiState.statusBannerMessage,
                    fontSize = 12.sp,
                    color = if (uiState.statusBannerIsError) ErrorRed else SuccessGreen,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        // OTP Policy Toggle Card
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Forward OTP & Bank Codes", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    Text(
                        text = if (uiState.config.allowOtpForwarding) {
                            "Enabled: OTP/bank SMS and normal SMS are encrypted & forwarded."
                        } else {
                            "Blocked: Sensitive OTP/bank SMS are skipped; normal SMS only."
                        },
                        fontSize = 12.sp,
                        color = Slate400
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Switch(
                    checked = uiState.config.allowOtpForwarding,
                    onCheckedChange = { onUpdateOtpPolicy(it) }
                )
            }
        }

        // AES-256 Key & SIM Lock Card
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("AES-256 Encryption Key (Hardware Sealed)", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Text(
                    text = "This screen is screenshot-protected with FLAG_SECURE. Share this 64-character key securely only with the +919396308530 receiver device.",
                    fontSize = 11.sp,
                    color = Slate400
                )
                OutlinedTextField(
                    value = keyHex,
                    onValueChange = { keyHex = it.trim() },
                    label = { Text("256-Bit Vault Key (64 Hex Chars)") },
                    isError = !isKeyValid,
                    visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        autoCorrectEnabled = false
                    ),
                    trailingIcon = {
                        IconButton(onClick = { showKey = !showKey }) {
                            Icon(
                                imageVector = if (showKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = if (showKey) "Hide Vault Key" else "Show Vault Key"
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = verifySim, onCheckedChange = { verifySim = it })
                    Text("Bind SMS packages with keyed HMAC-SHA256 SIM lock", fontSize = 12.sp)
                }

                if (verifySim) {
                    OutlinedTextField(
                        value = simId,
                        onValueChange = { simId = it },
                        label = { Text("Receiver SIM Identifier (Optional)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { showRotateConfirm = true },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                    ) {
                        Text("Rotate Key", fontSize = 12.sp)
                    }
                    Button(
                        enabled = isKeyValid,
                        onClick = { onSaveSettings(keyHex, verifySim, simId) },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                    ) {
                        Text("Save Settings", fontSize = 12.sp)
                    }
                }
            }
        }

        // SMS Vault Decryptor Card
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Decrypt Received SMS", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                OutlinedTextField(
                    value = envelopeInput,
                    onValueChange = { envelopeInput = it },
                    label = { Text("Paste SEC-SMS-V2:... SMS") },
                    maxLines = 4,
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    enabled = isKeyValid && envelopeInput.isNotBlank(),
                    onClick = { onDecrypt(envelopeInput, keyHex, simId) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                ) {
                    Text("Verify & Decrypt SMS")
                }

                if (uiState.decryptOutput != null) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = SuccessGreen.copy(alpha = 0.15f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = uiState.decryptOutput,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                } else if (uiState.decryptError != null) {
                    Text(text = uiState.decryptError, fontSize = 12.sp, color = ErrorRed)
                }
            }
        }
    }

    if (showRotateConfirm) {
        AlertDialog(
            onDismissRequest = { showRotateConfirm = false },
            title = { Text("Rotate 256-Bit Key?") },
            text = {
                Text("Rotating generates a brand-new encryption key. Older encrypted SMS packages can only be decrypted with your previous key.")
            },
            confirmButton = {
                Button(onClick = {
                    keyHex = onRotateKey()
                    showRotateConfirm = false
                }) {
                    Text("Rotate Key")
                }
            },
            dismissButton = {
                TextButton(onClick = { showRotateConfirm = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun AboutAndActivityTab(
    events: List<DiagnosticEvent>,
    onClearLog: () -> Unit
) {
    var showClearConfirm by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text("SMS Forwarder v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Text("Locked Destination: ${ForwardingConfig.STATIC_DESTINATION_MOBILE}", fontSize = 12.sp, color = PrimaryBlue)
                Text(
                    text = "Offline cellular architecture: zero internet permission, hardware Android Keystore AES-256-GCM sealing, and no plaintext SMS logging.",
                    fontSize = 12.sp,
                    color = Slate400
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Activity Log (${events.size})",
                fontWeight = FontWeight.SemiBold,
                fontSize = 15.sp,
                modifier = Modifier.semantics { heading() }
            )
            if (events.isNotEmpty()) {
                TextButton(
                    onClick = { showClearConfirm = true },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Clear Log")
                }
            }
        }

        if (events.isEmpty()) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "No activity recorded yet.",
                    color = Slate400,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(16.dp)
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(events, key = { it.id }) { event ->
                    DiagnosticRow(event = event)
                }
            }
        }
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("Clear Activity Log?") },
            text = { Text("This clears the local diagnostic history shown in the app.") },
            confirmButton = {
                Button(onClick = {
                    onClearLog()
                    showClearConfirm = false
                }) {
                    Text("Clear")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun DiagnosticRow(event: DiagnosticEvent) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(8.dp))
            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f), RoundedCornerShape(8.dp))
            .padding(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = event.eventType.name,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = if (event.isError) ErrorRed else PrimaryBlue
            )
            Text(text = event.formattedTime, fontSize = 10.sp, color = Slate400)
        }
        Text(text = event.summary, fontSize = 12.sp)
        if (event.maskedSender != null && event.maskedSender != "Unknown") {
            Text(
                text = "Participant: ${event.maskedSender}",
                fontSize = 10.sp,
                color = Slate400
            )
        }
    }
}

@Composable
private fun OtpSmsConsentDialog(
    destinationNumber: String,
    onDismiss: () -> Unit,
    onAllowOtp: () -> Unit,
    onDenyOtp: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.Security, contentDescription = null, tint = PrimaryBlue) },
        title = { Text("Allow OTP & Bank Security Codes?") },
        text = {
            Column {
                Text(
                    "Choose whether OTP and bank security SMS messages should be encrypted (AES-256-GCM) and forwarded to:\n\n$destinationNumber",
                    fontWeight = FontWeight.Medium
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    "• Allow OTPs: Both OTP/bank security codes and normal SMS are encrypted & forwarded.\n• Deny OTPs: Sensitive OTP/bank messages are blocked; only normal non-OTP SMS are encrypted & forwarded.\n• Plaintext SMS forwarding is permanently blocked.",
                    fontSize = 12.sp,
                    color = Slate400
                )
            }
        },
        confirmButton = {
            Button(onClick = onAllowOtp) {
                Text("Allow OTPs")
            }
        },
        dismissButton = {
            TextButton(onClick = onDenyOtp) {
                Text("Deny OTPs (Normal Only)")
            }
        }
    )
}
