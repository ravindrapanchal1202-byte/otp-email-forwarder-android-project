package com.smsforwarder.app.security

import android.util.Base64
import com.smsforwarder.app.data.model.ForwardingConfig
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

data class EncryptedSmsResult(
    val formattedSmsPayload: String,
    val ivBase64: String,
    val cipherBase64: String,
    val tagBase64: String,
    val simBindingToken: String?
)

data class DecryptedSmsResult(
    val success: Boolean,
    val plaintext: String? = null,
    val errorMessage: String? = null,
    val simVerified: Boolean = false
)

/**
 * Android Native AES-256-GCM Cryptographic Engine (SEC-SMS-V2).
 *
 * Security Guarantees:
 * - Strictly enforces 256-bit (32-byte / 64-hex-char) AES keys (no silent downgrade to AES-128).
 * - Fresh 96-bit CSPRNG IV per message via SecureRandom.
 * - Authenticated Additional Data (AAD) binds envelope version, static recipient email, and SIM binding tag
 *   so an attacker cannot tamper with headers, strip SIM binding, or replay across recipients.
 * - Keyed HMAC-SHA256 SIM binding prevents offline brute-force recovery of SIM ICCID from intercepted emails.
 * - Constant-time tag comparison (MessageDigest.isEqual) and zeroization of transient key byte buffers.
 */
object AndroidCryptoEngine {

    private const val ALGORITHM = "AES/GCM/NoPadding"
    private const val HMAC_ALGORITHM = "HmacSHA256"
    private const val TAG_LENGTH_BITS = 128
    private const val IV_LENGTH_BYTES = 12
    private const val REQUIRED_KEY_BYTES = 32
    const val ENVELOPE_PREFIX_V2 = "SEC-SMS-V2"

    fun encrypt(
        plaintext: String,
        keyHex: String,
        targetSimIdentifier: String? = null,
        boundRecipientEmail: String = ForwardingConfig.STATIC_DESTINATION_EMAIL
    ): EncryptedSmsResult {
        require(ForwardingConfig.isValidAes256KeyHex(keyHex)) {
            "Invalid AES-256 key: must be a high-entropy 64-character hex string (256 bits)."
        }

        val keyBytes = hexToBytes(keyHex)
        require(keyBytes.size == REQUIRED_KEY_BYTES) {
            "AES-256 key must be exactly 32 bytes."
        }

        return try {
            val secretKey: SecretKey = SecretKeySpec(keyBytes, "AES")

            val iv = ByteArray(IV_LENGTH_BYTES)
            SecureRandom().nextBytes(iv)

            val simTag: String? = if (!targetSimIdentifier.isNullOrBlank()) {
                computeKeyedSimTag(targetSimIdentifier, keyBytes)
            } else {
                null
            }

            val aadString = buildAad(boundRecipientEmail, simTag)

            val cipher = Cipher.getInstance(ALGORITHM)
            val gcmSpec = GCMParameterSpec(TAG_LENGTH_BITS, iv)
            cipher.init(Cipher.ENCRYPT_MODE, secretKey, gcmSpec)
            cipher.updateAAD(aadString.toByteArray(StandardCharsets.UTF_8))

            val cipherWithTag = cipher.doFinal(plaintext.toByteArray(StandardCharsets.UTF_8))
            val cipherLength = cipherWithTag.size - (TAG_LENGTH_BITS / 8)
            val ciphertextOnly = cipherWithTag.copyOfRange(0, cipherLength)
            val authTag = cipherWithTag.copyOfRange(cipherLength, cipherWithTag.size)

            val ivB64 = Base64.encodeToString(iv, Base64.NO_WRAP)
            val cipherB64 = Base64.encodeToString(ciphertextOnly, Base64.NO_WRAP)
            val tagB64 = Base64.encodeToString(authTag, Base64.NO_WRAP)

            val envelope = if (simTag != null) {
                "$ENVELOPE_PREFIX_V2:$ivB64:$cipherB64:$tagB64:$simTag"
            } else {
                "$ENVELOPE_PREFIX_V2:$ivB64:$cipherB64:$tagB64"
            }

            EncryptedSmsResult(
                formattedSmsPayload = envelope,
                ivBase64 = ivB64,
                cipherBase64 = cipherB64,
                tagBase64 = tagB64,
                simBindingToken = simTag
            )
        } finally {
            keyBytes.fill(0)
        }
    }

    fun decrypt(
        encryptedPayload: String,
        keyHex: String,
        currentDeviceSimIdentifier: String? = null,
        boundRecipientEmail: String = ForwardingConfig.STATIC_DESTINATION_EMAIL
    ): DecryptedSmsResult {
        if (!ForwardingConfig.isValidAes256KeyHex(keyHex)) {
            return DecryptedSmsResult(
                success = false,
                errorMessage = "Invalid AES-256 key format. Supply a valid 64-character hex key."
            )
        }

        val trimmed = encryptedPayload.trim()
        if (!trimmed.startsWith("$ENVELOPE_PREFIX_V2:")) {
            return DecryptedSmsResult(
                success = false,
                errorMessage = "Unsupported or malformed encrypted envelope (expected $ENVELOPE_PREFIX_V2)."
            )
        }

        val parts = trimmed.split(":")
        if (parts.size != 4 && parts.size != 5) {
            return DecryptedSmsResult(
                success = false,
                errorMessage = "Malformed encrypted envelope structure."
            )
        }

        val ivB64 = parts[1]
        val cipherB64 = parts[2]
        val tagB64 = parts[3]
        val expectedSimTag = if (parts.size == 5) parts[4] else null

        val keyBytes = hexToBytes(keyHex)
        return try {
            // Constant-time keyed HMAC-SHA256 SIM verification gate (never leaks expected tag)
            if (expectedSimTag != null) {
                if (currentDeviceSimIdentifier.isNullOrBlank()) {
                    return DecryptedSmsResult(
                        success = false,
                        errorMessage = "Receiver SIM identifier required to unlock this package."
                    )
                }
                val currentSimTag = computeKeyedSimTag(currentDeviceSimIdentifier, keyBytes)
                val matched = MessageDigest.isEqual(
                    currentSimTag.toByteArray(StandardCharsets.UTF_8),
                    expectedSimTag.toByteArray(StandardCharsets.UTF_8)
                )
                if (!matched) {
                    return DecryptedSmsResult(
                        success = false,
                        errorMessage = "SIM verification failed: active device SIM does not match package lock."
                    )
                }
            }

            val secretKey: SecretKey = SecretKeySpec(keyBytes, "AES")
            val iv = Base64.decode(ivB64, Base64.NO_WRAP)
            val cipherOnly = Base64.decode(cipherB64, Base64.NO_WRAP)
            val authTag = Base64.decode(tagB64, Base64.NO_WRAP)

            if (iv.size != IV_LENGTH_BYTES || authTag.size != (TAG_LENGTH_BITS / 8)) {
                return DecryptedSmsResult(
                    success = false,
                    errorMessage = "Malformed cryptographic parameters in envelope."
                )
            }

            val cipherWithTag = ByteArray(cipherOnly.size + authTag.size)
            System.arraycopy(cipherOnly, 0, cipherWithTag, 0, cipherOnly.size)
            System.arraycopy(authTag, 0, cipherWithTag, cipherOnly.size, authTag.size)

            val cipher = Cipher.getInstance(ALGORITHM)
            val gcmSpec = GCMParameterSpec(TAG_LENGTH_BITS, iv)
            cipher.init(Cipher.DECRYPT_MODE, secretKey, gcmSpec)
            cipher.updateAAD(buildAad(boundRecipientEmail, expectedSimTag).toByteArray(StandardCharsets.UTF_8))

            val decryptedBytes = cipher.doFinal(cipherWithTag)
            DecryptedSmsResult(
                success = true,
                plaintext = String(decryptedBytes, StandardCharsets.UTF_8),
                simVerified = expectedSimTag != null
            )
        } catch (_: Exception) {
            DecryptedSmsResult(
                success = false,
                errorMessage = "Authentication failed: wrong AES-256 key, tampered package, or mismatched recipient."
            )
        } finally {
            keyBytes.fill(0)
        }
    }

    /**
     * Domain-separated HMAC-SHA256 keyed with the 256-bit secret key so SIM ICCIDs
     * cannot be offline brute-forced from an intercepted email envelope.
     */
    private fun computeKeyedSimTag(simDetails: String, keyBytes: ByteArray): String {
        val mac = Mac.getInstance(HMAC_ALGORITHM)
        mac.init(SecretKeySpec(keyBytes, HMAC_ALGORITHM))
        val input = "SIM-BIND-V2:${simDetails.trim().lowercase()}"
        val digest = mac.doFinal(input.toByteArray(StandardCharsets.UTF_8))
        return bytesToHex(digest).substring(0, 32) // 128-bit keyed tag
    }

    private fun buildAad(recipientEmail: String, simTag: String?): String {
        val normRecipient = recipientEmail.trim().lowercase()
        val simPart = simTag ?: "NONE"
        return "$ENVELOPE_PREFIX_V2|TO:$normRecipient|SIM:$simPart"
    }

    fun generateRandomKeyHex(): String {
        val bytes = ByteArray(REQUIRED_KEY_BYTES)
        SecureRandom().nextBytes(bytes)
        return bytesToHex(bytes)
    }

    private fun hexToBytes(hex: String): ByteArray {
        val clean = hex.trim()
        val result = ByteArray(clean.length / 2)
        for (i in result.indices) {
            val index = i * 2
            result[i] = clean.substring(index, index + 2).toInt(16).toByte()
        }
        return result
    }

    private fun bytesToHex(bytes: ByteArray): String {
        val hexChars = CharArray(bytes.size * 2)
        val hexArray = "0123456789abcdef".toCharArray()
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xFF
            hexChars[i * 2] = hexArray[v ushr 4]
            hexChars[i * 2 + 1] = hexArray[v and 0x0F]
        }
        return String(hexChars)
    }
}
