package com.smsforwarder.app.sms.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import android.util.Log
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
            } catch (e: Exception) {
                Log.e(TAG, "Error handling SMS broadcast: ${e.javaClass.simpleName}")
            } finally {
                try {
                    pendingResult.finish()
                } catch (e: Exception) {
                    Log.w(TAG, "Failed finishing broadcast pendingResult: ${e.javaClass.simpleName}")
                }
            }
        }
    }

    companion object {
        private const val TAG = "SmsBroadcastReceiver"
        private const val BROADCAST_TIMEOUT_MS = 8_500L
        private val sharedScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    }
}
