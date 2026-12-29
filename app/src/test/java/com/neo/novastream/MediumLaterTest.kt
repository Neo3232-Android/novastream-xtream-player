package com.neo.novastream

import com.neo.novastream.data.ContentType
import com.neo.novastream.data.Episode
import com.neo.novastream.data.HistoryItem
import com.neo.novastream.data.MediumLater
import com.neo.novastream.data.PersonBio
import com.neo.novastream.data.ProfileType
import com.neo.novastream.data.StreamItem
import com.neo.novastream.data.WikidataFranchise
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediumLaterTest {

    private fun item(
        id: String,
        name: String,
        type: ContentType = ContentType.VOD,
        rating: Double = 0.0,
        genre: String = "",
        year: String = "",
        added: Long = 0L,
        durationSecs: Long = 0L,
    ) = StreamItem(
        id = id, name = name, type = type, rating = rating,
        genre = genre, releaseDate = year, added = added,
        durationSecs = durationSecs,
    )

    // ---- My List ----
    @Test
    fun myListPinSortFilter() {
        val a = item("1", "Alpha", rating = 9.0, year = "2020-01-01")
        val b = item("2", "Beta", type = ContentType.SERIES, rating = 7.0)
        val c = item("3", "Gamma", rating = 8.0, year = "2024-01-01")
        val items = listOf(a, b, c)
        val added = mapOf("VOD_1" to 10L, "SERIES_2" to 30L, "VOD_3" to 20L)

        // Pinned first (pin order), rest by recently added.
        val pinned = listOf("p1|VOD_1")
        assertEquals(
            listOf("1", "2", "3"),
            MediumLater.myListView(
                items, "added", "all", pinned, "p1", added, emptySet(),
            ).map { it.id },
        )
        // Pin is profile-scoped: another profile sees plain sort.
        assertEquals(
            listOf("2", "3", "1"),
            MediumLater.myListView(
                items, "added", "all", pinned, "other", added, emptySet(),
            ).map { it.id },
        )
        assertEquals(
            listOf("1", "3"),
            MediumLater.myListView(
                items, "rating", "movie", emptyList(), "p1", added,
                emptySet(),
            ).map { it.id },
        )
        assertEquals(
            listOf("3", "1", "2"),
            MediumLater.myListView(
                items, "year", "all", emptyList(), "p1", added,
                emptySet(),
            ).map { it.id },
        )
        assertEquals(
            listOf("2", "3"),
            MediumLater.myListView(
                items, "added", "unwatched", emptyList(), "p1", added,
                setOf("VOD_1"),
            ).map { it.id },
        )
        val toggled = MediumLater.togglePinned(emptyList(), "p1", a)
        assertEquals(listOf("p1|VOD_1"), toggled)
        assertEquals(
            emptyList<String>(),
            MediumLater.togglePinned(toggled, "p1", a),
        )
    }

    // ---- Home rows / Top 10 ----
    @Test
    fun homeOrderHideTop10() {
        assertEquals(
            MediumLater.HOME_DISCOVERY_ROWS,
            MediumLater.homeDiscoveryOrder(emptyList()),
        )
        val saved = listOf("top10", "bogus", "recommended")
        assertEquals(
            listOf(
                "top10", "recentAdded", "topRated", "recommended",
                "recent", "smart", "spotlight",
            ),
            MediumLater.homeDiscoveryOrder(saved),
        )
        // Saved order from before Recently watched became a
        // discovery row: it merges at its default slot (after
        // Top 10), never dumped at the end.
        assertEquals(
            listOf(
                "recommended", "recentAdded", "topRated", "top10",
                "recent", "smart", "spotlight",
            ),
            MediumLater.homeDiscoveryOrder(
                listOf(
                    "recommended", "recentAdded", "topRated",
                    "top10", "smart", "spotlight",
                ),
            ),
        )
        val moved = MediumLater.moveRow(emptyList(), "top10", -1)
        assertEquals("top10", moved[2])
        assertEquals(
            MediumLater.HOME_DISCOVERY_ROWS,
            MediumLater.moveRow(emptyList(), "recommended", -1),
        )
        assertEquals(
            listOf("smart"),
            MediumLater.toggleHiddenRow(emptyList(), "smart"),
        )
        assertEquals(
            emptyList<String>(),
            MediumLater.toggleHiddenRow(listOf("smart"), "smart"),
        )

        val featured = listOf(
            item("1", "Heat 4K"), item("2", "Dune"),
            item("3", "Live One", type = ContentType.LIVE),
        )
        val rated = listOf(
            item("9", "Heat"), item("4", "Alien"), item("2", "Dune"),
        )
        assertEquals(
            listOf("1", "2", "4"),
            MediumLater.top10(featured, rated).map { it.id },
        )
    }

    // ---- Search ----
    @Test
    fun searchSuggestionsAndTrending() {
        val suggestions = MediumLater.searchSuggestions(
            query = "bre",
            history = listOf("Breaking Bad", "Breathless"),
            titles = listOf("Breaking Point", "Heat"),
        )
        assertEquals(
            listOf("Breaking Bad", "Breathless", "Breaking Point"),
            suggestions,
        )
        assertTrue(
            MediumLater.searchSuggestions("b", listOf("Breaking"), emptyList())
                .isEmpty()
        )
        assertEquals(
            listOf("Heat", "Dune"),
            MediumLater.trendingTitles(
                listOf(item("1", "Heat 4K (1995)")),
                listOf(item("2", "Dune FHD")),
            ),
        )
        assertEquals("Heat", MediumLater.cleanTitle("Heat 2160p HEVC"))
    }

    // ---- Surprise ----
    @Test
    fun surpriseFilters() {
        val pool = listOf(
            item("1", "Action One", genre = "Action", rating = 8.0,
                durationSecs = 3600),
            item("2", "Drama One", genre = "Drama", rating = 9.0),
            item(
                "3", "Action Series", type = ContentType.SERIES,
                genre = "Action", rating = 6.0,
            ),
            item("4", "Channel", type = ContentType.LIVE, genre = "Action"),
        )
        val filters = MediumLater.SurpriseFilters(
            type = ContentType.VOD, genre = "Action", minRating = 7.0,
        )
        assertEquals(
            listOf("1"),
            MediumLater.surprisePool(pool, filters, emptySet(), false)
                .map { it.id },
        )
        assertEquals(
            "1",
            MediumLater.surprisePick(
                pool, filters, emptySet(), false, seed = 42L,
            )?.id,
        )
        assertNull(
            MediumLater.surprisePick(
                pool,
                MediumLater.SurpriseFilters(genre = "Western"),
                emptySet(), false, seed = 1L,
            )
        )
        // Unwatched + runtime cap.
        val unwatched = MediumLater.surprisePool(
            pool,
            MediumLater.SurpriseFilters(
                unwatchedOnly = true, maxRuntimeMins = 90,
            ),
            watchedKeys = setOf("VOD_2"),
            hideAdult = false,
        )
        assertEquals(listOf("1", "3"), unwatched.map { it.id })
    }

    // ---- Franchise + facts ----
    @Test
    fun franchiseAndFacts() {
        val heat = item("1", "John Wick", year = "2014-10-24")
        val similar = listOf(
            item("2", "John Wick: Chapter 4", year = "2023-03-24"),
            item("3", "John Wick: Chapter 2", year = "2017-02-10"),
            item("4", "John Carter", year = "2012-03-09"),
            item("5", "Nobody", year = "2021-03-26"),
        )
        assertEquals(
            listOf("3", "2"),
            MediumLater.franchiseTitles(heat, similar).map { it.id },
        )
        // Complete franchise from the whole pool (v1.2.143):
        // Fast X must find every Fast entry, including the ones
        // whose core lost "fast" (Furious 7, Fate) and F9 via
        // cast, dedupe copies, and reject Fast Food.
        val fastCast = "Vin Diesel, Michelle Rodriguez, " +
            "Tyrese Gibson, Ludacris"
        fun fast(id: String, name: String, year: String, cast: String = fastCast) =
            item(id, name, genre = "Action", year = year)
                .copy(cast = cast)
        val fastX = fast("fx", "Fast X 2023", "2023-05-17")
        val pool = listOf(
            fastX,
            fast("fx4k", "Fast X 4K", "2023-05-17"),
            fast("f1", "The Fast and the Furious", "2001-06-22"),
            fast("f2", "2 Fast 2 Furious", "2003-06-06"),
            fast("f5", "Fast Five", "2011-04-29"),
            fast("f6", "Fast & Furious 6", "2013-05-24"),
            fast("f6c", "Fast & Furious 6 4K", "2013-05-24"),
            fast("f7", "Furious 7", "2015-04-03"),
            fast("f8", "The Fate of the Furious", "2017-04-14"),
            fast("f9", "F9", "2021-06-25"),
            fast(
                "hs",
                "Fast & Furious Presents: Hobbs & Shaw",
                "2019-08-02",
                cast = "Dwayne Johnson, Jason Statham",
            ),
            item(
                "food", "Fast Food Nation", genre = "Drama",
                year = "2006-11-17",
            ).copy(cast = "Greg Kinnear, Bruce Willis"),
            // Regression (Mohammed's screenshot): copies of an
            // unrelated "Fast Charlie" must not invent a
            // "charlie" expansion token that pulls in other
            // Charlie titles.
            item(
                "fc", "Fast Charlie", genre = "Action",
                year = "2023-12-08",
            ).copy(cast = "Pierce Brosnan, Morena Baccarin"),
            item(
                "fc4k", "Fast Charlie 4K", genre = "Action",
                year = "2023-12-08",
            ).copy(cast = "Pierce Brosnan, Morena Baccarin"),
            item(
                "ben", "Ben & Charlie", genre = "Western",
                year = "1972-01-01",
            ).copy(cast = "Giuliano Gemma, George Eastman"),
            item(
                "angels", "Charlie's Angels", genre = "Action",
                year = "2000-11-03",
            ).copy(cast = "Cameron Diaz, Drew Barrymore"),
            item("other", "Nobody", genre = "Action", year = "2021-03-26"),
        )
        assertEquals(
            listOf("f1", "f2", "f5", "f6", "f7", "f8", "hs", "f9"),
            MediumLater.franchiseTitles(fastX, pool).map { it.id },
        )
        // Completeness from any entry point: opening the
        // spin-off must still find every server title, incl.
        // prequels with a different cast and renamed sequels.
        val hobbs = pool.first { it.id == "hs" }
        assertEquals(
            listOf("f1", "f2", "f5", "f6", "f7", "f8", "f9", "fx"),
            MediumLater.franchiseTitles(hobbs, pool).map { it.id },
        )
        // Subtitle rescue: seed word only in the subtitle,
        // sparse cast (lead only).
        val f9Sub = item(
            "f9s", "F9: The Fast Saga", genre = "Action",
            year = "2021-06-25",
        ).copy(cast = "Vin Diesel")
        assertEquals(
            listOf("f9s"),
            MediumLater.franchiseTitles(
                fastX, listOf(fastX, f9Sub),
            ).map { it.id },
        )
        // Short coined seed token is distinctive enough.
        val dune2 = item(
            "d2", "Dune: Part Two", genre = "Sci-Fi",
            year = "2024-03-01",
        )
        val dunePool = listOf(
            dune2,
            item("d1", "Dune", genre = "Sci-Fi", year = "2021-10-22"),
            item(
                "dp", "Dune: Prophecy", type = ContentType.SERIES,
                genre = "Sci-Fi", year = "2024-11-17",
            ),
        )
        assertEquals(
            listOf("d1", "dp"),
            MediumLater.franchiseTitles(dune2, dunePool).map { it.id },
        )
        // Metadata-first (v1.2.145, Mohammed's screenshots):
        // King & Conqueror / New Girl / The Furious must NEVER
        // enter Fast X — surname collisions and a lone
        // expansion word are not proof. Real members come from
        // Wikidata collection data; Hobbs & Shaw (no P179) and
        // Spy Racers arrive via the strict fallback.
        val ensembleCast = "Vin Diesel, Michelle Rodriguez, " +
            "Tyrese Gibson, Ludacris, Dwayne Johnson, " +
            "Jason Statham, Helen Mirren"
        val metaPool = listOf(
            fast("fx", "Fast X 2023", "2023-05-17", ensembleCast),
            fast(
                "f1", "The Fast and the Furious", "2001-06-22",
                ensembleCast,
            ),
            fast("f7", "Furious 7", "2015-04-03", ensembleCast),
            fast(
                "f8", "The Fate of the Furious", "2017-04-14",
                ensembleCast,
            ),
            fast(
                "hs", "Hobbs & Shaw", "2019-08-02",
                "Dwayne Johnson, Jason Statham, Idris Elba, " +
                    "Vanessa Kirby, Helen Mirren",
            ),
            item(
                "spy", "Fast & Furious Spy Racers",
                type = ContentType.SERIES, genre = "Animation",
                year = "2019-12-26",
            ),
            item(
                "king", "King & Conqueror",
                type = ContentType.SERIES, genre = "Drama",
                year = "2025-08-24",
            ).copy(
                cast = "James Norton, Nikolaj Coster-Waldau, " +
                    "Emily Beecham, Michael Johnson, " +
                    "Sarah Brown, David Smith, Anna Williams, " +
                    "Tom Wilson",
            ),
            item(
                "girl", "New Girl", type = ContentType.SERIES,
                genre = "Comedy", year = "2011-09-20",
            ).copy(
                cast = "Zooey Deschanel, Jake Johnson, " +
                    "Max Greenfield, Hannah Simone, " +
                    "Lamorne Morris, Damon Wayans Jr.",
            ),
            item(
                "furious", "The Furious", genre = "Action",
                year = "2025-01-01",
            ).copy(cast = "Unknown Actor, Other Person"),
        )
        val members = listOf(
            WikidataFranchise.Member(
                listOf("The Fast and the Furious"), 2001,
                listOf(2001), "tt0232500",
            ),
            WikidataFranchise.Member(
                listOf("Furious 7"), 2015, listOf(2015),
                "tt2820852",
            ),
            WikidataFranchise.Member(
                listOf("The Fate of the Furious", "Fast & Furious 8"),
                2017, listOf(2017), "tt4630562",
            ),
            WikidataFranchise.Member(
                listOf("Fast X"), 2023, listOf(2023), "tt5433140",
            ),
        )
        assertEquals(
            listOf("f1", "f7", "f8", "spy", "hs"),
            MediumLater.franchiseTitles(
                metaPool.first(), metaPool,
                metadataMembers = members,
            ).map { it.id },
        )
        // Same pool, metadata unavailable: strict fallback alone
        // still rejects the three false positives.
        val fallbackIds = MediumLater.franchiseTitles(
            metaPool.first(), metaPool,
        ).map { it.id }
        assertFalse("king" in fallbackIds)
        assertFalse("girl" in fallbackIds)
        assertFalse("furious" in fallbackIds)
        assertTrue("spy" in fallbackIds)

        val facts = MediumLater.detailFacts(
            item = item(
                "9", "Dune 4K", genre = "Sci-Fi",
                year = "2021-10-22", durationSecs = 9300,
            ).copy(director = "Denis Villeneuve"),
            genre = "Science Fiction",
            categoryName = "Movies 4K",
            seasonCount = 0,
            episodeCount = 0,
            ratingLabel = "IMDb 8.0",
        )
        val map = facts.toMap()
        assertEquals("Movie", map["Type"])
        assertEquals("2021", map["Year"])
        assertEquals("2h 35m", map["Runtime"])
        assertEquals("4K", map["Quality"])
        assertEquals("IMDb 8.0", map["Rating"])
        assertFalse(map.containsKey("Seasons"))
    }

    // ---- Episode watched ----
    @Test
    fun episodeWatchedToggle() {
        val series = item("s1", "Show", type = ContentType.SERIES)
        val ep = Episode(
            id = "e2", title = "Second", season = 1, episodeNum = 2,
            durationSecs = 1800,
        )
        val marked = MediumLater.toggleEpisodeWatched(
            emptyList(), "p1", series, ep, nowMs = 1000L,
        )
        assertEquals(1, marked.size)
        assertEquals(true, marked[0].finished)
        assertEquals(
            setOf(1 to 2),
            MediumLater.watchedEpisodes(marked, "p1", "s1"),
        )
        // Other profile sees nothing; toggling again unmarks.
        assertTrue(
            MediumLater.watchedEpisodes(marked, "other", "s1").isEmpty()
        )
        assertTrue(
            MediumLater.toggleEpisodeWatched(
                marked, "p1", series, ep, nowMs = 2000L,
            ).isEmpty()
        )
        // Started-but-unfinished does not count as watched, and
        // marking upgrades that same entry.
        val started = listOf(
            HistoryItem(
                profileId = "p1", type = ContentType.SERIES,
                itemId = "s1",
                name = MediumLater.episodeHistoryName(series, ep),
                finished = false, positionMs = 60_000,
            )
        )
        assertTrue(
            MediumLater.watchedEpisodes(started, "p1", "s1").isEmpty()
        )
        val upgraded = MediumLater.toggleEpisodeWatched(
            started, "p1", series, ep, nowMs = 3000L,
        )
        assertEquals(1, upgraded.size)
        assertEquals(true, upgraded[0].finished)
    }

    // ---- Followed actors ----
    @Test
    fun followedActors() {
        val encoded = MediumLater.toggleFollowed(
            emptyList(), "Keanu Reeves", "http://img/k.jpg",
        )
        assertTrue(MediumLater.isFollowed(encoded, "keanu reeves"))
        val decoded = MediumLater.decodeFollowed(encoded)
        assertEquals("Keanu Reeves", decoded[0].name)
        assertEquals("http://img/k.jpg", decoded[0].photoUrl)
        assertTrue(
            MediumLater.toggleFollowed(encoded, "Keanu Reeves", "")
                .isEmpty()
        )
    }

    @Test
    fun followedActorAlerts() {
        val followed = MediumLater.decodeFollowed(
            MediumLater.toggleFollowed(
                emptyList(), "Keanu Reeves", "",
            ),
        )
        val fresh = item("9", "New Film", year = "2026-01-01")
            .copy(cast = "Keanu Reeves, Someone Else")
        val copy4k = item("10", "New Film 4K", year = "2026-01-01")
            .copy(cast = "Reeves Keanu")
        val other = item("11", "Other", year = "2026-01-01")
            .copy(cast = "Keanu Other")
        val detected = MediumLater.detectFollowedAlerts(
            "p1", followed, listOf(fresh, copy4k, other),
            emptyList(), nowMs = 1000L,
        )
        // One alert: quality copies collapse, surname-only
        // ("Keanu Other") never matches.
        assertEquals(1, detected.size)
        assertEquals(
            1, MediumLater.unseenFollowedAlerts(detected, "p1").size,
        )
        assertTrue(
            MediumLater.unseenFollowedAlerts(detected, "p2").isEmpty(),
        )
        // Never re-alert, seen or unseen.
        assertTrue(
            MediumLater.detectFollowedAlerts(
                "p1", followed, listOf(fresh), detected, 2000L,
            ).isEmpty(),
        )
        val seen = MediumLater.markFollowedAlertsSeen(detected, "p1")
        assertTrue(
            MediumLater.unseenFollowedAlerts(seen, "p1").isEmpty(),
        )
        assertTrue(
            MediumLater.detectFollowedAlerts(
                "p1", followed, listOf(fresh), seen, 3000L,
            ).isEmpty(),
        )
        // Adult-hidden titles never alert.
        val adult = item("12", "Adult Film", year = "2026-01-01")
            .copy(cast = "Keanu Reeves", isAdult = true)
        assertTrue(
            MediumLater.detectFollowedAlerts(
                "p1", followed, listOf(adult), emptyList(), 4000L,
                hideAdult = true,
            ).isEmpty(),
        )
        // Merge keeps seen over unseen (sync-safe).
        val merged = MediumLater.mergeFollowedAlerts(seen, detected)
        assertTrue(
            MediumLater.unseenFollowedAlerts(merged, "p1").isEmpty(),
        )
    }

    // ---- Account link parse ----
    @Test
    fun accountLinkParse() {
        val xtream = MediumLater.parseAccountLink(
            "http://host.example:8080/get.php?username=u1&password=p1" +
                "&type=m3u_plus&output=ts"
        )
        assertEquals(ProfileType.XTREAM, xtream?.type)
        assertEquals("http://host.example:8080", xtream?.server)
        assertEquals("u1", xtream?.username)
        assertEquals("p1", xtream?.password)

        val m3u = MediumLater.parseAccountLink(
            "https://example.com/list.m3u"
        )
        assertEquals(ProfileType.M3U, m3u?.type)
        assertEquals("https://example.com/list.m3u", m3u?.m3uUrl)

        val triple = MediumLater.parseAccountLink(
            "host.example:8080 user2 pass2"
        )
        assertEquals("http://host.example:8080", triple?.server)
        assertEquals("user2", triple?.username)

        val qr = MediumLater.parseAccountLink(
            "streamora://add?server=host.example:8080" +
                "&username=u3&password=p3&name=Home"
        )
        assertEquals(ProfileType.XTREAM, qr?.type)
        assertEquals("Home", qr?.name)

        assertNull(MediumLater.parseAccountLink("hello world"))
        assertNull(MediumLater.parseAccountLink(""))
        assertNull(
            MediumLater.parseAccountLink("https://example.com/page")
        )
    }

    // ---- Diagnostics ----
    @Test
    fun diagnosticsHasNoSecrets() {
        val report = MediumLater.diagnosticsReport(
            appVersion = "1.2.137",
            androidSdk = 35,
            deviceModel = "realme GT 6",
            profileCount = 2,
            activeProfileType = "XTREAM",
            catalogCounts = Triple(100, 200, 300),
            catalogFetchedAtMs = 0L,
            settingsSummary = mapOf("designTheme" to "Nebula Silk"),
            cacheBytes = 2048,
            nowMs = 0L,
        )
        assertTrue(report.contains("1.2.137"))
        assertTrue(report.contains("100 live"))
        assertTrue(report.contains("No credentials"))
    }

    // ---- Frame rate / player extras ----
    @Test
    fun frameRateAndGestures() {
        val supported = listOf(60f, 90f, 120f)
        assertEquals(120f, MediumLater.bestRefreshForFps(24f, supported))
        assertEquals(120f, MediumLater.bestRefreshForFps(30f, supported))
        assertEquals(120f, MediumLater.bestRefreshForFps(60f, supported))
        assertEquals(
            100f,
            MediumLater.bestRefreshForFps(25f, listOf(50f, 60f, 100f, 120f)),
        )
        assertEquals(0f, MediumLater.bestRefreshForFps(0f, supported))

        assertEquals(
            45_000L, MediumLater.swipeSeekDeltaMs(500f, 1000f),
        )
        assertEquals(
            -90_000L, MediumLater.swipeSeekDeltaMs(-2000f, 1000f),
        )
        assertEquals(3f, MediumLater.pinchZoom(2f, 2f))
        assertEquals(1f, MediumLater.pinchZoom(1.2f, 0.5f))
        assertEquals(
            250f, MediumLater.pinchPan(0f, 999f, 1000f, 1.5f),
        )
        assertEquals(2f, MediumLater.longPressSpeed(true, 1.25f))
        assertEquals(1.25f, MediumLater.longPressSpeed(false, 1.25f))
        assertTrue(MediumLater.sleepAtEndApplies(true, true, false))
        assertFalse(MediumLater.sleepAtEndApplies(true, true, true))
        assertEquals(
            "1080p · 1920×1080 · 24 fps · 8.0 Mbps",
            MediumLater.qualityLabel(1920, 1080, 8_000_000, 23.976f),
        )
    }

    // ---- Person bio parse ----
    @Test
    fun personBioParse() {
        val good = """{"type":"standard","extract":"Keanu Charles """ +
            """Reeves is a Canadian actor and musician known for """ +
            """action films."}"""
        assertTrue(PersonBio.parseSummaryExtract(good).contains("Keanu"))
        assertEquals(
            "",
            PersonBio.parseSummaryExtract(
                """{"type":"disambiguation","extract":"""" +
                    "x".repeat(100) + "\"}"
            ),
        )
        assertEquals("", PersonBio.parseSummaryExtract("not json"))
        assertEquals(
            "",
            PersonBio.parseSummaryExtract(
                """{"type":"standard","extract":"Short."}"""
            ),
        )
    }
}
