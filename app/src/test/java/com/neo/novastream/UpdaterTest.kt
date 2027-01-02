package com.neo.novastream

import com.neo.novastream.data.InstallStatusPolicy
import com.neo.novastream.data.ReleaseInfo
import com.neo.novastream.data.Updater
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Test

class UpdaterTest {

    private fun release(version: String, notes: String = "- fix") =
        ReleaseInfo(
            versionName = version,
            tag = "v$version",
            title = "Streamora v$version",
            notes = notes,
            apkUrl = "https://example.com/Streamora.apk",
            apkSize = 1000,
            apkDigest = "sha256:abc",
            publishedAt = "2026-12-08T00:00:00Z",
        )

    @Test
    fun versionComparison() {
        assertTrue(Updater.compareVersions("1.2.7", "1.2.6") > 0)
        assertTrue(Updater.compareVersions("v1.2.7", "1.2.7") == 0)
        assertTrue(Updater.compareVersions("1.3.0", "1.2.9") > 0)
        assertTrue(Updater.compareVersions("1.2.6", "1.2.7") < 0)
        assertTrue(Updater.compareVersions("2.0", "1.9.9") > 0)
        assertTrue(Updater.compareVersions("1.2.10", "1.2.9") > 0)
        assertTrue(Updater.compareVersions("1.2.7-beta", "1.2.6") > 0)
    }

    @Test
    fun skippedVersionsAllAggregatedNewestFirst() {
        val releases = listOf(
            release("1.2.4"), release("1.2.7"), release("1.2.5"),
            release("1.2.6"), release("1.2.3"),
        )
        val newer = Updater.newerReleases(releases, "1.2.4")
        assertEquals(
            listOf("1.2.7", "1.2.6", "1.2.5"),
            newer.map { it.versionName },
        )
        assertTrue(Updater.newerReleases(releases, "1.2.7").isEmpty())
        assertEquals(
            5, Updater.newerReleases(releases, "1.2.2").size
        )
    }

    @Test
    fun parseReleasesPicksApkAssetAndDigest() {
        val body = """
        [
          {"tag_name":"v1.2.7","name":"Streamora v1.2.7","draft":false,
           "prerelease":false,"published_at":"2026-12-08T00:00:00Z",
           "body":"- Fixed installs\n- New updater",
           "assets":[{"name":"notes.txt","size":10,
                      "browser_download_url":"https://example.com/n.txt"},
                     {"name":"Streamora.apk","size":28658425,
                      "digest":"sha256:bf9b42",
                      "browser_download_url":"https://github.com/Neo3232-Android/streamora-downloads/releases/download/v1.2.7/Streamora.apk"}]},
          {"tag_name":"v1.2.8","name":"draft","draft":true,
           "prerelease":false,"body":"","assets":[
             {"name":"Streamora.apk","size":1,
              "browser_download_url":"https://example.com/d.apk"}]},
          {"tag_name":"v1.2.6","name":"no apk","draft":false,
           "prerelease":false,"body":"","assets":[]}
        ]
        """.trimIndent()
        val parsed = Updater.parseReleases(body)
        assertEquals(1, parsed.size)
        assertEquals("1.2.7", parsed[0].versionName)
        assertEquals(28658425L, parsed[0].apkSize)
        assertEquals("sha256:bf9b42", parsed[0].apkDigest)
        assertTrue(parsed[0].apkUrl.endsWith("Streamora.apk"))
    }

    @Test
    fun cleanNotesFormatsMarkdownGracefully() {
        val raw = """
        ## What's new
        - **Actor photos** fixed
        - See [details](https://example.com) here

        `code` line
        """.trimIndent()
        val lines = Updater.cleanNotes(raw)
        assertEquals("What's new", lines[0])
        assertEquals("• Actor photos fixed", lines[1])
        assertEquals("• See details here", lines[2])
        assertEquals("code line", lines[3])
    }

    @Test
    fun installerCleanupOnlyAfterProvenSuccess() {
        val own = "com.neo.novastream"
        // Success: installed reached target, exact own row.
        assertTrue(
            InstallStatusPolicy.cleanupEligible(
                "1.2.295", "1.2.295",
                "Streamora-1.2.295.apk",
                "Download/Streamora/", own, own,
            ),
        )
        // Cancel/failure: target not reached, keep APK.
        assertFalse(
            InstallStatusPolicy.cleanupEligible(
                "1.2.295", "1.2.294",
                "Streamora-1.2.295.apk",
                "Download/Streamora/", own, own,
            ),
        )
        // Foreign owner / wrong folder / wrong name: keep.
        assertFalse(
            InstallStatusPolicy.cleanupEligible(
                "1.2.295", "1.2.295",
                "Streamora-1.2.295.apk",
                "Download/Streamora/",
                "com.other.app", own,
            ),
        )
        assertFalse(
            InstallStatusPolicy.cleanupEligible(
                "", "1.2.295", "Streamora-1.2.295.apk",
                "Download/", own, own,
            ),
        )
        assertFalse(
            InstallStatusPolicy.cleanupEligible(
                "", "1.2.295", "Other.apk",
                "Download/Streamora/", own, own,
            ),
        )
    }

    @Test
    fun segmentRangesCoverFileExactly() {
        val ranges = Updater.segmentRanges(28_740_841L, 4)
        assertEquals(4, ranges.size)
        assertEquals(0L, ranges.first().first)
        assertEquals(28_740_840L, ranges.last().last)
        assertEquals(
            28_740_841L,
            ranges.sumOf { it.last - it.first + 1 },
        )
        for (i in 1 until ranges.size) {
            assertEquals(ranges[i - 1].last + 1, ranges[i].first)
        }
        assertEquals(1, Updater.segmentRanges(100L, 1).size)
    }

    @Test
    fun manifestParseAndMalformed() {
        val body = """{"releases":[{"version":"1.2.367","tag":"v1.2.367",
          "title":"Streamora v1.2.367","notes":"- fix",
          "apkUrl":"https://github.com/Neo3232-Android/streamora-downloads/releases/download/v1.2.367/Streamora.apk",
          "apkSize":123,"apkDigest":"sha256:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
          "publishedAt":"2026-12-29T00:00:00Z"}]}"""
        val parsed = Updater.parseManifest(body)
        assertEquals(listOf("1.2.367"), parsed.map { it.versionName })
        assertEquals("sha256:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", parsed[0].apkDigest)
        assertTrue(Updater.parseManifest("{nope").isEmpty())
        assertTrue(Updater.parseManifest("{}").isEmpty())
    }

    @Test
    fun secondary403BacksOffAndTransportClassifies() {
        val now = 1_700_000_000_000L
        assertEquals(
            now + 15 * 60_000L,
            Updater.rateLimitedUntilMs(
                403, "59", null, null, now,
                "{\"message\":\"You have exceeded a secondary rate limit\"}",
            ),
        )
        assertEquals(
            Updater.CheckError.DNS,
            Updater.classifyTransport(java.net.UnknownHostException()),
        )
        assertEquals(
            Updater.CheckError.TLS,
            Updater.classifyTransport(javax.net.ssl.SSLException("x")),
        )
        assertEquals(
            Updater.CheckError.TIMEOUT,
            Updater.classifyTransport(java.net.SocketTimeoutException()),
        )
    }

    @Test
    fun manifestPrimaryPastRateResetAndFallbacks() = runBlocking {
        Updater.resetForTest()
        val manifest = """{"releases":[{"version":"9.9.9",
          "apkUrl":"https://github.com/x/Streamora.apk",
          "apkSize":1,"apkDigest":"sha256:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa","notes":"n"}]}"""
        val api = """[{"tag_name":"v9.9.8","name":"S","body":"n",
          "published_at":"2026-01-01T00:00:00Z","assets":[
          {"name":"Streamora.apk","size":1,"digest":"sha256:abc",
           "browser_download_url":"https://github.com/x/Streamora.apk"}]}]"""
        MockWebServer().use { server ->
            server.start()
            val m = server.url("/update.json").toString()
            val a = server.url("/releases").toString()
            // Manifest wins; API never called.
            server.enqueue(MockResponse().setBody(manifest))
            var out = Updater.fetchReleasesOutcome("9.9.0", a, m)
            assertEquals(listOf("9.9.9"), out.releases.map { it.versionName })
            assertEquals(1, server.requestCount)
            // Manifest 500 -> API fallback.
            server.enqueue(MockResponse().setResponseCode(500))
            server.enqueue(MockResponse().setBody(api))
            out = Updater.fetchReleasesOutcome("9.9.0", a, m)
            assertEquals(listOf("9.9.8"), out.releases.map { it.versionName })
            // Malformed manifest + malformed API -> PARSE.
            server.enqueue(MockResponse().setBody("{bad"))
            server.enqueue(MockResponse().setBody("{bad"))
            out = Updater.fetchReleasesOutcome("9.9.0", a, m)
            assertTrue(out.failed)
            assertEquals(Updater.CheckError.PARSE, out.error)
            // Secondary 403 on API -> RATE_LIMITED with horizon.
            server.enqueue(MockResponse().setResponseCode(500))
            server.enqueue(
                MockResponse().setResponseCode(403)
                    .setBody("{\"message\":\"secondary rate limit\"}"),
            )
            out = Updater.fetchReleasesOutcome("9.9.0", a, m)
            assertEquals(Updater.CheckError.RATE_LIMITED, out.error)
            assertTrue(out.rateLimitedUntilMs > System.currentTimeMillis())
            // Past-reset / inside horizon: manifest still served,
            // API skipped entirely.
            val before = server.requestCount
            server.enqueue(MockResponse().setBody(manifest))
            out = Updater.fetchReleasesOutcome("9.9.0", a, m)
            assertEquals(listOf("9.9.9"), out.releases.map { it.versionName })
            assertEquals(before + 1, server.requestCount)
        }
        Updater.resetForTest()
    }

    @Test
    fun manifestCheckRevalidatesPastCdnCache() = runBlocking {
        Updater.resetForTest()
        val manifest = """{"releases":[{"version":"9.9.9",
          "apkUrl":"https://github.com/x/Streamora.apk",
          "apkSize":1,"apkDigest":"sha256:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa","notes":"n"}]}"""
        MockWebServer().use { server ->
            server.start()
            val m = server.url("/update.json").toString()
            val a = server.url("/releases").toString()
            server.enqueue(
                MockResponse().setBody(manifest)
                    .setHeader("ETag", "\"old\""),
            )
            Updater.fetchReleasesOutcome("9.9.0", a, m)
            val auto = server.takeRequest()
            assertEquals("no-cache", auto.getHeader("Cache-Control"))
            // Manual check must not send the stale ETag: a CDN
            // 304 minutes after publish masked v1.2.410.
            server.enqueue(MockResponse().setBody(manifest))
            Updater.fetchReleasesOutcome(
                "9.9.0", a, m, forceRefresh = true,
            )
            val manual = server.takeRequest()
            assertEquals("no-cache", manual.getHeader("Cache-Control"))
            assertEquals(null, manual.getHeader("If-None-Match"))
        }
        Updater.resetForTest()
    }

    @Test
    fun cloudflareMirrorSecondGithubApiLast() = runBlocking {
        Updater.resetForTest()
        val manifest = """{"releases":[{"version":"9.9.9",
          "apkUrl":"https://github.com/x/Streamora.apk",
          "apkSize":1,"apkDigest":"sha256:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa","notes":"n"}]}"""
        MockWebServer().use { server ->
            server.start()
            val m = server.url("/update.json").toString()
            val mirror = server.url("/mirror.json").toString()
            val a = server.url("/releases").toString()
            // GitHub manifest 500 -> Cloudflare mirror wins, API unused.
            server.enqueue(MockResponse().setResponseCode(500))
            server.enqueue(MockResponse().setBody(manifest))
            var out = Updater.fetchReleasesOutcome("9.9.0", a, m, mirror)
            assertEquals(listOf("9.9.9"), out.releases.map { it.versionName })
            assertEquals(2, server.requestCount)
            assertEquals("/mirror.json", server.takeRequest().path?.let {
                server.takeRequest().path
            })
            // Mirror malformed -> GitHub API last.
            server.enqueue(MockResponse().setResponseCode(500))
            server.enqueue(MockResponse().setBody("{bad"))
            server.enqueue(MockResponse().setBody("[]"))
            out = Updater.fetchReleasesOutcome("9.9.0", a, m, mirror)
            assertEquals(emptyList<String>(), out.releases.map { it.versionName })
            assertEquals(5, server.requestCount)
        }
        Updater.resetForTest()
    }
}

class UpdaterProgressTest {
    @org.junit.Test fun progressMonotonicSpeedEta() {
        var now = 0L
        val tracker = Updater.ProgressTracker(1000L) { now }
        assertEquals(0L, tracker.update(0L).bytes)
        now = 1000L
        val half = tracker.update(500L)
        assertEquals(500L, half.speedBytesPerSec)
        assertEquals(1L, half.etaSeconds)
        now = 2000L
        // Regression (segment restart) never moves bar back.
        assertEquals(500L, tracker.update(100L).bytes)
        now = 3000L
        assertEquals(1000L, tracker.update(1000L).bytes)
        assertEquals(0L, tracker.update(1000L).etaSeconds)
    }
}
