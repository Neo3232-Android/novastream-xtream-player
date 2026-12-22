package com.neo.novastream

import com.neo.novastream.data.Category
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.Discovery
import com.neo.novastream.data.DiscoveryRow
import com.neo.novastream.data.DiscoveryRowConfig
import com.neo.novastream.data.DiscoveryRowKind
import com.neo.novastream.data.ExplainedItem
import com.neo.novastream.data.MediumLater
import com.neo.novastream.data.SeedSource
import com.neo.novastream.data.StreamItem
import com.neo.novastream.data.Taste
import com.neo.novastream.data.TasteSeed
import com.neo.novastream.data.TasteSignal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Item 9 discovery rows: seed budgets/recency, type-scoped
 *  categories, distinct Because rows, taste/franchise/actor/
 *  director rows, cross-row dedupe + minimums, franchise
 *  exclusion from similar, hidden/not-for-me helpers. */
class DiscoveryRowsTest {

    private fun item(
        id: String,
        name: String,
        type: ContentType = ContentType.VOD,
        genre: String = "",
        cast: String = "",
        director: String = "",
        categoryId: String = "1",
        release: String = "",
        added: Long = 0L,
    ) = StreamItem(
        id = id, name = name, type = type, genre = genre, cast = cast,
        director = director, categoryId = categoryId,
        releaseDate = release, added = added,
    )

    private fun seed(
        name: String,
        source: SeedSource,
        genre: String = "",
        cast: String = "",
        director: String = "",
        categoryId: String = "1",
        type: ContentType = ContentType.VOD,
        weight: Double = 3.0,
        itemKey: String = "",
        seedAtMs: Long = 0L,
    ) = TasteSeed(
        name = name, type = type, genre = genre, cast = cast,
        director = director, categoryId = categoryId, weight = weight,
        reasonPrefix = if (source == SeedSource.LIKED) {
            "Because you liked"
        } else {
            "Because you watched"
        },
        itemKey = itemKey, seedAtMs = seedAtMs, source = source,
    )

    // -------------------------------------------------- seed budgets

    @Test
    fun budgetMergesDuplicatesCapsPerSourceAndDecays() {
        val now = 1_800_000_000_000L
        val day = 86_400_000L
        val liked = seed(
            "Dune", SeedSource.LIKED, genre = "Science Fiction",
            itemKey = "VOD_1", seedAtMs = now,
        )
        // Same title watched too, with cast the liked snapshot
        // lacks: one merged seed, liked wins, metadata filled.
        val watchedSame = seed(
            "Dune", SeedSource.WATCHED, cast = "Timothee Chalamet",
            weight = 1.0, itemKey = "VOD_1", seedAtMs = now,
        )
        val oldWatched = seed(
            "Old Binge", SeedSource.WATCHED, weight = 1.0,
            itemKey = "VOD_2", seedAtMs = now - 180 * day,
        )
        val recentWatched = seed(
            "Recent Watch", SeedSource.WATCHED, weight = 1.0,
            itemKey = "VOD_3", seedAtMs = now - day,
        )
        val budgeted = Discovery.budgetSeeds(
            listOf(watchedSame, oldWatched, liked, recentWatched),
            nowMs = now,
        )
        assertEquals(3, budgeted.size)
        assertEquals("Dune", budgeted.first().name)
        assertEquals(SeedSource.LIKED, budgeted.first().source)
        assertEquals("Timothee Chalamet", budgeted.first().cast)
        // Recent watched outranks the 180-day-old binge.
        assertEquals(
            listOf("Dune", "Recent Watch", "Old Binge"),
            budgeted.map { it.name },
        )
        // Decay floors: liked never below 55%, watched 25%.
        val ancientLiked = Discovery.effectiveSeedWeight(
            seed(
                "Ancient", SeedSource.LIKED, weight = 2.0,
                seedAtMs = now - 3650 * day,
            ),
            now,
        )
        assertTrue(ancientLiked in 1.09..1.11)
        val ancientWatched = Discovery.effectiveSeedWeight(
            seed(
                "Ancient", SeedSource.WATCHED, weight = 2.0,
                seedAtMs = now - 3650 * day,
            ),
            now,
        )
        assertTrue(ancientWatched in 0.49..0.51)
        // Unknown timestamp never decays; future never boosts.
        assertEquals(
            2.0,
            Discovery.effectiveSeedWeight(
                seed("No Date", SeedSource.WATCHED, weight = 2.0), now,
            ),
            0.0,
        )
        assertEquals(
            2.0,
            Discovery.effectiveSeedWeight(
                seed(
                    "Future", SeedSource.WATCHED, weight = 2.0,
                    seedAtMs = now + 30 * day,
                ),
                now,
            ),
            0.0,
        )
        // Per-source caps: history cannot crowd out liked.
        val many = (1..20).map {
            seed(
                "Watched $it", SeedSource.WATCHED, weight = 1.0,
                itemKey = "VOD_w$it",
            )
        } + (1..5).map {
            seed("Liked $it", SeedSource.LIKED, itemKey = "VOD_l$it")
        }
        val capped = Discovery.budgetSeeds(many, nowMs = now)
        assertEquals(5, capped.count { it.source == SeedSource.LIKED })
        assertEquals(18, capped.count { it.source == SeedSource.WATCHED })
    }

    // ------------------------------------------- type-scoped categories

    @Test
    fun categoryMatchIsTypeScoped() {
        // Seed has only a category signal: Movies "1" must not
        // pull in Series "1" (Xtream ids repeat across types).
        val liked = seed(
            "Category Seed", SeedSource.LIKED, categoryId = "1",
            itemKey = "VOD_99",
        )
        val pool = listOf(
            item("1", "Same Category Movie", categoryId = "1"),
            item(
                "2", "Same Id Show", ContentType.SERIES,
                categoryId = "1",
            ),
            item("3", "Other Category Movie", categoryId = "2"),
        )
        val recs = Discovery.recommendationsExplained(
            positiveSeeds = listOf(liked), pool = pool,
        )
        assertEquals(listOf("Same Category Movie"), recs.map { it.item.name })

        // Scoped name map beats a legacy id-only entry.
        val names = Discovery.categoryNamesByType(
            listOf(
                Category("1", "EN | Action Movies", ContentType.VOD),
                Category("1", "EN | Drama Shows", ContentType.SERIES),
            ),
        ) + ("1" to "Legacy")
        assertEquals(
            "EN | Action Movies",
            Discovery.categoryNameFor(names, pool[0]),
        )
        assertEquals(
            "EN | Drama Shows",
            Discovery.categoryNameFor(names, pool[1]),
        )
        // Browse genre filter reads the scoped category name.
        val action = Discovery.browseList(
            pool, null, "", com.neo.novastream.data.SortMode.NAME,
            hideAdult = false,
            filters = Discovery.BrowseFilters(genre = "Action"),
            categoryNames = names,
        )
        assertEquals(
            listOf("Same Category Movie"), action.items.map { it.name },
        )
    }

    @Test
    fun negativeSeedCancelsPositiveAndSeedTitleExcluded() {
        val liked = seed(
            "Dune", SeedSource.LIKED, genre = "Science Fiction",
            itemKey = "VOD_1",
        )
        val pool = listOf(
            item("1", "Dune", genre = "Science Fiction"),
            item("2", "Arrival", genre = "Science Fiction"),
        )
        // Seed title itself never recommended back.
        val recs = Discovery.recommendationsExplained(
            positiveSeeds = listOf(liked), pool = pool,
        )
        assertEquals(listOf("Arrival"), recs.map { it.item.name })
        // Newer Not-for-me on the same title kills the seed.
        val cancelled = Discovery.recommendationsExplained(
            positiveSeeds = listOf(liked),
            negativeSeeds = listOf(
                seed(
                    "Dune", SeedSource.OTHER, genre = "Science Fiction",
                    itemKey = "VOD_1",
                ),
            ),
            pool = pool,
        )
        assertTrue(cancelled.isEmpty())
    }

    // ------------------------------------------------- discovery rows

    private fun rowPool(): List<StreamItem> {
        val pool = ArrayList<StreamItem>()
        // Sci-fi titles for the liked row + genre row surplus.
        for (i in 1..10) {
            pool += item(
                "sf$i", "Sci Fi Film $i", genre = "Science Fiction",
                added = 100L + i,
            )
        }
        // Timothee titles outside sci-fi for the actor row.
        for (i in 1..10) {
            pool += item(
                "tc$i", "Timothee Drama $i", genre = "Drama",
                cast = "Timothee Chalamet", added = 200L + i,
            )
        }
        // Denis titles outside sci-fi for the director row.
        for (i in 1..10) {
            pool += item(
                "dv$i", "Denis Thriller $i", genre = "Thriller",
                director = "Denis Villeneuve", added = 300L + i,
            )
        }
        // Crime titles for the watched row.
        for (i in 1..10) {
            pool += item(
                "cr$i", "Crime Film $i", genre = "Crime",
                cast = "Al Pacino", added = 400L + i,
            )
        }
        // Taste-excluded titles that would otherwise qualify.
        pool += item(
            "hidden", "Hidden Sci Fi", genre = "Science Fiction",
            added = 999,
        )
        pool += item(
            "nfm", "Not For Me Crime", genre = "Crime", added = 998,
        )
        return pool
    }

    @Test
    fun discoveryRowsDistinctSeedTasteActorDirectorGenre() {
        val liked = seed(
            "Dune", SeedSource.LIKED, genre = "Science Fiction",
            cast = "Timothee Chalamet", director = "Denis Villeneuve",
            itemKey = "VOD_dune",
        )
        val watched = seed(
            "Heat", SeedSource.WATCHED, genre = "Crime",
            cast = "Al Pacino", weight = 1.0, itemKey = "VOD_heat",
        )
        val rows = Discovery.discoveryRows(
            positiveSeeds = listOf(liked, watched),
            pool = rowPool(),
            tasteByKey = mapOf(
                "VOD_hidden" to TasteSignal.HIDDEN,
                "VOD_nfm" to TasteSignal.NOT_FOR_ME,
            ),
            config = DiscoveryRowConfig(
                itemsPerRow = 6, minItemsPerRow = 4,
            ),
        )
        val kinds = rows.map { it.kind }
        assertTrue(DiscoveryRowKind.BECAUSE_LIKED in kinds)
        assertTrue(DiscoveryRowKind.BECAUSE_WATCHED in kinds)
        assertTrue(DiscoveryRowKind.ACTOR in kinds)
        assertTrue(DiscoveryRowKind.DIRECTOR in kinds)
        assertTrue(DiscoveryRowKind.TASTE_GENRE in kinds)
        assertEquals(
            "Because you liked Dune",
            rows.first { it.kind == DiscoveryRowKind.BECAUSE_LIKED }.title,
        )
        assertEquals(
            "Because you watched Heat",
            rows.first { it.kind == DiscoveryRowKind.BECAUSE_WATCHED }.title,
        )
        assertEquals(
            "Starring Timothee Chalamet",
            rows.first { it.kind == DiscoveryRowKind.ACTOR }.title,
        )
        assertEquals(
            "Directed by Denis Villeneuve",
            rows.first { it.kind == DiscoveryRowKind.DIRECTOR }.title,
        )
        // Minimums honoured, reasons present, taste excluded.
        assertTrue(rows.all { it.items.size >= 4 })
        assertTrue(rows.all { row ->
            row.items.all { it.reason.isNotBlank() }
        })
        val allNames = rows.flatMap { row -> row.items.map { it.item.name } }
        assertFalse("Hidden Sci Fi" in allNames)
        assertFalse("Not For Me Crime" in allNames)
        // Cross-row dedupe: no title in two rows.
        assertEquals(allNames.size, allNames.distinct().size)
        // Display order: liked before watched before actor…
        assertEquals(
            kinds.sortedBy { it.ordinal }, kinds,
        )
    }

    @Test
    fun discoveryRowsDropThinRowsAndTwinFranchiseSeeds() {
        val liked = seed(
            "Dune", SeedSource.LIKED, genre = "Science Fiction",
            itemKey = "VOD_1",
        )
        val likedSequel = seed(
            "Dune: Part Two", SeedSource.LIKED,
            genre = "Science Fiction", weight = 2.9, itemKey = "VOD_2",
        )
        val pool = (1..3).map {
            item("sf$it", "Sci Fi $it", genre = "Science Fiction")
        }
        // Only 3 matching titles, minimum 6: no thin rows.
        val thin = Discovery.discoveryRows(
            positiveSeeds = listOf(liked, likedSequel), pool = pool,
        )
        assertTrue(thin.isEmpty())
        // With a low minimum, twin franchise seeds make ONE row.
        val rows = Discovery.discoveryRows(
            positiveSeeds = listOf(liked, likedSequel), pool = pool,
            config = DiscoveryRowConfig(
                itemsPerRow = 6, minItemsPerRow = 2,
                includeGenreRow = false, includeActorRow = false,
                includeDirectorRow = false,
            ),
        )
        assertEquals(1, rows.size)
        assertEquals("Because you liked Dune", rows.single().title)
    }

    @Test
    fun franchiseRowClaimsSiblingsOutOfBecauseRow() {
        val liked = seed(
            "John Wick", SeedSource.LIKED, genre = "Action",
            cast = "Keanu Reeves", itemKey = "VOD_jw1",
        )
        val chapter2 = item(
            "jw2", "John Wick: Chapter 2", genre = "Action",
            cast = "Keanu Reeves", release = "2017", added = 500,
        )
        val chapter3 = item(
            "jw3", "John Wick: Chapter 3", genre = "Action",
            cast = "Keanu Reeves", release = "2019", added = 501,
        )
        val pool = listOf(chapter2, chapter3) + (1..8).map {
            item(
                "ac$it", "Action Film $it", genre = "Action",
                added = 100L + it,
            )
        }
        val rows = Discovery.discoveryRows(
            positiveSeeds = listOf(liked),
            pool = pool,
            franchiseSeedItem = item(
                "jw1", "John Wick", genre = "Action", release = "2014",
            ),
            franchiseItems = listOf(chapter2, chapter3),
            config = DiscoveryRowConfig(
                itemsPerRow = 6, minItemsPerRow = 4,
                includeGenreRow = false, includeActorRow = false,
                includeDirectorRow = false,
            ),
        )
        val franchise = rows.first {
            it.kind == DiscoveryRowKind.FRANCHISE
        }
        assertEquals(
            listOf("John Wick: Chapter 2", "John Wick: Chapter 3"),
            franchise.items.map { it.item.name },
        )
        val because = rows.first {
            it.kind == DiscoveryRowKind.BECAUSE_LIKED
        }
        assertTrue(because.items.none {
            it.item.name.startsWith("John Wick")
        })
    }

    @Test
    fun assembleRowsAlreadyShownMinAndRemakes() {
        fun row(id: String, vararg items: StreamItem) = DiscoveryRow(
            id = id, kind = DiscoveryRowKind.TASTE_GENRE, title = id,
            items = items.map { ExplainedItem(it, "reason") },
        )
        val dune2021 = item("1", "Dune FHD", release = "2021")
        val dune20214k = item("2", "Dune 4K", release = "2021")
        val dune1984 = item("3", "Dune", release = "1984")
        val shown = item("9", "Already Shown", release = "2020")
        val fillers = (10..15).map { item("$it", "Filler $it") }
        val rows = Discovery.assembleRows(
            listOf(
                row(
                    "a", dune2021, dune20214k, dune1984, shown,
                    *fillers.toTypedArray(),
                ),
                // Second row loses everything to the first: dropped.
                row("b", dune2021, shown),
            ),
            minItemsPerRow = 4, itemsPerRow = 18,
            alreadyShown = listOf(shown),
        )
        assertEquals(1, rows.size)
        val names = rows.single().items.map { it.item.name }
        // Quality copy collapsed to FHD, remake kept, shown gone.
        assertEquals(1, names.count { it == "Dune FHD" })
        assertFalse("Dune 4K" in names)
        assertTrue("Dune" in names)
        assertFalse("Already Shown" in names)
    }

    // -------------------------------------- franchise out of similar

    @Test
    fun similarExcludesFranchiseSiblingsAndKeys() {
        val dune2 = item(
            "1", "Dune: Part Two", genre = "Science Fiction",
            release = "2024",
        )
        val pool = listOf(
            dune2,
            item("2", "Dune", genre = "Science Fiction", release = "2021"),
            item(
                "3", "Dune: Prophecy", ContentType.SERIES,
                genre = "Science Fiction", release = "2024",
            ),
            item("4", "Arrival", genre = "Science Fiction", release = "2016"),
            item(
                "5", "Interstellar", genre = "Science Fiction",
                release = "2014",
            ),
        )
        val siblings = Discovery.similarExplained(
            dune2, pool, excludeFranchiseSiblings = true,
        )
        assertTrue(siblings.none { it.item.name == "Dune" })
        assertTrue(siblings.any { it.item.name == "Arrival" })
        val byKeys = Discovery.similarExplained(
            dune2, pool, franchiseKeys = setOf("VOD_2"),
        )
        assertTrue(byKeys.none { it.item.id == "2" })
        // Sibling predicate: generic word + other word is not one.
        assertFalse(MediumLater.isFranchiseSibling("Fast X", "Fast Charlie"))
        assertTrue(MediumLater.isFranchiseSibling("Fast X", "Fast Five"))
        assertTrue(
            MediumLater.isFranchiseSibling(
                "John Wick", "John Wick: Chapter 4",
            ),
        )
        assertFalse(MediumLater.isFranchiseSibling("Heat", "Heatwave"))
    }

    @Test
    fun franchiseKeysExpandToQualityCopies() {
        val heat = item("1", "John Wick", release = "2014")
        val pool = listOf(
            heat,
            item("2", "John Wick: Chapter 2 FHD", release = "2017"),
            item("3", "John Wick: Chapter 2 4K", release = "2017"),
            item("4", "John Carter", release = "2012"),
        )
        val keys = MediumLater.franchiseKeys(heat, pool)
        assertEquals(setOf("VOD_2", "VOD_3"), keys)
    }

    // ------------------------------------------------ taste helpers

    @Test
    fun tasteFilterHelpers() {
        val items = listOf(
            item("1", "Liked One"), item("2", "Hidden One"),
            item("3", "Not For Me One"), item("4", "Plain One"),
        )
        val byKey = mapOf(
            "VOD_1" to TasteSignal.LIKE,
            "VOD_2" to TasteSignal.HIDDEN,
            "VOD_3" to TasteSignal.NOT_FOR_ME,
        )
        assertEquals(
            listOf("Liked One", "Plain One"),
            Taste.filterItems(items, byKey).map { it.name },
        )
        assertEquals(
            listOf("Liked One", "Not For Me One", "Plain One"),
            Taste.filterItems(items, byKey, dropNotForMe = false)
                .map { it.name },
        )
        assertTrue(Taste.isExcluded(items[1], byKey))
        assertTrue(Taste.isExcluded(items[2], byKey))
        assertFalse(Taste.isExcluded(items[0], byKey))
        val explained = items.map { ExplainedItem(it, "r") }
        assertEquals(
            2, Taste.filterExplained(explained, byKey).size,
        )
    }

    @Test
    fun top10KeepsRemakesCollapsesCopies() {
        val featured = listOf(
            item("1", "Dune FHD", release = "2021"),
            item("2", "Dune 4K", release = "2021"),
            item("3", "Dune", release = "1984"),
            item(
                "4", "Dune", ContentType.SERIES, release = "2021",
            ),
        )
        assertEquals(
            listOf("1", "3", "4"),
            MediumLater.top10(featured, emptyList()).map { it.id },
        )
    }
}
