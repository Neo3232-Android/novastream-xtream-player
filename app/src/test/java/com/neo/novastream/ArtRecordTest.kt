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
    fun `found record is final within TTL until version bump`() {
        // Audit1 #30: no longer final forever — canonical
        // records re-resolve after FOUND_TTL_MS (old art
        // keeps painting meanwhile).
        val record = ArtRecords.Record(
            identityKey = "cid|VOD|imdb:tt1591095",
            posterPath = "/p.jpg",
            source = ArtRecords.SOURCE_CANONICAL,
            confidence = 90,
            resolvedAt = 0L,
        )
        assertFalse(
            ArtRecords.needsResolve(
                record, ArtRecords.FOUND_TTL_MS - 1,
            ),
        )
        assertTrue(
            ArtRecords.needsResolve(
                record, ArtRecords.FOUND_TTL_MS,
            ),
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
        assertTrue(grid.cacheKey.startsWith("cid|SERIES|tmdb:movie:671|poster-grid|"))
        assertTrue(grid.placeholderCacheKey.startsWith("cid|SERIES|tmdb:movie:671|poster-thumb|"))
        assertTrue(featured.cacheKey.startsWith("cid|SERIES|tmdb:movie:671|backdrop-featured|"))
        assertTrue(featured.placeholderCacheKey.startsWith("cid|SERIES|tmdb:movie:671|backdrop-thumb|"))
    }

    @Test
    fun `suspect identity without record paints monogram`() {
        // tmdb:movie id on a SERIES entry: provider art is
        // franchise-suspect, withheld until the record lands.
        val harry = series(canonicalId = "tmdb:movie:671")
        val pending = ArtRecords.decide(
            harry, "p1", record = null, loaded = true,
            slot = ArtSlot.POSTER_GRID,
        )
        assertEquals("", pending.url)
        assertTrue(pending.pending)
        assertTrue(pending.requestResolve)
    }

    @Test
    fun `known identity provider art paints instantly`() {
        // Mohammed's Saudi-league screenshot: known identity,
        // no record yet, provider poster exists — it must
        // paint now, not sit on the placeholder for seconds
        // while the record resolves behind it. Frozen
        // non-pending: the landing record applies next entry,
        // never a mid-view swap.
        val d = ArtRecords.decide(
            movie(canonicalId = "imdb:tt4088268"), "p1",
            record = null, loaded = true,
            slot = ArtSlot.POSTER_DETAIL,
        )
        assertEquals("https://provider.example/p.jpg", d.url)
        assertFalse(d.pending)
        assertTrue(d.requestResolve)
        assertTrue(d.urgentResolve)
        // Store not loaded yet: provider art still paints.
        val cold = ArtRecords.decide(
            movie(), "p1", record = null, loaded = false,
            slot = ArtSlot.POSTER_GRID,
        )
        assertEquals("https://provider.example/p.jpg", cold.url)
        assertFalse(cold.pending)
        assertFalse(cold.requestResolve)
        // Junk provider icon must not block a valid backdrop.
        val junk = ArtRecords.decide(
            movie(icon = "null").copy(
                backdrop = "https://img.example.com/back.jpg",
            ),
            "p1", record = null, loaded = true,
            slot = ArtSlot.POSTER_DETAIL,
        )
        assertEquals("https://img.example.com/back.jpg", junk.url)
        assertTrue(junk.wideArt)
        // No provider art at all: pending + urgent detail
        // resolve (no settle-gate placeholder seconds).
        val blank = ArtRecords.decide(
            movie(icon = ""), "p1", record = null,
            loaded = true, slot = ArtSlot.POSTER_DETAIL,
        )
        assertEquals("", blank.url)
        assertTrue(blank.pending)
        assertTrue(blank.requestResolve)
        assertTrue(blank.urgentResolve)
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
        assertTrue(d.cacheKey.startsWith("provider|p1|VOD|1|poster-grid|"))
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

    @Test
    fun `freeze survives canonical id stamped mid-entry`() {
        // Detail entry with no catalog canonical id: provider
        // poster paints. Vod info then stamps the id, so the
        // live decision becomes the canonical identity's
        // pending monogram, then its landed record. The
        // showing poster must never drop to the placeholder
        // (Mohammed's A Conspiracy of Faith flash).
        val showing = ArtRecords.decide(
            movie(), "p1", record = null, loaded = true,
            slot = ArtSlot.POSTER_DETAIL,
        )
        assertFalse(showing.pending)
        val upgradedPending = ArtRecords.decide(
            movie(canonicalId = "imdb:tt4088268"), "p1",
            record = null, loaded = true,
            slot = ArtSlot.POSTER_DETAIL,
        )
        // Provider art paints instantly under the canonical
        // identity too; it is not a pending monogram.
        assertFalse(upgradedPending.pending)
        assertEquals(
            "https://provider.example/p.jpg",
            upgradedPending.url,
        )
        assertEquals(
            showing,
            freezeArtDecision(showing, upgradedPending),
        )
        val upgradedLanded = upgradedPending.copy(
            url = "https://image.tmdb.org/t/p/w500/x.jpg",
            pending = false,
            version = 1,
            fromRecord = true,
        )
        assertEquals(
            showing,
            freezeArtDecision(showing, upgradedLanded),
        )
        // Entry that started pending (no provider art) under
        // the provider key follows the upgrade and accepts
        // the landed canonical art instead of sticking on
        // the monogram.
        val pendingProvider = ArtRecords.decide(
            movie(icon = ""), "p1", record = null,
            loaded = false, slot = ArtSlot.POSTER_DETAIL,
        )
        assertTrue(pendingProvider.pending)
        val upgradedBlank = ArtRecords.decide(
            movie(
                icon = "",
                canonicalId = "imdb:tt4088268",
            ),
            "p1", record = null, loaded = true,
            slot = ArtSlot.POSTER_DETAIL,
        )
        assertTrue(upgradedBlank.pending)
        assertEquals(
            upgradedBlank,
            freezeArtDecision(pendingProvider, upgradedBlank),
        )
        assertEquals(
            upgradedLanded,
            freezeArtDecision(upgradedBlank, upgradedLanded),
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
        assertTrue(thumb.cacheKey.startsWith("cid|SERIES|tmdb:movie:671|backdrop-thumb|"))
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
    fun `batch3 and 4 surfaces switched live unchanged`() {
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
        // My List grid + New from Following row (Actor/Kids stay old art).
        val feature = ui("FeatureScreens.kt")
        assertEquals(
            2, Regex("useArtRecord = true").findAll(feature).count(),
        )
        // Downloads grid + movie row + downloaded-episode
        // still (batch 4 one-URL EpisodeStillImage).
        val downloads = ui("DownloadsScreen.kt")
        assertEquals(
            1,
            Regex("useArtRecord = true").findAll(downloads).count(),
        )
        assertTrue(downloads.contains("slot = ArtSlot.POSTER_THUMB"))
        assertTrue(downloads.contains("EpisodeStillImage("))
        assertFalse(downloads.contains("identityFirst"))
        // Detail Franchise + More Like This paint the record
        // (batch 4); hero itself is in DetailHelpers.
        val detail = ui("ItemDetailScreen.kt")
        assertEquals(
            2,
            Regex("useArtRecord = true").findAll(detail).count(),
        )
        val episodes = ui("DetailEpisodesProfiles.kt")
        assertTrue(episodes.contains("EpisodeStillImage("))
        assertFalse(episodes.contains("identityFirst"))
        val helpers = src(
            "../feature/detail/src/main/java/com/neo/" +
                "novastream/ui/DetailHelpers.kt",
        )
        assertTrue(helpers.contains("ArtSlot.POSTER_DETAIL"))
        assertTrue(helpers.contains("freezeKey = heroFreezeKey"))
        // Freeze keys never carry canonicalId: it is stamped
        // mid-entry by vod/series info and a changing key
        // flashed poster -> placeholder -> poster.
        assertFalse(
            helpers.contains(
                "detail.canonicalId.trim().lowercase()",
            ),
        )
        assertFalse(helpers.contains("WideArtImage"))
        val cards = src(
            "../ui/src/main/java/com/neo/novastream/ui/" +
                "ComponentsCards.kt",
        )
        assertTrue(cards.contains("slot = ArtSlot.BACKDROP_THUMB"))
        val poster = src(
            "../ui/src/main/java/com/neo/novastream/ui/" +
                "ComponentsPoster.kt",
        )
        assertTrue(poster.contains(") 120 else 0"))
        assertTrue(poster.contains("tmdbSizeSegment(decision.url)"))
        assertTrue(
            poster.contains("decision.placeholderCacheKey"),
        )
        assertTrue(poster.contains("markArtSuspect"))
        // PosterImage candidate logic stays for live logo /
        // player / Actor / Kids; the detail wide-art state
        // machine and episode identityFirst chain are gone.
        assertTrue(poster.contains("fun PosterImage("))
        assertTrue(poster.contains("identityArtCandidates("))
        assertFalse(poster.contains("fun WideArtImage("))
        assertFalse(poster.contains("stableHeroCandidate"))
        assertFalse(poster.contains("identityFirst"))
        assertTrue(poster.contains("fun EpisodeStillImage("))
        assertFalse(
            poster.contains(
                "\"\${item.type}|\${item.id}|\${item.canonicalId}\"",
            ),
        )
        val titles = src(
            "../data/src/main/java/com/neo/novastream/" +
                "data/EpisodeTitles.kt",
        )
        assertFalse(titles.contains("episodeStillFallback"))
    }

    // ---- Batch 4/6: detail hero + episode stills ----

    @Test
    fun `e1 missing still falls back to series record backdrop`() {
        // Harry Potter S1E1: no still anywhere, E2 had one.
        // The series record backdrop paints at still size
        // w300, placeholder is the same picture's thumb slot.
        val harry = series(canonicalId = "tmdb:movie:671")
        val e1 = ArtRecords.decideEpisodeStill(
            series = harry, episodeIcon = "", season = 1,
            episodeNum = 1, profileId = "p1",
            record = harryRecord(), loaded = true,
            providerTrusted = false,
        )
        assertEquals(
            "https://image.tmdb.org/t/p/w300/hbo-backdrop.jpg",
            e1.url,
        )
        assertTrue(e1.wideArt)
        assertTrue(e1.fromRecord)
        assertTrue(e1.cacheKey.startsWith("cid|SERIES|tmdb:movie:671|episode-still|s1e1|"))
        assertTrue(e1.placeholderCacheKey.startsWith("cid|SERIES|tmdb:movie:671|backdrop-thumb|"))
        // Junk still icon is missing, not painted.
        val junk = ArtRecords.decideEpisodeStill(
            series = harry, episodeIcon = "null", season = 1,
            episodeNum = 1, profileId = "p1",
            record = harryRecord(), loaded = true,
            providerTrusted = false,
        )
        assertEquals(e1.url, junk.url)
    }

    @Test
    fun `own episode still wins at w300 and is not record art`() {
        val harry = series(canonicalId = "tmdb:movie:671")
        val e2 = ArtRecords.decideEpisodeStill(
            series = harry,
            episodeIcon =
                "https://image.tmdb.org/t/p/original/e2.jpg",
            season = 1, episodeNum = 2, profileId = "p1",
            record = harryRecord(), loaded = true,
            providerTrusted = false,
        )
        assertEquals(
            "https://image.tmdb.org/t/p/w300/e2.jpg", e2.url,
        )
        // Own-still error must not mark the series record
        // suspect, and no series placeholder paints under it.
        assertFalse(e2.fromRecord)
        assertEquals(e2.cacheKey, e2.placeholderCacheKey)
        // Provider placeholder equal to the series cover is
        // not a still when provider art is untrusted.
        val cover = ArtRecords.decideEpisodeStill(
            series = harry,
            episodeIcon = "https://provider.example/s.jpg",
            season = 1, episodeNum = 1, profileId = "p1",
            record = harryRecord(), loaded = true,
            providerTrusted = false,
        )
        assertEquals(
            "https://image.tmdb.org/t/p/w300/hbo-backdrop.jpg",
            cover.url,
        )
    }

    @Test
    fun `episode poster-only record falls back on poster ladder`() {
        val posterOnly = harryRecord().copy(backdropPath = "")
        val d = ArtRecords.decideEpisodeStill(
            series = series(canonicalId = "tmdb:movie:671"),
            episodeIcon = "", season = 2, episodeNum = 3,
            profileId = "p1", record = posterOnly, loaded = true,
        )
        assertEquals(
            "https://image.tmdb.org/t/p/w185/hbo-poster.jpg",
            d.url,
        )
        assertFalse(d.wideArt)
        assertTrue(d.placeholderCacheKey.startsWith("cid|SERIES|tmdb:movie:671|poster-thumb|"))
    }

    @Test
    fun `episode still pending identity never provider cover`() {
        val harry = series(canonicalId = "tmdb:movie:671")
        val pending = ArtRecords.decideEpisodeStill(
            series = harry, episodeIcon = "", season = 1,
            episodeNum = 1, profileId = "p1", record = null,
            loaded = true,
        )
        assertEquals("", pending.url)
        assertTrue(pending.pending)
        assertTrue(pending.requestResolve)
        // No identity, no record: trusted provider backdrop
        // frozen as the fallback, one URL.
        val provider = ArtRecords.decideEpisodeStill(
            series = series().copy(
                backdrop = "https://img.example.com/series-back.jpg",
            ),
            episodeIcon = "", season = 1, episodeNum = 1,
            profileId = "p1", record = null, loaded = true,
        )
        assertEquals("https://img.example.com/series-back.jpg", provider.url)
        assertFalse(provider.fromRecord)
    }

    @Test
    fun `detail slot sizes and grid placeholder same picture`() {
        val harry = series(canonicalId = "tmdb:movie:671")
        val detail = ArtRecords.decide(
            harry, "p1", harryRecord(), loaded = true,
            slot = ArtSlot.POSTER_DETAIL,
        )
        assertEquals(
            "https://image.tmdb.org/t/p/w500/hbo-poster.jpg",
            detail.url,
        )
        assertTrue(detail.placeholderCacheKey.startsWith("cid|SERIES|tmdb:movie:671|poster-grid|"))
        // Backdrop-only: banner w780, placeholder is the grid
        // slot's backdrop bitmap (same picture, smaller).
        val wide = ArtRecords.decide(
            harry, "p1", harryRecord().copy(posterPath = ""),
            loaded = true, slot = ArtSlot.POSTER_DETAIL,
        )
        assertEquals(
            "https://image.tmdb.org/t/p/w780/hbo-backdrop.jpg",
            wide.url,
        )
        assertTrue(wide.wideArt)
        assertTrue(wide.placeholderCacheKey.startsWith("cid|SERIES|tmdb:movie:671|poster-grid|"))
    }
}
