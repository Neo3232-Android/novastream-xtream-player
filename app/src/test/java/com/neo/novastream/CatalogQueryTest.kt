package com.neo.novastream

import com.neo.novastream.ui.CatalogRouting

import com.neo.novastream.data.Catalog
import com.neo.novastream.data.Category
import com.neo.novastream.data.CatalogQuery
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.SortMode
import com.neo.novastream.data.StreamItem
import com.neo.novastream.data.TmdbRatings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Test

class CatalogQueryTest {

    @Test
    fun `percent ratings normalize to ten scale`() {
        assertEquals(6.7, CatalogQuery.normalizeRating(67.0), 0.001)
        assertEquals(10.0, CatalogQuery.normalizeRating(100.0), 0.001)
        assertEquals(10.0, CatalogQuery.normalizeRating(250.0), 0.001)
        assertEquals(7.3, CatalogQuery.normalizeRating(7.3), 0.001)
        assertEquals(0.0, CatalogQuery.normalizeRating(0.0), 0.001)
        assertEquals(0.0, CatalogQuery.normalizeRating(-5.0), 0.001)
        assertEquals(0.0, CatalogQuery.normalizeRating(Double.NaN), 0.001)
    }

    private fun item(id: Int, name: String, cat: String = "1", rating: Double = 0.0) =
        StreamItem(id = id.toString(), name = name, categoryId = cat,
            type = ContentType.VOD, rating = rating, added = id.toLong())

    @Test
    fun `filter and sort over a 60k catalog`() {
        val items = (1..60_000).map { i ->
            item(i, if (i % 1000 == 0) "Needle $i" else "Movie $i",
                cat = (i % 10).toString(), rating = (i % 100).toDouble())
        }
        val byName = CatalogQuery.filterAndSort(items, null, "", SortMode.NAME, false)
        assertEquals(60_000, byName.size)
        assertTrue(byName.first().name <= byName.last().name)

        // Rating sort uses known IMDb/TMDB ratings only (never server).
        val rated = listOf(
            item(1, "Alpha Film", rating = 55.0),
            item(2, "Beta Film", rating = 94.0),
            item(3, "Gamma Film", rating = 70.0),
        )
        rated.forEach {
            TmdbRatings.resolved[TmdbRatings.cacheKey(it)] =
                CatalogQuery.normalizeRating(it.rating).toString()
        }
        try {
            val byRating = CatalogQuery.filterAndSort(rated, null, "", SortMode.RATING, false)
            assertEquals(9.4, CatalogQuery.knownRating(byRating.first()), 0.001)
        } finally {
            rated.forEach { TmdbRatings.resolved.remove(TmdbRatings.cacheKey(it)) }
        }

        val needles = CatalogQuery.filterAndSort(items, null, "needle", SortMode.NAME, false)
        assertEquals(60, needles.size)

        val oneCat = CatalogQuery.filterAndSort(items, "3", "", SortMode.RECENT, false)
        assertEquals(6_000, oneCat.size)
        assertTrue(oneCat.all { it.categoryId == "3" })
        assertTrue(oneCat.first().added > oneCat.last().added)
    }

    @Test
    fun `adult items hidden when requested`() {
        val items = listOf(item(1, "Family Film"), item(2, "Adult XXX Channel"))
        assertEquals(1, CatalogQuery.filterAndSort(items, null, "", SortMode.NAME, true).size)
        assertEquals(2, CatalogQuery.filterAndSort(items, null, "", SortMode.NAME, false).size)
        assertEquals(1, CatalogQuery.search(items, "film", true).size)
    }

    @Test
    fun `hero picks top rated without full sort and counts respect adult filter`() {
        val vod = (1..5_000).map { item(it, "M$it", rating = (it % 97).toDouble()) }
        val catalog = Catalog(vod = vod, live = listOf(item(1, "Adult XXX")))
        vod.forEach {
            TmdbRatings.resolved[TmdbRatings.cacheKey(it)] =
                CatalogQuery.normalizeRating(it.rating).toString()
        }
        val hero = try {
            CatalogQuery.heroItems(catalog, hideAdult = true)
        } finally {
            vod.forEach { TmdbRatings.resolved.remove(TmdbRatings.cacheKey(it)) }
        }
        assertEquals(5, hero.size)
        assertEquals(Triple(0, 5_000, 0), CatalogQuery.visibleCounts(catalog, true))
        assertEquals(Triple(1, 5_000, 0), CatalogQuery.visibleCounts(catalog, false))
        assertEquals(5_001, CatalogQuery.itemIndex(catalog).size)
    }

    @Test
    fun `search filters by rating and year`() {
        val items = listOf(
            item(1, "Alpha 2024", rating = 85.0),
            item(2, "Alpha 2020", rating = 5.0),
            item(3, "Beta", rating = 9.0).copy(releaseDate = "2024-05-01"),
        )
        assertEquals(2024, CatalogQuery.yearOf(items[0]))
        assertEquals(2024, CatalogQuery.yearOf(items[2]))
        assertEquals(
            listOf("1"),
            CatalogQuery.searchFiltered(
                items, "alpha", false, minRating = 7.0,
                tmdbCache = items.associate {
                    TmdbRatings.cacheKey(it) to
                        CatalogQuery.normalizeRating(it.rating).toString()
                },
            )
                .map { it.id },
        )
        assertEquals(
            setOf("1", "3"),
            CatalogQuery.searchFiltered(items, "", false, year = 2024)
                .map { it.id }.toSet(),
        )
    }

    @Test
    fun `recently added and top rated rows`() {
        val vod = (1..100).map { item(it, "M$it", rating = (it % 50).toDouble()) }
        val catalog = Catalog(vod = vod)
        val recent = CatalogQuery.recentlyAdded(catalog, false, limit = 5)
        assertEquals(listOf("100", "99", "98", "97", "96"), recent.map { it.id })
        val tmdbCache = vod.associate {
            TmdbRatings.cacheKey(it) to
                CatalogQuery.normalizeRating(it.rating).toString()
        }
        val top = CatalogQuery.topRated(catalog, false, limit = 3, tmdbCache = tmdbCache)
        assertEquals(3, top.size)
        assertTrue(top.all { (tmdbCache[TmdbRatings.cacheKey(it)]?.toDouble() ?: 0.0) >= 4.7 })
    }

    @Test
    fun `similar titles prefer same category genre and cast`() {
        val base = item(1, "Base", cat = "7").copy(genre = "Action, Drama", cast = "Jane Doe")
        val pool = listOf(
            base,
            item(2, "Same Cat", cat = "7"),
            item(3, "Same Cast", cat = "9").copy(cast = "Jane Doe, John Roe"),
            item(4, "Unrelated", cat = "9").copy(genre = "Comedy"),
        )
        val similar = CatalogQuery.similar(base, pool)
        // v1.2.10: category alone (no genre/cast) is too weak to recommend
        assertEquals(listOf("3"), similar.map { it.id })
    }

    @Test
    fun `shuffle pick is seeded and respects type`() {
        val catalog = Catalog(
            vod = (1..50).map { item(it, "M$it") },
            live = listOf(item(1, "Channel").copy(type = ContentType.LIVE)),
        )
        val a = CatalogQuery.shufflePick(catalog, false, seed = 42)
        val b = CatalogQuery.shufflePick(catalog, false, seed = 42)
        assertNotNull(a)
        assertEquals(a?.id, b?.id)
        assertEquals(
            ContentType.LIVE,
            CatalogQuery.shufflePick(catalog, false, 1, ContentType.LIVE)?.type,
        )
        assertNull(CatalogQuery.shufflePick(Catalog(), false, 1))
        // Surprise Me (no type): movies/series only, never live.
        repeat(200) { seed ->
            val pick = CatalogQuery.shufflePick(catalog, false, seed.toLong())
            assertTrue(pick?.type != ContentType.LIVE)
        }
    }

    @Test
    fun `reminder trigger is five minutes before start`() {
        val startSec = 1_000_000L
        assertEquals(
            startSec * 1000 - 300_000,
            CatalogQuery.reminderTriggerMs(startSec, nowMs = 0),
        )
        assertNull(CatalogQuery.reminderTriggerMs(startSec, nowMs = startSec * 1000))
    }

    @Test
    fun `failover only with backup and once`() {
        assertTrue(CatalogQuery.shouldFailover(true, "http://backup", false))
        assertFalse(CatalogQuery.shouldFailover(true, "", false))
        assertFalse(CatalogQuery.shouldFailover(true, "http://backup", true))
        assertFalse(CatalogQuery.shouldFailover(false, "http://backup", false))
    }

    @Test
    fun `favorite groups toggle membership`() {
        val groups = listOf(
            com.neo.novastream.data.FavGroup("g1", "p1", "Kids"),
            com.neo.novastream.data.FavGroup("g2", "p1", "Sports", listOf("LIVE_1")),
        )
        val added = CatalogQuery.toggleGroupItem(groups, "g1", "VOD_9")
        assertEquals(listOf("VOD_9"), added[0].itemKeys)
        val removed = CatalogQuery.toggleGroupItem(added, "g1", "VOD_9")
        assertTrue(removed[0].itemKeys.isEmpty())
        assertEquals(listOf("LIVE_1"), removed[1].itemKeys)
    }

    @Test
    fun `my list all includes hearted and all group items deduped`() {
        val groups = listOf(
            com.neo.novastream.data.FavGroup("g1", "p1", "m", listOf("VOD_1", "SERIES_2")),
            com.neo.novastream.data.FavGroup("g2", "p1", "n", listOf("SERIES_2", "VOD_3")),
        )
        // Nothing hearted: All still shows the group titles.
        assertEquals(
            listOf("VOD_1", "SERIES_2", "VOD_3"),
            CatalogQuery.myListAllKeys(emptyList(), groups),
        )
        // Hearted first, duplicates across heart/groups removed.
        assertEquals(
            listOf("VOD_9", "VOD_1", "SERIES_2", "VOD_3"),
            CatalogQuery.myListAllKeys(listOf("VOD_9", "VOD_1"), groups),
        )
    }

    @Test
    fun `recommendations follow watch history taste and exclude watched`() {
        fun item(id: String, genre: String, type: com.neo.novastream.data.ContentType =
            com.neo.novastream.data.ContentType.VOD) =
            com.neo.novastream.data.StreamItem(
                id = id, name = "Title $id", type = type, genre = genre,
                rating = 7.0,
            )
        val history = listOf(
            item("h1", "Action / Thriller"),
            item("h2", "Action / Drama"),
        )
        val pool = listOf(
            item("h1", "Action / Thriller"), // already watched
            item("a1", "Action / Thriller"),
            item("a2", "Thriller / Action"),
            item("c1", "Comedy"),
            item("d1", "Drama"),
            item("l1", "Action", com.neo.novastream.data.ContentType.LIVE),
        )
        val recs = CatalogQuery.recommendations(history, pool)
        assertEquals(listOf("a1", "a2", "d1"), recs.map { it.id })
        assertTrue(CatalogQuery.recommendations(emptyList(), pool).isEmpty())
        assertEquals(
            listOf("a2", "d1"),
            CatalogQuery.recommendations(history, pool, excludeKeys = setOf("VOD_a1"))
                .map { it.id },
        )
    }

    @Test
    fun `search history dedupes and caps`() {
        var history = emptyList<String>()
        history = CatalogQuery.updatedSearchHistory(history, "Dune")
        history = CatalogQuery.updatedSearchHistory(history, "dune")
        history = CatalogQuery.updatedSearchHistory(history, "  ")
        assertEquals(listOf("dune"), history)
        repeat(20) { history = CatalogQuery.updatedSearchHistory(history, "q$it") }
        assertEquals(12, history.size)
        assertEquals("q19", history.first())
    }

    @Test
    fun `download speed math`() {
        assertEquals(1000L, CatalogQuery.downloadSpeedBps(0, 0, 1000, 1000))
        assertEquals(0L, CatalogQuery.downloadSpeedBps(1000, 1000, 500, 2000))
        assertEquals(0L, CatalogQuery.downloadSpeedBps(0, 1000, 1000, 1000))
    }

    @Test
    fun `auto refresh due logic for every option`() {
        val fetched = 1_000_000_000L
        val hour = 60L * 60 * 1000
        fun due(option: String, now: Long) = CatalogQuery.shouldFetchCatalog(
            hasCache = true, manualRefresh = false, profileEdited = false,
            autoRefreshOption = option, cacheFetchedAtMs = fetched, nowMs = now,
        )
        // Manual only: never auto
        assertFalse(due("Manual only", fetched + 365 * 24 * hour))
        // 12h
        assertFalse(due("Every 12 hours", fetched + 11 * hour))
        assertTrue(due("Every 12 hours", fetched + 12 * hour))
        // Daily
        assertFalse(due("Daily", fetched + 23 * hour))
        assertTrue(due("Daily", fetched + 24 * hour))
        // 3 days
        assertFalse(due("Every 3 days", fetched + 71 * hour))
        assertTrue(due("Every 3 days", fetched + 72 * hour))
        // Weekly
        assertFalse(due("Weekly", fetched + 6 * 24 * hour))
        assertTrue(due("Weekly", fetched + 7 * 24 * hour))
        // Manual / edit / no cache always fetch
        assertTrue(
            CatalogQuery.shouldFetchCatalog(
                hasCache = true, manualRefresh = true, profileEdited = false,
                autoRefreshOption = "Manual only",
                cacheFetchedAtMs = fetched, nowMs = fetched,
            )
        )
        assertTrue(
            CatalogQuery.shouldFetchCatalog(
                hasCache = false, manualRefresh = false, profileEdited = false,
                autoRefreshOption = "Manual only",
            )
        )
        assertEquals(
            fetched + 72 * hour,
            CatalogQuery.nextAutoRefreshAt("Every 3 days", fetched),
        )
        assertNull(CatalogQuery.nextAutoRefreshAt("Manual only", fetched))
    }

    @Test
    fun `refresh action prompts browsing never interrupts playback`() {
        val a = CatalogQuery.RefreshAction.LOADING_SCREEN
        val p = CatalogQuery.RefreshAction.PROMPT
        val d = CatalogQuery.RefreshAction.DEFER_UNTIL_PLAYER_EXIT
        val l = CatalogQuery.RefreshAction.DEFER_UNTIL_LATER
        val n = CatalogQuery.RefreshAction.NONE
        // Due while playing: defer, never prompt/refresh.
        assertEquals(d, CatalogQuery.refreshAction(due = true, watching = true, manual = false, atLaunch = false))
        // Due while browsing: prompt Refresh now / Later.
        assertEquals(p, CatalogQuery.refreshAction(due = true, watching = false, manual = false, atLaunch = false))
        // Later cooldown: no re-prompt yet.
        assertEquals(l, CatalogQuery.refreshAction(due = true, watching = false, manual = false, atLaunch = false, promptDeferred = true))
        assertEquals(a, CatalogQuery.refreshAction(due = true, watching = false, manual = false, atLaunch = true))
        assertEquals(a, CatalogQuery.refreshAction(due = false, watching = false, manual = true, atLaunch = false))
        assertEquals(n, CatalogQuery.refreshAction(due = false, watching = false, manual = false, atLaunch = true))
    }

    @Test
    fun `pip only when player open and playing, manual always in player`() {
        // Browse/home/settings minimize: never PiP.
        assertFalse(CatalogQuery.shouldAutoPip(false, false, true, false))
        assertFalse(CatalogQuery.shouldAutoPip(false, true, true, false))
        // Player + playing + enabled: PiP.
        assertTrue(CatalogQuery.shouldAutoPip(true, true, true, false))
        // Player paused/ended: no PiP.
        assertFalse(CatalogQuery.shouldAutoPip(true, false, true, false))
        // Setting off: no auto PiP. Already in PiP: no re-enter.
        assertFalse(CatalogQuery.shouldAutoPip(true, true, false, false))
        assertFalse(CatalogQuery.shouldAutoPip(true, true, true, true))
        // Manual button: works whenever player open, even paused.
        assertTrue(CatalogQuery.shouldManualPip(true))
        assertFalse(CatalogQuery.shouldManualPip(false))
    }

    @Test
    fun `cast names parse and merge preferring photos`() {
        assertEquals(
            listOf("Jane Doe", "John Roe"),
            CatalogQuery.parseCastNames("Jane Doe, John Roe, jane doe"),
        )
        val merged = CatalogQuery.mergeCastMembers(
            listOf(com.neo.novastream.data.CastMember("Jane Doe")),
            listOf(
                com.neo.novastream.data.CastMember(
                    "Jane Doe", character = "Hero", photoUrl = "http://img/j.jpg",
                ),
                com.neo.novastream.data.CastMember("John Roe"),
            ),
        )
        assertEquals(2, merged.size)
        assertEquals("Hero", merged[0].character)
        assertEquals("http://img/j.jpg", merged[0].photoUrl)
    }

    @Test
    fun `cast index merge dedupes and actor titles combine sources`() {
        val entry = com.neo.novastream.data.CastIndexEntry(
            profileId = "p1", personKey = "jane doe", personName = "Jane Doe",
            itemType = ContentType.VOD, itemId = "9", itemName = "Indexed Film",
            updatedAt = 100,
        )
        val merged = CatalogQuery.mergeCastIndex(
            listOf(entry),
            listOf(entry.copy(updatedAt = 200, photoUrl = "http://img/j.jpg")),
        )
        assertEquals(1, merged.size)
        assertEquals("http://img/j.jpg", merged[0].photoUrl)

        val catalogItems = listOf(
            item(1, "Known Cast Film").copy(cast = "Jane Doe, John Roe"),
            item(2, "Directed Film").copy(director = "Jane Doe"),
            item(3, "Other Film").copy(cast = "Someone Else"),
            item(9, "Indexed Film"),
        )
        val titles = CatalogQuery.actorTitles(
            merged, "p1", "Jane Doe", catalogItems, hideAdult = false,
        )
        assertEquals(setOf("1", "2", "9"), titles.map { it.id }.toSet())
        // Wrong profile index entries do not leak.
        val other = CatalogQuery.actorTitles(
            merged, "p2", "Jane Doe", catalogItems, hideAdult = false,
        )
        assertEquals(setOf("1", "2"), other.map { it.id }.toSet())
    }

    @Test
    fun `more like this ranks genre category rating year and hides adult`() {
        val base = item(1, "Base", cat = "7", rating = 8.0)
            .copy(genre = "Action, Drama", releaseDate = "2024-01-01")
        val pool = listOf(
            base,
            item(2, "Same Cat Only", cat = "7", rating = 5.0)
                .copy(genre = "Comedy", releaseDate = "2010-01-01"),
            item(3, "Genre Twin", cat = "9", rating = 8.1)
                .copy(genre = "Action, Drama", releaseDate = "2024-06-01"),
            item(4, "Adult XXX Twin", cat = "7", rating = 8.0)
                .copy(genre = "Action, Drama", releaseDate = "2024-01-01"),
            item(5, "Unrelated", cat = "9", rating = 8.0)
                .copy(genre = "Horror", releaseDate = "2024-01-01"),
        )
        val hidden = CatalogQuery.similar(base, pool, hideAdult = true)
        // v1.2.10: genre mismatch (Comedy vs Action/Drama) excluded
        // even in the same category — heavy mismatch penalty.
        assertEquals(listOf("3"), hidden.map { it.id })
        val shown = CatalogQuery.similar(base, pool, hideAdult = false)
        assertTrue(shown.any { it.id == "4" })
        assertFalse(shown.any { it.id == "1" || it.id == "2" || it.id == "5" })
    }

    @Test
    fun `seek and live program fractions clamp`() {
        assertEquals(0.5f, CatalogQuery.seekFraction(500, 1000), 0.001f)
        assertEquals(1f, CatalogQuery.seekFraction(2000, 1000), 0.001f)
        assertEquals(0f, CatalogQuery.seekFraction(500, 0), 0.001f)
        assertEquals(0.25f, CatalogQuery.liveProgramFraction(125, 100, 200), 0.001f)
        assertEquals(1f, CatalogQuery.liveProgramFraction(300, 100, 200), 0.001f)
        assertEquals(0f, CatalogQuery.liveProgramFraction(50, 100, 200), 0.001f)
    }

    @Test
    fun `home spotlight rotates among biggest categories windowed`() {
        val vod = (1..60).map { i ->
            item(i, "Movie $i", cat = if (i <= 40) "1" else "2",
                rating = (i % 10).toDouble())
        }
        val catalog = Catalog(
            vodCategories = listOf(
                Category("1", "Action", ContentType.VOD),
                Category("2", "Drama", ContentType.VOD),
            ),
            vod = vod,
        )
        val (titleA, itemsA) = CatalogQuery.homeSpotlight(catalog, false, dayOfYear = 0)
        assertEquals("Action", titleA)
        assertEquals(20, itemsA.size)
        assertTrue(itemsA.all { it.categoryId == "1" })
        val (titleB, _) = CatalogQuery.homeSpotlight(catalog, false, dayOfYear = 1)
        assertEquals("Drama", titleB)
        assertEquals("" to emptyList<StreamItem>(),
            CatalogQuery.homeSpotlight(Catalog(), false, dayOfYear = 3))
    }

    @Test
    fun `arabic and latin cast name variants match same person`() {
        assertEquals("karim", CatalogQuery.personKey("كريم"))
        assertTrue(CatalogQuery.personMatches("Karim Abdel Aziz", "كريم عبد العزيز"))
        assertTrue(CatalogQuery.personMatches("كريم", "Karim"))
        assertTrue(CatalogQuery.personMatches("Mohamed", "محمد"))
        assertFalse(CatalogQuery.personMatches("Omar", "Amir"))
        val catalog = Catalog(vod = listOf(
            item(1, "Film A").copy(cast = "Karim Abdel Aziz"),
            item(2, "Film B").copy(cast = "كريم عبد العزيز"),
            item(3, "Film C").copy(cast = "Someone Else"),
        ))
        val titles = CatalogQuery.buildPeopleIndex(catalog)
            .titlesFor("كريم عبد العزيز", false).map { it.name }
        assertEquals(setOf("Film A", "Film B"), titles.toSet())
    }

    @Test
    fun `canonical english name and key unify arabic latin`() {
        assertEquals(
            "Karim Abdel Aziz",
            CatalogQuery.canonicalPersonName("كريم عبد العزيز"),
        )
        assertEquals(
            CatalogQuery.personKey("Karim Abdel Aziz"),
            CatalogQuery.personKey("كريم عبد العزيز"),
        )
        assertEquals(
            "Karim Abdel Aziz",
            CatalogQuery.canonicalPersonName("Karim Abdel Aziz"),
        )
    }

    @Test
    fun `actor titles dedupe keeps fhd never 4k`() {
        val titles = CatalogQuery.dedupeActorTitles(listOf(
            item(1, "Extraction 2020 4K"),
            item(2, "Extraction 2020 FHD"),
            item(3, "Other 2021"),
        ))
        assertEquals(2, titles.size)
        assertTrue(titles.any { it.name.contains("FHD") })
        assertFalse(titles.any { it.name.contains("4K") })
    }

    @Test
    fun `see all dedupes provider copies but keeps remakes`() {
        val rings = "The Lord of the Rings: The Rings of Power"
        val items = listOf(
            item(1, rings).copy(
                type = ContentType.SERIES,
                releaseDate = "2022-09-01",
                canonicalId = "tmdb:tv:84773",
                genre = "Action & Adventure",
                icon = "https://img.example/rings.jpg",
            ),
            // Same visible title/year, hidden provider identity
            // differs: general dedupe keeps it, See All must not.
            item(2, rings).copy(
                type = ContentType.SERIES,
                releaseDate = "2022-09-01",
                canonicalId = "imdb:tt7631058",
            ),
            // Later-season year stamp on a provider copy:
            // same show, same genre/poster evidence.
            item(6, rings).copy(
                type = ContentType.SERIES,
                releaseDate = "2024-08-29",
                genre = "Action & Adventure",
                icon = "https://img.example/rings.jpg",
            ),
            item(3, "$rings Arabic Dubbed").copy(
                type = ContentType.SERIES,
                releaseDate = "2022-09-01",
            ),
            item(4, "Dune").copy(releaseDate = "1984-12-01"),
            item(5, "Dune").copy(releaseDate = "2021-10-01"),
        )
        val deduped = CatalogQuery.dedupeSeeAll(items)
        assertEquals(3, deduped.size)
        assertEquals(1, deduped.count { it.name == rings })
        assertEquals(2, deduped.count { it.name == "Dune" })
    }

    @Test
    fun `more like this dedupes same movie different qualities`() {
        val base = item(1, "Extraction 2020 FHD").copy(
            genre = "Action", releaseDate = "2020-01-01", rating = 7.0)
        val pool = listOf(
            item(2, "Extraction 2020 4K").copy(
                genre = "Action", releaseDate = "2020-01-01", rating = 7.0),
            item(3, "Other Action 2021 FHD").copy(
                genre = "Action", releaseDate = "2021-01-01", rating = 7.0),
            item(4, "Other Action 2021 4K").copy(
                genre = "Action", releaseDate = "2021-01-01", rating = 7.0),
            item(5, "Third Action 2022").copy(
                genre = "Action", releaseDate = "2022-01-01", rating = 7.0),
        )
        val names = CatalogQuery.similar(base, pool).map { it.name }
        assertEquals(2, names.size)
        assertTrue(names.none { it.startsWith("Extraction") })
        assertEquals(1, names.count { it.startsWith("Other Action") })
        assertTrue(names.contains("Other Action 2021 FHD"))
    }

    @Test
    fun `similar fast keeps FHD dedupe and genre match`() {
        val base = item(1, "Extraction 2020 FHD").copy(
            genre = "Action, Thriller", cast = "Jane Doe",
            releaseDate = "2020-01-01", rating = 7.0)
        val pool = listOf(
            base,
            item(2, "Extraction 2020 4K").copy(
                genre = "Action", releaseDate = "2020-01-01", rating = 7.0),
            item(3, "Other Action 2021 FHD").copy(
                genre = "Action, Thriller", cast = "Jane Doe",
                releaseDate = "2021-01-01", rating = 7.0),
            item(4, "Other Action 2021 4K").copy(
                genre = "Action, Thriller", cast = "Jane Doe",
                releaseDate = "2021-01-01", rating = 7.0),
            item(5, "Comedy One 2022").copy(
                genre = "Comedy", releaseDate = "2022-01-01", rating = 7.0),
            item(6, "Third Action 2022").copy(
                genre = "Action", releaseDate = "2022-01-01", rating = 7.0),
        )
        val fast = CatalogQuery.similarFast(base, pool).map { it.id }
        assertTrue(fast.contains("3"))
        assertFalse(fast.contains("2"))
        assertFalse(fast.contains("4"))
        assertFalse(fast.contains("5"))
    }

    @Test
    fun catalogRoutingManualAndFirstLoadUrgentAutoAwaits() {
        // Manual tap / profile edit: urgent, never gated,
        // cache or not.
        assertEquals(
            CatalogRouting.Decision.URGENT_MANUAL,
            CatalogRouting.decide(
                manualRefresh = true, profileEdited = false,
                autoRefresh = false, hasCache = true,
            ),
        )
        assertEquals(
            CatalogRouting.Decision.URGENT_MANUAL,
            CatalogRouting.decide(
                manualRefresh = false, profileEdited = true,
                autoRefresh = false, hasCache = false,
            ),
        )
        // First load with nothing painting: the loading
        // screen itself, never admission-gated.
        assertEquals(
            CatalogRouting.Decision.URGENT_FIRST_LOAD,
            CatalogRouting.decide(
                manualRefresh = false, profileEdited = false,
                autoRefresh = true, hasCache = false,
            ),
        )
        // Automatic/background with a usable cache
        // painting: waits for CATALOG admission.
        assertEquals(
            CatalogRouting.Decision.AWAIT_ADMISSION,
            CatalogRouting.decide(
                manualRefresh = false, profileEdited = false,
                autoRefresh = true, hasCache = true,
            ),
        )
        assertEquals(
            CatalogRouting.Decision.AWAIT_ADMISSION,
            CatalogRouting.decide(
                manualRefresh = false, profileEdited = false,
                autoRefresh = false, hasCache = true,
            ),
        )
    }

}

// v1.2.384: reviewed, values unchanged.
