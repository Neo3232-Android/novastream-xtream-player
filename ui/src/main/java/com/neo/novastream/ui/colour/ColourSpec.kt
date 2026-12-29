package com.neo.novastream.ui.colour

import androidx.compose.ui.graphics.Color
import com.neo.novastream.ui.FeaturedColorCandidate
import com.neo.novastream.ui.FeaturedColorTool
import com.neo.novastream.ui.FeaturedPalette
import kotlin.math.abs

/**
 * Title Card Colour Engine, OKLCH rebuild
 * (Mohammed approved 2026-12-29 after v1.2.366
 * Movies charcoal / Series repeats / scroll lag).
 *
 * The law is perceptual: Delta E in OKLab on the
 * RENDERED panel colour. Touching cards (diagonals
 * included) must be Delta E >= 0.13 apart, any two
 * cards visible together >= 0.10 (aim 0.12). HSL hue
 * gaps are not the law: plum beside maroon is about
 * 0.02-0.05 Delta E and two blues 30 hue-degrees
 * apart about 0.05-0.09 at panel darkness, which is
 * why the old cap-2/family + hue>=30 rules kept
 * shipping repeats Mohammed could see.
 *
 * Critique-color audit of the failing screens
 * (palette coherence: major issue): close pairs
 * named with measured Delta E in ColourEngineTest
 * (Romantic/Discreet plum pair, Alamo/American
 * violet pair, Emerald/Rab teal pair, Only/Zaman/
 * American/Waladi/TrueLove/Kingmakers warm chain).
 * Palette v2 (curated families below) measures min
 * visible Delta E about 0.13 / touching about 0.15;
 * the old preview's closest pairs were 0.036-0.052.
 */

/** Perceptual mega-families, kept for diagnostics
 *  and extraction quotas only. They are no longer a
 *  solver constraint: Delta E is. */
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

/**
 * One colour the solver may spend.
 *
 * [color] is the art/primary colour; [panelColor]
 * is the representative RENDERED panel colour the
 * Delta E law judges. Extracted candidates derive
 * it from titleCardColors (warm art -> plum panel);
 * derived, lightness-variant and curated-fallback
 * candidates carry it explicitly so a vivid orange
 * panel really renders orange.
 *
 * Kinds, in preference order: extracted (real
 * poster colour) > [variant] (same art hue, panel
 * lightness lifted: dark maroon vs bright rose are
 * visibly different cards) > [derived] (harmony
 * companion from the usable OKLCH circle) >
 * [fallback] escape (only spent for an unknown card
 * when its curated position colour would itself
 * break the Delta E law against a neighbour).
 */
data class ColourCandidate(
    val color: Color,
    val weight: Float,
    val hue: Float? = FeaturedColorTool.renderedHueOf(color),
    val derived: Boolean = false,
    val variant: Boolean = false,
    val fallback: Boolean = false,
    val panelColor: Color? = null,
) {
    /** Representative rendered panel colour. */
    val panel: Color
        get() = panelColor
            ?: FeaturedColorTool
                .titleCardPanelRepresentative(color)

    /** Cached OKLab of [panel] for the solver's
     *  pairwise tables. */
    val panelLab: OkLab by lazy { OkLab.of(panel) }

    val family: MegaFamily get() = megaFamily(hue)

    /** Scalar search weight: one derived spend costs
     *  more than any extracted-weight or shaping
     *  gain, a variant less than a derived, and
     *  abandoning the curated fallback most of all.
     *  The lexicographic objective, not this scalar,
     *  decides between finished assignments. */
    val scoreWeight: Float
        get() = weight - when {
            fallback -> 60f
            derived -> 20f
            variant -> 6f
            else -> 0f
        }

    companion object {
        fun of(candidate: FeaturedColorCandidate) =
            ColourCandidate(candidate.color, candidate.weight)

        /** Explicit-panel candidate (derived /
         *  variant / fallback): [panel] is both the
         *  judged colour and the painted panel. */
        fun panelCandidate(
            panel: Color,
            weight: Float,
            derived: Boolean = false,
            variant: Boolean = false,
            fallback: Boolean = false,
        ): ColourCandidate {
            val lab = OkLab.of(panel)
            return ColourCandidate(
                color = panel,
                weight = weight,
                hue = lab.hue,
                derived = derived,
                variant = variant,
                fallback = fallback,
                panelColor = panel,
            )
        }
    }
}

/** One card in a solve window: grid [index], display
 *  [title] for explanations, and its candidate pool.
 *  [unknown] = grey/missing/unsampled art: the pool
 *  is the curated position fallback plus derived
 *  escapes, never charcoal. */
data class ColourCard(
    val index: Int,
    val title: String,
    val candidates: List<ColourCandidate>,
    val unknown: Boolean = false,
)

/** A card already committed on screen: its colour
 *  is pinned and never recolours; unshown cards
 *  solve around it. */
data class ColourPin(
    val index: Int,
    val candidate: ColourCandidate,
)

/** Hard Delta E law + soft aims for one preset. */
data class ColourRules(
    /** Touching cards, diagonals included. */
    val touchingMinDeltaE: Float = 0.13f,
    /** Any two cards visible together. */
    val visibleMinDeltaE: Float = 0.10f,
    /** Soft aim for the minimum visible Delta E. */
    val visibleAimDeltaE: Float = 0.12f,
    /** Soft aim for touching Delta E. */
    val touchingAimDeltaE: Float = 0.16f,
)

/** One named engine configuration. */
data class ColourSpec(
    val name: String,
    val rules: ColourRules,
    /** Deterministic search budget: node count, never
     *  wall-clock, so the same window always solves
     *  to the same assignment. */
    val nodeBudget: Int = 6_000,
    val derivedCompanions: Boolean = true,
    val lightnessVariants: Boolean = true,
    /** Derived options spent per card from the full
     *  every-15-degree circle (harmony-ranked,
     *  hue-spread). The full pool is always built;
     *  this bounds search branching. */
    val derivedLimit: Int = 14,
    /** Best-effort failure search seeds; 0 = default
     *  by phase. */
    val failureSeeds: Int = 0,
)

/** Bump when objective/rules change so assignment
 *  cache entries from older rules are never read.
 *  v3 = OKLCH Delta E law (v1.2.368). */
const val COLOUR_RULES_VERSION = 3

/** Versioned real candidate pools: |c10. Pools are
 *  still valid under the Delta E law; only
 *  assignments changed. */
const val COLOUR_POOL_VERSION = 10
const val COLOUR_CHUNK_SIZE = 12

/**
 * Lexicographic objective (Mohammed approved
 * 2026-12-29), minimised in this exact order:
 * touching Delta E violations, visible Delta E
 * violations, then maximised minimum visible Delta E
 * (capped at the 0.12 aim and bucketed to 0.01, so
 * once the aim is met extra spread never outranks
 * keeping real poster colours), minimised derived
 * count, minimised variant count, maximised
 * extracted weight.
 */
data class ColourObjective(
    val touching: Int = 0,
    val visibleRepeats: Int = 0,
    val minDeltaE: Float = 1f,
    val minTouchingDeltaE: Float = 1f,
    val derived: Int = 0,
    val variants: Int = 0,
    val fallbacks: Int = 0,
    val extractedWeight: Float = 0f,
) : Comparable<ColourObjective> {
    /** Capped + bucketed min Delta E for comparison. */
    val effectiveMinDeltaE: Float
        get() = (minOf(minDeltaE, 0.12f) * 100f)
            .toInt() / 100f

    override fun compareTo(other: ColourObjective): Int {
        var c = touching.compareTo(other.touching)
        if (c != 0) return c
        c = visibleRepeats.compareTo(other.visibleRepeats)
        if (c != 0) return c
        c = other.effectiveMinDeltaE
            .compareTo(effectiveMinDeltaE)
        if (c != 0) return c
        c = derived.compareTo(other.derived)
        if (c != 0) return c
        c = variants.compareTo(other.variants)
        if (c != 0) return c
        c = fallbacks.compareTo(other.fallbacks)
        if (c != 0) return c
        return other.extractedWeight
            .compareTo(extractedWeight)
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
    var minDeltaE = 1f
    var minTouching = 1f
    fun pair(
        aIndex: Int, a: ColourCandidate,
        bIndex: Int, b: ColourCandidate,
    ) {
        val rel = geometryRelation(
            aIndex, bIndex, columns, rects,
        )
        if (rel == ColourRelation.FAR) return
        val d = a.panelLab.deltaE(b.panelLab)
        if (d < minDeltaE) minDeltaE = d
        if (rel == ColourRelation.TOUCHING) {
            if (d < minTouching) minTouching = d
            if (d < spec.rules.touchingMinDeltaE) {
                touching++
            }
        } else if (d < spec.rules.visibleMinDeltaE) {
            visible++
        }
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
        minDeltaE = minDeltaE,
        minTouchingDeltaE = minTouching,
        derived = assignment.values.count { it.derived },
        variants = assignment.values.count { it.variant },
        fallbacks = assignment.values.count { it.fallback },
        extractedWeight = assignment.values
            .filter { !it.derived && !it.variant && !it.fallback }
            .sumOf { it.weight.toDouble() }.toFloat(),
    )
}

/** Stable FNV-1a 64 hash, hex. Fingerprints must
 *  not depend on JVM identity hash seeds: same
 *  list, same fingerprint, across restarts. */
fun colourHash(text: String): String {
    var hash = -3750763034362895579L
    for (ch in text) {
        hash = hash xor ch.code.toLong()
        hash *= 1099511628211L
    }
    return java.lang.Long.toUnsignedString(hash, 16)
        .padStart(16, '0')
}

/** Incremental FNV-1a over list parts: no O(catalog)
 *  string join, ever. Callers run it off Main. */
fun colourFingerprint(
    session: String,
    columns: Int,
    catalogGeneration: Int,
    identities: List<String>,
): String {
    var hash = -3750763034362895579L
    fun mix(text: String) {
        for (ch in text) {
            hash = hash xor ch.code.toLong()
            hash *= 1099511628211L
        }
        hash = hash xor 0x2cL
        hash *= 1099511628211L
    }
    mix(session)
    mix(columns.toString())
    mix(catalogGeneration.toString())
    mix("r$COLOUR_RULES_VERSION")
    mix("c$COLOUR_POOL_VERSION")
    mix(identities.size.toString())
    for (identity in identities) mix(identity)
    return java.lang.Long.toUnsignedString(hash, 16)
        .padStart(16, '0')
}

object ColourPresets {
    /** Default title cards: the Delta E law. */
    fun visibleUnique() = ColourSpec(
        "Visible Unique", ColourRules(),
    )

    /** Home rows: same hard law (a repeat in a row
     *  is still a repeat), slightly calmer aim. */
    fun neighbourDistinct() = ColourSpec(
        "Neighbour Distinct",
        ColourRules(visibleAimDeltaE = 0.11f),
    )

    /** Featured hero: extraction untouched, no
     *  derived companions. Featured glow unchanged. */
    fun featuredHarmony() = ColourSpec(
        "Featured Harmony",
        ColourRules(
            touchingMinDeltaE = 0.08f,
            visibleMinDeltaE = 0.05f,
            visibleAimDeltaE = 0.08f,
            touchingAimDeltaE = 0.10f,
        ),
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

/**
 * Curated palette v2 (Mohammed approved preview
 * 2026-12-29): 9 OKLCH families with per-family
 * lightness, measured min visible Delta E about
 * 0.13 and touching about 0.15 in the pattern grid.
 * Chroma is gamut-safe vivid (92% of max).
 */
data class CuratedFamily(
    val name: String,
    val hue: Float,
    val lightness: Float,
) {
    val panel: Color by lazy {
        Oklch.vividPanel(hue, lightness)
    }

    /** Lightness-flipped repeat (next 3-row block /
     *  columns 4-6): same family, mirrored L. */
    val flippedPanel: Color by lazy {
        Oklch.vividPanel(hue, 0.88f - lightness)
    }
}

object CuratedPalette {
    val CRIMSON = CuratedFamily("Crimson", 15f, 0.38f)
    val ORANGE = CuratedFamily("Orange", 40f, 0.50f)
    val EMERALD = CuratedFamily("Emerald", 150f, 0.54f)
    val TEAL = CuratedFamily("Teal", 185f, 0.34f)
    val AZURE = CuratedFamily("Azure", 215f, 0.54f)
    val BLUE = CuratedFamily("Blue", 250f, 0.42f)
    val VIOLET = CuratedFamily("Violet", 280f, 0.46f)
    val MAGENTA = CuratedFamily("Magenta", 315f, 0.46f)
    val ROSE = CuratedFamily("Rose", 345f, 0.54f)

    val families = listOf(
        CRIMSON, ORANGE, EMERALD, TEAL, AZURE,
        BLUE, VIOLET, MAGENTA, ROSE,
    )

    /** Approved pattern grid:
     *  Teal Azure Orange / Crimson Violet Magenta /
     *  Rose Blue Emerald, repeating every 3 rows
     *  with lightness flipped. */
    private val pattern = listOf(
        TEAL, AZURE, ORANGE,
        CRIMSON, VIOLET, MAGENTA,
        ROSE, BLUE, EMERALD,
    )

    /**
     * Instant fallback panel for a grid position:
     * unknown/grey/missing/unsampled cards paint this
     * on the first frame, never charcoal. Series
     * lists rotate the pattern by one row (+3).
     * Columns 1-6 extend by column modulo 3 with a
     * lightness flip past column 3; Home rows
     * (columns >= 32) walk the pattern in sequence.
     * The pattern alone cannot hold the visible law
     * across a 3-row repeat (9 families, 12 visible
     * cards), so the chunk solver keeps this colour
     * unless it would break Delta E against a
     * neighbour, and known cards solve around it.
     */
    fun fallbackPanel(
        index: Int,
        columns: Int,
        series: Boolean = false,
    ): Color {
        if (index < 0) return TEAL.panel
        val row: Int
        val col: Int
        if (columns >= 32) {
            row = index / 3
            col = index % 3
        } else {
            val cols = columns.coerceIn(1, 6)
            row = index / cols
            col = index % cols
        }
        val patternRow = (row + if (series) 1 else 0) % 3
        val family = pattern[patternRow * 3 + col % 3]
        val flipped = ((row / 3) + (col / 3)) % 2 == 1
        return if (flipped) {
            family.flippedPanel
        } else {
            family.panel
        }
    }

    /** Fallback candidate for the solver: spent
     *  unless it breaks the Delta E law. */
    fun fallbackCandidate(
        index: Int,
        columns: Int,
        series: Boolean = false,
    ): ColourCandidate = ColourCandidate.panelCandidate(
        panel = fallbackPanel(index, columns, series),
        weight = 0.9f,
    )

    private val paletteCache =
        java.util.concurrent.ConcurrentHashMap<Color, FeaturedPalette>()

    /** Instant first-frame palette for a position.
     *  Cached instances: peek allocates nothing. */
    fun fallbackPalette(
        index: Int,
        columns: Int,
        series: Boolean = false,
    ): FeaturedPalette {
        val panel = fallbackPanel(index, columns, series)
        return paletteCache.getOrPut(panel) {
            FeaturedPalette(
                primary = panel,
                secondary = null,
                candidates = listOf(
                    FeaturedColorCandidate(panel, 0.9f),
                ),
                panel = panel,
            )
        }
    }

    /** Position unknown (index -1 surfaces): stable
     *  family from the identity hash, still coloured,
     *  still never charcoal. */
    fun fallbackPaletteForIdentity(
        identity: String,
    ): FeaturedPalette {
        val family = families[
            (colourHash(identity).hashCode()
                .let { if (it < 0) -it else it }) %
                families.size
        ]
        return paletteCache.getOrPut(family.panel) {
            FeaturedPalette(
                primary = family.panel,
                secondary = null,
                candidates = listOf(
                    FeaturedColorCandidate(family.panel, 0.9f),
                ),
                panel = family.panel,
            )
        }
    }
}
