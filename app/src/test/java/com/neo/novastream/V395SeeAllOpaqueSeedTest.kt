package com.neo.novastream

import com.neo.novastream.data.CanonicalId
import com.neo.novastream.data.CatalogQuery
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.Discovery
import com.neo.novastream.data.ImdbRatings
import com.neo.novastream.data.StreamItem
import com.neo.novastream.data.TasteSeed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Mohammed v1.2.394 screenshots: transparent See All,
 * duplicate Rings, seed inside Because-you-liked. */
class V395SeeAllOpaqueSeedTest {
    private val rings =
        "The Lord of the Rings: The Rings of Power"

    private fun ringsCopy(
        id: String,
        canonicalId: String,
        year: String,
        genre: String,
        icon: String,
        name: String = rings,
    ) = StreamItem(
        id = id, name = name, genre = genre, icon = icon,
        categoryId = "1", type = ContentType.SERIES,
        releaseDate = year, canonicalId = canonicalId,
        cast = "Morfydd Clark, Robert Aramayo",
    )

    @Test fun crossNamespaceCanonicalIdsAreIncomparable() {
        val a = ringsCopy(
            "1", "tmdb:tv:84773", "2022-09-01",
            "Action & Adventure, Drama", "https://a/rings.jpg",
        )
        val b = ringsCopy(
            "2", "imdb:tt7631058", "2024-08-29",
            "Drama / Action", "https://b/other.jpg",
        )
        assertNull(CanonicalId.sameTitle(a, b))
    }

    @Test fun seeAllCollapsesActualRingsProviderCopies() {
        val a = ringsCopy(
            "1", "tmdb:tv:84773", "2022-09-01",
            "Action & Adventure, Drama", "https://a/rings.jpg",
        )
        val b = ringsCopy(
            "2", "imdb:tt7631058", "2024-08-29",
            "Drama / Action", "https://b/other.jpg",
        )
        val arabic = ringsCopy(
            "3", "", "2024-08-29", "Action",
            "https://c/rings.jpg", "$rings مدبلج",
        )
        listOf(a, b, arabic).forEach {
            ImdbRatings.resolved[ImdbRatings.cacheKey(it)] =
                "6.8|tt7631058"
        }
        try {
            val deduped = CatalogQuery.dedupeSeeAll(
                listOf(a, b, arabic),
            )
            assertEquals(1, deduped.size)
        } finally {
            listOf(a, b, arabic).forEach {
                ImdbRatings.resolved.remove(
                    ImdbRatings.cacheKey(it),
                )
            }
        }
    }

    @Test fun homeDiscoveryExcludesSeedProviderCopies() {
        val seed = TasteSeed(
            name = rings, type = ContentType.SERIES,
            genre = "Action & Adventure, Drama",
            cast = "Morfydd Clark", categoryId = "1",
            weight = 3.0, reasonPrefix = "Because you liked",
            itemKey = "SERIES_1",
        )
        val similar = (10..25).map { id ->
            StreamItem(
                id = "$id", name = "Similar Show $id",
                genre = "Action & Adventure, Drama",
                cast = "Morfydd Clark", categoryId = "1",
                type = ContentType.SERIES,
            )
        }
        val pool = listOf(
            ringsCopy(
                "1", "tmdb:tv:84773", "2022-09-01",
                "Action & Adventure, Drama",
                "https://a/rings.jpg",
            ),
            ringsCopy(
                "2", "imdb:tt7631058", "2024-08-29",
                "Drama / Action", "https://b/other.jpg",
            ),
            ringsCopy(
                "3", "", "2024-08-29", "Action",
                "https://c/rings.jpg", "$rings مدبلج",
            ),
        ) + similar
        val result = Discovery.homeDiscovery(
            positiveSeeds = listOf(seed),
            pool = pool,
            nowMs = 1_700_000_000_000L,
        )
        assertTrue(result.recommendations.isNotEmpty())
        assertTrue(result.recommendations.none {
            CatalogQuery.visibleTitleKey(it.item.name) ==
                CatalogQuery.visibleTitleKey(rings)
        })
        assertTrue(result.personalizedRows.all { (_, items) ->
            items.none {
                CatalogQuery.visibleTitleKey(it.item.name) ==
                    CatalogQuery.visibleTitleKey(rings)
            }
        })
    }

    @Test fun visibleTitleKeyKeepsRealWords() {
        assertEquals("family guy",
            CatalogQuery.visibleTitleKey("Family Guy"))
        assertEquals("english patient",
            CatalogQuery.visibleTitleKey("The English Patient"))
        assertEquals(CatalogQuery.visibleTitleKey(rings),
            CatalogQuery.visibleTitleKey("$rings Arabic Dubbed"))
    }

    @Test fun seeAllKeepsRemakesWithDifferentEvidence() {
        fun dune(id: String, year: String, icon: String,
                 genre: String) = StreamItem(
            id = id, name = "Dune", genre = genre, icon = icon,
            categoryId = "1", type = ContentType.VOD,
            releaseDate = year, cast = if (id == "1") "Kyle MacLachlan" else "Timothee Chalamet",
        )
        val old = dune("1", "1984-12-14", "https://a/dune84.jpg",
            "Sci-Fi, Adventure")
        val new = dune("2", "2021-10-22", "https://b/dune21.jpg",
            "Sci-Fi, Adventure")
        // Same genre + same known rating used to collapse via
        // the self-match evidence scan.
        listOf(old, new).forEach {
            ImdbRatings.resolved[ImdbRatings.cacheKey(it)] =
                "8.0|tt${it.id}"
        }
        try {
            assertEquals(2,
                CatalogQuery.dedupeSeeAll(listOf(old, new)).size)
        } finally {
            listOf(old, new).forEach {
                ImdbRatings.resolved.remove(
                    ImdbRatings.cacheKey(it))
            }
        }
    }
}
