package com.neo.novastream.data

/**
 * Live catalog download percentages (v1.2.385).
 *
 * Root cause of the instant-99% bug (Mohammed's screenshot,
 * Series 99% + overall 99% while still downloading): the
 * provider answers chunked with no Content-Length, so a
 * unit's total was unknown and the unit was EXCLUDED from
 * the denominator. Completed Live/Movies/categories then
 * dominated the sum and the bar sat at 99% for the whole
 * Series download. Every unit now carries a denominator
 * from the start, in priority order:
 *
 * 1. Header Content-Length (wire bytes, exact).
 * 2. Previous exact wire-byte total for that unit.
 * 3. Streaming JSON item count vs the previous catalog's
 *    exact item count for that unit.
 * 4. Decompressed bytes vs the previous exact decompressed
 *    total (legacy persisted totals).
 *
 * Correction: when received/items pass the previous total
 * (catalog grew), the denominator expands with the signal
 * so the percent approaches 99 asymptotically instead of
 * pinning at 99 early; 100 only on completion, overall
 * 100 only after verification. Percent is monotonic per
 * section and overall. No unit is ever excluded, so a
 * finished section can never make the whole bar 99%.
 */
object CatalogProgress {

    /** Exact byte percent, capped at 99 until complete. */
    fun percent(received: Long, total: Long, previousTotal: Long): Int {
        if (received <= 0) return 0
        val denominator = when {
            total > 0 -> total
            previousTotal > 0 -> previousTotal
            else -> return 0
        }
        return (correctedFraction(received, denominator) * 100)
            .toInt().coerceIn(0, 99)
    }

    /**
     * Fraction of [done] against a previous-exact [expected]
     * total, corrected when done passes expected: the
     * denominator grows by the overrun plus a 1% tail, so
     * the fraction tends to 99% as the stream continues
     * instead of pinning at 99 the moment the previous
     * total is reached. Below expected it is exact.
     */
    fun correctedFraction(done: Long, expected: Long): Double {
        if (done <= 0 || expected <= 0) return 0.0
        if (done <= expected) return done.toDouble() / expected
        val tail = maxOf(expected / 100, 1L)
        return done.toDouble() / (done + tail)
    }

    /** Per-unit previous-exact denominators. */
    data class Previous(
        val wireTotals: Map<String, Long> = emptyMap(),
        val decompressedTotals: Map<String, Long> = emptyMap(),
        val itemCounts: Map<String, Long> = emptyMap(),
    )

    /** Sequential section order: Live 0, Movies 1, Series 2.
     *  Next-section categories may prefetch in the background
     *  (v1.2.387) but a future section's row/percent must stay
     *  Waiting until every earlier section finishes. */
    fun sectionRank(section: String): Int = when (section) {
        "live", "liveCats" -> 0
        "vod", "vodCats", "enrichVod" -> 1
        "series", "seriesCats", "enrichSeries" -> 2
        "publish", "prepare", "done" -> 3
        else -> 0
    }

    fun isFutureSection(step: String, activeStep: String): Boolean =
        sectionRank(step) > sectionRank(activeStep)

    val UNITS = listOf(
        "liveCats", "live", "vodCats", "vod",
        "seriesCats", "series",
    )

    /**
     * Overall percent = weighted sum of unit fractions.
     * Weights are expected sizes (header/previous wire,
     * else previous decompressed, else previous item count
     * scaled), fixed at plan creation from previous totals
     * and only ever grown by a larger header total, so the
     * denominator never shrinks mid-download.
     */
    class BytePlan(previous: Previous) {
        // Back-compat constructor (previous wire totals only).
        constructor(previousTotals: Map<String, Long>) :
            this(Previous(wireTotals = previousTotals))

        private class Unit(
            val prevWire: Long,
            val prevDecomp: Long,
            val prevItems: Long,
        ) {
            var headerTotal: Long = 0
            var wireReceived: Long = 0
            var decompReceived: Long = 0
            var items: Long = 0
            var completed: Boolean = false
            var actualWire: Long = 0

            /** Expected size weight; never zero for a unit
             *  with any previous signal, so unknown-total
             *  units still hold their share of the bar. */
            fun weight(): Double {
                val expected = when {
                    headerTotal > 0 -> headerTotal.toDouble()
                    prevWire > 0 -> prevWire.toDouble()
                    prevDecomp > 0 -> prevDecomp.toDouble()
                    prevItems > 0 ->
                        prevItems * BYTES_PER_ITEM_ESTIMATE
                    else -> 0.0
                }
                // Completed actuals only ever grow the
                // denominator (catalog grew), never shrink
                // another unit's share mid-download.
                // Only when an expected weight exists: a
                // first-load completed unit with no previous
                // signal must stay weightless, or its actual
                // bytes become the whole denominator and
                // pin the bar while later sections (unknown
                // size) are still downloading.
                return if (completed && actualWire > 0 &&
                    expected > 0
                ) {
                    maxOf(expected, actualWire.toDouble())
                } else {
                    expected
                }
            }

            /**
             * Items of this unit already downloaded, for the
             * overall bar. Byte fraction converts to an item
             * equivalent when the parser has not reported a
             * count yet (legacy fallback), so the bar still
             * climbs live within the active section.
             */
            fun itemsDone(): Double {
                if (prevItems <= 0) return 0.0
                if (completed) {
                    return maxOf(prevItems, items).toDouble()
                }
                return maxOf(
                    items.toDouble(),
                    fraction() * prevItems,
                )
            }

            fun fraction(): Double {
                if (completed) return 1.0
                // 1. Header total: exact wire fraction. A
                // header far below bytes already received is
                // a lying/compressed-length header; fall
                // through to item/previous signals instead
                // of pinning at 99.
                if (headerTotal > 0 &&
                    wireReceived <= headerTotal * 11 / 10 + 65_536
                ) {
                    return correctedFraction(
                        wireReceived, headerTotal,
                    )
                }
                // 2. Item count vs previous exact count:
                // the live signal while JSON streams in.
                if (prevItems > 0 && items > 0) {
                    return correctedFraction(items, prevItems)
                }
                // 3. Wire bytes vs previous exact wire total.
                if (prevWire > 0 && wireReceived > 0) {
                    return correctedFraction(wireReceived, prevWire)
                }
                // 4. Decompressed vs previous decompressed.
                if (prevDecomp > 0 && decompReceived > 0) {
                    return correctedFraction(
                        decompReceived, prevDecomp,
                    )
                }
                // No denominator yet: bytes/items are moving
                // but size is unknown. Report 0 for this
                // unit; its weight (if any) still holds the
                // overall bar down. First-ever load has no
                // denominator at all: sectionKnown /
                // overallKnown report false and the UI shows
                // indeterminate instead of an invented
                // percent (Phase 7; the old items/(items+
                // 5000) asymptote fabricated a number).
                return 0.0
            }
        }

        private val units: Map<String, Unit> = UNITS.associateWith {
            Unit(
                prevWire = previous.wireTotals[it] ?: 0L,
                prevDecomp = previous.decompressedTotals[it] ?: 0L,
                prevItems = previous.itemCounts[it] ?: 0L,
            )
        }
        /** Any previous-exact signal at all. False only on
         *  a first-ever load (no cached catalog, no
         *  persisted totals): totals are then unknown
         *  unless a header supplies one. */
        val hasPrevious: Boolean =
            previous.wireTotals.values.any { it > 0 } ||
                previous.decompressedTotals.values
                    .any { it > 0 } ||
                previous.itemCounts.values.any { it > 0 }

        private var verified = false
        private var shownOverall = 0
        private val shownSection = HashMap<String, Int>()

        @Synchronized
        fun update(unit: String, bytes: Long, total: Long): Int {
            val u = units[unit] ?: return percent()
            if (total > 0) u.headerTotal = total
            if (bytes > u.wireReceived) u.wireReceived = bytes
            return recompute()
        }

        @Synchronized
        fun updateDecompressed(unit: String, bytes: Long): Int {
            val u = units[unit] ?: return percent()
            if (bytes > u.decompReceived) u.decompReceived = bytes
            return recompute()
        }

        @Synchronized
        fun updateItems(unit: String, count: Long): Int {
            val u = units[unit] ?: return percent()
            if (count > u.items) u.items = count
            return recompute()
        }

        @Synchronized
        fun complete(unit: String, actualBytes: Long = 0L): Int {
            val u = units[unit] ?: return percent()
            u.completed = true
            if (actualBytes > 0) {
                u.actualWire = actualBytes
                if (actualBytes > u.wireReceived) {
                    u.wireReceived = actualBytes
                }
            }
            return recompute()
        }

        /** Section percent from its categories + streams. */
        @Synchronized
        fun sectionPercent(section: String): Int {
            val cats = units[section + "Cats"]
            val streams = units[section]
            if (cats == null || streams == null) return 0
            if (cats.completed && streams.completed) {
                shownSection[section] = 100
                return 100
            }
            val pct = (weightedFraction(
                listOf(
                    (section + "Cats") to cats,
                    section to streams,
                ),
            ) * 100)
                .toInt().coerceIn(0, 99)
            val prev = shownSection[section] ?: 0
            if (pct > prev) shownSection[section] = pct
            return shownSection[section] ?: pct
        }

        private fun weightedFraction(
            list: List<Pair<String, Unit>>,
            overall: Boolean = false,
        ): Double {
            var weightSum = 0.0
            var doneSum = 0.0
            // Unknown-weight incomplete units still hold
            // their share: estimate from the largest known
            // sibling (streams dwarf categories, so a
            // categories-only denominator can never show
            // 50-99% before streams even start).
            val knownMax =
                list.maxOfOrNull { it.second.weight() } ?: 0.0
            for ((name, u) in list) {
                var w = u.weight()
                if (w <= 0 && knownMax > 0) {
                    w = when {
                        name.endsWith("Cats") -> knownMax / 20
                        u.completed -> knownMax
                        // Section list: streams dwarf their
                        // categories, so an unknown streams
                        // unit holds 19/20 of the section.
                        // Overall list: that multiplier made
                        // one unknown section (Series) half
                        // the whole bar; an unknown section
                        // is estimated as the largest known
                        // unit instead, never 19x it.
                        overall -> knownMax
                        else -> knownMax * 19
                    }
                }
                if (w > 0) {
                    weightSum += w
                    doneSum += w * u.fraction()
                }
            }
            if (weightSum > 0) return doneSum / weightSum
            // No denominator anywhere (first-ever load,
            // chunked, no header yet): unknown, not a
            // fabricated fraction. Callers gate display
            // on sectionKnown / overallKnown.
            return 0.0
        }

        /**
         * True when [section]'s percent rests on a real
         * denominator: any previous-exact signal (normal
         * refresh, unchanged), a header total for its
         * streams, or completion. False on a first-ever
         * chunked download — the row is indeterminate.
         */
        @Synchronized
        fun sectionKnown(section: String): Boolean {
            if (hasPrevious || verified) return true
            val streams = units[section] ?: return false
            return streams.completed ||
                streams.headerTotal > 0
        }

        /**
         * True when the overall percent is honest: normal
         * refresh (previous signals) or verified 100.
         * First-ever load stays indeterminate overall
         * until verification, even if one section's
         * header made that row exact — the other
         * sections' sizes are still unknown, so any
         * overall number would be invented.
         */
        @Synchronized
        fun overallKnown(): Boolean = hasPrevious || verified

        @Synchronized
        fun verified(): Int {
            verified = true
            shownOverall = 100
            return shownOverall
        }

        @Synchronized
        fun percent(): Int = shownOverall

        private fun recompute(): Int {
            if (verified) return 100
            // Overall = catalog items downloaded / catalog
            // items total, proportional to the real section
            // sizes (Mohammed v1.2.389: Live+Movies done
            // showed 50% and Series was the other 50%).
            // Byte weights gave Series half the bar because
            // series entries carry heavier JSON per title
            // and mixed wire/decompressed/item-estimate
            // scales inflated it further; categories,
            // enrich, publish, prepare and verification
            // reserve no share at all — the last point is
            // the verified swap + prepared lists (100).
            val streamUnits = listOf("live", "vod", "series")
            val fraction = if (
                streamUnits.all {
                    units.getValue(it).prevItems > 0
                }
            ) {
                var done = 0.0
                var total = 0.0
                for (u in units.values) {
                    if (u.prevItems <= 0) continue
                    val unitDone = u.itemsDone()
                    done += unitDone
                    total += maxOf(u.prevItems.toDouble(), unitDone)
                }
                if (total > 0) done / total * 0.99 else 0.0
            } else {
                weightedFraction(
                    units.entries.map { it.key to it.value },
                    overall = true,
                )
            }
            val next = (fraction * 100).toInt().coerceIn(0, 99)
            if (next > shownOverall) shownOverall = next
            return shownOverall
        }

        private companion object {
            /** Only converts previous item counts into a
             *  weight comparable with byte weights when no
             *  byte total exists for that unit. */
            const val BYTES_PER_ITEM_ESTIMATE = 512.0
        }
    }
}
