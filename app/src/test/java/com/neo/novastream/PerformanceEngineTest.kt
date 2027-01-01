package com.neo.novastream

import com.neo.novastream.data.BackgroundWorkGate
import com.neo.novastream.data.BrowseSnapshotLogic
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.DegradationTiers
import com.neo.novastream.data.Discovery
import com.neo.novastream.data.PerformanceEngine
import com.neo.novastream.data.StreamItem
import com.neo.novastream.data.TitleCardStyle
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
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
}
