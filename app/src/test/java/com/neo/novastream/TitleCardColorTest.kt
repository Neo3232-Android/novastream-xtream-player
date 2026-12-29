package com.neo.novastream

import androidx.compose.ui.graphics.Color
import com.neo.novastream.data.AppSettings
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.SettingsRegistry
import com.neo.novastream.data.StreamItem
import com.neo.novastream.data.TitleCardStyle
import com.neo.novastream.ui.FeaturedColorCandidate
import com.neo.novastream.ui.FeaturedColorTool
import com.neo.novastream.ui.FeaturedPalette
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
            "VOD|avengers|1|c5",
            palette(listOf(green, red)), 4, 3,
        )
        val under = TitleCardColorAssignment.assign(
            "VOD|turkish|2|c5",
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
            "SERIES|esref|1|c5",
            palette(listOf(teal, blue)), 3, 3, "series",
        )
        val only = TitleCardColorAssignment.assign(
            "SERIES|only|2|c5",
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
                "SERIES|s$i|$i|c5", palette(cards[i]),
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
            "VOD|n|1|c5", palette(listOf(green, red)),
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
            "VOD|r|2|c5",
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
            "SERIES|a|1|c5", palette(listOf(green, red)),
            0, 3, "series|all|recent|3",
        )
        val b = TitleCardColorAssignment.assign(
            "VOD|b|2|c5", palette(listOf(green, red)),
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

    @Test fun cacheKeyIsV5() {
        val item = StreamItem(
            id = "1", name = "King 2026",
            type = ContentType.VOD,
        )
        assertTrue(
            titleCardColorKey(item, "artA")
                .endsWith("|c5"),
        )
    }
}
