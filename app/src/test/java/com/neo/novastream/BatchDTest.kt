package com.neo.novastream

import com.neo.novastream.data.AppSettings
import com.neo.novastream.data.BackupCrypto
import com.neo.novastream.data.BackupData
import com.neo.novastream.data.BackupMerge
import com.neo.novastream.data.BackupPreview
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.ContinueItem
import com.neo.novastream.data.DeepLink
import com.neo.novastream.data.DownloadEntry
import com.neo.novastream.data.DownloadStorage
import com.neo.novastream.data.EpgReminder
import com.neo.novastream.data.FavGroup
import com.neo.novastream.data.FavItem
import com.neo.novastream.data.GateAction
import com.neo.novastream.data.HiddenCategory
import com.neo.novastream.data.MediaDownloads
import com.neo.novastream.data.NetSnapshot
import com.neo.novastream.data.NetworkGate
import com.neo.novastream.data.NetworkMonitor
import com.neo.novastream.data.Profile
import com.neo.novastream.data.RateLimiter
import com.neo.novastream.data.ReminderReceiver
import com.neo.novastream.data.ReminderScheduler
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch D: download storage/SAF totals/orphans, Wi-Fi-only +
 * schedule + speed limit + pause, metered Data-saver gating,
 * complete encrypted backup + preview, notification/boot/
 * shortcut helpers. Pure logic only — no device, no network.
 */
class BatchDTest {

    private val metered = NetSnapshot(
        connected = true, wifi = false, metered = true,
    )
    private val wifi = NetSnapshot(
        connected = true, wifi = true, metered = false,
    )
    private val mobileUnmetered = NetSnapshot(
        connected = true, wifi = false, metered = false,
    )

    // ---- Metered Data saver gating ----

    @Test
    fun `data saver blocks background work only on metered`() {
        val saver = AppSettings(dataSaver = true)
        for (action in GateAction.entries) {
            assertNotNull(
                "$action must wait on metered + data saver",
                NetworkGate.blockReason(action, saver, metered),
            )
            assertNull(
                "$action runs on wifi",
                NetworkGate.blockReason(action, saver, wifi),
            )
            assertNull(
                "$action runs on unmetered mobile",
                NetworkGate.blockReason(action, saver, mobileUnmetered),
            )
            assertNull(
                "$action runs when data saver is off",
                NetworkGate.blockReason(
                    action, AppSettings(dataSaver = false), metered,
                ),
            )
            assertNull(
                "$action is not blocked by unknown network",
                NetworkGate.blockReason(
                    action, saver, NetSnapshot.UNKNOWN,
                ),
            )
        }
    }

    @Test
    fun `wifi only downloads require wifi transport`() {
        val settings = AppSettings(downloadWifiOnly = true)
        assertNotNull(
            NetworkGate.blockReason(
                GateAction.DOWNLOAD, settings, mobileUnmetered,
            ),
        )
        assertNull(
            NetworkGate.blockReason(
                GateAction.DOWNLOAD, settings, wifi,
            ),
        )
        // VPN over unmetered counts as wifi; over metered does not.
        assertNull(
            NetworkGate.blockReason(
                GateAction.DOWNLOAD, settings,
                NetSnapshot(connected = true, vpn = true, metered = false),
            ),
        )
        assertNotNull(
            NetworkGate.blockReason(
                GateAction.DOWNLOAD, settings,
                NetSnapshot(connected = true, vpn = true, metered = true),
            ),
        )
        // Wi-Fi-only never gates refresh/prefetch/update.
        assertNull(
            NetworkGate.blockReason(
                GateAction.AUTO_REFRESH, settings, metered,
            ),
        )
    }

    @Test
    fun `paused download reports paused before other gates`() {
        val reason = NetworkGate.blockReason(
            GateAction.DOWNLOAD,
            AppSettings(dataSaver = true, downloadWifiOnly = true),
            metered,
            pausedByUser = true,
        )
        assertTrue(reason!!.startsWith("Paused"))
    }

    @Test
    fun `schedule window wraps midnight and equal hours mean all day`() {
        // 22:00-06:00 overnight window.
        assertTrue(NetworkGate.isWithinSchedule(23 * 60, 22, 6))
        assertTrue(NetworkGate.isWithinSchedule(5 * 60 + 59, 22, 6))
        assertFalse(NetworkGate.isWithinSchedule(6 * 60, 22, 6))
        assertFalse(NetworkGate.isWithinSchedule(12 * 60, 22, 6))
        // 00:00-07:00 default window.
        assertTrue(NetworkGate.isWithinSchedule(0, 0, 7))
        assertFalse(NetworkGate.isWithinSchedule(7 * 60, 0, 7))
        // Equal start/end can never wedge downloads.
        assertTrue(NetworkGate.isWithinSchedule(12 * 60, 3, 3))
        val settings = AppSettings(
            downloadScheduleEnabled = true,
            downloadScheduleStartHour = 0,
            downloadScheduleEndHour = 7,
        )
        assertNotNull(
            NetworkGate.blockReason(
                GateAction.DOWNLOAD, settings, wifi,
                minutesOfDay = 12 * 60,
            ),
        )
        assertNull(
            NetworkGate.blockReason(
                GateAction.DOWNLOAD, settings, wifi,
                minutesOfDay = 2 * 60,
            ),
        )
    }

    @Test
    fun `network snapshot mapping`() {
        assertEquals(
            NetSnapshot(connected = true, wifi = true, metered = false),
            NetworkMonitor.snapshotOf(
                hasInternet = true, wifi = true,
                vpn = false, notMetered = true,
            ),
        )
        assertTrue(
            NetworkMonitor.snapshotOf(
                hasInternet = true, wifi = false,
                vpn = false, notMetered = false,
            ).metered,
        )
        assertFalse(
            NetworkMonitor.snapshotOf(
                hasInternet = false, wifi = false,
                vpn = false, notMetered = false,
            ).metered,
        )
    }

    // ---- Speed limit ----

    @Test
    fun `rate limiter sleeps only over budget`() = runBlocking {
        // Smooth token bucket (P3): each chunk reserves its exact
        // transmission time; no fixed-window 2x boundary burst.
        var now = 1_000L
        val sleeps = mutableListOf<Long>()
        val limiter = RateLimiter(
            limitBytesPerSec = { 1_000L },
            nowMs = { now },
            sleep = { ms -> sleeps += ms; now += ms },
        )
        limiter.throttle(600)
        assertTrue("first chunk immediate", sleeps.isEmpty())
        limiter.throttle(400)
        assertEquals(listOf(600L), sleeps)
        limiter.throttle(1)
        assertEquals(listOf(600L, 400L), sleeps)
        // Idle time banks no burst credit beyond one chunk.
        now += 60_000L
        limiter.throttle(1_000)
        assertEquals(2, sleeps.size)
    }

    @Test
    fun `rate limiter disabled at zero`() = runBlocking {
        val limiter = RateLimiter(
            limitBytesPerSec = { 0L },
            nowMs = { 0L },
            sleep = { error("must not sleep") },
        )
        limiter.throttle(10_000_000)
        assertEquals(0L, limiter.currentLimit())
    }

    // ---- Pause registry ----

    @Test
    fun `pause and resume registry`() {
        val id = -424242L
        assertFalse(MediaDownloads.isPaused(id))
        MediaDownloads.pause(id)
        assertTrue(MediaDownloads.isPaused(id))
        MediaDownloads.resume(id)
        assertFalse(MediaDownloads.isPaused(id))
        MediaDownloads.pause(id)
        MediaDownloads.cancel(id)
        assertFalse(MediaDownloads.isPaused(id))
    }

    // ---- Storage: free space, format, orphans ----

    @Test
    fun `free space check with margin and unknowns`() {
        val mb = 1024L * 1024
        assertTrue(DownloadStorage.hasEnoughSpace(500 * mb, 100 * mb))
        assertFalse(DownloadStorage.hasEnoughSpace(110 * mb, 100 * mb))
        assertTrue(DownloadStorage.hasEnoughSpace(-1, 100 * mb))
        assertTrue(DownloadStorage.hasEnoughSpace(0, 0))
        assertTrue(DownloadStorage.hasEnoughSpace(500 * mb, -1))
    }

    @Test
    fun `format bytes`() {
        assertEquals("0 B", DownloadStorage.formatBytes(0))
        assertEquals("512 B", DownloadStorage.formatBytes(512))
        assertEquals("1.0 KB", DownloadStorage.formatBytes(1024))
        assertEquals(
            "1.5 MB",
            DownloadStorage.formatBytes(1536L * 1024),
        )
        assertEquals(
            "2.0 GB",
            DownloadStorage.formatBytes(2L * 1024 * 1024 * 1024),
        )
        assertEquals("Unknown", DownloadStorage.formatBytes(-1))
    }

    @Test
    fun `orphan planner keeps owned young and active files`() {
        val now = 10L * 24 * 60 * 60 * 1000
        val old = now - DownloadStorage.ORPHAN_GRACE_MS - 1
        val entry = DownloadEntry(
            downloadId = -1, title = "Movie", fileName = "Movie.mkv",
        )
        val files = listOf(
            DownloadStorage.FolderFile("Movie.mkv", 100, old),
            DownloadStorage.FolderFile("Movie.mkv.part", 50, old),
            DownloadStorage.FolderFile("Movie.mkv.part.meta", 1, old),
            DownloadStorage.FolderFile("Orphan.mkv", 200, old),
            DownloadStorage.FolderFile("Orphan.mkv.part", 20, old),
            DownloadStorage.FolderFile("Young.mkv", 300, now - 1000),
            DownloadStorage.FolderFile("Active.mkv.part", 40, old),
        )
        val orphans = DownloadStorage.planOrphans(
            files = files,
            entries = listOf(entry),
            activeFileNames = setOf("Active.mkv.part"),
            nowMs = now,
        )
        assertEquals(
            listOf("Orphan.mkv", "Orphan.mkv.part"),
            orphans.map { it.name },
        )
        assertEquals(220L, orphans.sumOf { it.sizeBytes })
    }

    @Test
    fun `mime types for share and export`() {
        assertEquals("video/mp4", DownloadStorage.mimeFor("a.mp4"))
        assertEquals("video/x-matroska", DownloadStorage.mimeFor("a.MKV"))
        assertEquals("video/*", DownloadStorage.mimeFor("a.xyz"))
    }

    // ---- Encrypted backup ----

    @Test
    fun `encrypted backup roundtrip and wrong passphrase`() {
        val plain = """{"profiles":[],"settings":{}}"""
        val envelope = BackupCrypto.encrypt(
            plain, "correct horse battery",
            salt = ByteArray(16) { it.toByte() },
            iv = ByteArray(12) { (it + 1).toByte() },
            iterations = 10_000,
        )
        assertEquals(BackupCrypto.FORMAT, envelope.format)
        assertFalse(envelope.ciphertext.contains("profiles"))
        assertEquals(
            plain,
            BackupCrypto.decrypt(envelope, "correct horse battery"),
        )
        assertNull(BackupCrypto.decrypt(envelope, "wrong passphrase"))
        assertNull(BackupCrypto.decrypt(envelope, ""))
        assertTrue(
            BackupCrypto.isEncrypted(
                """{"format":"${BackupCrypto.FORMAT}"}""",
            ),
        )
        assertFalse(BackupCrypto.isEncrypted(plain))
    }

    @Test
    fun `backup preview counts and warnings`() {
        val backup = BackupData(
            includesPasswords = true,
            profiles = listOf(
                Profile(id = "p1", name = "Home"),
                Profile(id = "p2", name = ""),
            ),
            favorites = listOf(
                FavItem("p1", ContentType.VOD, "1", "Film"),
            ),
            continueWatching = listOf(
                ContinueItem("p1", "k", "Film"),
            ),
            downloads = listOf(
                DownloadEntry(-1, "Film", "Film.mkv"),
            ),
        )
        val preview = BackupPreview.of(backup, encrypted = true)
        assertEquals(listOf("Home", "Unnamed profile"), preview.profileNames)
        assertTrue(preview.counts.contains("Profiles" to 2))
        assertTrue(preview.counts.contains("Downloads (metadata)" to 1))
        assertTrue(
            preview.warnings.any { "passwords are included" in it },
        )
        val plainPreview = BackupPreview.of(
            backup.copy(includesPasswords = false), encrypted = false,
        )
        assertTrue(
            plainPreview.warnings.any { "No passwords" in it },
        )
    }

    @Test
    fun `complete backup merge remaps every row and drops orphans`() {
        val existing = listOf(Profile(id = "existing", name = "Old"))
        val imported = listOf(
            Profile(id = "not-a-uuid", name = "New", passwordEnc = "enc"),
        )
        var counter = 0
        val merge = BackupMerge.mergeProfiles(
            existing, imported,
            newId = { "fresh-${counter++}" },
            keepPasswords = true,
        )
        assertEquals(1, merge.added)
        assertEquals("fresh-0", merge.idMap["not-a-uuid"])
        assertEquals(
            "enc",
            merge.profiles.first { it.id == "fresh-0" }.passwordEnc,
        )
        // Plain merge strips passwords.
        val plainMerge = BackupMerge.mergeProfiles(
            existing, imported, newId = { "fresh-x" },
        )
        assertEquals(
            "",
            plainMerge.profiles.first { it.id == "fresh-x" }.passwordEnc,
        )

        val existingIds = setOf("existing")
        val continueRows = BackupMerge.remapContinue(
            listOf(
                ContinueItem("not-a-uuid", "k1", "A"),
                ContinueItem("ghost", "k2", "B"),
                ContinueItem("existing", "k3", "C"),
            ),
            merge.idMap, existingIds,
        )
        assertEquals(
            listOf("fresh-0", "existing"),
            continueRows.map { it.profileId },
        )
        val groups = BackupMerge.remapGroups(
            listOf(FavGroup("g1", "not-a-uuid", "Group")),
            merge.idMap, existingIds,
        )
        assertEquals("fresh-0", groups.single().profileId)
        val hidden = BackupMerge.remapHidden(
            listOf(HiddenCategory("ghost", ContentType.VOD, "9")),
            merge.idMap, existingIds,
        )
        assertTrue(hidden.isEmpty())
        val reminders = BackupMerge.remapReminders(
            listOf(EpgReminder("r1", "not-a-uuid", "c1", "Ch", "Show", 1)),
            merge.idMap, existingIds,
        )
        assertEquals("fresh-0", reminders.single().profileId)

        var nextDownloadId = -100L
        val downloads = BackupMerge.remapDownloads(
            listOf(
                DownloadEntry(
                    downloadId = -5, title = "Film",
                    fileName = "Film.mkv", profileId = "not-a-uuid",
                    storageUri = "content://old/device",
                ),
                DownloadEntry(
                    downloadId = -6, title = "Ghost",
                    fileName = "Ghost.mkv", profileId = "ghost",
                ),
                DownloadEntry(
                    downloadId = -7, title = "Legacy",
                    fileName = "Legacy.mkv", profileId = "",
                ),
            ),
            merge.idMap, existingIds,
        ) { nextDownloadId-- }
        assertEquals(2, downloads.size)
        assertEquals("fresh-0", downloads[0].profileId)
        assertEquals("", downloads[0].storageUri)
        assertTrue(downloads.all { it.downloadId <= -100L })
        assertEquals("", downloads[1].profileId)
    }

    // ---- Notifications / boot / shortcuts ----

    @Test
    fun `reminder rearm keeps only future reminders`() {
        val nowMs = 1_000_000_000L
        val future = EpgReminder(
            "a", "p", "c", "Channel", "Show",
            startEpochSec = (nowMs / 1000) + 3600,
        )
        val tooSoon = future.copy(
            id = "b", startEpochSec = (nowMs / 1000) + 60,
        )
        val past = future.copy(
            id = "c", startEpochSec = (nowMs / 1000) - 3600,
        )
        assertEquals(
            listOf(future),
            ReminderScheduler.futureReminders(
                listOf(future, tooSoon, past), nowMs,
            ),
        )
        assertEquals(
            future.startEpochSec * 1000 - ReminderScheduler.LEAD_MS,
            ReminderScheduler.triggerMs(future.startEpochSec, nowMs),
        )
        assertNull(ReminderScheduler.triggerMs(past.startEpochSec, nowMs))
    }

    @Test
    fun `reminder notification id is stable per reminder`() {
        assertEquals(
            ReminderReceiver.notificationId("abc", "Ch", "Show"),
            ReminderReceiver.notificationId("abc", "Other", "Else"),
        )
        assertTrue(
            ReminderReceiver.notificationId("abc", "Ch", "Show") !=
                ReminderReceiver.notificationId("xyz", "Ch", "Show"),
        )
    }

    @Test
    fun `deep link parsing for shortcuts and notifications`() {
        assertEquals(
            DeepLink(section = "DOWNLOADS"),
            DeepLink.parse("DOWNLOADS", null),
        )
        assertEquals(
            DeepLink(section = "LIVE", channelId = "42"),
            DeepLink.parse(null, "42"),
        )
        assertEquals(
            DeepLink(section = "VOD"),
            DeepLink.parse("vod", ""),
        )
        assertNull(DeepLink.parse("NOPE", null))
        assertNull(DeepLink.parse(null, null))
        assertNull(DeepLink.parse("", "  "))
    }
}
