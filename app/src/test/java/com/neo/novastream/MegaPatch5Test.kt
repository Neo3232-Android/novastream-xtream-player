package com.neo.novastream

import com.neo.novastream.data.BridgeSync
import com.neo.novastream.data.Catalog
import com.neo.novastream.data.CatalogRoomStore
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.CredentialRedirect
import com.neo.novastream.data.JsonUtil
import com.neo.novastream.data.SegmentedDownloader
import com.neo.novastream.data.StreamItem
import com.neo.novastream.data.WatchTogether
import com.neo.novastream.data.WatchTogetherRoomGuard
import com.neo.novastream.data.XtreamApi
import com.neo.novastream.player.CastSupport
import com.neo.novastream.player.Dlna
import com.neo.novastream.player.DlnaRelay
import com.neo.novastream.player.PlaybackRecovery
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * PATCH 5/6 mega-combined (audit1 #8,9,10,25; audit2 #3-7,9-32).
 * Pure-logic tests + source guards pinning the fixes.
 */
class MegaPatch5Test {

    private fun src(path: String) = java.io.File(path).readText()

    // ---- audit2 #10 credential redirects ----
    @Test fun redirectPolicy() {
        assertFalse(CredentialRedirect.allowed(
            "https", "a.example", emptySet(), "http", "a.example"))
        assertFalse(CredentialRedirect.allowed(
            "http", "a.example", setOf("username", "password"),
            "http", "cdn.example"))
        assertTrue(CredentialRedirect.allowed(
            "http", "a.example", setOf("username"),
            "https", "a.example"))
        // Path-credential stream may redirect to CDN (no downgrade).
        assertTrue(CredentialRedirect.allowed(
            "http", "a.example", emptySet(), "https", "cdn.example"))
        assertFalse(CredentialRedirect.allowed(
            "https", "vault.example", emptySet(),
            "https", "other.example", sameHostOnly = true))
    }

    // ---- audit2 #11-15 coercion / server / M3U ----
    @Test fun coercion() {
        assertEquals(7.5, JsonUtil.ratingDouble("7.5/10"), 0.001)
        assertEquals(7.5, JsonUtil.ratingDouble("75%"), 0.001)
        assertEquals(7.5, JsonUtil.ratingDouble("7,5"), 0.001)
        with(JsonUtil) {
            val obj = JsonUtil.parseOrNull(
                "{\"a\":\"y\",\"b\":\"1.0\"," +
                    "\"d\":\"2024-01-15\"}").obj()
            assertTrue(obj.bool("a"))
            assertTrue(obj.bool("b"))
            assertTrue(obj.long("d") > 0L)
        }
    }

    @Test fun normalizeServerKeepsBasePath() {
        assertEquals(
            "http://host.example/xtream",
            XtreamApi.normalizeServer(
                "http://host.example/xtream/player_api.php"))
        assertEquals(
            "http://host.example:8080",
            XtreamApi.normalizeServer("host.example:8080/c"))
    }

    @Test fun m3uIdentityAndType() {
        assertEquals(
            XtreamApi("test").m3uId("http://x/a.ts", "A", "G"),
            XtreamApi("test").m3uId("http://x/a.ts", "A", "G"))
        assertNotEquals(
            XtreamApi("test").m3uId("http://x/a.ts", "A", "G"),
            XtreamApi("test").m3uId("http://x/b.ts", "A", "G"))
        assertEquals(ContentType.SERIES,
            XtreamApi("test").m3uType("http://x/series/u/p/1.mkv", ""))
        assertEquals(ContentType.VOD,
            XtreamApi("test").m3uType("http://x/movie/u/p/1.mkv", ""))
        assertEquals(ContentType.LIVE,
            XtreamApi("test").m3uType("http://x/live/u/p/1.ts", "News"))
        assertEquals(
            Charsets.UTF_8,
            XtreamApi("test").sniffCharset("hello".toByteArray()))
    }

    @Test fun multiCategoryMembership() {
        val item = StreamItem(
            id = "1", name = "X", type = ContentType.VOD,
            categoryId = "10", categoryIds = listOf("10", "20"))
        assertTrue(item.belongsToCategory("20"))
        assertFalse(item.belongsToCategory("30"))
        assertEquals(listOf("10", "20"), item.allCategoryIds())
    }

    // ---- audit2 #6 room fingerprint ----
    @Test fun catalogFingerprint() {
        fun item(id: String) =
            StreamItem(id = id, name = id, type = ContentType.VOD)
        val a = Catalog(vod = listOf(item("1"), item("2")))
        val b = Catalog(vod = listOf(item("2"), item("1")))
        assertEquals(
            CatalogRoomStore.fingerprint(a),
            CatalogRoomStore.fingerprint(a.copy()))
        assertNotEquals(
            CatalogRoomStore.fingerprint(a),
            CatalogRoomStore.fingerprint(b))
    }

    // ---- audit2 #28-30 sync sanitizer ----
    @Test fun artSanitizerRejectsCredentialPath() {
        assertEquals("", BridgeSync.sanitizeArtUrl(
            "http://host.example/movie/user/pass/123.jpg"))
        assertTrue(BridgeSync.sanitizeArtUrl(
            "https://image.tmdb.org/t/p/w500/abc.jpg").isNotBlank())
    }

    // ---- audit2 #19 ended decision ----
    @Test fun endedUnknownDuration() {
        assertEquals(
            PlaybackRecovery.EndedDecision.RECOVER,
            PlaybackRecovery.endedDecision(
                isLive = false, isCatchup = false,
                positionMs = 30_000L, durationMs = 0L))
        assertEquals(
            PlaybackRecovery.EndedDecision.COMPLETE,
            PlaybackRecovery.endedDecision(
                isLive = false, isCatchup = false,
                positionMs = 3_600_000L, durationMs = 0L))
    }

    // ---- audit2 #22 part meta v3 ----
    @Test fun partMetaValidator() {
        val v = SegmentedDownloader.validatorHash("\"abc\"", null, 100L)
        assertTrue(v.isNotBlank())
        assertEquals("", SegmentedDownloader.validatorHash(null, null, 100L))
        val meta = SegmentedDownloader.PartMeta(
            total = 100L, segments = 4, identity = "a".repeat(64),
            validator = v, completedSegments = setOf(0, 2))
        val decoded = SegmentedDownloader.decodePartMeta(
            SegmentedDownloader.encodePartMeta(meta))
        assertEquals(v, decoded?.validator)
        assertEquals(setOf(0, 2), decoded?.completedSegments)
    }

    // ---- audit2 #24-26 cast pure helpers ----
    @Test fun relayUnknownRange() {
        val r = DlnaRelay.parseRangeUnknown("bytes=100-199")
        assertEquals(100L, r?.start)
        assertEquals(199L, r?.endInclusive)
        assertEquals(
            Long.MAX_VALUE,
            DlnaRelay.parseRangeUnknown("bytes=100-")?.endInclusive)
        assertEquals(null, DlnaRelay.parseRangeUnknown("bytes=-500"))
    }

    @Test fun dlnaSeekToleranceAndCredentials() {
        // 20s off target is no longer "moved".
        assertFalse(Dlna.seekMoved(0L, 600_000L, 620_000L, 3_600_000L))
        assertTrue(Dlna.seekMoved(0L, 600_000L, 603_000L, 3_600_000L))
        assertTrue(Dlna.urlCarriesCredentials(
            "http://h/movie/user/pass/1.mkv"))
        assertTrue(Dlna.urlCarriesCredentials(
            "http://h/x?user=a&pass=b"))
        assertFalse(Dlna.urlCarriesCredentials(
            "http://192.168.1.5:8080/s/token/video.mp4"))
    }

    @Test fun chromecastContentTypeExact() {
        assertEquals("video/mp4",
            CastSupport.contentTypeFor("http://h/s/t/video.mp4", ""))
        assertEquals("video/*",
            CastSupport.contentTypeFor("http://h/watch?f=.mp4", ""))
        assertEquals("application/x-mpegURL",
            CastSupport.contentTypeFor("http://h/x.m3u8?token=1", ""))
    }

    // ---- audit1 #25 / audit2 #32 WT matching + election ----
    @Test fun wtYearMismatchNotUnambiguous() {
        val remake = StreamItem(
            id = "1", name = "Dune", type = ContentType.VOD,
            releaseDate = "2021-10-22")
        val identity = WatchTogether.Identity(
            title = "Dune", canonicalTitle = "Dune",
            type = "VOD", year = 1984)
        assertFalse(WatchTogether.isUnambiguous(
            listOf(WatchTogether.Candidate(remake, 100.0)), identity))
        assertTrue(WatchTogether.isUnambiguous(
            listOf(WatchTogether.Candidate(remake, 100.0)),
            identity.copy(year = 2021)))
    }

    @Test fun successorElectionNotSmallestId() {
        val guard = WatchTogetherRoomGuard(
            selfIsHost = false, selfMemberId = "self",
            roomCode = "ABCD-EFGH-JKLM")
        val winner = guard.electSuccessor(listOf("aaaa", "zzzz"))
        assertTrue(winner == "aaaa" || winner == "zzzz")
        // Deterministic for the same room + candidates.
        assertEquals(winner, guard.electSuccessor(listOf("zzzz", "aaaa")))
    }

    // ---- source guards ----
    @Test fun ciSigningJobIsolated() {
        val yml = src("../.github/workflows/android.yml")
        assertTrue(yml.contains("signing:"))
        assertTrue(yml.contains("needs: build"))
        assertTrue(yml.contains("persist-credentials: false"))
        assertTrue(yml.contains("rm -f \"\$RUNNER_TEMP/streamora.jks\""))
    }

    @Test fun recordingReceiverSplit() {
        val manifest = src("src/main/AndroidManifest.xml")
        assertTrue(manifest.contains("RecordingBootReceiver"))
        assertTrue(manifest.contains("RecordingAlarmReceiver"))
        val svc = src(
            "src/main/java/com/neo/novastream/ui/RecordingService.kt")
        assertTrue(svc.contains("onTimeout"))
        assertTrue(svc.contains("NonCancellable"))
        assertTrue(svc.contains("streamora://recording/"))
    }

    @Test fun updaterSerializedAndOwnerExact() {
        val updater = src(
            "../data/src/main/java/com/neo/novastream/data/Updater.kt")
        assertTrue(updater.contains("downloadMutex"))
        assertTrue(updater.contains("OWNER_PACKAGE_NAME"))
        assertFalse(updater.contains("LIKE %Streamora%"))
    }

    @Test fun stateRaceGuards() {
        val vm = src(
            "src/main/java/com/neo/novastream/ui/AppViewModel.kt")
        assertTrue(vm.contains("catalogPublishSeq"))
        assertTrue(vm.contains("echoAcceptable"))
        val room = src(
            "../data/src/main/java/com/neo/novastream/data/CatalogRoom.kt")
        assertTrue(room.contains("generation"))
        assertTrue(room.contains("fingerprint"))
        assertTrue(room.contains("tombstone"))
    }

    @Test fun syncBatchAndJoinExisting() {
        val store = src(
            "../data/src/main/java/com/neo/novastream/data/Store.kt")
        assertTrue(store.contains("saveBridgeBatch"))
        val bridge = src(
            "../data/src/main/java/com/neo/novastream/data/Bridge.kt")
        assertTrue(bridge.contains("requireExisting"))
        assertTrue(bridge.contains("vault not found"))
        assertTrue(bridge.contains("sameHostOnly = true"))
    }

    @Test fun playerAndDownloadGuards() {
        val player = src(
            "../feature/player/src/main/java/com/neo/novastream/" +
                "player/PlayerScreen.kt")
        assertTrue(player.contains("sessionAudioApplied"))
        assertTrue(player.contains("sessionTextApplied"))
        val dl = src(
            "../data/src/main/java/com/neo/novastream/data/MediaDownload.kt")
        assertTrue(dl.contains(".fb.part"))
        assertTrue(dl.contains("spaceReserveMultiplier"))
        assertTrue(dl.contains("cancelActiveCalls"))
    }

    @Test fun castAndWtGuards() {
        val relay = src(
            "../feature/player/src/main/java/com/neo/novastream/" +
                "player/DlnaRelay.kt")
        assertTrue(relay.contains("probeCall"))
        assertTrue(relay.contains("registerActive"))
        assertTrue(relay.contains("InetAddress.getByName(lanIp)"))
        val cast = src(
            "../feature/player/src/main/java/com/neo/novastream/" +
                "player/CastSupport.kt")
        assertTrue(cast.contains("RemoteMediaClient.Callback"))
        assertTrue(cast.contains("IDLE_REASON_ERROR"))
        val session = src(
            "../data/src/main/java/com/neo/novastream/data/" +
                "WatchTogetherSession.kt")
        assertTrue(session.contains("bufferingSinceByMember"))
        assertTrue(session.contains("lastSeenByMember"))
        assertTrue(session.contains("publishExecutor"))
        val client = src(
            "../data/src/main/java/com/neo/novastream/data/" +
                "WatchTogetherClient.kt")
        assertTrue(client.contains("0x90"))
        assertTrue(client.contains("pendingSubscribeId"))
    }
}

// v1.2.384: reviewed, values unchanged.
