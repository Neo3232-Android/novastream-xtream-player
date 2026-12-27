package com.neo.novastream.data

/**
 * In-player live channel drawer filtering (Batch B). Pure Kotlin,
 * unit-tested, and meant to run on Dispatchers.Default: a live
 * catalog can hold thousands of channels and filtering/scoring it
 * on the main thread while video plays is exactly how a drawer
 * would stutter. The UI debounces keystrokes, calls [filter]
 * off-main, and renders the capped result in a LazyColumn with
 * fixed-height rows.
 */
object ChannelDrawer {

    enum class Tab { ALL, FAVORITES, RECENT }

    /** Hard cap on rendered rows; search/category narrows further. */
    const val MAX_ROWS = 400

    data class Result(
        val channels: List<StreamItem>,
        /** Matches before the [MAX_ROWS] cap (for the footer hint). */
        val totalMatches: Int,
    )

    /**
     * Filter [channels] (already visibility-filtered by the caller:
     * parental/hidden rules are applied before the drawer ever sees
     * the list) by tab, category and search text.
     *
     * Order: RECENT keeps history order, FAVORITES keeps catalog
     * order, ALL keeps catalog order; a search re-ranks by the
     * app's smart-match score (typo/Arabic tolerant) within the
     * tab/category pool.
     */
    fun filter(
        channels: List<StreamItem>,
        tab: Tab,
        categoryId: String?,
        query: String,
        favoriteIds: Set<String>,
        recentIds: List<String>,
        limit: Int = MAX_ROWS,
    ): Result {
        val byId = if (tab == Tab.RECENT) {
            channels.associateBy { it.id }
        } else {
            emptyMap()
        }
        var pool: List<StreamItem> = when (tab) {
            Tab.ALL -> channels
            Tab.FAVORITES -> channels.filter { it.id in favoriteIds }
            Tab.RECENT -> recentIds.mapNotNull { byId[it] }
                .distinctBy { it.id }
        }
        if (!categoryId.isNullOrBlank()) {
            pool = pool.filter { it.belongsToCategory(categoryId) }
        }
        val trimmed = query.trim()
        if (trimmed.isNotBlank()) {
            val scored = ArrayList<Pair<StreamItem, Double>>(pool.size)
            for (item in pool) {
                val score = CatalogQuery.smartMatchScore(trimmed, item.name)
                    ?: continue
                scored.add(item to score)
            }
            scored.sortWith(
                compareByDescending<Pair<StreamItem, Double>> { it.second }
                    .thenBy { it.first.name.lowercase() },
            )
            pool = scored.map { it.first }
        }
        return Result(
            channels = pool.take(limit.coerceAtLeast(1)),
            totalMatches = pool.size,
        )
    }

    /**
     * Categories that actually have visible channels, in catalog
     * category order, with counts for the chip labels. Computed
     * once per drawer open (off-main), never per keystroke.
     */
    fun categoriesWithCounts(
        channels: List<StreamItem>,
        categories: List<Category>,
    ): List<Pair<Category, Int>> {
        if (channels.isEmpty()) return emptyList()
        val counts = HashMap<String, Int>()
        for (item in channels) {
            counts[item.categoryId] = (counts[item.categoryId] ?: 0) + 1
        }
        val known = categories
            .filter { (counts[it.id] ?: 0) > 0 }
            .map { it to (counts[it.id] ?: 0) }
        val knownIds = known.mapTo(HashSet()) { it.first.id }
        // M3U groups / uncategorised buckets the category list
        // somehow missed still get a chip under their raw id.
        val extra = counts.entries
            .filter { it.key.isNotBlank() && it.key !in knownIds }
            .sortedBy { it.key.lowercase() }
            .map { (id, count) ->
                Category(id, id, ContentType.LIVE) to count
            }
        return known + extra
    }
}
