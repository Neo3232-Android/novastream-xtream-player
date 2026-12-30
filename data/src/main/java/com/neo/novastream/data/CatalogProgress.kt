package com.neo.novastream.data

/**
 * Accurate catalog download percentages (v1.2.384).
 *
 * Percentages are downloaded WIRE bytes divided by total wire
 * bytes for the same response. XtreamApi counts bytes before
 * gzip/deflate decompression and requests gzip explicitly, so
 * Content-Length and the counter describe the same compressed
 * body. The old counter ran after decompression while any
 * Content-Length described compressed bytes; when length was
 * absent it divided decompressed bytes by a per-item guess.
 * That is why Series looked random.
 *
 * Chunked responses have no total. Only then, the denominator
 * is the exact wire-byte total of the previous successful
 * download of that same unit (persisted), never a per-item or
 * typical-size guess. With neither a header nor a previous
 * total, percent stays 0 until the unit completes: unknown is
 * shown as unknown, not invented. Capped at 99 until complete.
 */
object CatalogProgress {

    fun percent(received: Long, total: Long, previousTotal: Long): Int {
        if (received <= 0) return 0
        val denominator = when {
            total > 0 -> total
            previousTotal > 0 -> previousTotal
            else -> return 0
        }
        return ((received * 100) / denominator).toInt()
            .coerceIn(0, 99)
    }

    /**
     * Overall percent = sum of actual wire bytes received over
     * sum of wire-byte totals (header total when known, else
     * previous exact total) for every download unit: each
     * section's categories + streams. No fixed weights for
     * account/enrich/publish/prepare: those phases hold the
     * bar at 99 and only verification releases 100.
     */
    class BytePlan(previousTotals: Map<String, Long>) {
        private val expected = HashMap<String, Long>()
        private val received = HashMap<String, Long>()
        private val completed = HashSet<String>()
        private var verified = false
        private var shown = 0

        init {
            for ((unit, total) in previousTotals) {
                if (total > 0) expected[unit] = total
            }
        }

        @Synchronized
        fun update(unit: String, bytes: Long, total: Long): Int {
            if (total > 0) expected[unit] = total
            val prev = received[unit] ?: 0L
            if (bytes > prev) received[unit] = bytes
            return recompute()
        }

        @Synchronized
        fun complete(unit: String, actualBytes: Long = 0L): Int {
            completed.add(unit)
            if (actualBytes > 0) {
                received[unit] = maxOf(received[unit] ?: 0L, actualBytes)
                expected[unit] = maxOf(expected[unit] ?: 0L, actualBytes)
            }
            return recompute()
        }

        /** Section percent from its categories + streams bytes. */
        @Synchronized
        fun sectionPercent(section: String): Int {
            val units = listOf(section + "Cats", section)
            if (units.all { it in completed }) return 100
            val denominator = units.sumOf { expected[it] ?: 0L }
            if (denominator <= 0) return 0
            val done = units.sumOf { unit ->
                val exp = expected[unit] ?: 0L
                minOf(received[unit] ?: 0L, exp)
            }
            return ((done * 100) / denominator).toInt()
                .coerceIn(0, 99)
        }

        @Synchronized
        fun verified(): Int {
            verified = true
            shown = 100
            return shown
        }

        @Synchronized
        fun percent(): Int = shown

        private fun recompute(): Int {
            if (verified) return 100
            val denominator = expected.values.sum()
            if (denominator <= 0) return shown
            val done = expected.entries.sumOf { (unit, exp) ->
                minOf(received[unit] ?: 0L, exp)
            }
            val next = ((done * 100) / denominator).toInt()
                .coerceIn(0, 99)
            if (next > shown) shown = next
            return shown
        }
    }
}
