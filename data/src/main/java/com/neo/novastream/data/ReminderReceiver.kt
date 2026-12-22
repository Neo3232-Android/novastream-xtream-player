@file:OptIn(androidx.media3.common.util.UnstableApi::class)
@file:Suppress("UnsafeOptInUsageError")

package com.neo.novastream.data

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.neo.novastream.data.DeepLink.Companion.withDeepLink

/**
 * Fires EPG programme reminders scheduled with AlarmManager.
 * Batch D: tap / "Watch" opens the channel (deep link into
 * Live, played once the catalog resolves it); "Dismiss"
 * clears the notification without opening the app.
 */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE)
            as NotificationManager
        if (intent.action == ACTION_DISMISS) {
            val id = intent.getIntExtra(EXTRA_NOTIFICATION_ID, 0)
            if (id != 0) runCatching { manager.cancel(id) }
            return
        }
        val channelName = intent.getStringExtra(EXTRA_CHANNEL) ?: "Streamora"
        val title = intent.getStringExtra(EXTRA_TITLE)
            ?: "Programme starting soon"
        val channelId = intent.getStringExtra(EXTRA_CHANNEL_ID).orEmpty()
        val reminderId = intent.getStringExtra(EXTRA_REMINDER_ID).orEmpty()
        val notificationId = notificationId(reminderId, channelName, title)
        val channel = NotificationChannel(
            CHANNEL_ID, "Programme reminders",
            NotificationManager.IMPORTANCE_HIGH,
        )
        manager.createNotificationChannel(channel)

        // By class name: :data must not depend on :app/MainActivity.
        val openIntent = Intent().setClassName(context.packageName, "com.neo.novastream.MainActivity")
            .addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP,
            )
            .withDeepLink("LIVE", channelId)
        val openPending = PendingIntent.getActivity(
            context, notificationId, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or
                PendingIntent.FLAG_IMMUTABLE,
        )
        val dismissPending = PendingIntent.getBroadcast(
            context, notificationId + 1,
            Intent(context, ReminderReceiver::class.java)
                .setAction(ACTION_DISMISS)
                .putExtra(EXTRA_NOTIFICATION_ID, notificationId),
            PendingIntent.FLAG_UPDATE_CURRENT or
                PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText("$channelName starts in 5 minutes")
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(openPending)
            .addAction(
                android.R.drawable.ic_media_play, "Watch", openPending,
            )
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                "Dismiss", dismissPending,
            )
            .build()
        runCatching { manager.notify(notificationId, notification) }
    }

    companion object {
        const val CHANNEL_ID = "epg_reminders"
        const val EXTRA_CHANNEL = "channel"
        const val EXTRA_TITLE = "title"
        const val EXTRA_CHANNEL_ID = "channelId"
        const val EXTRA_REMINDER_ID = "reminderId"
        private const val ACTION_DISMISS =
            "com.neo.novastream.action.DISMISS_REMINDER"
        private const val EXTRA_NOTIFICATION_ID = "notificationId"

        /** Stable per reminder so Watch/Dismiss target the same
         *  notification the alarm posted. Pure. */
        fun notificationId(
            reminderId: String,
            channelName: String,
            title: String,
        ): Int = if (reminderId.isNotBlank()) {
            9000 + (reminderId.hashCode() and 0xFFFF)
        } else {
            (channelName + title).hashCode()
        }
    }
}
