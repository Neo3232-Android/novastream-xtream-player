package com.neo.novastream

import com.neo.novastream.data.AppSettings
import com.neo.novastream.data.BackupData
import com.neo.novastream.data.BackupMerge
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.FavItem
import com.neo.novastream.data.JsonUtil
import com.neo.novastream.data.MaturityFilter
import com.neo.novastream.data.Profile
import com.neo.novastream.data.StreamItem
import com.neo.novastream.data.TasteEntry
import com.neo.novastream.data.ViewerMaturity
import com.neo.novastream.data.ViewerProfile
import com.neo.novastream.data.ViewerProfiles
import com.neo.novastream.data.ViewerSettings
import com.neo.novastream.data.Visibility
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Viewer profiles: default migration preserves pre-viewer
 * data, slices isolate My List/history/continue/taste per
 * viewer, the settings subset overlays without leaking into
 * global settings, maturity gates adult/kids content, and
 * backups carry viewers + stamps + taste. Pure logic only.
 */
class ViewerProfilesTest {

    @After
    fun resetMaturity() {
        Visibility.activeMaturity = ViewerMaturity.ADULT
    }

    private fun server(id: String) = Profile(id = id, name = "Server $id")

    private fun viewer(
        id: String,
        serverId: String = "s1",
        name: String = id,
        maturity: ViewerMaturity = ViewerMaturity.ADULT,
        isDefault: Boolean = false,
        createdAt: Long = 0L,
    ) = ViewerProfile(
        id = id,
        serverProfileId = serverId,
        name = name,
        maturity = maturity,
        isDefault = isDefault,
        createdAt = createdAt,
    )

    private fun fav(
        itemId: String,
        serverId: String = "s1",
        viewerId: String = "",
    ) = FavItem(
        profileId = serverId,
        type = ContentType.VOD,
        itemId = itemId,
        name = "Title $itemId",
        viewerId = viewerId,
    )

    // ---- default migration ----

    @Test
    fun migrationCreatesDefaultViewerSeededWithCurrentSettings() {
        val seed = ViewerSettings(accent = "rose", gridColumns = 4)
        var n = 0
        val migration = ViewerProfiles.ensureDefaults(
            viewers = emptyList(),
            serverProfiles = listOf(server("s1"), server("s2")),
            seedSettings = seed,
            nowMs = 100L,
            newId = { "v${++n}" },
        )
        assertTrue(migration.changed)
        assertEquals(2, migration.viewers.size)
        val main = ViewerProfiles.defaultFor(migration.viewers, "s1")!!
        assertTrue(main.isDefault)
        assertEquals(ViewerMaturity.ADULT, main.maturity)
        assertEquals(seed, main.settings)
        // Idempotent: a second run changes nothing.
        val again = ViewerProfiles.ensureDefaults(
            migration.viewers, listOf(server("s1"), server("s2")),
            seed, 200L,
        )
        assertFalse(again.changed)
        assertEquals(migration.viewers, again.viewers)
    }

    @Test
    fun migrationPromotesEarliestViewerInsteadOfCreatingEmptyOne() {
        val existing = listOf(
            viewer("v2", createdAt = 50L),
            viewer("v1", createdAt = 10L),
        )
        val migration = ViewerProfiles.ensureDefaults(
            existing, listOf(server("s1")), ViewerSettings(), 100L,
        )
        assertTrue(migration.changed)
        assertEquals(2, migration.viewers.size)
        assertEquals(
            "v1",
            ViewerProfiles.defaultFor(migration.viewers, "s1")!!.id,
        )
    }

    @Test
    fun migrationDropsViewersOfDeletedServers() {
        val migration = ViewerProfiles.ensureDefaults(
            listOf(
                viewer("v1", isDefault = true),
                viewer("v9", serverId = "gone", isDefault = true),
            ),
            listOf(server("s1")), ViewerSettings(), 100L,
        )
        assertEquals(listOf("v1"), migration.viewers.map { it.id })
    }

    @Test
    fun legacyUnstampedRowsBelongToDefaultViewerOnly() {
        val main = viewer("v1", isDefault = true)
        val kid = viewer("v2", maturity = ViewerMaturity.KIDS)
        val rows = listOf(
            fav("legacy"),
            fav("main", viewerId = "v1"),
            fav("kid", viewerId = "v2"),
            fav("otherServer", serverId = "s2"),
        )
        val mainSlice = ViewerProfiles.slice(
            rows, "s1", main, { it.profileId }, { it.viewerId },
        )
        assertEquals(
            listOf("legacy", "main"), mainSlice.map { it.itemId },
        )
        val kidSlice = ViewerProfiles.slice(
            rows, "s1", kid, { it.profileId }, { it.viewerId },
        )
        assertEquals(listOf("kid"), kidSlice.map { it.itemId })
        assertTrue(
            ViewerProfiles.slice(
                rows, "s1", null, { it.profileId }, { it.viewerId },
            ).isEmpty(),
        )
    }

    @Test
    fun replaceSliceNeverTouchesOtherViewersOrServers() {
        val kid = viewer("v2", maturity = ViewerMaturity.KIDS)
        val full = listOf(
            fav("legacy"),
            fav("kidOld", viewerId = "v2"),
            fav("otherServer", serverId = "s2", viewerId = "v2"),
        )
        // Clearing the kid's My List keeps legacy + other server.
        val cleared = ViewerProfiles.replaceSlice(
            full, "s1", kid, { it.profileId }, { it.viewerId },
            emptyList(),
        )
        assertEquals(
            listOf("legacy", "otherServer"),
            cleared.map { it.itemId },
        )
        // Replacing with a new slice preserves its order.
        val replaced = ViewerProfiles.replaceSlice(
            full, "s1", kid, { it.profileId }, { it.viewerId },
            listOf(fav("b", viewerId = "v2"), fav("a", viewerId = "v2")),
        )
        assertEquals(
            listOf("b", "a"),
            ViewerProfiles.slice(
                replaced, "s1", kid, { it.profileId }, { it.viewerId },
            ).map { it.itemId },
        )
        assertEquals(4, replaced.size)
    }

    @Test
    fun capPerViewerDoesNotEvictOtherViewers() {
        val rows = (1..5).map { fav("a$it", viewerId = "v1") } +
            (1..5).map { fav("b$it", viewerId = "v2") }
        val capped = ViewerProfiles.capPerViewer(
            rows, cap = 2,
            rowServerId = { it.profileId },
            rowViewerId = { it.viewerId },
        )
        assertEquals(
            listOf("a1", "a2", "b1", "b2"), capped.map { it.itemId },
        )
    }

    @Test
    fun resolveActivePrefersRememberedThenDefault() {
        val viewers = listOf(
            viewer("v1", isDefault = true, createdAt = 1L),
            viewer("v2", createdAt = 2L),
        )
        assertEquals(
            "v2",
            ViewerProfiles.resolveActive(viewers, "s1", "v2")!!.id,
        )
        assertEquals(
            "v1",
            ViewerProfiles.resolveActive(viewers, "s1", "deleted")!!.id,
        )
        assertEquals(
            "v1",
            ViewerProfiles.resolveActive(viewers, "s1", null)!!.id,
        )
        assertNull(ViewerProfiles.resolveActive(viewers, "nope", null))
    }

    // ---- settings subset ----

    @Test
    fun settingsSubsetOverlaysAndStripsWithoutTouchingGlobal() {
        val global = AppSettings(
            accent = "indigo",
            gridColumns = 3,
            designTheme = "Aurora",
            parentalEnabled = true,
            preferredSubtitleLanguage = "",
        )
        val viewerSettings = ViewerSettings(
            accent = "rose",
            gridColumns = 5,
            preferredSubtitleLanguage = "ar",
        )
        val effective = viewerSettings.applyTo(global)
        assertEquals("rose", effective.accent)
        assertEquals(5, effective.gridColumns)
        assertEquals("ar", effective.preferredSubtitleLanguage)
        // Non-subset fields stay global.
        assertEquals("Aurora", effective.designTheme)
        assertTrue(effective.parentalEnabled)
        // Capturing marks the accent-default migration done;
        // stripping round-trips the global base.
        assertEquals(
            viewerSettings.copy(accentDefaultVersion = 2),
            ViewerSettings.from(effective),
        )
        assertEquals(
            global, ViewerSettings.stripFrom(effective, global),
        )
    }

    // ---- maturity ----

    private fun item(
        name: String,
        genre: String = "",
        isAdult: Boolean = false,
    ) = StreamItem(
        id = name, name = name, type = ContentType.VOD,
        genre = genre, isAdult = isAdult,
    )

    @Test
    fun maturityGatesAdultForTeenAndMoreForKids() {
        val adult = item("Some Movie", isAdult = true)
        val horror = item("Scary Night", genre = "Horror, Drama")
        val crime = item("City Story", genre = "Crime")
        val family = item("Happy Day", genre = "Family, Animation")
        val warHorse = item("War Horse", genre = "Drama, War")

        assertTrue(MaturityFilter.allows(adult, ViewerMaturity.ADULT))
        assertFalse(MaturityFilter.allows(adult, ViewerMaturity.TEEN))
        assertFalse(MaturityFilter.allows(adult, ViewerMaturity.KIDS))
        assertTrue(MaturityFilter.allows(horror, ViewerMaturity.TEEN))
        assertFalse(MaturityFilter.allows(horror, ViewerMaturity.KIDS))
        assertFalse(MaturityFilter.allows(crime, ViewerMaturity.KIDS))
        assertFalse(MaturityFilter.allows(warHorse, ViewerMaturity.KIDS))
        assertTrue(MaturityFilter.allows(family, ViewerMaturity.KIDS))
        assertFalse(
            MaturityFilter.allowsCategory(
                "Horror Movies", ViewerMaturity.KIDS,
            ),
        )
        assertTrue(
            MaturityFilter.allowsCategory(
                "Horror Movies", ViewerMaturity.TEEN,
            ),
        )
        assertFalse(
            MaturityFilter.allowsRow(
                "Horror Channel", false, ViewerMaturity.KIDS,
            ),
        )
    }

    @Test
    fun visibilityAppliesActiveViewerMaturity() {
        val horror = item("Scary Night", genre = "Horror")
        Visibility.activeMaturity = ViewerMaturity.KIDS
        assertFalse(Visibility.isVisible(horror, false, emptySet()))
        assertFalse(
            Visibility.isVisibleCategory(
                ContentType.VOD, "1", "Thriller", false, emptySet(),
            ),
        )
        Visibility.activeMaturity = ViewerMaturity.TEEN
        assertTrue(Visibility.isVisible(horror, false, emptySet()))
        Visibility.activeMaturity = ViewerMaturity.ADULT
        assertTrue(Visibility.isVisible(horror, false, emptySet()))
    }

    // ---- validation ----

    @Test
    fun namesAvatarsAndImportedViewersAreSanitized() {
        assertEquals(
            "Mohammed Ali",
            ViewerProfiles.sanitizeName("  Mohammed   Ali  "),
        )
        val viewers = listOf(viewer("v1", name = "Main"))
        assertTrue(ViewerProfiles.nameTaken(viewers, "s1", " main "))
        assertFalse(
            ViewerProfiles.nameTaken(
                viewers, "s1", "Main", exceptId = "v1",
            ),
        )
        assertNull(
            ViewerProfiles.sanitized(viewer("not-a-uuid")),
        )
        val clean = ViewerProfiles.sanitized(
            ViewerProfile(
                id = "123e4567-e89b-12d3-a456-426614174000",
                serverProfileId = "s1",
                name = "  Kid  ",
                avatar = "bogus",
                settings = ViewerSettings(
                    accent = "bogus", gridColumns = 99,
                ),
            ),
        )!!
        assertEquals("Kid", clean.name)
        assertEquals("nebula", clean.avatar)
        assertEquals("deepocean", clean.settings.accent)
        assertEquals(6, clean.settings.gridColumns)
    }

    @Test
    fun deepOceanMigrationOnlyMovesRemovedAndOldDefaults() {
        fun clean(settings: ViewerSettings) = ViewerProfiles.sanitized(
            ViewerProfile(
                id = "123e4567-e89b-12d3-a456-426614174002",
                serverProfileId = "s1",
                name = "Main",
                settings = settings,
            ),
        )!!.settings
        // Stored pre-Midnight viewer JSON has no marker field:
        // it must decode as 0 and move to Deep Ocean Glow once.
        val stored = JsonUtil.json.decodeFromString(
            ViewerSettings.serializer(),
            """{"accent":"indigo"}""",
        )
        assertEquals(0, stored.accentDefaultVersion)
        val migrated = clean(stored)
        assertEquals("deepocean", migrated.accent)
        assertEquals(2, migrated.accentDefaultVersion)
        // Removed Midnight default (marker 1) moves once.
        val midnight = clean(
            ViewerSettings(accent = "midnight", accentDefaultVersion = 1),
        )
        assertEquals("deepocean", midnight.accent)
        assertEquals(2, midnight.accentDefaultVersion)
        // Explicit indigo after the Midnight migration sticks.
        val explicit = clean(
            ViewerSettings(accent = "indigo", accentDefaultVersion = 1),
        )
        assertEquals("indigo", explicit.accent)
        assertEquals(2, explicit.accentDefaultVersion)
        // Explicit choice after Deep Ocean migration sticks.
        val after = clean(
            ViewerSettings(accent = "teal", accentDefaultVersion = 2),
        )
        assertEquals("teal", after.accent)
        // Other explicit accents never move.
        val rose = clean(
            ViewerSettings(accent = "rose", accentDefaultVersion = 0),
        )
        assertEquals("rose", rose.accent)
        assertEquals(2, rose.accentDefaultVersion)
    }

    // ---- backup ----

    @Test
    fun backupJsonCarriesViewersStampsAndTaste() {
        val backup = BackupData(
            profiles = listOf(server("s1")),
            viewerProfiles = listOf(
                viewer(
                    "123e4567-e89b-12d3-a456-426614174000",
                    name = "Main", isDefault = true,
                ),
                viewer(
                    "123e4567-e89b-12d3-a456-426614174001",
                    name = "Kid", maturity = ViewerMaturity.KIDS,
                ),
            ),
            activeViewers = mapOf(
                "s1" to "123e4567-e89b-12d3-a456-426614174001",
            ),
            favorites = listOf(
                fav(
                    "m1",
                    viewerId = "123e4567-e89b-12d3-a456-426614174001",
                ),
            ),
            tasteSignals = listOf(
                TasteEntry(
                    profileId = "s1", type = ContentType.VOD,
                    itemId = "m1", name = "Title m1",
                    viewerId = "123e4567-e89b-12d3-a456-426614174001",
                ),
            ),
        )
        val json = JsonUtil.json.encodeToString(
            BackupData.serializer(), backup,
        )
        val decoded = JsonUtil.json.decodeFromString(
            BackupData.serializer(), json,
        )
        assertEquals(2, decoded.viewerProfiles.size)
        assertTrue(decoded.viewerProfiles[1].isKids)
        assertEquals(backup.activeViewers, decoded.activeViewers)
        assertEquals(
            "123e4567-e89b-12d3-a456-426614174001",
            decoded.favorites.single().viewerId,
        )
        assertEquals(1, decoded.tasteSignals.size)
    }

    @Test
    fun oldBackupWithoutViewerFieldsStillDecodes() {
        val decoded = JsonUtil.json.decodeFromString(
            BackupData.serializer(),
            """{"profiles":[],"settings":{},"favorites":[]}""",
        )
        assertTrue(decoded.viewerProfiles.isEmpty())
        assertTrue(decoded.tasteSignals.isEmpty())
        assertTrue(decoded.activeViewers.isEmpty())
    }

    @Test
    fun mergeViewersRemapsAndStampsLegacyRowsToBackupDefault() {
        val mainId = "123e4567-e89b-12d3-a456-426614174000"
        val kidId = "123e4567-e89b-12d3-a456-426614174001"
        val existingMain = viewer(
            "223e4567-e89b-12d3-a456-426614174000",
            name = "Main", isDefault = true,
        )
        val merge = BackupMerge.mergeViewers(
            existing = listOf(existingMain),
            imported = listOf(
                viewer(mainId, name = "Main", isDefault = true),
                viewer(
                    kidId, name = "Kid",
                    maturity = ViewerMaturity.KIDS,
                ),
                viewer(
                    "323e4567-e89b-12d3-a456-426614174002",
                    serverId = "unknown-server",
                ),
            ),
            serverIdMap = mapOf("s1" to "s1"),
            existingServerIds = setOf("s1"),
        )
        // Unknown-server viewer dropped; imported default does
        // not steal default from the existing main viewer.
        assertEquals(3, merge.viewers.size)
        assertEquals(
            existingMain.id,
            ViewerProfiles.defaultFor(merge.viewers, "s1")!!.id,
        )
        assertFalse(
            merge.viewers.first { it.id == mainId }.isDefault,
        )
        // Legacy unstamped rows stamp to the BACKUP's default,
        // not this device's existing default.
        val remapped = BackupMerge.remapFavorites(
            listOf(
                fav("legacy"),
                fav("kidFav", viewerId = kidId),
                fav("orphan", viewerId = "no-such-viewer"),
            ),
            idMap = mapOf("s1" to "s1"),
            existingIds = setOf("s1"),
            viewers = merge.remap,
        )
        assertEquals(
            listOf(mainId, kidId, mainId),
            remapped.map { it.viewerId },
        )
    }

    @Test
    fun mergeViewersSameIdSameServerIsNotDuplicated() {
        val id = "123e4567-e89b-12d3-a456-426614174000"
        val existing = viewer(id, name = "Main", isDefault = true)
        val merge = BackupMerge.mergeViewers(
            existing = listOf(existing),
            imported = listOf(
                viewer(id, name = "Renamed", isDefault = true),
            ),
            serverIdMap = mapOf("s1" to "s1"),
            existingServerIds = setOf("s1"),
        )
        assertEquals(1, merge.viewers.size)
        assertEquals(0, merge.added)
        assertEquals("Main", merge.viewers.single().name)
        assertEquals(
            id, merge.remap.map("", "s1"),
        )
    }
}
