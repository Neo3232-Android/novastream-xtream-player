package com.neo.novastream.player

import com.neo.novastream.ui.L10n

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkRequest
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
 * Foreground service that owns a cast session (v1.2.96 DLNA;
 * audit slice 6: Chromecast relay casts too, so minimizing
 * the app cannot kill the phone relay the receiver fetches
 * from).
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

    /** Current DLNA generation, or null when another owner /
     *  a newer cast has superseded this service's cast. */
    private fun currentDlnaToken(): CastGate.Token? =
        CastGate.currentToken()?.takeIf {
            it.owner == CastOwnership.Owner.DLNA
        }

    /** Current relay-cast generation (DLNA or Chromecast). */
    private fun currentRelayToken(): CastGate.Token? =
        CastGate.currentToken()?.takeIf {
            it.owner == CastOwnership.Owner.DLNA ||
                it.owner == CastOwnership.Owner.CHROMECAST
        }

    // Auto-reconnect bookkeeping (bounded: max 3 attempts,
    // >=20s apart, reset whenever the TV answers live).
    @Volatile
    private var reconnectAttempts = 0

    @Volatile
    private var lastReconnectAtMs = 0L

    @Volatile
    private var unreachablePolls = 0

    @Volatile
    private var serviceStartedAtMs = 0L

    private val reconnectLock = Any()

    @Volatile
    private var reconnectInFlight = false

    private var networkCallback: ConnectivityManager.NetworkCallback? =
        null

    /**
     * Network-change recovery: Wi-Fi drop/reconnect can change
     * the phone's LAN IP, killing the relay URL the TV holds.
     * On a new network, rebind the relay if the IP changed and
     * re-send playback at the exact saved position. All work
     * runs on the service IO scope — never the main thread.
     */
    private fun registerNetworkCallback() {
        if (networkCallback != null) return
        val manager =
            getSystemService(ConnectivityManager::class.java) ?: return
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                scope.launch {
                    val token = currentDlnaToken()
                        ?: return@launch
                    if (DlnaRelay.castState !=
                        DlnaRelay.CastState.LIVE
                    ) {
                        return@launch
                    }
                    val moved = runCatching {
                        DlnaRelay.refreshLanAddress()
                    }.getOrDefault(false)
                    DlnaRelay.noteEvent(
                        if (moved) {
                            "Network back, relay address changed"
                        } else {
                            "Network back"
                        },
                    )
                    if ((moved || unreachablePolls >= 2) &&
                        CastGate.isCurrent(token)
                    ) {
                        attemptReconnect("network change")
                    }
                }
            }

            override fun onLost(network: Network) {
                DlnaRelay.noteEvent("Network lost; waiting to recover")
            }
        }
        runCatching {
            manager.registerNetworkCallback(
                NetworkRequest.Builder().build(), callback,
            )
            networkCallback = callback
        }
    }

    private fun unregisterNetworkCallback() {
        val callback = networkCallback ?: return
        networkCallback = null
        runCatching {
            getSystemService(ConnectivityManager::class.java)
                ?.unregisterNetworkCallback(callback)
        }
    }

    /**
     * Re-send the cast to the TV at the exact saved position
     * after it became unreachable (Wi-Fi blip, TV sleep/wake).
     * Capped and backed off so a dead TV is never hammered.
     */
    private suspend fun attemptReconnect(reason: String) {
        val token = currentDlnaToken() ?: return
        val device = DlnaRelay.castDevice ?: return
        if (DlnaRelay.castState != DlnaRelay.CastState.LIVE) return
        val now = System.currentTimeMillis()
        val relayUrl = DlnaRelay.fullUrl()
        if (relayUrl.isBlank()) return
        // Audit2 #27: atomic check+claim, one reconnect only.
        synchronized(reconnectLock) {
            if (reconnectInFlight || reconnectAttempts >= 3 ||
                now - lastReconnectAtMs < 20_000L
            ) {
                return
            }
            reconnectInFlight = true
            reconnectAttempts++
            lastReconnectAtMs = now
        }
        DlnaRelay.noteEvent(
            "Auto-reconnect $reconnectAttempts/3 ($reason)",
        )
        DlnaRelay.clearClip()
        val ok = try {
            runCatching {
            Dlna.playOn(
                device = device,
                url = "",
                relayUrl = relayUrl,
                ext = DlnaRelay.castExt,
                title = DlnaRelay.castTitle,
                posterUrl = DlnaRelay.castPosterUrl,
                startMs = DlnaRelay.lastPositionMs,
                isLive = DlnaRelay.castIsLive,
                durationMs = DlnaRelay.lastDurationMs
                    .coerceAtLeast(DlnaRelay.castDurationMs),
                subtitleUrl = DlnaRelay.subtitleUrl(),
            )
            }.isSuccess
        } finally {
            reconnectInFlight = false
        }
        if (!CastGate.isCurrent(token)) return
        DlnaRelay.noteEvent(
            if (ok) "Auto-reconnect OK, resumed on TV"
            else "Auto-reconnect failed",
        )
        if (ok) {
            reconnectAttempts = 0
            unreachablePolls = 0
            DlnaRelay.markCastLive()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    // Stop (Chromecast/DLNA) vs start paths each return
    // START_NOT_STICKY at their own exit.
    @Suppress("ReturnCount")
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
            val relayToken = currentRelayToken()
            if (relayToken?.owner ==
                CastOwnership.Owner.CHROMECAST
            ) {
                scope.launch {
                    if (!CastGate.isCurrent(relayToken)) {
                        return@launch
                    }
                    CastSupport.disconnect(this@DlnaCastService)
                    CastGate.release(relayToken)
                    DlnaRelay.stop(preserveEnded = true)
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
                return START_NOT_STICKY
            }
            val token = currentDlnaToken()
            if (token != null) DlnaRelay.markCastStopping()
            val device = DlnaRelay.castDevice
            scope.launch {
                if (token == null || !CastGate.isCurrent(token)) {
                    // Stale Stop: never kill a newer cast, but
                    // if no cast owns the service, die (audit2
                    // #27 — stale Stop used to linger forever).
                    if (currentRelayToken() == null) {
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    }
                    return@launch
                }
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
                if (!CastGate.isCurrent(token)) return@launch
                CastGate.release(token)
                DlnaRelay.stop(preserveEnded = true)
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
            return START_NOT_STICKY
        }
        if (serviceStartedAtMs == 0L) {
            serviceStartedAtMs = System.currentTimeMillis()
        }
        val deviceName = intent?.getStringExtra(EXTRA_DEVICE).orEmpty()
        val title = intent?.getStringExtra(EXTRA_TITLE).orEmpty()
        startForegroundCompat(buildNotification(deviceName, title))
        registerNetworkCallback()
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
            var chromecastDeadPolls = 0
            var deadPolls = 0
            var sawToken = false
            while (isActive) {
                delay(5_000L)
                val relayToken = currentRelayToken()
                if (relayToken?.owner ==
                    CastOwnership.Owner.CHROMECAST
                ) {
                    // Keep-alive only: the receiver drives
                    // transport. If the session is gone for
                    // ~15s (disconnected on the TV / Cast
                    // button) or the relay died, clean up so
                    // the foreground service cannot linger.
                    val sessionAlive = CastSupport
                        .currentSession(this@DlnaCastService) !=
                        null
                    if (sessionAlive && DlnaRelay.isRunning) {
                        chromecastDeadPolls = 0
                        continue
                    }
                    if (++chromecastDeadPolls < 3) continue
                    if (!CastGate.isCurrent(relayToken)) continue
                    DlnaRelay.noteEvent(
                        "Chromecast session ended; stopping relay",
                    )
                    CastGate.release(relayToken)
                    DlnaRelay.stop(preserveEnded = true)
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                    break
                }
                val token = currentDlnaToken()
                val device = DlnaRelay.castDevice
                if (token == null || device == null) {
                    // Audit2 #27: bounded linger. After a cast
                    // existed, 3 dead polls end the service;
                    // never-acquired token gets 60s from start.
                    deadPolls++
                    val expired = if (sawToken) {
                        deadPolls >= 3
                    } else {
                        serviceStartedAtMs > 0L &&
                            System.currentTimeMillis() -
                            serviceStartedAtMs > 60_000L
                    }
                    if (expired && currentRelayToken() == null) {
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                        break
                    }
                    continue
                }
                sawToken = true
                deadPolls = 0
                if (DlnaRelay.isStuckStarting()) {
                    // STARTING never confirmed within the timeout:
                    // clear it so replay/phone playback is not
                    // blocked by a dead cast forever.
                    if (!CastGate.isCurrent(token)) continue
                    DlnaRelay.noteEvent("Cast stuck STARTING; clearing")
                    val pos = DlnaRelay.lastPositionMs
                    val dur = DlnaRelay.lastDurationMs
                    if (pos > 0L) {
                        DlnaRelay.progressSaver?.invoke(pos, dur)
                    }
                    CastGate.release(token)
                    DlnaRelay.stop(preserveEnded = true)
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                    break
                }
                if (DlnaRelay.castState ==
                    DlnaRelay.CastState.STOPPING ||
                    DlnaRelay.castState == DlnaRelay.CastState.IDLE
                ) {
                    // Terminal state must not linger forever.
                    if (++deadPolls >= 6 &&
                        CastGate.isCurrent(token)
                    ) {
                        CastGate.release(token)
                        DlnaRelay.stop(preserveEnded = true)
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                        break
                    }
                    continue
                }
                deadPolls = 0
                // TV-side quit detection (v1.2.98): if the user
                // stops the cast on the TV itself, the transport
                // goes terminal. Without this the dead cast was
                // adopted forever on replay while the phone also
                // autoplayed. Guards inside externalStopConfirmed
                // keep start/seek rebuffering from false-firing.
                val transport = runCatching {
                    Dlna.transportState(device)
                }.getOrNull()
                if (!CastGate.isCurrent(token)) continue
                if (transport == null) {
                    // TV unreachable (Wi-Fi blip / TV sleep):
                    // after ~15s, try to resume it in place.
                    unreachablePolls++
                    if (unreachablePolls >= 3) {
                        attemptReconnect("TV unreachable")
                    }
                    continue
                }
                unreachablePolls = 0
                if (DlnaRelay.isTerminalTransport(transport)) {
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
                        CastGate.release(token)
                        DlnaRelay.stop(preserveEnded = true)
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                        break
                    }
                    continue
                }
                if (DlnaRelay.isLiveTransport(transport)) {
                    terminalPolls = 0
                    reconnectAttempts = 0
                    DlnaRelay.markCastLive()
                }
                val (pos, dur) = runCatching {
                    Dlna.effectivePositionInfo(device)
                }.getOrNull() ?: continue
                if (!CastGate.isCurrent(token)) continue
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
        unregisterNetworkCallback()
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
                    CHANNEL_ID, L10n.t("Casting to TV"),
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = L10n.t(
                        "Keeps the stream to your TV alive in the background",
                    )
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
            .setContentTitle(L10n.t(heading))
            .setContentText(
                title.ifBlank { L10n.t("Streamora is relaying to your TV") },
            )
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openIntent)
            .addAction(
                android.R.drawable.ic_media_pause, L10n.t("Stop casting"),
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
