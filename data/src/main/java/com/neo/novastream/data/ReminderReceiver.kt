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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Pure reminder-language decision (audit D), unit-tested. */
object ReminderText {
    fun isArabic(appLanguage: String, systemLanguage: String): Boolean =
        appLanguage.ifBlank { systemLanguage }
            .startsWith("ar", ignoreCase = true)

    /** Locale the notification resources resolve in. */
    fun locale(arabic: Boolean): java.util.Locale =
        if (arabic) {
            java.util.Locale.forLanguageTag("ar-EG")
        } else {
            java.util.Locale.ENGLISH
        }
}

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
        // Notification text follows the IN-APP language
        // (audit D), read off-main like BootReceiver; the
        // receiver context alone only knows the system locale
        // before Android 13 per-app locales.
        val pending = goAsync()
        val app = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val appLanguage = runCatching {
                    Store(app).settings.first().appLanguage
                }.getOrDefault("")
                val arabic = ReminderText.isArabic(
                    appLanguage,
                    java.util.Locale.getDefault().language,
                )
                post(context, intent, arabic)
            } finally {
                pending.finish()
            }
        }
    }

    private fun post(context: Context, intent: Intent, arabic: Boolean) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE)
            as NotificationManager
        // Locale-overridden context so string/plural resources
        // resolve in the app language, not the system one.
        val localized = context.createConfigurationContext(
            android.content.res.Configuration(
                context.resources.configuration,
            ).apply { setLocale(ReminderText.locale(arabic)) },
        )
        val channelName = intent.getStringExtra(EXTRA_CHANNEL) ?: "Streamora"
        val title = intent.getStringExtra(EXTRA_TITLE)
            ?: localized.getString(R.string.reminder_default_title)
        val channelId = intent.getStringExtra(EXTRA_CHANNEL_ID).orEmpty()
        val reminderId = intent.getStringExtra(EXTRA_REMINDER_ID).orEmpty()
        val notificationId = notificationId(reminderId, channelName, title)
        val channel = NotificationChannel(
            CHANNEL_ID,
            localized.getString(R.string.reminder_channel_name),
            NotificationManager.IMPORTANCE_HIGH,
        )
        manager.createNotificationChannel(channel)

        // By class name: :data must not depend on :app/MainActivity.
        val openIntent = Intent().setClassName(context.packageName, "com.neo.novastream.MainActivity")
            .setData(android.net.Uri.parse(
                "streamora://reminder/" +
                    android.net.Uri.encode(reminderId) + "/open",
            ))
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
                .setData(android.net.Uri.parse(
                    "streamora://reminder/" +
                        android.net.Uri.encode(reminderId) +
                        "/dismiss",
                ))
                .putExtra(EXTRA_NOTIFICATION_ID, notificationId),
            PendingIntent.FLAG_UPDATE_CURRENT or
                PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(
                localized.resources.getQuantityString(
                    R.plurals.reminder_starts_in_minutes,
                    5, channelName, 5,
                ),
            )
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(openPending)
            .addAction(
                android.R.drawable.ic_media_play,
                localized.getString(R.string.reminder_watch),
                openPending,
            )
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                localized.getString(R.string.reminder_dismiss),
                dismissPending,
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
        ): Int {
            val key = reminderId.ifBlank { channelName + title }
            var h = key.hashCode().toLong()
            h = h xor (h ushr 16)
            h *= 2246822519L
            return 9000 + ((h ushr 20).toInt() and 0x3FFF_FFFF)
        }
    }
}
