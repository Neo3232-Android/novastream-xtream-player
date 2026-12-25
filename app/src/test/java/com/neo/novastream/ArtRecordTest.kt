package com.neo.novastream

import com.neo.novastream.data.ArtRecords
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
}
