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

    fun filterAndSort(
        items: List<StreamItem>,
        categoryId: String?,
        query: String,
        sort: SortMode,
        hideAdult: Boolean,
    ): List<StreamItem> {
        val q = query.trim()
        val filtered = items.filter { item ->
            (categoryId == null || item.categoryId == categoryId) &&
                (!hideAdult || !AdultFilter.isAdult(item.name)) &&
                (q.isEmpty() || item.name.contains(q, ignoreCase = true))
        }
        return when (sort) {
            SortMode.NAME -> filtered.sortedBy { it.name.lowercase() }
            SortMode.RECENT -> filtered.sortedByDescending { it.added }
            SortMode.RATING -> filtered.sortedByDescending { normalizeRating(it.rating) }
        }
    }

    fun search(items: List<StreamItem>, query: String, hideAdult: Boolean): List<StreamItem> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        return items.filter {
            (!hideAdult || !AdultFilter.isAdult(it.name)) &&
                it.name.contains(q, ignoreCase = true)
        }
    }

    /** Top-rated hero picks without sorting the whole catalog: single pass top-5. */
    fun heroItems(catalog: Catalog, hideAdult: Boolean): List<StreamItem> {
        val top = ArrayList<StreamItem>(6)
        fun consider(item: StreamItem) {
            if (hideAdult && AdultFilter.isAdult(item.name)) return
            val r = normalizeRating(item.rating)
            if (r <= 0.0) return
            var i = top.indexOfFirst { normalizeRating(it.rating) < r }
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
            .filter { !hideAdult || !AdultFilter.isAdult(it.name) }
            .take(5)
    }

    fun visibleCounts(catalog: Catalog, hideAdult: Boolean): Triple<Int, Int, Int> {
        if (!hideAdult) return Triple(catalog.live.size, catalog.vod.size, catalog.series.size)
        fun count(items: List<StreamItem>) = items.count { !AdultFilter.isAdult(it.name) }
        return Triple(count(catalog.live), count(catalog.vod), count(catalog.series))
    }

    fun itemIndex(catalog: Catalog): Map<String, StreamItem> {
        val map = HashMap<String, StreamItem>(catalog.live.size + catalog.vod.size + catalog.series.size)
        catalog.live.forEach { map["${ContentType.LIVE}_${it.id}"] = it }
        catalog.vod.forEach { map["${ContentType.VOD}_${it.id}"] = it }
        catalog.series.forEach { map["${ContentType.SERIES}_${it.id}"] = it }
        return map
    }
}
