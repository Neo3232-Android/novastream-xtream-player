package com.neo.novastream

import com.neo.novastream.data.ContentType
import com.neo.novastream.data.DownloadEntry
import com.neo.novastream.data.FavItem
import com.neo.novastream.data.HistoryItem
import com.neo.novastream.data.SegmentedDownloader
import com.neo.novastream.data.ProfileCleanup
import com.neo.novastream.data.WatchTogether
import com.neo.novastream.player.CastCredentialGuard
import com.neo.novastream.player.CastGate
import com.neo.novastream.player.CastOwnership
import com.neo.novastream.ui.L10n
import com.neo.novastream.ui.UpdaterFlow
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * v229 slices 8+9: Arabic leak guard widened to dialogs /
 * empty / snackbar / notifications / TalkBack labels across
 * every module (not just Settings), plus real behavioral
 * scenarios for the P0 paths (profile-delete downloads,
 * cast gate + credential consent, Watch Together clock /
 * resume, download connection budget) and the first
 * AppViewModel god-file split (UpdaterFlow pure helpers).
 * Device/TalkBack/D-pad verdicts remain Mohammed's.
 */
class V229Slice89Test {

    private var wasArabic = false

    @Before fun setUp() {
        wasArabic = L10n.arabic
        L10n.arabic = true
        CastGate.resetForTest()
    }

    @After fun tearDown() {
        L10n.arabic = wasArabic
        CastGate.resetForTest()
    }

    // ---- slice 8: leak phrases translate ----

    @Test fun dialogEmptySnackbarPhrasesTranslate() {
        val phrases = listOf(
            "Delete all downloads?", "Delete profile?",
            "Stop all downloads?", "Enter app PIN",
            "No downloads yet. Use the download button on a " +
                "movie or episode.",
            "No favorites yet. A grown-up can add favorites, " +
                "then they will show here.",
            "Nothing loaded yet. Tap refresh.",
            "No items match.",
            "Removed from Continue Watching",
            "Continue Watching cleared",
            "This removes the whole row. You can undo right after.",
            "Clear History?", "Delete Kid?",
            "No programmes match \"News\" in the loaded guide.",
            "Nothing in \"Kids\" yet.",
            "\"Dune\" will be deleted from this device and its " +
                "space freed.",
            "This stops 3 downloads, including episodes still " +
                "waiting in the queue. Completed downloads stay, " +
                "and stopped ones keep their progress — tap " +
                "Retry to resume.",
        )
        for (phrase in phrases) {
            assertTrue(phrase, L10n.t(phrase) != phrase)
        }
        // User content survives inside the Arabic frame.
        assertTrue(L10n.t("Delete Kid?").contains("Kid"))
    }

    @Test fun notificationAndTalkBackPhrasesTranslate() {
        val phrases = listOf(
            "Recording ready to start",
            "Open Streamora to start the scheduled recording.",
            "Recording News", "12 MB recorded", "Stop",
            "Streamora download", "Download complete",
            "Download failed", "Downloading… 42%",
            "Casting to TV",
            "Casting to Living Room",
            "Streamora is relaying to your TV", "Stop casting",
            "Background audio", "Send anyway",
            CastCredentialGuard.DIRECT_WARNING,
            CastCredentialGuard.RELAY_NOTE,
            "Collapse seasons", "Expand seasons",
            "Hide password", "Show password", "Hidden", "Shown",
            "Close categories", "Open categories",
            "Add to My List", "Remove from My List",
            "Pause on TV", "Play on TV", "Room options",
            "Live channel", "Movie",
            "Remove News from favorites",
            "Paused — tap Resume to continue.",
            "Waiting for Wi-Fi (Wi-Fi-only downloads).",
            "Couldn't check for updates (offline?)",
            "You're on the latest version", "Installer opened",
            "GitHub rate limit — try again in ~5 min",
        )
        for (phrase in phrases) {
            assertTrue(phrase, L10n.t(phrase) != phrase)
        }
    }

    // ---- slice 8: widened source guard ----

    private fun repoRoot(): File {
        val marker = "ui/src/main/java/com/neo/novastream/ui/L10n.kt"
        return listOf(File("."), File(".."), File("../.."))
            .firstOrNull { File(it, marker).exists() }
            ?: error("repo root not found")
    }

    private fun mainFiles(root: File, vararg modules: String) =
        modules.map { File(root, it) }.filter { it.exists() }
            .flatMap { dir ->
                dir.walkTopDown().filter {
                    it.isFile && it.extension == "kt" &&
                        it.path.contains("src/main")
                }.toList()
            }

    private fun stripComments(source: String): String = source
        .replace(Regex("""\"\"\"[\s\S]*?\"\"\""""), "\"\"")
        .replace(Regex("""//[^\n]*"""), "")
        .replace(Regex("""/\*[\s\S]*?\*/"""), "")

    private fun unescape(literal: String): String =
        literal.replace("\\\"", "\"").replace("\\\\", "\\")

    private fun translates(literal: String): Boolean {
        val sampled = literal.replace(
            Regex("""\$\{[^}]*\}|\$\w+"""), "3",
        )
        return sampled in L10n.keys || L10n.hasTranslation(sampled)
    }

    @Test fun noRawTalkBackOrNotificationLabels() {
        val root = repoRoot()
        val offenders = mutableListOf<String>()
        // TalkBack: every contentDescription literal must go
        // through L10n.t (brand-only "Streamora" included: it
        // passes through unchanged, keeping one rule).
        for (file in mainFiles(root, "app", "ui", "feature")) {
            val source = stripComments(file.readText())
            for (match in Regex(
                """contentDescription\s*=\s*(?:if\s*\([^)]*\)\s*)?""" +
                    """"((?:[^"\\\n]|\\.)*)"""",
            ).findAll(source)) {
                offenders += "${file.name}: ${match.groupValues[1]}"
            }
            for (match in Regex(
                """contentDescription\s*=\s*if\s*\([^)]*\)\s*\{\s*""" +
                    """"((?:[^"\\\n]|\\.)*)"""",
            ).findAll(source)) {
                offenders += "${file.name}: ${match.groupValues[1]}"
            }
        }
        // Notifications in app/feature localize via L10n;
        // :data uses locale-overridden string resources.
        for (file in mainFiles(root, "app", "feature")) {
            val source = stripComments(file.readText())
            for (match in Regex(
                """setContent(?:Title|Text)\(\s*""" +
                    """"((?:[^"\\\n]|\\.)*)"""",
            ).findAll(source)) {
                if (match.groupValues[1] != "Streamora") {
                    offenders +=
                        "${file.name}: ${match.groupValues[1]}"
                }
            }
        }
        assertTrue("raw labels: $offenders", offenders.isEmpty())
    }

    @Test fun dialogAndEmptyLiteralsTranslate() {
        val root = repoRoot()
        val missing = mutableListOf<String>()
        // Brand / code / fragment literals, not phrases.
        val allowlist = setOf(
            "Streamora", "XXXX-XXXX-XXXX", "Exported ",
            "Profiles: ", "• \$warning",
            // Fragments joined with user content at runtime;
            // the joined string localizes by template.
            "Who's watching? • ", "\${channel.name} · ",
        )
        for (file in mainFiles(root, "app", "ui", "feature")) {
            if (file.name == "L10n.kt") continue
            val source = stripComments(file.readText())
            // NovaDialog title/subtitle within the call head.
            for (call in Regex("""NovaDialog\(""").findAll(source)) {
                val head = source.substring(
                    call.range.first,
                    minOf(source.length, call.range.first + 500),
                )
                for (match in Regex(
                    """(?:title|subtitle)\s*=\s*""" +
                        """"((?:[^"\\\n]|\\.)*)"""",
                ).findAll(head)) {
                    val literal = unescape(match.groupValues[1])
                    if (literal in allowlist) continue
                    if (!literal.contains(Regex("[A-Za-z]{3,}"))) {
                        continue
                    }
                    if (!translates(literal)) {
                        missing += "${file.name}: $literal"
                    }
                }
            }
            // Empty/error/dialog-body literals (incl. the
            // concatenated form, joined before checking).
            for (match in Regex(
                """(?:EmptyState|ErrorState|NovaDialogText)\(\s*""" +
                    """(?:L10n\.t\(\s*)?"((?:[^"\\\n]|\\.)*)""" +
                    "\"" +
                    """((?:\s*\+\s*"(?:[^"\\\n]|\\.)*")*)""",
            ).findAll(source)) {
                var literal = unescape(match.groupValues[1])
                for (part in Regex(
                    """"((?:[^"\\\n]|\\.)*)"""",
                ).findAll(match.groupValues[2])) {
                    literal += unescape(part.groupValues[1])
                }
                if (literal in allowlist) continue
                if (!literal.contains(Regex("[A-Za-z]{3,}"))) continue
                if (!translates(literal)) {
                    missing += "${file.name}: $literal"
                }
            }
        }
        assertTrue("untranslated: $missing", missing.isEmpty())
    }

    @Test fun centralLocalizationAndFocusWiring() {
        val root = repoRoot()
        val surfaces = File(
            root,
            "ui/src/main/java/com/neo/novastream/ui/" +
                "ComponentsSurfaces.kt",
        ).readText()
        // Dialogs localize centrally; GlassCard is a D-pad
        // focusable Button-role surface.
        assertTrue(surfaces.contains("L10n.t(title)"))
        assertTrue(surfaces.contains("L10n.t(subtitle)"))
        assertTrue(surfaces.contains("L10n.t(text)"))
        assertTrue(surfaces.contains(".novaFocusRing(shape)"))
        val cards = File(
            root,
            "ui/src/main/java/com/neo/novastream/ui/" +
                "ComponentsCards.kt",
        ).readText()
        assertTrue(cards.contains("L10n.t(message)"))
        // Poster card + favorite + versions + dismiss rings.
        assertTrue(
            cards.split("novaFocusRing").size - 1 >= 6,
        )
        val home = File(
            root,
            "app/src/main/java/com/neo/novastream/ui/HomeScreen.kt",
        ).readText()
        assertTrue(home.contains("message = L10n.t(message)"))
        assertTrue(home.contains("actionLabel = L10n.t(\"Undo\")"))
        // Download notifications resolve via data resources.
        val download = File(
            root,
            "data/src/main/java/com/neo/novastream/data/" +
                "MediaDownload.kt",
        ).readText()
        assertTrue(download.contains("R.string.download_complete"))
        assertTrue(download.contains("localizedContext()"))
    }

    // ---- slice 9: behavioral P0 scenarios ----

    @Test fun profileDeleteKeepsOtherViewersAndDownloads() {
        fun download(id: Long, profileId: String) = DownloadEntry(
            downloadId = id, title = "Title $id",
            fileName = "title$id.mkv", profileId = profileId,
            itemId = "$id", type = ContentType.VOD,
        )
        fun favorite(profileId: String, viewerId: String) = FavItem(
            profileId = profileId, type = ContentType.VOD,
            itemId = "1", name = "Dune", ext = "mkv",
            addedAt = 1L, viewerId = viewerId,
        )
        val cleaned = ProfileCleanup.clean(
            profileId = "gone",
            favorites = listOf(
                favorite("gone", "viewer-a"),
                favorite("kept", "viewer-a"),
                favorite("kept", "viewer-b"),
            ),
            watchlist = emptyList(),
            watched = emptyList(),
            history = listOf(
                HistoryItem(
                    profileId = "gone", type = ContentType.VOD,
                    itemId = "1", name = "Dune",
                ),
                HistoryItem(
                    profileId = "kept", type = ContentType.VOD,
                    itemId = "1", name = "Dune",
                ),
            ),
            continueWatching = emptyList(),
            groups = emptyList(),
            hiddenCategories = emptyList(),
            reminders = emptyList(),
            castIndex = emptyList(),
            downloads = listOf(
                download(-1, "gone"),
                download(-2, "kept"),
                download(-3, ""), // legacy unstamped survives
            ),
            lastLiveKey = "kept|channel-1",
            homeSnapshotProfileId = "kept",
        )
        assertEquals(
            listOf(-2L, -3L),
            cleaned.downloads.map { it.downloadId },
        )
        assertEquals(
            listOf(-1L),
            cleaned.removedDownloads.map { it.downloadId },
        )
        assertEquals(2, cleaned.favorites.size)
        assertTrue(cleaned.favorites.all { it.profileId == "kept" })
        assertEquals(1, cleaned.history.size)
        assertEquals("kept|channel-1", cleaned.lastLiveKey)
        assertFalse(cleaned.clearHomeSnapshot)
    }

    @Test fun castGateStaleTokenCannotKillNewerCast() {
        val dlna = CastGate.claim(
            CastOwnership.Owner.DLNA, "movie|dune",
        )
        // Same title adopts; different title blocks local play
        // (max-1 connection stays with the TV).
        assertEquals(
            CastGate.LocalStart.ADOPT,
            CastGate.localStart("movie|dune"),
        )
        assertEquals(
            CastGate.LocalStart.BLOCK_DIFFERENT_TITLE,
            CastGate.localStart("movie|other"),
        )
        // Chromecast supersedes DLNA; the stale DLNA stop
        // must release nothing.
        val chromecast = CastGate.claim(
            CastOwnership.Owner.CHROMECAST, "movie|dune",
        )
        assertFalse(CastGate.isCurrent(dlna))
        assertFalse(CastGate.release(dlna))
        assertTrue(CastGate.isCurrent(chromecast))
        assertTrue(
            CastOwnership.mustStopOther(
                CastOwnership.Owner.CHROMECAST,
                dlnaActive = true, chromecastActive = false,
            ),
        )
        assertTrue(CastGate.release(chromecast))
        assertEquals(
            CastGate.LocalStart.ALLOW,
            CastGate.localStart("movie|other"),
        )
    }

    @Test fun castCredentialConsentFlow() {
        val credential =
            "http://host.example/movie/user/pass/1.mkv"
        val relay = "http://192.168.1.5:8080/s/token/video.mkv"
        // Relay available: login never reaches the TV.
        assertEquals(
            CastCredentialGuard.Route.RELAY,
            CastCredentialGuard.route(credential, relay, false),
        )
        // No relay: blocked until explicit consent.
        assertEquals(
            CastCredentialGuard.Route.NEEDS_CONSENT,
            CastCredentialGuard.route(credential, "", false),
        )
        assertEquals(
            CastCredentialGuard.Route.DIRECT,
            CastCredentialGuard.route(credential, "", true),
        )
        // Downloaded files can never be cast direct.
        assertEquals(
            CastCredentialGuard.Route.UNSUPPORTED,
            CastCredentialGuard.route(
                "file:///data/movie.mkv", relay, true,
            ),
        )
        assertEquals(
            "",
            CastCredentialGuard.safeAuxUrl(credential),
        )
    }

    @Test fun watchTogetherClockResumeAndDriftBudget() {
        // Host clock is 2s ahead of guest; 100ms RTT samples.
        val estimator = WatchTogether.ClockEstimator()
        repeat(4) { i ->
            val t0 = 10_000L + i * 1_000L
            assertTrue(
                estimator.addSample(
                    t0GuestSendMs = t0,
                    t1HostReceiveMs = t0 + 2_050L,
                    t2HostSendMs = t0 + 2_050L,
                    t3GuestReceiveMs = t0 + 100L,
                ),
            )
        }
        // One congested outlier must not drag the median.
        estimator.addSample(
            t0GuestSendMs = 20_000L,
            t1HostReceiveMs = 24_000L,
            t2HostSendMs = 24_000L,
            t3GuestReceiveMs = 23_000L,
        )
        val estimate = estimator.estimate(20_100L)
        assertTrue(estimate != null)
        assertEquals(2_000L, estimate!!.offsetMs)
        // Impossible samples are rejected, estimate intact.
        assertFalse(
            estimator.addSample(30_000L, 29_000L, 28_000L, 29_500L),
        )
        assertEquals(
            2_000L, estimator.estimate(20_200L)!!.offsetMs,
        )
        // Resume: paused guest schedules, drift inside the
        // ~0.5s budget does nothing (no speed correction),
        // beyond it hard-seeks, host pause pauses the room.
        assertEquals(
            WatchTogether.SyncAction.SCHEDULED_RESUME,
            WatchTogether.syncDecision(0L, false, 60_000L, true),
        )
        assertEquals(
            WatchTogether.SyncAction.NONE,
            WatchTogether.syncDecision(
                60_400L, true, 60_000L, true,
            ),
        )
        assertEquals(
            WatchTogether.SyncAction.HARD_SEEK,
            WatchTogether.syncDecision(
                60_600L, true, 60_000L, true,
            ),
        )
        assertEquals(
            WatchTogether.SyncAction.PAUSE,
            WatchTogether.syncDecision(
                60_000L, true, 60_000L, false,
            ),
        )
        // Projection removes transit lag, capped at 5s.
        assertEquals(
            60_300L,
            WatchTogether.projectedHostPosition(
                60_000L, true, 1_000L, 1_300L,
            ),
        )
        assertEquals(
            65_000L,
            WatchTogether.projectedHostPosition(
                60_000L, true, 1_000L, 999_000L,
            ),
        )
        assertEquals(
            61_500L,
            WatchTogether.scheduledSeekTarget(60_000L, 1_500L),
        )
    }

    @Test fun downloadConnectionBudgetNeverExceedsAccount() {
        val huge = 4L * 1024 * 1024 * 1024
        // Max-1 account: always serialized, however big.
        assertEquals(1, SegmentedDownloader.effectiveSegments(huge, 1))
        // Unknown limit: serialize, never guess parallel.
        assertEquals(1, SegmentedDownloader.effectiveSegments(huge, 0))
        assertEquals(1, SegmentedDownloader.effectiveSegments(huge, -3))
        // Larger accounts cap at the size-based segment count.
        assertEquals(2, SegmentedDownloader.effectiveSegments(huge, 2))
        assertEquals(4, SegmentedDownloader.effectiveSegments(huge, 10))
        // Small files stay single-connection even uncapped.
        assertEquals(
            1,
            SegmentedDownloader.effectiveSegments(1024L * 1024, 10),
        )
    }

    @Test fun updaterFlowSplitPreservesDecisions() {
        val now = 1_766_000_000_000L
        // Manual always checks; auto de-dupes for 60s.
        assertTrue(UpdaterFlow.autoCheckDue(true, now, now))
        assertFalse(UpdaterFlow.autoCheckDue(false, now, now - 1_000))
        assertTrue(
            UpdaterFlow.autoCheckDue(
                false, now, now - UpdaterFlow.AUTO_DEDUPE_MS,
            ),
        )
        // "Later" suppresses only the same version, only
        // auto, only inside 24h.
        val record = UpdaterFlow.dismissedRecord("1.2.229", now)
        assertEquals("1.2.229|$now", record)
        assertTrue(
            UpdaterFlow.laterSuppressesPop(
                false, record, "1.2.229", now + 1_000,
            ),
        )
        assertFalse(
            UpdaterFlow.laterSuppressesPop(
                true, record, "1.2.229", now + 1_000,
            ),
        )
        assertFalse(
            UpdaterFlow.laterSuppressesPop(
                false, record, "1.2.230", now + 1_000,
            ),
        )
        assertFalse(
            UpdaterFlow.laterSuppressesPop(
                false, record, "1.2.229",
                now + UpdaterFlow.LATER_SUPPRESS_MS,
            ),
        )
        assertFalse(
            UpdaterFlow.laterSuppressesPop(
                false, "", "1.2.229", now,
            ),
        )
        assertEquals(
            "Update available: v1.2.229",
            UpdaterFlow.availableStatus("1.2.229"),
        )
        assertTrue(
            L10n.t(UpdaterFlow.availableStatus("1.2.229"))
                .contains("1.2.229"),
        )
    }
}
