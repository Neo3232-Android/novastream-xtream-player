package com.neo.novastream.data

import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Canonical Art Record batch 5/6: ONE metadata fetch per
 * identity fills art + description + cast + IMDb/TMDB rating
 * and genres + episode metadata.
 *
 * Before this, BackdropArt, ImdbRatings, TmdbRatings,
 * TmdbCast and EpisodeTitles each ran their own search/match
 * against the same TMDB-addon/Cinemeta/TVmaze endpoints, so
 * one title was fetched up to five times and the chains could
 * disagree about identity. Now identity is resolved once
 * (canonical id, else exact title + year guards), each source
 * is read at most once per identity, and every sink is filled
 * from that single bundle:
 *  - art -> returned to ArtRecordResolver (persisted record)
 *  - IMDb/TMDB rating + genres -> the persisted rating caches
 *    the badges read (definitive answers only; a transient
 *    failure writes nothing, exactly as the old chains)
 *  - description + episode meta + cast -> returned to detail,
 *    session-cached in one bounded bundle cache (replacing
 *    EpisodeTitles' unbounded session HashMap)
 *
 * Two tiers share the bundle: the catalog tier (art/rating
 * queues, visible badges) reads TMDB + Cinemeta; the detail
 * tier additionally merges TVmaze for series (all-seasons
 * cast + episode titles/stills), reusing the catalog bundle
 * instead of refetching it. Concurrent callers for one
 * identity join a single in-flight fetch (supervisor scope,
 * so one caller's timeout cannot cancel the shared fetch).
 *
 * Posters still win: catalog callers keep their idle gates
 * and chunk sizes (ArtRecordResolver, RatingPrefetch, badge
 * settle); this object adds no background work of its own.
 * Person/franchise/live-logo chains (PersonPhoto,
 * WikidataFranchise, ChannelLogos) are different identities
 * and stay separate.
 */
object IdentityMetadata {

    data class Bundle(
        val art: BackdropArt.FetchResult =
            BackdropArt.FetchResult.TransientFailure,
        val titleMeta: EpisodeTitles.TitleMeta =
            EpisodeTitles.TitleMeta(),
        val cast: List<CastMember> = emptyList(),
        val imdbId: String? = null,
        /** Cinemeta cast names, kept so the series detail
         *  upgrade can fill a sparse cast without refetching
         *  the Cinemeta meta. */
        val cinemetaCast: List<CastMember> = emptyList(),
        /** True once TVmaze has been merged (series detail)
         *  or is not applicable (movies). */
        val detailComplete: Boolean = false,
    ) {
        val hasRealMeta: Boolean
            get() = art is BackdropArt.FetchResult.Found ||
                cast.isNotEmpty() ||
                titleMeta.description.isNotBlank() ||
                titleMeta.episodes.isNotEmpty() ||
                titleMeta.backdrop.isNotBlank() ||
                titleMeta.poster.isNotBlank()
    }

    /** Bounded session bundle cache (was: unbounded
     *  EpisodeTitles HashMap + no cast cache at all). Only
     *  real metadata is cached; an empty/transient bundle
     *  retries on the next entry, as before. */
    const val SESSION_CAP = 128

    private val sessionCache =
        java.util.Collections.synchronizedMap(
            object : LinkedHashMap<String, Bundle>(
                64, 0.75f, true,
            ) {
                override fun removeEldestEntry(
                    eldest: MutableMap.MutableEntry<String, Bundle>,
                ): Boolean = size > SESSION_CAP
            },
        )

    private val scope =
        CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Provider detail hook registered by :app. Visible
     *  ambiguous titles fetch get_vod_info/get_series_info
     *  signals (canonical id/cast/director/runtime/plot)
     *  instead of guessing from lean catalog rows. */
    @Volatile var providerDetail:
        (suspend (StreamItem) -> StreamItem?)? = null

    // Diagnostics counters (no titles/URLs/credentials).
    val ratingVisibleRequests =
        java.util.concurrent.atomic.AtomicInteger(0)
    val ratingForcedRetries =
        java.util.concurrent.atomic.AtomicInteger(0)
    val ratingAmbiguous =
        java.util.concurrent.atomic.AtomicInteger(0)
    val ratingProviderDetail =
        java.util.concurrent.atomic.AtomicInteger(0)
    val ratingResolved =
        java.util.concurrent.atomic.AtomicInteger(0)
    val ratingPosterHash =
        java.util.concurrent.atomic.AtomicInteger(0)
    val ratingProviderDetailFail =
        java.util.concurrent.atomic.AtomicInteger(0)
    val ratingProviderDetailUnchanged =
        java.util.concurrent.atomic.AtomicInteger(0)
    val ratingProviderDetailTimeout =
        java.util.concurrent.atomic.AtomicInteger(0)
    private val providerDetailFailUntilMs =
        ConcurrentHashMap<String, Long>()
    private val forcedAttemptMs = ConcurrentHashMap<String, Long>()
    // Visible rating herd bound: at most 2 concurrent
    // visible resolves; the rest queue off-Main, deduped.
    private val visibleBudget = Semaphore(2)

    // Global metadata budget (perf audit 2026-12-26): visible
    // badges were unbounded while art (4) + rating (3) queues
    // woke at the same settle gate — a herd that continued
    // into the next scroll. One budget: 3 total, background
    // at most 1, visible/detail priority uses the rest.
    const val TOTAL_BUDGET = 3
    const val BACKGROUND_BUDGET = 1
    private val totalBudget = Semaphore(TOTAL_BUDGET)
    private val backgroundBudget = Semaphore(BACKGROUND_BUDGET)

    /** Permit-wait bound (audit1 #36): a wedged holder
     *  must not queue every later identity behind it
     *  forever. On timeout the caller degrades to a
     *  transient empty bundle and a later entry retries. */
    const val BUDGET_WAIT_MS = 90_000L

    private suspend fun <T> withBudget(
        priority: Boolean,
        block: suspend () -> T,
    ): T? {
        if (priority) {
            return withTimeoutOrNull(BUDGET_WAIT_MS) {
                totalBudget.withPermit { block() }
            }
        }
        // Background (v1.2.308): strict gate BEFORE permits
        // and rechecked AFTER acquiring them, looping instead
        // of the old 15s inner bound that started a fetch
        // mid-scroll while holding both permits. The permit
        // wait itself stays bounded (wedged holder degrades
        // to a transient empty bundle, retried next entry);
        // scroll time never burns that bound.
        while (true) {
            // Offset 0 by design (v1.2.316): callers carry
            // their class stagger (art 600 / rating 1400);
            // the shared fetch itself is visible-first.
            PerformanceEngine.awaitAdmission(
                PerformanceEngine.Lane.METADATA,
            )
            // Engine routing: registered routed per attempt
            // and the actual fetch runs under a METADATA
            // lease (admission alone bounded nothing). A
            // refused lease leaves ran=false, so the tail
            // below loops to the gate or degrades exactly
            // as the old admit() check did.
            val registration = PerformanceEngine.expectRouted(
                PerformanceEngine.Lane.METADATA,
                label = "identity-background",
            )
            try {
                var ran = false
                val result = withTimeoutOrNull(BUDGET_WAIT_MS) {
                    backgroundBudget.withPermit {
                        totalBudget.withPermit {
                            if (!BackgroundWorkGate.canRunNow()) {
                                null
                            } else {
                                // Watchdog = the permit-wait
                                // bound: the fetch is network-
                                // bound and a slow source must
                                // not record a watchdog failure.
                                val lease = PerformanceEngine
                                    .tryAcquireLease(
                                        PerformanceEngine
                                            .Lane.METADATA,
                                        label =
                                            "identity-background",
                                        watchdogMs = BUDGET_WAIT_MS,
                                    )
                                if (lease == null) {
                                    null
                                } else {
                                    registration.attach(lease)
                                    ran = true
                                    try {
                                        val value = block()
                                        lease.close(success = true)
                                        value
                                    } catch (
                                        e: CancellationException
                                    ) {
                                        lease.closeCancelled()
                                        throw e
                                    } catch (e: Throwable) {
                                        lease.close(success = false)
                                        throw e
                                    }
                                }
                            }
                        }
                    }
                }
                if (ran) return result
                if (result == null &&
                    BackgroundWorkGate.canRunNow()
                ) {
                    // Permit wait timed out (or lease refused
                    // by breaker/backpressure) while idle:
                    // degrade as before, retried next entry.
                    return null
                }
                // Scroll started while queueing for permits:
                // loop back to the strict gate.
            } finally {
                registration.close()
            }
        }
    }
    private val inFlight =
        ConcurrentHashMap<String, Deferred<Bundle>>()
    private val upgradeInFlight =
        ConcurrentHashMap<String, Deferred<Bundle>>()

    /** Visible-badge resolves in flight; RatingPrefetch yields
     *  to these so on-screen posters/chips win (was split
     *  across ImdbRatings/TmdbRatings counters). */
    val visiblePending =
        java.util.concurrent.atomic.AtomicInteger(0)
    private val visibleKeys =
        java.util.Collections.synchronizedSet(HashSet<String>())

    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build()

    private const val UA =
        "Streamora/1.2.267 (Android IPTV player; " +
            "https://github.com/Neo3232-Android/streamora-downloads)"

    /**
     * One key per identity: canonical id when the provider
     * stamped one (type included, so a movie id on a series
     * entry never shares the movie's bundle), else the exact
     * title+year key the rating caches already use.
     */
    fun identityKey(item: StreamItem): String {
        val cid = item.canonicalId.trim().lowercase()
        // Audit #1: a kind-mismatched canonical id names a
        // different title, so it must not key (or share) a
        // bundle; the title+year identity resolves instead.
        return if (CanonicalId.isValid(cid) &&
            !CanonicalId.typeMismatch(cid, item.type)
        ) {
            "cid|${item.type}|$cid"
        } else {
            "title|" + ImdbRatings.cacheKey(item)
        }
    }

    /** Art outcome: found art wins; a definitive miss needs at
     *  least one source to have answered; all-transient stays
     *  transient so nothing is recorded as a miss. */
    fun artOutcome(
        art: BackdropArt.Art?,
        sawDefinitiveAnswer: Boolean,
    ): BackdropArt.FetchResult = when {
        art != null &&
            (art.poster.isNotBlank() ||
                art.backdrop.isNotBlank()) ->
            BackdropArt.FetchResult.Found(art)
        sawDefinitiveAnswer -> BackdropArt.FetchResult.Miss
        else -> BackdropArt.FetchResult.TransientFailure
    }

    /**
     * Fetch (or join the in-flight fetch of) the bundle for
     * [item]. [detail] additionally merges TVmaze for series.
     * Never throws; failures degrade to an empty bundle with
     * transient art, leaving every sink untouched.
     */
    suspend fun fetch(
        item: StreamItem,
        detail: Boolean = false,
        priority: Boolean = detail,
        force: Boolean = false,
    ): Bundle {
        if (item.type == ContentType.LIVE) {
            return Bundle(
                art = BackdropArt.FetchResult.Miss,
                detailComplete = true,
            )
        }
        val key = identityKey(item)
        val ratingsNeedWork = force ||
            ImdbRatings.needsResolve(item) ||
            TmdbRatings.needsResolve(item)
        sessionCache[key]?.let { cached ->
            if ((!detail || cached.detailComplete) &&
                !ratingsNeedWork
            ) return cached
        }
        // Rating sinks retry independently of a cached art
        // bundle (Ray: TMDB ambiguous, Cinemeta unique, but
        // session bundle blocked the rating retry).
        val base = if (ratingsNeedWork &&
            sessionCache.containsKey(key)
        ) {
            joinFetch(key, priority, force = true) {
                fetchBase(item)
            }
        } else {
            joinFetch(key, priority) { fetchBase(item) }
        }
        if (!detail || base.detailComplete ||
            item.type != ContentType.SERIES
        ) {
            return base
        }
        val upgraded = synchronized(upgradeInFlight) {
            upgradeInFlight.getOrPut(key) {
                scope.async {
                    runCatching {
                        withBudget(priority = true) {
                            upgradeSeries(item, base)
                        }
                    }.getOrNull()
                        ?: base.copy(detailComplete = true)
                }
            }
        }
        // Audit1 #36: a cancelled waiter must not evict a
        // still-running shared fetch — the next caller
        // would start a duplicate. Removal happens on
        // completion, whoever observes it first.
        upgraded.invokeOnCompletion {
            upgradeInFlight.remove(key, upgraded)
        }
        return upgraded.await().also { bundle ->
            if (bundle.hasRealMeta) {
                sessionCache[key] = bundle
            }
        }
    }

    private suspend fun joinFetch(
        key: String,
        priority: Boolean,
        force: Boolean = false,
        block: suspend () -> Bundle,
    ): Bundle {
        if (!force) sessionCache[key]?.let { return it }
        val deferred = synchronized(inFlight) {
            inFlight.getOrPut(key) {
                scope.async {
                    runCatching {
                        withBudget(priority) { block() }
                    }.getOrNull() ?: Bundle()
                }
            }
        }
        deferred.invokeOnCompletion {
            inFlight.remove(key, deferred)
        }
        return deferred.await().also { bundle ->
            if (bundle.hasRealMeta) {
                sessionCache[key] = bundle
            }
        }
    }

    /**
     * Visible-card rating resolve (badge path): one unified
     * fetch fills both rating caches + art record inputs.
     * Deduped per identity; the caller already waited for
     * poster/scroll idle.
     */
    fun requestVisible(
        item: StreamItem,
        force: Boolean = false,
    ) {
        if (item.type == ContentType.LIVE) return
        ratingVisibleRequests.incrementAndGet()
        val key = identityKey(item)
        if (!force && sessionCache.containsKey(key) &&
            !ImdbRatings.needsResolve(item) &&
            !TmdbRatings.needsResolve(item)
        ) return
        if (force) {
            val now = System.currentTimeMillis()
            val last = forcedAttemptMs[key] ?: 0L
            if (now - last < 60_000L) return
            forcedAttemptMs[key] = now
            ratingForcedRetries.incrementAndGet()
        }
        if (!visibleKeys.add(key)) return
        visiblePending.incrementAndGet()
        // Profile captured now (audit2 #37): if the user
        // switches mid-fetch, adoptFetched drops the art
        // outcome instead of recording it under the new
        // profile's catalog.
        val profileId = ArtRecordSnapshot.profileId
        scope.launch {
            try {
                // Visible badge already waited for idle;
                // priority avoids re-entering background
                // gate/budget where it could starve.
                val bundle = visibleBudget.withPermit {
                    // Never start network while scrolling.
                    BackgroundWorkGate.awaitNotScrolling()
                    fetch(
                        item, detail = false,
                        priority = true, force = force,
                    )
                }
                // Batch 6/6: visible fetch lands the art
                // record too, not just the rating caches.
                ArtRecordResolver.adoptFetched(
                    item, bundle.art, profileId,
                )
            } finally {
                visiblePending.decrementAndGet()
                visibleKeys.remove(key)
            }
        }
    }

    // ---- One fetch, every sink ----

    private suspend fun fetchBase(item: StreamItem): Bundle {
        val type = if (item.type == ContentType.SERIES) {
            "series"
        } else {
            "movie"
        }
        val year = CatalogQuery.yearOf(item)
        val queries = BackdropArt.metadataSearchQueries(item.name)
        // Audit #1: a kind-mismatched canonical id (series
        // stamped tmdb:movie:N) is ignored outright — the
        // kindless addon id would fetch series N, a different
        // title. Title+year search below resolves identity.
        val canonicalMismatch = CanonicalId.typeMismatch(
            item.canonicalId, item.type,
        )
        var imdbId = if (canonicalMismatch) {
            null
        } else {
            CanonicalId.imdbId(item.canonicalId)
                ?: ImdbRatings.imdbIdFor(item)
        }
        var metaId = imdbId ?: if (canonicalMismatch) {
            null
        } else {
            CanonicalId.tmdbMetaId(item.canonicalId, item.type)
        }
        var tmdbRoot: JsonObject? = null
        var cinemetaRoot: JsonObject? = null
        // A by-id meta that answered but failed identity
        // validation (wrong type/id, id-less default) proves
        // the stamped id is not this title — unlike a
        // transient failure, which proves nothing.
        var tmdbIdRejected = false
        var cinemetaIdRejected = false
        var tmdbSearchOk = false
        var cinemetaSearchOk = false
        var metaIdFromSearch = false
        var searchArt: BackdropArt.Art? = null
        var cinemetaSearchArt: BackdropArt.Art? = null
        var searchTmdbRating: Pair<Double, List<String>>? = null
        var tmdbAmbiguous = false
        var cinemetaAmbiguous = false
        var signals = BackdropArt.itemSignals(item)
        var tmdbSearchRoot: JsonObject? = null
        var cinemetaSearchRoot: JsonObject? = null

        // Both metas in parallel when both ids are already
        // known (the common canonical-id case): one round
        // trip each, never the old five sequential chains.
        val knownMetaId = metaId
        val knownImdbId = imdbId
        if (knownMetaId != null && knownImdbId != null) {
            coroutineScope {
                val tmdb = async(Dispatchers.IO) {
                    fetchTmdbMeta(type, knownMetaId)
                }
                val cinemeta = async(Dispatchers.IO) {
                    fetchCinemetaMeta(type, knownImdbId)
                }
                val (tmdbFetched, tmdbRejected) = tmdb.await()
                val (cinemetaFetched, cinemetaRejected) =
                    cinemeta.await()
                tmdbRoot = tmdbFetched
                cinemetaRoot = cinemetaFetched
                tmdbIdRejected = tmdbRejected
                cinemetaIdRejected = cinemetaRejected
            }
        } else if (metaId != null) {
            val (fetched, rejected) = fetchTmdbMeta(type, metaId)
            tmdbRoot = fetched
            tmdbIdRejected = rejected
        }
        // Audit #1: provably wrong stamped id (e.g. a movie's
        // IMDb id on a series entry, answered with the movie
        // meta) is dropped so title+year search can discover
        // the real identity instead of being blocked by it.
        // Transient failures keep the id (and write no miss).
        if (cinemetaIdRejected) imdbId = null
        if (tmdbIdRejected && cinemetaRoot == null) {
            metaId = null
            if (cinemetaIdRejected) imdbId = null
        }

        // TMDB search: identity discovery when no id is known,
        // art fallback when the by-id meta failed (the old
        // BackdropArt chain did exactly this). Search metas
        // also carry art + TMDB rating/genres.
        if (tmdbRoot == null) {
            for (query in queries) {
                val search = getJson(
                    "https://tmdb.elfhosted.com/catalog/" +
                        "$type/tmdb.top/search=" +
                        enc(query) + ".json",
                    "tmdb-addon",
                ) ?: continue
                if (search["metas"] !is JsonArray) continue
                tmdbSearchOk = true
                tmdbSearchRoot = search
                if (searchArt == null) {
                    searchArt = BackdropArt.matchArt(
                        search, item.name, year, type, signals,
                    )
                }
                if (searchTmdbRating == null) {
                    when (val r = TmdbRatings.matchTmdbResult(
                        search, item.name, year, signals,
                    )) {
                        is BackdropArt.MatchResult.Matched ->
                            searchTmdbRating = r.value
                        BackdropArt.MatchResult.Ambiguous ->
                            tmdbAmbiguous = true
                        BackdropArt.MatchResult.Absent -> Unit
                    }
                }
                if (metaId == null) {
                    when (val r =
                        EpisodeTitles.matchSearchMetaIdResult(
                            search, item.name, year, type, signals,
                        )
                    ) {
                        is BackdropArt.MatchResult.Matched -> {
                            metaId = r.value
                            metaIdFromSearch = true
                            break
                        }
                        BackdropArt.MatchResult.Ambiguous ->
                            tmdbAmbiguous = true
                        BackdropArt.MatchResult.Absent -> Unit
                    }
                } else if (searchArt != null) {
                    break
                }
            }
            if (metaIdFromSearch && metaId != null) {
                tmdbRoot = fetchTmdbMeta(type, metaId).first
            }
        }

        // IMDb id: from the TMDB meta, else one Cinemeta
        // search (exact title + year guards as before). The
        // same search root doubles as the Cinemeta art
        // fallback the old art chain used.
        if (imdbId == null) {
            imdbId = metaImdbId(tmdbRoot)
        }
        if (imdbId == null) {
            for (query in queries) {
                val search = getJson(
                    "https://v3-cinemeta.strem.io/catalog/" +
                        "$type/top/search=" + enc(query) + ".json",
                    "cinemeta",
                ) ?: continue
                if (search["metas"] !is JsonArray) continue
                cinemetaSearchOk = true
                cinemetaSearchRoot = search
                if (cinemetaSearchArt == null) {
                    cinemetaSearchArt = BackdropArt.matchArt(
                        search, item.name, year, type, signals,
                    )
                }
                when (val r = ImdbRatings.matchCinemetaResult(
                    search, item.name, year, signals,
                )) {
                    is BackdropArt.MatchResult.Matched ->
                        imdbId = r.value
                    BackdropArt.MatchResult.Ambiguous ->
                        cinemetaAmbiguous = true
                    BackdropArt.MatchResult.Absent -> Unit
                }
                if (imdbId != null) break
            }
        }
        if (cinemetaRoot == null && imdbId != null) {
            cinemetaRoot = fetchCinemetaMeta(type, imdbId).first
        }

        // Ambiguous visible identity: provider detail is
        // the missing evidence. Lean catalog rows often have
        // no cast/director/runtime/plot and a provider-CDN
        // poster filename that never equals TMDB's.
        val ratingAmbiguousNow =
            (tmdbAmbiguous && searchTmdbRating == null) ||
                (cinemetaAmbiguous && imdbId == null) ||
                (imdbId == null && metaId == null &&
                    (tmdbSearchOk || cinemetaSearchOk))
        if (ratingAmbiguousNow) {
            ratingAmbiguous.incrementAndGet()
            val failKey = "${item.type}_${item.id}"
            val failUntil = providerDetailFailUntilMs[failKey] ?: 0L
            var timedOut = false
            val enriched = if (
                System.currentTimeMillis() < failUntil
            ) null else runCatching {
                withTimeoutOrNull(3_500L) {
                    providerDetail?.invoke(item)
                }.also { if (it == null) timedOut = true }
            }.getOrNull()
            if (enriched == null || enriched == item) {
                // 16/17 ambiguous titles failed here: do not
                // repeat a slow/empty provider detail call for
                // the same title all session. Poster-hash and
                // TMDB backup still proceed immediately.
                if (System.currentTimeMillis() >= failUntil) {
                    providerDetailFailUntilMs[failKey] =
                        System.currentTimeMillis() + 10 * 60_000L
                    ratingProviderDetailFail.incrementAndGet()
                    if (timedOut) {
                        ratingProviderDetailTimeout
                            .incrementAndGet()
                    } else if (enriched == item) {
                        ratingProviderDetailUnchanged
                            .incrementAndGet()
                    }
                }
            }
            if (enriched != null && enriched != item) {
                ratingProviderDetail.incrementAndGet()
                signals = BackdropArt.itemSignals(enriched)
                if (!CanonicalId.typeMismatch(
                        enriched.canonicalId, item.type,
                    )
                ) {
                    if (imdbId == null) {
                        imdbId = CanonicalId.imdbId(
                            enriched.canonicalId,
                        )
                    }
                    if (metaId == null) {
                        metaId = imdbId ?: CanonicalId
                            .tmdbMetaId(
                                enriched.canonicalId, item.type,
                            )
                    }
                }
                // Re-match retained searches with real signals.
                tmdbSearchRoot?.let { search ->
                    if (searchTmdbRating == null) {
                        when (val r = TmdbRatings
                            .matchTmdbResult(
                                search, item.name, year, signals,
                            )) {
                            is BackdropArt.MatchResult.Matched -> {
                                searchTmdbRating = r.value
                                tmdbAmbiguous = false
                            }
                            else -> Unit
                        }
                    }
                    if (metaId == null) {
                        when (val r = EpisodeTitles
                            .matchSearchMetaIdResult(
                                search, item.name, year,
                                type, signals,
                            )) {
                            is BackdropArt.MatchResult.Matched -> {
                                metaId = r.value
                                metaIdFromSearch = true
                                tmdbAmbiguous = false
                            }
                            else -> Unit
                        }
                    }
                }
                cinemetaSearchRoot?.let { search ->
                    if (imdbId == null) {
                        when (val r = ImdbRatings
                            .matchCinemetaResult(
                                search, item.name, year, signals,
                            )) {
                            is BackdropArt.MatchResult.Matched -> {
                                imdbId = r.value
                                cinemetaAmbiguous = false
                            }
                            else -> Unit
                        }
                    }
                }
                if (tmdbRoot == null && metaId != null) {
                    tmdbRoot = fetchTmdbMeta(type, metaId).first
                }
                if (imdbId == null) {
                    imdbId = metaImdbId(tmdbRoot)
                }
                if (cinemetaRoot == null && imdbId != null) {
                    cinemetaRoot =
                        fetchCinemetaMeta(type, imdbId).first
                }
            }
        }

        // Poster-identity rescue: provider art is the exact
        // candidate poster even when filename/host differ and
        // provider detail returns no cast/director. Bounded:
        // visible ambiguous only, max 4 exact candidates,
        // small downloads decoded off-Main. Clear winner only.
        if ((tmdbAmbiguous && searchTmdbRating == null) ||
            (cinemetaAmbiguous && imdbId == null)
        ) {
            val winner = posterHashWinner(
                item, tmdbSearchRoot, cinemetaSearchRoot, year,
            )
            if (winner != null) {
                ratingPosterHash.incrementAndGet()
                if (metaId == null) metaId = winner.first
                if (imdbId == null) imdbId = winner.second
                if (searchTmdbRating == null) {
                    searchTmdbRating = winner.third
                }
                tmdbAmbiguous = false
                cinemetaAmbiguous = false
                if (tmdbRoot == null && metaId != null) {
                    tmdbRoot = fetchTmdbMeta(type, metaId).first
                }
                if (imdbId == null) {
                    imdbId = metaImdbId(tmdbRoot)
                }
                if (cinemetaRoot == null && imdbId != null) {
                    cinemetaRoot =
                        fetchCinemetaMeta(type, imdbId).first
                }
            }
        }
        // Cinemeta search metas carry no director/cast, so
        // score fetched candidate metas against provider
        // signals when TMDB could not resolve identity.
        if (cinemetaAmbiguous && imdbId == null &&
            cinemetaSearchRoot != null
        ) {
            val scored = cinemetaCandidateWinner(
                cinemetaSearchRoot, item.name, year, type,
                signals,
            )
            if (scored != null) {
                imdbId = scored
                cinemetaAmbiguous = false
                if (cinemetaRoot == null) {
                    cinemetaRoot =
                        fetchCinemetaMeta(type, imdbId).first
                }
            }
        }

        // Art fallback of last resort (old chain): Cinemeta
        // search art when TMDB gave none and no Cinemeta
        // search ran yet. Identity-safe exact match only.
        val metaArt = tmdbRoot?.let {
            BackdropArt.parseMetaArt(it, type, metaId)
        }
        if (metaArt == null && searchArt == null &&
            cinemetaSearchArt == null && !cinemetaSearchOk
        ) {
            for (query in queries) {
                val search = getJson(
                    "https://v3-cinemeta.strem.io/catalog/" +
                        "$type/top/search=" + enc(query) + ".json",
                    "cinemeta",
                ) ?: continue
                if (search["metas"] !is JsonArray) continue
                cinemetaSearchOk = true
                cinemetaSearchArt = BackdropArt.matchArt(
                    search, item.name, year, type, signals,
                )
                if (cinemetaSearchArt != null) break
            }
        }
        val cinemetaArt = cinemetaRoot?.let {
            BackdropArt.parseMetaArt(it, type, imdbId)
        }
        val art = artOutcome(
            metaArt ?: searchArt ?: cinemetaArt
                ?: cinemetaSearchArt,
            sawDefinitiveAnswer = tmdbRoot != null ||
                cinemetaRoot != null || tmdbSearchOk ||
                cinemetaSearchOk,
        )

        // Rating sinks: definitive answers only. A transient
        // meta/search failure writes nothing (no 30-day miss
        // poisoning), exactly as the separate chains behaved.
        if (cinemetaRoot != null && imdbId != null) {
            ImdbRatings.recordDefinitive(
                item,
                ImdbRatings.parseImdbRating(cinemetaRoot) ?: 0.0,
                imdbId,
                ImdbRatings.parseGenres(cinemetaRoot),
            )
        } else if (imdbId == null && cinemetaSearchOk) {
            if (cinemetaAmbiguous) {
                ImdbRatings.recordAmbiguous(item)
            } else {
                ImdbRatings.recordMiss(item)
            }
        }
        val metaRating = tmdbRoot?.let {
            TmdbRatings.parseMetaRating(it)
        }
        when {
            metaRating != null -> TmdbRatings.recordDefinitive(
                item, metaRating.first, metaRating.second,
            )
            // Search-derived identity: the search meta rating
            // is the same answer the old TMDB chain returned.
            searchTmdbRating != null && metaRating == null ->
                TmdbRatings.recordDefinitive(
                    item,
                    searchTmdbRating.first,
                    searchTmdbRating.second,
                )
            metaId == null && tmdbSearchOk -> {
                if (searchTmdbRating != null) {
                    TmdbRatings.recordDefinitive(
                        item,
                        searchTmdbRating.first,
                        searchTmdbRating.second,
                    )
                } else if (tmdbAmbiguous) {
                    TmdbRatings.recordAmbiguous(item)
                } else {
                    TmdbRatings.recordMiss(item)
                }
            }
            // Known id + transient meta failure: write nothing.
            else -> Unit
        }

        val titleMeta = EpisodeTitles.mergeTitleMeta(
            tmdbRoot?.let {
                EpisodeTitles.parseTitleMeta(it, type, metaId)
            } ?: EpisodeTitles.TitleMeta(),
            cinemetaRoot?.let {
                EpisodeTitles.parseTitleMeta(it, type, imdbId)
            } ?: EpisodeTitles.TitleMeta(),
        )
        val cinemetaCast = cinemetaRoot?.let {
            TmdbCast.parseCinemetaCast(it)
        }.orEmpty()
        var cast = tmdbRoot?.let { TmdbCast.parseCast(it) }
            .orEmpty()
        // Movies: Cinemeta names fill a sparse cast (old
        // TmdbCast rule). Series wait for the TVmaze detail
        // upgrade, which applies the same <8 rule last.
        if (item.type != ContentType.SERIES && cast.size < 8) {
            cast = TmdbCast.combineCast(cast, cinemetaCast)
        }
        if (ImdbRatings.ratingFor(item) != null ||
            TmdbRatings.ratingFor(item) != null
        ) ratingResolved.incrementAndGet()
        return Bundle(
            art = art,
            titleMeta = titleMeta,
            cast = cast,
            imdbId = imdbId,
            cinemetaCast = cinemetaCast,
            detailComplete = item.type != ContentType.SERIES,
        )
    }

    private fun exactMetas(
        root: JsonObject?,
        title: String,
        year: Int?,
    ): List<JsonObject> {
        val metas = root?.get("metas") as? JsonArray
            ?: return emptyList()
        return metas.mapNotNull { it as? JsonObject }
            .filter { meta ->
                val name = (meta["name"] as? JsonPrimitive)
                    ?.content.orEmpty()
                val y = ((meta["releaseInfo"] as? JsonPrimitive)
                    ?.content ?: (meta["year"] as? JsonPrimitive)
                    ?.content)?.let {
                    Regex("(19|20)\\d{2}").find(it)?.value
                        ?.toIntOrNull()
                }
                BackdropArt.metadataTitleMatches(name, title) &&
                    (year == null || y == year)
            }.take(4)
    }

    private fun cinemetaCandidateWinner(
        root: JsonObject?,
        title: String,
        year: Int?,
        type: String,
        signals: BackdropArt.ItemSignals,
    ): String? {
        val candidates = exactMetas(root, title, year)
            .mapNotNull { meta ->
                CanonicalId.validImdbId(
                    (meta["id"] as? JsonPrimitive)?.content,
                )
            }.distinct().take(4)
        if (candidates.size < 2) return candidates.firstOrNull()
        val scored = candidates.map { id ->
            val meta = fetchCinemetaMeta(type, id).first
                ?.get("meta") as? JsonObject
            id to if (meta == null) 0 else
                BackdropArt.signalScore(meta, signals)
        }.sortedByDescending { it.second }
        val top = scored[0]
        val second = scored.getOrNull(1)?.second ?: 0
        return if (top.second >= 40 &&
            top.second - second >= 25
        ) top.first else null
    }

    private fun posterHashWinner(
        item: StreamItem,
        tmdbRootSearch: JsonObject?,
        cinemetaRootSearch: JsonObject?,
        year: Int?,
    ): Triple<String?, String?, Pair<Double, List<String>>?>? {
        val providerHash = posterHash(item.icon) ?: return null
        // Diagnostics posterHash=0: Cinemeta-only ambiguity
        // never entered this rescue. Consider both sources,
        // deduped by poster, clear winner still required.
        val candidates = (
            exactMetas(tmdbRootSearch, item.name, year) +
                exactMetas(cinemetaRootSearch, item.name, year)
            ).distinctBy { meta ->
                (meta["poster"] as? JsonPrimitive)
                    ?.content.orEmpty()
            }.filter { meta ->
                (meta["poster"] as? JsonPrimitive)
                    ?.content?.startsWith("http") == true
            }.take(4)
        if (candidates.size < 2) return null
        val distances = candidates.map { meta ->
            val poster = (meta["poster"] as? JsonPrimitive)
                ?.content.orEmpty()
            val hash = posterHash(poster)
            if (hash == null) 64 else
                BackdropArt.hamming(providerHash, hash)
        }
        val index = BackdropArt.posterWinnerIndex(distances)
            ?: return null
        val meta = candidates[index]
        val metaId = (meta["id"] as? JsonPrimitive)?.content
            ?.trim()?.lowercase()?.takeIf {
                Regex("tmdb:[1-9]\\d*").matches(it)
            }
        val imdb = CanonicalId.validImdbId(
            (meta["imdb_id"] as? JsonPrimitive)?.content,
        ) ?: CanonicalId.validImdbId(
            (meta["id"] as? JsonPrimitive)?.content,
        )
        val rating = (meta["imdbRating"] as? JsonPrimitive)
            ?.content?.toDoubleOrNull()
            ?.takeIf { TmdbRatings.plausible(it) }
        val genres = TmdbRatings.parseMetaGenres(meta)
        return Triple(
            metaId, imdb,
            rating?.let { it to genres },
        )
    }

    private fun posterHash(url: String): Long? {
        if (!url.startsWith("http")) return null
        val small = url.replace(
            "image.tmdb.org/t/p/w500/",
            "image.tmdb.org/t/p/w185/",
        ).replace(
            "image.tmdb.org/t/p/original/",
            "image.tmdb.org/t/p/w185/",
        )
        val request = Request.Builder().url(small)
            .header("User-Agent", UA).build()
        return runCatching {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val bytes = BoundedBody.readBytes(
                    response.body, 512 * 1024L,
                )
                val opts = android.graphics.BitmapFactory
                    .Options().apply { inSampleSize = 4 }
                val bitmap = android.graphics.BitmapFactory
                    .decodeByteArray(bytes, 0, bytes.size, opts)
                    ?: return null
                try {
                    val scaled = android.graphics.Bitmap
                        .createScaledBitmap(bitmap, 9, 8, true)
                    try {
                        val gray = IntArray(72)
                        for (y in 0 until 8) {
                            for (x in 0 until 9) {
                                val c = scaled.getPixel(x, y)
                                gray[y * 9 + x] =
                                    (android.graphics.Color.red(c) * 299 +
                                        android.graphics.Color.green(c) * 587 +
                                        android.graphics.Color.blue(c) * 114) / 1000
                            }
                        }
                        BackdropArt.dHash(gray)
                    } finally {
                        if (scaled !== bitmap) scaled.recycle()
                    }
                } finally {
                    bitmap.recycle()
                }
            }
        }.getOrNull()
    }

    /**
     * Series detail upgrade: TVmaze show resolved once,
     * episodes + cast read once each (the old EpisodeTitles
     * and TmdbCast chains each resolved the show and read
     * episodes separately). Guest cast only when sparse.
     */
    private suspend fun upgradeSeries(
        item: StreamItem,
        base: Bundle,
    ): Bundle {
        val imdbId = base.imdbId
            ?: CanonicalId.imdbId(item.canonicalId)
            ?: ImdbRatings.imdbIdFor(item)
        val show = resolveTvmazeShow(item, imdbId)
            ?: return base.copy(detailComplete = true)
        val description = EpisodeTitles.stripHtml(
            (show["summary"] as? JsonPrimitive)
                ?.content.orEmpty(),
        )
        val showImage = show["image"] as? JsonObject
        val showPoster = ((showImage?.get("original")
            as? JsonPrimitive)?.content
            ?: (showImage?.get("medium")
                as? JsonPrimitive)?.content)
            ?.trim().orEmpty()
        val showId = (show["id"] as? JsonPrimitive)?.content
            ?.toIntOrNull()
            ?: return base.copy(
                titleMeta = EpisodeTitles.mergeTitleMeta(
                    base.titleMeta,
                    EpisodeTitles.TitleMeta(
                        description = description,
                        poster = showPoster,
                    ),
                ),
                detailComplete = true,
            )
        var episodesRoot: JsonArray? = null
        var tvmazeCast: List<CastMember> = emptyList()
        coroutineScope {
            val episodes = async(Dispatchers.IO) {
                getJsonElement(
                    "https://api.tvmaze.com/shows/" +
                        "$showId/episodes",
                    null,
                ) as? JsonArray
            }
            val cast = async(Dispatchers.IO) {
                (getJsonElement(
                    "https://api.tvmaze.com/shows/$showId/cast",
                    null,
                ) as? JsonArray)?.let {
                    TmdbCast.parseTvmazeCast(it)
                }.orEmpty()
            }
            episodesRoot = episodes.await()
            tvmazeCast = cast.await()
        }
        val titleMeta = EpisodeTitles.mergeTitleMeta(
            base.titleMeta,
            EpisodeTitles.TitleMeta(
                description = description,
                episodes = episodesRoot?.let {
                    EpisodeTitles.parseTvmazeEpisodeMeta(it)
                }.orEmpty(),
                poster = showPoster,
            ),
        )
        // TMDB order/photos win, TVmaze fills + appends
        // departed regulars (old TmdbCast merge order).
        var cast = TmdbCast.combineCast(base.cast, tvmazeCast)
        if (cast.size < 8 && episodesRoot != null) {
            val guest = ArrayList<CastMember>()
            val knownEpisodesRoot = episodesRoot
            for (episodeId in TmdbCast
                .firstEpisodeIdsPerSeason(knownEpisodesRoot)) {
                val root = getJsonElement(
                    "https://api.tvmaze.com/episodes/" +
                        "$episodeId/guestcast",
                    null,
                ) as? JsonArray ?: continue
                guest += TmdbCast.parseTvmazeCast(root)
                if (guest.size >= 40) break
            }
            cast = TmdbCast.combineCast(cast, guest)
        }
        if (cast.size < 8) {
            cast = TmdbCast.combineCast(cast, base.cinemetaCast)
        }
        return base.copy(
            titleMeta = titleMeta,
            cast = cast,
            detailComplete = true,
        )
    }

    private fun resolveTvmazeShow(
        item: StreamItem,
        imdbId: String?,
    ): JsonObject? {
        CanonicalId.validImdbId(imdbId)?.let { id ->
            getJson(
                "https://api.tvmaze.com/lookup/shows?imdb=" +
                    enc(id),
                null,
            )?.takeIf { show ->
                val extImdb = ((show["externals"] as? JsonObject)
                    ?.get("imdb") as? JsonPrimitive)?.content
                extImdb == null || extImdb == id
            }?.let { return it }
        }
        return getJson(
            "https://api.tvmaze.com/singlesearch/shows?q=" +
                enc(cleanTitle(item)),
            null,
        )?.takeIf { show ->
            val name = (show["name"] as? JsonPrimitive)
                ?.content.orEmpty()
            val premieredYear = (show["premiered"]
                as? JsonPrimitive)?.content
                ?.let {
                    Regex("""(19|20)\d{2}""").find(it)?.value
                        ?.toIntOrNull()
                }
            val year = CatalogQuery.yearOf(item)
            CatalogQuery.titleKey(name) ==
                CatalogQuery.titleKey(item.name) &&
                (year == null || premieredYear == null ||
                    kotlin.math.abs(premieredYear - year) <= 1)
        }
    }

    // ---- Source reads (each at most once per identity) ----

    /** By-id meta fetch: root to identity-rejected flag.
     *  Rejected = the source answered but the payload is
     *  provably not this title (wrong type/id or id-less
     *  default, audit #28); a null root without rejection is
     *  transient. Audit #29: only well-formed ids are ever
     *  interpolated into the URL, encoded. */
    private fun fetchTmdbMeta(
        type: String,
        metaId: String,
    ): Pair<JsonObject?, Boolean> {
        val safeId = CanonicalId.validImdbId(metaId)
            ?: metaId.trim().lowercase().takeIf {
                Regex("tmdb:[1-9]\\d*").matches(it)
            }
            ?: return null to true
        val root = getJson(
            "https://tmdb.elfhosted.com/meta/$type/" +
                enc(safeId).replace("%3A", ":") + ".json",
            "tmdb-addon",
        ) ?: return null to false
        return if (validMeta(root, type, safeId)) {
            root to false
        } else {
            null to true
        }
    }

    private fun fetchCinemetaMeta(
        type: String,
        imdbId: String,
    ): Pair<JsonObject?, Boolean> {
        val safeId = CanonicalId.validImdbId(imdbId)
            ?: return null to true
        val root = getJson(
            "https://v3-cinemeta.strem.io/meta/$type/" +
                enc(safeId) + ".json",
            "cinemeta",
        ) ?: return null to false
        return if (validMeta(root, type, safeId)) {
            root to false
        } else {
            null to true
        }
    }

    /**
     * Identity validation for a meta root (audit #28): the
     * meta must carry the requested id — an id-less default
     * payload is not this title — and a carried type must
     * agree, so a movie meta never fills a series page
     * (franchise grouping), for any sink.
     */
    fun validMeta(
        root: JsonObject,
        expectedType: String,
        expectedId: String,
    ): Boolean {
        val meta = root["meta"] as? JsonObject ?: return false
        val metaType = (meta["type"] as? JsonPrimitive)
            ?.content?.trim()?.lowercase().orEmpty()
        if (metaType.isNotBlank() && metaType != expectedType) {
            return false
        }
        val ids = listOf(
            (meta["id"] as? JsonPrimitive)?.content,
            (meta["imdb_id"] as? JsonPrimitive)?.content,
        ).mapNotNull { it?.trim()?.lowercase() }
            .filter { it.isNotBlank() }
        return expectedId.lowercase() in ids
    }

    private fun metaImdbId(root: JsonObject?): String? {
        val meta = root?.get("meta") as? JsonObject ?: return null
        // Audit #29: meta-supplied ids are interpolated into
        // Cinemeta/TVmaze URLs; only tt + digits may pass.
        return CanonicalId.validImdbId(
            (meta["imdb_id"] as? JsonPrimitive)?.content,
        )
    }

    private fun cleanTitle(item: StreamItem): String =
        CatalogQuery.titleKey(item.name)
            .split(' ')
            .joinToString(" ") {
                it.replaceFirstChar { c -> c.uppercase() }
            }
            .ifBlank { item.name.trim() }

    private fun enc(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    private fun getJson(
        url: String,
        provider: String?,
    ): JsonObject? = getJsonElement(url, provider) as? JsonObject

    private fun getJsonElement(
        url: String,
        provider: String?,
    ): JsonElement? {
        if (provider != null &&
            !ProviderBackoff.canRequest(provider)
        ) {
            return null
        }
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", UA)
            .build()
        return runCatching {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    provider?.let {
                        ProviderBackoff.recordFailure(it)
                    }
                    null
                } else {
                    BoundedBody.readString(
                        response.body,
                        BoundedBody.METADATA_BYTES,
                    )?.takeIf { it.isNotBlank() }?.also {
                        provider?.let { p ->
                            ProviderBackoff.recordSuccess(p)
                        }
                    }?.let { body ->
                        JsonUtil.json.parseToJsonElement(body)
                    }
                }
            }
        }.onFailure {
            provider?.let { p ->
                ProviderBackoff.recordFailure(p)
            }
        }.getOrNull()
    }
}
