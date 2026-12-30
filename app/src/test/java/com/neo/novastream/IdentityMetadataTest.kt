package com.neo.novastream

import com.neo.novastream.data.BackdropArt
import com.neo.novastream.data.CastMember
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.EpisodeTitles
import com.neo.novastream.data.IdentityMetadata
import com.neo.novastream.data.ImdbRatings
import com.neo.novastream.data.JsonUtil
import com.neo.novastream.data.StreamItem
import com.neo.novastream.data.TmdbRatings
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch 5/6: one IdentityMetadata fetch per identity fills
 * art/description/cast/rating/episodes. Pure rules pinned
 * here: identity keying, meta validation, bundle cacheability
 * and the rating-sink definitive/miss semantics the unified
 * fetch writes through.
 */
class IdentityMetadataTest {

    private fun item(
        name: String = "Harry Potter",
        type: ContentType = ContentType.SERIES,
        canonicalId: String = "",
        releaseDate: String = "",
    ) = StreamItem(
        id = "1",
        name = name,
        type = type,
        canonicalId = canonicalId,
        releaseDate = releaseDate,
    )

    @Test
    fun `canonical identity keys the bundle by type and id`() {
        val series = item(canonicalId = "tmdb:tv:224377")
        val movieOnSeries = item(canonicalId = "tmdb:movie:671")
        assertEquals(
            "cid|SERIES|tmdb:tv:224377",
            IdentityMetadata.identityKey(series),
        )
        // Same name, different canonical identity: never one
        // shared bundle (franchise movie vs HBO series).
        assertTrue(
            IdentityMetadata.identityKey(series) !=
                IdentityMetadata.identityKey(movieOnSeries)
        )
        // Quality copies of one identity share the fetch.
        assertEquals(
            IdentityMetadata.identityKey(series),
            IdentityMetadata.identityKey(
                series.copy(id = "99", name = "Harry Potter 4K"),
            ),
        )
    }

    @Test
    fun `no canonical id falls back to title and year key`() {
        val dune2021 = item(
            name = "Dune",
            type = ContentType.VOD,
            releaseDate = "2021-10-22",
        )
        val dune1984 = item(
            name = "Dune",
            type = ContentType.VOD,
            releaseDate = "1984-12-14",
        )
        assertTrue(
            IdentityMetadata.identityKey(dune2021)
                .startsWith("title|")
        )
        assertTrue(
            IdentityMetadata.identityKey(dune2021) !=
                IdentityMetadata.identityKey(dune1984)
        )
    }

    @Test
    fun `meta validation rejects type and id mismatch`() {
        val movieMeta = JsonUtil.json.parseToJsonElement(
            """{"meta":{"id":"tmdb:671","type":"movie",
               "name":"Harry Potter"}}"""
        ) as JsonObject
        assertFalse(
            IdentityMetadata.validMeta(
                movieMeta, "series", "tmdb:224377",
            )
        )
        val seriesMeta = JsonUtil.json.parseToJsonElement(
            """{"meta":{"id":"tt0903747","imdb_id":"tt0903747",
               "type":"series","name":"Breaking Bad"}}"""
        ) as JsonObject
        assertTrue(
            IdentityMetadata.validMeta(
                seriesMeta, "series", "tt0903747",
            )
        )
        // No meta object at all is never valid.
        val empty = JsonUtil.json.parseToJsonElement(
            """{"metas":[]}"""
        ) as JsonObject
        assertFalse(
            IdentityMetadata.validMeta(empty, "movie", "tt1")
        )
    }

    @Test
    fun `only real metadata bundles are session cached`() {
        assertFalse(IdentityMetadata.Bundle().hasRealMeta)
        assertFalse(
            IdentityMetadata.Bundle(
                art = BackdropArt.FetchResult.Miss,
            ).hasRealMeta
        )
        assertTrue(
            IdentityMetadata.Bundle(
                cast = listOf(CastMember(name = "Actor")),
            ).hasRealMeta
        )
        assertTrue(
            IdentityMetadata.Bundle(
                titleMeta = EpisodeTitles.TitleMeta(
                    description = "Overview",
                ),
            ).hasRealMeta
        )
        assertTrue(
            IdentityMetadata.Bundle(
                art = BackdropArt.FetchResult.Found(
                    BackdropArt.Art(
                        poster = "https://img/p.jpg",
                    )
                ),
            ).hasRealMeta
        )
    }

    @Test
    fun `rating sinks write definitive answers only while needed`() {
        val title = item(
            name = "Unified Fetch Zqx",
            type = ContentType.VOD,
            releaseDate = "2020-01-01",
        )
        ImdbRatings.resolved.remove(ImdbRatings.cacheKey(title))
        TmdbRatings.resolved.remove(TmdbRatings.cacheKey(title))
        try {
            ImdbRatings.recordDefinitive(
                title, 8.4, "tt1234567", listOf("Drama"),
            )
            assertEquals(8.4, ImdbRatings.ratingFor(title)!!, 0.001)
            assertEquals("tt1234567", ImdbRatings.imdbIdFor(title))
            assertEquals(listOf("Drama"), ImdbRatings.genresFor(title))
            // A landed hit is never churned by a later bundle.
            ImdbRatings.recordDefinitive(
                title, 1.0, "tt7654321", listOf("Comedy"),
            )
            assertEquals(8.4, ImdbRatings.ratingFor(title)!!, 0.001)
            ImdbRatings.recordMiss(title)
            assertEquals(8.4, ImdbRatings.ratingFor(title)!!, 0.001)

            TmdbRatings.recordDefinitive(
                title, 7.9, listOf("Drama", "Romance"),
            )
            assertEquals(7.9, TmdbRatings.ratingFor(title)!!, 0.001)
            assertEquals(
                listOf("Drama", "Romance"),
                TmdbRatings.genresFor(title),
            )
        } finally {
            ImdbRatings.resolved.remove(ImdbRatings.cacheKey(title))
            TmdbRatings.resolved.remove(TmdbRatings.cacheKey(title))
        }
    }

    @Test
    fun `matched without rating keeps id and genres, chip hidden`() {
        val title = item(
            name = "No Rating Yet Zqx",
            type = ContentType.VOD,
            releaseDate = "2026-01-01",
        )
        ImdbRatings.resolved.remove(ImdbRatings.cacheKey(title))
        TmdbRatings.resolved.remove(TmdbRatings.cacheKey(title))
        try {
            // Cinemeta matched, no IMDb rating yet (Bad Day
            // 2026 rule): id + genres show, rating stays null,
            // and it is not a fresh miss blocking ensureImdbId.
            ImdbRatings.recordDefinitive(
                title, 0.0, "tt2222222", listOf("Comedy"),
            )
            assertNull(ImdbRatings.ratingFor(title))
            assertEquals("tt2222222", ImdbRatings.imdbIdFor(title))
            assertEquals(listOf("Comedy"), ImdbRatings.genresFor(title))

            // TMDB low-vote 10.0 is recorded as 0.0 by the
            // fetch: genres count, chip stays hidden.
            TmdbRatings.recordDefinitive(
                title, 0.0, listOf("Comedy"),
            )
            assertNull(TmdbRatings.ratingFor(title))
            assertEquals(listOf("Comedy"), TmdbRatings.genresFor(title))
        } finally {
            ImdbRatings.resolved.remove(ImdbRatings.cacheKey(title))
            TmdbRatings.resolved.remove(TmdbRatings.cacheKey(title))
        }
    }

    @Test
    fun `definitive miss is a 30 day miss, not a hit`() {
        val title = item(
            name = "Definitive Miss Zqx",
            type = ContentType.VOD,
            releaseDate = "2019-01-01",
        )
        ImdbRatings.resolved.remove(ImdbRatings.cacheKey(title))
        TmdbRatings.resolved.remove(TmdbRatings.cacheKey(title))
        try {
            ImdbRatings.recordMiss(title)
            TmdbRatings.recordMiss(title)
            assertNull(ImdbRatings.ratingFor(title))
            assertNull(TmdbRatings.ratingFor(title))
            assertFalse(ImdbRatings.needsResolve(title))
            assertFalse(TmdbRatings.needsResolve(title))
        } finally {
            ImdbRatings.resolved.remove(ImdbRatings.cacheKey(title))
            TmdbRatings.resolved.remove(TmdbRatings.cacheKey(title))
        }
    }

}
