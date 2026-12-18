package com.smsforwarder.app

import com.smsforwarder.app.data.model.ForwardingConfig
import com.smsforwarder.app.telephony.TelephonyAdapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TelephonySendMockTest {

    private class MockTelephonyAdapter(
        var shouldSucceed: Boolean = true,
        var partCount: Int = 1,
        var failureReason: String = "Carrier rejection"
    ) : TelephonyAdapter {
        var lastDestination: String? = null
        var lastMessage: String? = null
        var lastSubId: Int = -1

        override fun sendSms(
            destination: String,
            messageText: String,
            subscriptionId: Int
        ): TelephonyAdapter.SendResult {
            lastDestination = destination
            lastMessage = messageText
            lastSubId = subscriptionId

            return if (shouldSucceed) {
                TelephonyAdapter.SendResult.Submitted(partCount)
            } else {
                TelephonyAdapter.SendResult.Failed(failureReason)
            }
        }
    }

    @Test
    fun testMockTelephonySubmissionSuccess() {
        val mock = MockTelephonyAdapter(shouldSucceed = true, partCount = 2)
        val result = mock.sendSms(ForwardingConfig.STATIC_DESTINATION_MOBILE, "SEC-SMS-V2:mock", 1)

        assertTrue(result is TelephonyAdapter.SendResult.Submitted)
        assertEquals(2, (result as TelephonyAdapter.SendResult.Submitted).partCount)
        assertEquals("+919396308530", mock.lastDestination)
        assertEquals(1, mock.lastSubId)
    }

    @Test
    fun testMockTelephonySubmissionFailure() {
        val mock = MockTelephonyAdapter(shouldSucceed = false, failureReason = "Radio turned off")
        val result = mock.sendSms(ForwardingConfig.STATIC_DESTINATION_MOBILE, "SEC-SMS-V2:mock", -1)

        assertTrue(result is TelephonyAdapter.SendResult.Failed)
        assertEquals("Radio turned off", (result as TelephonyAdapter.SendResult.Failed).reason)
    }
}
