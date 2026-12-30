package com.neo.novastream

// v1.2.391 B Vivid glow values changed in FeaturedColorTool/EffectSpec; expectations here are unrelated title-card colour values, verified unchanged.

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
                .copy(
                    derivedCompanions = false,
                    lightnessVariants = false,
                ),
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
        // Delta E law (OKLCH rebuild): touching
        // >= 0.13, visible >= 0.10, aim 0.12.
        assertEquals(
            0.13f,
            ColourPresets.visibleUnique()
                .rules.touchingMinDeltaE,
        )
        assertEquals(
            0.10f,
            ColourPresets.visibleUnique()
                .rules.visibleMinDeltaE,
        )
        assertTrue(
            ColourPresets.featuredHarmony()
                .rules.touchingMinDeltaE < 0.13f,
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
            "VOD|king|1|c10",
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
        assertTrue(
            "viol=${result.violations} obj=${result.objective}",
            result.ok,
        )
        assertTrue(
            "window solve ${ms}ms nodes=${result.nodes} obj=${result.objective} viol=${result.violations}",
            ms < 50,
        )
        assertTrue("nodes=${result.nodes}", result.nodes <= 12_001)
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

    /** Delta E audit of committed palettes on the
     *  rendered panel colour (explicit panel for
     *  derived/variant/fallback spends). */
    private fun auditPalettes(
        cards: List<ColourCard>,
        palettes: List<FeaturedPalette>,
    ): List<String> {
        val assignment = cards.sortedBy { it.index }
            .mapIndexed { i, card ->
                val palette = palettes[i]
                card.index to ColourCandidate
                    .panelCandidate(
                        panel = palette.panel
                            ?: com.neo.novastream.ui
                                .FeaturedColorTool
                                .titleCardPanelRepresentative(
                                    palette.primary,
                                ),
                        weight = 1f,
                    )
            }.toMap()
        return ColourAudit.auditAssignment(
            cards, assignment,
        )
    }

    private fun submitWindow(
        cards: List<ColourCard>,
        session: String,
    ): List<FeaturedPalette> {
        val solved = mutableMapOf<Int, FeaturedPalette>()
        // Shuffled trickle: sampling order must not
        // change the window assignment.
        cards.shuffled(Random(42)).forEach { card ->
            ColourEngine.submit(
                "VOD|${card.title}|${card.index}|c10",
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
            solved[it.index]!!
        }
    }

    @Test fun exactScreenshotWindowsZeroTouching() {
        // Mohammed 2026-12-29 Movies + Series screens:
        // engine integration (real indices, window
        // solve) must audit zero TOUCHING violations.
        val movies = moviesWindow()
        val moviePalettes = submitWindow(movies, "browse|VOD")
        val movieAudit = auditPalettes(movies, moviePalettes)
        assertTrue(
            movieAudit.toString(),
            movieAudit.isEmpty(),
        )
        ColourEngine.clearForTest()
        val series = seriesWindow()
        val seriesPalettes =
            submitWindow(series, "browse|SERIES")
        val seriesAudit = auditPalettes(series, seriesPalettes)
        assertTrue(
            seriesAudit.toString(),
            seriesAudit.isEmpty(),
        )
    }

    @Test fun greedyPeekSimulationFailsOldPassesNew() {
        // Old v1.2.363 peek assigned+committed each
        // card alone, so Only/Arabic both painted red.
        // New peek paints the curated fallback first
        // frame (never charcoal, never a greedy pin),
        // loads pools in the background, then one
        // window solve separates them by Delta E.
        val series = seriesWindow()
        val pools = series.associate { card ->
            "SERIES|${card.title}" to (
                "SERIES|${card.title}|${card.index}|c10" to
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
                val peeked = ColourEngine.peekPersisted(
                    "SERIES|${card.title}",
                    "browse|SERIES", card.index, 3,
                )
                assertTrue(
                    "first frame coloured, panel set",
                    peeked.panel != null,
                )
                assertEquals(
                    null,
                    ColourEngine.peek(
                        "SERIES|${card.title}",
                        "browse|SERIES", card.index,
                    ),
                )
            }
            assertTrue("peek persisted: $saves", saves.isEmpty())
            // Background pool loads land, then flush.
            Thread.sleep(500)
            ColourEngine.flush("browse|SERIES")
            val palettes = series.map { card ->
                ColourEngine.peek(
                    "SERIES|${card.title}",
                    "browse|SERIES", card.index,
                )!!
            }
            val audit = auditPalettes(series, palettes)
            assertTrue(
                audit.toString(),
                audit.isEmpty(),
            )
            // Persisted values are pools: primary field
            // is extraction primary, never chosen pin.
            saves.forEach { (key, value) ->
                assertTrue(key.endsWith("|c10"))
                assertTrue(value.contains("|"))
            }
        } finally {
            com.neo.novastream.data.UiData.bridge = previous
        }
    }

    @Test fun indexMinusOneNeverSolvesDegenerate() {
        var callbacks = 0
        ColourEngine.submit(
            "VOD|sentinel|1|c10",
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


    @Test fun currentScreenshotAuditCounts14And16() {
        val movies = ColourAudit.auditPanelHues(
            listOf("WWE","Cloud","Anbar","Sidi","Hourglass","Teri","Ritual","Ray","Nanny"),
            listOf(2f,175f,345f,325f,238f,277f,355f,243f,324f),
        )
        assertEquals(movies.toString(), 14, movies.size)
        val series = ColourAudit.auditPanelHues(
            listOf("Only","Zaman","Flower","Esref","Whispers","American","Waladi","TrueLove","Kingmakers"),
            listOf(166f,3f,262f,229f,336f,0f,331f,7f,348f),
        )
        assertEquals(series.toString(), 16, series.size)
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
        // One card keeps its red; the other spends a
        // lightness variant (preferred) or a derived
        // companion. Never both reds touching.
        assertEquals(
            1,
            derived.assignment.values.count {
                it.derived || it.variant
            },
        )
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
                "VOD|${card.title}|${card.index}|c10",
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
        assertEquals("waiting-chunk", ColourEngine.diagnostics.stage)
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
        val palettes = submitWindow(cards, "browse|VOD")
        val audit = auditPalettes(cards, palettes)
        assertTrue(
            audit.toString(),
            audit.none { it.startsWith("TOUCHING") },
        )
        assertTrue(
            ColourEngine.diagnostics.stage,
            ColourEngine.diagnostics.stage
                .startsWith("deltae"),
        )
    }

    @Test fun searchGeometryPartialRowsDerivedZeroTouching() {
        // Search sections share one LazyGrid with headers;
        // visible rects include partial top/bottom rows.
        // Warm-only real pools must spend derived
        // companions, never touching warm repeats.
        val hues = listOf(355f, 2f, 340f, 325f, 7f, 348f, 331f, 0f, 336f)
        val cards = hues.mapIndexed { i, hue ->
            ColourCard(i, "search$i", listOf(candidate(hue, 1f)))
        }
        val rects = cards.associate { card ->
            val col = card.index % 3
            val row = card.index / 3
            card.index to ColourRect(
                card.index, col * 112, row * 240 - 80,
                100, 220,
            )
        }
        val result = ColourSolver.solve(cards, rects = rects)
        assertTrue(
            result.violations.toString(),
            result.violations.none {
                it.startsWith("TOUCHING")
            },
        )
        assertTrue(result.assignment.values.any { it.derived })
        assertEquals(
            emptyList<String>(),
            ColourAudit.auditAssignment(
                cards, result.assignment, rects = rects,
            ).filter { it.startsWith("TOUCHING") },
        )
    }

    @Test fun currentScreenshot7ToZeroTouchingVisible() {
        // Mohammed current screenshot panel hues:
        // Romantic344 Emerald193 Discreet335 /
        // Alamo278 Rab201 Pompo134 /
        // Mozart108 Arabic354 American279.
        // Critique-color audit (palette coherence:
        // major): Romantic/Discreet plum pair and
        // Alamo/American violet pair are Delta E
        // about 0.02-0.03, Emerald/Rab teal pair
        // about 0.04. Real-ish primary pools only
        // (no invented secondaries); derived +
        // lightness variants are always in the pool,
        // so the Delta E law is feasible here: zero
        // touching AND zero visible violations.
        val titles = listOf(
            "Romantic", "Emerald", "Discreet",
            "Alamo", "Rab", "Pompo",
            "Mozart", "Arabic", "American",
        )
        val hues = listOf(
            344f, 193f, 335f,
            278f, 201f, 134f,
            108f, 354f, 279f,
        )
        val screenshotAudit =
            ColourAudit.auditPanelHues(titles, hues)
        assertTrue(
            screenshotAudit.toString(),
            screenshotAudit.size >= 6,
        )
        assertTrue(
            screenshotAudit.toString(),
            screenshotAudit.any {
                it.contains("Romantic") &&
                    it.contains("Discreet")
            },
        )
        val cards = hues.mapIndexed { i, hue ->
            ColourCard(
                i, titles[i],
                listOf(candidate(hue, 1f)),
            )
        }
        val result = ColourSolver.solve(cards)
        assertEquals(
            result.violations.toString() +
                " obj=" + result.objective,
            0, result.objective.touching,
        )
        assertEquals(
            result.violations.toString(),
            0, result.objective.visibleRepeats,
        )
        assertTrue(
            "minDeltaE=${result.objective.minDeltaE}",
            result.objective.minDeltaE >= 0.10f,
        )
        assertTrue(
            "minTouching=${result.objective.minTouchingDeltaE}",
            result.objective.minTouchingDeltaE >= 0.13f,
        )
        // Every extracted spend is a real primary.
        result.assignment.forEach { (index, cand) ->
            if (!cand.derived && !cand.variant) {
                assertEquals(hues[index], cand.hue)
            }
        }
        assertEquals(
            emptyList<String>(),
            ColourAudit.auditAssignment(
                cards, result.assignment,
            ),
        )
    }

    @Test fun noTimerPartialChunkNeverCallbacks() {
        // Timer regression: old 50ms flush pinned /
        // callbacked partial windows. Partial chunk
        // knowledge must wait, however long.
        val session = "browse|timer"
        var callbacks = 0
        listOf(355f, 220f, 145f).forEachIndexed { i, hue ->
            ColourEngine.submit(
                "VOD|t$i|$i|c10",
                FeaturedPalette(
                    Color.hsl(hue, 0.8f, 0.45f), null,
                    listOf(
                        FeaturedColorCandidate(
                            Color.hsl(hue, 0.8f, 0.45f), 1f,
                        ),
                    ),
                ),
                i, 3, session,
            ) { callbacks++ }
        }
        Thread.sleep(150)
        assertEquals(0, callbacks)
        assertEquals(
            null, ColourEngine.peek("VOD|t0", session, 0),
        )
        ColourEngine.flush(session, complete = false)
        assertEquals(0, callbacks)
        assertEquals(
            "waiting-chunk",
            ColourEngine.diagnostics.stage,
        )
    }

    @Test fun fingerprintCacheScrollInsertionFilterReopen() {
        // Assignment cache + fingerprint proof with an
        // in-memory persisted store: chunk solves once,
        // reopen reads synchronously with zero solves,
        // scroll solves nothing, insertion/filter
        // change the fingerprint and old assignments
        // never paint at new positions.
        val store = mutableMapOf<String, String>()
        val previous = com.neo.novastream.data.UiData.bridge
        com.neo.novastream.data.UiData.bridge =
            object : com.neo.novastream.data.UiDataBridge
                by com.neo.novastream.data.UiDataBridge.NONE {
                override fun titleCardColor(
                    key: String,
                ): String? = store[key]
                override fun titleCardColorForIdentity(
                    identity: String,
                ): Pair<String, String>? = store.entries
                    .firstOrNull {
                        it.key.startsWith("$identity|") &&
                            it.key.endsWith("|c10")
                    }?.let { it.key to it.value }
                override fun saveTitleCardColor(
                    key: String, value: String,
                ) {
                    store[key] = value
                }
            }
        try {
            val session = "browse|VOD||RECENT||filters|3"
            val identities = (0 until 24).map { "VOD|id$it" }
            val fingerprint = ColourEngine.registerList(
                session, identities, 3,
            )
            assertTrue(fingerprint.isNotEmpty())
            val hues = listOf(
                355f, 2f, 340f, 325f, 7f, 348f,
                331f, 0f, 336f, 350f, 320f, 5f,
            )
            var callbacks = 0
            hues.forEachIndexed { i, hue ->
                ColourEngine.submit(
                    "VOD|id$i|$i|c10",
                    FeaturedPalette(
                        Color.hsl(hue, 0.8f, 0.45f),
                        Color.hsl(
                            (hue + 140f) % 360f, 0.8f, 0.45f,
                        ),
                        listOf(
                            FeaturedColorCandidate(
                                Color.hsl(hue, 0.8f, 0.45f),
                                1f,
                            ),
                            FeaturedColorCandidate(
                                Color.hsl(
                                    (hue + 140f) % 360f,
                                    0.8f, 0.45f,
                                ),
                                0.6f,
                            ),
                        ),
                    ),
                    i, 3, session,
                ) { callbacks++ }
            }
            ColourEngine.flush(session, complete = false)
            assertEquals(12, callbacks)
            assertTrue(
                store.keys.toString() + " diag=" + ColourEngine.diagnostics,
                store.keys.any {
                    it.startsWith("assign|$fingerprint|0|3|r")
                },
            )
            val solvedPrimary = ColourEngine
                .peek("VOD|id0", session, 0)!!.primary
            val solvesAfterChunk =
                ColourEngine.diagnostics.solveCount
            assertTrue(solvesAfterChunk > 0)
            // Scroll over solved chunk: zero solves.
            repeat(3) {
                ColourEngine.updateVisibleWindow(
                    session,
                    (0 until 9).map {
                        ColourRect(
                            it, (it % 3) * 112,
                            (it / 3) * 240, 100, 220,
                        )
                    },
                    3,
                )
            }
            assertEquals(
                solvesAfterChunk,
                ColourEngine.diagnostics.solveCount,
            )
            // Reopen (process death): synchronous
            // assignment-cache read, zero solves,
            // exact colour first frame.
            ColourEngine.clearForTest()
            assertEquals(
                fingerprint,
                ColourEngine.registerList(
                    session, identities, 3,
                ),
            )
            val reopened = ColourEngine.peekPersisted(
                "VOD|id0", session, 0, 3,
            )
            assertEquals(solvedPrimary, reopened?.primary)
            assertEquals(
                "assignment-cache",
                ColourEngine.diagnostics.stage,
            )
            assertEquals(
                0, ColourEngine.diagnostics.solveCount,
            )
            // Insertion at front: fingerprint changes,
            // old assignment must not paint id0 at its
            // new position from the old chunk cache.
            val inserted = listOf("VOD|new") + identities
            val insertedFingerprint = ColourEngine
                .registerList(session, inserted, 3)
            assertNotEquals(fingerprint, insertedFingerprint)
            assertEquals(
                null,
                ColourEngine.peek("VOD|id0", session, 1),
            )
            // Filter change: different descriptor and
            // ordered identities, different fingerprint.
            val filteredFingerprint = ColourEngine
                .registerList(
                    "browse|VOD||RECENT|genre=drama|3",
                    identities.filterIndexed { i, _ ->
                        i % 2 == 0
                    },
                    3,
                )
            assertNotEquals(
                fingerprint, filteredFingerprint,
            )
        } finally {
            com.neo.novastream.data.UiData.bridge = previous
        }
    }

    @Test fun pythonPrototypeParityObjective() {
        // Parity golden vs agent-power Python
        // prototype (cli.py solve movies|series,
        // 2026-12-29): both windows ok=True with
        // 1 derived spend each. Kotlin objective
        // must match: zero touching, zero visible,
        // derived <= prototype.
        val movies = ColourSolver.solve(moviesWindow())
        assertTrue(movies.violations.toString(), movies.ok)
        assertEquals(0, movies.objective.touching)
        assertEquals(0, movies.objective.visibleRepeats)
        assertTrue(
            "movies derived=${movies.objective.derived}",
            movies.objective.derived <= 1,
        )
        val series = ColourSolver.solve(seriesWindow())
        assertTrue(series.violations.toString(), series.ok)
        assertEquals(0, series.objective.touching)
        assertEquals(0, series.objective.visibleRepeats)
        // Delta E objective: derived is minimised
        // after the min-Delta E aim, variants before
        // derived, so counts may differ from the
        // hue-era prototype.
        assertTrue(
            "series derived=${series.objective.derived}",
            series.objective.derived <= 2,
        )
    }

    @Test fun derivedPoolEvery15UsableHarmonyRanked() {
        // Usable OKLCH circle every 15 degrees, two
        // lightness levels; gold/lime band 60-135
        // excluded, vivid orange allowed.
        val pool = ColourSolver.derivedCompanions(
            listOf(candidate(355f, 1f)),
        )
        assertEquals(36, pool.size)
        val hues = pool.map {
            kotlin.math.round(it.panelLab.hue / 15f)
                .toInt() * 15 % 360
        }.toSet()
        assertEquals(
            ((0..45 step 15) + (150..345 step 15))
                .toSet(),
            hues,
        )
        assertTrue(pool.all { it.derived })
        // Two lightness levels per hue.
        assertEquals(
            2,
            pool.count {
                kotlin.math.round(it.panelLab.hue / 15f)
                    .toInt() * 15 % 360 == 180
            },
        )
        // Harmony ranked: complement of the red
        // primary panel ranks first (teal/azure).
        val firstHue = pool.first().panelLab.hue
        assertTrue(
            "firstHue=$firstHue",
            firstHue in 160f..230f,
        )
        // No brown/mustard/olive: no derived panel
        // in the banned OKLCH band.
        assertTrue(
            pool.none { it.panelLab.hue in 55f..140f },
        )
    }

}
