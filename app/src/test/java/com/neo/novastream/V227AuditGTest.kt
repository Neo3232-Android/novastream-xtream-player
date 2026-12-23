package com.neo.novastream

import com.neo.novastream.data.BridgeRecord
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.CrossPlatformSync
import com.neo.novastream.data.EpgGuide
import com.neo.novastream.data.EpgProgram
import com.neo.novastream.data.MultiViewLayout
import com.neo.novastream.data.MultiViewPolicy
import com.neo.novastream.data.MultiViewState
import com.neo.novastream.data.RecordingJob
import com.neo.novastream.data.RecordingJobState
import com.neo.novastream.data.RecordingPlanner
import com.neo.novastream.data.RecordingRule
import com.neo.novastream.data.StalkerPortal
import com.neo.novastream.data.StreamItem
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.ZoneId

/**
 * Audit P2 subset G (v1.2.227): EPG guide model/reminders,
 * multi-view state/audio, recording scheduler/storage,
 * Stalker/MAC parser, cross-platform sync compatibility.
 * Logic only — no UI wiring in this subset.
 */
class V227AuditGTest {

    private fun channel(id: String, epgId: String = "") = StreamItem(
        id = id, name = "Channel $id", type = ContentType.LIVE,
        epgChannelId = epgId,
    )

    private fun program(title: String, start: Long, end: Long) =
        EpgProgram(title = title, start = start, end = end)

    // ------------------------------------------------------------ EPG guide

    @Test
    fun guideNormalizeResolvesOverlapsAndDuplicates() {
        val normalized = EpgGuide.normalize(
            listOf(
                program("B", 100, 200),
                program("A", 0, 150), // overlaps B: truncated to 100
                program("A", 0, 150), // exact duplicate
                program("bad", 300, 300), // invalid span
                program("", 300, 400), // blank title
                program("C-short", 200, 250),
                program("C-long", 200, 400), // same start: longer wins
            ),
        )
        assertEquals(
            listOf("A" to (0L to 100L), "B" to (100L to 200L),
                "C-long" to (200L to 400L)),
            normalized.map { it.title to (it.start to it.end) },
        )
    }

    @Test
    fun guideRowsTileWindowWithGapsAndClip() {
        val rows = EpgGuide.build(
            channels = listOf(channel("1", epgId = "ch1"), channel("2")),
            programsByKey = mapOf(
                "ch1" to listOf(
                    program("Early", -500, 100),
                    program("Main", 300, 900),
                ),
            ),
            windowStartEpochSec = 0,
            windowEndEpochSec = 1000,
            nowEpochSec = 600,
        )
        val cells = rows[0].cells
        // Cells tile 0..1000 exactly: clipped Early, gap, Main, gap.
        assertEquals(0L, cells.first().startEpochSec)
        assertEquals(1000L, cells.last().endEpochSec)
        for ((a, b) in cells.zipWithNext()) {
            assertEquals(a.endEpochSec, b.startEpochSec)
        }
        assertEquals(
            listOf("Early", null, "Main", null),
            cells.map { it.program?.title },
        )
        assertTrue(cells[2].isNow)
        assertEquals(0.5f, cells[2].progress, 0.001f)
        assertEquals("Main", rows[0].nowProgram?.title)
        assertNull(rows[0].nextProgram)
        // Channel with no EPG: one full-window gap, never empty.
        assertEquals(1, rows[1].cells.size)
        assertTrue(rows[1].cells.single().isGap)
    }

    @Test
    fun guideNowNextAndSearchSkipPast() {
        val programs = listOf(
            program("Old News", 0, 100),
            program("Live Football", 100, 300),
            program("Football Tonight", 300, 500),
        )
        val (now, next) = EpgGuide.nowNext(programs, nowEpochSec = 150)
        assertEquals("Live Football", now?.title)
        assertEquals("Football Tonight", next?.title)
        assertEquals(0.25f, EpgGuide.progressFraction(programs[1], 150), 0.001f)
        assertEquals(0f, EpgGuide.progressFraction(programs[1], 50), 0f)
        assertEquals(1f, EpgGuide.progressFraction(programs[1], 999), 0f)

        val rows = EpgGuide.build(
            listOf(channel("1")), mapOf("1" to programs),
            windowStartEpochSec = 0, windowEndEpochSec = 1000,
            nowEpochSec = 150,
        )
        val hits = EpgGuide.search(rows, "football", nowEpochSec = 150)
        assertEquals(
            listOf("Live Football", "Football Tonight"),
            hits.map { it.program.title },
        )
        assertTrue(hits.first().isNow)
        assertTrue(EpgGuide.search(rows, "old", 150).isEmpty())
        assertTrue(EpgGuide.search(rows, "  ", 150).isEmpty())
    }

    @Test
    fun guideRemindersDeterministicToggleAndPrune() {
        val nowMs = 1_000_000_000_000L
        val startSec = nowMs / 1000 + 3600
        val reminder = EpgGuide.reminderFor(
            "profile1", channel("7"), program("Show", startSec, startSec + 1800),
            nowMs,
        )!!
        assertEquals("epg:profile1:7:$startSec", reminder.id)
        // Too late: starts inside the 5-minute lead.
        assertNull(
            EpgGuide.reminderFor(
                "profile1", channel("7"),
                program("Soon", nowMs / 1000 + 60, nowMs / 1000 + 3600),
                nowMs,
            ),
        )
        val (added, present) = EpgGuide.toggleReminder(emptyList(), reminder, nowMs)
        assertTrue(present)
        assertTrue(EpgGuide.hasReminder(added, "profile1", "7", startSec))
        // Re-adding the same programme toggles off, never duplicates.
        val (removed, stillPresent) = EpgGuide.toggleReminder(added, reminder, nowMs)
        assertFalse(stillPresent)
        assertTrue(removed.isEmpty())
        // Past reminders are pruned on toggle.
        val stale = reminder.copy(id = "old", startEpochSec = nowMs / 1000 - 10)
        val (kept, _) = EpgGuide.toggleReminder(listOf(stale), reminder, nowMs)
        assertEquals(listOf(reminder.id), kept.map { it.id })
    }

    // ------------------------------------------------------------ multi-view

    @Test
    fun multiViewOpenFocusAudioInvariants() {
        var state = MultiViewState.empty(MultiViewLayout.SPLIT_2)
        state = state.open("a")
        assertEquals(listOf("a", null), state.slotChannelIds)
        assertEquals(0, state.audioIndex)
        state = state.open("b")
        assertEquals(1, state.focusedIndex)
        assertEquals(1, state.audioIndex)
        assertEquals(0f, state.gainFor(0), 0f)
        assertEquals(1f, state.gainFor(1), 0f)
        // Re-opening a visible channel focuses it, no duplicate.
        state = state.open("a")
        assertEquals(listOf("a", "b"), state.slotChannelIds)
        assertEquals(0, state.focusedIndex)
        // Full view: a third channel replaces the focused slot.
        state = state.open("c")
        assertEquals(listOf("c", "b"), state.slotChannelIds)
        // Audio can move without moving focus.
        state = state.setAudio(1)
        assertEquals(0, state.focusedIndex)
        assertEquals(1, state.audioIndex)
        // Focus without audio-follow keeps the audible slot.
        state = state.focus(1, audioFollowsFocus = false)
        assertEquals(1, state.audioIndex)
        state = state.focus(0, audioFollowsFocus = false)
        assertEquals(1, state.audioIndex)
    }

    @Test
    fun multiViewCloseSwapLayoutRepair() {
        var state = MultiViewState.empty(MultiViewLayout.GRID_4)
            .open("a").open("b").open("c")
        state = state.setAudio(2).close(2)
        // Audio falls back to a remaining occupied slot.
        assertEquals(0, state.audioIndex)
        assertEquals(2, state.occupiedCount)
        state = state.swap(0, 1)
        assertEquals(listOf("b", "a", null, null), state.slotChannelIds)
        // Shrinking keeps the focused channel.
        state = state.focus(1).withLayout(MultiViewLayout.SINGLE)
        assertEquals(listOf("a"), state.slotChannelIds)
        assertEquals(0, state.focusedIndex)
        assertEquals(0, state.audioIndex)
        // Growing pads with empty slots.
        state = state.withLayout(MultiViewLayout.SPLIT_2)
        assertEquals(listOf("a", null), state.slotChannelIds)
        // Closing the last channel empties focus/audio.
        state = state.close(0)
        assertTrue(state.isEmpty)
        assertEquals(-1, state.focusedIndex)
        assertEquals(-1, state.audioIndex)
        // Corrupt deserialized state is repaired, duplicates dropped.
        val repaired = MultiViewState(
            layout = MultiViewLayout.SPLIT_2,
            slotChannelIds = listOf("x", "x", "y"),
            focusedIndex = 9, audioIndex = 1,
        ).normalized()
        assertEquals(listOf("x", null), repaired.slotChannelIds)
        assertEquals(0, repaired.focusedIndex)
        assertEquals(0, repaired.audioIndex)
    }

    @Test
    fun multiViewPolicyRespectsRamAndProviderCap() {
        // Audit slice 4: unknown provider limit (0) is treated
        // as ONE connection, never unlimited.
        assertEquals(1, MultiViewPolicy.maxSlots(8_000, 0))
        assertEquals(1, MultiViewPolicy.maxSlots(4_000, 0))
        assertEquals(1, MultiViewPolicy.maxSlots(2_000, 0))
        assertEquals(1, MultiViewPolicy.maxSlots(2_000, 0, isTv = true))
        assertEquals(4, MultiViewPolicy.maxSlots(8_000, 4))
        assertEquals(2, MultiViewPolicy.maxSlots(4_000, 4))
        assertEquals(2, MultiViewPolicy.maxSlots(2_000, 4, isTv = true))
        // Provider connection cap wins over device budget.
        assertEquals(1, MultiViewPolicy.maxSlots(8_000, 1))
        assertEquals(2, MultiViewPolicy.maxSlots(8_000, 2))
        assertEquals(
            MultiViewLayout.SPLIT_2, MultiViewLayout.forMaxSlots(3),
        )
    }

    // ------------------------------------------------------------ recording

    private val utc: ZoneId = ZoneId.of("UTC")

    @Test
    fun recordingOneOffAndWeeklyOccurrences() {
        // 2026-12-23T20:00:00Z
        val start = 1_798_056_000L
        val rule = RecordingRule.fromProgram(
            id = "r1", profileId = "p1", channel = channel("9"),
            program = program("Match", start, start + 7200),
        )
        val oneOff = RecordingPlanner.nextOccurrences(
            rule, fromEpochSec = start - 3600, zone = utc,
        )
        assertEquals(1, oneOff.size)
        assertEquals(start - 60, oneOff.single().captureStartEpochSec)
        assertEquals(start + 7200 + 300, oneOff.single().captureEndEpochSec)
        // Past one-off yields nothing; disabled yields nothing.
        assertTrue(
            RecordingPlanner.nextOccurrences(rule, start + 99_999, zone = utc)
                .isEmpty(),
        )
        assertTrue(
            RecordingPlanner.nextOccurrences(
                rule.copy(enabled = false), start - 3600, zone = utc,
            ).isEmpty(),
        )
        // Weekly Wed+Fri 20:00 UTC from Wed 2026-12-23.
        val weekly = rule.copy(
            weeklyDaysMask = RecordingRule.dayBit(DayOfWeek.WEDNESDAY) or
                RecordingRule.dayBit(DayOfWeek.FRIDAY),
        )
        val occurrences = RecordingPlanner.nextOccurrences(
            weekly, fromEpochSec = start - 3600, count = 3, zone = utc,
        )
        assertEquals(
            listOf(start, start + 2 * 86_400L, start + 7 * 86_400L),
            occurrences.map { it.programStartEpochSec },
        )
    }

    @Test
    fun recordingPlanConflictsStorageAndPast() {
        val base = 2_000_000_000L
        fun occurrence(ruleId: String, start: Long, end: Long) =
            RecordingPlanner.nextOccurrences(
                RecordingRule(
                    id = ruleId, profileId = "p", channelId = "c",
                    channelName = "C", title = "T$ruleId",
                    startEpochSec = start, endEpochSec = end,
                    prePadSec = 0, postPadSec = 0,
                ),
                fromEpochSec = base - 10_000, zone = utc,
            ).single()
        val first = occurrence("a", base, base + 3600)
        val overlapping = occurrence("b", base + 1800, base + 5400)
        val later = occurrence("c", base + 7200, base + 10_800)
        val past = occurrence("d", base - 7200, base - 3600)

        val plan = RecordingPlanner.plan(
            listOf(overlapping, later, first, past),
            nowEpochSec = base - 60, maxConcurrent = 1,
        )
        assertEquals(listOf("a", "c"), plan.accepted.map { it.ruleId })
        assertEquals(
            mapOf(
                "b" to RecordingPlanner.ConflictReason.TOO_MANY_CONCURRENT,
                "d" to RecordingPlanner.ConflictReason.IN_PAST,
            ),
            plan.rejected.associate { it.first.ruleId to it.second },
        )
        assertEquals(
            2 * 3600L * RecordingPlanner.DEFAULT_BYTES_PER_SEC,
            plan.estimatedBytes,
        )
        // Two connections allowed: the overlap is accepted.
        assertEquals(
            3,
            RecordingPlanner.plan(
                listOf(first, overlapping, later),
                nowEpochSec = base - 60, maxConcurrent = 2,
            ).accepted.size,
        )
        // Known-tiny free space refuses with a storage reason.
        val noSpace = RecordingPlanner.plan(
            listOf(first), nowEpochSec = base - 60, usableBytes = 1024,
        )
        assertEquals(
            RecordingPlanner.ConflictReason.NOT_ENOUGH_STORAGE,
            noSpace.rejected.single().second,
        )
        val fileName = RecordingPlanner.fileNameFor(
            first.copy(title = "T/a: *?"),
        )
        assertTrue(fileName.startsWith("T-a-$base-"))
        assertTrue(fileName.endsWith(".ts"))
    }

    @Test
    fun recordingJobStateMachineAndRetention() {
        val occurrence = RecordingPlanner.nextOccurrences(
            RecordingRule(
                id = "r", profileId = "p", channelId = "c",
                channelName = "C", title = "Show",
                startEpochSec = 1_000_000, endEpochSec = 1_003_600,
                prePadSec = 0, postPadSec = 0,
            ),
            fromEpochSec = 0, zone = utc,
        ).single()
        val job = RecordingJob(id = "j1", occurrence = occurrence)
        val recording = job.transition(RecordingJobState.RECORDING, nowMs = 1)
        assertEquals(RecordingJobState.RECORDING, recording.state)
        val done = recording.transition(RecordingJobState.COMPLETED, nowMs = 2)
        // Terminal: a late failure callback cannot resurrect it.
        assertEquals(
            RecordingJobState.COMPLETED,
            done.transition(RecordingJobState.FAILED, nowMs = 3).state,
        )
        // Scheduled cannot jump straight to completed.
        assertEquals(
            RecordingJobState.SCHEDULED,
            job.transition(RecordingJobState.COMPLETED, nowMs = 1).state,
        )

        fun finished(id: String, endSec: Long, bytes: Long) = RecordingJob(
            id = id,
            occurrence = occurrence.copy(
                programStartEpochSec = endSec - 3600,
                programEndEpochSec = endSec,
            ),
            state = RecordingJobState.COMPLETED,
            sizeBytes = bytes,
        )
        val nowMs = 2_000_000_000_000L
        val jobs = listOf(
            finished("old", nowMs / 1000 - 40 * 86_400, 100),
            finished("mid", nowMs / 1000 - 86_400, 100),
            finished("new", nowMs / 1000 - 3600, 100),
            job, // scheduled: never pruned
        )
        // Age retention only.
        assertEquals(
            listOf("old"),
            RecordingPlanner.retentionPrune(jobs, nowMs, keepDays = 30)
                .map { it.id },
        )
        // Size cap: oldest first until under the cap.
        assertEquals(
            listOf("old", "mid"),
            RecordingPlanner.retentionPrune(jobs, nowMs, maxTotalBytes = 100)
                .map { it.id },
        )
        assertTrue(RecordingPlanner.retentionPrune(jobs, nowMs).isEmpty())
    }

    // ------------------------------------------------------------ Stalker

    @Test
    fun stalkerMacNormalizationAndMasking() {
        assertEquals(
            "AA:BB:CC:DD:EE:FF",
            StalkerPortal.normalizeMac("aa-bb-cc-dd-ee-ff"),
        )
        assertEquals(
            "AA:BB:CC:DD:EE:FF",
            StalkerPortal.normalizeMac("aabbccddeeff"),
        )
        assertNull(StalkerPortal.normalizeMac("AA:BB:CC:DD:EE"))
        assertNull(StalkerPortal.normalizeMac("GG:BB:CC:DD:EE:FF"))
        assertNull(StalkerPortal.normalizeMac("00:00:00:00:00:00"))
        assertNull(StalkerPortal.normalizeMac("FF:FF:FF:FF:FF:FF"))
        assertEquals(
            "AA:BB:••:••:••:FF",
            StalkerPortal.maskedMac("AA:BB:CC:DD:EE:FF"),
        )
    }

    @Test
    fun stalkerEndpointCandidates() {
        assertEquals(
            listOf(
                "http://portal.example/stalker_portal/server/load.php",
                "http://portal.example/portal.php",
            ),
            StalkerPortal.endpointCandidates("http://portal.example/"),
        )
        assertEquals(
            listOf("http://portal.example/stalker_portal/server/load.php"),
            StalkerPortal.endpointCandidates(
                "http://portal.example/stalker_portal",
            ),
        )
        assertEquals(
            listOf("http://portal.example/portal.php"),
            StalkerPortal.endpointCandidates(
                "http://portal.example/portal.php?x=1",
            ),
        )
        assertEquals(
            listOf(
                "http://portal.example/stalker_portal/server/load.php",
                "http://portal.example/portal.php",
            ),
            StalkerPortal.endpointCandidates("http://portal.example/c/"),
        )
        assertTrue(StalkerPortal.endpointCandidates("portal.example").isEmpty())
        assertTrue(StalkerPortal.endpointCandidates("ftp://x.example").isEmpty())
    }

    @Test
    fun stalkerRequestsCarryMacCookieAndBearer() {
        val endpoint = "http://portal.example/stalker_portal/server/load.php"
        val handshake = StalkerPortal.handshakeRequest(
            endpoint, "aa:bb:cc:dd:ee:ff",
        )!!
        assertTrue(handshake.url.contains("type=stb&action=handshake"))
        assertTrue(handshake.url.contains("JsHttpRequest=1-xml"))
        assertTrue(
            handshake.headers.getValue("Cookie")
                .contains("mac=AA:BB:CC:DD:EE:FF"),
        )
        assertFalse(handshake.headers.containsKey("Authorization"))
        val channels = StalkerPortal.channelsRequest(
            endpoint, "AA:BB:CC:DD:EE:FF", token = "tok123",
        )!!
        assertEquals("Bearer tok123", channels.headers["Authorization"])
        assertTrue(channels.url.contains("action=get_all_channels"))
        // cmd is URL-encoded into create_link.
        val link = StalkerPortal.createLinkRequest(
            endpoint, "AA:BB:CC:DD:EE:FF", "tok123",
            cmd = "ffmpeg http://x.example/live?a=1&b=2",
        )!!
        assertTrue(link.url.contains("action=create_link"))
        assertTrue(link.url.contains("cmd=ffmpeg+http"))
        assertFalse(link.url.contains("a=1&b=2"))
        assertNull(StalkerPortal.handshakeRequest(endpoint, "not-a-mac"))
        assertNull(
            StalkerPortal.createLinkRequest(
                endpoint, "AA:BB:CC:DD:EE:FF", "t", cmd = " ",
            ),
        )
    }

    @Test
    fun stalkerResponseParsing() {
        val (handshakeJs, handshakeError) = StalkerPortal.parseEnvelope(
            """{"js":{"token":"abc123","random":"xyz"}}""",
        )
        assertEquals(StalkerPortal.PortalError.NONE, handshakeError)
        assertEquals("abc123", StalkerPortal.parseToken(handshakeJs))

        val (_, authError) = StalkerPortal.parseEnvelope("Authorization failed.")
        assertEquals(StalkerPortal.PortalError.AUTH_FAILED, authError)
        val (_, badError) = StalkerPortal.parseEnvelope("<html>nope</html>")
        assertEquals(StalkerPortal.PortalError.BAD_RESPONSE, badError)
        val (_, tokenError) = StalkerPortal.parseEnvelope(
            """{"js":{"error":"Token expired"}}""",
        )
        assertEquals(StalkerPortal.PortalError.TOKEN_EXPIRED, tokenError)

        val (channelsJs, _) = StalkerPortal.parseEnvelope(
            """{"js":{"data":[
              {"id":"5","name":"News HD","number":"2","tv_genre_id":"3",
               "logo":"http://img.example/news.png",
               "cmd":"ffmpeg http://stream.example/news",
               "enable_tv_archive":"1","tv_archive_duration":"7"},
              {"id":"6","name":"Sport","number":"1","genre_id":"4",
               "cmd":"auto http://stream.example/sport"},
              {"id":"","name":"Broken","cmd":"ffmpeg http://x"}
            ]}}""",
        )
        val channels = StalkerPortal.parseChannels(channelsJs)
        assertEquals(listOf("Sport", "News HD"), channels.map { it.name })
        val news = channels[1]
        assertTrue(news.archiveAvailable)
        assertEquals(7, news.archiveDays)
        val item = news.toStreamItem()
        assertEquals("stalker:5", item.id)
        assertEquals("5", item.epgChannelId)
        // Tokenised links are never persisted in the catalog item.
        assertEquals("", item.directUrl)

        val (linkJs, _) = StalkerPortal.parseEnvelope(
            """{"js":{"cmd":"ffmpeg http://stream.example/live.m3u8?token=zz"}}""",
        )
        assertEquals(
            "http://stream.example/live.m3u8?token=zz",
            StalkerPortal.parseCreatedLink(linkJs),
        )
        assertEquals("", StalkerPortal.extractStreamUrl("ffmpeg /dev/null"))

        val (epgJs, _) = StalkerPortal.parseEnvelope(
            """{"js":{"data":[
              {"name":"Morning Show","descr":"Daily",
               "start_timestamp":"1798056000","stop_timestamp":"1798059600"},
              {"name":"Broken","start_timestamp":"10","stop_timestamp":"5"}
            ]}}""",
        )
        val epg = StalkerPortal.parseShortEpg(epgJs)
        assertEquals(1, epg.size)
        assertEquals("Morning Show", epg.single().title)
        assertEquals(1_798_056_000L, epg.single().start)
    }

    // ------------------------------------------------------------ cross-platform sync

    private fun record(
        id: String = "fav:1",
        updatedAt: String = "2026-12-22T10:00:00.000Z",
        deviceId: String = "device-a",
        deleted: Boolean = false,
        data: kotlinx.serialization.json.JsonObject =
            CrossPlatformSync.dataOf("title" to "Film"),
    ) = BridgeRecord(
        id = id, updatedAt = updatedAt, deviceId = deviceId,
        deleted = deleted, data = data,
    )

    @Test
    fun syncStampMetaAndLegacyRecords() {
        val legacy = record()
        val legacyMeta = CrossPlatformSync.metaOf(legacy)
        assertTrue(legacyMeta.isLegacy)
        assertEquals(
            CrossPlatformSync.Platform.UNKNOWN, legacyMeta.platform,
        )
        assertEquals(
            CrossPlatformSync.ApplyDecision.APPLY,
            CrossPlatformSync.decisionFor(legacy),
        )
        val stamped = CrossPlatformSync.stamp(legacy, appVersion = "1.2.227")
        val meta = CrossPlatformSync.metaOf(stamped)
        assertEquals(CrossPlatformSync.PROTOCOL, meta.protocol)
        assertEquals(CrossPlatformSync.Platform.ANDROID, meta.platform)
        assertEquals("1.2.227", meta.appVersion)
        assertTrue("favorites" in meta.capabilities)
        // Stamping preserves the original data fields.
        assertTrue(stamped.data.containsKey("title"))
    }

    @Test
    fun syncNewerProtocolHeldNotApplied() {
        val future = record(
            data = buildJsonObject {
                put("title", "Film")
                put(CrossPlatformSync.KEY_PROTOCOL, CrossPlatformSync.PROTOCOL + 1)
                put(CrossPlatformSync.KEY_PLATFORM, "ios")
            },
        )
        assertEquals(
            CrossPlatformSync.ApplyDecision.HOLD_NEWER_PROTOCOL,
            CrossPlatformSync.decisionFor(future),
        )
        val (apply, hold) = CrossPlatformSync.partition(
            mapOf("a" to record(id = "a"), "b" to future),
        )
        assertEquals(setOf("a"), apply.keys)
        assertEquals(setOf("b"), hold.keys)
        val negotiation = CrossPlatformSync.negotiate(
            listOf(CrossPlatformSync.metaOf(future)),
        )
        assertTrue(negotiation.peerIsNewer)
        assertEquals(CrossPlatformSync.PROTOCOL, negotiation.commonProtocol)
        // Legacy peer: base collections still sync.
        val legacyNegotiation = CrossPlatformSync.negotiate(
            listOf(CrossPlatformSync.metaOf(record())),
        )
        assertFalse(legacyNegotiation.peerIsNewer)
        assertTrue("progress" in legacyNegotiation.commonCapabilities)
    }

    @Test
    fun syncUnknownFieldsPreservedAndLocalOnlyBlocked() {
        val remote = buildJsonObject {
            put("title", "Old")
            put("ios_widget_pin", "yes") // unknown to Android
            put("rating", "8")
        }
        val local = buildJsonObject { put("title", "New") }
        val merged = CrossPlatformSync.mergePreservingUnknown(
            local, remote, knownKeys = setOf("title", "rating"),
        )
        assertEquals("\"New\"", merged["title"].toString())
        assertEquals("\"yes\"", merged["ios_widget_pin"].toString())
        // Known-but-absent locally = deliberate delete, not kept.
        assertFalse(merged.containsKey("rating"))

        assertTrue(CrossPlatformSync.isSyncableCollection("favorites"))
        assertFalse(CrossPlatformSync.isSyncableCollection("downloads"))
        assertFalse(CrossPlatformSync.isSyncableCollection("recordings"))
        assertTrue(
            CrossPlatformSync.containsLocalOnlyField(
                CrossPlatformSync.dataOf("portal_mac" to "AA:BB"),
            ),
        )
        assertTrue(
            CrossPlatformSync.containsLocalOnlyField(
                CrossPlatformSync.dataOf("stream_url" to "http://x"),
            ),
        )
        assertFalse(
            CrossPlatformSync.containsLocalOnlyField(
                CrossPlatformSync.dataOf("title" to "Film"),
            ),
        )
    }

    @Test
    fun syncWinnerIsDeterministic() {
        val older = record(updatedAt = "2026-12-22T09:00:00.000Z")
        val newer = record(updatedAt = "2026-12-22T10:00:00.000Z")
        assertEquals(newer, CrossPlatformSync.winner(older, newer))
        assertEquals(newer, CrossPlatformSync.winner(newer, older))
        // Exact tie: larger deviceId wins on every platform.
        val tieA = record(deviceId = "device-a")
        val tieB = record(deviceId = "device-b")
        assertEquals(tieB, CrossPlatformSync.winner(tieA, tieB))
        assertEquals(tieB, CrossPlatformSync.winner(tieB, tieA))
        // Same instant + device: tombstone beats the edit.
        val edit = record(deleted = false)
        val tombstone = record(deleted = true)
        assertEquals(tombstone, CrossPlatformSync.winner(edit, tombstone))
        assertEquals(tombstone, CrossPlatformSync.winner(tombstone, edit))
    }
}
