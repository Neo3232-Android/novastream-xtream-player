package com.neo.novastream.ui

import com.neo.novastream.data.CatalogQuery

/**
 * Catalog feature ViewModel state (audit ViewModel-extraction
 * batch): owns the catalog-load generation guard extracted from
 * AppViewModel. A stale load (profile switch, refresh superseded)
 * can never publish over a newer one.
 */
class CatalogViewModel {
    private val loadGuard = CatalogQuery.CatalogLoadGuard()

    fun beginLoad(): Long = loadGuard.begin()
    fun isCurrent(generation: Long): Boolean =
        loadGuard.isCurrent(generation)
    fun invalidate() = loadGuard.invalidate()
}
