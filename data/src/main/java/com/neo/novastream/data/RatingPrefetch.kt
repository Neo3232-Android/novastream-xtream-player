package com.neo.novastream.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Rating prefetch (v1.2.122). Mohammed: "As I scroll ratings show
 * up and load on posters no I want them instant."
 *
 * Before this, a title's IMDb/TMDB rating resolved only after its
 * poster composed (plus a 400ms settle delay), 4 at a time — so
 * chips popped in while scrolling. Now ratings are fetched ahead
 * of the scroll position and cached persistently:
 *
 *  - On catalog publish: Home rows first, then the most recently
 *    added movies/series (the default grid order), deduped by
 *    rating cache key (4K/FHD/Arabic copies of one title share a
 *    single fetch), capped per session so a 60k catalog is never
 *    bulk-scanned in one go. Known titles are skipped, so each
 *    launch continues where the last one stopped.
 *  - While browsing: the next window of the current grid order
 *    (category/sort/search) jumps to the front of the queue.
 *
 * Visible-card resolves always win: the worker pauses while any
 * on-screen poster is resolving. Chunks are small so a visible
 * title never waits behind more than one chunk.
 *
 * v1.2.123: Mohammed reported poster loading became slow under
 * the v1.2.122 prefetch (12-title chunks, 8+6 concurrent rating
 * requests competing with poster downloads). Posters now win
 * outright: chunks of 3, and no new rating request starts while
 * any Coil image (poster/backdrop/logo) is loading or within a
 * short quiet window after the last one (see PosterLoads). The
 * queue still drains whenever the screen is idle, so chips stay
 * ahead of scroll without ever starving the posters themselves.
 */
object RatingPrefetch {

    /** Distinct unknown titles prefetched per catalog publish. */
    const val SESSION_CAP = 6_000

    private const val CHUNK = 3

    /**
     * Batch D metered Data-saver gate, installed by the
     * ViewModel: while it returns false the worker waits with
     * its queue intact (no titles dropped) and resumes by
     * itself when the network becomes unmetered / Data saver
     * turns off. Default open = previous behaviour.
     */
    @Volatile
    var gateOpen: () -> Boolean = { true }

    private val scope = CoroutineScope(
        SupervisorJob() + PerformanceEngine.prefetchPool,
    )
    private val queue = LinkedHashMap<String, StreamItem>()
    // Browse-ahead titles drain first without rebuilding the
    // whole tail queue on every window expansion (v1.2.136).
    private val frontQueue = LinkedHashMap<String, StreamItem>()
    private var worker: Job? = null

    /** Profile the queues belong to (audit2 #37): titles
     *  queued under one profile must not drain (and adopt
     *  art) under another after a switch. */
    @Volatile
    private var queueProfileId: String = ""
    private val enqueueSeq =
        java.util.concurrent.atomic.AtomicLong(0L)
    @Volatile
    private var lastFrontSeq = 0L
    @Volatile
    private var lastTailSeq = 0L

    private const val FRONT_CAP = 1_000

    /** A title needs prefetch work only while it has no chip yet:
     *  genre-only backfills stay on the visible path. */
    fun needsWork(item: StreamItem): Boolean {
        if (item.type == ContentType.LIVE) return false
        if (ImdbRatings.ratingFor(item) != null) return false
        if (TmdbRatings.ratingFor(item) != null) return false
        return ImdbRatings.needsResolve(item) ||
            TmdbRatings.needsResolve(item)
    }

    /**
     * Pure plan: [priority] titles first (Home rows), then movies
     * and series merged most-recent-first (default grid order).
     * Deduped by rating cache key, [needsWork] only, capped.
     * [visible] filters adult/hidden titles out of the catalog
     * tail (priority rows arrive already filtered).
     */
    fun plan(
        priority: List<StreamItem>,
        vod: List<StreamItem>,
        series: List<StreamItem>,
        cap: Int = SESSION_CAP,
        visible: (StreamItem) -> Boolean = { true },
        needs: (StreamItem) -> Boolean = ::needsWork,
    ): List<StreamItem> {
        val seen = HashSet<String>()
        val out = ArrayList<StreamItem>()
        fun offer(item: StreamItem) {
            if (out.size >= cap || item.type == ContentType.LIVE) return
            if (!seen.add(ImdbRatings.cacheKey(item))) return
            if (needs(item)) out.add(item)
        }
        for (item in priority) {
            offer(item)
            if (out.size >= cap) return out
        }
        // Merge both tails most-recent-first without sorting 60k
        // items: each list is walked in added-desc order via a
        // bounded sort of the candidates that can matter. The
        // catalog lists are server-ordered (roughly recent-first
        // already); a full sort on Dispatchers.Default is still
        // only tens of ms and guarantees the grid order match.
        val tail = (vod + series)
            .filter { visible(it) }
            .sortedByDescending { it.added }
        for (item in tail) {
            offer(item)
            if (out.size >= cap) break
        }
        return out
    }

    /** Queue titles for background resolution. [front] puts them
     *  ahead of the catalog tail (the grid the user is looking at
     *  right now beats titles they may scroll to later).
     *  [replace] swaps the whole tail (new catalog publish)
     *  instead of accumulating behind the previous catalog.
     *  [profileId] scopes the queue: a different profile
     *  clears everything queued for the old one. */
    fun enqueue(
        items: List<StreamItem>,
        front: Boolean = false,
        profileId: String = ArtRecordSnapshot.profileId,
        replace: Boolean = false,
    ) {
        // Sequence stamped on the caller's thread: the
        // launched coroutines below can run out of order,
        // and a stale browse window must not overwrite a
        // newer front queue (audit2 #37).
        // Performance Engine kill switch (v1.2.381): flag
        // off = zero prefetch work; visible badges still
        // resolve on demand exactly as before.
        if (!PerformanceEngine.Flags.prefetch) return
        val seq = enqueueSeq.incrementAndGet()
        // Off the caller's thread (v1.2.123): browse ahead-prefetch
        // fires on every grid window while scrolling, and filtering
        // 450 titles + rebuilding a multi-thousand-entry queue map
        // on the main thread was scroll/poster jank.
        scope.launch {
            enqueueNow(items, front, profileId, replace, seq)
        }
    }

    private fun enqueueNow(
        items: List<StreamItem>,
        front: Boolean,
        profileId: String,
        replace: Boolean,
        seq: Long,
    ) {
        val fresh = items.filter { needsWork(it) }
        synchronized(queue) {
            if (profileId != queueProfileId) {
                // Profile switch: old titles (and their
                // adult/hidden filtering) are not this
                // catalog's work any more.
                queueProfileId = profileId
                queue.clear()
                frontQueue.clear()
            }
            if (fresh.isEmpty()) return
            if (front) {
                if (seq < lastFrontSeq) return
                lastFrontSeq = seq
                // Perf audit: a new settled window replaces
                // the stale front queue instead of appending
                // behind titles from an old grid/filter.
                frontQueue.clear()
            } else {
                if (seq < lastTailSeq) return
                lastTailSeq = seq
                if (replace) queue.clear()
            }
            val target = if (front) frontQueue else queue
            val other = if (front) queue else frontQueue
            for (item in fresh) {
                val key = ImdbRatings.cacheKey(item)
                // One queue owns a title: front promotion
                // removes the tail copy and vice versa.
                other.remove(key)
                target.putIfAbsent(key, item)
            }
            // Bounded accumulation (audit2 #37): repeated
            // publishes/windows used to grow both queues
            // without limit. Eldest tail titles drop first.
            trimQueue(frontQueue, FRONT_CAP)
            trimQueue(queue, SESSION_CAP)
            if (worker?.isActive != true) {
                worker = scope.launch { drain() }
            }
        }
    }

    private fun trimQueue(
        map: LinkedHashMap<String, StreamItem>,
        cap: Int,
    ) {
        val it = map.entries.iterator()
        while (map.size > cap && it.hasNext()) {
            it.next()
            it.remove()
        }
    }

    /** Test/diagnostic visibility into queue bounds. */
    fun queuedCount(): Int = synchronized(queue) {
        queue.size + frontQueue.size
    }

    /** Wait until posters and visible-card resolves are idle.
     *  Checked before every background request starts, so at most
     *  one small chunk of rating requests ever overlaps poster
     *  loading, and none start during it (v1.2.123). */
    suspend fun awaitIdle() {
        // Audit2 #38: was a 120ms poll per waiter. The
        // background gate wait is signal-driven (bounded);
        // the Data-saver/visible conditions recheck at 1s,
        // which is plenty for a background queue.
        while (!gateOpen() ||
            !BackgroundWorkGate.canRunNow() ||
            !PerformanceEngine.admit(
                PerformanceEngine.Lane.PREFETCH,
                countDeferred = false,
            ) ||
            IdentityMetadata.visiblePending.get() > 0
        ) {
            if (gateOpen() &&
                IdentityMetadata.visiblePending.get() == 0 &&
                BackgroundWorkGate.canRunNow()
            ) {
                // Engine budget closed (player/degraded/
                // thermal): signal wait on admission (was a
                // 500ms poll), queue intact. Bounded fallback
                // only for breaker-open, whose expiry no
                // event announces: awaitAdmission returns at
                // once then, so recheck after a short bound
                // instead of spinning.
                val waitStartMs = System.currentTimeMillis()
                withTimeoutOrNull(2_000L) {
                    PerformanceEngine.awaitAdmission(
                        PerformanceEngine.Lane.PREFETCH,
                    )
                }
                if (!PerformanceEngine.admit(
                        PerformanceEngine.Lane.PREFETCH,
                        countDeferred = false,
                    ) &&
                    System.currentTimeMillis() - waitStartMs <
                    50L
                ) {
                    delay(500)
                }
            } else if (gateOpen() &&
                IdentityMetadata.visiblePending.get() == 0
            ) {
                // Rating class offset 1400 (art is 600):
                // identical 900 staggers released both
                // queues in the same frame (v1.2.316).
                BackgroundWorkGate.awaitIdleStrict(staggerMs = 1_400L)
            } else {
                delay(1_000)
            }
        }
    }

    private suspend fun drain() {
        while (true) {
            awaitIdle()
            // Lost-wakeup fix (audit2 #37): the empty check
            // and worker=null happen under the same lock
            // enqueue uses to decide whether to start a
            // worker. Before, an enqueue landing between
            // "chunk empty" and worker completion saw an
            // active worker, started none, and its titles
            // stranded until the next enqueue.
            val (chunk, profileId, fromFront) =
                synchronized(queue) {
                    val fromFront = frontQueue.isNotEmpty()
                    val source =
                        if (fromFront) frontQueue else queue
                    val taken = source.values.take(CHUNK)
                    for (item in taken) {
                        source.remove(ImdbRatings.cacheKey(item))
                    }
                    if (taken.isEmpty() &&
                        queue.isEmpty() && frontQueue.isEmpty()
                    ) {
                        worker = null
                    }
                    Triple(taken, queueProfileId, fromFront)
                }
            if (chunk.isEmpty()) {
                // Either fully drained (worker cleared
                // above) or a race refilled a queue: loop
                // rechecks instead of exiting stranded.
                val stranded = synchronized(queue) {
                    queue.isNotEmpty() || frontQueue.isNotEmpty()
                }
                if (!stranded) return
                continue
            }
            // Engine routing: the chunk's real work runs
            // under a PREFETCH lease (admission alone
            // bounded nothing), registered routed. A
            // refused lease (backpressure/breaker race
            // after awaitIdle) requeues the chunk intact
            // and waits for admission instead of running
            // unbounded or dropping titles.
            val registration = PerformanceEngine.expectRouted(
                PerformanceEngine.Lane.PREFETCH,
                label = "rating-prefetch-chunk",
            )
            // Watchdog covers 3 network-bound identity
            // fetches, not the lane's 15s compute bound.
            val lease = PerformanceEngine.tryAcquireLease(
                PerformanceEngine.Lane.PREFETCH,
                label = "rating-prefetch-chunk",
                watchdogMs = 120_000L,
            )
            if (lease == null) {
                registration.close()
                requeue(chunk, profileId, fromFront)
                withTimeoutOrNull(2_000L) {
                    PerformanceEngine.awaitAdmission(
                        PerformanceEngine.Lane.PREFETCH,
                    )
                }
                // Breaker-open returns at once above; bound
                // the recheck instead of spinning.
                if (!PerformanceEngine.admit(
                        PerformanceEngine.Lane.PREFETCH,
                        countDeferred = false,
                    )
                ) {
                    delay(500)
                }
                continue
            }
            registration.attach(lease)
            var chunkOk = true
            try {
            coroutineScope {
                chunk.map { item ->
                    async {
                        // Bounded: a long player/scroll wait
                        // belongs to awaitIdle at the drain
                        // loop top (unleased), not to this
                        // chunk lease's watchdog. Requeue and
                        // let the loop wait properly.
                        val idle = withTimeoutOrNull(10_000L) {
                            awaitIdle()
                            true
                        }
                        if (idle != true) {
                            requeue(
                                listOf(item), profileId,
                                fromFront,
                            )
                            return@async
                        }
                        // Checkpoint between items: if the
                        // budget closed while this chunk
                        // was in flight, yield holding the
                        // lease; a breaker abort (or a yield
                        // outlasting the bound — a long
                        // scroll/player wait must not poison
                        // the lease watchdog) requeues the
                        // title instead of losing it or
                        // fetching into a closed budget.
                        val admitted = try {
                            withTimeoutOrNull(10_000L) {
                                PerformanceEngine.checkpoint(
                                    PerformanceEngine
                                        .Lane.PREFETCH,
                                    lease,
                                )
                                true
                            }
                        } catch (e: CancellationException) {
                            if (!currentCoroutineContext()
                                    .isActive
                            ) {
                                throw e
                            }
                            null
                        }
                        if (admitted != true) {
                            requeue(
                                listOf(item), profileId,
                                fromFront,
                            )
                            return@async
                        }
                        // Batch 5/6: one IdentityMetadata
                        // fetch fills IMDb + TMDB rating/
                        // genres (and art/description/cast
                        // inputs) instead of the old IMDb-
                        // then-TMDB sequential chains. The
                        // art queue joins the same in-flight
                        // fetch per identity. Recheck: the
                        // art drain may have filled this
                        // title since it was queued.
                        if (needsWork(item)) {
                            val bundle =
                                IdentityMetadata.fetch(item)
                            // Batch 6/6: same fetch lands the
                            // art record too (queue collapse),
                            // under the profile it was queued
                            // for — dropped if switched (#37).
                            ArtRecordResolver.adoptFetched(
                                item, bundle.art, profileId,
                            )
                        }
                    }
                }.awaitAll()
            }
            // Checkpoint between chunks too: a budget that
            // closed mid-chunk drains here, holding the
            // lease, before the next chunk is taken. A
            // breaker abort ends this chunk's lease as
            // cancelled; awaitIdle at the loop top then
            // waits out the cooldown with the queue intact.
            try {
                // Bounded: a long scroll/player wait belongs
                // to awaitIdle at the loop top (unleased),
                // not to this lease's watchdog.
                withTimeoutOrNull(10_000L) {
                    PerformanceEngine.checkpoint(
                        PerformanceEngine.Lane.PREFETCH, lease,
                    )
                }
            } catch (e: CancellationException) {
                if (!currentCoroutineContext().isActive) {
                    throw e
                }
                chunkOk = false
            }
            } catch (e: CancellationException) {
                lease.closeCancelled()
                registration.close()
                throw e
            } catch (e: Throwable) {
                lease.close(success = false)
                registration.close()
                throw e
            }
            if (chunkOk) {
                lease.close(success = true)
            } else {
                lease.closeCancelled()
            }
            registration.close()
            // Breathe between chunks so a continuous drain never
            // saturates bandwidth/CPU back-to-back (v1.2.123).
            delay(200)
        }
    }

    /** Put taken titles back (lease refused / breaker
     *  abort) under the profile they were queued for; a
     *  profile switch drops them like any stale queue. */
    private fun requeue(
        items: List<StreamItem>,
        profileId: String,
        fromFront: Boolean,
    ) {
        synchronized(queue) {
            if (profileId != queueProfileId) return
            val target = if (fromFront) frontQueue else queue
            for (item in items) {
                target.putIfAbsent(
                    ImdbRatings.cacheKey(item), item,
                )
            }
        }
    }
}
