package com.neo.novastream

import com.neo.novastream.data.ArtRecords
import com.neo.novastream.data.ArtSlot
import com.neo.novastream.data.freezeArtDecision
import com.neo.novastream.data.BackdropArt
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.StreamItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Canonical Art Record batch 1/6 (shadow): identity keys,
 * record decisions, queue priority and coverage. UI paints
 * nothing from records yet; these pin the store contract
 * batch 2 will paint from.
 */
class ArtRecordTest {

    private fun movie(
        id: String = "1",
        name: String = "Insidious",
        canonicalId: String = "",
        icon: String = "https://provider.example/p.jpg",
    ) = StreamItem(
        id = id,
        name = name,
        icon = icon,
        type = ContentType.VOD,
        canonicalId = canonicalId,
    )

    private fun series(
        id: String = "2",
        name: String = "Harry Potter",
        canonicalId: String = "",
    ) = StreamItem(
        id = id,
        name = name,
        icon = "https://provider.example/s.jpg",
        type = ContentType.SERIES,
        canonicalId = canonicalId,
    )

    @Test
    fun `canonical identity key includes type`() {
        assertEquals(
            "cid|VOD|imdb:tt1591095",
            ArtRecords.identityKey(
                movie(canonicalId = "imdb:tt1591095"), "p1",
            ),
        )
        // A tmdb:movie id on a series must never share the
        // movie record (franchise grouping leak).
        assertEquals(
            "cid|SERIES|tmdb:movie:671",
            ArtRecords.identityKey(
                series(canonicalId = "tmdb:movie:671"), "p1",
            ),
        )
    }

    @Test
    fun `provider fallback key is profile type and item id`() {
        assertEquals(
            "provider|p1|VOD|1",
            ArtRecords.identityKey(movie(), "p1"),
        )
        assertEquals(
            "provider|p2|VOD|1",
            ArtRecords.identityKey(movie(), "p2"),
        )
    }

    @Test
    fun `tmdb urls store path only and build official sizes`() {
        assertEquals(
            "/abc.jpg",
            ArtRecords.pathOf(
                "https://image.tmdb.org/t/p/w500/abc.jpg",
            ),
        )
        assertEquals(
            "https://image.tmdb.org/t/p/w342/abc.jpg",
            ArtRecords.urlFor("/abc.jpg", "w342"),
        )
        assertEquals(
            "https://image.tmdb.org/t/p/w780/abc.jpg",
            ArtRecords.urlFor("/abc.jpg", "w780"),
        )
        // Provider URLs pass through; junk normalizes to blank.
        assertEquals(
            "https://provider.example/p.jpg",
            ArtRecords.pathOf("https://provider.example/p.jpg"),
        )
        assertEquals(
            "https://provider.example/p.jpg",
            ArtRecords.urlFor(
                "https://provider.example/p.jpg", "w342",
            ),
        )
        assertEquals("", ArtRecords.pathOf("null"))
    }

    @Test
    fun `found art records source and confidence by identity`() {
        val art = BackdropArt.Art(
            backdrop = "https://image.tmdb.org/t/p/w1280/b.jpg",
            poster = "https://image.tmdb.org/t/p/w500/p.jpg",
        )
        val canonical = ArtRecords.recordFor(
            movie(canonicalId = "imdb:tt1591095"), "p1",
            BackdropArt.FetchResult.Found(art), 1_000L,
        )!!
        assertEquals(ArtRecords.SOURCE_CANONICAL, canonical.source)
        assertEquals(90, canonical.confidence)
        assertEquals("/p.jpg", canonical.posterPath)
        assertEquals("/b.jpg", canonical.backdropPath)
        assertEquals(1_000L, canonical.resolvedAt)
        assertEquals(ArtRecords.VERSION, canonical.version)

        val searched = ArtRecords.recordFor(
            movie(), "p1",
            BackdropArt.FetchResult.Found(art), 1_000L,
        )!!
        assertEquals(ArtRecords.SOURCE_SEARCH, searched.source)
        assertEquals(70, searched.confidence)
    }

    @Test
    fun `definitive miss records provider fallback with retry`() {
        val record = ArtRecords.recordFor(
            movie(), "p1", BackdropArt.FetchResult.Miss, 5_000L,
        )!!
        assertEquals(
            ArtRecords.SOURCE_PROVIDER_MISS, record.source,
        )
        assertEquals(
            "https://provider.example/p.jpg", record.posterPath,
        )
        assertFalse(
            ArtRecords.needsResolve(
                record, 5_000L + ArtRecords.MISS_RETRY_MS - 1,
            ),
        )
        assertTrue(
            ArtRecords.needsResolve(
                record, 5_000L + ArtRecords.MISS_RETRY_MS,
            ),
        )
    }

    @Test
    fun `type mismatched miss never records provider art`() {
        val record = ArtRecords.recordFor(
            series(canonicalId = "tmdb:movie:671"), "p1",
            BackdropArt.FetchResult.Miss, 5_000L,
        )!!
        assertEquals("", record.posterPath)
        assertEquals("", record.backdropPath)
    }

    @Test
    fun `transient failure is unrecorded`() {
        assertNull(
            ArtRecords.recordFor(
                movie(), "p1",
                BackdropArt.FetchResult.TransientFailure, 5_000L,
            ),
        )
    }

    @Test
    fun `found record is final until version bump`() {
        val record = ArtRecords.Record(
            identityKey = "cid|VOD|imdb:tt1591095",
            posterPath = "/p.jpg",
            source = ArtRecords.SOURCE_CANONICAL,
            confidence = 90,
            resolvedAt = 0L,
        )
        assertFalse(
            ArtRecords.needsResolve(record, Long.MAX_VALUE / 2),
        )
        assertTrue(
            ArtRecords.needsResolve(
                record.copy(version = ArtRecords.VERSION - 1),
                0L,
            ),
        )
        assertTrue(ArtRecords.needsResolve(null, 0L))
    }

    @Test
    fun `plan is priority first deduped capped live excluded`() {
        val featured = series(id = "9", name = "Featured")
        val home = movie(id = "8", name = "Home")
        val copyA = movie(
            id = "10", name = "Same",
            canonicalId = "imdb:tt0000001",
        )
        val copyB = movie(
            id = "11", name = "Same 4K",
            canonicalId = "imdb:tt0000001",
        )
        val live = StreamItem(
            id = "12", name = "Channel", type = ContentType.LIVE,
        )
        val plan = ArtRecords.plan(
            priority = listOf(featured, home),
            vod = listOf(copyA, copyB, home),
            series = listOf(featured, live),
            profileId = "p1",
            cap = 3,
        )
        assertEquals(
            listOf("9", "8", "10"),
            plan.items.map { it.id },
        )
        // Totals count past the cap: featured, home, same = 3.
        assertEquals(3, plan.totalDistinct)
        assertEquals(2, plan.priorityDistinct)
    }

    @Test
    fun `coverage counts catalog and priority honestly`() {
        val plan = ArtRecords.plan(
            priority = listOf(movie(id = "8", name = "Home")),
            vod = listOf(
                movie(id = "8", name = "Home"),
                movie(id = "7", name = "Other"),
            ),
            series = emptyList(),
            profileId = "p1",
        )
        val half = ArtRecords.coverage(
            setOf("provider|p1|VOD|8"), plan,
        )
        assertEquals(1, half.resolved)
        assertEquals(2, half.total)
        assertEquals(50, half.percent)
        assertEquals(100, half.priorityPercent)
        assertTrue(half.logLine().contains("1/2 (50%)"))
    }

    @Test
    fun `cache seed needs art and keeps identity`() {
        assertNull(
            ArtRecords.cacheRecord(
                movie(), "p1", BackdropArt.Art(), 1L,
            ),
        )
        val seeded = ArtRecords.cacheRecord(
            movie(canonicalId = "imdb:tt1591095"), "p1",
            BackdropArt.Art(
                poster = "https://image.tmdb.org/t/p/w500/p.jpg",
            ),
            1L,
        )!!
        assertEquals(ArtRecords.SOURCE_CACHE, seeded.source)
        assertEquals(
            "cid|VOD|imdb:tt1591095", seeded.identityKey,
        )
    }

    // ---- Batch 2/6: ArtImage single-URL decisions ----

    private fun harryRecord() = ArtRecords.Record(
        identityKey = "cid|SERIES|tmdb:movie:671",
        posterPath = "/hbo-poster.jpg",
        backdropPath = "/hbo-backdrop.jpg",
        source = ArtRecords.SOURCE_CANONICAL,
        confidence = 90,
        resolvedAt = 1L,
    )

    @Test
    fun `harry potter hbo art paints top10 grid and featured`() {
        // Provider grouped the HBO series under the movie id:
        // provider poster is a franchise movie poster.
        val harry = series(canonicalId = "tmdb:movie:671")
        val grid = ArtRecords.decide(
            harry, "p1", harryRecord(), loaded = true,
            slot = ArtSlot.POSTER_GRID,
        )
        assertEquals(
            "https://image.tmdb.org/t/p/w342/hbo-poster.jpg",
            grid.url,
        )
        val featured = ArtRecords.decide(
            harry, "p1", harryRecord(), loaded = true,
            slot = ArtSlot.BACKDROP_FEATURED,
        )
        assertEquals(
            "https://image.tmdb.org/t/p/w1280/hbo-backdrop.jpg",
            featured.url,
        )
        // Cache keys: identity|slot|version, placeholder is
        // the same identity's smaller slot.
        assertEquals(
            "cid|SERIES|tmdb:movie:671|poster-grid|v1",
            grid.cacheKey,
        )
        assertEquals(
            "cid|SERIES|tmdb:movie:671|poster-thumb|v1",
            grid.placeholderCacheKey,
        )
        assertEquals(
            "cid|SERIES|tmdb:movie:671|backdrop-featured|v1",
            featured.cacheKey,
        )
        assertEquals(
            "cid|SERIES|tmdb:movie:671|poster-grid|v1",
            featured.placeholderCacheKey,
        )
    }

    @Test
    fun `identity without record paints monogram never provider`() {
        val harry = series(canonicalId = "tmdb:movie:671")
        val pending = ArtRecords.decide(
            harry, "p1", record = null, loaded = true,
            slot = ArtSlot.POSTER_GRID,
        )
        assertEquals("", pending.url)
        assertTrue(pending.pending)
        assertTrue(pending.requestResolve)
        // Store not loaded yet: pending for everyone, so
        // provider art cannot paint then swap to the record.
        val cold = ArtRecords.decide(
            movie(), "p1", record = null, loaded = false,
            slot = ArtSlot.POSTER_GRID,
        )
        assertEquals("", cold.url)
        assertTrue(cold.pending)
        assertFalse(cold.requestResolve)
    }

    @Test
    fun `definitive blank record is monogram not provider`() {
        val harry = series(canonicalId = "tmdb:movie:671")
        val blank = harryRecord().copy(
            posterPath = "", backdropPath = "",
            source = ArtRecords.SOURCE_PROVIDER_MISS,
        )
        val d = ArtRecords.decide(
            harry, "p1", blank, loaded = true,
            slot = ArtSlot.BACKDROP_FEATURED,
        )
        assertEquals("", d.url)
        assertFalse(d.pending)
    }

    @Test
    fun `no identity no record freezes provider art`() {
        val d = ArtRecords.decide(
            movie(), "p1", record = null, loaded = true,
            slot = ArtSlot.POSTER_GRID,
        )
        assertEquals("https://provider.example/p.jpg", d.url)
        assertFalse(d.pending)
        assertEquals("provider|p1|VOD|1|poster-grid|v0", d.cacheKey)
    }

    @Test
    fun `slot falls back to other kind at its official size`() {
        val backdropOnly = harryRecord().copy(posterPath = "")
        val grid = ArtRecords.decide(
            series(canonicalId = "tmdb:movie:671"), "p1",
            backdropOnly, loaded = true,
            slot = ArtSlot.POSTER_GRID,
        )
        // Backdrop ladder has no w342; w300 is official.
        assertEquals(
            "https://image.tmdb.org/t/p/w300/hbo-backdrop.jpg",
            grid.url,
        )
        val posterOnly = harryRecord().copy(backdropPath = "")
        val featured = ArtRecords.decide(
            series(canonicalId = "tmdb:movie:671"), "p1",
            posterOnly, loaded = true,
            slot = ArtSlot.BACKDROP_FEATURED,
        )
        // Poster ladder tops at w780, never w1280.
        assertEquals(
            "https://image.tmdb.org/t/p/w780/hbo-poster.jpg",
            featured.url,
        )
    }

    @Test
    fun `freeze allows placeholder to art never a swap`() {
        val harry = series(canonicalId = "tmdb:movie:671")
        val pending = ArtRecords.decide(
            harry, "p1", record = null, loaded = true,
            slot = ArtSlot.POSTER_GRID,
        )
        val landed = ArtRecords.decide(
            harry, "p1", harryRecord(), loaded = true,
            slot = ArtSlot.POSTER_GRID,
        )
        assertEquals(landed, freezeArtDecision(pending, landed))
        // Newer record mid-view: showing URL stays frozen.
        val newer = landed.copy(
            url = "https://image.tmdb.org/t/p/w342/other.jpg",
            version = 2,
        )
        assertEquals(landed, freezeArtDecision(landed, newer))
        // Provider frozen, record lands: next entry only.
        val provider = ArtRecords.decide(
            movie(), "p1", record = null, loaded = true,
            slot = ArtSlot.POSTER_GRID,
        )
        val recordLater = provider.copy(
            url = "https://image.tmdb.org/t/p/w342/x.jpg",
            version = 1,
        )
        assertEquals(
            provider, freezeArtDecision(provider, recordLater),
        )
    }

    // ---- Batch 3/6: Browse/Search/MyList/Continue/Downloads ----

    @Test
    fun `backdrop thumb slot official sizes both kinds`() {
        val thumb = ArtRecords.decide(
            series(canonicalId = "tmdb:movie:671"), "p1",
            harryRecord(), loaded = true,
            slot = ArtSlot.BACKDROP_THUMB,
        )
        assertEquals(
            "https://image.tmdb.org/t/p/w300/hbo-backdrop.jpg",
            thumb.url,
        )
        assertEquals(
            "cid|SERIES|tmdb:movie:671|backdrop-thumb|v1",
            thumb.cacheKey,
        )
        val posterOnly = harryRecord().copy(backdropPath = "")
        val fallback = ArtRecords.decide(
            series(canonicalId = "tmdb:movie:671"), "p1",
            posterOnly, loaded = true,
            slot = ArtSlot.BACKDROP_THUMB,
        )
        // Poster ladder w185, never backdrop-only w300.
        assertEquals(
            "https://image.tmdb.org/t/p/w185/hbo-poster.jpg",
            fallback.url,
        )
    }

    @Test
    fun `no record wide slot keeps poster on poster ladder`() {
        val posterOnly = movie(
            icon = "https://image.tmdb.org/t/p/w500/p.jpg",
        )
        val thumb = ArtRecords.decide(
            posterOnly, "p1", record = null, loaded = true,
            slot = ArtSlot.BACKDROP_THUMB,
        )
        assertEquals(
            "https://image.tmdb.org/t/p/w185/p.jpg", thumb.url,
        )
        val withBackdrop = posterOnly.copy(
            backdrop = "https://image.tmdb.org/t/p/w1280/b.jpg",
        )
        val wide = ArtRecords.decide(
            withBackdrop, "p1", record = null, loaded = true,
            slot = ArtSlot.BACKDROP_THUMB,
        )
        assertEquals(
            "https://image.tmdb.org/t/p/w300/b.jpg", wide.url,
        )
        // Grid slot, backdrop-only provider art: w300 official.
        val grid = ArtRecords.decide(
            movie(icon = "").copy(
                backdrop = "https://image.tmdb.org/t/p/w1280/b.jpg",
            ),
            "p1", record = null, loaded = true,
            slot = ArtSlot.POSTER_GRID,
        )
        assertEquals(
            "https://image.tmdb.org/t/p/w300/b.jpg", grid.url,
        )
    }

    @Test
    fun `batch3 surfaces switched detail episode live unchanged`() {
        fun src(path: String) = java.io.File(path).readText()
        fun ui(f: String) = src(
            "src/main/java/com/neo/novastream/ui/$f",
        )
        val home = ui("HomeScreen.kt")
        assertEquals(
            11, Regex("useArtRecord = true").findAll(home).count(),
        )
        // Continue Watching already paints the record (batch 2).
        assertTrue(home.contains("slot = ArtSlot.POSTER_GRID"))
        val chrome = ui("ScreensChrome.kt")
        assertTrue(
            chrome.contains("slot = ArtSlot.BACKDROP_FEATURED"),
        )
        assertFalse(chrome.contains("stableWideAspect = true"))
        // Browse grid + list row.
        val browse = ui("BrowseScreen.kt")
        assertEquals(
            2, Regex("useArtRecord = true").findAll(browse).count(),
        )
        // Search result card: ArtImage only, no candidate path.
        val search = ui("SearchScreen.kt")
        assertTrue(search.contains("ArtImage("))
        assertFalse(search.contains("PosterImage("))
        // My List grid (Actor/Kids in same file stay old art).
        val feature = ui("FeatureScreens.kt")
        assertEquals(
            1, Regex("useArtRecord = true").findAll(feature).count(),
        )
        // Downloads grid + movie row; downloaded-episode still
        // keeps PosterImage identityFirst=false until batch 4.
        val downloads = ui("DownloadsScreen.kt")
        assertEquals(
            1,
            Regex("useArtRecord = true").findAll(downloads).count(),
        )
        assertTrue(downloads.contains("slot = ArtSlot.POSTER_THUMB"))
        assertTrue(downloads.contains("identityFirst = false"))
        // Detail keeps old art until batch 4.
        val detail = ui("ItemDetailScreen.kt")
        assertFalse(detail.contains("ArtImage("))
        assertFalse(detail.contains("useArtRecord"))
        val cards = src(
            "../ui/src/main/java/com/neo/novastream/ui/" +
                "ComponentsCards.kt",
        )
        assertTrue(cards.contains("slot = ArtSlot.BACKDROP_THUMB"))
        val poster = src(
            "../ui/src/main/java/com/neo/novastream/ui/" +
                "ComponentsPoster.kt",
        )
        assertTrue(poster.contains("crossfade(120)"))
        assertTrue(poster.contains("diskCacheKey(decision.cacheKey)"))
        assertTrue(
            poster.contains("decision.placeholderCacheKey"),
        )
        assertTrue(poster.contains("markArtSuspect"))
        // PosterImage candidate logic stays: live logo, detail,
        // episode and player paths still use it (batch 4).
        assertTrue(poster.contains("fun PosterImage("))
        assertTrue(poster.contains("identityArtCandidates("))
    }

}
