package com.neo.novastream.data

import android.content.Context
import androidx.room3.Dao
import androidx.room3.Database
import androidx.room3.Entity
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.PrimaryKey
import androidx.room3.Query
import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.sqlite.driver.AndroidSQLiteDriver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit

/**
 * Canonical Art Record, batch 1 of 6 (Mohammed approved option B,
 * 2026-12-26 audit): one persisted art record per canonical
 * identity, resolved once in the background, instead of art
 * identity being re-decided per card in the UI.
 *
 * Batch 1 filled records in shadow; batch 2 (v1.2.264)
 * paints Home rows + Featured from them via ArtImage;
 * batch 3 (v1.2.265) adds Browse/Search/My List/Continue/
 * Downloads; batch 4 (v1.2.266) adds the detail hero,
 * episode stills and detail Franchise/More Like This;
 * batch 5 (v1.2.267) merges the metadata chains into
 * IdentityMetadata (one fetch per identity) and retires
 * the BackdropArt 600-entry map. Live logos keep
 * PosterImage (Animation v2 untouched).
 *
 * Record: {identityKey, posterPath, backdropPath, source,
 * confidence, resolvedAt, version}. TMDB art stores the file
 * path only (URL built per official slot size later); provider
 * art stores its normalized URL. A definitive canonical miss
 * records the provider fallback with a retry date; a transient
 * failure records nothing, so the next session retries.
 */
object ArtRecords {

    /** Bump to re-resolve lazily by priority (old art keeps
     *  painting until the new record lands; batch 2+ applies
     *  records at entry boundaries, never mid-view). */
    const val VERSION = 1

    /** Definitive-miss retry: 3 days, so a newly released
     *  title gains canonical art quickly. */
    const val MISS_RETRY_MS = 3L * 86_400_000L

    /** Audit1 #30: a found record is no longer final
     *  forever. Canonical art re-resolves after 90 days,
     *  search/cache art (lower confidence) after 30; the old
     *  record keeps painting until the replacement lands,
     *  so expiry can never flash or blank a poster. */
    const val FOUND_TTL_MS = 90L * 86_400_000L
    const val SEARCH_TTL_MS = 30L * 86_400_000L

    /** Snapshot/DB retention cap (audit1 #35): a ~60k
     *  catalog fits whole; beyond this the oldest
     *  provider-miss/search records evict first. */
    const val MAX_RECORDS = 75_000

    /** Distinct identities resolved per catalog publish, same
     *  session cap as RatingPrefetch: a ~60k catalog is never
     *  bulk-scanned in one go; each launch continues. */
    const val SESSION_CAP = 6_000

    /** Existing-record refreshes (TTL/fingerprint) per
     *  drain (v1.2.309): the v1.2.307 blank-fingerprint
     *  mismatch queued ~6,000 re-resolves and made
     *  Series/Home scrolling unbearable on GT 6. */
    const val REFRESH_CAP_PER_DRAIN = 60
    const val MISSING_CAP_PER_DRAIN = 240

    const val SOURCE_CANONICAL = "canonical"
    const val SOURCE_SEARCH = "search"
    const val SOURCE_CACHE = "cache"
    const val SOURCE_PROVIDER_MISS = "provider-miss"

    data class Record(
        val identityKey: String,
        val posterPath: String = "",
        val backdropPath: String = "",
        val source: String,
        val confidence: Int,
        val resolvedAt: Long,
        val version: Int = VERSION,
        /** Identity-input fingerprint at resolve time
         *  (audit1 #30); "" on pre-fingerprint records,
         *  which re-resolve lazily while still painting. */
        val fingerprint: String = "",
    )

    /**
     * Canonical identity when the provider stamped one (type is
     * part of the key, so a tmdb:movie id on a SERIES entry can
     * never share the movie's record); otherwise the provider
     * item itself (profile + type + id), upgraded to a canonical
     * key automatically when a later catalog copy carries an id.
     */
    /** Canonical id normalized, allocation-free when the
     *  provider already stamped it trimmed+lowercase (the
     *  common case; this runs per card decision on Home). */
    fun normalizedCanonicalId(raw: String): String =
        if (raw.isEmpty() ||
            raw.all { !it.isWhitespace() && !it.isUpperCase() }
        ) {
            raw
        } else {
            raw.trim().lowercase()
        }

    fun identityKey(item: StreamItem, profileId: String): String {
        val cid = normalizedCanonicalId(item.canonicalId)
        return if (CanonicalId.isValid(cid)) {
            "cid|${item.type}|$cid"
        } else {
            "provider|$profileId|${item.type}|${item.id}"
        }
    }

    /**
     * Identity-input fingerprint (audit1 #30): type +
     * canonical id + normalized title + year. When the
     * provider reuses an item id for a different title or
     * re-stamps identity, the fingerprint changes and the
     * record re-resolves instead of painting the old
     * title's art until a VERSION bump. Provider art URLs
     * are deliberately excluded (signed-URL rotation must
     * not churn the queue; miss records retry in 3 days).
     */
    fun fingerprintFor(item: StreamItem): String {
        val input = "${item.type}|" +
            normalizedCanonicalId(item.canonicalId) + "|" +
            CatalogQuery.titleKey(item.name) + "|" +
            (CatalogQuery.yearOf(item)?.toString() ?: "")
        val digest = java.security.MessageDigest
            .getInstance("SHA-256")
            .digest(input.toByteArray(Charsets.UTF_8))
        return digest.take(8).joinToString("") {
            "%02x".format(it)
        }
    }

    /** TMDB URL -> file path ("/abc.jpg"); anything else keeps
     *  its normalized URL. Junk/null/relative fixed here, once.
     *  Audit1 #32/#33: the TMDB marker is a parsed-host
     *  check (a substring alias on another host is provider
     *  art, not a TMDB path), and credentialed/private art
     *  URLs become blank so they are never persisted in a
     *  record or painted through Coil's disk cache. */
    fun pathOf(url: String, poster: Boolean = true): String {
        val normalized = CatalogQuery.normalizeArtUrl(url, poster)
        if (normalized.isBlank()) return ""
        if (ArtUrlSafety.isTmdbImageHost(normalized)) {
            val marker = "/t/p/"
            val at = normalized.indexOf(marker)
            if (at >= 0) {
                val rest = normalized.substring(at + marker.length)
                val slash = rest.indexOf('/')
                if (slash >= 0) {
                    // Strip any query/fragment a stamped TMDB
                    // URL carried; the path is the identity.
                    return rest.substring(slash)
                        .substringBefore('?').substringBefore('#')
                }
            }
            return ArtUrlSafety.safeArtUrl(normalized)
        }
        return ArtUrlSafety.safeArtUrl(normalized)
    }

    /** One URL per slot: official TMDB sizes only (grid w342,
     *  detail poster w500, backdrop w780, hero w1280, still
     *  w300, thumb w185); provider URLs pass through unchanged. */
    fun urlFor(path: String, tmdbSize: String): String =
        if (path.startsWith("/")) {
            "https://image.tmdb.org/t/p/$tmdbSize$path"
        } else {
            path
        }

    /**
     * Fetch outcome -> record, or null to record nothing.
     * Transient failure is unrecorded by design. A definitive
     * miss falls back to provider art decided here, not in UI —
     * except type-mismatched entries, whose provider art is
     * identity-suspect (franchise grouping) and never recorded.
     */
    fun recordFor(
        item: StreamItem,
        profileId: String,
        result: BackdropArt.FetchResult,
        nowMs: Long,
    ): Record? = when (result) {
        is BackdropArt.FetchResult.Found -> {
            val art = result.art
            if (art.poster.isBlank() && art.backdrop.isBlank()) {
                missRecord(item, profileId, nowMs)
            } else {
                val canonical = CanonicalId.isValid(
                    normalizedCanonicalId(item.canonicalId),
                ) && !CanonicalId.typeMismatch(
                    normalizedCanonicalId(item.canonicalId), item.type,
                )
                Record(
                    identityKey = identityKey(item, profileId),
                    posterPath = pathOf(art.poster),
                    backdropPath = pathOf(art.backdrop, poster = false),
                    source = if (canonical) {
                        SOURCE_CANONICAL
                    } else {
                        SOURCE_SEARCH
                    },
                    confidence = if (canonical) 90 else 70,
                    resolvedAt = nowMs,
                    fingerprint = fingerprintFor(item),
                )
            }
        }
        BackdropArt.FetchResult.Miss ->
            missRecord(item, profileId, nowMs)
        BackdropArt.FetchResult.TransientFailure -> null
    }

    private fun missRecord(
        item: StreamItem,
        profileId: String,
        nowMs: Long,
    ): Record {
        val suspect = CanonicalId.typeMismatch(
            normalizedCanonicalId(item.canonicalId), item.type,
        )
        return Record(
            identityKey = identityKey(item, profileId),
            posterPath = if (suspect) "" else pathOf(item.icon),
            backdropPath = if (suspect) {
                ""
            } else {
                pathOf(item.backdrop, poster = false)
            },
            source = SOURCE_PROVIDER_MISS,
            confidence = 30,
            resolvedAt = nowMs,
            fingerprint = fingerprintFor(item),
        )
    }

    /** Seed from art the retired 600-entry BackdropArt cache
     *  already resolved (one-time legacy migration, batch
     *  5/6): no network, fills first. */
    fun cacheRecord(
        item: StreamItem,
        profileId: String,
        art: BackdropArt.Art,
        nowMs: Long,
    ): Record? {
        if (art.poster.isBlank() && art.backdrop.isBlank()) return null
        return Record(
            identityKey = identityKey(item, profileId),
            posterPath = pathOf(art.poster),
            backdropPath = pathOf(art.backdrop, poster = false),
            source = SOURCE_CACHE,
            confidence = 70,
            resolvedAt = nowMs,
            fingerprint = fingerprintFor(item),
        )
    }

    /**
     * Key of the retired BackdropArt 600-entry cache
     * (generation art4), kept only so batch 5/6 can seed
     * records from the persisted legacy map once, then clear
     * it. Canonical id was part of the key; title-only keys
     * carry type + titleKey + year.
     */
    fun legacyCacheKey(item: StreamItem): String {
        val cid = normalizedCanonicalId(item.canonicalId)
            .takeIf { CanonicalId.isValid(it) }
        return if (cid != null) {
            "art4|${item.type}|cid|$cid|" +
                (CatalogQuery.yearOf(item)?.toString() ?: "")
        } else {
            "art4|" + ImdbRatings.cacheKey(item)
        }
    }

    /** Legacy cache value ("backdrop\nposter", or "!day"
     *  miss) -> art, null for miss/blank. */
    fun legacyArt(
        legacy: Map<String, String>,
        item: StreamItem,
    ): BackdropArt.Art? {
        val raw = legacy[legacyCacheKey(item)]
        if (raw.isNullOrBlank() || raw.startsWith("!")) {
            return null
        }
        val parts = raw.split("\n", limit = 2)
        val art = BackdropArt.Art(
            parts.getOrElse(0) { "" },
            parts.getOrElse(1) { "" },
        )
        return art.takeIf {
            it.backdrop.isNotBlank() || it.poster.isNotBlank()
        }
    }

    /**
     * True when resolving can add something (audit1 #30):
     * no record, an old record version, a definitive miss
     * past its retry date, a found record past its TTL, or
     * a fingerprint mismatch (identity inputs changed).
     * The old record keeps painting meanwhile — expiry is
     * a background refresh, never a blank/flash.
     *
     * REGRESSION FIX (v1.2.309, Mohammed GT 6 verdict on
     * v1.2.307/308: Series + Home scrolling unbearable):
     * v1.2.307 introduced the fingerprint, so every record
     * written before it has fingerprint="" and mismatched
     * — the drain queued up to SESSION_CAP (6,000) full
     * metadata re-resolves per session, firing in every
     * pause between slow swipes and landing publish/DB/
     * rating writes mid-fling. A blank fingerprint is
     * ADOPTED, never re-resolved: it stamps on the next
     * natural resolve/adopt for that identity, and TTL
     * still refreshes genuinely stale records (capped
     * per drain in the resolver, so a mass expiry can
     * never queue thousands again).
     */
    fun needsResolve(
        record: Record?,
        nowMs: Long,
        fingerprint: String = "",
    ): Boolean {
        if (record == null) return true
        if (record.version < VERSION) return true
        if (fingerprint.isNotEmpty() &&
            record.fingerprint.isNotEmpty() &&
            record.fingerprint != fingerprint
        ) {
            return true
        }
        val age = nowMs - record.resolvedAt
        return when (record.source) {
            SOURCE_PROVIDER_MISS -> age >= MISS_RETRY_MS
            SOURCE_CANONICAL -> age >= FOUND_TTL_MS
            else -> age >= SEARCH_TTL_MS
        }
    }

    /**
     * Adopt/publish race guard (audit1 #31): may [incoming]
     * replace [current]? A fresh found record is never
     * overwritten by a miss or by an older outcome that
     * resolved before it landed; anything else (no current,
     * current stale/miss, incoming at least as new) may.
     */
    fun shouldReplace(
        current: Record?,
        incoming: Record,
        nowMs: Long,
    ): Boolean {
        if (current == null) return true
        if (current.identityKey != incoming.identityKey) {
            return true
        }
        val currentFound =
            current.source != SOURCE_PROVIDER_MISS &&
                (current.posterPath.isNotBlank() ||
                    current.backdropPath.isNotBlank())
        if (!currentFound) return true
        if (needsResolve(current, nowMs)) return true
        if (incoming.source == SOURCE_PROVIDER_MISS) return false
        return incoming.resolvedAt >= current.resolvedAt
    }

    /**
     * Retention eviction (audit1 #35): keys to drop so at
     * most [cap] records remain — oldest provider-miss
     * first, then oldest search/cache, canonical last.
     * Pure; callers apply to snapshot and DB.
     */
    fun evictionKeys(
        records: Collection<Record>,
        cap: Int = MAX_RECORDS,
    ): List<String> {
        if (records.size <= cap) return emptyList()
        fun rank(source: String): Int = when (source) {
            SOURCE_PROVIDER_MISS -> 0
            SOURCE_CANONICAL -> 2
            else -> 1
        }
        return records
            .sortedWith(
                compareBy<Record> { rank(it.source) }
                    .thenBy { it.resolvedAt },
            )
            .take(records.size - cap)
            .map { it.identityKey }
    }

    /** True when [identityKey] is a provider record of a
     *  profile other than [profileId] (audit1 #35: the
     *  snapshot holds the active profile + shared cid
     *  records only). */
    fun isOtherProfileKey(
        identityKey: String,
        profileId: String,
    ): Boolean = identityKey.startsWith("provider|") &&
        !identityKey.startsWith("provider|$profileId|")

    data class Plan(
        val items: List<StreamItem>,
        val priorityKeys: Set<String>,
        val totalDistinct: Int,
        val priorityDistinct: Int,
    )

    /**
     * Pure queue plan: priority titles first (Featured/Home/
     * Continue/My List, in the order given), then catalog order
     * (movies then series as published), deduped by identity so
     * quality/Arabic copies share one resolve, LIVE excluded,
     * capped per session. Totals count every distinct identity
     * so coverage % is honest even past the cap.
     */
    fun plan(
        priority: List<StreamItem>,
        vod: List<StreamItem>,
        series: List<StreamItem>,
        profileId: String,
        cap: Int = SESSION_CAP,
    ): Plan {
        val seen = HashSet<String>()
        val priorityKeys = LinkedHashSet<String>()
        val items = ArrayList<StreamItem>()
        fun offer(item: StreamItem, isPriority: Boolean) {
            if (item.type == ContentType.LIVE) return
            val key = identityKey(item, profileId)
            if (isPriority) priorityKeys += key
            if (!seen.add(key)) return
            if (items.size < cap) items += item
        }
        priority.forEach { offer(it, isPriority = true) }
        vod.forEach { offer(it, isPriority = false) }
        series.forEach { offer(it, isPriority = false) }
        return Plan(
            items = items,
            priorityKeys = priorityKeys,
            totalDistinct = seen.size,
            priorityDistinct = priorityKeys.size,
        )
    }

    /**
     * Per-section drain selection (v1.2.316): the flat
     * missing cap was consumed in plan order (priority,
     * then ALL movies, then series), so with >240 missing
     * movies Series starved drain after drain. Missing
     * budget now splits priority 1/2, movies 1/4, series
     * the rest; unused section budget then flows to any
     * skipped title in plan order, so the total cap is
     * unchanged. Refresh stays one global cap. Kind:
     * 0 = no work, 1 = missing record, 2 = refresh.
     * Section: 0 priority, 1 movie, 2 series/other.
     * Original order is preserved.
     */
    fun <T> drainSelection(
        entries: List<T>,
        sectionOf: (T) -> Int,
        kindOf: (T) -> Int,
        missingCap: Int = MISSING_CAP_PER_DRAIN,
        refreshCap: Int = REFRESH_CAP_PER_DRAIN,
    ): List<T> {
        val sectionBudget = intArrayOf(
            missingCap / 2,
            missingCap / 4,
            missingCap - missingCap / 2 - missingCap / 4,
        )
        var refreshBudget = refreshCap
        var missingTotal = 0
        val taken = BooleanArray(entries.size)
        entries.forEachIndexed { i, entry ->
            when (kindOf(entry)) {
                1 -> {
                    val section = sectionOf(entry).coerceIn(0, 2)
                    if (sectionBudget[section] > 0) {
                        sectionBudget[section]--
                        missingTotal++
                        taken[i] = true
                    }
                }
                2 -> if (refreshBudget > 0) {
                    refreshBudget--
                    taken[i] = true
                }
            }
        }
        // Flow unused section budget to skipped missing
        // titles in plan order (total cap still binds).
        entries.forEachIndexed { i, entry ->
            if (!taken[i] && kindOf(entry) == 1 &&
                missingTotal < missingCap
            ) {
                missingTotal++
                taken[i] = true
            }
        }
        return entries.filterIndexed { i, _ -> taken[i] }
    }

    data class Coverage(
        val resolved: Int,
        val total: Int,
        val priorityResolved: Int,
        val priorityTotal: Int,
    ) {
        val percent: Int
            get() = if (total <= 0) 100 else resolved * 100 / total
        val priorityPercent: Int
            get() = if (priorityTotal <= 0) {
                100
            } else {
                priorityResolved * 100 / priorityTotal
            }

        fun logLine(): String =
            "art-record coverage catalog=$resolved/$total " +
                "($percent%) priority=$priorityResolved/" +
                "$priorityTotal ($priorityPercent%)"
    }

    /**
     * Batch 2/6: the one URL a slot paints for [item], from
     * its record alone. No candidate list reaches the UI.
     *  - record landed: its poster/backdrop at the slot's
     *    official size (the other kind only when the slot's
     *    kind is absent); blank paths = definitive monogram,
     *    provider art never resurrects behind a record.
     *  - no record, trusted provider art exists: it paints
     *    INSTANTLY, frozen for the entry by the UI, while
     *    the record resolves behind it for the next entry
     *    (pending must never blank known art for seconds —
     *    Mohammed's Saudi-league detail screenshot). Only
     *    identity-suspect provider art is withheld:
     *    quarantine (providerTrusted=false) or a canonical
     *    type mismatch (tmdb:movie id on a series — Harry
     *    Potter franchise grouping).
     *  - no record, no usable provider art: pending
     *    monogram + resolve request; detail resolves
     *    urgently, skipping the background settle gate.
     *  - Featured exception (Mohammed v1.2.416 screenshots:
     *    Featured pics started wrong/low, then switched to
     *    the proper art): the hero NEVER freezes provider
     *    art while no record exists. Before this, Home
     *    composed before the snapshot preload landed (or
     *    before a never-resolved title's record existed),
     *    provider backdrop/poster painted instantly frozen
     *    non-pending, the startup gate accepted ANY loaded
     *    art, the palette sampled the provider picture —
     *    then the proper record art swapped in on the next
     *    entry/republish. Featured now stays pending +
     *    urgent-resolves (3 pager pages, deduped, metadata
     *    budget-capped — not a herd) until the record
     *    lands; trusted provider art rides along as a
     *    bounded-wait fallback only. Every other slot keeps
     *    the instant-provider rule above.
     * Batch 4/6: [providerTrusted] false (detail quarantine:
     * provider grouped franchise films as episodes) never
     * paints provider art, including a provider-miss record
     * recorded before the quarantine was known; canonical/
     * search/cache records still paint. [UiArtDecision]
     * .wideArt tells the detail hero banner vs small poster.
     */
    fun decide(
        item: StreamItem,
        profileId: String,
        record: Record?,
        loaded: Boolean,
        slot: ArtSlot,
        providerTrusted: Boolean = true,
    ): UiArtDecision {
        val key = identityKey(item, profileId)
        if (record != null) {
            if (!providerTrusted &&
                record.source == SOURCE_PROVIDER_MISS
            ) {
                return UiArtDecision(
                    identityKey = key,
                    slot = slot,
                    version = record.version,
                    fromRecord = true,
                    // Definitive blank record: final art.
                    properArt = true,
                )
            }
            val posterFirst = !slot.wide
            val usePoster = if (posterFirst) {
                record.posterPath.isNotBlank()
            } else {
                record.backdropPath.isBlank() &&
                    record.posterPath.isNotBlank()
            }
            val path = if (usePoster) {
                record.posterPath
            } else {
                record.backdropPath
            }
            return UiArtDecision(
                identityKey = key,
                slot = slot,
                url = urlFor(
                    path,
                    if (usePoster) slot.posterSize
                    else slot.backdropSize,
                ),
                version = record.version,
                wideArt = path.isNotBlank() && !usePoster,
                fromRecord = true,
                // Landed record (incl. definitive
                // provider-miss): the proper final art.
                properArt = true,
            )
        }
        val cid = normalizedCanonicalId(item.canonicalId)
        val identityKnown = CanonicalId.isValid(cid)
        val suspect = !providerTrusted ||
            CanonicalId.typeMismatch(cid, item.type)
        // Wide slot with only provider poster art: the poster
        // path must stay on the poster size ladder (w185/w780),
        // never a backdrop-only size (w300/w1280) that 404s.
        // Junk/null provider URLs normalize to blank and
        // must not block the other kind painting instantly.
        val posterPath = pathOf(item.icon)
        val backdropPath = pathOf(item.backdrop, poster = false)
        val usedBackdrop = backdropPath.isNotBlank() &&
            (slot.wide || posterPath.isBlank())
        val path = when {
            suspect -> ""
            usedBackdrop -> backdropPath
            posterPath.isNotBlank() -> posterPath
            else -> backdropPath
        }
        val providerUrl = urlFor(
            path,
            if (usedBackdrop) slot.backdropSize
            else slot.posterSize,
        )
        if (providerUrl.isNotBlank() &&
            slot == ArtSlot.BACKDROP_FEATURED
        ) {
            // Featured proper-from-beginning: hold the
            // provider picture back as bounded fallback,
            // pending until the record lands. While the
            // snapshot preload is still running (!loaded)
            // no resolve is requested — the persisted
            // record is about to publish; once loaded with
            // still no record, resolve urgently (the hero
            // is what Mohammed is looking at). Suspect art
            // never reaches here (path blank above).
            return UiArtDecision(
                identityKey = key,
                slot = slot,
                pending = true,
                requestResolve = loaded,
                urgentResolve = true,
                wideArt = usedBackdrop,
                fallbackUrl = providerUrl,
                fallbackWideArt = usedBackdrop,
            )
        }
        if (providerUrl.isNotBlank()) {
            // Known art paints now; the record still resolves
            // (identity known) so the NEXT entry paints the
            // canonical record. Frozen non-pending, so the
            // landing record cannot swap this entry's poster.
            return UiArtDecision(
                identityKey = key,
                slot = slot,
                url = providerUrl,
                // Provider art paints: warming resolve goes
                // through the gated background queue, never
                // a per-card priority herd competing with
                // the posters themselves (v1.2.282 herd).
                // Detail is one title: urgent resolve behind
                // provider art is intended, not a herd.
                requestResolve = loaded && identityKnown &&
                    slot == ArtSlot.POSTER_DETAIL,
                urgentResolve = slot == ArtSlot.POSTER_DETAIL,
                wideArt = usedBackdrop,
            )
        }
        return UiArtDecision(
            identityKey = key,
            slot = slot,
            pending = true,
            // Blank provider art also resolves (search can
            // find art the provider never stamped); suspect
            // art resolves for the clean canonical record.
            requestResolve = loaded,
            urgentResolve = slot == ArtSlot.POSTER_DETAIL ||
                slot == ArtSlot.BACKDROP_FEATURED,
            // Reserve the detail wide banner only when no
            // trusted provider poster keeps the portrait
            // layout (old fetch-pending prediction).
            // Featured pending reserves its wide shape.
            wideArt = slot == ArtSlot.BACKDROP_FEATURED ||
                (slot == ArtSlot.POSTER_DETAIL &&
                    (item.icon.isBlank() || suspect)),
        )
    }

    /**
     * Batch 4/6 episode still: exactly one URL, decided here.
     * The episode's own still (provider still, or the meta
     * still EpisodeTitles.enrich filled) wins at official
     * still size w300; a provider placeholder equal to the
     * series cover is not a still when provider art is
     * untrusted. Missing/dead still (E1 with no still in any
     * source) falls back to the SERIES RECORD backdrop
     * (w300), then its poster (w185 ladder) — never an
     * 8-source UI/data chain, never the plain placeholder
     * while record art exists. No record + trusted provider
     * backdrop/poster paints instantly, frozen for the
     * entry, record resolving behind it; only suspect or
     * blank provider art is pending monogram + resolve.
     */
    fun decideEpisodeStill(
        series: StreamItem,
        episodeIcon: String,
        season: Int,
        episodeNum: Int,
        profileId: String,
        record: Record?,
        loaded: Boolean,
        providerTrusted: Boolean = true,
    ): UiArtDecision {
        val key = identityKey(series, profileId)
        val suffix = "|s${season}e$episodeNum"
        val trusted = providerTrusted &&
            !CanonicalId.typeMismatch(
                normalizedCanonicalId(series.canonicalId),
                series.type,
            )
        // Audit1 #33: a credentialed/private still URL is
        // never painted (Coil would persist it in its cache
        // key); the series record fallback below takes over.
        val own = ArtUrlSafety.safeArtUrl(
            CatalogQuery.normalizeArtUrl(
                episodeIcon, poster = false,
            ),
        )
        val providerUrls = setOf(
            CatalogQuery.normalizeArtUrl(
                series.backdrop, poster = false,
            ),
            CatalogQuery.normalizeArtUrl(series.icon),
        ).filter { it.isNotBlank() }.toSet()
        if (own.isNotBlank() &&
            (trusted || own !in providerUrls)
        ) {
            val path = pathOf(own, poster = false)
            val decision = UiArtDecision(
                identityKey = key,
                slot = ArtSlot.EPISODE_STILL,
                url = urlFor(path, ArtSlot.EPISODE_STILL.backdropSize),
                version = record?.version ?: 0,
                wideArt = true,
                keySuffix = suffix,
            )
            // Own still is its own picture: no series-art
            // placeholder may paint under it first.
            return decision.copy(
                placeholderKeyOverride = decision.cacheKey,
            )
        }
        if (record != null) {
            if (!trusted &&
                record.source == SOURCE_PROVIDER_MISS
            ) {
                return UiArtDecision(
                    identityKey = key,
                    slot = ArtSlot.EPISODE_STILL,
                    version = record.version,
                    fromRecord = true,
                    keySuffix = suffix,
                )
            }
            val usePoster = record.backdropPath.isBlank() &&
                record.posterPath.isNotBlank()
            val path = if (usePoster) {
                record.posterPath
            } else {
                record.backdropPath
            }
            return UiArtDecision(
                identityKey = key,
                slot = ArtSlot.EPISODE_STILL,
                url = urlFor(
                    path,
                    if (usePoster) {
                        ArtSlot.EPISODE_STILL.posterSize
                    } else {
                        ArtSlot.EPISODE_STILL.backdropSize
                    },
                ),
                version = record.version,
                wideArt = path.isNotBlank() && !usePoster,
                fromRecord = true,
                keySuffix = suffix,
                // Same series picture, smaller slot, paints
                // instantly under the still-size backdrop.
                placeholderKeyOverride = if (usePoster) {
                    "$key|poster-thumb|v${record.version}"
                } else {
                    "$key|backdrop-thumb|v${record.version}"
                },
            )
        }
        val identityKnown = CanonicalId.isValid(
            normalizedCanonicalId(series.canonicalId),
        )
        val backdropPath = pathOf(
            series.backdrop, poster = false,
        )
        val posterPath = pathOf(series.icon)
        val usedBackdrop = backdropPath.isNotBlank()
        val path = when {
            !trusted -> ""
            usedBackdrop -> backdropPath
            else -> posterPath
        }
        val providerUrl = urlFor(
            path,
            if (usedBackdrop) {
                ArtSlot.EPISODE_STILL.backdropSize
            } else {
                ArtSlot.EPISODE_STILL.posterSize
            },
        )
        if (providerUrl.isNotBlank()) {
            // Trusted series art paints now, frozen for the
            // entry; the record resolves for the next entry.
            return UiArtDecision(
                identityKey = key,
                slot = ArtSlot.EPISODE_STILL,
                url = providerUrl,
                requestResolve = false,
                wideArt = usedBackdrop,
                keySuffix = suffix,
            )
        }
        return UiArtDecision(
            identityKey = key,
            slot = ArtSlot.EPISODE_STILL,
            pending = true,
            requestResolve = loaded,
            keySuffix = suffix,
        )
    }

    fun coverage(
        existingKeys: Set<String>,
        plan: Plan,
    ): Coverage = Coverage(
        resolved = existingKeys.size.coerceAtMost(plan.totalDistinct),
        total = plan.totalDistinct,
        priorityResolved = plan.priorityKeys.count {
            it in existingKeys
        },
        priorityTotal = plan.priorityDistinct,
    )
}

@Entity(tableName = "art_records")
data class ArtRecordEntity(
    @PrimaryKey val identityKey: String,
    val posterPath: String,
    val backdropPath: String,
    val source: String,
    val confidence: Int,
    val resolvedAt: Long,
    val version: Int,
) {
    fun toRecord(): ArtRecords.Record = ArtRecords.Record(
        identityKey, posterPath, backdropPath,
        source.substringBefore(FP_SEP), confidence,
        resolvedAt, version,
        fingerprint = source.substringAfter(FP_SEP, ""),
    )

    companion object {
        // Audit1 #30: the fingerprint rides in the source
        // column ("canonical|fp=<hex>") instead of a schema
        // bump — a DB version bump here destructively wipes
        // ~60k records and canonical posters would revert
        // to provider art for days. Source values are
        // internal constants with no other writer; every
        // reader goes through toRecord()/of(). Pre-existing
        // rows have no separator and read fingerprint="",
        // which needsResolve refreshes lazily.
        private const val FP_SEP = "|fp="

        fun of(record: ArtRecords.Record): ArtRecordEntity =
            ArtRecordEntity(
                record.identityKey, record.posterPath,
                record.backdropPath,
                if (record.fingerprint.isEmpty()) {
                    record.source
                } else {
                    record.source + FP_SEP + record.fingerprint
                },
                record.confidence, record.resolvedAt, record.version,
            )
    }
}

@Dao
interface ArtRecordDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(records: List<ArtRecordEntity>)

    @Query(
        "SELECT * FROM art_records WHERE identityKey IN (:keys)",
    )
    suspend fun byKeys(keys: List<String>): List<ArtRecordEntity>

    @Query("SELECT identityKey FROM art_records")
    suspend fun allKeys(): List<String>

    @Query("SELECT COUNT(*) FROM art_records")
    suspend fun count(): Int

    @Query("SELECT * FROM art_records")
    suspend fun all(): List<ArtRecordEntity>

    @Query(
        "DELETE FROM art_records WHERE identityKey = :key",
    )
    suspend fun delete(key: String)

    @Query(
        "DELETE FROM art_records WHERE identityKey IN (:keys)",
    )
    suspend fun deleteKeys(keys: List<String>)

    // Profile eviction (audit1 #35): substr prefix match,
    // not LIKE, so a profile id containing %/_ cannot
    // widen the delete.
    @Query(
        "DELETE FROM art_records WHERE " +
            "substr(identityKey, 1, length(:prefix)) = :prefix",
    )
    suspend fun deleteByPrefix(prefix: String)
}

@Database(
    entities = [ArtRecordEntity::class],
    version = 1,
    exportSchema = true,
)
abstract class ArtRecordDatabase : RoomDatabase() {
    abstract fun artRecordDao(): ArtRecordDao
}

/**
 * Per-identity rows in their own database file, sized for the
 * whole catalog (~60k small rows), never one capped map.
 * Separate from the catalog mirror DB so this batch cannot
 * disturb catalog persistence; destructive fallback is safe
 * because records re-resolve from the catalog.
 */
class ArtRecordStore(context: Context) {
    private val db: ArtRecordDatabase by lazy {
        Room.databaseBuilder<ArtRecordDatabase>(
            context = context.applicationContext,
            name = context.applicationContext
                .getDatabasePath("streamora_art.db").absolutePath,
        )
            .setDriver(AndroidSQLiteDriver())
            .setQueryCoroutineContext(Dispatchers.IO)
            .fallbackToDestructiveMigration(dropAllTables = true)
            .build()
    }
    private val dao get() = db.artRecordDao()

    suspend fun upsert(records: List<ArtRecords.Record>) {
        if (records.isEmpty()) return
        dao.upsert(records.map { ArtRecordEntity.of(it) })
    }

    /** Existing records for [keys], chunked under SQLite's
     *  bound-variable limit. */
    suspend fun existing(
        keys: Collection<String>,
    ): Map<String, ArtRecords.Record> {
        val out = HashMap<String, ArtRecords.Record>()
        for (chunk in keys.chunked(400)) {
            dao.byKeys(chunk).forEach {
                out[it.identityKey] = it.toRecord()
            }
        }
        return out
    }

    suspend fun allKeys(): Set<String> = dao.allKeys().toHashSet()

    suspend fun count(): Int = dao.count()

    suspend fun all(): List<ArtRecords.Record> =
        dao.all().map { it.toRecord() }

    suspend fun delete(key: String) = dao.delete(key)

    suspend fun deleteKeys(keys: Collection<String>) {
        for (chunk in keys.chunked(400)) dao.deleteKeys(chunk)
    }

    suspend fun deleteProfile(profileId: String) {
        if (profileId.isBlank()) return
        dao.deleteByPrefix("provider|$profileId|")
    }
}

/**
 * In-memory snapshot the UI paints from (batch 2/6). Records
 * are small and catalog-sized (~60k rows worst case); loading
 * them once at startup means Home's first frame already knows
 * each title's one URL instead of swapping when a DB read
 * lands. Reads subscribe per shard (ShardedSnapshotMap), so one
 * record landing recomposes only its shard's cards —
 * never the old global cache-size invalidation.
 */
object ArtRecordSnapshot {
    val records =
        ShardedSnapshotMap<ArtRecords.Record>()
    var loaded by mutableStateOf(false)
        private set
    var profileId by mutableStateOf("")
        private set

    /**
     * Active-profile switch (audit1 #35): provider records
     * of other profiles leave the in-memory snapshot (they
     * stay in the DB for a switch back; cid records are
     * shared identity and stay). Keeps snapshot memory at
     * one catalog, not every profile ever opened.
     */
    fun setProfile(id: String) {
        if (profileId == id) return
        profileId = id
        retainActiveProfile()
    }

    /** Evict other profiles' provider records for the
     *  current [profileId] (also re-run after preload,
     *  which may land after a switch). */
    fun retainActiveProfile() {
        val id = profileId
        if (id.isBlank()) return
        val stale = records.keys.filter {
            ArtRecords.isOtherProfileKey(it, id)
        }
        if (stale.isNotEmpty()) {
            records.removeAllBatched(stale)
        }
    }

    /** Drop one profile's provider records from memory
     *  (profile deleted; DB side is deleteProfile). */
    fun evictProfile(id: String) {
        if (id.isBlank()) return
        val prefix = "provider|$id|"
        val stale = records.keys.filter {
            it.startsWith(prefix)
        }
        if (stale.isNotEmpty()) {
            records.removeAllBatched(stale)
        }
    }

    fun publish(list: Collection<ArtRecords.Record>) {
        if (list.size <= 1) {
            list.forEach { records[it.identityKey] = it }
            return
        }
        // Home-perf batch 3: startup preload publishes up to
        // ~60k records. One mutable snapshot = one invalidation
        // wave for Home's first frame instead of a snapshot
        // write (and reader notification) per record.
        records.putAllBatched(list.associateBy { it.identityKey })
        trimToCap()
    }

    /** Retention cap (audit1 #35), checked only when a
     *  publish crossed it — never per card. */
    private fun trimToCap() {
        if (records.size <= ArtRecords.MAX_RECORDS) return
        val evict = ArtRecords.evictionKeys(
            records.values.toList(),
        )
        if (evict.isEmpty()) return
        records.removeAllBatched(evict)
    }

    fun markLoaded() {
        loaded = true
    }

    fun decision(
        item: StreamItem,
        slot: ArtSlot,
        providerTrusted: Boolean = true,
    ): UiArtDecision = ArtRecords.decide(
        item = item,
        profileId = profileId,
        record = records[
            ArtRecords.identityKey(item, profileId)
        ],
        loaded = loaded,
        slot = slot,
        providerTrusted = providerTrusted,
    )

    fun episodeDecision(
        series: StreamItem,
        episodeIcon: String,
        season: Int,
        episodeNum: Int,
        providerTrusted: Boolean = true,
    ): UiArtDecision = ArtRecords.decideEpisodeStill(
        series = series,
        episodeIcon = episodeIcon,
        season = season,
        episodeNum = episodeNum,
        profileId = profileId,
        record = records[
            ArtRecords.identityKey(series, profileId)
        ],
        loaded = loaded,
        providerTrusted = providerTrusted,
    )
}

/**
 * Resolver queue: fills ArtRecords by priority. Batch 5/6:
 * each resolve is the unified IdentityMetadata fetch (one
 * fetch per identity also fills rating/description/cast/
 * episode sinks; the rating queue joins the same in-flight
 * fetch). Posters/scroll/playback win outright via
 * BackgroundWorkGate, the metered Data-saver gate is shared
 * with RatingPrefetch, concurrency 4.
 */
object ArtRecordResolver {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val gate = Semaphore(4)
    private var worker: Job? = null
    private var store: ArtRecordStore? = null

    @Volatile
    var lastCoverage: ArtRecords.Coverage? = null
        private set

    // Audit2 #41: bounded, insertion-ordered sets. Suspect
    // was an unbounded session set; requested could grow
    // with every distinct card ever composed.
    private val requested =
        java.util.Collections.synchronizedSet(
            LinkedHashSet<String>(),
        )
    private val suspect =
        java.util.Collections.synchronizedSet(
            LinkedHashSet<String>(),
        )
    private const val MAX_REQUESTED = 4_000
    private const val MAX_SUSPECT = 2_000

    /** Serializes check-then-publish so a miss outcome can
     *  never overwrite a found record that landed while it
     *  was resolving (audit1 #31). Held only for the
     *  snapshot check + upsert + publish, never a fetch. */
    private val publishMutex = Mutex()

    private fun trimSet(
        set: MutableSet<String>,
        cap: Int,
    ) {
        synchronized(set) {
            val it = set.iterator()
            while (set.size > cap && it.hasNext()) {
                it.next()
                it.remove()
            }
        }
    }

    /**
     * Guarded write (audit1 #31): under [publishMutex],
     * drop records that would overwrite a fresher found
     * record, upsert the rest, then publish — but only
     * while [profileId] is still the active profile, so a
     * late outcome from the previous profile cannot
     * repopulate its records into the new snapshot
     * (audit2 #37/#41). DB write happens either way.
     */
    private suspend fun publishGuarded(
        artStore: ArtRecordStore,
        profileId: String,
        records: List<ArtRecords.Record>,
    ) {
        if (records.isEmpty()) return
        publishMutex.withLock {
            val now = System.currentTimeMillis()
            val accepted = records.filter { incoming ->
                ArtRecords.shouldReplace(
                    ArtRecordSnapshot.records[
                        incoming.identityKey
                    ],
                    incoming,
                    now,
                )
            }
            if (accepted.isEmpty()) return@withLock
            runCatching { artStore.upsert(accepted) }
            if (ArtRecordSnapshot.profileId == profileId) {
                ArtRecordSnapshot.publish(accepted)
            }
        }
    }
    @Volatile
    private var preloaded = false
    @Volatile
    private var appContext: Context? = null

    // Audit2 #41: one store instance process-wide; the
    // unsynchronized lazy init could build duplicate Room
    // instances racing each other.
    @Synchronized
    private fun storeFor(context: Context): ArtRecordStore {
        appContext = context.applicationContext
        return store ?: ArtRecordStore(context).also {
            store = it
        }
    }

    /** Profile deleted (audit1 #35): drop its provider
     *  records from snapshot and DB. cid records are
     *  shared identity and survive for other profiles. */
    fun evictProfile(context: Context, profileId: String) {
        ArtRecordSnapshot.evictProfile(profileId)
        val artStore = storeFor(context)
        scope.launch {
            runCatching { artStore.deleteProfile(profileId) }
        }
    }

    /** Startup: publish every persisted record to the UI
     *  snapshot before Home paints (local read only). */
    fun preload(context: Context) {
        if (preloaded) return
        preloaded = true
        val artStore = storeFor(context)
        scope.launch {
            runCatching {
                // Audit1 #35: if the active profile is
                // already known, other profiles' provider
                // records never enter memory. When it is
                // not known yet, setProfile evicts them as
                // soon as the ViewModel publishes it.
                val active = ArtRecordSnapshot.profileId
                val all = artStore.all()
                ArtRecordSnapshot.publish(
                    if (active.isBlank()) {
                        all
                    } else {
                        all.filter {
                            !ArtRecords.isOtherProfileKey(
                                it.identityKey, active,
                            )
                        }
                    },
                )
                ArtRecordSnapshot.retainActiveProfile()
            }.onFailure {
                AppLog.w("ArtRecord") {
                    "snapshot preload failed: " +
                        (it.message ?: it.javaClass.simpleName)
                }
            }
            // Loaded either way: a failed read must not leave
            // Home on monograms; provider/pending rules in
            // decide() take over and records re-resolve.
            ArtRecordSnapshot.markLoaded()
        }
    }

    /**
     * Visible-card record request (Home/Featured pending
     * identity art): same resolver chain, deduped per
     * identity. A visible placeholder is what Mohammed is
     * looking at, so it never waits out the 2.5s background
     * settle gate (that gate was the couple-seconds
     * placeholder before art appeared): non-urgent requests
     * only yield while actually scrolling, [urgent] (detail
     * hero) does not wait at all. Both fetch at priority
     * inside the global metadata budget (3 total), so no
     * herd; catalog drain stays background-gated.
     */
    fun request(item: StreamItem, urgent: Boolean = false) {
        val context = appContext ?: return
        val profileId = ArtRecordSnapshot.profileId
        val key = ArtRecords.identityKey(item, profileId)
        // A landed record still paints; only a stale one
        // (TTL/fingerprint, audit1 #30) re-resolves behind
        // it, and only on an explicit visible request.
        val current = ArtRecordSnapshot.records[key]
        // Age/version/miss only here: fingerprint hashing
        // per visible card is scroll-path work, and the
        // background drain already rechecks fingerprints
        // for the whole plan.
        if (current != null &&
            !ArtRecords.needsResolve(
                current,
                System.currentTimeMillis(),
            )
        ) {
            return
        }
        if (requested.size >= MAX_REQUESTED) return
        if (!requested.add(key)) return
        val artStore = storeFor(context)
        scope.launch {
            try {
                if (!urgent) {
                    // Stillness, not just finger-lift: a
                    // momentary pause mid slow-scroll used
                    // to release every queued visible
                    // resolve into the next drag. Require
                    // ~350ms not scrolling; detail urgent
                    // path unchanged.
                    while (true) {
                        BackgroundWorkGate.awaitNotScrolling()
                        kotlinx.coroutines.delay(350)
                        // Poster-quiet too (v1.2.308): a herd
                        // of visible resolves released into
                        // the next drag's poster decode.
                        if (!BackgroundWorkGate.isScrolling() &&
                            !PosterLoads.shouldYieldNow()
                        ) break
                    }
                }
                // Visible/pending + detail never queue behind
                // the catalog drain's gate permits (drain
                // holds them while blocked on the background
                // budget). IdentityMetadata budget still caps
                // total concurrency; priority only here.
                val record = resolveOne(item, profileId, urgent = true)
                if (record != null) {
                    publishGuarded(
                        artStore, profileId, listOf(record),
                    )
                }
            } catch (e: Exception) {
                AppLog.w("ArtRecord") {
                    "visible resolve failed: " +
                        (e.message ?: e.javaClass.simpleName)
                }
            } finally {
                requested.remove(key)
            }
        }
    }

    /**
     * Painted URL errored: monogram stays in-view (UI), the
     * record is marked suspect, dropped from snapshot+store,
     * and one re-resolve is queued for the next entry. Once
     * per identity per session, so a permanently dead URL
     * cannot loop network resolves on every entry.
     */
    fun markSuspect(item: StreamItem) {
        val context = appContext ?: return
        val profileId = ArtRecordSnapshot.profileId
        val key = ArtRecords.identityKey(item, profileId)
        if (!suspect.add(key)) return
        trimSet(suspect, MAX_SUSPECT)
        ArtRecordSnapshot.records.remove(key)
        val artStore = storeFor(context)
        scope.launch {
            runCatching { artStore.delete(key) }
            requested.remove(key)
            request(item)
        }
    }

    /**
     * Batch 6/6 queue collapse (the safe half): the rating
     * queue and visible-badge resolves already run the one
     * unified IdentityMetadata fetch — adopt its art outcome
     * into the record here instead of leaving the art queue
     * to re-walk the same identity later (session-cache hit,
     * but a full queue slot + chunk wait). Browse-ahead
     * rating front-jumps now also land art records ahead of
     * scroll, which the browse-ahead art tier needs for a
     * URL to warm. The queues themselves stay separate:
     * rating front-jumps the browsed grid and caps at 6k,
     * art drains catalog order and cancels on republish —
     * merging those policies would change both behaviours.
     * Guarded by needsResolve so a landed found record is
     * never overwritten by a later shallower outcome.
     */
    fun adoptFetched(
        item: StreamItem,
        result: BackdropArt.FetchResult,
        profileId: String = ArtRecordSnapshot.profileId,
    ) {
        val context = appContext ?: return
        if (item.type == ContentType.LIVE) return
        // Audit2 #37: an outcome fetched under a previous
        // profile must not be recorded under the new one
        // (provider keys would name the wrong catalog).
        if (profileId != ArtRecordSnapshot.profileId) return
        val key = ArtRecords.identityKey(item, profileId)
        val now = System.currentTimeMillis()
        val current = ArtRecordSnapshot.records[key]
        if (!ArtRecords.needsResolve(
                current, now,
                // SHA only when a stored fingerprint exists
                // to compare (v1.2.309 scroll-path saving).
                if (current != null &&
                    current.fingerprint.isNotEmpty()
                ) {
                    ArtRecords.fingerprintFor(item)
                } else {
                    ""
                },
            )
        ) return
        val record = ArtRecords.recordFor(
            item, profileId, result, now,
        ) ?: return
        val artStore = storeFor(context)
        scope.launch {
            // Rechecked under the publish mutex: a found
            // record landing between the check above and
            // this write wins over this outcome (#31).
            publishGuarded(artStore, profileId, listOf(record))
        }
    }

    fun enqueue(
        context: Context,
        profileId: String,
        plan: ArtRecords.Plan,
        legacyArt: Map<String, String> = emptyMap(),
        onLegacySeeded: (() -> Unit)? = null,
    ) {
        ArtRecordSnapshot.setProfile(profileId)
        val artStore = storeFor(context)
        // A new catalog publish supersedes the old queue; records
        // already written stay, the new plan re-checks existing.
        synchronized(this) {
            worker?.cancel()
            worker = scope.launch {
                runCatching {
                    drain(
                        artStore, profileId, plan,
                        legacyArt, onLegacySeeded,
                    )
                }.onFailure {
                    AppLog.w("ArtRecord") {
                        "resolver stopped: " +
                            (it.message ?: it.javaClass.simpleName)
                    }
                }
            }
        }
    }

    private suspend fun drain(
        artStore: ArtRecordStore,
        profileId: String,
        plan: ArtRecords.Plan,
        legacyArt: Map<String, String> = emptyMap(),
        onLegacySeeded: (() -> Unit)? = null,
    ) {
        val keys = plan.items.map {
            ArtRecords.identityKey(it, profileId)
        }
        val existing = artStore.existing(keys).toMutableMap()
        if (ArtRecordSnapshot.profileId == profileId) {
            ArtRecordSnapshot.publish(existing.values)
        }
        logCoverage(artStore, plan)
        val now = System.currentTimeMillis()
        // One-time legacy migration (batch 5/6): seed records
        // from the retired BackdropArt 600-entry persisted map
        // before any network resolve, then let the caller
        // clear the map. A legacy hit replaces only a missing
        // or provider-miss record; a found record already
        // carries the same or better art.
        var legacySeeded = 0
        if (legacyArt.isNotEmpty()) {
            val seeds = ArrayList<ArtRecords.Record>()
            for (item in plan.items) {
                val key = ArtRecords.identityKey(item, profileId)
                val current = existing[key]
                if (current != null &&
                    current.source !=
                    ArtRecords.SOURCE_PROVIDER_MISS
                ) {
                    continue
                }
                val art = ArtRecords.legacyArt(legacyArt, item)
                    ?: continue
                val seed = ArtRecords.cacheRecord(
                    item, profileId, art, now,
                ) ?: continue
                seeds += seed
                existing[key] = seed
            }
            if (seeds.isNotEmpty()) {
                publishGuarded(artStore, profileId, seeds)
                legacySeeded = seeds.size
            }
            onLegacySeeded?.invoke()
        }
        // Refresh + missing caps per drain (v1.2.309
        // regression guard): a mass expiry — or any future
        // rule change — can never again queue thousands of
        // re-resolves behind scrolling. The SHA fingerprint
        // is computed only when the stored record carries
        // one to compare against.
        // Classify first, then select per section
        // (v1.2.316 drainSelection): Series can no longer
        // be starved by a movie-heavy missing backlog.
        val classified = plan.items.map { item ->
            val key = ArtRecords.identityKey(item, profileId)
            val record = existing[key]
            val needs = ArtRecords.needsResolve(
                record,
                now,
                if (record != null &&
                    record.fingerprint.isNotEmpty()
                ) {
                    ArtRecords.fingerprintFor(item)
                } else {
                    ""
                },
            )
            val kind = when {
                !needs -> 0
                record == null -> 1
                else -> 2
            }
            val section = when {
                key in plan.priorityKeys -> 0
                item.type == ContentType.VOD -> 1
                else -> 2
            }
            Triple(item, section, kind)
        }
        val pending = ArtRecords.drainSelection(
            classified,
            sectionOf = { it.second },
            kindOf = { it.third },
        ).map { it.first }
        AppLog.w("ArtRecord") {
            "drain pending=${pending.size} " +
                "plan=${plan.items.size}"
        }
        var seeded = legacySeeded
        var found = 0
        var misses = 0
        var transient = 0
        // Chunked so a fling/playback starting mid-drain pauses
        // the next chunk instead of competing with posters.
        // Chunk 4 (v1.2.316, reverting 16): publish lands
        // incrementally (4 records recompose, not 16) and
        // the gate rechecks 4x as often, so a fling
        // starting mid-drain pauses within one small
        // chunk. Concurrency was already semaphore-4.
        for (chunk in pending.chunked(4)) {
            // Audit2 #41: a permanently closed Data-saver
            // gate must not retain the whole plan forever;
            // after 30 min the drain stops and the next
            // catalog publish re-enqueues what is left.
            var gateWaitMs = 0L
            while (!RatingPrefetch.gateOpen()) {
                if (gateWaitMs >= 30L * 60_000L) return
                delay(5_000)
                gateWaitMs += 5_000L
            }
            // Phase 3 one door: art records wait at the
            // engine (screen budget + learning), not only
            // the poster gate.
            PerformanceEngine.awaitAdmission(
                PerformanceEngine.Lane.PREFETCH,
                staggerMs = 600L,
            )
            val records = coroutineScope {
                chunk.map { item ->
                    async {
                        // Batch 6/6: the rating/visible fetch
                        // may have adopted this identity since
                        // the pending list was computed — do
                        // not spend a queue slot re-resolving.
                        val key = ArtRecords.identityKey(
                            item, profileId,
                        )
                        if (!ArtRecords.needsResolve(
                                ArtRecordSnapshot.records[key],
                                System.currentTimeMillis(),
                                ArtRecords.fingerprintFor(item),
                            )
                        ) {
                            null
                        } else {
                            gate.withPermit {
                                resolveOne(item, profileId)
                            }
                        }
                    }
                }.awaitAll()
            }
            val toWrite = ArrayList<ArtRecords.Record>()
            for (record in records) {
                when {
                    record == null -> transient++
                    record.source == ArtRecords.SOURCE_CACHE -> {
                        seeded++
                        toWrite += record
                    }
                    record.source ==
                        ArtRecords.SOURCE_PROVIDER_MISS -> {
                        misses++
                        toWrite += record
                    }
                    else -> {
                        found++
                        toWrite += record
                    }
                }
            }
            publishGuarded(artStore, profileId, toWrite)
        }
        // Retention (audit1 #35): prune the DB past the cap
        // at drain end only, oldest miss/search first.
        runCatching {
            if (artStore.count() > ArtRecords.MAX_RECORDS) {
                val evict = ArtRecords.evictionKeys(
                    artStore.all(),
                )
                artStore.deleteKeys(evict)
                if (ArtRecordSnapshot.profileId == profileId) {
                    evict.forEach {
                        ArtRecordSnapshot.records.remove(it)
                    }
                }
            }
        }
        val coverage = logCoverage(artStore, plan)
        AppLog.w("ArtRecord") {
            "drain done seeded=$seeded found=$found " +
                "misses=$misses transient-or-adopted=$transient " +
                coverage.logLine()
        }
    }

    private suspend fun resolveOne(
        item: StreamItem,
        profileId: String,
        urgent: Boolean = false,
    ): ArtRecords.Record? {
        val now = System.currentTimeMillis()
        // Batch 5/6: the unified fetch; its art outcome is
        // the record input, rating/description/cast/episode
        // sinks fill from the same bundle. Urgent (detail)
        // fetches at priority: no settle-gate recheck inside
        // the metadata budget either.
        val result = IdentityMetadata.fetch(
            item, priority = urgent,
        ).art
        return ArtRecords.recordFor(item, profileId, result, now)
    }

    private suspend fun logCoverage(
        artStore: ArtRecordStore,
        plan: ArtRecords.Plan,
    ): ArtRecords.Coverage {
        val coverage = ArtRecords.coverage(
            artStore.allKeys(), plan,
        )
        lastCoverage = coverage
        AppLog.w("ArtRecord") { coverage.logLine() }
        return coverage
    }
}
