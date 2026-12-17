package com.smsforwarder.app.sms.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import com.smsforwarder.app.forwarding.ForwardingEngine
import com.smsforwarder.app.sms.parser.SmsMessageParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Manifest-declared event-driven SMS broadcast receiver.
 * Reuses a shared SupervisorJob IO scope and enforces an 8.5s timeout inside goAsync()
 * to ensure ANR-free completion well within Android's 10s broadcast limit.
 */
class SmsBroadcastReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent == null || intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) {
            return
        }

        val pendingResult = goAsync()
        val appContext = context.applicationContext

        sharedScope.launch {
            try {
                withTimeoutOrNull(BROADCAST_TIMEOUT_MS) {
                    val parsedMessage = SmsMessageParser.parse(intent)
                    if (parsedMessage != null) {
                        ForwardingEngine.getInstance(appContext).processIncomingSms(parsedMessage)
                    }
                }
            } catch (_: Exception) {
                // Fail-safe: prevent unhandled exceptions from affecting system broadcast dispatch
            } finally {
                try {
                    pendingResult.finish()
                } catch (_: Exception) {
                }
            }
        }
    }

    companion object {
        private const val BROADCAST_TIMEOUT_MS = 8_500L
        private val sharedScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    }
}
