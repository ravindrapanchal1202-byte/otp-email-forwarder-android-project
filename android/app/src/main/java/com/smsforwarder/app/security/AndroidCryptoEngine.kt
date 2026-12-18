package com.smsforwarder.app.security

import com.smsforwarder.app.data.model.ForwardingConfig
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.logging.Level
import java.util.logging.Logger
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
 * High-performance Android Native AES-256-GCM Cryptographic Engine (SEC-SMS-V2).
 *
 * - Uses standard java.util.Base64 (API 26+) — fast and JVM unit-test compatible.
 * - Reuses a single thread-safe SecureRandom instance.
 * - Binds ciphertext AAD strictly to the hardcoded destination mobile number (+919396308530)
 *   and optional keyed HMAC-SHA256 SIM lock tag.
 */
object AndroidCryptoEngine {

    private const val ALGORITHM = "AES/GCM/NoPadding"
    private const val HMAC_ALGORITHM = "HmacSHA256"
    private const val TAG_LENGTH_BITS = 128
    private const val IV_LENGTH_BYTES = 12
    private const val REQUIRED_KEY_BYTES = 32
    const val ENVELOPE_PREFIX_V2 = "SEC-SMS-V2"
    private val logger = Logger.getLogger("AndroidCryptoEngine")

    private val secureRandom = SecureRandom()
    private val base64Encoder = Base64.getEncoder()
    private val base64Decoder = Base64.getDecoder()
    private val hexArray = "0123456789abcdef".toCharArray()
    private val ENVELOPE_EXTRACT_REGEX =
        Regex("""SEC-SMS-V2:[A-Za-z0-9+/=]+:[A-Za-z0-9+/=]*:[A-Za-z0-9+/=]+(?::[0-9a-fA-F]{32})?""")

    fun encrypt(
        plaintext: String,
        keyHex: String,
        targetSimIdentifier: String? = null,
        boundDestinationNumber: String = ForwardingConfig.STATIC_DESTINATION_MOBILE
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
            secureRandom.nextBytes(iv)

            val simTag: String? = if (!targetSimIdentifier.isNullOrBlank()) {
                computeKeyedSimTag(targetSimIdentifier, keyBytes)
            } else {
                null
            }

            val aadString = buildAad(boundDestinationNumber, simTag)

            val cipher = Cipher.getInstance(ALGORITHM)
            cipher.init(Cipher.ENCRYPT_MODE, secretKey, GCMParameterSpec(TAG_LENGTH_BITS, iv))
            cipher.updateAAD(aadString.toByteArray(StandardCharsets.UTF_8))

            val cipherWithTag = cipher.doFinal(plaintext.toByteArray(StandardCharsets.UTF_8))
            val tagBytesCount = TAG_LENGTH_BITS / 8
            val cipherLength = cipherWithTag.size - tagBytesCount
            val ciphertextOnly = cipherWithTag.copyOfRange(0, cipherLength)
            val authTag = cipherWithTag.copyOfRange(cipherLength, cipherWithTag.size)

            val ivB64 = base64Encoder.encodeToString(iv)
            val cipherB64 = base64Encoder.encodeToString(ciphertextOnly)
            val tagB64 = base64Encoder.encodeToString(authTag)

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
        boundDestinationNumber: String = ForwardingConfig.STATIC_DESTINATION_MOBILE
    ): DecryptedSmsResult {
        if (!ForwardingConfig.isValidAes256KeyHex(keyHex)) {
            return DecryptedSmsResult(
                success = false,
                errorMessage = "Invalid AES-256 key format. Supply a valid 64-character hex key."
            )
        }

        val trimmed = encryptedPayload.trim()
        val envelopeToken = ENVELOPE_EXTRACT_REGEX.find(trimmed)?.value ?: trimmed
        if (!envelopeToken.startsWith("$ENVELOPE_PREFIX_V2:")) {
            return DecryptedSmsResult(
                success = false,
                errorMessage = "Unsupported or malformed encrypted envelope (expected $ENVELOPE_PREFIX_V2)."
            )
        }

        val parts = envelopeToken.split(":")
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
            val iv = base64Decoder.decode(ivB64)
            val cipherOnly = base64Decoder.decode(cipherB64)
            val authTag = base64Decoder.decode(tagB64)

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
            cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(TAG_LENGTH_BITS, iv))
            cipher.updateAAD(buildAad(boundDestinationNumber, expectedSimTag).toByteArray(StandardCharsets.UTF_8))

            val decryptedBytes = cipher.doFinal(cipherWithTag)
            DecryptedSmsResult(
                success = true,
                plaintext = String(decryptedBytes, StandardCharsets.UTF_8),
                simVerified = expectedSimTag != null
            )
        } catch (e: Exception) {
            logger.log(Level.FINE, "AES-256-GCM decrypt rejected: {0}", e.javaClass.simpleName)
            DecryptedSmsResult(
                success = false,
                errorMessage = "Authentication failed: wrong AES-256 key, tampered package, or mismatched destination."
            )
        } finally {
            keyBytes.fill(0)
        }
    }

    private fun computeKeyedSimTag(simDetails: String, keyBytes: ByteArray): String {
        val mac = Mac.getInstance(HMAC_ALGORITHM)
        mac.init(SecretKeySpec(keyBytes, HMAC_ALGORITHM))
        val input = "SIM-BIND-V2:${simDetails.trim().lowercase()}"
        val digest = mac.doFinal(input.toByteArray(StandardCharsets.UTF_8))
        return bytesToHex(digest, limitBytes = 16)
    }

    private fun buildAad(destinationNumber: String, simTag: String?): String {
        val normDest = destinationNumber.trim().replace(" ", "").replace("-", "")
        val simPart = simTag ?: "NONE"
        return "$ENVELOPE_PREFIX_V2|TO:$normDest|SIM:$simPart"
    }

    fun generateRandomKeyHex(): String {
        val bytes = ByteArray(REQUIRED_KEY_BYTES)
        secureRandom.nextBytes(bytes)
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

    fun bytesToHex(bytes: ByteArray, limitBytes: Int = bytes.size): String {
        val count = minOf(bytes.size, limitBytes)
        val hexChars = CharArray(count * 2)
        for (i in 0 until count) {
            val v = bytes[i].toInt() and 0xFF
            hexChars[i * 2] = hexArray[v ushr 4]
            hexChars[i * 2 + 1] = hexArray[v and 0x0F]
        }
        return String(hexChars)
    }
}
