package com.neo.novastream.data

import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Poster-load activity tracker (v1.2.123).
 *
 * Mohammed, after the v1.2.122 ratings prefetch: "Loading posters
 * became slow." The prefetch ran up to 8 IMDb + 6 TMDB requests at
 * once, competing with poster downloads for bandwidth and CPU.
 * Posters are what he is looking at, so they win: the Coil loader
 * reports every image request here, and background rating work
 * yields while any poster is loading (plus a short quiet window
 * after the last one, so a scrolling grid's next posters are not
 * starved by a prefetch burst in the gap between windows).
 */
object PosterLoads {

    /** Image requests currently in flight (posters, backdrops,
     *  logos, cast photos — everything Coil loads). */
    val pending = AtomicInteger(0)

    /** Prefetch (non-visible) Coil requests in flight
     *  (v1.2.316). Excluding them from [pending] entirely
     *  (v1.2.312) defeated pacing: tiers enqueued chunk
     *  after chunk because nothing counted the burst, and
     *  the background gate released rating/art work INTO
     *  it. They now have their own counter: visible loads
     *  keep priority (prefetch never extends the visible
     *  quiet window), tiers pace against
     *  [MAX_PREFETCH_IN_FLIGHT], and the gate waits for a
     *  prefetch burst to drain before releasing. */
    val prefetchPending = AtomicInteger(0)
    private val lastPrefetchMs = AtomicLong(0L)
    const val MAX_PREFETCH_IN_FLIGHT = 3

    fun onPrefetchStart() {
        // Counted synchronously at enqueue via
        // tryReservePrefetch (v1.2.317); onStart only
        // refreshes activity so the cap is a hard cap.
        lastPrefetchMs.set(System.currentTimeMillis())
    }

    /** Hard in-flight cap: reserve before enqueue. */
    fun tryReservePrefetch(): Boolean {
        while (true) {
            val cur = effectivePrefetchPending(
                System.currentTimeMillis(),
            )
            if (cur >= MAX_PREFETCH_IN_FLIGHT) return false
            if (prefetchPending.compareAndSet(cur, cur + 1)) {
                lastPrefetchMs.set(System.currentTimeMillis())
                return true
            }
            // Stale count self-heals: reset and retry once
            // via the CAS failing on the real value.
            val real = prefetchPending.get()
            if (real != cur &&
                prefetchPending.compareAndSet(real, cur)
            ) continue
            if (real >= MAX_PREFETCH_IN_FLIGHT) return false
        }
    }

    fun onPrefetchFinish() {
        lastPrefetchMs.set(System.currentTimeMillis())
        val remaining = prefetchPending.updateAndGet {
            if (it > 0) it - 1 else 0
        }
        if (remaining == 0) {
            BackgroundWorkGate.onPosterActivity()
        }
    }

    /** Prefetch count, or 0 when provably stale. */
    fun effectivePrefetchPending(nowMs: Long): Int {
        val count = prefetchPending.get()
        if (count <= 0) return 0
        val last = lastPrefetchMs.get()
        return if (last > 0L && nowMs - last >= STALE_PENDING_MS) {
            0
        } else {
            count
        }
    }

    fun prefetchSaturated(): Boolean =
        effectivePrefetchPending(System.currentTimeMillis()) >=
            MAX_PREFETCH_IN_FLIGHT

    private val lastActivityMs = AtomicLong(0L)
    private val lastStartMs = AtomicLong(0L)

    /** A pending count with no start/finish activity for
     *  this long is a stuck flag, not a real load (Coil
     *  read timeout is 10s): it must not wedge background
     *  work forever (audit2 #38). */
    const val STALE_PENDING_MS = 120_000L

    /** Quiet window after the last poster finishes before
     *  background rating work may resume. */
    const val QUIET_MS = 700L

    fun onStart() {
        // No gate wake on start (v1.2.219): waiters are already
        // suspended while pending > 0; waking dozens of them
        // per poster start was a coroutine herd mid-fling.
        lastStartMs.set(System.currentTimeMillis())
        pending.incrementAndGet()
    }

    /** [memoryCacheHit] finishes do not reset the settle
     *  window: scrolling cached posters is not network/decode
     *  work background tasks must yield to (v1.2.217). */
    fun onFinish(memoryCacheHit: Boolean = false) {
        // Floor at 0: a stray finish (cancel racing success) must
        // never drive the count negative and disable the yield.
        val remaining = pending.updateAndGet {
            if (it > 0) it - 1 else 0
        }
        if (!memoryCacheHit) {
            lastActivityMs.set(System.currentTimeMillis())
        }
        // Wake waiters only when the last REAL poster load
        // finishes. Memory-cache hits during a cached-poster
        // scroll oscillated pending 0->1->0 per card and woke
        // every gate waiter (dozens of badge/art coroutines)
        // on Main repeatedly mid-fling (v1.2.308).
        if (remaining == 0 && !memoryCacheHit) {
            BackgroundWorkGate.onPosterActivity()
        }
    }

    /** True while posters are loading or just finished: background
     *  work must wait. Pure for unit tests. */
    fun shouldYield(
        nowMs: Long,
        pendingCount: Int = pending.get(),
        lastActivity: Long = lastActivityMs.get(),
    ): Boolean =
        pendingCount > 0 || nowMs - lastActivity < QUIET_MS

    fun shouldYieldNow(): Boolean =
        shouldYield(System.currentTimeMillis())

    fun lastActivityMs(): Long = lastActivityMs.get()

    /** Stamp poster activity (startup settle, v1.2.406). */
    fun noteActivityAt(nowMs: Long) {
        lastActivityMs.set(nowMs)
    }

    /** Pending count, or 0 when it is provably stale. */
    fun effectivePending(nowMs: Long): Int {
        val count = pending.get()
        if (count <= 0) return 0
        val last = maxOf(lastStartMs.get(), lastActivityMs.get())
        return if (last > 0L && nowMs - last >= STALE_PENDING_MS) {
            0
        } else {
            count
        }
    }
}

/**
 * Scroll/poster settle gate for background work (v1.2.174).
 *
 * v1.2.173 painted Movies/Series instantly from the durable
 * snapshot, but Mohammed then felt scrolling slower for ~2s:
 * snapshot fingerprint/full recompute, the other section's
 * prewarm, rating prefetch and catalog index passes were all
 * competing with the first fling and visible poster decode.
 * Visible posters + scroll now win outright: non-urgent
 * background work waits until scrolling has stopped AND no
 * poster has loaded for [SETTLE_MS]. Urgent work (a tapped
 * section with nothing painted, search/filter the user just
 * asked for) bypasses the gate.
 */
/**
 * Startup choreographer (forever-stutter system,
 * Mohammed approved 2027-01-02): the first seconds after
 * launch/reopen are visible-only — first paint, Featured,
 * posters, touch and Animation v2/glow own the frame;
 * background warmth (discovery, indexes, prefetch,
 * metadata, Cast/updater staging) releases only after
 * the settle window. Pure phase policy, behaviour-tested;
 * BackgroundWorkGate.noteProcessStart stamps the window
 * and PerformanceEngine is the controller that enforces
 * it through admission/leases/checkpoints.
 */
object StartupChoreographer {
    enum class Phase { VISIBLE_ONLY, WARMTH }

    fun phaseAt(elapsedMs: Long): Phase =
        if (elapsedMs < BackgroundWorkGate.SETTLE_MS) {
            Phase.VISIBLE_ONLY
        } else {
            Phase.WARMTH
        }

    /** Background lane work may start only in WARMTH;
     *  urgent tapped/visible and recording alarms are
     *  never choreographed. */
    fun backgroundAllowed(
        elapsedMs: Long,
        urgent: Boolean,
    ): Boolean = urgent || phaseAt(elapsedMs) == Phase.WARMTH
}

object BackgroundWorkGate {
    const val SETTLE_MS = 2_500L

    private val scrolling = AtomicBoolean(false)
    private val playbackActive = AtomicBoolean(false)

    /** Player open: background metadata/prefetch yields so
     *  first-frame buffering gets full bandwidth/CPU. */
    fun onPlaybackActiveChanged(active: Boolean) {
        playbackActive.set(active)
        activityVersion.value += 1
    }
    private val lastScrollActivityMs = AtomicLong(0L)
    private val processStartMs = AtomicLong(0L)
    // Signal instead of 120ms polling per waiter (v1.2.217):
    // dozens of badge/fallback coroutines each polled during
    // a fling. Waiters suspend on this version and wake once.
    private val activityVersion = MutableStateFlow(0L)

    fun onPosterActivity() {
        activityVersion.value += 1
    }

    fun onScrollingChanged(value: Boolean) {
        scrolling.set(value)
        // JankStats state tag (v1.2.381): attribute jank to
        // scrolling vs idle in diagnostics counters.
        PerformanceEngine.noteScrollState(value)
        // Both edges count as activity: the settle window runs
        // from the moment the fling actually ends. Only the
        // stop edge signals waiters: waking every suspended
        // badge/art coroutine at scroll START (when none can
        // run) was a main-thread herd at the worst moment.
        lastScrollActivityMs.set(System.currentTimeMillis())
        if (!value) activityVersion.value += 1
    }

    fun isScrolling(): Boolean = scrolling.get()

    fun isPlaybackActive(): Boolean = playbackActive.get()

    /** Tab transition counts as activity: background work waits
     *  for the pill morph + first posters to settle. */
    fun onTransition() {
        lastScrollActivityMs.set(System.currentTimeMillis())
        activityVersion.value += 1
    }

    /**
     * A full catalog just published / a foreground refresh just
     * exited (v1.2.405): restart the settle window from NOW.
     * The refresh screen is idle for seconds, so without this
     * the settle gate was already satisfied at exit and every
     * deferred post-publish pass released into Mohammed's
     * first scroll/tap (GT 6 v1.2.404: slower right after
     * refresh, art tiers ~0.9s each, frame p95 34ms).
     */
    fun noteCatalogPublished() {
        lastScrollActivityMs.set(System.currentTimeMillis())
        activityVersion.value += 1
    }

    /**
     * Cold start / reopen after update (v1.2.406, Mohammed
     * GT 6 v1.2.405: stutters once updated and app
     * reopened): gate timestamps used to start at epoch, so
     * the 2.5s settle was already satisfied at process
     * start and background work (Home discovery scan,
     * browse prewarm, art/rating tiers) released into the
     * first frames beside JIT/shader compile and poster
     * decode. Stamp both activity clocks at launch so the
     * settle window runs from process start; visible
     * paint/posters and urgent tapped work never wait.
     */
    fun noteProcessStart(nowMs: Long = System.currentTimeMillis()) {
        processStartMs.set(nowMs)
        lastScrollActivityMs.set(nowMs)
        PosterLoads.noteActivityAt(nowMs)
        activityVersion.value += 1
    }

    /** Pure policy for unit tests. */
    fun canRun(
        nowMs: Long,
        scrollingNow: Boolean,
        lastScrollActivityMs: Long,
        posterPending: Int,
        lastPosterActivityMs: Long,
        settleMs: Long = SETTLE_MS,
        urgent: Boolean = false,
        prefetchPending: Int = 0,
    ): Boolean {
        if (urgent) return true
        if (scrollingNow || posterPending > 0 ||
            prefetchPending > 0
        ) return false
        return nowMs - lastScrollActivityMs >= settleMs &&
            nowMs - lastPosterActivityMs >= settleMs
    }

    fun canRunNow(urgent: Boolean = false): Boolean {
        val now = System.currentTimeMillis()
        // Coordinator enforcement (v1.2.385): Home/catalog
        // critical sections and jank degradation hold every
        // non-urgent background waiter, not just the two
        // call sites that used to ask the coordinator.
        if (!urgent && (PerformanceEngine.isCritical() ||
                PerformanceEngine.isDegraded(now))
        ) {
            return false
        }
        // Startup choreographer enforcement: visible-only
        // phase blocks every non-urgent gate waiter, even
        // if poster/scroll clocks look quiet.
        val startedAt = processStartMs.get()
        if (startedAt > 0L &&
            !StartupChoreographer.backgroundAllowed(
                elapsedMs = now - startedAt,
                urgent = urgent,
            )
        ) {
            return false
        }
        return !playbackActive.get() && canRun(
            nowMs = now,
            scrollingNow = scrolling.get(),
            lastScrollActivityMs = lastScrollActivityMs.get(),
            posterPending = PosterLoads.effectivePending(now),
            lastPosterActivityMs = PosterLoads.lastActivityMs(),
            urgent = urgent,
            prefetchPending =
                PosterLoads.effectivePrefetchPending(now),
        )
    }

    /** Hard bound on any gate wait (audit1 #36, audit2
     *  #38): a stuck scrolling/playback/poster flag wedged
     *  background work (and the catalog-sized plan it
     *  retained) forever. After this long the waiter
     *  proceeds — one bounded chunk competing with a
     *  genuine 90s fling is cheaper than a wedged queue. */
    const val MAX_WAIT_MS = 90_000L

    /** Suspend until idle+settled; signal-driven, no
     *  polling. [strict] (background work, v1.2.308): the
     *  bound never forces work into an active scroll — a
     *  heavy-scroll session longer than 90s used to release
     *  every background queue mid-fling at once. The bound
     *  only counts while NOT scrolling (stuck playback /
     *  poster flags), so a wedged flag still cannot strand
     *  work forever once the finger stops. */
    suspend fun awaitIdle(
        urgent: Boolean = false,
        maxWaitMs: Long = MAX_WAIT_MS,
        strict: Boolean = false,
    ) {
        var deadline = System.currentTimeMillis() + maxWaitMs
        while (!canRunNow(urgent)) {
            val now = System.currentTimeMillis()
            if (strict && scrolling.get()) {
                // Scrolling time does not burn the bound.
                deadline = now + maxWaitMs
            } else if (now >= deadline) {
                return
            }
            val seen = activityVersion.value
            val remaining = maxOf(
                SETTLE_MS - (now - lastScrollActivityMs.get()),
                SETTLE_MS - (now - PosterLoads.lastActivityMs()),
            )
            // Wake at the deadline even if no signal ever
            // arrives (stuck flag), and periodically enough
            // for stale-pending expiry to take effect.
            val waitMs = minOf(
                deadline - now,
                if (scrolling.get() || playbackActive.get() ||
                    PosterLoads.pending.get() > 0 ||
                    PosterLoads.prefetchPending.get() > 0 ||
                    PerformanceEngine.isCritical() ||
                    PerformanceEngine.isDegraded(now)
                ) {
                    // Signal-driven wake on scroll stop /
                    // last poster; the periodic recheck only
                    // covers stale-pending expiry, so 30s is
                    // plenty and stops the 5s waiter herd.
                    30_000L
                } else {
                    remaining.coerceAtLeast(50L)
                },
            ).coerceAtLeast(1L)
            withTimeoutOrNull(waitMs) {
                activityVersion.first { it != seen }
            }
        }
    }

    /** Pure stagger+jitter for tests: class offset plus a
     *  seed-derived 0..250ms spread, so two queues with
     *  the same class offset still never release in the
     *  same frame (v1.2.316: art+rating both staggered
     *  exactly 900ms and herded together). */
    fun staggerFor(staggerMs: Long, seed: Long): Long =
        if (staggerMs <= 0L) 0L
        else staggerMs + ((seed % 251L) + 251L) % 251L

    /** Background-work gate: never releases into a scroll.
     *  [staggerMs] is the class offset (discovery/counts
     *  ~300, art ~600, rating ~1400, badge/identity ~0
     *  visible-first); jitter spreads same-class waiters. */
    suspend fun awaitIdleStrict(staggerMs: Long = 0L) {
        awaitIdle(strict = true)
        if (staggerMs > 0) {
            delay(staggerFor(staggerMs, System.nanoTime()))
            awaitIdle(strict = true)
        }
    }

    /** Wait only for scrolling to stop (visible-art fetches
     *  that must not wait out the full poster settle).
     *  Bounded like [awaitIdle]: a stuck scrolling flag
     *  must not strand a visible resolve forever. */
    suspend fun awaitNotScrolling(
        maxWaitMs: Long = MAX_WAIT_MS,
    ) {
        val deadline = System.currentTimeMillis() + maxWaitMs
        while (scrolling.get()) {
            val now = System.currentTimeMillis()
            if (now >= deadline) return
            val seen = activityVersion.value
            withTimeoutOrNull(
                minOf(5_000L, deadline - now).coerceAtLeast(1L),
            ) {
                activityVersion.first { it != seen }
            }
        }
    }
}

/**
 * Density-aware poster decode size, smoothness-first (v1.2.210).
 * v1.2.200 raised GT 6-class grid decode to 420x630: ~2x the
 * pixels of the proven 300x450, a new Coil memory-cache key for
 * every poster, and slower first paint/scroll. Cap at the proven
 * instant sizes; density only scales DOWN on low-density devices.
 * Frame smoothness beats marginal sharpness (Mohammed).
 */
/**
 * Exact-request art prefetch tiers (Canonical Art Record
 * batch 6/6). The retired PosterPrewarm warmed provider icon
 * URLs under a url|WxH key — after batches 2-4 the UI paints
 * the record URL under identity|slot|version, so that
 * prewarm warmed a bitmap no card would ever request. Every
 * tier below now selects ITEMS; the caller enqueues the
 * exact Coil request ArtImage builds for the same item+slot
 * (same URL, decode size, memory/disk/placeholder keys,
 * hardware flag — one shared builder in :ui), gated so
 * visible posters win: chunks wait out scrolling and the
 * PosterLoads quiet window, metadata resolver yields behind
 * the same gate as before.
 *
 * Tiers: Home visible rows + next row (first screenful of
 * each row in display order, capped), browse ahead 48 past
 * the composed window, Featured current + next, detail hero
 * on press-down/dwell (single item, caller-side).
 */
object ArtPrefetch {
    /** Browse first screenfuls per section (cold entry). */
    const val MAX_PER_SECTION = 12

    /** Home: first screenful per row (visible + the cards
     *  one swipe away), rows in display order. */
    const val HOME_PER_ROW = 6
    const val HOME_CAP = 8

    /** Browse ahead of the composed window: 24-48 titles,
     *  ~4-8 screenfuls of grid, exact POSTER_GRID request. */
    const val BROWSE_AHEAD = 16

    /** Enqueue chunk: re-check the posters-first gate
     *  between chunks so a fling starting mid-tier stops
     *  further batches instead of landing in the scroll. */
    const val CHUNK = 2

    /** Hard enqueue budget per tier (v1.2.383): diagnostics
     *  showed browse-first spending 5.9s pacing 24 cold
     *  posters beside Home first paint. A tier is warmth,
     *  never a queue that owns the startup window: after
     *  the budget the rest simply loads visibly on entry. */
    const val TIER_BUDGET_MS = 1_200L

    fun tierShouldContinue(elapsedMs: Long, remaining: Int): Boolean =
        remaining > 0 && elapsedMs < TIER_BUDGET_MS

    // Single-flight tiers (v1.2.405): browse-first VOD and
    // SERIES tiers ran parallel ~0.9s each right after a
    // catalog refresh (Mohammed GT 6 diagnostics). One tier
    // at a time; a concurrent tier is deferred warmth and
    // its posters load visibly on entry instead.
    private val tierRunning = AtomicBoolean(false)

    fun tryBeginTier(): Boolean =
        tierRunning.compareAndSet(false, true)

    fun endTier() {
        tierRunning.set(false)
    }

    private fun distinctNonLive(
        items: Sequence<StreamItem>,
        cap: Int,
    ): List<StreamItem> {
        if (cap <= 0) return emptyList()
        val seen = HashSet<String>()
        val out = ArrayList<StreamItem>(minOf(cap, 64))
        for (item in items) {
            if (item.type == ContentType.LIVE) continue
            if (!seen.add("${item.type}_${item.id}")) continue
            out += item
            if (out.size >= cap) break
        }
        return out
    }

    /** First [cap] browse-order titles (cold section entry). */
    fun firstScreenful(
        browseOrdered: List<StreamItem>,
        cap: Int = MAX_PER_SECTION,
    ): List<StreamItem> =
        distinctNonLive(browseOrdered.asSequence(), cap)

    /** Home tier: visible rows first, then the next rows —
     *  caller passes rows in display order; each contributes
     *  its first screenful, deduped across rows, capped. */
    fun homeTier(
        rows: List<List<StreamItem>>,
        perRow: Int = HOME_PER_ROW,
        cap: Int = HOME_CAP,
    ): List<StreamItem> = distinctNonLive(
        rows.asSequence().flatMap { row ->
            row.take(perRow).asSequence()
        },
        cap,
    )

    /** Browse-ahead tier: the [count] titles right past the
     *  composed window, in grid order. Bounded copy only —
     *  never a drop() over the whole sorted catalog. */
    fun browseAhead(
        sorted: List<StreamItem>,
        fromIndex: Int,
        count: Int = BROWSE_AHEAD,
    ): List<StreamItem> {
        if (count <= 0 || fromIndex >= sorted.size) {
            return emptyList()
        }
        val from = fromIndex.coerceAtLeast(0)
        val to = minOf(sorted.size, from + count)
        return distinctNonLive(
            sorted.subList(from, to).asSequence(), count,
        )
    }

    /** Featured tier: current page + next (wrapping, as the
     *  carousel auto-advances), deduped, LIVE excluded. */
    fun featuredTier(
        items: List<StreamItem>,
        currentPage: Int,
    ): List<StreamItem> {
        if (items.isEmpty()) return emptyList()
        val current = currentPage.mod(items.size)
        val next = (current + 1) % items.size
        return distinctNonLive(
            sequenceOf(items[current], items[next]), 2,
        )
    }
}

/**
 * Browse window-expansion budget (v1.2.227 audit B, P2
 * animation scheduling): expanding the lazy window mid-fling
 * re-runs key mapping over the whole window and composes a
 * burst of entering cards (each with Animation v2 entrance
 * + press/dwell/rating effects). Expansions are coalesced
 * to at most one per [MIN_INTERVAL_MS] while the window is
 * comfortably ahead; when the viewport is within
 * [URGENT_MARGIN] of the window end expansion is immediate,
 * so the grid can never hit a blank end. No visual change:
 * same chunk, same cards, same Animation v2.
 */
object BrowseWindow {
    const val CHUNK = 150
    const val NEAR_END_MARGIN = 60
    const val URGENT_MARGIN = 15
    const val MIN_INTERVAL_MS = 120L

    fun shouldExpand(
        nowMs: Long,
        lastExpansionMs: Long,
        lastVisibleIndex: Int,
        visibleCount: Int,
        total: Int,
    ): Boolean {
        if (visibleCount >= total) return false
        if (lastVisibleIndex < visibleCount - NEAR_END_MARGIN) {
            return false
        }
        if (lastVisibleIndex >= visibleCount - URGENT_MARGIN) {
            return true
        }
        return nowMs - lastExpansionMs >= MIN_INTERVAL_MS
    }

    fun expandedCount(visibleCount: Int, total: Int): Int =
        (visibleCount + CHUNK).coerceAtMost(total)
}

// PosterDecodeSize moved to :core (integration K,
// same package) so :ui needs no :data edge for it.
