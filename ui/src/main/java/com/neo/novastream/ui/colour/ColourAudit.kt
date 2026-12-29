package com.neo.novastream.ui.colour

import androidx.compose.ui.graphics.Color

/**
 * Visual-QA checker for any assignment — solver
 * output, a restored cache, or panel hues sampled
 * from a GT 6 screenshot. Critique-color audit
 * (palette coherence): every close pair is named
 * with its measured Delta E on the rendered panel
 * colour, so a repeat is a number, not an opinion.
 * This is the check that would have caught the
 * v1.2.366 Movies charcoal / Series repeats before
 * Mohammed had to screenshot them.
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
                val ca = assignment[sorted[a].index]
                    ?: continue
                val cb = assignment[sorted[b].index]
                    ?: continue
                val relation = geometryRelation(
                    sorted[a].index, sorted[b].index,
                    columns, rects,
                )
                if (relation == ColourRelation.FAR) {
                    continue
                }
                val d = ca.panelLab.deltaE(cb.panelLab)
                val formatted = "%.3f".format(d)
                when {
                    relation == ColourRelation.TOUCHING &&
                        d < spec.rules.touchingMinDeltaE ->
                        out += "TOUCHING DeltaE $formatted " +
                            "(< ${spec.rules.touchingMinDeltaE}): " +
                            "'${sorted[a].title}' beside " +
                            "'${sorted[b].title}'"
                    relation != ColourRelation.TOUCHING &&
                        d < spec.rules.visibleMinDeltaE ->
                        out += "VISIBLE DeltaE $formatted " +
                            "(< ${spec.rules.visibleMinDeltaE}): " +
                            "'${sorted[a].title}' + " +
                            "'${sorted[b].title}'"
                }
            }
        }
        return out
    }

    /** Minimum visible / touching Delta E of an
     *  assignment, for diagnostics and proof gates. */
    fun minDeltaE(
        cards: List<ColourCard>,
        assignment: Map<Int, ColourCandidate>,
        columns: Int = 3,
        rects: Map<Int, ColourRect> = emptyMap(),
    ): Pair<Float, Float> {
        val objective = colourObjective(
            cards, assignment, columns,
            rects = rects,
        )
        return objective.minDeltaE to
            objective.minTouchingDeltaE
    }

    /**
     * Screenshot-shape audit: panel hues sampled
     * from a screenshot (null = charcoal panel), in
     * grid order. A sampled panel hue becomes a
     * representative panel colour at panel darkness
     * so Delta E is judged where Mohammed saw it.
     * Charcoal beside anything is named: under the
     * OKLCH rebuild a title card is never charcoal
     * outside Classic style.
     */
    fun auditPanelHues(
        titles: List<String>,
        hues: List<Float?>,
        columns: Int = 3,
        spec: ColourSpec = ColourPresets.visibleUnique(),
    ): List<String> {
        val cards = titles.indices.map { i ->
            val hue = hues[i]
            val panel = if (hue == null) {
                Color.hsl(0f, 0f, 0.13f)
            } else {
                Color.hsl(hue, 0.75f, 0.22f)
            }
            ColourCard(
                index = i,
                title = titles[i],
                candidates = listOf(
                    ColourCandidate.panelCandidate(
                        panel = panel,
                        weight = 1f,
                    ).copy(hue = hue),
                ),
                unknown = hue == null,
            )
        }
        val assignment = cards.associate {
            it.index to it.candidates.first()
        }
        val out = auditAssignment(
            cards, assignment, columns, spec,
        ).toMutableList()
        hues.forEachIndexed { i, hue ->
            if (hue == null) {
                out += "CHARCOAL panel: '${titles[i]}'"
            }
        }
        return out
    }
}
