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
 * Title Card Colour Engine (Mohammed approved
 * 2026-12-29): cache + prefetch + observable solved
 * state around [ColourSolver], mirroring the glow
 * EffectsEngine structure. Replaces the ad-hoc
 * v4/v5/v6 assignment that kept failing on the GT 6.
 *
 * Rules the engine owns once, for every grid
 * (Movies/Series/Home/Search/My List/Downloads):
 * - Whole visible window solved together; sampling
 *   trickle order cannot change the result.
 * - Touching cards (diagonals too): different
 *   mega-family AND hue >= 60 apart. Any two cards
 *   visible together: hue >= 30 apart (no 2 reds,
 *   no 3 greens). Home rows use Neighbour Distinct.
 * - Shown cards never recolour; insertion re-solves
 *   only unshown cards around pinned neighbours.
 * - Charcoal never competes for colourful art.
 * - Instant first frame: [peekPersisted] is
 *   synchronous from the persisted pool (|c7; a |c6
 *   pool enters as candidates only, never a pin, and
 *   re-saves as |c7). Prefetch persists pools ahead
 *   of scroll. A truly unseen poster holds its final
 *   layout, colour lands once, then it is persisted
 *   first-frame exact forever. No colour fade/pop.
 * - No stutters: sampling on a bounded FIFO
 *   2-worker queue (visible first), window solving
 *   off Main on one FIFO thread, per-card StateFlow
 *   so only the solved card recomposes, brushes
 *   remembered card-side, no layout shift.
 */
object ColourEngine {
    private const val MAX = 512
    private const val WINDOW = 12
    private const val MAX_SESSIONS = 24

    /** Diagnostics (solve ms is measured for reporting
     *  only; no decision ever reads the clock). */
    data class Diagnostics(
        val solveMs: Float = 0f,
        val nodes: Int = 0,
        val cacheHits: Int = 0,
        val cacheMisses: Int = 0,
        val violations: List<String> = emptyList(),
        val explanation: String = "",
    )

    @Volatile
    var diagnostics = Diagnostics()
        private set

    private class Session {
        val placed = LinkedHashMap<Int, FeaturedPalette>()
        val recent = ArrayDeque<FeaturedPalette>()
        val solvedByKey =
            LinkedHashMap<String, FeaturedPalette>()
        val solvedByIdentity =
            LinkedHashMap<String, FeaturedPalette>()
        val pending = mutableListOf<Pending>()
        var flushScheduled = false
        var flushGeneration = 0
    }

    private class Pending(
        val key: String,
        val sampled: FeaturedPalette,
        val index: Int,
        val columns: Int,
        val callbacks: MutableList<(FeaturedPalette) -> Unit>,
    )

    // Per-card observable solved state: a solve
    // recomposes only its own card, never the grid.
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

    // Test/diagnostic counter only; cards never
    // collect this (that would recompose the grid).
    private val _solvedVersion = MutableStateFlow(0)
    val solvedVersion: StateFlow<Int> =
        _solvedVersion.asStateFlow()

    private val handler: Handler? by lazy {
        runCatching { Handler(Looper.getMainLooper()) }
            .getOrNull()
    }

    // Window solves serialize on one FIFO thread off
    // Main: two batches can never solve against the
    // same stale pins and clash.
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

    /** |c6 pools are candidates only; everything the
     *  engine stores or keys by is |c7. */
    fun canonicalKey(key: String): String =
        if (key.endsWith("|c6")) {
            key.dropLast(3) + "|c7"
        } else {
            key
        }

    @Synchronized
    fun peek(
        identity: String,
        session: String = "default",
    ): FeaturedPalette? =
        sessions[session]?.solvedByIdentity?.get(identity)

    /**
     * Instant first paint: synchronous peek of the
     * persisted candidate pool BEFORE composition,
     * solved against this session's pinned neighbours
     * immediately. Known/cached/prefetched cards paint
     * exact colour on frame one — no neutral panel,
     * no fade, no colour pop in front of the user.
     */
    fun peekPersisted(
        identity: String,
        session: String = "default",
        index: Int = -1,
        columns: Int = 3,
    ): FeaturedPalette? {
        peek(identity, session)?.let {
            diagnostics = diagnostics.copy(
                cacheHits = diagnostics.cacheHits + 1,
            )
            return it
        }
        val (key, raw) = UiData.bridge
            .titleCardColorForIdentity(identity)
            ?: run {
                diagnostics = diagnostics.copy(
                    cacheMisses = diagnostics.cacheMisses + 1,
                )
                return null
            }
        val decoded = FeaturedColorTool.decodePalette(raw)
            ?: return null
        val pool = FeaturedColorTool.decodeCandidates(raw)
        diagnostics = diagnostics.copy(
            cacheHits = diagnostics.cacheHits + 1,
        )
        return assign(
            key,
            FeaturedPalette(
                decoded.first, decoded.second,
                pool.ifEmpty {
                    listOf(
                        FeaturedColorCandidate(
                            decoded.first, 1f,
                        ),
                    )
                },
            ),
            index, columns, session,
        )
    }

    /** Prefetch path: persist a sampled pool ahead of
     *  scroll arrival (visible + next rows) so first
     *  paint is exact. Pool only; the session solve
     *  happens synchronously at first paint. */
    fun persistPool(key: String, palette: FeaturedPalette) {
        val canonical = canonicalKey(key)
        if (UiData.bridge.titleCardColor(canonical) != null) {
            return
        }
        UiData.bridge.saveTitleCardColor(
            canonical,
            FeaturedColorTool.encodePaletteWithCandidates(
                palette.primary, palette.secondary,
                optionsFor(palette),
            ),
        )
    }

    /**
     * Solve one card now (first-paint peek path):
     * the same whole-window solver with this card as
     * the window and shown neighbours as pins.
     * Trivial pure math, safe synchronously.
     */
    @Synchronized
    fun assign(
        key: String,
        sampled: FeaturedPalette,
        index: Int = -1,
        columns: Int = 3,
        session: String = "default",
    ): FeaturedPalette {
        val canonical = canonicalKey(key)
        val s = session(session)
        s.solvedByKey[canonical]?.let { solved ->
            place(s, index, solved)
            return solved
        }
        val options = optionsFor(sampled)
        val started = System.nanoTime()
        val result = ColourSolver.solve(
            cards = listOf(
                ColourCard(
                    index = index,
                    title = canonical,
                    candidates = options.map {
                        ColourCandidate.of(it)
                    },
                ),
            ),
            columns = columns,
            spec = ColourPresets.forSession(session),
            pins = pinsFor(s, listOf(index), columns),
        )
        recordDiagnostics(result, started)
        val chosenColor = result.assignment[index]?.color
        val chosen = options.firstOrNull {
            it.color == chosenColor
        } ?: options.first()
        return commit(
            s, session, canonical, sampled, options,
            chosen, index,
        )
    }

    /** Direct window solve (diagnostics/tests). */
    fun solveWindow(
        cards: List<ColourCard>,
        columns: Int = 3,
        spec: ColourSpec = ColourPresets.visibleUnique(),
        pins: List<ColourPin> = emptyList(),
    ): ColourResult {
        val started = System.nanoTime()
        val result = ColourSolver.solve(
            cards, columns, spec, pins,
        )
        recordDiagnostics(result, started)
        return result
    }

    private fun recordDiagnostics(
        result: ColourResult,
        startedNanos: Long,
    ) {
        diagnostics = diagnostics.copy(
            solveMs = (System.nanoTime() - startedNanos) /
                1_000_000f,
            nodes = result.nodes,
            violations = result.violations,
            explanation = result.explanation,
        )
    }

    /**
     * Candidate options for one sampled palette:
     * banned tones sanitized out, yellow family never
     * spends (Seniors yellow spends its blue), top-12
     * real groups kept, NO charcoal candidate — a
     * colourful poster always spends a real colour,
     * even if it must clash; charcoal only for
     * genuine grey art (sampler returns no palette).
     */
    internal fun optionsFor(
        sampled: FeaturedPalette,
    ): List<FeaturedColorCandidate> {
        val sanitized = FeaturedColorTool.sanitize(
            sampled.candidates,
        )
        val nonYellow = sanitized.filter {
            val hsl = FeaturedColorTool.hslOf(it.color)
            hsl.hue !in 40f..58f || hsl.saturation < 0.07f
        }
        val clean = nonYellow.ifEmpty { sanitized }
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
    ): List<ColourPin> {
        if (indices.all { it < 0 }) {
            // No grid position (legacy callers): recent
            // shown cards constrain as visible pins.
            return s.recent.map {
                ColourPin(
                    -1,
                    ColourCandidate.of(
                        FeaturedColorCandidate(it.primary, 1f),
                    ),
                )
            }
        }
        return s.placed.entries
            .filter { (placedIndex, _) ->
                placedIndex !in indices && indices.any {
                    colourRelation(
                        it, placedIndex, columns,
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
    ): FeaturedPalette {
        s.solvedByKey[key]?.let { solved ->
            place(s, index, solved)
            return solved
        }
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
        _solvedVersion.value += 1
        solvedFlows["$session|$identity"]?.value = assigned
        trim(s.solvedByKey)
        trim(s.solvedByIdentity)
        place(s, index, assigned)
        UiData.bridge.saveTitleCardColor(
            key,
            FeaturedColorTool.encodePaletteWithCandidates(
                assigned.primary, assigned.secondary, options,
            ),
        )
        return assigned
    }

    private fun trim(
        map: LinkedHashMap<String, FeaturedPalette>,
    ) {
        while (map.size > MAX) {
            map.remove(map.keys.first())
        }
    }

    private fun place(
        s: Session,
        index: Int,
        palette: FeaturedPalette,
    ) {
        if (index >= 0) {
            s.placed[index] = palette
            while (s.placed.size > MAX) {
                s.placed.remove(s.placed.keys.first())
            }
        }
        s.recent.remove(palette)
        s.recent.addLast(palette)
        while (s.recent.size > WINDOW) s.recent.removeFirst()
    }

    /**
     * Buffered visible-window solve: candidates are
     * collected briefly (poster sampling is async and
     * out of order), then the whole window solves
     * together off Main. Already-solved cards callback
     * immediately (scroll/back/tab instant, never
     * recoloured).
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
        var immediate: FeaturedPalette? = null
        var flushNow = false
        synchronized(this) {
            val s = session(session)
            immediate = s.solvedByKey[canonical]
            if (immediate == null) {
                val existing = s.pending
                    .firstOrNull { it.key == canonical }
                if (existing != null) {
                    existing.callbacks += callback
                } else {
                    s.pending += Pending(
                        canonical, sampled, index, columns,
                        mutableListOf(callback),
                    )
                }
                // Visible window + next rows ready:
                // solve now instead of waiting.
                flushNow = s.pending.size >=
                    (columns.coerceIn(1, 6) * 4)
                if (!flushNow && !s.flushScheduled) {
                    s.flushScheduled = true
                    val generation = ++s.flushGeneration
                    handler?.postDelayed(
                        {
                            flushScheduled(session, generation)
                        }, 150,
                    )
                }
            }
        }
        immediate?.let(callback)
        if (flushNow) flushAsync(session)
    }

    private fun flushScheduled(
        session: String,
        generation: Int,
    ) {
        synchronized(this) {
            val s = sessions[session] ?: return
            // Stale timer (immediate flush won): never
            // clear newer pending work.
            if (generation != s.flushGeneration) return
        }
        flushAsync(session)
    }

    private fun flushAsync(session: String) {
        solveScope.launch { flush(session) }
    }

    /**
     * Solve the buffered window now. Synchronous so
     * tests and diagnostics are deterministic; the
     * submit path always calls it off Main.
     */
    fun flush(session: String) {
        synchronized(flushLock) {
            val ready: List<Pending>
            synchronized(this) {
                val s = sessions[session] ?: return
                s.flushScheduled = false
                s.flushGeneration += 1
                ready = s.pending.sortedWith(
                    compareBy(
                        {
                            if (it.index < 0) {
                                Int.MAX_VALUE
                            } else {
                                it.index
                            }
                        },
                        { it.key },
                    ),
                )
                s.pending.clear()
            }
            if (ready.isEmpty()) return
            val columns = ready.first().columns
            val optionsByKey = ready.associate {
                it.key to optionsFor(it.sampled)
            }
            val cards = ready.map { pending ->
                ColourCard(
                    index = pending.index,
                    title = pending.key,
                    candidates = optionsByKey[pending.key]
                        .orEmpty().map {
                            ColourCandidate.of(it)
                        },
                )
            }
            val pins = synchronized(this) {
                pinsFor(
                    session(session),
                    ready.map { it.index },
                    columns,
                )
            }
            val started = System.nanoTime()
            val result = ColourSolver.solve(
                cards = cards,
                columns = columns,
                spec = ColourPresets.forSession(session),
                pins = pins,
            )
            recordDiagnostics(result, started)
            for (pending in ready) {
                val options = optionsByKey[pending.key]
                    .orEmpty()
                val chosenColor =
                    result.assignment[pending.index]?.color
                val chosen = options.firstOrNull {
                    it.color == chosenColor
                } ?: options.first()
                val solved = synchronized(this) {
                    commit(
                        session(session), session,
                        pending.key, pending.sampled,
                        options, chosen, pending.index,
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
