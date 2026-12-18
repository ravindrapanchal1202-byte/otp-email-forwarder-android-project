package com.smsforwarder.app.telephony

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.telephony.SmsManager
import com.smsforwarder.app.data.model.ForwardingConfig
import com.smsforwarder.app.security.AndroidCryptoEngine
import com.smsforwarder.app.sms.receiver.SmsDeliveredReceiver
import com.smsforwarder.app.sms.receiver.SmsSentReceiver
import java.util.concurrent.atomic.AtomicInteger

interface TelephonyAdapter {
    fun sendSms(
        destination: String = ForwardingConfig.STATIC_DESTINATION_MOBILE,
        messageText: String,
        subscriptionId: Int = -1
    ): SendResult

    sealed class SendResult {
        data class Submitted(val partCount: Int) : SendResult()
        data class Failed(val reason: String, val throwable: Throwable? = null) : SendResult()
    }
}

/**
 * Hardened TelephonyAdapter supporting Android 8.0–15 (API 26–35) with fail-closed security gates:
 * 1. Destination mobile MUST match hardcoded ForwardingConfig.STATIC_DESTINATION_MOBILE (+919396308530).
 * 2. Outgoing SMS payload MUST be an authenticated SEC-SMS-V2 AES-256-GCM encrypted envelope.
 */
class AndroidTelephonyAdapter(private val context: Context) : TelephonyAdapter {

    private val requestCodeGenerator = AtomicInteger(1000)

    override fun sendSms(
        destination: String,
        messageText: String,
        subscriptionId: Int
    ): TelephonyAdapter.SendResult {
        val normalizedDest = destination.trim().replace(" ", "").replace("-", "")
        if (normalizedDest != ForwardingConfig.STATIC_DESTINATION_MOBILE) {
            return TelephonyAdapter.SendResult.Failed("Security Violation: Destination must match locked number ${ForwardingConfig.STATIC_DESTINATION_MOBILE}.")
        }

        if (!messageText.trim().startsWith(AndroidCryptoEngine.ENVELOPE_PREFIX_V2 + ":")) {
            return TelephonyAdapter.SendResult.Failed("Security Violation: Refusing to transmit unencrypted SMS.")
        }

        return try {
            val smsManager = resolveSmsManager(subscriptionId)
                ?: return TelephonyAdapter.SendResult.Failed("SmsManager service unavailable on device")

            val parts = smsManager.divideMessage(messageText)
            if (parts.isNullOrEmpty()) {
                return TelephonyAdapter.SendResult.Failed("Message body divided into zero parts")
            }

            val sentIntents = ArrayList<PendingIntent>(parts.size)
            val deliveryIntents = ArrayList<PendingIntent>(parts.size)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

            for (i in parts.indices) {
                val reqCode = requestCodeGenerator.incrementAndGet()

                val sentIntent = Intent(context, SmsSentReceiver::class.java).apply {
                    putExtra(SmsSentReceiver.EXTRA_DESTINATION, normalizedDest)
                    putExtra(SmsSentReceiver.EXTRA_PART_INDEX, i)
                    putExtra(SmsSentReceiver.EXTRA_TOTAL_PARTS, parts.size)
                    putExtra(SmsSentReceiver.EXTRA_TIMESTAMP, System.currentTimeMillis())
                }
                sentIntents.add(PendingIntent.getBroadcast(context, reqCode, sentIntent, flags))

                val deliveryIntent = Intent(context, SmsDeliveredReceiver::class.java).apply {
                    putExtra(SmsDeliveredReceiver.EXTRA_DESTINATION, normalizedDest)
                    putExtra(SmsDeliveredReceiver.EXTRA_PART_INDEX, i)
                    putExtra(SmsDeliveredReceiver.EXTRA_TOTAL_PARTS, parts.size)
                }
                deliveryIntents.add(PendingIntent.getBroadcast(context, reqCode + 50000, deliveryIntent, flags))
            }

            smsManager.sendMultipartTextMessage(
                normalizedDest,
                null,
                parts,
                sentIntents,
                deliveryIntents
            )

            TelephonyAdapter.SendResult.Submitted(parts.size)
        } catch (e: SecurityException) {
            TelephonyAdapter.SendResult.Failed("SEND_SMS permission revoked or unauthorized", e)
        } catch (e: Exception) {
            TelephonyAdapter.SendResult.Failed("Telephony error: ${e.message}", e)
        }
    }

    private fun resolveSmsManager(subscriptionId: Int): SmsManager? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val base = context.getSystemService(SmsManager::class.java) ?: return null
            if (subscriptionId >= 0) base.createForSubscriptionId(subscriptionId) else base
        } else {
            resolveLegacySmsManager(subscriptionId)
        }
    }

    @Suppress("DEPRECATION")
    private fun resolveLegacySmsManager(subscriptionId: Int): SmsManager? {
        return if (subscriptionId >= 0) {
            SmsManager.getSmsManagerForSubscriptionId(subscriptionId)
        } else {
            SmsManager.getDefault()
        }
    }
}
