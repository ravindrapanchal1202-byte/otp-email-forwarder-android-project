package com.smsforwarder.app.data.model

/**
 * Immutable configuration and runtime state for Encrypted SMS Forwarding.
 * Destination mobile number is hardcoded and locked to +919396308530.
 */
data class ForwardingConfig(
    val destinationNumber: String = STATIC_DESTINATION_MOBILE,
    val isEnabled: Boolean = false,
    val userConsented: Boolean = false,
    val allowOtpForwarding: Boolean = true,
    val encryptionEnabled: Boolean = true,
    val sharedKeyHex: String = "",
    val verifyReceiverSim: Boolean = true,
    val trustedSimIdentifier: String = "",
    val lastReceivedTimestamp: Long = 0L,
    val lastForwardAttemptTimestamp: Long = 0L,
    val lastForwardStatus: String = "Ready to forward encrypted SMS to $STATIC_DESTINATION_MOBILE",
    val lastErrorMessage: String? = null
) {
    val isForwardingReady: Boolean
        get() = destinationNumber == STATIC_DESTINATION_MOBILE &&
            isValidE164PhoneNumber(destinationNumber) &&
            isValidAes256KeyHex(sharedKeyHex)

    companion object {
        const val STATIC_DESTINATION_MOBILE = "+919396308530"

        private val E164_REGEX = Regex("^\\+[1-9]\\d{6,14}$")
        private val HEX_256_REGEX = Regex("^[0-9a-fA-F]{64}$")

        fun isValidE164PhoneNumber(number: String): Boolean {
            val cleaned = number.trim().replace(" ", "").replace("-", "")
            return E164_REGEX.matches(cleaned)
        }

        fun normalizeDigits(number: String): String {
            return number.filter { it.isDigit() }
        }

        fun isSameMobileNumber(sender: String, target: String = STATIC_DESTINATION_MOBILE): Boolean {
            val senderDigits = normalizeDigits(sender)
            val targetDigits = normalizeDigits(target)
            if (senderDigits.isEmpty() || targetDigits.isEmpty()) return false
            return senderDigits == targetDigits ||
                (senderDigits.length >= 10 && targetDigits.endsWith(senderDigits.takeLast(10)))
        }

        fun isValidAes256KeyHex(keyHex: String): Boolean {
            val cleaned = keyHex.trim()
            if (!HEX_256_REGEX.matches(cleaned)) return false
            return cleaned.lowercase().toSet().size >= 4
        }
    }
}
