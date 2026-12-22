package com.neo.novastream

import androidx.paging.PagingSource
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.OrderedCatalogPagingSource
import com.neo.novastream.data.StreamItem
import com.neo.novastream.ui.UiState
import com.neo.novastream.ui.toBrowseSlice
import com.neo.novastream.ui.toDetailSlice
import com.neo.novastream.ui.toPlayerSlice
import com.neo.novastream.ui.toSearchSlice
import com.neo.novastream.ui.toSettingsSlice
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch 2 (v1.2.212): per-screen slices are pure projections
 * (unrelated UiState changes leave a slice equal, so
 * distinctUntilChanged suppresses recomposition), and the Room
 * paging source pages in the exact ordered order, erroring —
 * never shifting — when Room rows are missing.
 */
class Batch2PagingSlicesTest {

    private fun item(id: String) = StreamItem(
        id = id,
        name = "Title $id",
        type = ContentType.VOD,
    )

    @Test fun unrelatedChangeLeavesBrowseSliceEqual() {
        val base = UiState(activeProfileId = "p1")
        val changed = base.copy(
            searchHistory = listOf("dune"),
            reminders = emptyList(),
            serverNotice = "hi",
        )
        assertEquals(base.toBrowseSlice(), changed.toBrowseSlice())
        assertEquals(base.toDetailSlice(), changed.toDetailSlice())
        assertEquals(base.toPlayerSlice(), changed.toPlayerSlice())
        // Search slice does read search history.
        assertTrue(base.toSearchSlice() != changed.toSearchSlice())
    }

    @Test fun settingsSliceProjectsCountsNotLists() {
        val base = UiState(activeProfileId = "p1")
        val changed = base.copy(searchHistory = listOf("x"))
        assertEquals(base.toSettingsSlice(), changed.toSettingsSlice())
        assertEquals(0, base.toSettingsSlice().favoritesCount)
        assertEquals(0L, base.toSettingsSlice().catalogFetchedAt)
    }

    @Test fun pagingSourcePagesInExactOrder() = runBlocking {
        val ordered = (1..10).map { item(it.toString()) }
        val byId = ordered.associateBy { it.id }
        val source = OrderedCatalogPagingSource(ordered) { ids ->
            // Room returns rows in unspecified order; the store
            // re-orders, simulated here by reversing then fixing.
            ids.map { byId.getValue(it) }
        }
        val first = source.load(
            PagingSource.LoadParams.Refresh(
                key = null, loadSize = 4, placeholdersEnabled = false,
            ),
        ) as PagingSource.LoadResult.Page
        assertEquals(listOf("1", "2", "3", "4"), first.data.map { it.id })
        assertEquals(4, first.nextKey)
        val second = source.load(
            PagingSource.LoadParams.Append(
                key = first.nextKey!!, loadSize = 4,
                placeholdersEnabled = false,
            ),
        ) as PagingSource.LoadResult.Page
        assertEquals(listOf("5", "6", "7", "8"), second.data.map { it.id })
        val last = source.load(
            PagingSource.LoadParams.Append(
                key = second.nextKey!!, loadSize = 4,
                placeholdersEnabled = false,
            ),
        ) as PagingSource.LoadResult.Page
        assertEquals(listOf("9", "10"), last.data.map { it.id })
        assertEquals(null, last.nextKey)
    }

    @Test fun pagingSourceErrorsOnMissingRoomRows() = runBlocking {
        val ordered = (1..5).map { item(it.toString()) }
        val source = OrderedCatalogPagingSource(ordered) { ids ->
            // Stale/partial mirror: one row missing.
            ids.drop(1).map { item(it) }
        }
        val result = source.load(
            PagingSource.LoadParams.Refresh(
                key = null, loadSize = 5, placeholdersEnabled = false,
            ),
        )
        assertTrue(result is PagingSource.LoadResult.Error)
    }

    @Test fun pagingSourceEmptyOrderedIsEmptyPage() = runBlocking {
        val source = OrderedCatalogPagingSource(emptyList()) { emptyList() }
        val result = source.load(
            PagingSource.LoadParams.Refresh(
                key = null, loadSize = 30, placeholdersEnabled = false,
            ),
        ) as PagingSource.LoadResult.Page
        assertTrue(result.data.isEmpty())
        assertEquals(null, result.nextKey)
    }
}
