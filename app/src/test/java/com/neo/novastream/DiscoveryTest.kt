package com.neo.novastream

import com.neo.novastream.data.Catalog
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.Discovery
import com.neo.novastream.data.Episode
import com.neo.novastream.data.SeriesDetail
import com.neo.novastream.data.SortMode
import com.neo.novastream.data.StreamItem
import com.neo.novastream.data.Taste
import com.neo.novastream.data.TasteSeed
import com.neo.novastream.data.TasteSignal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch C: diff row, taste signals, explained recs/similar,
 *  browse dedupe + Versions, and browse filters. */
class DiscoveryTest {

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

    // ------------------------------------------------------------ diff

    @Test
    fun diffFindsNewTitlesAndUpdatedSeriesOnly() {
        val before = Catalog(
            vod = listOf(
                item("1", "Old Movie FHD", release = "2020", added = 100),
            ),
            series = listOf(
                item(
                    "10", "Ongoing Show", ContentType.SERIES,
                    release = "2023", added = 100,
                ),
                item(
                    "11", "Quiet Show", ContentType.SERIES,
                    release = "2022", added = 100,
                ),
            ),
            fetchedAt = 1_000L,
        )
        val after = Catalog(
            vod = listOf(
                item("1", "Old Movie FHD", release = "2020", added = 100),
                // Fresh 4K copy of an old title is NOT new.
                item("2", "Old Movie 4K", release = "2020", added = 900),
                item("3", "Brand New Film", release = "2026", added = 950),
                // Remake: same title, different year = new.
                item("4", "Old Movie", release = "2026", added = 940),
            ),
            series = listOf(
                // Stamp moved = new episodes landed.
                item(
                    "10", "Ongoing Show", ContentType.SERIES,
                    release = "2023", added = 960,
                ),
                item(
                    "11", "Quiet Show", ContentType.SERIES,
                    release = "2022", added = 100,
                ),
            ),
            fetchedAt = 2_000L,
        )
        val diff = Discovery.diff(Discovery.baselineOf(before), after)
        assertEquals(2, diff.newTitleCount)
        assertEquals(1, diff.updatedSeriesCount)
        assertEquals(setOf("SERIES_10"), diff.newEpisodeSeriesKeys)
        val names = diff.items.map { it.name }
        assertTrue("Brand New Film" in names)
        assertTrue("Ongoing Show" in names)
        assertTrue(names.none { it.contains("4K") })
        assertTrue("Quiet Show" !in names)
        // Newest first.
        assertEquals("Ongoing Show", names.first())
    }

    @Test
    fun badgeLabelRecencyFallbackAndDiffPrecedence() {
        val now = 1_800_000_000L
        val day = 24L * 3600
        val empty = Discovery.CatalogDiff()
        // Fresh launch (empty diff): recent stamp still badges.
        assertEquals(
            "NEW",
            Discovery.badgeLabel(
                item("1", "New Film", added = now - day),
                empty, nowSecs = now,
            ),
        )
        // Older series with a fresh stamp = new episodes.
        assertEquals(
            "NEW EP",
            Discovery.badgeLabel(
                item(
                    "2", "Old Show", ContentType.SERIES,
                    release = "2020", added = now - day,
                ),
                empty, nowSecs = now,
            ),
        )
        // Stale stamp: no badge.
        assertEquals(
            null,
            Discovery.badgeLabel(
                item("3", "Old Film", added = now - 30 * day),
                empty, nowSecs = now,
            ),
        )
        // Diff wins over recency.
        assertEquals(
            "NEW EP",
            Discovery.badgeLabel(
                item("4", "Show", ContentType.SERIES, added = 0),
                Discovery.CatalogDiff(
                    newEpisodeSeriesKeys = setOf("SERIES_4"),
                ),
                nowSecs = now,
            ),
        )
        // Live never badges.
        assertEquals(
            null,
            Discovery.badgeLabel(
                item("5", "Channel", ContentType.LIVE, added = now),
                empty, nowSecs = now,
            ),
        )
    }

    @Test
    fun diffOfSameCatalogIsEmpty() {
        val catalog = Catalog(
            vod = listOf(item("1", "Movie", added = 5)),
            fetchedAt = 42L,
        )
        val diff = Discovery.diff(Discovery.baselineOf(catalog), catalog)
        assertTrue(diff.isEmpty)
        assertEquals(0, diff.newTitleCount)
    }

    @Test
    fun diffRespectsTasteHidden() {
        val before = Catalog(fetchedAt = 1L)
        val after = Catalog(
            vod = listOf(
                item("1", "Hidden Gem", added = 10),
                item("2", "Shown Gem", added = 9),
            ),
            fetchedAt = 2L,
        )
        val diff = Discovery.diff(
            Discovery.baselineOf(before), after,
            tasteHiddenKeys = setOf("VOD_1"),
        )
        assertEquals(listOf("Shown Gem"), diff.items.map { it.name })
    }

    @Test
    fun newEpisodeIdsAreExactAndFirstFetchBadgesNothing() {
        val series = item("10", "Show", ContentType.SERIES)
        fun detail(vararg ids: String) = SeriesDetail(
            item = series,
            seasons = listOf(1),
            episodes = ids.mapIndexed { index, id ->
                Episode(id = id, title = "Ep $id", season = 1, episodeNum = index + 1)
            },
        )
        assertTrue(
            Discovery.newEpisodeIds(null, detail("a", "b")).isEmpty(),
        )
        assertEquals(
            setOf("c"),
            Discovery.newEpisodeIds(detail("a", "b"), detail("a", "b", "c")),
        )
        assertTrue(
            Discovery.newEpisodeIds(detail("a", "b"), detail("a", "b"))
                .isEmpty(),
        )
    }

    @Test
    fun seriesStampBaselineSeedUpdatedFirstTimeAndClearing() {
        val now = 1_800_000_000L
        val day = 24L * 3600
        val currentYear = java.util.Calendar.getInstance()
            .apply { timeInMillis = now * 1000 }
            .get(java.util.Calendar.YEAR)
            .toString()
        fun catalog(vararg series: StreamItem, fetchedAt: Long) =
            Catalog(series = series.toList(), fetchedAt = fetchedAt)

        // Seed: everything recent, nothing badges (no flood).
        val seedCatalog = catalog(
            item(
                "10", "Current Show FHD", ContentType.SERIES,
                release = currentYear, added = now - day,
            ),
            item(
                "11", "Current Show 4K", ContentType.SERIES,
                release = currentYear, added = now - day,
            ),
            item(
                "12", "Old Show", ContentType.SERIES,
                release = "2020", added = now - day,
            ),
            fetchedAt = 1_000L,
        )
        val seeded = Discovery.updateSeriesStampBaseline(
            null, seedCatalog, nowSecs = now,
        )
        assertTrue(seeded.seeded)
        assertTrue(seeded.newEpisodeKeys.isEmpty())
        assertTrue(seeded.newTitleKeys.isEmpty())

        // Known current-year + old series stamps move; a first-seen
        // series arrives. Every quality copy badges.
        val updatedCatalog = catalog(
            item(
                "10", "Current Show FHD", ContentType.SERIES,
                release = currentYear, added = now - 3600,
            ),
            item(
                "11", "Current Show 4K", ContentType.SERIES,
                release = currentYear, added = now - 3600,
            ),
            item(
                "12", "Old Show", ContentType.SERIES,
                release = "2020", added = now - 3600,
            ),
            item(
                "13", "Brand New Show", ContentType.SERIES,
                release = currentYear, added = now - 3600,
            ),
            fetchedAt = 2_000L,
        )
        val updated = Discovery.updateSeriesStampBaseline(
            seeded.baseline, updatedCatalog, nowSecs = now,
        )
        assertEquals(
            setOf("SERIES_10", "SERIES_11", "SERIES_12"),
            updated.newEpisodeKeys,
        )
        assertEquals(setOf("SERIES_13"), updated.newTitleKeys)
        val diff = Discovery.CatalogDiff(
            newEpisodeSeriesKeys = updated.newEpisodeKeys,
            newTitleKeys = updated.newTitleKeys,
        )
        assertEquals(
            "NEW EP",
            Discovery.badgeLabel(
                updatedCatalog.series[0], diff, nowSecs = now,
            ),
        )
        assertEquals(
            "NEW",
            Discovery.badgeLabel(
                updatedCatalog.series[3], diff, nowSecs = now,
            ),
        )

        // Unchanged relaunch: badges retained.
        val retained = Discovery.updateSeriesStampBaseline(
            updated.baseline, updatedCatalog, nowSecs = now + 3600,
        )
        assertEquals(updated.newEpisodeKeys, retained.newEpisodeKeys)
        assertEquals(updated.newTitleKeys, retained.newTitleKeys)

        // After 1 day NEW clears (maximum), but NEW EP stays
        // until Mohammed opens the title detail.
        val cleared = Discovery.updateSeriesStampBaseline(
            retained.baseline, updatedCatalog,
            nowSecs = now + day,
        )
        assertEquals(updated.newEpisodeKeys, cleared.newEpisodeKeys)
        assertTrue(cleared.newTitleKeys.isEmpty())
        assertTrue("SERIES_13" in cleared.suppressedBadgeKeys)
    }

    @Test
    fun badgeClearingRulesRefreshBrowseExpiryAndDetailEntry() {
        val now = 1_800_000_000L
        val day = 24L * 3600
        val year = java.util.Calendar.getInstance()
            .apply { timeInMillis = now * 1000 }
            .get(java.util.Calendar.YEAR).toString()
        fun show(id: String, added: Long) = item(
            id, "Show $id", ContentType.SERIES,
            release = year, added = added,
        )
        fun movie(id: String, added: Long) = item(
            id, "Movie $id", ContentType.VOD,
            release = year, added = added,
        )
        val seed = Discovery.updateSeriesStampBaseline(
            null,
            Catalog(
                vod = listOf(movie("1", now - day)),
                series = listOf(show("10", now - day)),
                fetchedAt = 1_000L,
            ),
            nowSecs = now,
        ).baseline
        // Refresh: known series updates (NEW EP), first-seen movie
        // and series arrive (NEW).
        val earnedCatalog = Catalog(
            vod = listOf(
                movie("1", now - day), movie("2", now - 3600),
            ),
            series = listOf(
                show("10", now - 3600), show("11", now - 3600),
            ),
            fetchedAt = 2_000L,
        )
        val earned = Discovery.updateSeriesStampBaseline(
            seed, earnedCatalog, nowSecs = now,
        )
        assertEquals(setOf("SERIES_10"), earned.newEpisodeKeys)
        assertEquals(
            setOf("VOD_2", "SERIES_11"), earned.newTitleKeys,
        )

        // Background refresh before browsing: unseen NEW stays.
        val bgRefresh = Discovery.updateSeriesStampBaseline(
            earned.baseline,
            earnedCatalog.copy(fetchedAt = 3_000L),
            nowSecs = now + 3600,
        )
        assertEquals(earned.newTitleKeys, bgRefresh.newTitleKeys)
        assertEquals(earned.newEpisodeKeys, bgRefresh.newEpisodeKeys)

        // He browses, then the next refresh clears NEW only.
        val browsed = Discovery.markCatalogBrowsed(
            bgRefresh.baseline, now + 3700,
        )
        val afterBrowseRefresh = Discovery.updateSeriesStampBaseline(
            browsed,
            earnedCatalog.copy(fetchedAt = 4_000L),
            nowSecs = now + 3800,
        )
        assertTrue(afterBrowseRefresh.newTitleKeys.isEmpty())
        assertEquals(
            earned.newEpisodeKeys, afterBrowseRefresh.newEpisodeKeys,
        )
        // Cleared NEW cannot resurrect from the recency fallback.
        val clearedDiff = Discovery.CatalogDiff(
            newEpisodeSeriesKeys = afterBrowseRefresh.newEpisodeKeys,
            newTitleKeys = afterBrowseRefresh.newTitleKeys,
            suppressedBadgeKeys = afterBrowseRefresh.suppressedBadgeKeys,
        )
        assertEquals(
            null,
            Discovery.badgeLabel(
                earnedCatalog.vod[1], clearedDiff, nowSecs = now + 3800,
            ),
        )

        // 1-day maximum clears NEW even without browsing/refresh.
        val expired = Discovery.updateSeriesStampBaseline(
            earned.baseline, earnedCatalog, nowSecs = now + day,
        )
        assertTrue(expired.newTitleKeys.isEmpty())
        assertEquals(earned.newEpisodeKeys, expired.newEpisodeKeys)

        // Entering detail clears NEW EP poster (all copies), but
        // exact episode badges are separate state and untouched;
        // playing clears the exact badge (existing VM path uses
        // this same set removal).
        val (acked, clearedKeys) = Discovery
            .acknowledgeNewEpisodePoster(
                afterBrowseRefresh.baseline, earnedCatalog.series[0],
            )
        assertEquals(setOf("SERIES_10"), clearedKeys)
        assertTrue(acked.newEpisodeKeys.isEmpty())
        val ackDiff = Discovery.CatalogDiff(
            suppressedBadgeKeys = acked.suppressedBadgeKeys,
        )
        assertEquals(
            null,
            Discovery.badgeLabel(
                earnedCatalog.series[0], ackDiff,
                hasExactNewEpisodes = true, nowSecs = now + 3900,
            ),
        )
        var exactIds = setOf("ep-9")
        exactIds = exactIds - "ep-9" // play clears exact badge
        assertTrue(exactIds.isEmpty())
        // A later stamp move earns NEW EP again after acknowledgement.
        val reEarned = Discovery.updateSeriesStampBaseline(
            acked,
            earnedCatalog.copy(
                series = listOf(
                    show("10", now - 60), show("11", now - 3600),
                ),
                fetchedAt = 5_000L,
            ),
            nowSecs = now + 4000,
        )
        assertEquals(setOf("SERIES_10"), reEarned.newEpisodeKeys)
    }

    @Test
    fun manualRefreshAfterBrowseClearsFallbackOnlyNew() {
        val now = 1_800_000_000L
        val year = java.util.Calendar.getInstance()
            .apply { timeInMillis = now * 1000 }
            .get(java.util.Calendar.YEAR).toString()
        fun show(id: String, added: Long) = item(
            id, "Show $id", ContentType.SERIES,
            release = year, added = added,
        )
        val catalog = Catalog(
            series = listOf(
                show("10", now - 3600), show("11", now - 3600),
            ),
            fetchedAt = now * 1000,
        )
        // Seed earns no stored badge; visible NEW is fallback-only.
        val seeded = Discovery.updateSeriesStampBaseline(
            null, catalog, nowSecs = now,
        ).baseline
        assertTrue(seeded.newTitleKeys.isEmpty())
        assertEquals(
            "NEW",
            Discovery.badgeLabel(
                catalog.series[0], Discovery.CatalogDiff(),
                nowSecs = now,
            ),
        )
        // Background refresh before browsing keeps unseen NEW.
        val bg = Discovery.updateSeriesStampBaseline(
            seeded, catalog.copy(fetchedAt = (now + 60) * 1000),
            nowSecs = now + 60, isCatalogRefresh = true,
        )
        assertTrue(bg.suppressedBadgeKeys.isEmpty())
        // Browse, then manual refresh with same stamps and even
        // the same fetchedAt (section fallback) clears fallback.
        val browsed = Discovery.markCatalogBrowsed(
            bg.baseline, now + 120,
        )
        val manual = Discovery.updateSeriesStampBaseline(
            browsed, catalog.copy(fetchedAt = (now + 60) * 1000),
            nowSecs = now + 180, isCatalogRefresh = true,
        )
        assertEquals(
            setOf("SERIES_10", "SERIES_11"),
            manual.suppressedBadgeKeys,
        )
        val diff = Discovery.CatalogDiff(
            newTitleKeys = setOf("SERIES_10", "SERIES_11"),
            suppressedBadgeKeys = manual.suppressedBadgeKeys,
        )
        assertEquals(
            null,
            Discovery.badgeLabel(
                catalog.series[0], diff, nowSecs = now + 180,
            ),
        )
        // A title discovered by that refresh starts NEW instead.
        val discovered = Discovery.updateSeriesStampBaseline(
            browsed,
            catalog.copy(
                series = catalog.series + show("12", now - 60),
                fetchedAt = (now + 60) * 1000,
            ),
            nowSecs = now + 180, isCatalogRefresh = true,
        )
        assertEquals(setOf("SERIES_12"), discovered.newTitleKeys)
    }

    @Test
    fun quickBrowseOpenBackManualRefreshClearsNewSameSecond() {
        // Mohammed v1.2.175 exact path: snapshot-seeded grid shows
        // fallback NEW, he scrolls Series, opens a title, goes
        // back, manual refresh with identical stamps/fetchedAt.
        // Browse lands in the SAME second the baseline catalog
        // was fetched, which the old time-only comparison missed.
        val now = 1_800_000_000L
        val year = java.util.Calendar.getInstance()
            .apply { timeInMillis = now * 1000 }
            .get(java.util.Calendar.YEAR).toString()
        fun show(id: String, added: Long) = item(
            id, "Show $id", ContentType.SERIES,
            release = year, added = added,
        )
        val catalog = Catalog(
            series = listOf(
                show("10", now - 3600), show("11", now - 3600),
            ),
            fetchedAt = now * 1000,
        )
        val seeded = Discovery.updateSeriesStampBaseline(
            null, catalog, nowSecs = now,
        ).baseline
        // Background refresh before browsing keeps unseen NEW.
        val bg = Discovery.updateSeriesStampBaseline(
            seeded, catalog, nowSecs = now, isCatalogRefresh = true,
        )
        assertTrue(bg.suppressedBadgeKeys.isEmpty())
        // Scroll + open title + back, all within the fetch second.
        var browsed = Discovery.markCatalogBrowsed(
            bg.baseline, now, catalog.fetchedAt,
        )
        browsed = Discovery.acknowledgeNewEpisodePoster(
            browsed, catalog.series[0],
        ).first
        // Manual refresh, same fetchedAt and stamps.
        val manual = Discovery.updateSeriesStampBaseline(
            browsed, catalog, nowSecs = now + 30,
            isCatalogRefresh = true,
        )
        assertEquals(
            setOf("SERIES_10", "SERIES_11"),
            manual.suppressedBadgeKeys,
        )
        assertEquals(
            null,
            Discovery.badgeLabel(
                catalog.series[1],
                Discovery.CatalogDiff(
                    suppressedBadgeKeys = manual.suppressedBadgeKeys,
                ),
                nowSecs = now + 30,
            ),
        )
        // Round-trip keeps the browsed-catalog proof (v3 header),
        // and a title discovered by a refresh still starts NEW.
        val decoded = Discovery.decodeSeriesStampBaseline(
            Discovery.encodeSeriesStampBaseline(browsed),
        )
        assertEquals(
            catalog.fetchedAt,
            decoded?.lastBrowsedCatalogFetchedAt,
        )
        val discovered = Discovery.updateSeriesStampBaseline(
            browsed,
            catalog.copy(
                series = catalog.series + show("12", now - 60),
            ),
            nowSecs = now + 30, isCatalogRefresh = true,
        )
        assertEquals(setOf("SERIES_12"), discovered.newTitleKeys)
    }

    @Test
    fun bluntBrowseFlagClearsKnownNewOnlyAfterBrowse() {
        val now = 1_800_000_000L
        val year = java.util.Calendar.getInstance()
            .apply { timeInMillis = now * 1000 }
            .get(java.util.Calendar.YEAR).toString()
        fun show(id: String, added: Long, title: String = "Show $id") =
            item(id, title, ContentType.SERIES, release = year, added = added)
        val catalog = Catalog(
            series = listOf(
                show("10", now - 3600, "Alpha FHD"),
                show("11", now - 3600, "Alpha 4K"),
                show("12", now + 3600, "Future Show"),
            ),
            fetchedAt = now * 1000,
        )
        val seeded = Discovery.updateSeriesStampBaseline(
            null, catalog, nowSecs = now,
        ).baseline
        assertTrue(!seeded.browsedSinceLastCatalogRefresh)
        // Background refresh, no browse: fallback NEW stays, flag stays false.
        val bg = Discovery.updateSeriesStampBaseline(
            seeded, catalog, nowSecs = now + 60,
            isCatalogRefresh = true,
        )
        assertTrue(bg.suppressedBadgeKeys.isEmpty())
        assertTrue(!bg.baseline.browsedSinceLastCatalogRefresh)
        // Browse detail/grid, then refresh same stamps/fetchedAt:
        // both quality copies clear, future stamp is not consumed,
        // and the refresh consumes the flag.
        val browsed = Discovery.markCatalogBrowsed(bg.baseline, now + 120)
        assertTrue(browsed.browsedSinceLastCatalogRefresh)
        val decoded = Discovery.decodeSeriesStampBaseline(
            Discovery.encodeSeriesStampBaseline(browsed),
        )
        assertTrue(decoded!!.browsedSinceLastCatalogRefresh)
        val manual = Discovery.updateSeriesStampBaseline(
            decoded,
            catalog.copy(series = listOf(
                show("10", now - 7200, "Alpha FHD"),
                show("13", now - 60, "Discovered Show"),
            )),
            nowSecs = now + 180, isCatalogRefresh = true,
        )
        // Backward stamp + disappeared 4K copy both acknowledged.
        assertEquals(
            setOf("SERIES_10", "SERIES_11"),
            manual.suppressedBadgeKeys,
        )
        // Discovered in this refresh starts NEW; flag is false, so
        // another refresh without browsing cannot clear it.
        assertEquals(setOf("SERIES_13"), manual.newTitleKeys)
        assertTrue(!manual.baseline.browsedSinceLastCatalogRefresh)
        val bgAgain = Discovery.updateSeriesStampBaseline(
            manual.baseline,
            catalog.copy(series = listOf(
                show("10", now - 7200, "Alpha FHD"),
                show("13", now - 60, "Discovered Show"),
            )),
            nowSecs = now + 240, isCatalogRefresh = true,
        )
        assertEquals(setOf("SERIES_13"), bgAgain.newTitleKeys)
        // Future stamp becomes recent later and only then badges;
        // browse + refresh clears it like any known NEW.
        val futureCatalog = Catalog(
            series = listOf(show("12", now + 3600, "Future Show")),
            fetchedAt = (now + 3600) * 1000,
        )
        val futureSeen = Discovery.updateSeriesStampBaseline(
            manual.baseline, futureCatalog, nowSecs = now + 3600,
        )
        assertEquals(
            "NEW",
            Discovery.badgeLabel(
                futureCatalog.series[0],
                Discovery.CatalogDiff(
                    suppressedBadgeKeys = futureSeen.suppressedBadgeKeys,
                ),
                nowSecs = now + 3600,
            ),
        )
        val futureCleared = Discovery.updateSeriesStampBaseline(
            Discovery.markCatalogBrowsed(futureSeen.baseline, now + 3700),
            futureCatalog, nowSecs = now + 3800,
            isCatalogRefresh = true,
        )
        assertTrue("SERIES_12" in futureCleared.suppressedBadgeKeys)
    }

    @Test
    fun refreshTapAckClearsBeforeDerivedAndSurvivesScopeChange() {
        val now = 1_800_000_000L
        val year = java.util.Calendar.getInstance()
            .apply { timeInMillis = now * 1000 }
            .get(java.util.Calendar.YEAR)
        val alphaFhd = item(
            "10", "Alpha FHD", ContentType.SERIES,
            release = year.toString(), added = now - 3600,
        )
        val alpha4k = item(
            "11", "Alpha 4K", ContentType.SERIES,
            release = year.toString(), added = now - 3600,
        )
        val oldShow = item(
            "12", "Old Show", ContentType.SERIES,
            release = (year - 2).toString(), added = now - 3600,
        )
        val catalog = Catalog(
            vod = listOf(item(
                "1", "Fresh Film", release = year.toString(),
                added = now - 7200,
            )),
            series = listOf(alphaFhd, alpha4k, oldShow),
            fetchedAt = now * 1000,
        )
        // Fallback NEW paints with an empty diff (snapshot grid).
        assertEquals(
            "NEW",
            Discovery.badgeLabel(
                alphaFhd, Discovery.CatalogDiff(), nowSecs = now,
            ),
        )
        val ack = Discovery.acknowledgeKnownNewAtRefreshStart(
            catalog,
            Discovery.CatalogDiff(newTitleKeys = setOf("VOD_1")),
            nowSecs = now,
        )
        assertEquals(
            setOf("VOD_1", "SERIES_10", "SERIES_11"),
            ack.acknowledged.keys,
        )
        // Derived job cancelled after tap: state diff alone clears,
        // NEW EP fallback untouched.
        assertEquals(
            null,
            Discovery.badgeLabel(alphaFhd, ack.diff, nowSecs = now),
        )
        assertEquals(
            "NEW EP",
            Discovery.badgeLabel(oldShow, ack.diff, nowSecs = now),
        )
        // Backup-scope catalog, same keys/stamps: suppression wins
        // over a session diff that re-earns them.
        val backup = catalog.copy(viaBackupServer = true)
        val suppressed = Discovery.refreshTapSuppressedKeys(
            ack.acknowledged, backup,
        )
        assertEquals(ack.acknowledged.keys, suppressed)
        // Stamp moves forward in refresh = genuinely fresh, earns.
        val moved = backup.copy(series = listOf(
            alphaFhd.copy(added = now - 60), alpha4k, oldShow,
        ))
        assertTrue(
            "SERIES_10" !in Discovery.refreshTapSuppressedKeys(
                ack.acknowledged, moved,
            ),
        )
        // Persisted ack: title badges gone, proof consumed.
        val seeded = Discovery.updateSeriesStampBaseline(
            null, catalog, nowSecs = now,
        ).baseline
        val applied = Discovery.applyRefreshTapAck(
            Discovery.markCatalogBrowsed(seeded, now),
            ack.acknowledged,
        )
        assertTrue(!applied.browsedSinceLastCatalogRefresh)
        assertEquals(
            ack.acknowledged.keys,
            applied.suppressedBadgeKeys,
        )
        // Discovered in the refresh starts NEW (not in ack).
        val discovered = item(
            "13", "Discovered", ContentType.SERIES,
            release = year.toString(), added = now - 30,
        )
        assertEquals(
            "NEW",
            Discovery.badgeLabel(
                discovered, ack.diff, nowSecs = now,
            ),
        )
    }

    @Test
    fun seriesStampBaselineBackwardMissingAndRoundTrip() {
        val now = 1_800_000_000L
        val day = 24L * 3600
        val before = Catalog(
            series = listOf(
                item(
                    "10", "Show", ContentType.SERIES,
                    release = "2026", added = now - 2 * day,
                ),
            ),
            fetchedAt = 1_000L,
        )
        val seeded = Discovery.updateSeriesStampBaseline(
            null, before, nowSecs = now,
        ).baseline

        // Forward stamp from the seeded baseline earns the badge.
        val forward = Discovery.updateSeriesStampBaseline(
            seeded,
            Catalog(
                series = listOf(
                    item(
                        "10", "Show", ContentType.SERIES,
                        release = "2026", added = now - day,
                    ),
                ),
                fetchedAt = 2_000L,
            ),
            nowSecs = now,
        )
        // Backward stamp: no badge, baseline keeps higher stamp.
        val trulyBackward = Discovery.updateSeriesStampBaseline(
            seeded,
            Catalog(
                series = listOf(
                    item(
                        "10", "Show", ContentType.SERIES,
                        release = "2026", added = now - 3 * day,
                    ),
                ),
                fetchedAt = 2_000L,
            ),
            nowSecs = now,
        )
        assertTrue(trulyBackward.newEpisodeKeys.isEmpty())
        assertEquals(
            now - 2 * day,
            trulyBackward.baseline.entries.single().added,
        )
        assertTrue(forward.newEpisodeKeys.isNotEmpty())

        // Missing stamp: no badge, baseline stamp preserved.
        val missing = Discovery.updateSeriesStampBaseline(
            seeded,
            Catalog(
                series = listOf(
                    item(
                        "10", "Show", ContentType.SERIES,
                        release = "2026", added = 0,
                    ),
                ),
                fetchedAt = 3_000L,
            ),
            nowSecs = now,
        )
        assertTrue(missing.newEpisodeKeys.isEmpty())
        assertEquals(
            now - 2 * day,
            missing.baseline.entries.single().added,
        )

        // Encode/decode round-trips entries and badge keys.
        val encoded = Discovery.encodeSeriesStampBaseline(
            trulyBackward.baseline.copy(
                newEpisodeBadges = mapOf(
                    "SERIES_10" to Discovery.StampBadge(now, now - day),
                ),
                newTitleBadges = mapOf(
                    "SERIES_99" to Discovery.StampBadge(now, now - day),
                ),
                acknowledgedBadges = mapOf("SERIES_77" to now - day),
                lastBrowsedAtSecs = now - 60,
            )
        )
        val decoded = Discovery.decodeSeriesStampBaseline(encoded)
        assertEquals(trulyBackward.baseline.entries, decoded?.entries)
        assertEquals(setOf("SERIES_10"), decoded?.newEpisodeKeys)
        assertEquals(setOf("SERIES_99"), decoded?.newTitleKeys)
        assertEquals(setOf("SERIES_77"), decoded?.suppressedBadgeKeys)
        assertEquals(now - 60, decoded?.lastBrowsedAtSecs)
        assertEquals(null, Discovery.decodeSeriesStampBaseline("junk"))
        assertEquals(null, Discovery.decodeSeriesStampBaseline(null))
    }

    // ------------------------------------------------------------ taste

    @Test
    fun tasteApplyTogglesAndReplaces() {
        val movie = item("1", "Dune", genre = "Science Fiction")
        var entries = Taste.apply(
            emptyList(), "p1", movie, TasteSignal.LIKE, nowMs = 10,
        )
        assertEquals(1, entries.size)
        assertEquals(
            TasteSignal.LIKE,
            Taste.byKey(entries, "p1")["VOD_1"],
        )
        // Different signal replaces.
        entries = Taste.apply(
            entries, "p1", movie, TasteSignal.NOT_FOR_ME, nowMs = 20,
        )
        assertEquals(1, entries.size)
        assertEquals(
            TasteSignal.NOT_FOR_ME,
            Taste.byKey(entries, "p1")["VOD_1"],
        )
        // Same signal again clears.
        entries = Taste.apply(
            entries, "p1", movie, TasteSignal.NOT_FOR_ME, nowMs = 30,
        )
        assertTrue(entries.isEmpty())
        // Other profiles are untouched by this profile's signals.
        entries = Taste.apply(
            entries, "p1", movie, TasteSignal.HIDDEN, nowMs = 40,
        )
        assertEquals(setOf("VOD_1"), Taste.hiddenKeys(entries, "p1"))
        assertTrue(Taste.hiddenKeys(entries, "p2").isEmpty())
        assertEquals(setOf("VOD_1"), Taste.excludedKeys(entries, "p1"))
    }

    // ------------------------------------------------- recommendations

    @Test
    fun recommendationsExplainAndRespectNegativeTaste() {
        val liked = TasteSeed(
            name = "Dune FHD", type = ContentType.VOD,
            genre = "Science Fiction / Adventure",
            cast = "Timothee Chalamet", weight = 3.0,
            reasonPrefix = "Because you liked",
        )
        val horrorHated = TasteSeed(
            name = "Scary Movie", type = ContentType.VOD,
            genre = "Horror", weight = 2.0, reasonPrefix = "",
        )
        val pool = listOf(
            item(
                "1", "Arrival", genre = "Science Fiction / Drama",
                cast = "Amy Adams",
            ),
            item(
                "2", "Call Me By Your Name", genre = "Romance / Drama",
                cast = "Timothee Chalamet",
            ),
            item("3", "Terrifier", genre = "Horror"),
            item("4", "Cooking Show", genre = "Documentary"),
            // Quality copies collapse to the FHD one.
            item("5", "Arrival 4K", genre = "Science Fiction"),
        )
        val recs = Discovery.recommendationsExplained(
            positiveSeeds = listOf(liked),
            negativeSeeds = listOf(horrorHated),
            pool = pool,
        )
        val names = recs.map { it.item.name }
        assertTrue("Arrival" in names)
        assertTrue(names.none { it.contains("4K") })
        assertTrue("Terrifier" !in names)
        assertTrue("Cooking Show" !in names)
        val arrival = recs.first { it.item.name == "Arrival" }
        assertTrue(arrival.reason.startsWith("Because you liked Dune"))
        assertTrue(arrival.reason.contains("Science Fiction"))
        val callMe = recs.firstOrNull {
            it.item.name == "Call Me By Your Name"
        }
        assertTrue(callMe == null || callMe.reason.contains("Timothee"))
    }

    @Test
    fun recommendationsNeedSeedsAndExcludeWatched() {
        val pool = listOf(item("1", "Arrival", genre = "Science Fiction"))
        assertTrue(
            Discovery.recommendationsExplained(emptyList(), pool = pool)
                .isEmpty(),
        )
        val seed = TasteSeed(
            name = "Dune", type = ContentType.VOD,
            genre = "Science Fiction", weight = 3.0,
            reasonPrefix = "Because you liked",
        )
        assertTrue(
            Discovery.recommendationsExplained(
                listOf(seed), pool = pool,
                excludeKeys = setOf("VOD_1"),
            ).isEmpty(),
        )
    }

    // --------------------------------------------------------- similar

    @Test
    fun similarRevivesForBareSeriesAndExplains() {
        // Bare catalog row: no genre/cast at all (the old row died here).
        val show = item(
            "10", "Mystery Show", ContentType.SERIES, categoryId = "7",
        )
        val pool = listOf(
            show,
            item(
                "11", "Same Category Show", ContentType.SERIES,
                categoryId = "7", added = 50,
            ),
            item(
                "12", "Other Show", ContentType.SERIES,
                categoryId = "9", added = 60,
            ),
            item(
                "13", "Hidden Show", ContentType.SERIES,
                categoryId = "7", added = 70,
            ),
        )
        val similar = Discovery.similarExplained(
            show, pool,
            categoryNames = mapOf("7" to "EN | Mystery"),
            tasteByKey = mapOf("SERIES_13" to TasteSignal.HIDDEN),
        )
        val names = similar.map { it.item.name }
        assertTrue(names.isNotEmpty())
        assertTrue("Same Category Show" in names)
        assertTrue("Hidden Show" !in names)
        assertTrue("Mystery Show" !in names)
        assertEquals(
            "From EN | Mystery",
            similar.first { it.item.name == "Same Category Show" }.reason,
        )
    }

    @Test
    fun similarReasonsUseCastAndGenre() {
        val movie = item(
            "1", "Heat", genre = "Crime / Drama",
            cast = "Al Pacino, Robert De Niro", categoryId = "1",
        )
        val pool = listOf(
            movie,
            item(
                "2", "Casino", genre = "Crime / Drama",
                cast = "Robert De Niro", categoryId = "2",
            ),
            item(
                "3", "Sicario", genre = "Crime / Thriller",
                cast = "Emily Blunt", categoryId = "3",
            ),
        )
        val similar = Discovery.similarExplained(movie, pool)
        val casino = similar.first { it.item.name == "Casino" }
        assertEquals("Also stars Robert De Niro", casino.reason)
        assertTrue(similar.all { it.reason.isNotBlank() })
    }

    // -------------------------------------------------------- versions

    @Test
    fun groupVersionsKeepsBestCopyAndRemakesSeparate() {
        val items = listOf(
            item("1", "Dune 4K", release = "2021", added = 300),
            item("2", "Dune FHD", release = "2021", added = 100),
            item("3", "Dune HD", release = "2021", added = 200),
            item("4", "Dune", release = "1984", added = 50),
            item("5", "Arrival", release = "2016", added = 10),
        )
        val groups = Discovery.groupVersions(items)
        assertEquals(3, groups.size)
        val dune2021 = groups.first {
            it.representative.releaseDate == "2021"
        }
        assertEquals("Dune FHD", dune2021.representative.name)
        assertEquals(
            listOf("Dune FHD", "Dune HD", "Dune 4K"),
            dune2021.versions.map { it.name },
        )
        assertEquals("FHD", Discovery.qualityLabel(dune2021.representative))
        assertEquals(
            "4K",
            Discovery.qualityLabel(dune2021.versions.last()),
        )
        val byKey = Discovery.versionsByItemKey(Catalog(vod = items))
        assertEquals(3, byKey["VOD_1"]?.size)
        assertEquals(3, byKey["VOD_2"]?.size)
        assertTrue("VOD_5" !in byKey)
    }

    // --------------------------------------------------------- browse

    private fun browsePool() = listOf(
        item(
            "1", "Alpha FHD", genre = "Action", release = "2024",
            added = 400,
        ),
        item(
            "2", "Alpha 4K", genre = "Action", release = "2024",
            added = 500,
        ),
        item(
            "3", "Beta", genre = "Comedy", release = "1995",
            added = 300,
        ),
        item(
            "4", "Gamma HD", genre = "Action / Thriller",
            release = "2015", added = 200,
        ),
        item(
            "5", "Delta", genre = "Drama", release = "2018",
            added = 100,
        ),
    )

    @Test
    fun browseDedupesToOneCardPerTitle() {
        val result = Discovery.browseList(
            browsePool(), null, "", SortMode.RECENT, hideAdult = false,
        )
        assertEquals(4, result.items.size)
        assertEquals(5, result.totalVersions)
        val alpha = result.items.first { it.name.startsWith("Alpha") }
        assertEquals("Alpha FHD", alpha.name)
        assertEquals(2, result.versionCounts["VOD_1"])
        // Dedupe off shows every copy.
        val all = Discovery.browseList(
            browsePool(), null, "", SortMode.RECENT, hideAdult = false,
            filters = Discovery.BrowseFilters(dedupe = false),
        )
        assertEquals(5, all.items.size)
    }

    @Test
    fun browseSortsAZ() {
        val result = Discovery.browseList(
            browsePool(), null, "", SortMode.NAME, hideAdult = false,
        )
        assertEquals(
            listOf("Alpha FHD", "Beta", "Delta", "Gamma HD"),
            result.items.map { it.name },
        )
    }

    @Test
    fun browseFiltersGenreYearDecadeQuality() {
        val action = Discovery.browseList(
            browsePool(), null, "", SortMode.NAME, hideAdult = false,
            filters = Discovery.BrowseFilters(genre = "Action"),
        )
        assertEquals(
            listOf("Alpha FHD", "Gamma HD"),
            action.items.map { it.name },
        )
        val nineties = Discovery.browseList(
            browsePool(), null, "", SortMode.NAME, hideAdult = false,
            filters = Discovery.BrowseFilters(decade = 1990),
        )
        assertEquals(listOf("Beta"), nineties.items.map { it.name })
        val range = Discovery.browseList(
            browsePool(), null, "", SortMode.NAME, hideAdult = false,
            filters = Discovery.BrowseFilters(
                yearFrom = 2016, yearTo = 2026,
            ),
        )
        assertEquals(
            listOf("Alpha FHD", "Delta"),
            range.items.map { it.name },
        )
        // Quality filter surfaces the matching copy as the card.
        val fourK = Discovery.browseList(
            browsePool(), null, "", SortMode.NAME, hideAdult = false,
            filters = Discovery.BrowseFilters(
                quality = Discovery.QualityFilter.UHD_4K,
            ),
        )
        assertEquals(listOf("Alpha 4K"), fourK.items.map { it.name })
    }

    @Test
    fun browseFiltersWatchedDownloadedAndTasteHidden() {
        val watched = Discovery.browseList(
            browsePool(), null, "", SortMode.NAME, hideAdult = false,
            filters = Discovery.BrowseFilters(
                watched = Discovery.WatchedFilter.WATCHED,
            ),
            watchedKeys = setOf("VOD_3"),
        )
        assertEquals(listOf("Beta"), watched.items.map { it.name })
        val unwatched = Discovery.browseList(
            browsePool(), null, "", SortMode.NAME, hideAdult = false,
            filters = Discovery.BrowseFilters(
                watched = Discovery.WatchedFilter.UNWATCHED,
            ),
            watchedKeys = setOf("VOD_3", "VOD_1", "VOD_2"),
        )
        assertTrue(unwatched.items.none { it.name.startsWith("Alpha") })
        val downloaded = Discovery.browseList(
            browsePool(), null, "", SortMode.NAME, hideAdult = false,
            filters = Discovery.BrowseFilters(downloadedOnly = true),
            downloadedKeys = setOf("VOD_5"),
        )
        assertEquals(listOf("Delta"), downloaded.items.map { it.name })
        val hidden = Discovery.browseList(
            browsePool(), null, "", SortMode.NAME, hideAdult = false,
            tasteHiddenKeys = setOf("VOD_1", "VOD_2"),
        )
        assertTrue(hidden.items.none { it.name.startsWith("Alpha") })
    }

    @Test
    fun browseFilterActiveCount() {
        assertEquals(0, Discovery.BrowseFilters().activeCount)
        assertEquals(
            3,
            Discovery.BrowseFilters(
                genre = "Action", decade = 2010, downloadedOnly = true,
            ).activeCount,
        )
    }
}
