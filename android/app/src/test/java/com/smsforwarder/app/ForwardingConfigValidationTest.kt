package com.smsforwarder.app

import com.smsforwarder.app.data.model.ForwardingConfig
import com.smsforwarder.app.security.AndroidCryptoEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ForwardingConfigValidationTest {

    private val validTestKey = "a1b2c3d4e5f60718293a4b5c6d7e8f90112233445566778899aabbccddeeff00"

    @Test
    fun testStaticDestinationMobileIsHardcoded() {
        val config = ForwardingConfig(sharedKeyHex = validTestKey)
        assertEquals("+919396308530", config.destinationNumber)
        assertEquals("+919396308530", ForwardingConfig.STATIC_DESTINATION_MOBILE)
        assertTrue(ForwardingConfig.isValidE164PhoneNumber(config.destinationNumber))
        assertTrue(config.isForwardingReady)
    }

    @Test
    fun testE164ValidationAndLoopDetection() {
        assertTrue(ForwardingConfig.isValidE164PhoneNumber("+919396308530"))
        assertFalse(ForwardingConfig.isValidE164PhoneNumber("9396308530"))
        assertFalse(ForwardingConfig.isValidE164PhoneNumber("not-a-number"))

        assertTrue(ForwardingConfig.isSameMobileNumber("+919396308530"))
        assertTrue(ForwardingConfig.isSameMobileNumber("9396308530"))
        assertFalse(ForwardingConfig.isSameMobileNumber("+919876543210"))
    }

    @Test
    fun testAes256EncryptionRoundTripBoundToStaticNumber() {
        val simLock = "SIM_SLOT_1_TEST"
        val encrypted = AndroidCryptoEngine.encrypt(
            plaintext = "Your OTP code is 492817",
            keyHex = validTestKey,
            targetSimIdentifier = simLock
        )
        assertTrue(encrypted.formattedSmsPayload.startsWith("SEC-SMS-V2:"))

        val decrypted = AndroidCryptoEngine.decrypt(
            encryptedPayload = encrypted.formattedSmsPayload,
            keyHex = validTestKey,
            currentDeviceSimIdentifier = simLock
        )
        assertTrue(decrypted.success)
        assertTrue(decrypted.simVerified)
        assertEquals("Your OTP code is 492817", decrypted.plaintext)

        val wrongDest = AndroidCryptoEngine.decrypt(
            encryptedPayload = encrypted.formattedSmsPayload,
            keyHex = validTestKey,
            currentDeviceSimIdentifier = simLock,
            boundDestinationNumber = "+15551234567"
        )
        assertFalse(wrongDest.success)
    }

    @Test
    fun testAes256KeyValidation() {
        assertFalse(ForwardingConfig.isValidAes256KeyHex(""))
        assertFalse(ForwardingConfig.isValidAes256KeyHex("shortkey"))
        assertFalse(ForwardingConfig.isValidAes256KeyHex("0".repeat(64)))
        assertTrue(ForwardingConfig.isValidAes256KeyHex(validTestKey))
    }
}
