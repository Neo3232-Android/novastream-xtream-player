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
            "VOD|avengers|1|c4",
            palette(listOf(green, red)), 4, 3,
        )
        val under = TitleCardColorAssignment.assign(
            "VOD|turkish|2|c4",
            palette(listOf(teal, red)), 7, 3,
        )
        assertEquals(red, under.primary)
    }

    @Test fun cacheKeyIsV4() {
        val item = StreamItem(
            id = "1", name = "King 2026",
            type = ContentType.VOD,
        )
        assertTrue(
            titleCardColorKey(item, "artA")
                .endsWith("|c4"),
        )
    }
}
