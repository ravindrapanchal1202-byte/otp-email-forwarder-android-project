package com.smsforwarder.app.notifications

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.smsforwarder.app.MainActivity
import com.smsforwarder.app.R
import com.smsforwarder.app.permissions.PermissionManager

/**
 * Privacy-safe notification dispatcher for delivery errors or permission revocation alerts.
 * Respects optional POST_NOTIFICATIONS on Android 13+ (API 33+) and never exposes SMS content.
 */
class ForwardingNotifier(
    private val context: Context,
    private val permissionManager: PermissionManager = PermissionManager(context)
) {
    private val notificationManager =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager

    fun ensureChannelCreated() {
        val manager = notificationManager ?: return
        val channelId = context.getString(R.string.notification_channel_id)
        if (manager.getNotificationChannel(channelId) != null) return

        val channel = NotificationChannel(
            channelId,
            context.getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = context.getString(R.string.notification_channel_desc)
        }
        manager.createNotificationChannel(channel)
    }

    fun notifyAlert(title: String, message: String) {
        if (!permissionManager.hasNotificationPermission()) return
        val manager = notificationManager ?: return
        ensureChannelCreated()

        val launchIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(
            context,
            100,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(
            context,
            context.getString(R.string.notification_channel_id)
        )
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(contentPendingIntent)
            .setAutoCancel(true)
            .build()

        manager.notify(ALERT_NOTIFICATION_ID, notification)
    }

    companion object {
        private const val ALERT_NOTIFICATION_ID = 2001
    }
}
