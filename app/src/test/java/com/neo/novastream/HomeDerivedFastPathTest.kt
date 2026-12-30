package com.neo.novastream

import com.neo.novastream.data.AdultFilter
import com.neo.novastream.data.CatalogQuery
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Home derivation fast paths (v1.2.385): ASCII personKey,
 * manual AdultFilter tokens, manual yearOf scans must keep
 * exact semantics — home_derived was 3327ms in Mohammed's
 * v1.2.384 diagnostics.
 */
class HomeDerivedFastPathTest {

    @Test
    fun `title key ascii folding unchanged`() {
        assertEquals(
            CatalogQuery.titleKey("The Dark Knight"),
            CatalogQuery.titleKey("the  dark-knight!"),
        )
        assertEquals(
            CatalogQuery.titleKey("Abd Allah"),
            CatalogQuery.titleKey("abd  allah"),
        )
        assertEquals(
            CatalogQuery.titleKey("Spider-Man 2"),
            CatalogQuery.titleKey("SPIDER MAN 2"),
        )
        // Non-ASCII path still folds Arabic variants.
        assertEquals(
            CatalogQuery.titleKey("أحمد"),
            CatalogQuery.titleKey("احمد"),
        )
    }

    @Test
    fun `year of name manual scan unchanged`() {
        assertEquals(2019, CatalogQuery.yearOfName("1917 (2019)"))
        assertEquals(2024, CatalogQuery.yearOfName("Dune Part Two 2024"))
        assertEquals(
            2024,
            CatalogQuery.yearOfName("Movie 2024 FHD"),
        )
        assertEquals(
            null,
            CatalogQuery.yearOfName("Movie 2024 Returns"),
        )
        assertEquals(null, CatalogQuery.yearOfName("2024"))
        assertEquals(
            1999,
            CatalogQuery.yearOfName("The Matrix [1999]"),
        )
        assertEquals(null, CatalogQuery.yearOfName("No Year Here"))
    }

    @Test
    fun `adult filter manual tokens unchanged`() {
        assertTrue(AdultFilter.isAdult("XXX Movie"))
        assertFalse(AdultFilter.isAdult("The Dark Knight"))
        assertFalse(AdultFilter.isAdult("Sex Education"))
        assertTrue(AdultFilter.isAdult("Adult Channel"))
    }
}
