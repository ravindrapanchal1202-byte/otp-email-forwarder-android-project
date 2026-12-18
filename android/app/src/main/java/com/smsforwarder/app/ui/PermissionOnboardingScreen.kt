package com.smsforwarder.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smsforwarder.app.data.model.ForwardingConfig
import com.smsforwarder.app.permissions.PermissionDescriptor
import com.smsforwarder.app.permissions.PermissionSnapshot
import com.smsforwarder.app.permissions.PermissionStatus
import com.smsforwarder.app.ui.theme.*

/**
 * Reusable Permission Onboarding & Status Center UI.
 * Used both on first launch after installation and in the Permissions tab.
 */
@Composable
fun PermissionOnboardingScreen(
    isFirstLaunch: Boolean,
    snapshot: PermissionSnapshot,
    bannerMessage: String?,
    bannerIsError: Boolean,
    onRequestPermissions: (Array<String>) -> Unit,
    onOpenAppSettings: () -> Unit,
    onContinue: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (isFirstLaunch) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Security,
                    contentDescription = null,
                    tint = PrimaryBlue,
                    modifier = Modifier.size(32.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text(
                        text = "Welcome to SMS Forwarder",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.semantics { heading() }
                    )
                    Text(
                        text = "Encrypted SMS forwarding to ${ForwardingConfig.STATIC_DESTINATION_MOBILE}",
                        fontSize = 12.sp,
                        color = Slate400
                    )
                }
            }

            Card(
                colors = CardDefaults.cardColors(containerColor = PrimaryBlue.copy(alpha = 0.12f)),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Before forwarding begins, please grant SMS permissions so the app can intercept messages, encrypt them with AES-256-GCM, and send them via your cellular SIM. Optional permissions never block core forwarding.",
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    modifier = Modifier.padding(12.dp)
                )
            }
        } else {
            Text(
                text = "App Permissions & Access",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.semantics { heading() }
            )
            Text(
                text = "Review why each permission is used, retry denied requests, or open Android Settings.",
                fontSize = 12.sp,
                color = Slate400
            )
        }

        if (!bannerMessage.isNullOrBlank()) {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = if (bannerIsError) ErrorRed.copy(alpha = 0.15f) else SuccessGreen.copy(alpha = 0.15f)
                ),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (bannerIsError) Icons.Default.ErrorOutline else Icons.Default.CheckCircle,
                        contentDescription = null,
                        tint = if (bannerIsError) ErrorRed else SuccessGreen
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = bannerMessage,
                        fontSize = 12.sp,
                        color = if (bannerIsError) ErrorRed else SuccessGreen
                    )
                }
            }
        }

        val visibleItems = snapshot.items.filter { it.status != PermissionStatus.NOT_APPLICABLE_ON_OS }
        visibleItems.forEach { descriptor ->
            PermissionCard(
                descriptor = descriptor,
                onRequestSingle = { perm -> onRequestPermissions(arrayOf(perm)) },
                onOpenAppSettings = onOpenAppSettings
            )
        }

        if (snapshot.hasAnyPermanentlyDeniedMandatory) {
            Card(
                colors = CardDefaults.cardColors(containerColor = WarningAmber.copy(alpha = 0.14f)),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Installed outside Google Play (Android 13+)?",
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        color = WarningAmber
                    )
                    Text(
                        text = "If SMS permissions appear disabled in Android Settings, tap Open App Settings -> tap the 3-dot menu (⋮) in the top right -> Allow restricted settings, then enable SMS.",
                        fontSize = 12.sp,
                        lineHeight = 17.sp
                    )
                    OutlinedButton(
                        onClick = onOpenAppSettings,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Default.Settings, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Open Android App Settings")
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        val requestableMandatory = visibleItems
            .filter { it.permission.isMandatory && it.canRequestInDialog }
            .map { it.permission.manifestPermission }
            .toTypedArray()

        val requestableAll = visibleItems
            .filter { it.canRequestInDialog }
            .map { it.permission.manifestPermission }
            .toTypedArray()

        if (!snapshot.allMandatoryGranted) {
            if (requestableAll.isNotEmpty()) {
                Button(
                    onClick = { onRequestPermissions(requestableAll) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(Icons.Default.VerifiedUser, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Allow Permissions & Continue", fontWeight = FontWeight.Bold)
                }
            } else if (requestableMandatory.isEmpty()) {
                Button(
                    onClick = onOpenAppSettings,
                    colors = ButtonDefaults.buttonColors(containerColor = WarningAmber),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(Icons.Default.Settings, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Grant SMS Access in Settings", fontWeight = FontWeight.Bold)
                }
            }

            if (isFirstLaunch) {
                TextButton(
                    onClick = onContinue,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                ) {
                    Text("Explore App First (Forwarding Stays Paused)", fontSize = 12.sp)
                }
            }
        } else if (isFirstLaunch) {
            Button(
                onClick = onContinue,
                colors = ButtonDefaults.buttonColors(containerColor = SuccessGreen),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp),
                shape = RoundedCornerShape(10.dp)
            ) {
                Icon(Icons.Default.CheckCircle, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Continue to Home", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun PermissionCard(
    descriptor: PermissionDescriptor,
    onRequestSingle: (String) -> Unit,
    onOpenAppSettings: () -> Unit
) {
    val (badgeLabel, badgeColor) = when (descriptor.status) {
        PermissionStatus.GRANTED -> "Granted" to SuccessGreen
        PermissionStatus.REQUIRED_NOT_REQUESTED -> "Required" to WarningAmber
        PermissionStatus.DENIED_CAN_RETRY -> "Denied" to ErrorRed
        PermissionStatus.PERMANENTLY_DENIED -> "Blocked" to ErrorRed
        PermissionStatus.OPTIONAL_NOT_REQUESTED -> "Optional" to PrimaryBlue
        PermissionStatus.OPTIONAL_DENIED -> "Denied (Optional)" to Slate400
        PermissionStatus.NOT_APPLICABLE_ON_OS -> "Not Needed" to Slate400
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = descriptor.permission.displayName,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp,
                    modifier = Modifier.weight(1f)
                )
                Box(
                    modifier = Modifier
                        .background(badgeColor.copy(alpha = 0.16f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = badgeLabel,
                        color = badgeColor,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Text(
                text = "Feature: ${descriptor.permission.dependentFeature}",
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = PrimaryBlue
            )
            Text(
                text = descriptor.permission.rationale,
                fontSize = 12.sp,
                color = Slate400,
                lineHeight = 16.sp
            )

            if (!descriptor.isGranted) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    if (descriptor.needsSettingsRedirect) {
                        TextButton(
                            onClick = onOpenAppSettings,
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text("Open Settings")
                        }
                    } else if (descriptor.canRequestInDialog) {
                        TextButton(
                            onClick = { onRequestSingle(descriptor.permission.manifestPermission) },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text(
                                if (descriptor.status == PermissionStatus.DENIED_CAN_RETRY ||
                                    descriptor.status == PermissionStatus.OPTIONAL_DENIED
                                ) "Retry" else "Allow"
                            )
                        }
                    }
                }
            }
        }
    }
}
