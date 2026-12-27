package com.neo.novastream

import com.neo.novastream.data.InstallStatusPolicy
import com.neo.novastream.data.ReleaseInfo
import com.neo.novastream.data.Updater
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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
}
