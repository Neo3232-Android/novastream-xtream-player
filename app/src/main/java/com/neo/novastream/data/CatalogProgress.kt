package com.neo.novastream.data

/**
 * Percentage for one catalog section while it downloads.
 *
 * Xtream panels usually send chunked/gzipped bodies, so Content-Length
 * is often absent — and when OkHttp transparently gunzips, the byte
 * counter sees decompressed bytes while any length header described
 * compressed bytes. So: trust Content-Length only while received has
 * not passed it; otherwise estimate from the previous successful
 * download of the same section (persisted), falling back to the
 * previous catalog's item count, then a typical section size.
 * Always capped at 99 until the section actually finishes (the UI
 * sets 100 on completion); callers keep it monotonic.
 */
object CatalogProgress {

    fun percent(received: Long, total: Long, estimate: Long): Int {
        if (received <= 0) return 0
        val denominator = when {
            total > 0 && received <= total -> total
            estimate > 0 -> estimate
            total > 0 -> total
            else -> return 0
        }
        return ((received * 100) / denominator).toInt().coerceIn(0, 99)
    }

    /** Expected decompressed bytes for [step] before any header arrives. */
    fun estimate(step: String, persistedBytes: Long, previousCount: Int): Long {
        if (persistedBytes > 0) return persistedBytes
        val perItem = when (step) {
            "live" -> 600L
            "vod" -> 1_000L
            else -> 1_200L
        }
        if (previousCount > 0) return previousCount * perItem
        return when (step) {
            "live" -> 8L * 1024 * 1024
            "vod" -> 32L * 1024 * 1024
            else -> 20L * 1024 * 1024
        }
    }
}
