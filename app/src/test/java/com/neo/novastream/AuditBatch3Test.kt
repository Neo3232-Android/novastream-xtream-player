package com.neo.novastream

import com.neo.novastream.data.BridgeCrypto
import com.neo.novastream.data.BridgeRecord
import com.neo.novastream.data.BridgeState
import com.neo.novastream.data.BridgeSync
import com.neo.novastream.data.Profile
import com.neo.novastream.data.SettingsRegistry
import com.neo.novastream.data.ViewerProfile
import com.neo.novastream.player.BackgroundAudioService
import com.neo.novastream.player.DlnaRelay
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AuditBatch3Test {
    @Test fun profileScopeRenameProofWithUuid() {
        val a = Profile(id = "1", name = "Main", syncId = "uuid-1")
        val renamed = a.copy(name = "Renamed")
        assertEquals(BridgeSync.profileScope(a), BridgeSync.profileScope(renamed))
        assertNotEquals(BridgeSync.profileLegacyScope(a), BridgeSync.profileLegacyScope(renamed))
        val legacy = Profile(id = "2", name = "Main")
        assertEquals(BridgeSync.profileLegacyScope(legacy), BridgeSync.profileScope(legacy))
    }

    @Test fun ensureAndAdoptSyncIdsConverge() {
        var n = 0
        val (profiles, viewers) = BridgeSync.ensureSyncIds(
            listOf(Profile(id = "1", name = "Main")),
            listOf(ViewerProfile(id = "v", serverProfileId = "1", name = "Me")),
        ) { "id-${++n}" }
        assertTrue(profiles[0].syncId.isNotBlank())
        assertTrue(viewers[0].syncId.isNotBlank())
        assertEquals("aaa", BridgeSync.adoptSyncId("bbb", "aaa"))
        assertEquals("aaa", BridgeSync.adoptSyncId("aaa", "bbb"))
        assertEquals("x", BridgeSync.adoptSyncId("", "x"))
    }

    @Test fun settingsGroupsCoverGlobalFields() {
        assertEquals("appearance", SettingsRegistry.groupOf("designTheme"))
        assertEquals("playback", SettingsRegistry.groupOf("bufferProfile"))
        assertEquals("storage", SettingsRegistry.groupOf("downloadWifiOnly"))
        assertEquals("catalog", SettingsRegistry.groupOf("autoRefresh"))
    }

    @Test fun clockGuardClampsFutureWinner() {
        val now = 1_700_000_000_000L
        fun rec(id: String, ts: Long, device: String) = BridgeRecord(
            id = id,
            updatedAt = BridgeCrypto.timestamp(ts),
            deviceId = device,
            data = buildJsonObject { put("kind", "x") },
        )
        val future = BridgeState(settings = mapOf("global" to rec("global", now + 365L * 86_400_000, "b")))
        val normal = BridgeState(settings = mapOf("global" to rec("global", now, "a")))
        val merged = BridgeCrypto.mergeStates(normal, future, now)
        val winner = merged.settings.getValue("global")
        assertTrue(BridgeCrypto.timestampMs(winner.updatedAt) <= now + 86_400_000L)
    }

    @Test fun tombstoneCompactionDropsAncientOnly() {
        val now = 1_700_000_000_000L
        fun tomb(id: String, ageDays: Long) = BridgeRecord(
            id = id,
            updatedAt = BridgeCrypto.timestamp(now - ageDays * 86_400_000L),
            deviceId = "d",
            deleted = true,
            data = JsonObject(emptyMap()),
        )
        val state = BridgeState(
            favorites = mapOf(
                "old" to tomb("old", 200),
                "recent" to tomb("recent", 10),
            ),
        )
        val normalized = BridgeSync.normalize(state, now, "d")
        assertFalse(normalized.favorites.containsKey("old"))
        assertTrue(normalized.favorites.containsKey("recent"))
    }

    @Test fun dlnaSegmentAllowlistBlocksLanProxy() {
        val upstream = "https://provider.example/live/user/pass/1.m3u8"
        // No real DNS in tests: .example hosts resolve public.
        val publicDns: (String) -> List<ByteArray> = {
            listOf(byteArrayOf(93, 184.toByte(), 216.toByte(), 34))
        }
        assertTrue(
            DlnaRelay.isAllowedSegmentUrl(
                "https://cdn.example/seg1.ts", upstream, publicDns,
            ),
        )
        assertTrue(
            DlnaRelay.isAllowedSegmentUrl(
                "https://provider.example/seg1.ts", upstream,
                publicDns,
            ),
        )
        assertFalse(DlnaRelay.isAllowedSegmentUrl("http://192.168.1.1/admin", upstream))
        assertFalse(DlnaRelay.isAllowedSegmentUrl("http://127.0.0.1:8080/", upstream))
        assertFalse(DlnaRelay.isAllowedSegmentUrl("http://router.local/", upstream))
        // Local upstream keeps working.
        assertTrue(
            DlnaRelay.isAllowedSegmentUrl(
                "http://192.168.1.10:8080/seg.ts",
                "http://192.168.1.10:8080/live.m3u8",
            ),
        )
    }

    @Test fun mediaSessionControllerAllowlist() {
        assertTrue(BackgroundAudioService.isAllowedController("com.neo.novastream", "com.neo.novastream"))
        assertTrue(BackgroundAudioService.isAllowedController("com.android.systemui", "com.neo.novastream"))
        assertFalse(BackgroundAudioService.isAllowedController("com.evil.app", "com.neo.novastream"))
    }
}
