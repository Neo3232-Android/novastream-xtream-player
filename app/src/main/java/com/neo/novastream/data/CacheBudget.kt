package com.neo.novastream.data

/**
 * Combined on-disk cache budget (v1.2.50): ~150 MB total so posters
 * stay instant without the cache growing unbounded.
 *  - Image disk cache: 100 MB, Coil's built-in LRU eviction.
 *  - Catalog caches: 50 MB total across profiles, LRU-trimmed by
 *    [Store] on Dispatchers.IO after save/load (never on main).
 * The active profile's catalog is never trimmed, even if a single
 * huge catalog exceeds its share — instant launch beats the cap.
 */
object CacheBudget {
    const val IMAGE_DISK_BYTES = 100L * 1024 * 1024
    const val CATALOG_TOTAL_BYTES = 50L * 1024 * 1024

    data class CacheFileInfo(
        val name: String,
        val sizeBytes: Long,
        val lastModified: Long,
    )

    /**
     * Names to delete, oldest first, until the total fits [capBytes].
     * [keepName] (active profile) is never selected. Pure/unit-tested.
     */
    fun selectFilesToTrim(
        files: List<CacheFileInfo>,
        capBytes: Long,
        keepName: String?,
    ): List<String> {
        var total = files.sumOf { it.sizeBytes }
        if (total <= capBytes) return emptyList()
        val toDelete = ArrayList<String>()
        for (file in files.sortedBy { it.lastModified }) {
            if (total <= capBytes) break
            if (file.name == keepName) continue
            toDelete += file.name
            total -= file.sizeBytes
        }
        return toDelete
    }
}
