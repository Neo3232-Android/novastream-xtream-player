package com.neo.novastream

import com.neo.novastream.data.CatalogStreamParser
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.InvalidCatalogDataException
import com.neo.novastream.data.JsonUtil
import com.neo.novastream.data.XtreamApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream

/**
 * Regression tests for the v1.2.1 "Server did not return valid data" bug:
 * the streaming parser must tolerate every messy shape real Xtream panels
 * return, and gzipped bodies must be decompressed before parsing.
 */
class CatalogMessyParsingTest {

    private fun streams(json: String, type: ContentType = ContentType.VOD) =
        CatalogStreamParser.parseStreams(
            ByteArrayInputStream(json.toByteArray(Charsets.UTF_8)), type,
        )

    private fun categories(json: String) =
        CatalogStreamParser.parseCategories(
            ByteArrayInputStream(json.toByteArray(Charsets.UTF_8)), ContentType.LIVE,
        )

    @Test
    fun `wrapper objects and single objects parse`() {
        assertEquals(1, streams(
            """{"data":[{"stream_id":"1","name":"One"}]}""").size)
        assertEquals(1, streams(
            """{"results":{"9":{"stream_id":"9","name":"Nine"}}}""").size)
        assertEquals(1, streams(
            """{"streams":[{"stream_id":"2","name":"Two"}],"total":1}""").size)
        assertEquals(1, streams(
            """{"stream_id":"3","name":"Single"}""").size)
        assertEquals(2, streams(
            """{"1":{"stream_id":"1","name":"One"},"2":{"stream_id":"2","name":"Two"}}"""
        ).size)
        assertEquals(1, categories(
            """{"categories":[{"category_id":"5","category_name":"News"}]}""").size)
        assertEquals(0, streams("[]").size)
        assertEquals(0, streams("{}").size)
        assertEquals(0, streams("""{"data":[]}""").size)
    }

    @Test
    fun `bom php warnings trailing junk and trailing commas tolerated`() {
        val json = "\uFEFFWarning: something in /var/www/panel.php on line 12\n" +
            """[{"stream_id":"1","name":"One",},{"stream_id":"2","name":"Two",},]""" +
            "\n<!-- trailing junk -->"
        assertEquals(2, streams(json).size)
    }

    @Test
    fun `single quotes and unquoted keys tolerated`() {
        val items = streams(
            "[{stream_id:'7',name:'Seven',category_id:3,rating:'8.5',}]"
        )
        assertEquals(1, items.size)
        assertEquals("Seven", items[0].name)
        assertEquals("3", items[0].categoryId)
        assertEquals(8.5, items[0].rating, 0.001)
    }

    @Test
    fun `wrong typed known fields coerce instead of throwing`() {
        val items = streams(
            """
            [{
              "series_id": 55,
              "name": "Messy Show",
              "cover": ["http://img/a.jpg", "http://img/b.jpg"],
              "category_id": {"id": 9, "name": "Drama"},
              "category_ids": [9, 10],
              "rating": {"average": 7.5, "votes": 120},
              "added": 1700000000.0,
              "is_adult": true,
              "backdrop_path": ["http://img/bg.jpg"],
              "tmdb": {"id": 123, "credits": {"cast": [{"name": "Nested"}]},
                       "overview": "fat blob"},
              "cast": "[{\"name\":\"Jane Doe\"},{\"name\":\"John Roe\"}]",
              "director": {"name": "Dir One"},
              "genre": ["Drama", "Comedy"],
              "release_date": 2024,
              "youtube_trailer": null,
              "unknown_nested": {"a": [1, {"b": [true, null, {"c": "x"}]}]},
              "unknown_scalar": 42
            },
            {
              "series_id": "56", "name": "Second",
              "rating": [67], "category_id": [4],
              "cast": [["Nested Actor"]],
              "added": "1700000001"
            }]
            """.trimIndent(), ContentType.SERIES,
        )
        assertEquals(2, items.size)
        assertEquals("http://img/a.jpg", items[0].icon)
        assertEquals("9", items[0].categoryId)
        assertEquals(7.5, items[0].rating, 0.001)
        assertEquals(1700000000L, items[0].added)
        assertTrue(items[0].cast.contains("Jane Doe"))
        assertEquals("Dir One", items[0].director)
        assertEquals("Drama", items[0].genre)
        assertEquals(6.7, items[1].rating, 0.001)
        assertEquals("4", items[1].categoryId)
        assertTrue(items[1].cast.contains("Nested Actor"))
    }

    @Test
    fun `html and empty bodies throw diagnosable error`() {
        try {
            streams("<html><body>502 Bad Gateway</body></html>")
            fail("expected InvalidCatalogDataException")
        } catch (e: InvalidCatalogDataException) {
            assertTrue(e.firstCharClass.contains("HTML"))
        }
        try {
            streams("")
            fail("expected InvalidCatalogDataException")
        } catch (e: InvalidCatalogDataException) {
            assertTrue(e.firstCharClass.contains("empty"))
        }
    }

    @Test
    fun `gzipped catalog body decompresses before parsing`() {
        val json = """[{"stream_id":"1","name":"Zipped"}]"""
        val bytes = ByteArrayOutputStream()
        GZIPOutputStream(bytes).use { it.write(json.toByteArray(Charsets.UTF_8)) }
        val api = XtreamApi("TestUA")
        val items = CatalogStreamParser.parseStreams(
            api.maybeDecompress(ByteArrayInputStream(bytes.toByteArray()), "gzip"),
            ContentType.LIVE,
        )
        assertEquals(1, items.size)
        assertEquals("Zipped", items[0].name)
    }

    @Test
    fun `legacy fallback extraction handles wrappers and messy ratings`() {
        val api = XtreamApi("TestUA")
        val wrapped = JsonUtil.parseOrNull(
            """{"data":[{"stream_id":"1","name":"One","rating":{"average":8}}]}"""
        )!!
        val items = api.parseStreams(api.legacyArray(wrapped), ContentType.VOD)
        assertEquals(1, items.size)
        assertEquals(8.0, items[0].rating, 0.001)

        val keyed = JsonUtil.parseOrNull(
            """{"1":{"stream_id":"1","name":"One"},"2":{"stream_id":"2","name":"Two"}}"""
        )!!
        assertEquals(2, api.parseStreams(api.legacyArray(keyed), ContentType.LIVE).size)
    }

    @Test
    fun `auth epoch parsing tolerates string int ms date and null`() {
        val api = XtreamApi("TestUA")
        assertEquals(1798761600L, api.parseEpochLoose("1798761600"))
        assertEquals(1798761600L, api.parseEpochLoose("1798761600000"))
        assertEquals(0L, api.parseEpochLoose("null"))
        assertEquals(0L, api.parseEpochLoose(""))
        assertTrue(api.parseEpochLoose("2027-01-01") > 0)
    }
}
