package com.neo.novastream

import com.neo.novastream.data.ArtRecords
import com.neo.novastream.data.ArtSlot
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.StreamItem
import com.neo.novastream.ui.canonicalTypeMismatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Detail hero art, batch 4/6 Canonical Art Record: the
 * banner-vs-small-poster shape and the one hero URL are
 * decided in :data from the record (UiArtDecision.wideArt),
 * replacing the WideArtImage candidate/aspect state machine.
 * Wide-only art (v1.2.172 preview) still gets the full-width
 * banner; portrait titles keep the small centred poster.
 */
class DetailHeroArtTest {

    private fun item(
        id: String = "1",
        name: String = "True Love in Disguise",
        icon: String = "",
        backdrop: String = "",
        canonicalId: String = "",
        type: ContentType = ContentType.VOD,
    ) = StreamItem(
        id = id, name = name, icon = icon, backdrop = backdrop,
        type = type, canonicalId = canonicalId,
    )

    private fun record(
        poster: String = "",
        backdrop: String = "",
        source: String = ArtRecords.SOURCE_CANONICAL,
    ) = ArtRecords.Record(
        identityKey = "cid|VOD|imdb:tt0000001",
        posterPath = poster,
        backdropPath = backdrop,
        source = source,
        confidence = 90,
        resolvedAt = 1L,
    )

    private fun decide(
        item: StreamItem,
        record: ArtRecords.Record?,
        loaded: Boolean = true,
        trusted: Boolean = true,
    ) = ArtRecords.decide(
        item, "p1", record, loaded,
        ArtSlot.POSTER_DETAIL, providerTrusted = trusted,
    )

    @Test
    fun backdropOnlyRecordIsWideBanner() {
        val d = decide(
            item(canonicalId = "imdb:tt0000001"),
            record(backdrop = "/back.jpg"),
        )
        assertTrue(d.wideArt)
        assertEquals(16f / 9f, d.aspect, 0.001f)
        assertEquals(
            "https://image.tmdb.org/t/p/w780/back.jpg", d.url,
        )
    }

    @Test
    fun posterRecordStaysSmallPortraitSharperThanGrid() {
        val d = decide(
            item(canonicalId = "imdb:tt0000001"),
            record(poster = "/p.jpg", backdrop = "/back.jpg"),
        )
        assertFalse(d.wideArt)
        assertEquals(2f / 3f, d.aspect, 0.001f)
        // Detail poster w500; placeholder is the grid slot of
        // the same identity: same picture, sharper.
        assertEquals(
            "https://image.tmdb.org/t/p/w500/p.jpg", d.url,
        )
        assertTrue(d.cacheKey.startsWith("cid|VOD|imdb:tt0000001|poster-detail|"))
        assertTrue(d.placeholderCacheKey.startsWith("cid|VOD|imdb:tt0000001|poster-grid|"))
    }

    @Test
    fun providerPosterStaysPortraitBackdropOnlyIsBanner() {
        val poster = decide(
            item(icon = "https://img.example.com/poster.jpg"), record = null,
        )
        assertFalse(poster.wideArt)
        assertEquals("https://img.example.com/poster.jpg", poster.url)
        val wide = decide(
            item(backdrop = "https://img.example.com/back.jpg"),
            record = null,
        )
        assertTrue(wide.wideArt)
        assertEquals("https://img.example.com/back.jpg", wide.url)
    }

    @Test
    fun pendingReservesBannerOnlyWithoutProviderPoster() {
        // Identity known, no provider poster: reserve wide so
        // a backdrop landing does not jump the header.
        val noPoster = decide(
            item(canonicalId = "imdb:tt0000001"), record = null,
        )
        assertTrue(noPoster.pending)
        assertTrue(noPoster.wideArt)
        assertEquals("", noPoster.url)
        // Provider poster exists, identity known, no record:
        // provider art paints INSTANTLY (portrait), record
        // resolves urgently behind it for the next entry —
        // never placeholder seconds (Mohammed 2026-12-26).
        val withPoster = decide(
            item(
                icon = "https://img.example.com/provider.jpg",
                canonicalId = "imdb:tt0000001",
            ),
            record = null,
        )
        assertFalse(withPoster.pending)
        assertFalse(withPoster.wideArt)
        assertEquals("https://img.example.com/provider.jpg", withPoster.url)
        assertTrue(withPoster.requestResolve)
        assertTrue(withPoster.urgentResolve)
        assertTrue(noPoster.urgentResolve)
    }

    @Test
    fun blankRecordIsSmallMonogramNeverProvider() {
        val d = decide(
            item(
                icon = "https://img.example.com/provider.jpg",
                canonicalId = "imdb:tt0000001",
            ),
            record(source = ArtRecords.SOURCE_PROVIDER_MISS),
        )
        assertEquals("", d.url)
        assertFalse(d.pending)
        assertFalse(d.wideArt)
    }

    @Test
    fun quarantineNeverPaintsProviderOrProviderMissRecord() {
        // Franchise films grouped as episodes: provider art
        // excluded; canonical record art still paints.
        val suspect = item(
            icon = "https://img.example.com/deathly-hallows.jpg",
            type = ContentType.SERIES,
        )
        val pending = decide(suspect, record = null, trusted = false)
        assertTrue(pending.pending)
        assertTrue(pending.requestResolve)
        assertEquals("", pending.url)
        val miss = decide(
            suspect,
            record(
                poster = "https://img.example.com/deathly-hallows.jpg",
                source = ArtRecords.SOURCE_PROVIDER_MISS,
            ),
            trusted = false,
        )
        assertEquals("", miss.url)
        val canonical = decide(
            suspect, record(poster = "/hbo.jpg"), trusted = false,
        )
        assertEquals(
            "https://image.tmdb.org/t/p/w500/hbo.jpg",
            canonical.url,
        )
    }

    @Test
    fun qualityCopiesDecideIdenticalHeroArt() {
        val rec = record(poster = "/p.jpg", backdrop = "/b.jpg")
        val copyA = decide(
            item(id = "10", canonicalId = "imdb:tt0000001"), rec,
        )
        val copyB = decide(
            item(
                id = "11", name = "True Love in Disguise 4K",
                icon = "https://img.example.com/other-provider.jpg",
                canonicalId = "imdb:tt0000001",
            ),
            rec,
        )
        assertEquals(copyA.url, copyB.url)
        assertEquals(copyA.cacheKey, copyB.cacheKey)
        assertEquals(
            copyA.placeholderCacheKey, copyB.placeholderCacheKey,
        )
        assertEquals(copyA.wideArt, copyB.wideArt)
    }

    @Test
    fun canonicalTypeMismatchDetection() {
        assertTrue(
            canonicalTypeMismatch(
                "tmdb:movie:671", ContentType.SERIES,
            )
        )
        assertTrue(
            canonicalTypeMismatch(
                "tmdb:tv:224377", ContentType.VOD,
            )
        )
        assertFalse(
            canonicalTypeMismatch(
                "tmdb:tv:224377", ContentType.SERIES,
            )
        )
    }
}
