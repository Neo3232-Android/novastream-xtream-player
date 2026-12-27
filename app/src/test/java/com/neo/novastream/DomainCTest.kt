package com.neo.novastream

import com.neo.novastream.data.AppSettings
import com.neo.novastream.data.BridgeCrypto
import com.neo.novastream.data.BrowseSnapshotLogic
import com.neo.novastream.data.ComputeOutcome
import com.neo.novastream.data.DataStoreBackup
import com.neo.novastream.data.DebouncedPersist
import com.neo.novastream.data.GateAction
import com.neo.novastream.data.NetSnapshot
import com.neo.novastream.data.NetworkGate
import com.neo.novastream.data.NetworkMonitor
import com.neo.novastream.data.PlaybackMediaCache
import com.neo.novastream.data.RateLimiter
import com.neo.novastream.data.RecordingHeaders
import com.neo.novastream.data.ReleaseInfo
import com.neo.novastream.data.SharedCompute
import com.neo.novastream.data.TrailerSearch
import com.neo.novastream.data.Updater
import com.neo.novastream.data.Visibility
import com.neo.novastream.data.XtreamApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Test
import java.util.TimeZone

/**
 * Domain C audit fixes: updater pagination/resume/416, browse
 * cache fingerprints, SharedCompute pruning, debounced persist
 * generation, rate limiter smoothness, captive portal, backup
 * size guard, EPG naive zone, pairing forward-compat, recording
 * header scoping, session cache caps.
 */
class DomainCTest {

    private fun release(
        digest: String = "sha256:abc",
        size: Long = 1000,
        url: String = "https://github.com/x/Streamora.apk",
    ) = ReleaseInfo(
        versionName = "1.2.307",
        tag = "v1.2.307",
        title = "t",
        notes = "",
        apkUrl = url,
        apkSize = size,
        apkDigest = digest,
        publishedAt = "",
    )

    // ---- Updater (audit2 #43) ----

    @Test
    fun linkHeaderPaginationStaysOnGithubApi() {
        val header = "<https://api.github.com/repos/x/releases?page=2>; " +
            "rel=\"next\", <https://api.github.com/repos/x/releases?page=5>; " +
            "rel=\"last\""
        assertEquals(
            "https://api.github.com/repos/x/releases?page=2",
            Updater.parseLinkNext(header),
        )
        assertNull(Updater.parseLinkNext(null))
        assertNull(Updater.parseLinkNext(""))
        // Cross-host next links are refused.
        assertNull(
            Updater.parseLinkNext(
                "<https://evil.example/page=2>; rel=\"next\"",
            ),
        )
    }

    @Test
    fun resumeBoundToDigestSizeAndUrl() {
        val rel = release()
        val meta = Updater.resumeMeta(rel)
        assertTrue(Updater.resumeMetaMatches(meta, rel))
        assertFalse(
            Updater.resumeMetaMatches(
                meta, release(digest = "sha256:def"),
            ),
        )
        assertFalse(
            Updater.resumeMetaMatches(meta, release(size = 2000)),
        )
        assertFalse(Updater.resumeMetaMatches(null, rel))
        assertFalse(Updater.resumeMetaMatches("", rel))
    }

    @Test
    fun rangeNotSatisfiableOnlyCompleteAtExactSize() {
        assertTrue(Updater.rangeNotSatisfiableComplete(1000, 1000))
        assertFalse(Updater.rangeNotSatisfiableComplete(999, 1000))
        assertFalse(Updater.rangeNotSatisfiableComplete(1001, 1000))
        assertFalse(Updater.rangeNotSatisfiableComplete(1000, 0))
    }

    @Test
    fun contiguousPrefixStopsAtFirstIncompleteSegment() {
        val ranges = Updater.segmentRanges(800, 8)
        assertEquals(
            300L,
            Updater.contiguousPrefixBytes(
                ranges,
                listOf(100, 100, 100, 50, 0, 0, 0, 0),
            ),
        )
        assertEquals(
            0L,
            Updater.contiguousPrefixBytes(
                ranges, listOf(50, 100, 100, 100, 100, 100, 100, 100),
            ),
        )
        assertEquals(
            800L,
            Updater.contiguousPrefixBytes(
                ranges, List(8) { 100L },
            ),
        )
    }

    @Test
    fun fetchPaginatesAndRevalidatesWithEtag() = runBlocking {
        fun page(version: String) = """
            [{"tag_name":"v$version","name":"Streamora $version",
              "body":"notes","published_at":"2026-12-27T00:00:00Z",
              "assets":[{"name":"Streamora.apk","size":1000,
                "digest":"sha256:abc",
                "browser_download_url":
                  "https://github.com/x/Streamora.apk"}]}]
        """.trimIndent()
        MockWebServer().use { server ->
            server.start()
            val base = server.url("/releases").toString()
            val page2 = server.url("/releases?page=2").toString()
            server.enqueue(
                MockResponse().setResponseCode(200)
                    .setHeader("ETag", "\"domain-c-etag\"")
                    .setHeader(
                        "Link", "<$page2>; rel=\"next\"",
                    )
                    .setBody(page("9.9.9")),
            )
            server.enqueue(
                MockResponse().setResponseCode(200)
                    .setBody(page("9.9.8")),
            )
            val first = Updater.fetchReleasesOutcome(
                installedVersion = "9.9.0", baseUrl = base,
            )
            assertEquals(
                listOf("9.9.9", "9.9.8"),
                first.releases.map { it.versionName },
            )
            // Second check revalidates: 304 serves the cache and
            // sends If-None-Match (free against the rate budget).
            server.enqueue(MockResponse().setResponseCode(304))
            val second = Updater.fetchReleasesOutcome(
                installedVersion = "9.9.0", baseUrl = base,
            )
            assertEquals(
                listOf("9.9.9", "9.9.8"),
                second.releases.map { it.versionName },
            )
            server.takeRequest()
            server.takeRequest()
            val revalidate = server.takeRequest()
            assertEquals(
                "\"domain-c-etag\"",
                revalidate.getHeader("If-None-Match"),
            )
        }
    }

    // ---- Browse cache keys (audit2 #39) ----

    @Test
    fun setFingerprintDistinguishesCollidingHashSets() {
        // "Aa" and "BB" share a Java hashCode; sets built from
        // them collide under Set.hashCode() but must not here.
        assertEquals("Aa".hashCode(), "BB".hashCode())
        assertNotEquals(
            BrowseSnapshotLogic.setFingerprint(setOf("Aa")),
            BrowseSnapshotLogic.setFingerprint(setOf("BB")),
        )
        assertEquals(
            BrowseSnapshotLogic.setFingerprint(setOf("a", "b")),
            BrowseSnapshotLogic.setFingerprint(setOf("b", "a")),
        )
        assertNotEquals(
            Visibility.hiddenKey(setOf("Aa")),
            Visibility.hiddenKey(setOf("BB")),
        )
    }

    @Test
    fun encodeKeyPartsCannotAliasFieldSplits() {
        assertNotEquals(
            BrowseSnapshotLogic.encodeKeyParts(listOf("a|b", "c")),
            BrowseSnapshotLogic.encodeKeyParts(listOf("a", "b|c")),
        )
    }

    @Test
    fun sharedComputePrunesObsoleteQueuedWork() = runBlocking {
        val shared = SharedCompute<String, Int>()
        // Occupy the single slot.
        val slow = async {
            shared.computeOnce("slow", 10) { _, _ ->
                delay(300)
                ComputeOutcome.Completed(1)
            }
        }
        delay(50)
        // Queue low-priority work, then abandon it.
        val abandoned = async {
            runCatching {
                shared.computeOnce("stale", 0) { _, _ ->
                    ComputeOutcome.Completed(2)
                }
            }
        }
        delay(50)
        abandoned.cancel()
        runCatching { abandoned.await() }
        delay(50)
        // Only the running task remains; stale was pruned.
        assertEquals(1, shared.inFlightCount)
        assertEquals(1, slow.await())
        assertEquals(0, shared.inFlightCount)
    }

    // ---- Debounced persist (audit2 #36) ----

    @Test
    fun debouncedPersistWritesOnlyLatest() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val writes = mutableListOf<String>()
        val persist = DebouncedPersist<String>(
            scope, debounceMs = 50,
        ) { synchronized(writes) { writes += it } }
        persist("old")
        persist("newer")
        persist("latest")
        delay(400)
        assertEquals(listOf("latest"), synchronized(writes) {
            writes.toList()
        })
    }

    // ---- Rate limiter + captive (P3) ----

    @Test
    fun rateLimiterIsSmoothNotWindowBurst() = runBlocking {
        var now = 0L
        val sleeps = mutableListOf<Long>()
        val limiter = RateLimiter(
            limitBytesPerSec = { 1000L },
            nowMs = { now },
            sleep = { sleeps += it; now += it },
        )
        // 4 chunks of 250 bytes at 1000 B/s: first immediate,
        // then 250ms slots — no 2x window-boundary burst.
        repeat(4) { limiter.throttle(250) }
        assertEquals(listOf(250L, 250L, 250L), sleeps)
        // Idle time banks no burst credit.
        now += 60_000
        limiter.throttle(250)
        assertEquals(3, sleeps.size)
    }

    @Test
    fun captivePortalBlocksBackgroundWork() {
        val settings = AppSettings()
        val captive = NetSnapshot(
            connected = true, wifi = true, captivePortal = true,
        )
        assertTrue(
            NetworkGate.blockReason(
                GateAction.DOWNLOAD, settings, captive,
            )!!.contains("captive portal"),
        )
        assertNull(
            NetworkGate.blockReason(
                GateAction.DOWNLOAD, settings,
                NetSnapshot(connected = true, wifi = true),
            ),
        )
        val snapshot = NetworkMonitor.snapshotOf(
            hasInternet = true, wifi = true, vpn = false,
            notMetered = true, captivePortal = true,
        )
        assertTrue(snapshot.captivePortal)
    }

    // ---- Backup guard (audit2 #42) ----

    @Test
    fun backupRefusesEmptiedListsSameKeyCount() {
        val previous = "x".repeat(8000)
        assertFalse(
            DataStoreBackup.shouldWriteBackup(
                10, 10, previous, "y".repeat(100),
            ),
        )
        assertTrue(
            DataStoreBackup.shouldWriteBackup(
                10, 10, previous, "y".repeat(7000),
            ),
        )
    }

    // ---- EPG naive zone (deferred) ----

    @Test
    fun epgNaiveTimeUsesGivenZoneExplicitOffsetWins() {
        val cairo = TimeZone.getTimeZone("Africa/Cairo")
        val utc = TimeZone.getTimeZone("UTC")
        val naiveCairo = XtreamApi("TestUA").parseEpgDate(
            "2026-12-27 20:00:00", cairo,
        )
        val naiveUtc = XtreamApi("TestUA").parseEpgDate(
            "2026-12-27 20:00:00", utc,
        )
        assertNotEquals(naiveCairo, naiveUtc)
        // Explicit Z is honored regardless of naive zone.
        assertEquals(
            XtreamApi("TestUA").parseEpgDate("2026-12-27T20:00:00Z", cairo),
            XtreamApi("TestUA").parseEpgDate("2026-12-27T20:00:00Z", utc),
        )
        assertEquals(
            naiveUtc,
            XtreamApi("TestUA").parseEpgDate("2026-12-27T20:00:00Z", cairo),
        )
    }

    // ---- Pairing forward-compat (deferred) ----

    @Test
    fun pairingAccepts16CharFutureCodes() {
        assertTrue(BridgeCrypto.isValidPairingCode("ABCD-EFGH-JKMN"))
        assertTrue(
            BridgeCrypto.isValidPairingCode("ABCD-EFGH-JKMN-PQRS"),
        )
        assertEquals(
            "ABCD-EFGH-JKMN-PQRS",
            BridgeCrypto.formatPairingCode("abcdefghjkmnpqrs"),
        )
        assertFalse(BridgeCrypto.isValidPairingCode("ABCD-EFGH"))
    }

    // ---- Recording headers (P3) ----

    @Test
    fun recordingHeadersStripSensitiveCrossHost() {
        val headers = mapOf(
            "User-Agent" to "ua",
            "Cookie" to "secret",
            "Authorization" to "Bearer x",
            "Referer" to "https://provider.example/",
        )
        val same = RecordingHeaders.forRequest(
            "https://provider.example/seg1.ts",
            "https://provider.example/live.m3u8",
            headers,
        )
        assertEquals(headers, same)
        val cross = RecordingHeaders.forRequest(
            "https://cdn.example/seg1.ts",
            "https://provider.example/live.m3u8",
            headers,
        )
        assertEquals(mapOf("User-Agent" to "ua"), cross)
    }

    // ---- Session caps + playback cache (audit2 #42/deferred) ----

    @Test
    fun trailerCacheTrimSweepsExpiredThenOldest() {
        val now = 10_000_000L
        val cache = mutableMapOf(
            "expired" to (now - 31 * 60_000L to listOf("a")),
            "old" to (now - 20 * 60_000L to listOf("b")),
            "new" to (now - 1_000L to listOf("c")),
        )
        TrailerSearch.trimTimedCache(cache, max = 2, nowMs = now)
        assertEquals(setOf("new"), cache.keys)
    }

    @Test
    fun playbackCacheKeyBindsValidator() {
        val url = "https://provider.example/movie/user/pass/1.mp4"
        assertEquals(
            PlaybackMediaCache.keyFor(url),
            PlaybackMediaCache.keyFor(url),
        )
        assertNotEquals(
            PlaybackMediaCache.keyFor(url, "etag-a"),
            PlaybackMediaCache.keyFor(url, "etag-b"),
        )
        assertTrue(
            PlaybackMediaCache.keyFor(url).startsWith("vod2-"),
        )
        assertFalse(PlaybackMediaCache.keyFor(url).contains("pass"))
    }
}
