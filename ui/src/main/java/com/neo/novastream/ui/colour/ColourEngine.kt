package com.neo.novastream.ui.colour

import com.neo.novastream.data.UiData
import com.neo.novastream.ui.FeaturedColorCandidate
import com.neo.novastream.ui.ScrollGate
import com.neo.novastream.ui.FeaturedColorTool
import com.neo.novastream.ui.FeaturedPalette
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Title Card Colour Engine integration, OKLCH
 * rebuild (Mohammed approved 2026-12-29 after
 * v1.2.366 Movies charcoal / Series repeats / lag).
 * Root causes fixed, by name:
 *
 * - Charcoal chunk: the old chunk of 12 blocked
 *   until every pool was known, and grey/banned/
 *   error pools never became known, so a whole
 *   chunk painted charcoal. Now an unknown/grey/
 *   missing/unsampled card gets the curated
 *   palette-v2 fallback by grid position instantly,
 *   the chunk solves and commits anyway with that
 *   fallback candidate, and the fallback is frozen
 *   for the chunk/session: a late pool never
 *   recolours it (extracted colour is used for
 *   later chunks / the next list fingerprint).
 *   Never a charcoal title card outside Classic.
 * - Series repeats: cap-2/family + hue>=30 was not
 *   perceptual. The solver now enforces Delta E in
 *   OKLab on the rendered panel (touching >= 0.13,
 *   visible >= 0.10, aim 0.12) with derived +
 *   lightness variants always in the pool.
 * - Lag: updateVisibleWindow ran per scroll frame
 *   (pool decode/format/regex/callback growth),
 *   the fingerprint joined O(catalog) strings in
 *   composition, solves were uncoalesced and
 *   persistence ran under the lock. Now geometry
 *   is distinct/coalesced audit only, the
 *   fingerprint is an incremental hash computed
 *   off Main once per list snapshot, chunk solves
 *   coalesce to one in-flight per session, and
 *   persistence happens outside the lock.
 *   Scrolling is a synchronous assignment-map read
 *   plus the instant curated fallback.
 *
 * Prepared ahead: registerList schedules a
 * background pre-solve of the first chunks from
 * persisted pools; geometry schedules visible +
 * next chunk. A short grace lets in-flight poster
 * sampling land before unknown cards freeze to
 * fallback; it runs on the solve thread, never on
 * Main and never per scroll frame.
 */
object ColourEngine {
    private const val MAX = 512
    private const val MAX_SESSIONS = 24
    private const val MAX_CALLBACKS = 4

    /** Grace for in-flight sampling before a
     *  prepared chunk freezes unknown cards to the
     *  curated fallback. Background only. */
    internal const val PREPARE_GRACE_MS = 600L

    const val CACHE_SUFFIX = "|c10"

    data class Diagnostics(
        val solveMs: Float = 0f,
        val nodes: Int = 0,
        val cacheHits: Int = 0,
        val cacheMisses: Int = 0,
        val violations: List<String> = emptyList(),
        val explanation: String = "",
        /** deltae / deltae-best-effort / waiting-chunk / assignment-cache / fallback */
        val stage: String = "",
        val derivedCount: Int = 0,
        val derivedPercent: Float = 0f,
        val variantCount: Int = 0,
        val fallbackCount: Int = 0,
        val minDeltaE: Float = 0f,
        val minTouchingDeltaE: Float = 0f,
        /** Actual solver invocations: scrolling over
         *  solved/cached chunks must not increase it. */
        val solveCount: Int = 0,
        /** Geometry calls received vs prepares
         *  scheduled: scroll frames coalesce. */
        val geometryCalls: Int = 0,
        val prepareCount: Int = 0,
        val fingerprint: String = "",
        val chunk: Int = -1,
        val objective: ColourObjective =
            ColourObjective(),
    )

    @Volatile
    var diagnostics = Diagnostics()
        private set

    // Hot-path counters (B1): atomic increments only,
    // never a diagnostics data-class copy per card /
    // geometry frame. diagnostics fields sync from
    // these when a solve records diagnostics.
    val registrationsApplied = AtomicInteger(0)
    val registrationsIgnored = AtomicInteger(0)
    val geometryCallCount = AtomicInteger(0)
    val deliveryCount = AtomicInteger(0)
    val persistCount = AtomicInteger(0)
    private val cacheHitCount = AtomicInteger(0)
    private val cacheMissCount = AtomicInteger(0)

    /** Settle stillness before deferred colour work
     *  resumes after a fling (B2). Fallback paints
     *  instantly meanwhile; nothing waits on this. */
    internal const val SETTLE_MS = 350L
    private const val MAX_DEFERRED_PREPARES = 8
    private const val MAX_DEFERRED_PERSISTS = 48
    private val settleWatcherRunning =
        AtomicBoolean(false)

    private fun scrollActive(): Boolean =
        ScrollGate.scrolling

    private class Session {
        val placed = LinkedHashMap<Int, FeaturedPalette>()
        val solvedByIdentity =
            LinkedHashMap<String, FeaturedPalette>()
        val indexByIdentity =
            LinkedHashMap<String, Int>()
        val pending = mutableListOf<Pending>()
        var rects: Map<Int, ColourRect> = emptyMap()
        var columns: Int = 3
        var fingerprint: String = ""
        var identities: List<String> = emptyList()
        var catalogGeneration: Int = 0
        var visibleMaxIndex: Int = -1
        var lastVisibleIndices: Set<Int> = emptySet()
        val knownPools =
            LinkedHashMap<String, Pending>()
        val solvedChunks = mutableSetOf<Int>()
        val assignmentLoadedChunks = mutableSetOf<Int>()
        /** Chunks with a prepare already scheduled
         *  (coalescing: one in-flight per chunk). */
        val preparingChunks = mutableSetOf<Int>()
        val preparingIdentities = mutableSetOf<String>()
        var generation: Int = 0
        /** Source list reference last registered (B1):
         *  identical generation is ignored before any
         *  identity mapping or fingerprinting. */
        var lastSourceKey: Any? = null
        var registrationInFlight: Boolean = false
        var pendingRegistration: Registration? = null
        /** Packed visible chunk range (B1 geometry):
         *  same range = no engine work at all. */
        var lastChunkRange: Long = Long.MIN_VALUE
        /** Scroll-gated work (B2): prepares/flush/
         *  persists deferred while ScrollGate reports
         *  scrolling, drained once after settle.
         *  Bounded: a fling cannot grow these. */
        val deferredPrepares =
            LinkedHashMap<Int, Boolean>()
        var deferredFlush: Boolean = false
        val deferredPersists =
            LinkedHashMap<String, FeaturedPalette>()
    }

    private class Registration(
        val sourceKey: Any,
        val columns: Int,
        val buildIdentities: () -> List<String>,
    )

    private class Pending(
        val key: String,
        var sampled: FeaturedPalette?,
        var index: Int,
        var columns: Int,
        val callbacks: MutableList<(FeaturedPalette) -> Unit>,
    ) {
        val identity: String
            get() = key.split('|').take(2)
                .joinToString("|")
        val unknown: Boolean get() = sampled == null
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
    private val flushInFlight = mutableSetOf<String>()
    private val flushRerun = mutableSetOf<String>()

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

    /** Fresh sampled keys canonicalize to |c10.
     *  Manual suffix strip: no regex on hot paths. */
    fun canonicalKey(key: String): String {
        val base = if (key.length > 3 &&
            key[key.length - 3] == '|' &&
            key[key.length - 2] == 'c' &&
            key[key.length - 1].isDigit()
        ) {
            key.dropLast(3)
        } else if (key.length > 4 &&
            key[key.length - 4] == '|' &&
            key[key.length - 3] == 'c' &&
            key[key.length - 2].isDigit() &&
            key[key.length - 1].isDigit()
        ) {
            key.dropLast(4)
        } else {
            key
        }
        return base + CACHE_SUFFIX
    }

    fun isCurrentCacheKey(key: String): Boolean =
        key.endsWith(CACHE_SUFFIX)

    fun chunkOf(index: Int): Int =
        if (index < 0) -1 else index / COLOUR_CHUNK_SIZE

    private fun isSeries(session: String): Boolean =
        session.contains("SERIES", ignoreCase = true)

    /**
     * Register one ordered list. [session] carries
     * type/category/sort/query/filters/columns;
     * [identities] is the full ordered identity
     * list. Fingerprint is an incremental hash (no
     * O(catalog) join); UI callers invoke this off
     * Main once per list snapshot. Triggers a
     * background pre-solve of the first chunks.
     * Returns the fingerprint.
     */
    fun registerList(
        session: String,
        identities: List<String>,
        columns: Int,
        // Sentinel = derive here (off Main / tests),
        // never identities.hashCode() in composition.
        // Derived value is unchanged, so persisted
        // assignment fingerprints stay stable.
        catalogGeneration: Int = Int.MIN_VALUE,
    ): String {
        synchronized(this) {
            val s = sessions[session]
            if (s != null &&
                s.identities === identities &&
                s.columns == columns &&
                s.fingerprint.isNotEmpty()
            ) {
                // Identical generation: ignored before
                // fingerprinting (B1).
                registrationsIgnored.incrementAndGet()
                return s.fingerprint
            }
        }
        val generation = if (
            catalogGeneration == Int.MIN_VALUE
        ) {
            identities.hashCode()
        } else {
            catalogGeneration
        }
        val fingerprint = colourFingerprint(
            session, columns, generation, identities,
        )
        var changed = false
        var visibleRange = Long.MIN_VALUE
        synchronized(this) {
            val s = session(session)
            visibleRange = s.lastChunkRange
            if (s.fingerprint == fingerprint) {
                s.identities = identities
                registrationsIgnored.incrementAndGet()
                return fingerprint
            }
            registrationsApplied.incrementAndGet()
            val firstRegistration =
                s.fingerprint.isEmpty()
            s.fingerprint = fingerprint
            s.identities = identities
            s.columns = columns
            s.catalogGeneration = generation
            s.lastChunkRange = Long.MIN_VALUE
            // Stale deferred work belongs to the old
            // ordered list: cancel it (B2).
            s.deferredPrepares.clear()
            s.deferredFlush = false
            s.generation++
            if (!firstRegistration) {
                // List changed under the same session:
                // assignments belong to the old ordered
                // list and must never paint at new
                // positions. Pools stay (per title+
                // poster, position independent).
                s.placed.clear()
                s.solvedByIdentity.clear()
                s.indexByIdentity.clear()
                s.solvedChunks.clear()
                s.assignmentLoadedChunks.clear()
                s.preparingChunks.clear()
                s.lastVisibleIndices = emptySet()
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
            changed = true
        }
        if (changed && identities.isNotEmpty()) {
            // Prepared ahead: first chunk + next,
            // background, coalesced per chunk.
            prepareChunk(session, 0)
            if (identities.size > COLOUR_CHUNK_SIZE) {
                // Next chunk: pools ahead, but unknown
                // cards freeze only once it is visible.
                prepareChunk(session, 1, forceFallback = false)
            }
            if (visibleRange != Long.MIN_VALUE) {
                // Geometry reported before registration
                // (scroll restore): prepare where the
                // user actually is, not only chunk 0.
                val first = (visibleRange shr 32).toInt()
                val last = visibleRange.toInt()
                for (chunk in first..last) {
                    prepareChunk(session, chunk)
                }
                prepareChunk(
                    session, last + 1,
                    forceFallback = false,
                )
            }
        }
        return fingerprint
    }

    /**
     * UI registration (B1): call sites pass the stable
     * source list itself as the generation key; no
     * identity list is built and no hashCode runs in
     * composition. Identical source reference is
     * ignored before mapping/fingerprinting. One
     * registration in flight per session; a newer
     * source supersedes the pending one, so a
     * recomposition burst coalesces to at most one
     * mapping + fingerprint off Main.
     */
    fun registerSourceAsync(
        session: String,
        sourceKey: Any,
        columns: Int,
        buildIdentities: () -> List<String>,
    ) {
        synchronized(this) {
            val s = session(session)
            if (s.lastSourceKey === sourceKey &&
                s.columns == columns &&
                s.fingerprint.isNotEmpty()
            ) {
                registrationsIgnored.incrementAndGet()
                return
            }
            val request = Registration(
                sourceKey, columns, buildIdentities,
            )
            if (s.registrationInFlight) {
                // Supersede stale pending registration.
                s.pendingRegistration = request
                return
            }
            s.registrationInFlight = true
            s.lastSourceKey = sourceKey
            solveScope.launch {
                var current: Registration? = request
                while (current != null) {
                    runCatching {
                        val identities =
                            current!!.buildIdentities()
                        registerList(
                            session, identities,
                            current!!.columns,
                        )
                    }
                    current = synchronized(
                        this@ColourEngine,
                    ) {
                        val sess = sessions[session]
                        val next =
                            sess?.pendingRegistration
                        sess?.pendingRegistration = null
                        if (next == null) {
                            sess?.registrationInFlight =
                                false
                        } else {
                            sess.lastSourceKey =
                                next.sourceKey
                        }
                        next
                    }
                }
            }
        }
    }

    @Synchronized
    fun fingerprintOf(session: String): String =
        sessions[session]?.fingerprint.orEmpty()

    private fun assignmentKey(
        s: Session,
        chunk: Int,
    ): String = "assign|" + s.fingerprint + "|" +
        chunk + "|" + s.columns + "|r" +
        COLOUR_RULES_VERSION

    /**
     * Synchronous assignment-cache read for
     * composition: exact chunk assignment first
     * frame on reopen, zero solving, parsed once
     * per chunk. No pool decode: the assignment
     * value carries primary + panel per identity.
     */
    private fun peekAssignmentCache(
        identity: String,
        session: String,
        index: Int,
    ): FeaturedPalette? {
        val raw: String
        val chunk: Int
        val chunkIdentities: List<String>
        synchronized(this) {
            val s = sessions[session] ?: return null
            if (s.fingerprint.isEmpty() || index < 0) {
                return null
            }
            if (s.identities.getOrNull(index) != identity) {
                return null
            }
            chunk = chunkOf(index)
            if (chunk in s.assignmentLoadedChunks) {
                return s.solvedByIdentity[identity]
                    ?.takeIf {
                        s.indexByIdentity[identity] == index
                    }
            }
            val start = chunk * COLOUR_CHUNK_SIZE
            chunkIdentities = s.identities.subList(
                start,
                minOf(
                    s.identities.size,
                    start + COLOUR_CHUNK_SIZE,
                ),
            )
            raw = UiData.bridge.titleCardColor(
                assignmentKey(s, chunk),
            ) ?: return null
        }
        val assigned = raw.split(";").mapNotNull { part ->
            val bits = part.split("=")
            if (bits.size != 2) return@mapNotNull null
            val colors = bits[1].split(":")
            fun parse(hex: String?) =
                hex?.toLongOrNull(16)?.let {
                    androidx.compose.ui.graphics.Color(
                        (it shl 32).toULong(),
                    )
                }
            val primary = parse(colors.getOrNull(0))
                ?: return@mapNotNull null
            bits[0] to (primary to parse(colors.getOrNull(1)))
        }.toMap()
        if (assigned.keys != chunkIdentities.toSet()) {
            return null
        }
        synchronized(this) {
            val s = sessions[session] ?: return null
            val start = chunk * COLOUR_CHUNK_SIZE
            chunkIdentities.forEachIndexed { offset, id ->
                val (primary, panel) = assigned[id]!!
                val palette = FeaturedPalette(
                    primary = primary,
                    secondary = null,
                    candidates = listOf(
                        FeaturedColorCandidate(primary, 1f),
                    ),
                    panel = panel,
                )
                s.solvedByIdentity[id] = palette
                s.indexByIdentity[id] = start + offset
                s.placed[start + offset] = palette
                solvedFlows["$session|$id"]?.value = palette
            }
            s.solvedChunks += chunk
            s.assignmentLoadedChunks += chunk
            cacheHitCount.incrementAndGet()
            // Once per chunk load, not per card: the
            // loaded-chunk guard above returns first
            // for every later card in the chunk.
            diagnostics = diagnostics.copy(
                fingerprint = s.fingerprint,
                chunk = chunk,
                stage = "assignment-cache",
            )
            return s.solvedByIdentity[identity]
        }
    }

    /** Persist a solved chunk assignment (outside
     *  the engine lock; caller collects the action). */
    private fun persistAssignmentAction(
        session: String,
        chunk: Int,
    ): (() -> Unit)? {
        synchronized(this) {
            val s = sessions[session] ?: return null
            if (s.fingerprint.isEmpty() || chunk < 0) {
                return null
            }
            val start = chunk * COLOUR_CHUNK_SIZE
            if (start >= s.identities.size) return null
            val chunkIdentities = s.identities.subList(
                start,
                minOf(
                    s.identities.size,
                    start + COLOUR_CHUNK_SIZE,
                ),
            )
            if (chunkIdentities.any {
                    it !in s.solvedByIdentity ||
                        s.indexByIdentity[it] !in
                        start until start + COLOUR_CHUNK_SIZE
                }
            ) return null
            fun hex(c: androidx.compose.ui.graphics.Color) =
                "%08x".format(c.value.toLong() ushr 32)
            val value = chunkIdentities.joinToString(";") { id ->
                val palette = s.solvedByIdentity[id]!!
                id + "=" + hex(palette.primary) +
                    (palette.panel?.let { ":" + hex(it) }
                        ?: "")
            }
            val key = assignmentKey(s, chunk)
            s.solvedChunks += chunk
            s.assignmentLoadedChunks += chunk
            return {
                persistCount.incrementAndGet()
                UiData.bridge.saveTitleCardColor(key, value)
            }
        }
    }

    @Synchronized
    fun peek(
        identity: String,
        session: String = "default",
        index: Int = -1,
    ): FeaturedPalette? {
        val s = sessions[session] ?: return null
        return peekLocked(s, identity, index)
    }

    private fun peekLocked(
        s: Session,
        identity: String,
        index: Int,
    ): FeaturedPalette? {
        val solved = s.solvedByIdentity[identity]
            ?: return null
        val solvedIndex = s.indexByIdentity[identity]
        // Same title at a new grid position is a new
        // window problem, not a pin from the old one.
        if (index >= 0 && solvedIndex != null &&
            solvedIndex != index
        ) {
            return null
        }
        return solved
    }

    /**
     * First-frame peek for composition. Always
     * coloured for Art Colour style: solved
     * assignment, else exact assignment cache, else
     * the instant curated palette-v2 fallback by
     * grid position. Never null, never charcoal.
     * No pool decode, no regex, no solve on the
     * calling thread; a coalesced background prepare
     * is scheduled for the chunk instead.
     */
    fun peekPersisted(
        identity: String,
        session: String = "default",
        index: Int = -1,
        columns: Int = 3,
    ): FeaturedPalette {
        peekSolved(identity, session, index)?.let {
            return it
        }
        if (index < 0) {
            return CuratedPalette
                .fallbackPaletteForIdentity(identity)
        }
        cacheMissCount.incrementAndGet()
        prepareChunk(session, chunkOf(index))
        prepareIdentity(session, identity, index, columns)
        return CuratedPalette.fallbackPalette(
            index, columns, isSeries(session),
        )
    }

    /**
     * Solved-only peek for cards (B3): non-null means
     * the card is warm and needs zero colour effects
     * (no sampling, no pool load, no prepare). Null
     * means paint the curated fallback and let the
     * solved flow deliver once. No diagnostics copy,
     * no allocation beyond the palette itself.
     */
    fun peekSolved(
        identity: String,
        session: String = "default",
        index: Int = -1,
    ): FeaturedPalette? {
        synchronized(this) {
            val s = sessions[session] ?: return null
            peekLocked(s, identity, index)?.let {
                cacheHitCount.incrementAndGet()
                return it
            }
        }
        if (index < 0) return null
        return peekAssignmentCache(identity, session, index)
    }

    /** Schedule background colour work for an unsolved
     *  card (chunk prepare + pool load), scroll-gated
     *  inside prepare. Cards call this once per
     *  identity/index/session from remember, never
     *  per recomposition. */
    fun requestColour(
        identity: String,
        session: String,
        index: Int,
        columns: Int,
    ) {
        if (index < 0) return
        prepareChunk(session, chunkOf(index))
        prepareIdentity(session, identity, index, columns)
    }

    /** Persist a candidate POOL only (extraction
     *  primary + top-12 candidates), never a chosen
     *  assignment. Existing richer |c10 pool wins.
     *  Called outside the engine lock. */
    fun persistPool(key: String, palette: FeaturedPalette) {
        val canonical = canonicalKey(key)
        val pool = FeaturedColorTool
            .sanitize(palette.candidates).take(12)
            .ifEmpty { optionsFor(palette) }
        if (pool.isEmpty()) return
        val existingRaw = UiData.bridge.titleCardColor(canonical)
        if (existingRaw != null) {
            val existing = FeaturedColorTool.decodeCandidates(existingRaw)
            fun families(list: List<FeaturedColorCandidate>) =
                list.map {
                    megaFamily(FeaturedColorTool.renderedHueOf(it.color))
                }.toSet().size
            if (families(existing) > families(pool) ||
                (families(existing) == families(pool) &&
                    existing.size >= pool.size)
            ) return
        }
        persistCount.incrementAndGet()
        UiData.bridge.saveTitleCardColor(
            canonical,
            FeaturedColorTool.encodePaletteWithCandidates(
                palette.primary, palette.secondary, pool,
            ),
        )
    }

    /** Scroll-gated pool persistence (B2): during a
     *  fling the pool waits in a bounded per-session
     *  map and persists once after settle. */
    private fun persistPoolGated(
        session: String,
        key: String,
        palette: FeaturedPalette,
    ) {
        if (!scrollActive()) {
            solveScope.launch { persistPool(key, palette) }
            return
        }
        synchronized(this) {
            val s = session(session)
            s.deferredPersists[canonicalKey(key)] = palette
            while (s.deferredPersists.size >
                MAX_DEFERRED_PERSISTS
            ) {
                s.deferredPersists.remove(
                    s.deferredPersists.keys.first(),
                )
            }
        }
        ensureSettleWatcher()
    }

    /**
     * Synchronous window flush for tests/diagnostics.
     * Production cards use [submit]/[peekPersisted].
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
            stage = if (result.ok) {
                "deltae"
            } else {
                "deltae-best-effort"
            },
            derivedCount = result.objective.derived,
            derivedPercent = if (result.assignment.isEmpty()) 0f else
                result.objective.derived * 100f /
                    result.assignment.size,
            variantCount = result.objective.variants,
            fallbackCount = result.objective.fallbacks,
            minDeltaE = result.objective.minDeltaE,
            minTouchingDeltaE =
                result.objective.minTouchingDeltaE,
            objective = result.objective,
            cacheHits = cacheHitCount.get(),
            cacheMisses = cacheMissCount.get(),
            geometryCalls = geometryCallCount.get(),
        )
    }

    internal fun optionsFor(
        sampled: FeaturedPalette,
    ): List<FeaturedColorCandidate> {
        val sanitized = FeaturedColorTool.sanitize(
            sampled.candidates,
        )
        fun isYellow(c: FeaturedColorCandidate): Boolean {
            val hsl = FeaturedColorTool.hslOf(c.color)
            return hsl.hue in 40f..58f &&
                hsl.saturation >= 0.07f
        }
        // Yellow/gold secondaries return at reduced
        // weight after every non-yellow real colour;
        // rendered panel hue still judges neighbours
        // (warm plum), so Seniors never renders
        // mustard. Empty = grey/banned-only pool:
        // the caller treats the card as unknown and
        // the curated fallback paints, never charcoal.
        val nonYellow = sanitized.filterNot { isYellow(it) }
        val clean = nonYellow + sanitized
            .filter { isYellow(it) }
            .map { it.copy(weight = it.weight * 0.55f) }
        return clean.take(12)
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
                    ColourCandidate(
                        color = palette.primary,
                        weight = 1f,
                        hue = FeaturedColorTool
                            .renderedHueOf(palette.primary),
                        panelColor = palette.panel,
                    ),
                )
            }
    }

    /** Commit one solved card. Returns persistence
     *  actions to run OUTSIDE the lock. Committed
     *  colours are frozen for the session: a late
     *  pool never recolours them. */
    private fun commitLocked(
        s: Session,
        session: String,
        identity: String,
        sampled: FeaturedPalette?,
        options: List<FeaturedColorCandidate>,
        chosen: ColourCandidate,
        index: Int,
    ): FeaturedPalette {
        val secondary = sampled?.secondary?.takeIf {
            FeaturedColorTool.isAllowedCandidate(it)
        } ?: options.firstOrNull {
            it.color != chosen.color
        }?.color
        val assigned = FeaturedPalette(
            primary = chosen.color,
            secondary = secondary,
            candidates = options.ifEmpty {
                listOf(
                    FeaturedColorCandidate(chosen.color, 1f),
                )
            },
            panel = chosen.panelColor,
        )
        s.solvedByIdentity[identity] = assigned
        s.indexByIdentity[identity] = index
        if (index >= 0) {
            s.placed[index] = assigned
            while (s.placed.size > MAX) {
                s.placed.remove(s.placed.keys.first())
            }
        }
        _solvedVersion.value += 1
        deliveryCount.incrementAndGet()
        solvedFlows["$session|$identity"]?.value = assigned
        trim(s.solvedByIdentity)
        return assigned
    }

    private fun trim(
        map: LinkedHashMap<String, FeaturedPalette>,
    ) {
        while (map.size > MAX) {
            map.remove(map.keys.first())
        }
    }

    /**
     * Buffer a card's pool for its chunk solve off
     * Main. Already-committed cards callback
     * immediately with the frozen colour (a late
     * pool never recolours); the pool is still
     * persisted for later chunks / next fingerprint.
     * Callbacks are bounded per card.
     */
    fun submit(
        key: String,
        sampled: FeaturedPalette,
        index: Int,
        columns: Int,
        session: String,
        // Cards pass no callback (B3): the solved flow
        // is the single delivery path. Callback remains
        // for tests / synchronous assign().
        callback: (FeaturedPalette) -> Unit = {},
    ) {
        val canonical = canonicalKey(key)
        val identity = canonical.split('|').take(2)
            .joinToString("|")
        if (index < 0) return
        var immediate: FeaturedPalette? = null
        var ready = false
        synchronized(this) {
            val s = session(session)
            if (s.columns != columns &&
                s.fingerprint.isEmpty()
            ) {
                s.columns = columns
            }
            immediate = peekLocked(s, identity, index)
            if (immediate == null) {
                val existing = s.pending
                    .firstOrNull { it.identity == identity }
                if (existing != null) {
                    existing.sampled = sampled
                    existing.index = index
                    existing.columns = columns
                    addCallback(existing, callback)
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
        if (immediate != null) {
            // Frozen colour stands; pool persists for
            // later chunks / next fingerprint only,
            // scroll-gated (B2).
            persistPoolGated(session, canonical, sampled)
            callback(immediate)
            return
        }
        if (ready) flushAsync(session)
    }

    /**
     * Grey/banned-only/missing art is final: the
     * card is unknown, its curated fallback freezes
     * at chunk commit, and neighbours are never
     * blocked waiting for a pool that cannot exist.
     */
    fun submitUnknown(
        key: String,
        index: Int,
        columns: Int,
        session: String,
        callback: (FeaturedPalette) -> Unit = {},
    ) {
        val canonical = canonicalKey(key)
        val identity = canonical.split('|').take(2)
            .joinToString("|")
        if (index < 0) return
        var immediate: FeaturedPalette? = null
        var ready = false
        synchronized(this) {
            val s = session(session)
            immediate = peekLocked(s, identity, index)
            if (immediate == null) {
                val existing = s.pending
                    .firstOrNull { it.identity == identity }
                if (existing != null) {
                    if (existing.sampled == null) {
                        addCallback(existing, callback)
                    } else {
                        // Real pool already landed; the
                        // unknown signal is stale.
                        return
                    }
                } else {
                    val pending = Pending(
                        canonical, null, index, columns,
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

    private fun addCallback(
        pending: Pending,
        callback: (FeaturedPalette) -> Unit,
    ) {
        pending.callbacks += callback
        while (pending.callbacks.size > MAX_CALLBACKS) {
            pending.callbacks.removeAt(0)
        }
    }

    /** A chunk is ready when every identity in it
     *  is known (pool, unknown signal, or already
     *  committed) and at least one card waits. */
    private fun chunkReady(
        s: Session,
        chunk: Int,
    ): Boolean {
        if (chunk < 0 || chunk in s.solvedChunks) {
            return false
        }
        val start = chunk * COLOUR_CHUNK_SIZE
        val end = start + COLOUR_CHUNK_SIZE - 1
        if (s.pending.none { it.index in start..end }) {
            return false
        }
        if (s.identities.isEmpty()) {
            return s.pending.count {
                it.index in start..end
            } >= COLOUR_CHUNK_SIZE
        }
        if (start >= s.identities.size) return false
        val chunkIdentities = s.identities.subList(
            start,
            minOf(s.identities.size, end + 1),
        )
        return chunkIdentities.all { identity ->
            identity in s.knownPools ||
                identity in s.solvedByIdentity
        }
    }

    /**
     * Geometry audit only. Repeated scroll frames
     * with the same visible index set do nothing:
     * no solve, no decode, no callback growth. A
     * changed visible set records rects and
     * schedules coalesced background prepares for
     * the visible + next chunks.
     */
    fun updateVisibleWindow(
        session: String,
        rects: List<ColourRect>,
        columns: Int,
    ) {
        if (rects.isEmpty()) return
        val indices = rects.map { it.index }.toSet()
        val newChunks: List<Int>
        geometryCallCount.incrementAndGet()
        synchronized(this) {
            val s = session(session)
            if (indices == s.lastVisibleIndices &&
                s.columns == columns
            ) {
                return
            }
            s.lastVisibleIndices = indices
            s.rects = rects.associateBy { it.index }
            if (s.fingerprint.isEmpty()) {
                s.columns = columns
            }
            s.visibleMaxIndex = indices.max()
            val visibleChunks = indices
                .map { chunkOf(it) }.toSet()
            newChunks = visibleChunks
                .filter { it >= 0 }.sorted()
        }
        newChunks.forEach { chunk ->
            prepareChunk(session, chunk)
            prepareChunk(
                session, chunk + 1, forceFallback = false,
            )
        }
    }

    /**
     * Chunk-range geometry (B1): the UI emits only
     * when the visible chunk range changes, packed
     * into one Long. Same range = zero work, no
     * rects, no list, no diagnostics copy, no lock
     * beyond the range check. Prepares visible
     * chunks + next (scroll-gated inside prepare).
     * Neighbour relation falls back to index/columns
     * geometry, which the Delta E solver already
     * enforces (touching >= 0.13, visible >= 0.10).
     */
    fun updateVisibleChunks(
        session: String,
        firstChunk: Int,
        lastChunk: Int,
        columns: Int,
    ) {
        if (lastChunk < 0 || lastChunk < firstChunk) {
            return
        }
        geometryCallCount.incrementAndGet()
        val packed = (firstChunk.toLong() shl 32) or
            (lastChunk.toLong() and 0xFFFFFFFFL)
        synchronized(this) {
            val s = session(session)
            if (s.lastChunkRange == packed &&
                s.columns == columns
            ) {
                return
            }
            s.lastChunkRange = packed
            if (s.fingerprint.isEmpty()) {
                s.columns = columns
            }
            s.visibleMaxIndex =
                (lastChunk + 1) * COLOUR_CHUNK_SIZE - 1
        }
        // Cap: a jump/fling prepares at most the
        // last few visible chunks + next; deferred
        // queue caps the rest during scroll.
        val from = maxOf(firstChunk, lastChunk - 3)
        for (chunk in from..lastChunk) {
            prepareChunk(session, chunk)
        }
        prepareChunk(
            session, lastChunk + 1, forceFallback = false,
        )
    }

    /** Precompute sequential chunks from persisted
     *  pools ahead of scroll (background prepare).
     *  Count only: no identity list is built. */
    fun precomputePools(
        session: String,
        startIndex: Int,
        count: Int,
        columns: Int,
    ) {
        // Performance Engine admission: zero precompute work
        // when the flag is off, the lane breaker is open, or
        // scrolling owns the frame budget. Visible cards still
        // prepare on demand; Accent default never reaches here.
        if (!UiData.bridge.colourPrecomputeAllowed()) {
            return
        }
        // Engine routing: a bounded COLOUR lease around the
        // actual chunk preparation (the check above reserves
        // nothing). One lease shared by both chunks (lane
        // concurrency is 1); each chunk closes its handle
        // when its async prepare ends or is deferred, and
        // the lease closes with the last handle. Refused =
        // skip precompute entirely.
        val lease = UiData.bridge.tryAcquireColourLease()
            ?: return
        val shared = SharedLease(lease, handles = 2)
        prepareChunk(
            session, chunkOf(startIndex),
            lease = shared.handle(),
        )
        prepareChunk(
            session,
            chunkOf(startIndex + count),
            forceFallback = false,
            lease = shared.handle(),
        )
    }

    /** Refcounted lease handles: the underlying lease
     *  closes when every handle has closed exactly once. */
    private class SharedLease(
        private val lease: AutoCloseable,
        handles: Int,
    ) {
        private val remaining =
            java.util.concurrent.atomic.AtomicInteger(handles)

        fun handle(): AutoCloseable {
            val closed =
                java.util.concurrent.atomic.AtomicBoolean(false)
            return AutoCloseable {
                if (closed.compareAndSet(false, true) &&
                    remaining.decrementAndGet() == 0
                ) {
                    lease.close()
                }
            }
        }
    }

    /**
     * Schedule one background chunk preparation,
     * coalesced per session+chunk: load persisted
     * pools, give in-flight sampling a short grace,
     * then solve/commit with curated fallbacks for
     * still-unknown cards. Never blocks, never
     * charcoals, never runs on Main.
     */
    fun prepareChunk(
        session: String,
        chunk: Int,
        forceFallback: Boolean = true,
        // Engine routing: optional COLOUR lease handle from
        // precomputePools bounding this chunk's async
        // prepare. Closed on every non-launch path (already
        // solved / deferred to settle) and in the launched
        // work's finally. Visible-path callers pass none.
        lease: AutoCloseable? = null,
    ) {
        if (chunk < 0) {
            lease?.close()
            return
        }
        var launched = false
        try {
        val generation: Int
        synchronized(this) {
            val s = sessions[session] ?: return
            if (s.fingerprint.isEmpty()) {
                // Geometry/peek before registration:
                // registration prepares first + visible
                // chunks itself. Preparing with empty
                // identities could mark a chunk solved
                // with nothing in it.
                return
            }
            if (chunk in s.solvedChunks ||
                chunk in s.preparingChunks
            ) {
                return
            }
            if (s.identities.isNotEmpty() &&
                chunk * COLOUR_CHUNK_SIZE >=
                s.identities.size
            ) {
                return
            }
            if (scrollActive()) {
                // B2: no prepare/solve/sample/persist
                // competes with the fling. Defer in a
                // bounded map; fallback already paints.
                val previous = s.deferredPrepares[chunk]
                s.deferredPrepares[chunk] =
                    forceFallback || previous == true
                while (s.deferredPrepares.size >
                    MAX_DEFERRED_PREPARES
                ) {
                    s.deferredPrepares.remove(
                        s.deferredPrepares.keys.first(),
                    )
                }
                ensureSettleWatcher()
                return
            }
            s.deferredPrepares.remove(chunk)
            s.preparingChunks += chunk
            generation = s.generation
            diagnostics = diagnostics.copy(
                prepareCount =
                    diagnostics.prepareCount + 1,
            )
        }
        launched = true
        solveScope.launch {
            try {
                if (scrollActive()) {
                    // Scroll started after scheduling:
                    // hand back to the deferred queue.
                    synchronized(this@ColourEngine) {
                        sessions[session]?.let { s ->
                            if (s.generation ==
                                generation
                            ) {
                                s.deferredPrepares[chunk] =
                                    forceFallback
                            }
                        }
                    }
                    ensureSettleWatcher()
                    return@launch
                }
                loadPersistedPools(session, chunk)
                // Grace for in-flight sampling, in
                // small steps so a pool-complete chunk
                // solves immediately.
                var waited = 0L
                while (waited < PREPARE_GRACE_MS) {
                    val done = synchronized(this@ColourEngine) {
                        val s = sessions[session]
                        s == null ||
                            s.generation != generation ||
                            chunk in s.solvedChunks ||
                            chunkReady(s, chunk)
                    }
                    if (done) break
                    // Suspend, never block the single
                    // solve thread: pool loads and
                    // other chunks queue behind it.
                    kotlinx.coroutines.delay(50)
                    waited += 50
                }
                val stale = synchronized(this@ColourEngine) {
                    val s = sessions[session]
                    s == null || s.generation != generation
                }
                if (!stale && scrollActive()) {
                    synchronized(this@ColourEngine) {
                        sessions[session]
                            ?.deferredPrepares
                            ?.put(chunk, forceFallback)
                    }
                    ensureSettleWatcher()
                } else if (!stale) {
                    if (forceFallback) {
                        flush(
                            session, complete = false,
                            forceChunk = chunk,
                        )
                    } else {
                        flush(session, complete = false)
                    }
                }
            } finally {
                synchronized(this@ColourEngine) {
                    sessions[session]
                        ?.preparingChunks?.remove(chunk)
                }
                lease?.close()
            }
        }
        } finally {
            // Non-launch paths (solved/deferred/no session)
            // release the handle here; launched work
            // releases it in its own finally above.
            if (!launched) lease?.close()
        }
    }

    /** Load persisted |c10 pools for a chunk's
     *  identities into pending (background thread;
     *  decode never happens in composition/scroll). */
    private fun loadPersistedPools(
        session: String,
        chunk: Int,
    ) {
        val identities: List<String>
        val columns: Int
        synchronized(this) {
            val s = sessions[session] ?: return
            if (s.identities.isEmpty()) return
            val start = chunk * COLOUR_CHUNK_SIZE
            if (start >= s.identities.size) return
            identities = s.identities.subList(
                start,
                minOf(
                    s.identities.size,
                    start + COLOUR_CHUNK_SIZE,
                ),
            )
            columns = s.columns
        }
        val start = chunk * COLOUR_CHUNK_SIZE
        identities.forEachIndexed { offset, identity ->
            val index = start + offset
            synchronized(this) {
                val s = sessions[session] ?: return
                if (identity in s.knownPools ||
                    identity in s.solvedByIdentity
                ) {
                    return@forEachIndexed
                }
            }
            val (key, raw) = UiData.bridge
                .titleCardColorForIdentity(identity)
                ?: return@forEachIndexed
            if (!isCurrentCacheKey(key)) {
                return@forEachIndexed
            }
            val pool = FeaturedColorTool
                .decodeCandidates(raw)
            if (pool.isEmpty()) return@forEachIndexed
            submit(
                key,
                FeaturedPalette(
                    primary = pool.first().color,
                    secondary = pool.getOrNull(1)?.color,
                    candidates = pool,
                ),
                index, columns, session,
            ) { }
        }
    }

    /**
     * Background persisted-pool load for one card
     * (peek path): decode off Main, submit for the
     * chunk solve. Coalesced per identity; old pool
     * versions are ignored so the poster re-extracts.
     */
    private fun prepareIdentity(
        session: String,
        identity: String,
        index: Int,
        columns: Int,
    ) {
        // B2: pool loading happens in chunk
        // preparation only; during scroll the chunk
        // prepare is already deferred and will load
        // every pool in the chunk after settle.
        if (scrollActive()) return
        synchronized(this) {
            val s = session(session)
            if (identity in s.knownPools ||
                identity in s.solvedByIdentity ||
                !s.preparingIdentities.add(identity)
            ) {
                return
            }
        }
        solveScope.launch {
            try {
                val (key, raw) = UiData.bridge
                    .titleCardColorForIdentity(identity)
                    ?: return@launch
                if (!isCurrentCacheKey(key)) return@launch
                val pool = FeaturedColorTool
                    .decodeCandidates(raw)
                if (pool.isEmpty()) return@launch
                submit(
                    key,
                    FeaturedPalette(
                        primary = pool.first().color,
                        secondary = pool.getOrNull(1)?.color,
                        candidates = pool,
                    ),
                    index, columns, session,
                ) { }
            } finally {
                synchronized(this@ColourEngine) {
                    sessions[session]
                        ?.preparingIdentities?.remove(identity)
                }
            }
        }
    }

    /**
     * One global settle watcher (B2): suspends until
     * ScrollGate reports settled + still, then drains
     * every session's deferred prepares/flush/persists
     * exactly once. No polling, no per-card waiter.
     */
    private fun ensureSettleWatcher() {
        if (!settleWatcherRunning.compareAndSet(
                false, true,
            )
        ) {
            return
        }
        solveScope.launch {
            try {
                while (true) {
                    ScrollGate.awaitSettled(SETTLE_MS)
                    if (!drainDeferred()) break
                }
            } finally {
                settleWatcherRunning.set(false)
                val pending = synchronized(
                    this@ColourEngine,
                ) { hasDeferredLocked() }
                if (pending) ensureSettleWatcher()
            }
        }
    }

    private fun hasDeferredLocked(): Boolean =
        sessions.values.any {
            it.deferredPrepares.isNotEmpty() ||
                it.deferredFlush ||
                it.deferredPersists.isNotEmpty()
        }

    /** Drain deferred work after settle. Returns true
     *  when work was re-deferred (scroll resumed) and
     *  the watcher should wait again. */
    private fun drainDeferred(): Boolean {
        data class Drain(
            val session: String,
            val prepares: List<Pair<Int, Boolean>>,
            val flush: Boolean,
            val persists: List<
                Pair<String, FeaturedPalette>,
                >,
        )
        val drains = synchronized(this) {
            sessions.entries.mapNotNull { (name, s) ->
                if (s.deferredPrepares.isEmpty() &&
                    !s.deferredFlush &&
                    s.deferredPersists.isEmpty()
                ) {
                    null
                } else {
                    val drain = Drain(
                        name,
                        s.deferredPrepares.entries.map {
                            it.key to it.value
                        },
                        s.deferredFlush,
                        s.deferredPersists.entries.map {
                            it.key to it.value
                        },
                    )
                    s.deferredPrepares.clear()
                    s.deferredFlush = false
                    s.deferredPersists.clear()
                    drain
                }
            }
        }
        drains.forEach { drain ->
            drain.persists.forEach { (key, palette) ->
                persistPool(key, palette)
            }
            drain.prepares.forEach { (chunk, force) ->
                prepareChunk(drain.session, chunk, force)
            }
            if (drain.flush) flushAsync(drain.session)
        }
        return synchronized(this) { hasDeferredLocked() }
    }

    private fun flushAsync(session: String) {
        if (scrollActive()) {
            // B2: chunk-ready solves wait for settle;
            // pending pools stay buffered, fallback
            // paints, one drain resumes everything.
            synchronized(this) {
                sessions[session]?.deferredFlush = true
            }
            ensureSettleWatcher()
            return
        }
        synchronized(flushLock) {
            if (!flushInFlight.add(session)) {
                flushRerun += session
                return
            }
        }
        solveScope.launch {
            try {
                flush(session, complete = false)
            } finally {
                val rerun = synchronized(flushLock) {
                    flushInFlight.remove(session)
                    flushRerun.remove(session)
                }
                if (rerun) flushAsync(session)
            }
        }
    }

    /** Force-solve waiting chunks (tests/diagnostics
     *  and list end). Production uses submit/prepare. */
    fun flush(session: String) = flush(session, complete = true)

    private data class ChunkEntry(
        val identity: String,
        val index: Int,
        val pending: Pending?,
        val card: ColourCard,
        val options: List<FeaturedColorCandidate>,
    )

    /**
     * Solve chunks sequentially. A chunk commits
     * when pool-complete, when forced by prepare
     * (visible chunk after sampling grace, unknown
     * cards spend curated fallback), or on complete
     * flush. Committed cards pin later chunks.
     * Persistence and callbacks run outside the lock.
     */
    fun flush(
        session: String,
        complete: Boolean,
        forceChunk: Int = -1,
    ) {
        synchronized(flushLock) {
            var forced = forceChunk
            while (true) {
                val entries: List<ChunkEntry>
                val columns: Int
                val pins: List<ColourPin>
                val rects: Map<Int, ColourRect>
                val chunk: Int
                synchronized(this) {
                    val s = sessions[session] ?: return
                    columns = s.columns
                    rects = s.rects
                    val pendingChunks = s.pending
                        .filter { it.index >= 0 }
                        .map { chunkOf(it.index) }
                        .distinct().sorted()
                    val chosen = when {
                        forced >= 0 &&
                            forced !in s.solvedChunks -> forced
                        complete -> pendingChunks.firstOrNull()
                            ?: if (s.identities.isNotEmpty()) {
                                (0..chunkOf(
                                    s.identities.size - 1,
                                )).firstOrNull {
                                    it !in s.solvedChunks &&
                                        s.identities
                                            .subList(
                                                it * COLOUR_CHUNK_SIZE,
                                                minOf(
                                                    s.identities.size,
                                                    (it + 1) *
                                                        COLOUR_CHUNK_SIZE,
                                                ),
                                            )
                                            .any { id ->
                                                id !in
                                                    s.solvedByIdentity
                                            }
                                }
                            } else {
                                null
                            }
                        else -> pendingChunks.firstOrNull {
                            chunkReady(s, it)
                        }
                    }
                    if (chosen == null) {
                        if (!complete && forced < 0 &&
                            pendingChunks.isNotEmpty()
                        ) {
                            diagnostics = diagnostics.copy(
                                stage = "waiting-chunk",
                                fingerprint = s.fingerprint,
                                chunk = pendingChunks.first(),
                            )
                        }
                        return
                    }
                    chunk = chosen
                    val forceThis = complete || forced == chunk
                    forced = -1
                    val start = chunk * COLOUR_CHUNK_SIZE
                    val end = start + COLOUR_CHUNK_SIZE - 1
                    val built = mutableListOf<ChunkEntry>()
                    var ready = true
                    if (s.identities.isNotEmpty() &&
                        start < s.identities.size
                    ) {
                        val chunkIdentities =
                            s.identities.subList(
                                start,
                                minOf(
                                    s.identities.size,
                                    end + 1,
                                ),
                            )
                        chunkIdentities.forEachIndexed {
                                offset, identity ->
                            val index = start + offset
                            if (s.indexByIdentity[identity] ==
                                index &&
                                identity in s.solvedByIdentity
                            ) {
                                return@forEachIndexed
                            }
                            val pending = s.pending
                                .firstOrNull {
                                    it.identity == identity
                                }
                            val entry = buildEntry(
                                session, identity, index,
                                pending, columns, forceThis,
                            )
                            if (entry == null) {
                                ready = false
                            } else {
                                built += entry
                            }
                        }
                    } else {
                        s.pending
                            .filter { it.index in start..end }
                            .sortedWith(
                                compareBy(
                                    { it.index }, { it.key },
                                ),
                            )
                            .distinctBy { it.index }
                            .forEach { pending ->
                                val entry = buildEntry(
                                    session, pending.identity,
                                    pending.index, pending,
                                    pending.columns, forceThis,
                                )
                                if (entry == null) {
                                    ready = false
                                } else {
                                    built += entry
                                }
                            }
                    }
                    if (!ready) {
                        diagnostics = diagnostics.copy(
                            stage = "waiting-chunk",
                            fingerprint = s.fingerprint,
                            chunk = chunk,
                        )
                        return
                    }
                    if (built.isEmpty()) {
                        s.solvedChunks += chunk
                        if (!complete) return
                        // Complete flush: move to next
                        // unsolved chunk or finish.
                        val more = s.identities.isNotEmpty() &&
                            (0..chunkOf(
                                s.identities.size - 1,
                            )).any {
                                it !in s.solvedChunks
                            }
                        if (!more) return
                        continue
                    }
                    entries = built
                    val entryKeys = entries
                        .mapNotNull { it.pending?.key }
                        .toSet()
                    s.pending.removeAll {
                        it.key in entryKeys
                    }
                    pins = pinsFor(
                        s, entries.map { it.index },
                        columns, rects,
                    )
                }
                val started = System.nanoTime()
                val result = ColourSolver.solve(
                    cards = entries.map { it.card },
                    columns = columns,
                    spec = ColourPresets.forSession(session),
                    pins = pins,
                    rects = rects,
                )
                diagnostics = diagnostics.copy(
                    solveCount = diagnostics.solveCount + 1,
                    fingerprint = fingerprintOf(session),
                    chunk = chunk,
                )
                recordDiagnostics(result, started)
                val callbacks =
                    mutableListOf<() -> Unit>()
                val persistActions =
                    mutableListOf<() -> Unit>()
                synchronized(this) {
                    val s = session(session)
                    for (entry in entries) {
                        val chosen = result.assignment[
                            entry.index
                        ] ?: entry.card.candidates.first()
                        val assigned = commitLocked(
                            s, session, entry.identity,
                            entry.pending?.sampled,
                            entry.options, chosen,
                            entry.index,
                        )
                        entry.pending?.callbacks?.forEach { cb ->
                            callbacks += { cb(assigned) }
                        }
                        val sampled = entry.pending?.sampled
                        val key = entry.pending?.key
                        if (sampled != null && key != null) {
                            persistActions += {
                                persistPool(key, sampled)
                            }
                        }
                    }
                    s.solvedChunks += chunk
                }
                persistAssignmentAction(session, chunk)
                    ?.let { persistActions += it }
                // Outside the lock: persistence first,
                // then card callbacks.
                persistActions.forEach { it() }
                callbacks.forEach { it() }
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

    /** Build one chunk card, or null when the chunk
     *  must wait for a pool (not forced). Unknown /
     *  grey / empty-pool cards get the curated
     *  fallback candidate; they never block and
     *  never paint charcoal. */
    private fun buildEntry(
        session: String,
        identity: String,
        index: Int,
        pending: Pending?,
        columns: Int,
        force: Boolean,
    ): ChunkEntry? {
        val sampled = pending?.sampled
        if (sampled != null) {
            val options = optionsFor(sampled)
            if (options.isNotEmpty()) {
                return ChunkEntry(
                    identity, index, pending,
                    ColourCard(
                        index = index,
                        title = identity,
                        candidates = options.map {
                            ColourCandidate.of(it)
                        },
                    ),
                    options,
                )
            }
            // Grey/banned-only pool: unknown card.
            return unknownEntry(
                session, identity, index, pending, columns,
            )
        }
        if (pending != null || force) {
            return unknownEntry(
                session, identity, index, pending, columns,
            )
        }
        return null
    }

    private fun unknownEntry(
        session: String,
        identity: String,
        index: Int,
        pending: Pending?,
        columns: Int,
    ): ChunkEntry {
        val fallback = CuratedPalette.fallbackCandidate(
            index, columns, isSeries(session),
        )
        return ChunkEntry(
            identity, index, pending,
            ColourCard(
                index = index,
                title = identity,
                candidates = listOf(fallback),
                unknown = true,
            ),
            emptyList(),
        )
    }

    fun clearForTest() {
        // Lock order is flushLock -> engine lock
        // everywhere (flush holds flushLock while
        // taking the engine lock). Taking them in
        // the opposite order here deadlocked the
        // v1.2.368 local gate for 16 minutes:
        // clearForTest held the engine lock waiting
        // for flushLock while a background flush
        // held flushLock waiting for the engine.
        synchronized(flushLock) {
            synchronized(this) {
                sessions.clear()
                solvedFlows.clear()
                flushInFlight.clear()
                flushRerun.clear()
                _solvedVersion.value = 0
                diagnostics = Diagnostics()
                registrationsApplied.set(0)
                registrationsIgnored.set(0)
                geometryCallCount.set(0)
                deliveryCount.set(0)
                persistCount.set(0)
                cacheHitCount.set(0)
                cacheMissCount.set(0)
            }
        }
    }
}

/**
 * Bounded sampling queue: 2 workers, visible cards
 * first. Background (prefetch) jobs are capped and
 * deduplicated by key so a fling cannot grow the
 * queue without bound or re-sample the same poster;
 * visible jobs are never dropped (dropping left
 * colourful cards waiting forever). Prefetch never
 * spawns a thread per poster and never competes
 * with visible sampling or scroll.
 */
object ArtColorSamplingQueue {
    private class Job<T>(
        val priority: Int,
        val sequence: Long,
        val dedupeKey: String?,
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

    private const val MAX_BACKGROUND = 96
    private val queue =
        java.util.concurrent.PriorityBlockingQueue<Job<*>>()
    private val backgroundKeys =
        java.util.concurrent.ConcurrentHashMap
            .newKeySet<String>()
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
                        job.dedupeKey?.let {
                            backgroundKeys.remove(it)
                        }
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
        samplingCount.incrementAndGet()
        val job = Job(
            if (visible) 0 else 1,
            sequence.getAndIncrement(), null, task,
        )
        queue.put(job)
        return job.future.get()
    }

    /** Fire-and-forget background work on the same
     *  bounded workers. [dedupeKey] collapses repeat
     *  prefetch of the same poster; excess background
     *  work is dropped rather than queued forever. */
    fun submitAsync(
        visible: Boolean = false,
        dedupeKey: String? = null,
        task: () -> Unit,
    ) {
        ensureWorkers()
        if (!visible) {
            if (queue.size >= MAX_BACKGROUND) return
            if (dedupeKey != null &&
                !backgroundKeys.add(dedupeKey)
            ) {
                return
            }
        }
        queue.put(
            Job(
                if (visible) 0 else 1,
                sequence.getAndIncrement(),
                dedupeKey, task,
            ),
        )
    }

    /** Queue depth for diagnostics/tests. */
    fun depth(): Int = queue.size

    /** Actual sampling jobs started (B2 counter:
     *  flat during a fling). */
    val samplingCount = AtomicInteger(0)
}
