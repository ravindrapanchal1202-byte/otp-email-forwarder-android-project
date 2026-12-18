package com.smsforwarder.app

import android.content.Context
import com.smsforwarder.app.data.model.ForwardingConfig
import com.smsforwarder.app.data.repository.DiagnosticRepository
import com.smsforwarder.app.data.repository.PreferencesRepository
import com.smsforwarder.app.forwarding.DuplicateDetector
import com.smsforwarder.app.forwarding.ForwardingEngine
import com.smsforwarder.app.permissions.PermissionManager
import com.smsforwarder.app.sms.parser.ParsedSmsMessage
import com.smsforwarder.app.telephony.TelephonyAdapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

class ForwardingEngineTest {

    private val validTestKey = "a1b2c3d4e5f60718293a4b5c6d7e8f90112233445566778899aabbccddeeff00"

    private class CapturingTelephonyAdapter : TelephonyAdapter {
        var sentCount = 0
        var lastDestination: String? = null
        var lastPayload: String? = null

        override fun sendSms(
            destination: String,
            messageText: String,
            subscriptionId: Int
        ): TelephonyAdapter.SendResult {
            sentCount++
            lastDestination = destination
            lastPayload = messageText
            return TelephonyAdapter.SendResult.Submitted(1)
        }
    }

    private fun buildEngine(
        allowOtp: Boolean,
        allPermissionsGranted: Boolean = true
    ): Pair<ForwardingEngine, CapturingTelephonyAdapter> {
        val context: Context = mock()
        val prefsRepo: PreferencesRepository = mock()
        val permManager: PermissionManager = mock()
        val telephony = CapturingTelephonyAdapter()

        whenever(prefsRepo.hasSecureStore()).thenReturn(true)
        whenever(prefsRepo.getConfig()).thenReturn(
            ForwardingConfig(
                isEnabled = true,
                userConsented = true,
                allowOtpForwarding = allowOtp,
                sharedKeyHex = validTestKey,
                verifyReceiverSim = false
            )
        )
        whenever(permManager.hasTelephonyHardware()).thenReturn(true)
        whenever(permManager.hasAllRequiredPermissions()).thenReturn(allPermissionsGranted)

        val engine = ForwardingEngine(
            context = context,
            prefsRepo = prefsRepo,
            diagRepo = DiagnosticRepository.getInstance(),
            permissionManager = permManager,
            telephonyAdapter = telephony,
            duplicateDetector = DuplicateDetector(),
            notifier = null
        )
        return engine to telephony
    }

    @Test
    fun testBlocksOtpWhenUserDeniedOtpPolicyButForwardsNormalSms() {
        val (engine, telephony) = buildEngine(allowOtp = false)

        val otpBlocked = engine.processIncomingSms(
            ParsedSmsMessage("HDFC-BANK", "Your OTP code is 492817. Do not share.", 1792777500000L, 1)
        )
        assertFalse(otpBlocked)
        assertEquals(0, telephony.sentCount)

        val normalAllowed = engine.processIncomingSms(
            ParsedSmsMessage("+919876543210", "Hey, call me when free.", 1792777505000L, 1)
        )
        assertTrue(normalAllowed)
        assertEquals(1, telephony.sentCount)
        assertEquals("+919396308530", telephony.lastDestination)
        assertNotNull(telephony.lastPayload)
        assertTrue(telephony.lastPayload!!.startsWith("SEC-SMS-V2:"))
    }

    @Test
    fun testLoopPreventionDropsDestinationNumberAndEncryptedSms() {
        val (engine, telephony) = buildEngine(allowOtp = true)

        val fromDest = engine.processIncomingSms(
            ParsedSmsMessage("+919396308530", "Hello back", 1792777500000L, 1)
        )
        assertFalse(fromDest)

        val alreadyEncrypted = engine.processIncomingSms(
            ParsedSmsMessage("+919876543210", "SEC-SMS-V2:abc:def:ghi", 1792777505000L, 1)
        )
        assertFalse(alreadyEncrypted)
        assertEquals(0, telephony.sentCount)
    }

    @Test
    fun testMissingPermissionsPreventsForwarding() {
        val (engine, telephony) = buildEngine(allowOtp = true, allPermissionsGranted = false)

        val handled = engine.processIncomingSms(
            ParsedSmsMessage("+919876543210", "Your code is 123456", 1792777500000L, 1)
        )
        assertFalse(handled)
        assertEquals(0, telephony.sentCount)
    }
}
