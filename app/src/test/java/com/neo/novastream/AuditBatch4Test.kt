package com.neo.novastream

import com.neo.novastream.data.CanonicalId
import com.neo.novastream.data.CatalogQuery
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.Discovery
import com.neo.novastream.data.StreamItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AuditBatch4Test {
    private fun item(
        id: String,
        name: String,
        canonicalId: String = "",
        type: ContentType = ContentType.VOD,
    ) = StreamItem(id = id, name = name, type = type, canonicalId = canonicalId)

    @Test fun canonicalParsing() {
        assertEquals("imdb:tt0903747", CanonicalId.fromImdb("tt0903747"))
        assertEquals(
            "imdb:tt0903747",
            CanonicalId.fromImdb("https://www.imdb.com/title/tt0903747/"),
        )
        assertEquals("tmdb:movie:1396", CanonicalId.fromTmdb("1396", ContentType.VOD))
        assertEquals("tmdb:tv:1396", CanonicalId.fromTmdb("01396", ContentType.SERIES))
        assertEquals("", CanonicalId.fromTmdb("0", ContentType.VOD))
        assertEquals(
            "imdb:tt0903747",
            CanonicalId.fromFields(
                mapOf("tmdb_id" to "1396", "imdb_id" to "tt0903747"),
                ContentType.SERIES,
            ),
        )
    }

    @Test fun arabicEnglishCopiesCollapseByCanonical() {
        val english = item("1", "Breaking Bad FHD", "imdb:tt0903747", ContentType.SERIES)
        val arabic = item("2", "بريكنج باد 4K", "imdb:tt0903747", ContentType.SERIES)
        val deduped = CatalogQuery.dedupeByTitle(listOf(arabic, english))
        assertEquals(1, deduped.size)
        assertEquals("1", deduped[0].id) // FHD kept over 4K
        val groups = Discovery.groupVersions(listOf(arabic, english))
        assertEquals(1, groups.size)
        assertEquals(2, groups[0].versions.size)
    }

    @Test fun remakesWithDifferentCanonicalStaySeparate() {
        val a = item("1", "Dune 2021 FHD", "imdb:tt1160419")
        val b = item("2", "Dune 2021 HD", "imdb:tt0087182")
        assertEquals(2, CatalogQuery.dedupeByTitle(listOf(a, b)).size)
        assertEquals(false, CanonicalId.sameTitle(a, b))
        assertNull(CanonicalId.sameTitle(a, item("3", "Dune")))
    }

    @Test fun canonicalTwinWithoutIdStillCollapses() {
        val withId = item("1", "Dune FHD", "imdb:tt1160419")
        val without = item("2", "Dune 4K")
        val deduped = CatalogQuery.dedupeByTitle(listOf(without, withId))
        assertEquals(1, deduped.size)
        assertTrue(CanonicalId.isValid(deduped[0].canonicalId))
        assertFalse(CanonicalId.isValid(""))
    }
}
