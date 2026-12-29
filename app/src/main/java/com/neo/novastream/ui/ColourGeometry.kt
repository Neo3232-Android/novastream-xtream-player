package com.neo.novastream.ui

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import com.neo.novastream.ui.colour.ColourEngine
import com.neo.novastream.ui.colour.ColourRect

/** One visible card resolved to its Colour Engine session/index. */
data class ColourGeometryTarget(
    val session: String,
    val index: Int,
    val columns: Int,
)

/**
 * App-wide Colour Engine wiring (Mohammed approved
 * 2026-12-29 once-for-all architecture): every list
 * registers its fingerprint (session descriptor with
 * type/category/sort/query/filters/columns + ordered
 * identities + catalog generation + rules/pool
 * version) before its cards compose, so the
 * assignment cache can be read synchronously in
 * composition and chunks solve sequentially with
 * overlap-row pins. Geometry effects feed actual
 * visible+partial rects; the engine pre-solves
 * visible + next 2 rows in the background and
 * scrolling over solved/cached chunks solves
 * nothing. No timer, no partial pin/callback.
 */
@Composable
fun ColourListEffect(
    session: String,
    identities: List<String>,
    columns: Int,
    catalogGeneration: Int = identities.hashCode(),
) {
    remember(session, identities, columns, catalogGeneration) {
        ColourEngine.registerList(
            session, identities, columns, catalogGeneration,
        )
        true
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
            state.layoutInfo.visibleItemsInfo.mapNotNull { item ->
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
        }.collect { entries ->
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
            state.layoutInfo.visibleItemsInfo.mapNotNull { item ->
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
        }.collect { entries ->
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
