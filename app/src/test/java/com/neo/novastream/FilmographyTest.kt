package com.neo.novastream

import com.neo.novastream.data.Catalog
import com.neo.novastream.data.CatalogQuery
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.FilmographyEntry
import com.neo.novastream.data.JsonUtil
import com.neo.novastream.data.PersonPhoto
import com.neo.novastream.data.StreamItem
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.2.4: Wikidata-first photos + full filmography matching (Chris Evans). */
class FilmographyTest {

    private fun vod(id: Int, name: String, year: String = "", rating: Double = 7.0) =
        StreamItem(
            id = id.toString(), name = name, type = ContentType.VOD,
            rating = rating, releaseDate = year,
        )

    @Test
    fun `title key strips quality year language and articles`() {
        assertEquals("ghosted", CatalogQuery.titleKey("Ghosted 4K 2023"))
        assertEquals("ghosted", CatalogQuery.titleKey("EN - Ghosted [1080p]"))
        assertEquals("avengers", CatalogQuery.titleKey("The Avengers (2012)"))
        assertEquals(
            "captain america first avenger",
            CatalogQuery.titleKey("Captain America: The First Avenger"),
        )
        assertEquals(
            "avengers endgame",
            CatalogQuery.titleKey("Avengers: Endgame 4K HEVC"),
        )
        assertEquals("1917", CatalogQuery.titleKey("1917"))
        assertEquals("1917", CatalogQuery.titleKey("1917 2019"))
        assertEquals(
            "defending jacob",
            CatalogQuery.titleKey("Defending Jacob"),
        )
    }

    @Test
    fun `filmography matches marvel catalog variants`() {
        val catalog = Catalog(
            vod = listOf(
                vod(1, "The Avengers 2012 4K", "2012", 8.0),
                vod(2, "Captain America The First Avenger", "2011"),
                vod(3, "Avengers Endgame 4K", "2019", 8.4),
                vod(4, "Ghosted 4K 2023", "2023"),
                vod(5, "Defending Jacob", "2020"),
                vod(6, "Marvel's The Avengers", "2012", 7.5),
                vod(7, "Fantastic Four", "2015"), // wrong year remake
                vod(8, "Fantastic Four 2005", "2005"),
                vod(9, "Ghosted Love Story", "2023"),
            ),
        )
        val index = CatalogQuery.buildTitleIndex(catalog)
        val entries = listOf(
            FilmographyEntry("The Avengers", 2012, "Q182218"),
            FilmographyEntry("Captain America: The First Avenger", 2011, "Q275120"),
            FilmographyEntry("Avengers: Endgame", 2019, "Q23781155"),
            FilmographyEntry("Ghosted", 2023),
            FilmographyEntry("Fantastic Four", 2005, "Q224130"),
            FilmographyEntry("Not In Catalog At All", 1999),
        )
        val matched = CatalogQuery.matchFilmography(entries, index, hideAdult = false)
        val ids = matched.map { it.id }.toSet()
        // Exact Avengers (id 1) preferred over Marvel's variant (id 6);
        // 2005 Fantastic Four chosen over the 2015 remake; Ghosted does
        // not swallow "Ghosted Love Story".
        assertEquals(setOf("1", "2", "3", "4", "8"), ids)
        // Sorted newest first.
        assertEquals("4", matched.first().id)
    }

    @Test
    fun `fuzzy title match handles studio prefix and misspelling`() {
        val catalog = Catalog(
            vod = listOf(
                vod(1, "Marvel's The Avengers", "2012"),
                vod(2, "Avengers: Age of Ultron", "2015"),
            ),
        )
        val index = CatalogQuery.buildTitleIndex(catalog)
        assertEquals(
            "1",
            index.match(FilmographyEntry("The Avengers", 2012), false)?.id,
        )
        assertEquals(
            "2",
            index.match(FilmographyEntry("Avengers: Age of Ultron", 2015), false)?.id,
        )
        assertNull(index.match(FilmographyEntry("Thor", 2011), false))
    }

    @Test
    fun `merge actor titles dedupes and sorts newest first`() {
        val local = listOf(vod(4, "Ghosted 4K 2023", "2023"), vod(5, "Defending Jacob", "2020"))
        val external = listOf(vod(4, "Ghosted 4K 2023", "2023"), vod(1, "The Avengers", "2012"))
        val merged = CatalogQuery.mergeActorTitles(local, external)
        assertEquals(listOf("4", "5", "1"), merged.map { it.id })
    }

    @Test
    fun `chris evans wikidata search prefers actor over author`() {
        // Trimmed REAL wbsearchentities response (verified live 2026-12-08).
        val search = JsonUtil.json.parseToJsonElement(
            """{"search":[
              {"id":"Q108329853","label":"Chris Evans","description":"author"},
              {"id":"Q178348","label":"Chris Evans","description":"American actor (born 1981)"},
              {"id":"Q303577","label":"Chris Evans","description":"British politician (born 1977)"}
            ]}"""
        ) as JsonObject
        assertEquals("Q178348", PersonPhoto.parseWikidataQid(search, "Chris Evans"))
        val entity = JsonUtil.json.parseToJsonElement(
            """{"entities":{"Q178348":{"claims":{"P18":[
              {"mainsnak":{"datavalue":{"value":"Chris Evans Red 2024.jpg"}}}
            ]}}}}"""
        ) as JsonObject
        assertEquals(
            "Chris Evans Red 2024.jpg",
            PersonPhoto.parseWikidataImageFile(entity, "Q178348"),
        )
    }

    @Test
    fun `wikipedia disambiguation summary yields no photo`() {
        // Chris Evans REST summary is a disambiguation page: no thumbnail.
        val root = JsonUtil.json.parseToJsonElement(
            """{"type":"disambiguation","title":"Chris Evans"}"""
        ) as JsonObject
        assertEquals("", PersonPhoto.parseSummaryThumb(root))
    }

    @Test
    fun `sparql filmography uses sitelink when label is raw qid`() {
        // Trimmed REAL SPARQL shape for Q178348 (verified live).
        val root = JsonUtil.json.parseToJsonElement(
            """{"results":{"bindings":[
              {"film":{"value":"http://www.wikidata.org/entity/Q182218"},
               "filmLabel":{"value":"Q182218"},"year":{"value":"2012"},
               "article":{"value":"https://en.wikipedia.org/wiki/The_Avengers_(2012_film)"}},
              {"film":{"value":"http://www.wikidata.org/entity/Q275120"},
               "filmLabel":{"value":"Q275120"},"year":{"value":"2011"},
               "article":{"value":"https://en.wikipedia.org/wiki/Captain_America:_The_First_Avenger"}},
              {"film":{"value":"http://www.wikidata.org/entity/Q23781155"},
               "filmLabel":{"value":"Avengers: Endgame"},"year":{"value":"2019"},
               "article":{"value":"https://en.wikipedia.org/wiki/Avengers:_Endgame"}},
              {"film":{"value":"http://www.wikidata.org/entity/Q28003182"},
               "filmLabel":{"value":"Captain America: Civil War final poster"},
               "year":{"value":"2016"}},
              {"film":{"value":"http://www.wikidata.org/entity/Q182218"},
               "filmLabel":{"value":"Q182218"},"year":{"value":"2012"},
               "article":{"value":"https://en.wikipedia.org/wiki/The_Avengers_(2012_film)"}}
            ]}}"""
        ) as JsonObject
        val entries = PersonPhoto.parseSparqlFilmography(root)
        assertEquals(3, entries.size)
        assertTrue(entries.any { it.title == "The Avengers" && it.year == 2012 })
        assertTrue(
            entries.any {
                it.title == "Captain America: The First Avenger" && it.year == 2011
            }
        )
        assertTrue(entries.any { it.title == "Avengers: Endgame" && it.year == 2019 })
        assertEquals(
            "The Avengers",
            PersonPhoto.sitelinkTitle(
                "https://en.wikipedia.org/wiki/The_Avengers_(2012_film)"
            ),
        )
        assertEquals(
            "Ant-Man",
            PersonPhoto.sitelinkTitle("https://en.wikipedia.org/wiki/Ant-Man_(film)"),
        )
    }
}
