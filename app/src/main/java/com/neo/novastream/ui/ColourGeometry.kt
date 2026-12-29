package com.neo.novastream.ui

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import com.neo.novastream.ui.colour.COLOUR_CHUNK_SIZE
import com.neo.novastream.ui.colour.ColourEngine
import kotlinx.coroutines.flow.distinctUntilChanged

/** One visible card resolved to its Colour Engine
 *  session/index. Only the resolved geometry variant
 *  (Search sections / Actor headers, where layout
 *  index is not the colour index) still uses this,
 *  and only on chunk-range change, never per frame. */
data class ColourGeometryTarget(
    val session: String,
    val index: Int,
    val columns: Int,
)

/**
 * App-wide Colour Engine wiring, smoothness batches
 * 1-3 (Mohammed GT 6 stutter, 2026-12-29):
 *
 * B1 registration: call sites pass the stable source
 * list itself. No identity list is built and no
 * hashCode runs in composition; recomposition is a
 * single reference check. The engine ignores an
 * identical source generation before mapping or
 * fingerprinting, coalesces to one registration in
 * flight per session, and supersedes stale pending
 * registrations. Identity mapping + fingerprint run
 * off Main once per actual list change.
 *
 * B1 geometry: snapshotFlow reads only the first and
 * last visible layout index and packs the visible
 * chunk range into one Long — no visibleItemsInfo
 * mapping, no rect list, no groupBy per scroll
 * frame. The engine is called only when the chunk
 * range changes, and even then only schedules
 * scroll-gated prepares (B2). Scrolling itself is a
 * synchronous assignment read plus the instant
 * curated fallback — never charcoal, never a solve.
 */
@Composable
fun <T> ColourListEffect(
    session: String,
    source: List<T>,
    columns: Int,
    identityOf: (T) -> String,
) {
    // Accent Cards default / Classic: zero Colour
    // Engine registration, geometry, solve or sampling
    // work. Only Art Colour runs the engine.
    if (!DesignPrefs.titleCardArtColour) return
    // Last registered generation for this call site:
    // source reference + session + columns. A new
    // session string (query/sort/category change)
    // re-registers even with the same source list.
    val last = remember { arrayOfNulls<Any>(3) }
    SideEffect {
        if (last[0] !== source ||
            last[1] != session ||
            last[2] != columns
        ) {
            last[0] = source
            last[1] = session
            last[2] = columns
            ColourEngine.registerSourceAsync(
                session, source, columns,
            ) {
                source.map(identityOf)
            }
        }
    }
}

/** Packed visible chunk range from first/last
 *  visible layout index only. -1 = nothing visible.
 *  [indexOffset] maps layout index to colour index
 *  (Browse header is layout 0, cards offset by -1). */
private fun packedChunkRange(
    firstLayoutIndex: Int,
    lastLayoutIndex: Int,
    indexOffset: Int,
): Long {
    val first = firstLayoutIndex + indexOffset
    val last = lastLayoutIndex + indexOffset
    if (last < 0) return -1L
    val firstChunk = maxOf(first, 0) / COLOUR_CHUNK_SIZE
    val lastChunk = last / COLOUR_CHUNK_SIZE
    return (firstChunk.toLong() shl 32) or
        (lastChunk.toLong() and 0xFFFFFFFFL)
}

@Composable
fun ColourGridGeometryEffect(
    state: LazyGridState,
    session: String,
    columns: Int,
    indexOffset: Int = 0,
) {
    if (!DesignPrefs.titleCardArtColour) return
    LaunchedEffect(state, session, columns, indexOffset) {
        snapshotFlow {
            val visible = state.layoutInfo.visibleItemsInfo
            if (visible.isEmpty()) {
                -1L
            } else {
                packedChunkRange(
                    visible.first().index,
                    visible.last().index,
                    indexOffset,
                )
            }
        }.distinctUntilChanged().collect { packed ->
            if (packed >= 0L) {
                ColourEngine.updateVisibleChunks(
                    session,
                    (packed shr 32).toInt(),
                    packed.toInt(),
                    columns,
                )
            }
        }
    }
}

@Composable
fun ColourListGeometryEffect(
    state: LazyListState,
    session: String,
    columns: Int,
    indexOffset: Int = 0,
) {
    if (!DesignPrefs.titleCardArtColour) return
    LaunchedEffect(state, session, columns, indexOffset) {
        snapshotFlow {
            val visible = state.layoutInfo.visibleItemsInfo
            if (visible.isEmpty()) {
                -1L
            } else {
                packedChunkRange(
                    visible.first().index,
                    visible.last().index,
                    indexOffset,
                )
            }
        }.distinctUntilChanged().collect { packed ->
            if (packed >= 0L) {
                ColourEngine.updateVisibleChunks(
                    session,
                    (packed shr 32).toInt(),
                    packed.toInt(),
                    columns,
                )
            }
        }
    }
}

/**
 * Resolved geometry for grids where layout index is
 * not the colour index (Search sections share one
 * grid; Actor has header items). snapshotFlow folds
 * only (session, chunk) pairs into one Long — it
 * allocates no list and builds no rects; [resolve]
 * must return a precomputed target or null and must
 * not build session strings. The full resolve runs
 * once per chunk-signature change in collect, which
 * then reports chunk ranges per session.
 */
@Composable
fun ColourGridGeometryEffectResolved(
    state: LazyGridState,
    key: Any?,
    resolve: (key: Any?, layoutIndex: Int) -> ColourGeometryTarget?,
) {
    if (!DesignPrefs.titleCardArtColour) return
    LaunchedEffect(state, key) {
        snapshotFlow {
            var signature = 0L
            for (item in state.layoutInfo.visibleItemsInfo) {
                val target = resolve(item.key, item.index)
                    ?: continue
                val chunk = target.index / COLOUR_CHUNK_SIZE
                // Order-independent fold of session+chunk.
                signature = signature xor
                    ((target.session.hashCode().toLong() shl 32) or
                        (chunk.toLong() and 0xFFFFFFFFL)) *
                    -7046029254386353131L
            }
            signature
        }.distinctUntilChanged().collect {
            // Chunk signature changed: resolve the
            // visible window once, report ranges.
            val ranges =
                HashMap<String, IntArray>()
            for (item in state.layoutInfo.visibleItemsInfo) {
                val target = resolve(item.key, item.index)
                    ?: continue
                val chunk = target.index / COLOUR_CHUNK_SIZE
                val range = ranges.getOrPut(target.session) {
                    intArrayOf(chunk, chunk, target.columns)
                }
                if (chunk < range[0]) range[0] = chunk
                if (chunk > range[1]) range[1] = chunk
            }
            ranges.forEach { (session, range) ->
                ColourEngine.updateVisibleChunks(
                    session, range[0], range[1], range[2],
                )
            }
        }
    }
}
