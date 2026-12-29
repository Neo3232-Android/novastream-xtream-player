package com.neo.novastream.ui

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import com.neo.novastream.data.StreamItem
import com.neo.novastream.ui.colour.ColourEngine
import com.neo.novastream.ui.colour.ColourRect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/** One visible card resolved to its Colour Engine session/index. */
data class ColourGeometryTarget(
    val session: String,
    val index: Int,
    val columns: Int,
)

/**
 * App-wide Colour Engine wiring, OKLCH rebuild
 * (Mohammed approved 2026-12-29): every list
 * registers its fingerprint (session descriptor +
 * ordered identities + rules/pool version) OFF Main
 * once per list snapshot, so the assignment cache
 * reads synchronously in composition and chunks
 * pre-solve in the background. Geometry effects are
 * distinct by visible index set: scroll frames with
 * the same visible cards do no work at all, and a
 * changed set only schedules coalesced background
 * prepares. Scrolling itself is a synchronous
 * assignment-map read plus the instant curated
 * fallback — never charcoal, never a solve.
 */
@Composable
fun ColourListEffect(
    session: String,
    identities: List<String>,
    columns: Int,
    catalogGeneration: Int = identities.hashCode(),
) {
    val scope = rememberCoroutineScope()
    val last = remember(session) {
        arrayOfNulls<List<String>>(1)
    }
    SideEffect {
        if (last[0] !== identities) {
            last[0] = identities
            scope.launch(Dispatchers.Default) {
                ColourEngine.registerList(
                    session, identities, columns,
                    catalogGeneration,
                )
            }
        }
    }
}

/** Catalog-size lists (Browse): identity mapping
 *  and fingerprinting both run off Main, keyed by
 *  list reference so recomposition is O(1). */
@Composable
fun ColourListEffectItems(
    session: String,
    items: List<StreamItem>,
    columns: Int,
) {
    val scope = rememberCoroutineScope()
    val last = remember(session) {
        arrayOfNulls<List<StreamItem>>(1)
    }
    SideEffect {
        if (last[0] !== items) {
            last[0] = items
            scope.launch(Dispatchers.Default) {
                ColourEngine.registerList(
                    session,
                    items.map { "${it.type}|${it.id}" },
                    columns,
                )
            }
        }
    }
}

@Composable
fun ColourGridGeometryEffect(
    state: LazyGridState,
    key: Any?,
    resolve: (key: Any?, layoutIndex: Int) -> ColourGeometryTarget?,
) {
    LaunchedEffect(state, key) {
        snapshotFlow {
            state.layoutInfo.visibleItemsInfo
                .map { it.index }
        }.distinctUntilChanged().collect {
            val entries = state.layoutInfo.visibleItemsInfo
                .mapNotNull { item ->
                    val target = resolve(item.key, item.index)
                        ?: return@mapNotNull null
                    target to ColourRect(
                        index = target.index,
                        x = item.offset.x,
                        y = item.offset.y,
                        width = item.size.width,
                        height = item.size.height,
                    )
                }
            entries.groupBy { it.first.session }
                .forEach { (session, group) ->
                    ColourEngine.updateVisibleWindow(
                        session,
                        group.map { it.second }
                            .distinctBy { it.index },
                        group.first().first.columns,
                    )
                }
        }
    }
}

@Composable
fun ColourListGeometryEffect(
    state: LazyListState,
    key: Any?,
    resolve: (key: Any?, layoutIndex: Int) -> ColourGeometryTarget?,
) {
    LaunchedEffect(state, key) {
        snapshotFlow {
            state.layoutInfo.visibleItemsInfo
                .map { it.index }
        }.distinctUntilChanged().collect {
            val entries = state.layoutInfo.visibleItemsInfo
                .mapNotNull { item ->
                    val target = resolve(item.key, item.index)
                        ?: return@mapNotNull null
                    target to ColourRect(
                        index = target.index,
                        x = item.offset,
                        y = 0,
                        width = item.size,
                        height = 1,
                    )
                }
            entries.groupBy { it.first.session }
                .forEach { (session, group) ->
                    ColourEngine.updateVisibleWindow(
                        session,
                        group.map { it.second }
                            .distinctBy { it.index },
                        group.first().first.columns,
                    )
                }
        }
    }
}
