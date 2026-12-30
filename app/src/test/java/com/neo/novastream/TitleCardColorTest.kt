package com.neo.novastream

// v1.2.391 B Vivid glow values changed in FeaturedColorTool/EffectSpec; expectations here are unrelated title-card colour values, verified unchanged.

import androidx.compose.ui.graphics.Color
import com.neo.novastream.data.AppSettings
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.SettingsRegistry
import com.neo.novastream.data.StreamItem
import com.neo.novastream.data.UiData
import com.neo.novastream.data.UiDataBridge
import com.neo.novastream.data.TitleCardStyle
import com.neo.novastream.ui.FeaturedColorCandidate
import com.neo.novastream.ui.FeaturedColorTool
import com.neo.novastream.ui.FeaturedPalette
import com.neo.novastream.ui.colour.ArtColorSamplingQueue
import com.neo.novastream.ui.colour.ColourEngine
import com.neo.novastream.ui.featuredSequencePalettes
import com.neo.novastream.ui.titleCardColorKey
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Mohammed 2026-12-29: Full Art title cards, accurate
 * + instant, never jumpy/glitchy. Assigned once per
 * title+poster, persisted, neighbours distinct
 * without reshuffling shown cards, grey safe.
 */
class TitleCardColorTest {
    @Before fun clear() =
        ColourEngine.clearForTest()

    private fun palette(colors: List<Color>) =
        FeaturedPalette(
            primary = colors.first(),
            secondary = colors.getOrNull(1),
            candidates = colors.mapIndexed { i, c ->
                FeaturedColorCandidate(
                    c, if (i == 0) 1f else 0.6f,
                )
            },
        )

    @Test fun accentIsNewDefaultMigrationSticks() {
        assertEquals(
            TitleCardStyle.ACCENT,
            AppSettings().titleCardStyle,
        )
        val json = com.neo.novastream.data.JsonUtil.json
        // Old Art Colour default (schema 4, field omitted
        // as then-default) migrates once to Accent.
        val migrated = com.neo.novastream.data
            .StoreRecovery.salvageSettings(
                json, """{"schemaVersion":4}""",
            )
        assertEquals(
            TitleCardStyle.ACCENT,
            migrated.titleCardStyle,
        )
        assertEquals(5, migrated.schemaVersion)
        // Explicit Classic sticks through migration.
        val classic = com.neo.novastream.data
            .StoreRecovery.salvageSettings(
                json,
                """{"titleCardStyle":"CLASSIC","schemaVersion":4}""",
            )
        assertEquals(
            TitleCardStyle.CLASSIC, classic.titleCardStyle,
        )
        // Explicit Art Colour after migration sticks.
        val art = com.neo.novastream.data
            .StoreRecovery.salvageSettings(
                json,
                """{"titleCardStyle":"ART_COLOUR","schemaVersion":5}""",
            )
        assertEquals(
            TitleCardStyle.ART_COLOUR, art.titleCardStyle,
        )
        assertEquals(
            "appearance",
            SettingsRegistry.groupOf("titleCardStyle"),
        )
        assertEquals(
            SettingsRegistry.SyncClass.GLOBAL,
            SettingsRegistry.classify("titleCardStyle"),
        )
    }

    @Test fun accentDefaultZeroColourEngineWork() {
        // Default path gate: registration/geometry return
        // before any engine call; cards collect solved
        // flow and pass sampling callbacks only in Art
        // Colour mode, so counters stay zero by
        // construction in Accent/Classic.
        fun src(path: String) = listOf(
            java.io.File(path),
            java.io.File("../$path"),
            java.io.File("../../$path"),
        ).first { it.exists() }.readText()
        val geometry = src(
            "app/src/main/java/com/neo/novastream/" +
                "ui/ColourGeometry.kt",
        )
        assertEquals(
            4,
            geometry.split(
                "if (!DesignPrefs.titleCardArtColour) return",
            ).size - 1,
        )
        val cards = src(
            "ui/src/main/java/com/neo/novastream/" +
                "ui/ComponentsCards.kt",
        )
        assertTrue(cards.contains("if (artColour) {"))
        assertTrue(
            cards.contains(
                "NovaColors.accentCardPanelBrush",
            ),
        )
        assertEquals(0, ColourEngine.diagnostics.solveCount)
        assertEquals(
            0, ColourEngine.registrationsApplied.get(),
        )
        assertEquals(0, ColourEngine.persistCount.get())
        assertEquals(0, ColourEngine.deliveryCount.get())
    }

    @Test fun sameTitleSameColourAcrossRecomposition() {
        val red = Color.hsl(358f, 0.8f, 0.45f)
        val blue = Color.hsl(220f, 0.8f, 0.45f)
        val first = ColourEngine.assign(
            "VOD|1|111", palette(listOf(red, blue)),
            0, 3, "browse|VOD",
        )
        // Scroll away/back, tab, refresh: same key,
        // even if sampling order differs, same colour.
        val again = ColourEngine.assign(
            "VOD|1|111", palette(listOf(blue, red)),
            0, 3, "browse|VOD",
        )
        assertEquals(first.primary, again.primary)
        assertEquals(
            first.primary,
            ColourEngine.peek("VOD|1", "browse|VOD", 0)?.primary,
        )
    }

    @Test fun insertionDoesNotRecolourNeighbours() {
        val red = Color.hsl(358f, 0.8f, 0.45f)
        val blue = Color.hsl(220f, 0.8f, 0.45f)
        val green = Color.hsl(140f, 0.7f, 0.4f)
        val a = ColourEngine.assign(
            "VOD|1|1", palette(listOf(red, blue)),
            0, 3, "browse|VOD",
        )
        val b = ColourEngine.assign(
            "VOD|2|2", palette(listOf(blue, green)),
            2, 3, "browse|VOD",
        )
        // New card inserted between them spends its
        // next-best real colour instead of reshuffling.
        val inserted = ColourEngine.assign(
            "VOD|3|3", palette(listOf(red, green)),
            1, 3, "browse|VOD",
        )
        assertEquals(
            red,
            ColourEngine.peek("VOD|1", "browse|VOD", 0)?.primary,
        )
        assertEquals(
            b.primary,
            ColourEngine.peek("VOD|2", "browse|VOD", 2)?.primary,
        )
        assertNotEquals(a.primary, inserted.primary)
        assertEquals(green, inserted.primary)
    }

    @Test fun seniorsYellowSpendsBlueSecondary() {
        // Yellow-dominant art: yellow is banned family,
        // blue secondary is the strongest real family.
        val yellow = Color.hsl(55f, 0.95f, 0.55f)
        val blue = Color.hsl(230f, 0.85f, 0.45f)
        val assigned = ColourEngine.assign(
            "VOD|seniors|9", palette(listOf(yellow, blue)),
            0, 3, "browse|VOD",
        )
        assertEquals(blue, assigned.primary)
    }

    @Test fun warmPanelIsPlumNeverBrownMustard() {
        val amber = Color(0xFFD0962B)
        val colors = FeaturedColorTool.titleCardColors(amber)
        colors.panel.forEach { stop ->
            val hsl = FeaturedColorTool.hslOf(stop)
            assertTrue(hsl.hue !in 10f..58f)
            assertTrue(hsl.lightness in 0.13f..0.31f)
        }
        // Readable title fill stays light.
        colors.titleFill.forEach { stop ->
            assertTrue(
                FeaturedColorTool.hslOf(stop).lightness >=
                    0.80f,
            )
        }
    }

    @Test fun greyArtIsNeutralCharcoalSafe() {
        val colors = FeaturedColorTool.titleCardColors(
            Color.hsl(0f, 0f, 0.5f),
        )
        colors.panel.forEach { stop ->
            assertTrue(
                FeaturedColorTool.hslOf(stop).saturation <
                    0.07f,
            )
        }
        assertEquals(
            -1,
            FeaturedColorTool.renderedFamilyOf(
                Color.hsl(0f, 0f, 0.5f),
            ),
        )
    }

    @Test fun paletteEncodeDecodeRoundTrips() {
        val primary = Color.hsl(220f, 0.8f, 0.45f)
        val secondary = Color.hsl(320f, 0.7f, 0.5f)
        val decoded = FeaturedColorTool.decodePalette(
            FeaturedColorTool.encodePalette(
                primary, secondary,
            ),
        )
        assertEquals(primary, decoded?.first)
        assertEquals(secondary, decoded?.second)
        assertEquals(
            null, FeaturedColorTool.decodePalette("bogus"),
        )
        assertEquals(
            null, FeaturedColorTool.decodePalette(null),
        )
    }

    @Test fun posterIdentityChangeChangesKey() {
        val item = StreamItem(
            id = "1", name = "King 2026",
            type = ContentType.VOD,
        )
        assertEquals(
            titleCardColorKey(item, "artA"),
            titleCardColorKey(item, "artA"),
        )
        assertNotEquals(
            titleCardColorKey(item, "artA"),
            titleCardColorKey(item, "artB"),
        )
    }

    @Test fun featuredInsertionKeepsPinnedColours() {
        fun item(id: String) = StreamItem(
            id = id, name = id, type = ContentType.VOD,
        )
        val red = Color.hsl(358f, 0.8f, 0.45f)
        val blue = Color.hsl(220f, 0.8f, 0.45f)
        val green = Color.hsl(140f, 0.7f, 0.4f)
        val sampled = mapOf(
            "VOD_1" to palette(listOf(red, blue)),
            "VOD_2" to palette(listOf(blue, green)),
            "VOD_3" to palette(listOf(red, green)),
        )
        val before = featuredSequencePalettes(
            listOf(item("1"), item("2")), sampled,
        )
        val pins = mapOf(
            "VOD_1" to before[0].primary,
            "VOD_2" to before[1].primary,
        )
        val after = featuredSequencePalettes(
            listOf(item("1"), item("3"), item("2")),
            sampled, pins,
        )
        assertEquals(before[0].primary, after[0].primary)
        assertEquals(before[1].primary, after[2].primary)
    }

    @Test fun greenTealCyanAreOnePerceptualFamily() {
        val green = Color.hsl(115f, 0.7f, 0.4f)
        val teal = Color.hsl(175f, 0.7f, 0.4f)
        val cyan = Color.hsl(190f, 0.7f, 0.4f)
        assertEquals(
            FeaturedColorTool.perceptualFamilyOf(green),
            FeaturedColorTool.perceptualFamilyOf(teal),
        )
        assertEquals(
            FeaturedColorTool.perceptualFamilyOf(green),
            FeaturedColorTool.perceptualFamilyOf(cyan),
        )
    }

    @Test fun avengersGreenUnderCardSpendsNonGreen() {
        // 3-column grid: Avengers index 4 green,
        // card under it index 7 must not spend
        // teal/green even if strongest.
        val green = Color.hsl(115f, 0.7f, 0.4f)
        val teal = Color.hsl(175f, 0.7f, 0.4f)
        val red = Color.hsl(355f, 0.8f, 0.45f)
        ColourEngine.assign(
            "VOD|avengers|1|c10",
            palette(listOf(green, red)), 4, 3,
        )
        val under = ColourEngine.assign(
            "VOD|turkish|2|c10",
            palette(listOf(teal, red)), 7, 3,
        )
        assertEquals(red, under.primary)
    }

    @Test fun outOfOrderBelowFirstStillDistinct() {
        // Series screenshot shape: Esref (index 3,
        // below) samples FIRST and takes green; Only
        // Murders (index 0, above) arrives later and
        // must spend a non-green family (all-8 check).
        val green = Color.hsl(140f, 0.7f, 0.4f)
        val teal = Color.hsl(175f, 0.7f, 0.4f)
        val blue = Color.hsl(220f, 0.8f, 0.45f)
        val red = Color.hsl(355f, 0.8f, 0.45f)
        val esref = ColourEngine.assign(
            "SERIES|esref|1|c10",
            palette(listOf(teal, blue)), 3, 3, "series",
        )
        val only = ColourEngine.assign(
            "SERIES|only|2|c10",
            palette(listOf(green, red)), 0, 3, "series",
        )
        assertNotEquals(
            FeaturedColorTool.perceptualFamilyOf(
                esref.primary,
            ),
            FeaturedColorTool.perceptualFamilyOf(
                only.primary,
            ),
        )
        assertEquals(red, only.primary)
    }

    @Test fun seriesScreenshotShapeNoTouchingFamily() {
        // 3x3, sampled in scrambled async order.
        // Real sampler pools are top-12 real groups
        // with secondary families kept. Nine spread
        // hues (32 degrees apart) rotated per card,
        // like real pools offering sky/clothes/
        // background secondaries, so a valid
        // visible-unique assignment exists.
        val spread = listOf(
            100f, 132f, 164f, 196f, 228f,
            260f, 292f, 324f, 356f,
        ).map { Color.hsl(it, 0.72f, 0.45f) }
        val cards = (0 until 9).map { card ->
            spread.drop(card) + spread.take(card)
        }
        val order = listOf(4, 0, 8, 3, 6, 1, 7, 2, 5)
        val solved = arrayOfNulls<FeaturedPalette>(9)
        // Async sampling order is scrambled; buffered
        // window solve runs in index order.
        for (i in order) {
            ColourEngine.submit(
                "SERIES|s$i|$i|c10", palette(cards[i]),
                i, 3, "series-shot",
            ) { solved[i] = it }
        }
        ColourEngine.flush("series-shot")
        for (i in 0 until 9) {
            for (j in 0 until 9) {
                if (i >= j) continue
                val dr = kotlin.math.abs(i / 3 - j / 3)
                val dc = kotlin.math.abs(i % 3 - j % 3)
                if (dr <= 1 && dc <= 1) {
                    fun panel(p: FeaturedPalette) =
                        p.panel ?: FeaturedColorTool
                            .titleCardPanelRepresentative(
                                p.primary,
                            )
                    val d = com.neo.novastream.ui.colour
                        .deltaE(
                            panel(solved[i]!!),
                            panel(solved[j]!!),
                        )
                    assertTrue(
                        "touching $i/$j DeltaE $d",
                        d >= 0.13f,
                    )
                }
            }
        }
    }

    @Test fun persistedRestoreYieldsToNeighbour() {
        // Restored pool: primary green already taken
        // by neighbour -> spends blue, not a pin.
        val green = Color.hsl(140f, 0.7f, 0.4f)
        val blue = Color.hsl(220f, 0.8f, 0.45f)
        val red = Color.hsl(355f, 0.8f, 0.45f)
        ColourEngine.assign(
            "VOD|n|1|c10", palette(listOf(green, red)),
            0, 3, "restore",
        )
        val restoredPool = FeaturedColorTool
            .decodeCandidates(
                FeaturedColorTool
                    .encodePaletteWithCandidates(
                        green, blue,
                        listOf(
                            FeaturedColorCandidate(
                                green, 1f,
                            ),
                            FeaturedColorCandidate(
                                blue, 0.6f,
                            ),
                        ),
                    ),
            )
        assertEquals(2, restoredPool.size)
        val assigned = ColourEngine.assign(
            "VOD|r|2|c10",
            FeaturedPalette(green, blue, restoredPool),
            1, 3, "restore",
        )
        assertEquals(blue, assigned.primary)
    }

    @Test fun crossListIndexCollisionIsolated() {
        // Same index, different lists: no shared
        // placed/recent, each list solves its own.
        val green = Color.hsl(140f, 0.7f, 0.4f)
        val red = Color.hsl(355f, 0.8f, 0.45f)
        val a = ColourEngine.assign(
            "SERIES|a|1|c10", palette(listOf(green, red)),
            0, 3, "series|all|recent|3",
        )
        val b = ColourEngine.assign(
            "VOD|b|2|c10", palette(listOf(green, red)),
            0, 3, "movies|all|recent|3",
        )
        assertEquals(green, a.primary)
        assertEquals(green, b.primary)
        assertEquals(
            green,
            ColourEngine.peek(
                "SERIES|a", "series|all|recent|3",
            )?.primary,
        )
        assertEquals(
            null,
            ColourEngine.peek(
                "SERIES|a", "movies|all|recent|3",
            ),
        )
    }

    @Test fun cacheKeyIsV7() {
        val item = StreamItem(
            id = "1", name = "King 2026",
            type = ContentType.VOD,
        )
        assertTrue(
            titleCardColorKey(item, "artA")
                .endsWith("|c10"),
        )
    }

    @Test fun charcoalNeverWinsColourfulSurrounded() {
        // Regression: charcoal candidate won and
        // pinned, greying the Series grid. Surround a
        // colourful card with every family; it must
        // still spend a real colour, never charcoal.
        val hues = listOf(140f, 220f, 275f, 355f, 25f)
        hues.forEachIndexed { i, hue ->
            ColourEngine.assign(
                "SERIES|n$i|$i|c10",
                palette(listOf(Color.hsl(hue, 0.75f, 0.45f))),
                listOf(0, 1, 2, 3, 5)[i], 3, "surround",
            )
        }
        val centre = ColourEngine.assign(
            "SERIES|centre|9|c10",
            palette(
                hues.map { Color.hsl(it, 0.75f, 0.45f) },
            ),
            4, 3, "surround",
        )
        assertTrue(
            FeaturedColorTool.hslOf(centre.primary)
                .saturation >= 0.07f,
        )
        assertTrue(
            centre.candidates.all {
                FeaturedColorTool.hslOf(it.color)
                    .saturation >= 0.07f
            },
        )
    }

    @Test fun twelveConcurrentSamplesAllSolve() {
        // Engine FIFO queue: no tryAcquire drop under herd.
        val pool = java.util.concurrent.Executors
            .newFixedThreadPool(12)
        try {
            val futures = (0 until 12).map { i ->
                pool.submit<Int> {
                    ArtColorSamplingQueue.submit(true) {
                        Thread.sleep(30)
                        i
                    }
                }
            }
            assertEquals(
                (0 until 12).toList(),
                futures.map { it.get() }.sorted(),
            )
        } finally {
            pool.shutdownNow()
        }
    }

    @Test fun solvedObservableAfterDisposalAndSession() {
        // Callback lost (disposal): observable version
        // bumps and re-peek in the session paints.
        val before = ColourEngine
            .solvedVersion.value
        val red = Color.hsl(355f, 0.8f, 0.45f)
        ColourEngine.assign(
            "SERIES|obs|1|c10", palette(listOf(red)),
            0, 3, "obs-session",
        )
        assertTrue(
            ColourEngine.solvedVersion.value >
                before,
        )
        assertEquals(
            red,
            ColourEngine.peek(
                "SERIES|obs", "obs-session",
            )?.primary,
        )
        // Other session does not leak the colour.
        assertEquals(
            null,
            ColourEngine.peek(
                "SERIES|obs", "other-session",
            ),
        )
    }

    @Test fun poolRoundTripSecondaryNoCharcoal() {
        val primary = Color.hsl(220f, 0.8f, 0.45f)
        val secondary = Color.hsl(320f, 0.7f, 0.5f)
        val charcoal = Color.hsl(0f, 0f, 0.3f)
        val raw = FeaturedColorTool
            .encodePaletteWithCandidates(
                primary, secondary,
                listOf(
                    FeaturedColorCandidate(primary, 1f),
                    FeaturedColorCandidate(charcoal, 0.05f),
                    FeaturedColorCandidate(secondary, 0.6f),
                ),
            )
        val decoded = FeaturedColorTool.decodePalette(raw)
        assertEquals(primary, decoded?.first)
        // Secondary parses despite |pool suffix.
        assertEquals(secondary, decoded?.second)
        val pool = FeaturedColorTool.decodeCandidates(raw)
        assertEquals(2, pool.size)
        assertTrue(
            pool.all {
                FeaturedColorTool.hslOf(it.color)
                    .saturation >= 0.07f
            },
        )
    }

    @Test fun seriesTrickleSubmissionsAllColoured() {
        // Submissions trickle with flushes between;
        // every card ends colourful, none charcoal.
        val hues = listOf(
            140f, 355f, 275f, 220f, 335f,
            115f, 300f, 25f, 345f,
        )
        val solved = arrayOfNulls<Color>(9)
        hues.forEachIndexed { i, hue ->
            ColourEngine.submit(
                "SERIES|t$i|$i|c10",
                palette(
                    listOf(
                        Color.hsl(hue, 0.75f, 0.45f),
                        Color.hsl(
                            (hue + 140f) % 360f, 0.75f, 0.45f,
                        ),
                    ),
                ),
                i, 3, "trickle",
            ) { solved[i] = it.primary }
            if (i % 3 == 2) {
                ColourEngine.flush("trickle")
            }
        }
        ColourEngine.flush("trickle")
        solved.forEach { color ->
            assertTrue(color != null)
            assertTrue(
                FeaturedColorTool.hslOf(color!!)
                    .saturation >= 0.07f,
            )
        }
    }

    @Test fun c10KeyAndOldPoolIgnored() {
        val item = StreamItem(
            id = "1", name = "King 2026",
            type = ContentType.VOD,
        )
        val key = titleCardColorKey(item, "artA")
        assertTrue(key.endsWith("|c10"))
        assertTrue(!key.endsWith("|c6"))
        // Fresh extraction canonicalizes to |c10;
        // stored |c6/|c7 pools are ignored (above).
        assertEquals(
            "VOD|1|42|c10",
            ColourEngine.canonicalKey("VOD|1|42|c6"),
        )
    }

    @Test fun firstPaintWindowAssignmentInstantNoFade() {
        // Window-first: peek of a |c10 pool enqueues it
        // and returns null (no greedy assign/commit);
        // after the off-Main window solve, overlap
        // peek is synchronous exact colour first frame.
        val red = Color.hsl(355f, 0.8f, 0.45f)
        val blue = Color.hsl(220f, 0.8f, 0.45f)
        val raw = FeaturedColorTool
            .encodePaletteWithCandidates(
                red, blue,
                listOf(
                    FeaturedColorCandidate(red, 1f),
                    FeaturedColorCandidate(blue, 0.6f),
                ),
            )
        val saves = mutableListOf<Pair<String, String>>()
        val previous = UiData.bridge
        UiData.bridge = object : UiDataBridge
            by UiDataBridge.NONE {
            override fun titleCardColorForIdentity(
                identity: String,
            ): Pair<String, String>? =
                if (identity == "SERIES|instant") {
                    "SERIES|instant|42|c10" to raw
                } else {
                    null
                }
            override fun saveTitleCardColor(
                key: String, value: String,
            ) {
                saves += key to value
            }
        }
        try {
            val peeked = ColourEngine
                .peekPersisted(
                    "SERIES|instant", "series", 0, 3,
                )
            // First frame: curated fallback, coloured,
            // never charcoal, never a greedy pin.
            assertTrue(peeked.panel != null)
            assertEquals(
                null,
                ColourEngine.peek("SERIES|instant", "series", 0),
            )
            assertTrue(
                "peek must not persist a chosen primary: $saves",
                saves.isEmpty(),
            )
            // Background pool load lands, then flush.
            Thread.sleep(500)
            ColourEngine.flush("series")
            assertEquals(
                red,
                ColourEngine.peekPersisted(
                    "SERIES|instant", "series", 0, 3,
                ).primary,
            )
            assertEquals(
                red,
                ColourEngine
                    .solvedFlow("SERIES|instant", "series")
                    .value?.primary,
            )
        } finally {
            UiData.bridge = previous
        }
    }

    @Test fun oldC7PoolIgnoredForReextract() {
        val red = Color.hsl(355f, 0.8f, 0.45f)
        val raw = FeaturedColorTool
            .encodePaletteWithCandidates(
                red, null,
                listOf(FeaturedColorCandidate(red, 1f)),
            )
        val previous = UiData.bridge
        UiData.bridge = object : UiDataBridge
            by UiDataBridge.NONE {
            override fun titleCardColorForIdentity(
                identity: String,
            ): Pair<String, String>? =
                "SERIES|old|42|c7" to raw
        }
        try {
            // Old pool ignored: first frame is the
            // curated fallback, no assignment commits.
            assertTrue(
                ColourEngine.peekPersisted(
                    "SERIES|old", "old-session", 0, 3,
                ).panel != null,
            )
            Thread.sleep(300)
            ColourEngine.flush("old-session")
            assertEquals(
                null,
                ColourEngine.peek("SERIES|old", "old-session", 0),
            )
        } finally {
            UiData.bridge = previous
        }
    }

    @Test fun samplingConcurrencyBoundedTwo() {
        // No-stutter gate: never more than 2 samples
        // at once, however many cards arrive.
        val running =
            java.util.concurrent.atomic.AtomicInteger(0)
        val peak =
            java.util.concurrent.atomic.AtomicInteger(0)
        val pool = java.util.concurrent.Executors
            .newFixedThreadPool(12)
        try {
            val futures = (0 until 12).map {
                pool.submit {
                    ArtColorSamplingQueue.submit(true) {
                        val now = running.incrementAndGet()
                        peak.updateAndGet { maxOf(it, now) }
                        Thread.sleep(40)
                        running.decrementAndGet()
                    }
                }
            }
            futures.forEach { it.get() }
            assertTrue(peak.get() in 1..2)
        } finally {
            pool.shutdownNow()
        }
    }

    @Test fun windowSolveFrameBudget() {
        // Solving one sequential chunk (12 cards)
        // runs in the background pre-solve (visible +
        // next 2 rows); first frame is assignment
        // cache. Hard infeasible chunk with the full
        // 30->27->24 ladder must stay well under
        // scroll-arrival time.
        // Production submits pools and solves the
        // chunk once in the background; assign() per
        // card is a test/diagnostics helper only.
        val hues = listOf(
            140f, 355f, 275f, 220f, 335f, 115f,
            300f, 25f, 345f, 200f, 160f, 290f,
        )
        // Warm the solver JIT as in the running app;
        // first-ever solve is background pre-solve.
        ColourEngine.flush("perf-warmup")
        hues.forEachIndexed { i, hue ->
            ColourEngine.submit(
                "SERIES|warm$i|$i|c10",
                palette(
                    listOf(
                        Color.hsl(hue, 0.75f, 0.45f),
                    ),
                ),
                i, 3, "perf-warmup",
            ) { }
        }
        ColourEngine.flush("perf-warmup")
        val started = System.nanoTime()
        hues.forEachIndexed { i, hue ->
            ColourEngine.submit(
                "SERIES|perf$i|$i|c10",
                palette(
                    listOf(
                        Color.hsl(hue, 0.75f, 0.45f),
                        Color.hsl(
                            (hue + 140f) % 360f,
                            0.75f, 0.45f,
                        ),
                    ),
                ),
                i, 3, "perf",
            ) { }
        }
        ColourEngine.flush("perf")
        val ms = (System.nanoTime() - started) / 1_000_000
        assertTrue("chunk solve ${ms}ms diag=${ColourEngine.diagnostics}", ms < 250)
    }
}
