package com.neo.novastream.ui.colour

/**
 * Visual-QA checker for any assignment — solver
 * output, a restored cache, or panel hues sampled
 * from a GT 6 screenshot. This is the check that
 * would have caught the v1.2.362 Movies/Series
 * repeats before Mohammed had to screenshot them.
 */
object ColourAudit {

    fun auditAssignment(
        cards: List<ColourCard>,
        assignment: Map<Int, ColourCandidate>,
        columns: Int = 3,
        spec: ColourSpec = ColourPresets.visibleUnique(),
        rects: Map<Int, ColourRect> = emptyMap(),
    ): List<String> {
        val sorted = cards.sortedBy { it.index }
        val out = mutableListOf<String>()
        for (a in sorted.indices) {
            for (b in a + 1 until sorted.size) {
                val ca = assignment[sorted[a].index] ?: continue
                val cb = assignment[sorted[b].index] ?: continue
                val relation = geometryRelation(
                    sorted[a].index, sorted[b].index,
                    columns, rects,
                )
                if (relation == ColourRelation.FAR) continue
                val ha = ca.hue
                val hb = cb.hue
                when {
                    ha == null && hb == null -> out +=
                        "REPEAT charcoal: '${sorted[a].title}'" +
                            " + '${sorted[b].title}'"
                    ha != null && hb != null -> {
                        val d = hueDistance(ha, hb)
                        when {
                            relation ==
                                ColourRelation.TOUCHING &&
                                ca.family == cb.family -> out +=
                                "TOUCHING same family " +
                                    "(${ca.family}): " +
                                    "'${sorted[a].title}' " +
                                    "hue${ha.toInt()} beside " +
                                    "'${sorted[b].title}' " +
                                    "hue${hb.toInt()}"
                            relation ==
                                ColourRelation.TOUCHING &&
                                d < spec.rules.touchingMinDist ->
                                out += "TOUCHING too close " +
                                    "(${d.toInt()}deg): " +
                                    "'${sorted[a].title}' + " +
                                    "'${sorted[b].title}'"
                            d < spec.rules.visibleMinDist ->
                                out += "VISIBLE repeat " +
                                    "(${d.toInt()}deg): " +
                                    "'${sorted[a].title}' " +
                                    "hue${ha.toInt()} + " +
                                    "'${sorted[b].title}' " +
                                    "hue${hb.toInt()}"
                        }
                    }
                }
            }
        }
        return out
    }

    /**
     * Screenshot-shape audit: panel hues sampled from
     * a screenshot (null = charcoal panel), in grid
     * order, checked with the same rules. Used by
     * regression fixtures shaped like Mohammed's
     * Movies/Series screenshots.
     */
    fun auditPanelHues(
        titles: List<String>,
        hues: List<Float?>,
        columns: Int = 3,
        spec: ColourSpec = ColourPresets.visibleUnique(),
    ): List<String> {
        val cards = titles.indices.map { i ->
            ColourCard(
                index = i,
                title = titles[i],
                candidates = listOf(
                    ColourCandidate(
                        color = androidx.compose.ui.graphics
                            .Color.hsl(hues[i] ?: 0f, 0.7f, 0.4f),
                        weight = 1f,
                        hue = hues[i],
                    ),
                ),
                genuineCharcoal = hues[i] == null,
            )
        }
        val assignment = cards.associate {
            it.index to it.candidates.first()
        }
        return auditAssignment(cards, assignment, columns, spec)
    }
}
