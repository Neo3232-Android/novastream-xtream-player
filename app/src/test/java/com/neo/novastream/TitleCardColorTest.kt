package com.neo.novastream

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
import com.neo.novastream.ui.ArtColorSamplingQueue
import com.neo.novastream.ui.TitleCardColorAssignment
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
        TitleCardColorAssignment.clearForTest()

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

    @Test fun artColourIsNewDefaultAndClassicSticks() {
        assertEquals(
            TitleCardStyle.ART_COLOUR,
            AppSettings().titleCardStyle,
        )
        // Older stored JSON without the field migrates
        // once to the new default.
        val migrated = Json { ignoreUnknownKeys = true }
            .decodeFromString<AppSettings>("{}")
        assertEquals(
            TitleCardStyle.ART_COLOUR,
            migrated.titleCardStyle,
        )
        // Explicit Classic choice is preserved.
        val classic = Json { ignoreUnknownKeys = true }
            .decodeFromString<AppSettings>(
                """{"titleCardStyle":"CLASSIC"}""",
            )
        assertEquals(
            TitleCardStyle.CLASSIC, classic.titleCardStyle,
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

    @Test fun sameTitleSameColourAcrossRecomposition() {
        val red = Color.hsl(358f, 0.8f, 0.45f)
        val blue = Color.hsl(220f, 0.8f, 0.45f)
        val first = TitleCardColorAssignment.assign(
            "VOD|1|111", palette(listOf(red, blue)),
        )
        // Scroll away/back, tab, refresh: same key,
        // even if sampling order differs, same colour.
        val again = TitleCardColorAssignment.assign(
            "VOD|1|111", palette(listOf(blue, red)),
        )
        assertEquals(first.primary, again.primary)
        assertEquals(
            first.primary,
            TitleCardColorAssignment.peek("VOD|1")?.primary,
        )
    }

    @Test fun insertionDoesNotRecolourNeighbours() {
        val red = Color.hsl(358f, 0.8f, 0.45f)
        val blue = Color.hsl(220f, 0.8f, 0.45f)
        val green = Color.hsl(140f, 0.7f, 0.4f)
        val a = TitleCardColorAssignment.assign(
            "VOD|1|1", palette(listOf(red, blue)),
        )
        val b = TitleCardColorAssignment.assign(
            "VOD|2|2", palette(listOf(blue, green)),
        )
        // New card inserted between them spends its
        // next-best real colour instead of reshuffling.
        val inserted = TitleCardColorAssignment.assign(
            "VOD|3|3", palette(listOf(red, green)),
        )
        assertEquals(
            red,
            TitleCardColorAssignment.peek("VOD|1")?.primary,
        )
        assertEquals(
            b.primary,
            TitleCardColorAssignment.peek("VOD|2")?.primary,
        )
        assertNotEquals(a.primary, inserted.primary)
        assertEquals(green, inserted.primary)
    }

    @Test fun seniorsYellowSpendsBlueSecondary() {
        // Yellow-dominant art: yellow is banned family,
        // blue secondary is the strongest real family.
        val yellow = Color.hsl(55f, 0.95f, 0.55f)
        val blue = Color.hsl(230f, 0.85f, 0.45f)
        val assigned = TitleCardColorAssignment.assign(
            "VOD|seniors|9", palette(listOf(yellow, blue)),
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
        TitleCardColorAssignment.assign(
            "VOD|avengers|1|c6",
            palette(listOf(green, red)), 4, 3,
        )
        val under = TitleCardColorAssignment.assign(
            "VOD|turkish|2|c6",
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
        val esref = TitleCardColorAssignment.assign(
            "SERIES|esref|1|c6",
            palette(listOf(teal, blue)), 3, 3, "series",
        )
        val only = TitleCardColorAssignment.assign(
            "SERIES|only|2|c6",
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
        val green = Color.hsl(140f, 0.7f, 0.4f)
        val teal = Color.hsl(175f, 0.7f, 0.4f)
        val blue = Color.hsl(220f, 0.8f, 0.45f)
        val violet = Color.hsl(275f, 0.7f, 0.45f)
        val red = Color.hsl(355f, 0.8f, 0.45f)
        val rose = Color.hsl(335f, 0.75f, 0.45f)
        val plum = Color.hsl(300f, 0.7f, 0.4f)
        val orange = Color.hsl(25f, 0.85f, 0.45f)
        val charcoal = Color.hsl(0f, 0f, 0.3f)
        // Real sampler pools are top-8 distinct-family;
        // five here so a non-clashing family exists.
        val cards = listOf(
            listOf(green, red, blue, violet, rose),
            listOf(red, violet, blue, green, rose),
            listOf(violet, blue, red, green, rose),
            listOf(teal, blue, violet, red, rose),
            listOf(teal, blue, violet, red, green),
            listOf(teal, green, violet, blue, rose),
            listOf(rose, plum, blue, green, violet),
            listOf(plum, blue, green, red, violet),
            listOf(red, orange, violet, blue, green),
        )
        val order = listOf(4, 0, 8, 3, 6, 1, 7, 2, 5)
        val solved = arrayOfNulls<Color>(9)
        // Async sampling order is scrambled; buffered
        // window solve runs in index order.
        for (i in order) {
            TitleCardColorAssignment.submit(
                "SERIES|s$i|$i|c6", palette(cards[i]),
                i, 3, "series-shot",
            ) { solved[i] = it.primary }
        }
        TitleCardColorAssignment.flush("series-shot")
        for (i in 0 until 9) {
            for (j in 0 until 9) {
                if (i >= j) continue
                val dr = kotlin.math.abs(i / 3 - j / 3)
                val dc = kotlin.math.abs(i % 3 - j % 3)
                if (dr <= 1 && dc <= 1) {
                    val fi = FeaturedColorTool
                        .perceptualFamilyOf(solved[i]!!)
                    val fj = FeaturedColorTool
                        .perceptualFamilyOf(solved[j]!!)
                    assertTrue(
                        "touching $i/$j family $fi hues " +
                            solved.map {
                                FeaturedColorTool
                                    .renderedHueOf(it!!)
                            },
                        fi < 0 || fj < 0 || fi != fj,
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
        TitleCardColorAssignment.assign(
            "VOD|n|1|c6", palette(listOf(green, red)),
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
        val assigned = TitleCardColorAssignment.assign(
            "VOD|r|2|c6",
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
        val a = TitleCardColorAssignment.assign(
            "SERIES|a|1|c6", palette(listOf(green, red)),
            0, 3, "series|all|recent|3",
        )
        val b = TitleCardColorAssignment.assign(
            "VOD|b|2|c6", palette(listOf(green, red)),
            0, 3, "movies|all|recent|3",
        )
        assertEquals(green, a.primary)
        assertEquals(green, b.primary)
        assertEquals(
            green,
            TitleCardColorAssignment.peek(
                "SERIES|a", "series|all|recent|3",
            )?.primary,
        )
        assertEquals(
            null,
            TitleCardColorAssignment.peek(
                "SERIES|a", "movies|all|recent|3",
            ),
        )
    }

    @Test fun cacheKeyIsV6() {
        val item = StreamItem(
            id = "1", name = "King 2026",
            type = ContentType.VOD,
        )
        assertTrue(
            titleCardColorKey(item, "artA")
                .endsWith("|c6"),
        )
    }

    @Test fun charcoalNeverWinsColourfulSurrounded() {
        // v6 regression: charcoal candidate won and
        // pinned, greying the Series grid. Surround a
        // colourful card with every family; it must
        // still spend a real colour, never charcoal.
        val hues = listOf(140f, 220f, 275f, 355f, 25f)
        hues.forEachIndexed { i, hue ->
            TitleCardColorAssignment.assign(
                "SERIES|n$i|$i|c6",
                palette(listOf(Color.hsl(hue, 0.75f, 0.45f))),
                listOf(0, 1, 2, 3, 5)[i], 3, "surround",
            )
        }
        val centre = TitleCardColorAssignment.assign(
            "SERIES|centre|9|c6",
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
        // v6 FIFO queue: no tryAcquire drop under herd.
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
        val before = TitleCardColorAssignment
            .solvedVersion.value
        val red = Color.hsl(355f, 0.8f, 0.45f)
        TitleCardColorAssignment.assign(
            "SERIES|obs|1|c6", palette(listOf(red)),
            0, 3, "obs-session",
        )
        assertTrue(
            TitleCardColorAssignment.solvedVersion.value >
                before,
        )
        assertEquals(
            red,
            TitleCardColorAssignment.peek(
                "SERIES|obs", "obs-session",
            )?.primary,
        )
        // Other session does not leak the colour.
        assertEquals(
            null,
            TitleCardColorAssignment.peek(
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
        // v6: secondary parses despite |pool suffix.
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
            TitleCardColorAssignment.submit(
                "SERIES|t$i|$i|c6",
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
                TitleCardColorAssignment.flush("trickle")
            }
        }
        TitleCardColorAssignment.flush("trickle")
        solved.forEach { color ->
            assertTrue(color != null)
            assertTrue(
                FeaturedColorTool.hslOf(color!!)
                    .saturation >= 0.07f,
            )
        }
    }

    @Test fun c6KeyIgnoresV5CharcoalEntry() {
        val item = StreamItem(
            id = "1", name = "King 2026",
            type = ContentType.VOD,
        )
        val key = titleCardColorKey(item, "artA")
        assertTrue(key.endsWith("|c6"))
        assertTrue(!key.endsWith("|c5"))
    }

    @Test fun firstPaintPersistedInstantNoFade() {
        // Known/prefetched card: synchronous peek
        // before composition returns exact solved
        // colour frame one; reopen (new session) too.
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
        val previous = UiData.bridge
        UiData.bridge = object : UiDataBridge
            by UiDataBridge.NONE {
            override fun titleCardColorForIdentity(
                identity: String,
            ): Pair<String, String>? =
                if (identity == "SERIES|instant") {
                    "SERIES|instant|42|c6" to raw
                } else {
                    null
                }
        }
        try {
            val first = TitleCardColorAssignment
                .peekPersisted(
                    "SERIES|instant", "series", 0, 3,
                )
            assertEquals(red, first?.primary)
            // Scroll arrival / reopen: same exact
            // colour synchronously, no neutral step.
            val reopened = TitleCardColorAssignment
                .peekPersisted(
                    "SERIES|instant", "series-reopen",
                    0, 3,
                )
            assertEquals(red, reopened?.primary)
            assertEquals(
                red,
                TitleCardColorAssignment
                    .solvedFlow("SERIES|instant", "series")
                    .value?.primary,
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
        // Solving a full visible window (12 cards)
        // is tiny pure math, well inside one frame.
        val hues = listOf(
            140f, 355f, 275f, 220f, 335f, 115f,
            300f, 25f, 345f, 200f, 160f, 290f,
        )
        val started = System.nanoTime()
        hues.forEachIndexed { i, hue ->
            TitleCardColorAssignment.assign(
                "SERIES|perf$i|$i|c6",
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
            )
        }
        val ms = (System.nanoTime() - started) / 1_000_000
        assertTrue("window solve ${ms}ms", ms < 50)
    }
}
