package com.smsforwarder.app

import com.smsforwarder.app.forwarding.DuplicateDetector
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DuplicateDetectorTest {

    @Test
    fun testDetectsImmediateDuplicate() {
        val detector = DuplicateDetector(windowDurationMs = 60_000L)
        val sender = "+1234567890"
        val body = "Security Code: 99482"
        val timestamp = 1792777500000L

        // First presentation should not be duplicate
        val firstCheck = detector.isDuplicate(sender, body, timestamp)
        assertFalse(firstCheck)

        // Immediate duplicate presentation should be flagged as true
        val secondCheck = detector.isDuplicate(sender, body, timestamp)
        assertTrue(secondCheck)
    }

    @Test
    fun testDifferentMessagesNotFlaggedAsDuplicate() {
        val detector = DuplicateDetector(windowDurationMs = 60_000L)
        val sender = "+1234567890"
        val timestamp = 1792777500000L

        val isDup1 = detector.isDuplicate(sender, "Message 1", timestamp)
        val isDup2 = detector.isDuplicate(sender, "Message 2", timestamp)

        assertFalse(isDup1)
        assertFalse(isDup2)
    }

    @Test
    fun testDifferentSendersNotFlaggedAsDuplicate() {
        val detector = DuplicateDetector(windowDurationMs = 60_000L)
        val timestamp = 1792777500000L
        val body = "Common Alert Message"

        val isDup1 = detector.isDuplicate("+1111111111", body, timestamp)
        val isDup2 = detector.isDuplicate("+2222222222", body, timestamp)

        assertFalse(isDup1)
        assertFalse(isDup2)
    }
}
