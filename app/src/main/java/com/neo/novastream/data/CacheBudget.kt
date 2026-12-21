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
object MemoryScaling {
    fun imageDiskBytes(memoryClassMb: Int): Long = when {
        memoryClassMb in 1..191 -> 48L * 1024 * 1024
        memoryClassMb in 192..383 -> 72L * 1024 * 1024
        else -> CacheBudget.IMAGE_DISK_BYTES
    }
    fun imageMemoryPercent(memoryClassMb: Int): Double = when {
        memoryClassMb in 1..191 -> 0.15
        memoryClassMb in 192..383 -> 0.20
        else -> 0.25
    }
    fun bufferCapBytes(memoryClassMb: Int, requested: Int): Int = when {
        memoryClassMb in 1..191 -> minOf(requested, 48 * 1024 * 1024)
        memoryClassMb in 192..383 -> minOf(requested, 96 * 1024 * 1024)
        else -> requested
    }
}

object CacheBudget {
    const val IMAGE_DISK_BYTES = 100L * 1024 * 1024
    const val CATALOG_TOTAL_BYTES = 50L * 1024 * 1024

    /**
     * Honest cache breakdown for Settings (Batch A): every
     * on-disk cache the app actually holds, measured off-main.
     * Downloads, settings and profiles are NOT cache and are
     * never counted or cleared here.
     */
    data class Breakdown(
        val catalogBytes: Long = 0L,
        val posterBytes: Long = 0L,
        val trailerBytes: Long = 0L,
        val subtitleBytes: Long = 0L,
        val playbackBytes: Long = 0L,
        val otherBytes: Long = 0L,
    ) {
        /** Exactly what "Clear poster/trailer/subtitle cache" removes. */
        val mediaBytes: Long
            get() = posterBytes + trailerBytes + subtitleBytes +
                playbackBytes
        val totalBytes: Long get() = catalogBytes + mediaBytes + otherBytes
    }

    /** "0 B" / "812 KB" / "46.2 MB" / "1.3 GB" — never "0 KB" lies. */
    fun formatBytes(bytes: Long): String {
        val clamped = bytes.coerceAtLeast(0L)
        return when {
            clamped < 1024L -> "$clamped B"
            clamped < 1024L * 1024 -> "${clamped / 1024} KB"
            clamped < 1024L * 1024 * 1024 ->
                "%.1f MB".format(clamped / (1024.0 * 1024.0))
            else -> "%.2f GB".format(clamped / (1024.0 * 1024 * 1024))
        }
    }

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
