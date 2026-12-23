package com.neo.novastream

import com.neo.novastream.data.AppSettings
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.Discovery
import com.neo.novastream.data.MultiViewLayout
import com.neo.novastream.data.MultiViewState
import com.neo.novastream.data.Profile
import com.neo.novastream.data.StreamItem
import com.neo.novastream.data.ViewerProfile
import com.neo.novastream.ui.BridgeUiState
import com.neo.novastream.ui.BrowseResultCache
import com.neo.novastream.ui.UiState
import com.neo.novastream.ui.bridgeLastSyncedText
import com.neo.novastream.ui.multiViewAssignSlot
import com.neo.novastream.ui.toBrowseSlice
import com.neo.novastream.ui.toDetailSlice
import com.neo.novastream.ui.toDownloadsSlice
import com.neo.novastream.ui.toHomeSlice
import com.neo.novastream.ui.toSearchSlice
import com.neo.novastream.ui.toSettingsSlice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Exact-boundary tests for the 19 K-Gene survivors left after
 * v1.2.235. The seven equivalent mutants no test can kill are
 * documented in docs/kgene-equivalent-mutants.md.
 */
class MutationRemainingTest {

    @Test
    fun lastSyncedExactClockBoundaries() {
        val syncedAt = 1_700_000_000_000L
        val bridge = BridgeUiState(
            lastSyncedAtMs = syncedAt,
            deviceName = "GT 6",
        )
        fun at(ageMs: Long) =
            bridgeLastSyncedText(bridge, syncedAt + ageMs)
        assertEquals("Just now · GT 6", at(89_999L))
        // Exactly 90s is no longer "just now".
        assertEquals("1m ago · GT 6", at(90_000L))
        assertEquals("59m ago · GT 6", at(3_599_999L))
        // Exactly 1h switches to hours.
        assertEquals("1h ago · GT 6", at(3_600_000L))
        assertEquals("23h ago · GT 6", at(86_399_999L))
        // Exactly 24h switches to the calendar date.
        val dated = at(86_400_000L)
        assertFalse(dated.contains("ago"))
        assertTrue(dated.endsWith(" · GT 6"))
    }

    @Test
    fun activeViewerDuplicateIdsKeepFirst() {
        val first = ViewerProfile(
            id = "v1", serverProfileId = "p1", name = "First",
        )
        val second = first.copy(name = "Second")
        val state = UiState(
            profiles = listOf(Profile("p1", "One")),
            activeProfileId = "p1",
            viewerProfiles = listOf(first, second),
            activeViewerId = "v1",
        )
        assertEquals("First", state.activeViewer?.name)
        assertEquals("First", state.toHomeSlice().activeViewer?.name)
        assertEquals(
            "First", state.toSettingsSlice().activeViewer?.name,
        )
        assertEquals(
            "First", state.toDownloadsSlice().activeViewer?.name,
        )
    }

    @Test
    fun sliceEqualsRejectsDifferentFields() {
        val base = UiState(
            profiles = listOf(Profile("p1", "One")),
            activeProfileId = "p1",
            settings = AppSettings(accent = "cyan"),
            catalogLoading = false,
        )
        val changed = base.copy(
            settings = AppSettings(accent = "pink"),
            catalogLoading = true,
            activeProfileId = "p2",
        )
        assertEquals(base.toBrowseSlice(), base.toBrowseSlice())
        assertFalse(base.toBrowseSlice() == changed.toBrowseSlice())
        assertFalse(base.toDetailSlice() == changed.toDetailSlice())
        assertFalse(
            base.toSettingsSlice() == changed.toSettingsSlice(),
        )
        assertFalse(base.toHomeSlice() == changed.toHomeSlice())
        assertFalse(base.toSearchSlice() == changed.toSearchSlice())
        assertFalse(
            base.toDownloadsSlice() == changed.toDownloadsSlice(),
        )
        val nothing: Any? = null
        assertFalse(base.toBrowseSlice() == nothing)
        assertFalse(base.toBrowseSlice().equals("not a slice"))
    }

    @Test
    fun multiViewAssignFromSlotZeroSwaps() {
        val full = MultiViewState(
            layout = MultiViewLayout.GRID_4,
            slotChannelIds = listOf("a", "b", "c", "d"),
            focusedIndex = 1,
            audioIndex = 1,
        )
        // Channel already in slot 0 moving to slot 2 must swap,
        // keeping "c" on screen instead of closing slot 2.
        val moved = multiViewAssignSlot(full, 2, "a")
        assertEquals(listOf("c", "b", "a", "d"), moved.slotChannelIds)
        assertEquals(2, moved.focusedIndex)
        assertEquals(4, moved.occupiedCount)
    }

    @Test
    fun browseCacheExactPinnedBoundaryAndDefaultEviction() {
        BrowseResultCache.clear()
        try {
            val catalog = Any()
            fun result(n: Int) = Discovery.BrowseResult(
                items = (1..n).map {
                    StreamItem(
                        id = "$it", name = "T$it",
                        type = ContentType.VOD, added = 1L,
                    )
                },
            )
            // Exactly at the pinned cap nothing is evicted.
            BrowseResultCache.put("x", catalog, result(80_000))
            BrowseResultCache.put("y", catalog, result(80_000))
            assertTrue(BrowseResultCache.get("x", catalog) != null)
            assertTrue(BrowseResultCache.get("y", catalog) != null)
            // One item over evicts the oldest non-default.
            BrowseResultCache.put("z", catalog, result(1))
            assertNull(BrowseResultCache.get("x", catalog))
            assertTrue(BrowseResultCache.get("y", catalog) != null)

            // All-default cache over the entry cap evicts the
            // oldest default, not the newest.
            BrowseResultCache.clear()
            val gen = Any()
            for (i in 0..11) {
                BrowseResultCache.put(
                    "d$i", gen, result(1),
                    categoryCounts = mapOf("1" to 1),
                )
            }
            BrowseResultCache.put(
                "d12", gen, result(1),
                categoryCounts = mapOf("1" to 1),
            )
            assertNull(BrowseResultCache.get("d0", gen))
            assertTrue(BrowseResultCache.get("d11", gen) != null)
            assertTrue(BrowseResultCache.get("d12", gen) != null)
        } finally {
            BrowseResultCache.clear()
        }
    }
}
