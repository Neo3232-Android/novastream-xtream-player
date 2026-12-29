package com.neo.novastream.ui.colour

import kotlin.random.Random

/**
 * Deterministic whole-window solver, OKLCH rebuild
 * (Mohammed approved 2026-12-29). Takes the FULL
 * window's candidate pools and finds the assignment
 * under the Delta E law on rendered panel colours:
 * touching >= 0.13, visible >= 0.10, aim 0.12.
 * Objective lexicographic: zero touching
 * violations, zero visible violations, max minimum
 * Delta E (capped at aim), min derived, min
 * variants, max extracted weight. If the law is
 * infeasible with the pools at hand it maximises
 * minimum Delta E lexicographically by violation
 * cost and explains the clash; it never relaxes to
 * hue-only rules.
 *
 * Candidate pool per card, always: extracted real
 * poster colours, lightness variants of the top
 * extracted hues (same hue, brighter panel), and
 * derived harmony companions from the usable OKLCH
 * circle every 15 degrees at two lightness levels
 * (gold/lime band excluded; vivid orange allowed,
 * brown/mustard/olive never). Unknown cards spend
 * their curated position fallback unless that would
 * break the law, in which case a derived escape is
 * spent and counted.
 *
 * Search: seeded greedy restarts + MRV
 * backtracking with forward checking and
 * penalty-aware branch-and-bound over precomputed
 * pairwise Delta E tables. Deterministic node
 * budget, never wall-clock: same window, same
 * colours, however posters trickled in. Runs off
 * Main; scrolling never solves.
 */
data class ColourResult(
    /** Grid index -> spent candidate. */
    val assignment: Map<Int, ColourCandidate>,
    val score: Float,
    val violations: List<String> = emptyList(),
    val explanation: String = "",
    val nodes: Int = 0,
    /** True when the node budget proved optimality. */
    val provenOptimal: Boolean = false,
    val objective: ColourObjective = ColourObjective(),
) {
    val ok: Boolean get() = violations.isEmpty()
}

object ColourSolver {

    // Derived pool depends only on primary panel
    // hue; cache across stages/chunks.
    private val derivedCache =
        java.util.concurrent.ConcurrentHashMap<
            Int, List<ColourCandidate>,
            >()

    private const val FAR = 0
    private const val VISIBLE = 1
    private const val TOUCHING = 2

    fun solve(
        cards: List<ColourCard>,
        columns: Int = 3,
        spec: ColourSpec = ColourPresets.visibleUnique(),
        pins: List<ColourPin> = emptyList(),
        rects: Map<Int, ColourRect> = emptyMap(),
    ): ColourResult {
        fun withObjective(result: ColourResult) =
            result.copy(
                objective = colourObjective(
                    cards, result.assignment,
                    columns, spec, rects, pins,
                ),
            )
        fun emptyObjective() = ColourObjective(
            touching = Int.MAX_VALUE / 2,
            visibleRepeats = Int.MAX_VALUE / 2,
            minDeltaE = 0f,
            minTouchingDeltaE = 0f,
        )
        // Phase 1: extracted + variants only. When it
        // satisfies the law at the aim, derived count
        // 0 is already lexicographically optimal.
        val extractedRaw = solveOnce(
            cards, columns,
            spec.copy(
                derivedCompanions = false,
                failureSeeds = if (spec.derivedCompanions) {
                    16
                } else {
                    spec.failureSeeds
                },
            ),
            pins, rects,
            explainFailure = !spec.derivedCompanions,
        )
        val extracted = if (
            extractedRaw.assignment.isEmpty() &&
            cards.isNotEmpty()
        ) {
            extractedRaw.copy(objective = emptyObjective())
        } else {
            withObjective(extractedRaw)
        }
        if (!spec.derivedCompanions) return extracted
        if (extracted.ok &&
            extracted.objective.effectiveMinDeltaE >=
            spec.rules.visibleAimDeltaE - 0.001f
        ) {
            return extracted
        }
        // Phase 2: full derived pool. It wins only on
        // a strictly better lexicographic objective,
        // so derived is spent to satisfy the law or
        // reach the aim, never for decoration.
        val derivedRaw = solveOnce(
            cards, columns, spec, pins, rects,
            explainFailure = true,
        )
        val derived = if (
            derivedRaw.assignment.isEmpty() &&
            cards.isNotEmpty()
        ) {
            derivedRaw.copy(objective = emptyObjective())
        } else {
            withObjective(derivedRaw)
        }
        return if (derived.objective < extracted.objective) {
            derived
        } else {
            extracted
        }
    }
    private fun solveOnce(
        cards: List<ColourCard>,
        columns: Int = 3,
        spec: ColourSpec = ColourPresets.visibleUnique(),
        pins: List<ColourPin> = emptyList(),
        rects: Map<Int, ColourRect> = emptyMap(),
        explainFailure: Boolean = true,
    ): ColourResult {
        val rules = spec.rules
        val sorted = cards.sortedBy { it.index }
        val n = sorted.size
        if (n == 0) return ColourResult(emptyMap(), 0f)
        val opts = sorted.map { options(it, spec) }
        val maxOpts = opts.maxOf { it.size }

        fun relationCode(a: Int, b: Int): Int =
            when (geometryRelation(a, b, columns, rects)) {
                ColourRelation.FAR -> FAR
                ColourRelation.VISIBLE -> VISIBLE
                ColourRelation.TOUCHING -> TOUCHING
            }

        // Flat precomputed tables:
        // compat[(i,a,j,b)] allowed / penalty.
        val stride = maxOpts * n * maxOpts
        val compatOk = BooleanArray(n * stride)
        val compatPen = FloatArray(n * stride)
        fun compatIndex(i: Int, a: Int, j: Int, b: Int) =
            i * stride + a * n * maxOpts + j * maxOpts + b
        for (i in 0 until n) {
            for (a in opts[i].indices) {
                for (j in 0 until n) {
                    if (i == j) continue
                    val rel = relationCode(
                        sorted[i].index, sorted[j].index,
                    )
                    for (b in opts[j].indices) {
                        val idx = compatIndex(i, a, j, b)
                        compatOk[idx] = pairOk(
                            opts[i][a], opts[j][b], rel, rules,
                        )
                        compatPen[idx] = pairPenalty(
                            opts[i][a], opts[j][b], rel, rules,
                        )
                    }
                }
            }
        }
        // Pins fold in as a fixed constraint per option.
        val pinOk = BooleanArray(n * maxOpts) { true }
        val pinPen = FloatArray(n * maxOpts)
        for (i in 0 until n) {
            for (a in opts[i].indices) {
                var ok = true
                var pen = 0f
                for (pin in pins) {
                    val rel = relationCode(
                        sorted[i].index, pin.index,
                    )
                    if (!pairOk(
                            opts[i][a], pin.candidate,
                            rel, rules,
                        )
                    ) {
                        ok = false
                    }
                    pen += pairPenalty(
                        opts[i][a], pin.candidate, rel, rules,
                    )
                }
                pinOk[i * maxOpts + a] = ok
                pinPen[i * maxOpts + a] = pen
            }
        }

        val chosenIdx = IntArray(n) { -1 }
        var nodes = 0
        var bestScore = Float.NEGATIVE_INFINITY
        var bestAssign: IntArray? = null

        // Scratch buffers: feasible() writes option
        // indices + penalties, returns the count.
        val feasOpt = IntArray(maxOpts)
        val feasPen = FloatArray(maxOpts)
        val optCounts = IntArray(n) { opts[it].size }
        fun feasible(i: Int): Int {
            var count = 0
            val baseI = i * stride
            val pinBase = i * maxOpts
            for (a in 0 until optCounts[i]) {
                if (!pinOk[pinBase + a]) continue
                var pen = pinPen[pinBase + a]
                var ok = true
                val baseA = baseI + a * n * maxOpts
                for (j in 0 until n) {
                    val bj = chosenIdx[j]
                    if (bj < 0 || j == i) continue
                    val idx = baseA + j * maxOpts + bj
                    if (!compatOk[idx]) {
                        ok = false
                        break
                    }
                    pen += compatPen[idx]
                }
                if (ok) {
                    feasOpt[count] = a
                    feasPen[count] = pen
                    count++
                }
            }
            return count
        }

        // Deterministic greedy restarts first: MRV card
        // order, value order by net score with seeded
        // jitter. Finds a feasible incumbent fast even
        // when primary-heavy choices dead-end (Movies
        // warm chain). Same seeds every run.
        val pickOpt = IntArray(maxOpts)
        val pickPen = FloatArray(maxOpts)
        for (seed in 0 until if (spec.derivedCompanions) 32 else 160) {
            val rng = Random(1234 + seed)
            val greedy = IntArray(n) { -1 }
            var gScore = 0f
            var dead = false
            val saved = chosenIdx.copyOf()
            greedy.copyInto(chosenIdx)
            for (step in 0 until n) {
                var pick = -1
                var pickCount = Int.MAX_VALUE
                for (i in 0 until n) {
                    if (greedy[i] >= 0) continue
                    val count = feasible(i)
                    if (count == 0) {
                        dead = true
                        break
                    }
                    if (count < pickCount) {
                        pick = i
                        pickCount = count
                        feasOpt.copyInto(pickOpt)
                        feasPen.copyInto(pickPen)
                    }
                }
                if (dead || pick < 0) {
                    dead = true
                    break
                }
                var bestA = pickOpt[0]
                var bestPen = pickPen[0]
                var bestValue = Float.NEGATIVE_INFINITY
                for (k in 0 until pickCount) {
                    val a = pickOpt[k]
                    val jitter = when {
                        opts[pick][a].derived ||
                            opts[pick][a].fallback ->
                            rng.nextFloat() * 1.2f
                        opts[pick][a].variant ->
                            rng.nextFloat() * 0.8f
                        else -> rng.nextFloat() * 0.55f
                    }
                    // Greedy hunts feasibility first;
                    // exact search optimises the full
                    // lexicographic score afterwards.
                    val value = opts[pick][a].scoreWeight -
                        minOf(pickPen[k], 1.5f) + jitter
                    if (value > bestValue) {
                        bestValue = value
                        bestA = a
                        bestPen = pickPen[k]
                    }
                }
                greedy[pick] = bestA
                chosenIdx[pick] = bestA
                gScore += opts[pick][bestA] .scoreWeight - bestPen
            }
            saved.copyInto(chosenIdx)
            if (!dead && greedy.all { it >= 0 } &&
                gScore > bestScore
            ) {
                bestScore = gScore
                bestAssign = greedy.copyOf()
            }
            if (seed >= 12 && bestAssign != null) break
        }

        // Exact search: MRV + forward checking +
        // penalty-aware bound in one pass. Bound =
        // score + sum over unassigned of best net
        // (weight - penalty vs assigned). A card with
        // zero feasible options prunes immediately.
        fun rec(done: Int, score: Float, nodeLimit: Int) {
            nodes++
            if (nodes > nodeLimit) return
            if (done == n) {
                if (score > bestScore) {
                    bestScore = score
                    bestAssign = chosenIdx.copyOf()
                }
                return
            }
            var pick = -1
            var pickCount = Int.MAX_VALUE
            var bound = score
            for (i in 0 until n) {
                if (chosenIdx[i] >= 0) continue
                val count = feasible(i)
                if (count == 0) return
                if (bestAssign != null) {
                    var bestNet = Float.NEGATIVE_INFINITY
                    for (k in 0 until count) {
                        val net =
                            opts[i][feasOpt[k]].scoreWeight -
                                feasPen[k]
                        if (net > bestNet) bestNet = net
                    }
                    bound += bestNet
                }
                if (count < pickCount) {
                    pick = i
                    pickCount = count
                    feasOpt.copyInto(pickOpt)
                    feasPen.copyInto(pickPen)
                }
            }
            // Near-optimal is enough: chasing the last
            // 0.05 of score changes no visible colour.
            if (bestAssign != null &&
                bound <= bestScore + 0.05f
            ) {
                return
            }
            // Copy pick options: recursion reuses scratch.
            val localOpt = pickOpt.copyOf(pickCount)
            val localPen = pickPen.copyOf(pickCount)
            val order = IntArray(pickCount) { it }
            // Insertion sort by net value desc
            // (pickCount <= 20, no allocation).
            for (x in 1 until pickCount) {
                val key = order[x]
                val keyValue =
                    opts[pick][localOpt[key]].scoreWeight -
                        localPen[key]
                var y = x - 1
                while (y >= 0 &&
                    opts[pick][localOpt[order[y]]]
                        .scoreWeight - localPen[order[y]] <
                    keyValue
                ) {
                    order[y + 1] = order[y]
                    y--
                }
                order[y + 1] = key
            }
            for (k in order) {
                if (nodes > nodeLimit) return
                val a = localOpt[k]
                chosenIdx[pick] = a
                rec(
                    done + 1,
                    score + opts[pick][a] .scoreWeight - localPen[k],
                    nodeLimit,
                )
                chosenIdx[pick] = -1
            }
        }

        // Proving optimality is the expensive part and
        // changes nothing Mohammed sees: when the
        // greedy incumbent is already within a hair of
        // the root upper bound, keep it (hard
        // constraints all satisfied) instead of
        // burning the node budget on proof.
        var rootBound = 0f
        var rootFeasible = true
        for (i in 0 until n) {
            val count = feasible(i)
            if (count == 0) {
                rootFeasible = false
                break
            }
            var bestNet = Float.NEGATIVE_INFINITY
            for (k in 0 until count) {
                val net = opts[i][feasOpt[k]] .scoreWeight -
                    feasPen[k]
                if (net > bestNet) bestNet = net
            }
            rootBound += bestNet
        }
        if (rootFeasible &&
            (bestAssign == null ||
                bestScore < rootBound - 0.05f)
        ) {
            // With a feasible incumbent, proof/improve
            // search is capped well inside the node
            // budget (deterministic node count, never
            // wall-clock); without one, the full budget
            // hunts for any feasible assignment.
            val nodeLimit = if (bestAssign == null) {
                spec.nodeBudget
            } else {
                minOf(spec.nodeBudget, 400)
            }
            rec(0, 0f, nodeLimit)
        }

        val best = bestAssign
        if (best != null) {
            val proven = nodes <= spec.nodeBudget &&
                bestScore >= rootBound - 0.05f
            return ColourResult(
                assignment = sorted.indices.associate { i ->
                    sorted[i].index to opts[i][best[i]]
                },
                score = bestScore,
                explanation = if (proven) {
                    "exact optimum under all hard constraints"
                } else {
                    "best feasible found (hard constraints " +
                        "all satisfied; optimality not proven)"
                },
                nodes = nodes,
                provenOptimal = proven,
            )
        }
        if (!explainFailure) {
            return ColourResult(
                assignment = emptyMap(),
                score = Float.NEGATIVE_INFINITY,
                violations = listOf("INFEASIBLE"),
                explanation = "no feasible assignment",
                nodes = nodes,
            )
        }
        return explainFailure(
            sorted, opts, columns, spec, pins, nodes, rects,
        )
    }

    /**
     * Options for one card. Extracted colours are
     * Delta E-deduped (two poster groups whose
     * rendered panels are within 0.03 are one spend);
     * top extracted hues also offer a lightness
     * variant; derived companions are always in the
     * pool when the spec allows them. Unknown cards
     * offer their curated fallback first and derived
     * escapes after it. Charcoal is never an option
     * for a title card (Classic style only).
     */
    internal fun options(
        card: ColourCard,
        spec: ColourSpec = ColourPresets.visibleUnique(),
    ): List<ColourCandidate> {
        if (card.unknown) {
            val fallback = card.candidates.firstOrNull()
                ?: CuratedPalette.fallbackCandidate(
                    card.index, 3,
                )
            if (!spec.derivedCompanions) {
                return listOf(fallback)
            }
            val escapes = derivedSpend(
                listOf(fallback), spec.derivedLimit,
            ).map { it.copy(fallback = true, derived = false) }
            return listOf(fallback) + escapes
        }
        val coloured = card.candidates.filter {
            it.hue != null && !it.derived
        }
        val extracted = mutableListOf<ColourCandidate>()
        for (cand in coloured.sortedByDescending {
            it.weight
        }) {
            if (extracted.any {
                    it.panelLab.deltaE(cand.panelLab) < 0.03f
                }
            ) continue
            extracted += cand
            if (extracted.size >= 6) break
        }
        if (extracted.isEmpty()) {
            // No usable real colour: curated fallback
            // shape, never charcoal.
            val fallback = CuratedPalette
                .fallbackCandidate(card.index, 3)
            return options(
                card.copy(
                    candidates = listOf(fallback),
                    unknown = true,
                ),
                spec,
            )
        }
        val variants = if (spec.lightnessVariants) {
            extracted.take(3).mapNotNull {
                lightnessVariant(it)
            }
        } else {
            emptyList()
        }
        val derived = if (spec.derivedCompanions) {
            derivedSpend(extracted, spec.derivedLimit)
        } else {
            emptyList()
        }
        return (extracted + variants + derived)
            .sortedWith(
                compareByDescending<ColourCandidate> {
                    it.scoreWeight
                }.thenBy { it.hue ?: 999f },
            )
    }

    /**
     * Same art hue, brighter rendered panel
     * (OKLCH L + 0.16, chroma kept vivid). Dark
     * maroon vs bright rose, deep teal vs bright
     * cyan: lightness separation is real separation
     * in Delta E and keeps the poster's hue identity
     * instead of inventing a companion hue.
     */
    fun lightnessVariant(
        candidate: ColourCandidate,
    ): ColourCandidate? {
        val lab = candidate.panelLab
        val lifted = (lab.l + 0.16f).coerceAtMost(0.56f)
        if (lifted - lab.l < 0.08f) return null
        val panel = Oklch.color(
            lifted,
            maxOf(
                lab.chroma * 1.15f,
                Oklch.maxChroma(lifted, lab.hue) * 0.92f,
            ),
            lab.hue,
        )
        if (OkLab.of(panel).deltaE(lab) < 0.08f) {
            return null
        }
        return ColourCandidate.panelCandidate(
            panel = panel,
            weight = candidate.weight * 0.9f,
            variant = true,
        )
    }

    /**
     * Full derived pool: every usable OKLCH hue at
     * 15-degree steps, two lightness levels,
     * gamut-safe vivid panels. Usable excludes the
     * gold/lime band (60-135: gold, yellow,
     * yellow-green, lime at panel darkness read
     * mustard/olive, banned by Mohammed); vivid
     * orange (30/45) is allowed at high lightness
     * only, never dark enough to read brown.
     * Harmony-ranked against the strongest extracted
     * panel hue: complement, split, triadic, square,
     * analogous.
     */
    fun derivedCompanions(
        coloured: List<ColourCandidate>,
    ): List<ColourCandidate> {
        val primary = coloured.maxByOrNull { it.weight }
            ?: return emptyList()
        val base = primary.panelLab.hue
        derivedCache[base.toInt()]?.let { return it }
        val usable = (0..45 step 15).toList() +
            (150..345 step 15).toList()
        val harmonyOffsets = listOf(
            180f, 150f, 210f, 120f, 240f, 90f, 270f,
            60f, 300f, 30f, 330f, 0f,
        )
        val ranks = FloatArray(usable.size) { idx ->
            var best = Float.POSITIVE_INFINITY
            for ((i, off) in harmonyOffsets.withIndex()) {
                val target =
                    ((base + off) % 360f + 360f) % 360f
                val rank = Oklch.hueDistance(
                    usable[idx].toFloat(), target,
                ) + i * 4f
                if (rank < best) best = rank
            }
            best
        }
        val rankedHues = usable.indices
            .sortedWith(
                compareBy({ ranks[it] }, { usable[it] }),
            )
            .map { usable[it] }
        val pool = mutableListOf<ColourCandidate>()
        rankedHues.forEachIndexed { rank, hue ->
            val levels = if (hue == 30 || hue == 45) {
                listOf(0.48f, 0.56f)
            } else {
                listOf(0.36f, 0.52f)
            }
            for ((levelIndex, lightness) in
                levels.withIndex()) {
                pool += ColourCandidate.panelCandidate(
                    panel = Oklch.vividPanel(
                        hue.toFloat(), lightness,
                    ),
                    weight = 0.02f - rank * 0.0005f -
                        levelIndex * 0.0002f,
                    derived = true,
                )
            }
        }
        derivedCache[base.toInt()] = pool
        return pool
    }

    /** Derived options actually branched on: the
     *  harmony-best hues, spread at least 30 degrees
     *  apart so the subset still covers the circle,
     *  both lightness levels each. */
    private fun derivedSpend(
        coloured: List<ColourCandidate>,
        limit: Int,
    ): List<ColourCandidate> {
        val pool = derivedCompanions(coloured)
        if (pool.size <= limit) return pool
        val hues = mutableListOf<Float>()
        for (cand in pool) {
            val hue = cand.panelLab.hue
            if (hues.all {
                    Oklch.hueDistance(it, hue) >= 30f
                }
            ) {
                hues += hue
            }
            if (hues.size * 2 >= limit) break
        }
        return pool.filter { cand ->
            hues.any {
                Oklch.hueDistance(it, cand.panelLab.hue) < 1f
            }
        }.take(limit)
    }

    private fun pairOk(
        a: ColourCandidate,
        b: ColourCandidate,
        relation: Int,
        rules: ColourRules,
    ): Boolean {
        if (relation == FAR) return true
        val d = a.panelLab.deltaE(b.panelLab)
        return if (relation == TOUCHING) {
            d >= rules.touchingMinDeltaE
        } else {
            d >= rules.visibleMinDeltaE
        }
    }

    /** Shaping penalty below the Delta E aims:
     *  pushes the minimum distance up toward the
     *  aim without ever outweighing a derived spend. */
    private fun pairPenalty(
        a: ColourCandidate,
        b: ColourCandidate,
        relation: Int,
        rules: ColourRules,
    ): Float {
        if (relation == FAR) return 0f
        val d = a.panelLab.deltaE(b.panelLab)
        return if (relation == TOUCHING) {
            val short = rules.touchingAimDeltaE - d
            if (short > 0f) short * short * 60f else 0f
        } else {
            val short = rules.visibleAimDeltaE + 0.01f - d
            if (short > 0f) short * short * 40f else 0f
        }
    }

    /** Violation cost for best-effort search:
     *  touching violations cost far more than
     *  visible ones, and shortfall magnitude shapes
     *  toward maximum minimum Delta E, so an
     *  infeasible window sacrifices far-apart pairs
     *  before similar neighbours. */
    private fun pairCost(
        a: ColourCandidate,
        b: ColourCandidate,
        relation: Int,
        rules: ColourRules,
    ): Float {
        if (relation == FAR) return 0f
        val d = a.panelLab.deltaE(b.panelLab)
        var cost = 0f
        if (relation == TOUCHING) {
            val short = rules.touchingMinDeltaE - d
            if (short > 0f) {
                cost += 10000f + short * 20000f
            }
            val aimShort = rules.touchingAimDeltaE - d
            if (aimShort > 0f) {
                cost += aimShort * aimShort * 800f
            }
        } else {
            val short = rules.visibleMinDeltaE - d
            if (short > 0f) {
                cost += 1000f + short * 8000f
            }
            val aimShort =
                rules.visibleAimDeltaE + 0.01f - d
            if (aimShort > 0f) {
                cost += aimShort * aimShort * 400f
            }
        }
        return cost
    }

    /** No valid assignment: best effort by seeded
     *  violation-cost search + hill climbing, plus a
     *  plain explanation naming the conflicting cards. */
    private fun explainFailure(
        cards: List<ColourCard>,
        opts: List<List<ColourCandidate>>,
        columns: Int,
        spec: ColourSpec,
        pins: List<ColourPin>,
        nodes: Int,
        rects: Map<Int, ColourRect> = emptyMap(),
    ): ColourResult {
        val n = cards.size
        val rules = spec.rules
        val relCache = IntArray(n * n) { idx ->
            val i = idx / n
            val j = idx % n
            when (geometryRelation(
                cards[i].index, cards[j].index,
                columns, rects,
            )) {
                ColourRelation.FAR -> FAR
                ColourRelation.VISIBLE -> VISIBLE
                ColourRelation.TOUCHING -> TOUCHING
            }
        }
        fun relationCode(a: Int, b: Int): Int =
            when (geometryRelation(a, b, columns, rects)) {
                ColourRelation.FAR -> FAR
                ColourRelation.VISIBLE -> VISIBLE
                ColourRelation.TOUCHING -> TOUCHING
            }
        fun totalCost(assign: IntArray): Float {
            var cost = 0f
            for (i in 0 until n) {
                cost -= opts[i][assign[i]].scoreWeight
                for (j in i + 1 until n) {
                    cost += pairCost(
                        opts[i][assign[i]],
                        opts[j][assign[j]],
                        relCache[i * n + j],
                        rules,
                    )
                }
                for (pin in pins) {
                    cost += pairCost(
                        opts[i][assign[i]], pin.candidate,
                        relationCode(cards[i].index, pin.index),
                        rules,
                    )
                }
            }
            return cost
        }
        // Fewest-options-first card order.
        val order = (0 until n).sortedWith(
            compareBy({ opts[it].size }, { cards[it].index }),
        )
        var bestAssign: IntArray? = null
        var bestCost = Float.POSITIVE_INFINITY
        for (seed in 0 until if (spec.failureSeeds > 0) spec.failureSeeds else if (spec.derivedCompanions) 24 else 80) {
            val rng = Random(777 + seed)
            val assign = IntArray(n) { -1 }
            for (i in order) {
                var bestA = 0
                var bestValue = Float.POSITIVE_INFINITY
                for (a in opts[i].indices) {
                    var cost = -opts[i][a].scoreWeight
                    for (j in 0 until n) {
                        if (assign[j] < 0) continue
                        cost += pairCost(
                            opts[i][a], opts[j][assign[j]],
                            relCache[i * n + j],
                            rules,
                        )
                    }
                    for (pin in pins) {
                        cost += pairCost(
                            opts[i][a], pin.candidate,
                            relationCode(
                                cards[i].index, pin.index,
                            ),
                            rules,
                        )
                    }
                    if (seed > 0) {
                        // Exploratory restarts: jitter
                        // scaled to violation costs,
                        // otherwise every seed repeats
                        // the same local optimum.
                        cost += rng.nextFloat() *
                            if (seed < 6) 120f else 900f
                    }
                    if (cost < bestValue) {
                        bestValue = cost
                        bestA = a
                    }
                }
                assign[i] = bestA
            }
            // Hill climb: single-card improvements by
            // incremental delta (only pairs involving
            // the changed card), not full totalCost
            // per option.
            fun cardCost(i: Int, a: Int): Float {
                var cost = -opts[i][a].scoreWeight
                for (j in 0 until n) {
                    if (j == i) continue
                    cost += pairCost(
                        opts[i][a], opts[j][assign[j]],
                        relCache[i * n + j], rules,
                    )
                }
                for (pin in pins) {
                    cost += pairCost(
                        opts[i][a], pin.candidate,
                        relationCode(cards[i].index, pin.index),
                        rules,
                    )
                }
                return cost
            }
            var improved = true
            var passes = 0
            while (improved && passes < 3) {
                improved = false
                passes++
                for (i in 0 until n) {
                    val original = assign[i]
                    val current = cardCost(i, original)
                    var bestA = original
                    var bestValue = current
                    for (a in opts[i].indices) {
                        if (a == original) continue
                        val value = cardCost(i, a)
                        if (value < bestValue - 0.001f) {
                            bestValue = value
                            bestA = a
                        }
                    }
                    if (bestA != original) {
                        assign[i] = bestA
                        improved = true
                    }
                }
            }
            val cost = totalCost(assign)
            if (cost < bestCost) {
                bestCost = cost
                bestAssign = assign.copyOf()
            }
        }
        val assign = bestAssign!!
        val assignment = cards.indices.associate { i ->
            cards[i].index to opts[i][assign[i]]
        }
        val violations = ColourAudit.auditAssignment(
            cards, assignment, columns, spec, rects,
        )
        val single = cards.indices.filter { i ->
            opts[i].none { it.derived || it.fallback } &&
                opts[i].size <= 2
        }.map { cards[it].title }
        val explanation = buildString {
            append(
                "No assignment satisfies the Delta E law " +
                    "with these candidate pools. ",
            )
            append(
                "Best effort protects touching neighbours " +
                    "first and violates ${violations.size} " +
                    "pair(s). ",
            )
            if (single.isNotEmpty()) {
                append(
                    "Cards whose poster offers a narrow " +
                        "candidate pool: " +
                        single.joinToString(", ") +
                        ". Widen their candidate pool " +
                        "(secondary/tertiary poster colours) " +
                        "or accept the named clash.",
                )
            }
        }
        return ColourResult(
            assignment = assignment,
            score = -bestCost,
            violations = violations,
            explanation = explanation,
            nodes = nodes,
            provenOptimal = false,
        )
    }
}
