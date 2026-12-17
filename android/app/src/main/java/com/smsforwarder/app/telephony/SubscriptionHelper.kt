package com.smsforwarder.app.telephony

import android.annotation.SuppressLint
import android.content.Context
import android.telephony.SubscriptionInfo
import android.telephony.SubscriptionManager
import com.smsforwarder.app.data.model.SimSubscription
import com.smsforwarder.app.permissions.PermissionManager

/**
 * Helper to query active physical/eSIM subscriptions for Dual-SIM routing.
 */
class SubscriptionHelper(private val context: Context) {

    private val permissionManager = PermissionManager(context)

    @SuppressLint("MissingPermission")
    fun getActiveSubscriptions(): List<SimSubscription> {
        if (!permissionManager.hasReadPhoneStatePermission()) {
            return emptyList()
        }

        val subscriptionManager = context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE)
                as? SubscriptionManager ?: return emptyList()

        return try {
            val list: List<SubscriptionInfo>? = subscriptionManager.activeSubscriptionInfoList
            if (list.isNullOrEmpty()) {
                emptyList()
            } else {
                val defaultSubId = SubscriptionManager.getDefaultSmsSubscriptionId()
                list.map { info ->
                    SimSubscription(
                        subscriptionId = info.subscriptionId,
                        slotIndex = info.simSlotIndex,
                        displayName = info.displayName?.toString() ?: "SIM ${info.simSlotIndex + 1}",
                        carrierName = info.carrierName?.toString() ?: "Unknown Carrier",
                        isDefault = (info.subscriptionId == defaultSubId)
                    )
                }
            }
        } catch (e: Exception) {
            emptyList()
        }
    }
}
