package com.smsforwarder.app.data.model

/**
 * High-integrity state machine states for SMS Forwarder.
 */
enum class ForwardingState {
    /** Destination phone number has not been configured yet. */
    UNCONFIGURED,

    /** Mandatory Android permissions (RECEIVE_SMS, SEND_SMS) are not fully granted. */
    PERMISSIONS_REQUIRED,

    /** Prerequisites satisfied, waiting for user to enable forwarding. */
    READY_TO_ENABLE,

    /** Actively listening for incoming SMS and forwarding to the configured destination. */
    ENABLED,

    /** Forwarding explicitly paused or stopped by user. Incoming SMS are ignored. */
    DISABLED,

    /** Telephony hardware unavailable, no active SIM, or carrier restrictions active. */
    BLOCKED,

    /** An unrecoverable operational error occurred requiring user intervention. */
    ERROR
}
