package com.neo.novastream

import com.neo.novastream.data.CatalogQuery
import com.neo.novastream.data.ChannelLogos
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.ContinueItem
import com.neo.novastream.data.HistoryItem
import com.neo.novastream.data.ImdbRatings
import com.neo.novastream.data.JsonUtil
import com.neo.novastream.data.StreamItem
import com.neo.novastream.data.TmdbRatings
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** v1.2.4: channel logos, IMDb ratings, remove recently/continue. */
class LogoImdbRemoveTest {

    @Test
    fun `channel name normalization strips tags and variants`() {
        assertEquals(
            "bein sports 1",
            ChannelLogos.normalizeChannelName("Bein Sport 1 (Y) FHD"),
        )
        assertEquals(
            "bein sports 1",
            ChannelLogos.normalizeChannelName("beIN Sports 1"),
        )
        assertEquals(
            "bein sports 2",
            ChannelLogos.normalizeChannelName("BEIN SPORT 2 [HEVC]"),
        )
        assertEquals(
            "mbc 1",
            ChannelLogos.normalizeChannelName("MBC 1 HD (S)"),
        )
    }

    @Test
    fun `iptv-org index builds and bein sport 1 resolves`() {
        // Trimmed REAL iptv-org shapes (verified live).
        val channels = """[
          {"id":"beINSports1.qa","name":"beIN Sports 1","alt_names":[],"country":"QA"},
          {"id":"beINSports2.qa","name":"beIN Sports 2","alt_names":[],"country":"QA"},
          {"id":"MBC1.sa","name":"MBC 1","alt_names":["MBC One"],"country":"SA"}
        ]"""
        val logos = """[
          {"channel":"beINSports1.qa","feed":null,"in_use":true,"tags":[],
           "width":576,"height":338,"format":"PNG",
           "url":"https://i.imgur.com/Vtk2cGI.png"},
          {"channel":"beINSports2.qa","feed":null,"in_use":true,"tags":[],
           "width":576,"height":338,"format":"PNG",
           "url":"https://example.com/bein2.png"},
          {"channel":"MBC1.sa","feed":null,"in_use":true,"tags":[],
           "width":200,"height":100,"format":"SVG",
           "url":"https://example.com/mbc.svg"}
        ]"""
        val index = ChannelLogos.buildLogoIndex(channels, logos)
        assertEquals(
            "https://i.imgur.com/Vtk2cGI.png",
            ChannelLogos.matchLogo(
                ChannelLogos.normalizeChannelName("Bein Sport 1 (Y) FHD"), index,
            ),
        )
        // Number must agree: Sports 3 must not get Sports 1/2 logo.
        assertNull(
            ChannelLogos.matchLogo(
                ChannelLogos.normalizeChannelName("Bein Sport 3 FHD"), index,
            )
        )
        // SVG-only logo is skipped (Coil can't decode it by default).
        assertNull(index["mbc 1"])
    }

    @Test
    fun `cinemeta match picks right year avengers`() {
        // Trimmed REAL Cinemeta search response (verified live).
        val search = JsonUtil.json.parseToJsonElement(
            """{"metas":[
              {"id":"tt0848228","imdb_id":"tt0848228","type":"movie",
               "name":"The Avengers","releaseInfo":"2012"},
              {"id":"tt0118661","imdb_id":"tt0118661","type":"movie",
               "name":"The Avengers","releaseInfo":"1998"},
              {"id":"tt4154756","imdb_id":"tt4154756","type":"movie",
               "name":"Avengers: Infinity War","releaseInfo":"2018"}
            ]}"""
        ) as JsonObject
        assertEquals(
            "tt0848228",
            ImdbRatings.matchCinemeta(search, "The Avengers 4K", 2012),
        )
        assertEquals(
            "tt0118661",
            ImdbRatings.matchCinemeta(search, "The Avengers", 1998),
        )
        assertNull(ImdbRatings.matchCinemeta(search, "The Avengers", 2005))
        val meta = JsonUtil.json.parseToJsonElement(
            """{"meta":{"imdbRating":"8.0","imdb_id":"tt0848228"}}"""
        ) as JsonObject
        assertEquals(8.0, ImdbRatings.parseImdbRating(meta)!!, 0.001)
    }

    @Test
    fun `effective rating prefers imdb cache`() {
        val item = StreamItem(
            id = "1", name = "The Avengers 4K", type = ContentType.VOD,
            rating = 6.7, releaseDate = "2012",
        )
        val cache = mapOf(ImdbRatings.cacheKey(item) to "8.0")
        assertEquals(8.0, ImdbRatings.effectiveRating(item, cache), 0.001)
        // Server rating (6.7) is never used: unknown IMDb/TMDB -> 0.
        assertEquals(0.0, ImdbRatings.effectiveRating(item, emptyMap()), 0.001)
        val tmdbCache = mapOf(TmdbRatings.cacheKey(item) to "7.4")
        assertEquals(
            7.4,
            ImdbRatings.effectiveRating(item, emptyMap(), tmdbCache),
            0.001,
        )
    }

    @Test
    fun `remove recently and continue entries`() {
        val h1 = HistoryItem("p1", ContentType.VOD, "1", "A", watchedAt = 10)
        val h2 = HistoryItem("p1", ContentType.LIVE, "2", "Bein Sport 1", watchedAt = 20)
        val h3 = HistoryItem("p2", ContentType.VOD, "1", "A", watchedAt = 10)
        assertEquals(
            listOf(h2, h3),
            CatalogQuery.removeHistoryEntry(listOf(h1, h2, h3), h1),
        )
        assertEquals(
            listOf(h3),
            CatalogQuery.clearHistoryForProfile(listOf(h1, h2, h3), "p1"),
        )
        val c1 = ContinueItem(
            profileId = "p1", key = "VOD_1_", title = "A",
            type = ContentType.VOD, itemId = "1", positionMs = 5000,
        )
        val c2 = ContinueItem(
            profileId = "p2", key = "VOD_1_", title = "A",
            type = ContentType.VOD, itemId = "1", positionMs = 9000,
        )
        assertEquals(
            listOf(c2),
            CatalogQuery.removeContinueEntry(listOf(c1, c2), c1),
        )
        assertEquals(
            listOf(c2),
            CatalogQuery.clearContinueForProfile(listOf(c1, c2), "p1"),
        )
    }

    @Test
    fun `cinemeta genres merge with server primary genre`() {
        // Grey's Anatomy: server/TMDB list only Drama, Cinemeta
        // (IMDb) lists Drama + Romance — Featured showed one genre.
        val meta = JsonUtil.json.parseToJsonElement(
            """{"meta":{"imdbRating":"7.6","genre":["Drama","Romance"]}}"""
        ) as JsonObject
        assertEquals(
            listOf("Drama", "Romance"), ImdbRatings.parseGenres(meta),
        )
        assertEquals(
            "Drama / Romance",
            ImdbRatings.mergeGenres("Drama", listOf("Drama", "Romance")),
        )
        assertEquals(
            "دراما / Romance",
            ImdbRatings.mergeGenres("دراما", listOf("Drama", "Romance")),
        )
    }
}
