package com.neo.novastream

import com.neo.novastream.data.CatalogQuery
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.SortMode
import com.neo.novastream.data.StreamItem
import com.neo.novastream.data.TrailerCandidate
import com.neo.novastream.data.TrailerSearch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.2.4: official-trailer ranking + Movies/Series default sort. */
class TrailerSortTest {

    @Test
    fun `official trailer beats scene interview teaser and fan made`() {
        val candidates = listOf(
            TrailerCandidate("aaaaaaaaaaa", "Ghosted | Official Trailer | Apple TV+", "Apple TV", 145),
            TrailerCandidate("bbbbbbbbbbb", "Ghosted (2023) - Elevator Scene", "Movieclips", 90),
            TrailerCandidate("ccccccccccc", "Chris Evans Ghosted Interview", "ET", 300),
            TrailerCandidate("ddddddddddd", "GHOSTED Official Teaser (2023)", "Rapid Trailer", 45),
            TrailerCandidate("eeeeeeeeeee", "Ghosted Official Trailer Fan Made", "Fan Channel", 120),
            TrailerCandidate("fffffffffff", "Ghosted Trailer Review", "Reviewer", 600),
            TrailerCandidate("ggggggggggg", "GHOSTED Official Trailer (2023)", "Rapid Trailer", 140),
            TrailerCandidate("hhhhhhhhhhh", "Some Other Movie Official Trailer", "Netflix", 120),
        )
        val ranked = TrailerSearch.rankTrailers(candidates, "Ghosted", 2023)
        val ids = ranked.map { it.videoId }
        // Studio official trailer first; teaser kept but below real trailers;
        // scene/interview/fan-made/review/other-movie rejected outright.
        assertEquals("aaaaaaaaaaa", ids.first())
        assertTrue(ids.contains("ggggggggggg"))
        assertTrue(ids.indexOf("ddddddddddd") > ids.indexOf("ggggggggggg"))
        assertTrue(ids.none { it in setOf("bbbbbbbbbbb", "ccccccccccc", "eeeeeeeeeee", "fffffffffff", "hhhhhhhhhhh") })
    }

    @Test
    fun `server trailer id ranked but official search result preferred`() {
        val candidates = listOf(
            TrailerCandidate("aaaaaaaaaaa", "The Avengers Official Trailer", "Marvel Entertainment", 130),
            TrailerCandidate("bbbbbbbbbbb", "", "", 0, fromServer = true),
        )
        val ranked = TrailerSearch.rankTrailers(candidates, "The Avengers", 2012)
        assertEquals("aaaaaaaaaaa", ranked.first().videoId)
        // Alone, the server id is still usable.
        val only = TrailerSearch.rankTrailers(
            listOf(candidates[1]), "The Avengers", 2012,
        )
        assertEquals(listOf("bbbbbbbbbbb"), only.map { it.videoId })
    }

    @Test
    fun `extract video id from urls and raw id`() {
        assertEquals("5jGtUj8lE1U", TrailerSearch.extractVideoId("5jGtUj8lE1U"))
        assertEquals(
            "5jGtUj8lE1U",
            TrailerSearch.extractVideoId("https://www.youtube.com/watch?v=5jGtUj8lE1U&t=3"),
        )
        assertEquals(
            "5jGtUj8lE1U",
            TrailerSearch.extractVideoId("https://youtu.be/5jGtUj8lE1U"),
        )
        assertEquals("", TrailerSearch.extractVideoId("not a trailer"))
    }

    @Test
    fun `invidious fixture parses candidates`() {
        // Trimmed REAL invidious.materialio.us search response shape.
        val body = """[{"type":"video","title":"GHOSTED Official Trailer (2023)",
          "videoId":"5jGtUj8lE1U","author":"Rapid Trailer","lengthSeconds":141},
          {"type":"channel","title":"Apple TV","authorId":"UC123"}]"""
        val parsed = TrailerSearch.parseInvidious(body)
        assertEquals(1, parsed.size)
        assertEquals("5jGtUj8lE1U", parsed[0].videoId)
        assertEquals("Rapid Trailer", parsed[0].channel)
        assertEquals(141L, parsed[0].durationSecs)
    }

    @Test
    fun `movies and series default to recently added live stays name`() {
        assertEquals(SortMode.RECENT, CatalogQuery.defaultSortFor(ContentType.VOD))
        assertEquals(SortMode.RECENT, CatalogQuery.defaultSortFor(ContentType.SERIES))
        assertEquals(SortMode.NAME, CatalogQuery.defaultSortFor(ContentType.LIVE))
    }

    @Test
    fun `recent sort uses added then year then id`() {
        fun item(id: String, name: String, added: Long, year: String) = StreamItem(
            id = id, name = name, type = ContentType.VOD,
            added = added, releaseDate = year,
        )
        val items = listOf(
            item("1", "Old Added", added = 100, year = "2024"),
            item("2", "New Added", added = 200, year = "2020"),
            item("3", "No Added Newer Year", added = 0, year = "2025"),
            item("4", "No Added Older Year", added = 0, year = "2023"),
            item("9", "No Added Same Year Higher Id", added = 0, year = "2025"),
        )
        val sorted = CatalogQuery.filterAndSort(
            items, null, "", SortMode.RECENT, hideAdult = false,
        )
        assertEquals(listOf("2", "1", "9", "3", "4"), sorted.map { it.id })
    }

    @Test
    fun `invidious stream prefers merged HD then muxed then dash`() {
        val body = """{"title":"Dune: Part Two | Official Trailer",
          "dashUrl":"https://invidious.example/api/v1/manifest/dash/id/x",
          "adaptiveFormats":[
            {"itag":"137","type":"video/mp4; codecs=\"avc1.640028\"",
             "qualityLabel":"1080p","resolution":"1920x1080","bitrate":"4500000",
             "url":"https://rr1---sn.example.googlevideo.com/videoplayback?v1080"},
            {"itag":"135","type":"video/mp4; codecs=\"avc1.4d401e\"",
             "qualityLabel":"480p","resolution":"854x480","bitrate":"800000",
             "url":"https://rr1---sn.example.googlevideo.com/videoplayback?v480"},
            {"itag":"136","type":"video/mp4; codecs=\"avc1.4d401f\"",
             "qualityLabel":"720p","resolution":"1280x720","bitrate":"2200000",
             "url":"https://rr1---sn.example.googlevideo.com/videoplayback?v720"},
            {"itag":"248","type":"video/webm; codecs=\"vp9\"",
             "qualityLabel":"1080p","resolution":"1920x1080","bitrate":"2600000",
             "url":"https://rr1---sn.example.googlevideo.com/videoplayback?vwebm"},
            {"itag":"140","type":"audio/mp4; codecs=\"mp4a.40.2\"",
             "bitrate":"130000",
             "url":"https://rr1---sn.example.googlevideo.com/videoplayback?a140"}],
          "formatStreams":[
            {"itag":"22","type":"video/mp4; codecs=\"avc1.64001F, mp4a.40.2\"",
             "qualityLabel":"720p","resolution":"1280x720",
             "url":"https://rr1---sn.example.googlevideo.com/videoplayback?mux720"},
            {"itag":"18","type":"video/mp4; codecs=\"avc1.42001E, mp4a.40.2\"",
             "qualityLabel":"360p","resolution":"640x360",
             "url":"http://insecure.example/mux360"}]}"""
        val attempts = TrailerSearch.parseInvidiousStream(body)
        assertEquals(3, attempts.size)
        // 480p start (720 cap, never 1080/webm), merged + audio.
        assertTrue(attempts[0].videoUrl.endsWith("v480"))
        assertTrue(attempts[0].audioUrl!!.endsWith("a140"))
        // Muxed 720p second; insecure http muxed rejected.
        assertTrue(attempts[1].videoUrl.endsWith("mux720"))
        assertEquals(null, attempts[1].audioUrl)
        // DASH manifest last.
        assertEquals("application/dash+xml", attempts[2].mimeType)
    }

    @Test
    fun `piped stream prefers merged HD then muxed`() {
        val body = """{"title":"Official Trailer","dash":null,
          "videoStreams":[
            {"url":"https://pipedproxy.example/videoplayback?v720",
             "format":"MPEG_4","quality":"720p","videoOnly":true,
             "codec":"avc1.64001F","width":1280,"height":720,"bitrate":2200000},
            {"url":"https://pipedproxy.example/videoplayback?mux720",
             "format":"MPEG_4","quality":"720p","videoOnly":false,
             "codec":"avc1.64001F","width":1280,"height":720,"bitrate":2000000}],
          "audioStreams":[
            {"url":"https://pipedproxy.example/videoplayback?a128",
             "format":"M4A","quality":"128 kbps","codec":"mp4a.40.2",
             "bitrate":130000}]}"""
        val attempts = TrailerSearch.parsePipedStream(body)
        assertEquals(2, attempts.size)
        assertTrue(attempts[0].videoUrl.endsWith("v720"))
        assertTrue(attempts[0].audioUrl!!.endsWith("a128"))
        assertTrue(attempts[1].videoUrl.endsWith("mux720"))
    }

    @Test
    fun `innertube ladder starts 480 ramps 720 never 1080 or 360`() {
        // Shape of a REAL ANDROID_VR/IOS player response (trimmed).
        val body = """{"playabilityStatus":{"status":"OK"},
          "streamingData":{
            "expiresInSeconds":"21540",
            "formats":[
              {"itag":18,"url":"https://rr.example.googlevideo.com/videoplayback?mux720",
               "mimeType":"video/mp4; codecs=\"avc1.64001F, mp4a.40.2\"",
               "qualityLabel":"720p","height":720}],
            "adaptiveFormats":[
              {"itag":137,"url":"https://rr.example.googlevideo.com/videoplayback?v1080",
               "mimeType":"video/mp4; codecs=\"avc1.640028\"",
               "qualityLabel":"1080p","height":1080,"bitrate":4500000},
              {"itag":248,"url":"https://rr.example.googlevideo.com/videoplayback?vwebm",
               "mimeType":"video/webm; codecs=\"vp09.00.40.08\"",
               "qualityLabel":"1080p","height":1080,"bitrate":2600000},
              {"itag":135,"url":"https://rr.example.googlevideo.com/videoplayback?v480",
               "mimeType":"video/mp4; codecs=\"avc1.4D401E\"",
               "qualityLabel":"480p","height":480,"bitrate":800000},
              {"itag":136,"url":"https://rr.example.googlevideo.com/videoplayback?v720",
               "mimeType":"video/mp4; codecs=\"avc1.4D401F\"",
               "qualityLabel":"720p","height":720,"bitrate":2200000},
              {"itag":313,"url":"https://rr.example.googlevideo.com/videoplayback?v2160",
               "mimeType":"video/webm; codecs=\"vp9\"",
               "qualityLabel":"2160p","height":2160,"bitrate":16000000},
              {"itag":140,"url":"https://rr.example.googlevideo.com/videoplayback?a140",
               "mimeType":"audio/mp4; codecs=\"mp4a.40.2\"","bitrate":130000},
              {"itag":139,"url":"https://rr.example.googlevideo.com/videoplayback?a139",
               "mimeType":"audio/mp4; codecs=\"mp4a.40.5\"","bitrate":50000}]}}"""
        val attempts = TrailerSearch.parseInnerTubeStream(body)
        assertEquals(3, attempts.size)
        // 480p start, 720p ramp target; 1080p/360p never used.
        assertTrue(attempts[0].videoUrl.endsWith("v480"))
        assertTrue(attempts[0].audioUrl!!.endsWith("a140"))
        assertEquals("480p", attempts[0].qualityLabel)
        assertEquals(480, attempts[0].height)
        assertTrue(attempts[1].videoUrl.endsWith("v720"))
        assertEquals(720, attempts[1].height)
        // Muxed 720p last; webm/2160p never used.
        assertTrue(attempts[2].videoUrl.endsWith("mux720"))
        assertEquals(null, attempts[2].audioUrl)
    }

    @Test
    fun `innertube bot check and ciphered formats yield empty`() {
        assertTrue(TrailerSearch.parseInnerTubeStream(
            """{"playabilityStatus":{"status":"LOGIN_REQUIRED",
              "reason":"Sign in to confirm you're not a bot"}}"""
        ).isEmpty())
        // ANDROID client shape: signatureCipher, no direct url.
        assertTrue(TrailerSearch.parseInnerTubeStream(
            """{"playabilityStatus":{"status":"OK"},"streamingData":{
              "adaptiveFormats":[{"itag":137,
                "signatureCipher":"s=abc&sp=sig&url=https://rr.example/x",
                "mimeType":"video/mp4; codecs=\"avc1.640028\"",
                "qualityLabel":"1080p","height":1080}]}}"""
        ).isEmpty())
        assertTrue(TrailerSearch.parseInnerTubeStream("not json").isEmpty())
    }

    @Test
    fun `stream parsers reject errors and garbage`() {
        assertTrue(TrailerSearch.parseInvidiousStream(
            "{\"error\":\"access_denied\"}").isEmpty())
        assertTrue(TrailerSearch.parsePipedStream(
            "{\"error\":\"SignInConfirmNotBotException\"}").isEmpty())
        assertTrue(TrailerSearch.parseInvidiousStream("not json").isEmpty())
        assertTrue(TrailerSearch.parsePipedStream("{}").isEmpty())
    }
}
