package com.neo.novastream

import com.neo.novastream.data.AccountInfo
import com.neo.novastream.data.AppSettings
import com.neo.novastream.data.Catalog
import com.neo.novastream.data.CatalogQuery
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.ContinueItem
import com.neo.novastream.data.Discovery
import com.neo.novastream.data.DownloadEntry
import com.neo.novastream.data.DownloadSubtitle
import com.neo.novastream.data.FavGroup
import com.neo.novastream.data.FavItem
import com.neo.novastream.data.HiddenCategory
import com.neo.novastream.data.HistoryItem
import com.neo.novastream.data.MultiViewLayout
import com.neo.novastream.data.MultiViewState
import com.neo.novastream.data.Profile
import com.neo.novastream.data.SmartCollections
import com.neo.novastream.data.SortMode
import com.neo.novastream.data.StreamItem
import com.neo.novastream.data.TasteEntry
import com.neo.novastream.data.TasteSignal
import com.neo.novastream.data.ViewerMaturity
import com.neo.novastream.data.ViewerProfile
import com.neo.novastream.ui.BridgeUiState
import com.neo.novastream.ui.BrowseResultCache
import com.neo.novastream.ui.BrowseUiState
import com.neo.novastream.ui.DownloadsViewModel
import com.neo.novastream.ui.LocaleSupport
import com.neo.novastream.ui.ProgressState
import com.neo.novastream.ui.RecordingEngine
import com.neo.novastream.ui.SETTINGS_KEYWORDS
import com.neo.novastream.ui.UiState
import com.neo.novastream.ui.adultHidden
import com.neo.novastream.ui.bridgeDevicesText
import com.neo.novastream.ui.bridgeLastSyncedText
import com.neo.novastream.ui.browseBadgeLabel
import com.neo.novastream.ui.formatRecordingBytes
import com.neo.novastream.ui.hiddenKeys
import com.neo.novastream.ui.multiViewAssignSlot
import com.neo.novastream.ui.sameAs
import com.neo.novastream.ui.sameOrderedItemIds
import com.neo.novastream.ui.settingsAnyVisible
import com.neo.novastream.ui.settingsGroupVisible
import com.neo.novastream.ui.toBrowseSlice
import com.neo.novastream.ui.toDetailSlice
import com.neo.novastream.ui.toDownloadsSlice
import com.neo.novastream.ui.toHomeSlice
import com.neo.novastream.ui.toPlayerSlice
import com.neo.novastream.ui.toRootSlice
import com.neo.novastream.ui.toSearchSlice
import com.neo.novastream.ui.toSettingsSlice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Behavioral tests for K-Gene survivors (v1.2.235 batch). */
private fun item(id: String, type: ContentType = ContentType.VOD) =
    StreamItem(id = id, name = "Title $id", type = type, added = 1L)

private fun viewer(
    id: String,
    maturity: ViewerMaturity = ViewerMaturity.ADULT,
) = ViewerProfile(id = id, serverProfileId = "p1", name = "V$id", maturity = maturity)

private fun base(): UiState {
    val it1 = item("1")
    return UiState(
        profiles = listOf(Profile("p1", "One"), Profile("p2", "Two")),
        activeProfileId = "p1",
        viewerProfiles = listOf(viewer("v1"), viewer("v2")),
        activeViewerId = "v1",
        settings = AppSettings(accent = "cyan"),
        catalog = Catalog(fetchedAt = 123L),
        catalogLoading = false,
        catalogError = "err",
        favorites = listOf(FavItem("p1", ContentType.VOD, "1", "One")),
        adultUnlocked = false,
        ready = true,
        favoriteKeys = setOf("VOD_1"),
        heroItems = listOf(it1),
        heroProfileId = "p1",
        visibleCounts = Triple(1, 2, 3),
        homeAccount = AccountInfo(status = "Active"),
        itemIndex = mapOf("VOD_1" to it1),
        watchlist = listOf(FavItem("p1", ContentType.VOD, "2", "Two")),
        watchlistKeys = setOf("VOD_2"),
        favGroups = listOf(FavGroup("g1", "p1", "Group")),
        hiddenCategories = listOf(HiddenCategory("p1", ContentType.LIVE, "7")),
        searchHistory = listOf("query"),
        watchedKeys = setOf("VOD_3"),
        recentlyAdded = listOf(item("4")),
        topRated = listOf(item("5")),
        spotlightTitle = "Spot",
        spotlightItems = listOf(item("6")),
        smartCollections = listOf(SmartCollections.Collection("Coll", listOf(it1))),
        smartCollectionsKey = "key",
        derivedReady = true,
        serverNotice = "notice",
        showLoadingScreen = false,
        catalogUpdating = false,
        catalogRefreshPrompt = false,
        titleIndex = CatalogQuery.TitleIndex(emptyMap(), emptyMap()),
        tasteSignals = listOf(
            TasteEntry("p1", ContentType.VOD, "1", "One", signal = TasteSignal.LIKE),
        ),
        tasteByKey = mapOf("VOD_1" to TasteSignal.LIKE),
        catalogDiff = Discovery.CatalogDiff(newTitleKeys = setOf("VOD_9")),
        versionsByItemKey = mapOf("VOD_1" to listOf(it1)),
        newEpisodeIds = mapOf("p1_SERIES_42" to setOf("e6")),
    )
}

private fun flips(): List<Pair<String, (UiState) -> UiState>> = listOf(
    "profiles" to { it.copy(profiles = it.profiles + Profile("p3", "Three")) },
    "activeProfileId" to { it.copy(activeProfileId = "p2") },
    "viewerProfiles" to { it.copy(viewerProfiles = it.viewerProfiles + viewer("v3")) },
    "activeViewerId" to { it.copy(activeViewerId = "v2") },
    "settings" to { it.copy(settings = it.settings.copy(accent = "pink")) },
    "catalog" to { it.copy(catalog = Catalog(fetchedAt = 456L)) },
    "catalogLoading" to { it.copy(catalogLoading = true) },
    "catalogError" to { it.copy(catalogError = "other") },
    "favorites" to { it.copy(favorites = emptyList()) },
    "adultUnlocked" to { it.copy(adultUnlocked = true) },
    "ready" to { it.copy(ready = false) },
    "favoriteKeys" to { it.copy(favoriteKeys = setOf("VOD_1", "VOD_2")) },
    "heroItems" to { it.copy(heroItems = listOf(item("8"))) },
    "heroProfileId" to { it.copy(heroProfileId = "p2") },
    "visibleCounts" to { it.copy(visibleCounts = Triple(1, 2, 4)) },
    "homeAccount" to { it.copy(homeAccount = AccountInfo(status = "Expired")) },
    "itemIndex" to { it.copy(itemIndex = emptyMap()) },
    "watchlist" to { it.copy(watchlist = emptyList()) },
    "watchlistKeys" to { it.copy(watchlistKeys = emptySet()) },
    "favGroups" to { it.copy(favGroups = emptyList()) },
    "hiddenCategories" to { it.copy(hiddenCategories = emptyList()) },
    "searchHistory" to { it.copy(searchHistory = listOf("other")) },
    "watchedKeys" to { it.copy(watchedKeys = emptySet()) },
    "recentlyAdded" to { it.copy(recentlyAdded = emptyList()) },
    "topRated" to { it.copy(topRated = emptyList()) },
    "spotlightTitle" to { it.copy(spotlightTitle = "Other") },
    "spotlightItems" to { it.copy(spotlightItems = emptyList()) },
    "smartCollections" to { it.copy(smartCollections = emptyList()) },
    "smartCollectionsKey" to { it.copy(smartCollectionsKey = "other") },
    "derivedReady" to { it.copy(derivedReady = false) },
    "serverNotice" to { it.copy(serverNotice = "other") },
    "showLoadingScreen" to { it.copy(showLoadingScreen = true) },
    "catalogUpdating" to { it.copy(catalogUpdating = true) },
    "catalogRefreshPrompt" to { it.copy(catalogRefreshPrompt = true) },
    "titleIndex" to {
        it.copy(titleIndex = CatalogQuery.TitleIndex(mapOf("x" to emptyList()), emptyMap()))
    },
    "tasteSignals" to { it.copy(tasteSignals = emptyList()) },
    "tasteByKey" to { it.copy(tasteByKey = emptyMap()) },
    "catalogDiff" to { it.copy(catalogDiff = Discovery.CatalogDiff()) },
    "versionsByItemKey" to { it.copy(versionsByItemKey = emptyMap()) },
    "newEpisodeIds" to { it.copy(newEpisodeIds = emptyMap()) },
)

private fun cont(
    key: String = "VOD_1",
    profileId: String = "p1",
    viewerId: String = "v1",
    type: ContentType = ContentType.VOD,
    itemId: String = "1",
    episodeId: String = "",
    title: String = "One",
    icon: String = "icon",
    positionMs: Long = 10_000L,
    durationMs: Long = 100_000L,
) = ContinueItem(
    profileId = profileId, key = key, title = title, icon = icon, type = type,
    itemId = itemId, episodeId = episodeId, positionMs = positionMs,
    durationMs = durationMs, viewerId = viewerId,
)

private fun dl(
    id: Long,
    paused: Boolean = false,
    createdAt: Long = 0L,
    storageUri: String = "",
    sizeBytes: Long = 0L,
    subtitles: List<DownloadSubtitle> = emptyList(),
) = DownloadEntry(
    downloadId = id, title = "T$id", fileName = "t$id.mkv", createdAt = createdAt,
    storageUri = storageUri, sizeBytes = sizeBytes, paused = paused,
    subtitles = subtitles,
)

class MutationSlicesTest {

    @Test
    fun everySliceFieldFlipBreaksIdentity() {
        val b = base()
        val byName = flips().toMap()
        fun check(names: List<String>, same: (UiState, UiState) -> Boolean) {
            assertTrue("unchanged", same(b, b.copy()))
            for (name in names) {
                val changed = byName.getValue(name)(b)
                assertFalse("$name flip must break identity", same(b, changed))
            }
        }
        check(
            listOf(
                "ready", "showLoadingScreen", "settings", "profiles", "activeProfileId",
                "viewerProfiles", "activeViewerId", "catalog", "adultUnlocked",
                "favoriteKeys", "hiddenCategories", "tasteByKey", "catalogUpdating",
                "catalogRefreshPrompt", "catalogDiff",
            ),
        ) { x, y -> x.toRootSlice().sameAs(y.toRootSlice()) }
        check(
            listOf(
                "activeProfileId", "activeViewerId", "profiles", "viewerProfiles",
                "settings", "catalog", "catalogLoading", "catalogError", "adultUnlocked",
                "favoriteKeys", "favorites", "watchlist", "watchlistKeys", "favGroups",
                "hiddenCategories", "watchedKeys", "heroItems", "heroProfileId",
                "homeAccount", "itemIndex", "recentlyAdded", "topRated", "spotlightTitle",
                "spotlightItems", "smartCollections", "smartCollectionsKey", "derivedReady",
                "serverNotice", "visibleCounts", "tasteSignals", "tasteByKey", "catalogDiff",
                "versionsByItemKey", "newEpisodeIds",
            ),
        ) { x, y -> x.toHomeSlice().sameAs(y.toHomeSlice()) }
        check(
            listOf(
                "catalog", "settings", "adultUnlocked", "activeViewerId", "catalogLoading",
                "catalogError", "hiddenCategories", "activeProfileId", "favoriteKeys",
                "watchedKeys", "tasteByKey", "versionsByItemKey", "catalogDiff",
                "newEpisodeIds",
            ),
        ) { x, y -> x.toBrowseSlice().sameAs(y.toBrowseSlice()) }
        check(
            listOf(
                "catalog", "settings", "adultUnlocked", "activeViewerId", "searchHistory",
                "heroItems", "topRated", "recentlyAdded", "hiddenCategories",
                "activeProfileId", "titleIndex", "favoriteKeys", "watchedKeys",
            ),
        ) { x, y -> x.toSearchSlice().sameAs(y.toSearchSlice()) }
        check(
            listOf(
                "activeProfileId", "catalog", "tasteByKey", "newEpisodeIds", "catalogDiff",
                "versionsByItemKey", "favoriteKeys", "watchedKeys", "favGroups",
            ),
        ) { x, y -> x.toDetailSlice().sameAs(y.toDetailSlice()) }
        check(
            listOf(
                "settings", "profiles", "activeProfileId", "viewerProfiles",
                "activeViewerId", "adultUnlocked", "catalog", "favorites",
            ),
        ) { x, y -> x.toSettingsSlice().sameAs(y.toSettingsSlice()) }
        check(
            listOf(
                "activeProfileId", "activeViewerId", "viewerProfiles", "settings",
                "adultUnlocked", "hiddenCategories", "itemIndex",
            ),
        ) { x, y -> x.toDownloadsSlice().sameAs(y.toDownloadsSlice()) }
        // Player slice projection (data class).
        val player = b.toPlayerSlice()
        assertEquals(b.settings, player.settings)
        assertEquals(b.adultUnlocked, player.adultUnlocked)
        assertEquals(b.activeProfileId, player.activeProfileId)
        assertFalse(player == b.copy(adultUnlocked = true).toPlayerSlice())
        assertFalse(player == b.copy(activeProfileId = "p2").toPlayerSlice())
        assertFalse(
            player == b.copy(settings = b.settings.copy(accent = "pink")).toPlayerSlice(),
        )
    }

    @Test
    fun sliceIdentityVsValueBoundaries() {
        val b = base()
        // Equal-but-new collection: identity compare -> not same.
        val newKeys = b.copy(favoriteKeys = setOf("VOD_1"))
        assertFalse(b.toRootSlice().sameAs(newKeys.toRootSlice()))
        assertFalse(b.toHomeSlice().sameAs(newKeys.toHomeSlice()))
        assertFalse(b.toBrowseSlice().sameAs(newKeys.toBrowseSlice()))
        assertFalse(b.toSearchSlice().sameAs(newKeys.toSearchSlice()))
        assertFalse(b.toDetailSlice().sameAs(newKeys.toDetailSlice()))
        // Equal-but-new settings / strings / Triple: value compare -> same.
        val valueCopy = b.copy(
            settings = AppSettings(accent = "cyan"),
            catalogError = String(charArrayOf('e', 'r', 'r')),
            visibleCounts = Triple(1, 2, 3),
            spotlightTitle = String(charArrayOf('S', 'p', 'o', 't')),
            serverNotice = String(charArrayOf('n', 'o', 't', 'i', 'c', 'e')),
        )
        assertTrue(b.toHomeSlice().sameAs(valueCopy.toHomeSlice()))
        assertTrue(b.toBrowseSlice().sameAs(valueCopy.toBrowseSlice()))
        // Null vs value strings differ.
        assertFalse(b.toHomeSlice().sameAs(b.copy(catalogError = null).toHomeSlice()))
        assertFalse(b.toHomeSlice().sameAs(b.copy(serverNotice = null).toHomeSlice()))
        // equals/hashCode contract.
        assertEquals(b.toRootSlice(), b.copy().toRootSlice())
        assertEquals(b.toRootSlice().hashCode(), b.copy().toRootSlice().hashCode())
        assertEquals(b.toBrowseSlice(), b.copy().toBrowseSlice())
        assertEquals(b.toSearchSlice(), b.copy().toSearchSlice())
        assertEquals(b.toDetailSlice(), b.copy().toDetailSlice())
        assertEquals(b.toSettingsSlice(), b.copy().toSettingsSlice())
        assertEquals(b.toDownloadsSlice(), b.copy().toDownloadsSlice())
        assertFalse(b.toRootSlice().equals("x"))
        assertFalse(b.toSearchSlice().equals(42))
        assertFalse(b.toDownloadsSlice().equals("x"))
    }

    @Test
    fun settingsSliceProjectionsAndActiveLookups() {
        val b = base()
        assertEquals(123L, b.toSettingsSlice().catalogFetchedAt)
        assertEquals(1, b.toSettingsSlice().favoritesCount)
        val noCatalog = b.copy(catalog = null, favorites = emptyList())
        assertEquals(0L, noCatalog.toSettingsSlice().catalogFetchedAt)
        assertEquals(0, noCatalog.toSettingsSlice().favoritesCount)
        // First match wins on duplicate ids; missing/empty -> null.
        val dup = b.copy(
            viewerProfiles = listOf(viewer("v1"), viewer("v1", ViewerMaturity.KIDS)),
            profiles = listOf(Profile("p1", "First"), Profile("p1", "Second")),
        )
        assertEquals(ViewerMaturity.ADULT, dup.toRootSlice().activeViewer?.maturity)
        assertEquals("First", dup.toHomeSlice().activeProfile?.name)
        assertEquals("First", dup.toSettingsSlice().activeProfile?.name)
        assertNull(b.copy(activeViewerId = "missing").toRootSlice().activeViewer)
        assertNull(b.copy(viewerProfiles = emptyList()).toDownloadsSlice().activeViewer)
        assertNull(b.copy(activeProfileId = "missing").toHomeSlice().activeProfile)
        assertSame(b.viewerProfiles[0], b.toBrowseSlice().activeViewer)
        assertSame(b.viewerProfiles[0], b.toSearchSlice().activeViewer)
        assertNull(b.copy(activeViewerId = "missing").toBrowseSlice().activeViewer)
    }

    @Test
    fun progressSameForHomeEveryFieldAndBuckets() {
        val history = listOf(HistoryItem("p1", ContentType.VOD, "1", "One"))
        val a = ProgressState(history, listOf(cont()))
        assertTrue(a.sameForHome(ProgressState(history, listOf(cont()))))
        assertTrue(a.sameForHome(a.copy()))
        // History identity, not equality.
        assertFalse(
            a.sameForHome(
                ProgressState(
                    listOf(HistoryItem("p1", ContentType.VOD, "1", "One")),
                    listOf(cont()),
                ),
            ),
        )
        val variants = listOf(
            cont(key = "VOD_2"), cont(profileId = "p2"), cont(viewerId = "v2"),
            cont(type = ContentType.SERIES), cont(itemId = "2"),
            cont(episodeId = "e1"), cont(title = "Two"), cont(icon = "other"),
            cont(durationMs = 200_000L),
        )
        for (v in variants) {
            assertFalse("$v", a.sameForHome(ProgressState(history, listOf(v))))
        }
        // Size differs; one of two rows differs (all, not any).
        assertFalse(a.sameForHome(ProgressState(history, emptyList())))
        val two = ProgressState(history, listOf(cont(), cont(key = "VOD_2", itemId = "2")))
        assertFalse(
            two.sameForHome(
                ProgressState(history, listOf(cont(), cont(key = "VOD_9", itemId = "9"))),
            ),
        )
        // Percent buckets: 10_000..10_999 same, 9_999 differs.
        assertTrue(
            a.sameForHome(ProgressState(history, listOf(cont(positionMs = 10_999L)))),
        )
        assertFalse(
            a.sameForHome(ProgressState(history, listOf(cont(positionMs = 9_999L)))),
        )
        assertFalse(
            a.sameForHome(ProgressState(history, listOf(cont(positionMs = 11_000L)))),
        )
        // Unknown/negative duration: 30s buckets.
        val unknown = ProgressState(history, listOf(cont(positionMs = 0L, durationMs = 0L)))
        assertTrue(
            unknown.sameForHome(
                ProgressState(history, listOf(cont(positionMs = 29_999L, durationMs = 0L))),
            ),
        )
        assertFalse(
            unknown.sameForHome(
                ProgressState(history, listOf(cont(positionMs = 30_000L, durationMs = 0L))),
            ),
        )
        val negative = ProgressState(history, listOf(cont(positionMs = 0L, durationMs = -5L)))
        assertFalse(
            negative.sameForHome(
                ProgressState(history, listOf(cont(positionMs = 30_000L, durationMs = -5L))),
            ),
        )
        // Large duration: percent bucket, not 30s bucket.
        val large = ProgressState(
            history, listOf(cont(positionMs = 0L, durationMs = 10_000_000L)),
        )
        assertTrue(
            large.sameForHome(
                ProgressState(
                    history,
                    listOf(cont(positionMs = 99_999L, durationMs = 10_000_000L)),
                ),
            ),
        )
        assertFalse(
            large.sameForHome(
                ProgressState(
                    history,
                    listOf(cont(positionMs = 100_000L, durationMs = 10_000_000L)),
                ),
            ),
        )
    }

}

class MutationDownloadsSyncTest {

    @Test
    fun downloadsZeroIdBoundariesAndPredicates() {
        val entries = listOf(dl(-1, paused = true), dl(0, paused = true), dl(5, paused = true), dl(-2))
        assertEquals(setOf(-1L), DownloadsViewModel.restoredPausedIds(entries))
        assertEquals(
            setOf(-1L),
            DownloadsViewModel.restoredPausedIds(listOf(dl(-1, true), dl(-1, true))),
        )
        // markPaused only target, untouched rows same instance.
        val marked = DownloadsViewModel.markPaused(entries, -2L, true)
        assertTrue(marked[3].paused)
        assertSame(entries[0], marked[0])
        assertSame(entries[1], marked[1])
        assertEquals(entries, DownloadsViewModel.markPaused(entries, -99L, true))
        assertSame(entries[0], DownloadsViewModel.markPaused(entries, -1L, true)[0])
        assertFalse(DownloadsViewModel.markPaused(entries, -1L, false)[0].paused)
        // Interrupted predicate: every conjunct flips both functions.
        val interrupted = dl(-1)
        assertTrue(
            DownloadsViewModel.markInterruptedAsPaused(
                listOf(interrupted), emptySet(), emptySet(),
            )[0].paused,
        )
        assertEquals(
            listOf(interrupted),
            DownloadsViewModel.autoResumeEntries(listOf(interrupted), emptySet(), emptySet()),
        )
        val blockers: List<Pair<DownloadEntry, Pair<Set<Long>, Set<Long>>>> = listOf(
            dl(0) to (emptySet<Long>() to emptySet<Long>()),
            dl(5) to (emptySet<Long>() to emptySet<Long>()),
            dl(-1, paused = true) to (emptySet<Long>() to emptySet<Long>()),
            dl(-1) to (setOf(-1L) to emptySet<Long>()),
            dl(-1) to (emptySet<Long>() to setOf(-1L)),
            dl(-1, storageUri = "content://x") to (emptySet<Long>() to emptySet<Long>()),
            dl(-1, sizeBytes = 1L) to (emptySet<Long>() to emptySet<Long>()),
        )
        for ((entry, sets) in blockers) {
            val out = DownloadsViewModel.markInterruptedAsPaused(
                listOf(entry), sets.first, sets.second,
            )
            assertSame("$entry", entry, out[0])
            assertTrue(
                DownloadsViewModel.autoResumeEntries(
                    listOf(entry), sets.first, sets.second,
                ).isEmpty(),
            )
        }
        // Odd boundaries still interrupted.
        assertTrue(
            DownloadsViewModel.autoResumeEntries(
                listOf(dl(-1, sizeBytes = -5L)), emptySet(), emptySet(),
            ).isNotEmpty(),
        )
        assertTrue(
            DownloadsViewModel.autoResumeEntries(
                listOf(dl(-1, storageUri = " ")), emptySet(), emptySet(),
            ).isNotEmpty(),
        )
        // Both predicates agree on a mixed list.
        val mixed = listOf(dl(-1), dl(-2, paused = true), dl(0), dl(-3, sizeBytes = 9L), dl(-4))
        assertEquals(
            DownloadsViewModel.autoResumeEntries(mixed, emptySet(), emptySet()).map { it.downloadId },
            DownloadsViewModel.markInterruptedAsPaused(mixed, emptySet(), emptySet())
                .filter { it.paused && it.downloadId in setOf(-1L, -4L) }
                .map { it.downloadId },
        )
    }

    @Test
    fun downloadsSubtitleNeedsAndRetryCap() {
        assertFalse(DownloadsViewModel.needsSubtitle(dl(-1), ""))
        assertFalse(DownloadsViewModel.needsSubtitle(dl(-1), " "))
        assertTrue(DownloadsViewModel.needsSubtitle(dl(-1), "ar"))
        assertFalse(
            DownloadsViewModel.needsSubtitle(
                dl(-1, subtitles = listOf(DownloadSubtitle("AR", "Arabic", "a.srt"))), "ar",
            ),
        )
        assertTrue(
            DownloadsViewModel.needsSubtitle(
                dl(-1, subtitles = listOf(DownloadSubtitle("ar", "Arabic", ""))), "ar",
            ),
        )
        assertTrue(
            DownloadsViewModel.needsSubtitle(
                dl(-1, subtitles = listOf(DownloadSubtitle("en", "English", "e.srt"))), "ar",
            ),
        )
        val many = (1L..11L).map { dl(-it, createdAt = it) }
        val retry = DownloadsViewModel.subtitleRetryEntries(many, "ar")
        assertEquals((11L downTo 2L).map { -it }, retry.map { it.downloadId })
        assertTrue(DownloadsViewModel.subtitleRetryEntries(many, "ar", cap = 0).isEmpty())
        assertTrue(DownloadsViewModel.subtitleRetryEntries(many, "ar", cap = -5).isEmpty())
        assertEquals(
            listOf(-11L),
            DownloadsViewModel.subtitleRetryEntries(many, "ar", cap = 1).map { it.downloadId },
        )
        // Newest already subtitled: oldest included (filter before cap).
        val newestDone = many.map {
            if (it.downloadId == -11L) {
                it.copy(subtitles = listOf(DownloadSubtitle("ar", "Arabic", "a.srt")))
            } else {
                it
            }
        }
        assertEquals(
            (10L downTo 1L).map { -it },
            DownloadsViewModel.subtitleRetryEntries(newestDone, "ar").map { it.downloadId },
        )
    }

    @Test
    fun localeChosenLanguageWins() {
        assertTrue(LocaleSupport.isRtl("ar", "en"))
        assertFalse(LocaleSupport.isRtl("en", "ar"))
        assertTrue(LocaleSupport.isRtl("", "ar"))
        assertFalse(LocaleSupport.isRtl("", "en"))
        assertTrue(LocaleSupport.isArabic("AR-EG", "en"))
        assertFalse(LocaleSupport.isArabic("en", "ar"))
    }

    @Test
    fun bridgeSyncTextBoundaries() {
        val now = System.currentTimeMillis()
        fun bridge(
            ageMs: Long,
            device: String = "GT 6",
            syncing: Boolean = false,
            status: String = "ok",
            names: List<String> = emptyList(),
        ) = BridgeUiState(
            lastSyncedAtMs = now - ageMs, deviceName = device,
            syncing = syncing, status = status, deviceNames = names,
        )
        assertEquals("Syncing…", bridgeLastSyncedText(bridge(0, syncing = true, status = "error")))
        assertEquals("Syncing…", bridgeLastSyncedText(bridge(0, status = "syncing")))
        assertEquals("Never", bridgeLastSyncedText(BridgeUiState(lastSyncedAtMs = 0L)))
        assertEquals("Never", bridgeLastSyncedText(BridgeUiState(lastSyncedAtMs = -1L)))
        assertEquals("Just now · GT 6", bridgeLastSyncedText(bridge(5_000L)))
        assertEquals("1m ago · GT 6", bridgeLastSyncedText(bridge(95_000L)))
        assertEquals("59m ago · GT 6", bridgeLastSyncedText(bridge(3_595_000L)))
        assertEquals("1h ago · GT 6", bridgeLastSyncedText(bridge(3_605_000L)))
        assertEquals("23h ago · GT 6", bridgeLastSyncedText(bridge(86_395_000L)))
        assertTrue(bridgeLastSyncedText(bridge(86_405_000L)).endsWith(" · GT 6"))
        assertFalse(bridgeLastSyncedText(bridge(86_405_000L)).contains("ago"))
        assertEquals("Just now · GT 6", bridgeLastSyncedText(bridge(-60_000L)))
        assertEquals("Just now · GT 6", bridgeLastSyncedText(bridge(1_000L, "realme GT 6")))
        assertEquals(
            "Just now · Galaxy S24",
            bridgeLastSyncedText(bridge(1_000L, "samsung Galaxy S24")),
        )
        assertEquals(
            "Just now · Realme GT 6",
            bridgeLastSyncedText(bridge(1_000L, "Realme GT 6")),
        )
        assertEquals("Just now · X", bridgeLastSyncedText(bridge(1_000L, "realme samsung X")))
        assertEquals("Just now · This phone", bridgeLastSyncedText(bridge(1_000L, "realme ")))
        assertEquals("Just now · This phone", bridgeLastSyncedText(bridge(1_000L, "")))
        // Devices text.
        assertEquals("This phone", bridgeDevicesText(bridge(0)))
        assertEquals("This phone", bridgeDevicesText(bridge(0, names = listOf("", " "))))
        assertEquals("This phone", bridgeDevicesText(bridge(0, names = listOf("GT 6"))))
        assertEquals("iPad", bridgeDevicesText(bridge(0, names = listOf("iPad"))))
        assertEquals("A · B", bridgeDevicesText(bridge(0, names = listOf("A", "B"))))
        assertEquals("A · B +1", bridgeDevicesText(bridge(0, names = listOf("A", "B", "C"))))
        assertEquals(
            "A · B +3",
            bridgeDevicesText(bridge(0, names = listOf("A", "B", "C", "D", "E"))),
        )
        assertEquals(
            "A · B +1",
            bridgeDevicesText(bridge(0, names = listOf("", "A", "B", "C"))),
        )
        assertEquals("A · A", bridgeDevicesText(bridge(0, names = listOf("A", "A"))))
    }

    @Test
    fun settingsSearchVisibility() {
        val sync = SETTINGS_KEYWORDS.getValue("sync")
        assertTrue(settingsGroupVisible("", "anything"))
        assertTrue(settingsGroupVisible("   ", ""))
        assertTrue(settingsGroupVisible("sync pairing", sync))
        assertTrue(settingsGroupVisible("pairing sync", sync))
        assertFalse(settingsGroupVisible("sync zzz", sync))
        assertTrue(settingsGroupVisible("SYNC", sync))
        assertTrue(settingsGroupVisible("sync" + "\t" + "pairing" + "\n" + "code", sync))
        assertTrue(settingsGroupVisible("pair", sync))
        assertTrue(settingsGroupVisible("المزامنة", sync))
        assertTrue(settingsGroupVisible("cast", SETTINGS_KEYWORDS.getValue("appearance")))
        assertFalse(settingsGroupVisible("cast", sync))
        assertTrue(settingsAnyVisible("buffer", ""))
        assertFalse(settingsAnyVisible("zzzzqq", ""))
        assertTrue(settingsAnyVisible("", ""))
        // Profile name search is case-insensitive.
        assertTrue(settingsAnyVisible("myserver", "MyServer"))
        assertTrue(settingsAnyVisible("MYSERVER", "myserver"))
    }

}

class MutationScreensTest {

    @Test
    fun adultHiddenHiddenKeysBadgeEveryOverload() {
        fun state(parental: Boolean, unlocked: Boolean, maturity: ViewerMaturity?) = base().copy(
            settings = AppSettings(parentalEnabled = parental),
            adultUnlocked = unlocked,
            viewerProfiles = if (maturity == null) emptyList() else listOf(viewer("v1", maturity)),
            activeViewerId = "v1",
            hiddenCategories = listOf(
                HiddenCategory("p1", ContentType.LIVE, "7"),
                HiddenCategory("p1", ContentType.VOD, "7"),
                HiddenCategory("p2", ContentType.LIVE, "9"),
            ),
            activeProfileId = "p1",
        )
        val cases = listOf(
            Triple(true, false, ViewerMaturity.ADULT) to true,
            Triple(true, true, ViewerMaturity.ADULT) to false,
            Triple(false, false, ViewerMaturity.ADULT) to false,
            Triple(false, true, ViewerMaturity.ADULT) to false,
            Triple(false, false, ViewerMaturity.KIDS) to true,
            Triple(true, true, ViewerMaturity.KIDS) to true,
            Triple(false, false, ViewerMaturity.TEEN) to true,
            Triple(false, false, null) to false,
            Triple(true, false, null) to true,
        )
        for ((input, expected) in cases) {
            val s = state(input.first, input.second, input.third)
            assertEquals("$input ui", expected, adultHidden(s))
            assertEquals("$input root", expected, adultHidden(s.toRootSlice()))
            assertEquals("$input downloads", expected, adultHidden(s.toDownloadsSlice()))
            assertEquals("$input browse", expected, adultHidden(s.toBrowseSlice()))
            assertEquals("$input search", expected, adultHidden(s.toSearchSlice()))
            assertEquals("$input home", expected, adultHidden(s.toHomeSlice()))
        }
        val s = state(false, false, ViewerMaturity.ADULT)
        val expectedKeys = setOf("LIVE_7", "VOD_7")
        assertEquals(expectedKeys, hiddenKeys(s))
        assertEquals(expectedKeys, hiddenKeys(s.toRootSlice()))
        assertEquals(expectedKeys, hiddenKeys(s.toDownloadsSlice()))
        assertEquals(expectedKeys, hiddenKeys(s.toBrowseSlice()))
        assertEquals(expectedKeys, hiddenKeys(s.toSearchSlice()))
        assertEquals(expectedKeys, hiddenKeys(s.toHomeSlice()))
        assertTrue(hiddenKeys(s.copy(hiddenCategories = emptyList())).isEmpty())
        // Badges: NEW EP beats NEW; wrong profile/type/empty -> null; Live never.
        val series = item("42", ContentType.SERIES)
        fun badgeState(
            newEps: Map<String, Set<String>>,
            diff: Discovery.CatalogDiff = Discovery.CatalogDiff(),
        ) = base().copy(newEpisodeIds = newEps, catalogDiff = diff)
        val exact = badgeState(mapOf("p1_SERIES_42" to setOf("e6")))
        assertEquals("NEW EP", browseBadgeLabel(exact, series))
        assertEquals("NEW EP", browseBadgeLabel(exact.toBrowseSlice(), series))
        assertEquals("NEW EP", browseBadgeLabel(exact.toHomeSlice(), series))
        assertEquals("NEW EP", browseBadgeLabel(exact.toDetailSlice(), series))
        assertNull(browseBadgeLabel(badgeState(mapOf("p2_SERIES_42" to setOf("e6"))), series))
        assertNull(browseBadgeLabel(badgeState(mapOf("p1_VOD_42" to setOf("e6"))), series))
        assertNull(browseBadgeLabel(badgeState(mapOf("p1_SERIES_42" to emptySet())), series))
        val diffOnly = badgeState(
            emptyMap(), Discovery.CatalogDiff(newTitleKeys = setOf("SERIES_42")),
        )
        assertEquals("NEW", browseBadgeLabel(diffOnly, series))
        val both = badgeState(
            mapOf("p1_SERIES_42" to setOf("e6")),
            Discovery.CatalogDiff(newTitleKeys = setOf("SERIES_42")),
        )
        assertEquals("NEW EP", browseBadgeLabel(both, series))
        assertNull(browseBadgeLabel(exact, item("42", ContentType.LIVE)))
    }

    @Test
    fun multiViewAssignSlotBoundaries() {
        val empty = MultiViewState(
            layout = MultiViewLayout.SPLIT_2, slotChannelIds = listOf(null, null),
        )
        val one = multiViewAssignSlot(empty, 0, "a")
        assertEquals(listOf("a", null), one.slotChannelIds)
        assertEquals(0, one.focusedIndex)
        // Existing slot 0 moved to target 1 (swap, focus follows).
        val moved = multiViewAssignSlot(one, 1, "a")
        assertEquals(listOf(null, "a"), moved.slotChannelIds)
        assertEquals(1, moved.focusedIndex)
        // Same slot: focus only.
        val same = multiViewAssignSlot(one, 0, "a")
        assertEquals(listOf("a", null), same.slotChannelIds)
        // Occupied target replaced, other slot kept.
        val full = MultiViewState(
            layout = MultiViewLayout.SPLIT_2, slotChannelIds = listOf("a", "b"),
            focusedIndex = 0, audioIndex = 0,
        )
        val replaced = multiViewAssignSlot(full, 1, "c")
        assertEquals(listOf("a", "c"), replaced.slotChannelIds)
        assertEquals(1, replaced.focusedIndex)
        // Landed slot 0 (empty state, target 1): ends in target.
        val landed = multiViewAssignSlot(empty, 1, "z")
        assertEquals(listOf(null, "z"), landed.slotChannelIds)
        assertEquals(1, landed.focusedIndex)
        // Out-of-range index opens normally.
        val opened = multiViewAssignSlot(empty, 9, "q")
        assertTrue("q" in opened.slotChannelIds)
    }

    @Test
    fun recordingHlsAndBytesBoundaries() {
        val base = "https://cdn.example.com/live/index.m3u8"
        fun media(text: String) =
            RecordingEngine.parseHlsPlaylist(text, base) as? RecordingEngine.HlsPlaylist.Media
        assertNull(RecordingEngine.parseHlsPlaylist("", base))
        assertNull(RecordingEngine.parseHlsPlaylist("#EXTM3U-X" + "\n" + "seg.ts", base))
        assertNull(RecordingEngine.parseHlsPlaylist("#extm3u" + "\n" + "seg.ts", base))
        assertNull(RecordingEngine.parseHlsPlaylist("not a playlist", base))
        val trimmed = media(listOf("  ", "  #EXTM3U  ", "  seg1.ts  ", "").joinToString("\n"))
        assertEquals(listOf("https://cdn.example.com/live/seg1.ts"), trimmed?.segments)
        val master = RecordingEngine.parseHlsPlaylist(
            "#EXTM3U" + "\n" + "#EXT-X-STREAM-INF:BANDWIDTH=1" + "\n" + "v.m3u8", base,
        )
        assertTrue(master is RecordingEngine.HlsPlaylist.Master)
        val none = media("#EXTM3U" + "" + "\n" + "" + "#EXT-X-KEY:METHOD=NONE" + "" + "\n" + "" + "seg.ts")
        assertEquals(false, none?.encrypted)
        val enc = media("#EXTM3U" + "\n" + "#EXT-X-KEY:METHOD=AES-128,URI='k'" + "\n" + "seg.ts")
        assertEquals(true, enc?.encrypted)
        val noMethod = media("#EXTM3U" + "\n" + "#EXT-X-KEY:URI='k'" + "\n" + "seg.ts")
        assertEquals(true, noMethod?.encrypted)
        assertEquals(6L, media("#EXTM3U" + "\n" + "seg.ts")?.targetDurationSec)
        assertEquals(6L, media("#EXTM3U" + "\n" + "#EXT-X-TARGETDURATION:abc" + "\n" + "seg.ts")?.targetDurationSec)
        assertEquals(1L, media("#EXTM3U" + "\n" + "#EXT-X-TARGETDURATION:0" + "\n" + "seg.ts")?.targetDurationSec)
        assertEquals(1L, media("#EXTM3U" + "\n" + "#EXT-X-TARGETDURATION:-5" + "\n" + "seg.ts")?.targetDurationSec)
        assertEquals(10L, media("#EXTM3U" + "\n" + "#EXT-X-TARGETDURATION:10" + "\n" + "seg.ts")?.targetDurationSec)
        assertEquals(0L, media("#EXTM3U" + "\n" + "#EXT-X-MEDIA-SEQUENCE:abc" + "\n" + "seg.ts")?.mediaSequence)
        assertEquals(7L, media("#EXTM3U" + "\n" + "#EXT-X-MEDIA-SEQUENCE:7" + "\n" + "seg.ts")?.mediaSequence)
        assertEquals(-3L, media("#EXTM3U" + "\n" + "#EXT-X-MEDIA-SEQUENCE:-3" + "\n" + "seg.ts")?.mediaSequence)
        val resolved = media(
            listOf("#EXTM3U", "https://other.example.com/a.ts", "ftp://bad/b.ts", "//cdn2.example.com/c.ts", "../d.ts", "seg.ts", "seg.ts").joinToString("\n"),
        )
        assertEquals(
            listOf(
                "https://other.example.com/a.ts",
                "https://cdn2.example.com/c.ts",
                "https://cdn.example.com/d.ts",
                "https://cdn.example.com/live/seg.ts",
                "https://cdn.example.com/live/seg.ts",
            ),
            resolved?.segments,
        )
        // Bytes exact boundaries.
        assertEquals("0 B", formatRecordingBytes(0L))
        assertEquals("-5 B", formatRecordingBytes(-5L))
        assertEquals("1023 B", formatRecordingBytes(1023L))
        assertEquals("1 KB", formatRecordingBytes(1024L))
        assertEquals("1 KB", formatRecordingBytes(1536L))
        assertEquals("1023 KB", formatRecordingBytes(1_048_575L))
        assertEquals("1 MB", formatRecordingBytes(1_048_576L))
        assertEquals("1023 MB", formatRecordingBytes(1_073_741_823L))
        assertEquals("1.0 GB", formatRecordingBytes(1_073_741_824L))
        assertEquals("1.5 GB", formatRecordingBytes(1_610_612_736L))
    }

    @Test
    fun browseScrollCacheAndOrderedIds() {
        val state = BrowseUiState(SortMode.RECENT)
        val first = state.scrollFor("k0")
        assertSame(first, state.scrollFor("k0"))
        for (i in 1..23) state.scrollFor("k$i")
        assertEquals(24, state.scrollByFilterSnapshot().size)
        // Touch k0 (access order), add k24: k1 evicted, k0 retained.
        assertSame(first, state.scrollFor("k0"))
        state.scrollFor("k24")
        assertEquals(24, state.scrollByFilterSnapshot().size)
        assertSame(first, state.scrollFor("k0"))
        val k1New = state.scrollFor("k1")
        assertNotSame(k1New, state.scrollFor("k2"))
        // Ordered ids.
        val a = listOf(item("1"), item("2", ContentType.SERIES))
        assertTrue(sameOrderedItemIds(a, a))
        assertTrue(
            sameOrderedItemIds(
                a, listOf(item("1"), item("2", ContentType.SERIES)),
            ),
        )
        assertFalse(sameOrderedItemIds(a, a.reversed()))
        assertFalse(sameOrderedItemIds(a, listOf(item("1"), item("2", ContentType.VOD))))
        assertFalse(sameOrderedItemIds(a, listOf(item("1"))))
        assertTrue(sameOrderedItemIds(emptyList(), emptyList()))
    }

    @Test
    fun browseResultCacheBoundaries() {
        BrowseResultCache.clear()
        try {
            val catalog = Any()
            val other = Any()
            fun result(n: Int) = Discovery.BrowseResult(
                items = (1..n).map { item("$it") },
            )
            BrowseResultCache.put("a", catalog, result(3))
            assertEquals(3, BrowseResultCache.get("a", catalog)?.items?.size)
            assertNull(BrowseResultCache.get("a", other))
            assertTrue(BrowseResultCache.isCurrent(catalog))
            assertFalse(BrowseResultCache.isCurrent(other))
            // Refresh generation: previous entry stays as
            // stale instant paint (v1.2.379), exact-generation
            // get for the new catalog is still empty, and a
            // stale-generation put is refused.
            BrowseResultCache.evictStale(other)
            assertEquals(3, BrowseResultCache.entry("a", other)?.result?.items?.size)
            assertNull(BrowseResultCache.get("a", other))
            BrowseResultCache.put("b", catalog, result(2))
            assertNull(BrowseResultCache.get("b", catalog))
            BrowseResultCache.put("b", other, result(2))
            assertEquals(2, BrowseResultCache.get("b", other)?.items?.size)
            // Latest-default marker, cleared by clear().
            BrowseResultCache.markLatestDefault(ContentType.VOD, "hash1")
            assertTrue(BrowseResultCache.isLatestDefault(ContentType.VOD, "hash1"))
            assertFalse(BrowseResultCache.isLatestDefault(ContentType.VOD, "hash2"))
            assertFalse(BrowseResultCache.isLatestDefault(ContentType.SERIES, "hash1"))
            BrowseResultCache.clear()
            assertFalse(BrowseResultCache.isCurrent(other))
            assertFalse(BrowseResultCache.isLatestDefault(ContentType.VOD, "hash1"))
            assertNull(BrowseResultCache.get("b", other))
            // Entry cap exact: 12 retained, 13th evicts oldest non-default.
            val gen = Any()
            for (i in 0..11) BrowseResultCache.put("k$i", gen, result(1))
            for (i in 0..11) {
                assertTrue("k$i", BrowseResultCache.get("k$i", gen) != null)
            }
            BrowseResultCache.put("k12", gen, result(1))
            assertNull(BrowseResultCache.get("k0", gen))
            assertTrue(BrowseResultCache.get("k1", gen) != null)
            assertTrue(BrowseResultCache.get("k12", gen) != null)
            // Pinned cap: single oversized current entry retained.
            BrowseResultCache.clear()
            val gen2 = Any()
            val big = Discovery.BrowseResult(items = (1..160_001).map { item("$it") })
            BrowseResultCache.put("big", gen2, big)
            assertTrue(BrowseResultCache.get("big", gen2) != null)
            // Key sensitivity.
            val filters = Discovery.BrowseFilters()
            fun key(
                type: ContentType = ContentType.VOD,
                profile: String = "p1",
                category: String? = null,
                watched: Set<String> = emptySet(),
                downloaded: Set<String> = emptySet(),
                f: Discovery.BrowseFilters = filters,
            ) = BrowseResultCache.key(
                type, profile, "v1", category, "", SortMode.RECENT, false,
                emptySet(), f, emptySet(), watched, downloaded,
            )
            assertEquals(key(category = null), key(category = ""))
            assertFalse(key() == key(type = ContentType.SERIES))
            assertFalse(key() == key(profile = "p2"))
            assertFalse(key() == key(category = "7"))
            // Watched keys only matter when filter is not ANY.
            assertEquals(key(watched = setOf("a")), key(watched = setOf("b")))
            val watchedFilter = Discovery.BrowseFilters(
                watched = Discovery.WatchedFilter.UNWATCHED,
            )
            assertFalse(
                key(watched = setOf("a"), f = watchedFilter) ==
                    key(watched = setOf("b"), f = watchedFilter),
            )
            val downloadedFilter = Discovery.BrowseFilters(downloadedOnly = true)
            assertEquals(key(downloaded = setOf("a")), key(downloaded = setOf("b")))
            assertFalse(
                key(downloaded = setOf("a"), f = downloadedFilter) ==
                    key(downloaded = setOf("b"), f = downloadedFilter),
            )
        } finally {
            BrowseResultCache.clear()
        }
    }
}
