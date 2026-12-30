package com.neo.novastream.data

/**
 * Single source of truth for "may this title be shown right now":
 * parental adult filtering plus the active profile's hidden
 * categories. Used for catalog items AND for saved rows
 * (Continue Watching / My List / Recently Watched / downloads),
 * whose catalog item may no longer exist — those fall back to the
 * categoryId/isAdult snapshot stored on the row, then to the title.
 */
object Visibility {

    /**
     * Active viewer's maturity, published by the ViewModel on
     * every viewer resolve/switch/edit (same pattern as
     * RatingPrefetch.gateOpen). One volatile read inside the
     * existing visibility checks keeps kids/teen filtering
     * central — browse, search, Home rows, similar, actor
     * pages and saved rows all pass through here — without
     * threading a new parameter through ~75 call sites or
     * scanning anything extra while scrolling. Derived-row
     * cache keys include the viewer, so a switch recomputes
     * Home rows off-main instead of repainting stale ones.
     */
    @Volatile
    var activeMaturity: ViewerMaturity = ViewerMaturity.ADULT

    /** Hidden-category key; Xtream category ids repeat across types. */
    fun hiddenKey(type: ContentType, categoryId: String): String =
        "${type.name}_$categoryId"

    fun hiddenKeys(
        hidden: List<HiddenCategory>,
        profileId: String,
    ): Set<String> = hidden
        .filter { it.profileId == profileId }
        .map { hiddenKey(it.type, it.categoryId) }
        .toSet()

    /**
     * Stable cache key for a hidden set (order-independent).
     * Audit2 #39: SHA-256 fingerprint, never 32-bit hashCode —
     * a collision serves another viewer's hidden filtering.
     */
    fun hiddenKey(keys: Set<String>): String =
        if (keys.isEmpty()) {
            ""
        } else {
            BrowseSnapshotLogic.setFingerprint(keys)
        }

    fun isVisible(
        item: StreamItem,
        hideAdult: Boolean,
        hiddenKeys: Set<String>,
    ): Boolean {
        // Multi-category item: hidden only when EVERY category
        // it belongs to is hidden (Audit2 #14).
        if (hiddenKeys.isNotEmpty()) {
            // Allocation-free form of allCategoryIds().all { }:
            // this runs per catalog item in Home/browse scans,
            // and building a distinct list per item fed GC
            // during first paint (v1.2.383).
            var hasCategory = false
            var allHidden = true
            if (item.categoryId.isNotBlank()) {
                hasCategory = true
                if (hiddenKey(item.type, item.categoryId) !in hiddenKeys) {
                    allHidden = false
                }
            }
            if (allHidden) {
                for (cat in item.categoryIds) {
                    if (cat.isBlank() || cat == item.categoryId) continue
                    hasCategory = true
                    if (hiddenKey(item.type, cat) !in hiddenKeys) {
                        allHidden = false
                        break
                    }
                }
            }
            if (hasCategory && allHidden) return false
        }
        if (hideAdult && AdultFilter.isAdult(item)) return false
        if (!MaturityFilter.allows(item, activeMaturity)) return false
        return true
    }

    fun isVisibleCategory(
        type: ContentType,
        categoryId: String,
        name: String,
        hideAdult: Boolean,
        hiddenKeys: Set<String>,
    ): Boolean {
        if (hiddenKeys.isNotEmpty() &&
            hiddenKey(type, categoryId) in hiddenKeys
        ) return false
        if (hideAdult && AdultFilter.isAdultCategory(name)) return false
        if (!MaturityFilter.allowsCategory(name, activeMaturity)) {
            return false
        }
        return true
    }

    /** Saved-row check when the catalog item may be gone. */
    fun isRowVisible(
        type: ContentType,
        categoryId: String,
        isAdult: Boolean,
        name: String,
        hideAdult: Boolean,
        hiddenKeys: Set<String>,
    ): Boolean {
        if (categoryId.isNotBlank() &&
            hiddenKey(type, categoryId) in hiddenKeys
        ) return false
        if (hideAdult && (isAdult || AdultFilter.isAdult(name))) return false
        if (!MaturityFilter.allowsRow(name, isAdult, activeMaturity)) {
            return false
        }
        return true
    }

    fun visibleFavorites(
        favorites: List<FavItem>,
        profileId: String,
        index: Map<String, StreamItem>,
        hideAdult: Boolean,
        hiddenKeys: Set<String>,
    ): List<FavItem> = favorites.filter { fav ->
        if (fav.profileId != profileId) return@filter false
        val item = index["${fav.type}_${fav.itemId}"]
        when {
            // Exact id reused by a different title is stale, not
            // current (v1.2.225 re-upload reconciliation).
            item != null -> CatalogReconcile.isExactCurrent(
                CatalogReconcile.ref(fav), item,
            ) && isVisible(item, hideAdult, hiddenKeys)
            // Catalog published and the id is gone: hide until a
            // re-upload remaps it. Pre-catalog paint and direct-URL
            // rows keep the old snapshot behaviour.
            index.isNotEmpty() && fav.directUrl.isBlank() -> false
            else -> isRowVisible(
                fav.type, fav.categoryId, fav.isAdult, fav.name,
                hideAdult, hiddenKeys,
            )
        }
    }

    fun visibleHistory(
        history: List<HistoryItem>,
        profileId: String,
        index: Map<String, StreamItem>,
        hideAdult: Boolean,
        hiddenKeys: Set<String>,
    ): List<HistoryItem> = CatalogQuery.dedupeHistoryLatest(
        history.filter { row ->
        if (row.profileId != profileId) return@filter false
        val item = index["${row.type}_${row.itemId}"]
        when {
            item != null -> CatalogReconcile.isExactCurrent(
                CatalogReconcile.ref(row), item,
            ) && isVisible(item, hideAdult, hiddenKeys)
            index.isNotEmpty() && row.directUrl.isBlank() -> false
            else -> isRowVisible(
                row.type, row.categoryId, row.isAdult, row.name,
                hideAdult, hiddenKeys,
            )
        }
        },
    )

    fun visibleContinue(
        rows: List<ContinueItem>,
        profileId: String,
        index: Map<String, StreamItem>,
        hideAdult: Boolean,
        hiddenKeys: Set<String>,
    ): List<ContinueItem> = CatalogQuery.dedupeContinueLatest(
        rows.filter { row ->
        if (row.profileId != profileId) return@filter false
        val item = index["${row.type}_${row.itemId}"]
        when {
            item != null -> CatalogReconcile.isExactCurrent(
                CatalogReconcile.ref(row), item,
            ) && isVisible(item, hideAdult, hiddenKeys)
            index.isNotEmpty() && row.directUrl.isBlank() -> false
            else -> isRowVisible(
                row.type, row.categoryId, row.isAdult, row.title,
                hideAdult, hiddenKeys,
            )
        }
        },
    )

    /**
     * Downloads: rows stamped with another profile are not shown.
     * Legacy unstamped rows (profileId == "") are real files on the
     * device with unknown ownership, so they stay visible under any
     * profile — but parental/hidden filtering still applies.
     */
    fun visibleDownloads(
        downloads: List<DownloadEntry>,
        profileId: String,
        index: Map<String, StreamItem>,
        hideAdult: Boolean,
        hiddenKeys: Set<String>,
    ): List<DownloadEntry> = downloads.filter { row ->
        if (row.profileId.isNotBlank() && row.profileId != profileId) {
            return@filter false
        }
        val item = index["${row.type}_${row.itemId}"]
        if (item != null) isVisible(item, hideAdult, hiddenKeys)
        else isRowVisible(
            row.type, row.categoryId, row.isAdult, row.title,
            hideAdult, hiddenKeys,
        )
    }

    /**
     * Cast-index entry check (audit v1.2.83). The entry may outlive
     * its catalog item, so it carries a categoryId/isAdult snapshot.
     * A legacy entry with no snapshot (isAdult == null) cannot be
     * proven non-adult — its title may sit in an adult category
     * under an innocuous name — so it fails closed while parental
     * control is locked. It reappears once the title's detail is
     * opened again (snapshot recorded) or parental is unlocked.
     */
    fun isCastEntryVisible(
        entry: CastIndexEntry,
        hideAdult: Boolean,
        hiddenKeys: Set<String>,
    ): Boolean {
        if (entry.categoryId.isNotBlank() &&
            hiddenKey(entry.itemType, entry.categoryId) in hiddenKeys
        ) return false
        if (hideAdult &&
            (entry.isAdult != false || AdultFilter.isAdult(entry.itemName))
        ) return false
        if (activeMaturity != ViewerMaturity.ADULT &&
            (entry.isAdult != false ||
                AdultFilter.isAdult(entry.itemName))
        ) return false
        return true
    }

    fun <T> visibleItems(
        items: List<T>,
        hideAdult: Boolean,
        hiddenKeys: Set<String>,
        itemOf: (T) -> StreamItem?,
    ): List<T> = items.filter { entry ->
        val item = itemOf(entry) ?: return@filter true
        isVisible(item, hideAdult, hiddenKeys)
    }
}
