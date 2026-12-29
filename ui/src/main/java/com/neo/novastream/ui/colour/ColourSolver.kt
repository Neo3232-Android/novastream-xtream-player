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
    val objective: ColourObjective = ColourObjective(),
) {
    val ok: Boolean get() = violations.isEmpty()
}

object ColourSolver {

    // Derived pool depends only on primary hue;
    // cache it across stages/chunks (background
    // solve budget, no per-stage regeneration).
    private val derivedCache =
        java.util.concurrent.ConcurrentHashMap<
            Int, List<ColourCandidate>,
            >()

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
        // Derived companions are ALWAYS in the pool
        // (v1.2.366). Search is two-phase for frame
        // budget: extracted-only first (min derived =
        // 0 is already optimal when it also has zero
        // same-family excess/close), then the full
        // derived pool only when it can improve the
        // lexicographic objective (same-family is
        // minimised before derived count) or when
        // extracted colours are infeasible. The better
        // objective wins; bounded search is flagged
        // provenOptimal=false when it cannot prove.
        fun withObjective(result: ColourResult) =
            result.copy(
                objective = colourObjective(
                    cards, result.assignment,
                    columns, spec, rects, pins,
                ),
            )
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
        )
        val extracted = if (extractedRaw.assignment.isEmpty() &&
            cards.isNotEmpty()
        ) {
            extractedRaw.copy(
                objective = ColourObjective(
                    touching = Int.MAX_VALUE / 2,
                    visibleRepeats = Int.MAX_VALUE / 2,
                ),
            )
        } else {
            withObjective(extractedRaw)
        }
        if (!spec.derivedCompanions) return extracted
        if (extracted.ok &&
            extracted.objective.sameFamilyExcess +
            extracted.objective.sameFamilyClose == 0
        ) {
            return extracted
        }
        val derivedRaw = solveOnce(
            cards, columns,
            when {
                extracted.ok -> spec.copy(nodeBudget = 800)
                // Single visible window (<=9 cards)
                // with extracted infeasible: full
                // every-15 pool + larger budget.
                // This is Mohammed's screenshot case;
                // zero touching is the gate.
                cards.size <= 9 -> spec.copy(
                    derivedLimit = 18,
                    nodeBudget = 12_000,
                )
                else -> spec
            },
            pins, rects,
            explainFailure = !extracted.ok,
        )
        var derived = if (derivedRaw.assignment.isEmpty() &&
            cards.isNotEmpty()
        ) {
            derivedRaw.copy(
                objective = ColourObjective(
                    touching = Int.MAX_VALUE / 2,
                    visibleRepeats = Int.MAX_VALUE / 2,
                ),
            )
        } else {
            withObjective(derivedRaw)
        }
        if (derived.objective.touching > 0 &&
            spec.derivedLimit < 18 &&
            spec.allowWideRetry
        ) {
            // Rare hard chunk: spend the full
            // every-15-degree pool with a larger
            // deterministic budget (background solve,
            // never scroll path).
            val wide = withObjective(
                solveOnce(
                    cards, columns,
                    spec.copy(
                        derivedLimit = 18,
                        nodeBudget = 12_000,
                    ),
                    pins, rects,
                ),
            )
            if (wide.objective < derived.objective) {
                derived = wide
            }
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
        for (seed in 0 until if (spec.derivedCompanions) 24 else 160) {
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
                        rng.nextFloat() * 1.2f
                    } else {
                        rng.nextFloat() * 0.55f
                    }
                    // Greedy hunts feasibility first:
                    // full same-family penalty would
                    // push it into derived dead ends.
                    // Exact search optimises the full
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
                minOf(spec.nodeBudget, 80)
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

    /** Charcoal is NEVER a competing candidate for
     *  colourful art (the grey-grid bug). It exists
     *  only when the poster genuinely sampled
     *  grey/B&W/snow, or the pool is empty. */
    internal fun options(
        card: ColourCard,
        spec: ColourSpec = ColourPresets.visibleUnique(),
    ): List<ColourCandidate> {
        val coloured = card.candidates.filter { it.hue != null }
        // Solver spends at most 8 hue-distinct real
        // groups; the persisted pool keeps top-12.
        val extracted = mutableListOf<ColourCandidate>()
        for (cand in coloured.sortedByDescending {
            it.weight
        }) {
            if (extracted.any {
                    hueDistance(it.hue!!, cand.hue!!) < 12f
                }
            ) continue
            extracted += cand
            if (extracted.size >= 8) break
        }
        // Pool is every usable hue at 15-degree
        // steps; solver spends the 12 harmony-best
        // (complement/split/triadic/square/analogous
        // spread) so chunk search stays in frame
        // budget off Main.
        val derived = if (spec.derivedCompanions &&
            !card.genuineCharcoal && coloured.isNotEmpty()
        ) derivedCompanions(coloured).take(spec.derivedLimit)
        else emptyList()
        val opts = if (card.genuineCharcoal ||
            coloured.isEmpty()
        ) {
            extracted + ColourCandidate.CHARCOAL
        } else {
            extracted + derived
        }
        // Deterministic order: weight desc, hue asc.
        return opts.sortedWith(
            compareByDescending<ColourCandidate> { it.scoreWeight }
                .thenBy { it.hue ?: 999f },
        )
    }

    /** Derived pool (v1.2.366): every usable
     *  rendered hue at 15-degree steps, harmony
     *  ranked against the strongest extracted hue,
     *  never clamped into another hue. Usable =
     *  rendered hue a title card can actually show:
     *  warm art hues 10-58 render plum and 58-98 is
     *  the banned olive/yellow-green band, so the
     *  usable rendered set is 0 plus 105..345. */
    fun derivedCompanions(
        coloured: List<ColourCandidate>,
    ): List<ColourCandidate> {
        val primary = coloured.maxByOrNull { it.weight }
            ?: return emptyList()
        val base = primary.hue ?: return emptyList()
        derivedCache[base.toInt()]?.let { return it }
        val usable = listOf(0f) +
            (105..345 step 15).map { it.toFloat() }
        // Harmony rank: complement, split-complement,
        // triadic, square, then analogous neighbours.
        val harmonyOffsets = listOf(
            180f, 150f, 210f, 120f, 240f, 90f, 270f,
            60f, 300f, 30f, 330f, 0f,
        )
        // Precompute ranks once: a comparator that
        // recomputes harmony per comparison was the
        // hard-chunk frame-budget bottleneck.
        val ranks = FloatArray(usable.size) { idx ->
            var best = Float.POSITIVE_INFINITY
            for ((i, off) in harmonyOffsets.withIndex()) {
                val target =
                    ((base + off) % 360f + 360f) % 360f
                val rank = hueDistance(usable[idx], target) +
                    i * 4f
                if (rank < best) best = rank
            }
            best
        }
        val ranked = usable.indices
            .sortedWith(
                compareBy({ ranks[it] }, { usable[it] }),
            )
            .map { usable[it] }
            .mapIndexed { rank, hue ->
                ColourCandidate(
                    color = androidx.compose.ui.graphics
                        .Color.hsl(hue, 0.72f, 0.42f),
                    weight = 0.02f - rank * 0.0005f,
                    hue = hue,
                    derived = true,
                )
            }
        derivedCache[base.toInt()] = ranked
        return ranked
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
        val d = hueDistance(ha, hb)
        var p = 0f
        if (a.family == b.family) {
            // Same-family visible is minimised BEFORE
            // derived count: a close (<45) same-family
            // pair costs more than one derived spend;
            // a far same-family pair (cap-2 excess
            // pressure) costs less than derived.
            p += rules.sameFamilyVisiblePenalty *
                if (d < 45f) 20f else 2.5f
        }
        // Maximise minimum distance, last objective:
        // small shaping only, never beats the terms
        // above.
        if (d < 60f) p += (60f - d) / 100f
        if (relation == TOUCHING &&
            d < rules.touchingPreferred
        ) {
            p += (rules.touchingPreferred - d) / 75f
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
                if (relation == TOUCHING) 10000f else 1000f
            } else {
                0f
            }
        }
        val d = hueDistance(ha, hb)
        var cost = 0f
        if (relation == TOUCHING) {
            if (a.family == b.family) cost += 10000f
            if (d < rules.touchingMinDist) {
                cost += 4000f +
                    (rules.touchingMinDist - d) * 10f
            }
        }
        if (d < rules.visibleMinDist) {
            cost += 1000f +
                (rules.visibleMinDist - d) * 5f
        }
        if (a.family == b.family && d < 45f) {
            cost += 100f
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
