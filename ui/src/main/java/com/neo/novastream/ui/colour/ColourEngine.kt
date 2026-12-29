package com.neo.novastream.ui.colour

import android.os.Handler
import android.os.Looper
import com.neo.novastream.data.UiData
import com.neo.novastream.ui.FeaturedColorCandidate
import com.neo.novastream.ui.FeaturedColorTool
import com.neo.novastream.ui.FeaturedPalette
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.Executors

/**
 * Title Card Colour Engine integration (v1.2.364 fix).
 *
 * v1.2.363 shipped a sound solver but starved it:
 * Movies/Series passed Animation v2's -1 sentinel as
 * the colour index, first-paint peek greedily assigned
 * and persisted one card at a time, and |c7 primaries
 * became pins. This engine is window-first instead:
 *
 * - Every surface passes a real colorIndex, separate
 *   from Animation v2's index sentinel.
 * - [peekPersisted] only reads a |c9 candidate pool
 *   and enqueues it for the window solve. It never
 *   assigns, commits, or persists a chosen primary.
 *   The only first-frame colour peek returns is an
 *   already-solved window assignment from this
 *   session (overlap scroll / back / tab).
 * - Visible + next-row cards buffer briefly, then
 *   solve together off Main. Solved assignments are
 *   cached per session+identity+index, so overlapping
 *   windows reuse shown colours as pins and only new
 *   cards solve around them.
 * - Persistence is pools only under |c9. |c6/|c7/|c8
 *   decisions are ignored and posters re-extract a
 *   fresh top-12 pool. A chosen colour is never
 *   persisted as a pin; a touching clash is never
 *   placed as a pin for later windows.
 * - Fallback order: strict pool, widened pool
 *   (yellow/gold secondaries at reduced weight),
 *   relax visible-distance, only then best-effort
 *   touching. Diagnostics name the stage used.
 * - No stutters: solving on one FIFO thread off
 *   Main, sampling on the bounded 2-worker queue,
 *   per-card StateFlow, remembered brushes card-side.
 */
object ColourEngine {
    private const val MAX = 512
    private const val MAX_SESSIONS = 24
    const val CACHE_SUFFIX = "|c9"

    data class Diagnostics(
        val solveMs: Float = 0f,
        val nodes: Int = 0,
        val cacheHits: Int = 0,
        val cacheMisses: Int = 0,
        val violations: List<String> = emptyList(),
        val explanation: String = "",
        /** strict / widened / relax-visible / best-effort */
        val stage: String = "",
        val derivedCount: Int = 0,
        val derivedPercent: Float = 0f,
        val warmOnlyPercent: Float = 0f,
        val poolFamilyCoverage: Float = 0f,
    )

    @Volatile
    var diagnostics = Diagnostics()
        private set

    private class Session {
        val placed = LinkedHashMap<Int, FeaturedPalette>()
        val solvedByKey =
            LinkedHashMap<String, FeaturedPalette>()
        val solvedByIdentity =
            LinkedHashMap<String, FeaturedPalette>()
        val indexByIdentity =
            LinkedHashMap<String, Int>()
        val provisionalIdentities = mutableSetOf<String>()
        val pending = mutableListOf<Pending>()
        var flushScheduled = false
        var flushGeneration = 0
        var rects: Map<Int, ColourRect> = emptyMap()
        var expectedIndices: Set<Int> = emptySet()
        var columns: Int = 3
        val provisional = mutableMapOf<String, FeaturedPalette>()
    }

    private class Pending(
        val key: String,
        var sampled: FeaturedPalette,
        var index: Int,
        var columns: Int,
        val callbacks: MutableList<(FeaturedPalette) -> Unit>,
    ) {
        val identity: String
            get() = key.split('|').take(2)
                .joinToString("|")
    }

    private val solvedFlows =
        java.util.concurrent.ConcurrentHashMap<
            String, MutableStateFlow<FeaturedPalette?>,
            >()

    fun solvedFlow(
        identity: String,
        session: String,
    ): StateFlow<FeaturedPalette?> =
        solvedFlows.getOrPut("$session|$identity") {
            MutableStateFlow(peek(identity, session))
        }

    private val _solvedVersion = MutableStateFlow(0)
    val solvedVersion: StateFlow<Int> =
        _solvedVersion.asStateFlow()

    private val handler: Handler? by lazy {
        runCatching { Handler(Looper.getMainLooper()) }
            .getOrNull()
    }

    private val solveScope = CoroutineScope(
        Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "colour-engine-solve").apply {
                isDaemon = true
            }
        }.asCoroutineDispatcher(),
    )
    private val flushLock = Any()

    private val sessions =
        object : LinkedHashMap<String, Session>(
            16, 0.75f, true,
        ) {
            override fun removeEldestEntry(
                e: MutableMap.MutableEntry<String, Session>,
            ) = size > MAX_SESSIONS
        }

    private fun session(name: String): Session =
        sessions.getOrPut(name) { Session() }

    /** Fresh sampled keys canonicalize to |c9. Stored
     *  |c6/|c7/|c8 entries are never read as pools/pins;
     *  see [peekPersisted]. */
    fun canonicalKey(key: String): String {
        val base = key.replace(Regex("\\|c\\d+$"), "")
        return base + CACHE_SUFFIX
    }

    fun isCurrentCacheKey(key: String): Boolean =
        key.endsWith(CACHE_SUFFIX)

    @Synchronized
    fun peek(
        identity: String,
        session: String = "default",
        index: Int = -1,
    ): FeaturedPalette? {
        val s = sessions[session] ?: return null
        if (identity in s.provisionalIdentities) return null
        val solved = s.solvedByIdentity[identity]
            ?: return null
        val solvedIndex = s.indexByIdentity[identity]
        // Same title at a new grid position is a new
        // window problem, not a pin from the old one.
        if (index >= 0 && solvedIndex != null &&
            solvedIndex != index &&
            true
        ) {
            return null
        }
        return solved
    }

    /**
     * Window-first peek: return only an already-solved
     * session assignment (first frame on overlap
     * scroll/back/tab). A persisted |c9 pool is
     * enqueued for the off-Main window solve and null
     * is returned — peek never greedily assigns,
     * commits, or persists a primary. |c6/|c7/|c8 pools
     * are ignored so the poster re-extracts top-12.
     */
    fun peekPersisted(
        identity: String,
        session: String = "default",
        index: Int = -1,
        columns: Int = 3,
    ): FeaturedPalette? {
        peek(identity, session, index)?.let {
            diagnostics = diagnostics.copy(
                cacheHits = diagnostics.cacheHits + 1,
            )
            return it
        }
        if (index < 0) {
            diagnostics = diagnostics.copy(
                cacheMisses = diagnostics.cacheMisses + 1,
            )
            return null
        }
        val (key, raw) = UiData.bridge
            .titleCardColorForIdentity(identity)
            ?: run {
                diagnostics = diagnostics.copy(
                    cacheMisses = diagnostics.cacheMisses + 1,
                )
                return null
            }
        if (!isCurrentCacheKey(key)) {
            diagnostics = diagnostics.copy(
                cacheMisses = diagnostics.cacheMisses + 1,
            )
            return null
        }
        val pool = FeaturedColorTool.decodeCandidates(raw)
        if (pool.isEmpty()) {
            diagnostics = diagnostics.copy(
                cacheMisses = diagnostics.cacheMisses + 1,
            )
            return null
        }
        diagnostics = diagnostics.copy(
            cacheHits = diagnostics.cacheHits + 1,
        )
        submit(
            key,
            FeaturedPalette(
                primary = pool.first().color,
                secondary = pool.getOrNull(1)?.color,
                candidates = pool,
            ),
            index, columns, session,
        ) { }
        return null
    }

    /** Persist a candidate POOL only (extraction
     *  primary + top-12 candidates), never a chosen
     *  assignment. Existing |c9 pool wins. */
    fun persistPool(key: String, palette: FeaturedPalette) {
        val canonical = canonicalKey(key)
        val pool = FeaturedColorTool
            .sanitize(palette.candidates).take(12)
            .ifEmpty { optionsFor(palette, widen = true) }
        val existingRaw = UiData.bridge.titleCardColor(canonical)
        if (existingRaw != null) {
            val existing = FeaturedColorTool.decodeCandidates(existingRaw)
            fun families(list: List<FeaturedColorCandidate>) =
                list.map {
                    megaFamily(FeaturedColorTool.renderedHueOf(it.color))
                }.toSet().size
            // Refresh stale/narrow pools; keep richer existing.
            if (families(existing) > families(pool) ||
                (families(existing) == families(pool) &&
                    existing.size >= pool.size)
            ) return
        }
        UiData.bridge.saveTitleCardColor(
            canonical,
            FeaturedColorTool.encodePaletteWithCandidates(
                palette.primary, palette.secondary, pool,
            ),
        )
    }

    /**
     * Synchronous window flush for tests/diagnostics.
     * Production cards use [submit]/[peekPersisted];
     * this is not a greedy one-card assign — it goes
     * through the same buffered window solve + pins.
     */
    fun assign(
        key: String,
        sampled: FeaturedPalette,
        index: Int = -1,
        columns: Int = 3,
        session: String = "default",
    ): FeaturedPalette {
        var result: FeaturedPalette? = null
        submit(key, sampled, index, columns, session) {
            result = it
        }
        if (result == null) flush(session)
        return result
            ?: peek(
                canonicalKey(key).split('|').take(2)
                    .joinToString("|"),
                session, index,
            )
            ?: sampled
    }

    fun solveWindow(
        cards: List<ColourCard>,
        columns: Int = 3,
        spec: ColourSpec = ColourPresets.visibleUnique(),
        pins: List<ColourPin> = emptyList(),
        rects: Map<Int, ColourRect> = emptyMap(),
    ): ColourResult {
        val started = System.nanoTime()
        val result = ColourSolver.solve(
            cards, columns, spec, pins, rects,
        )
        recordDiagnostics(result, started, "strict")
        return result
    }

    private fun recordDiagnostics(
        result: ColourResult,
        startedNanos: Long,
        stage: String,
    ) {
        diagnostics = diagnostics.copy(
            solveMs = (System.nanoTime() - startedNanos) /
                1_000_000f,
            nodes = result.nodes,
            violations = result.violations,
            explanation = result.explanation,
            stage = stage,
            derivedCount = result.assignment.values.count { it.derived },
            derivedPercent = if (result.assignment.isEmpty()) 0f else
                result.assignment.values.count { it.derived } * 100f /
                    result.assignment.size,
        )
    }

    internal fun optionsFor(
        sampled: FeaturedPalette,
        widen: Boolean = false,
    ): List<FeaturedColorCandidate> {
        val sanitized = FeaturedColorTool.sanitize(
            sampled.candidates,
        )
        fun isYellow(c: FeaturedColorCandidate): Boolean {
            val hsl = FeaturedColorTool.hslOf(c.color)
            return hsl.hue in 40f..58f &&
                hsl.saturation >= 0.07f
        }
        val nonYellow = sanitized.filterNot { isYellow(it) }
        val clean = if (widen) {
            // Widened fallback: yellow/gold secondaries
            // return at reduced weight, after every
            // non-yellow real colour. Rendered panel
            // hue still judges neighbours (warm plum),
            // so Seniors never renders mustard.
            nonYellow + sanitized.filter { isYellow(it) }
                .map { it.copy(weight = it.weight * 0.55f) }
        } else {
            nonYellow.ifEmpty { sanitized }
        }
        return clean.ifEmpty {
            listOf(
                FeaturedColorCandidate(sampled.primary, 1f),
            )
        }.take(12)
    }

    private fun pinsFor(
        s: Session,
        indices: List<Int>,
        columns: Int,
        rects: Map<Int, ColourRect> = s.rects,
    ): List<ColourPin> {
        if (indices.all { it < 0 }) return emptyList()
        return s.placed.entries
            .filter { (placedIndex, _) ->
                placedIndex !in indices && indices.any {
                    it >= 0 && geometryRelation(
                        it, placedIndex, columns, rects,
                    ) != ColourRelation.FAR
                }
            }
            .map { (placedIndex, palette) ->
                ColourPin(
                    placedIndex,
                    ColourCandidate.of(
                        FeaturedColorCandidate(
                            palette.primary, 1f,
                        ),
                    ),
                )
            }
    }

    @Synchronized
    private fun commit(
        s: Session,
        session: String,
        key: String,
        sampled: FeaturedPalette,
        options: List<FeaturedColorCandidate>,
        chosen: FeaturedColorCandidate,
        index: Int,
        touchingClash: Boolean,
    ): FeaturedPalette {
        val identity = key.split('|').take(2)
            .joinToString("|")
        val secondary = sampled.secondary?.takeIf {
            FeaturedColorTool.isAllowedCandidate(it)
        } ?: options.firstOrNull {
            it.color != chosen.color
        }?.color
        val assigned = FeaturedPalette(
            primary = chosen.color,
            secondary = secondary,
            candidates = options,
        )
        s.solvedByKey[key] = assigned
        s.solvedByIdentity[identity] = assigned
        s.indexByIdentity[identity] = index
        if (touchingClash) {
            // Paint best-effort, but never pin a clash
            // for later windows and never persist it.
            s.provisionalIdentities += identity
            if (s.placed[index] == assigned) {
                s.placed.remove(index)
            }
        } else {
            s.provisionalIdentities -= identity
            if (index >= 0) {
                s.placed[index] = assigned
                while (s.placed.size > MAX) {
                    s.placed.remove(s.placed.keys.first())
                }
            }
        }
        _solvedVersion.value += 1
        if (!touchingClash) {
            solvedFlows["$session|$identity"]?.value = assigned
        }
        trim(s.solvedByKey)
        trim(s.solvedByIdentity)
        // Pool only: extraction primary + candidates.
        // The chosen colour above is session state,
        // never a persisted pin.
        persistPool(key, sampled)
        return assigned
    }

    private fun trim(
        map: LinkedHashMap<String, FeaturedPalette>,
    ) {
        while (map.size > MAX) {
            map.remove(map.keys.first())
        }
    }

    private fun windowSize(columns: Int): Int =
        if (columns >= 32) 12
        else (columns.coerceIn(1, 6) * 4).coerceAtMost(24)

    /**
     * Buffer a card's pool for the visible+next-row
     * window solve off Main. Already-solved overlap
     * cards callback immediately (first frame).
     */
    fun submit(
        key: String,
        sampled: FeaturedPalette,
        index: Int,
        columns: Int,
        session: String,
        callback: (FeaturedPalette) -> Unit,
    ) {
        val canonical = canonicalKey(key)
        val identity = canonical.split('|').take(2)
            .joinToString("|")
        var immediate: FeaturedPalette? = null
        var flushNow = false
        synchronized(this) {
            val s = session(session)
            immediate = peek(identity, session, index)
            if (immediate == null) {
                val existing = s.pending
                    .firstOrNull { it.identity == identity }
                if (existing != null) {
                    existing.sampled = sampled
                    existing.index = index
                    existing.columns = columns
                    existing.callbacks += callback
                } else {
                    s.pending += Pending(
                        canonical, sampled, index, columns,
                        mutableListOf(callback),
                    )
                }
                flushNow = s.pending.size >=
                    windowSize(columns)
                if (!flushNow && !s.flushScheduled) {
                    s.flushScheduled = true
                    val generation = ++s.flushGeneration
                    handler?.postDelayed(
                        {
                            flushScheduled(session, generation)
                        }, 50,
                    )
                }
            }
        }
        immediate?.let(callback)
        if (flushNow) flushAsync(session)
    }

    /** Visual neighbour graph from LazyGrid layoutInfo:
     * visible+partial rects; expected = visible + next row. */
    fun updateVisibleWindow(
        session: String,
        rects: List<ColourRect>,
        columns: Int,
    ) {
        if (rects.isEmpty()) return
        var shouldFlush = false
        synchronized(this) {
            val s = session(session)
            s.rects = rects.associateBy { it.index }
            s.columns = columns
            val maxIndex = rects.maxOf { it.index }
            s.expectedIndices =
                rects.map { it.index }.toSet() +
                    (maxIndex + 1..maxIndex + columns).toSet()
            shouldFlush = s.pending.any {
                it.index in s.expectedIndices
            }
        }
        if (shouldFlush) solveScope.launch { flush(session, complete = false) }
    }

    /** Precompute sequential windows from persisted pools
     * ahead of scroll (pool-only peek enqueues solve). */
    fun precomputePools(
        session: String,
        identities: List<String>,
        startIndex: Int,
        columns: Int,
    ) {
        identities.forEachIndexed { offset, identity ->
            peekPersisted(
                identity, session,
                startIndex + offset, columns,
            )
        }
    }

    private fun flushScheduled(
        session: String,
        generation: Int,
    ) {
        synchronized(this) {
            val s = sessions[session] ?: return
            if (generation != s.flushGeneration) return
        }
        flushAsync(session)
    }

    private fun flushAsync(session: String) {
        solveScope.launch { flush(session) }
    }

    private data class StagedResult(
        val result: ColourResult,
        val stage: String,
        val optionsByKey:
            Map<String, List<FeaturedColorCandidate>>,
    )

    /** Fallback ladder: widen pool first, relax
     *  visible distance next, touching last. */
    private fun solveStaged(
        ready: List<Pending>,
        columns: Int,
        spec: ColourSpec,
        pins: List<ColourPin>,
        rects: Map<Int, ColourRect> = emptyMap(),
    ): StagedResult {
        fun cardsFor(
            optionsByKey:
                Map<String, List<FeaturedColorCandidate>>,
        ) = ready.map { pending ->
            ColourCard(
                index = pending.index,
                title = pending.key,
                candidates = optionsByKey[pending.key]
                    .orEmpty().map {
                        ColourCandidate.of(it)
                    },
            )
        }
        val strictOptions = ready.associate {
            it.key to optionsFor(it.sampled, widen = false)
        }
        val widenedOptions = ready.associate {
            it.key to optionsFor(it.sampled, widen = true)
        }
        fun relaxed(visible: Float) = spec.copy(
            rules = spec.rules.copy(
                visibleMinDist = minOf(
                    spec.rules.visibleMinDist, visible,
                ),
            ),
        )
        val extractedSpec = spec.copy(derivedCompanions = false)
        val stages = listOf(
            Triple("strict", strictOptions, extractedSpec),
            Triple("widened", widenedOptions, extractedSpec),
            // Derived only when extracted infeasible.
            Triple("derived", widenedOptions, spec),
            Triple(
                "relax-visible-18", widenedOptions,
                relaxed(18f),
            ),
            Triple(
                "relax-visible-0", widenedOptions,
                relaxed(0f),
            ),
        ).distinctBy {
            it.first + it.third.rules.visibleMinDist +
                it.second.hashCode()
        }
        var best: StagedResult? = null
        for ((stage, options, stageSpec) in stages) {
            val result = ColourSolver.solve(
                cards = cardsFor(options),
                columns = columns,
                spec = stageSpec,
                pins = pins,
                rects = rects,
            )
            val staged = StagedResult(result, stage, options)
            if (result.violations.isEmpty()) return staged
            val touching = result.violations.count {
                it.startsWith("TOUCHING")
            }
            val bestTouching = best?.result?.violations
                ?.count { it.startsWith("TOUCHING") }
                ?: Int.MAX_VALUE
            if (touching < bestTouching ||
                (touching == bestTouching &&
                    result.violations.size <
                    (best?.result?.violations?.size
                        ?: Int.MAX_VALUE))
            ) {
                best = staged
            }
            // Do not stop at a zero-touching best
            // effort: later stages relax visible
            // distance and may remove the repeat too.
        }
        return best!!.copy(stage = "best-effort")
    }

    /**
     * Solve the buffered window now. Synchronous for
     * tests/diagnostics; submit path calls off Main.
     */
    fun flush(session: String) = flush(session, complete = true)

    fun flush(session: String, complete: Boolean) {
        synchronized(flushLock) {
            val ready: List<Pending>
            val rects: Map<Int, ColourRect>
            val expected: Set<Int>
            synchronized(this) {
                val s = sessions[session] ?: return
                s.flushScheduled = false
                s.flushGeneration += 1
                val sortedPending = s.pending
                    .filter { it.index >= 0 }
                    .sortedWith(
                        compareBy({ it.index }, { it.key }),
                    )
                    .distinctBy { it.index }
                rects = s.rects
                expected = s.expectedIndices
                val cols = sortedPending.firstOrNull()?.columns
                    ?: s.columns
                val covered = expected.isNotEmpty() &&
                    expected.all { idx ->
                        sortedPending.any { it.index == idx } ||
                            s.placed.containsKey(idx) ||
                            s.solvedByIdentity.values.isNotEmpty() &&
                            s.indexByIdentity.values.contains(idx)
                    }
                val isComplete = complete || covered ||
                    sortedPending.size >= windowSize(cols)
                if (!isComplete) {
                    // Partial window: provisional solve for
                    // diagnostics only. No callback, no pin,
                    // peek stays null; pending retained and
                    // re-solved when window completes.
                    if (sortedPending.isNotEmpty()) {
                        val pins = pinsFor(
                            s, sortedPending.map { it.index }, cols,
                        )
                        val staged = solveStaged(
                            sortedPending, cols,
                            ColourPresets.forSession(session),
                            pins, rects,
                        )
                        recordDiagnostics(
                            staged.result,
                            System.nanoTime(), "provisional",
                        )
                        sortedPending.forEach { pending ->
                            pending.identity.let {
                                s.provisionalIdentities += it
                            }
                        }
                    }
                    return
                }
                // Sequential windows: solve one window,
                // retain the rest for the next solve.
                ready = sortedPending.take(windowSize(cols))
                val readyKeys = ready.map { it.key }.toSet()
                s.pending.removeAll { it.key in readyKeys }
                if (s.pending.isNotEmpty()) {
                    // Next sequential window off Main.
                    handler?.post { solveScope.launch { flush(session, complete = false) } }
                }
            }
            if (ready.isEmpty()) return
            val columns = ready.first().columns
            val pins = synchronized(this) {
                pinsFor(
                    session(session),
                    ready.map { it.index },
                    columns, rects,
                )
            }
            val started = System.nanoTime()
            val staged = solveStaged(
                ready, columns,
                ColourPresets.forSession(session), pins, rects,
            )
            recordDiagnostics(
                staged.result, started, staged.stage,
            )
            diagnostics = diagnostics.copy(
                warmOnlyPercent = if (ready.isEmpty()) 0f else
                    ready.count { pending ->
                        staged.optionsByKey[pending.key].orEmpty()
                            .map {
                                megaFamily(
                                    FeaturedColorTool
                                        .renderedHueOf(it.color),
                                )
                            }.toSet() == setOf(MegaFamily.WARM)
                    } * 100f / ready.size,
                poolFamilyCoverage = if (ready.isEmpty()) 0f else
                    ready.map { pending ->
                        staged.optionsByKey[pending.key].orEmpty()
                            .map {
                                megaFamily(
                                    FeaturedColorTool
                                        .renderedHueOf(it.color),
                                )
                            }.toSet().size
                    }.average().toFloat(),
            )
            val touchingKeys = staged.result.violations
                .filter { it.startsWith("TOUCHING") }
            for (pending in ready) {
                val options = staged.optionsByKey[pending.key]
                    .orEmpty()
                val assignedCandidate = staged.result
                    .assignment[pending.index]
                val chosenColor = assignedCandidate?.color
                val chosen = options.firstOrNull {
                    it.color == chosenColor
                } ?: FeaturedColorCandidate(
                    chosenColor ?: options.first().color,
                    assignedCandidate?.weight ?: 0.02f,
                )
                val clash = touchingKeys.any {
                    it.contains("'${pending.key}'")
                }
                val solved = synchronized(this) {
                    commit(
                        session(session), session,
                        pending.key, pending.sampled,
                        options, chosen, pending.index,
                        touchingClash = clash,
                    )
                }
                pending.callbacks.forEach { it(solved) }
            }
        }
    }

    @Synchronized
    fun clearForTest() {
        sessions.clear()
        solvedFlows.clear()
        _solvedVersion.value = 0
        diagnostics = Diagnostics()
    }
}

/**
 * Bounded FIFO sampling queue: 2 workers, visible
 * cards first. Nothing is dropped — every queued
 * sample eventually runs (the v5 tryAcquire drop
 * left colourful cards charcoal). Prefetch submits
 * at background priority on the same workers, so
 * prefetch never spawns a thread per poster and
 * never competes with visible sampling or scroll.
 */
object ArtColorSamplingQueue {
    private class Job<T>(
        val priority: Int,
        val sequence: Long,
        val task: () -> T,
    ) : Comparable<Job<T>> {
        val future =
            java.util.concurrent.CompletableFuture<T>()
        override fun compareTo(other: Job<T>): Int =
            compareValuesBy(
                this, other,
                { it.priority }, { it.sequence },
            )
    }

    private val queue =
        java.util.concurrent.PriorityBlockingQueue<Job<*>>()
    private val sequence =
        java.util.concurrent.atomic.AtomicLong(0)
    @Volatile private var started = false

    private fun ensureWorkers() {
        if (started) return
        synchronized(this) {
            if (started) return
            started = true
            repeat(2) { worker ->
                Thread({
                    while (true) {
                        val job = queue.take()
                        @Suppress("UNCHECKED_CAST")
                        val typed = job as Job<Any?>
                        runCatching { typed.task() }
                            .onSuccess {
                                typed.future.complete(it)
                            }
                            .onFailure {
                                typed.future
                                    .completeExceptionally(it)
                            }
                    }
                }, "art-color-sample-$worker").apply {
                    isDaemon = true
                    start()
                }
            }
        }
    }

    fun <T> submit(
        visible: Boolean = true,
        task: () -> T,
    ): T {
        ensureWorkers()
        val job = Job(
            if (visible) 0 else 1,
            sequence.getAndIncrement(), task,
        )
        queue.put(job)
        return job.future.get()
    }

    /** Fire-and-forget on the same bounded workers. */
    fun submitAsync(
        visible: Boolean = false,
        task: () -> Unit,
    ) {
        ensureWorkers()
        queue.put(
            Job(
                if (visible) 0 else 1,
                sequence.getAndIncrement(), task,
            ),
        )
    }
}
