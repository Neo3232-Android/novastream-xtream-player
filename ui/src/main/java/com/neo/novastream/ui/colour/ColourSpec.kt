package com.neo.novastream.ui.colour

import androidx.compose.ui.graphics.Color
import com.neo.novastream.ui.FeaturedColorCandidate
import com.neo.novastream.ui.FeaturedColorTool
import kotlin.math.abs

/**
 * Title Card Colour Engine (Mohammed approved
 * 2026-12-29) — pure core, mirroring the glow
 * EffectsEngine layout (ui/effects/EffectSpec.kt):
 * spec + presets + perceptual families here, solver,
 * extraction, engine and audit beside it.
 *
 * Built after hand-rolled title-card colouring kept
 * failing on the GT 6 (similar neighbours, 2 reds +
 * 3 greens on one screen, charcoal takeover, sudden
 * colouring). The engine owns the hard parts once;
 * every grid reuses a preset instead of copy-pasted
 * assignment logic. Prototype proven first in
 * agent-power/title-card-colour-solver (11/11 tests);
 * this is the same algorithm in Kotlin.
 *
 * All hues here are RENDERED panel hues
 * (FeaturedColorTool.renderedHueOf): warm art renders
 * a deep plum panel, so plum is what neighbours are
 * judged against — never the raw art hue.
 */

/** Perceptual mega-families: what Mohammed's eye
 *  reads as "the same colour again", wider than raw
 *  hue buckets. Warm plum/rose/red/orange is ONE
 *  family (plum beside red is a repeat), and
 *  green/teal/cyan is ONE family. */
enum class MegaFamily {
    WARM, GOLD, GREEN, BLUE, VIOLET, CHARCOAL,
}

fun megaFamily(hue: Float?): MegaFamily {
    if (hue == null) return MegaFamily.CHARCOAL
    val h = ((hue % 360f) + 360f) % 360f
    return when {
        h >= 285f || h < 45f -> MegaFamily.WARM
        h < 75f -> MegaFamily.GOLD
        h < 192f -> MegaFamily.GREEN
        h < 257f -> MegaFamily.BLUE
        else -> MegaFamily.VIOLET
    }
}

fun hueDistance(a: Float, b: Float): Float {
    val d = abs(a - b) % 360f
    return minOf(d, 360f - d)
}

/** One real poster colour the solver may spend.
 *  [hue] is the rendered panel hue; null = charcoal,
 *  which exists only for genuine grey/B&W/snow art
 *  and never competes for colourful posters. */
data class ColourCandidate(
    val color: Color,
    val weight: Float,
    val hue: Float? = FeaturedColorTool.renderedHueOf(color),
    /** Derived companion harmony (Mohammed approved
     * 2026-12-29): deterministic from primary hue,
     * labelled, low weight, spent only when extracted
     * candidates cannot satisfy constraints. */
    val derived: Boolean = false,
) {
    val family: MegaFamily get() = megaFamily(hue)
    /** Lexicographic score weight: one derived spend
     *  costs more than any extracted-weight gain, so
     *  derived count is minimised before extracted
     *  weight is maximised. */
    val scoreWeight: Float
        get() = weight - if (derived) 20f else 0f

    companion object {
        fun of(candidate: FeaturedColorCandidate) =
            ColourCandidate(candidate.color, candidate.weight)

        val CHARCOAL = ColourCandidate(
            Color.hsl(0f, 0f, 0.13f), weight = 0.01f, hue = null,
        )
    }
}

/** One card in a solve window: grid [index], display
 *  [title] for explanations, and its real candidate
 *  pool (secondary/tertiary poster colours kept). */
data class ColourCard(
    val index: Int,
    val title: String,
    val candidates: List<ColourCandidate>,
    val genuineCharcoal: Boolean = false,
)

/** A card already shown on screen: its colour is
 *  pinned and never recolours; unshown cards solve
 *  around it. */
data class ColourPin(
    val index: Int,
    val candidate: ColourCandidate,
)

/** Hard + soft distance rules for one preset. */
data class ColourRules(
    /** Any two coloured cards visible together. */
    val visibleMinDist: Float = 30f,
    /** Touching cards, diagonals included. */
    val touchingMinDist: Float = 60f,
    /** Soft penalty below this touching distance. */
    val touchingPreferred: Float = 75f,
    /** Soft penalty for same mega-family visible. */
    val sameFamilyVisiblePenalty: Float = 0.35f,
)

/** One named engine configuration. */
data class ColourSpec(
    val name: String,
    val rules: ColourRules,
    val poolSize: Int = 12,
    /** Deterministic search budget: node count, never
     *  wall-clock, so the same window always solves
     *  to the same assignment. */
    val nodeBudget: Int = 3_000,
    val prefetchRows: Int = 2,
    /** Bounded sampling concurrency (no stutter). */
    val workers: Int = 2,
    val derivedCompanions: Boolean = true,
    /** Harmony-best derived hues the solver may
     *  spend from the every-15-degree pool. */
    val derivedLimit: Int = 12,
    /** Full-pool wide retry only on the last relax
     *  stage, never per stage (frame budget). */
    val allowWideRetry: Boolean = false,
    /** Best-effort failure search seeds; 0 = default
     *  by phase. Extracted phase uses fewer: its
     *  best-effort objective is only a comparison
     *  baseline for the derived phase. */
    val failureSeeds: Int = 0,
)

/** Versioned once-for-all rules (v1.2.366): bump
 *  when objective/rules change so assignment cache
 *  entries from older rules are never read. */
const val COLOUR_RULES_VERSION = 2
/** Versioned real candidate pools: |c10. Older
 *  |c6-|c9 entries are ignored and re-extracted. */
const val COLOUR_POOL_VERSION = 10
const val COLOUR_CHUNK_SIZE = 12

/**
 * Lexicographic objective (Mohammed approved
 * 2026-12-29), minimised in this exact order:
 * touching violations, visible repeats,
 * same-family visible excess (cap 2 per family,
 * same-family pairs closer than 45 degrees),
 * derived count, then maximised extracted weight
 * and minimum visible hue distance.
 */
data class ColourObjective(
    val touching: Int = 0,
    val visibleRepeats: Int = 0,
    val sameFamilyExcess: Int = 0,
    val sameFamilyClose: Int = 0,
    val derived: Int = 0,
    val extractedWeight: Float = 0f,
    val minDistance: Float = 180f,
) : Comparable<ColourObjective> {
    override fun compareTo(other: ColourObjective): Int {
        var c = touching.compareTo(other.touching)
        if (c != 0) return c
        c = visibleRepeats.compareTo(other.visibleRepeats)
        if (c != 0) return c
        c = (sameFamilyExcess + sameFamilyClose)
            .compareTo(
                other.sameFamilyExcess +
                    other.sameFamilyClose,
            )
        if (c != 0) return c
        c = derived.compareTo(other.derived)
        if (c != 0) return c
        c = other.extractedWeight
            .compareTo(extractedWeight)
        if (c != 0) return c
        return other.minDistance.compareTo(minDistance)
    }
}

fun colourObjective(
    cards: List<ColourCard>,
    assignment: Map<Int, ColourCandidate>,
    columns: Int = 3,
    spec: ColourSpec = ColourPresets.visibleUnique(),
    rects: Map<Int, ColourRect> = emptyMap(),
    pins: List<ColourPin> = emptyList(),
): ColourObjective {
    val sorted = cards.sortedBy { it.index }
    var touching = 0
    var visible = 0
    var close = 0
    var minDist = 180f
    val familyCounts = mutableMapOf<MegaFamily, Int>()
    for (card in sorted) {
        val cand = assignment[card.index] ?: continue
        if (cand.hue != null) {
            familyCounts[cand.family] =
                (familyCounts[cand.family] ?: 0) + 1
        }
    }
    fun pair(
        aIndex: Int, a: ColourCandidate,
        bIndex: Int, b: ColourCandidate,
    ) {
        val rel = geometryRelation(
            aIndex, bIndex, columns, rects,
        )
        if (rel == ColourRelation.FAR) return
        val ha = a.hue
        val hb = b.hue
        if (ha == null || hb == null) {
            if (ha == null && hb == null) {
                if (rel == ColourRelation.TOUCHING) {
                    touching++
                } else {
                    visible++
                }
            }
            return
        }
        val d = hueDistance(ha, hb)
        if (d < minDist) minDist = d
        if (rel == ColourRelation.TOUCHING &&
            (a.family == b.family ||
                d < spec.rules.touchingMinDist)
        ) {
            touching++
        } else if (d < spec.rules.visibleMinDist) {
            visible++
        }
        if (a.family == b.family && d < 45f) close++
    }
    for (i in sorted.indices) {
        val a = assignment[sorted[i].index] ?: continue
        for (j in i + 1 until sorted.size) {
            val b = assignment[sorted[j].index]
                ?: continue
            pair(sorted[i].index, a, sorted[j].index, b)
        }
        for (pin in pins) {
            pair(sorted[i].index, a, pin.index, pin.candidate)
        }
    }
    return ColourObjective(
        touching = touching,
        visibleRepeats = visible,
        sameFamilyExcess = familyCounts.values
            .sumOf { maxOf(0, it - 2) },
        sameFamilyClose = close,
        derived = assignment.values.count { it.derived },
        extractedWeight = assignment.values
            .filter { !it.derived }
            .sumOf { it.weight.toDouble() }.toFloat(),
        minDistance = minDist,
    )
}

/** Stable FNV-1a 64 hash, hex. Fingerprints and
 *  pool hashes must not depend on JVM identity
 *  hash seeds: same list, same fingerprint,
 *  across process restarts. */
fun colourHash(text: String): String {
    var hash = -3750763034362895579L
    for (ch in text) {
        hash = hash xor ch.code.toLong()
        hash *= 1099511628211L
    }
    return java.lang.Long.toUnsignedString(hash, 16)
        .padStart(16, '0')
}

object ColourPresets {
    /** Default title cards: no repeat family visible,
     *  touching cards always distinct. */
    fun visibleUnique() = ColourSpec(
        "Visible Unique", ColourRules(30f, 60f, 75f, 1.2f),
    )

    /** Calmer surfaces (Home rows): touching distinct,
     *  visible repeats allowed far apart in the row. */
    fun neighbourDistinct() = ColourSpec(
        "Neighbour Distinct", ColourRules(18f, 60f, 75f, 0.15f),
    )

    /** Featured hero: art colour leads, neighbours
     *  only softly separated. Featured glow unchanged. */
    fun featuredHarmony() = ColourSpec(
        "Featured Harmony", ColourRules(12f, 45f, 60f, 0.05f),
        derivedCompanions = false,
    )

    /** Home rows are calmer; every grid is strict. */
    fun forSession(session: String): ColourSpec =
        if (session.startsWith("home|")) {
            neighbourDistinct()
        } else {
            visibleUnique()
        }
}

/** How two grid positions relate in a solve window. */
enum class ColourRelation { TOUCHING, VISIBLE, FAR }

/**
 * Touching = 8-neighbourhood (diagonals included).
 * Visible = close enough to be on screen together:
 * within 3 rows in a grid, within 4 cards in a
 * single Home row (columns >= 32 sentinel). Farther
 * cards may repeat a family — a long scroll is not
 * one screen.
 */
fun colourRelation(
    a: Int,
    b: Int,
    columns: Int,
): ColourRelation {
    if (a < 0 || b < 0) return ColourRelation.VISIBLE
    val cols = columns.coerceIn(1, 64)
    if (cols >= 32) {
        return when {
            abs(a - b) == 1 -> ColourRelation.TOUCHING
            abs(a - b) <= 4 -> ColourRelation.VISIBLE
            else -> ColourRelation.FAR
        }
    }
    val rowA = a / cols
    val rowB = b / cols
    val colA = a % cols
    val colB = b % cols
    return when {
        abs(rowA - rowB) <= 1 && abs(colA - colB) <= 1 ->
            ColourRelation.TOUCHING
        abs(rowA - rowB) <= 3 -> ColourRelation.VISIBLE
        else -> ColourRelation.FAR
    }
}

/** Visual rectangle from LazyGrid layoutInfo. */
data class ColourRect(
    val index: Int, val x: Int, val y: Int,
    val width: Int, val height: Int,
)

/** Geometry neighbour graph: expanded rectangles
 * intersect = touching (incl diagonals/partial rows);
 * both visible = visible; otherwise index fallback. */
fun geometryRelation(
    a: Int, b: Int, columns: Int,
    rects: Map<Int, ColourRect>,
): ColourRelation {
    val ra = rects[a]; val rb = rects[b]
    if (ra == null || rb == null) {
        return colourRelation(a, b, columns)
    }
    val margin = 56
    val touching =
        ra.x - margin < rb.x + rb.width &&
        rb.x - margin < ra.x + ra.width &&
        ra.y - margin < rb.y + rb.height &&
        rb.y - margin < ra.y + ra.height
    return if (touching) ColourRelation.TOUCHING
    else ColourRelation.VISIBLE
}

fun relationKey(a: Int, b: Int): Long {
    val lo = minOf(a, b).toLong()
    val hi = maxOf(a, b).toLong()
    return (lo shl 32) or (hi and 0xffffffffL)
}
