package com.neo.novastream.data

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat

/** Fires EPG programme reminders scheduled with AlarmManager. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val channelName = intent.getStringExtra(EXTRA_CHANNEL) ?: "NovaStream"
        val title = intent.getStringExtra(EXTRA_TITLE) ?: "Programme starting soon"
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE)
            as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID, "Programme reminders", NotificationManager.IMPORTANCE_HIGH,
        )
        manager.createNotificationChannel(channel)
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText("$channelName starts in 5 minutes")
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        runCatching {
            manager.notify((channelName + title).hashCode(), notification)
        }
    }

    companion object {
        const val CHANNEL_ID = "epg_reminders"
        const val EXTRA_CHANNEL = "channel"
        const val EXTRA_TITLE = "title"
    }
}
