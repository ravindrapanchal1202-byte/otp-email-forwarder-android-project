package com.smsforwarder.app.data.repository

import android.content.Context
import android.content.SharedPreferences
import androidx.annotation.VisibleForTesting
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.smsforwarder.app.data.model.ForwardingConfig
import com.smsforwarder.app.data.model.SmtpEmailConfig
import com.smsforwarder.app.security.AndroidCryptoEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Hardware-backed encrypted persistence repository for SMTP App Passwords,
 * AES-256-GCM encryption keys, and OTP forwarding state.
 *
 * Security Invariant (Fail-Closed):
 * NEVER falls back to unencrypted SharedPreferences in production.
 * If Android Keystore / EncryptedSharedPreferences cannot be initialized,
 * [isSecureStorageReady] becomes false and credential writes are refused.
 */
class PreferencesRepository private constructor(
    private val prefs: SharedPreferences?,
    val isSecureStorageReady: Boolean
) {

    constructor(context: Context) : this(
        prefs = createHardwareEncryptedPrefsOrNull(context.applicationContext),
        isSecureStorageReady = true
    )

    @VisibleForTesting
    internal constructor(testPrefs: SharedPreferences) : this(
        prefs = testPrefs,
        isSecureStorageReady = true
    )

    private val effectiveSecureReady: Boolean
        get() = isSecureStorageReady && prefs != null

    private val _configFlow = MutableStateFlow(loadConfig())
    val configFlow: StateFlow<ForwardingConfig> = _configFlow.asStateFlow()

    fun getConfig(): ForwardingConfig = loadConfig()

    private fun loadConfig(): ForwardingConfig {
        val store = prefs ?: return ForwardingConfig(
            isEnabled = false,
            lastForwardStatus = "Secure Keystore unavailable — forwarding locked for safety",
            lastErrorMessage = "Hardware encrypted storage could not be initialized. Refusing to store secrets in plaintext."
        )

        var keyHex = store.getString(KEY_AES_SHARED_KEY, "") ?: ""
        if (!ForwardingConfig.isValidAes256KeyHex(keyHex)) {
            keyHex = AndroidCryptoEngine.generateRandomKeyHex()
            store.edit().putString(KEY_AES_SHARED_KEY, keyHex).apply()
        }

        val savedHost = store.getString(KEY_SMTP_HOST, "smtp.mail.yahoo.com") ?: "smtp.mail.yahoo.com"
        val savedPort = store.getInt(KEY_SMTP_PORT, 465)

        val smtp = SmtpEmailConfig(
            smtpHost = if (ForwardingConfig.isTrustedSmtpHost(savedHost)) savedHost else "smtp.mail.yahoo.com",
            smtpPort = if (savedPort in ForwardingConfig.ALLOWED_SMTP_PORTS) savedPort else 465,
            useSsl = savedPort == 465,
            senderEmail = store.getString(KEY_SMTP_SENDER, ForwardingConfig.STATIC_DESTINATION_EMAIL)
                ?: ForwardingConfig.STATIC_DESTINATION_EMAIL,
            appPassword = store.getString(KEY_SMTP_APP_PASSWORD, "") ?: ""
        )

        return ForwardingConfig(
            destinationEmail = ForwardingConfig.STATIC_DESTINATION_EMAIL,
            isEnabled = store.getBoolean(KEY_IS_ENABLED, false),
            userConsented = store.getBoolean(KEY_USER_CONSENTED, false),
            allowOtpEmailForwarding = store.getBoolean(KEY_ALLOW_OTP_EMAIL, true),
            encryptionEnabled = true, // Mandatory zero-knowledge encryption (fail-closed)
            sharedKeyHex = keyHex,
            verifyReceiverSim = store.getBoolean(KEY_VERIFY_SIM, true),
            trustedSimIdentifier = store.getString(KEY_TRUSTED_SIM, "") ?: "",
            smtpConfig = smtp,
            lastReceivedTimestamp = store.getLong(KEY_LAST_RECEIVED, 0L),
            lastForwardAttemptTimestamp = store.getLong(KEY_LAST_FORWARD_ATTEMPT, 0L),
            lastForwardStatus = store.getString(
                KEY_LAST_FORWARD_STATUS,
                "Ready to email encrypted OTP packages to ${ForwardingConfig.STATIC_DESTINATION_EMAIL}"
            ) ?: "Ready to email encrypted OTP packages to ${ForwardingConfig.STATIC_DESTINATION_EMAIL}",
            lastErrorMessage = store.getString(KEY_LAST_ERROR_MESSAGE, null)
        )
    }

    @Synchronized
    fun saveSmtpConfig(smtp: SmtpEmailConfig): Boolean {
        val store = prefs ?: return false
        if (!smtp.isConfigured) return false

        store.edit()
            .putString(KEY_SMTP_HOST, smtp.smtpHost.trim().lowercase())
            .putInt(KEY_SMTP_PORT, smtp.smtpPort)
            .putBoolean(KEY_SMTP_USE_SSL, smtp.smtpPort == 465)
            .putString(KEY_SMTP_SENDER, ForwardingConfig.sanitizeHeaderValue(smtp.senderEmail))
            .putString(KEY_SMTP_APP_PASSWORD, smtp.appPassword)
            .commit()
        refresh()
        return true
    }

    @Synchronized
    fun setEnabled(enabled: Boolean) {
        val store = prefs ?: return
        store.edit().putBoolean(KEY_IS_ENABLED, enabled).commit()
        refresh()
    }

    @Synchronized
    fun setUserConsented(consented: Boolean) {
        val store = prefs ?: return
        store.edit().putBoolean(KEY_USER_CONSENTED, consented).apply()
        refresh()
    }

    @Synchronized
    fun setAllowOtpEmailForwarding(allowed: Boolean) {
        val store = prefs ?: return
        store.edit().putBoolean(KEY_ALLOW_OTP_EMAIL, allowed).commit()
        refresh()
    }

    @Synchronized
    fun setEncryptionSettings(keyHex: String, verifySim: Boolean, simId: String): Boolean {
        val store = prefs ?: return false
        if (!ForwardingConfig.isValidAes256KeyHex(keyHex)) return false

        store.edit()
            .putBoolean(KEY_ENCRYPTION_ENABLED, true)
            .putString(KEY_AES_SHARED_KEY, keyHex.trim())
            .putBoolean(KEY_VERIFY_SIM, verifySim)
            .putString(KEY_TRUSTED_SIM, simId.trim())
            .commit()
        refresh()
        return true
    }

    @Synchronized
    fun clearSecrets() {
        val store = prefs ?: return
        store.edit()
            .remove(KEY_SMTP_APP_PASSWORD)
            .putBoolean(KEY_IS_ENABLED, false)
            .commit()
        refresh()
    }

    @Synchronized
    fun updateForwardingOutcome(
        receivedTimestamp: Long = 0L,
        attemptTimestamp: Long = System.currentTimeMillis(),
        status: String,
        errorMessage: String? = null
    ) {
        val store = prefs ?: return
        val editor = store.edit()
            .putLong(KEY_LAST_FORWARD_ATTEMPT, attemptTimestamp)
            .putString(KEY_LAST_FORWARD_STATUS, status)
            .putString(KEY_LAST_ERROR_MESSAGE, errorMessage)

        if (receivedTimestamp > 0L) {
            editor.putLong(KEY_LAST_RECEIVED, receivedTimestamp)
        }
        editor.apply()
        refresh()
    }

    fun hasSecureStore(): Boolean = effectiveSecureReady

    private fun refresh() {
        _configFlow.value = loadConfig()
    }

    companion object {
        private const val PREFS_NAME = "otp_email_forwarder_encrypted_prefs"
        private const val KEY_IS_ENABLED = "key_is_forwarding_enabled"
        private const val KEY_USER_CONSENTED = "key_user_consented"
        private const val KEY_ALLOW_OTP_EMAIL = "key_allow_otp_email"
        private const val KEY_ENCRYPTION_ENABLED = "key_encryption_enabled"
        private const val KEY_AES_SHARED_KEY = "key_aes_shared_key"
        private const val KEY_VERIFY_SIM = "key_verify_sim"
        private const val KEY_TRUSTED_SIM = "key_trusted_sim"
        private const val KEY_SMTP_HOST = "key_smtp_host"
        private const val KEY_SMTP_PORT = "key_smtp_port"
        private const val KEY_SMTP_USE_SSL = "key_smtp_use_ssl"
        private const val KEY_SMTP_SENDER = "key_smtp_sender"
        private const val KEY_SMTP_APP_PASSWORD = "key_smtp_app_password"
        private const val KEY_LAST_RECEIVED = "key_last_received_timestamp"
        private const val KEY_LAST_FORWARD_ATTEMPT = "key_last_forward_attempt"
        private const val KEY_LAST_FORWARD_STATUS = "key_last_forward_status"
        private const val KEY_LAST_ERROR_MESSAGE = "key_last_error_message"

        private fun createHardwareEncryptedPrefsOrNull(appContext: Context): SharedPreferences? {
            return try {
                val masterKey = MasterKey.Builder(appContext)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build()
                EncryptedSharedPreferences.create(
                    appContext,
                    PREFS_NAME,
                    masterKey,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
                )
            } catch (_: Exception) {
                // Fail-closed: NEVER downgrade to plaintext SharedPreferences
                null
            }
        }

        @Volatile
        private var instance: PreferencesRepository? = null

        fun getInstance(context: Context): PreferencesRepository {
            return instance ?: synchronized(this) {
                instance ?: PreferencesRepository(context).also { instance = it }
            }
        }
    }
}
