package com.neo.novastream.ui.colour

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
 * Title Card Colour Engine integration (v1.2.366
 * once-for-all architecture, Mohammed approved
 * 2026-12-29):
 *
 * - Every list registers a fingerprint: session
 *   descriptor (type/category/sort/query/filters/
 *   columns) + ordered identities + catalog
 *   generation + rules version + pool version.
 *   Insertion/filter/sort changes the fingerprint;
 *   old assignments are never reused at new
 *   positions.
 * - Sequential chunks of 12 with the previous row
 *   as overlap pins. Visible + next 2 rows pre-solve
 *   in the background; scrolling over solved or
 *   assignment-cached chunks solves nothing.
 * - Assignment cache persists per
 *   fingerprint|chunk|columns|rules|poolHash and is
 *   read synchronously in composition (peekPersisted)
 *   so reopen paints exact colours first frame.
 * - No timer: a chunk solves only when its required
 *   pools are known. Partial knowledge never pins,
 *   callbacks, or repaints a known card; committed
 *   cards are pins for the rest of the chunk/list.
 * - Relax ladder is visible distance 30 -> 27 -> 24
 *   only. Still failing at 24 records diagnostics
 *   stage failed-24; a relax-to-0 assignment is
 *   never committed.
 * - Pools are versioned real candidate pools (|c10);
 *   older pools are ignored and re-extracted.
 */
object ColourEngine {
    private const val MAX = 512
    private const val MAX_SESSIONS = 24
    const val CACHE_SUFFIX = "|c10"

    data class Diagnostics(
        val solveMs: Float = 0f,
        val nodes: Int = 0,
        val cacheHits: Int = 0,
        val cacheMisses: Int = 0,
        val violations: List<String> = emptyList(),
        val explanation: String = "",
        /** strict-30 / relax-27 / relax-24 / failed-24 / waiting-chunk / assignment-cache */
        val stage: String = "",
        val derivedCount: Int = 0,
        val derivedPercent: Float = 0f,
        val warmOnlyPercent: Float = 0f,
        val poolFamilyCoverage: Float = 0f,
        /** Actual solver invocations: scrolling over
         *  solved/cached chunks must not increase it. */
        val solveCount: Int = 0,
        val fingerprint: String = "",
        val chunk: Int = -1,
        val objective: ColourObjective =
            ColourObjective(),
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
        var rects: Map<Int, ColourRect> = emptyMap()
        var expectedIndices: Set<Int> = emptySet()
        var columns: Int = 3
        /** Once-for-all list identity (v1.2.366):
         *  session descriptor (type/category/sort/
         *  query/filters/columns) + ordered identities
         *  + catalog generation + rules/pool version. */
        var fingerprint: String = ""
        var identities: List<String> = emptyList()
        var catalogGeneration: Int = 0
        var visibleMaxIndex: Int = -1
        /** Pools known this process, by identity:
         *  chunk completion + pool hash source. */
        val knownPools =
            LinkedHashMap<String, Pending>()
        val solvedChunks = mutableSetOf<Int>()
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

    /** Fresh sampled keys canonicalize to |c10. Stored
     *  older entries are never read as pools/pins;
     *  see [peekPersisted]. */
    fun canonicalKey(key: String): String {
        val base = key.replace(Regex("\\|c\\d+$"), "")
        return base + CACHE_SUFFIX
    }

    fun isCurrentCacheKey(key: String): Boolean =
        key.endsWith(CACHE_SUFFIX)

    fun chunkOf(index: Int): Int =
        if (index < 0) -1 else index / COLOUR_CHUNK_SIZE

    /**
     * Register one ordered list. [session] carries
     * type/category/sort/query/filters/columns;
     * [identities] is the full ordered identity list;
     * [catalogGeneration] changes on catalog refresh
     * (callers without a generation pass the identity
     * hash, so any insertion/reorder still changes
     * the fingerprint). Returns the fingerprint.
     */
    @Synchronized
    fun registerList(
        session: String,
        identities: List<String>,
        columns: Int,
        catalogGeneration: Int =
            identities.hashCode(),
    ): String {
        val fingerprint = colourHash(
            session + "|" + columns + "|" +
                catalogGeneration + "|r" +
                COLOUR_RULES_VERSION + "|c" +
                COLOUR_POOL_VERSION + "|" +
                identities.joinToString(","),
        )
        val s = session(session)
        if (s.fingerprint == fingerprint) {
            return fingerprint
        }
        val firstRegistration = s.fingerprint.isEmpty()
        s.fingerprint = fingerprint
        s.identities = identities
        s.columns = columns
        s.catalogGeneration = catalogGeneration
        if (!firstRegistration) {
            // List changed under the same session:
            // assignments belong to the old ordered
            // list and must never paint at new
            // positions. Pools stay (they are per
            // title+poster, position independent).
            s.placed.clear()
            s.solvedByKey.clear()
            s.solvedByIdentity.clear()
            s.indexByIdentity.clear()
            s.provisionalIdentities.clear()
            s.solvedChunks.clear()
            val positions = identities.withIndex()
                .associate { it.value to it.index }
            val kept = s.pending.filter {
                it.identity in positions
            }
            kept.forEach {
                it.index = positions[it.identity]!!
                it.columns = columns
            }
            s.pending.clear()
            s.pending += kept
        }
        diagnostics = diagnostics.copy(
            fingerprint = fingerprint,
        )
        return fingerprint
    }

    @Synchronized
    fun fingerprintOf(session: String): String =
        sessions[session]?.fingerprint.orEmpty()

    private fun poolHashFor(
        s: Session,
        chunkIdentities: List<String>,
    ): String? {
        val parts = mutableListOf<String>()
        for (identity in chunkIdentities) {
            val persisted = UiData.bridge
                .titleCardColorForIdentity(identity)
                ?.takeIf { isCurrentCacheKey(it.first) }
                ?.let {
                    FeaturedColorTool
                        .decodeCandidates(it.second)
                }
                ?.takeIf { it.isNotEmpty() }
            val pool = persisted ?: s.knownPools[identity]
                ?.let { optionsFor(it.sampled, widen = true) }
                ?: return null
            parts += identity + "=" + pool.joinToString(";") {
                "%08x:%.3f".format(
                    it.color.value.toLong() ushr 32,
                    it.weight,
                )
            }
        }
        return colourHash(parts.joinToString("|"))
    }

    private fun assignmentKey(
        s: Session,
        chunk: Int,
        poolHash: String,
    ): String = "assign|" + s.fingerprint + "|" +
        chunk + "|" + s.columns + "|r" +
        COLOUR_RULES_VERSION + "|" + poolHash

    /**
     * Synchronous assignment-cache read for
     * composition: exact chunk assignment first
     * frame on reopen, zero solving. Returns this
     * card's palette or null.
     */
    @Synchronized
    private fun peekAssignmentCache(
        identity: String,
        session: String,
        index: Int,
    ): FeaturedPalette? {
        val s = sessions[session] ?: return null
        if (s.fingerprint.isEmpty() || index < 0) {
            return null
        }
        if (s.identities.getOrNull(index) != identity) {
            return null
        }
        val chunk = chunkOf(index)
        val start = chunk * COLOUR_CHUNK_SIZE
        val chunkIdentities = s.identities.subList(
            start,
            minOf(s.identities.size, start + COLOUR_CHUNK_SIZE),
        )
        val poolHash = poolHashFor(s, chunkIdentities)
            ?: return null
        val raw = UiData.bridge.titleCardColor(
            assignmentKey(s, chunk, poolHash),
        ) ?: return null
        val assigned = raw.split(";").mapNotNull { part ->
            val bits = part.split("=")
            if (bits.size != 2) return@mapNotNull null
            val color = bits[1].toLongOrNull(16)?.let {
                androidx.compose.ui.graphics.Color(
                    (it shl 32).toULong(),
                )
            } ?: return@mapNotNull null
            bits[0] to color
        }.toMap()
        if (assigned.keys != chunkIdentities.toSet()) {
            return null
        }
        chunkIdentities.forEachIndexed { offset, id ->
            val pool = UiData.bridge
                .titleCardColorForIdentity(id)
                ?.let {
                    FeaturedColorTool
                        .decodeCandidates(it.second)
                }.orEmpty()
            val palette = FeaturedPalette(
                primary = assigned[id]!!,
                secondary = pool.getOrNull(1)?.color,
                candidates = pool.ifEmpty {
                    listOf(
                        FeaturedColorCandidate(
                            assigned[id]!!, 1f,
                        ),
                    )
                },
            )
            s.solvedByIdentity[id] = palette
            s.indexByIdentity[id] = start + offset
            s.placed[start + offset] = palette
            s.provisionalIdentities -= id
            solvedFlows["$session|$id"]?.value = palette
        }
        s.solvedChunks += chunk
        diagnostics = diagnostics.copy(
            cacheHits = diagnostics.cacheHits + 1,
            fingerprint = s.fingerprint,
            chunk = chunk,
            stage = "assignment-cache",
        )
        return s.solvedByIdentity[identity]
    }

    @Synchronized
    private fun persistAssignment(
        s: Session,
        chunk: Int,
    ) {
        if (s.fingerprint.isEmpty() || chunk < 0) return
        val start = chunk * COLOUR_CHUNK_SIZE
        if (start >= s.identities.size) return
        val chunkIdentities = s.identities.subList(
            start,
            minOf(s.identities.size, start + COLOUR_CHUNK_SIZE),
        )
        if (chunkIdentities.any {
                it !in s.solvedByIdentity ||
                    it in s.provisionalIdentities
            }
        ) return
        val poolHash = poolHashFor(s, chunkIdentities)
            ?: return
        val value = chunkIdentities.joinToString(";") { id ->
            id + "=" + "%08x".format(
                s.solvedByIdentity[id]!!.primary.value
                    .toLong() ushr 32,
            )
        }
        UiData.bridge.saveTitleCardColor(
            assignmentKey(s, chunk, poolHash), value,
        )
        s.solvedChunks += chunk
    }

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
     * scroll/back/tab). A persisted |c10 pool is
     * enqueued for the off-Main window solve and null
     * is returned — peek never greedily assigns,
     * commits, or persists a primary. Older pools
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
        peekAssignmentCache(identity, session, index)
            ?.let { return it }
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
     *  assignment. Existing |c10 pool wins. */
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
            objective = result.objective,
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

    private fun rowSize(columns: Int): Int =
        if (columns >= 32) 4 else columns.coerceIn(1, 6)

    /** Last index that must be pool-known before a
     *  chunk may solve: visible + next 2 rows. */
    private fun prefetchEnd(s: Session): Int =
        if (s.visibleMaxIndex < 0) {
            -1
        } else {
            s.visibleMaxIndex + 2 * rowSize(s.columns)
        }

    /**
     * A chunk is ready when every required identity
     * (chunk identities up to visible+next-2-rows, or
     * the whole chunk when all its pools are known)
     * has a known pool or a committed assignment,
     * and at least one card is waiting. No timer:
     * unknown pools simply wait for sampling/prefetch.
     */
    private fun chunkReady(
        s: Session,
        chunk: Int,
    ): Boolean {
        val start = chunk * COLOUR_CHUNK_SIZE
        val end = start + COLOUR_CHUNK_SIZE - 1
        val pendingInChunk = s.pending.filter {
            it.index in start..end
        }
        if (pendingInChunk.isEmpty()) return false
        if (s.identities.isEmpty()) {
            // Unregistered list (tests/diagnostics):
            // full chunk, or geometry says the chunk
            // is inside visible+next-2-rows and every
            // index up to that end is known.
            if (pendingInChunk.size >= COLOUR_CHUNK_SIZE) {
                return true
            }
            val requiredEnd = minOf(end, prefetchEnd(s))
            if (requiredEnd < start) return false
            return (start..requiredEnd).all { idx ->
                s.placed.containsKey(idx) ||
                    s.pending.any { it.index == idx }
            }
        }
        if (start >= s.identities.size) return false
        val chunkIdentities = s.identities.subList(
            start,
            minOf(s.identities.size, end + 1),
        )
        fun known(identity: String): Boolean =
            identity in s.knownPools ||
                (identity in s.solvedByIdentity &&
                    identity !in s.provisionalIdentities)
        if (chunkIdentities.all { known(it) }) {
            return true
        }
        val requiredEnd = minOf(end, prefetchEnd(s))
        if (requiredEnd < start) return false
        return chunkIdentities
            .take(requiredEnd - start + 1)
            .all { known(it) }
    }

    /**
     * Buffer a card's pool for its chunk solve off
     * Main. Already-solved cards callback immediately
     * (first frame). No timer flush: the chunk solves
     * when its required pools are known.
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
        var ready = false
        synchronized(this) {
            val s = session(session)
            if (s.columns != columns &&
                s.fingerprint.isEmpty()
            ) {
                s.columns = columns
            }
            immediate = peek(identity, session, index)
            if (immediate == null && index >= 0) {
                val existing = s.pending
                    .firstOrNull { it.identity == identity }
                if (existing != null) {
                    existing.sampled = sampled
                    existing.index = index
                    existing.columns = columns
                    existing.callbacks += callback
                    s.knownPools[identity] = existing
                } else {
                    val pending = Pending(
                        canonical, sampled, index, columns,
                        mutableListOf(callback),
                    )
                    s.pending += pending
                    s.knownPools[identity] = pending
                }
                ready = chunkReady(s, chunkOf(index))
            }
        }
        immediate?.let(callback)
        if (ready) flushAsync(session)
    }

    /**
     * Visual neighbour graph from layoutInfo
     * (visible+partial rects). Records the visible
     * end, pre-solves visible + next 2 rows from
     * persisted pools in the background, and solves
     * ready chunks. Solved/cached chunks solve
     * nothing: zero scroll solves.
     */
    fun updateVisibleWindow(
        session: String,
        rects: List<ColourRect>,
        columns: Int,
    ) {
        if (rects.isEmpty()) return
        val precompute: List<Pair<String, Int>>
        var ready = false
        synchronized(this) {
            val s = session(session)
            s.rects = rects.associateBy { it.index }
            if (s.fingerprint.isEmpty()) {
                s.columns = columns
            }
            s.visibleMaxIndex = rects.maxOf { it.index }
            val end = prefetchEnd(s)
            s.expectedIndices =
                rects.map { it.index }.toSet() +
                    (s.visibleMaxIndex + 1..end).toSet()
            precompute = if (s.identities.isEmpty()) {
                emptyList()
            } else {
                (rects.minOf { it.index }..end)
                    .mapNotNull { idx ->
                        s.identities.getOrNull(idx)
                            ?.let { it to idx }
                    }
                    .filter { (identity, idx) ->
                        peek(identity, session, idx) == null
                    }
            }
            ready = s.pending.map { chunkOf(it.index) }
                .distinct()
                .any { chunkReady(s, it) }
        }
        // Persisted pools for visible+next-2-rows
        // enqueue chunk solves ahead of scroll.
        precompute.forEach { (identity, idx) ->
            peekPersisted(identity, session, idx, columns)
        }
        if (ready) flushAsync(session)
    }

    /** Precompute sequential chunks from persisted
     *  pools ahead of scroll (pool-only peek). */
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

    private fun flushAsync(session: String) {
        solveScope.launch { flush(session, complete = false) }
    }

    private data class StagedResult(
        val result: ColourResult,
        val stage: String,
        val optionsByKey:
            Map<String, List<FeaturedColorCandidate>>,
    )

    /**
     * Relax ladder: visible distance 30 -> 27 -> 24
     * only (capped at the preset's own distance).
     * Still failing records stage failed-<last>;
     * a relax-to-0 assignment is never produced.
     */
    private fun solveStaged(
        ready: List<Pending>,
        columns: Int,
        spec: ColourSpec,
        pins: List<ColourPin>,
        rects: Map<Int, ColourRect> = emptyMap(),
    ): StagedResult {
        val options = ready.associate {
            it.key to optionsFor(it.sampled, widen = true)
        }
        val cards = ready.map { pending ->
            ColourCard(
                index = pending.index,
                title = pending.key,
                candidates = options[pending.key]
                    .orEmpty().map {
                        ColourCandidate.of(it)
                    },
            )
        }
        val ladder = listOf(
            spec.rules.visibleMinDist, 27f, 24f,
        ).filter { it <= spec.rules.visibleMinDist }
            .distinct()
        var best: StagedResult? = null
        var bestObjective: ColourObjective? = null
        for (visible in ladder) {
            val stageSpec = spec.copy(
                rules = spec.rules.copy(
                    visibleMinDist = visible,
                ),
            )
            val result = ColourSolver.solve(
                cards = cards,
                columns = columns,
                spec = stageSpec,
                pins = pins,
                rects = rects,
            )
            diagnostics = diagnostics.copy(
                solveCount = diagnostics.solveCount + 1,
            )
            val stage = when {
                visible == spec.rules.visibleMinDist ->
                    "strict-" + visible.toInt()
                else -> "relax-" + visible.toInt()
            }
            val staged = StagedResult(result, stage, options)
            if (result.violations.isEmpty()) {
                return staged
            }
            // Compare across stages under the ORIGINAL
            // rules so a relaxed stage cannot hide a
            // repeat the strict stage counted.
            val objective = colourObjective(
                cards, result.assignment,
                columns, spec, rects, pins,
            )
            if (bestObjective == null ||
                objective < bestObjective
            ) {
                best = staged
                bestObjective = objective
            }
        }
        val failed = best!!
        return failed.copy(
            stage = "failed-" + ladder.last().toInt(),
        )
    }

    /** Force-solve waiting chunks (tests/diagnostics
     *  and list end). Production uses submit/geometry. */
    fun flush(session: String) = flush(session, complete = true)

    /**
     * Solve ready chunks sequentially. With
     * [complete] false only pool-complete chunks
     * solve; partial knowledge never pins, callbacks
     * or repaints. Committed cards (including the
     * previous chunk's overlap row) pin later chunks.
     */
    fun flush(session: String, complete: Boolean) {
        synchronized(flushLock) {
            while (true) {
                val ready: List<Pending>
                val rects: Map<Int, ColourRect>
                val chunk: Int
                synchronized(this) {
                    val s = sessions[session] ?: return
                    rects = s.rects
                    val sortedPending = s.pending
                        .filter { it.index >= 0 }
                        .sortedWith(
                            compareBy(
                                { it.index }, { it.key },
                            ),
                        )
                        .distinctBy { it.index }
                    if (sortedPending.isEmpty()) return
                    val chunks = sortedPending
                        .map { chunkOf(it.index) }
                        .distinct().sorted()
                    val chosen = if (complete) {
                        chunks.first()
                    } else {
                        chunks.firstOrNull {
                            chunkReady(s, it)
                        }
                    }
                    if (chosen == null) {
                        diagnostics = diagnostics.copy(
                            stage = "waiting-chunk",
                            fingerprint = s.fingerprint,
                            chunk = chunks.first(),
                        )
                        return
                    }
                    chunk = chosen
                    val start = chunk * COLOUR_CHUNK_SIZE
                    val end = start + COLOUR_CHUNK_SIZE - 1
                    val requiredEnd = if (complete ||
                        s.identities.isEmpty()
                    ) {
                        end
                    } else {
                        val chunkIdentities =
                            s.identities.subList(
                                start,
                                minOf(
                                    s.identities.size,
                                    end + 1,
                                ),
                            )
                        if (chunkIdentities.all {
                                it in s.knownPools ||
                                    it in s.solvedByIdentity
                            }
                        ) {
                            end
                        } else {
                            minOf(end, prefetchEnd(s))
                        }
                    }
                    ready = sortedPending.filter {
                        it.index in start..requiredEnd
                    }
                    val readyKeys = ready.map { it.key }
                        .toSet()
                    s.pending.removeAll {
                        it.key in readyKeys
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
                    ColourPresets.forSession(session),
                    pins, rects,
                )
                recordDiagnostics(
                    staged.result, started, staged.stage,
                )
                diagnostics = diagnostics.copy(
                    fingerprint = fingerprintOf(session),
                    chunk = chunk,
                    objective = staged.result.objective,
                    warmOnlyPercent = if (ready.isEmpty()) {
                        0f
                    } else {
                        ready.count { pending ->
                            staged.optionsByKey[pending.key]
                                .orEmpty().map {
                                    megaFamily(
                                        FeaturedColorTool
                                            .renderedHueOf(
                                                it.color,
                                            ),
                                    )
                                }.toSet() ==
                                setOf(MegaFamily.WARM)
                        } * 100f / ready.size
                    },
                    poolFamilyCoverage = if (ready.isEmpty()) {
                        0f
                    } else {
                        ready.map { pending ->
                            staged.optionsByKey[pending.key]
                                .orEmpty().map {
                                    megaFamily(
                                        FeaturedColorTool
                                            .renderedHueOf(
                                                it.color,
                                            ),
                                    )
                                }.toSet().size
                        }.average().toFloat()
                    },
                )
                val touchingKeys = staged.result.violations
                    .filter { it.startsWith("TOUCHING") }
                for (pending in ready) {
                    val options = staged.optionsByKey[
                        pending.key,
                    ].orEmpty()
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
                synchronized(this) {
                    persistAssignment(session(session), chunk)
                }
                // Next sequential chunk may now be ready
                // (overlap row pinned); loop, never timer.
                if (!complete) {
                    val more = synchronized(this) {
                        val s = sessions[session]
                        s != null && s.pending
                            .map { chunkOf(it.index) }
                            .distinct()
                            .any { chunkReady(s, it) }
                    }
                    if (!more) return
                }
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
