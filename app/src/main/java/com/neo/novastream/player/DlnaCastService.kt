package com.neo.novastream.player

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Foreground service that owns a DLNA cast session (v1.2.96).
 *
 * The phone relay streams the title to the TV, so the process
 * must survive the user minimizing the app — before this, Android
 * froze/killed the cached process and the TV lost its stream the
 * moment Mohammed switched away to send a message. A mediaPlayback
 * foreground service + the relay's Wi-Fi/wake locks keep the relay
 * serving at full speed in the background, with an ongoing
 * notification (tap = back to the app, Stop = end the cast).
 */
class DlnaCastService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        if (intent?.action == ACTION_STOP) {
            // Notification Stop: end TV playback + relay, then die.
            // startForeground first — a startForegroundService that
            // stops without it crashes the app on Android 12+.
            startForegroundCompat(buildNotification("", ""))
            DlnaRelay.markCastStopping()
            val device = DlnaRelay.castDevice
            scope.launch {
                // Save the exact TV spot before stopping so
                // replaying the title resumes there.
                if (device != null) {
                    runCatching {
                        val (pos, dur) =
                            Dlna.effectivePositionInfo(device)
                        if (pos > 0L) {
                            DlnaRelay.lastPositionMs = pos
                            DlnaRelay.lastDurationMs = dur
                            DlnaRelay.progressSaver?.invoke(pos, dur)
                        }
                    }
                    runCatching { Dlna.stop(device) }
                }
                DlnaRelay.stop(preserveEnded = true)
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
            return START_NOT_STICKY
        }
        val deviceName = intent?.getStringExtra(EXTRA_DEVICE).orEmpty()
        val title = intent?.getStringExtra(EXTRA_TITLE).orEmpty()
        startForegroundCompat(buildNotification(deviceName, title))
        startProgressPoll()
        return START_NOT_STICKY
    }

    private var pollStarted = false

    /**
     * Persist the TV's position every 5s from the service, not
     * just while the player screen is composed. Before this,
     * minimizing/quitting mid-cast froze the saved resume spot
     * at the pre-cast position, so replaying the title on TV
     * started from the beginning (or the stale spot).
     */
    private fun startProgressPoll() {
        if (pollStarted) return
        pollStarted = true
        scope.launch {
            var terminalPolls = 0
            while (isActive) {
                delay(5_000L)
                val device = DlnaRelay.castDevice ?: continue
                if (DlnaRelay.castState ==
                    DlnaRelay.CastState.STOPPING ||
                    DlnaRelay.castState == DlnaRelay.CastState.IDLE
                ) {
                    continue
                }
                // TV-side quit detection (v1.2.98): if the user
                // stops the cast on the TV itself, the transport
                // goes terminal. Without this the dead cast was
                // adopted forever on replay while the phone also
                // autoplayed. Guards inside externalStopConfirmed
                // keep start/seek rebuffering from false-firing.
                val transport = runCatching {
                    Dlna.transportState(device)
                }.getOrNull()
                if (transport != null &&
                    DlnaRelay.isTerminalTransport(transport)
                ) {
                    terminalPolls++
                    if (DlnaRelay.externalStopConfirmed(
                            transport, terminalPolls,
                        )
                    ) {
                        val pos = DlnaRelay.lastPositionMs
                        val dur = DlnaRelay.lastDurationMs
                        if (pos > 0L) {
                            DlnaRelay.progressSaver?.invoke(pos, dur)
                        }
                        DlnaRelay.stop(preserveEnded = true)
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                        break
                    }
                    continue
                }
                if (transport != null &&
                    DlnaRelay.isLiveTransport(transport)
                ) {
                    terminalPolls = 0
                    DlnaRelay.markCastLive()
                }
                val (pos, dur) = runCatching {
                    Dlna.effectivePositionInfo(device)
                }.getOrNull() ?: continue
                if (pos > 0L) {
                    DlnaRelay.lastPositionMs = pos
                    if (dur > 0L) DlnaRelay.lastDurationMs = dur
                    DlnaRelay.progressSaver?.invoke(
                        pos, dur.coerceAtLeast(DlnaRelay.lastDurationMs),
                    )
                }
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID, notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun buildNotification(
        deviceName: String,
        title: String,
    ): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager?.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID, "Casting to TV",
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description =
                        "Keeps the stream to your TV alive in the background"
                    setShowBadge(false)
                },
            )
        }
        val openIntent = PendingIntent.getActivity(
            this, 0,
            (packageManager.getLaunchIntentForPackage(packageName)
                ?: Intent(Intent.ACTION_MAIN)).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or
                PendingIntent.FLAG_IMMUTABLE,
        )
        val stopIntent = PendingIntent.getService(
            this, 1,
            Intent(this, DlnaCastService::class.java)
                .setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or
                PendingIntent.FLAG_IMMUTABLE,
        )
        val heading = if (deviceName.isBlank()) {
            "Casting to TV"
        } else {
            "Casting to $deviceName"
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(heading)
            .setContentText(
                title.ifBlank { "Streamora is relaying to your TV" },
            )
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openIntent)
            .addAction(
                android.R.drawable.ic_media_pause, "Stop casting",
                stopIntent,
            )
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "dlna_cast"
        private const val NOTIFICATION_ID = 4207
        private const val ACTION_STOP =
            "com.neo.novastream.action.DLNA_STOP"
        private const val EXTRA_DEVICE = "device"
        private const val EXTRA_TITLE = "title"

        /** Start (or refresh) the keep-alive service for a cast. */
        fun start(context: Context, deviceName: String, title: String) {
            runCatching {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, DlnaCastService::class.java)
                        .putExtra(EXTRA_DEVICE, deviceName)
                        .putExtra(EXTRA_TITLE, title),
                )
            }
        }

        fun stop(context: Context) {
            runCatching {
                context.stopService(
                    Intent(context, DlnaCastService::class.java),
                )
            }
        }
    }
}
