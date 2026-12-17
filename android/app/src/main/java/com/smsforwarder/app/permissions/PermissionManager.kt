package com.smsforwarder.app.permissions

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.core.content.ContextCompat

/**
 * Fail-closed Android runtime permission, network, and telephony hardware gatekeeper.
 */
class PermissionManager(private val context: Context) {

    fun hasReceiveSmsPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECEIVE_SMS
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun hasInternetPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.INTERNET
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun hasAccessNetworkStatePermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_NETWORK_STATE
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun hasReadPhoneStatePermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_PHONE_STATE
        ) == PackageManager.PERMISSION_GRANTED
    }

    /**
     * Checks if all mandatory permissions to receive OTP SMS and dispatch emails are granted.
     */
    fun hasAllRequiredPermissions(): Boolean {
        return hasReceiveSmsPermission() && hasInternetPermission() && hasAccessNetworkStatePermission()
    }

    /**
     * Verifies that the host device has cellular SMS telephony hardware.
     */
    fun hasTelephonyHardware(): Boolean {
        return context.packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)
    }

    /**
     * Checks if the device currently has an active internet connection for SMTP dispatch.
     */
    fun hasActiveNetworkConnection(): Boolean {
        if (!hasAccessNetworkStatePermission()) return false
        val connectivityManager =
            context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return false
        val activeNetwork = connectivityManager.activeNetwork ?: return false
        val capabilities = connectivityManager.getNetworkCapabilities(activeNetwork) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    sealed class ValidationResult {
        object Valid : ValidationResult()
        data class MissingPermissions(val permissions: List<String>) : ValidationResult()
        object HardwareUnsupported : ValidationResult()
        object NetworkUnavailable : ValidationResult()
    }

    fun validatePrerequisites(): ValidationResult {
        if (!hasTelephonyHardware()) {
            return ValidationResult.HardwareUnsupported
        }
        val missing = mutableListOf<String>()
        if (!hasReceiveSmsPermission()) {
            missing.add(Manifest.permission.RECEIVE_SMS)
        }
        if (!hasInternetPermission()) {
            missing.add(Manifest.permission.INTERNET)
        }
        if (!hasAccessNetworkStatePermission()) {
            missing.add(Manifest.permission.ACCESS_NETWORK_STATE)
        }
        if (missing.isNotEmpty()) {
            return ValidationResult.MissingPermissions(missing)
        }
        return ValidationResult.Valid
    }

    companion object {
        val REQUIRED_RUNTIME_PERMISSIONS = arrayOf(
            Manifest.permission.RECEIVE_SMS
        )

        val OPTIONAL_SECURITY_PERMISSIONS = arrayOf(
            Manifest.permission.READ_PHONE_STATE
        )
    }
}
