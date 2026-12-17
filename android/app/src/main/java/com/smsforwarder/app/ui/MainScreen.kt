package com.smsforwarder.app.ui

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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smsforwarder.app.data.model.DiagnosticEvent
import com.smsforwarder.app.data.model.ForwardingConfig
import com.smsforwarder.app.data.model.ForwardingState
import com.smsforwarder.app.data.model.SmtpEmailConfig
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
    onRequestPermissions: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsState()
    val diagEvents by viewModel.diagnosticEvents.collectAsState()

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Email,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "OTP Email Forwarder",
                            fontWeight = FontWeight.Bold,
                            fontSize = 20.sp
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            StatusCard(uiState = uiState)

            Spacer(modifier = Modifier.height(16.dp))

            if (uiState.forwardingState == ForwardingState.PERMISSIONS_REQUIRED) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = WarningAmber.copy(alpha = 0.15f)),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Warning, contentDescription = null, tint = WarningAmber)
                        Spacer(modifier = Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "Permissions Required",
                                fontWeight = FontWeight.Bold,
                                color = WarningAmber
                            )
                            Text(
                                "RECEIVE_SMS and INTERNET permissions are required to forward encrypted OTPs via email.",
                                fontSize = 12.sp
                            )
                        }
                        TextButton(onClick = onRequestPermissions) {
                            Text("Grant")
                        }
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }

            if (uiState.config.lastErrorMessage != null) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = ErrorRed.copy(alpha = 0.15f)),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = ErrorRed)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = uiState.config.lastErrorMessage ?: "Error",
                            fontSize = 12.sp,
                            color = ErrorRed
                        )
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }

            ControlsSection(
                uiState = uiState,
                onEnable = {
                    if (!uiState.hasReceivePermission) {
                        onRequestPermissions()
                    } else if (!uiState.config.smtpConfig.isConfigured) {
                        viewModel.openSmtpDialog()
                    } else {
                        viewModel.openOtpPolicyDialog()
                    }
                },
                onStop = { viewModel.stopForwarding() },
                onConfigureSmtp = { viewModel.openSmtpDialog() },
                onOpenVault = { viewModel.openVaultDialog() },
                onTest = { viewModel.runTestOtpSimulation() },
                onViewDiagnostics = { viewModel.openDiagnostics() }
            )
        }
    }

    if (uiState.isSmtpDialogOpen) {
        SmtpConfigDialog(
            currentConfig = uiState.config.smtpConfig,
            onDismiss = { viewModel.closeSmtpDialog() },
            onConfirm = { viewModel.saveSmtpConfig(it) },
            onWipeSecret = { viewModel.wipeSmtpSecret() }
        )
    }

    if (uiState.isVaultDialogOpen) {
        VaultAndDecryptorDialog(
            config = uiState.config,
            decryptOutput = uiState.decryptOutput,
            decryptError = uiState.decryptError,
            onDismiss = { viewModel.closeVaultDialog() },
            onSaveSettings = { key, verifySim, simId ->
                viewModel.saveVaultSettings(key, verifySim, simId)
            },
            onRotateKey = { viewModel.rotateVaultKey() },
            onDecrypt = { envelope, key, simId ->
                viewModel.decryptEmailPackage(envelope, key, simId)
            }
        )
    }

    if (uiState.isOtpPolicyDialogOpen) {
        OtpEmailConsentDialog(
            destinationEmail = ForwardingConfig.STATIC_DESTINATION_EMAIL,
            onDismiss = { viewModel.closeOtpPolicyDialog() },
            onAllowOtp = { viewModel.confirmEnableWithOtpPolicy(true) },
            onDenyOtp = { viewModel.confirmEnableWithOtpPolicy(false) }
        )
    }

    if (uiState.isDiagnosticsOpen) {
        DiagnosticsBottomSheet(
            events = diagEvents,
            onDismiss = { viewModel.closeDiagnostics() },
            onClear = { viewModel.clearDiagnostics() }
        )
    }
}

@Composable
private fun StatusCard(uiState: MainUiState) {
    val isEnabled = uiState.forwardingState == ForwardingState.ENABLED

    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier
            .fillMaxWidth()
            .border(
                1.dp,
                if (isEnabled) SuccessGreen else MaterialTheme.colorScheme.outline,
                RoundedCornerShape(12.dp)
            )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "ZERO-KNOWLEDGE OTP EMAIL",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = Slate400
                )
                Box(
                    modifier = Modifier
                        .background(
                            if (isEnabled) SuccessGreen else Slate700,
                            RoundedCornerShape(4.dp)
                        )
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = if (isEnabled) "ENABLED" else "DISABLED",
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Text(text = "Static Destination Email (Locked)", fontSize = 12.sp, color = Slate400)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Lock,
                    contentDescription = null,
                    tint = SuccessGreen,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = ForwardingConfig.STATIC_DESTINATION_EMAIL,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column {
                    Text(text = "TLS SMTP Transport", fontSize = 11.sp, color = Slate400)
                    Text(
                        text = if (uiState.config.smtpConfig.isConfigured) {
                            "${uiState.config.smtpConfig.smtpHost}:${uiState.config.smtpConfig.smtpPort}"
                        } else {
                            "Not configured"
                        },
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(text = "Last Event", fontSize = 11.sp, color = Slate400)
                    val lastEventStr = remember(uiState.config.lastReceivedTimestamp) {
                        if (uiState.config.lastReceivedTimestamp > 0L) {
                            SHORT_TIME_FORMATTER.format(Instant.ofEpochMilli(uiState.config.lastReceivedTimestamp))
                        } else {
                            "None"
                        }
                    }
                    Text(text = lastEventStr, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
            Spacer(modifier = Modifier.height(8.dp))

            Text(text = "Last Forwarding Status", fontSize = 11.sp, color = Slate400)
            Text(
                text = uiState.config.lastForwardStatus,
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun ControlsSection(
    uiState: MainUiState,
    onEnable: () -> Unit,
    onStop: () -> Unit,
    onConfigureSmtp: () -> Unit,
    onOpenVault: () -> Unit,
    onTest: () -> Unit,
    onViewDiagnostics: () -> Unit
) {
    val isEnabled = uiState.forwardingState == ForwardingState.ENABLED

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (isEnabled) {
            Button(
                onClick = onStop,
                colors = ButtonDefaults.buttonColors(containerColor = ErrorRed),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(8.dp)
            ) {
                Icon(Icons.Default.Stop, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Stop OTP Email Forwarding", fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }
        } else {
            Button(
                onClick = onEnable,
                colors = ButtonDefaults.buttonColors(containerColor = PrimaryBlue),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(8.dp)
            ) {
                Icon(Icons.Default.PlayArrow, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Enable OTP Email Forwarding", fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }
        }

        OutlinedButton(
            onClick = onConfigureSmtp,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(8.dp)
        ) {
            Icon(Icons.Default.Settings, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("Configure Email SMTP & App Password")
        }

        OutlinedButton(
            onClick = onOpenVault,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(8.dp)
        ) {
            Icon(Icons.Default.VpnKey, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("AES-256 Vault Key & OTP Decryptor")
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = onTest,
                enabled = !uiState.isTestRunning,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(8.dp)
            ) {
                Icon(Icons.Default.Speed, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Test OTP Email", maxLines = 1)
            }

            OutlinedButton(
                onClick = onViewDiagnostics,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(8.dp)
            ) {
                Icon(Icons.Default.Assessment, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Diagnostics", maxLines = 1)
            }
        }

        if (uiState.testOutcomeMessage != null) {
            Text(
                text = uiState.testOutcomeMessage,
                fontSize = 12.sp,
                color = PrimaryBlue,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
    }
}

@Composable
private fun SmtpConfigDialog(
    currentConfig: SmtpEmailConfig,
    onDismiss: () -> Unit,
    onConfirm: (SmtpEmailConfig) -> Unit,
    onWipeSecret: () -> Unit
) {
    var host by remember(currentConfig) { mutableStateOf(currentConfig.smtpHost) }
    var port by remember(currentConfig) { mutableStateOf(currentConfig.smtpPort.toString()) }
    var sender by remember(currentConfig) { mutableStateOf(currentConfig.senderEmail) }
    var appPassword by remember(currentConfig) { mutableStateOf(currentConfig.appPassword) }

    val parsedPort = port.toIntOrNull() ?: -1
    val isHostValid = ForwardingConfig.isTrustedSmtpHost(host)
    val isPortValid = parsedPort in ForwardingConfig.ALLOWED_SMTP_PORTS
    val isSenderValid = ForwardingConfig.isValidEmail(sender)
    val canSave = isHostValid && isPortValid && isSenderValid && appPassword.isNotBlank()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("SMTP Email Configuration") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "All OTP SMS are encrypted (AES-256-GCM) and sent to locked destination:\n${ForwardingConfig.STATIC_DESTINATION_EMAIL}",
                    fontSize = 12.sp
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = host.equals("smtp.mail.yahoo.com", ignoreCase = true),
                        onClick = { host = "smtp.mail.yahoo.com"; port = "465" },
                        label = { Text("Yahoo", fontSize = 11.sp) }
                    )
                    FilterChip(
                        selected = host.equals("smtp.gmail.com", ignoreCase = true),
                        onClick = { host = "smtp.gmail.com"; port = "587" },
                        label = { Text("Gmail", fontSize = 11.sp) }
                    )
                    FilterChip(
                        selected = host.equals("smtp.office365.com", ignoreCase = true),
                        onClick = { host = "smtp.office365.com"; port = "587" },
                        label = { Text("Outlook", fontSize = 11.sp) }
                    )
                }
                OutlinedTextField(
                    value = host,
                    onValueChange = { host = it },
                    label = { Text("Trusted SMTP Host") },
                    isError = !isHostValid,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        autoCorrectEnabled = false
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = port,
                    onValueChange = { port = it.filter { ch -> ch.isDigit() } },
                    label = { Text("TLS Port (465 SSL or 587 STARTTLS)") },
                    isError = !isPortValid,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = sender,
                    onValueChange = { sender = it },
                    label = { Text("Sender Email Account") },
                    isError = !isSenderValid,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Email,
                        autoCorrectEnabled = false
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = appPassword,
                    onValueChange = { appPassword = it },
                    label = { Text("SMTP App Password") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        autoCorrectEnabled = false
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                if (!isHostValid || !isPortValid) {
                    Text(
                        text = "Only allowlisted TLS providers (Yahoo, Gmail, Outlook, Fastmail, Zoho, iCloud, Proton) on port 465 or 587 are allowed.",
                        fontSize = 11.sp,
                        color = ErrorRed
                    )
                }
                if (currentConfig.appPassword.isNotBlank()) {
                    TextButton(
                        onClick = onWipeSecret,
                        colors = ButtonDefaults.textButtonColors(contentColor = ErrorRed)
                    ) {
                        Text("Wipe Saved App Password", fontSize = 12.sp)
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = canSave,
                onClick = {
                    onConfirm(
                        SmtpEmailConfig(
                            smtpHost = host.trim().lowercase(),
                            smtpPort = parsedPort,
                            useSsl = parsedPort == 465,
                            senderEmail = sender.trim(),
                            appPassword = appPassword.trim()
                        )
                    )
                }
            ) {
                Text("Save Sealed")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
private fun VaultAndDecryptorDialog(
    config: ForwardingConfig,
    decryptOutput: String?,
    decryptError: String?,
    onDismiss: () -> Unit,
    onSaveSettings: (keyHex: String, verifySim: Boolean, simId: String) -> Unit,
    onRotateKey: () -> String,
    onDecrypt: (envelope: String, keyHex: String, simId: String) -> Unit
) {
    var keyHex by remember(config.sharedKeyHex) { mutableStateOf(config.sharedKeyHex) }
    var showKey by remember { mutableStateOf(false) }
    var verifySim by remember(config.verifyReceiverSim) { mutableStateOf(config.verifyReceiverSim) }
    var simId by remember(config.trustedSimIdentifier) { mutableStateOf(config.trustedSimIdentifier) }
    var envelopeInput by remember { mutableStateOf("") }
    var vaultStatusNote by remember { mutableStateOf<String?>(null) }

    val isKeyValid = ForwardingConfig.isValidAes256KeyHex(keyHex)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("AES-256 Vault & Decryptor") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "Your 256-bit key is sealed by Android Keystore. Protected against screenshots via FLAG_SECURE.",
                    fontSize = 11.sp,
                    color = Slate400
                )
                OutlinedTextField(
                    value = keyHex,
                    onValueChange = { keyHex = it.trim(); vaultStatusNote = null },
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
                                contentDescription = "Toggle key visibility"
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = {
                        keyHex = onRotateKey()
                        vaultStatusNote = "Rotated and sealed new 256-bit key."
                    }) {
                        Text("Rotate Key", fontSize = 12.sp)
                    }
                    TextButton(
                        enabled = isKeyValid,
                        onClick = {
                            onSaveSettings(keyHex, verifySim, simId)
                            vaultStatusNote = "Vault key & SIM lock settings sealed."
                        }
                    ) {
                        Text("Save Key & SIM Lock", fontSize = 12.sp)
                    }
                }
                if (vaultStatusNote != null) {
                    Text(
                        text = vaultStatusNote ?: "",
                        fontSize = 11.sp,
                        color = SuccessGreen
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = verifySim, onCheckedChange = { verifySim = it })
                    Text("Bind packages with keyed HMAC-SHA256 SIM lock", fontSize = 12.sp)
                }
                if (verifySim) {
                    OutlinedTextField(
                        value = simId,
                        onValueChange = { simId = it },
                        label = { Text("SIM Identifier (Optional Lock)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                HorizontalDivider()

                Text("Decrypt Received Email Package", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                OutlinedTextField(
                    value = envelopeInput,
                    onValueChange = { envelopeInput = it },
                    label = { Text("Paste SEC-SMS-V2:... envelope") },
                    maxLines = 4,
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    enabled = isKeyValid && envelopeInput.isNotBlank(),
                    onClick = { onDecrypt(envelopeInput, keyHex, simId) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Verify & Decrypt OTP")
                }

                if (decryptOutput != null) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = SuccessGreen.copy(alpha = 0.15f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = decryptOutput,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                } else if (decryptError != null) {
                    Text(text = decryptError, fontSize = 12.sp, color = ErrorRed)
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) {
                Text("Close")
            }
        }
    )
}

@Composable
private fun OtpEmailConsentDialog(
    destinationEmail: String,
    onDismiss: () -> Unit,
    onAllowOtp: () -> Unit,
    onDenyOtp: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.Security, contentDescription = null, tint = PrimaryBlue) },
        title = { Text("Allow OTP & Bank Code Emailing?") },
        text = {
            Column {
                Text(
                    "Detected OTP and bank security SMS messages will be encrypted (AES-256-GCM) and emailed over TLS to:\n\n$destinationEmail",
                    fontWeight = FontWeight.Medium
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    "• Non-OTP personal messages are skipped automatically.\n• Zero-metadata email subjects hide your bank name from previews.\n• Plaintext OTP emailing is permanently blocked.",
                    fontSize = 12.sp,
                    color = Slate400
                )
            }
        },
        confirmButton = {
            Button(onClick = onAllowOtp) {
                Text("Allow OTP Emailing")
            }
        },
        dismissButton = {
            TextButton(onClick = onDenyOtp) {
                Text("Deny OTPs")
            }
        }
    )
}

@Composable
private fun DiagnosticsBottomSheet(
    events: List<DiagnosticEvent>,
    onDismiss: () -> Unit,
    onClear: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Diagnostics Log")
                TextButton(onClick = onClear) {
                    Text("Clear")
                }
            }
        },
        text = {
            if (events.isEmpty()) {
                Text("No diagnostic events recorded yet.", color = Slate400)
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(300.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(events, key = { it.id }) { event ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(6.dp))
                                .padding(8.dp)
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
                            if (event.maskedSender != null) {
                                Text(
                                    text = "Participant: ${event.maskedSender}",
                                    fontSize = 10.sp,
                                    color = Slate400
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) {
                Text("Close")
            }
        }
    )
}
