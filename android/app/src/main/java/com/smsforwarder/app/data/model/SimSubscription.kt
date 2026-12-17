package com.smsforwarder.app.data.model

/**
 * Representation of an active cellular SIM subscription for Dual-SIM / Multi-SIM routing.
 */
data class SimSubscription(
    val subscriptionId: Int,
    val slotIndex: Int,
    val displayName: String,
    val carrierName: String,
    val isDefault: Boolean = false
) {
    val title: String
        get() = "SIM ${slotIndex + 1}: $displayName ($carrierName)"
}
