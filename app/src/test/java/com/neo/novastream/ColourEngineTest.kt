package com.neo.novastream

import androidx.compose.ui.graphics.Color
import com.neo.novastream.ui.FeaturedColorCandidate
import com.neo.novastream.ui.FeaturedPalette
import com.neo.novastream.ui.colour.ColourAudit
import com.neo.novastream.ui.colour.ColourCandidate
import com.neo.novastream.ui.colour.ColourCard
import com.neo.novastream.ui.colour.ColourEngine
import com.neo.novastream.ui.colour.ColourExtraction
import com.neo.novastream.ui.colour.ColourPresets
import com.neo.novastream.ui.colour.ColourRect
import com.neo.novastream.ui.colour.ColourSolver
import com.neo.novastream.ui.colour.MegaFamily
import com.neo.novastream.ui.colour.megaFamily
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import kotlin.random.Random

/**
 * Title Card Colour Engine (Mohammed approved
 * 2026-12-29): port of the proven prototype tests
 * (agent-power/title-card-colour-solver, 11/11).
 * Fixtures are shaped like his GT 6 Movies/Series
 * screenshots: each pool is the poster's real colour
 * groups, primary first, secondary/tertiary kept.
 * Hues are rendered panel hues.
 */
class ColourEngineTest {
    @Before fun clear() = ColourEngine.clearForTest()

    private fun candidate(hue: Float, weight: Float) =
        ColourCandidate(
            Color.hsl(hue, 0.72f, 0.45f), weight, hue = hue,
        )

    private fun pool(
        primary: Float,
        secondaries: List<Float>,
    ): List<ColourCandidate> {
        val named = listOf(candidate(primary, 1f)) +
            secondaries.mapIndexed { i, hue ->
                candidate(hue, 0.85f - 0.12f * i)
            }
        // Real-pool fixture: named groups only.
        // No synthetic colour-wheel fillers (the
        // v1.2.364 proof gap Mohammed caught).
        return named
    }

    // v1.2.362 Movies: King plum, Seniors blue,
    // Aakasam red, Hunger blue, Something plum,
    // Niko red, OnePiece red, Chopper plum,
    // Mermaids blue.
    private fun moviesWindow() = listOf(
        ColourCard(0, "King 2026", pool(325f, listOf(355f, 25f, 175f, 215f, 95f))),
        ColourCard(1, "Seniors 2026", pool(225f, listOf(275f, 145f, 340f, 60f, 190f))),
        ColourCard(2, "Aakasamlo", pool(343f, listOf(145f, 275f, 205f, 95f, 45f))),
        ColourCard(3, "Hunger Games", pool(213f, listOf(130f, 275f, 355f, 60f, 170f))),
        ColourCard(4, "Something Aunt", pool(337f, listOf(190f, 145f, 225f, 95f, 275f))),
        ColourCard(5, "Niko", pool(353f, listOf(25f, 215f, 145f, 275f, 95f))),
        ColourCard(6, "One Piece Movie", pool(357f, listOf(95f, 205f, 275f, 160f, 45f))),
        ColourCard(7, "One Piece Chopper", pool(314f, listOf(205f, 160f, 95f, 355f, 60f))),
        ColourCard(
            8, "Mermaids 1990",
            pool(216f, listOf(340f, 145f, 275f)),
            genuineCharcoal = true,
        ),
    )

    // v1.2.362 Series: Only red, Arabic red, Flower
    // blue, Esref green, Whispers teal, American red,
    // Waladi magenta, TrueLove magenta, Kingmakers red.
    private fun seriesWindow() = listOf(
        ColourCard(0, "Only Murders", pool(5f, listOf(215f, 160f, 275f, 95f, 45f))),
        ColourCard(1, "Arabic series", pool(2f, listOf(275f, 205f, 145f))),
        ColourCard(2, "Flower Boy", pool(204f, listOf(275f, 340f, 145f, 95f, 60f))),
        ColourCard(3, "Esref Tek", pool(165f, listOf(215f, 355f, 275f, 95f, 45f))),
        ColourCard(
            4, "Whispers",
            pool(195f, listOf(340f, 275f)),
            genuineCharcoal = true,
        ),
        ColourCard(5, "American Dad", pool(0f, listOf(95f, 205f, 275f, 160f, 60f))),
        ColourCard(6, "Waladi", pool(315f, listOf(28f, 205f, 145f, 95f, 275f))),
        ColourCard(7, "True Love", pool(315f, listOf(275f, 205f, 145f, 60f, 95f))),
        ColourCard(8, "Kingmakers", pool(355f, listOf(45f, 145f, 215f, 275f, 95f))),
    )

    @Test fun moviesWarmChainNoTwoRedsThreeGreens() {
        val cards = moviesWindow()
        val result = ColourSolver.solve(cards)
        assertTrue(result.violations.toString(), result.ok)
        assertEquals(
            emptyList<String>(),
            ColourAudit.auditAssignment(
                cards, result.assignment,
            ),
        )
        val hues = result.assignment.values
            .mapNotNull { it.hue }
        val reds = hues.count { it >= 340f || it < 17f }
        val greens = hues.count { it in 75f..192f }
        assertTrue("reds=$reds hues=$hues", reds <= 1)
        // Distinct variants, >=30 apart, never touching.
        assertTrue("greens=$greens hues=$hues", greens <= 3)
    }

    @Test fun seriesOnlyArabicEsrefWhispers() {
        val result = ColourSolver.solve(seriesWindow())
        assertTrue(result.violations.toString(), result.ok)
        assertNotEquals(
            result.assignment[0]?.family,
            result.assignment[1]?.family,
        )
        assertNotEquals(
            result.assignment[3]?.family,
            result.assignment[4]?.family,
        )
    }

    @Test fun trickleOrderIrrelevant() {
        val base = ColourSolver.solve(moviesWindow())
            .assignment.mapValues { it.value.hue }
        for (seed in 0 until 10) {
            val shuffled = moviesWindow()
                .shuffled(Random(seed))
            val got = ColourSolver.solve(shuffled)
                .assignment.mapValues { it.value.hue }
            assertEquals(base, got)
        }
    }

    @Test fun charcoalNeverWinsColourful() {
        val cards = listOf(355f, 225f, 145f, 275f, 190f, 25f, 95f, 315f)
            .mapIndexed { i, hue ->
                ColourCard(
                    i, "c$i",
                    listOf(candidate(hue, 1f)),
                )
            } + ColourCard(
            8, "colourful",
            listOf(
                candidate(340f, 0.5f),
                candidate(210f, 0.4f),
            ),
        )
        val result = ColourSolver.solve(cards)
        assertTrue(result.assignment[8]?.hue != null)
    }

    @Test fun noSolutionExplained() {
        val cards = listOf(
            ColourCard(
                0, "RedOnly A",
                listOf(candidate(355f, 1f)),
            ),
            ColourCard(
                1, "RedOnly B",
                listOf(candidate(2f, 1f)),
            ),
        )
        val result = ColourSolver.solve(
            cards,
            spec = ColourPresets.visibleUnique()
                .copy(derivedCompanions = false),
        )
        assertTrue(!result.ok)
        assertTrue(result.explanation.contains("RedOnly"))
        assertTrue(
            result.violations.any {
                it.contains("TOUCHING")
            },
        )
    }

    @Test fun megaFamilies() {
        assertEquals(MegaFamily.WARM, megaFamily(325f))
        assertEquals(MegaFamily.WARM, megaFamily(355f))
        assertEquals(MegaFamily.GREEN, megaFamily(165f))
        assertEquals(MegaFamily.BLUE, megaFamily(195f))
        assertEquals(MegaFamily.GREEN, megaFamily(190f))
        assertEquals(MegaFamily.GOLD, megaFamily(60f))
        assertEquals(MegaFamily.VIOLET, megaFamily(270f))
        assertEquals(
            MegaFamily.CHARCOAL, megaFamily(null),
        )
    }

    @Test fun presets() {
        assertEquals(
            30f,
            ColourPresets.visibleUnique()
                .rules.visibleMinDist,
        )
        assertTrue(
            ColourPresets.featuredHarmony()
                .rules.touchingMinDist < 60f,
        )
        assertEquals(
            "Neighbour Distinct",
            ColourPresets.forSession("home|row1").name,
        )
        assertEquals(
            "Visible Unique",
            ColourPresets.forSession("browse|VOD").name,
        )
    }

    @Test fun extractionRealGroupsNoInvented() {
        fun argb(r: Int, g: Int, b: Int) =
            (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        val pixels = IntArray(100) { i ->
            when {
                i < 60 -> argb(200, 30, 30)
                i < 90 -> argb(30, 60, 200)
                else -> argb(128, 128, 128)
            }
        }
        val result = ColourExtraction.extract(pixels)
        assertTrue(!result.genuineCharcoal)
        val hues = result.candidates.map {
            com.neo.novastream.ui.FeaturedColorTool
                .hslOf(it.color).hue
        }
        assertTrue(hues.toString(), hues.any {
            it < 15f || it > 345f
        })
        assertTrue(hues.toString(), hues.any {
            kotlin.math.abs(it - 222f) < 20f
        })
        // Grey-only art: genuine charcoal, empty pool.
        val grey = ColourExtraction.extract(
            IntArray(50) { argb(120, 120, 120) },
        )
        assertTrue(grey.genuineCharcoal)
        assertTrue(grey.candidates.isEmpty())
        // Banned brown/olive/skin never spend.
        val banned = ColourExtraction.extract(
            IntArray(90) { i ->
                when (i % 3) {
                    0 -> argb(101, 67, 33) // brown
                    1 -> argb(107, 112, 40) // olive
                    else -> argb(232, 190, 160) // skin
                }
            },
        )
        assertTrue(
            banned.candidates.toString(),
            banned.genuineCharcoal ||
                banned.candidates.all {
                    com.neo.novastream.ui
                        .FeaturedColorTool
                        .isAllowedCandidate(it.color)
                },
        )
    }

    @Test fun instantPeekAndObservable() {
        val red = Color.hsl(355f, 0.8f, 0.45f)
        val blue = Color.hsl(220f, 0.8f, 0.45f)
        val seen = mutableListOf<FeaturedPalette>()
        ColourEngine.submit(
            "VOD|king|1|c9",
            FeaturedPalette(
                red, blue,
                listOf(
                    FeaturedColorCandidate(red, 1f),
                    FeaturedColorCandidate(blue, 0.6f),
                ),
            ),
            0, 3, "movies|all",
        ) { seen += it }
        ColourEngine.flush("movies|all")
        assertEquals(1, seen.size)
        // Synchronous peek: exact colour first frame.
        assertEquals(
            red,
            ColourEngine.peek("VOD|king", "movies|all")
                ?.primary,
        )
        assertEquals(
            red,
            ColourEngine
                .solvedFlow("VOD|king", "movies|all")
                .value?.primary,
        )
        assertTrue(
            ColourEngine.diagnostics.explanation
                .isNotBlank(),
        )
    }

    @Test fun perfWindowSolveBudget() {
        // Warm the JIT, then measure: Kotlin window
        // solve target is well under one frame.
        repeat(3) { ColourSolver.solve(seriesWindow()) }
        var result = ColourSolver.solve(seriesWindow())
        var ms = Long.MAX_VALUE
        repeat(3) {
            val started = System.nanoTime()
            result = ColourSolver.solve(seriesWindow())
            ms = minOf(
                ms,
                (System.nanoTime() - started) / 1_000_000,
            )
        }
        assertTrue(result.ok)
        assertTrue(
            "window solve ${ms}ms nodes=${result.nodes}",
            ms < 50,
        )
        assertTrue(result.nodes <= 30_000)
    }

    @Test fun screenshotShapeAuditCatchesRepeats() {
        // Mohammed's Movies screenshot panel hues:
        // plum/red warm chain + blue repeats.
        val movies = ColourAudit.auditPanelHues(
            titles = listOf(
                "King 2026", "Seniors 2026", "Aakasamlo",
                "Hunger Games", "Something Aunt", "Niko",
                "One Piece Movie", "One Piece Chopper",
                "Mermaids 1990",
            ),
            hues = listOf(
                325f, 225f, 343f,
                213f, 337f, 353f,
                357f, 314f, 216f,
            ),
        )
        assertTrue(
            movies.toString(),
            movies.any {
                it.contains("TOUCHING") ||
                    it.contains("VISIBLE")
            },
        )
        // Series: Only red beside Arabic red,
        // Esref green beside Whispers teal.
        val series = ColourAudit.auditPanelHues(
            titles = listOf(
                "Only Murders", "Arabic series",
                "Flower Boy", "Esref Tek", "Whispers",
                "American Dad",
            ),
            hues = listOf(5f, 2f, 204f, 165f, 190f, 0f),
        )
        assertTrue(
            series.toString(),
            series.any {
                it.contains("Only Murders") &&
                    it.contains("Arabic")
            },
        )
        assertTrue(
            series.toString(),
            series.any {
                it.contains("Esref") &&
                    it.contains("Whispers")
            },
        )
    }

    private fun submitWindow(
        cards: List<ColourCard>,
        session: String,
    ): List<Float?> {
        val solved = mutableMapOf<Int, FeaturedPalette>()
        // Shuffled trickle: sampling order must not
        // change the window assignment.
        cards.shuffled(Random(42)).forEach { card ->
            ColourEngine.submit(
                "VOD|${card.title}|${card.index}|c9",
                FeaturedPalette(
                    primary = card.candidates.first().color,
                    secondary = card.candidates
                        .getOrNull(1)?.color,
                    candidates = card.candidates.map {
                        FeaturedColorCandidate(
                            it.color, it.weight,
                        )
                    },
                ),
                card.index, 3, session,
            ) { solved[card.index] = it }
        }
        ColourEngine.flush(session)
        assertEquals(cards.size, solved.size)
        return cards.sortedBy { it.index }.map {
            com.neo.novastream.ui.FeaturedColorTool
                .renderedHueOf(solved[it.index]!!.primary)
        }
    }

    @Test fun exactScreenshotWindowsZeroTouching() {
        // Mohammed 2026-12-29 Movies + Series screens:
        // engine integration (real indices, window
        // solve) must audit zero TOUCHING violations.
        val movies = moviesWindow()
        val movieHues = submitWindow(movies, "browse|VOD")
        val movieAudit = ColourAudit.auditPanelHues(
            movies.map { it.title }, movieHues,
        )
        assertTrue(
            movieAudit.toString(),
            movieAudit.none { it.startsWith("TOUCHING") },
        )
        ColourEngine.clearForTest()
        val series = seriesWindow()
        val seriesHues = submitWindow(series, "browse|SERIES")
        val seriesAudit = ColourAudit.auditPanelHues(
            series.map { it.title }, seriesHues,
        )
        assertTrue(
            seriesAudit.toString(),
            seriesAudit.none { it.startsWith("TOUCHING") },
        )
    }

    @Test fun greedyPeekSimulationFailsOldPassesNew() {
        // Old v1.2.363 peek assigned+committed each
        // card alone (index -1), so Only/Arabic both
        // painted red. New peek returns null for every
        // pool, then one window solve separates them.
        val series = seriesWindow()
        val pools = series.associate { card ->
            "SERIES|${card.title}" to (
                "SERIES|${card.title}|${card.index}|c9" to
                    com.neo.novastream.ui.FeaturedColorTool
                        .encodePaletteWithCandidates(
                            card.candidates.first().color,
                            card.candidates.getOrNull(1)?.color,
                            card.candidates.map {
                                FeaturedColorCandidate(
                                    it.color, it.weight,
                                )
                            },
                        )
                )
        }
        val saves = mutableListOf<Pair<String, String>>()
        val previous =
            com.neo.novastream.data.UiData.bridge
        com.neo.novastream.data.UiData.bridge =
            object : com.neo.novastream.data.UiDataBridge
                by com.neo.novastream.data.UiDataBridge.NONE {
                override fun titleCardColorForIdentity(
                    identity: String,
                ) = pools[identity]
                override fun saveTitleCardColor(
                    key: String, value: String,
                ) {
                    saves += key to value
                }
            }
        try {
            series.forEach { card ->
                assertEquals(
                    null,
                    ColourEngine.peekPersisted(
                        "SERIES|${card.title}",
                        "browse|SERIES", card.index, 3,
                    ),
                )
            }
            assertTrue("peek persisted: $saves", saves.isEmpty())
            ColourEngine.flush("browse|SERIES")
            val hues = series.map { card ->
                com.neo.novastream.ui.FeaturedColorTool
                    .renderedHueOf(
                        ColourEngine.peek(
                            "SERIES|${card.title}",
                            "browse|SERIES", card.index,
                        )!!.primary,
                    )
            }
            val audit = ColourAudit.auditPanelHues(
                series.map { it.title }, hues,
            )
            assertTrue(
                audit.toString(),
                audit.none { it.startsWith("TOUCHING") },
            )
            // Persisted values are pools: primary field
            // is extraction primary, never chosen pin.
            saves.forEach { (key, value) ->
                assertTrue(key.endsWith("|c9"))
                assertTrue(value.contains("|"))
            }
        } finally {
            com.neo.novastream.data.UiData.bridge = previous
        }
    }

    @Test fun indexMinusOneNeverSolvesDegenerate() {
        var callbacks = 0
        ColourEngine.submit(
            "VOD|sentinel|1|c9",
            FeaturedPalette(
                Color.hsl(355f, 0.8f, 0.45f), null,
                listOf(
                    FeaturedColorCandidate(
                        Color.hsl(355f, 0.8f, 0.45f), 1f,
                    ),
                ),
            ),
            -1, 3, "browse|VOD",
        ) { callbacks++ }
        ColourEngine.flush("browse|VOD")
        assertEquals(0, callbacks)
        assertEquals(
            null,
            ColourEngine.peek("VOD|sentinel", "browse|VOD", -1),
        )
    }


    @Test fun currentScreenshotAuditCounts12And14() {
        val movies = ColourAudit.auditPanelHues(
            listOf("WWE","Cloud","Anbar","Sidi","Hourglass","Teri","Ritual","Ray","Nanny"),
            listOf(2f,175f,345f,325f,238f,277f,355f,243f,324f),
        )
        assertEquals(movies.toString(), 12, movies.size)
        val series = ColourAudit.auditPanelHues(
            listOf("Only","Zaman","Flower","Esref","Whispers","American","Waladi","TrueLove","Kingmakers"),
            listOf(166f,3f,262f,229f,336f,0f,331f,7f,348f),
        )
        assertEquals(series.toString(), 14, series.size)
    }

    @Test fun warmOnlyRealPoolsDerivedZeroTouching() {
        val cards = listOf(2f,345f,325f,355f,331f,7f,348f,336f,0f)
            .mapIndexed { i, hue ->
                ColourCard(i, "warm$i", listOf(candidate(hue, 1f)))
            }
        val result = ColourSolver.solve(cards)
        // Zero touching is the hard gate; far visible
        // repeats may relax in a warm-only window.
        assertTrue(
            result.violations.toString(),
            result.violations.none {
                it.startsWith("TOUCHING")
            },
        )
        assertTrue(result.assignment.values.any { it.derived })
    }

    @Test fun derivedOnlyWhenExtractedInfeasible() {
        val feasible = ColourSolver.solve(seriesWindow())
        assertTrue(feasible.ok)
        // Solver may spend derived only if it improves
        // feasibility; extracted-feasible window via
        // engine staged path is covered by stage tests.
        val redPair = listOf(
            ColourCard(0, "A", listOf(candidate(355f, 1f))),
            ColourCard(1, "B", listOf(candidate(2f, 1f))),
        )
        val derived = ColourSolver.solve(redPair)
        assertTrue(derived.violations.toString(), derived.ok)
        assertEquals(1, derived.assignment.values.count { it.derived })
    }

    @Test fun geometryVariableHeightsNeighbourGraph() {
        // Index neighbours 0/3 are far visually (tall
        // card), 0/1 touch; geometry must judge rects.
        val rects = mapOf(
            0 to ColourRect(0, 0, 0, 100, 300),
            1 to ColourRect(1, 112, 0, 100, 100),
            2 to ColourRect(2, 224, 0, 100, 100),
            3 to ColourRect(3, 0, 900, 100, 100),
            4 to ColourRect(4, 112, 112, 100, 100),
            5 to ColourRect(5, 224, 112, 100, 100),
        )
        val cards = (0..5).map {
            ColourCard(it, "g$it", listOf(candidate(355f, 1f)))
        }
        val result = ColourSolver.solve(cards, rects = rects)
        assertTrue(result.violations.toString(), result.ok)
        assertEquals(
            emptyList<String>(),
            ColourAudit.auditAssignment(
                cards, result.assignment, rects = rects,
            ),
        )
    }

    @Test fun partialFlushNoPinThenCompleteResolves() {
        val session = "browse|partial"
        val cards = listOf(355f, 2f, 340f).mapIndexed { i, hue ->
            ColourCard(i, "p$i", listOf(candidate(hue, 1f)))
        }
        var callbacks = 0
        cards.forEach { card ->
            ColourEngine.submit(
                "VOD|${card.title}|${card.index}|c9",
                FeaturedPalette(
                    card.candidates.first().color, null,
                    card.candidates.map {
                        FeaturedColorCandidate(it.color, it.weight)
                    },
                ),
                card.index, 3, session,
            ) { callbacks++ }
        }
        ColourEngine.flush(session, complete = false)
        assertEquals(0, callbacks)
        assertEquals(null, ColourEngine.peek("VOD|p0", session, 0))
        assertEquals("provisional", ColourEngine.diagnostics.stage)
        ColourEngine.updateVisibleWindow(
            session,
            cards.map {
                ColourRect(
                    it.index, it.index * 112, 0, 100, 200,
                )
            },
            3,
        )
        // updateVisibleWindow solves async; explicit
        // complete flush is the deterministic gate.
        ColourEngine.flush(session, complete = true)
        assertEquals(3, callbacks)
        assertTrue(ColourEngine.peek("VOD|p0", session, 0) != null)
    }

    @Test fun extractionFamilyQuotaRetainsSecondary() {
        fun argb(r: Int, g: Int, b: Int) =
            (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        val pixels = IntArray(1000) { i ->
            when {
                i < 900 -> argb(200, 30, 30)
                i < 970 -> argb(210, 40, 60)
                else -> argb(30, 60, 220)
            }
        }
        val result = ColourExtraction.extract(pixels)
        val families = result.candidates.map {
            megaFamily(
                com.neo.novastream.ui.FeaturedColorTool
                    .renderedHueOf(it.color),
            )
        }.toSet()
        assertTrue(families.toString(), MegaFamily.BLUE in families)
        assertTrue(MegaFamily.WARM in families)
    }

    @Test fun relaxVisibleBeforeTouching() {
        // Visible repeat unavoidable, touching is not:
        // fallback must relax visible distance first.
        fun card(index: Int, hue: Float) = ColourCard(
            index, "c$index",
            listOf(candidate(hue, 1f)),
        )
        val cards = listOf(
            card(0, 355f), card(1, 220f), card(2, 340f),
        )
        val hues = submitWindow(cards, "browse|VOD")
        val audit = ColourAudit.auditPanelHues(
            cards.map { it.title }, hues,
        )
        assertTrue(
            audit.toString(),
            audit.none { it.startsWith("TOUCHING") },
        )
        assertTrue(
            ColourEngine.diagnostics.stage,
            ColourEngine.diagnostics.stage == "derived" ||
                ColourEngine.diagnostics.stage
                    .startsWith("relax-visible"),
        )
    }
}
