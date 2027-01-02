package com.neo.novastream

import com.neo.novastream.data.ArtRecords
import com.neo.novastream.data.ArtSlot
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.StreamItem
import com.neo.novastream.data.freezeArtDecision
import com.neo.novastream.ui.TraceHomePerf
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Mohammed v1.2.416 screenshots: Featured pics started
 * wrong/low, then switched to the proper art. Root
 * causes pinned here: provider art froze instantly
 * before the record snapshot loaded / existed, the
 * first-frame gate accepted any loaded art, the palette
 * sampled the provider picture, and the low w300 thumb
 * painted under the w1280 hero.
 */
class FeaturedProperArtTest {

    private fun movie(
        canonicalId: String = "imdb:tt4088268",
        icon: String = "https://provider.example/p.jpg",
        backdrop: String = "https://provider.example/low.jpg",
    ) = StreamItem(
        id = "1",
        name = "Insidious",
        icon = icon,
        backdrop = backdrop,
        type = ContentType.VOD,
        canonicalId = canonicalId,
    )

    private fun record(
        source: String = ArtRecords.SOURCE_CANONICAL,
        poster: String = "/proper-poster.jpg",
        backdrop: String = "/proper-backdrop.jpg",
    ) = ArtRecords.Record(
        identityKey = "cid|VOD|imdb:tt4088268",
        posterPath = poster,
        backdropPath = backdrop,
        source = source,
        confidence = 90,
        resolvedAt = 1L,
    )

    @Test
    fun featuredBeforeSnapshotLoadsNeverFreezesProviderArt() {
        // Cold start race: Home composes before preload
        // publishes the persisted record. Provider art
        // must not paint (it froze for the entry before).
        val cold = ArtRecords.decide(
            movie(), "p1", record = null, loaded = false,
            slot = ArtSlot.BACKDROP_FEATURED,
        )
        assertTrue(cold.pending)
        assertEquals("", cold.url)
        assertFalse(cold.properArt)
        // No resolve yet: the persisted record is about
        // to publish from the local snapshot.
        assertFalse(cold.requestResolve)
        assertEquals(
            "https://provider.example/low.jpg",
            cold.fallbackUrl,
        )
        assertTrue(cold.fallbackWideArt)
        // Preload lands: proper w1280 backdrop replaces
        // pending in the same entry, no provider frame.
        val landed = ArtRecords.decide(
            movie(), "p1", record(), loaded = true,
            slot = ArtSlot.BACKDROP_FEATURED,
        )
        assertEquals(
            "https://image.tmdb.org/t/p/w1280" +
                "/proper-backdrop.jpg",
            landed.url,
        )
        assertTrue(landed.properArt)
        assertEquals(landed, freezeArtDecision(cold, landed))
    }

    @Test
    fun featuredNoRecordLoadedResolvesUrgentlyPending() {
        // Snapshot loaded, title never resolved: pending +
        // urgent resolve (before, Featured never even
        // requested a resolve behind provider art).
        val pending = ArtRecords.decide(
            movie(), "p1", record = null, loaded = true,
            slot = ArtSlot.BACKDROP_FEATURED,
        )
        assertTrue(pending.pending)
        assertTrue(pending.requestResolve)
        assertTrue(pending.urgentResolve)
        assertFalse(pending.properArt)
        // Pending -> pending follows the loaded flip so
        // the resolve request actually fires.
        val cold = ArtRecords.decide(
            movie(), "p1", record = null, loaded = false,
            slot = ArtSlot.BACKDROP_FEATURED,
        )
        assertEquals(
            pending, freezeArtDecision(cold, pending),
        )
        // Definitive miss: provider art recorded is the
        // proper final art and paints at once.
        val miss = ArtRecords.decide(
            movie(), "p1",
            record(
                source = ArtRecords.SOURCE_PROVIDER_MISS,
                poster = "https://provider.example/p.jpg",
                backdrop = "https://provider.example/low.jpg",
            ),
            loaded = true,
            slot = ArtSlot.BACKDROP_FEATURED,
        )
        assertFalse(miss.pending)
        assertTrue(miss.properArt)
        assertEquals(
            "https://provider.example/low.jpg", miss.url,
        )
    }

    @Test
    fun featuredPosterOnlyRecordIsProperAtPosterLadder() {
        val d = ArtRecords.decide(
            movie(), "p1", record(backdrop = ""),
            loaded = true,
            slot = ArtSlot.BACKDROP_FEATURED,
        )
        assertEquals(
            "https://image.tmdb.org/t/p/w780" +
                "/proper-poster.jpg",
            d.url,
        )
        assertTrue(d.properArt)
        assertFalse(d.wideArt)
    }

    @Test
    fun featuredSuspectAndBlankArtStayPendingNoFallback() {
        // Type-mismatched identity: provider art is
        // identity-suspect, never even the fallback.
        val suspect = ArtRecords.decide(
            movie(canonicalId = "tmdb:tv:99").copy(
                type = ContentType.VOD,
            ),
            "p1", record = null, loaded = true,
            slot = ArtSlot.BACKDROP_FEATURED,
        )
        assertTrue(suspect.pending)
        assertEquals("", suspect.fallbackUrl)
        assertTrue(suspect.urgentResolve)
        // No provider art at all: pending, urgent.
        val blank = ArtRecords.decide(
            movie(icon = "", backdrop = ""), "p1",
            record = null, loaded = true,
            slot = ArtSlot.BACKDROP_FEATURED,
        )
        assertTrue(blank.pending)
        assertEquals("", blank.fallbackUrl)
        assertTrue(blank.wideArt)
        // Definitive blank record is proper-final
        // (monogram is the art; gate can complete).
        val definitive = ArtRecords.decide(
            movie(), "p1",
            record(poster = "", backdrop = ""),
            loaded = true,
            slot = ArtSlot.BACKDROP_FEATURED,
        )
        assertFalse(definitive.pending)
        assertEquals("", definitive.url)
        assertTrue(definitive.properArt)
    }

    @Test
    fun boundedFallbackPaintsProviderButNeverProper() {
        val pending = ArtRecords.decide(
            movie(), "p1", record = null, loaded = true,
            slot = ArtSlot.BACKDROP_FEATURED,
        )
        val fallback = pending.withFallback()
        assertFalse(fallback.pending)
        assertEquals(
            "https://provider.example/low.jpg",
            fallback.url,
        )
        // Gate + palette must never claim fallback art.
        assertFalse(fallback.properArt)
        assertFalse(fallback.requestResolve)
        // Cache key follows the fallback picture, not the
        // blank pending decision.
        assertTrue(
            fallback.cacheKey.contains("backdrop-featured"),
        )
        assertFalse(
            fallback.cacheKey == pending.cacheKey,
        )
    }

    @Test
    fun otherSlotsKeepInstantProviderArt() {
        // Saudi-league rule untouched outside Featured:
        // grid/detail provider art still paints instantly.
        val grid = ArtRecords.decide(
            movie(), "p1", record = null, loaded = false,
            slot = ArtSlot.POSTER_GRID,
        )
        assertEquals("https://provider.example/p.jpg", grid.url)
        assertFalse(grid.pending)
        assertFalse(grid.properArt)
        val detail = ArtRecords.decide(
            movie(), "p1", record = null, loaded = true,
            slot = ArtSlot.POSTER_DETAIL,
        )
        assertFalse(detail.pending)
        assertTrue(detail.requestResolve)
        assertTrue(detail.urgentResolve)
    }

    @Test
    fun palettesReadyNeedsProperSampleOrRestoredReal() {
        // Unsampled + charcoal assignment: not ready.
        assertFalse(
            TraceHomePerf.featuredPalettesReady(
                live = listOf(false, false),
                sampled = listOf(true, false),
                assignedReal = listOf(true, false),
            ),
        )
        // Genuine charcoal sampled from proper art: ready.
        assertTrue(
            TraceHomePerf.featuredPalettesReady(
                live = listOf(false),
                sampled = listOf(true),
                assignedReal = listOf(false),
            ),
        )
        // Restored real palette: ready before sampling.
        assertTrue(
            TraceHomePerf.featuredPalettesReady(
                live = listOf(false),
                sampled = listOf(false),
                assignedReal = listOf(true),
            ),
        )
        // Live never samples and never blocks.
        assertTrue(
            TraceHomePerf.featuredPalettesReady(
                live = listOf(true, false),
                sampled = listOf(false, true),
                assignedReal = listOf(false, true),
            ),
        )
        assertFalse(
            TraceHomePerf.featuredPalettesReady(
                emptyList(), emptyList(), emptyList(),
            ),
        )
    }

    @Test
    fun featuredProperArtWiring() {
        fun src(path: String) =
            listOf(File(path), File("../$path"))
                .first { it.exists() }.readText()
        val poster = src(
            "ui/src/main/java/com/neo/novastream/ui/" +
                "ComponentsPoster.kt",
        )
        // Gate + palette proper-only; bounded fallback;
        // no low thumb placeholder under the hero.
        assertTrue(poster.contains("decision.properArt"))
        assertTrue(
            poster.contains("FEATURED_PROPER_ART_WAIT_MS"),
        )
        assertTrue(poster.contains("withFallback()"))
        assertTrue(
            poster.contains(
                "decision.slot == ArtSlot.BACKDROP_FEATURED",
            ),
        )
        val chrome = src(
            "app/src/main/java/com/neo/novastream/ui/" +
                "ScreensChrome.kt",
        )
        // Old provider-sampled palettes discarded.
        assertTrue(chrome.contains("\"pal2|"))
        assertFalse(chrome.contains("\"pal|"))
        assertTrue(chrome.contains("onArtNoColour"))
        assertTrue(chrome.contains("featuredPalettesReady"))
    }
}
