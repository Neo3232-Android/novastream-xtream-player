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

    /**
     * Honest overall refresh work model (v1.2.382).
     *
     * The old bar averaged Live/Movies/Series equally, although
     * their payloads differ by an order of magnitude, and it hit
     * 100% before enrich/publish/prepared-index verification.
     * Units here are completed work: account, categories, section
     * bytes weighted by expected payload, canonical enrich,
     * publish, prepared browse indexes, and final verification.
     * Overall is monotonic and capped at 99 until [verified].
     */
    class WorkPlan(
        sectionEstimates: Map<String, Long>,
        includePrepare: Boolean = true,
    ) {
        private val weights: Map<String, Double>
        private val fractions = HashMap<String, Double>()
        private var verified = false
        private var shown = 0

        init {
            val sections = listOf("live", "vod", "series")
            val raw = sections.associateWith {
                (sectionEstimates[it] ?: 0L).coerceAtLeast(1L).toDouble()
            }
            val total = raw.values.sum().coerceAtLeast(1.0)
            // A tiny section still represents a real request/parse,
            // but cannot claim one third of the whole refresh.
            val sectionWeights = sections.associateWith {
                4.0 + 66.0 * (raw.getValue(it) / total)
            }
            weights = mapOf(
                "account" to 2.0,
                "liveCats" to 2.0, "vodCats" to 2.0,
                "seriesCats" to 2.0,
                "enrichVod" to 3.0, "enrichSeries" to 3.0,
                "publish" to 3.0,
                "prepareVod" to if (includePrepare) 2.0 else 0.0,
                "prepareSeries" to if (includePrepare) 2.0 else 0.0,
                "verify" to 1.0,
            ) + sectionWeights
        }

        @Synchronized
        fun update(unit: String, fraction: Double): Int {
            if (unit !in weights) return shown
            val next = fraction.coerceIn(0.0, 1.0)
            if (next > (fractions[unit] ?: 0.0)) {
                fractions[unit] = next
            }
            return recompute()
        }

        @Synchronized
        fun complete(unit: String): Int = update(unit, 1.0)

        /** 100 only after the new catalog is the live state and
         *  its counts/prepared indexes have been verified. */
        @Synchronized
        fun verified(): Int {
            verified = true
            fractions["verify"] = 1.0
            shown = 100
            return shown
        }

        @Synchronized
        fun percent(): Int = shown

        private fun recompute(): Int {
            if (verified) return 100
            val done = weights.entries.sumOf { (unit, weight) ->
                weight * (fractions[unit] ?: 0.0)
            }
            val total = weights.values.sum()
            val next = ((done * 100.0) / total).toInt()
                .coerceIn(0, 99)
            if (next > shown) shown = next
            return shown
        }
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
