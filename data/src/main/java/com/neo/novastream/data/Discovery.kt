package com.neo.novastream.data

// Discovery engine. Taste/row types live in DiscoveryTaste.kt
// (audit J, verbatim move, same package).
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

object Discovery {

    fun identityKey(item: StreamItem): String =
        CanonicalId.identityKey(item)

    private fun genreKeys(genre: String): Set<String> =
        if (genre.isBlank()) emptySet()
        else CatalogQuery.splitGenres(genre)
            .map { CatalogQuery.normalizeGenre(it) }
            .filter { it.isNotBlank() }.toSet()

    private fun peopleKeys(raw: String): Set<String> =
        if (raw.isBlank()) emptySet()
        else CatalogQuery.parseCastNames(raw)
            .map { CatalogQuery.personKey(it) }
            .filter { it.isNotBlank() }.toSet()

    // Precompiled once: cleanTitle ran three Regex compiles per call.
    private val bracketTagRegex = Regex("""[\[\(][^\]\)]*[\]\)]""")
    private val qualityTagRegex = Regex(
        """\b(4K|UHD|FHD|HD|SD|HEVC|x265|1080p|720p|480p)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val whitespaceRegex = Regex("""\s+""")

    private fun displayGenre(key: String): String =
        key.split(' ').joinToString(" ") { word ->
            word.replaceFirstChar { it.uppercase() }
        }.replace("Sci Fi", "Sci-Fi")

    // ------------------------------------------- type-scoped categories

    /**
     * Xtream category ids repeat across types (Movies "1" is not
     * Series "1"), so every category weight / name lookup in
     * discovery is keyed by type + id, never by id alone.
     */
    fun categoryKey(type: ContentType, categoryId: String): String =
        "${type.name}|$categoryId"

    /** Type-scoped category name map for similar/browse lookups. */
    fun categoryNamesByType(categories: List<Category>): Map<String, String> =
        categories.associate { categoryKey(it.type, it.id) to it.name }

    /**
     * Category name for [item] from a map that may be type-scoped
     * ([categoryNamesByType]) or legacy id-only (single-type
     * callers); the scoped key always wins when both exist.
     */
    fun categoryNameFor(
        categoryNames: Map<String, String>,
        item: StreamItem,
    ): String = categoryNames[categoryKey(item.type, item.categoryId)]
        ?: categoryNames[item.categoryId].orEmpty()

    // ------------------------------------------------- seed budgets

    /** Explicit source, else derived from the reason prefix. */
    fun seedSource(seed: TasteSeed): SeedSource = when {
        seed.source != SeedSource.OTHER -> seed.source
        seed.reasonPrefix.contains("liked", ignoreCase = true) ->
            SeedSource.LIKED
        seed.reasonPrefix.contains("watched", ignoreCase = true) ->
            SeedSource.WATCHED
        else -> SeedSource.OTHER
    }

    /**
     * Seed weight after recency decay. Liked titles stay taste
     * for a long time (180-day half-life, 55% floor); watched
     * titles fade faster (45-day half-life, 25% floor) so last
     * month's binge does not own Home forever. Unknown
     * timestamps ([TasteSeed.seedAtMs] = 0) never decay, and a
     * future timestamp counts as now, never as a boost.
     */
    fun effectiveSeedWeight(seed: TasteSeed, nowMs: Long): Double {
        if (seed.weight.isNaN() || seed.weight <= 0.0) return 0.0
        if (seed.seedAtMs <= 0L || nowMs <= 0L) return seed.weight
        val ageDays = (nowMs - seed.seedAtMs).coerceAtLeast(0L) /
            86_400_000.0
        val (halfLifeDays, floor) = when (seedSource(seed)) {
            SeedSource.LIKED -> 180.0 to 0.55
            SeedSource.WATCHED -> 45.0 to 0.25
            SeedSource.OTHER -> 90.0 to 0.40
        }
        val decay = floor + (1.0 - floor) *
            Math.pow(0.5, ageDays / halfLifeDays)
        return seed.weight * decay
    }

    private fun sourceRank(source: SeedSource): Int = when (source) {
        SeedSource.LIKED -> 0
        SeedSource.WATCHED -> 1
        SeedSource.OTHER -> 2
    }

    private data class MergedSeed(val seed: TasteSeed, val index: Int)

    /**
     * Merge duplicate seeds of one title (liked AND watched, or
     * quality copies in history): one seed, strongest source
     * wins the identity, blank metadata is filled from the
     * duplicate, weight is the max — never the sum, so one title
     * cannot double-count its genres/cast. Returned seeds carry
     * their effective (decayed) weight and seedAtMs = 0.
     * Live seeds are dropped: a channel is not movie/series taste.
     */
    private fun mergeSeeds(
        seeds: List<TasteSeed>,
        nowMs: Long,
        applyDecay: Boolean,
    ): List<MergedSeed> {
        val byKey = LinkedHashMap<String, MergedSeed>()
        seeds.forEachIndexed { index, raw ->
            if (raw.type == ContentType.LIVE) return@forEachIndexed
            val weight = if (applyDecay) {
                effectiveSeedWeight(raw, nowMs)
            } else if (raw.weight.isNaN()) {
                0.0
            } else {
                raw.weight.coerceAtLeast(0.0)
            }
            if (weight <= 0.0) return@forEachIndexed
            val normalized = raw.copy(
                weight = weight, seedAtMs = 0L, source = seedSource(raw),
            )
            val key = raw.itemKey.ifBlank {
                "${raw.type}|${cleanTitle(raw.name).lowercase()}"
            }
            val existing = byKey[key]
            if (existing == null) {
                byKey[key] = MergedSeed(normalized, index)
            } else {
                val keepNew = sourceRank(normalized.source) <
                    sourceRank(existing.seed.source) ||
                    (normalized.source == existing.seed.source &&
                        normalized.weight > existing.seed.weight)
                val primary = if (keepNew) normalized else existing.seed
                val secondary = if (keepNew) existing.seed else normalized
                byKey[key] = MergedSeed(
                    primary.copy(
                        genre = primary.genre.ifBlank { secondary.genre },
                        cast = primary.cast.ifBlank { secondary.cast },
                        director = primary.director
                            .ifBlank { secondary.director },
                        categoryId = primary.categoryId
                            .ifBlank { secondary.categoryId },
                        itemKey = primary.itemKey
                            .ifBlank { secondary.itemKey },
                        weight = maxOf(primary.weight, secondary.weight),
                        reasonPrefix = primary.reasonPrefix
                            .ifBlank { secondary.reasonPrefix },
                    ),
                    minOf(index, existing.index),
                )
            }
        }
        return byKey.values.toList()
    }

    /**
     * Seed budget for recommendations / rows: duplicates merged,
     * then per-source caps so a long watch history cannot crowd
     * out liked titles (or vice versa). Selection is by
     * effective weight, then input order (callers pass most
     * recent first); the result is liked, then watched, then
     * other, each strongest first. Weights are effective at
     * [nowMs] with seedAtMs cleared, so re-budgeting is stable.
     */
    fun budgetSeeds(
        seeds: List<TasteSeed>,
        maxLiked: Int = 12,
        maxWatched: Int = 18,
        maxOther: Int = 10,
        nowMs: Long = System.currentTimeMillis(),
    ): List<TasteSeed> {
        if (seeds.isEmpty()) return emptyList()
        val caps = mapOf(
            SeedSource.LIKED to maxLiked.coerceAtLeast(0),
            SeedSource.WATCHED to maxWatched.coerceAtLeast(0),
            SeedSource.OTHER to maxOther.coerceAtLeast(0),
        )
        return mergeSeeds(seeds, nowMs, applyDecay = true)
            .groupBy { it.seed.source }
            .entries
            .sortedBy { sourceRank(it.key) }
            .flatMap { (source, group) ->
                group.sortedWith(
                    compareByDescending<MergedSeed> { it.seed.weight }
                        .thenBy { it.index },
                ).take(caps[source] ?: 0).map { it.seed }
            }
    }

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
        nowMs: Long = System.currentTimeMillis(),
        // v1.2.227 audit B: Home person rows collect their
        // matches inside this same pool pass instead of
        // re-scanning the ~60k pool once per candidate name.
        // Invoked for every non-Live candidate before the
        // recommendation gates; never affects scoring/order.
        candidateTap: ((StreamItem) -> Unit)? = null,
    ): List<ExplainedItem> {
        if (positiveSeeds.isEmpty() || pool.isEmpty() || limit <= 0) {
            return emptyList()
        }
        // Seed budget: duplicates merged, liked/watched capped
        // separately, recency decay applied. A title with a
        // negative signal is never also a positive seed (stale
        // liked + newer Not-for-me), and seed titles themselves
        // are excluded even if the caller forgot to.
        val negativeKeys = negativeSeeds.map { it.itemKey }
            .filter { it.isNotBlank() }.toSet()
        val budgetedPositive = budgetSeeds(
            positiveSeeds.filter { it.itemKey !in negativeKeys },
            nowMs = nowMs,
        )
        if (budgetedPositive.isEmpty()) return emptyList()
        val budgetedNegative = mergeSeeds(
            negativeSeeds, nowMs, applyDecay = false,
        ).sortedWith(
            compareByDescending<MergedSeed> { it.seed.weight }
                .thenBy { it.index },
        ).take(24).map { it.seed }
        val effectiveExcludeKeys = excludeKeys +
            budgetedPositive.map { it.itemKey }
                .filter { it.isNotBlank() }
        // Actual Home path seed exclusion: exact itemKey
        // only removed the seed copy; provider copies of
        // Rings scored highest and filled Because-you-liked.
        // Exclude every candidate with a seed visible title.
        val seedVisibleKeys = budgetedPositive.map {
            "${it.type}|${CatalogQuery.visibleTitleKey(it.name)}"
        }.filter { !it.endsWith("|") }.toSet()
        val genreWeight = HashMap<String, Double>()
        val castWeight = HashMap<String, Double>()
        val directorWeight = HashMap<String, Double>()
        val categoryWeight = HashMap<String, Double>()
        var vodWeight = 0.0
        var seriesWeight = 0.0
        // Seed feature sets are computed once and shared by the
        // weight absorb below and by reason picking (previously the
        // positive seeds were parsed twice). Addition order into
        // the weight maps is unchanged.
        data class SeedFeatures(
            val seed: TasteSeed,
            val genres: Set<String>,
            val cast: Set<String>,
            val directors: Set<String>,
            val cleanedName: String,
        )
        val seedFeatures = budgetedPositive.map { seed ->
            SeedFeatures(
                seed, genreKeys(seed.genre),
                peopleKeys(seed.cast), peopleKeys(seed.director),
                cleanTitle(seed.name),
            )
        }
        fun absorb(
            seed: TasteSeed,
            sign: Double,
            genres: Set<String>,
            cast: Set<String>,
            directors: Set<String>,
        ) {
            val w = seed.weight * sign
            genres.forEachIndexed { index, genre ->
                val gw = if (index == 0) w * 2.0 else w
                genreWeight[genre] = (genreWeight[genre] ?: 0.0) + gw
            }
            cast.forEach {
                castWeight[it] = (castWeight[it] ?: 0.0) + w
            }
            directors.forEach {
                directorWeight[it] = (directorWeight[it] ?: 0.0) + w
            }
            if (seed.categoryId.isNotBlank()) {
                // Type-scoped: Movies "1" must not pull Series "1".
                val key = categoryKey(seed.type, seed.categoryId)
                categoryWeight[key] = (categoryWeight[key] ?: 0.0) + w
            }
            if (sign > 0) {
                if (seed.type == ContentType.VOD) vodWeight += w
                else if (seed.type == ContentType.SERIES) seriesWeight += w
            }
        }
        seedFeatures.forEach {
            absorb(it.seed, 1.0, it.genres, it.cast, it.directors)
        }
        // Negative signals push harder than one positive seed pulls:
        // "Not for me" on a horror title should clear horror out.
        budgetedNegative.forEach { seed ->
            absorb(
                seed, -1.6, genreKeys(seed.genre),
                peopleKeys(seed.cast), peopleKeys(seed.director),
            )
        }
        // Upper bounds on what cast/director parsing could add, for
        // the exact gates below (a candidate's cast score can never
        // exceed the sum of the positive cast weights, likewise
        // directors). Cast/director-only matches still qualify —
        // the gate only skips parsing when the outcome cannot
        // change, never on genre alone.
        val maxCastScore = castWeight.values.filter { it > 0.0 }.sum() * 2.0
        val maxDirectorScore =
            directorWeight.values.filter { it > 0.0 }.sum() * 3.0

        // Bounded top selection: only the first limit*3 of the old
        // full sort were ever used (dedupe, then take limit), so
        // keep exactly those, in exactly that order (score desc,
        // rating desc, name asc, pool order on a full tie — the
        // old stable sort's order), instead of scoring, reasoning
        // about and sorting every qualifying title in the pool.
        val keep = if (limit > Int.MAX_VALUE / 3) Int.MAX_VALUE else limit * 3
        class Scored(
            val item: StreamItem,
            val score: Double,
            val rating: Double,
            val bestGenre: String?,
            var nameLower: String? = null,
        ) {
            fun lower(): String =
                nameLower ?: item.name.lowercase().also { nameLower = it }
        }
        val top = ArrayList<Scored>(minOf(keep, 1024) + 1)
        fun offer(item: StreamItem, score: Double, rating: Double, bestGenre: String?) {
            var nameLower: String? = null
            fun lower(): String =
                nameLower ?: item.name.lowercase().also { nameLower = it }
            if (top.size >= keep) {
                val worst = top.last()
                if (score < worst.score) return
                if (score == worst.score) {
                    if (rating < worst.rating) return
                    // Full tie: the later pool entry ranks after.
                    if (rating == worst.rating && lower() >= worst.lower()) return
                }
            }
            var insertAt = top.size
            for (index in top.indices) {
                val existing = top[index]
                val before = when {
                    score != existing.score -> score > existing.score
                    rating != existing.rating -> rating > existing.rating
                    else -> lower() < existing.lower()
                }
                if (before) { insertAt = index; break }
            }
            top.add(insertAt, Scored(item, score, rating, bestGenre, nameLower))
            if (top.size > keep) top.removeAt(top.lastIndex)
        }

        var scanned = 0
        for (candidate in pool) {
            if (++scanned % 512 == 0 && !shouldContinue()) return emptyList()
            if (candidate.type == ContentType.LIVE) continue
            candidateTap?.invoke(candidate)
            val key = Taste.itemKey(candidate)
            if (key in effectiveExcludeKeys) continue
            if ("${candidate.type}|" +
                CatalogQuery.visibleTitleKey(candidate.name) in
                seedVisibleKeys
            ) continue
            if (!Visibility.isVisible(candidate, hideAdult, hiddenKeys)) continue
            val candGenres = genreKeys(candidate.genre)
            var genreScore = 0.0
            var bestGenre: String? = null
            var bestGenreScore = 0.0
            for (genre in candGenres) {
                val gw = genreWeight[genre] ?: 0.0
                genreScore += gw * 6.0
                if (gw > bestGenreScore) {
                    bestGenreScore = gw
                    bestGenre = genre
                }
            }
            val categoryScore = (categoryWeight[
                categoryKey(candidate.type, candidate.categoryId)
            ] ?: 0.0) * 1.5
            // Genre/category gate before cast/director parsing: with
            // no positive genre or category match and no positive
            // cast/director weight anywhere, parsing cannot make
            // this candidate qualify. Likewise when even the best
            // possible cast/director contribution cannot lift the
            // pre-bonus score above zero (the old score <= 0 cut).
            if (bestGenre == null && categoryScore <= 0.0 &&
                maxCastScore <= 0.0 && maxDirectorScore <= 0.0
            ) continue
            if (genreScore + maxCastScore + maxDirectorScore +
                categoryScore < -1e-6
            ) continue
            val typeBonus = if (candidate.type == ContentType.VOD) {
                vodWeight * 0.5
            } else {
                seriesWeight * 0.5
            }
            var rating: Double? = null
            if (top.size >= keep) {
                // Floor gate: even with every positive cast/director
                // weight, this candidate cannot reach the current
                // last finalist, so skip the parse entirely. The
                // margin keeps float summation order from mattering;
                // anything near the floor is parsed and checked
                // exactly in offer().
                val knownRating = CatalogQuery.knownRating(candidate)
                rating = knownRating
                val ratingBonus =
                    if (knownRating > 0) knownRating * 0.4 else 0.0
                val upper = genreScore + maxCastScore + maxDirectorScore +
                    categoryScore + typeBonus + ratingBonus
                val floor = top.last().score
                if (upper < floor - 1e-6 - kotlin.math.abs(floor) * 1e-12) {
                    continue
                }
            }
            val candCast = if (castWeight.isEmpty() || candidate.cast.isBlank()) {
                emptySet()
            } else peopleKeys(candidate.cast)
            val castScore = candCast.sumOf { (castWeight[it] ?: 0.0) * 2.0 }
            val candDirectors =
                if (directorWeight.isEmpty() || candidate.director.isBlank()) {
                    emptySet()
                } else peopleKeys(candidate.director)
            val directorScore =
                candDirectors.sumOf { (directorWeight[it] ?: 0.0) * 3.0 }
            // A real taste match is required: genre, cast, director or
            // (weakly) category. Rating/type alone never qualifies.
            if (bestGenre == null && castScore <= 0.0 &&
                directorScore <= 0.0 && categoryScore <= 0.0
            ) continue
            var score = genreScore
            score += castScore + directorScore + categoryScore
            if (score <= 0.0) continue
            score += typeBonus
            val known = rating ?: CatalogQuery.knownRating(candidate)
            if (known > 0) score += known * 0.4
            offer(candidate, score, known, bestGenre)
        }
        if (!shouldContinue()) return emptyList()

        // Reasons are built only for the finalists now (previously
        // every qualifying title paid the seed-intersection loop).
        // Same strongest-seed picking and wording as before.
        fun reasonFor(scored: Scored): String {
            val candidate = scored.item
            val candGenres = genreKeys(candidate.genre)
            val candCast = if (castWeight.isEmpty() || candidate.cast.isBlank()) {
                emptySet()
            } else peopleKeys(candidate.cast)
            val candDirectors =
                if (directorWeight.isEmpty() || candidate.director.isBlank()) {
                    emptySet()
                } else peopleKeys(candidate.director)
            var reason: String? = null
            var reasonScore = 0.0
            for (features in seedFeatures) {
                var sharedCast = 0
                for (person in candCast) if (person in features.cast) sharedCast++
                var sharedDirector = 0
                for (person in candDirectors) {
                    if (person in features.directors) sharedDirector++
                }
                var sharedGenreCount = 0
                var firstSharedGenre: String? = null
                for (genre in candGenres) {
                    if (genre in features.genres) {
                        sharedGenreCount++
                        if (firstSharedGenre == null) firstSharedGenre = genre
                    }
                }
                val seedScore = sharedCast * 3.0 + sharedDirector * 3.0 +
                    sharedGenreCount * 2.0 +
                    if (candidate.categoryId.isNotBlank() &&
                        candidate.type == features.seed.type &&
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
                        firstSharedGenre != null ->
                            displayGenre(firstSharedGenre)
                        else -> null
                    }
                    reason = features.seed.reasonPrefix + " " +
                        features.cleanedName +
                        (detail?.let { " · $it" } ?: "")
                }
            }
            return reason ?: scored.bestGenre?.let {
                "More ${displayGenre(it)} for you"
            } ?: "From a category you watch"
        }
        // Dedupe quality copies among finalists, keeping the reason
        // of the surviving copy.
        val reasonByKey = top.associate {
            Taste.itemKey(it.item) to reasonFor(it)
        }
        return CatalogQuery.dedupeByTitle(
            top.map { it.item },
        ).take(limit).map { item ->
            ExplainedItem(
                item,
                reasonByKey[Taste.itemKey(item)] ?: "Recommended for you",
            )
        }
    }

    /** Home recommendations + personalized rows, one result. */
    data class HomeDiscovery(
        val recommendations: List<ExplainedItem> = emptyList(),
        val personalizedRows: List<Pair<String, List<ExplainedItem>>> =
            emptyList(),
    )

    /**
     * Home discovery in ONE pool pass (v1.2.227 audit B).
     * Previously HomeScreen ran recommendations in one
     * produceState, then a second produceState that copied/
     * filtered the whole ~60k pool and re-scanned it once per
     * candidate actor/director name (up to 12 full scans with
     * cast parsing), ungated, rerunning on every return from a
     * title — the top cold-scroll competitor. Output is
     * unchanged: same recommendation row, same Because /
     * More from / Directed by / Continue the franchise rows,
     * same titles, minimums, caps and cross-row dedupe order.
     * Person matches are collected via the recommendation
     * pass's candidate tap, bounded per name; call off-main,
     * gated by the caller, cached by [HomeDiscoveryCache].
     *
     * [actorNames]/[directorNames] are the candidate names in
     * priority order (first with >= 4 deduped matches wins,
     * exactly as before). [franchise] is (seed, cached
     * franchise titles) pairs in priority order — no network.
     */
    fun homeDiscovery(
        positiveSeeds: List<TasteSeed>,
        negativeSeeds: List<TasteSeed> = emptyList(),
        pool: List<StreamItem>,
        excludeKeys: Set<String> = emptySet(),
        hideAdult: Boolean = false,
        hiddenKeys: Set<String> = emptySet(),
        actorNames: List<String> = emptyList(),
        directorNames: List<String> = emptyList(),
        franchise: List<Pair<StreamItem, List<StreamItem>>> = emptyList(),
        shouldContinue: () -> Boolean = { true },
        nowMs: Long = System.currentTimeMillis(),
    ): HomeDiscovery {
        if (pool.isEmpty()) return HomeDiscovery()
        // Bounded buckets: enough headroom for cross-row
        // dedupe + quality-copy collapse to still fill 18.
        val bucketCap = 90
        val seedVisibleKeys = positiveSeeds.map {
            "${it.type}|" + CatalogQuery.visibleTitleKey(it.name)
        }.toSet()
        class Bucket(val display: String) {
            val items = ArrayList<StreamItem>()
            val full get() = items.size >= bucketCap
        }
        fun buckets(names: List<String>): List<Pair<String, Bucket>> =
            names.distinctBy { CatalogQuery.personKey(it) }
                .take(6)
                .mapNotNull { name ->
                    val key = CatalogQuery.personKey(name)
                    if (key.isBlank()) null else key to Bucket(name)
                }
        val actorBuckets = buckets(actorNames)
        val directorBuckets = buckets(directorNames)
        fun collect(candidate: StreamItem) {
            if (actorBuckets.all { it.second.full } &&
                directorBuckets.all { it.second.full }
            ) return
            if (Taste.itemKey(candidate) in excludeKeys) return
            if ("${candidate.type}|" +
                CatalogQuery.visibleTitleKey(candidate.name) in
                seedVisibleKeys
            ) return
            if (!Visibility.isVisible(candidate, hideAdult, hiddenKeys)) {
                return
            }
            if (actorBuckets.any { !it.second.full } &&
                candidate.cast.isNotBlank()
            ) {
                val keys = CatalogQuery.parseCastNames(candidate.cast)
                    .map { CatalogQuery.personKey(it) }.toSet()
                for ((key, bucket) in actorBuckets) {
                    if (!bucket.full && key in keys) {
                        bucket.items += candidate
                    }
                }
            }
            if (directorBuckets.any { !it.second.full } &&
                candidate.director.isNotBlank()
            ) {
                val keys =
                    CatalogQuery.parseCastNames(candidate.director)
                        .map { CatalogQuery.personKey(it) }.toSet()
                for ((key, bucket) in directorBuckets) {
                    if (!bucket.full && key in keys) {
                        bucket.items += candidate
                    }
                }
            }
        }
        val recommendations = recommendationsExplained(
            positiveSeeds = positiveSeeds,
            negativeSeeds = negativeSeeds,
            pool = pool,
            excludeKeys = excludeKeys,
            hideAdult = hideAdult,
            hiddenKeys = hiddenKeys,
            shouldContinue = shouldContinue,
            nowMs = nowMs,
            candidateTap = ::collect,
        )
        if (!shouldContinue()) return HomeDiscovery()
        // No positive seeds / all budgeted out: the tap never
        // ran, but person rows may still exist (old behaviour).
        if (recommendations.isEmpty() &&
            actorBuckets.all { it.second.items.isEmpty() } &&
            directorBuckets.all { it.second.items.isEmpty() } &&
            (actorBuckets.isNotEmpty() || directorBuckets.isNotEmpty())
        ) {
            var scanned = 0
            for (candidate in pool) {
                if (++scanned % 512 == 0 && !shouldContinue()) {
                    return HomeDiscovery()
                }
                if (candidate.type != ContentType.LIVE) {
                    collect(candidate)
                }
            }
        }
        val used = recommendations.map { Taste.itemKey(it.item) }
            .toMutableSet()
        val rows = mutableListOf<Pair<String, List<ExplainedItem>>>()
        recommendations.groupBy { it.reason.substringBefore(" ·") }
            .entries.filter {
                it.key.startsWith("Because you") && it.value.size >= 4
            }
            .sortedByDescending { it.value.size }.take(1)
            .forEach { entry ->
                val seedName = entry.key
                    .removePrefix("Because you liked ")
                    .removePrefix("Because you watched ")
                val seedKey =
                    CatalogQuery.visibleTitleKey(seedName)
                rows += entry.key to entry.value.filter {
                    CatalogQuery.visibleTitleKey(it.item.name) !=
                        seedKey
                }.take(18)
            }
        fun personRow(
            titlePrefix: String,
            buckets: List<Pair<String, Bucket>>,
        ) {
            for ((_, bucket) in buckets) {
                val matches = CatalogQuery.dedupeByTitle(
                    bucket.items.filter {
                        Taste.itemKey(it) !in used
                    },
                ).take(18)
                if (matches.size >= 4) {
                    val title = "$titlePrefix ${bucket.display}"
                    rows += title to matches.map {
                        ExplainedItem(it, title)
                    }
                    used += matches.map { Taste.itemKey(it) }
                    return
                }
            }
        }
        personRow("More from", actorBuckets)
        personRow("Directed by", directorBuckets)
        for ((seed, titles) in franchise) {
            val franchiseSeedKey = "${seed.type}|" +
                CatalogQuery.visibleTitleKey(seed.name)
            val eligible = titles.filter { item ->
                "${item.type}|" +
                    CatalogQuery.visibleTitleKey(item.name) !in
                    seedVisibleKeys &&
                    "${item.type}|" +
                        CatalogQuery.visibleTitleKey(item.name) !=
                        franchiseSeedKey &&
                    Taste.itemKey(item) !in excludeKeys &&
                    Taste.itemKey(item) !in used &&
                    Visibility.isVisible(item, hideAdult, hiddenKeys)
            }
            val deduped = CatalogQuery.dedupeByTitle(eligible).take(18)
            if (deduped.size >= 3) {
                rows += "Continue the franchise" to deduped.map {
                    ExplainedItem(
                        it,
                        "From the ${cleanTitle(seed.name)} franchise",
                    )
                }
                break
            }
        }
        return HomeDiscovery(recommendations, rows.take(4))
    }

    /** Strip quality/year tags for a readable reason title. */
    fun cleanTitle(name: String): String {
        val cleaned = name
            .replace(bracketTagRegex, " ")
            .replace(qualityTagRegex, " ")
            .replace(whitespaceRegex, " ")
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
     *
     * Franchise titles belong to the franchise row, not here:
     * pass [franchiseKeys] (MediumLater.franchiseKeys, metadata
     * aware) for exact exclusion, and/or
     * [excludeFranchiseSiblings] for the cheap title-core check
     * when no franchise row was computed. [excludeKeys] drops
     * any other already-shown titles. [categoryNames] may be
     * type-scoped ([categoryNamesByType]) or legacy id-only.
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
        franchiseKeys: Set<String> = emptySet(),
        excludeKeys: Set<String> = emptySet(),
        excludeFranchiseSiblings: Boolean = false,
    ): List<ExplainedItem> {
        if (item.type == ContentType.LIVE || pool.isEmpty() || limit <= 0) {
            return emptyList()
        }
        val itemIdentity = identityKey(item)
        // Cheap prefilter for the sibling check: only names
        // carrying the franchise core's first token are tokenised.
        val franchiseHead = if (excludeFranchiseSiblings) {
            MediumLater.franchiseTokens(item.name).firstOrNull()
        } else {
            null
        }
        fun allowed(candidate: StreamItem): Boolean {
            if (candidate.type != item.type) return false
            if (candidate.id == item.id) return false
            val candidateKey = Taste.itemKey(candidate)
            if (candidateKey in franchiseKeys ||
                candidateKey in excludeKeys
            ) return false
            if (franchiseHead != null &&
                candidate.name.contains(franchiseHead, ignoreCase = true) &&
                MediumLater.isFranchiseSibling(item.name, candidate.name)
            ) return false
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
            // Category genre keys once per distinct category, not
            // once per candidate: genreKeysInText scans every genre
            // alias against the category name, and a pool shares a
            // handful of categories across tens of thousands of rows.
            val categoryGenreKeys = HashMap<String, Set<String>>()
            fun categoryGenres(categoryId: String): Set<String> =
                categoryGenreKeys.getOrPut(categoryId) {
                    // Pool is this item's type; scoped name wins
                    // over a legacy id-only entry for the other type.
                    CatalogQuery.genreKeysInText(
                        categoryNames[categoryKey(item.type, categoryId)]
                            ?: categoryNames[categoryId].orEmpty(),
                    )
                }
            val itemGenres = genreKeys(item.genre) +
                categoryGenres(item.categoryId)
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
                // Shared-genre count over the union of the title's
                // own genres and its category's, without building
                // the union/intersection sets per candidate.
                val ownGenres = genreKeys(candidate.genre)
                var sharedGenres = 0
                for (genre in ownGenres) {
                    if (genre in itemGenres) sharedGenres++
                }
                for (genre in categoryGenres(candidate.categoryId)) {
                    if (genre !in ownGenres && genre in itemGenres) {
                        sharedGenres++
                    }
                }
                score += sharedGenres * 25.0
                if (itemCast.isNotEmpty() && candidate.cast.isNotBlank()) {
                    score += peopleKeys(candidate.cast)
                        .count { it in itemCast } * 12.0
                }
                if (itemDirectors.isNotEmpty() &&
                    candidate.director.isNotBlank()
                ) {
                    score += peopleKeys(candidate.director)
                        .count { it in itemDirectors } * 12.0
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
            val category = categoryNameFor(categoryNames, item).trim()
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

    // ------------------------------------------------- discovery rows

    /** Identity keys for cross-row dedupe: canonical/title + title probe. */
    private fun rowIdentityKeys(item: StreamItem): Set<String> = setOf(
        identityKey(item),
        "${item.type}|${CatalogQuery.titleKey(item.name).ifBlank { item.id }}",
    )

    private fun dedupeExplained(
        items: List<ExplainedItem>,
    ): List<ExplainedItem> {
        if (items.size < 2) return items
        val reasonByKey = items.associate {
            Taste.itemKey(it.item) to it.reason
        }
        return CatalogQuery.dedupeByTitle(items.map { it.item }).map {
            ExplainedItem(
                it,
                reasonByKey[Taste.itemKey(it)] ?: "Recommended for you",
            )
        }
    }

    /**
     * Cross-row assembly: rows are taken in the order given
     * (priority order — earlier rows claim their titles first),
     * quality copies collapse inside a row, a title (identity +
     * compatible year, so remakes stay) appears in at most one
     * row, and rows left thinner than the minimum are dropped
     * WITHOUT claiming their titles, so later rows can still use
     * them. [alreadyShown] titles (Continue, My List, Top 10…)
     * are claimed before every row. Item order inside a row is
     * preserved. Pure; row lists are small.
     */
    fun assembleRows(
        rows: List<DiscoveryRow>,
        minItemsPerRow: Int = 6,
        itemsPerRow: Int = 18,
        franchiseMinItems: Int = 2,
        alreadyShown: List<StreamItem> = emptyList(),
    ): List<DiscoveryRow> {
        if (rows.isEmpty() || itemsPerRow <= 0) return emptyList()
        val seen = ArrayList<Pair<Set<String>, Int?>>()
        fun claim(item: StreamItem) {
            seen += rowIdentityKeys(item) to CatalogQuery.yearOf(item)
        }
        fun isSeen(item: StreamItem): Boolean {
            val keys = rowIdentityKeys(item)
            val year = CatalogQuery.yearOf(item)
            return seen.any { (seenKeys, seenYear) ->
                keys.any { it in seenKeys } &&
                    yearsCompatible(seenYear, year)
            }
        }
        alreadyShown.forEach(::claim)
        val out = ArrayList<DiscoveryRow>(rows.size)
        for (row in rows) {
            val minItems = if (row.kind == DiscoveryRowKind.FRANCHISE) {
                franchiseMinItems
            } else {
                minItemsPerRow
            }.coerceIn(1, itemsPerRow)
            val items = dedupeExplained(row.items)
                .filter { !isSeen(it.item) }
                .take(itemsPerRow)
            if (items.size < minItems) continue
            items.forEach { claim(it.item) }
            out += row.copy(items = items)
        }
        return out
    }

    /**
     * Discovery row engine (item 9): distinct "Because you
     * liked X" / "Because you watched Y" seed rows, plus taste
     * genre, actor, director and franchise rows, in ONE bounded
     * pool pass (candidate genre/cast/director parsed once and
     * scored against every row), then cross-row dedupe with
     * minimum row sizes via [assembleRows].
     *
     * Seeds are budgeted first ([budgetSeeds]: duplicates
     * merged, per-source caps, recency decay); seed rows pick
     * distinct titles AND distinct franchise cores, so Dune and
     * Dune: Part Two never produce twin rows. Actor/director/
     * genre rows need support from a liked seed or at least two
     * seeds, so one watched title cannot invent a person row.
     * Hidden / Not-for-me ([tasteByKey]), [excludeKeys], seed
     * titles, adult/hidden-category visibility and negative-seed
     * features are all honoured. Category matching is
     * type-scoped. Call off-main; posters keep the previous rows.
     *
     * Franchise: pass [franchiseItems] precomputed (release
     * order, e.g. MediumLater.franchiseTitles) to avoid a second
     * pool scan, or [franchiseSeedItem] alone and it is computed
     * here. When a franchise row exists its siblings are kept
     * out of the Because rows; the franchise row claims its
     * titles first, then rows display liked, watched, franchise,
     * actor, director, genre.
     */
    fun discoveryRows(
        positiveSeeds: List<TasteSeed>,
        negativeSeeds: List<TasteSeed> = emptyList(),
        pool: List<StreamItem>,
        excludeKeys: Set<String> = emptySet(),
        tasteByKey: Map<String, TasteSignal> = emptyMap(),
        hideAdult: Boolean = false,
        hiddenKeys: Set<String> = emptySet(),
        config: DiscoveryRowConfig = DiscoveryRowConfig(),
        franchiseSeedItem: StreamItem? = null,
        franchiseItems: List<StreamItem> = emptyList(),
        alreadyShown: List<StreamItem> = emptyList(),
        nowMs: Long = System.currentTimeMillis(),
        shouldContinue: () -> Boolean = { true },
    ): List<DiscoveryRow> {
        if (pool.isEmpty() || config.itemsPerRow <= 0) return emptyList()
        val negativeKeys = negativeSeeds.map { it.itemKey }
            .filter { it.isNotBlank() }.toSet()
        val budgeted = budgetSeeds(
            positiveSeeds.filter { it.itemKey !in negativeKeys },
            nowMs = nowMs,
        )
        val seedExcludeKeys = excludeKeys + negativeKeys +
            budgeted.map { it.itemKey }.filter { it.isNotBlank() }
        // Seed identity exclusion (Mohammed: Because you
        // liked Rings must not contain Rings itself):
        // exact itemKey only excluded the seed copy;
        // provider copies with different ids scored
        // highest (same genre/cast) and filled the row.
        // Exclude every candidate whose normalized title
        // matches any seed title, app-wide in discovery.
        val seedTitleKeys = budgeted
            .map { CatalogQuery.visibleTitleKey(it.name) }
            .filter { it.isNotBlank() }.toSet()

        // ---- franchise row source (precomputed wins) ----
        val franchiseSource = when {
            franchiseItems.isNotEmpty() -> franchiseItems
            franchiseSeedItem != null -> MediumLater.franchiseTitles(
                franchiseSeedItem, pool, hideAdult, hiddenKeys,
            )
            else -> emptyList()
        }
        val hasFranchise = franchiseSource.isNotEmpty()
        val franchiseRow = if (!hasFranchise) {
            null
        } else {
            val seedName = franchiseSeedItem?.name.orEmpty()
            DiscoveryRow(
                id = "franchise:" + (franchiseSeedItem
                    ?.let { Taste.itemKey(it) }
                    ?: cleanTitle(seedName).lowercase()),
                kind = DiscoveryRowKind.FRANCHISE,
                title = "Complete the franchise",
                subtitle = cleanTitle(seedName),
                items = franchiseSource
                    .filter { item ->
                        item.type != ContentType.LIVE &&
                            Taste.itemKey(item) !in seedExcludeKeys &&
                            CatalogQuery.visibleTitleKey(item.name) !in
                                seedTitleKeys &&
                            !Taste.isExcluded(item, tasteByKey) &&
                            Visibility.isVisible(
                                item, hideAdult, hiddenKeys,
                            )
                    }
                    .map { item ->
                        ExplainedItem(
                            item,
                            if (seedName.isBlank()) {
                                "Part of the franchise"
                            } else {
                                "In the ${cleanTitle(seedName)} franchise"
                            },
                        )
                    },
                seedItemKey = franchiseSeedItem
                    ?.let { Taste.itemKey(it) }.orEmpty(),
                seedName = cleanTitle(seedName),
            )
        }

        if (budgeted.isEmpty()) {
            return assembleRows(
                listOfNotNull(franchiseRow),
                config.minItemsPerRow, config.itemsPerRow,
                config.franchiseMinItems, alreadyShown,
            )
        }

        // ---- seed rows: distinct title + distinct franchise core ----
        val usedCores = HashSet<String>()
        fun pickSeedRows(source: SeedSource, max: Int): List<TasteSeed> {
            if (max <= 0) return emptyList()
            val picked = ArrayList<TasteSeed>()
            for (seed in budgeted) {
                if (seed.source != source) continue
                val core = MediumLater.franchiseTokens(seed.name)
                    .joinToString(" ")
                    .ifBlank { cleanTitle(seed.name).lowercase() }
                if (core in usedCores) continue
                usedCores += core
                picked += seed
                if (picked.size >= max) break
            }
            return picked
        }
        val likedRowSeeds = pickSeedRows(
            SeedSource.LIKED, config.maxLikedSeedRows,
        )
        val watchedRowSeeds = pickSeedRows(
            SeedSource.WATCHED, config.maxWatchedSeedRows,
        )

        // ---- taste profile aggregates (genre / actor / director) ----
        class Support(
            var score: Double = 0.0,
            var seedCount: Int = 0,
            var fromLiked: Boolean = false,
            var display: String = "",
        )
        val genreSupport = HashMap<String, Support>()
        val actorSupport = HashMap<String, Support>()
        val directorSupport = HashMap<String, Support>()
        fun support(
            map: HashMap<String, Support>,
            key: String,
            display: String,
            seed: TasteSeed,
            weight: Double,
        ) {
            val entry = map.getOrPut(key) { Support(display = display) }
            entry.score += weight
            entry.seedCount += 1
            if (seed.source == SeedSource.LIKED) entry.fromLiked = true
            if (entry.display.isBlank()) entry.display = display
        }
        for (seed in budgeted) {
            genreKeys(seed.genre).forEachIndexed { index, genre ->
                support(
                    genreSupport, genre, displayGenre(genre), seed,
                    if (index == 0) seed.weight * 2.0 else seed.weight,
                )
            }
            CatalogQuery.parseCastNames(seed.cast)
                .distinctBy { CatalogQuery.personKey(it) }
                .forEach { name ->
                    val key = CatalogQuery.personKey(name)
                    if (key.length >= 3) {
                        support(actorSupport, key, name, seed, seed.weight)
                    }
                }
            CatalogQuery.parseCastNames(seed.director)
                .distinctBy { CatalogQuery.personKey(it) }
                .forEach { name ->
                    val key = CatalogQuery.personKey(name)
                    if (key.length >= 3) {
                        support(
                            directorSupport, key, name, seed, seed.weight,
                        )
                    }
                }
        }
        fun topSupport(
            map: Map<String, Support>,
            excludeKey: String = "",
        ): Pair<String, Support>? = map.entries
            .filter { (key, entry) ->
                key != excludeKey &&
                    (entry.fromLiked || entry.seedCount >= 2)
            }
            .sortedWith(
                compareByDescending<Map.Entry<String, Support>> {
                    it.value.score
                }.thenByDescending { it.value.seedCount }
                    .thenBy { it.key },
            )
            .firstOrNull()
            ?.let { it.key to it.value }
        val genrePick = if (config.includeGenreRow) {
            topSupport(genreSupport)
        } else {
            null
        }
        val actorPick = if (config.includeActorRow) {
            topSupport(actorSupport)
        } else {
            null
        }
        val directorPick = if (config.includeDirectorRow) {
            // Same person topping both rows would duplicate.
            topSupport(directorSupport, actorPick?.first.orEmpty())
        } else {
            null
        }

        // ---- negative features (penalty, never a hard genre ban) ----
        val negativeGenres = HashSet<String>()
        val negativePeople = HashSet<String>()
        for (seed in mergeSeeds(negativeSeeds, nowMs, false)
            .map { it.seed }) {
            negativeGenres += genreKeys(seed.genre)
            negativePeople += peopleKeys(seed.cast)
            negativePeople += peopleKeys(seed.director)
        }

        // ---- row builders with bounded collectors ----
        class ScoredCandidate(
            val item: StreamItem,
            val score: Double,
            val reason: String,
        )
        val candidateOrder = compareByDescending<ScoredCandidate> {
            it.score
        }.thenByDescending { CatalogQuery.knownRating(it.item) }
            .thenByDescending { it.item.added }
            .thenBy { it.item.name.lowercase() }
        class RowBuilder(val row: DiscoveryRow, val keep: Int) {
            val candidates = ArrayList<ScoredCandidate>()
            fun offer(item: StreamItem, score: Double, reason: String) {
                if (score <= 0.0) return
                candidates += ScoredCandidate(item, score, reason)
                if (candidates.size >= keep * 4) trim()
            }
            private fun trim() {
                candidates.sortWith(candidateOrder)
                while (candidates.size > keep) {
                    candidates.removeAt(candidates.lastIndex)
                }
            }
            fun build(): DiscoveryRow {
                trim()
                return row.copy(
                    items = candidates.map {
                        ExplainedItem(it.item, it.reason)
                    },
                )
            }
        }
        val keep = config.itemsPerRow * 3

        class SeedRow(
            val seed: TasteSeed,
            val builder: RowBuilder,
            val genres: Set<String>,
            val cast: Set<String>,
            val directors: Set<String>,
            val franchiseHead: String?,
        )
        fun seedRow(seed: TasteSeed): SeedRow {
            val liked = seed.source == SeedSource.LIKED
            val clean = cleanTitle(seed.name)
            val primaryGenre = genreKeys(seed.genre).firstOrNull()
            return SeedRow(
                seed = seed,
                builder = RowBuilder(
                    DiscoveryRow(
                        id = (if (liked) "because-liked:" else
                            "because-watched:") + seed.itemKey.ifBlank {
                            clean.lowercase()
                        },
                        kind = if (liked) {
                            DiscoveryRowKind.BECAUSE_LIKED
                        } else {
                            DiscoveryRowKind.BECAUSE_WATCHED
                        },
                        title = (if (liked) {
                            "Because you liked "
                        } else {
                            "Because you watched "
                        }) + clean,
                        subtitle = primaryGenre
                            ?.let { displayGenre(it) }.orEmpty(),
                        seedItemKey = seed.itemKey,
                        seedName = clean,
                    ),
                    keep,
                ),
                genres = genreKeys(seed.genre),
                cast = peopleKeys(seed.cast),
                directors = peopleKeys(seed.director),
                franchiseHead = MediumLater.franchiseTokens(seed.name)
                    .firstOrNull(),
            )
        }
        val seedRows = (likedRowSeeds + watchedRowSeeds).map(::seedRow)
        val genreBuilder = genrePick?.let { (genre, support) ->
            RowBuilder(
                DiscoveryRow(
                    id = "taste-genre:$genre",
                    kind = DiscoveryRowKind.TASTE_GENRE,
                    title = "More ${support.display} for you",
                    subtitle = support.display,
                    genreKey = genre,
                ),
                keep,
            )
        }
        val actorBuilder = actorPick?.let { (person, support) ->
            RowBuilder(
                DiscoveryRow(
                    id = "actor:$person",
                    kind = DiscoveryRowKind.ACTOR,
                    title = "Starring ${support.display}",
                    subtitle = support.display,
                    personKey = person,
                ),
                keep,
            )
        }
        val directorBuilder = directorPick?.let { (person, support) ->
            RowBuilder(
                DiscoveryRow(
                    id = "director:$person",
                    kind = DiscoveryRowKind.DIRECTOR,
                    title = "Directed by ${support.display}",
                    subtitle = support.display,
                    personKey = person,
                ),
                keep,
            )
        }
        if (seedRows.isEmpty() && genreBuilder == null &&
            actorBuilder == null && directorBuilder == null
        ) {
            return assembleRows(
                listOfNotNull(franchiseRow),
                config.minItemsPerRow, config.itemsPerRow,
                config.franchiseMinItems, alreadyShown,
            )
        }

        // ---- one pool pass for every row ----
        var scanned = 0
        for (candidate in pool) {
            if (++scanned % 512 == 0 && !shouldContinue()) {
                return emptyList()
            }
            if (candidate.type == ContentType.LIVE) continue
            if (Taste.itemKey(candidate) in seedExcludeKeys) continue
            if (CatalogQuery.visibleTitleKey(candidate.name) in
                seedTitleKeys
            ) continue
            if (Taste.isExcluded(candidate, tasteByKey)) continue
            if (!Visibility.isVisible(candidate, hideAdult, hiddenKeys)) {
                continue
            }
            val candGenres = genreKeys(candidate.genre)
            val candCastNames = CatalogQuery.parseCastNames(candidate.cast) +
                candidate.castMembers.map { it.name }
            val candCast = candCastNames
                .map { CatalogQuery.personKey(it) }
                .filter { it.isNotBlank() }.toSet()
            val candDirectorNames =
                CatalogQuery.parseCastNames(candidate.director)
            val candDirectors = candDirectorNames
                .map { CatalogQuery.personKey(it) }
                .filter { it.isNotBlank() }.toSet()
            var penalty = 0.0
            for (genre in candGenres) {
                if (genre in negativeGenres) penalty += 8.0
            }
            for (person in candCast + candDirectors) {
                if (person in negativePeople) penalty += 6.0
            }
            var rating: Double? = null
            fun ratingBonus(): Double {
                val known = rating
                    ?: CatalogQuery.knownRating(candidate)
                        .also { rating = it }
                return if (known > 0) known * 0.4 else 0.0
            }

            for (row in seedRows) {
                val sharedGenres = candGenres.intersect(row.genres)
                val sharedCast = candCast.intersect(row.cast)
                val sharedDirectors =
                    candDirectors.intersect(row.directors)
                val sameCategory = row.seed.categoryId.isNotBlank() &&
                    candidate.type == row.seed.type &&
                    candidate.categoryId == row.seed.categoryId
                if (sharedGenres.isEmpty() && sharedCast.isEmpty() &&
                    sharedDirectors.isEmpty() && !sameCategory
                ) continue
                // Franchise siblings belong to the franchise row.
                if (hasFranchise && row.franchiseHead != null &&
                    candidate.name.contains(
                        row.franchiseHead, ignoreCase = true,
                    ) && MediumLater.isFranchiseSibling(
                        row.seed.name, candidate.name,
                    )
                ) continue
                var score = 0.0
                val primaryGenre = row.genres.firstOrNull()
                for (genre in sharedGenres) {
                    score += if (genre == primaryGenre) 12.0 else 7.0
                }
                score += minOf(sharedCast.size, 2) * 9.0
                score += minOf(sharedDirectors.size, 1) * 10.0
                if (sameCategory) score += 3.0
                if (candidate.type == row.seed.type) score += 1.5
                score += ratingBonus() - penalty
                val detail = when {
                    sharedCast.isNotEmpty() -> candCastNames.firstOrNull {
                        CatalogQuery.personKey(it) in row.cast
                    }?.let { "with $it" }
                    sharedDirectors.isNotEmpty() ->
                        candDirectorNames.firstOrNull {
                            CatalogQuery.personKey(it) in row.directors
                        }?.let { "directed by $it" }
                    sharedGenres.isNotEmpty() ->
                        displayGenre(sharedGenres.first())
                    else -> null
                }
                val prefix = if (row.seed.source == SeedSource.LIKED) {
                    "Because you liked "
                } else {
                    "Because you watched "
                }
                row.builder.offer(
                    candidate, score,
                    prefix + cleanTitle(row.seed.name) +
                        (detail?.let { " · $it" } ?: ""),
                )
            }
            if (genreBuilder != null && genrePick != null &&
                genrePick.first in candGenres
            ) {
                val primary = candGenres.firstOrNull() == genrePick.first
                genreBuilder.offer(
                    candidate,
                    (if (primary) 12.0 else 8.0) +
                        ratingBonus() - penalty,
                    "More ${genrePick.second.display} for you",
                )
            }
            if (actorBuilder != null && actorPick != null &&
                actorPick.first in candCast
            ) {
                actorBuilder.offer(
                    candidate,
                    10.0 + ratingBonus() - penalty,
                    "Starring ${actorPick.second.display}",
                )
            }
            if (directorBuilder != null && directorPick != null &&
                directorPick.first in candDirectors
            ) {
                directorBuilder.offer(
                    candidate,
                    10.0 + ratingBonus() - penalty,
                    "Directed by ${directorPick.second.display}",
                )
            }
        }
        if (!shouldContinue()) return emptyList()

        // Priority order for claiming, display order after.
        val priorityRows = listOfNotNull(franchiseRow) +
            seedRows.map { it.builder.build() } +
            listOfNotNull(
                actorBuilder?.build(), directorBuilder?.build(),
                genreBuilder?.build(),
            )
        val assembled = assembleRows(
            priorityRows,
            config.minItemsPerRow, config.itemsPerRow,
            config.franchiseMinItems, alreadyShown,
        )
        return assembled.sortedBy { it.kind.ordinal }
    }

    // ------------------------------------------------------ versions

    /** One title, every quality copy, best copy as representative. */
    data class VersionGroup(
        val representative: StreamItem,
        val versions: List<StreamItem>,
    )


    /**
     * Group quality copies of one title (same identity, compatible
     * years — remakes stay separate). Group order follows first
     * occurrence in [items] (so the caller's sort still decides
     * position); the representative is the best copy (FHD first,
     * 4K last — Mohammed's rule); versions are best-first.
     */
    fun groupVersions(
        items: List<StreamItem>,
        shouldContinue: () -> Boolean = { true },
    ): List<VersionGroup> {
        class Bucket(val identity: String, val year: Int?) {
            val members = ArrayList<StreamItem>()
        }
        val buckets = ArrayList<Bucket>()
        val byIdentity = HashMap<String, MutableList<Bucket>>()
        var scanned = 0
        for (item in items) {
            // Cooperative abort (v1.2.173): a low-priority prewarm
            // grouping yields to a tapped section; caller treats an
            // aborted empty result as retry, never as the list.
            if (++scanned % 1024 == 0 && !shouldContinue()) {
                return emptyList()
            }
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
            // Decorate-sort: qualityRank (a personKey normalization),
            // knownRating and lowercase are computed once per copy,
            // not once per comparison. Single-copy buckets (the
            // browse common case) skip the keys entirely. Same keys,
            // same stable order as the old comparator sort.
            val sorted = if (bucket.members.size == 1) {
                bucket.members
            } else {
                class Decorated(
                    val item: StreamItem,
                    val rank: Int,
                    val rating: Double,
                    val nameLower: String,
                )
                bucket.members.map {
                    Decorated(
                        it,
                        CatalogQuery.qualityRank(it.name),
                        CatalogQuery.knownRating(it),
                        it.name.lowercase(),
                    )
                }.sortedWith(
                    compareBy<Decorated> { it.rank }
                        .thenByDescending { it.rating }
                        .thenByDescending { it.item.added }
                        .thenBy { it.nameLower },
                ).map { it.item }
            }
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
    class CatalogBaseline(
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
        /** Cleared poster badges: recency must not resurrect them. */
        val suppressedBadgeKeys: Set<String> = emptySet(),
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
            // Every copy's key, not just the representative: a
            // Home/browse card showing the 4K copy must badge
            // exactly like the FHD representative (v1.2.143).
            newEpisodeSeriesKeys = updatedGroups
                .flatMap { group -> group.versions.map { Taste.itemKey(it) } }
                .toSet(),
            newTitleKeys = newGroups
                .flatMap { group -> group.versions.map { Taste.itemKey(it) } }
                .toSet(),
        )
    }

    /** How long a server `added` stamp keeps its NEW badge. */
    const val NEW_BADGE_WINDOW_SECS = 4L * 24 * 3600

    /**
     * Poster badge for one title: "NEW EP" beats "NEW".
     *
     * The catalog diff (new since last visit) is authoritative
     * when it has run, but it only exists after an in-session
     * refresh — on a fresh launch the baseline IS the current
     * catalog, the diff is empty, and every label vanished
     * (Mohammed, v1.2.142). So a recent server `added` stamp is
     * the fallback: added within [NEW_BADGE_WINDOW_SECS] badges
     * NEW, and for a series from an earlier year that stamp
     * moving means new episodes landed, so NEW EP.
     * O(1) per card; no scan, no allocation beyond the label.
     */
    fun badgeLabel(
        item: StreamItem,
        diff: CatalogDiff,
        hasExactNewEpisodes: Boolean = false,
        nowSecs: Long = System.currentTimeMillis() / 1000,
    ): String? {
        if (item.type == ContentType.LIVE) return null
        val key = Taste.itemKey(item)
        // Cleared by the chosen rules (NEW refresh/1-day, NEW EP
        // detail entry): never resurrect from recency or session
        // diff. Exact episode badges inside are separate.
        if (key in diff.suppressedBadgeKeys) return null
        return when {
            hasExactNewEpisodes ||
                key in diff.newEpisodeSeriesKeys -> "NEW EP"
            key in diff.newTitleKeys -> "NEW"
            item.added in (nowSecs - NEW_BADGE_WINDOW_SECS)..nowSecs -> {
                val year = CatalogQuery.yearOf(item)
                val currentYear = java.util.Calendar.getInstance()
                    .get(java.util.Calendar.YEAR)
                if (item.type == ContentType.SERIES &&
                    year != null && year < currentYear
                ) {
                    "NEW EP"
                } else if (
                    item.added >= nowSecs - NEW_TITLE_MAX_SECS
                ) {
                    // Fallback NEW obeys the same 1-day maximum;
                    // earned NEW in diff keys may outlive its stamp
                    // until refresh/1 day from discovery.
                    "NEW"
                } else {
                    null
                }
            }
            else -> null
        }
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

    // -------------------------------------- persisted series stamps

    /**
     * Per-profile/server series stamp baseline persisted across
     * launches. The in-session [CatalogBaseline] cannot tell, on a
     * fresh launch with no refresh, whether a current-year series'
     * recent stamp means "brand new title" or "new episode landed"
     * — both used to badge NEW. This baseline remembers every
     * series copy's last server `added` stamp plus the badge keys
     * already earned, so a known series whose stamp moves forward
     * badges NEW EP even in its release year, while a first-seen
     * title badges NEW. Seeding (first install / first launch
     * after this update) earns no badges, so nothing floods.
     */
    data class SeriesStampEntry(
        val itemKey: String,
        val added: Long,
        val identity: String,
        val year: Int?,
    )

    /** Earned poster badge: when it appeared + stamp it belongs to. */
    data class StampBadge(
        val earnedAtSecs: Long,
        val stamp: Long,
    )

    /**
     * Persisted badge state (profile/server scoped by the caller).
     *
     * Clearing rules chosen by Mohammed:
     * - NEW clears at the next catalog refresh after he has
     *   browsed ([lastBrowsedAtSecs] after the badge was earned),
     *   or after [NEW_TITLE_MAX_SECS] at most, whichever first.
     *   A background refresh before browsing must not silently
     *   clear an unseen NEW.
     * - NEW EP poster badge clears when he opens the title detail
     *   ([acknowledgeNewEpisodePoster]); exact episode badges
     *   inside the series are separate and clear only on play.
     * - [acknowledgedBadges] remembers cleared badges by stamp so
     *   the recency fallback cannot resurrect them; a later stamp
     *   move can earn a fresh badge.
     */
    data class SeriesStampBaseline(
        val catalogFetchedAt: Long = 0L,
        val entries: List<SeriesStampEntry> = emptyList(),
        val newEpisodeBadges: Map<String, StampBadge> = emptyMap(),
        val newTitleBadges: Map<String, StampBadge> = emptyMap(),
        val acknowledgedBadges: Map<String, Long> = emptyMap(),
        val lastBrowsedAtSecs: Long = 0L,
        /** fetchedAt of the exact catalog he browsed (v1.2.176).
         *  Second-granularity browse times could equal the
         *  baseline fetch second after a quick scroll/open/back/
         *  refresh, so time alone failed to prove he saw it. */
        val lastBrowsedCatalogFetchedAt: Long = 0L,
        /** Blunt browse-first proof (v1.2.177): true only after
         *  Mohammed browsed poster/detail surfaces since the last
         *  completed catalog refresh. A refresh consumes it and
         *  clears every currently-known NEW; no browse, no clear. */
        val browsedSinceLastCatalogRefresh: Boolean = false,
    ) {
        val newEpisodeKeys: Set<String> get() = newEpisodeBadges.keys
        val newTitleKeys: Set<String> get() = newTitleBadges.keys
        val suppressedBadgeKeys: Set<String>
            get() = acknowledgedBadges.keys
    }

    data class SeriesStampUpdate(
        val baseline: SeriesStampBaseline,
        val seeded: Boolean,
    ) {
        val newEpisodeKeys: Set<String> get() = baseline.newEpisodeKeys
        val newTitleKeys: Set<String> get() = baseline.newTitleKeys
        val suppressedBadgeKeys: Set<String>
            get() = baseline.suppressedBadgeKeys
    }

    const val NEW_TITLE_MAX_SECS = 24L * 60 * 60

    fun encodeSeriesStampBaseline(
        baseline: SeriesStampBaseline,
    ): String = buildString {
        append("v4\t").append(baseline.catalogFetchedAt)
            .append('\t').append(baseline.lastBrowsedAtSecs)
            .append('\t')
            .append(baseline.lastBrowsedCatalogFetchedAt)
            .append('\t')
            .append(
                if (baseline.browsedSinceLastCatalogRefresh) "1"
                else "0",
            )
        for (entry in baseline.entries) {
            append("\nS\t").append(entry.itemKey)
                .append('\t').append(entry.added)
                .append('\t').append(entry.year?.toString().orEmpty())
                .append('\t').append(entry.identity)
        }
        for ((key, badge) in baseline.newEpisodeBadges.toSortedMap()) {
            append("\nE\t").append(key)
                .append('\t').append(badge.earnedAtSecs)
                .append('\t').append(badge.stamp)
        }
        for ((key, badge) in baseline.newTitleBadges.toSortedMap()) {
            append("\nN\t").append(key)
                .append('\t').append(badge.earnedAtSecs)
                .append('\t').append(badge.stamp)
        }
        for ((key, stamp) in baseline.acknowledgedBadges.toSortedMap()) {
            append("\nA\t").append(key).append('\t').append(stamp)
        }
    }

    fun decodeSeriesStampBaseline(
        raw: String?,
    ): SeriesStampBaseline? {
        if (raw.isNullOrBlank()) return null
        val lines = raw.lineSequence().iterator()
        if (!lines.hasNext()) return null
        val header = lines.next().split('\t')
        if (header.size !in 2..5 ||
            header[0] !in setOf("v1", "v2", "v3", "v4")
        ) {
            return null
        }
        val fetchedAt = header[1].toLongOrNull() ?: return null
        val lastBrowsed = header.getOrNull(2)?.toLongOrNull() ?: 0L
        val lastBrowsedCatalog =
            header.getOrNull(3)?.toLongOrNull() ?: 0L
        val browsedSinceRefresh = header.getOrNull(4) == "1"
        val entries = ArrayList<SeriesStampEntry>()
        val episodeBadges = HashMap<String, StampBadge>()
        val titleBadges = HashMap<String, StampBadge>()
        val acknowledged = HashMap<String, Long>()
        while (lines.hasNext()) {
            val parts = lines.next().split('\t', limit = 5)
            when (parts.firstOrNull()) {
                "S" -> {
                    if (parts.size != 5) continue
                    val added = parts[2].toLongOrNull() ?: continue
                    entries.add(
                        SeriesStampEntry(
                            itemKey = parts[1],
                            added = added,
                            identity = parts[4],
                            year = parts[3].toIntOrNull(),
                        )
                    )
                }
                "E", "N" -> {
                    val key = parts.getOrNull(1) ?: continue
                    val badge = StampBadge(
                        earnedAtSecs = parts.getOrNull(2)
                            ?.toLongOrNull() ?: fetchedAt / 1000,
                        stamp = parts.getOrNull(3)
                            ?.toLongOrNull() ?: 0L,
                    )
                    if (parts[0] == "E") episodeBadges[key] = badge
                    else titleBadges[key] = badge
                }
                "A" -> {
                    val key = parts.getOrNull(1) ?: continue
                    acknowledged[key] =
                        parts.getOrNull(2)?.toLongOrNull() ?: 0L
                }
            }
        }
        return SeriesStampBaseline(
            catalogFetchedAt = fetchedAt,
            entries = entries,
            newEpisodeBadges = episodeBadges,
            newTitleBadges = titleBadges,
            acknowledgedBadges = acknowledged,
            lastBrowsedAtSecs = lastBrowsed,
            lastBrowsedCatalogFetchedAt = lastBrowsedCatalog,
            browsedSinceLastCatalogRefresh = browsedSinceRefresh,
        )
    }

    /** Record that Mohammed browsed poster/detail surfaces. */
    fun markCatalogBrowsed(
        baseline: SeriesStampBaseline,
        nowSecs: Long,
        catalogFetchedAt: Long = 0L,
    ): SeriesStampBaseline = baseline.copy(
        lastBrowsedAtSecs = maxOf(nowSecs, baseline.lastBrowsedAtSecs),
        lastBrowsedCatalogFetchedAt =
            if (catalogFetchedAt != 0L) catalogFetchedAt
            else baseline.lastBrowsedCatalogFetchedAt,
        browsedSinceLastCatalogRefresh = true,
    )

    /**
     * Opening a series detail clears its NEW EP *poster* badge for
     * every quality copy. Exact episode badges are untouched.
     * Returns the updated baseline plus the cleared item keys.
     */
    fun acknowledgeNewEpisodePoster(
        baseline: SeriesStampBaseline,
        item: StreamItem,
    ): Pair<SeriesStampBaseline, Set<String>> {
        if (item.type != ContentType.SERIES) return baseline to emptySet()
        val identity = identityKey(item)
        val year = CatalogQuery.yearOf(item)
        val groupEntries = baseline.entries.filter {
            it.identity == identity && yearsCompatible(it.year, year)
        }
        val keys = if (groupEntries.isEmpty()) {
            setOf(Taste.itemKey(item))
        } else groupEntries.map { it.itemKey }.toSet()
        val stampByKey = groupEntries.associate { it.itemKey to it.added }
        val acknowledged = baseline.acknowledgedBadges.toMutableMap()
        for (key in keys) {
            acknowledged[key] = maxOf(
                acknowledged[key] ?: 0L,
                stampByKey[key] ?: item.added,
            )
        }
        return baseline.copy(
            newEpisodeBadges = baseline.newEpisodeBadges - keys,
            acknowledgedBadges = acknowledged,
        ) to keys
    }

    /** Refresh-tap acknowledgement (v1.2.178). */
    data class RefreshTapAck(
        val acknowledged: Map<String, Long>,
        val diff: CatalogDiff,
    )

    /**
     * Acknowledge every currently-known NEW at refresh START,
     * before fetch/derived work can be cancelled or republish
     * over it. Earned keys come from [diff] + persisted title
     * badges; fallback NEW is every vod/series copy added within
     * 1 day that is not a NEW EP fallback/earned NEW EP.
     * Caller must already hold browse proof for the active scope.
     */
    fun acknowledgeKnownNewAtRefreshStart(
        catalog: Catalog,
        diff: CatalogDiff,
        baseline: SeriesStampBaseline? = null,
        nowSecs: Long = System.currentTimeMillis() / 1000,
    ): RefreshTapAck {
        val currentYear = java.util.Calendar.getInstance()
            .apply { timeInMillis = nowSecs * 1000 }
            .get(java.util.Calendar.YEAR)
        val stampByKey = HashMap<String, Long>()
        for (item in catalog.vod + catalog.series) {
            val key = Taste.itemKey(item)
            if (item.added > (stampByKey[key] ?: Long.MIN_VALUE)) {
                stampByKey[key] = item.added
            }
        }
        val acknowledged = HashMap<String, Long>()
        fun ack(key: String, stamp: Long) {
            if (key in diff.newEpisodeSeriesKeys) return
            acknowledged[key] = maxOf(
                acknowledged[key] ?: Long.MIN_VALUE, stamp,
            )
        }
        for (key in diff.newTitleKeys) {
            ack(
                key,
                stampByKey[key]
                    ?: baseline?.newTitleBadges?.get(key)?.stamp
                    ?: nowSecs,
            )
        }
        baseline?.newTitleBadges?.forEach { (key, badge) ->
            ack(key, maxOf(stampByKey[key] ?: badge.stamp, badge.stamp))
        }
        for (item in catalog.vod + catalog.series) {
            if (item.added !in
                (nowSecs - NEW_TITLE_MAX_SECS)..nowSecs
            ) continue
            val year = CatalogQuery.yearOf(item)
            val fallbackNewEp = item.type == ContentType.SERIES &&
                year != null && year < currentYear
            if (!fallbackNewEp) ack(Taste.itemKey(item), item.added)
        }
        return RefreshTapAck(
            acknowledged = acknowledged,
            diff = diff.copy(
                newTitleKeys = diff.newTitleKeys - acknowledged.keys,
                suppressedBadgeKeys =
                    diff.suppressedBadgeKeys + acknowledged.keys,
            ),
        )
    }

    /** Session suppression wins unless the stamp moved forward
     *  in the refresh (genuinely fresh NEW / NEW EP earns). */
    fun refreshTapSuppressedKeys(
        acknowledged: Map<String, Long>,
        catalog: Catalog,
    ): Set<String> {
        if (acknowledged.isEmpty()) return emptySet()
        val stampByKey = HashMap<String, Long>()
        for (item in catalog.vod + catalog.series) {
            val key = Taste.itemKey(item)
            if (key in acknowledged &&
                item.added > (stampByKey[key] ?: Long.MIN_VALUE)
            ) stampByKey[key] = item.added
        }
        return acknowledged.filter { (key, stamp) ->
            (stampByKey[key] ?: Long.MIN_VALUE) <= stamp
        }.keys
    }

    fun applyRefreshTapAck(
        baseline: SeriesStampBaseline,
        acknowledged: Map<String, Long>,
    ): SeriesStampBaseline {
        val merged = HashMap(baseline.acknowledgedBadges)
        acknowledged.forEach { (key, stamp) ->
            merged[key] = maxOf(merged[key] ?: Long.MIN_VALUE, stamp)
        }
        return baseline.copy(
            newTitleBadges = baseline.newTitleBadges -
                acknowledged.keys,
            acknowledgedBadges = merged,
            browsedSinceLastCatalogRefresh = false,
        )
    }

    /**
     * Compare [current] with the persisted [previous] baseline.
     * Pure and off-main: one grouping pass over movies + series
     * (movies included so NEW clearing covers them too; only
     * series can earn NEW EP). Seeding earns no badges.
     */
    fun updateSeriesStampBaseline(
        previous: SeriesStampBaseline?,
        current: Catalog,
        nowSecs: Long = System.currentTimeMillis() / 1000,
        isCatalogRefresh: Boolean = false,
    ): SeriesStampUpdate {
        val groups = groupVersions(current.vod) +
            groupVersions(current.series)
        val recentFrom = nowSecs - NEW_BADGE_WINDOW_SECS
        fun isRecent(stamp: Long): Boolean =
            stamp in recentFrom..nowSecs
        // A genuinely newer catalog fetch = a catalog refresh.
        // Republishing the same fetched catalog (relaunch) is not.
        // Explicit refresh event wins: a section-fallback catalog
        // deliberately keeps its old fetchedAt for auto-refresh
        // retry timing, but a completed manual/auto refresh must
        // still clear browsed NEW badges.
        val isRefresh = previous != null &&
            (isCatalogRefresh ||
                current.fetchedAt > previous.catalogFetchedAt)

        val previousByKey = previous?.entries
            ?.associateBy { it.itemKey }.orEmpty()
        val previousByIdentity = previous?.entries
            ?.groupBy { it.identity }.orEmpty()
        val currentStampByKey = HashMap<String, Long>()
        for (group in groups) {
            for (version in group.versions) {
                val key = Taste.itemKey(version)
                val old = currentStampByKey[key] ?: Long.MIN_VALUE
                if (version.added > old) {
                    currentStampByKey[key] = version.added
                }
            }
        }

        // He browsed the exact catalog this baseline describes:
        // proof he saw its NEW badges even when browse and fetch
        // share the same second (quick scroll/open/back/refresh).
        val clearKnownNew = isRefresh &&
            previous?.browsedSinceLastCatalogRefresh == true
        val episodeBadges = HashMap<String, StampBadge>()
        val titleBadges = HashMap<String, StampBadge>()
        val acknowledged = HashMap<String, Long>()
        if (previous != null) {
            // Retain / clear earned badges by the chosen rules.
            for ((key, badge) in previous.newEpisodeBadges) {
                val stamp = currentStampByKey[key]
                // NEW EP stays until detail entry acknowledges it;
                // a missing/backward stamp does not clear it.
                if (stamp != null && stamp >= badge.stamp) {
                    episodeBadges[key] = badge
                }
            }
            for ((key, badge) in previous.newTitleBadges) {
                val stamp = currentStampByKey[key]
                val expired = nowSecs - badge.earnedAtSecs >=
                    NEW_TITLE_MAX_SECS
                if (expired || clearKnownNew) {
                    // Even if this quality copy vanished from the
                    // refreshed catalog, acknowledge it so it cannot
                    // resurrect when the copy returns.
                    acknowledged[key] = maxOf(
                        stamp ?: badge.stamp, badge.stamp,
                    )
                } else {
                    titleBadges[key] = badge
                }
            }
            for ((key, stamp) in previous.acknowledgedBadges) {
                val currentStamp = currentStampByKey[key]
                // Keep suppressing recency fallback even if a copy
                // temporarily disappears. Fresh earn removes it.
                acknowledged[key] = if (currentStamp == null) stamp
                    else maxOf(stamp, currentStamp)
            }
            if (clearKnownNew) {
                // Fallback-only NEW has no earned record. Acknowledge
                // every previously-known recent non-NEW-EP copy,
                // regardless of stamp movement backward, grouping,
                // or a copy disappearing in this refresh. Titles
                // whose stamp genuinely moves forward below re-earn
                // NEW/NEW EP and remove this acknowledgement.
                val currentYear = java.util.Calendar.getInstance()
                    .apply { timeInMillis = nowSecs * 1000 }
                    .get(java.util.Calendar.YEAR)
                for (entry in previous.entries) {
                    val fallbackIsNewEp =
                        entry.itemKey.startsWith("SERIES_") &&
                            entry.year != null &&
                            entry.year < currentYear
                    if (!fallbackIsNewEp &&
                        entry.added in
                            (nowSecs - NEW_TITLE_MAX_SECS)..nowSecs &&
                        entry.itemKey !in episodeBadges
                    ) {
                        acknowledged[entry.itemKey] = maxOf(
                            acknowledged[entry.itemKey] ?: 0L,
                            entry.added,
                        )
                        titleBadges.remove(entry.itemKey)
                    }
                }
            }
            for (group in groups) {
                val identity = identityKey(group.representative)
                val groupYears = group.versions
                    .map { CatalogQuery.yearOf(it) }.toSet()
                val knownEntries = previousByIdentity[identity]
                    .orEmpty()
                    .filter { entry ->
                        groupYears.any { yearsCompatible(entry.year, it) }
                    }
                val currentStamp = group.versions.maxOf { it.added }
                if (!isRecent(currentStamp)) continue
                val keys = group.versions.map { Taste.itemKey(it) }
                if (knownEntries.isEmpty()) {
                    // First-seen title: NEW, never NEW EP. Do not
                    // re-earn a badge already cleared for this stamp.
                    val fresh = keys.filter { key ->
                        key !in titleBadges &&
                            (acknowledged[key] ?: Long.MIN_VALUE) <
                            currentStamp
                    }
                    for (key in fresh) {
                        titleBadges[key] =
                            StampBadge(nowSecs, currentStamp)
                        acknowledged.remove(key)
                    }
                } else {
                    val previousStamp = knownEntries.maxOf { it.added }
                    val isSeries = group.representative.type ==
                        ContentType.SERIES
                    val groupYear = groupYears.filterNotNull()
                        .maxOrNull()
                    val currentYear = java.util.Calendar
                        .getInstance().get(java.util.Calendar.YEAR)
                    val fallbackIsNewEp = isSeries &&
                        groupYear != null && groupYear < currentYear
                    if (!fallbackIsNewEp &&
                        currentStamp <= previousStamp &&
                        clearKnownNew
                    ) {
                        // Seeded/recent titles may show NEW only via
                        // recency fallback, with no earned badge to
                        // clear. Browsing that catalog then refreshing
                        // (manual or auto) acknowledges every copy.
                        for (key in keys) {
                            titleBadges.remove(key)
                            acknowledged[key] = maxOf(
                                acknowledged[key] ?: 0L,
                                currentStamp,
                            )
                        }
                    } else if (!isSeries &&
                        previousStamp > 0 &&
                        currentStamp > previousStamp &&
                        keys.none { key ->
                            (acknowledged[key] ?: Long.MIN_VALUE) >=
                                currentStamp
                        }
                    ) {
                        // Known movie stamp moved in this refresh:
                        // freshly earned NEW, not cleared by it.
                        for (key in keys) {
                            titleBadges[key] =
                                StampBadge(nowSecs, currentStamp)
                            acknowledged.remove(key)
                        }
                    } else if (isSeries && previousStamp > 0 &&
                        currentStamp > previousStamp
                    ) {
                        // Known series, stamp moved forward: new
                        // episodes, even in the release year. Every
                        // quality copy badges; any earlier NEW or
                        // acknowledgement for the old stamp clears.
                        for (key in keys) {
                            episodeBadges[key] =
                                StampBadge(nowSecs, currentStamp)
                            titleBadges.remove(key)
                            acknowledged.remove(key)
                        }
                    }
                }
            }
        }

        val nextEntries = ArrayList<SeriesStampEntry>()
        for (group in groups) {
            val identity = identityKey(group.representative)
            for (version in group.versions) {
                val key = Taste.itemKey(version)
                val previousStamp = previousByKey[key]?.added
                val nextStamp = when {
                    // Future stamp: do not advance past it yet, or
                    // the move would be consumed before its badge
                    // window starts. First-seen future titles stay
                    // unknown until the stamp becomes recent.
                    version.added > nowSecs ->
                        previousStamp ?: continue
                    // Missing/backward stamp never erases the last
                    // trustworthy stamp.
                    previousStamp != null ->
                        maxOf(previousStamp, version.added)
                    else -> version.added
                }
                nextEntries.add(
                    SeriesStampEntry(
                        itemKey = key,
                        added = nextStamp,
                        identity = identity,
                        year = CatalogQuery.yearOf(version),
                    )
                )
            }
        }
        return SeriesStampUpdate(
            baseline = SeriesStampBaseline(
                catalogFetchedAt = current.fetchedAt,
                entries = nextEntries,
                newEpisodeBadges = episodeBadges,
                newTitleBadges = titleBadges,
                acknowledgedBadges = acknowledged,
                lastBrowsedAtSecs = previous?.lastBrowsedAtSecs ?: 0L,
                lastBrowsedCatalogFetchedAt =
                    previous?.lastBrowsedCatalogFetchedAt ?: 0L,
                // Any completed refresh consumes the browse proof,
                // including one that discovered fresh NEW titles:
                // those stay until he browses, then refreshes again.
                browsedSinceLastCatalogRefresh =
                    if (isRefresh) false
                    else previous?.browsedSinceLastCatalogRefresh
                        ?: false,
            ),
            seeded = previous == null,
        )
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
                    categoryNameFor(categoryNames, item),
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
        /**
         * Full prepared title count. Equals items.size except for a
         * partial snapshot first-window paint (v1.2.173), where the
         * header must still report the real total.
         */
        val totalItems: Int = items.size,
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
        if (!shouldContinue()) return BrowseResult(emptyList())
        val dedupe = filters.dedupe &&
            filtered.firstOrNull()?.type != ContentType.LIVE
        if (!dedupe) return BrowseResult(filtered)
        val groups = groupVersions(filtered, shouldContinue)
        if (!shouldContinue()) return BrowseResult(emptyList())
        return BrowseResult(
            items = groups.map { it.representative },
            versionCounts = groups.associate {
                Taste.itemKey(it.representative) to it.versions.size
            },
            totalVersions = filtered.size,
        )
    }
}
