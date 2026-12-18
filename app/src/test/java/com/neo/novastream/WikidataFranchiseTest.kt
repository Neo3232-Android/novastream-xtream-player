package com.neo.novastream

import com.neo.novastream.data.JsonUtil
import com.neo.novastream.data.WikidataFranchise
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WikidataFranchiseTest {

    private fun obj(raw: String): JsonObject =
        JsonUtil.json.parseToJsonElement(raw) as JsonObject

    @Test
    fun searchAndEntityParsing() {
        val search = obj(
            """{"query":{"search":[{"title":"Q31271369"},
               {"title":"Q1"},{"title":"NotAnEntity"}]}}""",
        )
        assertEquals(
            listOf("Q31271369", "Q1"),
            WikidataFranchise.parseSearchIds(search),
        )
        val entities = WikidataFranchise.parseEntities(
            obj("""{"entities":{"Q1":{"labels":{}},"Q2":5}}"""),
        )
        assertEquals(setOf("Q1"), entities.keys)
    }

    @Test
    fun memberTitlesWhenLabelMissing() {
        // Fast & Furious 6 shape (verified live): no English
        // label/aliases, title only in P1476 + enwiki sitelink.
        val entity = obj(
            """
            {"labels":{},"aliases":{},
             "sitelinks":{"enwiki":{"site":"enwiki",
               "title":"Fast & Furious 6"}},
             "claims":{
               "P345":[{"mainsnak":{"datavalue":
                 {"value":"tt1905041"}}}],
               "P1476":[{"mainsnak":{"datavalue":{"value":
                 {"text":"Fast & Furious 6","language":"en"}}}},
                        {"mainsnak":{"datavalue":{"value":
                 {"text":"速度与激情6","language":"zh-cn"}}}}],
               "P577":[{"mainsnak":{"datavalue":{"value":
                 {"time":"+2013-05-24T00:00:00Z"}}}}],
               "P179":[{"mainsnak":{"datavalue":{"value":
                 {"id":"Q1576873"}}}}]
             }}
            """.trimIndent(),
        )
        val member = WikidataFranchise.memberOf(entity)
        assertEquals(listOf("Fast & Furious 6"), member.titles)
        assertEquals(2013, member.year)
        assertEquals("tt1905041", member.imdbId)
        assertEquals(
            listOf("Q1576873"),
            WikidataFranchise.claimIds(entity, "P179"),
        )
        assertEquals(
            listOf("tt1905041"),
            WikidataFranchise.claimStrings(entity, "P345"),
        )
    }

    @Test
    fun memberYearIsModalAndSitelinkDisambiguationStripped() {
        // Dune: Part Two shape: earliest P577 is a 2023
        // premiere, most dates are 2024; Dune sitelink carries
        // "(2021 film)".
        val entity = obj(
            """
            {"labels":{"en":{"language":"en","value":"Dune"}},
             "aliases":{"en":[{"language":"en","value":"Dune Part One"}]},
             "sitelinks":{"enwiki":{"site":"enwiki",
               "title":"Dune (2021 film)"}},
             "claims":{
               "P345":[{"mainsnak":{"datavalue":
                 {"value":"tt1160419"}}}],
               "P577":[
                 {"mainsnak":{"datavalue":{"value":
                   {"time":"+2023-10-18T00:00:00Z"}}}},
                 {"mainsnak":{"datavalue":{"value":
                   {"time":"+2024-03-01T00:00:00Z"}}}},
                 {"mainsnak":{"datavalue":{"value":
                   {"time":"+2024-02-27T00:00:00Z"}}}}
               ]
             }}
            """.trimIndent(),
        )
        val member = WikidataFranchise.memberOf(entity)
        assertTrue("Dune" in member.titles)
        assertTrue("Dune Part One" in member.titles)
        assertEquals(2024, member.year)
        assertEquals(listOf(2023, 2024), member.years)
    }

    @Test
    fun cacheCodecRoundTrips() {
        val members = listOf(
            WikidataFranchise.Member(
                listOf("Furious 7"), 2015, listOf(2015),
                "tt2820852",
            ),
        )
        val encoded = WikidataFranchise.encodeMembers(members, 20000L)
        assertTrue(encoded.startsWith("20000\n"))
        assertEquals(
            members,
            WikidataFranchise.decodeMembers(
                encoded.substringAfter('\n'),
            ),
        )
    }
}
