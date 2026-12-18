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
            "name" -> compareBy<StreamItem> { it.name.lowercase() }
            "rating" -> compareByDescending<StreamItem> { it.rating }
                .thenBy { it.name.lowercase() }
            "year" -> compareByDescending<StreamItem> {
                it.releaseDate.take(4).toIntOrNull() ?: 0
            }.thenBy { it.name.lowercase() }
            else -> compareByDescending<StreamItem> {
                addedAtByKey["${it.type}_${it.id}"] ?: it.added
            }.thenBy { it.name.lowercase() }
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
        "recent" to "Recently watched",
        "recommended" to "Recommended for you",
        "recentAdded" to "Recently Added",
        "topRated" to "Top Rated",
        "top10" to "Top 10 today",
        "smart" to "Smart collections",
        "spotlight" to "Spotlight",
    )

    /** Discovery rows whose relative order the user can change. */
    val HOME_DISCOVERY_ROWS = listOf(
        "recommended", "recentAdded", "topRated", "top10", "smart",
        "spotlight",
    )

    /** Saved order sanitised: known discovery ids first (saved
     *  order), then any missing ones in default order. */
    fun homeDiscoveryOrder(saved: List<String>): List<String> {
        val known = saved.filter { it in HOME_DISCOVERY_ROWS }.distinct()
        return known + HOME_DISCOVERY_ROWS.filter { it !in known }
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

    /** Top 10 today: Featured/trending first, then top rated,
     *  de-duplicated by type+id and by normalised title. */
    fun top10(
        featured: List<StreamItem>,
        topRated: List<StreamItem>,
    ): List<StreamItem> {
        val seenKeys = HashSet<String>()
        val seenTitles = HashSet<String>()
        val out = ArrayList<StreamItem>(10)
        for (item in featured + topRated) {
            if (item.type == ContentType.LIVE) continue
            val key = "${item.type}_${item.id}"
            val title = cleanTitle(item.name).lowercase()
                .replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
            if (key in seenKeys || title in seenTitles) continue
            seenKeys += key
            seenTitles += title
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
        .replace(Regex("\\(\\d{4}\\)"), " ")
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
    private val franchiseYear = Regex("\\b(19|20)\\d{2}\\b")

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

    /** Cast/director surnames, for confirming a franchise match. */
    private fun peopleSurnames(item: StreamItem): Set<String> {
        val names = item.castMembers.map { it.name } +
            CatalogQuery.parseCastNames(item.cast) +
            CatalogQuery.parseCastNames(item.director)
        return names.mapNotNull { name ->
            name.trim().split(Regex("\\s+")).lastOrNull()
                ?.lowercase()?.filter { it.isLetter() }
                ?.takeIf { it.length >= 3 }
        }.toSet()
    }

    /**
     * Complete same-franchise row from the WHOLE catalog pool
     * (v1.2.143: it used to filter only the ~18-title similar
     * list, so Fast X showed a single franchise entry).
     *
     * Smart matching, still one bounded off-main pass:
     * 1. Cheap prefilter — a candidate's name must contain the
     *    seed's first core token (or the lead actor's surname,
     *    which rescues entries like "F9"); only those get
     *    tokenized, so a 32k pool stays fast.
     * 2. Prefix match on core tokens ("john wick" sequels,
     *    "avengers" entries). A single short/generic seed token
     *    ("fast") needs confirmation — exact core ("Fast Five"),
     *    a distinctive companion token repeated by distinct
     *    titles ("fast furious"), the lead returning, or 2+
     *    shared people — so "Fast Food" / "Fast Charlie" never
     *    join the Fast franchise. Copies count once, so duplicate
     *    copies cannot invent a companion token.
     * 3. Expansion tokens: distinctive words shared by 2+
     *    CONFIRMED distinct entries ("furious") pull in siblings
     *    whose core lost the seed token ("Furious 7", "The Fate
     *    of the Furious") only when cast proves it or the title
     *    pattern is expansion + generic words. Another
     *    distinctive name word is a different franchise.
     * 4. Cast rescue: 3+ shared cast/director surnames plus a
     *    shared genre ("F9" with the Fast cast).
     * Copies collapse to the best version (FHD first), the seed
     * title itself is excluded, order is year ascending so a
     * franchise reads in release order.
     */
    fun franchiseTitles(
        item: StreamItem,
        pool: List<StreamItem>,
        hideAdult: Boolean = false,
        hiddenKeys: Set<String> = emptySet(),
    ): List<StreamItem> {
        if (item.type == ContentType.LIVE || pool.isEmpty()) {
            return emptyList()
        }
        val seed = franchiseTokens(item.name)
        if (seed.isEmpty()) return emptyList()
        val seedYear = CatalogQuery.yearOf(item)
        val seedPeople = peopleSurnames(item)
        val leadSurname = (item.castMembers.firstOrNull()?.name
            ?: CatalogQuery.parseCastNames(item.cast).firstOrNull())
            ?.trim()?.split(Regex("\\s+"))?.lastOrNull()
            ?.lowercase()?.filter { it.isLetter() }
            ?.takeIf { it.length >= 3 }
        val seedGenres = CatalogQuery.splitGenres(item.genre)
            .map { it.lowercase() }.toSet()

        class Candidate(
            val item: StreamItem,
            val core: List<String>,
            val people: Set<String>,
            val fullTokens: List<String>,
        ) {
            val sharedPeople: Int get() = people.intersect(seedPeople).size
        }

        fun visible(candidate: StreamItem): Boolean =
            candidate.type != ContentType.LIVE &&
                !(candidate.id == item.id &&
                    candidate.type == item.type) &&
                Visibility.isVisible(candidate, hideAdult, hiddenKeys)

        // Pass 1: prefiltered candidates. Name hit on the seed
        // token, OR any returning cast/director surname (renamed
        // sequels / spin-offs whose title lost the seed word must
        // still be found — completeness, Mohammed: every server
        // franchise title, none missing). One alternation regex
        // over the short cast string keeps the 32k scan cheap.
        val firstToken = seed.first()
        val surnamePattern = seedPeople
            .filter { it.length >= 4 }
            .takeIf { it.isNotEmpty() }
            ?.joinToString("|") { Regex.escape(it) }
            ?.let { Regex(it, RegexOption.IGNORE_CASE) }
        val prefix = ArrayList<Candidate>()
        val castOnly = ArrayList<Candidate>()
        for (candidate in pool) {
            if (!visible(candidate)) continue
            val nameHit = candidate.name.contains(
                firstToken, ignoreCase = true,
            )
            val castHit = surnamePattern != null &&
                (surnamePattern.containsMatchIn(candidate.cast) ||
                    surnamePattern.containsMatchIn(candidate.director))
            if (!nameHit && !castHit) continue
            val core = franchiseTokens(candidate.name)
            if (core.isEmpty()) continue
            val entry = Candidate(
                candidate, core,
                if (seedPeople.isEmpty()) emptySet()
                else peopleSurnames(candidate),
                allTitleTokens(candidate.name),
            )
            val isPrefix = core.take(seed.size) == seed ||
                seed.take(core.size) == core
            when {
                isPrefix -> prefix += entry
                // Renamed sequel: cast hit, or the seed word is
                // in the subtitle ("F9: The Fast Saga") even
                // though the core lost it.
                castHit || firstToken in entry.fullTokens ->
                    castOnly += entry
            }
        }
        if (prefix.isEmpty() && castOnly.isEmpty()) return emptyList()

        // Distinctive extra tokens repeated by DISTINCT prefix
        // titles (copies of one title count once). This is the
        // key precision guard: two copies of "Fast Charlie" must
        // not invent a "charlie" franchise token that then pulls
        // in "Ben & Charlie" / "Charlie's Angels", while the many
        // distinct "Fast & Furious" titles legitimately establish
        // "furious" even on a panel with no cast data.
        fun distinctKey(entry: Candidate): String =
            entry.core.joinToString(" ") + "|" +
                (CatalogQuery.yearOf(entry.item)?.toString() ?: "")
        val distinctPrefix = prefix.distinctBy(::distinctKey)
        val repeatedTokens = HashMap<String, Int>()
        for (entry in distinctPrefix) {
            for (token in entry.core.toSet()) {
                if (token !in seed && token.length >= 5 &&
                    token !in franchiseGeneric
                ) {
                    repeatedTokens[token] =
                        (repeatedTokens[token] ?: 0) + 1
                }
            }
        }
        val repeated = repeatedTokens.filterValues { it >= 2 }.keys

        val confirmedPrefix = ArrayList<Candidate>()
        for (entry in prefix) {
            // Cast disjointness only disproves a single-token
            // seed. A multi-token prefix ("fast furious") is
            // proof even for prequels with a different cast —
            // opening Hobbs & Shaw must still find Fast 1.
            val castDisproves = seed.size == 1 &&
                seedPeople.isNotEmpty() &&
                entry.people.isNotEmpty() &&
                entry.sharedPeople == 0 &&
                entry.core != seed &&
                entry.core.none { it in repeated }
            val confirmed = !castDisproves && when {
                // Exact core: "Fast Five" -> [fast] == seed.
                entry.core == seed -> true
                // Repeated distinctive companion token across
                // distinct titles: "fast furious".
                entry.core.any { it in repeated } -> true
                // Strong cast proof. One shared surname is too
                // weak (common surnames collide); the seed lead
                // returning, or 2+ shared people, is proof.
                leadSurname != null &&
                    leadSurname in entry.people -> true
                entry.sharedPeople >= 2 -> true
                // Multi-token seed, or a long non-generic single
                // token, is specific enough on its own. A short
                // or generic seed ("fast", "dark", "love") is
                // not: it needs one of the proofs above.
                seed.size >= 2 -> true
                firstToken.length >= 4 &&
                    firstToken !in franchiseGeneric -> true
                else -> false
            }
            if (confirmed) confirmedPrefix += entry
        }
        val matched = confirmedPrefix.mapTo(ArrayList()) { it.item }

        // Expansion tokens come ONLY from confirmed distinct
        // titles, never from every prefix lookalike.
        val expansionCounts = HashMap<String, Int>()
        for (entry in confirmedPrefix.distinctBy(::distinctKey)) {
            for (token in entry.core.toSet()) {
                if (token !in seed && token.length >= 5 &&
                    token !in franchiseGeneric
                ) {
                    expansionCounts[token] =
                        (expansionCounts[token] ?: 0) + 1
                }
            }
        }
        val expansion = expansionCounts.filterValues { it >= 2 }.keys

        // Pass 2: expansion siblings ("Furious 7"). Sibling
        // tokens are confirmed expansion tokens plus the seed's
        // own later tokens, so opening "Fast & Furious Presents:
        // Hobbs & Shaw" (seed [fast, furious]) still finds
        // "Furious 7" / "The Fate of the Furious".
        val siblingTokens = expansion + seed.drop(1).filter {
            it.length >= 5 && it !in franchiseGeneric
        }
        if (siblingTokens.isNotEmpty()) {
            val already = matched.mapTo(HashSet()) {
                "${it.type}_${it.id}"
            }
            for (candidate in pool) {
                if (!visible(candidate)) continue
                if ("${candidate.type}_${candidate.id}" in already) {
                    continue
                }
                if (siblingTokens.none {
                        candidate.name.contains(it, ignoreCase = true)
                    }
                ) continue
                val core = franchiseTokens(candidate.name)
                if (core.none { it in siblingTokens }) continue
                val people = if (seedPeople.isEmpty()) {
                    emptySet()
                } else {
                    peopleSurnames(candidate)
                }
                val sharedPeople = people.intersect(seedPeople).size
                // Without cast proof, an expansion sibling must
                // look like one: the sibling token plus only
                // generic/stop words ("Furious 7" -> [furious],
                // "The Fate of the Furious" -> [fate, furious]).
                // Another distinctive name word ("Ben & Charlie",
                // "Charlie's Angels") is a different franchise
                // unless cast actually proves otherwise. A clean
                // pattern on a seed token also survives disjoint
                // cast (spin-off seed, mainline sibling).
                val patternOk = core.all {
                    it in siblingTokens || it in franchiseGeneric ||
                        it in franchiseStop
                }
                if (sharedPeople == 0 && !patternOk) continue
                if (seedPeople.isNotEmpty() && people.isNotEmpty() &&
                    sharedPeople == 0 && !patternOk
                ) continue
                matched += candidate
            }
        }

        // Cast rescue: renamed sequels / spin-offs ("F9",
        // "Hobbs & Shaw", "Furious 7" from a Hobbs seed). Any
        // returning surname surfaced the candidate; inclusion
        // needs genre agreement plus one of: heavy overlap,
        // 2+ returning people on a short/seed-sharing title,
        // the lead returning on a seed-sharing/abbreviated
        // title ("F9"), or the seed word in the subtitle.
        // Same ensemble alone on a long unrelated title is not
        // a franchise (actors make other films together).
        for (entry in castOnly) {
            val genres = CatalogQuery.splitGenres(entry.item.genre)
                .map { it.lowercase() }.toSet()
            if (seedGenres.isNotEmpty() && genres.isNotEmpty() &&
                genres.intersect(seedGenres).isEmpty()
            ) continue
            val coreShares = entry.core.any {
                it in seed || it in expansion
            }
            val fullShares = entry.fullTokens.any {
                it in seed || it in expansion
            }
            val abbreviated = entry.core.size == 1 &&
                entry.core.first().length in 2..4 &&
                entry.core.first().first() == firstToken.first() &&
                entry.core.first().any { it.isDigit() }
            val leadReturns = leadSurname != null &&
                leadSurname in entry.people
            val include = when {
                entry.sharedPeople >= 4 -> true
                entry.sharedPeople >= 3 &&
                    (coreShares || entry.core.size <= 2) -> true
                entry.sharedPeople >= 2 &&
                    (coreShares || fullShares ||
                        entry.core.size <= 3) -> true
                leadReturns &&
                    (coreShares || fullShares || abbreviated) -> true
                entry.sharedPeople >= 1 && fullShares &&
                    entry.core.size <= 3 -> true
                else -> false
            }
            if (include) matched += entry.item
        }

        // Franchise-cast rescue: renamed entries that share no
        // cast with the SEED title but share the franchise
        // ensemble ("F9" opened from Hobbs & Shaw; a standalone
        // "Hobbs & Shaw" opened from Fast X). People union comes
        // from already-confirmed titles only.
        if (matched.isNotEmpty()) {
            val franchisePeople = HashSet(seedPeople)
            for (entry in matched.distinctBy { "${it.type}_${it.id}" }) {
                franchisePeople += peopleSurnames(entry)
            }
            val franchisePattern = franchisePeople
                .filter { it.length >= 4 }
                .takeIf { it.isNotEmpty() }
                ?.joinToString("|") { Regex.escape(it) }
                ?.let { Regex(it, RegexOption.IGNORE_CASE) }
            if (franchisePattern != null) {
                val already = matched.mapTo(HashSet()) {
                    "${it.type}_${it.id}"
                }
                for (candidate in pool) {
                    if (!visible(candidate)) continue
                    if ("${candidate.type}_${candidate.id}" in already) {
                        continue
                    }
                    if (!franchisePattern.containsMatchIn(candidate.cast) &&
                        !franchisePattern.containsMatchIn(
                            candidate.director,
                        )
                    ) continue
                    val genres = CatalogQuery
                        .splitGenres(candidate.genre)
                        .map { it.lowercase() }.toSet()
                    if (seedGenres.isNotEmpty() &&
                        genres.isNotEmpty() &&
                        genres.intersect(seedGenres).isEmpty()
                    ) continue
                    val core = franchiseTokens(candidate.name)
                    if (core.isEmpty()) continue
                    val full = allTitleTokens(candidate.name)
                    val shared = peopleSurnames(candidate)
                        .intersect(franchisePeople).size
                    val shares = core.any {
                        it in seed || it in siblingTokens
                    } || full.any {
                        it in seed || it in siblingTokens
                    }
                    val abbreviated = core.size == 1 &&
                        core.first().length in 2..4 &&
                        core.first().first() == firstToken.first() &&
                        core.first().any { it.isDigit() }
                    val include = when {
                        shared >= 5 -> true
                        shared >= 3 &&
                            (shares || core.size <= 2 ||
                                abbreviated) -> true
                        shared >= 2 &&
                            (shares || abbreviated ||
                                core.size <= 2) -> true
                        else -> false
                    }
                    if (include) matched += candidate
                }
            }
        }
        if (matched.isEmpty()) return emptyList()

        // One card per title (best copy), seed title excluded,
        // release order.
        return Discovery.groupVersions(matched)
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
                }.thenBy { it.name.lowercase() }
            )
            .take(100)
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
        appendLine("Generated: ${java.util.Date(nowMs)}")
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
                java.util.Date(catalogFetchedAtMs).toString()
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
