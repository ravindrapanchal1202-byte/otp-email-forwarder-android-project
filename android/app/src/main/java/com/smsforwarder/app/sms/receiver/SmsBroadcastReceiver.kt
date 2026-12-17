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

/**
 * Manifest-declared event-driven SMS broadcast receiver.
 * Uses goAsync() and Dispatchers.IO to classify OTP messages and dispatch TLS SMTP email
 * without keeping an always-running foreground service alive.
 */
class SmsBroadcastReceiver : BroadcastReceiver() {

    private val receiverScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent == null || intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) {
            return
        }

        val pendingResult = goAsync()

        receiverScope.launch {
            try {
                val parsedMessage = SmsMessageParser.parse(intent)
                if (parsedMessage != null) {
                    val engine = ForwardingEngine.getInstance(context)
                    engine.processIncomingSms(parsedMessage)
                }
            } catch (_: Exception) {
                // Fail-safe: prevent any unhandled exception from crashing the system process
            } finally {
                try {
                    pendingResult.finish()
                } catch (_: Exception) {
                }
            }
        }
    }
}
