package com.neo.novastream

import com.neo.novastream.data.AppSettings
import com.neo.novastream.data.BackupMerge
import com.neo.novastream.data.BridgeLocalState
import com.neo.novastream.data.BridgeSync
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.FavGroup
import com.neo.novastream.data.FavItem
import com.neo.novastream.data.HiddenCategory
import com.neo.novastream.data.PosterMath
import com.neo.novastream.data.Profile
import com.neo.novastream.data.ProfileType
import com.neo.novastream.data.TasteEntry
import com.neo.novastream.data.TasteSignal
import com.neo.novastream.data.UiDataBridge
import com.neo.novastream.data.ViewerMaturity
import com.neo.novastream.data.ViewerProfile
import com.neo.novastream.player.ScrubThumbnails
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Final integration K (v1.2.227): Stalker call sites, Bridge
 * watched/groups/hidden/taste transport, backup MAC, WT
 * share/paste+persistence, subtitle retry, local-only scrub
 * thumbnails (preview owed), Arabic strings, god splits,
 * ui->data core bridge, detekt CI, room3-paging drop,
 * largeHeap decision, PIN FLAG_SECURE.
 */
class V227AuditKTest {

    private val now = 1_766_000_000_000L

    private fun repoFile(path: String): File? = listOf(
        File(path), File("../$path"), File("../../$path"),
    ).firstOrNull { it.exists() }

    private fun fav(id: String, name: String) = FavItem(
        profileId = "profile-1", type = ContentType.VOD,
        itemId = id, name = name, addedAt = now - 1_000,
        viewerId = "viewer-1",
        directUrl = "https://user:pass@host.example.com/x.mkv",
    )

    private fun snapshot(
        watched: List<FavItem> = listOf(fav("9", "Watched Film")),
        groups: List<FavGroup> = listOf(
            FavGroup(
                id = "g1", profileId = "profile-1",
                name = "Weekend", itemKeys = listOf("VOD:9"),
                viewerId = "viewer-1",
            ),
        ),
        hidden: List<HiddenCategory> = listOf(
            HiddenCategory("profile-1", ContentType.LIVE, "55"),
        ),
        taste: List<TasteEntry> = listOf(
            TasteEntry(
                profileId = "profile-1", type = ContentType.VOD,
                itemId = "9", name = "Watched Film",
                genre = "Drama", signal = TasteSignal.LIKE,
                updatedAt = now - 500,
            ),
        ),
    ) = BridgeSync.Snapshot(
        profiles = listOf(
            Profile(
                id = "profile-1", name = "Main",
                type = ProfileType.XTREAM,
                server = "https://example.invalid",
                username = "u", passwordEnc = "secret",
                syncId = "sync-profile-1",
            ),
        ),
        viewers = listOf(
            ViewerProfile(
                id = "viewer-1", serverProfileId = "profile-1",
                name = "Main", maturity = ViewerMaturity.ADULT,
                isDefault = true, syncId = "sync-viewer-1",
            ),
        ),
        activeProfileId = "profile-1",
        favorites = emptyList(), history = emptyList(),
        continueWatching = emptyList(), downloads = emptyList(),
        globalSettings = AppSettings(),
        deviceId = "device-a", deviceName = "GT 6",
        appVersion = "1.2.227",
        watched = watched, favGroups = groups,
        hiddenCategories = hidden, tasteSignals = taste,
    )

    @Test
    fun bridgeWatchedGroupsHiddenTasteRoundTrip() {
        val snap = snapshot()
        val prepared = BridgeSync.prepareLocal(
            snap, BridgeLocalState(), now,
        )
        val kinds = prepared.state.settings.values
            .mapNotNull {
                (it.data["kind"] as? kotlinx.serialization.json
                    .JsonPrimitive)?.content
            }.toSet()
        assertTrue(
            kinds.containsAll(
                setOf(
                    "watched", "fav-group",
                    "hidden-category", "taste",
                ),
            ),
        )
        // No credential/direct URL rides along.
        prepared.state.settings.values.forEach { rec ->
            assertFalse(rec.data.toString().contains("pass@host"))
        }
        val applied = BridgeSync.applyMerged(
            snap, prepared.state, now,
        )
        assertEquals(listOf("9"), applied.watched.map { it.itemId })
        // directUrl is local-only: preserved from the local
        // row on apply (like favorites/history/continue), but
        // never carried in the synced record (asserted above).
        assertEquals(
            "https://user:pass@host.example.com/x.mkv",
            applied.watched.single().directUrl,
        )
        // A device with no local row receives no directUrl.
        val remoteApplied = BridgeSync.applyMerged(
            snapshot(watched = emptyList()), prepared.state, now,
        )
        assertEquals("", remoteApplied.watched.single().directUrl)
        assertEquals("Weekend", applied.favGroups.single().name)
        assertEquals(
            listOf("VOD:9"), applied.favGroups.single().itemKeys,
        )
        assertEquals(
            "55", applied.hiddenCategories.single().categoryId,
        )
        assertEquals(
            TasteSignal.LIKE, applied.tasteSignals.single().signal,
        )
    }

    @Test
    fun bridgeNoRecordsKeepsLocalRows() {
        // Old vault with no watched/group/hidden/taste records
        // must not wipe local rows on apply.
        val snap = snapshot()
        val prepared = BridgeSync.prepareLocal(
            snapshot(
                watched = emptyList(), groups = emptyList(),
                hidden = emptyList(), taste = emptyList(),
            ),
            BridgeLocalState(), now,
        )
        val applied = BridgeSync.applyMerged(
            snap, prepared.state, now,
        )
        assertEquals(1, applied.watched.size)
        assertEquals(1, applied.favGroups.size)
        assertEquals(1, applied.hiddenCategories.size)
        assertEquals(1, applied.tasteSignals.size)
    }

    @Test
    fun bridgeFingerprintCoversNewKinds() {
        val base = BridgeSync.fingerprint(snapshot())
        assertNotEquals(
            base,
            BridgeSync.fingerprint(
                snapshot(watched = listOf(fav("10", "Other"))),
            ),
        )
        assertNotEquals(
            base,
            BridgeSync.fingerprint(snapshot(hidden = emptyList())),
        )
        assertNotEquals(
            base,
            BridgeSync.fingerprint(snapshot(taste = emptyList())),
        )
    }

    @Test
    fun backupMacOnlyWithSecrets() {
        val imported = Profile(
            id = "p2", name = "Portal", type = ProfileType.STALKER,
            server = "https://portal.example.invalid",
            username = "", stalkerMacEnc = "AA:BB:CC:DD:EE:FF",
        )
        val plain = BackupMerge.mergeProfiles(
            existing = emptyList(), imported = listOf(imported),
            keepPasswords = false, newId = { "new-1" },
        )
        assertEquals("", plain.profiles.single().stalkerMacEnc)
        // Encrypted-backup path: caller re-encrypts for this
        // device first, then keepPasswords=true preserves it.
        val secret = BackupMerge.mergeProfiles(
            existing = emptyList(),
            imported = listOf(
                imported.copy(stalkerMacEnc = "enc:mac"),
            ),
            keepPasswords = true, newId = { "new-1" },
        )
        assertEquals(
            "enc:mac",
            secret.profiles.single().stalkerMacEnc,
        )
    }

    @Test
    fun scrubThumbnailsLocalOnlyAndPreviewOwed() {
        assertTrue(ScrubThumbnails.PREVIEW_OWED)
        assertFalse(
            ScrubThumbnails.allowed(
                "https://user:pass@host.example.com/movie.mkv",
            ),
        )
        assertTrue(
            ScrubThumbnails.allowed("file:///data/movie.mkv"),
        )
    }

    @Test
    fun coreBridgeDefaultsAndPosterMath() {
        val none = UiDataBridge.NONE
        assertEquals("", none.channelLogoFor("x"))
        // Batch 5/6: no-data bridge fetched art is empty and
        // never schedules a resolve.
        assertEquals("", none.fetchedArtFor(
            com.neo.novastream.data.StreamItem(
                id = "1", name = "X",
                type = com.neo.novastream.data.ContentType.VOD,
            ),
        ).poster)
        assertFalse(none.fetchedArtNeedsResolve(
            com.neo.novastream.data.StreamItem(
                id = "1", name = "X",
                type = com.neo.novastream.data.ContentType.VOD,
            ),
        ))
        assertEquals(2f / 3f, PosterMath.posterAspect(0, 0), 0.001f)
        assertEquals(
            120f,
            PosterMath.bestRefreshForFps(
                24f, listOf(60f, 90f, 120f),
            ),
            0.001f,
        )
    }

    @Test
    fun sourceWiringGuards() {
        fun text(path: String) = repoFile(path)?.readText()
        // ui -> data edge gone.
        text("ui/build.gradle.kts")?.let {
            assertFalse(it.contains("project(\":data\")"))
            assertTrue(it.contains("project(\":core\")"))
        }
        // room3-paging dropped.
        text("data/build.gradle.kts")?.let {
            assertFalse(it.contains("room3.paging"))
        }
        text("gradle/libs.versions.toml")?.let {
            assertFalse(it.contains("androidx-room3-paging"))
        }
        // largeHeap kept deliberately, documented.
        text("app/src/main/AndroidManifest.xml")?.let {
            assertTrue(it.contains("android:largeHeap=\"true\""))
            assertTrue(it.contains("largeHeap DECISION"))
        }
        // Detekt CI bootstrap step + script.
        text(".github/workflows/android.yml")?.let {
            assertTrue(it.contains("detekt-ci.sh"))
        }
        assertTrue(
            repoFile(".github/scripts/detekt-ci.sh") != null,
        )
        // PIN secure dialog + WT share/paste + subtitle retry.
        text(
            "app/src/main/java/com/neo/novastream/ui/" +
                "SearchScreen.kt",
        )?.let { assertTrue(it.contains("secure = true")) }
        text(
            "feature/player/src/main/java/com/neo/" +
                "novastream/player/WatchTogetherSheet.kt",
        )?.let {
            assertTrue(it.contains("Share room code"))
            assertTrue(it.contains("Paste code"))
        }
        text(
            "app/src/main/java/com/neo/novastream/ui/" +
                "DownloadsScreen.kt",
        )?.let { assertTrue(it.contains("Retry subtitles")) }
        // God splits exist and Screens/AppViewModel shrank.
        listOf(
            "HomeScreen.kt", "BrowseScreen.kt",
            "SearchScreen.kt", "ScreensChrome.kt",
            "AppState.kt", "AppViewModelBackup.kt",
            "AppViewModelBridge.kt",
        ).forEach { name ->
            assertTrue(
                name,
                repoFile(
                    "app/src/main/java/com/neo/novastream/ui/$name",
                ) != null,
            )
        }
    }
}
