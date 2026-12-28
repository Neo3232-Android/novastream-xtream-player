package com.neo.novastream

import com.neo.novastream.data.AppSettings
import com.neo.novastream.data.BackupMerge
import com.neo.novastream.data.BridgeCrypto
import com.neo.novastream.data.BridgeLocalState
import com.neo.novastream.data.BridgeRecord
import com.neo.novastream.data.BridgeState
import com.neo.novastream.data.BridgeSync
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.DownloadEntry
import com.neo.novastream.data.DownloadStorage
import com.neo.novastream.data.DownloadSubtitle
import com.neo.novastream.data.FavItem
import com.neo.novastream.data.Profile
import com.neo.novastream.data.ProfileCleanup
import com.neo.novastream.data.ProfileType
import com.neo.novastream.data.SettingsRegistry
import com.neo.novastream.data.ViewerMaturity
import com.neo.novastream.data.ViewerProfile
import com.neo.novastream.data.ViewerSettings
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Audit v1.2.226 subset A (v1.2.227): profile-delete downloads
 * P0, sync unknown-profile hold + viewer creation + favorites
 * cap, SettingsRegistry exhaustive/secret-safe classification,
 * download storage cap, backup download merge cap.
 */
class V227AuditATest {

    private val now = 1_766_000_000_000L

    // ------------------------------------------------------------ P0

    @Test
    fun profileDeleteKeepsOtherAndLegacyDownloads() {
        fun download(id: Long, profileId: String) = DownloadEntry(
            downloadId = id, title = "Title $id",
            fileName = "title$id.mkv", profileId = profileId,
            itemId = "$id", type = ContentType.VOD,
        )
        val downloads = listOf(
            download(-1, "deleted-profile"),
            download(-2, "other-profile"),
            download(-3, ""), // legacy unstamped
            download(-4, "deleted-profile"),
        )
        val cleaned = ProfileCleanup.clean(
            profileId = "deleted-profile",
            favorites = emptyList(),
            watchlist = emptyList(),
            watched = emptyList(),
            history = emptyList(),
            continueWatching = emptyList(),
            groups = emptyList(),
            hiddenCategories = emptyList(),
            reminders = emptyList(),
            castIndex = emptyList(),
            downloads = downloads,
            lastLiveKey = "",
            homeSnapshotProfileId = "",
        )
        // Only the deleted profile's own downloads are removed;
        // the regression was passing emptyList() and saving it,
        // which wiped ALL of these.
        assertEquals(
            listOf(-2L, -3L),
            cleaned.downloads.map { it.downloadId },
        )
        assertEquals(
            listOf(-1L, -4L),
            cleaned.removedDownloads.map { it.downloadId },
        )
    }

    // ------------------------------------------------- SettingsRegistry

    @Test
    fun settingsRegistryIsExhaustiveAndUnknownIsDeviceLocal() {
        val classes = listOf(
            SettingsRegistry.globalFields,
            SettingsRegistry.viewerFields,
            SettingsRegistry.secretFields,
            SettingsRegistry.deviceLocalFields,
        )
        // Disjoint: no field in two classes.
        val union = classes.fold(emptySet<String>()) { acc, set ->
            assertTrue(acc.intersect(set).isEmpty())
            acc + set
        }
        // Exhaustive: every AppSettings field classified exactly
        // once; viewer-only migration markers are the only extra.
        assertEquals(
            SettingsRegistry.appFieldNames(),
            union - SettingsRegistry.viewerOnlyFields,
        )
        assertTrue(
            SettingsRegistry.viewerOnlyFields
                .none { it in SettingsRegistry.appFieldNames() },
        )
        assertTrue(SettingsRegistry.unclassified().isEmpty())
        assertEquals(
            SettingsRegistry.viewerFieldNames(),
            SettingsRegistry.viewerFields,
        )
        // Unknown/future fields are never GLOBAL.
        assertEquals(
            SettingsRegistry.SyncClass.DEVICE_LOCAL,
            SettingsRegistry.classify("futureSecretToken"),
        )
        assertEquals(
            SettingsRegistry.SyncClass.DEVICE_LOCAL,
            SettingsRegistry.classify("schemaVersion"),
        )
        assertEquals(
            SettingsRegistry.SyncClass.SECRET,
            SettingsRegistry.classify("parentalPinHash"),
        )
        // Global groups are exhaustive + disjoint over global fields.
        val grouped = SettingsRegistry.globalGroups.values
            .fold(emptySet<String>()) { acc, set ->
                assertTrue(acc.intersect(set).isEmpty())
                acc + set
            }
        assertEquals(SettingsRegistry.globalFields, grouped)
    }

    @Test
    fun safeGlobalSettingsCarriesOnlyGlobalFields() {
        val safe = BridgeSync.safeGlobalSettings(
            AppSettings(
                themePack = "Aurora",
                parentalPinHash = "pin-hash",
                userAgentCustom = "custom-ua",
                downloadFolderUri = "content://folder",
                accent = "rose",
                schemaVersion = 99,
            ),
        )
        assertTrue("themePack" in safe)
        assertFalse("parentalPinHash" in safe)
        assertFalse("userAgentCustom" in safe)
        assertFalse("downloadFolderUri" in safe)
        assertFalse("accent" in safe)
        assertFalse("schemaVersion" in safe)
        assertTrue(
            safe.keys.all {
                SettingsRegistry.classify(it) ==
                    SettingsRegistry.SyncClass.GLOBAL
            },
        )
    }

    // ------------------------------------------------------------ sync

    private fun snapshot(
        profileId: String = "profile-1",
        profileName: String = "Main Server",
        viewers: List<ViewerProfile> = listOf(
            ViewerProfile(
                id = "viewer-1", serverProfileId = profileId,
                name = "Main", maturity = ViewerMaturity.ADULT,
                isDefault = true,
            ),
        ),
        favorites: List<FavItem> = emptyList(),
        viewerSettings: ViewerSettings = ViewerSettings(),
        deviceId: String = "device-a",
    ): BridgeSync.Snapshot {
        val withSettings = viewers.map {
            if (it.isDefault) it.copy(settings = viewerSettings) else it
        }
        return BridgeSync.Snapshot(
            profiles = listOf(
                Profile(
                    id = profileId, name = profileName,
                    type = ProfileType.XTREAM,
                    server = "https://example.invalid",
                ),
            ),
            viewers = withSettings,
            activeProfileId = profileId,
            favorites = favorites,
            history = emptyList(),
            continueWatching = emptyList(),
            downloads = emptyList(),
            globalSettings = AppSettings(),
            deviceId = deviceId,
            deviceName = "GT 6",
        )
    }

    private fun favorite(
        profileId: String,
        viewerId: String = "viewer-1",
        itemId: String = "42",
    ) = FavItem(
        profileId = profileId, type = ContentType.SERIES,
        itemId = itemId, name = "Breaking Bad", ext = "mkv",
        addedAt = now - 10_000, viewerId = viewerId,
    )

    @Test
    fun unknownProfileRowsAreHeldNeverAppliedToActive() {
        // Remote device has a DIFFERENT server profile.
        val remote = BridgeSync.prepareLocal(
            snapshot(
                profileId = "remote-profile",
                profileName = "Other Server",
                favorites = listOf(favorite("remote-profile")),
                deviceId = "device-b",
            ),
            BridgeLocalState(enabled = true, deviceId = "device-b"),
            now,
        ).state
        val remoteFavId = remote.favorites.keys.single()

        val applied = BridgeSync.applyMerged(snapshot(), remote, now)
        // Not polluted into the active (only) local profile...
        assertTrue(applied.favorites.isEmpty())
        // ...and not marked represented, so it stays held.
        assertFalse(
            remoteFavId in
                applied.representedIds["favorites"].orEmpty(),
        )

        // Next local prepare keeps the held record alive (no
        // tombstone), both when it was never represented and when
        // an older build had represented it (pollution era).
        for (lastLocal in listOf(
            applied.representedIds,
            mapOf("favorites" to listOf(remoteFavId)),
        )) {
            val prepared = BridgeSync.prepareLocal(
                snapshot(),
                BridgeLocalState(
                    enabled = true, deviceId = "device-a",
                    shadow = remote, lastLocalIds = lastLocal,
                ),
                now + 1000,
            )
            val held = prepared.state.favorites[remoteFavId]
            assertTrue(held != null && !held.deleted)
        }
    }

    @Test
    fun unknownViewerIsCreatedUnderKnownProfile() {
        val remoteViewer = ViewerProfile(
            id = "remote-kid", serverProfileId = "remote-profile",
            name = "Kid", maturity = ViewerMaturity.KIDS,
            isDefault = false,
            settings = ViewerSettings(accent = "cyan"),
            syncId = "11111111-1111-1111-1111-111111111111",
        )
        val remote = BridgeSync.prepareLocal(
            snapshot(
                profileId = "remote-profile",
                // Same server name+type: profile matches strictly.
                profileName = "Main Server",
                viewers = listOf(
                    ViewerProfile(
                        id = "remote-main",
                        serverProfileId = "remote-profile",
                        name = "Main", isDefault = true,
                    ),
                    remoteViewer,
                ),
                favorites = listOf(
                    favorite("remote-profile", viewerId = "remote-kid"),
                ),
                deviceId = "device-b",
            ),
            BridgeLocalState(enabled = true, deviceId = "device-b"),
            now,
        ).state

        val applied = BridgeSync.applyMerged(snapshot(), remote, now)
        val kid = applied.viewers.single { it.name == "Kid" }
        assertEquals("profile-1", kid.serverProfileId)
        assertEquals(ViewerMaturity.KIDS, kid.maturity)
        assertEquals(remoteViewer.syncId, kid.syncId)
        assertEquals("cyan", kid.settings.accent)
        // The kid's favorite lands on the kid, not the default.
        assertEquals(kid.id, applied.favorites.single().viewerId)
        // Default viewer untouched.
        assertEquals(
            2, applied.viewers.count { it.serverProfileId == "profile-1" },
        )
    }

    @Test
    fun orphanLocalFavoriteSurvivesMerge() {
        val orphan = favorite("gone-profile")
        val applied = BridgeSync.applyMerged(
            snapshot(favorites = listOf(orphan)),
            BridgeState(),
            now,
        )
        assertEquals(listOf(orphan), applied.favorites)
    }

    @Test
    fun favoritesAreCappedPerScopeInVault() {
        val total = BridgeSync.MAX_FAVORITES_PER_SCOPE + 5
        val records = (1..total).associate { i ->
            val id = "fav:scope:viewer:VOD:$i"
            id to BridgeRecord(
                id = id,
                updatedAt = BridgeCrypto.timestamp(now + i),
                deviceId = "device-a",
                data = buildJsonObject {
                    put("profileScope", "scope")
                    put("viewerScope", "viewer")
                },
            )
        }
        val normalized = BridgeSync.normalize(
            BridgeState(favorites = records), now + total + 1000,
            "device-a",
        )
        assertEquals(
            BridgeSync.MAX_FAVORITES_PER_SCOPE,
            normalized.favorites.values.count { !it.deleted },
        )
        assertEquals(
            5, normalized.favorites.values.count { it.deleted },
        )
        // Newest survive.
        assertFalse(
            normalized.favorites.getValue(
                "fav:scope:viewer:VOD:$total",
            ).deleted,
        )
        assertTrue(
            normalized.favorites.getValue("fav:scope:viewer:VOD:1")
                .deleted,
        )
    }

    // -------------------------------------------------------- downloads

    @Test
    fun storageCapCountsOtherAndThisBytes() {
        val mb = 1024L * 1024L
        assertFalse(DownloadStorage.exceedsStorageCap(0, 999 * mb, 999 * mb))
        assertFalse(DownloadStorage.exceedsStorageCap(100, 60 * mb, 40 * mb))
        assertTrue(DownloadStorage.exceedsStorageCap(100, 60 * mb, 41 * mb))
        assertTrue(DownloadStorage.exceedsStorageCap(100, 101 * mb, 0))
        val entry = DownloadEntry(
            downloadId = -1, title = "T", fileName = "t.mkv",
            sizeBytes = 10 * mb,
            subtitles = listOf(
                DownloadSubtitle(sizeBytes = 2 * mb),
            ),
        )
        assertEquals(12 * mb, DownloadStorage.entryBytes(entry))
    }

    @Test
    fun backupDownloadMergeCapsAt1000Not100() {
        fun entry(i: Int) = DownloadEntry(
            downloadId = -i.toLong(), title = "T$i",
            fileName = "t$i.mkv", profileId = "p1",
            itemId = "$i", type = ContentType.VOD,
        )
        val existing = (1..600).map(::entry)
        val imported = (601..1200).map(::entry) + entry(1)
        val merged = BackupMerge.mergeDownloads(existing, imported)
        assertEquals(1000, merged.size)
        // Existing rows win and keep order; duplicate imported
        // identity is dropped.
        assertEquals(existing, merged.take(600))
        assertEquals(1, merged.count { it.itemId == "1" })
    }
}
