package com.neo.novastream

import com.neo.novastream.data.EpisodeTitles
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EpisodeTitlesTest {

    @Test
    fun `placeholder titles need a real title`() {
        assertTrue(EpisodeTitles.needsTitle("S01E03"))
        assertTrue(EpisodeTitles.needsTitle("s1 e3"))
        assertTrue(EpisodeTitles.needsTitle("1x03"))
        assertTrue(EpisodeTitles.needsTitle("E3"))
        assertTrue(EpisodeTitles.needsTitle("Episode 3"))
        assertTrue(EpisodeTitles.needsTitle(""))
        assertTrue(
            EpisodeTitles.needsTitle(
                "The.Lord.of.the.Rings.The.Rings.of.Power.S01E01",
            ),
        )
    }

    @Test
    fun `real titles are kept`() {
        assertFalse(EpisodeTitles.needsTitle("Adar"))
        assertFalse(EpisodeTitles.needsTitle("A Shadow of the Past"))
        assertFalse(EpisodeTitles.needsTitle("Winning a Battle, Losing the War"))
        assertFalse(EpisodeTitles.needsTitle("Dr. No"))
    }

    @Test
    fun `dotted filename display wraps as words`() {
        assertEquals(
            "The Lord of the Rings The Rings of Power S01E01",
            EpisodeTitles.displayTitle(
                "The.Lord.of.the.Rings.The.Rings.of.Power.S01E01",
            ),
        )
        assertEquals("Adar", EpisodeTitles.displayTitle("Adar"))
        assertEquals(
            "A Shadow of the Past",
            EpisodeTitles.displayTitle("A Shadow of the Past"),
        )
    }

    @Test
    fun `tvmaze episodes parse to season number titles`() {
        val root = Json.parseToJsonElement(
            """
            [
              {"season":1,"number":1,"name":"A Shadow of the Past"},
              {"season":1,"number":2,"name":"Adrift"},
              {"season":1,"number":3,"name":"Adar"},
              {"season":0,"number":1,"name":"Special"}
            ]
            """.trimIndent(),
        ) as JsonArray
        val titles = EpisodeTitles.parseTvmazeEpisodes(root)
        assertEquals("A Shadow of the Past", titles[1 to 1])
        assertEquals("Adrift", titles[1 to 2])
        assertEquals("Adar", titles[1 to 3])
    }

    @Test
    fun `meta videos parse and skip season zero specials`() {
        val root = Json.parseToJsonElement(
            """
            {"meta":{"videos":[
              {"season":0,"episode":1,"name":"Featurette"},
              {"season":1,"episode":3,"name":"Adar"},
              {"season":1,"number":4,"title":"The Great Wave"}
            ]}}
            """.trimIndent(),
        ) as JsonObject
        val titles = EpisodeTitles.parseMetaVideos(root)
        assertEquals("Adar", titles[1 to 3])
        assertEquals("The Great Wave", titles[1 to 4])
        assertFalse(titles.containsKey(0 to 1))
    }
}
