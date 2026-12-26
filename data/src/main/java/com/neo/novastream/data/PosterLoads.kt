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

    private val lastActivityMs = AtomicLong(0L)

    /** Quiet window after the last poster finishes before
     *  background rating work may resume. */
    const val QUIET_MS = 700L

    fun onStart() {
        // No gate wake on start (v1.2.219): waiters are already
        // suspended while pending > 0; waking dozens of them
        // per poster start was a coroutine herd mid-fling.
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
        // Wake waiters only when the last poster finishes.
        if (remaining == 0) {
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
    // Signal instead of 120ms polling per waiter (v1.2.217):
    // dozens of badge/fallback coroutines each polled during
    // a fling. Waiters suspend on this version and wake once.
    private val activityVersion = MutableStateFlow(0L)

    fun onPosterActivity() {
        activityVersion.value += 1
    }

    fun onScrollingChanged(value: Boolean) {
        scrolling.set(value)
        // Both edges count as activity: the settle window runs
        // from the moment the fling actually ends.
        lastScrollActivityMs.set(System.currentTimeMillis())
        activityVersion.value += 1
    }

    fun isScrolling(): Boolean = scrolling.get()

    /** Tab transition counts as activity: background work waits
     *  for the pill morph + first posters to settle. */
    fun onTransition() {
        lastScrollActivityMs.set(System.currentTimeMillis())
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
    ): Boolean {
        if (urgent) return true
        if (scrollingNow || posterPending > 0) return false
        return nowMs - lastScrollActivityMs >= settleMs &&
            nowMs - lastPosterActivityMs >= settleMs
    }

    fun canRunNow(urgent: Boolean = false): Boolean =
        !playbackActive.get() && canRun(
        nowMs = System.currentTimeMillis(),
        scrollingNow = scrolling.get(),
        lastScrollActivityMs = lastScrollActivityMs.get(),
        posterPending = PosterLoads.pending.get(),
        lastPosterActivityMs = PosterLoads.lastActivityMs(),
        urgent = urgent,
    )

    /** Suspend until idle+settled; signal-driven, no polling. */
    suspend fun awaitIdle(urgent: Boolean = false) {
        while (!canRunNow(urgent)) {
            val seen = activityVersion.value
            val now = System.currentTimeMillis()
            val remaining = maxOf(
                SETTLE_MS - (now - lastScrollActivityMs.get()),
                SETTLE_MS - (now - PosterLoads.lastActivityMs()),
            )
            if (scrolling.get() || playbackActive.get() ||
                PosterLoads.pending.get() > 0) {
                activityVersion.first { it != seen }
            } else {
                withTimeoutOrNull(remaining.coerceAtLeast(1L)) {
                    activityVersion.first { it != seen }
                }
            }
        }
    }

    /** Wait only for scrolling to stop (visible-art fetches
     *  that must not wait out the full poster settle). */
    suspend fun awaitNotScrolling() {
        while (scrolling.get()) {
            val seen = activityVersion.value
            activityVersion.first { it != seen }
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
    const val MAX_PER_SECTION = 24

    /** Home: first screenful per row (visible + the cards
     *  one swipe away), rows in display order. */
    const val HOME_PER_ROW = 8
    const val HOME_CAP = 24

    /** Browse ahead of the composed window: 24-48 titles,
     *  ~4-8 screenfuls of grid, exact POSTER_GRID request. */
    const val BROWSE_AHEAD = 48

    /** Enqueue chunk: re-check the posters-first gate
     *  between chunks so a fling starting mid-tier stops
     *  further batches instead of landing in the scroll. */
    const val CHUNK = 3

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
