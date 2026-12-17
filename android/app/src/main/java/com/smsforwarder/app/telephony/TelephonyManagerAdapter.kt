package com.smsforwarder.app.telephony

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.telephony.SmsManager
import com.smsforwarder.app.sms.receiver.SmsDeliveredReceiver
import com.smsforwarder.app.sms.receiver.SmsSentReceiver
import java.util.concurrent.atomic.AtomicInteger

interface TelephonyAdapter {
    fun sendSms(
        destination: String,
        messageText: String,
        subscriptionId: Int = -1
    ): SendResult

    sealed class SendResult {
        data class Submitted(val partCount: Int) : SendResult()
        data class Failed(val reason: String, val throwable: Throwable? = null) : SendResult()
    }
}

/**
 * Modern Android 13+ (API 33-35) TelephonyAdapter using strictly non-deprecated
 * context.getSystemService(SmsManager::class.java) and createForSubscriptionId().
 */
class AndroidTelephonyAdapter(private val context: Context) : TelephonyAdapter {

    private val requestCodeGenerator = AtomicInteger(1000)

    override fun sendSms(
        destination: String,
        messageText: String,
        subscriptionId: Int
    ): TelephonyAdapter.SendResult {
        return try {
            val baseSmsManager = context.getSystemService(SmsManager::class.java)
                ?: return TelephonyAdapter.SendResult.Failed("SmsManager service unavailable on device")

            val smsManager = if (subscriptionId >= 0) {
                baseSmsManager.createForSubscriptionId(subscriptionId)
            } else {
                baseSmsManager
            }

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
                    putExtra(SmsSentReceiver.EXTRA_DESTINATION, destination)
                    putExtra(SmsSentReceiver.EXTRA_PART_INDEX, i)
                    putExtra(SmsSentReceiver.EXTRA_TOTAL_PARTS, parts.size)
                    putExtra(SmsSentReceiver.EXTRA_TIMESTAMP, System.currentTimeMillis())
                }
                sentIntents.add(PendingIntent.getBroadcast(context, reqCode, sentIntent, flags))

                val deliveryIntent = Intent(context, SmsDeliveredReceiver::class.java).apply {
                    putExtra(SmsDeliveredReceiver.EXTRA_DESTINATION, destination)
                    putExtra(SmsDeliveredReceiver.EXTRA_PART_INDEX, i)
                    putExtra(SmsDeliveredReceiver.EXTRA_TOTAL_PARTS, parts.size)
                }
                deliveryIntents.add(PendingIntent.getBroadcast(context, reqCode + 50000, deliveryIntent, flags))
            }

            smsManager.sendMultipartTextMessage(
                destination,
                null,
                parts,
                sentIntents,
                deliveryIntents
            )

            TelephonyAdapter.SendResult.Submitted(parts.size)
        } catch (e: SecurityException) {
            TelephonyAdapter.SendResult.Failed("SMS permission revoked or unauthorized", e)
        } catch (e: Exception) {
            TelephonyAdapter.SendResult.Failed("Telephony error: ${e.message}", e)
        }
    }
}
