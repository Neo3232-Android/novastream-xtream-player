package com.neo.novastream.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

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
 */
object RatingPrefetch {

    /** Distinct unknown titles prefetched per catalog publish. */
    const val SESSION_CAP = 6_000

    private const val CHUNK = 12

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val queue = LinkedHashMap<String, StreamItem>()
    private var worker: Job? = null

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
     *  right now beats titles they may scroll to later). */
    fun enqueue(items: List<StreamItem>, front: Boolean = false) {
        val fresh = items.filter { needsWork(it) }
        if (fresh.isEmpty()) return
        synchronized(queue) {
            if (front) {
                val rebuilt = LinkedHashMap<String, StreamItem>()
                for (item in fresh) {
                    rebuilt.putIfAbsent(ImdbRatings.cacheKey(item), item)
                }
                for ((k, v) in queue) rebuilt.putIfAbsent(k, v)
                queue.clear()
                queue.putAll(rebuilt)
            } else {
                for (item in fresh) {
                    queue.putIfAbsent(ImdbRatings.cacheKey(item), item)
                }
            }
            if (worker?.isActive != true) {
                worker = scope.launch { drain() }
            }
        }
    }

    private suspend fun drain() {
        while (true) {
            // On-screen posters win the network: pause while any
            // visible card is resolving.
            while (ImdbRatings.visiblePending.get() > 0 ||
                TmdbRatings.visiblePending.get() > 0
            ) {
                delay(150)
            }
            val chunk = synchronized(queue) {
                val taken = queue.values.take(CHUNK)
                for (item in taken) queue.remove(ImdbRatings.cacheKey(item))
                taken
            }
            if (chunk.isEmpty()) return
            coroutineScope {
                chunk.map { item ->
                    async {
                        ImdbRatings.resolveNow(item)
                        if (ImdbRatings.ratingFor(item) == null) {
                            TmdbRatings.resolveNow(item)
                        }
                    }
                }.awaitAll()
            }
        }
    }
}
