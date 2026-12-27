package com.neo.novastream.data

/**
 * One connection budget for every provider stream the app opens
 * (audit slice 4): phone playback, downloads, live recording,
 * cast relay and multi-view all draw from the account's
 * max_connections. Unknown limit (null / <= 0, e.g. the panel
 * never reported it) is treated as 1 — never unlimited — so a
 * max-1 account can never be double-connected by accident.
 *
 * Accounting rules:
 *  - PLAYBACK and CAST are the same stream under one owner
 *    (CastGate), so they count once: max(playback, cast).
 *  - Downloads are the lowest priority: their gate waits while
 *    playback/cast/recording/multi-view would push the total
 *    over the limit, and their segment count is capped to the
 *    remaining budget.
 *  - Recording waits inside its capture window for a free slot
 *    instead of stealing the connection from playback.
 *  - Playback itself is never blocked (the user tapped play);
 *    it registers a lease so lower-priority work yields.
 */
// One budget API surface: pure decisions + live registry.
@Suppress("TooManyFunctions")
object ConnectionBudget {

    enum class Use { PLAYBACK, CAST, DOWNLOAD, RECORDING, MULTIVIEW }

    data class Active(
        val playback: Int = 0,
        val cast: Int = 0,
        val downloads: Int = 0,
        val recordings: Int = 0,
        val multiview: Int = 0,
    ) {
        /** Streams the provider sees: playback/cast count once. */
        val total: Int
            get() = maxOf(playback, cast) + downloads +
                recordings + multiview

        /** Total excluding [use] (for "can I start" checks). */
        fun totalExcluding(use: Use): Int = when (use) {
            Use.PLAYBACK -> maxOf(0, cast) + downloads +
                recordings + multiview
            Use.CAST -> playback + downloads + recordings +
                multiview
            Use.DOWNLOAD -> maxOf(playback, cast) + recordings +
                multiview
            Use.RECORDING -> maxOf(playback, cast) + downloads +
                multiview
            Use.MULTIVIEW -> maxOf(playback, cast) + downloads +
                recordings
        }
    }

    /** Unknown provider limit = 1, never unlimited. */
    fun effectiveLimit(providerMaxConnections: Int?): Int =
        providerMaxConnections?.takeIf { it > 0 } ?: 1

    /** Multi-view needs at least 2 simultaneous connections. */
    fun showMultiView(providerMaxConnections: Int?): Boolean =
        effectiveLimit(providerMaxConnections) > 1

    fun canStart(
        providerMaxConnections: Int?,
        active: Active,
        use: Use,
        requested: Int = 1,
    ): Boolean {
        val limit = effectiveLimit(providerMaxConnections)
        return active.totalExcluding(use) +
            requested.coerceAtLeast(1) <= limit
    }

    /** Slots left for [use] right now (never negative). */
    fun remaining(
        providerMaxConnections: Int?,
        active: Active,
        use: Use,
    ): Int = (effectiveLimit(providerMaxConnections) -
        active.totalExcluding(use)).coerceAtLeast(0)

    /**
     * Why a download must wait, or null when it may connect.
     * [segmentCount] is the parallelism it wants; a download
     * already running with several segments pauses when a
     * higher-priority stream takes a slot it was using.
     */
    fun downloadBlockReason(
        providerMaxConnections: Int?,
        active: Active,
        segmentCount: Int,
    ): String? {
        val limit = effectiveLimit(providerMaxConnections)
        val others = active.totalExcluding(Use.DOWNLOAD)
        if (others <= 0) return null
        return if (others + segmentCount.coerceAtLeast(1) > limit) {
            "Waiting — your account allows $limit connection" +
                (if (limit == 1) "" else "s") +
                " and another stream is using it. " +
                "The download continues automatically."
        } else {
            null
        }
    }

    /**
     * Why a recording must wait for a slot, or null. Downloads
     * do not block a recording: their gate yields as soon as
     * the recording registers intent. Playback/cast/multi-view
     * and other recordings do block (the recording waits
     * inside its window instead of stealing the connection).
     * [active] includes this recording's own intent lease.
     */
    fun recordingBlockReason(
        providerMaxConnections: Int?,
        active: Active,
    ): String? {
        val limit = effectiveLimit(providerMaxConnections)
        val others = maxOf(active.playback, active.cast) +
            active.multiview +
            (active.recordings - 1).coerceAtLeast(0)
        return if (others >= limit) {
            "Another stream is using your connection."
        } else {
            null
        }
    }

    fun recordingBlockReasonNow(): String? =
        recordingBlockReason(limit(), snapshot())

    /**
     * Does this catalog carry any EPG signal at all? An XMLTV
     * URL, a channel EPG id, or catch-up archive flags. When a
     * provider supplies none of these, guide entry points are
     * hidden instead of opening an empty guide. A null catalog
     * (still loading) is "unknown", not "no EPG".
     */
    @Volatile private var epgMemoCatalog: Catalog? = null
    @Volatile private var epgMemoResult: Boolean = false

    fun hasEpgData(catalog: Catalog?): Boolean {
        // Memoized by identity: this runs in composition and
        // must never rescan the live catalog per recomposition.
        val result = when {
            catalog == null -> true
            epgMemoCatalog === catalog -> epgMemoResult
            else -> (catalog.epgUrl.isNotBlank() ||
                catalog.live.any {
                    it.epgChannelId.isNotBlank() || it.tvArchive
                }).also {
                epgMemoCatalog = catalog
                epgMemoResult = it
            }
        }
        return result
    }

    // ---- Live registry (leases held by running work) ----

    private val lock = Any()
    private var providerLimit: Int? = null
    private val leases = HashMap<Use, MutableMap<Long, Int>>()
    private var nextLeaseId = 0L

    fun setProviderLimit(providerMaxConnections: Int?) {
        synchronized(lock) {
            // Unknown (null / <= 0) CLEARS any previous limit
            // (audit #2): switching from a limit-2 account to a
            // limit-1 account whose panel never reports
            // max_connections must not keep the stale 2, or
            // download + playback double-connect the max-1
            // account. Unknown folds to 1 in effectiveLimit.
            providerLimit = providerMaxConnections
                ?.takeIf { it > 0 }
        }
        notifyBudgetChanged()
    }

    /**
     * Listeners told whenever the budget picture changes (a
     * lease taken, the limit replaced) so lower-priority work
     * blocked in a socket read can react NOW instead of at
     * its next chunk (audit #22: a slow server held the
     * limit-1 slot up to the 20s read timeout after playback
     * started). Listeners run outside the budget lock and
     * must be cheap and non-blocking; they re-check
     * [downloadBlockReasonNow] themselves before acting, so
     * a change that does not block them costs nothing.
     */
    private val budgetListeners =
        java.util.concurrent.CopyOnWriteArrayList<() -> Unit>()

    /** Register [listener]; close the handle to unregister. */
    fun addBudgetListener(listener: () -> Unit): AutoCloseable {
        budgetListeners.add(listener)
        return AutoCloseable { budgetListeners.remove(listener) }
    }

    private fun notifyBudgetChanged() {
        for (listener in budgetListeners) {
            runCatching { listener() }
        }
    }

    fun limit(): Int = synchronized(lock) {
        effectiveLimit(providerLimit)
    }

    fun snapshot(): Active = synchronized(lock) {
        fun count(use: Use): Int =
            leases[use]?.values?.sum() ?: 0
        Active(
            playback = count(Use.PLAYBACK),
            cast = count(Use.CAST),
            downloads = count(Use.DOWNLOAD),
            recordings = count(Use.RECORDING),
            multiview = count(Use.MULTIVIEW),
        )
    }

    /** A held slot; [close] releases it exactly once. */
    class Lease internal constructor(
        private val use: Use,
        private val id: Long,
    ) : AutoCloseable {
        private var closed = false
        override fun close() {
            synchronized(lock) {
                if (closed) return
                closed = true
                leases[use]?.remove(id)
            }
        }
    }

    fun acquire(use: Use, count: Int = 1): Lease {
        val lease = synchronized(lock) {
            val id = ++nextLeaseId
            leases.getOrPut(use) { HashMap() }[id] =
                count.coerceAtLeast(1)
            Lease(use, id)
        }
        // A higher-priority lease (playback/cast/recording/
        // multi-view) may now block a running download that
        // is parked in a socket read: tell it immediately so
        // it can cancel its call and yield the slot (audit
        // #22) instead of overlapping playback for up to the
        // read timeout.
        if (use != Use.DOWNLOAD) notifyBudgetChanged()
        return lease
    }

    /**
     * Replace the anonymous count for [use] (multi-view slots
     * change as the user picks channels). Count 0 clears it.
     */
    fun setCount(use: Use, count: Int) {
        synchronized(lock) {
            val map = leases.getOrPut(use) { HashMap() }
            map.remove(ANONYMOUS_ID)
            if (count > 0) map[ANONYMOUS_ID] = count
        }
        if (use != Use.DOWNLOAD && count > 0) {
            notifyBudgetChanged()
        }
    }

    fun canStartNow(use: Use, requested: Int = 1): Boolean =
        canStart(limit(), snapshot(), use, requested)

    fun remainingNow(use: Use): Int =
        remaining(limit(), snapshot(), use)

    fun downloadBlockReasonNow(segmentCount: Int): String? =
        downloadBlockReason(limit(), snapshot(), segmentCount)

    fun resetForTest() {
        synchronized(lock) {
            providerLimit = null
            leases.clear()
            nextLeaseId = 0L
        }
        budgetListeners.clear()
    }

    private const val ANONYMOUS_ID = -1L
}
