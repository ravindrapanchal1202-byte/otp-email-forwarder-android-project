package com.smsforwarder.app.data.repository

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import com.smsforwarder.app.data.model.ForwardingConfig
import com.smsforwarder.app.data.model.SmtpEmailConfig
import com.smsforwarder.app.security.AndroidCryptoEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Modern Hardware-Backed Encrypted Storage Repository (replaces deprecated security-crypto library).
 *
 * Uses native Android Keystore (AES-256-GCM hardware-backed key via KeyGenParameterSpec) paired
 * with AtomicFile crash-safe persistence and an in-memory StateFlow cache:
 * - Zero deprecated APIs (eliminates deprecated EncryptedSharedPreferences / MasterKey).
 * - O(1) instant reads from the in-memory cached snapshot on hot SMS broadcast paths.
 * - Fail-closed: if hardware Keystore cannot be accessed, secret writes are refused rather than
 *   downgrading to unencrypted storage.
 */
class PreferencesRepository(context: Context) {

    private val storageFile = File(context.applicationContext.noBackupFilesDir, STORAGE_FILE_NAME)
    private val atomicFile = AtomicFile(storageFile)
    private val lock = Any()

    @Volatile
    private var secureStoreAvailable: Boolean = true

    private val _configFlow = MutableStateFlow(loadInitialConfig())
    val configFlow: StateFlow<ForwardingConfig> = _configFlow.asStateFlow()

    /**
     * Returns the in-memory cached configuration snapshot in O(1) time (zero disk/crypto overhead).
     */
    fun getConfig(): ForwardingConfig = _configFlow.value

    fun hasSecureStore(): Boolean = secureStoreAvailable

    private fun getOrCreateMasterKey(): SecretKey? {
        return try {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val existing = keyStore.getKey(KEYSTORE_ALIAS, null) as? SecretKey
            if (existing != null) return existing

            val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
            val spec = KeyGenParameterSpec.Builder(
                KEYSTORE_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build()
            keyGen.init(spec)
            keyGen.generateKey()
        } catch (_: Exception) {
            null
        }
    }

    private fun loadInitialConfig(): ForwardingConfig {
        val masterKey = getOrCreateMasterKey()
        if (masterKey == null) {
            secureStoreAvailable = false
            return ForwardingConfig(
                isEnabled = false,
                lastForwardStatus = "Secure Keystore unavailable — forwarding locked for safety",
                lastErrorMessage = "Hardware Android Keystore could not be initialized."
            )
        }
        secureStoreAvailable = true

        val parsedJson = readDecryptedJson(masterKey) ?: JSONObject()
        var keyHex = parsedJson.optString(KEY_AES_SHARED_KEY, "")
        var needsPersist = false
        if (!ForwardingConfig.isValidAes256KeyHex(keyHex)) {
            keyHex = AndroidCryptoEngine.generateRandomKeyHex()
            parsedJson.put(KEY_AES_SHARED_KEY, keyHex)
            needsPersist = true
        }

        val savedHost = parsedJson.optString(KEY_SMTP_HOST, "smtp.mail.yahoo.com")
        val savedPort = parsedJson.optInt(KEY_SMTP_PORT, 465)

        val smtp = SmtpEmailConfig(
            smtpHost = if (ForwardingConfig.isTrustedSmtpHost(savedHost)) savedHost else "smtp.mail.yahoo.com",
            smtpPort = if (savedPort in ForwardingConfig.ALLOWED_SMTP_PORTS) savedPort else 465,
            useSsl = savedPort == 465,
            senderEmail = parsedJson.optString(KEY_SMTP_SENDER, ForwardingConfig.STATIC_DESTINATION_EMAIL)
                .ifBlank { ForwardingConfig.STATIC_DESTINATION_EMAIL },
            appPassword = parsedJson.optString(KEY_SMTP_APP_PASSWORD, "")
        )

        val config = ForwardingConfig(
            destinationEmail = ForwardingConfig.STATIC_DESTINATION_EMAIL,
            isEnabled = parsedJson.optBoolean(KEY_IS_ENABLED, false),
            userConsented = parsedJson.optBoolean(KEY_USER_CONSENTED, false),
            allowOtpEmailForwarding = parsedJson.optBoolean(KEY_ALLOW_OTP_EMAIL, true),
            encryptionEnabled = true,
            sharedKeyHex = keyHex,
            verifyReceiverSim = parsedJson.optBoolean(KEY_VERIFY_SIM, true),
            trustedSimIdentifier = parsedJson.optString(KEY_TRUSTED_SIM, ""),
            smtpConfig = smtp,
            lastReceivedTimestamp = parsedJson.optLong(KEY_LAST_RECEIVED, 0L),
            lastForwardAttemptTimestamp = parsedJson.optLong(KEY_LAST_FORWARD_ATTEMPT, 0L),
            lastForwardStatus = parsedJson.optString(
                KEY_LAST_FORWARD_STATUS,
                "Ready to email encrypted OTP packages to ${ForwardingConfig.STATIC_DESTINATION_EMAIL}"
            ),
            lastErrorMessage = parsedJson.optString(KEY_LAST_ERROR_MESSAGE, "").ifEmpty { null }
        )

        if (needsPersist) {
            writeEncryptedConfig(masterKey, config)
        }
        return config
    }

    private fun readDecryptedJson(masterKey: SecretKey): JSONObject? {
        if (!storageFile.exists()) return null
        return try {
            val raw = atomicFile.readFully()
            if (raw.size <= IV_LENGTH_BYTES) return null

            val buffer = ByteBuffer.wrap(raw)
            val iv = ByteArray(IV_LENGTH_BYTES)
            buffer.get(iv)
            val ciphertext = ByteArray(buffer.remaining())
            buffer.get(ciphertext)

            val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, masterKey, GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.updateAAD(KEYSTORE_ALIAS.toByteArray(StandardCharsets.UTF_8))
            val plaintext = cipher.doFinal(ciphertext)
            JSONObject(String(plaintext, StandardCharsets.UTF_8))
        } catch (_: Exception) {
            null
        }
    }

    private fun writeEncryptedConfig(masterKey: SecretKey, config: ForwardingConfig): Boolean {
        return try {
            val json = JSONObject().apply {
                put(KEY_IS_ENABLED, config.isEnabled)
                put(KEY_USER_CONSENTED, config.userConsented)
                put(KEY_ALLOW_OTP_EMAIL, config.allowOtpEmailForwarding)
                put(KEY_AES_SHARED_KEY, config.sharedKeyHex)
                put(KEY_VERIFY_SIM, config.verifyReceiverSim)
                put(KEY_TRUSTED_SIM, config.trustedSimIdentifier)
                put(KEY_SMTP_HOST, config.smtpConfig.smtpHost)
                put(KEY_SMTP_PORT, config.smtpConfig.smtpPort)
                put(KEY_SMTP_SENDER, config.smtpConfig.senderEmail)
                put(KEY_SMTP_APP_PASSWORD, config.smtpConfig.appPassword)
                put(KEY_LAST_RECEIVED, config.lastReceivedTimestamp)
                put(KEY_LAST_FORWARD_ATTEMPT, config.lastForwardAttemptTimestamp)
                put(KEY_LAST_FORWARD_STATUS, config.lastForwardStatus)
                put(KEY_LAST_ERROR_MESSAGE, config.lastErrorMessage ?: "")
            }

            val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, masterKey)
            cipher.updateAAD(KEYSTORE_ALIAS.toByteArray(StandardCharsets.UTF_8))
            val iv = cipher.iv
            val ciphertext = cipher.doFinal(json.toString().toByteArray(StandardCharsets.UTF_8))

            val outputStream = atomicFile.startWrite()
            try {
                outputStream.write(iv)
                outputStream.write(ciphertext)
                atomicFile.finishWrite(outputStream)
            } catch (e: Exception) {
                atomicFile.failWrite(outputStream)
                throw e
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    private inline fun mutateConfig(transform: (ForwardingConfig) -> ForwardingConfig): Boolean {
        synchronized(lock) {
            val masterKey = getOrCreateMasterKey()
            if (masterKey == null) {
                secureStoreAvailable = false
                return false
            }
            secureStoreAvailable = true
            val updated = transform(_configFlow.value)
            val persisted = writeEncryptedConfig(masterKey, updated)
            if (persisted) {
                _configFlow.value = updated
            }
            return persisted
        }
    }

    fun saveSmtpConfig(smtp: SmtpEmailConfig): Boolean {
        if (!smtp.isConfigured) return false
        val normalizedSmtp = smtp.copy(
            smtpHost = smtp.smtpHost.trim().lowercase(),
            useSsl = smtp.smtpPort == 465,
            senderEmail = ForwardingConfig.sanitizeHeaderValue(smtp.senderEmail)
        )
        return mutateConfig { it.copy(smtpConfig = normalizedSmtp, lastErrorMessage = null) }
    }

    fun setEnabled(enabled: Boolean) {
        mutateConfig { it.copy(isEnabled = enabled) }
    }

    fun setUserConsented(consented: Boolean) {
        mutateConfig { it.copy(userConsented = consented) }
    }

    fun setAllowOtpEmailForwarding(allowed: Boolean) {
        mutateConfig { it.copy(allowOtpEmailForwarding = allowed) }
    }

    fun setEncryptionSettings(keyHex: String, verifySim: Boolean, simId: String): Boolean {
        if (!ForwardingConfig.isValidAes256KeyHex(keyHex)) return false
        return mutateConfig {
            it.copy(
                encryptionEnabled = true,
                sharedKeyHex = keyHex.trim(),
                verifyReceiverSim = verifySim,
                trustedSimIdentifier = simId.trim()
            )
        }
    }

    fun clearSecrets() {
        mutateConfig {
            it.copy(
                isEnabled = false,
                smtpConfig = it.smtpConfig.copy(appPassword = "")
            )
        }
    }

    fun updateForwardingOutcome(
        receivedTimestamp: Long = 0L,
        attemptTimestamp: Long = System.currentTimeMillis(),
        status: String,
        errorMessage: String? = null
    ) {
        mutateConfig { current ->
            current.copy(
                lastReceivedTimestamp = if (receivedTimestamp > 0L) receivedTimestamp else current.lastReceivedTimestamp,
                lastForwardAttemptTimestamp = attemptTimestamp,
                lastForwardStatus = status,
                lastErrorMessage = errorMessage
            )
        }
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEYSTORE_ALIAS = "OtpEmailForwarderMasterKeyV2"
        private const val CIPHER_TRANSFORMATION = "AES/GCM/NoPadding"
        private const val STORAGE_FILE_NAME = "otp_vault_sealed_config.bin"
        private const val IV_LENGTH_BYTES = 12
        private const val GCM_TAG_BITS = 128

        private const val KEY_IS_ENABLED = "is_enabled"
        private const val KEY_USER_CONSENTED = "user_consented"
        private const val KEY_ALLOW_OTP_EMAIL = "allow_otp_email"
        private const val KEY_AES_SHARED_KEY = "aes_shared_key"
        private const val KEY_VERIFY_SIM = "verify_sim"
        private const val KEY_TRUSTED_SIM = "trusted_sim"
        private const val KEY_SMTP_HOST = "smtp_host"
        private const val KEY_SMTP_PORT = "smtp_port"
        private const val KEY_SMTP_SENDER = "smtp_sender"
        private const val KEY_SMTP_APP_PASSWORD = "smtp_app_password"
        private const val KEY_LAST_RECEIVED = "last_received"
        private const val KEY_LAST_FORWARD_ATTEMPT = "last_forward_attempt"
        private const val KEY_LAST_FORWARD_STATUS = "last_forward_status"
        private const val KEY_LAST_ERROR_MESSAGE = "last_error_message"

        @Volatile
        private var instance: PreferencesRepository? = null

        fun getInstance(context: Context): PreferencesRepository {
            return instance ?: synchronized(this) {
                instance ?: PreferencesRepository(context).also { instance = it }
            }
        }
    }
}
