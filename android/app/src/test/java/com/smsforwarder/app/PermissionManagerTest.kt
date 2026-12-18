package com.smsforwarder.app

import android.os.Build
import com.smsforwarder.app.permissions.AppPermission
import com.smsforwarder.app.permissions.PermissionDescriptor
import com.smsforwarder.app.permissions.PermissionManager
import com.smsforwarder.app.permissions.PermissionSnapshot
import com.smsforwarder.app.permissions.PermissionStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PermissionManagerTest {

    @Test
    fun testFirstLaunchMandatoryPermissionStatus() {
        val status = PermissionManager.resolveStatus(
            isApplicable = true,
            isGranted = false,
            isMandatory = true,
            wasPreviouslyRequested = false,
            shouldShowRationale = false
        )
        assertEquals(PermissionStatus.REQUIRED_NOT_REQUESTED, status)
    }

    @Test
    fun testDeniedOnceShowsRetryInsteadOfPermanentBlock() {
        val status = PermissionManager.resolveStatus(
            isApplicable = true,
            isGranted = false,
            isMandatory = true,
            wasPreviouslyRequested = true,
            shouldShowRationale = true
        )
        assertEquals(PermissionStatus.DENIED_CAN_RETRY, status)
    }

    @Test
    fun testPermanentlyDeniedTriggersSettingsRedirect() {
        val status = PermissionManager.resolveStatus(
            isApplicable = true,
            isGranted = false,
            isMandatory = true,
            wasPreviouslyRequested = true,
            shouldShowRationale = false
        )
        assertEquals(PermissionStatus.PERMANENTLY_DENIED, status)

        val descriptor = PermissionDescriptor(AppPermission.RECEIVE_SMS, status)
        assertTrue(descriptor.isBlocking)
        assertTrue(descriptor.needsSettingsRedirect)
        assertFalse(descriptor.canRequestInDialog)
    }

    @Test
    fun testOptionalPermissionDenialNeverBlocksApp() {
        val optionalStatus = PermissionManager.resolveStatus(
            isApplicable = true,
            isGranted = false,
            isMandatory = false,
            wasPreviouslyRequested = true,
            shouldShowRationale = false
        )
        assertEquals(PermissionStatus.OPTIONAL_DENIED, optionalStatus)

        val snapshot = PermissionSnapshot(
            items = listOf(
                PermissionDescriptor(AppPermission.RECEIVE_SMS, PermissionStatus.GRANTED),
                PermissionDescriptor(AppPermission.SEND_SMS, PermissionStatus.GRANTED),
                PermissionDescriptor(AppPermission.POST_NOTIFICATIONS, optionalStatus)
            ),
            hasTelephonyHardware = true,
            hasReadySim = true
        )
        assertTrue(snapshot.allMandatoryGranted)
        assertFalse(snapshot.hasAnyPermanentlyDeniedMandatory)
    }

    @Test
    fun testNotificationPermissionScopedToAndroid13Plus() {
        val api32Status = PermissionManager.resolveStatus(
            isApplicable = Build.VERSION_CODES.S_V2 >= AppPermission.POST_NOTIFICATIONS.minApiLevel,
            isGranted = false,
            isMandatory = false,
            wasPreviouslyRequested = false,
            shouldShowRationale = false
        )
        assertEquals(PermissionStatus.NOT_APPLICABLE_ON_OS, api32Status)

        val api33Status = PermissionManager.resolveStatus(
            isApplicable = Build.VERSION_CODES.TIRAMISU >= AppPermission.POST_NOTIFICATIONS.minApiLevel,
            isGranted = false,
            isMandatory = false,
            wasPreviouslyRequested = false,
            shouldShowRationale = false
        )
        assertEquals(PermissionStatus.OPTIONAL_NOT_REQUESTED, api33Status)
    }
}
