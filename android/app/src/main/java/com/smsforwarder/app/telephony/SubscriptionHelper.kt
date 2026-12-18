package com.smsforwarder.app.telephony

import android.annotation.SuppressLint
import android.content.Context
import android.telephony.SubscriptionInfo
import android.telephony.SubscriptionManager
import android.util.Log
import com.smsforwarder.app.data.model.SimSubscription
import com.smsforwarder.app.permissions.PermissionManager

/**
 * Queries active physical/eSIM subscriptions using modern typed getSystemService(SubscriptionManager::class.java).
 */
class SubscriptionHelper(private val context: Context) {

    private val permissionManager = PermissionManager(context)

    @SuppressLint("MissingPermission")
    fun getActiveSubscriptions(): List<SimSubscription> {
        if (!permissionManager.hasReadPhoneStatePermission()) {
            return emptyList()
        }

        val subscriptionManager = context.getSystemService(SubscriptionManager::class.java)
            ?: return emptyList()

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
            Log.w(TAG, "Unable to query active SIM subscriptions: ${e.javaClass.simpleName}")
            emptyList()
        }
    }

    companion object {
        private const val TAG = "SubscriptionHelper"
    }
}
