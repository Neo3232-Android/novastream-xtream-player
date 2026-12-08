package com.neo.novastream

import com.neo.novastream.data.Catalog
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.Featured
import com.neo.novastream.data.StreamItem
import org.junit.Assert.assertEquals
import org.junit.Test

class FeaturedTest {
    @Test fun parsesPopularAndMatchesCatalog() {
        val json = """{"metas":[{"name":"Extraction","releaseInfo":"2020"},
            {"name":"Breaking Bad","releaseInfo":"2008-2013"},
            {"name":"Obscure Not On Server","releaseInfo":"2024"}]}"""
        val popular = Featured.parseCatalog(json, isSeries = false)
        assertEquals(3, popular.size)
        assertEquals(2020, popular[0].year)
        val catalog = Catalog(
            vod = listOf(StreamItem(id = "1", name = "Extraction 2020 4K",
                type = ContentType.VOD, releaseDate = "2020")),
            series = listOf(StreamItem(id = "2", name = "Breaking Bad",
                type = ContentType.SERIES, releaseDate = "2008")),
        )
        val matched = Featured.match(
            popular.map { if (it.name == "Breaking Bad") it.copy(isSeries = true) else it },
            catalog, hideAdult = true, dayOfYear = 1,
        )
        assertEquals(listOf("1", "2"), matched.map { it.id })
    }
}
