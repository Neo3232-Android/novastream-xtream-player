package com.neo.novastream.data

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * EPG reminder alarms (Batch D): one scheduler used by the
 * ViewModel (add/remove), backup import (restore) and the boot
 * receiver (re-arm after reboot / app update — AlarmManager
 * alarms do not survive either, so reminders silently died
 * before this).
 */
object ReminderScheduler {

    /** Fire this long before the programme starts. */
    const val LEAD_MS: Long = 5L * 60 * 1000

    /** Trigger time, or null when already too late. Pure. */
    fun triggerMs(startEpochSec: Long, nowMs: Long): Long? {
        val trigger = startEpochSec * 1000L - LEAD_MS
        return trigger.takeIf { it > nowMs }
    }

    /** Reminders still worth arming. Pure + unit-tested. */
    fun futureReminders(
        reminders: List<EpgReminder>,
        nowMs: Long,
    ): List<EpgReminder> =
        reminders.filter { triggerMs(it.startEpochSec, nowMs) != null }

    private fun pendingIntent(
        context: Context,
        reminder: EpgReminder,
    ): PendingIntent {
        val intent = Intent(context, ReminderReceiver::class.java)
            .setData(
                android.net.Uri.parse(
                    "streamora://reminder/" +
                        android.net.Uri.encode(reminder.id),
                ),
            )
            .apply {
                putExtra(ReminderReceiver.EXTRA_CHANNEL, reminder.channelName)
                putExtra(ReminderReceiver.EXTRA_TITLE, reminder.programTitle)
                putExtra(ReminderReceiver.EXTRA_CHANNEL_ID, reminder.channelId)
                putExtra(ReminderReceiver.EXTRA_REMINDER_ID, reminder.id)
            }
        return PendingIntent.getBroadcast(
            context, reminder.id.hashCode(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or
                PendingIntent.FLAG_IMMUTABLE,
        )
    }

    /** Arm one reminder; false when it is already too late. */
    fun schedule(context: Context, reminder: EpgReminder): Boolean {
        val trigger = triggerMs(
            reminder.startEpochSec, System.currentTimeMillis(),
        ) ?: return false
        val alarm = context.getSystemService(Context.ALARM_SERVICE)
            as AlarmManager
        return runCatching {
            alarm.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP, trigger,
                pendingIntent(context, reminder),
            )
            true
        }.getOrDefault(false)
    }

    fun cancel(context: Context, reminder: EpgReminder) {
        val alarm = context.getSystemService(Context.ALARM_SERVICE)
            as AlarmManager
        runCatching { alarm.cancel(pendingIntent(context, reminder)) }
    }

    /**
     * Re-arm every future reminder and return the kept list
     * (past ones pruned). Used on boot, app update, app launch
     * and backup import.
     */
    fun rearmAll(
        context: Context,
        reminders: List<EpgReminder>,
        nowMs: Long = System.currentTimeMillis(),
    ): List<EpgReminder> {
        val future = futureReminders(reminders, nowMs)
        future.forEach { schedule(context, it) }
        return future
    }
}

/**
 * Re-arms EPG reminders after reboot or app replacement.
 * Reads the persisted reminders off the main thread via
 * goAsync, prunes past ones, and saves the pruned list back.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED &&
            intent.action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            return
        }
        val pending = goAsync()
        val app = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val store = Store(app)
                val reminders = store.reminders.first()
                if (reminders.isNotEmpty()) {
                    val kept = ReminderScheduler.rearmAll(app, reminders)
                    if (kept.size != reminders.size) {
                        store.saveReminders(kept)
                    }
                }
            } catch (_: Exception) {
                // A failed re-arm must never crash boot handling;
                // the next app launch re-arms again.
            } finally {
                pending.finish()
            }
        }
    }
}
