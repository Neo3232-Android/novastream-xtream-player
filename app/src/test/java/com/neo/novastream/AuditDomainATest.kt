package com.neo.novastream

import com.neo.novastream.data.ArtRecordEntity
import com.neo.novastream.data.ArtRecords
import com.neo.novastream.data.ArtUrlSafety
import com.neo.novastream.data.BackdropArt
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.DeepLink
import com.neo.novastream.data.StreamItem
import com.neo.novastream.data.TmdbRatings
import com.neo.novastream.data.ratingCacheDay
import com.neo.novastream.data.trimRatingCache
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Audit domain A (audit1 #30-#37, audit2 #37/#38/#41):
 * art-record TTL/fingerprint/adopt race, art-URL safety,
 * bounded rating eviction, deep-link expiry.
 */
class AuditDomainATest {

    private fun movie(
        name: String = "Insidious 2010",
        icon: String = "https://provider.example/p.jpg",
        canonicalId: String = "",
    ) = StreamItem(
        id = "1",
        name = name,
        icon = icon,
        type = ContentType.VOD,
        canonicalId = canonicalId,
    )

    // ---- #30 TTL + fingerprint ----

    @Test
    fun `search record expires sooner than canonical`() {
        val search = ArtRecords.Record(
            identityKey = "provider|p1|VOD|1",
            posterPath = "/p.jpg",
            source = ArtRecords.SOURCE_SEARCH,
            confidence = 70,
            resolvedAt = 0L,
        )
        assertFalse(
            ArtRecords.needsResolve(
                search, ArtRecords.SEARCH_TTL_MS - 1,
            ),
        )
        assertTrue(
            ArtRecords.needsResolve(
                search, ArtRecords.SEARCH_TTL_MS,
            ),
        )
    }

    @Test
    fun `fingerprint mismatch re-resolves fresh record`() {
        val item = movie()
        val record = ArtRecords.recordFor(
            item, "p1",
            BackdropArt.FetchResult.Found(
                BackdropArt.Art(poster = "/p.jpg"),
            ),
            nowMs = 1_000L,
        )!!
        assertEquals(
            ArtRecords.fingerprintFor(item), record.fingerprint,
        )
        assertFalse(
            ArtRecords.needsResolve(
                record, 2_000L,
                ArtRecords.fingerprintFor(item),
            ),
        )
        // Same provider id reused for another title.
        val reused = movie(name = "Other Film 2020")
        assertTrue(
            ArtRecords.needsResolve(
                record, 2_000L,
                ArtRecords.fingerprintFor(reused),
            ),
        )
        // Pre-fingerprint record is ADOPTED, never
        // re-resolved (v1.2.309 regression fix: v1.2.307
        // mismatched every pre-existing record and queued
        // ~6,000 re-resolves, making Series/Home scrolling
        // unbearable on GT 6). TTL still refreshes it.
        assertFalse(
            ArtRecords.needsResolve(
                record.copy(fingerprint = ""), 2_000L,
                ArtRecords.fingerprintFor(item),
            ),
        )
    }

    @Test
    fun `fingerprint survives entity roundtrip`() {
        val record = ArtRecords.Record(
            identityKey = "cid|VOD|imdb:tt1",
            posterPath = "/p.jpg",
            source = ArtRecords.SOURCE_CANONICAL,
            confidence = 90,
            resolvedAt = 5L,
            fingerprint = "0123456789abcdef",
        )
        val back = ArtRecordEntity.of(record).toRecord()
        assertEquals(record, back)
        // Legacy row without the packed fingerprint.
        val legacy = ArtRecordEntity(
            "cid|VOD|imdb:tt1", "/p.jpg", "",
            ArtRecords.SOURCE_CANONICAL, 90, 5L, 1,
        ).toRecord()
        assertEquals(ArtRecords.SOURCE_CANONICAL, legacy.source)
        assertEquals("", legacy.fingerprint)
    }

    // ---- #31 adopt race ----

    @Test
    fun `miss never overwrites fresh found record`() {
        val found = ArtRecords.Record(
            identityKey = "k",
            posterPath = "/p.jpg",
            source = ArtRecords.SOURCE_CANONICAL,
            confidence = 90,
            resolvedAt = 10_000L,
        )
        val miss = found.copy(
            posterPath = "",
            source = ArtRecords.SOURCE_PROVIDER_MISS,
            confidence = 30,
            resolvedAt = 20_000L,
        )
        assertFalse(
            ArtRecords.shouldReplace(found, miss, 20_000L),
        )
        // Older found outcome cannot overwrite newer either.
        assertFalse(
            ArtRecords.shouldReplace(
                found, found.copy(resolvedAt = 5_000L), 20_000L,
            ),
        )
        // Stale found may be replaced by anything.
        assertTrue(
            ArtRecords.shouldReplace(
                found, miss,
                10_000L + ArtRecords.FOUND_TTL_MS,
            ),
        )
        assertTrue(
            ArtRecords.shouldReplace(null, miss, 0L),
        )
    }

    // ---- #35 retention / profile eviction ----

    @Test
    fun `eviction drops oldest miss then search, canonical last`() {
        fun rec(key: String, source: String, at: Long) =
            ArtRecords.Record(
                identityKey = key,
                posterPath = "/p.jpg",
                source = source,
                confidence = 50,
                resolvedAt = at,
            )
        val records = listOf(
            rec("canon-new", ArtRecords.SOURCE_CANONICAL, 900),
            rec("canon-old", ArtRecords.SOURCE_CANONICAL, 100),
            rec("search", ArtRecords.SOURCE_SEARCH, 500),
            rec("miss-new", ArtRecords.SOURCE_PROVIDER_MISS, 800),
            rec("miss-old", ArtRecords.SOURCE_PROVIDER_MISS, 200),
        )
        assertEquals(
            listOf("miss-old", "miss-new", "search"),
            ArtRecords.evictionKeys(records, cap = 2),
        )
        assertTrue(
            ArtRecords.evictionKeys(records, cap = 5).isEmpty(),
        )
    }

    @Test
    fun `other profile keys are provider keys only`() {
        assertTrue(
            ArtRecords.isOtherProfileKey("provider|p2|VOD|1", "p1"),
        )
        assertFalse(
            ArtRecords.isOtherProfileKey("provider|p1|VOD|1", "p1"),
        )
        assertFalse(
            ArtRecords.isOtherProfileKey("cid|VOD|imdb:tt1", "p1"),
        )
    }

    // ---- #32/#33 art URL safety ----

    @Test
    fun `tmdb host check is parsed not substring`() {
        assertEquals(
            "/abc.jpg",
            ArtRecords.pathOf(
                "https://image.tmdb.org/t/p/w500/abc.jpg",
            ),
        )
        // Alias host carrying the marker in its path is
        // provider art, never a TMDB file path.
        assertEquals(
            "https://evil.example/image.tmdb.org/t/p/w500/abc.jpg",
            ArtRecords.pathOf(
                "https://evil.example/image.tmdb.org/t/p/w500/abc.jpg",
            ),
        )
        assertEquals(
            "https://image.tmdb.org.evil.example/t/p/w500/abc.jpg",
            ArtRecords.pathOf(
                "https://image.tmdb.org.evil.example/t/p/w500/abc.jpg",
            ),
        )
    }

    @Test
    fun `credentialed and private art never persists`() {
        assertEquals(
            "",
            ArtRecords.pathOf(
                "https://provider.example/movie/user/pass/1.jpg",
            ),
        )
        assertEquals(
            "",
            ArtRecords.pathOf(
                "https://user:pass@provider.example/p.jpg",
            ),
        )
        assertEquals(
            "",
            ArtRecords.pathOf(
                "https://provider.example/p.jpg?token=secret",
            ),
        )
        assertEquals(
            "",
            ArtRecords.pathOf("http://192.168.1.10/p.jpg"),
        )
        assertEquals(
            "",
            ArtRecords.pathOf("http://127.0.0.1:8080/p.jpg"),
        )
        assertEquals(
            "",
            ArtRecords.pathOf("http://10.0.0.5/p.jpg"),
        )
        assertEquals(
            "",
            ArtRecords.pathOf("http://[::1]/p.jpg"),
        )
        assertEquals(
            "https://provider.example/p.jpg",
            ArtRecords.pathOf("https://provider.example/p.jpg"),
        )
        // A provider-miss record stores blank paths when
        // the only provider art is credentialed.
        val miss = ArtRecords.recordFor(
            movie(
                icon = "https://provider.example" +
                    "/movie/user/pass/1.jpg",
            ),
            "p1", BackdropArt.FetchResult.Miss, 0L,
        )!!
        assertEquals("", miss.posterPath)
    }

    @Test
    fun `private host classification`() {
        assertTrue(ArtUrlSafety.isPrivateOrLocalHost("localhost"))
        assertTrue(ArtUrlSafety.isPrivateOrLocalHost("nas.local"))
        assertTrue(ArtUrlSafety.isPrivateOrLocalHost("172.16.0.1"))
        assertTrue(ArtUrlSafety.isPrivateOrLocalHost("169.254.1.1"))
        assertTrue(ArtUrlSafety.isPrivateOrLocalHost("fe80::1"))
        assertFalse(ArtUrlSafety.isPrivateOrLocalHost("8.8.8.8"))
        assertFalse(
            ArtUrlSafety.isPrivateOrLocalHost("image.tmdb.org"),
        )
        assertFalse(
            ArtUrlSafety.isPrivateOrLocalHost("172.32.0.1"),
        )
    }

    @Test
    fun `no-store cache headers are kept`() {
        assertFalse(
            ArtUrlSafety.mayStripCacheHeaders("no-store", null),
        )
        assertFalse(
            ArtUrlSafety.mayStripCacheHeaders(
                "private, max-age=0", null,
            ),
        )
        assertFalse(
            ArtUrlSafety.mayStripCacheHeaders(null, "no-cache"),
        )
        assertTrue(
            ArtUrlSafety.mayStripCacheHeaders("max-age=60", null),
        )
        assertTrue(ArtUrlSafety.mayStripCacheHeaders(null, null))
    }

    // ---- #34 rating eviction ----

    @Test
    fun `rating trim evicts oldest day, misses first`() {
        val entries = linkedMapOf(
            "hit-new" to "8.0|tt1|Drama|20500",
            "hit-old" to "7.0|tt2|Drama|20100",
            "miss-old" to "!20050",
            "hit-legacy" to "6.0|tt3|Drama",
            "miss-new" to "!20600",
        )
        val trimmed = trimRatingCache(entries, 2, Long.MAX_VALUE)
        assertEquals(
            setOf("hit-new", "miss-new"), trimmed.keys,
        )
        assertEquals(20_500L, ratingCacheDay("8.0|tt1|Drama|20500"))
        assertEquals(0L, ratingCacheDay("6.0|tt3|Drama"))
        assertEquals(20_050L, ratingCacheDay("!20050|tt9|Drama"))
    }

    @Test
    fun `tmdb genres ignore the day stamp segment`() {
        assertEquals(
            listOf("Comedy", "Drama"),
            TmdbRatings.genresFromCacheValue(
                "6.8|Comedy/Drama|20500",
            ),
        )
        assertEquals(
            listOf("Comedy"),
            TmdbRatings.genresFromCacheValue("6.8|Comedy"),
        )
    }

    // ---- #37 deep link expiry ----

    @Test
    fun `deep link held behind PIN expires`() {
        val link = DeepLink.parse("LIVE", "42", nowMs = 1_000L)!!
        assertFalse(link.isExpired(1_000L + DeepLink.TTL_MS))
        assertTrue(
            link.isExpired(1_000L + DeepLink.TTL_MS + 1),
        )
        // Unstamped links (tests/legacy) never expire.
        assertFalse(DeepLink(section = "HOME").isExpired(Long.MAX_VALUE))
    }
}
