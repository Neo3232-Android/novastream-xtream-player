package com.neo.novastream

import com.neo.novastream.data.ArtPrefetch
import com.neo.novastream.data.ArtSlot
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.PosterLoads
import com.neo.novastream.data.StreamItem
import com.neo.novastream.data.UiArtDecision
import com.neo.novastream.ui.artDecodeSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Canonical Art Record batch 6/6: exact-request prefetch
 * tiers. Prefetch enqueues the same Coil request ArtImage
 * builds (one shared builder); these pin tier selection,
 * slot decode sizes and the cache-key contract so a warmed
 * bitmap is the entry the card later asks for.
 */
class ArtPrefetchTest {

    private fun item(
        id: String,
        type: ContentType = ContentType.VOD,
    ) = StreamItem(
        id = id, name = "Title $id", type = type,
        icon = "https://provider.example/$id.jpg",
    )

    @Test
    fun homeTierVisibleRowsThenNextDedupedCapped() {
        val rows = listOf(
            (1..12).map { item("$it") },
            // Overlap with row 1 + fresh titles: dedupe wins.
            listOf(item("1"), item("2")) +
                (13..20).map { item("$it") },
            (21..30).map { item("$it") },
        )
        val tier = ArtPrefetch.homeTier(rows)
        // Per-row screenful 6, hard cap 12 (v1.2.383
        // startup diagnostics): row1 1-6, row2 13-16,
        // row3 starts 21-22 then the cap stops the tier.
        assertEquals(
            (1..6).map { "$it" } +
                (13..16).map { "$it" } +
                listOf("21", "22"),
            tier.map { it.id },
        )
        assertTrue(tier.size <= ArtPrefetch.HOME_CAP)
        // Cap is hard even with many rows.
        val many = ArtPrefetch.homeTier(
            (0 until 20).map { r ->
                (0 until 8).map { item("${r * 8 + it}") }
            },
        )
        assertEquals(ArtPrefetch.HOME_CAP, many.size)
    }

    @Test
    fun browseAheadIs24PastViewportBounded() {
        val sorted = (0 until 300).map { item("$it") }
        val ahead = ArtPrefetch.browseAhead(sorted, fromIndex = 12)
        assertEquals(24, ahead.size)
        assertEquals("12", ahead.first().id)
        assertEquals("35", ahead.last().id)
        assertEquals(ArtPrefetch.BROWSE_AHEAD, ahead.size)
        // Tail + out-of-range are bounded, never crash.
        assertEquals(
            listOf("298", "299"),
            ArtPrefetch.browseAhead(sorted, 298).map { it.id },
        )
        assertTrue(ArtPrefetch.browseAhead(sorted, 300).isEmpty())
        assertTrue(ArtPrefetch.browseAhead(sorted, -5).isNotEmpty())
        // LIVE never enters an art tier.
        val mixed = listOf(
            item("a", ContentType.LIVE), item("b"),
        )
        assertEquals(
            listOf("b"),
            ArtPrefetch.browseAhead(mixed, 0).map { it.id },
        )
    }

    @Test
    fun featuredTierCurrentPlusNextWrapping() {
        val items = listOf(item("1"), item("2"), item("3"))
        assertEquals(
            listOf("1", "2"),
            ArtPrefetch.featuredTier(items, 0).map { it.id },
        )
        assertEquals(
            listOf("3", "1"),
            ArtPrefetch.featuredTier(items, 2).map { it.id },
        )
        // Single page dedupes to itself; empty stays empty.
        assertEquals(
            listOf("1"),
            ArtPrefetch.featuredTier(listOf(item("1")), 0)
                .map { it.id },
        )
        assertTrue(ArtPrefetch.featuredTier(emptyList(), 0).isEmpty())
    }

    @Test
    fun exactDecodeSizePerSlotMatchesUi() {
        // GT 6-class density ~2.75: grid capped at the proven
        // 300x450, hero wide 1100x618, detail portrait capped
        // 512x768, thumbs 264x154 — the sizes ArtImage
        // requests, so prefetch warms the same bitmap.
        val d = 2.75f
        assertEquals(
            300 to 450,
            artDecodeSize(ArtSlot.POSTER_GRID, false, d, false),
        )
        assertEquals(
            180 to 270,
            artDecodeSize(ArtSlot.POSTER_GRID, false, d, true),
        )
        assertEquals(
            1100 to 618,
            artDecodeSize(
                ArtSlot.BACKDROP_FEATURED, true, d, false,
            ),
        )
        assertEquals(
            512 to 768,
            artDecodeSize(ArtSlot.POSTER_DETAIL, false, d, false),
        )
        assertEquals(
            1100 to 618,
            artDecodeSize(ArtSlot.POSTER_DETAIL, true, d, false),
        )
        assertEquals(
            264 to 154,
            artDecodeSize(ArtSlot.BACKDROP_THUMB, true, d, false),
        )
        assertEquals(
            264 to 154,
            artDecodeSize(ArtSlot.EPISODE_STILL, true, d, false),
        )
    }

    @Test
    fun cacheKeyIsIdentitySlotVersionNotUrl() {
        val decision = UiArtDecision(
            identityKey = "cid|VOD|tmdb:movie:1",
            slot = ArtSlot.POSTER_GRID,
            url = "https://image.tmdb.org/t/p/w342/a.jpg",
            version = 1,
        )
        assertTrue(decision.cacheKey.startsWith("cid|VOD|tmdb:movie:1|poster-grid|"))
        // Placeholder is the same identity's smaller slot.
        assertTrue(decision.placeholderCacheKey.startsWith("cid|VOD|tmdb:movie:1|poster-thumb|"))
        val hero = decision.copy(slot = ArtSlot.POSTER_DETAIL)
        assertTrue(hero.cacheKey.startsWith("cid|VOD|tmdb:movie:1|poster-detail|"))
        assertEquals(decision.cacheKey, hero.placeholderCacheKey)
    }

    @Test
    fun postersFirstGateYieldsWhileVisibleLoadsRun() {
        val now = 100_000L
        // Visible poster in flight: prefetch/metadata yield.
        assertTrue(
            PosterLoads.shouldYield(
                now, pendingCount = 1, lastActivity = 0L,
            ),
        )
        // Quiet window after the last visible finish.
        assertTrue(
            PosterLoads.shouldYield(
                now, pendingCount = 0,
                lastActivity = now - PosterLoads.QUIET_MS + 1,
            ),
        )
        assertFalse(
            PosterLoads.shouldYield(
                now, pendingCount = 0,
                lastActivity = now - PosterLoads.QUIET_MS,
            ),
        )
    }

    @Test
    fun tierBudgetStopsWarmthOwningStartupWindow() {
        assertTrue(ArtPrefetch.tierShouldContinue(0L, 12))
        assertTrue(
            ArtPrefetch.tierShouldContinue(
                ArtPrefetch.TIER_BUDGET_MS - 1, 1,
            ),
        )
        assertFalse(
            ArtPrefetch.tierShouldContinue(
                ArtPrefetch.TIER_BUDGET_MS, 12,
            ),
        )
        assertFalse(ArtPrefetch.tierShouldContinue(0L, 0))
    }
}
