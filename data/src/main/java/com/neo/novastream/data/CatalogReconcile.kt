package com.neo.novastream.data

/**
 * Reconciles persisted Home/Featured/saved-row references with the
 * catalog that is current NOW (v1.2.225).
 *
 * Provider panels remove and re-upload titles under a NEW stream id.
 * The old code trusted the persisted StreamItem / itemId forever:
 * Featured kept painting (and playing) the removed Avengers:
 * Doomsday copy while Movies already had the working re-upload,
 * because cachedHero had no catalog validation and same-day
 * Featured never rematched after a refresh.
 *
 * Rules, in order:
 *  1. Exact type+id still present AND provably the same title
 *     (canonical id, normalized title, or identical art) -> use the
 *     CURRENT catalog object, never the persisted copy.
 *  2. Exact id gone or reused by a different title -> replace by
 *     canonical id first, then exact normalized title + compatible
 *     year. No fuzzy matching: a wrong replacement is worse than a
 *     purge. Ambiguous remakes (same title, years apart, no year or
 *     canonical id on the stale reference) are not guessed.
 *  3. No replacement -> Home/Featured rows purge the stale entry;
 *     saved Continue/History/Favorite rows are kept on disk (the
 *     title may return) but hidden by Visibility until they resolve.
 *
 * Targeted by construction: when every reference is exact-current
 * (the normal publish) no catalog scan happens at all. Only stale
 * references trigger a scan, canonical first (cheap), title second,
 * and only for the content types that actually have stale refs.
 * Callers run this on Dispatchers.Default inside the existing Home
 * derivation, so scrolling never pays for it.
 */
object CatalogReconcile {

    data class Ref(
        val type: ContentType,
        val id: String,
        val name: String,
        val canonicalId: String = "",
        val year: Int? = null,
        val icon: String = "",
        val backdrop: String = "",
        val categoryId: String = "",
    )

    data class ItemsResult(
        val items: List<StreamItem>,
        /** True when any entry was replaced, refreshed or purged. */
        val changed: Boolean,
        /** Entries with no current replacement (purged). */
        val purged: Int,
        /** Entries whose stream id changed to a re-uploaded copy. */
        val replaced: Int,
    )

    fun ref(item: StreamItem): Ref = Ref(
        type = item.type,
        id = item.id,
        name = item.name,
        canonicalId = item.canonicalId,
        year = CatalogQuery.yearOf(item),
        icon = item.icon,
        backdrop = item.backdrop,
        categoryId = item.categoryId,
    )

    /** Main title of a Continue/History row (episode suffix dropped). */
    fun mainTitle(title: String): String =
        title.substringBefore(" — ").trim().ifBlank { title.trim() }

    // Audit #27: same title-number rules as CatalogQuery
    // ("1917" is not a release year).
    private fun yearOfName(name: String): Int? =
        CatalogQuery.yearOfName(mainTitle(name))

    fun ref(row: ContinueItem): Ref = Ref(
        type = row.type,
        id = row.itemId,
        name = mainTitle(row.title),
        canonicalId = row.canonicalId,
        year = row.releaseYear.takeIf { it > 0 } ?: yearOfName(row.title),
        icon = row.icon,
        categoryId = row.categoryId,
    )

    fun ref(row: HistoryItem): Ref = Ref(
        type = row.type,
        id = row.itemId,
        name = mainTitle(row.name),
        canonicalId = row.canonicalId,
        year = row.releaseYear.takeIf { it > 0 } ?: yearOfName(row.name),
        icon = row.icon,
        categoryId = row.categoryId,
    )

    fun ref(row: FavItem): Ref = Ref(
        type = row.type,
        id = row.itemId,
        name = row.name,
        canonicalId = row.canonicalId,
        year = row.releaseYear.takeIf { it > 0 } ?: yearOfName(row.name),
        icon = row.icon,
        categoryId = row.categoryId,
    )

    /**
     * True when [exact] (same type+id in the current catalog) is
     * provably the title [ref] points at. An id reused by a
     * different title is stale, not current.
     */
    fun isExactCurrent(ref: Ref, exact: StreamItem?): Boolean {
        if (exact == null || exact.type != ref.type || exact.id != ref.id) {
            return false
        }
        // Live channels get renamed/decorated by panels constantly;
        // the id is the identity and there is no canonical id.
        if (ref.type == ContentType.LIVE) return true
        val refCid = CanonicalId.isValid(ref.canonicalId)
        val exactCid = CanonicalId.isValid(exact.canonicalId)
        if (refCid && exactCid) return ref.canonicalId == exact.canonicalId
        val refKey = CatalogQuery.titleKey(ref.name)
        if (refKey.isNotBlank() && refKey == CatalogQuery.titleKey(exact.name)) {
            return true
        }
        // Same copy renamed across languages: identical art proves it.
        if (ref.icon.isNotBlank() && ref.icon == exact.icon) return true
        if (ref.backdrop.isNotBlank() && ref.backdrop == exact.backdrop) {
            return true
        }
        return false
    }

    class Resolver(
        private val catalog: Catalog,
        exactIndex: Map<String, StreamItem>,
        private val hideAdult: Boolean,
        private val hiddenKeys: Set<String>,
        refs: List<Ref>,
    ) {
        private val exact: Map<String, StreamItem> =
            if (exactIndex.isNotEmpty()) exactIndex
            else CatalogQuery.itemIndex(catalog)

        private val staleRefs: List<Ref> = refs.filter { ref ->
            ref.id.isBlank() ||
                !isExactCurrent(ref, exact["${ref.type}_${ref.id}"])
        }

        /** True when at least one reference needs replacement/purge. */
        val hasStale: Boolean get() = staleRefs.isNotEmpty()

        private val byCanonical: Map<String, List<StreamItem>> by lazy {
            val needed = staleRefs
                .filter { CanonicalId.isValid(it.canonicalId) }
                .map { "${it.type}|${it.canonicalId}" }
                .toSet()
            if (needed.isEmpty()) {
                emptyMap()
            } else {
                val out = HashMap<String, MutableList<StreamItem>>()
                for (item in catalog.live + catalog.vod + catalog.series) {
                    if (!CanonicalId.isValid(item.canonicalId)) continue
                    val key = "${item.type}|${item.canonicalId}"
                    if (key in needed) out.getOrPut(key) { ArrayList() }.add(item)
                }
                out
            }
        }

        private val byTitle: Map<String, List<StreamItem>> by lazy {
            // Only refs the canonical pass cannot resolve need the
            // title scan (titleKey over a whole section).
            val unresolved = staleRefs.filter { ref ->
                !CanonicalId.isValid(ref.canonicalId) ||
                    byCanonical["${ref.type}|${ref.canonicalId}"].isNullOrEmpty()
            }
            if (unresolved.isEmpty()) {
                emptyMap()
            } else {
                val needed = unresolved
                    .map { "${it.type}|${CatalogQuery.titleKey(it.name)}" }
                    .filter { !it.endsWith("|") }
                    .toSet()
                val types = unresolved.map { it.type }.toSet()
                val out = HashMap<String, MutableList<StreamItem>>()
                fun scan(items: List<StreamItem>) {
                    for (item in items) {
                        val key = "${item.type}|${CatalogQuery.titleKey(item.name)}"
                        if (key in needed) {
                            out.getOrPut(key) { ArrayList() }.add(item)
                        }
                    }
                }
                if (ContentType.LIVE in types) scan(catalog.live)
                if (ContentType.VOD in types) scan(catalog.vod)
                if (ContentType.SERIES in types) scan(catalog.series)
                out
            }
        }

        private fun pick(
            ref: Ref,
            candidates: List<StreamItem>,
            visibleOnly: Boolean,
        ): StreamItem? {
            val pool = candidates.filter { item ->
                item.type == ref.type &&
                    // Never the stale id itself when it was reused by
                    // a different title (exact check already failed).
                    !(item.id == ref.id &&
                        !isExactCurrent(ref, item)) &&
                    (!visibleOnly ||
                        Visibility.isVisible(item, hideAdult, hiddenKeys)) &&
                    // Provably different canonical id = remake.
                    !(CanonicalId.isValid(ref.canonicalId) &&
                        CanonicalId.isValid(item.canonicalId) &&
                        ref.canonicalId != item.canonicalId) &&
                    yearCompatible(ref.year, CatalogQuery.yearOf(item))
            }
            if (pool.isEmpty()) return null
            // Ambiguous remake guard: same title spanning years with
            // no year/canonical evidence on the stale reference.
            if (ref.year == null && !CanonicalId.isValid(ref.canonicalId)) {
                val years = pool.mapNotNull { CatalogQuery.yearOf(it) }
                if (years.isNotEmpty() && years.max() - years.min() > 1) {
                    return null
                }
                val cids = pool.map { it.canonicalId }
                    .filter { CanonicalId.isValid(it) }.distinct()
                if (cids.size > 1 && years.distinct().size > 1) return null
            }
            fun yearDistance(item: StreamItem): Int {
                val itemYear = CatalogQuery.yearOf(item)
                return when {
                    ref.year == null || itemYear == null -> 1
                    else -> kotlin.math.abs(itemYear - ref.year)
                }
            }
            return pool.minWithOrNull(
                compareBy<StreamItem> { yearDistance(it) }
                    .thenBy {
                        if (ref.categoryId.isNotBlank() &&
                            it.categoryId == ref.categoryId
                        ) 0 else 1
                    }
                    .thenBy {
                        if (ref.icon.isNotBlank() && it.icon == ref.icon) 0 else 1
                    }
                    .thenBy { CatalogQuery.qualityRank(it.name) }
                    .thenByDescending { it.added }
                    .thenByDescending { CatalogQuery.knownRating(it) }
                    .thenByDescending { CatalogQuery.normalizeRating(it.rating) }
                    .thenBy { it.name.lowercase() }
                    .thenBy { it.id }
            )
        }

        private fun yearCompatible(refYear: Int?, itemYear: Int?): Boolean =
            refYear == null || itemYear == null ||
                kotlin.math.abs(itemYear - refYear) <= 1

        /**
         * Current catalog item for [ref], or null when the title is
         * gone with no provable replacement. [visibleOnly] is for
         * displayed Home/Featured rows; saved rows remap even into a
         * currently hidden category (visibility filters at paint).
         */
        fun resolve(ref: Ref, visibleOnly: Boolean = true): StreamItem? {
            val exactItem = exact["${ref.type}_${ref.id}"]
            if (isExactCurrent(ref, exactItem)) {
                return if (!visibleOnly || Visibility.isVisible(
                        exactItem!!, hideAdult, hiddenKeys,
                    )
                ) exactItem else null
            }
            if (CanonicalId.isValid(ref.canonicalId)) {
                pick(
                    ref,
                    byCanonical["${ref.type}|${ref.canonicalId}"].orEmpty(),
                    visibleOnly,
                )?.let { return it }
            }
            val key = "${ref.type}|${CatalogQuery.titleKey(ref.name)}"
            if (key.endsWith("|")) return null
            return pick(ref, byTitle[key].orEmpty(), visibleOnly)
        }

        /** Validate/replace/purge a displayed Home/Featured row. */
        fun resolveItems(
            items: List<StreamItem>,
            visibleOnly: Boolean = true,
        ): ItemsResult {
            if (items.isEmpty()) return ItemsResult(items, false, 0, 0)
            val out = ArrayList<StreamItem>(items.size)
            val seen = HashSet<String>()
            var changed = false
            var purged = 0
            var replaced = 0
            for (item in items) {
                val current = resolve(ref(item), visibleOnly)
                if (current == null) {
                    purged++
                    changed = true
                    continue
                }
                if (current.id != item.id) replaced++
                if (current !== item) changed = true
                val identity = if (CanonicalId.isValid(current.canonicalId)) {
                    "${current.type}|cid|${current.canonicalId}"
                } else {
                    "${current.type}|${CatalogQuery.titleKey(current.name)}|" +
                        "${CatalogQuery.yearOf(current) ?: 0}"
                }
                if (seen.add("${current.type}_${current.id}") &&
                    seen.add(identity)
                ) {
                    out.add(current)
                } else {
                    changed = true
                }
            }
            return ItemsResult(out, changed, purged, replaced)
        }

        private fun isLocalDirect(directUrl: String): Boolean =
            directUrl.startsWith("file://") ||
                directUrl.startsWith("content://")

        /**
         * Remap Continue rows for [profileId] onto re-uploaded
         * copies. Rows with no replacement stay stored (hidden at
         * paint by Visibility); local-file rows never remap.
         * Returns the list plus whether anything changed.
         */
        fun remapContinue(
            rows: List<ContinueItem>,
            profileId: String,
        ): Pair<List<ContinueItem>, Boolean> {
            var changed = false
            val mapped = rows.map { row ->
                if (row.profileId != profileId || isLocalDirect(row.directUrl)) {
                    row
                } else {
                    val current = resolve(ref(row), visibleOnly = false)
                    if (current == null) {
                        row
                    } else {
                        val episodeId = if (
                            row.type == ContentType.SERIES &&
                            current.id != row.itemId
                        ) {
                            // Episode ids belong to the old series
                            // copy; S/E in the title re-resolves the
                            // episode in the new copy at play time.
                            ""
                        } else {
                            row.episodeId
                        }
                        val suffix = row.title
                            .substringAfter(" — ", "")
                            .takeIf { it.isNotBlank() }
                        val next = row.copy(
                            key = "${row.type}_${current.id}_$episodeId",
                            // Live catch-up rows carry the
                            // programme title, not the channel name.
                            title = when {
                                row.type == ContentType.LIVE -> row.title
                                suffix != null ->
                                    "${current.name} — $suffix"
                                else -> current.name
                            },
                            icon = current.icon.ifBlank { row.icon },
                            itemId = current.id,
                            episodeId = episodeId,
                            ext = current.ext.ifBlank { row.ext },
                            directUrl = current.directUrl,
                            categoryId = current.categoryId,
                            isAdult = AdultFilter.isAdult(current),
                            canonicalId = current.canonicalId
                                .ifBlank { row.canonicalId },
                            releaseYear = CatalogQuery.yearOf(current)
                                ?: row.releaseYear,
                        )
                        if (next != row) changed = true
                        next
                    }
                }
            }
            if (!changed) return rows to false
            // Two stale copies can land on one re-upload: keep the
            // most recently updated resume per viewer+key.
            val winners = HashMap<String, ContinueItem>()
            for (row in mapped) {
                val identity = "${row.profileId}|${row.viewerId}|${row.key}"
                val existing = winners[identity]
                if (existing == null || row.updatedAt > existing.updatedAt) {
                    winners[identity] = row
                }
            }
            val deduped = mapped.filter { row ->
                winners["${row.profileId}|${row.viewerId}|${row.key}"] === row
            }
            return deduped to true
        }

        fun remapHistory(
            rows: List<HistoryItem>,
            profileId: String,
        ): Pair<List<HistoryItem>, Boolean> {
            var changed = false
            val mapped = rows.map { row ->
                if (row.profileId != profileId || isLocalDirect(row.directUrl)) {
                    row
                } else {
                    val current = resolve(ref(row), visibleOnly = false)
                    if (current == null) {
                        row
                    } else {
                        val suffix = row.name
                            .substringAfter(" — ", "")
                            .takeIf { it.isNotBlank() }
                        val next = row.copy(
                            itemId = current.id,
                            name = when {
                                row.type == ContentType.LIVE -> row.name
                                suffix != null ->
                                    "${current.name} — $suffix"
                                else -> current.name
                            },
                            icon = current.icon.ifBlank { row.icon },
                            ext = current.ext.ifBlank { row.ext },
                            directUrl = current.directUrl,
                            categoryId = current.categoryId,
                            isAdult = AdultFilter.isAdult(current),
                            canonicalId = current.canonicalId
                                .ifBlank { row.canonicalId },
                            releaseYear = CatalogQuery.yearOf(current)
                                ?: row.releaseYear,
                        )
                        if (next != row) changed = true
                        next
                    }
                }
            }
            if (!changed) return rows to false
            val seen = HashSet<String>()
            val deduped = mapped.filter { row ->
                seen.add(
                    "${row.profileId}|${row.viewerId}|${row.type}|" +
                        "${row.itemId}|${row.name}",
                )
            }
            return deduped to true
        }

        fun remapFavorites(
            rows: List<FavItem>,
            profileId: String,
        ): Pair<List<FavItem>, Boolean> {
            var changed = false
            val mapped = rows.map { row ->
                if (row.profileId != profileId || isLocalDirect(row.directUrl)) {
                    row
                } else {
                    val current = resolve(ref(row), visibleOnly = false)
                    if (current == null) {
                        row
                    } else {
                        val next = row.copy(
                            itemId = current.id,
                            name = current.name,
                            icon = current.icon.ifBlank { row.icon },
                            ext = current.ext.ifBlank { row.ext },
                            directUrl = current.directUrl,
                            categoryId = current.categoryId,
                            isAdult = AdultFilter.isAdult(current),
                            canonicalId = current.canonicalId
                                .ifBlank { row.canonicalId },
                            releaseYear = CatalogQuery.yearOf(current)
                                ?: row.releaseYear,
                        )
                        if (next != row) changed = true
                        next
                    }
                }
            }
            if (!changed) return rows to false
            val seen = HashSet<String>()
            val deduped = mapped.filter { row ->
                seen.add(
                    "${row.profileId}|${row.viewerId}|${row.type}|${row.itemId}",
                )
            }
            return deduped to true
        }
    }
}
