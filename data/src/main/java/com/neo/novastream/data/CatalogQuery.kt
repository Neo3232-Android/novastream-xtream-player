package com.neo.novastream.data

/**
 * Pure catalog query helpers. All heavy work here is meant to run on
 * Dispatchers.Default — a real Xtream catalog can hold ~60k items and
 * filtering/sorting that on the main thread during composition is what
 * made section switches and buttons feel laggy.
 */
object CatalogQuery {

    /** Xtream servers mix 0–10 and 0–100 (percent) ratings. Normalize to 0–10. */
    fun normalizeRating(rating: Double): Double = when {
        rating.isNaN() || rating <= 0.0 -> 0.0
        rating > 10.0 -> (rating / 10.0).coerceIn(0.0, 10.0)
        else -> rating.coerceIn(0.0, 10.0)
    }

    /** IMDb/TMDB rating from live caches; server rating never used. */
    fun knownRating(item: StreamItem): Double =
        ImdbRatings.effectiveRating(item, ImdbRatings.resolved, TmdbRatings.resolved)

    /**
     * THE quality rank for every dedupe in the app (Featured, More
     * Like This, actor pages, smart rows, Watch Together): FHD best,
     * then HD, SD, untagged, and 4K always last so a 4K copy is only
     * kept when no lighter copy exists (Mohammed's rule). Token-based
     * so "Mahdi" is not HD and bare "1080"/"720"/"2160" tags count
     * the same as "1080p"/"720p"/"2160p" — the per-call-site copies
     * of this logic disagreed on both.
     */
    fun qualityRank(name: String): Int {
        val tokens = personKey(name).split(' ').toSet()
        return when {
            "fhd" in tokens || "1080p" in tokens || "1080" in tokens -> 0
            "hd" in tokens || "720p" in tokens || "720" in tokens -> 1
            "sd" in tokens || "480p" in tokens || "480" in tokens -> 2
            "4k" in tokens || "uhd" in tokens ||
                "2160p" in tokens || "2160" in tokens -> 4
            else -> 3
        }
    }

    /**
     * Identity of a title for Home repeat counting: type + normalized
     * title (quality/year tags stripped by [titleKey]), so
     * "Breaking Bad" and "Breaking Bad 4K" count as the same show.
     */
    fun homeTitleKey(item: StreamItem): String =
        CanonicalId.identityKey(item)


    // Language/dub variant tokens (audit F): titleKey strips these
    // for MATCHING, but dedupe must not collapse a dubbed copy into
    // a subtitled/plain one — the user loses that version choice.
    private val variantTokenSplit = Regex("[^\\p{L}\\p{N}]+")
    private val variantLanguages = mapOf(
        "arabic" to "ar", "ar" to "ar", "ara" to "ar",
        "عربي" to "ar", "العربي" to "ar", "العربيه" to "ar",
        "english" to "en", "en" to "en", "eng" to "en",
        "انجليزي" to "en", "الانجليزيه" to "en",
        "hindi" to "hi", "hi" to "hi", "هندي" to "hi",
        "urdu" to "ur", "ur" to "ur", "اردو" to "ur",
        "turkish" to "tr", "tr" to "tr", "تركي" to "tr",
        "french" to "fr", "fr" to "fr", "فرنسي" to "fr",
        "german" to "de", "de" to "de", "الماني" to "de",
        "spanish" to "es", "es" to "es", "اسباني" to "es",
        "italian" to "it", "it" to "it", "ايطالي" to "it",
        "korean" to "ko", "ko" to "ko", "كوري" to "ko",
        "japanese" to "ja", "ja" to "ja", "ياباني" to "ja",
        "tamil" to "ta", "telugu" to "te", "persian" to "fa",
        "farsi" to "fa", "فارسي" to "fa",
    )
    private val dubTokens = setOf("dubbed", "dub", "مدبلج", "دبلجه")
    private val subTokens = setOf(
        "subbed", "subtitled", "subtitle", "subtitles", "sub",
        "مترجم", "ترجمه",
    )

    /**
     * Language/dub variant signature of a catalog name:
     * "dub:ar", "sub:en", "dub+sub:ar", "multi", "lang:ar" for a
     * bare language tag at either end ("AR - Movie", "Movie
     * Arabic FHD"), or "" when untagged. A language word inside
     * the title itself ("The English Patient" copies both tag
     * lang:en) never splits copies that share it.
     */
    fun languageVariantKey(name: String): String {
        val tokens = foldArabicChars(name.lowercase())
            .split(variantTokenSplit).filter { it.isNotBlank() }
        if (tokens.isEmpty()) return ""
        val hasDub = tokens.any { it in dubTokens }
        val hasSub = tokens.any { it in subTokens }
        if (hasDub || hasSub) {
            // An Arabic-script marker alone (مدبلج/مترجم) is an
            // Arabic dub/sub tag even without a language word.
            val lang = tokens.firstNotNullOfOrNull { variantLanguages[it] }
                ?: if (tokens.any {
                        it in dubTokens || it in subTokens
                    } && tokens.any { token ->
                        token.any { ch -> ch.code in 0x600..0x6FF }
                    }
                ) {
                    "ar"
                } else {
                    ""
                }
            val kind = when {
                hasDub && hasSub -> "dub+sub"
                hasDub -> "dub"
                else -> "sub"
            }
            return "$kind:$lang"
        }
        if ("multi" in tokens) return "multi"
        // Bare language tag: only at an end, skipping quality/year
        // tags ("Movie Arabic 2023 FHD", "EN | Movie").
        val edge = tokens.filterNot {
            it in qualityTokens && it !in variantLanguages.keys ||
                isYearToken(it) || it in articleTokens
        }
        val tagged = listOfNotNull(edge.firstOrNull(), edge.lastOrNull())
            .firstNotNullOfOrNull { variantLanguages[it] }
        return tagged?.let { "lang:$it" } ?: ""
    }

    /**
     * Two variants may collapse into one dedupe entry: identical
     * signatures; an untagged copy with a bare language tag; or
     * the same dub/sub kind where one copy omits the language
     * ("Movie Dubbed" ~ "Movie Arabic Dubbed"). Dub vs sub vs
     * plain vs multi, and different languages, never collapse.
     */
    fun languageVariantsCompatible(a: String, b: String): Boolean {
        if (a == b) return true
        if (a.isEmpty() || b.isEmpty()) {
            return (a + b).startsWith("lang:")
        }
        val (kindA, langA) = a.split(":", limit = 2)
            .let { it[0] to it.getOrElse(1) { "" } }
        val (kindB, langB) = b.split(":", limit = 2)
            .let { it[0] to it.getOrElse(1) { "" } }
        return kindA == kindB && kindA != "lang" &&
            (langA.isEmpty() || langB.isEmpty())
    }

    /**
     * Collapse copies of one title to a single entry, keeping the
     * best [qualityRank] copy (FHD, never 4K when a lighter copy
     * exists); ties keep the higher known rating, then the newer
     * copy. Copies match on type + normalized title with compatible
     * years (equal, or either unknown) so remakes stay separate but
     * a year-less FHD copy still collapses with its dated 4K twin.
     * Language/dub variants stay separate (see
     * [languageVariantKey]). First-seen position is preserved.
     */
    fun dedupeByTitle(items: List<StreamItem>): List<StreamItem> {
        val kept = ArrayList<StreamItem>(items.size)
        val keptYears = ArrayList<Int?>(items.size)
        val keptVariants = ArrayList<String>(items.size)
        // Key -> kept indices (remakes share a key, differ by year),
        // so large pools stay linear instead of scanning kept.
        val indicesByKey = HashMap<String, MutableList<Int>>()
        for (item in items) {
            val key = CanonicalId.identityKey(item)
            // Also probe the title key: a copy WITH canonical id
            // must collapse with its twin that lacks one.
            val titleProbe =
                "${item.type}|${titleKey(item.name).ifBlank { item.id }}"
            val year = yearOf(item)
            val variant = languageVariantKey(item.name)
            var dup = -1
            val candidates = (
                indicesByKey[key].orEmpty() +
                    indicesByKey[titleProbe].orEmpty()
                ).distinct()
            for (i in candidates) {
                // Provably different canonical ids = remakes: never
                // collapse even when title+year match.
                if (CanonicalId.sameTitle(kept[i], item) == false) continue
                if (!languageVariantsCompatible(keptVariants[i], variant)) {
                    continue
                }
                if (keptYears[i] == null || year == null ||
                    keptYears[i] == year ||
                    CanonicalId.sameTitle(kept[i], item) == true
                ) { dup = i; break }
            }
            if (dup < 0) {
                indicesByKey.getOrPut(key) { ArrayList() }.add(kept.size)
                if (titleProbe != key) {
                    indicesByKey.getOrPut(titleProbe) { ArrayList() }
                        .add(kept.size)
                }
                kept.add(item); keptYears.add(year); keptVariants.add(variant)
            } else {
                val existing = kept[dup]
                // Rank/rating once each (qualityRank normalizes the
                // whole name); ratings only on a rank tie.
                val rank = qualityRank(item.name)
                val existingRank = qualityRank(existing.name)
                val better = when {
                    rank != existingRank -> rank < existingRank
                    else -> {
                        val rating = knownRating(item)
                        val existingRating = knownRating(existing)
                        rating > existingRating ||
                            (rating == existingRating &&
                                item.added > existing.added)
                    }
                }
                if (better) {
                    kept[dup] = item
                    keptVariants[dup] = variant
                    if (keptYears[dup] == null) keptYears[dup] = year
                }
            }
        }
        return kept
    }

    private fun sameVisibleEvidence(
        a: StreamItem,
        b: StreamItem,
        strongOnly: Boolean = false,
    ): Boolean {
        if (a.type != b.type) return false
        fun tokens(raw: String): Set<String> =
            personKey(raw).split(' ')
                .filter { it.length >= 3 }.toSet()
        val castOverlap = tokens(a.cast)
            .intersect(tokens(b.cast)).isNotEmpty()
        val directorOverlap = tokens(a.director)
            .intersect(tokens(b.director)).isNotEmpty()
        if (castOverlap || directorOverlap) return true
        // Different known years: genre + identical rating is
        // not proof (remakes share both); cast/director is.
        if (strongOnly) return false
        val genreA = tokens(a.genre)
        val genreB = tokens(b.genre)
        val genreOverlap = genreA.intersect(genreB).isNotEmpty()
        val ratingA = knownRating(a)
        val ratingB = knownRating(b)
        // Rings copies: genre strings differ in formatting /
        // order and poster URLs differ by host, but genre
        // overlap + identical known rating identify one show.
        // Remakes keep separate when ratings differ.
        return genreOverlap && ratingA > 0.0 &&
            kotlin.math.abs(ratingA - ratingB) < 0.05
    }

    /**
     * See All identity: one visible card per title. The general
     * dedupe deliberately keeps language/dub variants and remakes
     * with provably different canonical ids; a Home See All grid
     * must not show the same poster/title twice when provider
     * copies differ only by those hidden fields. Compatible years
     * collapse, different known years (remakes) stay separate.
     */
    /**
     * Visible-card title identity: [titleKey] plus provider
     * variant words removed (Arabic dub/sub/family/version
     * tags), so copies that paint the same card title share
     * one key even when hidden suffixes differ.
     */
    private val variantSuffixWords = setOf(
        "dubbed", "dub", "subbed", "subtitled", "subtitle",
        "subtitles", "sub", "multi", "arabic", "english",
        "family", "version", "versions",
        "مدبلج", "دبلجه", "مترجم", "ترجمه", "نسخه",
        "عائليه", "عائلية", "بالانجليزيه", "بالإنجليزية",
        "بالعربيه", "بالعربية",
        "mdblj", "mtrjm", "nskhh", "aaylyh", "balanglyzyh",
        "balerbyh", "dbljh", "trjmh",
    )

    private val englishWordRegex = Regex("(?i)\\benglish\\b")
    private val arabicWordRegex = Regex("(?i)\\barabic\\b")
    private val familyWordRegex = Regex("(?i)\\bfamily\\b")

    fun visibleTitleKey(raw: String): String {
        // Protect real title words titleKey would strip as
        // quality/language tags (The English Patient).
        val protected = raw
            .replace(englishWordRegex, "englishword")
            .replace(arabicWordRegex, "arabicword")
            .replace(familyWordRegex, "familyword")
        val key = titleKey(protected)
            .replace("englishword", "english")
            .replace("arabicword", "arabic")
            .replace("familyword", "family")
        if (key.isBlank()) return key
        val words = key.split(' ')
        var end = words.size
        // Variant tags are provider suffixes. Stripping them
        // anywhere renamed real titles (Family Guy -> guy).
        while (end > 1 && words[end - 1] in variantSuffixWords) {
            end--
        }
        return if (end == words.size) key
        else words.subList(0, end).joinToString(" ")
    }

    fun dedupeSeeAll(items: List<StreamItem>): List<StreamItem> {
        val kept = ArrayList<StreamItem>(items.size)
        val keptYears = ArrayList<Int?>(items.size)
        val indicesByTitle = HashMap<String, MutableList<Int>>()
        val seenByTitle = items.groupBy {
            "${it.type}|" +
                visibleTitleKey(it.name).ifBlank { it.id }
        }
        for (item in dedupeByTitle(items)) {
            val key = "${item.type}|" +
                visibleTitleKey(item.name).ifBlank { item.id }
            val year = yearOf(item)
            val duplicate = indicesByTitle[key].orEmpty().any { i ->
                val other = kept[i]
                // Year-compatible copies collapse. Provider
                // variants of one show also collapse when the
                // evidence matches even if years differ:
                // panels stamp a later season's year on one
                // copy (Rings of Power 2022 vs 2024 in See
                // All, Mohammed screenshot) while poster,
                // canonical id, genre and rating stay the
                // same. True remakes (Dune 1984/2021) differ
                // on poster/genre evidence and stay separate.
                keptYears[i] == null || year == null ||
                    keptYears[i] == year ||
                    CanonicalId.sameTitle(other, item) == true ||
                    (item.icon.isNotBlank() &&
                        item.icon == other.icon) ||
sameVisibleEvidence(other, item, strongOnly = true) ||
                    // Bridge: third copy linking both sides
                    // (bare kept, rich later-season): strong
                    // evidence to one side, year-compatible
                    // same visible title to the other.
                    seenByTitle[key].orEmpty().any { seen ->
                        fun strong(a: StreamItem, b: StreamItem) =
                            (a.icon.isNotBlank() &&
                                a.icon == b.icon) ||
                                sameVisibleEvidence(
                                    a, b, strongOnly = true,
                                ) ||
                                CanonicalId.sameTitle(a, b) == true
                        fun yearCompat(
                            a: StreamItem, b: StreamItem,
                        ): Boolean {
                            val ya = yearOf(a)
                            val yb = yearOf(b)
                            return ya == null || yb == null ||
                                ya == yb
                        }
                        seen.id != item.id &&
                            seen.id != other.id &&
                            ((strong(seen, item) &&
                                yearCompat(seen, other)) ||
                                (strong(seen, other) &&
                                    yearCompat(seen, item)))
                    }
            }
            // Evidence from every copy in the group counts:
            // dedupeByTitle may keep a bare copy (no genre /
            // poster) over a rich one, and a later-season
            // copy must still match the rich copy's evidence.
            if (!duplicate) {
                indicesByTitle.getOrPut(key) { ArrayList() }
                    .add(kept.size)
                kept.add(item)
                keptYears.add(year)
            }
        }
        return kept
    }

    /**
     * Quality-duplicate candidates for a series whose own
     * get_series_info returned no episodes (v1.2.133: "Stranger
     * Things 4K" showed Season 1 · 0 episodes while a lighter copy
     * of the same show carries the episode list). Same normalized
     * title, different id, best quality first (FHD before 4K).
     * Year-compatible copies always qualify. A year mismatch still
     * qualifies when it looks like a quality twin rather than a
     * remake: one copy is tagged 4K/UHD and the other is lighter
     * (panels stamp the 4K copy with the latest season's year), or
     * the copies share cast/genre/category evidence. Two untagged
     * same-title series from different years stay separate.
     */
    fun seriesEpisodeFallbackCandidates(
        item: StreamItem,
        pool: List<StreamItem>,
    ): List<StreamItem> {
        if (item.type != ContentType.SERIES) return emptyList()
        val key = titleKey(item.name)
        if (key.isBlank()) return emptyList()
        val itemYear = yearOf(item)
        val itemRank = qualityRank(item.name)
        fun tokens(raw: String): Set<String> =
            personKey(raw).split(' ').filter { it.length >= 3 }.toSet()
        val itemCast = tokens(item.cast)
        return pool.asSequence()
            .filter {
                it.type == ContentType.SERIES && it.id != item.id &&
                    titleKey(it.name) == key &&
                    // Provably different canonical ids are different
                    // titles (remake / franchise entry), never twins.
                    CanonicalId.sameTitle(item, it) != false
            }
            .mapNotNull { candidate ->
                val year = yearOf(candidate)
                val yearCompatible = itemYear == null || year == null ||
                    itemYear == year
                val rank = qualityRank(candidate.name)
                val qualityTwin = (itemRank == 4) != (rank == 4)
                // Cast overlap only: shared genre/category is far
                // too weak to prove two same-name entries are one
                // series (franchise collections share both).
                val sharedEvidence = itemCast.isNotEmpty() &&
                    tokens(candidate.cast).any { it in itemCast }
                when {
                    yearCompatible -> 0 to candidate
                    qualityTwin || sharedEvidence -> 1 to candidate
                    else -> null
                }
            }
            .sortedWith(
                compareBy<Pair<Int, StreamItem>> { it.first }
                    .thenBy { qualityRank(it.second.name) }
                    .thenByDescending { it.second.added },
            )
            .map { it.second }
            .toList()
    }

    const val EPISODES_BLOCKED_MOVIE_FRANCHISE = "movie_franchise"

    /**
     * Provider franchise-grouping guard (Mohammed, Harry Potter
     * 2026-12-25): some panels group a movie franchise under a
     * SERIES entry, so get_series_info returns the films as
     * "Season 1" episodes (Philosopher's Stone 2h38 as E1...),
     * while TMDB cast/art correctly match the real series.
     * Those films must never be presented/played as episodes.
     *
     * Strong evidence, either route:
     *  1. Catalog route: at least 3 and at least 60% of episode
     *     titles exactly match distinct VOD movie titles in the
     *     same catalog, with feature-length runtimes or years.
     *  2. No-catalog route (cached detail before catalog load):
     *     at least 4 episodes, 75% titled "<Series> <subtitle>",
     *     75% at least 100 minutes, spanning 3+ release years.
     * Long real episodes (Sherlock, anthologies) do not match
     * distinct catalog movie titles, so they stay untouched.
     */
    fun isMovieFranchiseEpisodeList(
        series: StreamItem,
        episodes: List<Episode>,
        movies: List<StreamItem> = emptyList(),
    ): Boolean {
        if (series.type != ContentType.SERIES || episodes.size < 3) {
            return false
        }
        val seriesKey = titleKey(series.name)
        if (seriesKey.isBlank()) return false
        val episodeKeys = episodes.map { titleKey(it.title) }
        val longCount = episodes.count { it.durationSecs >= 90 * 60 }
        val yearCount = episodes.count { episode ->
            yearRegex.containsMatchIn(episode.title) ||
                yearRegex.containsMatchIn(episode.releaseDate)
        }
        // Normal series (short episodes, no film years) never
        // pay the catalog scan below.
        if (longCount * 2 < episodes.size &&
            yearCount * 2 < episodes.size
        ) {
            return false
        }
        if (movies.isNotEmpty()) {
            val movieKeys = movieTitleKeys(movies)
            val matched = episodeKeys.filter {
                it.isNotBlank() && it != seriesKey && it in movieKeys
            }.distinct()
            val needed = maxOf(
                3,
                kotlin.math.ceil(episodes.size * 0.6).toInt(),
            )
            if (matched.size >= needed &&
                (longCount * 2 >= episodes.size ||
                    yearCount * 2 >= episodes.size)
            ) {
                return true
            }
        }
        if (episodes.size < 4) return false
        val franchiseTitles = episodeKeys.count {
            it.startsWith("$seriesKey ") && it != seriesKey
        }
        val veryLong = episodes.count {
            it.durationSecs >= 100 * 60
        }
        val years = episodes.mapNotNull { episode ->
            yearRegex.find(episode.title)?.value?.toIntOrNull()
                ?: yearRegex.find(episode.releaseDate)?.value
                    ?.toIntOrNull()
        }.distinct()
        return franchiseTitles * 4 >= episodes.size * 3 &&
            veryLong * 4 >= episodes.size * 3 &&
            years.size >= 3
    }

    /**
     * Quarantine a movie-franchise episode list: identity, cast
     * and art stay, seasons/episodes are removed so Play,
     * downloads, counts and Continue can never use the films.
     * The films remain available as movies / in Franchise.
     */
    // Polish v1.2.320: sanitize runs at every detail entry
    // point (cache/primary/twin/composition remembers); the
    // VOD title-key set over the whole catalog was rebuilt
    // per call for long/year-stamped lists. Cache it keyed
    // by catalog list identity (WeakReference so a replaced
    // catalog is not retained); a new publish recomputes.
    @Volatile
    private var movieKeysFor: java.lang.ref.WeakReference<
        List<StreamItem>>? = null
    @Volatile
    private var movieKeysCache: Set<String> = emptySet()

    private fun movieTitleKeys(
        movies: List<StreamItem>,
    ): Set<String> {
        if (movieKeysFor?.get() === movies) return movieKeysCache
        val keys = movies.asSequence()
            .filter { it.type == ContentType.VOD }
            .map { titleKey(it.name) }
            .filter { it.isNotBlank() }
            .toHashSet()
        movieKeysCache = keys
        movieKeysFor = java.lang.ref.WeakReference(movies)
        return keys
    }

    fun sanitizeSeriesDetail(
        detail: SeriesDetail,
        movies: List<StreamItem> = emptyList(),
    ): SeriesDetail =
        // Already quarantined / nothing to check: never rescan.
        if (detail.episodes.isEmpty() ||
            detail.episodesBlockedReason.isNotBlank()
        ) {
            detail
        } else if (isMovieFranchiseEpisodeList(
                detail.item, detail.episodes, movies,
            )
        ) {
            detail.copy(
                seasons = emptyList(),
                episodes = emptyList(),
                episodesBlockedReason =
                    EPISODES_BLOCKED_MOVIE_FRANCHISE,
            )
        } else {
            detail
        }

    /** Normalize provider art: TMDB relative paths and
     *  protocol-relative URLs become loadable, junk becomes
     *  blank so the fetched-art fallback can take over. */
    fun normalizeArtUrl(raw: String, poster: Boolean = true): String {
        val url = raw.trim()
        return when {
            url.isBlank() ||
                url.equals("null", ignoreCase = true) -> ""
            url.startsWith("http://", true) ||
                url.startsWith("https://", true) -> url
            url.startsWith("//") -> "https:$url"
            url.startsWith("/") ->
                "https://image.tmdb.org/t/p/" +
                    (if (poster) "w500" else "w1280") + url
            else -> ""
        }
    }

    /**
     * Generation guard for catalog loads: every new load / cancel /
     * profile delete invalidates the previous generation, so a stale
     * load's progress callbacks, error/cancel handlers and cache
     * writes can never clobber the load that replaced it (the old
     * code let a cancelled job's handler clear the new load's
     * loading state and republish the old catalog over it).
     */
    class CatalogLoadGuard {
        @Volatile private var generation = 0L
        /** Start a load; returns its generation token. */
        fun begin(): Long = synchronized(this) { ++generation }
        /** Invalidate any in-flight load without starting a new one. */
        fun invalidate() { synchronized(this) { generation++ } }
        fun isCurrent(token: Long): Boolean = token == generation
    }

    /** One person-search hit: display name, photo, titles on server. */
    data class PersonHit(
        val name: String,
        val photoUrl: String = "",
        val titleCount: Int = 0,
    )

    /**
     * Rank person-search candidates (from the cast DB or the local
     * cast index) for [query]: smart title-style matching on the
     * name (typos, token order, Arabic/Latin folding via personKey),
     * most titles first on ties. Pure; caller bounds the candidate
     * pool so this never scans the catalog.
     */
    fun rankPeople(
        candidates: List<PersonHit>,
        query: String,
        limit: Int = 30,
        shouldContinue: () -> Boolean = { true },
    ): List<PersonHit> {
        if (query.isBlank()) return emptyList()
        val byKey = LinkedHashMap<String, PersonHit>()
        var scanned = 0
        for (hit in candidates) {
            if (++scanned % 256 == 0 && !shouldContinue()) return emptyList()
            val key = personKey(hit.name)
            if (key.isBlank()) continue
            val existing = byKey[key]
            if (existing == null || hit.titleCount > existing.titleCount) {
                byKey[key] = if (existing != null && hit.photoUrl.isBlank()) {
                    hit.copy(photoUrl = existing.photoUrl)
                } else hit
            }
        }
        return byKey.values
            .mapNotNull { hit ->
                val score = smartMatchScore(query, hit.name)
                    ?: if (personMatches(query, hit.name)) 90.0 else null
                score?.let { hit to it }
            }
            .sortedWith(
                compareByDescending<Pair<PersonHit, Double>> { it.second }
                    .thenByDescending { it.first.titleCount }
                    .thenBy { nameSortKey(it.first.name) }
            )
            .take(limit)
            .map { it.first }
    }

    /** Fresh-launch default sort: Movies/Series recently added, Live A-Z. */
    fun defaultSortFor(type: ContentType): SortMode = when (type) {
        ContentType.VOD, ContentType.SERIES -> SortMode.RECENT
        ContentType.LIVE -> SortMode.NAME
    }

    // ---- Smart fuzzy search (pure, unit-tested) ----

    /**
     * Normalized search tokens for a title/query (cached per name).
     *
     * Cap/order: a real catalog is ~48-60k titles and search scans
     * it sequentially per keystroke, so the old 15k access-order
     * LRU thrashed — every rescan missed on nearly every title
     * (each miss re-normalizing it) and every hit mutated the
     * linked list under the lock. 65,536 entries cover a whole
     * catalog scan; insertion order makes a hit a plain lookup.
     * Long keys (closestSearch's joined genre/cast/director meta
     * strings) are computed but never cached, so they cannot evict
     * title tokens or be retained.
     */
    private val searchTokenCache: MutableMap<String, List<String>> =
        java.util.Collections.synchronizedMap(
            object : LinkedHashMap<String, List<String>>(1024, 0.75f, false) {
                override fun removeEldestEntry(
                    e: MutableMap.MutableEntry<String, List<String>>?,
                ) = size > 65_536
            }
        )

    fun searchTokens(text: String): List<String> {
        if (text.length > 160) {
            return titleKey(text).split(' ').filter { it.isNotBlank() }
        }
        searchTokenCache[text]?.let { return it }
        val tokens = titleKey(text).split(' ').filter { it.isNotBlank() }
        searchTokenCache[text] = tokens
        return tokens
    }

    /** Phonetic-ish secondary key: ph->f, c/q->k, z->s, collapse doubles. */
    fun phoneticKey(token: String): String {
        var t = token.lowercase()
            .replace("ph", "f")
            .replace("ck", "k")
            .replace('c', 'k')
            .replace('q', 'k')
            .replace('z', 's')
            .replace("tion", "shun")
        val sb = StringBuilder(t.length)
        var prev = ' '
        for (ch in t) {
            if (ch != prev) sb.append(ch)
            prev = ch
        }
        t = sb.toString()
        return t
    }

    private fun isTransposition(a: String, b: String): Boolean {
        if (a.length != b.length) return false
        val diffs = a.indices.filter { a[it] != b[it] }
        return diffs.size == 2 &&
            diffs[1] == diffs[0] + 1 &&
            a[diffs[0]] == b[diffs[1]] && a[diffs[1]] == b[diffs[0]]
    }

    /**
     * Score one query token against one title token, null = no match.
     * Tiers: exact > prefix > transposition > edit-distance (1 typo for
     * 4-6 chars, 2 for longer; missing/extra letters included) >
     * phonetic > substring.
     */
    /**
     * ة/ه, ى/ي and ال-prefix equivalence for Arabic search tokens.
     * Search tokens reach here already transliterated by [titleKey]
     * (الشمس -> "alshms", شمس -> "shms"), so the ال fold must also
     * strip the Latin "al" prefix; the Arabic-script form is kept
     * for direct callers. Remainder needs >= 3 chars so short
     * tokens ("allah", "album" -> "bum" is length 5/remainder 3;
     * accepted search-only risk, ranking tier only) stay sane:
     * "allah" -> "lah" never equals a real له token ("lh").
     */
    fun arabicVariantKey(token: String): String {
        var t = foldArabicChars(token)
        if (t.length > 4 && t.startsWith("ال")) t = t.drop(2)
        if (t.length >= 5 && t.startsWith("al") &&
            t.drop(2).length >= 3
        ) t = t.drop(2)
        return t
    }

    /**
     * Character-level Arabic folds shared by title/search/genre:
     * ة->ه, ى/ی/ے->ي, ک->ك, أ/إ/آ/ٱ->ا, ؤ->و, ئ->ي, ھ/ہ/ۀ->ه,
     * ڤ->ف, پ->ب, چ->ج, گ->ك; harakat/tatweel/bidi marks dropped;
     * Arabic-Indic and Eastern digits -> ASCII. Latin text is
     * returned untouched (fast path: no Arabic-range char).
     */
    fun foldArabicChars(text: String): String {
        if (text.none { it.code in 0x600..0x6FF || it.code in 0x8A0..0x8FF }) {
            return text
        }
        val sb = StringBuilder(text.length)
        for (ch in text) {
            when {
                isArabicMark(ch) -> Unit
                ch in '٠'..'٩' -> sb.append('0' + (ch - '٠'))
                ch in '۰'..'۹' -> sb.append('0' + (ch - '۰'))
                else -> sb.append(
                    when (ch) {
                        'ة', 'ھ', 'ہ', 'ۀ' -> 'ه'
                        'ى', 'ی', 'ے', 'ئ' -> 'ي'
                        'ک' -> 'ك'
                        'أ', 'إ', 'آ', 'ٱ' -> 'ا'
                        'ؤ' -> 'و'
                        'ڤ' -> 'ف'
                        'پ' -> 'ب'
                        'چ' -> 'ج'
                        'گ' -> 'ك'
                        else -> ch
                    }
                )
            }
        }
        return sb.toString()
    }

    /**
     * Name sort key (audit2 #44): Arabic names sorted by
     * raw codepoint put أ/إ/آ far from ا and ة/ى away from
     * their base letters. Fold those (same fold as search),
     * lowercase, and skip leading decoration so
     * "---\u2022\u2605| NFL" sorts under N. Display names
     * are never changed.
     */
    fun nameSortKey(name: String): String =
        foldArabicChars(name.lowercase())
            .trimStart { !it.isLetterOrDigit() }
            .trim()

    /** Harakat, tatweel and bidi/zero-width marks: never significant. */
    internal fun isArabicMark(ch: Char): Boolean =
        ch.code in 0x064B..0x065F || ch.code == 0x0670 ||
            ch.code == 0x0640 || ch.code in 0x06D6..0x06DC ||
            ch.code in 0x06DF..0x06E4 || ch.code == 0x06E7 ||
            ch.code == 0x06E8 || ch.code in 0x06EA..0x06ED ||
            ch.code in 0x08D3..0x08E1 || ch.code == 0x061C ||
            ch.code in 0x200C..0x200F || ch.code in 0x202A..0x202E ||
            ch.code in 0x2066..0x2069 || ch.code == 0xFEFF

    fun tokenMatchScore(queryToken: String, titleToken: String): Double? {
        if (queryToken.isBlank() || titleToken.isBlank()) return null
        if (queryToken == titleToken) return 100.0
        if (arabicVariantKey(queryToken) == arabicVariantKey(titleToken)) return 96.0
        if (queryToken.length >= 3 && titleToken.startsWith(queryToken)) return 88.0
        if (titleToken.length >= 3 && queryToken.startsWith(titleToken)) return 72.0
        if (isTransposition(queryToken, titleToken)) return 82.0
        val maxDist = when {
            queryToken.length <= 3 -> 0
            queryToken.length <= 5 -> 1
            else -> 2
        }
        if (maxDist > 0) {
            val dist = editDistance(queryToken, titleToken, maxDist)
            if (dist <= maxDist) return 78.0 - dist * 8.0
        }
        if (phoneticKey(queryToken) == phoneticKey(titleToken)) return 66.0
        if (queryToken.length >= 4 && titleToken.contains(queryToken)) return 60.0
        return null
    }

    /**
     * Smart match score for a query against a title, null = no match.
     * Every query token must match some title token (fuzzy allowed);
     * missing spaces ("breakingbad") match the compacted title.
     */
    fun smartMatchScore(query: String, title: String): Double? {
        val queryTokens = searchTokens(query)
        if (queryTokens.isEmpty()) return null
        val titleTokens = searchTokens(title)
        if (titleTokens.isEmpty()) return null
        return smartMatchScoreTokens(
            queryTokens, titleTokens,
            titleTokens.joinToString(" "),
            titleTokens.joinToString(""),
        )
    }

    /**
     * Token-based core of [smartMatchScore] with precomputed title
     * tokens/joined/compact forms (search index path). Identical
     * scoring: the index only narrows candidates, never re-ranks.
     */
    fun smartMatchScoreTokens(
        queryTokens: List<String>,
        titleTokens: List<String>,
        titleJoined: String,
        titleCompact: String,
    ): Double? {
        if (queryTokens.isEmpty() || titleTokens.isEmpty()) return null
        val queryKey = queryTokens.joinToString(" ")
        var score = 0.0
        if (titleJoined.contains(queryKey)) score += 40.0
        var total = 0.0
        for (qt in queryTokens) {
            val best = titleTokens.mapNotNull { tokenMatchScore(qt, it) }
                .maxOrNull() ?: run {
                    // Missing-space query token spanning title tokens.
                    if (qt.length >= 5 && titleCompact.contains(qt)) 70.0
                    else if (qt.length >= 6 &&
                        editDistance(qt, titleCompact.take(qt.length + 2), 2) <= 2
                    ) 62.0
                    else return null
                }
            total += best
        }
        score += total / queryTokens.size
        // Prefer titles where the query covers most of the title.
        score += 10.0 * queryTokens.size / maxOf(titleTokens.size, queryTokens.size)
        return score
    }

    /**
     * Ranked smart search over items (off-main; debounced by caller).
     *
     * [shouldContinue] is the caller's cancellation check (audit
     * v1.2.83): coroutine cancellation cannot interrupt this CPU
     * loop on its own, so a superseded keystroke search used to run
     * the full ~48k scan to completion on the Default pool,
     * competing with the search that replaced it. Checked every
     * 512 items; a cancelled search returns empty, never partial
     * results that could paint as if complete.
     */
    fun smartSearch(
        items: List<StreamItem>,
        query: String,
        hideAdult: Boolean,
        limit: Int = 500,
        hiddenKeys: Set<String> = emptySet(),
        shouldContinue: () -> Boolean = { true },
    ): List<StreamItem> {
        if (query.isBlank()) return emptyList()
        val scored = ArrayList<Pair<StreamItem, Double>>()
        var scanned = 0
        for (item in items) {
            if (++scanned % 512 == 0 && !shouldContinue()) return emptyList()
            if (!Visibility.isVisible(item, hideAdult, hiddenKeys)) continue
            smartMatchScore(query, item.name)?.let { scored.add(item to it) }
        }
        if (!shouldContinue()) return emptyList()
        return scored
            .sortedWith(
                compareByDescending<Pair<StreamItem, Double>> { it.second }
                    .thenByDescending { normalizeRating(it.first.rating) }
                    .thenByDescending { it.first.added }
                    .thenBy { nameSortKey(it.first.name) }
            )
            .take(limit)
            .map { it.first }
    }

    /**
     * Inverted search index (structural phase): per-section entries
     * with precomputed tokens/joined/compact forms, distinct-token
     * postings, phonetic postings and compact-trigram postings.
     * Candidate generation covers every [tokenMatchScore] tier plus
     * the missing-space compact fallback, then candidates are scored
     * with the exact [smartMatchScoreTokens] math and the exact
     * [smartSearch] comparator/limit — results must be identical to
     * the scan, only faster. Built off-main per catalog; callers
     * fall back to [searchFiltered] until it is ready.
     */
    class SearchIndex(
        private val sections: Map<ContentType, Section>,
    ) {
        class Entry(
            val item: StreamItem,
            val tokens: List<String>,
            val joined: String,
            val compact: String,
        )

        class Section(
            val entries: List<Entry>,
            /** distinct title token -> entry indices */
            val postings: Map<String, IntArray>,
            /** phonetic key -> entry indices */
            val phoneticPostings: Map<String, IntArray>,
            /** compact-title trigram -> entry indices */
            val compactTrigrams: Map<String, IntArray>,
        )

        val entryCount: Int get() = sections.values.sumOf { it.entries.size }
        val vocabularySize: Int
            get() = sections.values.sumOf { it.postings.size }

        fun section(type: ContentType): Section? = sections[type]
    }

    fun buildSearchIndex(catalog: Catalog): SearchIndex {
        fun section(items: List<StreamItem>): SearchIndex.Section {
            val entries = ArrayList<SearchIndex.Entry>(items.size)
            val postings = HashMap<String, MutableList<Int>>()
            val phonetic = HashMap<String, MutableList<Int>>()
            val trigrams = HashMap<String, MutableList<Int>>()
            for ((index, item) in items.withIndex()) {
                val tokens = searchTokens(item.name)
                val joined = tokens.joinToString(" ")
                val compact = tokens.joinToString("")
                entries.add(SearchIndex.Entry(item, tokens, joined, compact))
                for (token in tokens.toSet()) {
                    postings.getOrPut(token) { ArrayList() }.add(index)
                    phonetic.getOrPut(phoneticKey(token)) { ArrayList() }
                        .add(index)
                }
                if (compact.length >= 3) {
                    val seen = HashSet<String>()
                    for (i in 0..compact.length - 3) {
                        val tri = compact.substring(i, i + 3)
                        if (seen.add(tri)) {
                            trigrams.getOrPut(tri) { ArrayList() }.add(index)
                        }
                    }
                }
            }
            fun freeze(
                map: Map<String, MutableList<Int>>,
            ): Map<String, IntArray> =
                map.mapValues { (_, v) -> v.toIntArray() }
            return SearchIndex.Section(
                entries, freeze(postings), freeze(phonetic), freeze(trigrams),
            )
        }
        return SearchIndex(
            mapOf(
                ContentType.LIVE to section(catalog.live),
                ContentType.VOD to section(catalog.vod),
                ContentType.SERIES to section(catalog.series),
            ),
        )
    }

    /**
     * Indexed equivalent of [smartSearch] over one section, with an
     * extra candidate [filter] (rating/year) applied before the
     * limit exactly as [searchFiltered]'s pool does. Returns null
     * when the section is not indexed (caller falls back to the
     * scan); empty on cancellation, matching [smartSearch].
     */
    fun searchIndexed(
        index: SearchIndex,
        type: ContentType,
        query: String,
        hideAdult: Boolean,
        limit: Int = 500,
        hiddenKeys: Set<String> = emptySet(),
        shouldContinue: () -> Boolean = { true },
        filter: (StreamItem) -> Boolean = { true },
    ): List<StreamItem>? {
        val section = index.section(type) ?: return null
        if (query.isBlank() || limit <= 0) return emptyList()
        val queryTokens = searchTokens(query)
        if (queryTokens.isEmpty()) return emptyList()
        var candidates: java.util.BitSet? = null
        for (qt in queryTokens) {
            val forToken = java.util.BitSet(section.entries.size)
            // Distinct-vocabulary scan with safe prunes: every
            // tokenMatchScore tier is exact/prefix (either way),
            // transposition/edit (length diff <= 2), substring, or
            // phonetic (served by phoneticPostings below).
            var scanned = 0
            for ((token, posting) in section.postings) {
                if (++scanned % 4096 == 0 && !shouldContinue()) {
                    return emptyList()
                }
                val plausible = token == qt ||
                    (qt.length >= 3 && token.startsWith(qt)) ||
                    (token.length >= 3 && qt.startsWith(token)) ||
                    kotlin.math.abs(token.length - qt.length) <= 2 ||
                    (qt.length >= 4 && token.contains(qt))
                if (plausible && tokenMatchScore(qt, token) != null) {
                    for (entryIndex in posting) forToken.set(entryIndex)
                }
            }
            section.phoneticPostings[phoneticKey(qt)]?.let { posting ->
                for (entryIndex in posting) forToken.set(entryIndex)
            }
            // Missing-space compact fallback candidates.
            if (qt.length >= 5) {
                var compactCandidates: java.util.BitSet? = null
                for (i in 0..qt.length - 3) {
                    val posting = section.compactTrigrams[
                        qt.substring(i, i + 3),
                    ]
                    if (posting == null) {
                        compactCandidates = java.util.BitSet()
                        break
                    }
                    val bits = java.util.BitSet(section.entries.size)
                    for (entryIndex in posting) bits.set(entryIndex)
                    if (compactCandidates == null) {
                        compactCandidates = bits
                    } else {
                        compactCandidates.and(bits)
                    }
                }
                compactCandidates?.let { bits ->
                    var entryIndex = bits.nextSetBit(0)
                    while (entryIndex >= 0) {
                        if (section.entries[entryIndex].compact.contains(qt)) {
                            forToken.set(entryIndex)
                        }
                        entryIndex = bits.nextSetBit(entryIndex + 1)
                    }
                }
            }
            if (qt.length >= 6) {
                // Edit-distance compact fallback has no exact
                // posting form; scan compact strings with the
                // bounded distance (early row exit) only.
                var scannedCompact = 0
                for ((entryIndex, entry) in section.entries.withIndex()) {
                    if (++scannedCompact % 4096 == 0 && !shouldContinue()) {
                        return emptyList()
                    }
                    if (forToken.get(entryIndex)) continue
                    if (entry.compact.length < qt.length - 2) continue
                    if (editDistance(
                            qt, entry.compact.take(qt.length + 2), 2,
                        ) <= 2
                    ) {
                        forToken.set(entryIndex)
                    }
                }
            }
            if (candidates == null) {
                candidates = forToken
            } else {
                candidates.and(forToken)
            }
            if (candidates.isEmpty) return emptyList()
        }
        val bits = candidates ?: return emptyList()
        val scored = ArrayList<Pair<StreamItem, Double>>()
        var scanned = 0
        var entryIndex = bits.nextSetBit(0)
        while (entryIndex >= 0) {
            if (++scanned % 512 == 0 && !shouldContinue()) {
                return emptyList()
            }
            val entry = section.entries[entryIndex]
            if (Visibility.isVisible(entry.item, hideAdult, hiddenKeys) &&
                filter(entry.item)
            ) {
                smartMatchScoreTokens(
                    queryTokens, entry.tokens, entry.joined, entry.compact,
                )?.let { scored.add(entry.item to it) }
            }
            entryIndex = bits.nextSetBit(entryIndex + 1)
        }
        if (!shouldContinue()) return emptyList()
        return scored
            .sortedWith(
                compareByDescending<Pair<StreamItem, Double>> { it.second }
                    .thenByDescending { normalizeRating(it.first.rating) }
                    .thenByDescending { it.first.added }
                    .thenBy { nameSortKey(it.first.name) }
            )
            .take(limit)
            .map { it.first }
    }

    /**
     * Closest-match recovery for Search (approved redesign): when the
     * strict every-token smart search finds nothing, rank by partial
     * token coverage, looser edit distance, genre/cast/director tokens
     * and popularity. Arabic and Latin fold through the same titleKey
     * pipeline as smart search, so an Arabic query can recover a
     * transliterated title and vice versa. If even the relaxed score
     * finds nothing (gibberish query), the best-known visible titles
     * are returned instead of a dead-end empty screen. Cancellation
     * follows smartSearch: a superseded scan returns empty.
     */
    fun closestSearch(
        items: List<StreamItem>,
        query: String,
        hideAdult: Boolean,
        limit: Int = 60,
        hiddenKeys: Set<String> = emptySet(),
        shouldContinue: () -> Boolean = { true },
    ): List<StreamItem> {
        val queryTokens = searchTokens(query)
        if (queryTokens.isEmpty() || limit <= 0) return emptyList()
        val scored = ArrayList<Pair<StreamItem, Double>>()
        val fallback = ArrayList<Pair<StreamItem, Double>>()
        var scanned = 0
        for (item in items) {
            if (++scanned % 512 == 0 && !shouldContinue()) return emptyList()
            if (!Visibility.isVisible(item, hideAdult, hiddenKeys)) continue
            // Popularity fallback is bounded by the caller's pool and
            // only sorted if no relaxed match clears the threshold.
            fallback.add(
                item to (knownRating(item) * 100.0 +
                    normalizeRating(item.rating) +
                    (item.added.coerceAtLeast(0L) / 1_000_000_000.0)),
            )
            val titleTokens = searchTokens(item.name)
            if (titleTokens.isEmpty()) continue
            val metaTokens = searchTokens(
                listOf(item.genre, item.cast, item.director)
                    .filter { it.isNotBlank() }
                    .joinToString(" "),
            )
            var total = 0.0
            var matched = 0
            for (qt in queryTokens) {
                var best = titleTokens.mapNotNull { tokenMatchScore(qt, it) }
                    .maxOrNull() ?: 0.0
                if (best == 0.0 && qt.length >= 4) {
                    // Looser than smart search: "thrones" should still
                    // recover "dragon"-style neighbours by shared
                    // letters when no exact token exists on the server.
                    for (tt in titleTokens) {
                        if (tt.length < 4) continue
                        val maxDist = maxOf(2, qt.length / 3)
                        val dist = editDistance(qt, tt, maxDist)
                        if (dist <= maxDist) {
                            best = maxOf(best, 52.0 - dist * 7.0)
                        } else if (qt.take(3) == tt.take(3)) {
                            best = maxOf(best, 38.0)
                        }
                    }
                }
                if (best == 0.0 && metaTokens.isNotEmpty()) {
                    best = (metaTokens.mapNotNull { tokenMatchScore(qt, it) }
                        .maxOrNull() ?: 0.0) * 0.68
                }
                if (best > 0.0) matched++
                total += best
            }
            if (matched == 0) continue
            var score = total / queryTokens.size
            score += 28.0 * matched / queryTokens.size
            score += 8.0 * queryTokens.size /
                maxOf(titleTokens.size, queryTokens.size)
            // A full smart match (shouldn't normally reach here) and
            // known quality break ties toward the obvious title.
            smartMatchScore(query, item.name)?.let { score += it }
            score += knownRating(item) * 0.35
            if (score >= 24.0) scored.add(item to score)
        }
        if (!shouldContinue()) return emptyList()
        val ranked = if (scored.isNotEmpty()) scored else fallback
        return ranked
            .sortedWith(
                compareByDescending<Pair<StreamItem, Double>> { it.second }
                    .thenByDescending { knownRating(it.first) }
                    .thenByDescending { it.first.added }
                    .thenBy { nameSortKey(it.first.name) }
            )
            .take(limit)
            .map { it.first }
    }

    /**
     * "Did you mean" correction when the query only matched fuzzily:
     * the top result's cleaned title, or null for exact matches.
     */
    // Precompiled once (bracketRegex below is the same pattern).
    private val didYouMeanQualityRegex = Regex(
        """\b(4K|UHD|HD|HEVC|x265|1080p|720p)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val whitespaceRegex = Regex("""\s+""")

    fun didYouMean(query: String, results: List<StreamItem>): String? {
        val top = results.firstOrNull() ?: return null
        val queryKey = searchTokens(query).joinToString(" ")
        if (queryKey.isBlank()) return null
        val topKey = searchTokens(top.name).joinToString(" ")
        if (topKey.contains(queryKey)) return null
        val corrected = top.name
            .replace(bracketRegex, " ")
            .replace(didYouMeanQualityRegex, " ")
            .replace(whitespaceRegex, " ")
            .trim()
            .trim('-', '|', ' ')
        return corrected.takeIf {
            it.isNotBlank() && searchTokens(it).joinToString(" ") != queryKey
        }
    }

    fun filterAndSort(
        items: List<StreamItem>,
        categoryId: String?,
        query: String,
        sort: SortMode,
        hideAdult: Boolean,
        hiddenKeys: Set<String> = emptySet(),
        shouldContinue: () -> Boolean = { true },
    ): List<StreamItem> {
        val q = query.trim()
        val pool = items.filter { item ->
            (categoryId == null || item.belongsToCategory(categoryId)) &&
                Visibility.isVisible(item, hideAdult, hiddenKeys)
        }
        if (q.isNotEmpty()) {
            // Smart fuzzy search ranks by match quality, then the
            // section's chosen sort as tiebreak. Cancellation is
            // checked in the scan (see smartSearch).
            val scored = ArrayList<Pair<StreamItem, Double>>()
            var scanned = 0
            for (item in pool) {
                if (++scanned % 512 == 0 && !shouldContinue()) {
                    return emptyList()
                }
                smartMatchScore(q, item.name)?.let { scored.add(item to it) }
            }
            if (!shouldContinue()) return emptyList()
            val tiebreak: Comparator<Pair<StreamItem, Double>> = when (sort) {
                SortMode.NAME -> compareBy { nameSortKey(it.first.name) }
                SortMode.RECENT -> compareByDescending<Pair<StreamItem, Double>> {
                    it.first.added
                }.thenByDescending { yearOf(it.first) ?: 0 }
                SortMode.RATING -> compareByDescending<Pair<StreamItem, Double>> {
                    knownRating(it.first)
                }.thenByDescending { normalizeRating(it.first.rating) }
            }
            return scored
                .sortedWith(compareByDescending<Pair<StreamItem, Double>> { it.second }
                    .then(tiebreak))
                .map { it.first }
        }
        val filtered = pool
        // Decorate-sort: lowercase/year/id keys computed once per
        // item, not once per comparison (sortedBy/compareBy call
        // their selectors on every comparison). Same keys and
        // stable order as the old comparator sorts.
        return when (sort) {
            SortMode.NAME -> filtered
                .map { it to nameSortKey(it.name) }
                .sortedBy { it.second }
                .map { it.first }
            SortMode.RECENT -> {
                class Decorated(
                    val item: StreamItem,
                    val year: Int,
                    val idNumber: Long,
                    val nameLower: String,
                )
                filtered.map {
                    Decorated(
                        it, yearOf(it) ?: 0,
                        it.id.toLongOrNull() ?: 0L, nameSortKey(it.name),
                    )
                }.sortedWith(
                    compareByDescending<Decorated> { it.item.added }
                        .thenByDescending { it.year }
                        .thenByDescending { it.idNumber }
                        .thenBy { it.nameLower }
                ).map { it.item }
            }
            // Known IMDb/TMDB ratings first. Titles with no cached
            // rating yet order among themselves by the server rating
            // as a hint only (never displayed, never above a known
            // rating) instead of arbitrary catalog order; the browse
            // screen resolves the top of this list in the background
            // and re-sorts as real ratings land.
            SortMode.RATING -> {
                class RatingDecorated(
                    val item: StreamItem,
                    val known: Double,
                    val server: Double,
                    val nameLower: String,
                )
                filtered.map {
                    RatingDecorated(
                        it, knownRating(it),
                        normalizeRating(it.rating), nameSortKey(it.name),
                    )
                }.sortedWith(
                    compareByDescending<RatingDecorated> { it.known }
                        .thenByDescending { it.server }
                        .thenByDescending { it.item.added }
                        .thenBy { it.nameLower }
                ).map { it.item }
            }
        }
    }

    fun search(
        items: List<StreamItem>,
        query: String,
        hideAdult: Boolean,
        hiddenKeys: Set<String> = emptySet(),
    ): List<StreamItem> = smartSearch(items, query, hideAdult, hiddenKeys = hiddenKeys)

    /** Top-rated hero picks without sorting the whole catalog: single pass top-5. */
    fun heroItems(
        catalog: Catalog,
        hideAdult: Boolean,
        hiddenKeys: Set<String> = emptySet(),
    ): List<StreamItem> {
        val top = ArrayList<StreamItem>(6)
        fun consider(item: StreamItem) {
            if (!Visibility.isVisible(item, hideAdult, hiddenKeys)) return
            val r = knownRating(item)
            if (r <= 0.0) return
            var i = top.indexOfFirst { knownRating(it) < r }
            if (i < 0) i = top.size
            if (i < 5) {
                top.add(i, item)
                if (top.size > 5) top.removeAt(top.lastIndex)
            }
        }
        catalog.vod.forEach(::consider)
        catalog.series.forEach(::consider)
        if (top.isNotEmpty()) return top
        return catalog.live
            .filter { Visibility.isVisible(it, hideAdult, hiddenKeys) }
            .take(5)
    }

    fun visibleCounts(
        catalog: Catalog,
        hideAdult: Boolean,
        hiddenKeys: Set<String> = emptySet(),
    ): Triple<Int, Int, Int> {
        if (!hideAdult && hiddenKeys.isEmpty()) {
            return Triple(catalog.live.size, catalog.vod.size, catalog.series.size)
        }
        fun count(items: List<StreamItem>) =
            items.count { Visibility.isVisible(it, hideAdult, hiddenKeys) }
        return Triple(count(catalog.live), count(catalog.vod), count(catalog.series))
    }

    fun itemIndex(catalog: Catalog): Map<String, StreamItem> {
        val total = catalog.live.size + catalog.vod.size + catalog.series.size
        // Presize past the 0.75 load factor: a 60k index otherwise
        // rehashes several times inside Home Phase A.
        val map = HashMap<String, StreamItem>(total * 4 / 3 + 16)
        catalog.live.forEach { map["${ContentType.LIVE}_${it.id}"] = it }
        catalog.vod.forEach { map["${ContentType.VOD}_${it.id}"] = it }
        catalog.series.forEach { map["${ContentType.SERIES}_${it.id}"] = it }
        return map
    }

    // ---- v1.2.0 feature logic (pure, unit-tested) ----

    private val yearRegex = Regex("""(19|20)\d{2}""")

    /** A release year must be plausible: not a title number
     *  from the future ("Blade Runner 2049"). Announced
     *  titles up to two years out still count. */
    private fun plausibleYear(year: Int?): Int? =
        year?.takeIf {
            it in 1900..(java.time.Year.now().value + 2)
        }

    /**
     * Year from release date, else a year embedded in the
     * title ("Movie 2024", "Movie (2024) 4K").
     *
     * Audit #27: a year-shaped TITLE number is not a release
     * year — "1917" and "2001: A Space Odyssey" (leading),
     * "Blade Runner 2049" (implausible future) previously
     * poisoned every identity key/match with a bogus year.
     * A name year counts only bracketed, or trailing after
     * the title words with nothing but quality/language tags
     * behind it, and only when plausible.
     */
    // Bounded memo (v1.2.317): yearOf ran regex
    // tokenization per entering card on Main.
    // Concurrent, not synchronizedMap: Home Phase A and
    // index builders hit this from several Default threads;
    // one global lock + access-order list mutation per hit
    // serialized the scan. Bounded by clear-on-overflow.
    private val yearCache =
        java.util.concurrent.ConcurrentHashMap<String, Int?>(1024)

    fun yearOf(item: StreamItem): Int? {
        val memoKey = item.releaseDate + "|" + item.name
        yearCache[memoKey]?.let { return it }
        val result = yearOfUncached(item)
        if (result != null) {
            if (yearCache.size > 65_536) yearCache.clear()
            yearCache[memoKey] = result
        }
        return result
    }

    /** First (19|20)xx year in [text], manual scan with
     *  the same match semantics as yearRegex (v1.2.385:
     *  regex find per title fed home_derived). */
    private fun firstYearIn(text: String): Int? {
        var i = 0
        while (i + 3 < text.length) {
            val a = text[i]
            val b = text[i + 1]
            if (a == '1' && b == '9' || a == '2' && b == '0') {
                val c = text[i + 2]
                val d = text[i + 3]
                if (c.isDigit() && d.isDigit()) {
                    return text.substring(i, i + 4).toInt()
                }
            }
            i++
        }
        return null
    }

    private fun yearOfUncached(item: StreamItem): Int? {
        plausibleYear(firstYearIn(item.releaseDate))
            ?.let { return it }
        return yearOfName(item.name)
    }

    /** Release year carried by a catalog name alone, or null
     *  (see [yearOf] for the title-number rules). */
    fun yearOfName(name: String): Int? {
        // Bracketed year anywhere: "1917 (2019)". Manual
        // bracket scan, same segments bracketRegex finds
        // for the common [..] / (..) shapes.
        var bracketYear: Int? = null
        var i = 0
        while (i < name.length) {
            val open = name[i]
            if (open == '[' || open == '(') {
                val close = if (open == '[') ']' else ')'
                val end = name.indexOf(close, i + 1)
                if (end > i) {
                    plausibleYear(
                        firstYearIn(name.substring(i, end + 1)),
                    )?.let { bracketYear = it }
                    i = end
                }
            }
            i++
        }
        bracketYear?.let { return it }
        // Manual token scan: letter/digit/mark runs of the
        // lowercase name, same tokens titleTokenRegex finds.
        val lower = name.lowercase()
        val tokens = ArrayList<String>()
        var start = -1
        for (j in lower.indices) {
            val ch = lower[j]
            val isToken = ch.isLetterOrDigit() ||
                ch.code in 0x300..0x36F || isArabicMark(ch)
            if (isToken && start < 0) start = j
            if (!isToken && start >= 0) {
                tokens.add(lower.substring(start, j))
                start = -1
            }
        }
        if (start >= 0) tokens.add(lower.substring(start))
        for (index in tokens.indices.reversed()) {
            if (index == 0) break
            if (!isYearToken(tokens[index])) continue
            val year = plausibleYear(tokens[index].toIntOrNull())
                ?: continue
            val trailing = tokens.drop(index + 1)
            if (trailing.all { token ->
                    token in qualityTokens ||
                        token in langPrefixTokens ||
                        token in arabicTagTokens ||
                        seasonTokenRegex.matches(token)
                }
            ) {
                return year
            }
            // A year with title words behind it is part of
            // the title ("Movie 2024 Returns").
            return null
        }
        return null
    }

    private val arabicTagTokens = setOf("مدبلج", "مترجم", "عربي")
    private val seasonTokenRegex = Regex("""s\d{1,2}|season""")

    // Genre aliases (English + Arabic) folded to canonical keys.
    // Combined TMDB TV genres ("Sci-Fi & Fantasy") expand to both.
    private val genreAliases: Map<String, Set<String>> = mapOf(
        "sci-fi" to setOf("science fiction"),
        "sci fi" to setOf("science fiction"),
        "scifi" to setOf("science fiction"),
        "science fiction" to setOf("science fiction"),
        "sci-fi & fantasy" to setOf("science fiction", "fantasy"),
        "science-fiction" to setOf("science fiction"),
        "action & adventure" to setOf("action", "adventure"),
        "war & politics" to setOf("war", "politics"),
        "science fiction & fantasy" to setOf("science fiction", "fantasy"),
        "sci-fi and fantasy" to setOf("science fiction", "fantasy"),
        "خيال علمي" to setOf("science fiction"),
        "الخيال العلمي" to setOf("science fiction"),
        "فانتازيا" to setOf("fantasy"),
        "kids" to setOf("family"),
        "children" to setOf("family"),
        "أطفال" to setOf("family"),
        "عائلي" to setOf("family"),
        "دراما" to setOf("drama"),
        "كوميديا" to setOf("comedy"),
        "أكشن" to setOf("action"),
        "اكشن" to setOf("action"),
        "رعب" to setOf("horror"),
        "إثارة" to setOf("thriller"),
        "اثارة" to setOf("thriller"),
        "تشويق" to setOf("thriller"),
        "رومانسي" to setOf("romance"),
        "جريمة" to setOf("crime"),
        "غموض" to setOf("mystery"),
        "مغامرة" to setOf("adventure"),
        "مغامرات" to setOf("adventure"),
        "وثائقي" to setOf("documentary"),
        "حرب" to setOf("war"),
        "تاريخي" to setOf("history"),
        "أنيميشن" to setOf("animation"),
        "رسوم متحركة" to setOf("animation"),
        "موسيقى" to setOf("music"),
        "غربي" to setOf("western"),
    )

    // Alias lookup keyed by the Arabic-folded label too, so
    // إثاره / اثارة / أَطْفَال / عائلى hit the same canonical genre
    // as إثارة / أطفال / عائلي without listing every spelling.
    private val genreAliasesFolded: Map<String, Set<String>> =
        genreAliases.entries.associate { (alias, canonical) ->
            foldArabicChars(alias) to canonical
        }

    /** Normalize a genre label for matching (synonyms folded). */
    fun normalizeGenre(text: String): String {
        val key = foldArabicChars(text.trim().lowercase())
        return genreAliases[key]?.firstOrNull()
            ?: genreAliasesFolded[key]?.firstOrNull()
            ?: key
    }

    /**
     * Canonical genre keys found in free text (genre field or a
     * category name like "EN | Sci-Fi"): exact labels, combined
     * genres expanded, and alias phrases anywhere in the text.
     */
    fun genreKeysInText(text: String): Set<String> {
        if (text.isBlank()) return emptySet()
        val lower = foldArabicChars(text.lowercase())
        val out = HashSet<String>()
        for (label in splitGenres(text)) {
            val key = foldArabicChars(label.trim().lowercase())
            val canonical = genreAliases[key] ?: genreAliasesFolded[key]
            canonical?.let { out.addAll(it) } ?: out.add(key)
        }
        for ((alias, canonical) in genreAliasesFolded) {
            if (alias.length >= 4 && lower.contains(alias)) out.addAll(canonical)
        }
        // Canonical genre words inside category names
        // ("EN | Action Movies") are genres too.
        for (genre in listOf(
            "action", "adventure", "animation", "comedy", "crime",
            "documentary", "drama", "family", "fantasy", "history",
            "horror", "music", "mystery", "romance", "thriller",
            "war", "western",
        )) {
            if (Regex("\\b" + genre + "\\b").containsMatchIn(lower)) out.add(genre)
        }
        return out
    }

    /**
     * Decode HTML entities some panels embed in genre text
     * ("Sci-Fi &amp; Fantasy" showed a bogus "amp" genre chip,
     * Mohammed 2026-12-18). Numeric entities included.
     */
    private val numericEntityRegex = Regex("""&#(\d+);""")
    private val hexEntityRegex = Regex("&#[xX]([0-9a-fA-F]+);")

    fun decodeHtmlEntities(text: String): String {
        if (!text.contains('&')) return text
        var out = text
            .replace("&amp;", "&", ignoreCase = true)
            .replace("&quot;", "\"", ignoreCase = true)
            .replace("&apos;", "'", ignoreCase = true)
            .replace("&#39;", "'")
            .replace("&nbsp;", " ", ignoreCase = true)
            .replace("&lt;", "<", ignoreCase = true)
            .replace("&gt;", ">", ignoreCase = true)
        out = numericEntityRegex.replace(out) { m ->
            m.groupValues[1].toIntOrNull()
                ?.takeIf { it in 32..0x10FFFF }
                ?.let { String(Character.toChars(it)) } ?: m.value
        }
        out = hexEntityRegex.replace(out) { m ->
            m.groupValues[1].toIntOrNull(16)
                ?.takeIf { it in 32..0x10FFFF }
                ?.let { String(Character.toChars(it)) } ?: m.value
        }
        return out
    }

    // Entity fragments left by broken encoding; never real genres.
    private val genreJunk = setOf("amp", "quot", "apos", "nbsp", "lt", "gt")

    /** Split a multi-genre string ("Drama / Thriller, Crime") into labels. */
    fun splitGenres(text: String): List<String> = decodeHtmlEntities(text)
        .split(',', ';', '|', '/', '&')
        .map { it.trim() }
        .filter { it.length > 1 && it.lowercase() !in genreJunk }
        .distinctBy { it.lowercase() }

    /**
     * Titles whose catalog genre field includes [genre] (exact label
     * match after normalization, so "Drama" matches "Drama / Thriller"
     * but not "Melodrama"). Sorted rating-first for a useful browse.
     */
    fun byGenre(
        items: List<StreamItem>,
        genre: String,
        hideAdult: Boolean,
        categoryNames: Map<String, String> = emptyMap(),
        hiddenKeys: Set<String> = emptySet(),
        shouldContinue: () -> Boolean = { true },
    ): List<StreamItem> {
        val targets = genreKeysInText(genre)
        if (targets.isEmpty()) return emptyList()
        val matched = ArrayList<StreamItem>()
        var scanned = 0
        for (item in items) {
            if (++scanned % 512 == 0 && !shouldContinue()) return emptyList()
            if (!Visibility.isVisible(item, hideAdult, hiddenKeys)) continue
            // Genre field first; series catalog rows often have no
            // genre (detail-only), so the category name is the
            // fallback signal ("EN | Sci-Fi", "خيال علمي", ...).
            if (genreKeysInText(item.genre).any { it in targets } ||
                genreKeysInText(categoryNames[item.categoryId].orEmpty())
                    .any { it in targets }
            ) {
                matched.add(item)
            }
        }
        return matched.sortedWith(
            compareByDescending<StreamItem> { normalizeRating(it.rating) }
                .thenByDescending { yearOf(it) ?: 0 }
                .thenBy { nameSortKey(it.name) }
        )
    }

    fun searchFiltered(
        items: List<StreamItem>,
        query: String,
        hideAdult: Boolean,
        minRating: Double = 0.0,
        year: Int? = null,
        imdbCache: Map<String, String> = emptyMap(),
        tmdbCache: Map<String, String> = emptyMap(),
        hiddenKeys: Set<String> = emptySet(),
        shouldContinue: () -> Boolean = { true },
    ): List<StreamItem> {
        val q = query.trim()
        val pool = ArrayList<StreamItem>()
        var scanned = 0
        for (item in items) {
            if (++scanned % 512 == 0 && !shouldContinue()) return emptyList()
            if (Visibility.isVisible(item, hideAdult, hiddenKeys) &&
                ImdbRatings.effectiveRating(item, imdbCache, tmdbCache) >= minRating &&
                (year == null || yearOf(item) == year)
            ) {
                pool.add(item)
            }
        }
        if (!shouldContinue()) return emptyList()
        return if (q.isEmpty()) {
            // Filter-only browsing (Arabic / genre / year / rating
            // with no query): newest and best-known first, not raw
            // provider order.
            pool.sortedWith(
                compareByDescending<StreamItem> { it.added }
                    .thenByDescending {
                        ImdbRatings.effectiveRating(it, imdbCache, tmdbCache)
                    }
                    .thenBy { nameSortKey(it.name) }
            )
        } else {
            smartSearch(
                pool, q, hideAdult, hiddenKeys = hiddenKeys,
                shouldContinue = shouldContinue,
            )
        }
    }

    /** Closest matches under the same rating/year filters as search. */
    fun closestFiltered(
        items: List<StreamItem>,
        query: String,
        hideAdult: Boolean,
        minRating: Double = 0.0,
        year: Int? = null,
        imdbCache: Map<String, String> = emptyMap(),
        tmdbCache: Map<String, String> = emptyMap(),
        hiddenKeys: Set<String> = emptySet(),
        shouldContinue: () -> Boolean = { true },
    ): List<StreamItem> {
        val pool = ArrayList<StreamItem>()
        var scanned = 0
        for (item in items) {
            if (++scanned % 512 == 0 && !shouldContinue()) return emptyList()
            if (Visibility.isVisible(item, hideAdult, hiddenKeys) &&
                ImdbRatings.effectiveRating(item, imdbCache, tmdbCache) >= minRating &&
                (year == null || yearOf(item) == year)
            ) {
                pool.add(item)
            }
        }
        if (!shouldContinue()) return emptyList()
        return closestSearch(
            pool, query, hideAdult, hiddenKeys = hiddenKeys,
            shouldContinue = shouldContinue,
        )
    }

    /**
     * Bounded top-N insertion (descending by [key], computed once per
     * item). Replaces full 48k sorts whose comparators recomputed keys
     * (IMDb cache key -> titleKey -> Regex compiles) per comparison —
     * the dominant cost behind the v1.2.4 Home skeleton hang.
     */
    private class TopN(private val limit: Int) {
        val items = ArrayList<StreamItem>(limit + 1)
        private val keys = ArrayList<Double>(limit + 1)
        fun offer(item: StreamItem, key: Double) {
            if (limit <= 0) return
            if (items.size == limit && key <= keys.last()) return
            var i = keys.indexOfFirst { it < key }
            if (i < 0) i = items.size
            if (i < limit) {
                items.add(i, item)
                keys.add(i, key)
                if (items.size > limit) {
                    items.removeAt(items.lastIndex)
                    keys.removeAt(keys.lastIndex)
                }
            }
        }
    }

    /** Recently added across movies+series (bounded top-N, single pass). */
    fun recentlyAdded(
        catalog: Catalog,
        hideAdult: Boolean,
        limit: Int = 20,
        hiddenKeys: Set<String> = emptySet(),
    ): List<StreamItem> {
        // Pool 3x the row, then dedupe copies (Mohammed, 2026-12-17:
        // "Breaking Bad" + "Breaking Bad 4K" side by side in one row
        // looks unprofessional) and backfill from the pool.
        val top = TopN(limit * 3)
        for (item in catalog.vod) {
            if (item.added > 0 && Visibility.isVisible(item, hideAdult, hiddenKeys)) {
                top.offer(item, item.added.toDouble())
            }
        }
        for (item in catalog.series) {
            if (item.added > 0 && Visibility.isVisible(item, hideAdult, hiddenKeys)) {
                top.offer(item, item.added.toDouble())
            }
        }
        return dedupeByTitle(top.items).take(limit)
    }

    fun topRated(
        catalog: Catalog,
        hideAdult: Boolean,
        limit: Int = 20,
        imdbCache: Map<String, String> = emptyMap(),
        tmdbCache: Map<String, String> = emptyMap(),
        hiddenKeys: Set<String> = emptySet(),
    ): List<StreamItem> {
        val top = TopN(limit * 3)
        for (item in catalog.vod) {
            if (!Visibility.isVisible(item, hideAdult, hiddenKeys)) continue
            val rating = ImdbRatings.effectiveRating(item, imdbCache, tmdbCache)
            if (rating > 0) top.offer(item, rating)
        }
        for (item in catalog.series) {
            if (!Visibility.isVisible(item, hideAdult, hiddenKeys)) continue
            val rating = ImdbRatings.effectiveRating(item, imdbCache, tmdbCache)
            if (rating > 0) top.offer(item, rating)
        }
        return dedupeByTitle(top.items).take(limit)
    }

    /** Everything Home needs for first paint, computed in one pass. */
    data class HomeDerived(
        val heroItems: List<StreamItem>,
        val visibleCounts: Triple<Int, Int, Int>,
        val recentlyAdded: List<StreamItem>,
        val topRated: List<StreamItem>,
        val spotlightTitle: String,
        val spotlightItems: List<StreamItem>,
    )

    /**
     * Single-pass Home derivation over movies+series (plus live count):
     * hero top-5, recently-added top-20, top-rated top-20, visible
     * counts and spotlight category counts — no full sorts, no title
     * normalization, rating key computed once per item. Spotlight items
     * need the chosen category first, so they take one extra cheap pass
     * over movies only. This is the ONLY work gating Home content;
     * people/title/search indexes build afterwards, off the critical
     * path (see AppViewModel.publishCatalog).
     */
    fun homeDerived(
        catalog: Catalog,
        hideAdult: Boolean,
        dayOfYear: Int,
        imdbCache: Map<String, String> = emptyMap(),
        tmdbCache: Map<String, String> = emptyMap(),
        hiddenKeys: Set<String> = emptySet(),
    ): HomeDerived {
        // Pools are 3x the row size so dedupeByTitle can collapse
        // quality copies (Breaking Bad + Breaking Bad 4K) and still
        // backfill a full row (Mohammed, 2026-12-17).
        val hero = TopN(15)
        val recent = TopN(60)
        val top = TopN(60)
        var vodCount = 0
        var seriesCount = 0
        val categoryCounts = HashMap<String, Int>()
        fun consider(item: StreamItem, isVod: Boolean) {
            if (!Visibility.isVisible(item, hideAdult, hiddenKeys)) return
            if (isVod) {
                vodCount++
                categoryCounts[item.categoryId] =
                    (categoryCounts[item.categoryId] ?: 0) + 1
            } else {
                seriesCount++
            }
            val rating = ImdbRatings.effectiveRating(item, imdbCache, tmdbCache)
            if (rating > 0) {
                // Featured fallback floor 6.0+ with proof
                // (Mohammed 2026-12-28); Top Rated row unchanged.
                if (rating >= Featured.MIN_RATING) {
                    hero.offer(item, rating)
                }
                top.offer(item, rating)
            }
            if (item.added > 0) recent.offer(item, item.added.toDouble())
        }
        for (item in catalog.vod) consider(item, isVod = true)
        for (item in catalog.series) consider(item, isVod = false)
        val liveCount = if (!hideAdult && hiddenKeys.isEmpty()) {
            catalog.live.size
        } else {
            catalog.live.count { Visibility.isVisible(it, hideAdult, hiddenKeys) }
        }
        val heroItems = if (hero.items.isNotEmpty()) {
            dedupeByTitle(hero.items).take(5)
        } else {
            catalog.live
                .filter { Visibility.isVisible(it, hideAdult, hiddenKeys) }
                .take(5)
        }
        // Spotlight: daily-rotating biggest movie category, best rated.
        var spotlightTitle = ""
        var spotlightItems: List<StreamItem> = emptyList()
        if (catalog.vod.isNotEmpty() && catalog.vodCategories.isNotEmpty()) {
            val topCategories = catalog.vodCategories
                .filter {
                    (categoryCounts[it.id] ?: 0) >= 10 &&
                        Visibility.isVisibleCategory(
                            ContentType.VOD, it.id, it.name, hideAdult, hiddenKeys,
                        )
                }
                .sortedByDescending { categoryCounts[it.id] ?: 0 }
                .take(10)
            if (topCategories.isNotEmpty()) {
                val chosen = topCategories[dayOfYear.mod(topCategories.size)]
                val spot = TopN(60)
                for (item in catalog.vod) {
                    if (item.categoryId != chosen.id) continue
                    if (!Visibility.isVisible(item, hideAdult, hiddenKeys)) continue
                    spot.offer(item, ImdbRatings.effectiveRating(item, imdbCache, tmdbCache))
                }
                spotlightTitle = chosen.name
                spotlightItems = dedupeByTitle(spot.items).take(20)
            }
        }
        return HomeDerived(
            heroItems = heroItems,
            visibleCounts = Triple(liveCount, vodCount, seriesCount),
            recentlyAdded = dedupeByTitle(recent.items).take(20),
            topRated = dedupeByTitle(top.items).take(20),
            spotlightTitle = spotlightTitle,
            spotlightItems = spotlightItems,
        )
    }

    /**
     * Home category spotlight: rotates daily among the biggest movie
     * categories, showing their best-rated titles. Computed off-main;
     * returns (category name, up to [limit] items).
     */
    fun homeSpotlight(
        catalog: Catalog,
        hideAdult: Boolean,
        dayOfYear: Int,
        limit: Int = 20,
        hiddenKeys: Set<String> = emptySet(),
    ): Pair<String, List<StreamItem>> {
        if (catalog.vod.isEmpty() || catalog.vodCategories.isEmpty()) {
            return "" to emptyList()
        }
        val counts = HashMap<String, Int>()
        for (item in catalog.vod) {
            if (!Visibility.isVisible(item, hideAdult, hiddenKeys)) continue
            counts[item.categoryId] = (counts[item.categoryId] ?: 0) + 1
        }
        val topCategories = catalog.vodCategories
            .filter {
                (counts[it.id] ?: 0) >= 10 &&
                    Visibility.isVisibleCategory(
                        ContentType.VOD, it.id, it.name, hideAdult, hiddenKeys,
                    )
            }
            .sortedByDescending { counts[it.id] ?: 0 }
            .take(10)
        if (topCategories.isEmpty()) return "" to emptyList()
        val chosen = topCategories[dayOfYear.mod(topCategories.size)]
        val spot = TopN(limit * 3)
        for (item in catalog.vod) {
            if (item.categoryId != chosen.id) continue
            if (!Visibility.isVisible(item, hideAdult, hiddenKeys)) continue
            spot.offer(item, knownRating(item))
        }
        return chosen.name to dedupeByTitle(spot.items).take(limit)
    }

    // Person-name logic lives in CatalogQueryPeople (audit J);
    // these delegators keep every existing call site unchanged.
    fun parseCastNames(raw: String): List<String> =
        CatalogQueryPeople.parseCastNames(raw)

    fun personKey(name: String): String =
        CatalogQueryPeople.personKey(name)

    fun canonicalPersonName(name: String): String =
        CatalogQueryPeople.canonicalPersonName(name)

    fun personSkeleton(name: String): String =
        CatalogQueryPeople.personSkeleton(name)

    fun personTokenKey(name: String): String =
        CatalogQueryPeople.personTokenKey(name)

    fun editDistance(a: String, b: String, maxDistance: Int = Int.MAX_VALUE): Int =
        CatalogQueryPeople.editDistance(a, b, maxDistance)

    fun personMatches(query: String, candidate: String): Boolean =
        CatalogQueryPeople.personMatches(query, candidate)
    /**
     * Inverted people index: normalized actor/director key -> titles.
     * Built once per catalog load off-main; actor tap is a map lookup
     * (plus a fuzzy scan over DISTINCT keys only when exact/token match
     * misses — never a 48k-title rescan). Persisted implicitly: cast
     * names live in the catalog cache, so the index rebuilds from cache
     * on launch without network.
     */
    class PeopleIndex(
        val byKey: Map<String, List<StreamItem>>,
        private val byTokenKey: Map<String, List<String>>,
    ) {
        val personCount: Int get() = byKey.size

        fun titlesFor(
            personName: String,
            hideAdult: Boolean,
            hiddenKeys: Set<String> = emptySet(),
        ): List<StreamItem> {
            val key = personKey(personName)
            if (key.isBlank()) return emptyList()
            val matchedKeys = LinkedHashSet<String>()
            if (key in byKey) matchedKeys.add(key)
            byTokenKey[personTokenKey(personName)]?.let { matchedKeys.addAll(it) }
            if (matchedKeys.isEmpty()) {
                // Fuzzy fallback over distinct people only, length-pruned.
                for (candidate in byKey.keys) {
                    if (kotlin.math.abs(candidate.length - key.length) > 4 &&
                        !candidate.contains(key) && !key.contains(candidate)
                    ) continue
                    if (personMatches(personName, candidate)) matchedKeys.add(candidate)
                }
            } else {
                // Merge spelling variants of the same person too.
                for (candidate in byKey.keys) {
                    if (candidate !in matchedKeys &&
                        kotlin.math.abs(candidate.length - key.length) <= 3 &&
                        personMatches(personName, candidate)
                    ) matchedKeys.add(candidate)
                }
            }
            val byItem = LinkedHashMap<String, StreamItem>()
            for (k in matchedKeys) {
                for (item in byKey[k].orEmpty()) {
                    if (!Visibility.isVisible(item, hideAdult, hiddenKeys)) continue
                    byItem["${item.type}_${item.id}"] = item
                }
            }
            return byItem.values.sortedWith(
                compareByDescending<StreamItem> { normalizeRating(it.rating) }
                    .thenByDescending { yearOf(it) ?: 0 }
                    .thenBy { nameSortKey(it.name) }
            )
        }
    }

    /** Build the people index from catalog cast/director names (capped 8/title). */
    fun buildPeopleIndex(catalog: Catalog): PeopleIndex {
        val byKey = HashMap<String, MutableList<StreamItem>>()
        fun add(item: StreamItem) {
            val cast = LinkedHashSet<String>()
            for (member in item.castMembers) cast.add(personKey(member.name))
            for (name in parseCastNames(item.cast)) cast.add(personKey(name))
            val directors = parseCastNames(item.director).map(::personKey)
            // Directors get their own slots: a long cast list must
            // never push the director out of the index.
            val people = cast.filter { it.isNotBlank() }.take(12) +
                directors.filter { it.isNotBlank() && it !in cast }.take(4)
            for (key in people) {
                byKey.getOrPut(key) { ArrayList() }.add(item)
            }
        }
        catalog.vod.forEach(::add)
        catalog.series.forEach(::add)
        val byTokenKey = HashMap<String, MutableList<String>>()
        for (key in byKey.keys) {
            val tokenKey = key.split(' ').sorted().joinToString(" ")
            byTokenKey.getOrPut(tokenKey) { ArrayList() }.add(key)
        }
        return PeopleIndex(byKey, byTokenKey)
    }

    /**
     * Pick the best wide backdrop from server candidates: skip blanks and
     * the poster itself, prefer large/original variants, else first.
     */
    fun chooseBackdrop(candidates: List<String>, posterUrl: String): String {
        val usable = candidates.map { it.trim() }
            .filter { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
            .distinct()
            .filter { it != posterUrl }
        if (usable.isEmpty()) return ""
        return usable.firstOrNull {
            it.contains("original", ignoreCase = true) ||
                it.contains("w1280", ignoreCase = true) ||
                it.contains("backdrop", ignoreCase = true)
        } ?: usable.first()
    }

    /** Merge cast lists, preferring entries that carry a photo/character. */
    fun mergeCastMembers(
        primary: List<CastMember>,
        fallback: List<CastMember>,
    ): List<CastMember> {
        val byKey = LinkedHashMap<String, CastMember>()
        for (member in primary + fallback) {
            val name = member.name.trim()
            if (name.isBlank()) continue
            val key = personKey(name)
            val existing = byKey[key]
            byKey[key] = if (existing == null) member.copy(name = name) else existing.copy(
                character = existing.character.ifBlank { member.character },
                photoUrl = existing.photoUrl.ifBlank { member.photoUrl },
            )
        }
        return byKey.values.toList()
    }

    /** Merge persisted cast-index entries; newest wins, capped to bound storage. */
    fun mergeCastIndex(
        old: List<CastIndexEntry>,
        newEntries: List<CastIndexEntry>,
        cap: Int = 6000,
    ): List<CastIndexEntry> {
        val byKey = LinkedHashMap<String, CastIndexEntry>()
        for (entry in old + newEntries) {
            val key = "${entry.profileId}|${entry.personKey}|${entry.itemType}_${entry.itemId}"
            val existing = byKey[key]
            if (existing == null || entry.updatedAt >= existing.updatedAt) {
                byKey[key] = entry.copy(
                    photoUrl = entry.photoUrl.ifBlank { existing?.photoUrl.orEmpty() },
                    // Never lose a recorded parental snapshot to a
                    // legacy entry that predates it.
                    categoryId = entry.categoryId
                        .ifBlank { existing?.categoryId.orEmpty() },
                    isAdult = entry.isAdult ?: existing?.isAdult,
                )
            }
        }
        return byKey.values.sortedByDescending { it.updatedAt }.take(cap)
    }

    /**
     * Titles on this server featuring [personName]: inverted people index
     * (instant, fuzzy for misspellings) plus persisted cast-index entries
     * from opened detail pages. No per-title server requests.
     */
    fun actorTitles(
        index: List<CastIndexEntry>,
        profileId: String,
        personName: String,
        catalogItems: List<StreamItem>,
        hideAdult: Boolean,
        peopleIndex: PeopleIndex? = null,
        hiddenKeys: Set<String> = emptySet(),
        shouldContinue: () -> Boolean = { true },
    ): List<StreamItem> {
        val key = personKey(personName)
        if (key.isBlank()) return emptyList()
        val byItemKey = LinkedHashMap<String, StreamItem>()
        val fromIndex = peopleIndex?.titlesFor(personName, hideAdult, hiddenKeys)
            ?: buildPeopleIndex(
                Catalog(
                    vod = catalogItems.filter { it.type == ContentType.VOD },
                    series = catalogItems.filter { it.type == ContentType.SERIES },
                )
            ).titlesFor(personName, hideAdult, hiddenKeys)
        for (item in fromIndex) byItemKey["${item.type}_${item.id}"] = item
        val catalogByKey = catalogItems.associateBy { "${it.type}_${it.id}" }
        var scanned = 0
        for (entry in index) {
            if (++scanned % 512 == 0 && !shouldContinue()) return emptyList()
            if (entry.profileId != profileId) continue
            if (!personMatches(personName, entry.personName)) continue
            val itemKey = "${entry.itemType}_${entry.itemId}"
            val catalogItem = catalogByKey[itemKey]
            // Catalog item gone: the entry's parental snapshot is
            // the only proof the title is safe to show (name-only
            // checking leaked adult-category titles). Catalog item
            // present: its live flags decide, as before.
            val visible = if (catalogItem != null) {
                Visibility.isVisible(catalogItem, hideAdult, hiddenKeys)
            } else {
                Visibility.isCastEntryVisible(entry, hideAdult, hiddenKeys)
            }
            if (!visible) continue
            if (itemKey !in byItemKey) {
                byItemKey[itemKey] = catalogItem ?: StreamItem(
                    id = entry.itemId,
                    name = entry.itemName,
                    icon = entry.itemIcon,
                    type = entry.itemType,
                    categoryId = entry.categoryId,
                    isAdult = entry.isAdult == true,
                )
            }
        }
        return byItemKey.values.sortedWith(
            compareByDescending<StreamItem> { normalizeRating(it.rating) }
                .thenByDescending { yearOf(it) ?: 0 }
                .thenBy { nameSortKey(it.name) }
        )
    }

    private fun genreList(text: String): List<String> = text.lowercase()
        .split(',', ';', '|', '/', '&')
        .map { it.trim() }
        .filter { it.length > 1 }
        .distinct()

    private val plotStopWords = setOf(
        "the", "and", "with", "from", "that", "this", "when", "into",
        "after", "before", "their", "they", "them", "then", "than",
        "will", "must", "about", "over", "under", "between", "through",
        "story", "film", "movie", "series", "season", "episode",
        "في", "من", "إلى", "على", "أن", "ما", "لا", "هو", "هي",
    )

    private fun plotKeywords(plot: String): Set<String> =
        personKey(plot.take(600)).split(' ')
            .filter { it.length > 3 && it !in plotStopWords }
            .toSet()

    private fun scriptOf(text: String): Int = when {
        text.any { it.code in 0x0600..0x06FF } -> 1 // Arabic
        text.any { it.isLetter() } -> 2 // Latin/other
        else -> 0
    }

    private val sequelTokens = setOf(
        "part", "chapter", "episode", "vol", "volume",
        "ii", "iii", "iv", "v", "vi", "vii", "viii", "ix", "x",
    )

    /** Title tokens with sequel numbering stripped ("Extraction 2" -> [extraction]). */
    private fun franchiseTokens(name: String): List<String> =
        titleKey(name).split(' ').filter {
            it.isNotBlank() && it !in sequelTokens &&
                it.toIntOrNull() == null
        }

    private fun sameFranchise(a: List<String>, b: List<String>): Boolean {
        if (a.isEmpty() || b.isEmpty()) return false
        val (short, long) = if (a.size <= b.size) a to b else b to a
        // Distinctive shared prefix: "extraction", "john wick",
        // "avengers" (Endgame). Single generic words don't count.
        if (short.size == 1 && short[0].length < 5) return false
        return long.take(short.size) == short
    }

    /**
     * "More Like This" (v1.2.10 weighted similarity): genre Jaccard
     * with primary-genre weight dominates, then same franchise,
     * shared cast/director, plot-keyword overlap, same
     * language/script, category, year and rating closeness. Known
     * genre mismatch is penalized heavily — no comedy for a horror
     * title. [boostTitleKeys] = TMDB same-genre popular titles
     * (titleKey form) matched against the catalog as a boost.
     */
    fun similar(
        item: StreamItem,
        pool: List<StreamItem>,
        limit: Int = 18,
        hideAdult: Boolean = false,
        boostTitleKeys: Set<String> = emptySet(),
        hiddenKeys: Set<String> = emptySet(),
    ): List<StreamItem> {
        val genres = genreList(item.genre)
        val genreSet = genres.toSet()
        val primaryGenre = genres.firstOrNull()
        val castKeys = (item.castMembers.map { it.name } + parseCastNames(item.cast))
            .map { personKey(it) }.filter { it.isNotBlank() }.toSet()
        val directorKeys = parseCastNames(item.director)
            .map { personKey(it) }.filter { it.isNotBlank() }.toSet()
        val keywords = plotKeywords(item.plot)
        val franchise = franchiseTokens(item.name)
        val script = scriptOf(item.name + item.plot)
        val itemRating = normalizeRating(item.rating)
        val itemYear = yearOf(item)
        val itemTitleKey = titleKey(item.name)
        fun sameMovie(a: StreamItem, bKey: String, bYear: Int?): Boolean =
            titleKey(a.name) == bKey &&
                (bYear == null || yearOf(a) == null || yearOf(a) == bYear)
        return pool.asSequence()
            .filter {
                it.type == item.type && it.id != item.id &&
                    // Same movie in another quality (FHD/4K...) is
                    // not "more like this".
                    !sameMovie(it, itemTitleKey, itemYear) &&
                    Visibility.isVisible(it, hideAdult, hiddenKeys)
            }
            .mapNotNull { candidate ->
                val candGenres = genreList(candidate.genre)
                val candGenreSet = candGenres.toSet()
                val shared = genreSet.intersect(candGenreSet)
                val isFranchise = sameFranchise(
                    franchise, franchiseTokens(candidate.name),
                )
                // Heavy genre-mismatch penalty: both known, none
                // shared -> out, unless same franchise.
                if (genreSet.isNotEmpty() && candGenreSet.isNotEmpty() &&
                    shared.isEmpty() && !isFranchise
                ) {
                    return@mapNotNull null
                }
                var score = 0.0
                if (isFranchise) score += 60.0
                if (genreSet.isNotEmpty() && candGenreSet.isNotEmpty()) {
                    val union = genreSet.union(candGenreSet).size
                    score += 30.0 * shared.size / union // Jaccard
                    if (candGenres.firstOrNull() == primaryGenre) score += 15.0
                    else if (primaryGenre != null && primaryGenre in candGenreSet) {
                        score += 8.0
                    }
                }
                if (boostTitleKeys.isNotEmpty() &&
                    titleKey(candidate.name) in boostTitleKeys
                ) {
                    score += 12.0
                }
                val candidateCast = (candidate.castMembers.map { it.name } +
                    parseCastNames(candidate.cast))
                    .map { personKey(it) }.toSet()
                score += candidateCast.intersect(castKeys).size * 6.0
                val candidateDirectors = parseCastNames(candidate.director)
                    .map { personKey(it) }.toSet()
                if (candidateDirectors.intersect(directorKeys).isNotEmpty()) {
                    score += 8.0
                }
                if (keywords.isNotEmpty() && candidate.plot.isNotBlank()) {
                    val candKeywords = plotKeywords(candidate.plot)
                    val overlap = keywords.intersect(candKeywords).size
                    if (overlap > 0) {
                        val union = keywords.union(candKeywords).size
                        score += 14.0 * overlap / union
                    }
                }
                val candScript = scriptOf(candidate.name + candidate.plot)
                if (script != 0 && candScript != 0) {
                    score += if (script == candScript) 4.0 else -6.0
                }
                if (candidate.categoryId.isNotBlank() &&
                    candidate.categoryId == item.categoryId
                ) {
                    score += 4.0
                }
                val candidateRating = normalizeRating(candidate.rating)
                if (itemRating > 0 && candidateRating > 0) {
                    score += maxOf(
                        0.0, 3.0 - kotlin.math.abs(itemRating - candidateRating),
                    )
                }
                val candidateYear = yearOf(candidate)
                if (itemYear != null && candidateYear != null) {
                    score += maxOf(
                        0.0, 4.0 - kotlin.math.abs(itemYear - candidateYear) * 0.4,
                    )
                }
                if (score <= 8.0) null else candidate to score
            }
            .sortedWith(
                compareByDescending<Pair<StreamItem, Double>> { it.second }
                    .thenByDescending { normalizeRating(it.first.rating) }
                    .thenBy { nameSortKey(it.first.name) }
            )
            .map { it.first }
            .toList()
            // One entry per movie: FHD/4K/HD copies collapse to the
            // best-ranked one.
            .let { ranked ->
                val kept = ArrayList<StreamItem>(limit)
                for (candidate in ranked) {
                    val key = titleKey(candidate.name)
                    val dupIndex = kept.indexOfFirst {
                        sameMovie(it, key, yearOf(candidate))
                    }
                    if (dupIndex >= 0) {
                        if (qualityRank(candidate.name) <
                            qualityRank(kept[dupIndex].name)
                        ) {
                            kept[dupIndex] = candidate
                        }
                    } else if (kept.size < limit) {
                        kept.add(candidate)
                    }
                }
                kept
            }
    }

    /**
     * Lightweight More Like This (v1.2.52). The v1.2.51 index
     * prebuilt feature sets for both catalogs on the same
     * single-thread dispatcher that served detail requests, so a
     * title opened while it built queued behind ~48k items of
     * parsing; common-genre buckets then scored/sorted thousands.
     * This is one allocation-light pass over already-loaded data:
     * category/genre/franchise/cast string checks only, a bounded
     * top-candidate list (no whole-pool sort), and titleKey dedupe
     * only for those finalists. No index, no prefetch, no network.
     */
    fun similarFast(
        item: StreamItem,
        pool: List<StreamItem>,
        limit: Int = 18,
        hideAdult: Boolean = false,
        hiddenKeys: Set<String> = emptySet(),
    ): List<StreamItem> {
        if (limit <= 0 || pool.isEmpty()) return emptyList()
        val genres = genreList(item.genre)
        val primaryGenre = genres.firstOrNull().orEmpty()
        val franchise = franchiseTokens(item.name).firstOrNull()
            ?.takeIf { it.length >= 5 }.orEmpty()
        val castNames = (item.castMembers.map { it.name } +
            parseCastNames(item.cast) + parseCastNames(item.director))
            .filter { it.length >= 4 }.take(8)
        val itemYear = item.releaseDate.take(4).toIntOrNull()
        val itemRating = normalizeRating(item.rating)
        val keep = maxOf(limit * 4, 48)
        val top = ArrayList<Pair<StreamItem, Double>>(keep + 1)
        var floor = Double.NEGATIVE_INFINITY

        for (candidate in pool) {
            if (candidate.type != item.type || candidate.id == item.id) continue
            if (!Visibility.isVisible(candidate, hideAdult, hiddenKeys)) continue
            var score = 0.0
            if (item.categoryId.isNotBlank() &&
                candidate.categoryId == item.categoryId
            ) score += 40.0
            var genreMatched = false
            if (candidate.genre.isNotBlank() && genres.isNotEmpty()) {
                if (primaryGenre.isNotEmpty() &&
                    candidate.genre.contains(primaryGenre, ignoreCase = true)
                ) { score += 30.0; genreMatched = true }
                for (genre in genres.drop(1)) {
                    if (candidate.genre.contains(genre, ignoreCase = true)) {
                        score += 10.0; genreMatched = true
                    }
                }
            }
            val franchiseMatched = franchise.isNotEmpty() &&
                candidate.name.contains(franchise, ignoreCase = true)
            if (franchiseMatched) score += 50.0
            // Known genre mismatch is out even in the same
            // category (no comedy for an action title).
            if (genres.isNotEmpty() && candidate.genre.isNotBlank() &&
                !genreMatched && !franchiseMatched
            ) continue
            if (castNames.isNotEmpty() &&
                (candidate.cast.isNotBlank() || candidate.director.isNotBlank())
            ) {
                for (name in castNames) {
                    if (candidate.cast.contains(name, ignoreCase = true) ||
                        candidate.director.contains(name, ignoreCase = true)
                    ) score += 8.0
                }
            }
            // Bare catalog entries often have no genre/cast: same
            // category (above) is the signal; rating/recency only
            // break ties, they never qualify a title on their own.
            if (score <= 0.0) continue
            val rating = normalizeRating(candidate.rating)
            if (itemRating > 0 && rating > 0) {
                score += maxOf(0.0, 3.0 - kotlin.math.abs(itemRating - rating))
            }
            val year = candidate.releaseDate.take(4).toIntOrNull()
            if (itemYear != null && year != null) {
                score += maxOf(0.0, 4.0 - kotlin.math.abs(itemYear - year) * 0.4)
            }
            if (top.size >= keep && score <= floor) continue
            top += candidate to score
            // Batch-trim only: sorting on every insert past the
            // cap would make a 10k same-category pool expensive.
            if (top.size >= keep * 2) {
                top.sortByDescending { it.second }
                top.subList(keep, top.size).clear()
                floor = top.last().second
            }
        }
        if (top.isEmpty()) return emptyList()
        top.sortWith(
            compareByDescending<Pair<StreamItem, Double>> { it.second }
                .thenByDescending { normalizeRating(it.first.rating) }
                .thenByDescending { it.first.added }
        )
        // Dedupe finalists only: same movie in FHD/4K/HD collapses,
        // keeping FHD, never 4K when a better copy exists.
        val itemKey = titleKey(item.name)
        val finalists = top.map { it.first }
            .filter { titleKey(it.name) != itemKey }
        return dedupeByTitle(finalists).take(limit)
    }

    /**
     * Smart recommendations from watch history: builds a taste
     * profile (genres weighted most, then cast/director, category
     * and movie-vs-series preference; recent watches count more)
     * and ranks unwatched movies/series against it. Titles already
     * in [excludeKeys] (history/watched) never come back.
     */
    fun recommendations(
        history: List<StreamItem>,
        pool: List<StreamItem>,
        excludeKeys: Set<String> = emptySet(),
        limit: Int = 18,
        hideAdult: Boolean = false,
        hiddenKeys: Set<String> = emptySet(),
    ): List<StreamItem> {
        val watched = history.filter { it.type != ContentType.LIVE }
            .distinctBy { "${it.type}_${it.id}" }.take(30)
        if (watched.isEmpty()) return emptyList()
        val genreWeight = mutableMapOf<String, Double>()
        val castWeight = mutableMapOf<String, Double>()
        val directorWeight = mutableMapOf<String, Double>()
        val categoryWeight = mutableMapOf<String, Double>()
        var vodWeight = 0.0
        var seriesWeight = 0.0
        watched.forEachIndexed { index, item ->
            val w = 1.0 / (1.0 + index * 0.15) // recent counts more
            genreList(item.genre).forEachIndexed { gi, genre ->
                val gw = if (gi == 0) w * 2.0 else w
                genreWeight[genre] = (genreWeight[genre] ?: 0.0) + gw
            }
            (item.castMembers.map { it.name } + parseCastNames(item.cast))
                .map { personKey(it) }.filter { it.isNotBlank() }
                .forEach { castWeight[it] = (castWeight[it] ?: 0.0) + w }
            parseCastNames(item.director).map { personKey(it) }
                .filter { it.isNotBlank() }
                .forEach { directorWeight[it] = (directorWeight[it] ?: 0.0) + w }
            if (item.categoryId.isNotBlank()) {
                categoryWeight[item.categoryId] =
                    (categoryWeight[item.categoryId] ?: 0.0) + w
            }
            if (item.type == ContentType.VOD) vodWeight += w else seriesWeight += w
        }
        val historyKeys = watched.map { "${it.type}_${it.id}" }.toSet()
        return pool.asSequence()
            .filter {
                it.type != ContentType.LIVE &&
                    "${it.type}_${it.id}" !in historyKeys &&
                    "${it.type}_${it.id}" !in excludeKeys &&
                    Visibility.isVisible(it, hideAdult, hiddenKeys)
            }
            .mapNotNull { candidate ->
                var score = 0.0
                genreList(candidate.genre).forEachIndexed { gi, genre ->
                    val gw = genreWeight[genre] ?: 0.0
                    score += if (gi == 0) gw * 6.0 else gw * 3.0
                }
                if (score <= 0.0 && genreWeight.isNotEmpty()) {
                    return@mapNotNull null // no genre taste match
                }
                val candidateCast = (candidate.castMembers.map { it.name } +
                    parseCastNames(candidate.cast))
                    .map { personKey(it) }.toSet()
                score += candidateCast.sumOf { (castWeight[it] ?: 0.0) * 2.0 }
                score += parseCastNames(candidate.director)
                    .map { personKey(it) }.toSet()
                    .sumOf { (directorWeight[it] ?: 0.0) * 3.0 }
                score += (categoryWeight[candidate.categoryId] ?: 0.0) * 1.5
                score += if (candidate.type == ContentType.VOD) {
                    vodWeight * 0.5
                } else {
                    seriesWeight * 0.5
                }
                val rating = normalizeRating(candidate.rating)
                if (rating > 0) score += rating * 0.4
                if (score <= 0.0) null else candidate to score
            }
            .sortedWith(
                compareByDescending<Pair<StreamItem, Double>> { it.second }
                    .thenByDescending { normalizeRating(it.first.rating) }
                    .thenBy { nameSortKey(it.first.name) }
            )
            .map { it.first }
            .toList()
            // FHD/4K/HD copies of one title must not fill the row.
            .let { dedupeByTitle(it).take(limit) }
    }

    /** Deterministic shuffle pick (seeded so it is unit-testable). */
    fun shufflePick(
        catalog: Catalog,
        hideAdult: Boolean,
        seed: Long,
        type: ContentType? = null,
        hiddenKeys: Set<String> = emptySet(),
    ): StreamItem? {
        val pool = when (type) {
            ContentType.LIVE -> catalog.live
            ContentType.VOD -> catalog.vod
            ContentType.SERIES -> catalog.series
            // Surprise Me: movies/series only, never live channels.
            null -> catalog.vod + catalog.series
        }.filter { Visibility.isVisible(it, hideAdult, hiddenKeys) }
        if (pool.isEmpty()) return null
        return pool[kotlin.random.Random(seed).nextInt(pool.size)]
    }

    /** Reminder fires 5 minutes before start; null if that moment already passed. */
    fun reminderTriggerMs(startEpochSec: Long, nowMs: Long): Long? {
        val trigger = startEpochSec * 1000L - 5 * 60_000L
        return if (trigger > nowMs) trigger else null
    }

    fun shouldFailover(primaryFailed: Boolean, backupServer: String, alreadyTriedBackup: Boolean): Boolean =
        primaryFailed && backupServer.isNotBlank() && !alreadyTriedBackup

    /**
     * Keys shown by My List "All": every hearted title plus every
     * title in any group, de-duplicated (hearted first). Group-only
     * titles must appear in All too — showing only hearted titles
     * made All look empty while a group showed its items.
     */
    fun myListAllKeys(heartedKeys: List<String>, groups: List<FavGroup>): List<String> =
        (heartedKeys + groups.flatMap { it.itemKeys }).distinct()

    fun toggleGroupItem(groups: List<FavGroup>, groupId: String, itemKey: String): List<FavGroup> =
        groups.map { group ->
            if (group.id != groupId) group
            // distinct(): legacy groups could hold a key twice, which
            // showed the same card twice and broke LazyGrid keys.
            else if (itemKey in group.itemKeys) {
                group.copy(itemKeys = group.itemKeys.filterNot { it == itemKey })
            } else {
                group.copy(itemKeys = (group.itemKeys + itemKey).distinct())
            }
        }

    /** True when another group of this profile already uses [name]. */
    fun groupNameTaken(
        groups: List<FavGroup>,
        profileId: String,
        name: String,
        exceptId: String? = null,
    ): Boolean {
        val wanted = name.trim().lowercase()
        if (wanted.isBlank()) return true
        return groups.any {
            it.profileId == profileId && it.id != exceptId &&
                it.name.trim().lowercase() == wanted
        }
    }

    /**
     * Browse category selection that is still selectable: a category
     * that was hidden, adult-locked or removed by a catalog refresh
     * must fall back to "All categories" instead of trapping the
     * section on an empty list labelled "All categories".
     */
    fun validCategorySelection(
        selectedCategory: String?,
        availableCategoryIds: Collection<String>,
    ): String? =
        selectedCategory?.takeIf { it in availableCategoryIds }

    fun updatedSearchHistory(old: List<String>, query: String, limit: Int = 12): List<String> {
        val q = query.trim()
        if (q.isBlank()) return old
        return (listOf(q) + old.filterNot { it.equals(q, ignoreCase = true) }).take(limit)
    }

    /** Bytes/sec between two download progress samples; 0 when not measurable. */
    fun downloadSpeedBps(prevBytes: Long, prevTimeMs: Long, bytes: Long, timeMs: Long): Long {
        val dt = timeMs - prevTimeMs
        val db = bytes - prevBytes
        if (dt <= 0 || db < 0) return 0L
        return db * 1000L / dt
    }

    /** Interval for an auto-refresh option; null = never / every launch handled separately. */
    fun autoRefreshIntervalMs(option: String): Long? = when (option) {
        "Every 12 hours" -> 12L * 60 * 60 * 1000
        "Daily" -> 24L * 60 * 60 * 1000
        "Every 3 days" -> 3L * 24 * 60 * 60 * 1000
        "Weekly" -> 7L * 24 * 60 * 60 * 1000
        else -> null // "Manual only"
    }

    fun nextAutoRefreshAt(option: String, cacheFetchedAtMs: Long): Long? {
        val interval = autoRefreshIntervalMs(option) ?: return null
        if (cacheFetchedAtMs <= 0) return null
        return cacheFetchedAtMs + interval
    }

    /**
     * Refresh policy: manual refresh and profile edits always fetch; no cache
     * always fetches; otherwise auto-refresh only when the chosen interval
     * has elapsed ("Manual only" never auto-refreshes).
     */
    fun shouldFetchCatalog(
        hasCache: Boolean,
        manualRefresh: Boolean,
        profileEdited: Boolean,
        autoRefreshOption: String = "Daily",
        cacheFetchedAtMs: Long = 0L,
        nowMs: Long = System.currentTimeMillis(),
    ): Boolean {
        if (manualRefresh || profileEdited || !hasCache) return true
        if (autoRefreshOption == "Manual only") return false
        val next = nextAutoRefreshAt(autoRefreshOption, cacheFetchedAtMs)
        return next == null || nowMs >= next
    }

    enum class RefreshAction {
        NONE, LOADING_SCREEN, PROMPT, DEFER_UNTIL_PLAYER_EXIT,
        DEFER_UNTIL_LATER,
    }

    /**
     * What to do when a refresh is (or isn't) due (v1.2.188):
     * manual / due at launch -> loading screen; due while
     * browsing -> prompt Refresh now / Later (never an auto
     * loading bar mid-session); due while watching -> defer
     * until player exit, then prompt while browsing; Later
     * defers the prompt until its cooldown passes.
     */
    fun refreshAction(
        due: Boolean,
        watching: Boolean,
        manual: Boolean,
        atLaunch: Boolean,
        promptDeferred: Boolean = false,
    ): RefreshAction = when {
        manual -> RefreshAction.LOADING_SCREEN
        !due -> RefreshAction.NONE
        atLaunch -> RefreshAction.LOADING_SCREEN
        watching -> RefreshAction.DEFER_UNTIL_PLAYER_EXIT
        promptDeferred -> RefreshAction.DEFER_UNTIL_LATER
        else -> RefreshAction.PROMPT
    }

    // ---- External filmography title matching (pure, unit-tested) ----

    private val qualityTokens = setOf(
        "4k", "uhd", "hd", "fhd", "sd", "hevc", "x265", "x264", "h265", "h264",
        // Bare resolution tags too: "Heat 720" and "Heat 2160p" are
        // copies of one title and must share a titleKey to dedupe.
        "1080p", "720p", "2160p", "480p", "1080", "720", "2160", "480",
        "bluray", "blu", "ray", "webdl", "web",
        "webrip", "hdtv", "dvdrip", "remux", "proper", "repack", "cam", "ts",
        "extended", "unrated", "dubbed", "subbed", "multi", "arabic", "english",
        "hindi", "tamil", "telugu", "korean", "french", "german", "spanish",
        "italian", "turkish", "quality", "poster", "final",
    )
    private val articleTokens = setOf("the", "a", "an")
    private val langPrefixTokens = setOf(
        "en", "ar", "eng", "ara", "us", "uk", "fr", "de", "es", "it", "tr",
        "hi", "ko", "ja", "dub", "sub",
    )

    /**
     * Normalized title key for matching an external filmography title
     * against messy Xtream catalog names: strips quality tags (4K/HD/
     * HEVC...), trailing/bracketed years, language prefixes, punctuation
     * and articles. "Ghosted 4K 2023" -> "ghosted",
     * "Marvel's The Avengers" -> "marvels avengers",
     * "Captain America: The First Avenger" -> "captain america first avenger".
     */
    // Precompiled once: titleKey runs over ~48k catalog names when the
    // title/search indexes build, and compiling Regexes per call was a
    // major part of the v1.2.4 Home skeleton hang.
    private val possessiveRegex = Regex("""(?i)'s\b""")
    // Marks included so a harakat-spelled token stays one token
    // for the dictionary lookup in foldArabicTitle.
    private val titleTokenRegex = Regex("""[\p{L}\p{N}\p{M}]+""")
    private val bracketRegex = Regex("""[\[\(][^\]\)]*[\]\)]""")
    // Same thrash fix as searchTokenCache: 65,536 insertion-order
    // entries cover a whole ~48-60k catalog scan (title index,
    // dedupe, knownRating keys), where the old 15k access-order
    // LRU missed on nearly every title of every rescan and mutated
    // its list under the lock on every hit.
    private val titleKeyCache =
        java.util.concurrent.ConcurrentHashMap<String, String>(4096)

    private fun isYearToken(token: String): Boolean =
        token.length == 4 &&
            (token.startsWith("19") || token.startsWith("20")) &&
            token.all { it.isDigit() }

    /**
     * Arabic fold for title/search keys only (person display keys
     * keep ة/ى). Token-wise so a name-dictionary hit survives the
     * fold from either spelling: سارة and ساره both key as "sara",
     * منى/مني as "mona" — otherwise folding ة->ه would break
     * Arabic-query -> Latin-cast matching. Non-dictionary tokens
     * fold plainly (مدرسة/مدرسه, على/علي share one key).
     */
    private fun foldArabicTitle(text: String): String {
        if (text.none { it.code in 0x600..0x6FF || it.code in 0x8A0..0x8FF }) {
            return text
        }
        return titleTokenRegex.replace(text) { m ->
            val bare = m.value.filterNot { isArabicMark(it) }
            val folded = foldArabicChars(bare)
            val candidates = linkedSetOf(bare, folded)
            if (folded.endsWith('ه')) {
                candidates += folded.dropLast(1) + 'ة'
            }
            if (folded.endsWith('ي')) {
                candidates += folded.dropLast(1) + 'ى'
            }
            if (folded.startsWith('ا')) {
                for (hamza in listOf('أ', 'إ', 'آ')) {
                    candidates += hamza + folded.drop(1)
                }
            }
            candidates.firstNotNullOfOrNull { CatalogQueryPeople.arabicNameLatin[it] }
                ?: folded
        }
    }

    fun titleKey(raw: String): String {
        // Over-long inputs are computed but never cached, so a
        // stray long string cannot be retained or evict titles.
        val cacheable = raw.length <= 200
        if (cacheable) titleKeyCache[raw]?.let { return it }
        // ASCII fast path (v1.2.386): Home derivation keys
        // ~49k titles on first paint; the general path runs
        // two regex replaces plus personKey through a
        // 1024-entry synchronized cache that thrashes on a
        // full catalog scan (home_derived 2.6s diagnostics).
        // Pure-ASCII input with no bracket, apostrophe or
        // ampersand is untouched by foldArabicTitle,
        // possessiveRegex, bracketRegex and the & expansion,
        // and personKey's ASCII loop is replicated exactly
        // (including its abd-token folding) with no regex,
        // no synchronized cache and one token pass.
        val key = titleKeyAsciiFast(raw) ?: titleKeyGeneral(raw)
        if (cacheable) {
            if (titleKeyCache.size > 65_536) titleKeyCache.clear()
            titleKeyCache[raw] = key
        }
        return key
    }

    private fun titleKeyAsciiFast(raw: String): String? {
        for (ch in raw) {
            if (ch.code >= 128 || ch == '[' || ch == '(' ||
                ch == '\'' || ch == '&'
            ) {
                return null
            }
        }
        // personKey ASCII equivalent: lowercase alnum tokens.
        val person = StringBuilder(raw.length)
        var lastWasSpace = true
        for (ch in raw) {
            val c = if (ch in 'A'..'Z') ch + 32 else ch
            if (c in 'a'..'z' || c in '0'..'9') {
                person.append(c)
                lastWasSpace = false
            } else if (!lastWasSpace) {
                person.append(' ')
                lastWasSpace = true
            }
        }
        // normalizePersonTokens, exactly as personKey applies.
        val folded = person.toString().trim()
            .replace(" abd aziz", " abdel aziz")
            .replace(" abd allah", " abdullah")
            .replace(" abdelaziz", " abdel aziz")
        if (folded.isEmpty()) return ""
        val tokens = folded.split(' ').toMutableList()
        while (tokens.size > 1 && tokens.first() in langPrefixTokens) {
            tokens.removeAt(0)
        }
        val out = StringBuilder(folded.length)
        for ((index, token) in tokens.withIndex()) {
            if (index > 0 && isYearToken(token)) continue
            if (token in qualityTokens || token in articleTokens) {
                continue
            }
            if (out.isNotEmpty()) out.append(' ')
            out.append(token)
        }
        // Blank result falls back to personKey(raw) in the
        // general path, which is exactly [folded] here.
        return if (out.isEmpty()) folded else out.toString()
    }

    private fun titleKeyGeneral(raw: String): String {
        var text = foldArabicTitle(raw.trim()).replace(possessiveRegex, "")
        // Drop bracketed segments that are only year/quality, e.g. [4K] (2023).
        text = text.replace(bracketRegex) { m ->
            val inner = personKey(foldArabicTitle(m.value))
            val innerTokens = inner.split(' ').filter { it.isNotBlank() }
            if (innerTokens.all { it in qualityTokens || isYearToken(it) }) {
                " "
            } else {
                " ${m.value} "
            }
        }
        val tokens = personKey(text.replace("&", " and "))
            .split(' ').filter { it.isNotBlank() }.toMutableList()
        // Language prefix like "EN - Title" / "AR Title".
        while (tokens.size > 1 && tokens.first() in langPrefixTokens) {
            tokens.removeAt(0)
        }
        // Year tokens anywhere except a leading title year ("2001: A
        // Space Odyssey", "1917"): "The Avengers 2012 4K" -> "avengers".
        val kept = tokens.filterIndexed { index, token ->
            !(index > 0 && isYearToken(token))
        }
        tokens.clear(); tokens.addAll(kept)
        return tokens
            .filter { it !in qualityTokens && it !in articleTokens }
            .joinToString(" ")
            .ifBlank { personKey(foldArabicTitle(raw)) }
    }

    /**
     * Catalog title index for instant filmography matching: exact
     * normalized key -> items, plus token -> keys for fuzzy candidates.
     * Built once per catalog load off-main (movies+series only).
     */
    class TitleIndex(
        private val byKey: Map<String, List<StreamItem>>,
        private val byToken: Map<String, List<String>>,
    ) {
        val titleCount: Int get() = byKey.size

        /** Best catalog item for one filmography credit, or null. */
        fun match(
            entry: FilmographyEntry,
            hideAdult: Boolean,
            hiddenKeys: Set<String> = emptySet(),
        ): StreamItem? {
            val key = titleKey(entry.title)
            if (key.isBlank()) return null
            val exact = byKey[key].orEmpty()
                .filter { Visibility.isVisible(it, hideAdult, hiddenKeys) }
            pickByYear(exact, entry.year)?.let { return it }
            // Fuzzy: candidates sharing at least one token.
            val keyTokens = key.split(' ').toSet()
            val candidateKeys = LinkedHashSet<String>()
            for (token in keyTokens) {
                if (token.length < 3) continue
                byToken[token]?.let { candidateKeys.addAll(it) }
            }
            var best: StreamItem? = null
            var bestScore = 0.0
            for (candidateKey in candidateKeys) {
                if (candidateKey == key) continue
                val score = titleMatchScore(key, candidateKey) ?: continue
                for (item in byKey[candidateKey].orEmpty()) {
                    if (!Visibility.isVisible(item, hideAdult, hiddenKeys)) continue
                    if (!yearCompatible(yearOf(item), entry.year)) continue
                    val total = score + normalizeRating(item.rating) * 0.01
                    if (total > bestScore) {
                        bestScore = total
                        best = item
                    }
                }
            }
            return best
        }

        private fun yearCompatible(itemYear: Int?, entryYear: Int?): Boolean =
            itemYear == null || entryYear == null ||
                kotlin.math.abs(itemYear - entryYear) <= 1

        private fun pickByYear(items: List<StreamItem>, entryYear: Int?): StreamItem? {
            if (items.isEmpty()) return null
            val compatible = items.filter { yearCompatible(yearOf(it), entryYear) }
            val pool = compatible.ifEmpty { return null }
            return pool.sortedWith(
                compareBy<StreamItem> {
                    if (entryYear == null) 0
                    else kotlin.math.abs((yearOf(it) ?: entryYear) - entryYear)
                }.thenBy { qualityRank(it.name) }
                    .thenByDescending { normalizeRating(it.rating) }
                    .thenBy { nameSortKey(it.name) }
            ).first()
        }
    }

    /**
     * Score a fuzzy title pair, null when not a plausible same title.
     * Handles token-subset variants ("avengers" vs "marvels avengers",
     * extra studio/edition words) and small misspellings.
     */
    fun titleMatchScore(queryKey: String, candidateKey: String): Double? {
        if (queryKey == candidateKey) return 100.0
        val q = queryKey.split(' ').filter { it.isNotBlank() }
        val c = candidateKey.split(' ').filter { it.isNotBlank() }
        if (q.isEmpty() || c.isEmpty()) return null
        val qSet = q.toSet(); val cSet = c.toSet()
        val shared = qSet.intersect(cSet).size
        // One title fully inside the other with only a couple of extra
        // words (studio prefix, "part", edition words...).
        if (shared == minOf(qSet.size, cSet.size) &&
            kotlin.math.abs(qSet.size - cSet.size) <= 2 &&
            minOf(qSet.size, cSet.size) >= 1
        ) {
            // Single-word titles need the extra words to be studio-ish,
            // otherwise "Ghosted" would match "Ghosted Love Story".
            val extra = (qSet union cSet) - (qSet intersect cSet)
            val studioWords = setOf(
                "marvel", "marvels", "disney", "pixar", "dc", "warner",
                "part", "movie", "film", "series", "season",
            )
            if (minOf(qSet.size, cSet.size) >= 2 || extra.all { it in studioWords }) {
                return 80.0 - extra.size * 5.0
            }
        }
        val jaccard = shared.toDouble() / (qSet union cSet).size
        if (jaccard >= 0.6) return 60.0 + jaccard * 20.0
        val maxDist = if (minOf(queryKey.length, candidateKey.length) < 10) 1 else 2
        if (editDistance(queryKey, candidateKey, maxDist) <= maxDist) return 55.0
        return null
    }

    fun buildTitleIndex(catalog: Catalog): TitleIndex {
        val byKey = HashMap<String, MutableList<StreamItem>>()
        fun add(item: StreamItem) {
            val key = titleKey(item.name)
            if (key.isNotBlank()) byKey.getOrPut(key) { ArrayList() }.add(item)
        }
        catalog.vod.forEach(::add)
        catalog.series.forEach(::add)
        val byToken = HashMap<String, MutableList<String>>()
        for (key in byKey.keys) {
            for (token in key.split(' ').toSet()) {
                if (token.length >= 3) byToken.getOrPut(token) { ArrayList() }.add(key)
            }
        }
        return TitleIndex(byKey, byToken)
    }

    /** Match a whole external filmography against the catalog, deduped. */
    fun matchFilmography(
        entries: List<FilmographyEntry>,
        titleIndex: TitleIndex,
        hideAdult: Boolean,
        hiddenKeys: Set<String> = emptySet(),
    ): List<StreamItem> {
        val matched = ArrayList<StreamItem>()
        for (entry in entries) {
            titleIndex.match(entry, hideAdult, hiddenKeys)?.let(matched::add)
        }
        // Two credits can land on FHD + 4K copies of one title.
        return sortActorTitles(dedupeByTitle(matched))
    }

    /** Actor-page order: newest first, then rating, then name. */
    fun sortActorTitles(items: List<StreamItem>): List<StreamItem> =
        items.sortedWith(
            compareByDescending<StreamItem> { yearOf(it) ?: 0 }
                .thenByDescending { normalizeRating(it.rating) }
                .thenBy { nameSortKey(it.name) }
        )

    /** Merge local-index titles with external filmography matches. */
    fun mergeActorTitles(
        local: List<StreamItem>,
        external: List<StreamItem>,
    ): List<StreamItem> {
        val byItem = LinkedHashMap<String, StreamItem>()
        for (item in local + external) byItem["${item.type}_${item.id}"] = item
        return dedupeActorTitles(byItem.values.toList())
    }

    /**
     * One entry per title: FHD/4K/HD copies collapse, keeping FHD
     * (never 4K when an FHD/HD copy exists), then sorted for display.
     */
    fun dedupeActorTitles(items: List<StreamItem>): List<StreamItem> =
        sortActorTitles(dedupeByTitle(items))

    // ---- Recently/Continue removal (pure, unit-tested) ----

    fun removeHistoryEntry(
        history: List<HistoryItem>,
        target: HistoryItem,
    ): List<HistoryItem> = history.filterNot {
        it.profileId == target.profileId && it.type == target.type &&
            it.itemId == target.itemId && it.watchedAt == target.watchedAt
    }

    /**
     * One Continue Watching card per series: watching S1E1 then
     * S1E2 used to leave two identical Breaking Bad posters,
     * because identity is per-episode. Keep only the most
     * recently updated episode per series (tie: first, the list
     * is newest-first). Non-series and blank-id rows are never
     * collapsed. Pure/display-safe: stored history is untouched,
     * so SeriesPlay resume and watched marks keep working.
     */
    fun dedupeContinueLatest(
        rows: List<ContinueItem>,
    ): List<ContinueItem> {
        val winners = HashMap<String, ContinueItem>()
        for (row in rows) {
            if (row.type != ContentType.SERIES ||
                row.itemId.isBlank()
            ) continue
            val identity = "${row.profileId}|${row.type}|${row.itemId}"
            val current = winners[identity]
            if (current == null || row.updatedAt > current.updatedAt) {
                winners[identity] = row
            }
        }
        if (winners.isEmpty()) return rows
        return rows.filter { row ->
            if (row.type != ContentType.SERIES ||
                row.itemId.isBlank()
            ) {
                true
            } else {
                winners["${row.profileId}|${row.type}|${row.itemId}"] === row
            }
        }
    }

    /**
     * One Recently Watched card per title (latest episode wins),
     * display-only: stored per-episode history rows stay intact
     * for resume/watched tracking.
     */
    fun dedupeHistoryLatest(
        rows: List<HistoryItem>,
    ): List<HistoryItem> {
        val winners = HashMap<String, HistoryItem>()
        for (row in rows) {
            if (row.itemId.isBlank()) continue
            val identity = "${row.profileId}|${row.type}|${row.itemId}"
            val current = winners[identity]
            if (current == null || row.watchedAt > current.watchedAt) {
                winners[identity] = row
            }
        }
        if (winners.isEmpty()) return rows
        return rows.filter { row ->
            row.itemId.isBlank() ||
                winners["${row.profileId}|${row.type}|${row.itemId}"] === row
        }
    }

    fun removeContinueEntry(
        continueWatching: List<ContinueItem>,
        target: ContinueItem,
    ): List<ContinueItem> = continueWatching.filterNot {
        // Removing the visible series card removes its hidden
        // older-episode siblings too, so an older episode can
        // never resurrect in its place.
        it.profileId == target.profileId &&
            (it.key == target.key ||
                (target.type == ContentType.SERIES &&
                    target.itemId.isNotBlank() &&
                    it.type == target.type &&
                    it.itemId == target.itemId))
    }

    fun clearHistoryForProfile(
        history: List<HistoryItem>,
        profileId: String,
    ): List<HistoryItem> = history.filterNot { it.profileId == profileId }

    fun clearContinueForProfile(
        continueWatching: List<ContinueItem>,
        profileId: String,
    ): List<ContinueItem> =
        continueWatching.filterNot { it.profileId == profileId }

    /**
     * Back navigation: any top-level section goes Home first; Home
     * itself returns null (exit app). Detail/player keep their stack.
     */
    fun backDestination(currentSection: String): String? =
        if (currentSection == "HOME") null else "HOME"

    /** Reserved poster aspect (w/h), clamped so masonry stays balanced. */
    fun posterAspect(width: Int, height: Int): Float =
        if (width <= 0 || height <= 0) 2f / 3f
        else (width.toFloat() / height.toFloat()).coerceIn(0.5f, 1.8f)

    // ---- PiP policy (pure, unit-tested) ----

    /** Auto-PiP only while the player is open, actually playing, and enabled. */
    fun shouldAutoPip(
        playerActive: Boolean,
        isPlaying: Boolean,
        autoPipEnabled: Boolean,
        alreadyInPip: Boolean,
    ): Boolean = playerActive && isPlaying && autoPipEnabled && !alreadyInPip

    /** Manual PiP button works whenever the player screen is open. */
    fun shouldManualPip(playerActive: Boolean): Boolean = playerActive

    // ---- Player bar math (pure, unit-tested) ----

    fun seekFraction(positionMs: Long, durationMs: Long): Float =
        if (durationMs <= 0) 0f
        else (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)

    // ---- Player layout math (dp, unit-tested at 2780x1264 + portrait) ----
    /** Bottom glass strip height: paddings + seek + times + icon row. */
    fun playerBottomStripDp(landscape: Boolean): Int =
        if (landscape) 6 + 4 + 38 + 20 + 40 + 4 + 6 else 12 + 10 + 52 + 20 + 48 + 10 + 12
    fun playerCenterOffsetDp(landscape: Boolean): Int = if (landscape) -36 else 0

    /**
     * Aspect-ratio tap cycle (v1.2.156): Fit -> Fill -> Zoom -> Fit.
     * Values are Media3 AspectRatioFrameLayout resize modes
     * (FIT=0, FILL=3, ZOOM=4); any unknown/legacy mode (fixed
     * width/height) cycles back to Fit. No list/sheet any more:
     * one tap changes it and a stylish toast says what it became.
     */
    fun nextAspectMode(current: Int): Int = when (current) {
        0 -> 3
        3 -> 4
        else -> 0
    }

    /**
     * Measured video bounds for an aspect mode inside a container.
     * Fit (0) keeps the whole picture inside (bars if needed),
     * Fill (3) stretches to exactly the container, Zoom (4) keeps
     * the video aspect and covers the container (edges cropped).
     * Pure mirror of AspectRatioFrameLayout geometry, unit-tested
     * so the three modes can never silently collapse to one size.
     */
    fun aspectVideoBounds(
        mode: Int,
        containerWidth: Int,
        containerHeight: Int,
        videoWidth: Int,
        videoHeight: Int,
    ): Pair<Int, Int> {
        val valid = listOf(
            containerWidth, containerHeight, videoWidth, videoHeight,
        ).min() > 0
        val widthScale = containerWidth.toFloat() /
            videoWidth.coerceAtLeast(1)
        val heightScale = containerHeight.toFloat() /
            videoHeight.coerceAtLeast(1)
        val scale = if (mode == 4) {
            maxOf(widthScale, heightScale)
        } else {
            minOf(widthScale, heightScale)
        }
        return when {
            !valid -> containerWidth.coerceAtLeast(0) to
                containerHeight.coerceAtLeast(0)
            mode == 3 -> containerWidth to containerHeight
            else -> (videoWidth * scale).toInt().coerceAtLeast(1) to
                (videoHeight * scale).toInt().coerceAtLeast(1)
        }
    }

    /** (label, description) for an aspect resize mode toast. */
    fun aspectModeLabel(mode: Int): Pair<String, String> = when (mode) {
        3 -> "Fill" to "Stretch to fill the screen"
        4 -> "Zoom" to "Crop edges, no bars"
        else -> "Fit" to "Whole picture, bars if needed"
    }
    fun playerPlayButtonDp(landscape: Boolean): Int = if (landscape) 72 else 90
    fun playerSkipIntroBottomDp(landscape: Boolean): Int =
        playerBottomStripDp(landscape) - if (landscape) 14 else 16
    /** True when center controls and Skip Intro clear the bottom strip. */
    fun playerLayoutClear(screenHeightDp: Int, landscape: Boolean): Boolean {
        val stripTop = screenHeightDp - playerBottomStripDp(landscape)
        val centerBottom = screenHeightDp / 2 + playerCenterOffsetDp(landscape) +
            playerPlayButtonDp(landscape) / 2
        val skipBottomEdge = screenHeightDp - playerSkipIntroBottomDp(landscape)
        val skipTop = skipBottomEdge - 40
        return centerBottom < stripTop && skipTop > centerBottom &&
            skipBottomEdge <= stripTop + 16
    }

    fun liveProgramFraction(nowSec: Long, startSec: Long, endSec: Long): Float =
        if (endSec <= startSec) 0f
        else ((nowSec - startSec).toFloat() / (endSec - startSec).toFloat())
            .coerceIn(0f, 1f)
}
