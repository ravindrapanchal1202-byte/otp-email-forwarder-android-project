package com.smsforwarder.app.permissions

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.telephony.TelephonyManager
import android.util.Log
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

enum class PermissionStatus {
    GRANTED,
    REQUIRED_NOT_REQUESTED,
    DENIED_CAN_RETRY,
    PERMANENTLY_DENIED,
    OPTIONAL_NOT_REQUESTED,
    OPTIONAL_DENIED,
    NOT_APPLICABLE_ON_OS
}

enum class AppPermission(
    val manifestPermission: String,
    val displayName: String,
    val isMandatory: Boolean,
    val minApiLevel: Int,
    val dependentFeature: String,
    val rationale: String
) {
    RECEIVE_SMS(
        manifestPermission = Manifest.permission.RECEIVE_SMS,
        displayName = "Read Incoming SMS",
        isMandatory = true,
        minApiLevel = Build.VERSION_CODES.M,
        dependentFeature = "Automatic SMS Interception",
        rationale = "Required to detect incoming SMS messages so the app can encrypt and forward them."
    ),
    SEND_SMS(
        manifestPermission = Manifest.permission.SEND_SMS,
        displayName = "Send Encrypted SMS",
        isMandatory = true,
        minApiLevel = Build.VERSION_CODES.M,
        dependentFeature = "Cellular Forwarding to +919396308530",
        rationale = "Required to transmit AES-256-GCM encrypted SMS packages to +919396308530."
    ),
    READ_PHONE_STATE(
        manifestPermission = Manifest.permission.READ_PHONE_STATE,
        displayName = "SIM & Phone State",
        isMandatory = false,
        minApiLevel = Build.VERSION_CODES.M,
        dependentFeature = "SIM Status & Optional SIM-Locked Decryption",
        rationale = "Optional. Used to verify cellular SIM readiness and enforce SIM binding checks."
    ),
    POST_NOTIFICATIONS(
        manifestPermission = Manifest.permission.POST_NOTIFICATIONS,
        displayName = "Status Notifications",
        isMandatory = false,
        minApiLevel = Build.VERSION_CODES.TIRAMISU,
        dependentFeature = "Delivery Failure & Permission Alerts",
        rationale = "Optional (Android 13+). Alerts you if an encrypted SMS fails to send or permissions are revoked."
    )
}

data class PermissionDescriptor(
    val permission: AppPermission,
    val status: PermissionStatus
) {
    val isGranted: Boolean
        get() = status == PermissionStatus.GRANTED || status == PermissionStatus.NOT_APPLICABLE_ON_OS

    val isBlocking: Boolean
        get() = permission.isMandatory && !isGranted

    val needsSettingsRedirect: Boolean
        get() = status == PermissionStatus.PERMANENTLY_DENIED

    val canRequestInDialog: Boolean
        get() = status == PermissionStatus.REQUIRED_NOT_REQUESTED ||
            status == PermissionStatus.DENIED_CAN_RETRY ||
            status == PermissionStatus.OPTIONAL_NOT_REQUESTED ||
            status == PermissionStatus.OPTIONAL_DENIED
}

data class PermissionSnapshot(
    val items: List<PermissionDescriptor>,
    val hasTelephonyHardware: Boolean,
    val hasReadySim: Boolean
) {
    val allMandatoryGranted: Boolean
        get() = items.none { it.isBlocking }

    val hasAnyPermanentlyDeniedMandatory: Boolean
        get() = items.any { it.permission.isMandatory && it.status == PermissionStatus.PERMANENTLY_DENIED }

    val missingMandatoryCount: Int
        get() = items.count { it.isBlocking }

    val grantedCount: Int
        get() = items.count { it.status == PermissionStatus.GRANTED }

    fun descriptorFor(permission: AppPermission): PermissionDescriptor? =
        items.firstOrNull { it.permission == permission }
}

/**
 * Centralized, lifecycle-safe Runtime Permission Management System.
 * Handles API-level conditionals, first-request vs retry vs permanently-denied detection,
 * permission revocation on resume, and Android App Settings deep-linking.
 */
class PermissionManager(private val context: Context) {

    fun isGranted(permission: AppPermission, osApiLevel: Int = Build.VERSION.SDK_INT): Boolean {
        if (osApiLevel < permission.minApiLevel) return true
        return ContextCompat.checkSelfPermission(
            context,
            permission.manifestPermission
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun hasReceiveSmsPermission(): Boolean = isGranted(AppPermission.RECEIVE_SMS)

    fun hasSendSmsPermission(): Boolean = isGranted(AppPermission.SEND_SMS)

    fun hasReadPhoneStatePermission(): Boolean = isGranted(AppPermission.READ_PHONE_STATE)

    fun hasNotificationPermission(osApiLevel: Int = Build.VERSION.SDK_INT): Boolean =
        isGranted(AppPermission.POST_NOTIFICATIONS, osApiLevel)

    fun hasAllRequiredPermissions(): Boolean {
        return hasReceiveSmsPermission() && hasSendSmsPermission()
    }

    fun hasTelephonyHardware(): Boolean {
        return context.packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)
    }

    fun hasReadySimCard(): Boolean {
        val telephonyManager = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
            ?: return false
        return telephonyManager.simState == TelephonyManager.SIM_STATE_READY ||
            telephonyManager.simState == TelephonyManager.SIM_STATE_UNKNOWN
    }

    fun evaluatePermissions(
        activity: Activity? = null,
        requestedHistory: Set<String> = emptySet(),
        osApiLevel: Int = Build.VERSION.SDK_INT
    ): PermissionSnapshot {
        val descriptors = AppPermission.entries.map { perm ->
            val applicable = osApiLevel >= perm.minApiLevel
            val granted = if (applicable) isGranted(perm, osApiLevel) else true
            val wasRequested = requestedHistory.contains(perm.manifestPermission)
            val showRationale = if (applicable && !granted && activity != null) {
                ActivityCompat.shouldShowRequestPermissionRationale(activity, perm.manifestPermission)
            } else {
                false
            }
            val resolved = resolveStatus(
                isApplicable = applicable,
                isGranted = granted,
                isMandatory = perm.isMandatory,
                wasPreviouslyRequested = wasRequested,
                shouldShowRationale = showRationale
            )
            PermissionDescriptor(permission = perm, status = resolved)
        }

        return PermissionSnapshot(
            items = descriptors,
            hasTelephonyHardware = hasTelephonyHardware(),
            hasReadySim = hasReadySimCard()
        )
    }

    fun getRequestablePermissions(
        snapshot: PermissionSnapshot,
        includeOptional: Boolean
    ): Array<String> {
        return snapshot.items
            .filter { item ->
                (item.permission.isMandatory || includeOptional) &&
                    item.canRequestInDialog &&
                    item.status != PermissionStatus.PERMANENTLY_DENIED
            }
            .map { it.permission.manifestPermission }
            .toTypedArray()
    }

    sealed class ValidationResult {
        object Valid : ValidationResult()
        data class MissingPermissions(val permissions: List<String>) : ValidationResult()
        object HardwareUnsupported : ValidationResult()
    }

    fun validatePrerequisites(): ValidationResult {
        if (!hasTelephonyHardware()) {
            return ValidationResult.HardwareUnsupported
        }
        val missing = mutableListOf<String>()
        if (!hasReceiveSmsPermission()) {
            missing.add(Manifest.permission.RECEIVE_SMS)
        }
        if (!hasSendSmsPermission()) {
            missing.add(Manifest.permission.SEND_SMS)
        }
        if (missing.isNotEmpty()) {
            return ValidationResult.MissingPermissions(missing)
        }
        return ValidationResult.Valid
    }

    companion object {
        /**
         * Pure state-machine resolver separating Android's three non-granted states cleanly:
         * 1. Never requested yet (show initial prompt)
         * 2. Denied once / rationale shown (allow retry dialog)
         * 3. Permanently denied ("Don't ask again" or 2+ denials -> redirect to Android Settings)
         */
        fun resolveStatus(
            isApplicable: Boolean,
            isGranted: Boolean,
            isMandatory: Boolean,
            wasPreviouslyRequested: Boolean,
            shouldShowRationale: Boolean
        ): PermissionStatus {
            if (!isApplicable) return PermissionStatus.NOT_APPLICABLE_ON_OS
            if (isGranted) return PermissionStatus.GRANTED

            return if (!isMandatory) {
                if (!wasPreviouslyRequested) {
                    PermissionStatus.OPTIONAL_NOT_REQUESTED
                } else {
                    PermissionStatus.OPTIONAL_DENIED
                }
            } else {
                when {
                    !wasPreviouslyRequested -> PermissionStatus.REQUIRED_NOT_REQUESTED
                    shouldShowRationale -> PermissionStatus.DENIED_CAN_RETRY
                    else -> PermissionStatus.PERMANENTLY_DENIED
                }
            }
        }

        private const val TAG = "PermissionManager"

        fun openAppSettings(context: Context): Boolean {
            return try {
                val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.fromParts("package", context.packageName, null)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                true
            } catch (e: Exception) {
                Log.w(TAG, "Unable to open app settings directly: ${e.javaClass.simpleName}")
                try {
                    val fallback = Intent(Settings.ACTION_SETTINGS).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(fallback)
                    true
                } catch (fallbackEx: Exception) {
                    Log.w(TAG, "Unable to open fallback settings: ${fallbackEx.javaClass.simpleName}")
                    false
                }
            }
        }
    }
}
