package com.neo.novastream

import com.neo.novastream.data.ArtPrefetch
import com.neo.novastream.data.BackgroundWorkGate
import com.neo.novastream.data.BrowseSnapshotLogic
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.DegradationTiers
import com.neo.novastream.data.Discovery
import com.neo.novastream.data.PerformanceEngine
import com.neo.novastream.data.StartupChoreographer
import com.neo.novastream.data.StreamItem
import com.neo.novastream.data.TitleCardStyle
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Performance Engine coordinator (v1.2.380): fault isolation,
 *  circuit breaker, watchdog, backpressure, cache integrity,
 *  benchmark gate. */
class PerformanceEngineTest {

    @Before
    fun reset() = PerformanceEngine.resetForTest()

    @Test
    fun `completed run returns value and diagnostics`() = runBlocking {
        val outcome = PerformanceEngine.run(
            PerformanceEngine.Lane.DISCOVERY,
        ) { 42 }
        assertEquals(
            PerformanceEngine.Outcome.Completed(42), outcome,
        )
        assertEquals(
            1L,
            PerformanceEngine.diagnostics()
                .getValue(PerformanceEngine.Lane.DISCOVERY).succeeded,
        )
    }

    @Test
    fun `failure is isolated and breaker opens after threshold`() =
        runBlocking {
            repeat(PerformanceEngine.BREAKER_FAILURE_THRESHOLD) {
                val outcome = PerformanceEngine.run(
                    PerformanceEngine.Lane.COLOUR,
                ) { throw IllegalStateException("boom") }
                assertTrue(
                    outcome is PerformanceEngine.Outcome.Failed,
                )
            }
            val rejected = PerformanceEngine.run(
                PerformanceEngine.Lane.COLOUR,
            ) { 1 }
            assertEquals(
                PerformanceEngine.Outcome.RejectedBreakerOpen,
                rejected,
            )
            assertEquals(
                1L,
                PerformanceEngine.diagnostics()
                    .getValue(PerformanceEngine.Lane.COLOUR)
                    .breakerOpens,
            )
        }

    @Test
    fun `watchdog times out a hung task`() = runBlocking {
        val outcome = PerformanceEngine.run(
            PerformanceEngine.Lane.EFFECTS,
            watchdogMs = 50L,
        ) {
            delay(5_000)
            1
        }
        assertEquals(
            PerformanceEngine.Outcome.WatchdogTimeout, outcome,
        )
    }

    @Test
    fun `backpressure rejects beyond lane bound`() = runBlocking {
        val first = async {
            PerformanceEngine.run(
                PerformanceEngine.Lane.DISCOVERY,
            ) {
                delay(300)
                1
            }
        }
        delay(50)
        val second = PerformanceEngine.run(
            PerformanceEngine.Lane.DISCOVERY,
        ) { 2 }
        assertEquals(
            PerformanceEngine.Outcome.RejectedBackpressure,
            second,
        )
        assertEquals(
            PerformanceEngine.Outcome.Completed(1), first.await(),
        )
    }

    @Test
    fun `breaker policy and cache integrity and benchmark gate`() {
        assertTrue(PerformanceEngine.breakerAllows(100, 0, false))
        assertFalse(PerformanceEngine.breakerAllows(100, 200, false))
        assertFalse(PerformanceEngine.breakerAllows(300, 200, true))
        val bytes = "catalog".toByteArray()
        val sum = PerformanceEngine.checksum(bytes)
        assertTrue(PerformanceEngine.cacheIntact(bytes, sum))
        assertFalse(
            PerformanceEngine.cacheIntact(
                "tampered".toByteArray(), sum,
            ),
        )
        assertFalse(PerformanceEngine.cacheIntact(ByteArray(0), sum))
        assertTrue(
            PerformanceEngine.benchmarkPasses(
                listOf(10, 12, 11, 90), budgetMs = 20,
            ),
        )
        assertFalse(
            PerformanceEngine.benchmarkPasses(
                listOf(30, 40, 50), budgetMs = 20,
            ),
        )
        assertFalse(
            PerformanceEngine.benchmarkPasses(emptyList(), 20),
        )
    }

    @Test
    fun `degradation tiers are explicit and ordered`() {
        assertEquals(
            DegradationTiers.BrowseTier.VERIFIED,
            DegradationTiers.browseTier(true, true),
        )
        assertEquals(
            DegradationTiers.BrowseTier.STALE_PAINT,
            DegradationTiers.browseTier(true, false),
        )
        assertEquals(
            DegradationTiers.BrowseTier.RECOMPUTE,
            DegradationTiers.browseTier(false, true),
        )
        // IMDb always priority; TMDB backup only.
        assertEquals(
            DegradationTiers.RatingTier.IMDB,
            DegradationTiers.ratingTier(true, true),
        )
        assertEquals(
            DegradationTiers.RatingTier.TMDB_BACKUP,
            DegradationTiers.ratingTier(false, true),
        )
        assertEquals(
            DegradationTiers.RatingTier.UNRESOLVED,
            DegradationTiers.ratingTier(false, false),
        )
        // Accent default / Classic do zero colour work.
        assertFalse(
            DegradationTiers.needsColourPrecompute(
                DegradationTiers.cardColourTier(
                    TitleCardStyle.ACCENT,
                ),
            ),
        )
        assertFalse(
            DegradationTiers.needsColourPrecompute(
                DegradationTiers.cardColourTier(
                    TitleCardStyle.CLASSIC,
                ),
            ),
        )
        assertTrue(
            DegradationTiers.needsColourPrecompute(
                DegradationTiers.cardColourTier(
                    TitleCardStyle.ART_COLOUR,
                ),
            ),
        )
    }

    @Test
    fun `recording and effects observe admission feeds breaker`() {
        // Observe-only: admission is counted, caller proceeds
        // regardless (exact alarms are never delayed/refused).
        assertTrue(
            PerformanceEngine.noteAdmission(
                PerformanceEngine.Lane.RECORDING,
            ),
        )
        PerformanceEngine.noteOutcome(
            PerformanceEngine.Lane.RECORDING, success = true,
        )
        val recording = PerformanceEngine.diagnostics()
            .getValue(PerformanceEngine.Lane.RECORDING)
        assertEquals(1L, recording.admitted)
        assertEquals(1L, recording.succeeded)
        // Effects failures open the effects breaker; ambient
        // fallback generation is then refused until cooldown.
        repeat(PerformanceEngine.BREAKER_FAILURE_THRESHOLD) {
            PerformanceEngine.noteOutcome(
                PerformanceEngine.Lane.EFFECTS, success = false,
            )
        }
        assertFalse(
            PerformanceEngine.admit(
                PerformanceEngine.Lane.EFFECTS,
                ignoreScroll = true,
            ),
        )
        // Other lanes are fault-isolated from effects.
        assertTrue(
            PerformanceEngine.noteAdmission(
                PerformanceEngine.Lane.RECORDING,
            ),
        )
    }

    @Test
    fun `jank counters attribute by screen and scrolling`() {
        PerformanceEngine.noteJankFrame(
            isJank = false, states = mapOf("screen" to "home"),
        )
        PerformanceEngine.noteJankFrame(
            isJank = true,
            states = mapOf(
                "screen" to "vod", "scrolling" to "true",
            ),
        )
        PerformanceEngine.noteJankFrame(
            isJank = true, states = mapOf("screen" to "vod"),
        )
        PerformanceEngine.noteCacheHeal()
        PerformanceEngine.notePhase("home_phase_a_top_card", 42)
        val line = PerformanceEngine.diagnosticsLine()
        assertTrue(line, line.indexOf("janky=2") >= 0)
        assertTrue(line, line.indexOf("scrolling=1") >= 0)
        assertTrue(line, line.indexOf("vod=2") >= 0)
        assertTrue(line, line.indexOf("cacheHeals=1") >= 0)
        assertTrue(
            line,
            line.contains("home_phase_a_top_card=42ms"),
        )
    }

    @Test
    fun `benchmark gate measures the real browse seed path`() {
        // Real path, not synthetic samples: fingerprint +
        // resolve + checksum-verify a 32k prepared snapshot
        // (the cold-launch seed/verify Mohammed feels).
        val items = (1..32_753).map { id ->
            StreamItem(
                id = id.toString(),
                name = "Movie $id 2024",
                icon = "https://img.example/$id.jpg",
                categoryId = "${id % 40}",
                type = ContentType.VOD,
                added = 1_700_000_000L + id,
            )
        }
        val snapshot = BrowseSnapshotLogic.fromResult(
            keyHash = "bench",
            type = ContentType.VOD,
            catalogFetchedAt = 1L,
            catalogFingerprint = BrowseSnapshotLogic.fingerprint(
                ContentType.VOD, items, emptyList(),
            ),
            result = Discovery.BrowseResult(
                items = items,
                versionCounts = emptyMap(),
                totalVersions = items.size,
            ),
            categoryCounts = emptyMap(),
        )!!
        val encoded = BrowseSnapshotLogic.encode(snapshot)
        fun seedPathMs(): Long {
            val startNs = System.nanoTime()
            BrowseSnapshotLogic.fingerprint(
                ContentType.VOD, items, emptyList(),
            )
            val decoded = BrowseSnapshotLogic.decode(encoded)!!
            BrowseSnapshotLogic.resolve(decoded, items)
            return (System.nanoTime() - startNs) / 1_000_000
        }
        seedPathMs() // warm up JIT/caches
        val samples = List(5) { seedPathMs() }
        println("browse seed path samples ms: $samples")
        assertTrue(
            "seed path samples $samples over budget",
            PerformanceEngine.benchmarkPasses(
                samples, budgetMs = 500,
            ),
        )
    }

    // v1.2.385 enforcement: coordinator must actually hold
    // background work, not only count jank afterwards.
    @Test
    fun `critical section blocks non-urgent admission and gate`() {
        assertTrue(
            PerformanceEngine.admit(
                PerformanceEngine.Lane.PREFETCH,
            ),
        )
        PerformanceEngine.beginCritical()
        try {
            assertFalse(
                PerformanceEngine.admit(
                    PerformanceEngine.Lane.PREFETCH,
                ),
            )
            assertFalse(
                PerformanceEngine.admit(
                    PerformanceEngine.Lane.DISCOVERY,
                ),
            )
            assertFalse(BackgroundWorkGate.canRunNow())
            // Urgent/tapped work and recording observe-only
            // admission are never blocked.
            assertTrue(
                PerformanceEngine.admit(
                    PerformanceEngine.Lane.URGENT,
                ),
            )
            assertTrue(
                PerformanceEngine.noteAdmission(
                    PerformanceEngine.Lane.RECORDING,
                ),
            )
        } finally {
            PerformanceEngine.endCritical()
        }
        assertTrue(BackgroundWorkGate.canRunNow())
    }

    @Test
    fun `janky window degrades admission then policy expires`() {
        assertFalse(PerformanceEngine.shouldDegrade(119, 119))
        assertFalse(PerformanceEngine.shouldDegrade(120, 11))
        assertTrue(PerformanceEngine.shouldDegrade(120, 12))
        repeat(PerformanceEngine.JANK_WINDOW_FRAMES) { i ->
            PerformanceEngine.noteJankFrame(
                isJank = i < 20,
                states = mapOf("screen" to "home"),
            )
        }
        assertTrue(PerformanceEngine.isDegraded())
        assertFalse(
            PerformanceEngine.admit(
                PerformanceEngine.Lane.PREFETCH,
            ),
        )
        assertFalse(BackgroundWorkGate.canRunNow())
        // Expiry is time-based, no polling herd needed.
        val after = System.currentTimeMillis() +
            PerformanceEngine.DEGRADED_COOLDOWN_MS + 1
        assertFalse(PerformanceEngine.isDegraded(after))
        assertTrue(
            PerformanceEngine.admit(
                PerformanceEngine.Lane.PREFETCH,
                nowMs = after,
            ),
        )
    }

    @Test
    fun `run defers non-urgent work during critical section`() =
        runBlocking {
            PerformanceEngine.beginCritical()
            val started = java.util.concurrent.atomic
                .AtomicBoolean(false)
            val job = async {
                PerformanceEngine.run(
                    PerformanceEngine.Lane.DISCOVERY,
                ) {
                    started.set(true)
                    7
                }
            }
            delay(200)
            assertFalse(
                "work started inside critical section",
                started.get(),
            )
            PerformanceEngine.endCritical()
            assertEquals(
                PerformanceEngine.Outcome.Completed(7),
                job.await(),
            )
            assertTrue(started.get())
        }

    // ---- Phase 3 true Performance Engine (v1.2.398) ----

    @Test
    fun jankSpikeDefersNonUrgentAndLearnsDown() {
        PerformanceEngine.setScreenBudget(
            PerformanceEngine.ScreenBudget.HOME,
        )
        assertTrue(
            PerformanceEngine.admit(
                PerformanceEngine.Lane.PREFETCH,
            ),
        )
        repeat(PerformanceEngine.JANK_WINDOW_FRAMES) { i ->
            PerformanceEngine.noteJankFrame(
                isJank = i < 30,
                states = mapOf("screen" to "home"),
            )
        }
        assertTrue(PerformanceEngine.isDegraded())
        assertFalse(
            PerformanceEngine.admit(
                PerformanceEngine.Lane.PREFETCH,
            ),
        )
        assertFalse(
            PerformanceEngine.admit(
                PerformanceEngine.Lane.SYNC,
            ),
        )
        // Urgent/tapped and recording never defer.
        assertTrue(
            PerformanceEngine.admit(
                PerformanceEngine.Lane.URGENT,
            ),
        )
        assertTrue(
            PerformanceEngine.noteAdmission(
                PerformanceEngine.Lane.RECORDING,
            ),
        )
        // Learning shrank non-urgent lanes below 1.0.
        assertTrue(
            PerformanceEngine.laneMultiplier(
                PerformanceEngine.Lane.PREFETCH,
            ) < 1.0,
        )
        assertTrue(
            PerformanceEngine.diagnostics()
                .getValue(PerformanceEngine.Lane.PREFETCH)
                .deferred >= 1,
        )
    }

    @Test
    fun playerBudgetDefersSyncButUrgentExempt() {
        PerformanceEngine.setScreenBudget(
            PerformanceEngine.ScreenBudget.PLAYER,
        )
        assertFalse(
            PerformanceEngine.admit(
                PerformanceEngine.Lane.SYNC,
            ),
        )
        assertFalse(
            PerformanceEngine.admit(
                PerformanceEngine.Lane.TRAILER,
            ),
        )
        assertFalse(
            PerformanceEngine.admit(
                PerformanceEngine.Lane.METADATA,
            ),
        )
        assertTrue(
            PerformanceEngine.admit(
                PerformanceEngine.Lane.URGENT,
            ),
        )
        // Explicit Sync now is counted urgent, not bypass.
        PerformanceEngine.noteUrgent(
            PerformanceEngine.Lane.SYNC,
        )
        val sync = PerformanceEngine.diagnostics()
            .getValue(PerformanceEngine.Lane.SYNC)
        assertEquals(1L, sync.urgent)
        assertEquals(0L, sync.bypassed)
    }

    @Test
    fun scrollDefersArtAndColourButNotEffects() {
        assertFalse(
            PerformanceEngine.budgetAllows(
                PerformanceEngine.Lane.PREFETCH,
                PerformanceEngine.ScreenBudget.BROWSE,
                scrolling = true, playback = false,
                critical = false, degraded = false,
            ),
        )
        assertFalse(
            PerformanceEngine.budgetAllows(
                PerformanceEngine.Lane.COLOUR,
                PerformanceEngine.ScreenBudget.HOME,
                scrolling = true, playback = false,
                critical = false, degraded = false,
            ),
        )
        // Featured/ambient effect never dims mid-fling.
        assertTrue(
            PerformanceEngine.budgetAllows(
                PerformanceEngine.Lane.EFFECTS,
                PerformanceEngine.ScreenBudget.HOME,
                scrolling = true, playback = false,
                critical = false, degraded = false,
            ),
        )
    }

    @Test
    fun seeAllStrictDefersDiscoveryAllowsPrefetchAndEffects() {
        PerformanceEngine.setScreenBudget(
            PerformanceEngine.ScreenBudget.SEE_ALL,
        )
        assertFalse(
            PerformanceEngine.admit(
                PerformanceEngine.Lane.DISCOVERY,
            ),
        )
        assertFalse(
            PerformanceEngine.admit(
                PerformanceEngine.Lane.CATALOG,
            ),
        )
        assertFalse(
            PerformanceEngine.admit(
                PerformanceEngine.Lane.COLOUR,
            ),
        )
        // Grid ratings/art + Featured effect stay admitted.
        assertTrue(
            PerformanceEngine.admit(
                PerformanceEngine.Lane.PREFETCH,
            ),
        )
        assertTrue(
            PerformanceEngine.admit(
                PerformanceEngine.Lane.EFFECTS,
            ),
        )
    }

    @Test
    fun learningClampAndRecovery() {
        var m = 1.0
        repeat(20) { m = PerformanceEngine.learnDown(m) }
        assertEquals(
            PerformanceEngine.MULTIPLIER_MIN, m, 0.0001,
        )
        repeat(100) { m = PerformanceEngine.learnRecover(m) }
        assertEquals(
            PerformanceEngine.MULTIPLIER_MAX, m, 0.0001,
        )
        // Learned shrink reduces PREFETCH concurrency 2 -> 1,
        // never to zero (work cannot strand).
        assertEquals(
            2,
            PerformanceEngine.effectiveConcurrency(
                PerformanceEngine.Lane.PREFETCH, 1.0,
            ),
        )
        assertEquals(
            1,
            PerformanceEngine.effectiveConcurrency(
                PerformanceEngine.Lane.PREFETCH, 0.25,
            ),
        )
        assertEquals(
            1,
            PerformanceEngine.effectiveConcurrency(
                PerformanceEngine.Lane.DISCOVERY, 0.25,
            ),
        )
    }

    @Test
    fun bypassCounterAndDiagnosticsLine() = runBlocking {
        PerformanceEngine.noteBypass(
            PerformanceEngine.Lane.CATALOG,
        )
        val job = async {
            PerformanceEngine.run(
                PerformanceEngine.Lane.METADATA,
            ) {
                delay(5_000)
                1
            }
        }
        delay(50)
        job.cancel()
        runCatching { job.await() }
        val line = PerformanceEngine.diagnosticsLine()
        assertTrue(line, line.indexOf("bypassed=1") >= 0)
        assertTrue(line, line.indexOf("cancelled=1") >= 0)
        assertTrue(line, line.indexOf("admitted=") >= 0)
        assertTrue(line, line.indexOf("deferred=") >= 0)
        assertTrue(line, line.indexOf("urgent=") >= 0)
        assertTrue(line, line.indexOf("screen=") >= 0)
    }

    @Test
    fun settingsIdleDrainsLightLanesDuringDegraded() {
        assertTrue(
            PerformanceEngine.budgetAllows(
                PerformanceEngine.Lane.PREFETCH,
                PerformanceEngine.ScreenBudget.SETTINGS,
                scrolling = false, playback = false,
                critical = false, degraded = true,
            ),
        )
        assertFalse(
            PerformanceEngine.budgetAllows(
                PerformanceEngine.Lane.CATALOG,
                PerformanceEngine.ScreenBudget.SETTINGS,
                scrolling = false, playback = false,
                critical = false, degraded = true,
            ),
        )
        assertFalse(
            PerformanceEngine.budgetAllows(
                PerformanceEngine.Lane.PREFETCH,
                PerformanceEngine.ScreenBudget.HOME,
                scrolling = false, playback = false,
                critical = false, degraded = true,
            ),
        )
        // Thermal/metered environment budgets.
        assertFalse(
            PerformanceEngine.budgetAllows(
                PerformanceEngine.Lane.TRAILER,
                PerformanceEngine.ScreenBudget.OTHER,
                scrolling = false, playback = false,
                critical = false, degraded = false,
                meteredNetwork = true,
            ),
        )
        assertFalse(
            PerformanceEngine.budgetAllows(
                PerformanceEngine.Lane.DISCOVERY,
                PerformanceEngine.ScreenBudget.OTHER,
                scrolling = false, playback = false,
                critical = false, degraded = false,
                thermalSevere = true,
            ),
        )
    }

    // ---- Core hardening: leases / learning / bypass /
    // signal wakeup / cooperative drain ----

    @Test
    fun leaseBoundsConcurrencyAndRecordsOutcome() {
        val lane = PerformanceEngine.Lane.PREFETCH // max 2
        val first = PerformanceEngine.tryAcquireLease(
            lane, label = "art",
        )
        val second = PerformanceEngine.tryAcquireLease(lane)
        assertTrue(first != null && second != null)
        // Third concurrent holder is refused: admit-only
        // lanes used to run this work unbounded.
        assertEquals(
            null, PerformanceEngine.tryAcquireLease(lane),
        )
        var diag = PerformanceEngine.diagnostics().getValue(lane)
        assertEquals(2, diag.inFlight)
        assertEquals(2, diag.activeLeases)
        assertEquals(2L, diag.admitted)
        assertTrue(diag.rejectedBackpressure >= 1)
        first!!.close(success = true)
        // Slot freed: a new lease fits again.
        val third = PerformanceEngine.tryAcquireLease(lane)
        assertTrue(third != null)
        second!!.close(success = true)
        third!!.close(success = true)
        // Double close is ignored, not double-counted.
        third.close(success = true)
        diag = PerformanceEngine.diagnostics().getValue(lane)
        assertEquals(0, diag.inFlight)
        assertEquals(3L, diag.succeeded)
    }

    @Test
    fun leaseFailureOpensBreakerAndWatchdogIsRecorded() =
        runBlocking {
            val lane = PerformanceEngine.Lane.COLOUR
            repeat(PerformanceEngine.BREAKER_FAILURE_THRESHOLD) {
                val lease = PerformanceEngine.tryAcquireLease(lane)
                assertTrue(lease != null)
                lease!!.close(success = false)
            }
            assertEquals(
                null, PerformanceEngine.tryAcquireLease(lane),
            )
            assertFalse(PerformanceEngine.admit(lane))
            assertEquals(
                1L,
                PerformanceEngine.diagnostics()
                    .getValue(lane).breakerOpens,
            )
            // Watchdog-exceeded close records a timeout,
            // not a success, even when work finished.
            val slow = PerformanceEngine.tryAcquireLease(
                PerformanceEngine.Lane.EFFECTS, watchdogMs = 1L,
            )!!
            delay(30)
            assertTrue(slow.watchdogExceeded)
            slow.close(success = true)
            val effects = PerformanceEngine.diagnostics()
                .getValue(PerformanceEngine.Lane.EFFECTS)
            assertEquals(1L, effects.watchdogTimeouts)
            assertEquals(0L, effects.succeeded)
        }

    @Test
    fun leaseRespectsPlayerBudgetButUrgentExempt() {
        PerformanceEngine.setScreenBudget(
            PerformanceEngine.ScreenBudget.PLAYER,
        )
        assertEquals(
            null,
            PerformanceEngine.tryAcquireLease(
                PerformanceEngine.Lane.SYNC,
            ),
        )
        val urgent = PerformanceEngine.tryAcquireLease(
            PerformanceEngine.Lane.URGENT,
        )
        assertTrue(urgent != null)
        urgent!!.close(success = true)
        val recording = PerformanceEngine.tryAcquireLease(
            PerformanceEngine.Lane.RECORDING,
        )
        assertTrue(recording != null)
        recording!!.close(success = true)
    }

    @Test
    fun learnedAllowsAndFloorConcurrency() {
        // Floor: 2 * 0.7 is really 1 concurrent, not 2.
        assertEquals(
            1,
            PerformanceEngine.effectiveConcurrency(
                PerformanceEngine.Lane.PREFETCH, 0.7,
            ),
        )
        assertEquals(
            2,
            PerformanceEngine.effectiveConcurrency(
                PerformanceEngine.Lane.PREFETCH, 1.0,
            ),
        )
        val home = PerformanceEngine.ScreenBudget.HOME
        val settings = PerformanceEngine.ScreenBudget.SETTINGS
        // Above threshold: no learned deferral.
        assertTrue(
            PerformanceEngine.learnedAllows(
                PerformanceEngine.Lane.COLOUR, home, 0.7,
            ),
        )
        // Below threshold on a strict screen: heavy lanes
        // defer, light lanes + effects still run.
        assertFalse(
            PerformanceEngine.learnedAllows(
                PerformanceEngine.Lane.COLOUR, home, 0.49,
            ),
        )
        assertFalse(
            PerformanceEngine.learnedAllows(
                PerformanceEngine.Lane.SYNC, home, 0.49,
            ),
        )
        assertTrue(
            PerformanceEngine.learnedAllows(
                PerformanceEngine.Lane.PREFETCH, home, 0.49,
            ),
        )
        assertTrue(
            PerformanceEngine.learnedAllows(
                PerformanceEngine.Lane.EFFECTS, home, 0.49,
            ),
        )
        // Idle screens drain learned work (never stranded),
        // urgent/recording always exempt.
        assertTrue(
            PerformanceEngine.learnedAllows(
                PerformanceEngine.Lane.COLOUR, settings, 0.49,
            ),
        )
        assertTrue(
            PerformanceEngine.learnedAllows(
                PerformanceEngine.Lane.URGENT, home, 0.25,
            ),
        )
        // And admit() actually applies it.
        PerformanceEngine.installLearningStore(
            load = {
                mapOf(
                    PerformanceEngine.Lane.COLOUR to 0.49,
                    PerformanceEngine.Lane.PREFETCH to 0.49,
                )
            },
            save = {},
        )
        assertFalse(
            PerformanceEngine.admit(
                PerformanceEngine.Lane.COLOUR,
            ),
        )
        assertTrue(
            PerformanceEngine.admit(
                PerformanceEngine.Lane.PREFETCH,
            ),
        )
        PerformanceEngine.setScreenBudget(settings)
        assertTrue(
            PerformanceEngine.admit(
                PerformanceEngine.Lane.COLOUR,
            ),
        )
    }

    @Test
    fun learningPersistenceRoundtripViaFakeStore() {
        var saved: Map<PerformanceEngine.Lane, Double> =
            emptyMap()
        var saves = 0
        PerformanceEngine.installLearningStore(
            load = { emptyMap() },
            save = { saved = it; saves++ },
        )
        // Clean window at multiplier 1.0 changes nothing:
        // no save (change-throttled, never per frame).
        repeat(PerformanceEngine.JANK_WINDOW_FRAMES) {
            PerformanceEngine.noteJankFrame(
                isJank = false,
                states = mapOf("screen" to "home"),
            )
        }
        assertEquals(0, saves)
        // Janky window learns down and persists once.
        repeat(PerformanceEngine.JANK_WINDOW_FRAMES) { i ->
            PerformanceEngine.noteJankFrame(
                isJank = i < 30,
                states = mapOf("screen" to "home"),
            )
        }
        assertEquals(1, saves)
        assertEquals(
            0.7,
            saved.getValue(PerformanceEngine.Lane.PREFETCH),
            0.0001,
        )
        // Process-death roundtrip: a fresh engine state
        // reloads the learned multipliers instead of 1.0.
        PerformanceEngine.resetForTest()
        PerformanceEngine.installLearningStore(
            load = { saved },
            save = {},
        )
        assertEquals(
            0.7,
            PerformanceEngine.laneMultiplier(
                PerformanceEngine.Lane.PREFETCH,
            ),
            0.0001,
        )
    }

    @Test
    fun bypassRegistrationAndHeartbeatAudit() {
        val unrouted = PerformanceEngine.registerBackgroundWork(
            PerformanceEngine.Lane.CATALOG,
            routed = false, label = "legacy-index",
        )
        var diag = PerformanceEngine.diagnostics()
            .getValue(PerformanceEngine.Lane.CATALOG)
        assertEquals(1L, diag.bypassed)
        assertEquals(1, diag.activeUnrouted)
        unrouted.close()
        diag = PerformanceEngine.diagnostics()
            .getValue(PerformanceEngine.Lane.CATALOG)
        assertEquals(0, diag.activeUnrouted)
        assertEquals(1L, diag.bypassed) // cumulative

        // Declared routed but never attaches a lease: the
        // heartbeat audit flags it after the grace window.
        val now = System.currentTimeMillis()
        val routed = PerformanceEngine.registerBackgroundWork(
            PerformanceEngine.Lane.SYNC,
            routed = true, label = "sync-pass", nowMs = now,
        )
        assertEquals(
            0,
            PerformanceEngine.heartbeatAudit(nowMs = now)
                .getValue(PerformanceEngine.Lane.SYNC),
        )
        assertEquals(
            1,
            PerformanceEngine.heartbeatAudit(
                nowMs = now +
                    PerformanceEngine.HEARTBEAT_GRACE_MS + 1,
            ).getValue(PerformanceEngine.Lane.SYNC),
        )
        val lease = PerformanceEngine.tryAcquireLease(
            PerformanceEngine.Lane.SYNC, label = "sync-pass",
        )!!
        routed.attach(lease)
        assertEquals(
            0,
            PerformanceEngine.heartbeatAudit(
                nowMs = now +
                    PerformanceEngine.HEARTBEAT_GRACE_MS + 1,
            ).getValue(PerformanceEngine.Lane.SYNC),
        )
        lease.close(success = true)
        routed.close()
    }

    @Test
    fun awaitAdmissionWakesOnSignalNotPolling() = runBlocking {
        PerformanceEngine.beginCritical()
        val job = async {
            PerformanceEngine.awaitAdmission(
                PerformanceEngine.Lane.PREFETCH,
            )
            true
        }
        delay(150)
        assertFalse(job.isCompleted)
        // One signal (critical end) releases the waiter;
        // no fixed-delay poll interval is involved.
        PerformanceEngine.endCritical()
        assertTrue(withTimeout(5_000) { job.await() })
    }

    @Test
    fun checkpointYieldsWhenDegradedThenResumes() =
        runBlocking {
            val lane = PerformanceEngine.Lane.PREFETCH
            val lease = PerformanceEngine.tryAcquireLease(
                lane, label = "ratings",
            )!!
            assertFalse(PerformanceEngine.shouldYield(lane))
            repeat(PerformanceEngine.JANK_WINDOW_FRAMES) { i ->
                PerformanceEngine.noteJankFrame(
                    isJank = i < 30,
                    states = mapOf("screen" to "home"),
                )
            }
            assertTrue(PerformanceEngine.isDegraded())
            assertTrue(PerformanceEngine.shouldYield(lane))
            // In-flight work is marked draining.
            assertTrue(
                PerformanceEngine.diagnostics()
                    .getValue(lane).draining >= 1,
            )
            val job = async {
                PerformanceEngine.checkpoint(lane, lease)
                true
            }
            delay(150)
            assertFalse(job.isCompleted)
            // Settings idle drains light lanes even while
            // degraded; the budget signal wakes checkpoint.
            PerformanceEngine.setScreenBudget(
                PerformanceEngine.ScreenBudget.SETTINGS,
            )
            assertTrue(withTimeout(5_000) { job.await() })
            lease.close(success = true)
        }

    @Test
    fun checkpointThrowsWhenBreakerOpenAndEffectsScrollExempt() =
        runBlocking {
            repeat(PerformanceEngine.BREAKER_FAILURE_THRESHOLD) {
                PerformanceEngine.noteOutcome(
                    PerformanceEngine.Lane.EFFECTS,
                    success = false,
                )
            }
            var threw = false
            try {
                PerformanceEngine.checkpoint(
                    PerformanceEngine.Lane.EFFECTS,
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                threw = true
            }
            assertTrue(threw)
            // EFFECTS keeps its scroll exemption at
            // checkpoints; PREFETCH yields while scrolling.
            PerformanceEngine.resetForTest()
            BackgroundWorkGate.onScrollingChanged(true)
            try {
                assertFalse(
                    PerformanceEngine.shouldYield(
                        PerformanceEngine.Lane.EFFECTS,
                    ),
                )
                assertTrue(
                    PerformanceEngine.shouldYield(
                        PerformanceEngine.Lane.PREFETCH,
                    ),
                )
                // Urgent/recording never yield.
                assertFalse(
                    PerformanceEngine.shouldYield(
                        PerformanceEngine.Lane.URGENT,
                    ),
                )
                assertFalse(
                    PerformanceEngine.shouldYield(
                        PerformanceEngine.Lane.RECORDING,
                    ),
                )
            } finally {
                BackgroundWorkGate.onScrollingChanged(false)
                // Restore gate settle state: scroll-stop starts
                // a 2.5s settle window that would otherwise
                // leak into later tests' canRunNow asserts.
                val field = BackgroundWorkGate.javaClass
                    .getDeclaredField("lastScrollActivityMs")
                field.isAccessible = true
                (field.get(BackgroundWorkGate) as
                    java.util.concurrent.atomic.AtomicLong).set(0L)
            }
        }

    @Test
    fun withLeaseSerializesCatalogPasses() = runBlocking {
        // Post-refresh herd: heavy CATALOG passes must run
        // one at a time, second waits for first lease.
        val order = java.util.Collections.synchronizedList(
            mutableListOf<String>(),
        )
        val first = async {
            PerformanceEngine.withLease(
                PerformanceEngine.Lane.CATALOG,
                label = "test-first",
            ) {
                order += "first-start"
                delay(150)
                order += "first-end"
            }
        }
        delay(30)
        val second = async {
            PerformanceEngine.withLease(
                PerformanceEngine.Lane.CATALOG,
                label = "test-second",
            ) {
                order += "second-start"
            }
        }
        first.await(); second.await()
        assertEquals(
            listOf("first-start", "first-end", "second-start"),
            order.toList(),
        )
        assertEquals(
            2L,
            PerformanceEngine.diagnostics()
                .getValue(PerformanceEngine.Lane.CATALOG)
                .succeeded,
        )
    }

    @Test
    fun postPublishSettleBlocksBackgroundUntilWindow() {
        // Refresh-screen idle must not satisfy settle: window
        // runs from publish/exit stamp.
        val publishMs = 1_000_000L
        assertFalse(
            BackgroundWorkGate.canRun(
                nowMs = publishMs + 100,
                scrollingNow = false,
                lastScrollActivityMs = publishMs,
                posterPending = 0,
                lastPosterActivityMs = 0L,
            ),
        )
        assertTrue(
            BackgroundWorkGate.canRun(
                nowMs = publishMs +
                    BackgroundWorkGate.SETTLE_MS,
                scrollingNow = false,
                lastScrollActivityMs = publishMs,
                posterPending = 0,
                lastPosterActivityMs = 0L,
            ),
        )
        BackgroundWorkGate.noteCatalogPublished()
        try {
            assertFalse(BackgroundWorkGate.canRunNow())
        } finally {
            val field = BackgroundWorkGate.javaClass
                .getDeclaredField("lastScrollActivityMs")
            field.isAccessible = true
            (field.get(BackgroundWorkGate) as
                java.util.concurrent.atomic.AtomicLong).set(0L)
        }
    }

    @Test
    fun startupSettleRunsFromProcessStartNotEpoch() {
        // Reopen herd (v1.2.406): epoch timestamps made the
        // settle already satisfied at cold start.
        val startMs = 2_000_000L
        assertFalse(
            BackgroundWorkGate.canRun(
                nowMs = startMs + 100,
                scrollingNow = false,
                lastScrollActivityMs = startMs,
                posterPending = 0,
                lastPosterActivityMs = startMs,
            ),
        )
        assertTrue(
            BackgroundWorkGate.canRun(
                nowMs = startMs +
                    BackgroundWorkGate.SETTLE_MS,
                scrollingNow = false,
                lastScrollActivityMs = startMs,
                posterPending = 0,
                lastPosterActivityMs = startMs,
            ),
        )
    }

    @Test
    fun runWaitsStartupSettleEvenWhenImmediatelyAdmitted() =
        runBlocking {
            // Home discovery at cold start: nothing scrolling
            // yet, so admission passes at once; run() must
            // still hold the scan out of the first frames.
            BackgroundWorkGate.noteProcessStart()
            val started = java.util.concurrent.atomic
                .AtomicBoolean(false)
            val job = async {
                PerformanceEngine.run(
                    PerformanceEngine.Lane.DISCOVERY,
                    label = "test-startup-settle",
                ) {
                    started.set(true)
                }
            }
            try {
                delay(400)
                assertFalse(started.get())
                assertFalse(BackgroundWorkGate.canRunNow())
            } finally {
                job.cancel()
                // Restore epoch stamps so later tests are not
                // held by this settle window.
                val field = BackgroundWorkGate.javaClass
                    .getDeclaredField("lastScrollActivityMs")
                field.isAccessible = true
                (field.get(BackgroundWorkGate) as
                    java.util.concurrent.atomic.AtomicLong).set(0L)
                com.neo.novastream.data.PosterLoads
                    .noteActivityAt(0L)
                BackgroundWorkGate.onPosterActivity()
            }
        }

    @Test
    fun frameBudgetGatePerScreenPassFailUnproven() {
        // Forever-stutter ship criteria: strict scroll
        // screens <=2% JankStats janky, too few frames is
        // UNPROVEN never PASS.
        assertEquals(
            PerformanceEngine.FrameBudgetVerdict.UNPROVEN,
            PerformanceEngine.frameBudgetVerdict(
                PerformanceEngine.ScreenBudget.HOME,
                frames = 100, janky = 0,
            ),
        )
        assertEquals(
            PerformanceEngine.FrameBudgetVerdict.PASS,
            PerformanceEngine.frameBudgetVerdict(
                PerformanceEngine.ScreenBudget.HOME,
                frames = 1_052, janky = 8,
            ),
        )
        assertEquals(
            PerformanceEngine.FrameBudgetVerdict.FAIL,
            PerformanceEngine.frameBudgetVerdict(
                PerformanceEngine.ScreenBudget.SEE_ALL,
                frames = 1_000, janky = 50,
            ),
        )
        assertEquals(
            PerformanceEngine.FrameBudgetVerdict.PASS,
            PerformanceEngine.frameBudgetVerdict(
                PerformanceEngine.ScreenBudget.SETTINGS,
                frames = 1_000, janky = 50,
            ),
        )
        assertTrue(
            PerformanceEngine.frameBudgetLine()
                .contains("frameBudget["),
        )
    }

    @Test
    fun startupChoreographerVisibleOnlyThenWarmth() {
        assertEquals(
            StartupChoreographer.Phase.VISIBLE_ONLY,
            StartupChoreographer.phaseAt(0L),
        )
        assertEquals(
            StartupChoreographer.Phase.VISIBLE_ONLY,
            StartupChoreographer.phaseAt(
                BackgroundWorkGate.SETTLE_MS - 1,
            ),
        )
        assertEquals(
            StartupChoreographer.Phase.WARMTH,
            StartupChoreographer.phaseAt(
                BackgroundWorkGate.SETTLE_MS,
            ),
        )
        assertFalse(
            StartupChoreographer.backgroundAllowed(
                elapsedMs = 100L, urgent = false,
            ),
        )
        // Urgent tapped/visible work is never choreographed.
        assertTrue(
            StartupChoreographer.backgroundAllowed(
                elapsedMs = 100L, urgent = true,
            ),
        )
    }

    @Test
    fun scrollProtectionBlocksNewAdmissionExceptEffects() {
        BackgroundWorkGate.onScrollingChanged(true)
        try {
            for (lane in PerformanceEngine.Lane.entries) {
                val allowed = PerformanceEngine.admit(
                    lane, countDeferred = false,
                )
                when (lane) {
                    PerformanceEngine.Lane.URGENT,
                    PerformanceEngine.Lane.RECORDING,
                    PerformanceEngine.Lane.EFFECTS ->
                        assertTrue("$lane", allowed)
                    else -> assertFalse("$lane", allowed)
                }
            }
            // In-flight work checkpoints/yields to scroll.
            assertTrue(
                PerformanceEngine.shouldYield(
                    PerformanceEngine.Lane.DISCOVERY,
                ),
            )
        } finally {
            BackgroundWorkGate.onScrollingChanged(false)
            val field = BackgroundWorkGate.javaClass
                .getDeclaredField("lastScrollActivityMs")
            field.isAccessible = true
            (field.get(BackgroundWorkGate) as
                java.util.concurrent.atomic.AtomicLong).set(0L)
        }
    }

    @Test
    fun artTierSingleFlightDefersConcurrentTier() {
        assertTrue(ArtPrefetch.tryBeginTier())
        try {
            assertFalse(ArtPrefetch.tryBeginTier())
        } finally {
            ArtPrefetch.endTier()
        }
        assertTrue(ArtPrefetch.tryBeginTier())
        ArtPrefetch.endTier()
    }
}
