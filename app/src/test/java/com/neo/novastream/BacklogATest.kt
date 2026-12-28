package com.neo.novastream

import com.neo.novastream.data.AdultFilter
import com.neo.novastream.data.Catalog
import com.neo.novastream.data.CatalogQuery
import com.neo.novastream.data.CastIndexEntry
import com.neo.novastream.data.Category
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.ContinueItem
import com.neo.novastream.data.CredentialUrls
import com.neo.novastream.data.DataStoreBackup
import com.neo.novastream.data.DownloadEntry
import com.neo.novastream.data.EpgReminder
import com.neo.novastream.data.FavGroup
import com.neo.novastream.data.FavItem
import com.neo.novastream.data.HiddenCategory
import com.neo.novastream.data.HistoryItem
import com.neo.novastream.data.JsonUtil
import com.neo.novastream.data.M3uEpg
import com.neo.novastream.data.PinSecurity
import com.neo.novastream.data.ProfileCleanup
import com.neo.novastream.data.StoreRecovery
import com.neo.novastream.data.StreamItem
import com.neo.novastream.data.Visibility
import com.neo.novastream.data.XtreamApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BacklogATest {

    // ---- Adult filter false positives ----

    @Test
    fun sexEducationAndEssexAreNotAdult() {
        for (name in listOf(
            "Sex Education", "Essex County", "The Only Way Is Essex",
            "Sussex", "Middlesex", "Sex and the City", "Sex Tape",
            "Sexy Beast", "EN | Drama", "Family Movies",
        )) {
            assertFalse(name, AdultFilter.isAdult(name))
        }
    }

    @Test
    fun realAdultNamesStillFlagged() {
        for (name in listOf(
            "Adult", "XXX Movies", "18+ Channels", "Sex Channel",
            "Hot Sex TV", "Sexy Girls", "PornHub Live", "Erotic Movies",
            "Playboy TV", "Sex", "Sex Education XXX",
        )) {
            assertTrue(name, AdultFilter.isAdult(name))
        }
    }

    // ---- Saved-row visibility ----

    private val adult = StreamItem(
        "1", "Innocent", categoryId = "1",
        type = ContentType.VOD, isAdult = true,
    )
    private val hidden = StreamItem(
        "2", "Hidden Gem", categoryId = "9", type = ContentType.VOD,
    )
    private val normal = StreamItem(
        "3", "Normal", categoryId = "1", type = ContentType.VOD,
        rating = 9.0, added = 100,
    )
    private val index = listOf(adult, hidden, normal)
        .associateBy { "${it.type}_${it.id}" }
    private val hiddenKeys = setOf("VOD_9")

    @Test
    fun savedRowsFilteredByParentalAndHidden() {
        val favs = listOf(
            FavItem("p", ContentType.VOD, "1", "Innocent"),
            FavItem("p", ContentType.VOD, "2", "Hidden Gem"),
            FavItem("p", ContentType.VOD, "3", "Normal"),
            // Catalog item gone: snapshot category still filters.
            FavItem("p", ContentType.VOD, "gone", "Old", categoryId = "9"),
            FavItem("p", ContentType.VOD, "gone2", "XXX Old"),
            FavItem("other", ContentType.VOD, "3", "Normal"),
        )
        assertEquals(
            listOf("3"),
            Visibility.visibleFavorites(favs, "p", index, true, hiddenKeys)
                .map { it.itemId },
        )
        val history = listOf(
            HistoryItem("p", ContentType.VOD, "1", "Innocent"),
            HistoryItem("p", ContentType.VOD, "3", "Normal"),
        )
        assertEquals(
            listOf("3"),
            Visibility.visibleHistory(history, "p", index, true, hiddenKeys)
                .map { it.itemId },
        )
        val cont = listOf(
            ContinueItem("p", "k1", "Hidden Gem", type = ContentType.VOD, itemId = "2"),
            ContinueItem("p", "k2", "Normal", type = ContentType.VOD, itemId = "3"),
        )
        assertEquals(
            listOf("3"),
            Visibility.visibleContinue(cont, "p", index, true, hiddenKeys)
                .map { it.itemId },
        )
    }

    @Test
    fun downloadsProfileAndVisibility() {
        val downloads = listOf(
            DownloadEntry(1, "Normal", "a.mp4", itemId = "3", profileId = "p"),
            DownloadEntry(2, "Normal", "b.mp4", itemId = "3", profileId = "other"),
            DownloadEntry(3, "Legacy", "c.mp4"),
            DownloadEntry(4, "Innocent", "d.mp4", itemId = "1", profileId = "p"),
            DownloadEntry(5, "Hidden Gem", "e.mp4", itemId = "2", profileId = "p"),
        )
        assertEquals(
            listOf(1L, 3L),
            Visibility.visibleDownloads(downloads, "p", index, true, hiddenKeys)
                .map { it.downloadId },
        )
    }

    @Test
    fun hiddenCategoriesInCatalogQueries() {
        val catalog = Catalog(
            vod = listOf(normal, hidden.copy(rating = 10.0, added = 200)),
            vodCategories = listOf(
                Category("1", "Drama", ContentType.VOD),
                Category("9", "Secret", ContentType.VOD),
            ),
        )
        assertEquals(
            Triple(0, 1, 0),
            CatalogQuery.visibleCounts(catalog, false, hiddenKeys),
        )
        assertTrue(
            CatalogQuery.smartSearch(catalog.vod, "Hidden", false, hiddenKeys = hiddenKeys)
                .isEmpty(),
        )
        assertEquals(
            listOf("3"),
            CatalogQuery.recentlyAdded(catalog, false, hiddenKeys = hiddenKeys)
                .map { it.id },
        )
        // topRated uses IMDb/TMDB caches only (server rating is
        // never used), so seed both titles; hidden still excluded.
        val ratingCache = mapOf(
            com.neo.novastream.data.ImdbRatings.cacheKey(normal) to "9.0",
            com.neo.novastream.data.ImdbRatings.cacheKey(hidden) to "10.0",
        )
        assertEquals(
            listOf("3"),
            CatalogQuery.topRated(
                catalog, false, imdbCache = ratingCache,
                hiddenKeys = hiddenKeys,
            ).map { it.id },
        )
        val derived = CatalogQuery.homeDerived(
            catalog, false, 1, hiddenKeys = hiddenKeys,
        )
        assertTrue(derived.topRated.none { it.id == "2" })
        assertEquals(Triple(0, 1, 0), derived.visibleCounts)
        assertEquals(
            "3",
            CatalogQuery.shufflePick(
                catalog, false, 42L, ContentType.VOD, hiddenKeys,
            )?.id,
        )
    }

    // ---- PIN security ----

    @Test
    fun pbkdf2HashingAndLegacyVerify() {
        val hash = PinSecurity.hashPin("1234")
        assertTrue(hash.startsWith("pbkdf2:v1:"))
        assertNotEquals(hash, PinSecurity.hashPin("1234")) // salted
        assertTrue(PinSecurity.verify("1234", hash, "novastream"))
        assertFalse(PinSecurity.verify("9999", hash, "novastream"))
        assertFalse(PinSecurity.needsUpgrade(hash))
        // Legacy unsalted SHA-256 of "domain:pin".
        val legacy = java.security.MessageDigest.getInstance("SHA-256")
            .digest("novastream:1234".toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        assertTrue(PinSecurity.verify("1234", legacy, "novastream"))
        assertFalse(PinSecurity.verify("1234", legacy, "novastream-lock"))
        assertTrue(PinSecurity.needsUpgrade(legacy))
        assertTrue(PinSecurity.confirmMatches("1234", "1234"))
        assertFalse(PinSecurity.confirmMatches("1234", "1235"))
    }

    @Test
    fun pinAttemptLimiting() {
        var state = PinSecurity.AttemptState()
        repeat(4) { state = PinSecurity.onFailure(state, 1_000L) }
        assertFalse(state.isLocked(1_000L))
        state = PinSecurity.onFailure(state, 1_000L)
        assertTrue(state.isLocked(1_000L))
        assertTrue(PinSecurity.lockMessage(state, 1_000L).contains("30s"))
        val sixth = PinSecurity.onFailure(state, 1_000L)
        assertEquals(2 * 60_000L, sixth.remainingMs(1_000L))
        assertFalse(PinSecurity.onSuccess().isLocked(Long.MAX_VALUE - 1))
    }

    // ---- Profile cleanup ----

    @Test
    fun profileCleanupSweepsOrphans() {
        val result = ProfileCleanup.clean(
            profileId = "p",
            favorites = listOf(
                FavItem("p", ContentType.VOD, "1", "A"),
                FavItem("q", ContentType.VOD, "1", "A"),
            ),
            watchlist = listOf(FavItem("p", ContentType.VOD, "2", "B")),
            watched = listOf(FavItem("p", ContentType.VOD, "3", "C")),
            history = listOf(HistoryItem("p", ContentType.VOD, "1", "A")),
            continueWatching = listOf(
                ContinueItem("p", "k", "A", itemId = "1"),
            ),
            groups = listOf(FavGroup("g", "p", "G")),
            hiddenCategories = listOf(
                HiddenCategory("p", ContentType.VOD, "9"),
            ),
            reminders = listOf(
                EpgReminder("r", "p", "1", "Chan", "Show", 123),
            ),
            castIndex = listOf(
                CastIndexEntry("p", "k", "Person", itemType = ContentType.VOD, itemId = "1", itemName = "A"),
            ),
            downloads = listOf(
                DownloadEntry(1, "Owned", "a.mp4", profileId = "p"),
                DownloadEntry(2, "Legacy", "b.mp4"),
                DownloadEntry(3, "Other", "c.mp4", profileId = "q"),
            ),
            lastLiveKey = "p|42",
            homeSnapshotProfileId = "p",
        )
        assertEquals(1, result.favorites.size)
        assertTrue(result.watchlist.isEmpty())
        assertTrue(result.watched.isEmpty())
        assertTrue(result.history.isEmpty())
        assertTrue(result.continueWatching.isEmpty())
        assertTrue(result.groups.isEmpty())
        assertTrue(result.hiddenCategories.isEmpty())
        assertTrue(result.reminders.isEmpty())
        assertEquals(1, result.removedReminders.size)
        assertTrue(result.castIndex.isEmpty())
        assertEquals(listOf(2L, 3L), result.downloads.map { it.downloadId })
        assertEquals(listOf(1L), result.removedDownloads.map { it.downloadId })
        assertEquals("", result.lastLiveKey)
        assertTrue(result.clearHomeSnapshot)
    }

    // ---- Credential URLs ----

    @Test
    fun credentialUrlEncryptionRoundTrip() {
        val encryptor = { v: String -> "cipher($v)" }
        val decryptor = { v: String -> v.removePrefix("cipher(").removeSuffix(")") }
        val stored = CredentialUrls.encrypt("http://h/live/u/p/1.ts", encryptor)
        assertTrue(stored.startsWith("enc:v1:"))
        assertEquals(
            "http://h/live/u/p/1.ts",
            CredentialUrls.decrypt(stored, decryptor),
        )
        // Legacy plain passes through; blank/already-encrypted untouched.
        assertEquals(
            "http://h/x",
            CredentialUrls.decrypt("http://h/x", decryptor),
        )
        assertEquals("", CredentialUrls.encrypt("", encryptor))
        assertEquals(stored, CredentialUrls.encrypt(stored, encryptor))
        // Encryption failure keeps the plain value.
        assertEquals(
            "http://h/x",
            CredentialUrls.encrypt("http://h/x") { "" },
        )
        assertTrue(
            CredentialUrls.needsMigration(
                """[{"m3uUrl":"http://h/list.m3u"}]""", "m3uUrl",
            ),
        )
        assertFalse(
            CredentialUrls.needsMigration(
                """[{"m3uUrl":"enc:v1:abc"}]""", "m3uUrl",
            ),
        )
    }

    @Test
    fun credentialDetectionAndRedaction() {
        assertTrue(CredentialUrls.hasCredentials("http://h/live/u/p/1.ts"))
        assertTrue(CredentialUrls.hasCredentials("http://u:p@h/x"))
        assertTrue(CredentialUrls.hasCredentials("http://h/x?token=abc"))
        assertFalse(CredentialUrls.hasCredentials("http://h/movie.mp4"))
        val redacted = CredentialUrls.redact(
            "http://user:pass@h/live/user/pass/1.ts?token=secret",
        )
        assertFalse(redacted.contains("pass"))
        assertFalse(redacted.contains("secret"))
        assertFalse(redacted.contains("user"))
    }

    // ---- Store recovery ----

    @Test
    fun salvageDropsOnlyBadEntries() {
        val json = JsonUtil.json
        val raw = """[
            {"profileId":"p","type":"VOD","itemId":"1","name":"A"},
            {"profileId":"p","type":"NOPE","itemId":"2","name":"B"},
            {"profileId":"p","type":"VOD","itemId":"3","name":"C"}
        ]"""
        val salvaged = StoreRecovery.salvageList<FavItem>(json, raw)
        assertEquals(listOf("1", "3"), salvaged.map { it.itemId })

        val settings = StoreRecovery.salvageSettings(
            json,
            """{"gridColumns":"not-a-number","accent":"rose"}""",
        )
        assertEquals("rose", settings.accent)
        // Schema <3: old default indigo migrates to Deep Ocean
        // Glow; explicit accents and schema 3 indigo stick.
        val migrated = StoreRecovery.salvageSettings(
            json, """{"accent":"indigo","schemaVersion":2}""",
        )
        assertEquals("deepocean", migrated.accent)
        assertEquals(4, migrated.schemaVersion)
        // Real old installs omit schemaVersion entirely
        // (encodeDefaults=false, 2 was the default).
        val legacy = StoreRecovery.salvageSettings(
            json, """{"accent":"indigo"}""",
        )
        assertEquals("deepocean", legacy.accent)
        assertEquals(4, legacy.schemaVersion)
        val explicit = StoreRecovery.salvageSettings(
            json, """{"accent":"indigo","schemaVersion":3}""",
        )
        assertEquals("indigo", explicit.accent)
        assertEquals(4, explicit.schemaVersion)
        // Removed Midnight default migrates once; explicit
        // other accents, dynamic colour and unknown fallback.
        val midnight = StoreRecovery.salvageSettings(
            json,
            """{"accent":"midnight","schemaVersion":3,"dynamicColor":true}""",
        )
        assertEquals("deepocean", midnight.accent)
        assertEquals(true, midnight.dynamicColor)
        val rose = StoreRecovery.salvageSettings(
            json, """{"accent":"rose","schemaVersion":3}""",
        )
        assertEquals("rose", rose.accent)
        val unknown = StoreRecovery.salvageSettings(
            json, """{"accent":"bogus","schemaVersion":4}""",
        )
        assertEquals("deepocean", unknown.accent)

        val map = StoreRecovery.salvageStringMap(
            json, """{"a":"1","b":2,"c":"3"}""",
        )
        assertEquals(mapOf("a" to "1", "c" to "3"), map)
    }

    @Test
    fun backupWriteRules() {
        assertFalse(DataStoreBackup.shouldWriteBackup(5, 0, "x", "y"))
        assertFalse(DataStoreBackup.shouldWriteBackup(5, 5, "x", "x"))
        assertFalse(DataStoreBackup.shouldWriteBackup(10, 2, "x", "y"))
        assertTrue(DataStoreBackup.shouldWriteBackup(10, 9, "x", "y"))
        assertTrue(DataStoreBackup.shouldWriteBackup(0, 3, null, "y"))
    }

    // ---- M3U headers / EPG ----

    @Test
    fun m3uHeadersGroupsCatchupAndEpgUrl() {
        val playlist = """
            #EXTM3U x-tvg-url="http://epg.example/guide.xml"
            #EXTGRP:News
            #EXTINF:-1 tvg-id="bbc" group-title="" catchup="default" catchup-days="7",BBC One
            #EXTVLCOPT:http-user-agent=MyAgent/1.0
            #EXTVLCOPT:http-referrer=http://ref.example/
            #KODIPROP:inputstream.adaptive.license_key=secret
            http://stream.example/bbc.m3u8
            #EXTINF:-1 tvg-id='itv' group-title='Entertainment',ITV
            #KODIPROP:inputstream.adaptive.stream_headers=User-Agent=KodiAgent&Referer=http://k.example/&X-Custom=no
            http://stream.example/itv.m3u8
            #EXTINF:-1,Plain Channel
            http://stream.example/plain.m3u8
            #EXTINF:-1,Dupe Channel
            http://stream.example/plain.m3u8
        """.trimIndent()
        val catalog = XtreamApi("test").parseM3u(playlist)
        assertEquals("http://epg.example/guide.xml", catalog.epgUrl)
        assertEquals(4, catalog.live.size)
        val bbc = catalog.live[0]
        assertEquals("News", bbc.categoryId)
        assertEquals("bbc", bbc.epgChannelId)
        assertTrue(bbc.tvArchive)
        assertEquals(7, bbc.archiveDurationDays)
        assertEquals("MyAgent/1.0", bbc.httpHeaders["User-Agent"])
        assertEquals("http://ref.example/", bbc.httpHeaders["Referer"])
        assertFalse(bbc.httpHeaders.values.any { it.contains("secret") })
        val itv = catalog.live[1]
        assertEquals("Entertainment", itv.categoryId)
        assertEquals("KodiAgent", itv.httpHeaders["User-Agent"])
        assertEquals(2, itv.httpHeaders.size)
        // Headers never leak to the next channel.
        assertTrue(catalog.live[2].httpHeaders.isEmpty())
        // Duplicate URLs get distinct ids.
        assertNotEquals(catalog.live[2].id, catalog.live[3].id)
    }

    @Test
    fun xmltvParsing() {
        val xml = """
            <tv>
            <programme start="20261214120000 +0200" stop="20261214130000 +0200" channel="bbc">
            <title>News &amp; Weather</title><desc>Bulletin</desc>
            </programme>
            <programme start="20261214130000 +0200" stop="20261214140000 +0200" channel="other">
            <title>Other Show</title>
            </programme>
            </tv>
        """.trimIndent()
        val programmes = M3uEpg.parseProgrammes(xml.lineSequence(), "bbc")
        assertEquals(1, programmes.size)
        assertEquals("News & Weather", programmes[0].title)
        assertEquals("Bulletin", programmes[0].description)
        // 12:00 at +0200 == 10:00 UTC.
        assertEquals(
            M3uEpg.parseXmltvTime("20261214100000 +0000"),
            programmes[0].start,
        )
        assertTrue(M3uEpg.parseProgrammes(xml.lineSequence(), "").isEmpty())
        assertEquals(null, M3uEpg.parseXmltvTime("not-a-time"))
    }
}
