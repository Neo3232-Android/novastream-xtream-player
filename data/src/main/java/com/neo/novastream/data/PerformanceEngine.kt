package com.neo.novastream.data

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.withTimeout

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
    }

    fun endCritical() {
        if (criticalDepth.updateAndGet { if (it > 0) it - 1 else 0 } == 0) {
            BackgroundWorkGate.onPosterActivity()
        }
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

    /**
     * Non-blocking admission check (frame-budget aware):
     * false when the lane breaker is open or, for non-urgent
     * lanes, while scrolling/playback owns the frame budget.
     */
    fun admit(
        lane: Lane,
        nowMs: Long = System.currentTimeMillis(),
        ignoreScroll: Boolean = false,
    ): Boolean {
        val st = state(lane)
        if (!breakerAllows(nowMs, st.breakerOpenUntilMs, false)) {
            st.rejectedBreakerOpen.incrementAndGet()
            return false
        }
        // Visible effects must never dim/kill while scrolling
        // (settled rule), so their admission ignores scroll
        // and only the breaker/flag can refuse them.
        if (!ignoreScroll && lane != Lane.URGENT &&
            BackgroundWorkGate.isScrolling()
        ) {
            return false
        }
        // Critical section / jank degradation: non-urgent
        // background work yields outright. Recording is
        // observe-only (noteAdmission passes ignoreScroll)
        // and never delayed.
        if (!ignoreScroll && lane != Lane.URGENT &&
            (isCritical() || isDegraded(nowMs))
        ) {
            return false
        }
        return true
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
            st.breakerOpenUntilMs = 0L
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
        block: suspend () -> T,
    ): Outcome<T> {
        val st = state(lane)
        // Frame budget enforcement (v1.2.385): non-urgent
        // lanes defer until scroll/poster/critical/degraded
        // clears instead of starting into a fling. The
        // watchdog below only bounds the work itself.
        if (lane != Lane.URGENT && lane != Lane.RECORDING) {
            while (!admit(lane)) {
                if (state(lane).breakerOpenUntilMs >
                    System.currentTimeMillis()
                ) {
                    break
                }
                BackgroundWorkGate.awaitIdleStrict()
                // Floor delay: admission can refuse for
                // reasons the gate does not wait on
                // (breaker/flag); never busy-spin.
                delay(
                    degradedRemainingMs()
                        .coerceIn(50L, 1_000L),
                )
            }
        }
        val now = System.currentTimeMillis()
        val halfOpen = st.breakerOpenUntilMs in 1..now
        if (!breakerAllows(now, st.breakerOpenUntilMs, st.halfOpenProbeInFlight && halfOpen)) {
            st.rejectedBreakerOpen.incrementAndGet()
            return Outcome.RejectedBreakerOpen
        }
        if (!st.semaphore.tryAcquire()) {
            st.rejectedBackpressure.incrementAndGet()
            return Outcome.RejectedBackpressure
        }
        if (halfOpen) st.halfOpenProbeInFlight = true
        st.admitted.incrementAndGet()
        st.inFlight.incrementAndGet()
        // Perfetto trace section per lane (state-tagged by
        // lane name; visible in GT 6 traces, zero cost when
        // no trace is recording).
        runCatching {
            android.os.Trace.beginSection("perf:${lane.name.lowercase()}")
        }
        try {
            val value = withTimeout(watchdogMs) { block() }
            st.succeeded.incrementAndGet()
            st.consecutiveFailures.set(0)
            st.breakerOpenUntilMs = 0L
            return Outcome.Completed(value)
        } catch (e: TimeoutCancellationException) {
            st.watchdogTimeouts.incrementAndGet()
            recordFailure(st)
            return Outcome.WatchdogTimeout
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            st.failed.incrementAndGet()
            recordFailure(st)
            return Outcome.Failed(e)
        } finally {
            runCatching { android.os.Trace.endSection() }
            st.inFlight.decrementAndGet()
            st.halfOpenProbeInFlight = false
            st.semaphore.release()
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
        }
    }

    fun diagnostics(): Map<Lane, LaneDiagnostics> =
        Lane.entries.associateWith { lane ->
            val st = state(lane)
            LaneDiagnostics(
                admitted = st.admitted.get(),
                rejectedBackpressure = st.rejectedBackpressure.get(),
                rejectedBreakerOpen = st.rejectedBreakerOpen.get(),
                succeeded = st.succeeded.get(),
                failed = st.failed.get(),
                watchdogTimeouts = st.watchdogTimeouts.get(),
                breakerOpens = st.breakerOpens.get(),
                inFlight = st.inFlight.get(),
            )
        }

    /** One-line diagnostics export (no titles/credentials). */
    fun diagnosticsLine(): String =
        diagnostics().entries.joinToString(" ") { (lane, d) ->
            "${lane.name.lowercase()}[ok=${d.succeeded} " +
                "fail=${d.failed} bp=${d.rejectedBackpressure} " +
                "brk=${d.rejectedBreakerOpen}/${d.breakerOpens} " +
                "wd=${d.watchdogTimeouts} fly=${d.inFlight}]"
        } + " crit=${criticalDepth.get()}" +
            " degraded=${isDegraded()} " + jankLine() +
        phaseLine().takeIf { it.isNotEmpty() }
            ?.let { " phases[$it]" }.orEmpty()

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
        runCatching {
            jankStateSink?.invoke(
                "screen",
                screen.lowercase().take(24),
            )
        }
    }

    fun noteScrollState(scrolling: Boolean) {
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
            if (shouldDegrade(frames, janky)) {
                degradedUntilMs = System.currentTimeMillis() +
                    DEGRADED_COOLDOWN_MS
            }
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
        jankFrames.set(0)
        jankTotalFrames.set(0)
        jankWhileScrolling.set(0)
        jankByScreen.clear()
        cacheHeals.set(0)
        phaseMs.clear()
        criticalDepth.set(0)
        degradedUntilMs = 0L
        windowFrames.set(0)
        windowJanky.set(0)
        Flags.colourPrecompute = true
        Flags.discoveryVerify = true
        Flags.prefetch = true
        Flags.effectsAmbient = true
    }
}
