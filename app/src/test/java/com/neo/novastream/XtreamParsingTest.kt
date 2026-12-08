package com.neo.novastream

import com.neo.novastream.data.AdultFilter
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.JsonUtil
import com.neo.novastream.data.JsonUtil.arr
import com.neo.novastream.data.JsonUtil.bool
import com.neo.novastream.data.JsonUtil.double
import com.neo.novastream.data.JsonUtil.int
import com.neo.novastream.data.JsonUtil.long
import com.neo.novastream.data.JsonUtil.obj
import com.neo.novastream.data.JsonUtil.str
import com.neo.novastream.data.Profile
import com.neo.novastream.data.StreamFormat
import com.neo.novastream.data.XtreamApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class XtreamParsingTest {

    private val api = XtreamApi("TestUA")

    @Test
    fun `json helpers tolerate string int and null fields`() {
        val root = JsonUtil.parseOrNull(
            """
            {"a":"42","b":7,"c":null,"d":"3.5","e":"1","f":true,"g":"  text  "}
            """.trimIndent()
        ).obj()
        assertEquals(42, root.int("a"))
        assertEquals(7, root.int("b"))
        assertEquals(0, root.int("c"))
        assertEquals(3.5, root.double("d"), 0.001)
        assertTrue(root.bool("e"))
        assertEquals("text", root.str("g"))
        assertEquals("", root.str("missing"))
        assertEquals(0L, root.long("missing"))
    }

    @Test
    fun `html error pages parse to null instead of crashing`() {
        assertNull(JsonUtil.parseOrNull("<html><body>502 Bad Gateway</body></html>"))
        assertNull(JsonUtil.parseOrNull("not json at all"))
        assertNull(JsonUtil.parseOrNull(""))
    }

    @Test
    fun `live streams parse with messy types`() {
        val arr = JsonUtil.parseOrNull(
            """
            [
              {"stream_id":"101","name":"Channel One","stream_icon":"http://img/1.png",
               "category_id":"5","rating":"7.5","added":"1700000000","tv_archive":1,
               "tv_archive_duration":"3","epg_channel_id":"ch1"},
              {"stream_id":102,"name":"Channel Two","category_id":5,"rating":null},
              {"name":"No ID channel"},
              {"stream_id":"103"}
            ]
            """.trimIndent()
        ).arr()
        val items = api.parseStreams(arr, ContentType.LIVE)
        assertEquals(2, items.size)
        assertEquals("101", items[0].id)
        assertEquals(7.5, items[0].rating, 0.001)
        assertTrue(items[0].tvArchive)
        assertEquals(3, items[0].archiveDurationDays)
        assertEquals("102", items[1].id)
        assertEquals(0.0, items[1].rating, 0.001)
        assertFalse(items[1].tvArchive)
    }

    @Test
    fun `series use series_id and cover`() {
        val arr = JsonUtil.parseOrNull(
            """[{"series_id":"55","name":"Show","cover":"http://img/s.jpg","rating":"8"}]"""
        ).arr()
        val items = api.parseStreams(arr, ContentType.SERIES)
        assertEquals(1, items.size)
        assertEquals("55", items[0].id)
        assertEquals("http://img/s.jpg", items[0].icon)
    }

    @Test
    fun `categories skip blank entries`() {
        val arr = JsonUtil.parseOrNull(
            """
            [{"category_id":"1","category_name":"News"},
             {"category_id":"","category_name":"Broken"},
             {"category_id":"2"}]
            """.trimIndent()
        ).arr()
        val cats = api.parseCategories(arr, ContentType.LIVE)
        assertEquals(1, cats.size)
        assertEquals("News", cats[0].name)
    }

    @Test
    fun `epg base64 titles decode and plain text survives`() {
        val encoded = Base64.getEncoder()
            .encodeToString("Evening News".toByteArray(Charsets.UTF_8))
        assertEquals("Evening News", api.decodeEpgText(encoded))
        assertEquals("", api.decodeEpgText(""))
        // Plain text that is not valid base64 content should not crash.
        val plain = api.decodeEpgText("!!!not-base64!!!")
        assertTrue(plain.isNotEmpty())
    }

    @Test
    fun `epg listings parse timestamps and sort`() {
        val title = Base64.getEncoder().encodeToString("Show".toByteArray())
        val arr = JsonUtil.parseOrNull(
            """
            [{"title":"$title","description":"","start_timestamp":"2000","stop_timestamp":"3000"},
             {"title":"$title","start_timestamp":1000,"stop_timestamp":2000}]
            """.trimIndent()
        ).arr()
        val programs = api.parseEpg(arr)
        assertEquals(2, programs.size)
        assertEquals(1000L, programs[0].start)
        assertEquals("Show", programs[0].title)
    }

    @Test
    fun `m3u parsing reads groups logos and urls`() {
        val playlist = """
            #EXTM3U
            #EXTINF:-1 tvg-id="ch1" tvg-logo="http://img/a.png" group-title="News",Channel A
            http://example.com/a.m3u8
            #EXTINF:-1 group-title="Sports",Channel B
            http://example.com/b.ts
            #EXTINF:-1,No Group Channel
            http://example.com/c.m3u8
        """.trimIndent()
        val catalog = api.parseM3u(playlist)
        assertEquals(3, catalog.live.size)
        assertEquals("Channel A", catalog.live[0].name)
        assertEquals("http://img/a.png", catalog.live[0].icon)
        assertEquals("News", catalog.live[0].categoryId)
        assertEquals("http://example.com/b.ts", catalog.live[1].directUrl)
        assertEquals("Playlist", catalog.live[2].categoryId)
        assertEquals(3, catalog.liveCategories.size)
    }

    @Test(expected = Exception::class)
    fun `empty m3u throws a readable error`() {
        api.parseM3u("#EXTM3U\n")
    }

    @Test
    fun `server normalization strips paths and adds scheme`() {
        assertEquals("http://host.example:8080",
            XtreamApi.normalizeServer("host.example:8080"))
        assertEquals("http://host.example:8080",
            XtreamApi.normalizeServer("http://host.example:8080/player_api.php"))
        assertEquals("https://host.example",
            XtreamApi.normalizeServer("https://host.example/"))
        assertEquals("http://host.example",
            XtreamApi.normalizeServer("http://host.example:80/c/"))
    }

    @Test
    fun `stream urls follow xtream layout and encode credentials`() {
        val profile = Profile(
            id = "1", name = "P", server = "http://host.example:8080",
            username = "user name",
        )
        assertEquals(
            "http://host.example:8080/live/user%20name/p%40ss/101.m3u8",
            XtreamApi.liveUrl(profile, "p@ss", "101", StreamFormat.HLS),
        )
        assertEquals(
            "http://host.example:8080/live/user%20name/p%40ss/101.ts",
            XtreamApi.liveUrl(profile, "p@ss", "101", StreamFormat.TS),
        )
        assertEquals(
            "http://host.example:8080/movie/user%20name/p%40ss/202.mkv",
            XtreamApi.movieUrl(profile, "p@ss", "202", "mkv"),
        )
        assertEquals(
            "http://host.example:8080/series/user%20name/p%40ss/303.mp4",
            XtreamApi.episodeUrl(profile, "p@ss", "303", ""),
        )
        val timeshift = XtreamApi.timeshiftUrl(profile, "p@ss", "101", 1_700_000_000, 60)
        assertTrue(timeshift.startsWith("http://host.example:8080/timeshift/"))
        assertTrue(timeshift.endsWith("/101.ts"))
        assertTrue(timeshift.contains("/60/"))
    }

    @Test
    fun `adult filter catches keywords but not normal channels`() {
        assertTrue(AdultFilter.isAdult("XXX Movies"))
        assertTrue(AdultFilter.isAdult("Adult 18+"))
        assertTrue(AdultFilter.isAdult("Playboy TV"))
        assertFalse(AdultFilter.isAdult("News HD"))
        assertFalse(AdultFilter.isAdult("Kids Movies"))
        assertFalse(AdultFilter.isAdult("Sports Live"))
    }

    @Test
    fun `plain epg word that is valid base64 is not mangled`() {
        assertEquals("News", api.decodeEpgText("News"))
        assertEquals("Evening News at Nine", api.decodeEpgText("Evening News at Nine"))
    }

    @Test
    fun `duplicate stream ids are deduped`() {
        val arr = JsonUtil.parseOrNull(
            """[{"stream_id":"1","name":"A"},{"stream_id":"1","name":"A again"}]"""
        ).arr()
        assertEquals(1, api.parseStreams(arr, ContentType.LIVE).size)
    }

    @Test
    fun `m3u html page is rejected and comma names survive`() {
        try {
            api.parseM3u("<html><body>login</body></html>")
            throw AssertionError("expected ApiException")
        } catch (e: com.neo.novastream.data.ApiException) {
            // expected
        }
        val catalog = api.parseM3u(
            "#EXTM3U\n#EXTINF:-1 group-title=\"News, World\",Channel, One\nhttp://example.com/a.m3u8\n"
        )
        assertEquals(1, catalog.live.size)
        assertEquals("Channel, One", catalog.live[0].name)
        assertEquals("News, World", catalog.live[0].categoryId)
    }

    @Test
    fun `cast parses comma string shape`() {
        val info = JsonUtil.parseOrNull(
            """{"cast":"Jane Doe, John Roe","director":"Dir One"}"""
        ).obj()
        val cast = api.parseCast(info)
        assertEquals(listOf("Jane Doe", "John Roe"), cast.map { it.name })
        assertEquals(listOf("Dir One"), api.parseDirectorNames(info))
    }

    @Test
    fun `cast parses array of strings and objects with tmdb photos`() {
        val strings = JsonUtil.parseOrNull(
            """{"actors":["Jane Doe as Hero","John Roe (Villain)"]}"""
        ).obj()
        val fromStrings = api.parseCast(strings)
        assertEquals("Hero", fromStrings[0].character)
        assertEquals("Villain", fromStrings[1].character)

        val objects = JsonUtil.parseOrNull(
            """{"cast":[{"name":"Jane Doe","character":"Hero","profile_path":"/jane.jpg"},
                        {"actor_name":"John Roe","role":"Villain","image":"http://img/john.jpg"}],
                "director":[{"name":"Dir One"}]}"""
        ).obj()
        val fromObjects = api.parseCast(objects)
        assertEquals(2, fromObjects.size)
        assertEquals("https://image.tmdb.org/t/p/w185/jane.jpg", fromObjects[0].photoUrl)
        assertEquals("Villain", fromObjects[1].character)
        assertEquals(listOf("Dir One"), api.parseDirectorNames(objects))
    }

    @Test
    fun `cast parses credits tmdb and cast images shapes`() {
        val credits = JsonUtil.parseOrNull(
            """{"credits":{"cast":[{"name":"Jane Doe","character":"Hero"}]},
                "cast_images":["http://img/jane.jpg"]}"""
        ).obj()
        val fromCredits = api.parseCast(credits)
        assertEquals(1, fromCredits.size)
        assertEquals("http://img/jane.jpg", fromCredits[0].photoUrl)

        val tmdb = JsonUtil.parseOrNull(
            """{"tmdb":{"cast":[{"original_name":"Jane Doe","profile_path":"/j.jpg"}]},
                "cast_images":{"John Roe":"http://img/john.jpg"}}"""
        ).obj()
        val fromTmdb = api.parseCast(tmdb)
        assertEquals("Jane Doe", fromTmdb[0].name)
        assertTrue(fromTmdb[0].photoUrl.endsWith("/j.jpg"))

        val encoded = JsonUtil.parseOrNull(
            """{"cast":"[{\"name\":\"Jane Doe\",\"photo\":\"http://img/j.jpg\"}]"}"""
        ).obj()
        assertEquals("http://img/j.jpg", api.parseCast(encoded)[0].photoUrl)
        assertTrue(api.parseCast(null).isEmpty())
    }
}
