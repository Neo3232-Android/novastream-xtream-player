package com.neo.novastream

import com.neo.novastream.data.CastMember
import com.neo.novastream.data.JsonUtil
import com.neo.novastream.data.PersonPhoto
import com.neo.novastream.data.TmdbCast
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.2.8: TMDB cast photos (Extraction fixture, verified live). */
class TmdbCastTest {

    private val extractionMeta = """
        {"meta":{"imdb_id":"tt8936646","name":"Extraction","year":"2020",
         "app_extras":{"cast":[
          {"name":"Chris Hemsworth","character":"Tyler Rake",
           "photo":"https://image.tmdb.org/t/p/w276_and_h350_face/piQGdoIQOF3C1EI5cbYZLAW1gfj.jpg"},
          {"name":"Rudhraksh Jaiswal","character":"Ovi Mahajan",
           "photo":"https://image.tmdb.org/t/p/w276_and_h350_face/nIiqv0pbRwKeG7Ar42UrLgEBuYW.jpg"},
          {"name":"Randeep Hooda","character":"Saju",
           "photo":"https://image.tmdb.org/t/p/w276_and_h350_face/6Raio06bsLalCe4XDsknXxfDamV.jpg"},
          {"name":"Sam Hargrave","character":"Gaetan",
           "photo":"https://image.tmdb.org/t/p/w276_and_h350_face/mq7KgHiyuwFOvxuEg8p0Z30pybY.jpg"}
         ]}}}
    """.trimIndent()

    @Test
    fun `app_extras cast parses names characters photos`() {
        val root = JsonUtil.json.parseToJsonElement(extractionMeta) as JsonObject
        val cast = TmdbCast.parseCast(root)
        assertEquals(4, cast.size)
        assertEquals("Chris Hemsworth", cast[0].name)
        assertEquals("Tyler Rake", cast[0].character)
        assertTrue(cast[0].photoUrl.startsWith("https://image.tmdb.org/"))
        assertEquals("Sam Hargrave", cast[3].name)
    }

    @Test
    fun `merge fills server cast photos and director photo`() {
        val root = JsonUtil.json.parseToJsonElement(extractionMeta) as JsonObject
        val tmdb = TmdbCast.parseCast(root)
        val server = listOf(
            CastMember("Chris Hemsworth"),
            CastMember("Rudhraksh Jaiswal"),
            CastMember("Randeep Hooda"),
        )
        val merged = TmdbCast.mergeCast(server, tmdb)
        // Server 3 first (filled), enriched Sam Hargrave appended:
        // a short server list must not hide the rest of the cast.
        assertEquals(4, merged.size)
        assertEquals("Sam Hargrave", merged[3].name)
        assertTrue(merged.all { it.photoUrl.isNotBlank() })
        assertEquals("Saju", merged[2].character)
        assertTrue(TmdbCast.photoFor("Sam Hargrave", tmdb).isNotBlank())
        // Server photo wins over TMDB.
        val withServerPhoto = TmdbCast.mergeCast(
            listOf(CastMember("Chris Hemsworth", photoUrl = "https://server/x.jpg")), tmdb,
        )
        assertEquals("https://server/x.jpg", withServerPhoto[0].photoUrl)
        // No server cast -> TMDB cast becomes the row.
        assertEquals(4, TmdbCast.mergeCast(emptyList(), tmdb).size)
    }

    @Test
    fun `catalog search matches title and year without imdb`() {
        // Real TMDB addon search shape (verified live).
        val search = """
            {"query":"Extraction","metas":[
             {"name":"Extraction","id":"tmdb:545609","imdb_id":"tt8936646","releaseInfo":"2020"},
             {"name":"Extraction","id":"tmdb:999","releaseInfo":"2015"},
             {"name":"Extraction 2","id":"tmdb:888","imdb_id":"tt12263384","releaseInfo":"2023"}
            ]}
        """.trimIndent()
        val root = JsonUtil.json.parseToJsonElement(search) as JsonObject
        assertEquals("tt8936646", TmdbCast.matchSearch(root, "Extraction 2020", 2020))
        // No IMDb ID on the match -> tmdb: id (meta endpoint accepts it).
        val noImdb = """
            {"metas":[{"name":"Obscure Film","id":"tmdb:4242","releaseInfo":"2019"}]}
        """.trimIndent()
        val root2 = JsonUtil.json.parseToJsonElement(noImdb) as JsonObject
        assertEquals("tmdb:4242", TmdbCast.matchSearch(root2, "Obscure Film", 2019))
    }

    @Test
    fun `tvmaze all-seasons cast fills departed series regulars`() {
        // Real TVmaze /shows/67/cast shape (Grey's Anatomy, verified
        // live): TMDB addon lists only the current season, so Kevin
        // McKidd / Kelly McCreary / Kim Raver had no character pill.
        val body = """
            [{"person":{"name":"Ellen Pompeo",
               "image":{"medium":"https://static.tvmaze.com/m/ellen.jpg",
                        "original":"https://static.tvmaze.com/o/ellen.jpg"}},
              "character":{"name":"Dr. Meredith Grey"}},
             {"person":{"name":"Kevin McKidd",
               "image":{"medium":"https://static.tvmaze.com/m/kevin.jpg"}},
              "character":{"name":"Dr. Owen Hunt"}},
             {"person":{"name":"Kelly McCreary","image":null},
              "character":{"name":"Dr. Margaret \"Maggie\" Pierce"}},
             {"person":{"name":"Kim Raver",
               "image":{"medium":"https://static.tvmaze.com/m/kim.jpg"}},
              "character":{"name":"Dr. Teddy Altman"}}]
        """.trimIndent()
        val tvmaze = TmdbCast.parseTvmazeCast(
            JsonUtil.json.parseToJsonElement(body) as JsonArray,
        )
        assertEquals(4, tvmaze.size)
        assertEquals("Dr. Owen Hunt", tvmaze[1].character)
        assertEquals("", tvmaze[2].photoUrl)

        // TMDB current-season list wins order/character; TVmaze
        // regulars TMDB lacks are appended with their characters.
        val tmdb = listOf(
            CastMember("Ellen Pompeo", "Meredith Grey", "https://image.tmdb.org/e.jpg"),
            CastMember("Camilla Luddington", "Jo Wilson", "https://image.tmdb.org/c.jpg"),
        )
        val combined = TmdbCast.combineCast(tmdb, tvmaze)
        assertEquals(
            listOf(
                "Ellen Pompeo", "Camilla Luddington",
                "Kevin McKidd", "Kelly McCreary", "Kim Raver",
            ),
            combined.map { it.name },
        )
        assertEquals("Meredith Grey", combined[0].character)
        // Server row (older regulars included) now gets every pill.
        val server = listOf(
            CastMember("Kevin McKidd"),
            CastMember("Camilla Luddington"),
            CastMember("Kelly McCreary"),
            CastMember("Kim Raver"),
        )
        val merged = TmdbCast.mergeCast(server, combined)
        assertTrue(merged.all { it.character.isNotBlank() })
        assertEquals("Dr. Teddy Altman", merged[3].character)
    }

    @Test
    fun `tvmaze people search parses exact name photo`() {
        // Real TVmaze shape (verified live).
        val body = """
            [{"score":1,"person":{"name":"Chris Hemsworth",
              "image":{"medium":"https://static.tvmaze.com/uploads/images/medium_portrait/425/1062571.jpg",
                       "original":"https://static.tvmaze.com/uploads/images/original_untouched/425/1062571.jpg"}}},
             {"score":0.3,"person":{"name":"Someone Else","image":{"medium":"https://x/y.jpg"}}}]
        """.trimIndent()
        val root = JsonUtil.json.parseToJsonElement(body) as JsonArray
        assertEquals(
            "https://static.tvmaze.com/uploads/images/medium_portrait/425/1062571.jpg",
            PersonPhoto.parseTvmaze(root, "Chris Hemsworth"),
        )
        assertEquals("", PersonPhoto.parseTvmaze(root, "Leila Hatami"))
    }
}
