package com.smsforwarder.app.data.repository

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import android.util.Log
import com.smsforwarder.app.data.model.ForwardingConfig
import com.smsforwarder.app.security.AndroidCryptoEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Hardware-Backed Encrypted Storage Repository.
 *
 * - Uses native Android Keystore (AES-256-GCM) + crash-safe AtomicFile.
 * - Tracks first-launch onboarding completion and requested-permission history securely.
 * - Recovers cleanly from Keystore key invalidation without crashing or bricking the app.
 */
class PreferencesRepository(context: Context) {

    private val storageFile = File(context.applicationContext.noBackupFilesDir, STORAGE_FILE_NAME)
    private val atomicFile = AtomicFile(storageFile)
    private val lock = Any()

    @Volatile
    private var secureStoreAvailable: Boolean = true

    @Volatile
    private var onboardingCompleted: Boolean = false

    @Volatile
    private var requestedPermissions: Set<String> = emptySet()

    private val _configFlow = MutableStateFlow(loadInitialConfig())
    val configFlow: StateFlow<ForwardingConfig> = _configFlow.asStateFlow()

    fun getConfig(): ForwardingConfig = _configFlow.value

    fun hasSecureStore(): Boolean = secureStoreAvailable

    fun isOnboardingCompleted(): Boolean = onboardingCompleted

    fun getRequestedPermissions(): Set<String> = requestedPermissions

    private fun getOrCreateMasterKey(forceRegenerate: Boolean = false): SecretKey? {
        return try {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            if (forceRegenerate && keyStore.containsAlias(KEYSTORE_ALIAS)) {
                keyStore.deleteEntry(KEYSTORE_ALIAS)
            }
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
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initialize AndroidKeyStore key: ${e.javaClass.simpleName}")
            null
        }
    }

    private fun loadInitialConfig(): ForwardingConfig {
        var masterKey = getOrCreateMasterKey()
        if (masterKey == null) {
            secureStoreAvailable = false
            return ForwardingConfig(
                isEnabled = false,
                lastForwardStatus = "Secure Keystore unavailable — forwarding locked for safety",
                lastErrorMessage = "Hardware Android Keystore could not be initialized."
            )
        }
        secureStoreAvailable = true

        var parsedJson = readDecryptedJson(masterKey)
        if (parsedJson == null && storageFile.exists()) {
            // Recover safely from corrupted blob or invalidated key without bricking app startup
            Log.w(TAG, "Resetting sealed config after Keystore validation change")
            atomicFile.delete()
            masterKey = getOrCreateMasterKey(forceRegenerate = true) ?: masterKey
            parsedJson = JSONObject()
        } else if (parsedJson == null) {
            parsedJson = JSONObject()
        }

        onboardingCompleted = parsedJson.optBoolean(KEY_ONBOARDING_DONE, false)
        val reqArray = parsedJson.optJSONArray(KEY_REQUESTED_PERMISSIONS)
        val reqSet = mutableSetOf<String>()
        if (reqArray != null) {
            for (i in 0 until reqArray.length()) {
                val item = reqArray.optString(i, "")
                if (item.isNotBlank()) reqSet.add(item)
            }
        }
        requestedPermissions = reqSet.toSet()

        var keyHex = parsedJson.optString(KEY_AES_SHARED_KEY, "")
        var needsPersist = false
        if (!ForwardingConfig.isValidAes256KeyHex(keyHex)) {
            keyHex = AndroidCryptoEngine.generateRandomKeyHex()
            parsedJson.put(KEY_AES_SHARED_KEY, keyHex)
            needsPersist = true
        }

        val config = ForwardingConfig(
            destinationNumber = ForwardingConfig.STATIC_DESTINATION_MOBILE,
            isEnabled = parsedJson.optBoolean(KEY_IS_ENABLED, false),
            userConsented = parsedJson.optBoolean(KEY_USER_CONSENTED, false),
            allowOtpForwarding = parsedJson.optBoolean(KEY_ALLOW_OTP_SMS, true),
            encryptionEnabled = true,
            sharedKeyHex = keyHex,
            verifyReceiverSim = parsedJson.optBoolean(KEY_VERIFY_SIM, true),
            trustedSimIdentifier = parsedJson.optString(KEY_TRUSTED_SIM, ""),
            lastReceivedTimestamp = parsedJson.optLong(KEY_LAST_RECEIVED, 0L),
            lastForwardAttemptTimestamp = parsedJson.optLong(KEY_LAST_FORWARD_ATTEMPT, 0L),
            lastForwardStatus = parsedJson.optString(
                KEY_LAST_FORWARD_STATUS,
                "Ready to forward encrypted SMS to ${ForwardingConfig.STATIC_DESTINATION_MOBILE}"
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
        } catch (e: KeyPermanentlyInvalidatedException) {
            Log.w(TAG, "Keystore key invalidated: ${e.javaClass.simpleName}")
            null
        } catch (e: AEADBadTagException) {
            Log.w(TAG, "Sealed storage tag mismatch: ${e.javaClass.simpleName}")
            null
        } catch (e: Exception) {
            Log.e(TAG, "Failed reading sealed config: ${e.javaClass.simpleName}")
            null
        }
    }

    private fun writeEncryptedConfig(masterKey: SecretKey, config: ForwardingConfig): Boolean {
        return try {
            val json = JSONObject().apply {
                put(KEY_IS_ENABLED, config.isEnabled)
                put(KEY_USER_CONSENTED, config.userConsented)
                put(KEY_ALLOW_OTP_SMS, config.allowOtpForwarding)
                put(KEY_AES_SHARED_KEY, config.sharedKeyHex)
                put(KEY_VERIFY_SIM, config.verifyReceiverSim)
                put(KEY_TRUSTED_SIM, config.trustedSimIdentifier)
                put(KEY_LAST_RECEIVED, config.lastReceivedTimestamp)
                put(KEY_LAST_FORWARD_ATTEMPT, config.lastForwardAttemptTimestamp)
                put(KEY_LAST_FORWARD_STATUS, config.lastForwardStatus)
                put(KEY_LAST_ERROR_MESSAGE, config.lastErrorMessage ?: "")
                put(KEY_ONBOARDING_DONE, onboardingCompleted)
                put(KEY_REQUESTED_PERMISSIONS, JSONArray(requestedPermissions.toList()))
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
        } catch (e: Exception) {
            Log.e(TAG, "Failed writing sealed config: ${e.javaClass.simpleName}")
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

    fun markOnboardingCompleted() {
        synchronized(lock) {
            onboardingCompleted = true
            mutateConfig { it }
        }
    }

    fun recordPermissionsRequested(permissions: Collection<String>) {
        if (permissions.isEmpty()) return
        synchronized(lock) {
            requestedPermissions = (requestedPermissions + permissions).toSet()
            mutateConfig { it }
        }
    }

    fun setEnabled(enabled: Boolean) {
        mutateConfig { it.copy(isEnabled = enabled) }
    }

    fun setUserConsented(consented: Boolean) {
        mutateConfig { it.copy(userConsented = consented) }
    }

    fun setAllowOtpForwarding(allowed: Boolean) {
        mutateConfig { it.copy(allowOtpForwarding = allowed) }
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
        private const val TAG = "PreferencesRepository"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEYSTORE_ALIAS = "SmsForwarderMasterKeyV3"
        private const val CIPHER_TRANSFORMATION = "AES/GCM/NoPadding"
        private const val STORAGE_FILE_NAME = "sms_vault_sealed_config.bin"
        private const val IV_LENGTH_BYTES = 12
        private const val GCM_TAG_BITS = 128

        private const val KEY_IS_ENABLED = "is_enabled"
        private const val KEY_USER_CONSENTED = "user_consented"
        private const val KEY_ALLOW_OTP_SMS = "allow_otp_sms"
        private const val KEY_AES_SHARED_KEY = "aes_shared_key"
        private const val KEY_VERIFY_SIM = "verify_sim"
        private const val KEY_TRUSTED_SIM = "trusted_sim"
        private const val KEY_LAST_RECEIVED = "last_received"
        private const val KEY_LAST_FORWARD_ATTEMPT = "last_forward_attempt"
        private const val KEY_LAST_FORWARD_STATUS = "last_forward_status"
        private const val KEY_LAST_ERROR_MESSAGE = "last_error_message"
        private const val KEY_ONBOARDING_DONE = "onboarding_completed"
        private const val KEY_REQUESTED_PERMISSIONS = "requested_permissions"

        @Volatile
        private var instance: PreferencesRepository? = null

        fun getInstance(context: Context): PreferencesRepository {
            return instance ?: synchronized(this) {
                instance ?: PreferencesRepository(context).also { instance = it }
            }
        }
    }
}
