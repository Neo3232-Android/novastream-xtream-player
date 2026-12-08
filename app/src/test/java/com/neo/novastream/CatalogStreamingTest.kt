package com.neo.novastream

import com.neo.novastream.data.Catalog
import com.neo.novastream.data.CatalogCacheCodec
import com.neo.novastream.data.CatalogStreamParser
import com.neo.novastream.data.Category
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.StreamItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream

/**
 * Regression tests for the v1.2.0 Series-loading OOM crash: catalog
 * sections must stream-parse (no raw String / JsonElement tree) and the
 * cache must stream encode/decode, at Mohammed's real catalog scale
 * (11,395 live / 32,579 movies / 15,925 series).
 */
class CatalogStreamingTest {

    /** Generates a huge Xtream-style JSON array on the fly, item by item. */
    private class GeneratingStream(
        private val count: Int,
        private val itemJson: (Int) -> String,
    ) : InputStream() {
        private var index = -1 // -1 = opening bracket
        private var chunk: ByteArray = "[".toByteArray()
        private var pos = 0

        override fun read(): Int {
            val single = ByteArray(1)
            val read = read(single, 0, 1)
            return if (read < 0) -1 else single[0].toInt() and 0xFF
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (pos >= chunk.size) {
                index++
                chunk = when {
                    index < count ->
                        ((if (index > 0) "," else "") + itemJson(index))
                            .toByteArray(Charsets.UTF_8)
                    index == count -> "]".toByteArray()
                    else -> return -1
                }
                pos = 0
            }
            val n = minOf(len, chunk.size - pos)
            System.arraycopy(chunk, pos, b, off, n)
            pos += n
            return n
        }
    }

    private fun fatItem(idField: String): (Int) -> String = { i ->
        // Deliberately fat: long plot, cast objects with photos, nested
        // TMDB blob, backdrop array — all must be skipped, not retained.
        val plot = "A very long plot summary that should never be kept. ".repeat(12)
        """{"$idField":"${1000 + i}","name":"Title $i","cover":"http://img/$i.jpg",""" +
            """"category_id":"${i % 40}","rating":"${(i % 90) / 10.0}","added":"1700000000",""" +
            """"plot":"$plot","cast":[{"name":"Actor $i","character":"Hero",""" +
            """"profile_path":"/a$i.jpg"},{"name":"Second $i","character":"Villain"}],""" +
            """"director":"Director ${i % 100}","genre":"Drama","releaseDate":"2024-01-01",""" +
            """"backdrop_path":["http://img/b$i.jpg","http://img/c$i.jpg"],""" +
            """"tmdb":{"id":$i,"overview":"$plot","credits":{"cast":[{"name":"Nested $i"}]}}}"""
    }

    @Test
    fun `huge sections stream-parse at real catalog scale`() {
        val live = CatalogStreamParser.parseStreams(
            GeneratingStream(11_395) { i ->
                """{"stream_id":"${2000 + i}","name":"Channel $i",""" +
                    """"stream_icon":"http://img/$i.png","category_id":"${i % 60}",""" +
                    """"tv_archive":1,"tv_archive_duration":"7","epg_channel_id":"ch$i"}"""
            },
            ContentType.LIVE,
        )
        assertEquals(11_395, live.size)
        assertTrue(live[0].tvArchive)
        assertEquals("ch0", live[0].epgChannelId)

        val vod = CatalogStreamParser.parseStreams(
            GeneratingStream(32_579, fatItem("stream_id")), ContentType.VOD,
        )
        assertEquals(32_579, vod.size)

        val series = CatalogStreamParser.parseStreams(
            GeneratingStream(15_925, fatItem("series_id")), ContentType.SERIES,
        )
        assertEquals(15_925, series.size)
        assertEquals("1000", series[0].id)

        // Fat fields are trimmed from catalog list items.
        for (item in listOf(vod[0], series[0])) {
            assertEquals("", item.plot)
            assertTrue(item.castMembers.isEmpty())
            assertTrue(item.cast.contains("Actor"))
            assertTrue(item.cast.length <= 320)
            assertTrue(item.director.startsWith("Director"))
        }
    }

    @Test
    fun `stream parser tolerates messy shapes`() {
        val json = """
            [
              {"series_id":55,"name":"Show \"Quoted\"","cover":"http://img/s.jpg",
               "category_ids":[7,8],"rating":67,"cast":"Jane Doe, John Roe"},
              {"series_id":"56","name":"Second","cast":[{"actor_name":"A One"}],
               "director":[{"name":"Dir One"}]},
              {"name":"No ID"},
              {"series_id":"57"},
              {"series_id":"55","name":"Dupe"}
            ]
        """.trimIndent()
        val items = CatalogStreamParser.parseStreams(
            ByteArrayInputStream(json.toByteArray()), ContentType.SERIES,
        )
        assertEquals(2, items.size)
        assertEquals("Show \"Quoted\"", items[0].name)
        assertEquals("7", items[0].categoryId)
        assertEquals(6.7, items[0].rating, 0.001)
        assertEquals("Jane Doe, John Roe", items[0].cast)
        assertEquals("A One", items[1].cast)
        assertEquals("Dir One", items[1].director)
    }

    @Test
    fun `stream parser handles object-keyed responses and categories`() {
        val keyed = """{"1":{"stream_id":"1","name":"One"},"2":{"stream_id":"2","name":"Two"}}"""
        val items = CatalogStreamParser.parseStreams(
            ByteArrayInputStream(keyed.toByteArray()), ContentType.LIVE,
        )
        assertEquals(2, items.size)

        val cats = CatalogStreamParser.parseCategories(
            GeneratingStream(500) { i ->
                """{"category_id":"$i","category_name":"Category $i","parent_id":0}"""
            },
            ContentType.VOD,
        )
        assertEquals(500, cats.size)
        assertEquals(ContentType.VOD, cats[0].type)
    }

    @Test
    fun `catalog cache streams roundtrip at scale`() {
        fun items(type: ContentType, count: Int) = (0 until count).map { i ->
            StreamItem(
                id = "$i", name = "Title $i", icon = "http://img/$i.jpg",
                categoryId = "${i % 40}", type = type, rating = 7.5,
                cast = "Actor $i, Second $i", director = "Director $i",
                genre = "Drama", releaseDate = "2024-01-01",
            )
        }
        val catalog = Catalog(
            liveCategories = listOf(Category("1", "News", ContentType.LIVE)),
            live = items(ContentType.LIVE, 11_395),
            vod = items(ContentType.VOD, 32_579),
            series = items(ContentType.SERIES, 15_925),
            fetchedAt = 123456789L,
        )
        val bytes = ByteArrayOutputStream()
        CatalogCacheCodec.encode(catalog, bytes)
        val decoded = CatalogCacheCodec.decode(
            ByteArrayInputStream(bytes.toByteArray())
        )
        assertEquals(11_395, decoded.live.size)
        assertEquals(32_579, decoded.vod.size)
        assertEquals(15_925, decoded.series.size)
        assertEquals("Title 42", decoded.series[42].name)
        assertEquals(123456789L, decoded.fetchedAt)
        // Defaults omitted keeps the cache far smaller than the old format.
        assertTrue("cache ${bytes.size()} bytes", bytes.size() < 24 * 1024 * 1024)
    }
}
