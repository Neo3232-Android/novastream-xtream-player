package com.neo.novastream

import com.neo.novastream.data.ContentType
import com.neo.novastream.data.StreamItem
import com.neo.novastream.ui.EntranceOnceGuard
import com.neo.novastream.ui.cleanLiveChannelName
import com.neo.novastream.ui.sameOrderedItemIds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.2.215: back from a title detail keeps the Animation v2
 * entrance, but it must play once cleanly. The grid swaps
 * in-memory -> Room paging moments after return; a card
 * remounted by that swap must not replay the bounce
 * ("loading twice"). A fresh visit (new guard: tab switch or
 * back from detail) and a card entering later while scrolling
 * still bounce normally.
 */
class EntranceOnceGuardTest {

    @Test fun firstMountAnimatesRemountInsideWindowDoesNot() {
        val guard = EntranceOnceGuard(windowMs = 1_200L)
        assertTrue(guard.shouldAnimate("SERIES_1", nowMs = 10_000L))
        // Paging-swap remount a few hundred ms later: settled.
        assertFalse(guard.shouldAnimate("SERIES_1", nowMs = 10_300L))
        assertFalse(guard.shouldAnimate("SERIES_1", nowMs = 11_199L))
    }

    @Test fun laterScrollReEntryAnimatesAgain() {
        val guard = EntranceOnceGuard(windowMs = 1_200L)
        assertTrue(guard.shouldAnimate("SERIES_1", nowMs = 10_000L))
        assertTrue(guard.shouldAnimate("SERIES_1", nowMs = 12_000L))
    }

    @Test fun freshVisitAnimatesAndOtherCardsUnaffected() {
        val firstVisit = EntranceOnceGuard()
        assertTrue(firstVisit.shouldAnimate("SERIES_1", nowMs = 10_000L))
        assertTrue(firstVisit.shouldAnimate("SERIES_2", nowMs = 10_050L))
        // New screen instance (tab return / back from detail).
        val nextVisit = EntranceOnceGuard()
        assertTrue(nextVisit.shouldAnimate("SERIES_1", nowMs = 10_100L))
    }

    @Test fun liveChannelNameStripsDecorationOnly() {
        assertEquals("NFL Network FHD", cleanLiveChannelName("---\u2022\u2605| NFL Network FHD"))
        assertEquals("&TV FHD", cleanLiveChannelName("&TV FHD"))
        assertEquals("beIN Sports 1", cleanLiveChannelName("  beIN Sports 1  "))
        assertEquals("---", cleanLiveChannelName("---"))
    }

    @Test fun sameOrderedItemIdsGuardsListIdentity() {
        fun item(id: String, type: ContentType = ContentType.SERIES) =
            StreamItem(id = id, name = "Title $id", type = type)
        val a = listOf(item("1"), item("2"))
        assertTrue(sameOrderedItemIds(a, a))
        assertTrue(sameOrderedItemIds(a, listOf(item("1"), item("2"))))
        assertFalse(sameOrderedItemIds(a, listOf(item("2"), item("1"))))
        assertFalse(sameOrderedItemIds(a, listOf(item("1"))))
        assertFalse(
            sameOrderedItemIds(
                a,
                listOf(item("1", ContentType.VOD), item("2")),
            ),
        )
    }
}
