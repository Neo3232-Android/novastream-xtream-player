package com.neo.novastream.data

import android.content.Context
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Performance Engine coordinator (v1.2.380, Mohammed approved):
 * one bounded, fault-isolated admission layer for background
 * engines (Colour, Discovery, Recording, Effects, ratings/art
 * prefetch). Guarantees:
 * - Priority lanes with bounded concurrency (backpressure:
 *   excess work is rejected fast, never queued unbounded).
 * - Circuit breaker per lane: repeated failures open the lane
 *   for a cooldown, then one half-open probe; a sick engine
 *   can never herd retries into scroll/playback.
 * - Watchdog timeout per task; cancellation always propagates.
 * - Frame budget: non-urgent lanes yield while scrolling via
 *   [BackgroundWorkGate] (checked by callers / [admit]).
 * - Diagnostics counters + feature flags (kill switches) with
 *   safe defaults; no telemetry leaves the phone.
 * Animation v2 is untouched; this only governs background work.
 */
object PerformanceEngine {

    enum class Lane(val maxConcurrent: Int, val watchdogMs: Long) {
        /** User-visible compute (tapped section, refresh exit). */
        URGENT(2, 30_000L),
        DISCOVERY(1, 20_000L),
        COLOUR(1, 10_000L),
        PREFETCH(2, 15_000L),
        RECORDING(1, 60_000L),
        EFFECTS(1, 5_000L),
        /** Background sync (scheduled, never explicit tap). */
        SYNC(1, 60_000L),
        /** Catalog index/mirror passes. */
        CATALOG(1, 30_000L),
        /** Trailer search/resolve/segment warming. */
        TRAILER(1, 60_000L),
        /** Metadata enrichment (identity/cast/art records). */
        METADATA(2, 20_000L),
    }

    /** Screen budget (Phase 3): how much background work the
     *  visible screen tolerates. Player near-zero, Home/
     *  SeeAll/Movies-Series strict, Settings idle allows
     *  more. Set from navigation (section/SeeAll/player),
     *  never from content. */
    enum class ScreenBudget {
        HOME, SEE_ALL, BROWSE, PLAYER, SETTINGS, OTHER,
    }

    @Volatile
    var screenBudget: ScreenBudget = ScreenBudget.HOME
        private set

    fun setScreenBudget(budget: ScreenBudget) {
        if (screenBudget != budget) {
            screenBudget = budget
            notifyAdmissionChanged()
        }
    }

    // ---- Admission signal (core hardening) ----
    // Waiters (awaitAdmission / run / checkpoint) suspend on
    // this version instead of polling with fixed delays.
    // Every input that can flip an admission decision bumps
    // it: screen budget, critical sections, degradation and
    // learning changes, environment, scroll edges, breaker
    // open/close, and a lease slot freeing. The only timed
    // wake left is degraded-cooldown expiry, which no event
    // announces.
    private val admissionVersion = MutableStateFlow(0L)

    fun notifyAdmissionChanged() {
        admissionVersion.value += 1
    }

    /** Suspend until the next admission change, or until
     *  [timeoutMs] (degraded expiry) passes. No polling. */
    private suspend fun awaitAdmissionChange(timeoutMs: Long?) {
        val seen = admissionVersion.value
        if (timeoutMs == null) {
            admissionVersion.first { it != seen }
        } else {
            withTimeoutOrNull(timeoutMs.coerceAtLeast(1L)) {
                admissionVersion.first { it != seen }
            }
        }
    }

    fun screenBudgetFor(screen: String): ScreenBudget =
        when (screen.lowercase()) {
            "home" -> ScreenBudget.HOME
            "see_all", "seeall" -> ScreenBudget.SEE_ALL
            "vod", "series", "live", "search", "downloads" ->
                ScreenBudget.BROWSE
            "player" -> ScreenBudget.PLAYER
            "settings" -> ScreenBudget.SETTINGS
            else -> ScreenBudget.OTHER
        }

    // ---- Environment feedback (event-driven inputs) ----
    // Thermal/memory/battery/network arrive as OS callbacks
    // (MainActivity/NetworkMonitor), never polled here.
    @Volatile var thermalSevere: Boolean = false
        private set
    @Volatile var lowMemory: Boolean = false
        private set
    @Volatile var meteredNetwork: Boolean = false
        private set
    @Volatile var batterySaver: Boolean = false
        private set

    fun noteEnvironment(
        thermalSevere: Boolean = this.thermalSevere,
        lowMemory: Boolean = this.lowMemory,
        meteredNetwork: Boolean = this.meteredNetwork,
        batterySaver: Boolean = this.batterySaver,
    ) {
        val changed = this.thermalSevere != thermalSevere ||
            this.lowMemory != lowMemory ||
            this.meteredNetwork != meteredNetwork ||
            this.batterySaver != batterySaver
        this.thermalSevere = thermalSevere
        this.lowMemory = lowMemory
        this.meteredNetwork = meteredNetwork
        this.batterySaver = batterySaver
        if (changed) notifyAdmissionChanged()
    }

    private fun isHeavy(lane: Lane): Boolean = lane in setOf(
        Lane.DISCOVERY, Lane.CATALOG, Lane.COLOUR,
        Lane.TRAILER, Lane.SYNC,
    )

    /**
     * Pure screen-budget policy (Phase 3, behaviour-tested).
     * URGENT (user-tapped/visible) and RECORDING (exact
     * alarms) are exempt and counted urgent, never bypass.
     * Playback/touch/Animation v2/Featured glow are never
     * governed here: EFFECTS keeps its scroll exemption
     * everywhere except the player (near-zero budget).
     */
    fun budgetAllows(
        lane: Lane,
        screen: ScreenBudget,
        scrolling: Boolean,
        playback: Boolean,
        critical: Boolean,
        degraded: Boolean,
        thermalSevere: Boolean = false,
        lowMemory: Boolean = false,
        meteredNetwork: Boolean = false,
        batterySaver: Boolean = false,
    ): Boolean {
        if (lane == Lane.URGENT || lane == Lane.RECORDING) {
            return true
        }
        if (playback || screen == ScreenBudget.PLAYER) {
            return false
        }
        if (critical) return false
        if (scrolling && lane != Lane.EFFECTS) return false
        if (screen == ScreenBudget.SEE_ALL &&
            lane != Lane.PREFETCH && lane != Lane.EFFECTS
        ) {
            // See All grid owns the frame; Home discovery/
            // catalog/colour/sync/trailer/metadata wait
            // behind it. Ratings/art for the grid and the
            // Featured effect stay admitted (scroll-gated).
            return false
        }
        if (degraded) {
            // Settings/other idle screens still drain light
            // lanes; strict screens defer everything.
            val light = lane == Lane.PREFETCH ||
                lane == Lane.METADATA
            if (!light || (screen != ScreenBudget.SETTINGS &&
                    screen != ScreenBudget.OTHER)
            ) {
                return false
            }
        }
        if ((thermalSevere || lowMemory) &&
            (isHeavy(lane) || lane == Lane.EFFECTS)
        ) {
            return false
        }
        if (meteredNetwork && lane == Lane.TRAILER) {
            return false
        }
        if (batterySaver &&
            (lane == Lane.TRAILER || lane == Lane.PREFETCH)
        ) {
            return false
        }
        return true
    }

    // ---- Learning: per-lane budget multiplier ----
    // Jank spike shrinks every non-urgent lane's effective
    // concurrency; clean windows recover slowly. Hard
    // clamps: a lane can never learn itself to zero (work
    // would strand) or above its designed bound.
    const val MULTIPLIER_MIN = 0.25
    const val MULTIPLIER_MAX = 1.0

    fun learnDown(current: Double): Double =
        (current * 0.7).coerceIn(MULTIPLIER_MIN, MULTIPLIER_MAX)

    fun learnRecover(current: Double): Double =
        (current + 0.05).coerceIn(MULTIPLIER_MIN, MULTIPLIER_MAX)

    /** Floor, not ceil: a learned 0.7 on a 2-wide lane is
     *  really 1 concurrent (ceil made learning a no-op for
     *  every lane until the multiplier hit the floor). The
     *  maxOf(1, ...) clamp still prevents stranding. */
    fun effectiveConcurrency(lane: Lane, multiplier: Double): Int =
        maxOf(
            1,
            kotlin.math.floor(
                lane.maxConcurrent *
                    multiplier.coerceIn(
                        MULTIPLIER_MIN, MULTIPLIER_MAX,
                    ),
            ).toInt(),
        )

    fun laneMultiplier(lane: Lane): Double =
        state(lane).multiplier

    /** Below this multiplier a lane has learned that this
     *  device janks under it: admission itself tightens,
     *  not just concurrency (one learn-down is 0.7 and only
     *  narrows concurrency; a second spike reaches 0.49 and
     *  starts deferring). */
    const val LEARNED_STRICT_THRESHOLD = 0.6

    /**
     * Pure learned-deferral policy (behaviour-tested):
     * when [multiplier] < [LEARNED_STRICT_THRESHOLD],
     * non-urgent admission on strict screens (Home/SeeAll/
     * Browse/Player) is degraded-style light-lane only
     * (PREFETCH/METADATA, plus EFFECTS whose visible-glow
     * scroll exemption is preserved); idle screens
     * (Settings/Other) still drain every lane so learned
     * work is deferred, never stranded. URGENT/RECORDING
     * are always exempt.
     */
    fun learnedAllows(
        lane: Lane,
        screen: ScreenBudget,
        multiplier: Double,
    ): Boolean {
        if (lane == Lane.URGENT || lane == Lane.RECORDING) {
            return true
        }
        if (multiplier >= LEARNED_STRICT_THRESHOLD) return true
        if (screen == ScreenBudget.SETTINGS ||
            screen == ScreenBudget.OTHER
        ) {
            return true
        }
        return lane == Lane.PREFETCH ||
            lane == Lane.METADATA ||
            lane == Lane.EFFECTS
    }

    // ---- Learning persistence ----
    // Multipliers used to reset to 1.0 on every process
    // death, so the engine re-learned the same jank lesson
    // every launch. The store is injected (data-layer hook)
    // so tests use a fake and the app wires SharedPreferences
    // via [initLearningPersistence].
    @Volatile
    private var learningSave: ((Map<Lane, Double>) -> Unit)? = null

    /**
     * Install the learning store: [load] is read once now
     * and applied (clamped); [save] is called with the full
     * multiplier map only when a learn step actually changes
     * a value (change-throttled, never per frame).
     */
    fun installLearningStore(
        load: () -> Map<Lane, Double>,
        save: (Map<Lane, Double>) -> Unit,
    ) {
        learningSave = save
        val loaded = runCatching { load() }.getOrDefault(emptyMap())
        var changed = false
        for ((lane, multiplier) in loaded) {
            if (lane == Lane.URGENT || lane == Lane.RECORDING) {
                continue
            }
            val clamped = multiplier.coerceIn(
                MULTIPLIER_MIN, MULTIPLIER_MAX,
            )
            val st = state(lane)
            if (st.multiplier != clamped) {
                st.multiplier = clamped
                changed = true
            }
        }
        if (changed) notifyAdmissionChanged()
    }

    /** SharedPreferences wiring, same pattern as
     *  Updater.initPersistence. WIRING NEEDED (outside this
     *  file's scope): one call next to
     *  `Updater.initPersistence(getApplication())` in
     *  AppViewModel, i.e.
     *  `PerformanceEngine.initLearningPersistence(getApplication())`.
     *  Until then multipliers still learn in-process only. */
    fun initLearningPersistence(context: Context) {
        val sp = context.getSharedPreferences(
            "perf_engine_learning", Context.MODE_PRIVATE,
        )
        installLearningStore(
            load = {
                Lane.entries.associateWith { lane ->
                    sp.getFloat(
                        lane.name, MULTIPLIER_MAX.toFloat(),
                    ).toDouble()
                }
            },
            save = { multipliers ->
                val editor = sp.edit()
                for ((lane, multiplier) in multipliers) {
                    editor.putFloat(lane.name, multiplier.toFloat())
                }
                editor.apply()
            },
        )
    }

    /** Persist after a learn step; no-op when nothing
     *  changed or no store is installed. */
    private fun persistLearningIfChanged(changed: Boolean) {
        if (!changed) return
        val save = learningSave ?: return
        val snapshot = Lane.entries
            .filter { it != Lane.URGENT && it != Lane.RECORDING }
            .associateWith { state(it).multiplier }
        runCatching { save(snapshot) }
    }

    /** Kill switches; defaults preserve current behaviour. */
    object Flags {
        @Volatile var colourPrecompute: Boolean = true
        @Volatile var discoveryVerify: Boolean = true
        @Volatile var prefetch: Boolean = true
        @Volatile var effectsAmbient: Boolean = true
    }

    // ---- Critical sections + jank degradation (v1.2.385) ----
    // Audit: the coordinator only gated Discovery verify and
    // Colour precompute; Home derivation, catalog refresh,
    // art/rating prefetch and index builds bypassed it, and
    // JankStats counters never fed back into admission, so
    // background work kept landing in scroll frames.
    // Critical sections (Home Phase A, catalog refresh)
    // now hold ALL non-urgent background work through
    // BackgroundWorkGate.canRunNow, and a janky frame
    // window degrades admission for a cooldown.
    private val criticalDepth = AtomicInteger(0)
    @Volatile private var degradedUntilMs: Long = 0L
    private val windowFrames = AtomicInteger(0)
    private val windowJanky = AtomicInteger(0)

    fun beginCritical() {
        criticalDepth.incrementAndGet()
        notifyAdmissionChanged()
    }

    fun endCritical() {
        if (criticalDepth.updateAndGet { if (it > 0) it - 1 else 0 } == 0) {
            BackgroundWorkGate.onPosterActivity()
        }
        notifyAdmissionChanged()
    }

    fun isCritical(): Boolean = criticalDepth.get() > 0

    fun isDegraded(nowMs: Long = System.currentTimeMillis()): Boolean =
        nowMs < degradedUntilMs

    fun degradedRemainingMs(
        nowMs: Long = System.currentTimeMillis(),
    ): Long = maxOf(0L, degradedUntilMs - nowMs)

    /** Pure degradation policy for tests: a window with
     *  >=10% janky frames degrades background admission. */
    fun shouldDegrade(frames: Int, janky: Int): Boolean =
        frames >= JANK_WINDOW_FRAMES &&
            janky * 10 >= frames

    const val JANK_WINDOW_FRAMES = 120
    const val DEGRADED_COOLDOWN_MS = 15_000L

    data class LaneDiagnostics(
        val admitted: Long = 0,
        val rejectedBackpressure: Long = 0,
        val rejectedBreakerOpen: Long = 0,
        val succeeded: Long = 0,
        val failed: Long = 0,
        val watchdogTimeouts: Long = 0,
        val breakerOpens: Long = 0,
        val inFlight: Int = 0,
        val deferred: Long = 0,
        val cancelled: Long = 0,
        val bypassed: Long = 0,
        val urgent: Long = 0,
        val multiplier: Double = 1.0,
        /** Leases currently held in this lane. */
        val activeLeases: Int = 0,
        /** In-flight non-urgent work that should yield now
         *  (degraded/player/scroll/critical/learned). */
        val draining: Int = 0,
        /** Background work currently registered as unrouted. */
        val activeUnrouted: Int = 0,
        /** Heartbeat discrepancy: in-flight work with no
         *  admitted lease, plus routed registrations held
         *  past the grace window without attaching a lease. */
        val unregisteredInFlight: Int = 0,
    )

    private class LaneState(val lane: Lane) {
        val semaphore = Semaphore(lane.maxConcurrent)
        val admitted = AtomicLong(0)
        val rejectedBackpressure = AtomicLong(0)
        val rejectedBreakerOpen = AtomicLong(0)
        val succeeded = AtomicLong(0)
        val failed = AtomicLong(0)
        val watchdogTimeouts = AtomicLong(0)
        val breakerOpens = AtomicLong(0)
        val inFlight = AtomicInteger(0)
        val deferred = AtomicLong(0)
        val cancelled = AtomicLong(0)
        val bypassed = AtomicLong(0)
        val urgent = AtomicLong(0)
        @Volatile var multiplier: Double = 1.0
        val consecutiveFailures = AtomicInteger(0)
        @Volatile var breakerOpenUntilMs: Long = 0L
        @Volatile var halfOpenProbeInFlight: Boolean = false
    }

    private val lanes = ConcurrentHashMap<Lane, LaneState>()
    private fun state(lane: Lane): LaneState =
        lanes.getOrPut(lane) { LaneState(lane) }

    const val BREAKER_FAILURE_THRESHOLD = 3
    const val BREAKER_COOLDOWN_MS = 60_000L

    /** Pure breaker policy for tests. */
    fun breakerAllows(
        nowMs: Long,
        openUntilMs: Long,
        halfOpenProbeInFlight: Boolean,
    ): Boolean = nowMs >= openUntilMs && !halfOpenProbeInFlight

    // ---- In-flight registry + leases (core hardening) ----
    // admit() alone was check-only: a lane could pass the
    // check and then run unbounded, uncounted work. A Lease
    // is the bounded form: semaphore + learned effective
    // concurrency + breaker + budget are all acquired up
    // front, the work is registered (labelled) while it
    // runs, and close() records the outcome. run() is built
    // on leases; routed callers that manage their own
    // coroutine should hold a lease for the work's lifetime.
    private class InFlightEntry(
        val id: Long,
        val lane: Lane,
        val label: String,
        val startedMs: Long,
    ) {
        val draining = AtomicBoolean(false)
    }

    private val inFlightRegistry =
        ConcurrentHashMap<Long, InFlightEntry>()
    private val nextInFlightId = AtomicLong(0)

    private fun isExempt(lane: Lane): Boolean =
        lane == Lane.URGENT || lane == Lane.RECORDING

    /**
     * A held lane slot. [close] with the outcome records
     * success/failure into the breaker and diagnostics;
     * closing after [watchdogMs] records a watchdog timeout
     * (and a breaker failure) instead, matching run().
     * Idempotent: extra closes are ignored. The no-arg
     * [AutoCloseable.close] records success.
     */
    class Lease internal constructor(
        val lane: Lane,
        val label: String,
        val watchdogMs: Long,
        internal val entryId: Long,
        internal val halfOpenProbe: Boolean,
        private val startedMs: Long,
    ) : AutoCloseable {
        private val closed = AtomicBoolean(false)

        /** True once the held work has outlived its watchdog
         *  budget; close() then records a watchdog timeout. */
        val watchdogExceeded: Boolean
            get() = System.currentTimeMillis() - startedMs >
                watchdogMs

        fun close(success: Boolean) {
            if (!closed.compareAndSet(false, true)) return
            PerformanceEngine.releaseLease(
                this,
                if (success) LeaseOutcome.SUCCESS
                else LeaseOutcome.FAILURE,
            )
        }

        /** Cancellation outcome: counted, never a breaker
         *  failure (same as run() cancellation). */
        fun closeCancelled() {
            if (!closed.compareAndSet(false, true)) return
            PerformanceEngine.releaseLease(
                this, LeaseOutcome.CANCELLED,
            )
        }

        /** run() watchdog path: exact timeout accounting
         *  even if the clock has not quite passed the bound. */
        internal fun closeWatchdog() {
            if (!closed.compareAndSet(false, true)) return
            PerformanceEngine.releaseLease(
                this, LeaseOutcome.WATCHDOG,
            )
        }

        override fun close() = close(success = true)
    }

    private enum class LeaseReject { BUDGET, BREAKER, BACKPRESSURE }

    /**
     * Try to acquire a bounded lease for [lane]: budget
     * (incl. learned deferral) + breaker + learned effective
     * concurrency + semaphore, recording admitted/in-flight.
     * Returns null when refused (deferred/backpressure/
     * breaker counters record why). [ignoreScroll] is the
     * visible-effects exemption only. URGENT/RECORDING keep
     * their budget exemption but still take a bounded slot.
     */
    fun tryAcquireLease(
        lane: Lane,
        ignoreScroll: Boolean = false,
        label: String = "",
        watchdogMs: Long = lane.watchdogMs,
    ): Lease? = acquireLease(
        lane, ignoreScroll, label, watchdogMs,
        budgetAlreadyChecked = false,
    ).first

    /**
     * Run [block] holding a [lane] lease, waiting (signal-driven)
     * for admission + a free slot instead of reject-fast.
     * Post-refresh herd fix (v1.2.405, Mohammed GT 6 v1.2.404:
     * felt slower right after catalog refresh): the deferred
     * post-publish passes (indexes, smart rows, rating/art
     * plans, versions) only awaited admission, then ran in
     * parallel on Dispatchers.Default the moment the refresh
     * critical section ended. CATALOG is max-1, so holding its
     * lease serializes those heavy passes one at a time.
     * Breaker-open waits out the cooldown (bounded recheck,
     * whose expiry no event announces) rather than dropping
     * must-run work. Cancellation propagates and is never a
     * breaker failure.
     */
    suspend fun <T> withLease(
        lane: Lane,
        label: String = "",
        watchdogMs: Long = lane.watchdogMs,
        block: suspend () -> T,
    ): T {
        var lease: Lease? = null
        while (lease == null) {
            lease = tryAcquireLease(
                lane, label = label, watchdogMs = watchdogMs,
            )
            if (lease == null) {
                val breakerMs = state(lane).breakerOpenUntilMs -
                    System.currentTimeMillis()
                awaitAdmissionChange(
                    timeoutMs = when {
                        breakerMs > 0 -> breakerMs
                        else -> 5_000L
                    },
                )
            }
        }
        try {
            val value = block()
            lease.close(success = true)
            return value
        } catch (e: CancellationException) {
            lease.closeCancelled()
            throw e
        } catch (e: Throwable) {
            lease.close(success = false)
            throw e
        }
    }

    private fun acquireLease(
        lane: Lane,
        ignoreScroll: Boolean,
        label: String,
        watchdogMs: Long,
        budgetAlreadyChecked: Boolean,
    ): Pair<Lease?, LeaseReject?> {
        val st = state(lane)
        val now = System.currentTimeMillis()
        if (!budgetAlreadyChecked &&
            !admit(lane, nowMs = now, ignoreScroll = ignoreScroll)
        ) {
            val breakerOpen = st.breakerOpenUntilMs > now
            return null to if (breakerOpen) {
                LeaseReject.BREAKER
            } else {
                LeaseReject.BUDGET
            }
        }
        val halfOpen = st.breakerOpenUntilMs in 1..now
        if (!breakerAllows(
                now, st.breakerOpenUntilMs,
                st.halfOpenProbeInFlight && halfOpen,
            )
        ) {
            st.rejectedBreakerOpen.incrementAndGet()
            return null to LeaseReject.BREAKER
        }
        if (st.inFlight.get() >=
            effectiveConcurrency(lane, st.multiplier)
        ) {
            // Learned budget shrank this lane (jank history).
            st.rejectedBackpressure.incrementAndGet()
            return null to LeaseReject.BACKPRESSURE
        }
        if (!st.semaphore.tryAcquire()) {
            st.rejectedBackpressure.incrementAndGet()
            return null to LeaseReject.BACKPRESSURE
        }
        if (halfOpen) st.halfOpenProbeInFlight = true
        if (lane == Lane.URGENT) noteUrgent(lane)
        st.admitted.incrementAndGet()
        st.inFlight.incrementAndGet()
        val id = nextInFlightId.incrementAndGet()
        inFlightRegistry[id] = InFlightEntry(
            id = id, lane = lane,
            label = label.take(48), startedMs = now,
        )
        return Lease(
            lane = lane, label = label.take(48),
            watchdogMs = watchdogMs, entryId = id,
            halfOpenProbe = halfOpen, startedMs = now,
        ) to null
    }

    internal enum class LeaseOutcome {
        SUCCESS, FAILURE, CANCELLED, WATCHDOG,
    }

    private fun releaseLease(lease: Lease, outcome: LeaseOutcome) {
        val st = state(lease.lane)
        when {
            outcome == LeaseOutcome.CANCELLED ->
                st.cancelled.incrementAndGet()
            outcome == LeaseOutcome.WATCHDOG ||
                lease.watchdogExceeded -> {
                st.watchdogTimeouts.incrementAndGet()
                recordFailure(st)
            }
            outcome == LeaseOutcome.SUCCESS -> {
                st.succeeded.incrementAndGet()
                st.consecutiveFailures.set(0)
                if (st.breakerOpenUntilMs != 0L) {
                    st.breakerOpenUntilMs = 0L
                    notifyAdmissionChanged()
                }
            }
            else -> {
                st.failed.incrementAndGet()
                recordFailure(st)
            }
        }
        inFlightRegistry.remove(lease.entryId)
        st.inFlight.decrementAndGet()
        if (lease.halfOpenProbe) st.halfOpenProbeInFlight = false
        st.semaphore.release()
        // A slot freed: checkpoint/await waiters may proceed.
        notifyAdmissionChanged()
    }

    // ---- Bypass registration + heartbeat audit ----
    // bypassed used to be tautological: it only moved if a
    // caller confessed via noteBypass. Routed background
    // entry points now register (expectRouted) and attach
    // their lease; work registered unrouted counts as
    // bypassed immediately, and the heartbeat audit flags
    // routed registrations that never attach a lease and
    // in-flight work with no admitted lease behind it.
    const val HEARTBEAT_GRACE_MS = 5_000L

    class BackgroundWorkRegistration internal constructor(
        val lane: Lane,
        val routed: Boolean,
        val label: String,
        internal val id: Long,
        internal val createdMs: Long,
    ) : AutoCloseable {
        private val closed = AtomicBoolean(false)
        @Volatile internal var leaseEntryId: Long = -1L

        /** Link the lease this routed work acquired; clears
         *  it from the heartbeat discrepancy. */
        fun attach(lease: Lease) {
            leaseEntryId = lease.entryId
        }

        override fun close() {
            if (!closed.compareAndSet(false, true)) return
            PerformanceEngine.registrations.remove(id)
        }
    }

    private val registrations =
        ConcurrentHashMap<Long, BackgroundWorkRegistration>()
    private val nextRegistrationId = AtomicLong(0)

    /**
     * Register a background-work entry point. [routed]=true
     * declares the work goes through admission/a lease
     * (attach it); [routed]=false counts one bypass in
     * diagnostics immediately and stays visible as active
     * unrouted work until closed. Close when the work ends.
     */
    fun registerBackgroundWork(
        lane: Lane,
        routed: Boolean,
        label: String = "",
        nowMs: Long = System.currentTimeMillis(),
    ): BackgroundWorkRegistration {
        val registration = BackgroundWorkRegistration(
            lane = lane, routed = routed,
            label = label.take(48),
            id = nextRegistrationId.incrementAndGet(),
            createdMs = nowMs,
        )
        registrations[registration.id] = registration
        if (!routed) state(lane).bypassed.incrementAndGet()
        return registration
    }

    /** Routed-entry shorthand for [registerBackgroundWork]. */
    fun expectRouted(
        lane: Lane,
        label: String = "",
    ): BackgroundWorkRegistration =
        registerBackgroundWork(lane, routed = true, label = label)

    /**
     * Heartbeat audit: per lane, work that is in flight
     * without an admitted lease behind it, plus routed
     * registrations older than [HEARTBEAT_GRACE_MS] that
     * never attached a lease (declared routed, ran anyway).
     * Zero on a fully routed app; the wiring gate scans for
     * unregistered entry patterns statically, this catches
     * them at runtime.
     */
    fun heartbeatAudit(
        nowMs: Long = System.currentTimeMillis(),
    ): Map<Lane, Int> = Lane.entries.associateWith { lane ->
        val st = state(lane)
        val leased = inFlightRegistry.values.count {
            it.lane == lane
        }
        val unleasedInFlight =
            maxOf(0, st.inFlight.get() - leased)
        val staleRouted = registrations.values.count { reg ->
            reg.lane == lane && reg.routed &&
                reg.leaseEntryId < 0L &&
                nowMs - reg.createdMs > HEARTBEAT_GRACE_MS
        }
        unleasedInFlight + staleRouted
    }

    /**
     * Non-blocking admission CHECK ONLY (frame-budget
     * aware): it reserves nothing and bounds nothing — a
     * caller that then runs work must hold a [Lease] via
     * [tryAcquireLease] (or use [run]) for the work to be
     * bounded and counted. False when the lane breaker is
     * open, the learned multiplier defers the lane, or, for
     * non-urgent lanes, while scrolling/playback owns the
     * frame budget.
     */
    fun admit(
        lane: Lane,
        nowMs: Long = System.currentTimeMillis(),
        ignoreScroll: Boolean = false,
        countDeferred: Boolean = true,
    ): Boolean = admitInternal(
        lane, nowMs, ignoreScroll, countDeferred,
        countBreakerReject = true,
    )

    private fun admitInternal(
        lane: Lane,
        nowMs: Long,
        ignoreScroll: Boolean,
        countDeferred: Boolean,
        countBreakerReject: Boolean,
    ): Boolean {
        val st = state(lane)
        if (!breakerAllows(nowMs, st.breakerOpenUntilMs, false)) {
            if (countBreakerReject) {
                st.rejectedBreakerOpen.incrementAndGet()
            }
            return false
        }
        // One door (Phase 3): every background lane passes
        // the screen budget. ignoreScroll is the visible-
        // effects exemption only (glow never dims mid-fling);
        // it still obeys player/critical/thermal budgets.
        // Learned deferral (core hardening): a lane whose
        // multiplier was learned down defers on strict
        // screens even outside a degraded cooldown.
        val allowed = budgetAllows(
            lane = lane,
            screen = screenBudget,
            scrolling = !ignoreScroll &&
                BackgroundWorkGate.isScrolling(),
            playback = BackgroundWorkGate.isPlaybackActive(),
            critical = isCritical(),
            degraded = isDegraded(nowMs),
            thermalSevere = thermalSevere,
            lowMemory = lowMemory,
            meteredNetwork = meteredNetwork,
            batterySaver = batterySaver,
        ) && learnedAllows(lane, screenBudget, st.multiplier)
        if (!allowed && countDeferred) {
            st.deferred.incrementAndGet()
        }
        return allowed
    }

    /** Explicit user-tapped/urgent exemption: counted as
     *  urgent in diagnostics, never as bypass. */
    fun noteUrgent(lane: Lane) {
        state(lane).urgent.incrementAndGet()
    }

    /** A legacy path that ran background work without
     *  admission. Kept for compatibility; new entry points
     *  use [registerBackgroundWork]/[expectRouted] so bypass
     *  is detected by registration + heartbeat audit, not
     *  only by confession, and the wiring gate scans for
     *  unrouted background entry patterns. */
    fun noteBypass(lane: Lane) {
        state(lane).bypassed.incrementAndGet()
    }

    /**
     * Suspend until [lane] is admitted AND the scroll/
     * poster gate is idle+settled (stagger spreads lane
     * release). This is the one door routed background
     * paths wait at. Signal-driven: waiters wake on
     * [notifyAdmissionChanged] (screen/critical/degraded/
     * environment/scroll/breaker/lease changes); the only
     * timed wake is degraded-cooldown expiry. No polling.
     * Note admission alone bounds nothing — hold a [Lease]
     * (or use [run]) around the work itself.
     */
    suspend fun awaitAdmission(
        lane: Lane,
        staggerMs: Long = 0L,
    ) {
        // v1.2.415: re-admit AFTER the settle wait, same
        // race run() already fixed. Admission checked
        // before the wait went stale: scrolling/critical/
        // degraded starting during settle still released
        // catalog/sync/metadata work into the first fling.
        while (true) {
            // Breaker open: return at once (no gate wait)
            // so the caller takes its fallback path.
            if (!waitForAdmission(lane).first) return
            BackgroundWorkGate.awaitIdleStrict(
                staggerMs = staggerMs,
            )
            if (admit(lane, countDeferred = false)) return
        }
    }

    /** Signal wait shared by awaitAdmission/run.
     *  Returns (admitted, wasDeferred): admitted=false when
     *  the breaker is open (caller takes its fallback/
     *  rejection path instead of waiting out the cooldown). */
    private suspend fun waitForAdmission(
        lane: Lane,
    ): Pair<Boolean, Boolean> {
        var counted = false
        while (!admit(lane, countDeferred = !counted)) {
            counted = true
            if (state(lane).breakerOpenUntilMs >
                System.currentTimeMillis()
            ) {
                return false to true
            }
            val degradedMs = degradedRemainingMs()
            awaitAdmissionChange(
                timeoutMs = if (degradedMs > 0) degradedMs
                else null,
            )
        }
        return true to counted
    }

    // ---- Cooperative in-flight drain (core hardening) ----
    // Admission only gated work STARTING; work already in
    // flight kept running through a degradation. Long
    // routed work now checkpoints between chunks: it yields
    // (suspends, holding its lease) while the frame budget
    // is owned by scroll/player/critical/degraded/learned
    // deferral, and aborts if its lane breaker opens.

    /**
     * Cooperative checkpoint query: true when in-flight
     * [lane] work should yield now. URGENT/RECORDING never
     * yield; EFFECTS keeps its scroll exemption (glow never
     * dims mid-fling) but yields to player/critical/
     * degraded like every non-urgent lane.
     */
    fun shouldYield(lane: Lane): Boolean {
        if (isExempt(lane)) return false
        return !admitInternal(
            lane, System.currentTimeMillis(),
            ignoreScroll = false, countDeferred = false,
            countBreakerReject = false,
        )
    }

    /**
     * Suspend until [lane] is admitted again; returns
     * immediately when [shouldYield] is false. Throws
     * [CancellationException] if the lane breaker is open
     * (the lane is sick; the chunk must not continue).
     * Pass the held [lease] so diagnostics shows this work
     * as draining while it waits.
     */
    suspend fun checkpoint(lane: Lane, lease: Lease? = null) {
        if (isExempt(lane)) return
        val entry = lease?.let { inFlightRegistry[it.entryId] }
        try {
            while (shouldYield(lane)) {
                if (state(lane).breakerOpenUntilMs >
                    System.currentTimeMillis()
                ) {
                    throw CancellationException(
                        "PerformanceEngine lane ${lane.name} " +
                            "breaker open at checkpoint",
                    )
                }
                entry?.draining?.set(true)
                val degradedMs = degradedRemainingMs()
                awaitAdmissionChange(
                    timeoutMs = if (degradedMs > 0) degradedMs
                    else null,
                )
            }
        } finally {
            entry?.draining?.set(false)
        }
    }

    /**
     * Observe-only admission for critical paths that must
     * never be delayed or refused (recording exact alarms):
     * the check is counted in diagnostics, the caller always
     * proceeds on time regardless of the result.
     */
    fun noteAdmission(lane: Lane): Boolean {
        val allowed = admit(lane, ignoreScroll = true)
        if (allowed) state(lane).admitted.incrementAndGet()
        return allowed
    }

    /** Record an outcome for work run outside [run] (alarm
     *  arming, ambient fallback generation). Feeds the same
     *  breaker/diagnostics; never blocks the caller. */
    fun noteOutcome(lane: Lane, success: Boolean) {
        val st = state(lane)
        if (success) {
            st.succeeded.incrementAndGet()
            st.consecutiveFailures.set(0)
            if (st.breakerOpenUntilMs != 0L) {
                st.breakerOpenUntilMs = 0L
                notifyAdmissionChanged()
            }
        } else {
            st.failed.incrementAndGet()
            recordFailure(st)
        }
    }

    /**
     * Bounded background pools (limitedParallelism): rating/
     * art prefetch IO and shared browse compute can never
     * flood the shared dispatchers playback/scroll need.
     * Playback and recording capture never use these pools.
     */
    val prefetchPool: CoroutineDispatcher =
        Dispatchers.IO.limitedParallelism(2)
    val backgroundPool: CoroutineDispatcher =
        Dispatchers.Default.limitedParallelism(1)
    val processPool: CoroutineDispatcher =
        Dispatchers.Default.limitedParallelism(2)

    sealed interface Outcome<out T> {
        data class Completed<T>(val value: T) : Outcome<T>
        data object RejectedBackpressure : Outcome<Nothing>
        data object RejectedBreakerOpen : Outcome<Nothing>
        data object WatchdogTimeout : Outcome<Nothing>
        data class Failed(val error: Throwable) : Outcome<Nothing>
    }

    /**
     * Run [block] under the lane's bound + breaker + watchdog.
     * Fault isolation: failures are captured as [Outcome.Failed]
     * (never crash the caller), except cancellation which
     * always propagates.
     */
    suspend fun <T> run(
        lane: Lane,
        watchdogMs: Long = lane.watchdogMs,
        label: String = "",
        block: suspend () -> T,
    ): Outcome<T> {
        // Frame budget enforcement (v1.2.385): non-urgent
        // lanes defer until scroll/poster/critical/degraded
        // clears instead of starting into a fling. Signal-
        // driven wait (core hardening), no polling; the
        // watchdog below only bounds the work itself.
        var lease: Lease? = null
        var reject: LeaseReject? = null
        // 120Hz admission race: scroll starting during the
        // settle wait used to still get a lease and run into
        // the fling. Re-admit after settle; BUDGET loops back
        // to the signal wait instead of running or dropping.
        while (lease == null) {
        if (!isExempt(lane)) {
            val (admitted, _) = waitForAdmission(lane)
            // Startup herd (v1.2.406, Mohammed GT 6
            // v1.2.405 reopen stutter): immediately-admitted
            // work used to skip the scroll/poster settle
            // entirely, so Home discovery's full-pool scan
            // started into the first frames at cold start
            // (nothing scrolling yet = admitted). Non-urgent
            // run() work now always waits out the settle;
            // EFFECTS keeps its visible-glow exemption and
            // breaker-open still rejects without a gate wait.
            if (admitted && lane != Lane.EFFECTS) {
                BackgroundWorkGate.awaitIdleStrict()
            }
        }
        // Bounded slot via the same lease path routed
        // callers use: breaker + learned concurrency +
        // semaphore + in-flight registry, one implementation.
        val acquired = acquireLease(
            lane, ignoreScroll = false, label = label,
            watchdogMs = watchdogMs,
            budgetAlreadyChecked = isExempt(lane) ||
                lane == Lane.EFFECTS,
        )
        lease = acquired.first
        reject = acquired.second
        if (lease == null && reject != LeaseReject.BUDGET) {
            return if (reject == LeaseReject.BREAKER) {
                Outcome.RejectedBreakerOpen
            } else {
                Outcome.RejectedBackpressure
            }
        }
        }
        val heldLease = lease ?: return Outcome.RejectedBackpressure
        // Perfetto trace section per lane (state-tagged by
        // lane name; visible in GT 6 traces, zero cost when
        // no trace is recording).
        runCatching {
            android.os.Trace.beginSection("perf:${lane.name.lowercase()}")
        }
        try {
            val value = withTimeout(watchdogMs) { block() }
            heldLease.close(success = true)
            return Outcome.Completed(value)
        } catch (e: TimeoutCancellationException) {
            heldLease.closeWatchdog()
            return Outcome.WatchdogTimeout
        } catch (e: CancellationException) {
            heldLease.closeCancelled()
            throw e
        } catch (e: Throwable) {
            heldLease.close(success = false)
            return Outcome.Failed(e)
        } finally {
            runCatching { android.os.Trace.endSection() }
        }
    }

    private fun recordFailure(st: LaneState) {
        if (st.consecutiveFailures.incrementAndGet() >=
            BREAKER_FAILURE_THRESHOLD
        ) {
            st.consecutiveFailures.set(0)
            st.breakerOpenUntilMs =
                System.currentTimeMillis() + BREAKER_COOLDOWN_MS
            st.breakerOpens.incrementAndGet()
            // Wake checkpoint waiters so they abort, and
            // admission waiters so they take the fallback.
            notifyAdmissionChanged()
        }
    }

    fun diagnostics(): Map<Lane, LaneDiagnostics> {
        val heartbeat = heartbeatAudit()
        return Lane.entries.associateWith { lane ->
            val st = state(lane)
            val entries = inFlightRegistry.values.filter {
                it.lane == lane
            }
            LaneDiagnostics(
                admitted = st.admitted.get(),
                rejectedBackpressure = st.rejectedBackpressure.get(),
                rejectedBreakerOpen = st.rejectedBreakerOpen.get(),
                succeeded = st.succeeded.get(),
                failed = st.failed.get(),
                watchdogTimeouts = st.watchdogTimeouts.get(),
                breakerOpens = st.breakerOpens.get(),
                inFlight = st.inFlight.get(),
                deferred = st.deferred.get(),
                cancelled = st.cancelled.get(),
                bypassed = st.bypassed.get(),
                urgent = st.urgent.get(),
                multiplier = st.multiplier,
                activeLeases = entries.size,
                draining = if (isExempt(lane)) 0 else {
                    val yielding = shouldYield(lane)
                    if (!yielding && !isDegraded()) {
                        // Degradation marks expire with the
                        // cooldown; clear stale marks so a
                        // recovered lane does not report
                        // draining forever.
                        entries.forEach { it.draining.set(false) }
                    }
                    entries.count {
                        it.draining.get() || yielding
                    }
                },
                activeUnrouted = registrations.values.count {
                    it.lane == lane && !it.routed
                },
                unregisteredInFlight = heartbeat[lane] ?: 0,
            )
        }
    }

    /** Cheap lane snapshot for TraceCapture worst frames:
     *  in-flight + leases per lane, atomics only, sampled
     *  at most every 100ms during an explicit trace. */
    fun traceLaneLine(): String =
        Lane.entries.joinToString(" ") { lane ->
            val leases = inFlightRegistry.values.count {
                it.lane == lane
            }
            "${lane.name.lowercase()}" +
                "[fly=${state(lane).inFlight.get()} " +
                "leases=$leases]"
        } + " crit=${criticalDepth.get()}" +
            " degraded=${isDegraded()}"

    /** One-line diagnostics export (no titles/credentials). */
    fun diagnosticsLine(): String =
        diagnostics().entries.joinToString(" ") { (lane, d) ->
            "${lane.name.lowercase()}[ok=${d.succeeded} " +
                "fail=${d.failed} bp=${d.rejectedBackpressure} " +
                "brk=${d.rejectedBreakerOpen}/${d.breakerOpens} " +
                "wd=${d.watchdogTimeouts} fly=${d.inFlight}]"
        } + engineLine() + " crit=${criticalDepth.get()}" +
            " degraded=${isDegraded()} " + jankLine() +
        phaseLine().takeIf { it.isNotEmpty() }
            ?.let { " phases[$it]" }.orEmpty() +
            " " + frameBudgetLine()

    /** Phase 3 totals: admitted/deferred/cancelled/
     *  bypassed/urgent across lanes + screen + learned
     *  multipliers. Bypassed must stay zero. */
    fun engineLine(): String {
        val d = diagnostics().values
        val mult = Lane.entries
            .filter { it != Lane.URGENT && it != Lane.RECORDING }
            .joinToString(",") {
                "${it.name.lowercase()}=" +
                    "%.2f".format(state(it).multiplier)
            }
        return " engine[admitted=${d.sumOf { it.admitted }} " +
            "deferred=${d.sumOf { it.deferred }} " +
            "cancelled=${d.sumOf { it.cancelled }} " +
            "bypassed=${d.sumOf { it.bypassed }} " +
            "unrouted=${d.sumOf { it.activeUnrouted }} " +
            "unregistered=${d.sumOf { it.unregisteredInFlight }} " +
            "leases=${d.sumOf { it.activeLeases }} " +
            "draining=${d.sumOf { it.draining }} " +
            "urgent=${d.sumOf { it.urgent }} " +
            "screen=${screenBudget.name.lowercase()} " +
            "thermal=$thermalSevere lowMem=$lowMemory " +
            "metered=$meteredNetwork saver=$batterySaver " +
            "mult=$mult]"
    }

    // ---- JankStats diagnostics (v1.2.381) ----
    // Counters only, in memory, nothing leaves the phone.
    // State tags (screen/scrolling) attribute jank without
    // recording any title/content.
    private val jankFrames = AtomicLong(0)
    private val jankTotalFrames = AtomicLong(0)
    private val jankWhileScrolling = AtomicLong(0)
    private val jankByScreen = ConcurrentHashMap<String, AtomicLong>()
    private val cacheHeals = AtomicLong(0)
    private val phaseMs = ConcurrentHashMap<String, AtomicLong>()

    /** Sink installed by MainActivity: forwards state tags
     *  into the JankStats state holder for its window. */
    @Volatile
    var jankStateSink: ((String, String) -> Unit)? = null

    fun noteScreenState(screen: String) {
        // Section navigation drives the screen budget;
        // SeeAll/player overlays set theirs explicitly and
        // restore the section budget on exit.
        if (screenBudget != ScreenBudget.PLAYER &&
            screenBudget != ScreenBudget.SEE_ALL
        ) {
            val next = screenBudgetFor(screen)
            if (next != screenBudget) {
                screenBudget = next
                notifyAdmissionChanged()
            }
        }
        runCatching {
            jankStateSink?.invoke(
                "screen",
                screen.lowercase().take(24),
            )
        }
    }

    fun noteScrollState(scrolling: Boolean) {
        // Scroll edges flip admission; wake signal waiters
        // (called by BackgroundWorkGate.onScrollingChanged).
        notifyAdmissionChanged()
        runCatching {
            jankStateSink?.invoke(
                "scrolling", scrolling.toString(),
            )
        }
    }

    /** One JankStats frame. Cheap atomics only: the listener
     *  runs on the frame path. */
    fun noteJankFrame(
        isJank: Boolean,
        states: Map<String, String>,
    ) {
        jankTotalFrames.incrementAndGet()
        // Degradation feedback: a janky window closes
        // non-urgent admission for a cooldown so the
        // background herd drains instead of compounding.
        val frames = windowFrames.incrementAndGet()
        if (isJank) windowJanky.incrementAndGet()
        if (frames >= JANK_WINDOW_FRAMES) {
            val janky = windowJanky.get()
            windowFrames.set(0)
            windowJanky.set(0)
            var learnChanged = false
            if (shouldDegrade(frames, janky)) {
                degradedUntilMs = System.currentTimeMillis() +
                    DEGRADED_COOLDOWN_MS
                // Learning: shrink every non-urgent lane.
                for (lane in Lane.entries) {
                    if (isExempt(lane)) continue
                    val st = state(lane)
                    val next = learnDown(st.multiplier)
                    if (next != st.multiplier) {
                        st.multiplier = next
                        learnChanged = true
                    }
                }
                // In-flight non-urgent work is now draining:
                // its next checkpoint yields until admission
                // returns (diagnostics counts it meanwhile).
                for (entry in inFlightRegistry.values) {
                    if (!isExempt(entry.lane)) {
                        entry.draining.set(true)
                    }
                }
                notifyAdmissionChanged()
            } else {
                // Clean window: recover slowly toward 1.0.
                for (lane in Lane.entries) {
                    val st = state(lane)
                    if (st.multiplier < MULTIPLIER_MAX) {
                        val next = learnRecover(st.multiplier)
                        if (next != st.multiplier) {
                            st.multiplier = next
                            learnChanged = true
                        }
                    }
                }
                if (learnChanged) notifyAdmissionChanged()
            }
            // Persist only on an actual learn change.
            persistLearningIfChanged(learnChanged)
        }
        if (!isJank) return
        jankFrames.incrementAndGet()
        if (states["scrolling"] == "true") {
            jankWhileScrolling.incrementAndGet()
        }
        val screen = states["screen"] ?: "unknown"
        jankByScreen.getOrPut(screen) { AtomicLong(0) }
            .incrementAndGet()
    }

    /**
     * Forever-stutter frame budget (Mohammed approved
     * 2027-01-02): per-screen GT 6 proof criteria, pure
     * and behaviour-tested. A screen with too few frames
     * is UNPROVEN, never PASS. JankStats is the verdict
     * source (expected-duration jank); the FrameMetrics
     * TOTAL sampler counts idle-paced glow/backdrop
     * frames over 16ms and is phase evidence only, which
     * is why sampler 48% and JankStats <1% can both be
     * honest. Animation v2 / B vivid glow are measured
     * (anim/gpu/issue phases), never downgraded to pass.
     */
    enum class FrameBudgetVerdict { PASS, FAIL, UNPROVEN }

    fun frameBudgetVerdict(
        screen: ScreenBudget,
        frames: Long,
        janky: Long,
    ): FrameBudgetVerdict {
        if (frames < FRAME_BUDGET_MIN_FRAMES) {
            return FrameBudgetVerdict.UNPROVEN
        }
        // Strict screens Mohammed scrolls: <=2% janky.
        // Player/settings/other: <=5% (controls/idle).
        val limitPercent = when (screen) {
            ScreenBudget.HOME, ScreenBudget.SEE_ALL,
            ScreenBudget.BROWSE -> 2L
            else -> 5L
        }
        return if (janky * 100L <= frames * limitPercent) {
            FrameBudgetVerdict.PASS
        } else {
            FrameBudgetVerdict.FAIL
        }
    }

    const val FRAME_BUDGET_MIN_FRAMES = 300L

    /** GT 6 proof line: overall + scrolling verdicts and
     *  the bypass counters that must stay zero. Ship
     *  claims need PASS here AND Mohammed's felt verdict;
     *  UNPROVEN/FAIL blocks calling a build smooth. */
    fun frameBudgetLine(): String {
        val overall = frameBudgetVerdict(
            screenBudget, jankTotalFrames.get(),
            jankFrames.get(),
        )
        val scrolling = frameBudgetVerdict(
            ScreenBudget.HOME, jankTotalFrames.get(),
            jankWhileScrolling.get(),
        )
        val d = diagnostics().values
        return "frameBudget[screen=" +
            "${screenBudget.name.lowercase()} " +
            "verdict=$overall scrolling=$scrolling " +
            "minFrames=$FRAME_BUDGET_MIN_FRAMES " +
            "bypassed=${d.sumOf { it.bypassed }} " +
            "unrouted=${d.sumOf { it.activeUnrouted }} " +
            "unregistered=" +
            "${d.sumOf { it.unregisteredInFlight }}]"
    }

    fun jankLine(): String {
        val byScreen = jankByScreen.entries
            .sortedBy { it.key }
            .joinToString(",") { "${it.key}=${it.value.get()}" }
        return "jank[frames=${jankTotalFrames.get()} " +
            "janky=${jankFrames.get()} " +
            "scrolling=${jankWhileScrolling.get()} " +
            "byScreen=$byScreen] " +
            "cacheHeals=${cacheHeals.get()}"
    }

    /** A corrupt cache entry was detected and dropped so it
     *  recomputes (self-heal), never painted. */
    fun noteCacheHeal() {
        cacheHeals.incrementAndGet()
    }

    /**
     * Phase-deferral audit (v1.2.381): records how long each
     * named startup phase took, so the Featured top card
     * (Phase A) can be proven to publish before deferred
     * index work (Phase B) instead of assumed.
     */
    fun notePhase(name: String, durationMs: Long) {
        phaseMs.getOrPut(name.take(32)) { AtomicLong(0) }
            .set(durationMs.coerceAtLeast(0L))
    }

    fun phaseLine(): String =
        phaseMs.entries.sortedBy { it.key }
            .joinToString(" ") { "${it.key}=${it.value.get()}ms" }

    /**
     * Cache integrity: FNV-1a checksum a cache writer stamps
     * and a reader verifies; mismatch = self-heal by treating
     * the entry as absent and recomputing.
     */
    fun checksum(bytes: ByteArray): Long {
        var hash = -3750763034362895579L
        for (b in bytes) {
            hash = hash xor (b.toLong() and 0xFF)
            hash *= 1099511628211L
        }
        return hash
    }

    fun cacheIntact(bytes: ByteArray, expectedChecksum: Long): Boolean =
        bytes.isNotEmpty() && checksum(bytes) == expectedChecksum

    /**
     * Benchmark gate (pure): a measured path passes when its
     * median stays within budget; used by perf tests so a
     * regression fails locally instead of on Mohammed's GT 6.
     */
    fun benchmarkPasses(samplesMs: List<Long>, budgetMs: Long): Boolean {
        if (samplesMs.isEmpty()) return false
        val sorted = samplesMs.sorted()
        val median = sorted[sorted.size / 2]
        return median <= budgetMs
    }

    /** Test-only reset. */
    fun resetForTest() {
        lanes.clear()
        inFlightRegistry.clear()
        registrations.clear()
        learningSave = null
        notifyAdmissionChanged()
        jankFrames.set(0)
        jankTotalFrames.set(0)
        jankWhileScrolling.set(0)
        jankByScreen.clear()
        cacheHeals.set(0)
        phaseMs.clear()
        criticalDepth.set(0)
        screenBudget = ScreenBudget.HOME
        thermalSevere = false
        lowMemory = false
        meteredNetwork = false
        batterySaver = false
        degradedUntilMs = 0L
        windowFrames.set(0)
        windowJanky.set(0)
        Flags.colourPrecompute = true
        Flags.discoveryVerify = true
        Flags.prefetch = true
        Flags.effectsAmbient = true
    }
}
