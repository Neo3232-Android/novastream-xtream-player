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

    // ---- v1.2.0 feature logic (pure, unit-tested) ----

    private val yearRegex = Regex("""(19|20)\d{2}""")

    /** Year from release date, else a year embedded in the title ("Movie 2024"). */
    fun yearOf(item: StreamItem): Int? {
        yearRegex.find(item.releaseDate)?.value?.toIntOrNull()?.let { return it }
        return yearRegex.findAll(item.name).lastOrNull()?.value?.toIntOrNull()
    }

    fun searchFiltered(
        items: List<StreamItem>,
        query: String,
        hideAdult: Boolean,
        minRating: Double = 0.0,
        year: Int? = null,
    ): List<StreamItem> {
        val q = query.trim()
        return items.filter { item ->
            (!hideAdult || !AdultFilter.isAdult(item.name)) &&
                (q.isEmpty() || item.name.contains(q, ignoreCase = true)) &&
                normalizeRating(item.rating) >= minRating &&
                (year == null || yearOf(item) == year)
        }
    }

    /** Recently added across movies+series (single sort of pre-filtered pool, off-main). */
    fun recentlyAdded(catalog: Catalog, hideAdult: Boolean, limit: Int = 20): List<StreamItem> =
        (catalog.vod.asSequence() + catalog.series.asSequence())
            .filter { it.added > 0 && (!hideAdult || !AdultFilter.isAdult(it.name)) }
            .sortedByDescending { it.added }
            .take(limit)
            .toList()

    fun topRated(catalog: Catalog, hideAdult: Boolean, limit: Int = 20): List<StreamItem> =
        (catalog.vod.asSequence() + catalog.series.asSequence())
            .filter { normalizeRating(it.rating) > 0 && (!hideAdult || !AdultFilter.isAdult(it.name)) }
            .sortedByDescending { normalizeRating(it.rating) }
            .take(limit)
            .toList()

    /** Similar titles: same category first, then shared genre/cast words, then rating. */
    fun similar(item: StreamItem, pool: List<StreamItem>, limit: Int = 12): List<StreamItem> {
        fun words(text: String) = text.lowercase()
            .split(Regex("[^a-z0-9]+")).filter { it.length > 2 }.toSet()
        val genreWords = words(item.genre)
        val castWords = words(item.cast)
        return pool.asSequence()
            .filter { it.id != item.id && it.type == item.type }
            .map { candidate ->
                var score = 0
                if (candidate.categoryId.isNotBlank() && candidate.categoryId == item.categoryId) score += 4
                score += words(candidate.genre).intersect(genreWords).size * 2
                score += words(candidate.cast).intersect(castWords).size * 3
                candidate to score
            }
            .filter { it.second > 0 }
            .sortedWith(
                compareByDescending<Pair<StreamItem, Int>> { it.second }
                    .thenByDescending { normalizeRating(it.first.rating) }
            )
            .take(limit)
            .map { it.first }
            .toList()
    }

    /** Deterministic shuffle pick (seeded so it is unit-testable). */
    fun shufflePick(
        catalog: Catalog,
        hideAdult: Boolean,
        seed: Long,
        type: ContentType? = null,
    ): StreamItem? {
        val pool = when (type) {
            ContentType.LIVE -> catalog.live
            ContentType.VOD -> catalog.vod
            ContentType.SERIES -> catalog.series
            null -> catalog.vod + catalog.series + catalog.live
        }.filter { !hideAdult || !AdultFilter.isAdult(it.name) }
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

    fun toggleGroupItem(groups: List<FavGroup>, groupId: String, itemKey: String): List<FavGroup> =
        groups.map { group ->
            if (group.id != groupId) group
            else if (itemKey in group.itemKeys) group.copy(itemKeys = group.itemKeys - itemKey)
            else group.copy(itemKeys = group.itemKeys + itemKey)
        }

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

    enum class RefreshAction { NONE, LOADING_SCREEN, BACKGROUND, DEFER_UNTIL_PLAYER_EXIT }

    /**
     * What to do when a refresh is (or isn't) due:
     * manual -> loading screen; due at launch -> loading screen;
     * due while watching -> defer (never interrupt playback);
     * due while browsing -> quiet background update.
     */
    fun refreshAction(
        due: Boolean,
        watching: Boolean,
        manual: Boolean,
        atLaunch: Boolean,
    ): RefreshAction = when {
        manual -> RefreshAction.LOADING_SCREEN
        !due -> RefreshAction.NONE
        watching -> RefreshAction.DEFER_UNTIL_PLAYER_EXIT
        atLaunch -> RefreshAction.LOADING_SCREEN
        else -> RefreshAction.BACKGROUND
    }
}
