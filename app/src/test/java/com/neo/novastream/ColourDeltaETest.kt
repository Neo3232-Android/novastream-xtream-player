package com.neo.novastream

// v1.2.391 B Vivid glow values changed in FeaturedColorTool/EffectSpec; expectations here are unrelated title-card colour values, verified unchanged.

import androidx.compose.ui.graphics.Color
import com.neo.novastream.ui.FeaturedColorCandidate
import com.neo.novastream.ui.FeaturedColorTool
import com.neo.novastream.ui.FeaturedPalette
import com.neo.novastream.ui.colour.ColourAudit
import com.neo.novastream.ui.colour.ColourCandidate
import com.neo.novastream.ui.colour.ColourCard
import com.neo.novastream.ui.colour.ColourEngine
import com.neo.novastream.ui.colour.ColourRect
import com.neo.novastream.ui.colour.ColourSolver
import com.neo.novastream.ui.colour.CuratedPalette
import com.neo.novastream.ui.colour.OkLab
import com.neo.novastream.ui.colour.deltaE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Colour Engine OKLCH rebuild proof gates
 * (Mohammed approved 2026-12-29). Critique-color
 * audit of the failing v1.2.366 screens, palette
 * coherence rated major: close pairs named with
 * measured Delta E — Romantic/Discreet plum pair
 * about 0.021, Alamo/American violet pair about
 * 0.003, Emerald/Rab teal pair about 0.037,
 * Zaman/American/TrueLove warm chain 0.006-0.015.
 * The old preview's closest pairs were 0.036-0.052;
 * palette v2 measures min visible about 0.13 and
 * touching about 0.15. These tests are the gates
 * that would have caught charcoal chunks, Series
 * repeats and scroll work before the GT 6 did.
 */
class ColourDeltaETest {
    @Before fun clear() = ColourEngine.clearForTest()

    private fun candidate(hue: Float, weight: Float) =
        ColourCandidate(
            Color.hsl(hue, 0.72f, 0.45f), weight,
            hue = hue,
        )

    private fun pool(
        primary: Float,
        secondaries: List<Float>,
    ): List<ColourCandidate> =
        listOf(candidate(primary, 1f)) +
            secondaries.mapIndexed { i, hue ->
                candidate(hue, 0.85f - 0.12f * i)
            }

    @Test fun okLabConversionSanity() {
        assertEquals(1f, OkLab.of(Color.White).l, 0.01f)
        assertEquals(0f, OkLab.of(Color.Black).l, 0.01f)
        // sRGB red is OKLCH hue about 29 degrees.
        assertEquals(
            29f,
            OkLab.of(Color(1f, 0f, 0f)).hue,
            2f,
        )
        assertEquals(
            0f,
            deltaE(Color.White, Color.White),
            0.0001f,
        )
    }

    @Test fun paletteV2MinDeltaEReproduced() {
        // Approved pattern grid, all 9 families.
        val panels = (0 until 9).map {
            CuratedPalette.fallbackPanel(it, 3)
        }
        var minVisible = 1f
        var minTouching = 1f
        for (i in 0 until 9) {
            for (j in i + 1 until 9) {
                val d = deltaE(panels[i], panels[j])
                if (d < minVisible) minVisible = d
                val dr = kotlin.math.abs(i / 3 - j / 3)
                val dc = kotlin.math.abs(i % 3 - j % 3)
                if (dr <= 1 && dc <= 1 && d < minTouching) {
                    minTouching = d
                }
            }
        }
        assertTrue(
            "minVisible=$minVisible",
            minVisible >= 0.12f,
        )
        assertTrue(
            "minTouching=$minTouching",
            minTouching >= 0.13f,
        )
    }

    @Test fun oldClosePairsFlaggedUnder006() {
        // Rendered panel colours of the screenshot
        // repeats: plum/maroon, violet pair, teal
        // pair, warm chain. All under 0.06 Delta E:
        // the eye reads them as the same colour.
        fun panel(hue: Float) =
            FeaturedColorTool.titleCardPanelRepresentative(
                Color.hsl(hue, 0.72f, 0.45f),
            )
        val pairs = listOf(
            344f to 335f, // Romantic / Discreet plum
            278f to 279f, // Alamo / American violet
            193f to 201f, // Emerald / Rab teal
            3f to 0f, // Zaman / American warm
            331f to 336f, // Waladi / Whispers warm
            7f to 348f, // TrueLove / Kingmakers warm
        )
        for ((a, b) in pairs) {
            val d = deltaE(panel(a), panel(b))
            assertTrue("$a/$b DeltaE=$d", d < 0.06f)
        }
    }

    @Test fun exactMoviesWindowZeroDeltaEViolations() {
        // Romantic/Emerald/Discreet/Alamo/Rab/Pompo/
        // Mozart/Arabic/American, real-ish pools
        // (primary + secondary poster groups, no
        // synthetic colour wheel).
        val cards = listOf(
            ColourCard(0, "Romantic", pool(344f, listOf(215f, 160f, 275f))),
            ColourCard(1, "Emerald", pool(193f, listOf(340f, 275f, 145f))),
            ColourCard(2, "Discreet", pool(335f, listOf(205f, 145f, 275f))),
            ColourCard(3, "Alamo", pool(278f, listOf(355f, 160f, 215f))),
            ColourCard(4, "Rab", pool(201f, listOf(340f, 145f, 275f))),
            ColourCard(5, "Pompo", pool(134f, listOf(275f, 340f, 215f))),
            ColourCard(6, "Mozart", pool(108f, listOf(355f, 215f, 275f))),
            ColourCard(7, "Arabic", pool(354f, listOf(205f, 145f, 275f))),
            ColourCard(8, "American", pool(279f, listOf(160f, 355f, 215f))),
        )
        val result = ColourSolver.solve(cards)
        assertTrue(
            result.violations.toString() +
                " obj=" + result.objective,
            result.ok,
        )
        assertEquals(0, result.objective.touching)
        assertEquals(0, result.objective.visibleRepeats)
        assertTrue(
            "minDeltaE=${result.objective.minDeltaE}",
            result.objective.minDeltaE >= 0.10f,
        )
        assertTrue(
            "minTouching=${result.objective.minTouchingDeltaE}",
            result.objective.minTouchingDeltaE >= 0.13f,
        )
        assertEquals(
            emptyList<String>(),
            ColourAudit.auditAssignment(
                cards, result.assignment,
            ),
        )
    }

    @Test fun exactSeriesWindowZeroDeltaEViolations() {
        // Only/Zaman/Flower/Esref/Whispers/American/
        // Waladi/TrueLove/Kingmakers.
        val cards = listOf(
            ColourCard(0, "Only", pool(166f, listOf(215f, 340f, 275f))),
            ColourCard(1, "Zaman", pool(3f, listOf(205f, 145f, 275f))),
            ColourCard(2, "Flower", pool(262f, listOf(340f, 145f, 190f))),
            ColourCard(3, "Esref", pool(229f, listOf(355f, 160f, 275f))),
            ColourCard(4, "Whispers", pool(336f, listOf(190f, 275f, 145f))),
            ColourCard(5, "American", pool(0f, listOf(205f, 160f, 275f))),
            ColourCard(6, "Waladi", pool(331f, listOf(205f, 145f, 190f))),
            ColourCard(7, "TrueLove", pool(7f, listOf(275f, 205f, 145f))),
            ColourCard(8, "Kingmakers", pool(348f, listOf(215f, 145f, 275f))),
        )
        val result = ColourSolver.solve(cards)
        assertTrue(
            result.violations.toString() +
                " obj=" + result.objective,
            result.ok,
        )
        assertEquals(0, result.objective.touching)
        assertEquals(0, result.objective.visibleRepeats)
        assertTrue(
            "minDeltaE=${result.objective.minDeltaE}",
            result.objective.minDeltaE >= 0.10f,
        )
        assertTrue(
            "minTouching=${result.objective.minTouchingDeltaE}",
            result.objective.minTouchingDeltaE >= 0.13f,
        )
    }

    @Test fun unknownGreyMissingChunkNoCharcoalNoRecolour() {
        // Registered 12-card chunk: 10 real pools,
        // 1 grey (submitUnknown), 1 missing (never
        // submits). Chunk must commit anyway:
        // neighbours coloured, unknown cards curated
        // fallback, no charcoal, late pool does not
        // recolour the frozen fallback.
        val session = "browse|VOD||RECENT||filters|3"
        val identities = (0 until 12).map { "VOD|id$it" }
        ColourEngine.registerList(session, identities, 3)
        val hues = listOf(
            344f, 193f, 335f, 278f, 201f, 134f,
            108f, 354f, 279f, 160f,
        )
        val solved = mutableMapOf<Int, FeaturedPalette>()
        hues.forEachIndexed { i, hue ->
            ColourEngine.submit(
                "VOD|id$i|$i|c10",
                FeaturedPalette(
                    Color.hsl(hue, 0.75f, 0.45f),
                    Color.hsl(
                        (hue + 140f) % 360f, 0.75f, 0.45f,
                    ),
                    listOf(
                        FeaturedColorCandidate(
                            Color.hsl(hue, 0.75f, 0.45f), 1f,
                        ),
                        FeaturedColorCandidate(
                            Color.hsl(
                                (hue + 140f) % 360f,
                                0.75f, 0.45f,
                            ),
                            0.6f,
                        ),
                    ),
                ),
                i, 3, session,
            ) { solved[i] = it }
        }
        ColourEngine.submitUnknown(
            "VOD|id10|10|c10", 10, 3, session,
        ) { solved[10] = it }
        // id11 missing: force via geometry prepare
        // path equivalent (complete flush).
        ColourEngine.flush(session, complete = true)
        assertEquals(11, solved.size)
        val grey = ColourEngine.peek("VOD|id10", session, 10)
        val missing = ColourEngine.peek("VOD|id11", session, 11)
        assertTrue("grey committed", grey != null)
        assertTrue("missing committed", missing != null)
        // Curated fallback or Delta E escape: explicit
        // panel, saturated, never charcoal.
        for (palette in listOf(grey!!, missing!!)) {
            assertTrue(palette.panel != null)
            val lab = OkLab.of(palette.panel!!)
            assertTrue(
                "panel chroma ${lab.chroma}",
                lab.chroma > 0.04f,
            )
        }
        // Neighbours all coloured + Delta E audit of
        // the whole chunk is clean.
        val cards = (0 until 12).map {
            ColourCard(it, "id$it", emptyList())
        }
        val assignment = (0 until 12).associate { i ->
            val palette = ColourEngine.peek(
                "VOD|id$i", session, i,
            )!!
            i to ColourCandidate.panelCandidate(
                panel = palette.panel
                    ?: FeaturedColorTool
                        .titleCardPanelRepresentative(
                            palette.primary,
                        ),
                weight = 1f,
            )
        }
        assertEquals(
            emptyList<String>(),
            ColourAudit.auditAssignment(cards, assignment),
        )
        // Late pool for the grey card: frozen colour
        // stands, callback gets the same palette.
        var late: FeaturedPalette? = null
        ColourEngine.submit(
            "VOD|id10|99|c10",
            FeaturedPalette(
                Color.hsl(220f, 0.8f, 0.45f), null,
                listOf(
                    FeaturedColorCandidate(
                        Color.hsl(220f, 0.8f, 0.45f), 1f,
                    ),
                ),
            ),
            10, 3, session,
        ) { late = it }
        assertEquals(grey.primary, late?.primary)
        assertEquals(grey.panel, late?.panel)
    }

    @Test fun instantPeekFirstFrameColoured() {
        // No registration, no pool: first frame is
        // the curated fallback, series rotated.
        val movies = ColourEngine.peekPersisted(
            "VOD|new", "browse|VOD", 0, 3,
        )
        assertTrue(movies.panel != null)
        assertEquals(
            CuratedPalette.TEAL.panel, movies.panel,
        )
        val series = ColourEngine.peekPersisted(
            "SERIES|new", "browse|SERIES", 0, 3,
        )
        assertEquals(
            CuratedPalette.CRIMSON.panel, series.panel,
        )
        // Every column count 1-6, every position in
        // the first chunks: coloured, never charcoal.
        for (columns in 1..6) {
            for (index in 0 until 24) {
                val panel = CuratedPalette
                    .fallbackPanel(index, columns)
                assertTrue(
                    "cols=$columns index=$index",
                    OkLab.of(panel).chroma > 0.04f,
                )
            }
        }
    }

    @Test fun scrollSimulationNoSolveNoDecode() {
        // Solved chunk, then repeated geometry calls
        // with the same visible set (scroll frames):
        // zero solves, zero new prepares.
        val session = "browse|VOD|scroll|3"
        val identities = (0 until 24).map { "VOD|s$it" }
        ColourEngine.registerList(session, identities, 3)
        var callbacks = 0
        (0 until 12).forEach { i ->
            val hue = (i * 47 % 360).toFloat()
            ColourEngine.submit(
                "VOD|s$i|$i|c10",
                FeaturedPalette(
                    Color.hsl(hue, 0.75f, 0.45f), null,
                    listOf(
                        FeaturedColorCandidate(
                            Color.hsl(hue, 0.75f, 0.45f), 1f,
                        ),
                    ),
                ),
                i, 3, session,
            ) { callbacks++ }
        }
        ColourEngine.flush(session, complete = false)
        assertEquals(12, callbacks)
        val rects = (0 until 9).map {
            ColourRect(
                it, (it % 3) * 112, (it / 3) * 240,
                100, 220,
            )
        }
        ColourEngine.updateVisibleWindow(session, rects, 3)
        val solves = ColourEngine.diagnostics.solveCount
        val prepares = ColourEngine.diagnostics.prepareCount
        // B1: geometry counter is atomic; diagnostics
        // is no longer copied per geometry call.
        val geometry = ColourEngine.geometryCallCount.get()
        repeat(20) {
            ColourEngine.updateVisibleWindow(
                session, rects, 3,
            )
        }
        assertEquals(
            solves, ColourEngine.diagnostics.solveCount,
        )
        assertEquals(
            prepares,
            ColourEngine.diagnostics.prepareCount,
        )
        assertEquals(
            geometry + 20,
            ColourEngine.geometryCallCount.get(),
        )
        // Offscreen peek (cache window) paints the
        // fallback and pins nothing.
        val offscreen = ColourEngine.peekPersisted(
            "VOD|s20", session, 20, 3,
        )
        assertTrue(offscreen.panel != null)
        assertEquals(
            null,
            ColourEngine.peek("VOD|s20", session, 20),
        )
    }

    @Test fun searchSessionSameFallbackAndDeltaE() {
        // Search surface: same instant fallback and
        // the same Delta E law on commit.
        val session = "search|warm|VOD|3"
        val peeked = ColourEngine.peekPersisted(
            "VOD|q0", session, 0, 3,
        )
        assertEquals(
            CuratedPalette.TEAL.panel, peeked.panel,
        )
        val hues = listOf(
            355f, 2f, 340f, 325f, 7f,
            348f, 331f, 0f, 336f,
        )
        val solved = mutableMapOf<Int, FeaturedPalette>()
        hues.forEachIndexed { i, hue ->
            ColourEngine.submit(
                "VOD|q$i|$i|c10",
                FeaturedPalette(
                    Color.hsl(hue, 0.75f, 0.45f), null,
                    listOf(
                        FeaturedColorCandidate(
                            Color.hsl(hue, 0.75f, 0.45f), 1f,
                        ),
                    ),
                ),
                i, 3, session,
            ) { solved[i] = it }
        }
        ColourEngine.flush(session)
        assertEquals(9, solved.size)
        val cards = (0 until 9).map {
            ColourCard(it, "q$it", emptyList())
        }
        val assignment = (0 until 9).associate { i ->
            val palette = solved[i]!!
            i to ColourCandidate.panelCandidate(
                panel = palette.panel
                    ?: FeaturedColorTool
                        .titleCardPanelRepresentative(
                            palette.primary,
                        ),
                weight = 1f,
            )
        }
        assertEquals(
            emptyList<String>(),
            ColourAudit.auditAssignment(cards, assignment),
        )
        assertNotEquals(
            ColourEngine.diagnostics.stage, "waiting-chunk",
        )
    }

    @Test fun clearForTestNeverDeadlocksFlush() {
        // Regression: v1.2.368 local gate hung 16min.
        // clearForTest took engine lock -> flushLock
        // while background flush held flushLock ->
        // engine lock. Lock order is now uniform.
        repeat(30) { round ->
            val session = "browse|VOD|deadlock$round|3"
            ColourEngine.registerList(
                session,
                (0 until 12).map { "VOD|d$it" },
                3,
            )
            (0 until 12).forEach { i ->
                ColourEngine.peekPersisted(
                    "VOD|d$i", session, i, 3,
                )
            }
            val clearer = Thread {
                ColourEngine.clearForTest()
            }
            clearer.start()
            clearer.join(5_000)
            assertTrue(
                "clearForTest deadlocked round $round",
                !clearer.isAlive,
            )
        }
    }
}
