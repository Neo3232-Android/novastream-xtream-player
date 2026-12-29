package com.neo.novastream

import androidx.compose.ui.graphics.Color
import com.neo.novastream.ui.FeaturedColorCandidate
import com.neo.novastream.ui.FeaturedPalette
import com.neo.novastream.ui.ScrollGate
import com.neo.novastream.ui.colour.ArtColorSamplingQueue
import com.neo.novastream.ui.colour.ColourEngine
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Smoothness batches 1-3 (Mohammed GT 6 stutter,
 * 2026-12-29): registration coalescing, scroll-gated
 * colour work, single per-card delivery. Exact
 * Movies/Series Delta E audit lives in
 * ColourDeltaETest (exactMovies/SeriesWindow).
 */
class ColourSmoothnessTest {
    @Before fun clear() {
        ScrollGate.setSource("colour-test", false)
        ColourEngine.clearForTest()
    }

    @After fun settle() {
        ScrollGate.setSource("colour-test", false)
    }

    private fun pool(hue: Float) = FeaturedPalette(
        primary = Color.hsl(hue, 0.72f, 0.45f),
        secondary = null,
        candidates = listOf(
            FeaturedColorCandidate(
                Color.hsl(hue, 0.72f, 0.45f), 1f,
            ),
            FeaturedColorCandidate(
                Color.hsl(
                    (hue + 140f) % 360f, 0.72f, 0.45f,
                ),
                0.8f,
            ),
        ),
    )

    private fun awaitTrue(
        timeoutMs: Long = 15_000L,
        condition: () -> Boolean,
    ) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!condition()) {
            assertTrue(
                "timed out waiting for colour work",
                System.currentTimeMillis() < deadline,
            )
            Thread.sleep(25)
        }
    }

    @Test fun registerSameGeneration100xZeroExtra() {
        val session = "browse|VOD|register100"
        val identities = (0 until 24).map { "VOD|m$it" }
        ColourEngine.registerList(session, identities, 3)
        val applied =
            ColourEngine.registrationsApplied.get()
        assertEquals(1, applied)
        // Same generation (same list reference) 100x:
        // ignored before fingerprinting, zero extra
        // registrations.
        repeat(100) {
            ColourEngine.registerList(
                session, identities, 3,
            )
        }
        assertEquals(
            applied,
            ColourEngine.registrationsApplied.get(),
        )
        assertTrue(
            ColourEngine.registrationsIgnored.get() >= 100,
        )
        // Async UI path: same source reference 100x
        // coalesces to the one registration above.
        val source = identities.toList()
        ColourEngine.registerSourceAsync(
            session, source, 3,
        ) { source }
        awaitTrue {
            ColourEngine.fingerprintOf(session)
                .isNotEmpty()
        }
        val appliedAfterAsync =
            ColourEngine.registrationsApplied.get()
        repeat(100) {
            ColourEngine.registerSourceAsync(
                session, source, 3,
            ) { source }
        }
        Thread.sleep(300)
        assertEquals(
            appliedAfterAsync,
            ColourEngine.registrationsApplied.get(),
        )
    }

    @Test fun flingCountersFlatResumeAfterSettle() {
        val session = "browse|VOD|fling"
        val identities = (0 until 24).map { "VOD|f$it" }
        ScrollGate.setSource("colour-test", true)
        try {
            ColourEngine.registerList(
                session, identities, 3,
            )
            // Visible-set churn during the fling:
            // geometry, peeks and pool submits.
            repeat(100) {
                ColourEngine.updateVisibleChunks(
                    session, 0, 0, 3,
                )
            }
            identities.take(12).forEachIndexed { i, id ->
                val peeked = ColourEngine.peekPersisted(
                    id, session, i, 3,
                )
                // Instant curated fallback paints
                // during scroll: coloured, never
                // charcoal, never null.
                assertNotNull(peeked.panel)
                ColourEngine.submit(
                    "$id|poster|c10",
                    pool((i * 47f) % 360f),
                    i, 3, session,
                )
            }
            ColourEngine.prepareChunk(session, 1)
            // Flat while scrolling: no solve, prepare,
            // persist, sample or delivery competes
            // with the fling.
            assertEquals(
                0, ColourEngine.diagnostics.solveCount,
            )
            assertEquals(
                0, ColourEngine.diagnostics.prepareCount,
            )
            assertEquals(0, ColourEngine.persistCount.get())
            assertEquals(0, ColourEngine.deliveryCount.get())
            val samples =
                ArtColorSamplingQueue.samplingCount.get()
            Thread.sleep(400)
            assertEquals(
                samples,
                ArtColorSamplingQueue.samplingCount.get(),
            )
            assertEquals(
                0, ColourEngine.diagnostics.solveCount,
            )
        } finally {
            ScrollGate.setSource("colour-test", false)
        }
        // Work resumes after settle: deferred chunk
        // prepares drain once (visible + next,
        // coalesced despite 100 geometry calls),
        // the chunk solves and delivers each card.
        awaitTrue {
            ColourEngine.deliveryCount.get() == 12
        }
        assertTrue(
            ColourEngine.diagnostics.solveCount >= 1,
        )
        assertTrue(
            "prepareCount=" +
                ColourEngine.diagnostics.prepareCount,
            ColourEngine.diagnostics.prepareCount in 1..2,
        )
        assertTrue(ColourEngine.persistCount.get() > 0)
        assertNotNull(
            ColourEngine.peekSolved(
                identities[0], session, 0,
            ),
        )
    }

    @Test fun oneSolvedCardSingleDelivery() {
        val session = "browse|SERIES|single"
        val identities = (0 until 12).map { "SERIES|s$it" }
        ColourEngine.registerList(session, identities, 3)
        var callbacks = 0
        identities.forEachIndexed { i, id ->
            if (i == 0) {
                ColourEngine.submit(
                    "$id|poster|c10",
                    pool((i * 53f) % 360f),
                    i, 3, session,
                ) { callbacks++ }
            } else {
                // Card path: no callback, solved flow
                // is the single delivery.
                ColourEngine.submit(
                    "$id|poster|c10",
                    pool((i * 53f) % 360f),
                    i, 3, session,
                )
            }
        }
        ColourEngine.flush(session, complete = true)
        assertEquals(1, callbacks)
        assertEquals(12, ColourEngine.deliveryCount.get())
        val flowValue = ColourEngine
            .solvedFlow(identities[0], session).value
        assertNotNull(flowValue)
        assertEquals(
            flowValue,
            ColourEngine.peekSolved(
                identities[0], session, 0,
            ),
        )
        // Warm re-entry: peek + re-submit deliver
        // nothing extra and schedule no work.
        val solves = ColourEngine.diagnostics.solveCount
        val prepares =
            ColourEngine.diagnostics.prepareCount
        repeat(20) {
            assertNotNull(
                ColourEngine.peekSolved(
                    identities[0], session, 0,
                ),
            )
            ColourEngine.peekPersisted(
                identities[0], session, 0, 3,
            )
        }
        ColourEngine.submit(
            "${identities[0]}|poster|c10",
            pool(10f), 0, 3, session,
        )
        assertEquals(12, ColourEngine.deliveryCount.get())
        assertEquals(
            solves, ColourEngine.diagnostics.solveCount,
        )
        assertEquals(
            prepares,
            ColourEngine.diagnostics.prepareCount,
        )
    }
}
