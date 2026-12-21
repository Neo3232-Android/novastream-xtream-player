package com.neo.novastream

import com.neo.novastream.data.AppSettings
import com.neo.novastream.data.BridgeClient
import com.neo.novastream.data.BridgeCrypto
import com.neo.novastream.data.BridgeLocalState
import com.neo.novastream.data.BridgeRecord
import com.neo.novastream.data.BridgeState
import com.neo.novastream.data.BridgeSync
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.ContinueItem
import com.neo.novastream.data.Discovery
import com.neo.novastream.data.DownloadEntry
import com.neo.novastream.data.FavItem
import com.neo.novastream.data.HistoryItem
import com.neo.novastream.data.Profile
import com.neo.novastream.data.ProfileType
import com.neo.novastream.data.ViewerMaturity
import com.neo.novastream.data.ViewerProfile
import com.neo.novastream.data.ViewerSettings
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Private Bridge (v1.2.190): derivation must stay byte-compatible
 * with streamora-bridge/client/bridge-client.mjs, records must
 * never carry credentials/stream URLs, newest wins, and the
 * debug export must strip everything sensitive.
 */
class BridgeTest {

    private val now = 1_766_000_000_000L

    private fun snapshot(
        profileId: String = "profile-1",
        viewerId: String = "viewer-1",
        favorites: List<FavItem> = emptyList(),
        history: List<HistoryItem> = emptyList(),
        continueWatching: List<ContinueItem> = emptyList(),
        downloads: List<DownloadEntry> = emptyList(),
        settings: AppSettings = AppSettings(),
        viewerSettings: ViewerSettings = ViewerSettings(),
        deviceId: String = "device-a",
    ): BridgeSync.Snapshot {
        val profile = Profile(
            id = profileId, name = "Main Server",
            type = ProfileType.XTREAM,
            server = "https://example.invalid",
            username = "secret-user", passwordEnc = "secret-pass",
        )
        val viewer = ViewerProfile(
            id = viewerId, serverProfileId = profileId,
            name = "Main", maturity = ViewerMaturity.ADULT,
            isDefault = true, settings = viewerSettings,
        )
        return BridgeSync.Snapshot(
            profiles = listOf(profile),
            viewers = listOf(viewer),
            activeProfileId = profileId,
            favorites = favorites,
            history = history,
            continueWatching = continueWatching,
            downloads = downloads,
            globalSettings = settings,
            deviceId = deviceId,
            deviceName = "GT 6",
        )
    }

    private fun favorite(profileId: String = "profile-1") = FavItem(
        profileId = profileId, type = ContentType.SERIES,
        itemId = "42", name = "Breaking Bad",
        icon = "https://img.example.com/bb.jpg?token=abc#frag",
        ext = "mkv",
        directUrl = "https://user:pass@host.example.com/movie.mkv",
        addedAt = now - 10_000, categoryId = "7",
        viewerId = "viewer-1",
    )

    @Test
    fun derivationMatchesReferenceClient() {
        val identity = BridgeCrypto.deriveIdentity("ABCD-EFGH-JKMN")
        assertEquals(
            "a05a380a160e480f3ef2a9929147b36df974b1c1f71ae2b6ee3bd3c957ec0575",
            identity.vaultId,
        )
        assertEquals(
            "d8d2ef22b613aee05103d0f587936b8127cbef0860f4280342e511eb4bd89b96",
            identity.writeToken,
        )
        assertEquals("ABCD-EFGH-JKMN", BridgeCrypto.formatPairingCode("abcd efgh jkmn"))
        assertTrue(BridgeCrypto.isValidPairingCode("ABCD-EFGH-JKMN"))
        assertFalse(BridgeCrypto.isValidPairingCode("ABCD-EFGH"))
        assertTrue(
            BridgeCrypto.generatePairingCode()
                .matches(Regex("[A-Z2-9]{4}-[A-Z2-9]{4}-[A-Z2-9]{4}")),
        )
    }

    @Test
    fun decryptsReferenceClientCiphertextAndRejectsWrongCode() {
        // Produced by bridge-client.mjs encryptState for the state
        // {favorites:{x:{...title:"Breaking Bad"}}, rest empty}.
        val identity = BridgeCrypto.deriveIdentity("ABCD-EFGH-JKMN")
        val state = BridgeCrypto.decryptState(
            identity,
            "2u9tmHO5AUneejnP",
            "yKWkDjk7mvCt61K7OcFGtZMTwEUySxSfnzoxPeluWLjzczLMQM259QYL+" +
                "hvCHpP/0NVkzj+ToERT4jwlVtXSHnjIoqAxu0wyO5AIe+GP2NuCIKKu0mYF7" +
                "WySDyeoGEue6vO5rkHXjm47rxJYLC9whgLqt7JxRFNprqQFswDaqRnfw3F9h6" +
                "VtbthLPle0ygBJOediRRZUwNcJmV2sTb3wxsRzGZq2098npIBXd6+UFT7nM+" +
                "rjoE0m0IvM7xziuUnKNXLNYYRORbuWZR+uH5cvvc3n0Ge7hd5jxyG1unm7",
        )
        val record = state.favorites.getValue("x")
        assertEquals("gt6", record.deviceId)
        assertEquals(
            "Breaking Bad",
            (record.data["title"] as JsonPrimitive).content,
        )
        assertTrue(state.progress.isEmpty())

        val wrong = BridgeCrypto.deriveIdentity("WXYZ-2345-6789")
        try {
            BridgeCrypto.decryptState(
                wrong, "2u9tmHO5AUneejnP",
                "yKWkDjk7mvCt61K7OcFGtZMTwEUySxSfnzoxPeluWLjzczLMQM259QYL+" +
                    "hvCHpP/0NVkzj+ToERT4jwlVtXSHnjIoqAxu0wyO5AIe+GP2NuCIKKu0mYF7" +
                    "WySDyeoGEue6vO5rkHXjm47rxJYLC9whgLqt7JxRFNprqQFswDaqRnfw3F9h6" +
                    "VtbthLPle0ygBJOediRRZUwNcJmV2sTb3wxsRzGZq2098npIBXd6+UFT7nM+" +
                    "rjoE0m0IvM7xziuUnKNXLNYYRORbuWZR+uH5cvvc3n0Ge7hd5jxyG1unm7",
            )
            fail("wrong code must not decrypt")
        } catch (expected: Exception) {
            // AEADBadTagException: joining with a wrong code fails
            // closed and leaves local data untouched.
        }
    }

    @Test
    fun mergeNewestWinsWithTombstonesAndDeviceTieBreak() {
        fun rec(id: String, at: Long, device: String, deleted: Boolean = false) =
            BridgeRecord(
                id = id, updatedAt = BridgeCrypto.timestamp(at),
                deviceId = device, deleted = deleted,
                data = buildJsonObject { put("name", id) },
            )
        val older = BridgeState(favorites = mapOf("a" to rec("a", now, "dev-a")))
        val newerDeleted = BridgeState(
            favorites = mapOf("a" to rec("a", now + 1000, "dev-b", deleted = true)),
        )
        assertTrue(
            BridgeCrypto.mergeStates(older, newerDeleted)
                .favorites.getValue("a").deleted,
        )
        assertTrue(
            BridgeCrypto.mergeStates(newerDeleted, older)
                .favorites.getValue("a").deleted,
        )
        val tieA = BridgeState(favorites = mapOf("a" to rec("a", now, "dev-a")))
        val tieB = BridgeState(favorites = mapOf("a" to rec("a", now, "dev-b")))
        assertEquals(
            "dev-b",
            BridgeCrypto.mergeStates(tieA, tieB).favorites.getValue("a").deviceId,
        )
        assertEquals(
            "dev-b",
            BridgeCrypto.mergeStates(tieB, tieA).favorites.getValue("a").deviceId,
        )
    }

    @Test
    fun assertCleanRefusesCredentialsAndStreamUrls() {
        val badField = buildJsonObject { put("password", "x") }
        val badUrl = buildJsonObject {
            put("icon", "https://host.example.com/movie.mkv")
        }
        listOf(badField, badUrl).forEach { value ->
            try {
                BridgeCrypto.assertClean(value)
                fail("must refuse $value")
            } catch (expected: IllegalArgumentException) {
            }
        }
        BridgeCrypto.assertClean(
            buildJsonObject { put("icon", "https://img.example.com/a.jpg") },
        )
    }

    @Test
    fun prepareStripsCredentialsUrlsAndDeviceLocalSettings() {
        val settings = AppSettings(
            parentalEnabled = true, parentalPinHash = "pin-hash",
            appLockPinHash = "lock-hash", kidsMode = true,
            downloadFolderUri = "content://folder/secret",
            downloadFolderName = "Secret Folder",
            userAgentCustom = "CustomUA/1.0",
            accent = "violet",
        )
        val download = DownloadEntry(
            downloadId = 9, title = "Breaking Bad S2 E5",
            fileName = "bb-s2e5.mkv", createdAt = now - 5000,
            poster = "https://user:pass@img.example.com/p.jpg?x=1",
            itemId = "42", type = ContentType.SERIES,
            resumePositionMs = 2_000_000, profileId = "profile-1",
            episodeId = "e5", season = 2, episodeNum = 5,
            storageUri = "content://downloads/secret",
            sizeBytes = 123_456,
        )
        val prepared = BridgeSync.prepareLocal(
            snapshot(
                favorites = listOf(favorite()),
                downloads = listOf(download),
                settings = settings,
                viewerSettings = ViewerSettings(
                    followedActors = listOf("7|Bryan Cranston|https://img.example.com/b.jpg"),
                    myListPinnedKeys = listOf("profile-1|SERIES_42"),
                ),
            ),
            BridgeLocalState(enabled = true, deviceId = "device-a"),
            now,
        )
        val wire = BridgeCrypto.json.encodeToString(prepared.state)
        listOf(
            "secret-user", "secret-pass", "pin-hash", "lock-hash",
            "content://", "CustomUA", "user:pass", "token=abc",
            "directUrl", "storageUri", "downloadFolder",
        ).forEach { forbidden ->
            assertFalse("wire must not contain $forbidden", forbidden in wire)
        }
        val fav = prepared.state.favorites.values.single()
        assertEquals(
            "https://img.example.com/bb.jpg",
            (fav.data["icon"] as JsonPrimitive).content,
        )
        assertFalse("downloads" in wire)
        assertFalse("bb-s2e5.mkv" in wire)
        assertTrue(prepared.state.settings.containsKey("global"))
        assertTrue(prepared.state.settings.keys.any { it.startsWith("viewer:") })
        assertTrue(prepared.state.settings.keys.any { it.startsWith("device:") })
    }

    @Test
    fun applyRemoteRowsAndLeavesLocalDownloadsUntouched() {
        val remoteContinue = ContinueItem(
            profileId = "other-profile", key = "SERIES_42_e5",
            title = "Breaking Bad", icon = "https://img.example.com/bb.jpg",
            type = ContentType.SERIES, itemId = "42", episodeId = "e5",
            ext = "mkv", directUrl = "https://host.example.com/x.mkv",
            positionMs = 2_000_000, durationMs = 2_820_000,
            updatedAt = now - 1000, categoryId = "7",
            viewerId = "other-viewer",
        )
        val remoteHistory = HistoryItem(
            profileId = "other-profile", type = ContentType.SERIES,
            itemId = "42", name = "Breaking Bad",
            icon = "", ext = "mkv", directUrl = "",
            watchedAt = now - 1000, finished = false,
            positionMs = 2_000_000, durationMs = 2_820_000,
            viewerId = "other-viewer",
        )
        val remoteDownload = DownloadEntry(
            downloadId = 3, title = "Breaking Bad S2 E5",
            fileName = "bb.mkv", createdAt = now - 9000,
            itemId = "42", type = ContentType.SERIES,
            resumePositionMs = 2_000_000, profileId = "other-profile",
            episodeId = "e5", season = 2, episodeNum = 5,
            storageUri = "content://remote/secret", sizeBytes = 999,
        )
        val remote = BridgeSync.prepareLocal(
            snapshot(
                profileId = "other-profile", viewerId = "other-viewer",
                favorites = listOf(
                    favorite("other-profile").copy(viewerId = "other-viewer"),
                ),
                history = listOf(remoteHistory),
                continueWatching = listOf(remoteContinue),
                downloads = listOf(remoteDownload),
                settings = AppSettings(themePack = "Aurora", parentalPinHash = "remote-pin"),
                viewerSettings = ViewerSettings(accent = "cyan"),
                deviceId = "device-b",
            ),
            BridgeLocalState(enabled = true, deviceId = "device-b"),
            now,
        ).state

        val localDownload = remoteDownload.copy(
            downloadId = 77, profileId = "profile-1",
            resumePositionMs = 10, storageUri = "content://local/keep",
            fileName = "local.mkv",
        )
        val applied = BridgeSync.applyMerged(
            snapshot(
                downloads = listOf(localDownload),
                settings = AppSettings(accent = "indigo", parentalPinHash = "local-pin"),
            ),
            remote,
            now,
        )
        assertEquals(1, applied.favorites.size)
        assertEquals("profile-1", applied.favorites.single().profileId)
        assertEquals("", applied.favorites.single().directUrl)
        assertEquals(1, applied.history.size)
        assertEquals(1, applied.continueWatching.size)
        assertEquals(2_000_000L, applied.continueWatching.single().positionMs)
        assertEquals("Aurora", applied.globalSettings.themePack)
        assertEquals("cyan", applied.viewers.single().settings.accent)
        assertEquals("local-pin", applied.globalSettings.parentalPinHash)
        // Downloads are local-only and byte-for-byte untouched.
        assertEquals(listOf(localDownload), applied.downloads)

        // Remote state invents no local download entry.
        val noLocalFile = BridgeSync.applyMerged(snapshot(), remote, now)
        assertTrue(noLocalFile.downloads.isEmpty())
        assertTrue(noLocalFile.representedIds["downloads"].isNullOrEmpty())
    }

    @Test
    fun deletionsTombstoneOnlyAfterFirstSyncAndJoinPrefersRemoteSettings() {
        val withFav = BridgeSync.prepareLocal(
            snapshot(favorites = listOf(favorite())),
            BridgeLocalState(enabled = true, deviceId = "device-a"),
            now,
        )
        val afterDelete = BridgeSync.prepareLocal(
            snapshot(),
            BridgeLocalState(
                enabled = true, deviceId = "device-a",
                shadow = withFav.state,
                lastLocalIds = withFav.representedIds,
            ),
            now + 1000,
        )
        assertTrue(afterDelete.state.favorites.values.single().deleted)

        // First join: unseen remote records are never tombstoned and
        // timestamp-less local settings lose to the vault.
        val joining = BridgeSync.prepareLocal(
            snapshot(settings = AppSettings(accent = "indigo")),
            BridgeLocalState(
                enabled = true, deviceId = "device-a",
                preferRemoteOnFirstSync = true,
            ),
            now,
        )
        assertTrue(joining.state.favorites.isEmpty())
        assertEquals(
            BridgeCrypto.timestamp(0),
            joining.state.settings.getValue("global").updatedAt,
        )
    }

    @Test
    fun devicePresenceDoesNotSelfTriggerSyncLoop() {
        // v1.2.192 loop: prepareLocal rewrote the device record
        // with a fresh lastSeen/updatedAt every sync, so merged
        // always differed from the vault and another sync was
        // scheduled forever (constant Syncing/Just now).
        val first = BridgeSync.prepareLocal(
            snapshot(favorites = listOf(favorite())),
            BridgeLocalState(enabled = true, deviceId = "device-a"),
            now,
        )
        val second = BridgeSync.prepareLocal(
            snapshot(favorites = listOf(favorite())),
            BridgeLocalState(
                enabled = true, deviceId = "device-a",
                shadow = first.state,
                lastLocalIds = first.representedIds,
            ),
            now + 5_000,
        )
        assertEquals(
            first.state.settings.getValue("device:device-a"),
            second.state.settings.getValue("device:device-a"),
        )
        assertFalse(
            BridgeSync.hasMeaningfulDifference(second.state, first.state),
        )
        // A real content change still counts.
        val changed = BridgeSync.prepareLocal(
            snapshot(),
            BridgeLocalState(
                enabled = true, deviceId = "device-a",
                shadow = first.state,
                lastLocalIds = first.representedIds,
            ),
            now + 6_000,
        )
        assertTrue(
            BridgeSync.hasMeaningfulDifference(changed.state, first.state),
        )
    }

    @Test
    fun syncNowCreatesVaultWithCiphertextOnlyAndRetriesConflict() {
        val server = MockWebServer()
        server.start()
        try {
            val local = BridgeSync.prepareLocal(
                snapshot(favorites = listOf(favorite())),
                BridgeLocalState(enabled = true, deviceId = "device-a"),
                now,
            ).state
            server.enqueue(MockResponse().setResponseCode(404))
            server.enqueue(
                MockResponse().setResponseCode(200)
                    .setBody("""{"version":1,"updatedAt":"2026-12-21T10:00:00.000Z"}"""),
            )
            val client = BridgeClient(baseUrl = server.url("/").toString())
            val result = runBlocking {
                client.syncNow("ABCD-EFGH-JKMN", local)
            }
            assertEquals(1L, result.version)
            val get = server.takeRequest()
            assertEquals("GET", get.method)
            assertTrue(get.path!!.contains("/v1/vault/a05a380a"))
            val put = server.takeRequest()
            assertEquals("PUT", put.method)
            assertEquals(
                "d8d2ef22b613aee05103d0f587936b8127cbef0860f4280342e511eb4bd89b96",
                put.getHeader("x-bridge-write"),
            )
            val body = put.body.readUtf8()
            assertFalse("Breaking Bad" in body)
            assertFalse("ABCD" in body)
            assertFalse("secret" in body)

            // 409: re-pull, merge, push again.
            server.enqueue(MockResponse().setResponseCode(404))
            server.enqueue(MockResponse().setResponseCode(409))
            server.enqueue(MockResponse().setResponseCode(404))
            server.enqueue(
                MockResponse().setResponseCode(200)
                    .setBody("""{"version":2,"updatedAt":"2026-12-21T10:01:00.000Z"}"""),
            )
            val retried = runBlocking {
                client.syncNow("ABCD-EFGH-JKMN", local)
            }
            assertEquals(2L, retried.version)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun debugExportStripsCredentialsUrlsAndPairingCode() {
        val export = BridgeSync.debugExport(
            BridgeSync.DebugInput(
                appVersion = "1.2.190",
                androidSdk = 36,
                deviceModel = "realme GT 6",
                catalogCounts = Triple(1250, 32753, 8421),
                catalogFetchedAtMs = now - 60_000,
                catalogLoading = false,
                catalogUpdating = false,
                pendingAutoRefresh = true,
                catalogRefreshPrompt = false,
                autoRefresh = "Daily",
                catalogDiff = Discovery.CatalogDiff(
                    newTitleCount = 3, updatedSeriesCount = 2,
                ),
                newEpisodeIds = mapOf("profile-1_SERIES_42" to setOf("e6")),
                snapshot = snapshot(
                    favorites = listOf(favorite()),
                    settings = AppSettings(
                        parentalPinHash = "pin-hash",
                        downloadFolderUri = "content://folder/secret",
                        userAgentCustom = "CustomUA/1.0",
                    ),
                ),
                bridge = BridgeLocalState(
                    enabled = true,
                    pairingCodeEnc = "encrypted-code-blob",
                    deviceId = "device-a", deviceName = "GT 6",
                    lastSyncedAtMs = now - 1000, lastVersion = 4,
                    status = "synced",
                ),
                nowMs = now,
            ),
        )
        assertTrue("Breaking Bad" in export)
        assertTrue("32753" in export)
        assertTrue("newTitleCount" in export)
        listOf(
            "secret-user", "secret-pass", "pin-hash", "content://",
            "CustomUA", "encrypted-code-blob", "user:pass",
            "profile-1", "https://",
        ).forEach { forbidden ->
            assertFalse("export must not contain $forbidden", forbidden in export)
        }
    }
}
