package com.neo.novastream.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import kotlinx.coroutines.delay
import java.util.Calendar

/**
 * Metered / Wi-Fi gating (Batch D).
 *
 * One cached network snapshot, updated by a single
 * ConnectivityManager callback, so hot paths (download chunk
 * loops, poster scroll, prefetch workers) never query the system
 * per item — they read a volatile value. All decisions are pure
 * functions of (settings, snapshot, time) and unit-tested.
 *
 * Semantics, deliberately explicit:
 *  - Data saver ON + metered network blocks BACKGROUND work:
 *    auto catalog refresh, rating/detail/episode prefetch, the
 *    automatic update check, and downloads/update downloads wait
 *    (they resume by themselves when the network becomes
 *    unmetered or Data saver is turned off). Manual refresh and
 *    manual update check are explicit taps and always run.
 *  - Wi-Fi-only downloads additionally require a Wi-Fi transport
 *    (a VPN over unmetered counts: the bytes still ride Wi-Fi;
 *    a VPN over metered mobile does not).
 *  - The download schedule window pauses downloads outside it.
 *  - Offline / unknown network never blocks by itself: attempts
 *    fail naturally with their existing errors instead of waiting
 *    forever for a snapshot that may never arrive. Wi-Fi-only is
 *    the exception — it positively requires Wi-Fi.
 */
data class NetSnapshot(
    val connected: Boolean = false,
    val wifi: Boolean = false,
    val metered: Boolean = false,
    val vpn: Boolean = false,
    /** P3: Android detected a captive portal (sign-in page);
     *  "connected" here cannot actually reach the internet. */
    val captivePortal: Boolean = false,
) {
    /** Bytes ride Wi-Fi (directly, or a VPN whose underlying
     *  network is unmetered). */
    val onWifi: Boolean get() = wifi || (vpn && connected && !metered)

    companion object {
        val UNKNOWN = NetSnapshot()
    }
}

enum class GateAction {
    AUTO_REFRESH,
    PREFETCH,
    DOWNLOAD,
    UPDATE_CHECK_AUTO,
    UPDATE_DOWNLOAD,
}

object NetworkGate {

    /**
     * Why [action] must wait right now, or null when it may run.
     * [minutesOfDay] is local time for the download schedule.
     * [pausedByUser] only applies to downloads.
     */
    fun blockReason(
        action: GateAction,
        settings: AppSettings,
        net: NetSnapshot,
        minutesOfDay: Int = minutesOfDayNow(),
        pausedByUser: Boolean = false,
    ): String? {
        if (action == GateAction.DOWNLOAD && pausedByUser) {
            return "Paused — tap Resume to continue."
        }
        if (net.captivePortal) {
            return when (action) {
                GateAction.DOWNLOAD ->
                    "Waiting for network sign-in " +
                        "(captive portal)."
                GateAction.UPDATE_DOWNLOAD ->
                    "Update download is waiting for network " +
                        "sign-in (captive portal)."
                GateAction.AUTO_REFRESH ->
                    "Auto-refresh is waiting for network " +
                        "sign-in (captive portal)."
                GateAction.PREFETCH ->
                    "Prefetch is paused (captive portal)."
                GateAction.UPDATE_CHECK_AUTO ->
                    "Update check skipped (captive portal)."
            }
        }
        if (settings.dataSaver && net.connected && net.metered) {
            return when (action) {
                GateAction.AUTO_REFRESH ->
                    "Auto-refresh is waiting for an unmetered " +
                        "connection (Data saver is on)."
                GateAction.PREFETCH ->
                    "Prefetch is paused on metered data (Data saver)."
                GateAction.DOWNLOAD ->
                    "Waiting for an unmetered connection — " +
                        "Data saver is on and this network is metered."
                GateAction.UPDATE_CHECK_AUTO ->
                    "Update check skipped on metered data (Data saver)."
                GateAction.UPDATE_DOWNLOAD ->
                    "Update download is paused on metered data " +
                        "(Data saver). Connect to Wi-Fi or turn " +
                        "Data saver off, then tap Update again."
            }
        }
        if (action == GateAction.DOWNLOAD) {
            if (settings.downloadWifiOnly && !net.onWifi) {
                return "Waiting for Wi-Fi (Wi-Fi-only downloads)."
            }
            if (settings.downloadScheduleEnabled &&
                !isWithinSchedule(
                    minutesOfDay,
                    settings.downloadScheduleStartHour,
                    settings.downloadScheduleEndHour,
                )
            ) {
                return "Waiting for the download schedule (" +
                    hourLabel(settings.downloadScheduleStartHour) +
                    "–" + hourLabel(settings.downloadScheduleEndHour) +
                    ")."
            }
        }
        return null
    }

    fun isAllowed(
        action: GateAction,
        settings: AppSettings,
        net: NetSnapshot,
        minutesOfDay: Int = minutesOfDayNow(),
        pausedByUser: Boolean = false,
    ): Boolean =
        blockReason(action, settings, net, minutesOfDay, pausedByUser) == null

    /**
     * Schedule window [startHour, endHour) local time, wrapping
     * midnight (22→6 runs overnight). start == end means all day,
     * so an equal pair can never wedge downloads forever.
     */
    fun isWithinSchedule(
        minutesOfDay: Int,
        startHour: Int,
        endHour: Int,
    ): Boolean {
        val start = startHour.coerceIn(0, 23) * 60
        val end = endHour.coerceIn(0, 23) * 60
        if (start == end) return true
        val now = minutesOfDay.coerceIn(0, 24 * 60 - 1)
        return if (start < end) {
            now in start until end
        } else {
            now >= start || now < end
        }
    }

    fun hourLabel(hour: Int): String =
        "%02d:00".format(java.util.Locale.US, hour.coerceIn(0, 23))

    fun minutesOfDayNow(): Int {
        val cal = Calendar.getInstance()
        return cal.get(Calendar.HOUR_OF_DAY) * 60 +
            cal.get(Calendar.MINUTE)
    }
}

/**
 * Process-wide cached network snapshot + change listeners.
 * Registered once from the ViewModel and the download service;
 * listeners fire only when the snapshot actually changes, so
 * deferred work (auto-refresh, prefetch) resumes exactly once
 * per transition instead of polling.
 */
object NetworkMonitor {

    @Volatile
    var snapshot: NetSnapshot = NetSnapshot.UNKNOWN
        private set

    @Volatile
    private var started = false

    private val listeners =
        java.util.concurrent.CopyOnWriteArrayList<(NetSnapshot) -> Unit>()

    fun addListener(listener: (NetSnapshot) -> Unit) {
        listeners.addIfAbsent(listener)
    }

    fun removeListener(listener: (NetSnapshot) -> Unit) {
        listeners.remove(listener)
    }

    // Lazy: object init must stay JVM-test-safe.
    private val mainHandler by lazy {
        android.os.Handler(android.os.Looper.getMainLooper())
    }

    private fun publish(next: NetSnapshot) {
        if (next == snapshot) return
        snapshot = next
        // Audit2 #16: ConnectivityManager callbacks arrive on a
        // binder thread; listeners touch ExoPlayer/Compose and
        // must run on main.
        mainHandler.post {
            listeners.forEach { runCatching { it(next) } }
        }
    }

    /** Pure capabilities -> snapshot mapping (unit-tested). */
    fun snapshotOf(
        hasInternet: Boolean,
        wifi: Boolean,
        vpn: Boolean,
        notMetered: Boolean,
        captivePortal: Boolean = false,
    ): NetSnapshot = NetSnapshot(
        connected = hasInternet,
        wifi = wifi,
        metered = hasInternet && !notMetered,
        vpn = vpn,
        captivePortal = captivePortal,
    )

    private fun read(cm: ConnectivityManager): NetSnapshot {
        val network = cm.activeNetwork ?: return NetSnapshot.UNKNOWN
        val caps = cm.getNetworkCapabilities(network)
            ?: return NetSnapshot.UNKNOWN
        return snapshotOf(
            hasInternet = caps.hasCapability(
                NetworkCapabilities.NET_CAPABILITY_INTERNET,
            ),
            wifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI),
            vpn = caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN),
            notMetered = caps.hasCapability(
                NetworkCapabilities.NET_CAPABILITY_NOT_METERED,
            ),
            captivePortal = caps.hasCapability(
                NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL,
            ),
        )
    }

    /** Current snapshot, refreshing the cache synchronously once
     *  when the monitor has not started yet (service cold path). */
    fun current(context: Context): NetSnapshot {
        if (!started) {
            runCatching {
                val cm = context.applicationContext.getSystemService(
                    Context.CONNECTIVITY_SERVICE,
                ) as ConnectivityManager
                publish(read(cm))
            }
        }
        return snapshot
    }

    @Synchronized
    fun ensureStarted(context: Context) {
        if (started) return
        val app = context.applicationContext
        val cm = runCatching {
            app.getSystemService(Context.CONNECTIVITY_SERVICE)
                as ConnectivityManager
        }.getOrNull() ?: return
        started = true
        runCatching { publish(read(cm)) }
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                runCatching { publish(read(cm)) }
            }

            override fun onLost(network: Network) {
                runCatching { publish(read(cm)) }
            }

            override fun onCapabilitiesChanged(
                network: Network,
                caps: NetworkCapabilities,
            ) {
                runCatching { publish(read(cm)) }
            }
        }
        runCatching {
            cm.registerNetworkCallback(
                NetworkRequest.Builder()
                    .addCapability(
                        NetworkCapabilities.NET_CAPABILITY_INTERNET,
                    )
                    .build(),
                callback,
            )
        }.onFailure {
            // Registration refused (rare OEM limits): fall back to
            // the one-shot snapshot; current() still refreshes
            // before the monitor counts as started... it is marked
            // started, so allow a later retry instead.
            started = false
        }
    }
}

/**
 * Shared download speed limiter: one token bucket for every
 * segment of a download, so the cap is the TOTAL rate, not
 * per-connection. Clock and sleeper are injectable for tests.
 * A limit of 0 (or negative) disables throttling entirely.
 */
class RateLimiter(
    private val limitBytesPerSec: () -> Long,
    private val nowMs: () -> Long = System::currentTimeMillis,
    private val sleep: suspend (Long) -> Unit = { delay(it) },
) {
    // P3: smooth token bucket (GCRA). The old fixed 1s window
    // allowed a 2x burst across the window boundary plus a full
    // chunk of overshoot. Here each chunk reserves its exact
    // transmission time; concurrent segments queue behind the
    // same virtual finish time, so the aggregate rate is the
    // cap at every instant, not just per window.
    private var virtualFinishMs = 0.0

    /** Current cap in bytes/sec (0 = unlimited). */
    fun currentLimit(): Long = limitBytesPerSec()

    /**
     * Account [bytes] just written; suspends until this chunk's
     * reserved slot. Called per written chunk (256 KB).
     */
    suspend fun throttle(bytes: Int) {
        val limit = limitBytesPerSec()
        if (limit <= 0L || bytes <= 0) return
        val waitMs = synchronized(this) {
            val now = nowMs().toDouble()
            // Idle time does not bank burst credit beyond one
            // chunk: the virtual clock never lags behind now.
            val start = maxOf(virtualFinishMs, now)
            virtualFinishMs = start + bytes * 1000.0 / limit
            // Wait until this chunk's slot begins.
            (start - now).toLong().coerceAtLeast(0L)
        }
        if (waitMs > 0L) sleep(waitMs)
    }

}
