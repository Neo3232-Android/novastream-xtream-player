package com.neo.novastream

import com.neo.novastream.data.ContentType
import com.neo.novastream.data.StreamItem
import com.neo.novastream.ui.cleanLiveChannelName
import com.neo.novastream.ui.sameOrderedItemIds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Live-card name cleaning + browse list identity guard.
 * (The v1.2.215 EntranceOnceGuard time window was removed in
 * v1.2.216: it suppressed Animation v2 for cards remounted
 * while scrolling. Double-load is prevented structurally by
 * one items() call for fallback+paging with identical keys.)
 */
class EntranceOnceGuardTest {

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
