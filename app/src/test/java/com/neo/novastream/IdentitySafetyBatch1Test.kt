package com.neo.novastream

import com.neo.novastream.data.BackdropArt
import com.neo.novastream.data.CanonicalId
import com.neo.novastream.data.CatalogQuery
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.EpisodeTitles
import com.neo.novastream.data.IdentityMetadata
import com.neo.novastream.data.ImdbRatings
import com.neo.novastream.data.JsonUtil
import com.neo.novastream.data.StreamItem
import com.neo.novastream.data.TmdbCast
import com.neo.novastream.data.TmdbRatings
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Whole-app audit 2026-12-27 batch A (identity safety):
 * #1 type collision, #26 rating remake guessing, #27 enrich
 * contamination + bogus title year, #28 id-less meta,
 * #29 unvalidated IMDb id in URLs.
 */
class IdentitySafetyBatch1Test {

    private fun item(
        id: String,
        name: String,
        type: ContentType = ContentType.VOD,
        canonicalId: String = "",
        releaseDate: String = "",
    ) = StreamItem(
        id = id,
        name = name,
        type = type,
        canonicalId = canonicalId,
        releaseDate = releaseDate,
    )

    private fun json(text: String): JsonObject =
        JsonUtil.json.parseToJsonElement(text) as JsonObject

    // ---- #1: kind-mismatched TMDB id is a different title ----

    @Test
    fun `mismatched tmdb kind never becomes a meta id`() {
        // Series stamped with a movie id: fetching series
        // tmdb:671 would return a different series sharing 671.
        assertNull(
            CanonicalId.tmdbMetaId(
                "tmdb:movie:671", ContentType.SERIES,
            ),
        )
        assertNull(
            CanonicalId.tmdbMetaId(
                "tmdb:tv:1396", ContentType.VOD,
            ),
        )
        assertEquals(
            "tmdb:671",
            CanonicalId.tmdbMetaId(
                "tmdb:movie:671", ContentType.VOD,
            ),
        )
        assertEquals(
            "tmdb:1396",
            CanonicalId.tmdbMetaId(
                "tmdb:tv:1396", ContentType.SERIES,
            ),
        )
        // Normalize never re-stamps the opposite kind.
        assertEquals(
            "",
            CanonicalId.normalize(
                "tmdb:movie:671", ContentType.SERIES,
            ),
        )
        assertEquals(
            "tmdb:movie:671",
            CanonicalId.normalize(
                "tmdb:movie:671", ContentType.VOD,
            ),
        )
        assertEquals(
            "tmdb:tv:1396",
            CanonicalId.normalize("tmdb:1396", ContentType.SERIES),
        )
    }

    @Test
    fun `mismatched canonical does not key or group identity`() {
        val stamped = item(
            "1", "Harry Potter", ContentType.SERIES,
            canonicalId = "tmdb:movie:671",
        )
        val other = item(
            "2", "Something Else", ContentType.SERIES,
            canonicalId = "tmdb:movie:671",
        )
        // Bundle key falls back to title identity.
        assertTrue(
            IdentityMetadata.identityKey(stamped)
                .startsWith("title|"),
        )
        // Dedupe identity does not group the two entries.
        assertTrue(
            CanonicalId.identityKey(stamped) !=
                CanonicalId.identityKey(other),
        )
        assertNull(CanonicalId.sameTitle(stamped, other))
        // A kind-consistent id still keys by canonical id.
        val good = item(
            "3", "Harry Potter", ContentType.SERIES,
            canonicalId = "tmdb:tv:224377",
        )
        assertEquals(
            "cid|SERIES|tmdb:tv:224377",
            IdentityMetadata.identityKey(good),
        )
    }

    // ---- #26: one shared matchExact, no remake guessing ----

    private val duneRemakes = json(
        """{"metas":[
          {"name":"Dune","type":"movie","releaseInfo":"1984",
           "imdbRating":"6.3","id":"tmdb:841",
           "imdb_id":"tt0087182",
           "poster":"https://img/old.jpg"},
          {"name":"Dune","type":"movie","releaseInfo":"2021",
           "imdbRating":"8.0","id":"tmdb:438631",
           "imdb_id":"tt1160419",
           "poster":"https://img/new.jpg"}
        ]}""",
    )

    @Test
    fun `ratings refuse remake guess like art when year unknown`() {
        assertNull(
            BackdropArt.matchArt(duneRemakes, "Dune", null, "movie"),
        )
        assertNull(ImdbRatings.matchCinemeta(duneRemakes, "Dune", null))
        assertNull(TmdbRatings.matchTmdb(duneRemakes, "Dune", null))
        assertNull(TmdbCast.matchSearch(duneRemakes, "Dune", null))
        assertNull(
            EpisodeTitles.matchSearchMetaId(
                duneRemakes, "Dune", null, "movie",
            ),
        )
        // Known year still resolves every chain to the remake.
        assertEquals(
            "tt1160419",
            ImdbRatings.matchCinemeta(duneRemakes, "Dune", 2021),
        )
        assertEquals(
            8.0,
            TmdbRatings.matchTmdb(duneRemakes, "Dune", 2021)!!.first,
            0.001,
        )
        assertEquals(
            "https://img/new.jpg",
            BackdropArt.matchArt(
                duneRemakes, "Dune", 2021, "movie",
            )?.poster,
        )
    }

    @Test
    fun `null year candidate does not win over remakes`() {
        // One candidate lacks releaseInfo: the old rating
        // matchers accepted it for any year (first match).
        val search = json(
            """{"metas":[
              {"name":"Dune","imdbRating":"6.3",
               "id":"tmdb:841","imdb_id":"tt0087182"},
              {"name":"Dune","releaseInfo":"2021",
               "imdbRating":"8.0","id":"tmdb:438631",
               "imdb_id":"tt1160419"}
            ]}""",
        )
        assertNull(ImdbRatings.matchCinemeta(search, "Dune", 1984))
        assertNull(TmdbRatings.matchTmdb(search, "Dune", 1984))
        // The dated candidate still wins its own year.
        assertEquals(
            "tt1160419",
            ImdbRatings.matchCinemeta(search, "Dune", 2021),
        )
    }

    @Test
    fun `unique exact title survives wrong server year everywhere`() {
        val bb = json(
            """{"metas":[
              {"name":"Breaking Bad","type":"series",
               "releaseInfo":"2008","imdbRating":"9.5",
               "id":"tmdb:1396","imdb_id":"tt0903747",
               "poster":"https://img/bb.jpg"}
            ]}""",
        )
        // Server year = latest season (2013): single identity.
        assertEquals(
            "tt0903747",
            ImdbRatings.matchCinemeta(bb, "Breaking Bad", 2013),
        )
        assertEquals(
            9.5,
            TmdbRatings.matchTmdb(bb, "Breaking Bad", 2013)!!.first,
            0.001,
        )
        assertEquals(
            "https://img/bb.jpg",
            BackdropArt.matchArt(
                bb, "Breaking Bad", 2013, "series",
            )?.poster,
        )
    }

    // ---- #27: enrich + bogus title year ----

    @Test
    fun `enrich requires both years known and equal`() {
        // Recipient year missing: could be the other remake.
        val noYearRecipient = CanonicalId.enrich(
            listOf(
                item(
                    "a", "Dune FHD",
                    canonicalId = "imdb:tt1160419",
                    releaseDate = "2021",
                ),
                item("b", "Dune 4K"),
            ),
        )
        assertEquals("", noYearRecipient[1].canonicalId)
        // Donor year missing: donor could be the other remake.
        val noYearDonor = CanonicalId.enrich(
            listOf(
                item(
                    "a", "Dune FHD",
                    canonicalId = "imdb:tt0087182",
                ),
                item("b", "Dune 4K", releaseDate = "2021"),
            ),
        )
        assertEquals("", noYearDonor[1].canonicalId)
        // Both known and equal: enriches as before.
        val sameYear = CanonicalId.enrich(
            listOf(
                item(
                    "a", "Dune FHD",
                    canonicalId = "imdb:tt1160419",
                    releaseDate = "2021",
                ),
                item("b", "Dune 4K", releaseDate = "2021"),
            ),
        )
        assertEquals("imdb:tt1160419", sameYear[1].canonicalId)
        // Kind-mismatched donor never donates; a mismatched
        // recipient is repaired by a same-year donor.
        val mismatched = CanonicalId.enrich(
            listOf(
                item(
                    "a", "Harry Potter FHD", ContentType.SERIES,
                    canonicalId = "tmdb:movie:671",
                    releaseDate = "2027",
                ),
                item(
                    "b", "Harry Potter 4K", ContentType.SERIES,
                    releaseDate = "2027",
                ),
                item(
                    "c", "Harry Potter HD", ContentType.SERIES,
                    canonicalId = "tmdb:tv:224377",
                    releaseDate = "2027",
                ),
            ),
        )
        assertEquals("tmdb:tv:224377", mismatched[0].canonicalId)
        assertEquals("tmdb:tv:224377", mismatched[1].canonicalId)
    }

    @Test
    fun `title numbers are not release years`() {
        assertNull(CatalogQuery.yearOf(item("1", "1917")))
        assertNull(
            CatalogQuery.yearOf(
                item("2", "2001 A Space Odyssey"),
            ),
        )
        assertNull(
            CatalogQuery.yearOf(item("3", "Blade Runner 2049")),
        )
        assertNull(
            CatalogQuery.yearOf(item("4", "Movie 2024 Returns")),
        )
        // Real embedded years still count.
        assertEquals(
            2019,
            CatalogQuery.yearOf(item("5", "1917 (2019)")),
        )
        assertEquals(
            2021,
            CatalogQuery.yearOf(item("6", "Dune 2021 4K")),
        )
        assertEquals(
            2024,
            CatalogQuery.yearOf(item("7", "Dune Part Two 2024")),
        )
        assertEquals(
            1968,
            CatalogQuery.yearOf(
                item("8", "2001 A Space Odyssey (1968)"),
            ),
        )
        // Release date wins; implausible date falls through.
        assertEquals(
            2019,
            CatalogQuery.yearOf(
                item("9", "1917", releaseDate = "2019-12-25"),
            ),
        )
        assertNull(
            CatalogQuery.yearOf(
                item(
                    "10", "Blade Runner",
                    releaseDate = "2049-10-06",
                ),
            ),
        )
    }

    // ---- #28: id-less meta is not this title ----

    @Test
    fun `validMeta requires the requested id`() {
        val idless = json(
            """{"meta":{"type":"movie","name":"Default",
               "poster":"https://img/default.jpg"}}""",
        )
        assertFalse(
            IdentityMetadata.validMeta(idless, "movie", "tt1160419"),
        )
        assertNull(
            BackdropArt.parseMetaArt(idless, "movie", "tt1160419"),
        )
        assertEquals(
            "",
            EpisodeTitles.parseTitleMeta(
                idless, "movie", "tt1160419",
            ).poster,
        )
        val matching = json(
            """{"meta":{"id":"tmdb:438631",
               "imdb_id":"tt1160419","type":"movie",
               "name":"Dune",
               "poster":"https://img/dune.jpg"}}""",
        )
        assertTrue(
            IdentityMetadata.validMeta(
                matching, "movie", "tt1160419",
            ),
        )
        assertTrue(
            IdentityMetadata.validMeta(
                matching, "movie", "tmdb:438631",
            ),
        )
        // Right id, wrong type still refuses.
        assertFalse(
            IdentityMetadata.validMeta(
                matching, "series", "tt1160419",
            ),
        )
    }

    // ---- #29: only well-formed IMDb ids leave matching ----

    @Test
    fun `validImdbId rejects url shaped values`() {
        assertEquals("tt0903747", CanonicalId.validImdbId("tt0903747"))
        assertEquals(
            "tt0903747",
            CanonicalId.validImdbId(" TT0903747 "),
        )
        assertNull(CanonicalId.validImdbId("tt../../etc"))
        assertNull(CanonicalId.validImdbId("tt1234567?x=1"))
        assertNull(CanonicalId.validImdbId("tt123"))
        assertNull(CanonicalId.validImdbId("tt12345678901"))
        assertNull(CanonicalId.validImdbId("imdb:tt0903747"))
        assertNull(CanonicalId.validImdbId(null))
        // Search metas carrying a poisoned id are skipped.
        val poisoned = json(
            """{"metas":[
              {"name":"Dune","releaseInfo":"2021",
               "id":"tt1160419/../../x",
               "imdb_id":"tt1160419/../../x"}
            ]}""",
        )
        assertNull(
            ImdbRatings.matchCinemeta(poisoned, "Dune", 2021),
        )
        assertNull(
            EpisodeTitles.matchSearchMetaId(
                poisoned, "Dune", 2021, "movie",
            ),
        )
    }
}
