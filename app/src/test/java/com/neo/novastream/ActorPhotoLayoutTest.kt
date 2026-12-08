package com.neo.novastream

import com.neo.novastream.data.Catalog
import com.neo.novastream.data.CatalogQuery
import com.neo.novastream.data.CatalogStreamParser
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.JsonUtil
import com.neo.novastream.data.PersonPhoto
import com.neo.novastream.data.StreamItem
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

/** v1.2.3: actor index/fuzzy, Wikipedia photos, backdrop, player layout. */
class ActorPhotoLayoutTest {

    private fun vod(id: Int, name: String, cast: String = "", director: String = "") =
        StreamItem(
            id = id.toString(), name = name, type = ContentType.VOD,
            cast = cast, director = director, rating = 7.0,
        )

    @Test
    fun `person key strips diacritics hyphens and case`() {
        assertEquals("park shin hye", CatalogQuery.personKey("Park Shin-hye"))
        assertEquals("zoe saldana", CatalogQuery.personKey("Zoë Saldaña"))
        assertEquals(
            CatalogQuery.personTokenKey("Park Shin-hye"),
            CatalogQuery.personTokenKey("Shin Hye Park"),
        )
    }

    @Test
    fun `fuzzy person matching tolerates misspellings`() {
        assertTrue(CatalogQuery.personMatches("Park Shin-hye", "Park Shin Hye"))
        assertTrue(CatalogQuery.personMatches("Kathy Bates", "Kathy Bate"))
        assertTrue(CatalogQuery.personMatches("Kathy Bates", "Kathy Batess"))
        assertTrue(CatalogQuery.personMatches("Park Shin", "Park Shin-hye"))
        assertTrue(CatalogQuery.personMatches("Shin-hye Park", "Park Shin-hye"))
        assertFalse(CatalogQuery.personMatches("Kathy Bates", "Kathy Griffin"))
        assertFalse(CatalogQuery.personMatches("Park Shin-hye", "Shin Hye-sun"))
    }

    @Test
    fun `people index answers instantly and merges variants`() {
        val catalog = Catalog(
            vod = listOf(
                vod(1, "Alive", cast = "Yoo Ah-in, Park Shin-hye"),
                vod(2, "Variant", cast = "Park Shin Hye, Someone Else"),
                vod(3, "Misspelled", cast = "Park Shin-hyee"),
                vod(4, "Other", cast = "Shin Hye-sun"),
                vod(5, "Directed", director = "Park Shin-hye"),
            ),
            series = listOf(
                StreamItem(
                    id = "6", name = "Series", type = ContentType.SERIES,
                    cast = "Park Shin-hye",
                )
            ),
        )
        val index = CatalogQuery.buildPeopleIndex(catalog)
        val titles = index.titlesFor("Park Shin-hye", hideAdult = false)
        assertEquals(setOf("1", "2", "3", "5", "6"), titles.map { it.id }.toSet())
        // Misspelled query still finds them.
        val fuzzy = index.titlesFor("Park Shin-hyee", hideAdult = false)
        assertTrue(fuzzy.map { it.id }.containsAll(listOf("1", "2", "6")))
    }

    @Test
    fun `streaming parser keeps capped cast names and backdrop`() {
        val json = """
            [{"stream_id":"1","name":"Matlock","cover":"http://img/poster.jpg",
              "backdrop_path":["/abc.jpg"],
              "cast":"A One,B Two,C Three,D Four,E Five,F Six,G Seven,H Eight,I Nine",
              "director":"Dir One, Dir Two"}]
        """.trimIndent()
        val items = CatalogStreamParser.parseStreams(
            ByteArrayInputStream(json.toByteArray()), ContentType.SERIES,
        )
        assertEquals(1, items.size)
        assertEquals(8, CatalogQuery.parseCastNames(items[0].cast).size)
        assertEquals("https://image.tmdb.org/t/p/w1280/abc.jpg", items[0].backdrop)
    }

    @Test
    fun `backdrop choice prefers wide variant and skips poster`() {
        assertEquals(
            "http://img/w1280/back.jpg",
            CatalogQuery.chooseBackdrop(
                listOf("http://img/poster.jpg", "http://img/w1280/back.jpg"),
                "http://img/poster.jpg",
            ),
        )
        assertEquals(
            "",
            CatalogQuery.chooseBackdrop(listOf("http://img/poster.jpg"), "http://img/poster.jpg"),
        )
    }

    @Test
    fun `wikipedia summary fixture yields thumbnail`() {
        // Trimmed real response shape from en.wikipedia.org REST summary.
        val root = JsonUtil.json.parseToJsonElement(
            """{"title":"Park Shin-hye","thumbnail":{"source":"https://thumb.wikimedia.org/park.jpg","width":330},"originalimage":{"source":"https://upload.wikimedia.org/park.png"}}"""
        ) as JsonObject
        assertEquals("https://thumb.wikimedia.org/park.jpg", PersonPhoto.parseSummaryThumb(root))
    }

    @Test
    fun `wikipedia search fixture finds hyphenated title`() {
        val root = JsonUtil.json.parseToJsonElement(
            """{"query":{"search":[{"title":"Park Shin-hye"},{"title":"Shin Hye-sun"}]}}"""
        ) as JsonObject
        assertEquals("Park Shin-hye", PersonPhoto.parseSearchTitle(root, "Park Shin Hye"))
    }

    @Test
    fun `wikidata fixtures yield qid and P18 image`() {
        val search = JsonUtil.json.parseToJsonElement(
            """{"search":[{"id":"Q544465","label":"Kathy Bates"}]}"""
        ) as JsonObject
        assertEquals("Q544465", PersonPhoto.parseWikidataQid(search, "Kathy Bates"))
        val entity = JsonUtil.json.parseToJsonElement(
            """{"entities":{"Q544465":{"claims":{"P18":[{"mainsnak":{"datavalue":{"value":"Kathy Bates.jpg"}}}]}}}}"""
        ) as JsonObject
        assertEquals(
            "Kathy Bates.jpg",
            PersonPhoto.parseWikidataImageFile(entity, "Q544465"),
        )
    }

    @Test
    fun `player layout clears at GT6 landscape and portrait`() {
        // 2780x1264 px at ~2.8 density ≈ 993x451 dp landscape.
        assertTrue(CatalogQuery.playerLayoutClear(451, landscape = true))
        // Portrait ≈ 451x993 dp.
        assertTrue(CatalogQuery.playerLayoutClear(993, landscape = false))
        assertTrue(
            CatalogQuery.playerBottomStripDp(landscape = true) <
                CatalogQuery.playerBottomStripDp(landscape = false)
        )
    }
}
