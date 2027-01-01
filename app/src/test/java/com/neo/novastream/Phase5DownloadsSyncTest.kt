package com.neo.novastream

import com.neo.novastream.ui.DownloadRouting

import com.neo.novastream.data.AppSettings
import com.neo.novastream.data.BridgeCrypto
import com.neo.novastream.data.BridgeLocalState
import com.neo.novastream.data.BridgeRecord
import com.neo.novastream.data.BridgeState
import com.neo.novastream.data.BridgeSync
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.DownloadEntry
import com.neo.novastream.data.DownloadStorage
import com.neo.novastream.data.FavItem
import com.neo.novastream.data.Profile
import com.neo.novastream.data.ProfileType
import com.neo.novastream.data.SegmentedDownloader
import com.neo.novastream.data.ViewerMaturity
import com.neo.novastream.data.ViewerProfile
import com.neo.novastream.ui.DownloadRemoval
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.file.Files
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 5: Downloads + Sync atomicity. Behaviour tests over
 * pure logic / temp files: finalize never destroys the
 * previous complete file, delete/orphan paths own every
 * variant, legacy DM completeness is proven not trusted,
 * one poisoned sync record blocks nothing, apply rollback
 * keeps live edits.
 */
class Phase5DownloadsSyncTest {

    private val now = 1_766_000_000_000L

    private fun tempDir(): File =
        Files.createTempDirectory("phase5").toFile()

    // ---- Downloads: finalize atomicity ----

    @Test
    fun finalizeBackupRenameFailurePreservesPreviousComplete() {
        val dir = tempDir()
        try {
            val dest = File(dir, "movie.mkv").apply {
                writeText("previous-complete")
            }
            val part = File(dir, "movie.mkv.part").apply {
                writeText("new-complete")
            }
            // Non-empty .old directory: backup delete/rename
            // cannot succeed, simulating a failed backup move.
            val backup = File(dir, "movie.mkv.old").apply { mkdirs() }
            File(backup, "stuck").writeText("x")
            assertFalse(
                SegmentedDownloader.finalizePartFile(
                    part, dest, part.length(),
                ),
            )
            // Previous complete AND the new part both survive.
            assertEquals("previous-complete", String(dest.readBytes()))
            assertEquals("new-complete", String(part.readBytes()))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun finalizeSuccessReplacesAndCleansEveryVariant() {
        val dir = tempDir()
        try {
            val dest = File(dir, "movie.mkv").apply {
                writeText("old")
            }
            val part = File(dir, "movie.mkv.fb.part").apply {
                writeText("new-complete")
            }
            File(dir, "movie.mkv.fb.part.meta").writeText("meta")
            File(dir, "movie.mkv.part").writeText("stale-primary")
            File(dir, "movie.mkv.part.meta").writeText("meta")
            File(dir, "movie.mkv.old").writeText("stale")
            assertTrue(
                SegmentedDownloader.finalizePartFile(
                    part, dest, part.length(),
                ),
            )
            assertEquals("new-complete", String(dest.readBytes()))
            for (name in DownloadStorage.ownedFileNames("movie.mkv")) {
                if (name != "movie.mkv") {
                    assertFalse(name, File(dir, name).exists())
                }
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun finalizeWrongSizePartTouchesNothing() {
        val dir = tempDir()
        try {
            val dest = File(dir, "movie.mkv").apply {
                writeText("previous-complete")
            }
            val part = File(dir, "movie.mkv.part").apply {
                writeText("short")
            }
            assertFalse(
                SegmentedDownloader.finalizePartFile(part, dest, 999L),
            )
            assertEquals("previous-complete", String(dest.readBytes()))
            assertTrue(part.exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    // ---- Downloads: owned variants / orphans ----

    @Test
    fun downloadRemoveAwaitsWriterBeforeDeletingFiles() {
        // Exact removal sequencing: delete must not run
        // until the writer has fully unwound, otherwise a
        // segment recreates its .part after deletion.
        val order = mutableListOf<String>()
        var writerDone = false
        runBlocking {
            DownloadRemoval.cancelWriterThenDelete(
                cancelAndAwaitWriter = {
                    order += "writer-cancel-start"
                    delay(50)
                    writerDone = true
                    order += "writer-done"
                },
                deleteFiles = {
                    assertTrue(
                        "files deleted before writer awaited",
                        writerDone,
                    )
                    order += "delete-files"
                },
            )
        }
        assertEquals(
            listOf(
                "writer-cancel-start",
                "writer-done",
                "delete-files",
            ),
            order,
        )
    }

    @Test
    fun ownedNamesCoverFallbackBackupAndStaging() {
        val owned = DownloadStorage.ownedFileNames("movie.mkv")
        for (expected in listOf(
            "movie.mkv", "movie.mkv.part", "movie.mkv.part.meta",
            "movie.mkv.fb.part", "movie.mkv.fb.part.meta",
            "movie.mkv.old", "movie.mkv.new",
        )) {
            assertTrue(expected, expected in owned)
        }
        // Path traversal in a stored name cannot escape.
        assertTrue(
            DownloadStorage.ownedFileNames("../movie.mkv")
                .none { "/" in it },
        )
    }

    @Test
    fun orphanPlanKeepsOwnedVariantsAndSweepsUnowned() {
        val entry = DownloadEntry(
            downloadId = -1, title = "Movie",
            fileName = "movie.mkv", createdAt = now,
        )
        val old = now - DownloadStorage.ORPHAN_GRACE_MS - 1
        fun folder(name: String) =
            DownloadStorage.FolderFile(name, 10L, old)
        val orphans = DownloadStorage.planOrphans(
            files = listOf(
                folder("movie.mkv.fb.part"),
                folder("movie.mkv.fb.part.meta"),
                folder("movie.mkv.old"),
                folder("gone.mkv.fb.part"),
                folder("gone.mkv.old"),
            ),
            entries = listOf(entry),
            activeFileNames = emptySet(),
            nowMs = now,
        ).map { it.name }
        assertEquals(
            listOf("gone.mkv.fb.part", "gone.mkv.old"), orphans,
        )
    }

    // ---- Downloads: legacy DM completeness ----

    @Test
    fun legacyDownloadCompleteRequiresProofNotTrust() {
        fun complete(
            status: Boolean? = true,
            total: Long = 1000,
            downloaded: Long = 1000,
            file: Long = 1000,
            known: Long = 0,
            html: Boolean = false,
        ) = DownloadStorage.legacyDownloadComplete(
            status, total, downloaded, file, known, html,
        )
        assertTrue(complete())
        // HTML block page at full size "succeeded": rejected.
        assertFalse(complete(html = true))
        // Failed/running record: rejected however big the file.
        assertFalse(complete(status = false))
        // Truncated or over-long file vs DM total: rejected.
        assertFalse(complete(file = 999))
        assertFalse(complete(file = 1001))
        assertFalse(complete(downloaded = 999))
        // Unknown total and no recorded size: unproven.
        assertFalse(complete(total = -1, downloaded = -1))
        // DM record gone: exact recorded size + non-HTML proves.
        assertTrue(
            complete(
                status = null, total = -1, downloaded = -1,
                known = 1000,
            ),
        )
        assertFalse(
            complete(
                status = null, total = -1, downloaded = -1,
                known = 999,
            ),
        )
    }

    // ---- Sync: poisoned records ----

    private fun snapshot(
        favorites: List<FavItem> = emptyList(),
    ): BridgeSync.Snapshot {
        val profile = Profile(
            id = "profile-1", name = "Main Server",
            type = ProfileType.XTREAM,
            server = "https://example.invalid",
            username = "secret-user", passwordEnc = "secret-pass",
        )
        val viewer = ViewerProfile(
            id = "viewer-1", serverProfileId = "profile-1",
            name = "Main", maturity = ViewerMaturity.ADULT,
            isDefault = true,
        )
        return BridgeSync.Snapshot(
            profiles = listOf(profile),
            viewers = listOf(viewer),
            activeProfileId = "profile-1",
            favorites = favorites,
            history = emptyList(),
            continueWatching = emptyList(),
            downloads = emptyList(),
            globalSettings = AppSettings(),
            deviceId = "device-a",
            deviceName = "GT 6",
        )
    }

    private fun record(
        id: String,
        data: JsonObject,
    ) = BridgeRecord(
        id = id,
        updatedAt = BridgeCrypto.timestamp(now),
        deviceId = "device-b",
        deleted = false,
        data = data,
    )

    @Test
    fun poisonedRecordDoesNotBlockApply() {
        val good = BridgeSync.prepareLocal(
            snapshot(
                favorites = listOf(
                    FavItem(
                        profileId = "profile-1",
                        type = ContentType.SERIES,
                        itemId = "42", name = "Breaking Bad",
                        addedAt = now - 1000, viewerId = "viewer-1",
                    ),
                ),
            ),
            BridgeLocalState(enabled = true, deviceId = "device-a"),
            now,
        ).state
        // Poison: object/array where primitives belong, in a
        // favorite, a fav-group itemKeys list, and global
        // settings (one bad field beside a good one).
        val poisonFav = record(
            "fav:poison",
            buildJsonObject {
                put("profileScope", buildJsonObject { put("x", 1) })
                put("itemId", JsonArray(listOf(JsonPrimitive("1"))))
                put("addedAt", buildJsonObject { put("x", 1) })
                put("isAdult", JsonArray(emptyList()))
            },
        )
        val poisonGroup = record(
            "favgroup:poison",
            buildJsonObject {
                put("kind", "fav-group")
                put("profileName", "Main Server")
                put("profileType", "XTREAM")
                put("viewerName", "Main")
                put("viewerMaturity", "ADULT")
                put("groupName", "Poisoned keys")
                put(
                    "itemKeys",
                    JsonArray(
                        listOf(
                            buildJsonObject { put("x", 1) },
                            JsonPrimitive("SERIES_42"),
                        ),
                    ),
                )
            },
        )
        val poisonSettings = record(
            "global",
            buildJsonObject {
                put(
                    "values",
                    buildJsonObject {
                        put(
                            "fontScale",
                            buildJsonObject { put("x", 1) },
                        )
                        put("themePack", "Aurora")
                    },
                )
            },
        )
        val merged = good.copy(
            favorites = good.favorites + ("fav:poison" to poisonFav),
            // Drop per-group records (they would legitimately
            // win over the legacy global record under test).
            settings = good.settings.filterValues {
                (it.data["kind"] as? JsonPrimitive)?.content !=
                    "global-group"
            } +
                ("favgroup:poison" to poisonGroup) +
                ("global" to poisonSettings),
        )
        val applied = BridgeSync.applyMerged(snapshot(), merged, now)
        // Good favorite and good settings field still apply.
        assertEquals(
            listOf("Breaking Bad"),
            applied.favorites.map { it.name },
        )
        assertEquals("Aurora", applied.globalSettings.themePack)
        // Group survives with only its string keys.
        assertEquals(
            listOf("SERIES_42"),
            applied.favGroups.single().itemKeys,
        )
    }

    @Test
    fun poisonedVaultRecordSalvagedOnDecodeAndEncrypt() {
        val goodRecord = record(
            "fav:good",
            buildJsonObject { put("name", "Breaking Bad") },
        )
        val credentialRecord = record(
            "fav:bad",
            buildJsonObject { put("password", "hunter2") },
        )
        val wrongType = buildJsonObject {
            put("id", "fav:broken")
            put("updatedAt", 12345)
            put("deviceId", "device-b")
            put("deleted", "not-a-boolean")
            put("data", JsonArray(emptyList()))
        }
        val stateElement = buildJsonObject {
            put(
                "favorites",
                buildJsonObject {
                    put(
                        "fav:good",
                        BridgeCrypto.json.encodeToJsonElement(
                            BridgeRecord.serializer(), goodRecord,
                        ),
                    )
                    put(
                        "fav:bad",
                        BridgeCrypto.json.encodeToJsonElement(
                            BridgeRecord.serializer(),
                            credentialRecord,
                        ),
                    )
                    put("fav:broken", wrongType)
                },
            )
            // Whole collection of the wrong shape drops alone.
            put("history", JsonArray(emptyList()))
        }
        val decoded = BridgeCrypto.decodeStateSalvaging(stateElement)
        assertEquals(setOf("fav:good"), decoded.favorites.keys)
        assertTrue(decoded.history.isEmpty())

        // Encrypting a state still holding the poison record
        // drops it instead of wedging every future push.
        val identity = BridgeCrypto.deriveIdentity("ABCD-EFGH-JKMN")
        val encrypted = BridgeCrypto.encryptState(
            identity,
            BridgeState(
                favorites = mapOf(
                    "fav:good" to goodRecord,
                    "fav:bad" to credentialRecord,
                ),
            ),
        )
        val roundTrip = BridgeCrypto.decryptState(
            identity, encrypted.iv, encrypted.ciphertext,
        )
        assertEquals(setOf("fav:good"), roundTrip.favorites.keys)
    }

    // ---- Sync: atomic apply rollback ----

    @Test
    fun rollbackAppliedRestoresPreviousAndKeepsLiveEdits() {
        fun fav(name: String) = FavItem(
            profileId = "profile-1", type = ContentType.SERIES,
            itemId = name, name = name, viewerId = "viewer-1",
        )
        fun applied(favs: List<FavItem>, theme: String) =
            BridgeSync.Applied(
                favorites = favs,
                history = emptyList(),
                continueWatching = emptyList(),
                downloads = emptyList(),
                globalSettings = AppSettings(themePack = theme),
                viewers = emptyList(),
                representedIds = emptyMap(),
                deviceNames = emptyList(),
            )
        val previous = applied(listOf(fav("before")), "Before")
        val syncApplied = applied(listOf(fav("synced")), "Synced")
        // User edited favorites during the failed apply, but
        // settings still hold the applied value.
        val current = syncApplied.copy(
            favorites = listOf(fav("live-edit")),
        )
        val rolled = BridgeSync.rollbackApplied(
            current, syncApplied, previous,
        )
        assertEquals(
            listOf("live-edit"), rolled.favorites.map { it.name },
        )
        assertEquals("Before", rolled.globalSettings.themePack)
    }

    @Test
    fun downloadRoutingUserTapUrgentBackgroundDefers() {
        // User-tapped start: urgent exemption, never
        // delayed by admission.
        assertEquals(
            DownloadRouting.StartDecision.URGENT_USER_TAP,
            DownloadRouting.startDecision(userTapped = true),
        )
        // Auto-resume / subtitle background: admission +
        // lease path, and a refused lease defers the work
        // intact instead of running unbounded.
        assertEquals(
            DownloadRouting.StartDecision
                .BACKGROUND_ADMISSION,
            DownloadRouting.startDecision(userTapped = false),
        )
        assertEquals(
            DownloadRouting.BackgroundDecision.RUN,
            DownloadRouting.backgroundDecision(
                leaseAcquired = true,
            ),
        )
        assertEquals(
            DownloadRouting.BackgroundDecision.DEFER,
            DownloadRouting.backgroundDecision(
                leaseAcquired = false,
            ),
        )
    }

}
