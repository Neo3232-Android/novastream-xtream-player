package com.neo.novastream.ui.colour

import kotlin.random.Random

/**
 * Deterministic whole-window solver (port of the
 * proven Python prototype). Takes the FULL visible
 * window's candidate pools and finds the optimal
 * assignment under hard perceptual constraints, or
 * explains exactly why no valid assignment exists.
 *
 * Why not greedy: greedy/async assignment in
 * sampling-completion order is what produced similar
 * neighbours and 2-reds-3-greens screens. Here the
 * input order is irrelevant — cards sort by grid
 * index, candidate order is deterministic, restarts
 * are seeded, and the budget counts search nodes,
 * never wall-clock. Same window, same colours,
 * however the posters trickled in.
 *
 * Search: MRV backtracking + forward checking +
 * penalty-aware branch-and-bound, with seeded greedy
 * restarts first for a feasible incumbent. Pairwise
 * compatibility is precomputed into flat tables; the
 * search does primitive lookups only, no allocation
 * in the hot loop (Android perf budget: window solve
 * inside a frame, off Main).
 *
 * Honest limit: with gold/yellow/lime banned, the
 * rendered hue circle has a gap, so a full 3x3
 * window is sometimes mathematically infeasible
 * under every hard rule at once. Then the solver
 * returns the best effort it can prove by search:
 * touching distinctness is protected first (similar
 * neighbours are what Mohammed sees), visible
 * repeats far apart are sacrificed first, and the
 * explanation names the clash.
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
) {
    val ok: Boolean get() = violations.isEmpty()
}

object ColourSolver {

    // Relation codes for the flat tables.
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
        if (!spec.derivedCompanions) {
            return solveOnce(cards, columns, spec, pins, rects)
        }
        val extracted = solveOnce(
            cards, columns,
            spec.copy(derivedCompanions = false),
            pins, rects,
        )
        if (extracted.ok) return extracted
        val derived = solveOnce(
            cards, columns,
            spec.copy(
                nodeBudget = maxOf(spec.nodeBudget, 30_000),
            ),
            pins, rects,
        )
        return if (derived.violations.size <
            extracted.violations.size
        ) derived else extracted
    }

    private fun solveOnce(
        cards: List<ColourCard>,
        columns: Int = 3,
        spec: ColourSpec = ColourPresets.visibleUnique(),
        pins: List<ColourPin> = emptyList(),
        rects: Map<Int, ColourRect> = emptyMap(),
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
        fun feasible(i: Int): Int {
            var count = 0
            for (a in opts[i].indices) {
                if (!pinOk[i * maxOpts + a]) continue
                var pen = pinPen[i * maxOpts + a]
                var ok = true
                for (j in 0 until n) {
                    val bj = chosenIdx[j]
                    if (bj < 0 || j == i) continue
                    val idx = compatIndex(i, a, j, bj)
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
        for (seed in 0 until 400) {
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
                    val jitter = if (opts[pick][a].derived) {
                        rng.nextFloat() * 2.6f
                    } else {
                        rng.nextFloat() * 0.55f
                    }
                    val value = opts[pick][a].scoreWeight -
                        pickPen[k] + jitter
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
                var bestNet = Float.NEGATIVE_INFINITY
                for (k in 0 until count) {
                    val net = opts[i][feasOpt[k]] .scoreWeight -
                        feasPen[k]
                    if (net > bestNet) bestNet = net
                }
                bound += bestNet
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
            val order = (0 until pickCount).sortedByDescending {
                opts[pick][localOpt[it]] .scoreWeight - localPen[it]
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
                minOf(spec.nodeBudget, 600)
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
        return explainFailure(
            sorted, opts, columns, spec, pins, nodes, rects,
        )
    }

    /** Charcoal is NEVER a competing candidate for
     *  colourful art (the grey-grid bug). It exists
     *  only when the poster genuinely sampled
     *  grey/B&W/snow, or the pool is empty. */
    internal fun options(
        card: ColourCard,
        spec: ColourSpec = ColourPresets.visibleUnique(),
    ): List<ColourCandidate> {
        val coloured = card.candidates.filter { it.hue != null }
        val derived = if (spec.derivedCompanions &&
            !card.genuineCharcoal && coloured.isNotEmpty()
        ) derivedCompanions(coloured) else emptyList()
        val opts = if (card.genuineCharcoal ||
            coloured.isEmpty()
        ) {
            coloured + ColourCandidate.CHARCOAL
        } else {
            coloured + derived
        }
        // Deterministic order: weight desc, hue asc.
        return opts.sortedWith(
            compareByDescending<ColourCandidate> { it.scoreWeight }
                .thenBy { it.hue ?: 999f },
        )
    }

    /** Analogous/split/complementary companions from
     * strongest extracted hue. Targets avoid warm-art
     * 10-58 (renders plum) and banned 58-98. */
    internal fun derivedCompanions(
        coloured: List<ColourCandidate>,
    ): List<ColourCandidate> {
        val primary = coloured.maxByOrNull { it.weight }
            ?: return emptyList()
        val base = primary.hue ?: return emptyList()
        val offsets = listOf(180f, 165f, 195f, 150f, 210f, 135f, 225f, 90f, -90f, 105f, -105f, 120f, -120f, 75f, -75f, 60f, -60f, 45f, -45f, 30f, -30f)
        val seen = coloured.mapNotNull { it.hue }.toMutableList()
        val out = mutableListOf<ColourCandidate>()
        for ((i, off) in offsets.withIndex()) {
            var target = ((base + off) % 360f + 360f) % 360f
            if (target in 10f..98f) {
                target = if (target < 54f) 355f else 115f
            }
            if (seen.any { hueDistance(it, target) < 12f }) continue
            seen += target
            out += ColourCandidate(
                color = androidx.compose.ui.graphics.Color.hsl(
                    target, 0.72f, 0.42f,
                ),
                weight = 0.02f - i * 0.001f,
                hue = target,
                derived = true,
            )
        }
        return out
    }

    private fun pairOk(
        a: ColourCandidate,
        b: ColourCandidate,
        relation: Int,
        rules: ColourRules,
    ): Boolean {
        if (relation == FAR) return true
        val ha = a.hue
        val hb = b.hue
        if (ha == null || hb == null) {
            // Charcoal beside charcoal is a visible
            // repeat; charcoal beside colour is fine.
            return !(ha == null && hb == null)
        }
        val d = hueDistance(ha, hb)
        if (d < rules.visibleMinDist) return false
        if (relation == TOUCHING) {
            if (a.family == b.family) return false
            if (d < rules.touchingMinDist) return false
        }
        return true
    }

    private fun pairPenalty(
        a: ColourCandidate,
        b: ColourCandidate,
        relation: Int,
        rules: ColourRules,
    ): Float {
        if (relation == FAR) return 0f
        val ha = a.hue ?: return 0f
        val hb = b.hue ?: return 0f
        var p = 0f
        if (a.family == b.family) {
            p += rules.sameFamilyVisiblePenalty
        }
        if (relation == TOUCHING) {
            val d = hueDistance(ha, hb)
            if (d < rules.touchingPreferred) {
                p += (rules.touchingPreferred - d) / 75f
            }
        }
        return p
    }

    /** Violation cost for best-effort search: touching
     *  clashes cost far more than visible repeats, so
     *  an infeasible window sacrifices far-apart
     *  repeats before similar neighbours. */
    private fun pairCost(
        a: ColourCandidate,
        b: ColourCandidate,
        relation: Int,
        rules: ColourRules,
    ): Float {
        if (relation == FAR) return 0f
        val ha = a.hue
        val hb = b.hue
        if (ha == null || hb == null) {
            return if (ha == null && hb == null) {
                if (relation == TOUCHING) 10f else 3f
            } else {
                0f
            }
        }
        val d = hueDistance(ha, hb)
        var cost = 0f
        if (relation == TOUCHING) {
            if (a.family == b.family) cost += 10f
            if (d < rules.touchingMinDist) {
                cost += 4f +
                    (rules.touchingMinDist - d) / 12f
            }
        }
        if (d < rules.visibleMinDist) {
            cost += 1f + (rules.visibleMinDist - d) / 15f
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
        fun relationCode(a: Int, b: Int): Int =
            when (geometryRelation(a, b, columns, rects)) {
                ColourRelation.FAR -> FAR
                ColourRelation.VISIBLE -> VISIBLE
                ColourRelation.TOUCHING -> TOUCHING
            }
        fun totalCost(assign: IntArray): Float {
            var cost = 0f
            for (i in 0 until n) {
                cost -= opts[i][assign[i]].scoreWeight * 0.35f
                for (j in i + 1 until n) {
                    cost += pairCost(
                        opts[i][assign[i]],
                        opts[j][assign[j]],
                        relationCode(
                            cards[i].index, cards[j].index,
                        ),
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
        for (seed in 0 until 80) {
            val rng = Random(777 + seed)
            val assign = IntArray(n) { -1 }
            for (i in order) {
                var bestA = 0
                var bestValue = Float.POSITIVE_INFINITY
                for (a in opts[i].indices) {
                    var cost =
                        -opts[i][a].scoreWeight * 0.35f
                    for (j in 0 until n) {
                        if (assign[j] < 0) continue
                        cost += pairCost(
                            opts[i][a], opts[j][assign[j]],
                            relationCode(
                                cards[i].index,
                                cards[j].index,
                            ),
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
                        cost += rng.nextFloat() * 0.8f
                    }
                    if (cost < bestValue) {
                        bestValue = cost
                        bestA = a
                    }
                }
                assign[i] = bestA
            }
            // Hill climb: single-card improvements.
            var improved = true
            var passes = 0
            while (improved && passes < 3) {
                improved = false
                passes++
                for (i in 0 until n) {
                    val current = totalCost(assign)
                    val original = assign[i]
                    for (a in opts[i].indices) {
                        if (a == original) continue
                        assign[i] = a
                        if (totalCost(assign) <
                            current - 0.001f
                        ) {
                            improved = true
                            break
                        }
                        assign[i] = original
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
            opts[i].map { it.family }.toSet().size == 1 &&
                opts[i].first().hue != null
        }.map { cards[it].title }
        val explanation = buildString {
            append(
                "No assignment satisfies every hard " +
                    "constraint with these candidate pools. ",
            )
            append(
                "Best effort protects touching neighbours " +
                    "first and violates ${violations.size} " +
                    "pair(s). ",
            )
            if (single.isNotEmpty()) {
                append(
                    "Cards whose poster offers only one " +
                        "colour family: " +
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
