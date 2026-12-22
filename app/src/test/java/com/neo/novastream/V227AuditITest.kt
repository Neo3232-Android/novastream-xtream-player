package com.neo.novastream

import com.neo.novastream.data.AppSettings
import com.neo.novastream.data.BridgeLocalState
import com.neo.novastream.data.BridgeRecord
import com.neo.novastream.data.BridgeState
import com.neo.novastream.data.BridgeSync
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.CrossPlatformSync
import com.neo.novastream.data.FavItem
import com.neo.novastream.data.MultiViewLayout
import com.neo.novastream.data.MultiViewState
import com.neo.novastream.data.Profile
import com.neo.novastream.data.ProfileType
import com.neo.novastream.data.StreamItem
import com.neo.novastream.data.ViewerMaturity
import com.neo.novastream.data.ViewerProfile
import com.neo.novastream.ui.RecordingEngine
import com.neo.novastream.ui.formatRecordingBytes
import com.neo.novastream.ui.multiViewAssignSlot
import com.neo.novastream.ui.multiViewLayoutOptions
import java.io.File
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Audit P2 integration (v1.2.227, subset I): EPG guide UI,
 * multi-view, recording, Stalker and cross-platform sync
 * wiring. Logic + source-wiring guards; the screens themselves
 * are preview-owed and device-unverified.
 */
class V227AuditITest {

    private val now = 1_766_000_000_000L

    private fun favorite(name: String = "Breaking Bad") = FavItem(
        profileId = "profile-1", type = ContentType.SERIES,
        itemId = "42", name = name,
        icon = "https://img.example.com/bb.jpg",
        ext = "mkv",
        directUrl = "https://user:pass@host.example.com/movie.mkv",
        addedAt = now - 10_000, categoryId = "7",
        viewerId = "viewer-1",
    )

    private fun snapshot(
        favorites: List<FavItem> = listOf(favorite()),
    ) = BridgeSync.Snapshot(
        profiles = listOf(
            Profile(
                id = "profile-1", name = "Main Server",
                type = ProfileType.XTREAM,
                server = "https://example.invalid",
                username = "secret-user",
                passwordEnc = "secret-pass",
            ),
        ),
        viewers = listOf(
            ViewerProfile(
                id = "viewer-1", serverProfileId = "profile-1",
                name = "Main", maturity = ViewerMaturity.ADULT,
                isDefault = true,
            ),
        ),
        activeProfileId = "profile-1",
        favorites = favorites,
        history = emptyList(),
        continueWatching = emptyList(),
        downloads = emptyList(),
        globalSettings = AppSettings(),
        deviceId = "device-a",
        deviceName = "GT 6",
        appVersion = "1.2.227",
    )

    // ------------------------------------------------ cross-platform sync

    @Test
    fun prepareStampsLocalRecordsAndNeverLeaksLocalOnly() {
        val prepared = BridgeSync.prepareLocal(
            snapshot(), BridgeLocalState(), now,
        )
        val record = prepared.state.favorites.values.single()
        val meta = CrossPlatformSync.metaOf(record)
        assertEquals(CrossPlatformSync.PROTOCOL, meta.protocol)
        assertEquals(
            CrossPlatformSync.Platform.ANDROID, meta.platform,
        )
        assertEquals("1.2.227", meta.appVersion)
        assertTrue("favorites" in meta.capabilities)
        assertTrue(
            prepared.representedIds["favorites"]
                .orEmpty().contains(record.id),
        )
        // Credentials / direct URLs / MAC-shaped fields never
        // enter a prepared record, in any collection.
        val all = listOf(
            prepared.state.favorites, prepared.state.progress,
            prepared.state.history, prepared.state.settings,
        ).flatMap { it.values }
        all.forEach { rec ->
            assertFalse(
                CrossPlatformSync.containsLocalOnlyField(rec.data),
            )
            assertFalse(rec.data.containsKey("directUrl"))
            assertFalse(
                rec.data.toString().contains("secret-pass"),
            )
        }
        assertFalse(
            CrossPlatformSync.isSyncableCollection("recordings"),
        )
    }

    @Test
    fun unchangedPrepareIsVerbatimNoRetimestampOrLoop() {
        val first = BridgeSync.prepareLocal(
            snapshot(), BridgeLocalState(), now,
        )
        val second = BridgeSync.prepareLocal(
            snapshot(),
            BridgeLocalState(
                shadow = first.state,
                lastLocalIds = first.representedIds,
            ),
            now + 60_000,
        )
        assertEquals(first.state, second.state)
    }

    @Test
    fun changedRecordPreservesUnknownPeerFields() {
        val first = BridgeSync.prepareLocal(
            snapshot(), BridgeLocalState(), now,
        )
        val id = first.state.favorites.keys.single()
        val peerRecord = first.state.favorites.getValue(id).copy(
            deviceId = "device-ios",
            data = JsonObject(
                first.state.favorites.getValue(id).data +
                    ("ios_widget_pin" to JsonPrimitive("yes")) +
                    (CrossPlatformSync.KEY_PLATFORM to
                        JsonPrimitive("ios")),
            ),
        )
        val shadow = first.state.copy(
            favorites = mapOf(id to peerRecord),
        )
        val changed = BridgeSync.prepareLocal(
            snapshot(favorites = listOf(favorite("Breaking Bad 2"))),
            BridgeLocalState(
                shadow = shadow,
                lastLocalIds = first.representedIds,
            ),
            now + 60_000,
        )
        val record = changed.state.favorites.getValue(id)
        assertEquals(
            "\"yes\"", record.data["ios_widget_pin"].toString(),
        )
        assertEquals(
            "\"Breaking Bad 2\"", record.data["name"].toString(),
        )
        assertEquals(
            CrossPlatformSync.Platform.ANDROID,
            CrossPlatformSync.metaOf(record).platform,
        )
    }

    @Test
    fun newerProtocolHeldInPrepareAndApply() {
        val first = BridgeSync.prepareLocal(
            snapshot(), BridgeLocalState(), now,
        )
        val id = first.state.favorites.keys.single()
        val heldRecord = first.state.favorites.getValue(id).copy(
            deleted = true,
            data = JsonObject(
                first.state.favorites.getValue(id).data +
                    (CrossPlatformSync.KEY_PROTOCOL to
                        JsonPrimitive(
                            CrossPlatformSync.PROTOCOL + 1,
                        )),
            ),
        )
        val shadow = first.state.copy(
            favorites = mapOf(id to heldRecord),
        )
        // Prepare: held verbatim, not represented, not restamped.
        val prepared = BridgeSync.prepareLocal(
            snapshot(),
            BridgeLocalState(
                shadow = shadow,
                lastLocalIds = first.representedIds,
            ),
            now + 60_000,
        )
        assertEquals(
            heldRecord, prepared.state.favorites.getValue(id),
        )
        assertFalse(
            prepared.representedIds["favorites"]
                .orEmpty().contains(id),
        )
        // Apply: held tombstone neither applies nor deletes the
        // local row; it is reported as held.
        val applied = BridgeSync.applyMerged(
            snapshot(), shadow, now + 60_000,
        )
        assertEquals(
            listOf("42"), applied.favorites.map { it.itemId },
        )
        assertEquals(
            listOf(id), applied.heldRecordIds["favorites"],
        )
        assertFalse(
            applied.representedIds["favorites"]
                .orEmpty().contains(id),
        )
        assertTrue(
            BridgeSync.negotiatePeer(shadow).peerIsNewer,
        )
    }

    @Test
    fun mergeCrossPlatformWinnerTombstoneAndClamp() {
        fun record(
            updatedAt: String,
            deviceId: String = "device-a",
            deleted: Boolean = false,
        ) = BridgeRecord(
            id = "fav:1", updatedAt = updatedAt,
            deviceId = deviceId, deleted = deleted,
            data = buildJsonObject { put("name", "Film") },
        )
        val edit = record("2026-12-22T10:00:00.000Z")
        val tombstone = record(
            "2026-12-22T10:00:00.000Z", deleted = true,
        )
        val merged = BridgeSync.mergeCrossPlatform(
            BridgeState(favorites = mapOf("fav:1" to edit)),
            BridgeState(favorites = mapOf("fav:1" to tombstone)),
            nowMs = now,
        )
        assertTrue(merged.favorites.getValue("fav:1").deleted)
        // Far-future clock is clamped to now+1day in the winner.
        val future = record("2999-01-01T00:00:00.000Z")
        val clamped = BridgeSync.mergeCrossPlatform(
            BridgeState(favorites = mapOf("fav:1" to future)),
            BridgeState(),
            nowMs = now,
        ).favorites.getValue("fav:1")
        assertEquals(
            com.neo.novastream.data.BridgeCrypto.timestamp(
                now + 86_400_000L,
            ),
            clamped.updatedAt,
        )
    }

    // ------------------------------------------------ multi-view

    @Test
    fun multiViewAssignSlotAndLayoutCap() {
        var state = MultiViewState.empty(MultiViewLayout.GRID_4)
            .open("a").open("b")
        // Assign into a specific empty slot.
        state = multiViewAssignSlot(state, 3, "c")
        assertEquals(
            listOf("a", "b", null, "c"), state.slotChannelIds,
        )
        assertEquals(3, state.focusedIndex)
        assertEquals(1f, state.gainFor(3), 0f)
        // Assign an already-visible channel: swap, no duplicate.
        state = multiViewAssignSlot(state, 0, "c")
        assertEquals(
            listOf("c", "b", null, "a"), state.slotChannelIds,
        )
        assertEquals(3, state.occupiedCount)
        // Replace an occupied slot.
        state = multiViewAssignSlot(state, 1, "d")
        assertEquals(
            listOf("c", "d", null, "a"), state.slotChannelIds,
        )
        assertEquals(
            listOf(MultiViewLayout.SINGLE),
            multiViewLayoutOptions(1),
        )
        assertEquals(
            listOf(
                MultiViewLayout.SINGLE,
                MultiViewLayout.SPLIT_2,
            ),
            multiViewLayoutOptions(2),
        )
        assertEquals(3, multiViewLayoutOptions(4).size)
    }

    // ------------------------------------------------ recording

    @Test
    fun recordingHlsParsingRefusesMasterAndEncryption() {
        val media = RecordingEngine.parseHlsPlaylist(
            """
            #EXTM3U
            #EXT-X-TARGETDURATION:6
            #EXT-X-MEDIA-SEQUENCE:100
            #EXTINF:6.0,
            seg100.ts
            #EXTINF:6.0,
            /live/seg101.ts
            """.trimIndent(),
            "http://host.example/live/channel.m3u8?token=x",
        ) as RecordingEngine.HlsPlaylist.Media
        assertEquals(100L, media.mediaSequence)
        assertEquals(6L, media.targetDurationSec)
        assertFalse(media.encrypted)
        assertEquals(
            listOf(
                "http://host.example/live/seg100.ts",
                "http://host.example/live/seg101.ts",
            ),
            media.segments,
        )
        // Master = automatic quality picking: refused.
        assertEquals(
            RecordingEngine.HlsPlaylist.Master,
            RecordingEngine.parseHlsPlaylist(
                "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\n" +
                    "low.m3u8\n",
                "http://host.example/master.m3u8",
            ),
        )
        val encrypted = RecordingEngine.parseHlsPlaylist(
            "#EXTM3U\n#EXT-X-KEY:METHOD=AES-128," +
                "URI=\"key.bin\"\n#EXTINF:6,\na.ts\n",
            "http://host.example/live.m3u8",
        ) as RecordingEngine.HlsPlaylist.Media
        assertTrue(encrypted.encrypted)
        assertNull(
            RecordingEngine.parseHlsPlaylist(
                "not a playlist", "http://host.example/x.ts",
            ),
        )
        assertEquals(
            "rec:p:c:123",
            RecordingEngine.ruleIdFor("p", "c", 123),
        )
        assertEquals(
            "rec:p:c:123@123",
            RecordingEngine.jobIdFor("rec:p:c:123", 123),
        )
        assertEquals("1 MB", formatRecordingBytes(1024 * 1024))
    }

    // ------------------------------------------------ stalker model

    @Test
    fun stalkerProfileAndItemDefaultsCarryNoPlainSecret() {
        val profile = Profile(
            id = "p", name = "MAG", type = ProfileType.STALKER,
            server = "http://portal.example",
        )
        assertEquals("", profile.stalkerMacEnc)
        assertEquals("", profile.passwordEnc)
        val item = StreamItem(
            id = "stalker:5", name = "News",
            type = ContentType.LIVE,
        )
        assertEquals("", item.stalkerCmd)
        assertEquals("", item.directUrl)
    }

    // ------------------------------------------------ source wiring

    private fun repoRoot(): File =
        listOf(File("."), File(".."), File("../.."))
            .firstOrNull {
                File(it, "app/src/main/AndroidManifest.xml")
                    .exists()
            } ?: error("repo root not found")

    private fun source(path: String): String =
        File(repoRoot(), path).readText()

    @Test
    fun p2ScreensWiredWithExistingDesignOnly() {
        val screens = source(
            "app/src/main/java/com/neo/novastream/ui/Screens.kt",
        )
        listOf(
            "overlay = \"multiview\"",
            "overlay = \"recordings\"",
            "overlay = \"stalker\"",
            "MultiViewScreen(",
            "RecordingsScreen(",
            "StalkerScreen(",
            "RecordingEngine.scheduleAll",
        ).forEach { needle ->
            assertTrue(needle, needle in screens)
        }
        val guide = source(
            "app/src/main/java/com/neo/novastream/ui/" +
                "FeatureScreens.kt",
        )
        listOf(
            "EpgGuide.build(", "EpgGuide.search(",
            "EpgGuide.reminderFor(", "RecordingRule.fromProgram(",
            "RecordingEngine.scheduleRule(",
            "GlassCard(", "NovaChip(", "NovaDialog(",
        ).forEach { needle ->
            assertTrue(needle, needle in guide)
        }
        val manifest = source("app/src/main/AndroidManifest.xml")
        assertTrue("RecordingCaptureService" in manifest)
        assertTrue("RecordingAlarmReceiver" in manifest)
        assertTrue(
            "foregroundServiceType=\"dataSync\"" in manifest,
        )
    }

    @Test
    fun credentialsNeverPersistedOrLoggedInP2Files() {
        val files = listOf(
            "app/src/main/java/com/neo/novastream/ui/StalkerUi.kt",
            "app/src/main/java/com/neo/novastream/ui/" +
                "RecordingService.kt",
            "app/src/main/java/com/neo/novastream/ui/" +
                "MultiViewScreen.kt",
        )
        files.forEach { path ->
            val text = source(path)
            assertFalse(path, "Log." in text)
            assertFalse(path, "println(" in text)
            assertFalse(path, "AppLog" in text)
        }
        val stalker = source(files[0])
        // Token session-only; MAC encrypted before save.
        assertTrue("stalkerMacEnc = encrypted" in stalker)
        assertTrue("Crypto.encrypt(" in stalker)
        assertTrue("maskedMacFor" in stalker)
        val recording = source(files[1])
        // URL resolved in-service, never in an intent extra.
        assertFalse("EXTRA_URL" in recording)
        assertTrue("resolveStream(store, rule)" in recording)
        assertTrue("HlsPlaylist.Master" in recording)
        // Store encrypts the Stalker cmd at rest.
        val store = source(
            "data/src/main/java/com/neo/novastream/data/Store.kt",
        )
        assertTrue("stalkerCmd = encUrl(stalkerCmd)" in store)
        assertTrue("recordingRules" in store)
        assertTrue("multiViewStates" in store)
    }
}
