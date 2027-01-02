package com.neo.novastream.data

import java.net.URLDecoder
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * Pure logic for the medium/later feature batch: My List
 * sort/filter/pin, Home row hide/reorder + Top 10, search
 * autocomplete/trending, filtered Surprise, detail franchise/facts,
 * episode watched toggling, followed actors, account link/QR-payload
 * parsing, diagnostics export, frame-rate matching and the extra
 * player gestures / EQ / sleep decisions.
 *
 * Everything here is deterministic and unit-tested; UI/player code
 * only wires it in. No catalog-wide scans run on the main thread:
 * callers pass already-derived small lists (Home rows, My List,
 * similar titles) or run the one bounded pool filter off-main.
 */
object MediumLater {

    // ---------------- My List ----------------

    val MY_LIST_SORTS = listOf("added", "name", "rating", "year")
    val MY_LIST_FILTERS = listOf("all", "live", "movie", "series", "unwatched")

    fun pinnedKey(profileId: String, item: StreamItem): String =
        "$profileId|${item.type}_${item.id}"

    fun togglePinned(
        pinned: List<String>, profileId: String, item: StreamItem,
    ): List<String> {
        val key = pinnedKey(profileId, item)
        return if (key in pinned) pinned - key else pinned + key
    }

    /**
     * Filter + sort My List. Pinned titles always stay on top (in
     * pin order); the rest follow [sort]. [addedAtByKey] is
     * "TYPE_id" -> saved-at epoch ms (group-only titles: 0).
     */
    fun myListView(
        items: List<StreamItem>,
        sort: String,
        filter: String,
        pinnedKeys: List<String>,
        profileId: String,
        addedAtByKey: Map<String, Long>,
        watchedKeys: Set<String>,
    ): List<StreamItem> {
        val filtered = items.filter { item ->
            when (filter) {
                "live" -> item.type == ContentType.LIVE
                "movie" -> item.type == ContentType.VOD
                "series" -> item.type == ContentType.SERIES
                "unwatched" -> "${item.type}_${item.id}" !in watchedKeys
                else -> true
            }
        }
        val pinRank = pinnedKeys.withIndex()
            .associate { (index, key) -> key to index }
        fun pinOf(item: StreamItem): Int =
            pinRank[pinnedKey(profileId, item)] ?: Int.MAX_VALUE
        val comparator = when (sort) {
            "name" -> compareBy<StreamItem> { CatalogQuery.nameSortKey(it.name) }
            "rating" -> compareByDescending<StreamItem> { it.rating }
                .thenBy { CatalogQuery.nameSortKey(it.name) }
            "year" -> compareByDescending<StreamItem> {
                it.releaseDate.take(4).toIntOrNull() ?: 0
            }.thenBy { CatalogQuery.nameSortKey(it.name) }
            else -> compareByDescending<StreamItem> {
                addedAtByKey["${it.type}_${it.id}"] ?: it.added
            }.thenBy { CatalogQuery.nameSortKey(it.name) }
        }
        return filtered.sortedWith(
            compareBy<StreamItem> { pinOf(it) }.then(comparator)
        )
    }

    // ---------------- Home rows ----------------

    /** (id, label) for every hideable Home row, default order. */
    val HOME_ROWS: List<Pair<String, String>> = listOf(
        "continue" to "Continue watching",
        "mylist" to "My List",
        "recommended" to "Recommended for you",
        "recentAdded" to "Recently Added",
        "topRated" to "Top Rated",
        "top10" to "Top 10 today",
        // Recently watched lives down here, far from Continue
        // watching: directly under it the same posters repeated
        // visually (Mohammed, v1.2.156).
        "recent" to "Recently watched",
        "smart" to "Smart collections",
        "spotlight" to "Spotlight",
    )

    /** Discovery rows whose relative order the user can change. */
    val HOME_DISCOVERY_ROWS = listOf(
        "recommended", "recentAdded", "topRated", "top10", "recent",
        "smart", "spotlight",
    )

    /**
     * Saved order sanitised: known discovery ids keep their saved
     * order; ids missing from an older saved order (e.g. "recent",
     * added as a discovery row in v1.2.156) are merged in at their
     * DEFAULT position instead of dumped at the end, so an existing
     * user's Recently watched lands after Top 10, not after
     * Spotlight.
     */
    fun homeDiscoveryOrder(saved: List<String>): List<String> {
        val result = saved.filter { it in HOME_DISCOVERY_ROWS }
            .distinct().toMutableList()
        HOME_DISCOVERY_ROWS.forEachIndexed { index, id ->
            if (id !in result) {
                result.add(index.coerceAtMost(result.size), id)
            }
        }
        return result
    }

    fun moveRow(order: List<String>, id: String, delta: Int): List<String> {
        val list = homeDiscoveryOrder(order).toMutableList()
        val index = list.indexOf(id)
        if (index < 0) return list
        val target = (index + delta).coerceIn(0, list.lastIndex)
        if (target == index) return list
        list.removeAt(index)
        list.add(target, id)
        return list
    }

    fun toggleHiddenRow(hidden: List<String>, id: String): List<String> =
        if (id in hidden) hidden - id else hidden + id

    /**
     * Top 10 today: Featured/trending first, then top rated,
     * de-duplicated by type+id and by title identity with
     * compatible years — quality copies collapse, but a remake
     * (same title, different year) and a same-named series stay.
     */
    fun top10(
        featured: List<StreamItem>,
        topRated: List<StreamItem>,
    ): List<StreamItem> {
        val seenKeys = HashSet<String>()
        val seenTitles = ArrayList<Pair<String, Int?>>()
        val out = ArrayList<StreamItem>(10)
        for (item in featured + topRated) {
            if (item.type == ContentType.LIVE) continue
            val key = "${item.type}_${item.id}"
            if (key in seenKeys) continue
            val identity = Discovery.identityKey(item)
            val year = CatalogQuery.yearOf(item)
            val duplicate = seenTitles.any { (seenIdentity, seenYear) ->
                seenIdentity == identity &&
                    Discovery.yearsCompatible(seenYear, year)
            }
            if (duplicate) continue
            seenKeys += key
            seenTitles += identity to year
            out += item
            if (out.size == 10) break
        }
        return out
    }

    // ---------------- Search depth ----------------

    /**
     * Autocomplete suggestions for [query]: saved/recent searches
     * first (prefix, then contains), then trending/row titles.
     * Bounded inputs only — never a catalog scan.
     */
    fun searchSuggestions(
        query: String,
        history: List<String>,
        titles: List<String>,
        limit: Int = 6,
    ): List<String> {
        val q = query.trim().lowercase()
        if (q.length < 2) return emptyList()
        val out = LinkedHashSet<String>()
        fun addAll(candidates: List<String>, prefixOnly: Boolean) {
            for (candidate in candidates) {
                val c = candidate.trim()
                if (c.isBlank() || c.equals(query.trim(), true)) continue
                val lower = c.lowercase()
                val matches = if (prefixOnly) {
                    lower.startsWith(q) ||
                        lower.split(' ').any { it.startsWith(q) }
                } else {
                    q in lower
                }
                if (matches) out += c
                if (out.size >= limit) return
            }
        }
        addAll(history, prefixOnly = true)
        addAll(titles, prefixOnly = true)
        addAll(history, prefixOnly = false)
        addAll(titles, prefixOnly = false)
        return out.take(limit)
    }

    /** Trending title chips for the empty search screen. */
    fun trendingTitles(
        featured: List<StreamItem>,
        topRated: List<StreamItem>,
        limit: Int = 8,
    ): List<String> = top10(featured, topRated)
        .map { cleanTitle(it.name) }
        .filter { it.isNotBlank() }
        .distinctBy { it.lowercase() }
        .take(limit)

    /** Strip quality/year tags for a readable chip/suggestion. */
    fun cleanTitle(name: String): String = name
        .replace(
            Regex(
                "\\b(4K|UHD|FHD|HD|SD|2160p|1080p|720p|480p|HEVC|" +
                    "x265|x264|HDR|DV|MULTI|DUBBED|SUBBED)\\b",
                RegexOption.IGNORE_CASE,
            ), " ",
        )
        .replace(Regex("""\(\d{4}\)"""), " ")
        .replace(Regex("\\s+"), " ")
        .trim()
        .trim('-', ':', '|')
        .trim()

    // ---------------- Surprise (filtered) ----------------

    data class SurpriseFilters(
        val type: ContentType? = null,
        val genre: String = "",
        val minRating: Double = 0.0,
        val unwatchedOnly: Boolean = false,
        val maxRuntimeMins: Int = 0,
    )

    fun surprisePool(
        pool: List<StreamItem>,
        filters: SurpriseFilters,
        watchedKeys: Set<String>,
        hideAdult: Boolean,
        hiddenKeys: Set<String> = emptySet(),
    ): List<StreamItem> = pool.filter { item ->
        if (item.type == ContentType.LIVE) return@filter false
        if (filters.type != null && item.type != filters.type) {
            return@filter false
        }
        if (!Visibility.isVisible(item, hideAdult, hiddenKeys)) {
            return@filter false
        }
        if (filters.genre.isNotBlank() &&
            !item.genre.contains(filters.genre, ignoreCase = true) &&
            !CatalogQuery.splitGenres(item.genre).any {
                it.equals(filters.genre, ignoreCase = true)
            }
        ) return@filter false
        if (filters.minRating > 0 && item.rating < filters.minRating) {
            return@filter false
        }
        if (filters.unwatchedOnly &&
            "${item.type}_${item.id}" in watchedKeys
        ) return@filter false
        if (filters.maxRuntimeMins > 0 && item.durationSecs > 0 &&
            item.durationSecs > filters.maxRuntimeMins * 60L
        ) return@filter false
        true
    }

    fun surprisePick(
        pool: List<StreamItem>,
        filters: SurpriseFilters,
        watchedKeys: Set<String>,
        hideAdult: Boolean,
        seed: Long,
        hiddenKeys: Set<String> = emptySet(),
        avoidKey: String = "",
    ): StreamItem? {
        val candidates = surprisePool(
            pool, filters, watchedKeys, hideAdult, hiddenKeys,
        ).filter { "${it.type}_${it.id}" != avoidKey }
            .ifEmpty {
                surprisePool(pool, filters, watchedKeys, hideAdult, hiddenKeys)
            }
        if (candidates.isEmpty()) return null
        return candidates[Random(seed).nextInt(candidates.size)]
    }

    // ---------------- Detail: franchise + facts ----------------

    private val franchiseStop = setOf(
        "the", "a", "an", "of", "and", "part", "chapter", "volume",
        "movie", "film", "season", "episode", "presents", "vol",
        "one", "two", "three", "four", "five", "six", "seven",
        "eight", "nine", "ten", "ii", "iii", "iv", "vi", "vii",
        "viii", "ix", "x",
    )

    /** Generic words that never prove a franchise on their own. */
    private val franchiseGeneric = setOf(
        "love", "story", "world", "night", "heart", "dead", "dark",
        "king", "queen", "life", "death", "city", "home", "back",
        "return", "rise", "fall", "last", "first", "final", "super",
        "great", "little", "secret", "mystery", "adventure",
        "chronicles", "legend", "legends", "origins", "legacy",
        "revenge", "mission", "forever", "never", "always", "blood", "fate",
        "fire", "water", "earth", "wind", "star", "stars", "wars",
        "day", "days", "time", "man", "woman", "girl", "boy",
        "fast", "heat", "cold", "wild", "black", "white", "shadow",
        "storm", "angel", "angels", "hunter", "killer", "warrior",
        "captain", "doctor", "magic", "royal", "island", "house",
        "road", "town", "summer", "winter", "dragon", "ghost",
        "wolf", "lion", "tiger", "bear", "horse", "soul",
    )

    private val franchiseSplit = Regex("[^\\p{L}\\p{N}]+")
    private val franchiseYear = Regex("""\b(19|20)\d{2}\b""")

    /**
     * Franchise core tokens: the title before any subtitle, with
     * quality/year tags, articles, sequel numbering and number
     * words stripped. "Fast X 2023" -> [fast],
     * "Fast & Furious Presents: Hobbs & Shaw" -> [fast, furious],
     * "John Wick: Chapter 4" -> [john, wick],
     * "Dune: Part Two" -> [dune].
     */
    fun franchiseTokens(name: String): List<String> {
        val head = cleanTitle(name)
            .substringBefore(':')
            .substringBefore(" - ")
        return head.lowercase()
            .replace(franchiseYear, " ")
            .split(franchiseSplit)
            .filter {
                it.length >= 2 && it !in franchiseStop &&
                    !it.all { c -> c.isDigit() }
            }
    }

    /** Every title token incl. subtitle ("F9: The Fast Saga"). */
    private fun allTitleTokens(name: String): List<String> =
        cleanTitle(name).lowercase()
            .replace(franchiseYear, " ")
            .split(franchiseSplit)
            .filter {
                it.length >= 2 && it !in franchiseStop &&
                    !it.all { c -> c.isDigit() }
            }

    /** Full cast/director names (never surnames — surname-only
     *  matching invented King & Conqueror / New Girl in Fast X). */
    private fun peopleFullNames(item: StreamItem): Set<String> {
        val names = item.castMembers.map { it.name } +
            CatalogQuery.parseCastNames(item.cast) +
            CatalogQuery.parseCastNames(item.director)
        return names.map { CatalogQuery.personKey(it) }
            .filter { it.contains(' ') }.toSet()
    }

    private val sequelMarker = Regex(
        """\b(part|chapter|volume|vol|episode|season)\b|""" +
            """\b(one|two|three|four|five|six|seven|eight|nine|ten)\b|""" +
            """\b(ii|iii|iv|vi|vii|viii|ix|x)\b|\d""",
        RegexOption.IGNORE_CASE,
    )

    /**
     * Complete same-franchise row from the WHOLE catalog pool,
     * metadata-first (v1.2.145, Mohammed: Fast X showed King &
     * Conqueror / New Girl / The Furious — "dig deep for the
     * right way", answer approved before this fix).
     *
     * 1. [metadataMembers] is real collection membership from
     *    Wikidata P179 (see WikidataFranchise), matched against
     *    the server catalog by exact normalized title + year
     *    ±1 (any P577 year), deduped to the best copy. This is
     *    what brings every server title, including renamed
     *    ones (Furious 7, The Fate of the Furious, F9).
     * 2. Strict title fallback fills only metadata gaps
     *    (Hobbs & Shaw has no P179; Spy Racers is not listed):
     *    exact multi-word franchise phrase prefix
     *    ("Fast & Furious…", "John Wick…"), exact core for a
     *    generic single word only with a sequel marker
     *    ("Fast Five", "Fast X" — never "Fast Charlie" /
     *    "Fast Food"), coined single word exact core
     *    ("Dune", "Dune: Prophecy"), expansion-word siblings
     *    ("Furious 7") only with full-name cast proof — a lone
     *    expansion word ("The Furious") never enters — and
     *    abbreviated renamed entries ("F9: The Fast Saga")
     *    only with the franchise word in the subtitle plus
     *    full-name cast proof or the letter+digit pattern.
     * 3. Full-name ensemble rescue: 3+ exact full cast/director
     *    names shared with the confirmed franchise ensemble
     *    plus genre agreement (standalone "Hobbs & Shaw").
     *    Surname-only matching is deleted entirely.
     *
     * Copies collapse to the best version (FHD first), the seed
     * title itself is excluded, order is year ascending.
     * Bounded passes over the pool; call off-main.
     */
    fun franchiseTitles(
        item: StreamItem,
        pool: List<StreamItem>,
        hideAdult: Boolean = false,
        hiddenKeys: Set<String> = emptySet(),
        metadataMembers: List<WikidataFranchise.Member> = emptyList(),
    ): List<StreamItem> {
        if (item.type == ContentType.LIVE || pool.isEmpty()) {
            return emptyList()
        }
        val seed = franchiseTokens(item.name)
        if (seed.isEmpty() && metadataMembers.isEmpty()) {
            return emptyList()
        }
        val seedYear = CatalogQuery.yearOf(item)
        val seedPeople = peopleFullNames(item)
        val seedGenres = CatalogQuery.splitGenres(item.genre)
            .map { CatalogQuery.normalizeGenre(it) }.toSet()

        fun visible(candidate: StreamItem): Boolean =
            candidate.type != ContentType.LIVE &&
                !(candidate.id == item.id &&
                    candidate.type == item.type) &&
                Visibility.isVisible(candidate, hideAdult, hiddenKeys)

        val matched = LinkedHashMap<String, StreamItem>()
        fun add(candidate: StreamItem) {
            matched["${candidate.type}_${candidate.id}"] = candidate
        }

        // ---- 1. Metadata members matched to the catalog ----
        if (metadataMembers.isNotEmpty()) {
            // Exact normalized title -> member years. One pool
            // pass with a titleKey lookup per candidate; the
            // titleKey cache makes repeat opens cheap.
            val memberYears = HashMap<String, MutableSet<Int>>()
            for (member in metadataMembers) {
                val years = (member.years + listOfNotNull(member.year))
                    .toSet()
                for (title in member.titles) {
                    val key = CatalogQuery.titleKey(title)
                    if (key.isBlank()) continue
                    memberYears.getOrPut(key) { HashSet() } += years
                }
            }
            if (memberYears.isNotEmpty()) {
                for (candidate in pool) {
                    if (!visible(candidate)) continue
                    val years = memberYears[
                        CatalogQuery.titleKey(candidate.name)
                    ] ?: continue
                    val candidateYear = CatalogQuery.yearOf(candidate)
                    // Year ±1 when both sides know it; a member
                    // or copy with no year still matches on the
                    // exact title alone.
                    if (years.isEmpty() || candidateYear == null ||
                        years.any { abs(it - candidateYear) <= 1 }
                    ) {
                        add(candidate)
                    }
                }
            }
        }

        // ---- 2. Strict title fallback ----
        // Franchise phrases: the seed's own multi-word core, and
        // multi-word cores repeated across metadata members
        // ("fast furious" from the Fast collection).
        val phrases = LinkedHashSet<List<String>>()
        if (seed.size >= 2) phrases += seed
        val memberCoreCounts = HashMap<List<String>, Int>()
        for (member in metadataMembers) {
            val cores = member.titles
                .map { franchiseTokens(it) }
                .filter { it.size >= 2 }.toSet()
            for (core in cores) {
                memberCoreCounts[core] =
                    (memberCoreCounts[core] ?: 0) + 1
            }
        }
        for ((core, count) in memberCoreCounts) {
            if (count >= 2) phrases += core
        }

        // Confirmed ensemble full names: seed + metadata-matched
        // titles. Grows with phrase-confirmed titles below.
        val ensemblePeople = HashSet(seedPeople)
        for (entry in matched.values) {
            ensemblePeople += peopleFullNames(entry)
        }

        fun genreAgrees(candidate: StreamItem): Boolean {
            val genres = CatalogQuery.splitGenres(candidate.genre)
                .map { CatalogQuery.normalizeGenre(it) }.toSet()
            return seedGenres.isEmpty() || genres.isEmpty() ||
                genres.intersect(seedGenres).isNotEmpty()
        }

        // Cheap prefilter: seed words first. Only name hits get
        // tokenized, so a 32k pool stays fast. A multi-word core
        // repeated by DISTINCT titles containing the seed word
        // establishes the franchise phrase even without metadata
        // ("fast furious" from Fast 1/2/6); copies of one title
        // count once, so "Fast Charlie" copies can never invent
        // a "charlie" phrase.
        val seedPrefilter = (seed + phrases.flatten()).distinct()
        val nameHits = ArrayList<Pair<StreamItem, List<String>>>()
        val deferred = ArrayList<StreamItem>()
        for (candidate in pool) {
            if (!visible(candidate)) continue
            if ("${candidate.type}_${candidate.id}" in matched) continue
            val nameHit = seedPrefilter.any {
                candidate.name.contains(it, ignoreCase = true)
            }
            if (!nameHit) {
                // No title evidence at all: only the full-name
                // ensemble rescue below can admit it.
                deferred += candidate
                continue
            }
            val core = franchiseTokens(candidate.name)
            if (core.isEmpty()) continue
            nameHits += candidate to core
        }
        if (seed.isNotEmpty()) {
            // Two-word prefix repeated by distinct titles
            // ("fast furious" in Fast 1 and Spy Racers, whose
            // full cores differ), confirmed by a returning full
            // cast name on at least one of them — two unrelated
            // "Fast Food" titles share no cast with Fast X and
            // establish nothing.
            val prefixTitles =
                HashMap<List<String>, MutableSet<String>>()
            val prefixConfirmed = HashSet<List<String>>()
            for ((candidate, core) in nameHits) {
                if (core.size < 2) continue
                val prefix = core.take(2)
                if (seed.first() !in prefix) continue
                prefixTitles.getOrPut(prefix) { HashSet() } +=
                    core.joinToString(" ") + "|" +
                    (CatalogQuery.yearOf(candidate)?.toString() ?: "")
                if (peopleFullNames(candidate)
                        .intersect(ensemblePeople).isNotEmpty()
                ) {
                    prefixConfirmed += prefix
                }
            }
            for ((prefix, titles) in prefixTitles) {
                if (titles.size >= 2 && prefix in prefixConfirmed) {
                    phrases += prefix
                }
            }
        }
        val expansionTokens2 = phrases.flatten()
            .filter { it.length >= 5 && it !in franchiseGeneric }
            .toSet()
        val phraseFirstTokens2 = phrases.map { it.first() }.toSet()
        for ((candidate, core) in nameHits) {
            val fullTokens = allTitleTokens(candidate.name)
            val subtitleTokens = fullTokens.drop(core.size)
            val people = peopleFullNames(candidate)
            val sharedFull = people.intersect(ensemblePeople).size
            val leadReturns = seedPeople.firstOrNull()
                ?.let { it in people } == true

            val phrasePrefix = phrases.any { phrase ->
                core.size >= phrase.size &&
                    core.take(phrase.size) == phrase
            }
            val exactCore = seed.isNotEmpty() && core == seed
            val coinedSingle = seed.size == 1 &&
                seed.first().length >= 4 &&
                seed.first() !in franchiseGeneric
            val genericExact = exactCore && seed.size == 1 &&
                !coinedSingle &&
                (sequelMarker.containsMatchIn(
                    cleanTitle(candidate.name),
                ) || sharedFull >= 2 || leadReturns)
            val expansionSibling = expansionTokens2.isNotEmpty() &&
                core.any { it in expansionTokens2 } &&
                core.all {
                    it in expansionTokens2 ||
                        it in franchiseGeneric || it in franchiseStop
                } && (sharedFull >= 2 || leadReturns)
            val abbreviated = core.size == 1 &&
                core.first().length in 2..4 &&
                core.first().any { it.isDigit() } &&
                ((phraseFirstTokens2.any {
                    it.first() == core.first().first()
                } && subtitleTokens.any {
                    it in phraseFirstTokens2 || it in expansionTokens2
                }) ||
                    // No phrase established yet (small pool):
                    // "F9: The Fast Saga" from Fast X — initial
                    // matches the seed word, subtitle carries it,
                    // and a full cast name returns.
                    (seed.isNotEmpty() &&
                        core.first().first() == seed.first().first() &&
                        seed.first() in subtitleTokens &&
                        (sharedFull >= 1 || leadReturns)))
            val subtitleRescue = subtitleTokens.any {
                it in expansionTokens2 ||
                    (seed.isNotEmpty() && it == seed.first() &&
                        seed.first() !in franchiseGeneric)
            } && (sharedFull >= 1 || leadReturns)

            when {
                phrasePrefix -> {
                    add(candidate)
                    ensemblePeople += people
                }
                exactCore && (coinedSingle || seed.size >= 2) ->
                    add(candidate)
                genericExact -> add(candidate)
                expansionSibling -> add(candidate)
                abbreviated -> add(candidate)
                subtitleRescue -> add(candidate)
                else -> deferred += candidate
            }
        }

        // ---- 3. Full-name ensemble rescue ----
        // Standalone spin-offs with no title evidence
        // ("Hobbs & Shaw" from Fast X): 3+ exact FULL names
        // from the confirmed ensemble plus genre agreement.
        // Common surnames can never do this (King & Conqueror /
        // New Girl share no full names with the Fast ensemble).
        if (ensemblePeople.isNotEmpty()) {
            for (candidate in deferred) {
                if ("${candidate.type}_${candidate.id}" in matched) {
                    continue
                }
                if (candidate.cast.isBlank() &&
                    candidate.director.isBlank() &&
                    candidate.castMembers.isEmpty()
                ) {
                    continue
                }
                if (!genreAgrees(candidate)) continue
                val shared = peopleFullNames(candidate)
                    .intersect(ensemblePeople).size
                if (shared >= 3) add(candidate)
            }
        }
        if (matched.isEmpty()) return emptyList()

        // One card per title (best copy), seed title excluded,
        // release order.
        return Discovery.groupVersions(matched.values.toList())
            .map { it.representative }
            .filter { candidate ->
                // Exclude only copies of the seed title itself
                // (exact identity + compatible year). Same core +
                // same year is NOT enough: "Dune: Prophecy"
                // (2024) is a different title from the seed
                // "Dune: Part Two" (2024) and must stay.
                val sameTitle =
                    Discovery.identityKey(candidate) ==
                        Discovery.identityKey(item) &&
                        (seedYear == null ||
                            CatalogQuery.yearOf(candidate) == seedYear)
                !sameTitle
            }
            .sortedWith(
                compareBy<StreamItem> {
                    CatalogQuery.yearOf(it) ?: Int.MAX_VALUE
                }.thenBy { CatalogQuery.nameSortKey(it.name) }
            )
            .take(100)
    }

    /**
     * Cheap conservative title-core sibling check for excluding
     * franchise titles from More Like This / Because rows when
     * the full [franchiseTitles] set was not computed: equal
     * franchise cores ("Dune: Part Two" / "Dune: Prophecy",
     * "Fast X" / "Fast Five"), or a multi-word core that is a
     * prefix of the other ("John Wick" / "John Wick
     * Parabellum"). A generic single word plus a different
     * second word is NOT a sibling ("Fast X" / "Fast Charlie"),
     * and renamed entries ("Furious 7") are missed by design —
     * [franchiseKeys] is the exact, metadata-aware path.
     */
    fun isFranchiseSibling(seedName: String, candidateName: String): Boolean {
        val seed = franchiseTokens(seedName)
        val candidate = franchiseTokens(candidateName)
        if (seed.isEmpty() || candidate.isEmpty()) return false
        if (seed == candidate) return true
        val shorter = if (seed.size < candidate.size) seed else candidate
        val longer = if (seed.size < candidate.size) candidate else seed
        return shorter.size >= 2 &&
            longer.take(shorter.size) == shorter
    }

    /**
     * Item keys ("TYPE_id") of every franchise sibling of [item]
     * in [pool], for exact franchise exclusion from
     * Discovery.similarExplained / discovery rows. The seed
     * title itself is not included. Call off-main, or reuse the
     * franchise row already computed for the detail page.
     */
    fun franchiseKeys(
        item: StreamItem,
        pool: List<StreamItem>,
        hideAdult: Boolean = false,
        hiddenKeys: Set<String> = emptySet(),
        metadataMembers: List<WikidataFranchise.Member> = emptyList(),
    ): Set<String> {
        val siblings = franchiseTitles(
            item, pool, hideAdult, hiddenKeys, metadataMembers,
        )
        if (siblings.isEmpty()) return emptySet()
        // franchiseTitles returns one representative per title;
        // expand to every quality copy in the pool, or the 4K
        // copy of a sibling would slip back into similar.
        val siblingIdentities = siblings.map {
            Discovery.identityKey(it) to CatalogQuery.yearOf(it)
        }
        return pool.asSequence()
            .filter { candidate ->
                candidate.type != ContentType.LIVE &&
                    siblingIdentities.any { (identity, year) ->
                        Discovery.identityKey(candidate) == identity &&
                            Discovery.yearsCompatible(
                                CatalogQuery.yearOf(candidate), year,
                            )
                    }
            }
            .map { Taste.itemKey(it) }
            .toSet()
    }

    /** Label/value facts for the detail page; blanks omitted. */
    fun detailFacts(
        item: StreamItem,
        genre: String,
        categoryName: String,
        seasonCount: Int,
        episodeCount: Int,
        ratingLabel: String,
    ): List<Pair<String, String>> {
        val facts = ArrayList<Pair<String, String>>()
        fun add(label: String, value: String) {
            if (value.isNotBlank()) facts += label to value
        }
        add("Type", when (item.type) {
            ContentType.LIVE -> "Live channel"
            ContentType.VOD -> "Movie"
            ContentType.SERIES -> "Series"
        })
        add("Year", item.releaseDate.take(4)
            .takeIf { it.all { c -> c.isDigit() } }.orEmpty())
        if (item.durationSecs > 0) {
            val mins = (item.durationSecs / 60).toInt()
            add("Runtime", if (mins >= 60) {
                "${mins / 60}h ${mins % 60}m"
            } else "${mins}m")
        }
        add("Genre", genre)
        add("Director", item.director)
        if (seasonCount > 0) add("Seasons", seasonCount.toString())
        if (episodeCount > 0) add("Episodes", episodeCount.toString())
        add("Rating", ratingLabel)
        add("Category", categoryName)
        val quality = Regex(
            "\\b(4K|UHD|2160p|FHD|1080p|720p|480p|HEVC|HDR)\\b",
            RegexOption.IGNORE_CASE,
        ).find(item.name)?.value?.uppercase().orEmpty()
        add("Quality", quality)
        if (item.added > 0) {
            val days = ((System.currentTimeMillis() / 1000 - item.added) /
                86_400).coerceAtLeast(0)
            add("Added", when (days) {
                0L -> "Today"
                1L -> "Yesterday"
                else -> "$days days ago"
            })
        }
        return facts
    }

    // ---------------- Episode watched ----------------

    private val episodeCode = Regex("""[—-]\s*S(\d+)\s*E(\d+)""")

    fun episodeHistoryName(series: StreamItem, episode: Episode): String =
        "${series.name} — S${episode.season} E${episode.episodeNum} " +
            episode.title

    /** (season, episode) pairs marked finished for this series. */
    fun watchedEpisodes(
        history: List<HistoryItem>,
        profileId: String,
        seriesId: String,
    ): Set<Pair<Int, Int>> = history.asSequence()
        .filter {
            it.profileId == profileId &&
                it.type == ContentType.SERIES &&
                it.itemId == seriesId && it.finished != false
        }
        .mapNotNull { entry ->
            episodeCode.find(entry.name)?.let { match ->
                match.groupValues[1].toInt() to
                    match.groupValues[2].toInt()
            }
        }
        .toSet()

    /**
     * Mark/unmark one episode watched by rewriting its history
     * entry (the same entry SeriesPlay reads). Unmarking removes
     * the entry; marking writes finished=true with full progress.
     * Other profiles/titles are untouched; list stays capped.
     */
    fun toggleEpisodeWatched(
        history: List<HistoryItem>,
        profileId: String,
        series: StreamItem,
        episode: Episode,
        nowMs: Long,
    ): List<HistoryItem> {
        val name = episodeHistoryName(series, episode)
        val existing = history.firstOrNull {
            it.profileId == profileId &&
                it.type == ContentType.SERIES &&
                it.itemId == series.id && it.name == name
        }
        val rest = history.filterNot {
            it.profileId == profileId &&
                it.type == ContentType.SERIES &&
                it.itemId == series.id && it.name == name
        }
        return if (existing != null && existing.finished != false) {
            rest
        } else {
            val durationMs = episode.durationSecs * 1000
            listOf(
                HistoryItem(
                    profileId = profileId,
                    type = ContentType.SERIES,
                    itemId = series.id,
                    name = name,
                    icon = episode.icon.ifBlank { series.icon },
                    ext = episode.ext,
                    watchedAt = nowMs,
                    finished = true,
                    positionMs = durationMs,
                    durationMs = durationMs,
                    categoryId = series.categoryId,
                    isAdult = AdultFilter.isAdult(series),
                    canonicalId = series.canonicalId,
                    releaseYear = CatalogQuery.yearOf(series) ?: 0,
                )
            ) + rest
        }.take(100)
    }

    // ---------------- Followed actors ----------------

    data class FollowedActor(
        val personKey: String,
        val name: String,
        val photoUrl: String = "",
    ) {
        fun encode(): String =
            listOf(personKey, name, photoUrl)
                .joinToString("|") { it.replace("|", " ") }
    }

    fun decodeFollowed(encoded: List<String>): List<FollowedActor> =
        encoded.mapNotNull { raw ->
            val parts = raw.split("|")
            val name = parts.getOrNull(1)?.trim().orEmpty()
            if (name.isBlank()) null else FollowedActor(
                personKey = parts[0].trim()
                    .ifBlank { CatalogQuery.personKey(name) },
                name = name,
                photoUrl = parts.getOrNull(2)?.trim().orEmpty(),
            )
        }.distinctBy { it.personKey }

    fun toggleFollowed(
        encoded: List<String>,
        name: String,
        photoUrl: String,
    ): List<String> {
        val key = CatalogQuery.personKey(name)
        val current = decodeFollowed(encoded)
        val next = if (current.any { it.personKey == key }) {
            current.filterNot { it.personKey == key }
        } else {
            current + FollowedActor(key, name.trim(), photoUrl)
        }
        return next.map { it.encode() }
    }

    fun isFollowed(encoded: List<String>, name: String): Boolean {
        val key = CatalogQuery.personKey(name)
        return decodeFollowed(encoded).any { it.personKey == key }
    }

    // ---- Followed-actor new-title alerts (B My List Badge) ----

    data class FollowedAlert(
        val profileId: String,
        val personKey: String,
        val identity: String,
        val itemKey: String,
        val seen: Boolean,
        val alertedAtMs: Long,
    ) {
        fun encode(): String = listOf(
            profileId, personKey, identity, itemKey,
            if (seen) "1" else "0", alertedAtMs.toString(),
        ).joinToString("|") { it.replace("|", " ") }
        val dedupeKey: String get() = "$profileId|$personKey|$identity"
    }

    fun decodeFollowedAlerts(encoded: List<String>): List<FollowedAlert> =
        encoded.mapNotNull { raw ->
            val p = raw.split("|")
            if (p.size < 6 || p[1].isBlank() || p[2].isBlank()) null
            else FollowedAlert(
                p[0], p[1], p[2], p[3], p[4] == "1",
                p[5].toLongOrNull() ?: 0L,
            )
        }.distinctBy { it.dedupeKey }

    fun mergeFollowedAlerts(
        current: List<String>, detected: List<String>,
    ): List<String> {
        val byKey = LinkedHashMap<String, FollowedAlert>()
        (decodeFollowedAlerts(current) +
            decodeFollowedAlerts(detected)).forEach {
            // Seen state wins: an alert already acknowledged on
            // any device/profile copy never re-alerts.
            val old = byKey[it.dedupeKey]
            byKey[it.dedupeKey] = when {
                old == null -> it
                old.seen && !it.seen -> old
                else -> it
            }
        }
        return byKey.values.sortedByDescending { it.alertedAtMs }
            .take(300).map { it.encode() }
    }

    /**
     * Detect alerts from genuinely-new title copies (the catalog
     * diff's newTitleKeys). Identity+year dedupe means quality
     * copies, duplicates, re-uploads and remaps of a known title
     * never alert; existing seen/unseen alerts never re-alert.
     * Cast matching is exact personKey or token-order equality
     * (the cast-index keys), never surname-only.
     */
    fun detectFollowedAlerts(
        profileId: String,
        followed: List<FollowedActor>,
        newItems: List<StreamItem>,
        existingEncoded: List<String>,
        nowMs: Long,
        hideAdult: Boolean = false,
        hiddenKeys: Set<String> = emptySet(),
    ): List<String> {
        if (profileId.isBlank() || followed.isEmpty() ||
            newItems.isEmpty()
        ) return emptyList()
        val existing = decodeFollowedAlerts(existingEncoded)
            .map { it.dedupeKey }.toSet()
        fun tokenKey(key: String) =
            key.split(' ').filter { it.isNotBlank() }
                .sorted().joinToString(" ")
        val byToken = followed.groupBy { tokenKey(it.personKey) }
        val out = ArrayList<FollowedAlert>()
        val representatives = Discovery.groupVersions(
            newItems.filter {
                Visibility.isVisible(it, hideAdult, hiddenKeys)
            },
        ).map { it.representative }
        for (item in representatives) {
            val castKeys = LinkedHashSet<String>()
            item.castMembers.forEach {
                castKeys += CatalogQuery.personKey(it.name)
            }
            CatalogQuery.parseCastNames(item.cast).forEach {
                castKeys += CatalogQuery.personKey(it)
            }
            val matched = LinkedHashSet<FollowedActor>()
            for (key in castKeys) {
                if (key.isBlank()) continue
                byToken[tokenKey(key)]?.let { matched += it }
            }
            if (matched.isEmpty()) continue
            val identity = "${item.type}|" +
                Discovery.identityKey(item).replace("|", " ") +
                "|" + (CatalogQuery.yearOf(item)?.toString() ?: "")
            // Identity itself contains separators; store it
            // flattened so the encoded form stays 6 fields.
            val flatIdentity = identity.replace("|", "~")
            for (actor in matched) {
                val alert = FollowedAlert(
                    profileId, actor.personKey, flatIdentity,
                    Taste.itemKey(item), seen = false,
                    alertedAtMs = nowMs,
                )
                if (alert.dedupeKey !in existing &&
                    out.none { it.dedupeKey == alert.dedupeKey }
                ) out += alert
            }
        }
        return out.map { it.encode() }
    }

    fun unseenFollowedAlerts(
        encoded: List<String>, profileId: String,
    ): List<FollowedAlert> = decodeFollowedAlerts(encoded)
        .filter { it.profileId == profileId && !it.seen }
        .sortedByDescending { it.alertedAtMs }

    fun markFollowedAlertsSeen(
        encoded: List<String>, profileId: String,
    ): List<String> = decodeFollowedAlerts(encoded).map {
        if (it.profileId == profileId && !it.seen) {
            it.copy(seen = true).encode()
        } else it.encode()
    }

    // ---------------- Account link / QR payload parse ----------------

    data class ParsedAccount(
        val type: ProfileType,
        val server: String = "",
        val username: String = "",
        val password: String = "",
        val m3uUrl: String = "",
        val name: String = "",
    )

    /**
     * Parse a pasted/scanned account link. Accepts Xtream
     * get.php / player_api.php URLs (username+password query),
     * plain M3U playlist URLs, streamora:// links carrying the
     * same fields, and "server username password" triples.
     * Returns null when nothing recognisable is present — never
     * guesses credentials.
     */
    fun parseAccountLink(raw: String): ParsedAccount? {
        val text = raw.trim().trim('"', '\'')
        if (text.isBlank()) return null

        // "host:port username password" (space/comma separated).
        if (!text.contains("://") && !text.contains('?')) {
            val parts = text.split(Regex("[\\s,;]+"))
                .filter { it.isNotBlank() }
            if (parts.size == 3 && parts[0].contains('.')) {
                val server = if (parts[0].startsWith("http")) parts[0]
                else "http://${parts[0]}"
                return ParsedAccount(
                    ProfileType.XTREAM, server, parts[1], parts[2],
                )
            }
            return null
        }

        val query = text.substringAfter('?', "")
        fun param(key: String): String = query.split('&')
            .firstOrNull { it.substringBefore('=').equals(key, true) }
            ?.substringAfter('=', "")
            ?.let {
                runCatching {
                    URLDecoder.decode(it, "UTF-8")
                }.getOrDefault(it)
            }
            ?.trim().orEmpty()

        val username = param("username").ifBlank { param("user") }
        val password = param("password").ifBlank { param("pass") }
        val lower = text.lowercase()
        val isM3u = lower.contains(".m3u") || lower.contains("type=m3u") ||
            lower.contains("/playlist")
        // Origin (scheme://host:port) of the link.
        val origin = Regex("""^(https?://[^/?#]+)""")
            .find(text)?.groupValues?.get(1).orEmpty()

        if (username.isNotBlank() && password.isNotBlank() &&
            origin.isNotBlank() && !lower.startsWith("streamora://")
        ) {
            // An Xtream get.php link doubles as an M3U playlist;
            // Xtream profile is richer (EPG, VOD info), prefer it.
            return ParsedAccount(
                ProfileType.XTREAM, origin, username, password,
            )
        }
        if (lower.startsWith("streamora://")) {
            val server = param("server").ifBlank { param("host") }
            val m3u = param("m3u").ifBlank { param("url") }
            return when {
                m3u.isNotBlank() -> ParsedAccount(
                    ProfileType.M3U, m3uUrl = m3u,
                    name = param("name"),
                )
                server.isNotBlank() && username.isNotBlank() ->
                    ParsedAccount(
                        ProfileType.XTREAM,
                        if (server.startsWith("http")) server
                        else "http://$server",
                        username, password, name = param("name"),
                    )
                else -> null
            }
        }
        if (isM3u && origin.isNotBlank()) {
            return ParsedAccount(ProfileType.M3U, m3uUrl = text)
        }
        return null
    }

    // ---------------- Diagnostics export ----------------

    /**
     * Shareable diagnostics text. Contains NO credentials, stream
     * URLs, profile names or titles — counts and versions only.
     */
    fun diagnosticsReport(
        appVersion: String,
        androidSdk: Int,
        deviceModel: String,
        profileCount: Int,
        activeProfileType: String,
        catalogCounts: Triple<Int, Int, Int>,
        catalogFetchedAtMs: Long,
        settingsSummary: Map<String, String>,
        cacheBytes: Long,
        nowMs: Long,
    ): String = buildString {
        appendLine("Streamora diagnostics")
        appendLine("Generated: ${LocalTimestamp.format(nowMs)}")
        appendLine("App version: $appVersion")
        appendLine("Android SDK: $androidSdk")
        appendLine("Device: $deviceModel")
        appendLine("Profiles: $profileCount (active type: " +
            activeProfileType.ifBlank { "none" } + ")")
        appendLine(
            "Catalog: ${catalogCounts.first} live, " +
                "${catalogCounts.second} movies, " +
                "${catalogCounts.third} series"
        )
        appendLine(
            "Catalog fetched: " + if (catalogFetchedAtMs > 0) {
                LocalTimestamp.format(catalogFetchedAtMs)
            } else "never"
        )
        appendLine("Catalog cache: ${cacheBytes / 1024} KB")
        appendLine("Settings:")
        settingsSummary.toSortedMap().forEach { (key, value) ->
            appendLine("  $key = $value")
        }
        appendLine("No credentials, URLs or titles are included.")
    }

    // ---------------- Frame-rate matching ----------------

    /**
     * Best display refresh rate for [fps] from [supported]: an exact
     * multiple (24->120/72/48/24, 25->100/50, 30->120/60…) closest
     * to the panel max without exceeding it; falls back to the
     * supported rate nearest a multiple. 0 when fps unknown.
     */
    fun bestRefreshForFps(fps: Float, supported: List<Float>): Float {
        if (fps <= 0f || supported.isEmpty()) return 0f
        val rates = supported.filter { it > 0f }.distinct().sorted()
        if (rates.isEmpty()) return 0f
        fun isMultiple(rate: Float): Boolean {
            val ratio = rate / fps
            return abs(ratio - ratio.roundToInt()) < 0.03f &&
                ratio.roundToInt() >= 1
        }
        val multiples = rates.filter { isMultiple(it) }
        if (multiples.isNotEmpty()) return multiples.max()
        // Nearest to any multiple, preferring the higher rate.
        return rates.minWithOrNull(
            compareBy<Float> { rate ->
                val ratio = rate / fps
                abs(ratio - ratio.roundToInt().coerceAtLeast(1))
            }.thenByDescending { it }
        ) ?: 0f
    }

    // ---------------- Player extras ----------------

    /** Horizontal swipe-seek: full-width swipe = ±[fullSwipeSeconds]. */
    fun swipeSeekDeltaMs(
        dragPx: Float,
        widthPx: Float,
        fullSwipeSeconds: Int = 90,
    ): Long {
        if (widthPx <= 0f) return 0L
        val fraction = (dragPx / widthPx).coerceIn(-1f, 1f)
        return (fraction * fullSwipeSeconds * 1000f).toLong()
    }

    /** Pinch zoom clamp (1x = fit, max 3x). */
    fun pinchZoom(current: Float, zoomChange: Float): Float =
        (current * zoomChange).coerceIn(1f, 3f)

    /** Pan clamp so a zoomed picture cannot leave the screen. */
    fun pinchPan(current: Float, panChange: Float, sizePx: Float,
                 zoom: Float): Float {
        val maxPan = (sizePx * (zoom - 1f) / 2f).coerceAtLeast(0f)
        return (current + panChange).coerceIn(-maxPan, maxPan)
    }

    /** Long-press speed: 2x while held, restore previous after. */
    fun longPressSpeed(held: Boolean, previousSpeed: Float): Float =
        if (held) 2f else previousSpeed

    /** Sleep-at-end-of-episode: pause instead of auto-next. */
    fun sleepAtEndApplies(
        sleepAtEpisodeEnd: Boolean,
        hasNextEpisode: Boolean,
        isLive: Boolean,
    ): Boolean = sleepAtEpisodeEnd && !isLive

    /** Video quality label for the picker ("1080p · 8.0 Mbps"). */
    fun qualityLabel(
        width: Int, height: Int, bitrate: Int, frameRate: Float,
    ): String {
        val res = when {
            height >= 2160 -> "2160p (4K)"
            height >= 1440 -> "1440p"
            height >= 1080 -> "1080p"
            height >= 720 -> "720p"
            height >= 480 -> "480p"
            height > 0 -> "${height}p"
            width > 0 -> "${width}px wide"
            else -> "Unknown"
        }
        val parts = ArrayList<String>()
        parts += res
        if (width > 0 && height > 0) parts += "${width}×$height"
        if (frameRate > 0f) {
            parts += "${frameRate.roundToInt()} fps"
        }
        if (bitrate > 0) {
            parts += "%.1f Mbps".format(
                java.util.Locale.US, bitrate / 1_000_000f,
            )
        }
        return parts.joinToString(" · ")
    }

    /** Dialogue boost gain in millibels for LoudnessEnhancer. */
    const val DIALOGUE_BOOST_MB = 350

    // ---------------- Localization / accessibility ----------------

    /** (code, label) app-language options; "" = follow system. */
    val APP_LANGUAGES = listOf(
        "" to "System default",
        "en" to "English",
        "ar" to "العربية (Arabic)",
    )
}
