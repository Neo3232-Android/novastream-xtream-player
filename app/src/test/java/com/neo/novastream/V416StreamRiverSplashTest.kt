package com.neo.novastream

import com.neo.novastream.ui.SplashGate
import com.neo.novastream.ui.StreamRiverSplash
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * M Liquid Silk splash + Mohammed's logic exact: Home ready
 * -> no splash at all; Home not ready -> splash, full sting
 * (~1.45s wordmark) + hold + gentle dissolve, never cut.
 */
class V416StreamRiverSplashTest {

    private fun next(
        phase: SplashGate.Phase,
        sinceStartMs: Long = 0L,
        splashElapsedMs: Long? = null,
        dissolveElapsedMs: Long? = null,
        destinationReady: Boolean = false,
        gateDeadlineMs: Long? = null,
        superseded: Boolean = false,
        reduceMotion: Boolean = false,
    ) = SplashGate.nextPhase(
        phase, sinceStartMs, splashElapsedMs,
        dissolveElapsedMs, destinationReady, gateDeadlineMs,
        superseded, reduceMotion,
    )

    @Test
    fun splashOnlyWhenHomeNotReadyAndStingCompletes() {
        // The exact gate Screens.kt drives every 16ms tick.
        assertEquals(
            SplashGate.Phase.DECIDING,
            SplashGate.nextPhase(
                SplashGate.Phase.DECIDING, 0L, null, null,
                destinationReady = false,
                gateDeadlineMs = null,
                superseded = false, reduceMotion = false,
            ),
        )
        // Home ready inside the decide grace: no splash ever,
        // even at the last grace millisecond.
        assertEquals(
            SplashGate.Phase.NO_SPLASH,
            next(
                SplashGate.Phase.DECIDING,
                sinceStartMs = 40L,
                destinationReady = true,
            ),
        )
        assertEquals(
            SplashGate.Phase.NO_SPLASH,
            next(
                SplashGate.Phase.DECIDING,
                sinceStartMs = SplashGate.DECIDE_GRACE_MS - 1,
                destinationReady = true,
            ),
        )
        // Not ready when grace expires: splash shows.
        assertEquals(
            SplashGate.Phase.DECIDING,
            next(
                SplashGate.Phase.DECIDING,
                sinceStartMs = SplashGate.DECIDE_GRACE_MS - 1,
            ),
        )
        assertEquals(
            SplashGate.Phase.SPLASH,
            next(
                SplashGate.Phase.DECIDING,
                sinceStartMs = SplashGate.DECIDE_GRACE_MS,
            ),
        )
        // Home readies 100ms into the sting: NEVER a
        // mini-second cut — sting + hold still complete.
        for (elapsed in listOf(100L, 700L, 1_449L, 1_699L)) {
            assertEquals(
                "splash cut at ${elapsed}ms",
                SplashGate.Phase.SPLASH,
                next(
                    SplashGate.Phase.SPLASH,
                    sinceStartMs = 300L + elapsed,
                    splashElapsedMs = elapsed,
                    destinationReady = true,
                ),
            )
        }
        // Hold complete + Home ready: gentle dissolve starts.
        assertEquals(
            SplashGate.Phase.DISSOLVING,
            next(
                SplashGate.Phase.SPLASH,
                sinceStartMs = 300L +
                    StreamRiverSplash.HOLD_END_MS,
                splashElapsedMs = StreamRiverSplash.HOLD_END_MS,
                destinationReady = true,
            ),
        )
        // Dissolve runs its full course before removal.
        assertEquals(
            SplashGate.Phase.DISSOLVING,
            next(
                SplashGate.Phase.DISSOLVING,
                dissolveElapsedMs =
                    StreamRiverSplash.DISSOLVE_MS - 1,
            ),
        )
        assertEquals(
            SplashGate.Phase.DONE,
            next(
                SplashGate.Phase.DISSOLVING,
                dissolveElapsedMs =
                    StreamRiverSplash.DISSOLVE_MS,
            ),
        )
        // Wordmark lands by ~1.45s, hold after it, dissolve
        // after the hold — preview M timing.
        assertTrue(StreamRiverSplash.STING_MS in 1_400L..1_500L)
        assertTrue(
            StreamRiverSplash.HOLD_END_MS >
                StreamRiverSplash.STING_MS,
        )
        assertTrue(StreamRiverSplash.DISSOLVE_MS >= 400L)
    }

    @Test
    fun gateTimeoutNeverRevealsProperFeaturedEarly() {
        // Home composed at 300ms; proper-art wait is 2.5s, so
        // the gate deadline must land after it — a blind
        // startup timer revealed wrong/low art first.
        val homeComposedAt = 300L
        val deadline = homeComposedAt +
            SplashGate.FEATURED_GATE_TIMEOUT_MS
        assertTrue(SplashGate.FEATURED_GATE_TIMEOUT_MS > 2_500L)
        // Sting long done but Featured gate not ready and
        // deadline not reached: splash holds, no early reveal.
        assertEquals(
            SplashGate.Phase.SPLASH,
            next(
                SplashGate.Phase.SPLASH,
                sinceStartMs = deadline - 1,
                splashElapsedMs = deadline - 1 - 300L,
                destinationReady = false,
                gateDeadlineMs = deadline,
            ),
        )
        // Deadline reached: bounded reveal, never stuck.
        assertEquals(
            SplashGate.Phase.DISSOLVING,
            next(
                SplashGate.Phase.SPLASH,
                sinceStartMs = deadline,
                splashElapsedMs = deadline - 300L,
                destinationReady = false,
                gateDeadlineMs = deadline,
            ),
        )
        // No Home composed yet (catalog still loading): no
        // deadline exists, splash holds with flowing light.
        assertEquals(
            SplashGate.Phase.SPLASH,
            next(
                SplashGate.Phase.SPLASH,
                sinceStartMs = 30_000L,
                splashElapsedMs = 29_700L,
                destinationReady = false,
                gateDeadlineMs = null,
            ),
        )
        // Player/detail superseding startup ends the splash
        // immediately (resume-last-live is never covered).
        assertEquals(
            SplashGate.Phase.DONE,
            next(
                SplashGate.Phase.SPLASH,
                splashElapsedMs = 100L,
                superseded = true,
            ),
        )
        // Reduce motion: static final frame, no sting wait,
        // reveal as soon as Home is ready.
        assertEquals(
            SplashGate.Phase.DISSOLVING,
            next(
                SplashGate.Phase.SPLASH,
                splashElapsedMs = 0L,
                destinationReady = true,
                reduceMotion = true,
            ),
        )
    }

    @Test
    fun liquidSilkTimingMatchesPreviewM() {
        // Front pours down 0.02s..1.08s, monotonic.
        assertTrue(StreamRiverSplash.flowAt(0f) < 0f)
        assertTrue(StreamRiverSplash.flowAt(1.08f) >= 1f)
        var prev = StreamRiverSplash.flowAt(0f)
        for (i in 1..200) {
            val f = StreamRiverSplash.flowAt(i / 100f)
            assertTrue("front monotonic at $i", f >= prev)
            prev = f
        }
        // Logo ignites only as the current reaches it.
        assertEquals(0f, StreamRiverSplash.igniteAt(0.42f), 0.001f)
        assertTrue(StreamRiverSplash.flowAt(0.42f) > 0.2f)
        assertEquals(1f, StreamRiverSplash.igniteAt(1.12f), 0.001f)
        assertEquals(
            1f, StreamRiverSplash.logoAlphaAt(0.95f), 0.001f,
        )
        // Wordmark rises after ignition, lands at 1.45s.
        assertEquals(0f, StreamRiverSplash.textAt(1.02f), 0.001f)
        assertTrue(StreamRiverSplash.igniteAt(1.02f) > 0.8f)
        assertEquals(1f, StreamRiverSplash.textAt(1.45f), 0.001f)
        // Current crosses screen centre exactly at the logo
        // (u=0.40), and bends away above/below like preview M.
        val w = 466f
        val atLogo = StreamRiverSplash.centreXAt(0.40f, 1f, w)
        assertTrue(
            "centre at logo: $atLogo",
            kotlin.math.abs(atLogo - w / 2f) < w * 0.03f,
        )
        assertTrue(
            StreamRiverSplash.centreXAt(0f, 1f, w) < w / 2f,
        )
        assertTrue(
            StreamRiverSplash.centreXAt(1f, 1f, w) > w / 2f,
        )
        // Logo upper-centre, wordmark lower, preview proportions.
        assertTrue(StreamRiverSplash.LOGO_CY in 0.35f..0.45f)
        assertTrue(StreamRiverSplash.LOGO_SIZE_W in 0.5f..0.65f)
        assertTrue(StreamRiverSplash.WORDMARK_CY in 0.75f..0.85f)
    }
}
