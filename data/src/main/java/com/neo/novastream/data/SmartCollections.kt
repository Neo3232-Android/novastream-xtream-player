package com.neo.novastream.data

/**
 * Smart collections (v1.2.63): automatic Home rows built from catalog
 * metadata only. Bounded single pass, computed off-main and cached by
 * the caller per catalog version — never during scroll composition.
 * Duplicate copies of one title collapse to a single card, preferring
 * FHD and never 4K when a lighter copy exists (Mohammed's rule).
 */
object SmartCollections {

    @androidx.compose.runtime.Immutable
    data class Collection(val title: String, val items: List<StreamItem>)

    private const val MAX_ROWS = 8
    private const val MAX_ITEMS = 20
    private const val MIN_ITEMS = 8

    /**
     * A title may appear in at most this many Home rows total
     * (main rows passed in as already-shown counts + smart rows).
     * Mohammed, 2026-12-17: "Fight for My Way 2026" sat in row
     * after row (2020s, Drama, Comedy...) — smarter rows spread
     * titles out instead of repeating the newest one everywhere.
     */
    const val MAX_HOME_REPEATS = 2

    /** Shared quality rank (FHD best, 4K last) — see CatalogQuery. */
    fun qualityRank(name: String): Int = CatalogQuery.qualityRank(name)

    // Shared dedupe: remakes (different years) stay separate, a
    // year-less copy still collapses with its dated twin.
    private fun dedupe(items: List<StreamItem>): List<StreamItem> =
        CatalogQuery.dedupeByTitle(items)

    private fun row(
        title: String,
        items: List<StreamItem>,
        sortByRating: Boolean = true,
        shownCounts: MutableMap<String, Int>? = null,
        maxRepeats: Int = MAX_HOME_REPEATS,
    ): Collection? {
        val sorted = dedupe(items)
            .sortedWith(
                if (sortByRating) {
                    compareByDescending<StreamItem> { CatalogQuery.knownRating(it) }
                        .thenByDescending { it.added }
                } else {
                    compareByDescending<StreamItem> { it.added }
                        .thenByDescending { CatalogQuery.knownRating(it) }
                }
            )
        // Repeat cap: prefer titles not already all over Home,
        // backfilling deeper in this row's own pool. Only if the
        // row would fall below MIN_ITEMS do capped titles return,
        // so a small catalog never loses a row entirely.
        val picked = if (shownCounts == null) {
            sorted.take(MAX_ITEMS)
        } else {
            val fresh = sorted.filter {
                (shownCounts[CatalogQuery.homeTitleKey(it)] ?: 0) <
                    maxRepeats
            }
            val chosen = fresh.take(MAX_ITEMS).toMutableList()
            if (chosen.size < MIN_ITEMS) {
                for (item in sorted) {
                    if (chosen.size >= MIN_ITEMS) break
                    if (item !in chosen) chosen.add(item)
                }
            }
            chosen
        }
        if (picked.size < MIN_ITEMS) return null
        if (shownCounts != null) {
            for (item in picked) {
                val key = CatalogQuery.homeTitleKey(item)
                shownCounts[key] = (shownCounts[key] ?: 0) + 1
            }
        }
        return Collection(title, picked)
    }

    /**
     * Clean rows restored from the persisted Home snapshot (built by
     * an older version): collapse quality copies inside each row and
     * drop titles already repeated past the cap, seeded with the
     * main-row counts. Rows left too small are dropped.
     */
    fun limitRepeats(
        rows: List<Collection>,
        alreadyShown: Map<String, Int> = emptyMap(),
    ): List<Collection> {
        val counts = HashMap(alreadyShown)
        val out = ArrayList<Collection>(rows.size)
        for (collection in rows) {
            val picked = dedupe(collection.items).filter { item ->
                (counts[CatalogQuery.homeTitleKey(item)] ?: 0) <
                    MAX_HOME_REPEATS
            }
            if (picked.size >= MIN_ITEMS) {
                for (item in picked) {
                    val key = CatalogQuery.homeTitleKey(item)
                    counts[key] = (counts[key] ?: 0) + 1
                }
                out.add(Collection(collection.title, picked))
            }
        }
        return out
    }

    /** Repeat counts for a set of main Home rows. */
    fun shownCounts(rows: List<List<StreamItem>>): Map<String, Int> {
        val counts = HashMap<String, Int>()
        for (rowItems in rows) {
            for (item in dedupe(rowItems)) {
                val key = CatalogQuery.homeTitleKey(item)
                counts[key] = (counts[key] ?: 0) + 1
            }
        }
        return counts
    }

    private fun isArabicText(text: String): Boolean =
        text.any { it in '\u0600'..'\u06FF' }

    private fun normalized(text: String): String =
        text.lowercase()
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .trim()

    private fun tokens(text: String): Set<String> =
        normalized(text).split(' ').filter { it.isNotBlank() }.toSet()

    private fun hasAny(tokens: Set<String>, vararg words: String): Boolean =
        words.any { it in tokens }

    /**
     * Strict Egyptian/Arabic evidence for the Home row.
     *
     * The old rule accepted ANY Arabic-script category. Provider
     * categories such as "مسلسلات أجنبية مترجمة" (foreign, subtitled
     * series) therefore pulled South Park / Se7en into this row, and a
     * single category-id map also let series categories overwrite VOD
     * categories with the same id. Dubbed/subtitled/foreign markers now
     * veto the row, and acceptance needs explicit origin/category
     * evidence plus, for generic "Arabic" categories, Arabic title or
     * metadata evidence. An explicitly Egyptian/Arab-origin category is
     * enough for a transliterated English title.
     */
    fun isEgyptianArabic(item: StreamItem, category: String): Boolean {
        val categoryTokens = tokens(category)
        val titleTokens = tokens(item.name)
        val allTokens = categoryTokens + titleTokens

        val dubbedOrSubtitled = hasAny(
            allTokens,
            "dubbed", "dub", "subbed", "subtitled", "subtitle", "subtitles",
            "مدبلج", "مدبلجة", "دبلجة", "مترجم", "مترجمة", "ترجمة",
        )
        if (dubbedOrSubtitled) return false

        val foreignMarker = hasAny(
            categoryTokens,
            "foreign", "english", "hollywood", "american", "british",
            "korean", "turkish", "hindi", "bollywood", "spanish",
            "french", "german", "italian", "japanese", "chinese",
            "anime", "أجنبي", "أجنبية", "اجنبي", "اجنبية",
            "أمريكي", "امريكي", "كوري", "تركي", "هندي",
        )

        val egyptianCategory = hasAny(
            categoryTokens,
            "egypt", "egyptian", "مصر", "مصري", "مصرية", "مصريه",
        )
        val arabOriginCategory = hasAny(
            categoryTokens,
            "saudi", "lebanese", "syrian", "jordanian", "palestinian",
            "iraqi", "moroccan", "algerian", "tunisian", "libyan",
            "yemeni", "sudanese", "kuwaiti", "emirati", "qatari",
            "bahraini", "omani", "khaleeji", "gulf",
            "سعودي", "لبناني", "سوري", "أردني", "اردني", "فلسطيني",
            "عراقي", "مغربي", "جزائري", "تونسي", "ليبي", "يمني",
            "سوداني", "كويتي", "إماراتي", "اماراتي", "قطري",
            "بحريني", "عماني", "خليجي",
        )
        if ((egyptianCategory || arabOriginCategory) && !foreignMarker) {
            return true
        }
        if (foreignMarker) return false

        val arabicCategory = hasAny(
            categoryTokens,
            "arabic", "arab", "عربي", "عربية", "عربيه", "العربية",
        )
        val arabicTitle = isArabicText(item.name)
        val arabicMetadata = isArabicText(item.cast) ||
            isArabicText(item.director) || isArabicText(item.genre)
        val contentCategory = hasAny(
            categoryTokens,
            "movie", "movies", "film", "films", "series", "drama",
            "cinema", "tv", "أفلام", "افلام", "فيلم", "مسلسلات",
            "مسلسل", "دراما", "سينما",
        )

        // Generic Arabic category: require Arabic title/metadata too, so
        // foreign titles merely filed under an Arabic label stay out.
        if (arabicCategory && contentCategory &&
            (arabicTitle || arabicMetadata)
        ) {
            return true
        }
        // Arabic title plus Arabic cast/director/genre is strong origin
        // evidence even when the provider category is unhelpful. Title
        // script alone is not enough (translated foreign titles).
        return arabicTitle && arabicMetadata
    }

    /**
     * Search "Arabic" chip: strict Egyptian/Arabic evidence for
     * movies/series (same rule as the Home row, so dubbed/subtitled
     * foreign titles stay out); live channels count when the channel
     * or its category is explicitly Arabic/Egyptian.
     */
    fun isArabic(item: StreamItem, category: String): Boolean {
        if (item.type != ContentType.LIVE) {
            return isEgyptianArabic(item, category)
        }
        val categoryTokens = tokens(category)
        val titleTokens = tokens(item.name)
        val foreignMarker = hasAny(
            categoryTokens,
            "foreign", "english", "hollywood", "american", "british",
            "korean", "turkish", "hindi", "bollywood", "spanish",
            "french", "german", "italian", "japanese", "chinese",
            "anime", "أجنبي", "أجنبية", "اجنبي", "اجنبية",
        )
        if (foreignMarker) return false
        return isArabicText(item.name) || isArabicText(category) ||
            hasAny(
                categoryTokens + titleTokens,
                "arabic", "arab", "egypt", "egyptian",
                "عربي", "عربية", "العربية", "مصر", "مصري", "مصرية",
            )
    }

    fun build(
        catalog: Catalog,
        hideAdult: Boolean,
        hiddenKeys: Set<String> = emptySet(),
        alreadyShown: Map<String, Int> = emptyMap(),
    ): List<Collection> {
        // Category ids are only unique within their content type on
        // Xtream panels; keep VOD and series maps separate so a series
        // category can never relabel a movie (or vice versa).
        val vodCategoryNames = catalog.vodCategories.associate { it.id to it.name }
        val seriesCategoryNames =
            catalog.seriesCategories.associate { it.id to it.name }

        val pool = ArrayList<StreamItem>(catalog.vod.size + catalog.series.size)
        for (item in catalog.vod) {
            if (Visibility.isVisible(item, hideAdult, hiddenKeys)) pool.add(item)
        }
        for (item in catalog.series) {
            if (Visibility.isVisible(item, hideAdult, hiddenKeys)) pool.add(item)
        }
        if (pool.size < MIN_ITEMS) return emptyList()

        val egyptianArabic = ArrayList<StreamItem>()
        val highlyRated = ArrayList<StreamItem>()
        val decades = HashMap<Int, MutableList<StreamItem>>()
        val genres = HashMap<String, MutableList<StreamItem>>()
        val genreLabels = linkedMapOf(
            "action" to "Action Picks",
            "drama" to "Drama Picks",
            "comedy" to "Comedy Picks",
            "science fiction" to "Sci-Fi Picks",
            "animation" to "Animation Picks",
            "family" to "Family Picks",
            "thriller" to "Thriller Picks",
            "horror" to "Horror Picks",
            "romance" to "Romance Picks",
            "crime" to "Crime Picks",
        )

        for (item in pool) {
            val category = when (item.type) {
                ContentType.SERIES -> seriesCategoryNames[item.categoryId]
                else -> vodCategoryNames[item.categoryId]
            }.orEmpty()
            if (isEgyptianArabic(item, category)) {
                egyptianArabic.add(item)
            }
            if (CatalogQuery.knownRating(item) >= 7.5) highlyRated.add(item)
            CatalogQuery.yearOf(item)?.let { year ->
                val decade = (year / 10) * 10
                if (decade in 1970..2020) {
                    decades.getOrPut(decade) { ArrayList() }.add(item)
                }
            }
            val keys = CatalogQuery.genreKeysInText(item.genre) +
                CatalogQuery.genreKeysInText(category)
            for (key in keys) {
                if (key in genreLabels) {
                    genres.getOrPut(key) { ArrayList() }.add(item)
                }
            }
        }

        val rows = ArrayList<Collection>()
        val shownCounts = HashMap(alreadyShown)
        row("Egyptian & Arabic", egyptianArabic, shownCounts = shownCounts)
            ?.let(rows::add)
        // Differentiate from Top Rated (Mohammed: mostly
        // same shows): Highly Rated is newest 7.5+ first
        // and excludes anything already shown in a main
        // Home row (maxRepeats 1), backfilling deeper in
        // its own pool instead of repeating Top Rated.
        row(
            "Highly Rated 7.5+", highlyRated,
            sortByRating = false,
            shownCounts = shownCounts, maxRepeats = 1,
        )?.let(rows::add)
        // Newest decades first, but cap decade rows so genres still show.
        var decadeRows = 0
        for (decade in listOf(2020, 2010, 2000, 1990, 1980, 1970)) {
            if (decadeRows >= 3 || rows.size >= MAX_ROWS) break
            val items = decades[decade] ?: continue
            row("${decade}s Collection", items, shownCounts = shownCounts)?.let {
                rows.add(it)
                decadeRows++
            }
        }
        // Biggest genre collections first.
        val genreOrder = genres.entries
            .sortedByDescending { it.value.size }
            .map { it.key }
        for (key in genreOrder) {
            if (rows.size >= MAX_ROWS) break
            row(
                genreLabels.getValue(key), genres.getValue(key),
                shownCounts = shownCounts,
            )?.let(rows::add)
        }
        return rows.take(MAX_ROWS)
    }
}
