package com.neo.novastream.data

import kotlinx.serialization.Serializable

/**
 * Batch C discovery logic (pure, unit-tested, off-main callers):
 *  - "New since your last visit" catalog diff + new-episode flags
 *  - taste signals (Like / Not for me / Hide) feeding explained
 *    recommendations and a revived More Like This that always fills
 *  - browse dedupe into one card per title with a Versions list
 *  - browse filters (genre / year range / rating / decade / quality /
 *    watched / downloaded; A-Z is SortMode.NAME)
 *
 * Nothing here touches animation, playback or poster loading. Every
 * entry point is a bounded single pass meant for Dispatchers.Default
 * with the previous list left on screen, so posters always win.
 */

// ---------------------------------------------------------------- taste

enum class TasteSignal { LIKE, NOT_FOR_ME, HIDDEN }

/**
 * One explicit taste signal. Genre/cast/director/category are
 * snapshotted so the taste profile still works when the title leaves
 * the catalog or its catalog copy carries no metadata. No stream URL
 * or credential is ever stored here.
 */
@Serializable
data class TasteEntry(
    val profileId: String,
    val type: ContentType,
    val itemId: String,
    val name: String,
    val icon: String = "",
    val genre: String = "",
    val cast: String = "",
    val director: String = "",
    val categoryId: String = "",
    val signal: TasteSignal = TasteSignal.LIKE,
    val updatedAt: Long = 0L,
    val isAdult: Boolean = false,
    /** Owning viewer ("" = legacy row, default viewer owns it). */
    val viewerId: String = "",
) {
    val itemKey: String get() = "${type}_$itemId"
}

object Taste {
    fun itemKey(item: StreamItem): String = "${item.type}_${item.id}"

    fun forProfile(entries: List<TasteEntry>, profileId: String): List<TasteEntry> =
        entries.filter { it.profileId == profileId }

    /** itemKey -> signal for the active profile (O(1) card lookups). */
    fun byKey(entries: List<TasteEntry>, profileId: String): Map<String, TasteSignal> =
        forProfile(entries, profileId).associate { it.itemKey to it.signal }

    /** Titles the user hid: out of Home rows, browse, recs and similar. */
    fun hiddenKeys(entries: List<TasteEntry>, profileId: String): Set<String> =
        forProfile(entries, profileId)
            .filter { it.signal == TasteSignal.HIDDEN }
            .map { it.itemKey }.toSet()

    /** Hidden + Not-for-me: never recommended / never in More Like This. */
    fun excludedKeys(entries: List<TasteEntry>, profileId: String): Set<String> =
        forProfile(entries, profileId)
            .filter { it.signal != TasteSignal.LIKE }
            .map { it.itemKey }.toSet()

    /**
     * Apply [signal] to [item]: tapping the same signal again clears
     * it, a different signal replaces the old one. Pure; the caller
     * applies to state synchronously and persists (same pattern as
     * favorites/watched).
     */
    fun apply(
        entries: List<TasteEntry>,
        profileId: String,
        item: StreamItem,
        signal: TasteSignal,
        nowMs: Long,
        viewerId: String = "",
    ): List<TasteEntry> {
        val existing = entries.firstOrNull {
            it.profileId == profileId && it.type == item.type && it.itemId == item.id
        }
        val without = entries.filterNot { it === existing }
        if (existing?.signal == signal) return without
        return without + TasteEntry(
            profileId = profileId,
            type = item.type,
            itemId = item.id,
            name = item.name,
            icon = item.icon,
            genre = item.genre,
            cast = item.cast.ifBlank {
                item.castMembers.joinToString(", ") { it.name }
            },
            director = item.director,
            categoryId = item.categoryId,
            signal = signal,
            updatedAt = nowMs,
            isAdult = AdultFilter.isAdult(item),
            viewerId = viewerId,
        )
    }
}

// ------------------------------------------------- explained recommendations

/** A title plus the plain-English reason it is being shown. */
data class ExplainedItem(val item: StreamItem, val reason: String)

/** One taste seed: a liked / watched title, or a negative signal. */
data class TasteSeed(
    val name: String,
    val type: ContentType,
    val genre: String = "",
    val cast: String = "",
    val director: String = "",
    val categoryId: String = "",
    val weight: Double = 1.0,
    /** "Because you liked" / "Because you watched". */
    val reasonPrefix: String = "Because you watched",
)

object Discovery {

    fun identityKey(item: StreamItem): String =
        "${item.type}|${CatalogQuery.titleKey(item.name).ifBlank { item.id }}"

    private fun genreKeys(genre: String): Set<String> =
        CatalogQuery.splitGenres(genre)
            .map { CatalogQuery.normalizeGenre(it) }
            .filter { it.isNotBlank() }.toSet()

    private fun peopleKeys(raw: String): Set<String> =
        CatalogQuery.parseCastNames(raw)
            .map { CatalogQuery.personKey(it) }
            .filter { it.isNotBlank() }.toSet()

    private fun displayGenre(key: String): String =
        key.split(' ').joinToString(" ") { word ->
            word.replaceFirstChar { it.uppercase() }
        }.replace("Sci Fi", "Sci-Fi")

    /**
     * Explained recommendations from positive seeds (liked titles
     * weigh most, then recent history) minus negative seeds
     * (Not for me / Hide). Every result carries its reason, e.g.
     * "Because you liked Dune · Sci-Fi". Quality copies collapse to
     * one card (FHD first). Bounded single pass; call off-main.
     */
    fun recommendationsExplained(
        positiveSeeds: List<TasteSeed>,
        negativeSeeds: List<TasteSeed> = emptyList(),
        pool: List<StreamItem>,
        excludeKeys: Set<String> = emptySet(),
        limit: Int = 18,
        hideAdult: Boolean = false,
        hiddenKeys: Set<String> = emptySet(),
        shouldContinue: () -> Boolean = { true },
    ): List<ExplainedItem> {
        if (positiveSeeds.isEmpty() || pool.isEmpty() || limit <= 0) {
            return emptyList()
        }
        val genreWeight = HashMap<String, Double>()
        val castWeight = HashMap<String, Double>()
        val directorWeight = HashMap<String, Double>()
        val categoryWeight = HashMap<String, Double>()
        var vodWeight = 0.0
        var seriesWeight = 0.0
        fun absorb(seed: TasteSeed, sign: Double) {
            val w = seed.weight * sign
            genreKeys(seed.genre).forEachIndexed { index, genre ->
                val gw = if (index == 0) w * 2.0 else w
                genreWeight[genre] = (genreWeight[genre] ?: 0.0) + gw
            }
            peopleKeys(seed.cast).forEach {
                castWeight[it] = (castWeight[it] ?: 0.0) + w
            }
            peopleKeys(seed.director).forEach {
                directorWeight[it] = (directorWeight[it] ?: 0.0) + w
            }
            if (seed.categoryId.isNotBlank()) {
                categoryWeight[seed.categoryId] =
                    (categoryWeight[seed.categoryId] ?: 0.0) + w
            }
            if (sign > 0) {
                if (seed.type == ContentType.VOD) vodWeight += w
                else if (seed.type == ContentType.SERIES) seriesWeight += w
            }
        }
        positiveSeeds.take(40).forEach { absorb(it, 1.0) }
        // Negative signals push harder than one positive seed pulls:
        // "Not for me" on a horror title should clear horror out.
        negativeSeeds.take(40).forEach { absorb(it, -1.6) }

        // Seed feature sets for reason picking (best seed wins).
        data class SeedFeatures(
            val seed: TasteSeed,
            val genres: Set<String>,
            val cast: Set<String>,
            val directors: Set<String>,
        )
        val seedFeatures = positiveSeeds.take(40).map { seed ->
            SeedFeatures(
                seed, genreKeys(seed.genre),
                peopleKeys(seed.cast), peopleKeys(seed.director),
            )
        }

        val scored = ArrayList<Triple<StreamItem, Double, String>>()
        var scanned = 0
        for (candidate in pool) {
            if (++scanned % 512 == 0 && !shouldContinue()) return emptyList()
            if (candidate.type == ContentType.LIVE) continue
            val key = Taste.itemKey(candidate)
            if (key in excludeKeys) continue
            if (!Visibility.isVisible(candidate, hideAdult, hiddenKeys)) continue
            val candGenres = genreKeys(candidate.genre)
            var score = 0.0
            var bestGenre: String? = null
            var bestGenreScore = 0.0
            for (genre in candGenres) {
                val gw = genreWeight[genre] ?: 0.0
                score += gw * 6.0
                if (gw > bestGenreScore) {
                    bestGenreScore = gw
                    bestGenre = genre
                }
            }
            val candCast = if (castWeight.isEmpty()) emptySet()
                else peopleKeys(candidate.cast)
            val castScore = candCast.sumOf { (castWeight[it] ?: 0.0) * 2.0 }
            val candDirectors = if (directorWeight.isEmpty()) emptySet()
                else peopleKeys(candidate.director)
            val directorScore =
                candDirectors.sumOf { (directorWeight[it] ?: 0.0) * 3.0 }
            val categoryScore =
                (categoryWeight[candidate.categoryId] ?: 0.0) * 1.5
            score += castScore + directorScore + categoryScore
            // A real taste match is required: genre, cast, director or
            // (weakly) category. Rating/type alone never qualifies.
            if (bestGenre == null && castScore <= 0.0 &&
                directorScore <= 0.0 && categoryScore <= 0.0
            ) continue
            if (score <= 0.0) continue
            score += if (candidate.type == ContentType.VOD) {
                vodWeight * 0.5
            } else {
                seriesWeight * 0.5
            }
            val rating = CatalogQuery.knownRating(candidate)
            if (rating > 0) score += rating * 0.4

            // Reason: strongest seed sharing cast/director/genre.
            var reason: String? = null
            var reasonScore = 0.0
            for (features in seedFeatures) {
                val sharedCast = candCast.intersect(features.cast).size
                val sharedDirector =
                    candDirectors.intersect(features.directors).size
                val sharedGenre = candGenres.intersect(features.genres)
                val seedScore = sharedCast * 3.0 + sharedDirector * 3.0 +
                    sharedGenre.size * 2.0 +
                    if (candidate.categoryId.isNotBlank() &&
                        candidate.categoryId == features.seed.categoryId
                    ) 0.5 else 0.0
                if (seedScore > reasonScore) {
                    reasonScore = seedScore
                    val detail = when {
                        sharedCast > 0 -> CatalogQuery.parseCastNames(
                            candidate.cast,
                        ).firstOrNull {
                            CatalogQuery.personKey(it) in features.cast
                        }?.let { "with $it" }
                        sharedDirector > 0 -> CatalogQuery.parseCastNames(
                            candidate.director,
                        ).firstOrNull {
                            CatalogQuery.personKey(it) in features.directors
                        }?.let { "directed by $it" }
                        sharedGenre.isNotEmpty() ->
                            displayGenre(sharedGenre.first())
                        else -> null
                    }
                    reason = features.seed.reasonPrefix + " " +
                        cleanTitle(features.seed.name) +
                        (detail?.let { " · $it" } ?: "")
                }
            }
            if (reason == null) {
                reason = bestGenre?.let {
                    "More ${displayGenre(it)} for you"
                } ?: "From a category you watch"
            }
            scored.add(Triple(candidate, score, reason))
        }
        if (!shouldContinue()) return emptyList()
        val ranked = scored.sortedWith(
            compareByDescending<Triple<StreamItem, Double, String>> { it.second }
                .thenByDescending { CatalogQuery.knownRating(it.first) }
                .thenBy { it.first.name.lowercase() },
        )
        // Dedupe quality copies among finalists, keeping the reason
        // of the surviving copy.
        val reasonByKey = ranked.associate {
            Taste.itemKey(it.first) to it.third
        }
        return CatalogQuery.dedupeByTitle(
            ranked.take(limit * 3).map { it.first },
        ).take(limit).map { item ->
            ExplainedItem(
                item,
                reasonByKey[Taste.itemKey(item)] ?: "Recommended for you",
            )
        }
    }

    /** Strip quality/year tags for a readable reason title. */
    fun cleanTitle(name: String): String {
        val cleaned = name
            .replace(Regex("""[\[\(][^\]\)]*[\]\)]"""), " ")
            .replace(
                Regex(
                    """\b(4K|UHD|FHD|HD|SD|HEVC|x265|1080p|720p|480p)\b""",
                    RegexOption.IGNORE_CASE,
                ),
                " ",
            )
            .replace(Regex("""\s+"""), " ")
            .trim().trim('-', '|', ' ')
        return cleaned.ifBlank { name }
    }

    /**
     * Revived More Like This: the fast matcher first, then honest
     * fallbacks so the row is never empty when the server has more
     * titles of this type — same category / shared genre / shared
     * cast, then best-rated / newest of the type. Hidden and
     * Not-for-me titles never appear; liked titles float up.
     * Every item carries its reason. Call off-main.
     */
    fun similarExplained(
        item: StreamItem,
        pool: List<StreamItem>,
        categoryNames: Map<String, String> = emptyMap(),
        tasteByKey: Map<String, TasteSignal> = emptyMap(),
        limit: Int = 18,
        hideAdult: Boolean = false,
        hiddenKeys: Set<String> = emptySet(),
        shouldContinue: () -> Boolean = { true },
    ): List<ExplainedItem> {
        if (item.type == ContentType.LIVE || pool.isEmpty() || limit <= 0) {
            return emptyList()
        }
        val itemIdentity = identityKey(item)
        fun allowed(candidate: StreamItem): Boolean {
            if (candidate.type != item.type) return false
            if (candidate.id == item.id) return false
            if (identityKey(candidate) == itemIdentity &&
                yearsCompatible(
                    CatalogQuery.yearOf(candidate), CatalogQuery.yearOf(item),
                )
            ) return false
            val signal = tasteByKey[Taste.itemKey(candidate)]
            if (signal == TasteSignal.HIDDEN ||
                signal == TasteSignal.NOT_FOR_ME
            ) return false
            return Visibility.isVisible(candidate, hideAdult, hiddenKeys)
        }

        val picked = LinkedHashMap<String, StreamItem>()
        fun offer(candidate: StreamItem) {
            if (picked.size >= limit) return
            if (!allowed(candidate)) return
            val identity = identityKey(candidate) + "|" +
                (CatalogQuery.yearOf(candidate)?.toString() ?: "")
            val existing = picked[identity]
            if (existing == null ||
                CatalogQuery.qualityRank(candidate.name) <
                CatalogQuery.qualityRank(existing.name)
            ) {
                picked[identity] = candidate
            }
        }

        // Tier 1: the existing fast matcher (category/genre/franchise/cast).
        CatalogQuery.similarFast(
            item, pool, limit = limit * 2,
            hideAdult = hideAdult, hiddenKeys = hiddenKeys,
        ).forEach(::offer)

        // Tier 2: scored fallback — this is what revives the row for
        // titles whose catalog copy has no genre/cast (bare series
        // rows), where similarFast used to return nothing.
        if (picked.size < limit) {
            val itemGenres = genreKeys(item.genre) +
                CatalogQuery.genreKeysInText(
                    categoryNames[item.categoryId].orEmpty(),
                )
            val itemCast = peopleKeys(item.cast) +
                item.castMembers.map { CatalogQuery.personKey(it.name) }
                    .filter { it.isNotBlank() }
            val itemDirectors = peopleKeys(item.director)
            val scored = ArrayList<Pair<StreamItem, Double>>()
            var scanned = 0
            for (candidate in pool) {
                if (++scanned % 512 == 0 && !shouldContinue()) break
                if (!allowed(candidate)) continue
                var score = 0.0
                if (item.categoryId.isNotBlank() &&
                    candidate.categoryId == item.categoryId
                ) score += 40.0
                val candGenres = genreKeys(candidate.genre) +
                    CatalogQuery.genreKeysInText(
                        categoryNames[candidate.categoryId].orEmpty(),
                    )
                score += candGenres.intersect(itemGenres).size * 25.0
                if (itemCast.isNotEmpty() && candidate.cast.isNotBlank()) {
                    score += peopleKeys(candidate.cast)
                        .intersect(itemCast).size * 12.0
                }
                if (itemDirectors.isNotEmpty() &&
                    candidate.director.isNotBlank()
                ) {
                    score += peopleKeys(candidate.director)
                        .intersect(itemDirectors).size * 12.0
                }
                if (tasteByKey[Taste.itemKey(candidate)] ==
                    TasteSignal.LIKE
                ) score += 15.0
                if (score <= 0.0) continue
                val rating = CatalogQuery.knownRating(candidate)
                if (rating > 0) score += rating
                scored.add(candidate to score)
            }
            scored.sortedWith(
                compareByDescending<Pair<StreamItem, Double>> { it.second }
                    .thenByDescending { it.first.added },
            ).forEach { offer(it.first) }
        }

        // Tier 3: still thin — best-known / newest of this type, so
        // the row always has something real to show.
        if (picked.size < minOf(6, limit)) {
            pool.asSequence()
                .filter { allowed(it) }
                .sortedWith(
                    compareByDescending<StreamItem> {
                        CatalogQuery.knownRating(it)
                    }.thenByDescending { it.added },
                )
                .take(limit * 2)
                .forEach(::offer)
        }

        val items = picked.values.toList()
        // Liked titles first, stable otherwise.
        val ordered = items.filter {
            tasteByKey[Taste.itemKey(it)] == TasteSignal.LIKE
        } + items.filter {
            tasteByKey[Taste.itemKey(it)] != TasteSignal.LIKE
        }
        return ordered.take(limit).map { candidate ->
            ExplainedItem(
                candidate,
                similarReason(item, candidate, categoryNames, tasteByKey),
            )
        }
    }

    private fun similarReason(
        item: StreamItem,
        candidate: StreamItem,
        categoryNames: Map<String, String>,
        tasteByKey: Map<String, TasteSignal>,
    ): String {
        if (tasteByKey[Taste.itemKey(candidate)] == TasteSignal.LIKE) {
            return "You liked this"
        }
        val itemCast = peopleKeys(item.cast) +
            item.castMembers.map { CatalogQuery.personKey(it.name) }
        val sharedCast = CatalogQuery.parseCastNames(candidate.cast)
            .firstOrNull { CatalogQuery.personKey(it) in itemCast }
        if (sharedCast != null) return "Also stars $sharedCast"
        val itemDirectors = peopleKeys(item.director)
        val sharedDirector = CatalogQuery.parseCastNames(candidate.director)
            .firstOrNull { CatalogQuery.personKey(it) in itemDirectors }
        if (sharedDirector != null) return "Directed by $sharedDirector"
        val sharedGenre = genreKeys(candidate.genre)
            .intersect(genreKeys(item.genre))
        if (sharedGenre.isNotEmpty()) {
            return "More ${displayGenre(sharedGenre.first())}"
        }
        if (item.categoryId.isNotBlank() &&
            candidate.categoryId == item.categoryId
        ) {
            val category = categoryNames[item.categoryId]
                ?.trim().orEmpty()
            return if (category.isNotBlank()) {
                "From $category"
            } else {
                "From the same category"
            }
        }
        return if (CatalogQuery.knownRating(candidate) > 0) {
            "Popular on your server"
        } else {
            "More ${if (item.type == ContentType.SERIES) "shows" else "movies"} for you"
        }
    }

    fun yearsCompatible(a: Int?, b: Int?): Boolean =
        a == null || b == null || a == b

    // ------------------------------------------------------ versions

    /** One title, every quality copy, best copy as representative. */
    data class VersionGroup(
        val representative: StreamItem,
        val versions: List<StreamItem>,
    )

    private fun betterCopy(a: StreamItem, b: StreamItem): Boolean {
        val rankA = CatalogQuery.qualityRank(a.name)
        val rankB = CatalogQuery.qualityRank(b.name)
        if (rankA != rankB) return rankA < rankB
        val ratingA = CatalogQuery.knownRating(a)
        val ratingB = CatalogQuery.knownRating(b)
        if (ratingA != ratingB) return ratingA > ratingB
        return a.added > b.added
    }

    /**
     * Group quality copies of one title (same identity, compatible
     * years — remakes stay separate). Group order follows first
     * occurrence in [items] (so the caller's sort still decides
     * position); the representative is the best copy (FHD first,
     * 4K last — Mohammed's rule); versions are best-first.
     */
    fun groupVersions(items: List<StreamItem>): List<VersionGroup> {
        class Bucket(val identity: String, val year: Int?) {
            val members = ArrayList<StreamItem>()
        }
        val buckets = ArrayList<Bucket>()
        val byIdentity = HashMap<String, MutableList<Bucket>>()
        for (item in items) {
            val identity = identityKey(item)
            val year = CatalogQuery.yearOf(item)
            var bucket: Bucket? = null
            for (candidate in byIdentity[identity].orEmpty()) {
                if (yearsCompatible(candidate.year, year)) {
                    bucket = candidate
                    break
                }
            }
            if (bucket == null) {
                bucket = Bucket(identity, year)
                buckets.add(bucket)
                byIdentity.getOrPut(identity) { ArrayList() }.add(bucket)
            }
            bucket.members.add(item)
        }
        return buckets.map { bucket ->
            val sorted = bucket.members.sortedWith(
                compareBy<StreamItem> { CatalogQuery.qualityRank(it.name) }
                    .thenByDescending { CatalogQuery.knownRating(it) }
                    .thenByDescending { it.added }
                    .thenBy { it.name.lowercase() },
            )
            VersionGroup(sorted.first(), sorted)
        }
    }

    /**
     * itemKey -> every version of that title, only for titles that
     * actually have more than one copy. Precomputed once per catalog
     * publish (off-main) for the Versions picker + count badges.
     */
    fun versionsByItemKey(catalog: Catalog): Map<String, List<StreamItem>> {
        val out = HashMap<String, List<StreamItem>>()
        for (group in groupVersions(catalog.vod + catalog.series)) {
            if (group.versions.size < 2) continue
            for (version in group.versions) {
                out[Taste.itemKey(version)] = group.versions
            }
        }
        return out
    }

    /** Human quality label for a copy: FHD / HD / SD / 4K / Standard. */
    fun qualityLabel(item: StreamItem): String =
        when (CatalogQuery.qualityRank(item.name)) {
            0 -> "FHD"
            1 -> "HD"
            2 -> "SD"
            4 -> "4K"
            else -> "Standard"
        }

    // ------------------------------------------------- new since last visit

    /**
     * Compact fingerprint of the catalog as it was when this visit
     * started: title identities (+ years, so remakes stay distinct)
     * and each series' `added` stamp. Built once off-main; the full
     * old catalog is never retained.
     */
    class CatalogBaseline internal constructor(
        val catalogFetchedAt: Long,
        private val yearsByIdentity: Map<String, Set<Int?>>,
        private val addedByItemKey: Map<String, Long>,
    ) {
        fun isKnown(item: StreamItem): Boolean {
            val years = yearsByIdentity[identityKey(item)] ?: return false
            val year = CatalogQuery.yearOf(item)
            return years.any { yearsCompatible(it, year) }
        }

        /** Previous `added` stamp for this exact copy, if it existed. */
        fun previousAdded(item: StreamItem): Long? =
            addedByItemKey[Taste.itemKey(item)]
    }

    fun baselineOf(catalog: Catalog): CatalogBaseline {
        val years = HashMap<String, MutableSet<Int?>>()
        val added = HashMap<String, Long>()
        for (item in catalog.vod + catalog.series) {
            years.getOrPut(identityKey(item)) { HashSet() }
                .add(CatalogQuery.yearOf(item))
            added[Taste.itemKey(item)] = item.added
        }
        return CatalogBaseline(catalog.fetchedAt, years, added)
    }

    data class CatalogDiff(
        /** Row items: new titles + updated series, deduped, newest first. */
        val items: List<StreamItem> = emptyList(),
        val newTitleCount: Int = 0,
        val updatedSeriesCount: Int = 0,
        /** itemKeys of series whose stamp moved (new episodes landed). */
        val newEpisodeSeriesKeys: Set<String> = emptySet(),
        /** itemKeys of genuinely new titles in [items]. */
        val newTitleKeys: Set<String> = emptySet(),
    ) {
        val isEmpty: Boolean get() = items.isEmpty()
    }

    /**
     * Diff the current catalog against the visit-start [baseline].
     * A title is new when its identity (quality tags stripped) was
     * not there before — a fresh 4K copy of an old movie is not
     * "new". A series is "updated" when its server stamp moved
     * forward, which is how panels report new episodes.
     */
    fun diff(
        baseline: CatalogBaseline,
        current: Catalog,
        hideAdult: Boolean = false,
        hiddenKeys: Set<String> = emptySet(),
        tasteHiddenKeys: Set<String> = emptySet(),
        limit: Int = 40,
    ): CatalogDiff {
        if (current.fetchedAt == baseline.catalogFetchedAt) {
            return CatalogDiff()
        }
        val fresh = ArrayList<StreamItem>()
        val updated = ArrayList<StreamItem>()
        for (item in current.vod + current.series) {
            if (!Visibility.isVisible(item, hideAdult, hiddenKeys)) continue
            if (Taste.itemKey(item) in tasteHiddenKeys) continue
            if (!baseline.isKnown(item)) {
                fresh.add(item)
            } else if (item.type == ContentType.SERIES && item.added > 0) {
                val previous = baseline.previousAdded(item)
                if (previous != null && item.added > previous) {
                    updated.add(item)
                }
            }
        }
        val newGroups = groupVersions(fresh)
            .sortedByDescending { it.representative.added }
        val updatedGroups = groupVersions(updated)
            .sortedByDescending { it.representative.added }
        val newItems = newGroups.map { it.representative }
        val updatedItems = updatedGroups.map { it.representative }
        // Interleave by recency so the row reads newest-first, but
        // keep counts exact for the subtitle.
        val row = (newItems + updatedItems)
            .sortedByDescending { it.added }
            .take(limit)
        return CatalogDiff(
            items = row,
            newTitleCount = newItems.size,
            updatedSeriesCount = updatedItems.size,
            newEpisodeSeriesKeys = updatedItems
                .map { Taste.itemKey(it) }.toSet(),
            newTitleKeys = newItems.map { Taste.itemKey(it) }.toSet(),
        )
    }

    /**
     * Exact new-episode ids when a series detail refresh lands:
     * episodes present now that the previously cached detail did not
     * have. First-ever fetch returns empty (everything would be
     * "new", which is noise, not a badge).
     */
    fun newEpisodeIds(
        previous: SeriesDetail?,
        current: SeriesDetail,
    ): Set<String> {
        if (previous == null || previous.episodes.isEmpty()) return emptySet()
        val known = previous.episodes.map { it.id }.toSet()
        return current.episodes.map { it.id }.filter { it !in known }.toSet()
    }

    // ------------------------------------------------------ browse filters

    enum class QualityFilter(val rank: Int?) {
        ANY(null), FHD(0), HD(1), SD(2), STANDARD(3), UHD_4K(4),
    }

    enum class WatchedFilter { ANY, WATCHED, UNWATCHED }

    data class BrowseFilters(
        val genre: String = "",
        val yearFrom: Int? = null,
        val yearTo: Int? = null,
        val minRating: Double = 0.0,
        /** e.g. 2010 for the 2010s; 1960 means 1960s & older. */
        val decade: Int? = null,
        val quality: QualityFilter = QualityFilter.ANY,
        val watched: WatchedFilter = WatchedFilter.ANY,
        val downloadedOnly: Boolean = false,
        /** One card per title (Movies/Series). */
        val dedupe: Boolean = true,
    ) {
        val activeCount: Int get() = listOf(
            genre.isNotBlank(),
            yearFrom != null || yearTo != null,
            minRating > 0.0,
            decade != null,
            quality != QualityFilter.ANY,
            watched != WatchedFilter.ANY,
            downloadedOnly,
        ).count { it }

        val isActive: Boolean get() = activeCount > 0
    }

    val COMMON_GENRES = listOf(
        "Action", "Adventure", "Animation", "Comedy", "Crime",
        "Documentary", "Drama", "Family", "Fantasy", "History",
        "Horror", "Music", "Mystery", "Romance", "Science Fiction",
        "Thriller", "War", "Western",
    )

    fun matchesFilters(
        item: StreamItem,
        filters: BrowseFilters,
        categoryNames: Map<String, String> = emptyMap(),
        watchedKeys: Set<String> = emptySet(),
        downloadedKeys: Set<String> = emptySet(),
    ): Boolean {
        if (filters.genre.isNotBlank()) {
            val targets = CatalogQuery.genreKeysInText(filters.genre)
            val itemGenres = CatalogQuery.genreKeysInText(item.genre) +
                CatalogQuery.genreKeysInText(
                    categoryNames[item.categoryId].orEmpty(),
                )
            if (itemGenres.none { it in targets }) return false
        }
        val year = CatalogQuery.yearOf(item)
        if (filters.yearFrom != null || filters.yearTo != null) {
            if (year == null) return false
            if (filters.yearFrom != null && year < filters.yearFrom) {
                return false
            }
            if (filters.yearTo != null && year > filters.yearTo) return false
        }
        if (filters.decade != null) {
            if (year == null) return false
            val inDecade = if (filters.decade <= 1960) {
                year < 1970
            } else {
                year in filters.decade until filters.decade + 10
            }
            if (!inDecade) return false
        }
        if (filters.minRating > 0.0 &&
            CatalogQuery.knownRating(item) < filters.minRating
        ) return false
        if (filters.quality.rank != null &&
            CatalogQuery.qualityRank(item.name) != filters.quality.rank
        ) return false
        val key = Taste.itemKey(item)
        when (filters.watched) {
            WatchedFilter.WATCHED -> if (key !in watchedKeys) return false
            WatchedFilter.UNWATCHED -> if (key in watchedKeys) return false
            WatchedFilter.ANY -> Unit
        }
        if (filters.downloadedOnly && key !in downloadedKeys) return false
        return true
    }

    data class BrowseResult(
        val items: List<StreamItem>,
        /** representative itemKey -> matching version count. */
        val versionCounts: Map<String, Int> = emptyMap(),
        /** Copies behind the cards (== items.size when not deduped). */
        val totalVersions: Int = items.size,
    )

    /**
     * The browse pipeline: existing category/query/sort (A-Z =
     * SortMode.NAME), then taste-hidden removal, then filters, then
     * dedupe into one card per title. Filters run before dedupe so
     * e.g. Quality = 4K surfaces the 4K copy as the card. Call
     * off-main; the previous list stays painted meanwhile.
     */
    fun browseList(
        items: List<StreamItem>,
        categoryId: String?,
        query: String,
        sort: SortMode,
        hideAdult: Boolean,
        hiddenKeys: Set<String> = emptySet(),
        filters: BrowseFilters = BrowseFilters(),
        categoryNames: Map<String, String> = emptyMap(),
        watchedKeys: Set<String> = emptySet(),
        downloadedKeys: Set<String> = emptySet(),
        tasteHiddenKeys: Set<String> = emptySet(),
        shouldContinue: () -> Boolean = { true },
    ): BrowseResult {
        val base = CatalogQuery.filterAndSort(
            items, categoryId, query, sort, hideAdult,
            hiddenKeys = hiddenKeys, shouldContinue = shouldContinue,
        )
        if (!shouldContinue()) return BrowseResult(emptyList())
        val filtered = if (!filters.isActive && tasteHiddenKeys.isEmpty()) {
            base
        } else {
            base.filter { item ->
                Taste.itemKey(item) !in tasteHiddenKeys &&
                    matchesFilters(
                        item, filters, categoryNames,
                        watchedKeys, downloadedKeys,
                    )
            }
        }
        val dedupe = filters.dedupe &&
            filtered.firstOrNull()?.type != ContentType.LIVE
        if (!dedupe) return BrowseResult(filtered)
        val groups = groupVersions(filtered)
        return BrowseResult(
            items = groups.map { it.representative },
            versionCounts = groups.associate {
                Taste.itemKey(it.representative) to it.versions.size
            },
            totalVersions = filtered.size,
        )
    }
}
