// Colour extraction family quota ratio 0.01 (v1.2.365 derived engine).
package com.neo.novastream
// v6: 0.30 charcoal candidate removed from title-card assignment; guard below unchanged.

import androidx.compose.ui.graphics.Color
import com.neo.novastream.ui.FeaturedColorCandidate
import com.neo.novastream.ui.FeaturedColorTool
import com.neo.novastream.ui.FeaturedTone
import com.neo.novastream.ui.featuredUniqueAssignment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Mohammed 2026-12-28: build a tool so Featured colours
 * cannot go wrong again. Cases are his actual
 * screenshots: Dune amber art rendered a brown panel,
 * Proxies red art, Law & Order slate buildings.
 * Banned: brown, olive, yellow-green, muted, skin,
 * charcoal. Judged at rendered panel lightness.
 */
class FeaturedColorToolTest {
    private fun hex(value: Long) = Color(value)

    private fun hueDistance(a: Float, b: Float): Float {
        val d = kotlin.math.abs(a - b)
        return minOf(d, 360f - d)
    }

    @Test
    fun `dune amber art never renders brown or mustard`() {
        // Sampled dominant cluster from his Dune art.
        // v1.2.347 lifted warm panel read mustard on his
        // GT 6; panel is deep plum companion, warm words
        // keep art hue, Play/glow join plum family.
        val duneAmber = hex(0xFFD0962B)
        assertTrue(
            FeaturedColorTool.isAllowedCandidate(duneAmber),
        )
        val stops = FeaturedColorTool.panelStops(duneAmber)
        stops.forEach { stop ->
            assertEquals(
                FeaturedTone.ALLOWED,
                FeaturedColorTool.classify(stop),
            )
            val hsl = FeaturedColorTool.hslOf(stop)
            // A Plum Play panel #3D1030->#240818 derived
            // from companion ~308 (offsets +9..+18).
            assertTrue(
                hueDistance(hsl.hue, 317f) <= 10f,
            )
            assertTrue(hsl.lightness <= 0.17f)
            assertFalse(hsl.hue in 10f..58f)
        }
        // Words/seam helper keeps real art hue vivid.
        assertTrue(
            hueDistance(
                FeaturedColorTool.hslOf(
                    FeaturedColorTool.seamColor(duneAmber),
                ).hue,
                39f,
            ) <= 3f,
        )
        val bleed = FeaturedColorTool.bleedColors(duneAmber)
        assertEquals(3, bleed.size)
        // A Plum Play glow #E58BB4->#7E1E4F plum family.
        assertTrue(
            hueDistance(
                FeaturedColorTool.hslOf(bleed[0]).hue, 333f,
            ) <= 4f,
        )
        assertTrue(
            hueDistance(
                FeaturedColorTool.hslOf(bleed[1]).hue, 329f,
            ) <= 4f,
        )
        // The panels he actually saw classify banned /
        // warm-fill: dark brown and lifted mustard.
        assertEquals(
            FeaturedTone.BROWN,
            FeaturedColorTool.classify(hex(0xFF403000)),
        )
        assertTrue(
            FeaturedColorTool.hslOf(hex(0xFFB8860B)).hue
                in 10f..58f,
        )
    }

    @Test
    fun `rim follows poster colour never accent`() {
        val warm = FeaturedColorTool.rimColors(hex(0xFFD0962B))
        assertEquals(3, warm.size)
        warm.forEach {
            assertTrue(
                hueDistance(
                    FeaturedColorTool.hslOf(it).hue, 331f,
                ) <= 6f,
            )
        }
        val red = FeaturedColorTool.rimColors(hex(0xFFA81014))
        assertTrue(
            hueDistance(
                FeaturedColorTool.hslOf(red[0]).hue, 358f,
            ) <= 4f,
        )
        val grey = FeaturedColorTool.rimColors(
            Color.hsl(0f, 0f, 0.13f),
        )
        assertEquals(3, grey.size)
        assertTrue(
            FeaturedColorTool.hslOf(grey[0]).saturation < 0.07f,
        )
    }

    @Test
    fun `proxies red and law order slate stay exact`() {
        val proxiesRed = hex(0xFFA81014)
        val slate = hex(0xFF475B6E)
        assertTrue(
            FeaturedColorTool.isAllowedCandidate(proxiesRed),
        )
        assertTrue(
            FeaturedColorTool.isAllowedCandidate(slate),
        )
        FeaturedColorTool.panelStops(proxiesRed).forEach {
            assertEquals(
                FeaturedTone.ALLOWED,
                FeaturedColorTool.classify(it),
            )
            assertTrue(
                hueDistance(
                    FeaturedColorTool.hslOf(it).hue, 358f,
                ) <= 4f,
            )
        }
        FeaturedColorTool.panelStops(slate).forEach {
            assertEquals(
                FeaturedTone.ALLOWED,
                FeaturedColorTool.classify(it),
            )
            assertTrue(
                hueDistance(
                    FeaturedColorTool.hslOf(it).hue, 209f,
                ) <= 4f,
            )
            // Slate saturation preserved, not vividified.
            assertTrue(
                FeaturedColorTool.hslOf(it).saturation <
                    0.40f,
            )
        }
    }

    @Test
    fun `every banned tone is rejected`() {
        val banned = listOf(
            hex(0xFF5A3A14), // brown
            hex(0xFF6B7A1F), // olive
            hex(0xFF9ACD32), // yellow-green
            hex(0xFF7A7F72), // muted
            hex(0xFFD9A066), // skin
            hex(0xFF222222), // charcoal
            Color.hsl(30f, 1f, 0.13f), // dark vivid brown
        )
        banned.forEach { color ->
            assertFalse(
                "$color must not pick the panel",
                FeaturedColorTool.isAllowedCandidate(color),
            )
        }
        assertEquals(
            FeaturedTone.OLIVE,
            FeaturedColorTool.classify(hex(0xFF6B7A1F)),
        )
        assertEquals(
            FeaturedTone.YELLOW_GREEN,
            FeaturedColorTool.classify(hex(0xFF9ACD32)),
        )
        assertEquals(
            FeaturedTone.CHARCOAL,
            FeaturedColorTool.classify(hex(0xFF222222)),
        )
        assertTrue(FeaturedColorTool.isSkin(hex(0xFFD9A066)))
    }

    @Test
    fun `banned dominant drops for next real allowed`() {
        val clean = FeaturedColorTool.sanitize(
            listOf(
                FeaturedColorCandidate(hex(0xFF5A3A14), 1f),
                FeaturedColorCandidate(hex(0xFF475B6E), 0.6f),
            ),
        )
        assertEquals(1, clean.size)
        assertEquals(hex(0xFF475B6E), clean[0].color)
    }

    @Test
    fun `all banned art uses vivid same hue only`() {
        val clean = FeaturedColorTool.sanitize(
            listOf(
                FeaturedColorCandidate(hex(0xFF5A3A14), 1f),
            ),
        )
        assertEquals(1, clean.size)
        val hue = FeaturedColorTool.hslOf(clean[0].color).hue
        assertTrue(hueDistance(hue, 32f) <= 4f)
        assertTrue(
            FeaturedColorTool.isAllowedCandidate(
                clean[0].color,
            ),
        )
        // Olive-only art has no vivid same-hue shade:
        // empty, never an invented family.
        assertTrue(
            FeaturedColorTool.sanitize(
                listOf(
                    FeaturedColorCandidate(
                        hex(0xFF6B7A1F), 1f,
                    ),
                ),
            ).isEmpty(),
        )
    }

    @Test
    fun `buttons match card colour readable never brown`() {
        // Mohammed approved preview 2026-12-28: Classic +
        // Tilted Play brighter card shade, Details/My
        // List deep shade + light outline, white label.
        val cases = listOf(
            hex(0xFFA81014), // Proxies red
            hex(0xFFD0962B), // Dune amber
            hex(0xFF475B6E), // slate
            Color.hsl(160f, 0.7f, 0.4f),
            Color.hsl(220f, 0.7f, 0.4f),
            Color.hsl(285f, 0.7f, 0.4f),
            Color.hsl(55f, 0.85f, 0.45f), // hard warm yellow
        )
        cases.forEach { art ->
            val buttons = FeaturedColorTool.buttonColors(art)
            val artHue = FeaturedColorTool.hslOf(art).hue
            buttons.play.forEach { stop ->
                // Warm Play joins plum family (A Plum Play),
                // never orange clash; others keep art hue.
                val expectedPlay = if (artHue in 10f..58f) {
                    FeaturedColorTool.warmPanelHue(artHue) + 25f
                } else {
                    artHue
                }
                assertTrue(
                    "Play hue drift $art -> $stop",
                    hueDistance(
                        FeaturedColorTool.hslOf(stop).hue,
                        expectedPlay,
                    ) <= 6f,
                )
                assertEquals(
                    FeaturedTone.ALLOWED,
                    FeaturedColorTool.classify(stop),
                )
            }
            buttons.deep.forEach { stop ->
                // Warm art deep buttons are flat plum
                // panel companion (Art Bleed Seam), never
                // mustard/brown; other hues keep art hue.
                val expected = if (artHue in 10f..58f) {
                    FeaturedColorTool.warmPanelHue(artHue) + 8f
                } else {
                    artHue
                }
                assertTrue(
                    "deep hue drift $art -> $stop",
                    hueDistance(
                        FeaturedColorTool.hslOf(stop).hue,
                        expected,
                    ) <= 3f,
                )
                assertEquals(
                    FeaturedTone.ALLOWED,
                    FeaturedColorTool.classify(stop),
                )
                assertFalse(
                    FeaturedColorTool.hslOf(stop).hue
                        in 10f..58f &&
                        FeaturedColorTool.hslOf(stop)
                            .lightness > 0.17f,
                )
            }
            buttons.play.forEach { stop ->
                assertTrue(
                    "white on Play $stop contrast " +
                        FeaturedColorTool.whiteContrast(stop),
                    FeaturedColorTool.whiteContrast(stop) >= 4.5f,
                )
            }
            buttons.deep.forEach { stop ->
                assertTrue(
                    FeaturedColorTool.whiteContrast(stop) >= 4.5f,
                )
            }
            // Play brighter than deep, outline light.
            assertTrue(
                FeaturedColorTool.hslOf(buttons.play[0])
                    .lightness >
                    FeaturedColorTool.hslOf(buttons.deep[0])
                        .lightness,
            )
            assertTrue(
                FeaturedColorTool.hslOf(buttons.outline)
                    .lightness >= 0.7f,
            )
        }
        // A Plum Play exact preview relationships (Dune).
        val duneButtons = FeaturedColorTool.buttonColors(
            hex(0xFFD0962B),
        )
        assertTrue(
            FeaturedColorTool.whiteContrast(
                duneButtons.play[0],
            ) >= 5.4f,
        )
        assertEquals(duneButtons.deep[0], duneButtons.deep[1])
        assertTrue(
            hueDistance(
                FeaturedColorTool.hslOf(
                    duneButtons.outline,
                ).hue,
                333f,
            ) <= 4f,
        )
        // Unsampled charcoal: neutral, never invented hue.
        val grey = FeaturedColorTool.buttonColors(
            Color.hsl(0f, 0f, 0.13f),
        )
        (grey.play + grey.deep).forEach {
            assertTrue(
                FeaturedColorTool.hslOf(it).saturation < 0.07f,
            )
        }
    }

    @Test
    fun `whole list unique families from real colours`() {
        // Dune amber, Proxies red, Law & Order red-glow
        // dominant with slate next, plus blue/violet.
        val posters = listOf(
            listOf(
                FeaturedColorCandidate(hex(0xFFD0962B), 1f),
            ),
            listOf(
                FeaturedColorCandidate(hex(0xFFA81014), 1f),
            ),
            listOf(
                FeaturedColorCandidate(hex(0xFFB02020), 1f),
                FeaturedColorCandidate(hex(0xFF475B6E), 0.8f),
            ),
            listOf(
                FeaturedColorCandidate(
                    Color.hsl(220f, 0.7f, 0.4f), 1f,
                ),
                FeaturedColorCandidate(
                    Color.hsl(160f, 0.7f, 0.4f), 0.5f,
                ),
            ),
            listOf(
                FeaturedColorCandidate(
                    Color.hsl(285f, 0.7f, 0.4f), 1f,
                ),
            ),
        ).map { FeaturedColorTool.sanitize(it) }
        val (choices, hues) = featuredUniqueAssignment(posters)
        // Law & Order spends slate, not a second red.
        assertEquals(1, choices[2])
        for (i in hues.indices) {
            assertTrue(
                FeaturedColorTool.rendersAllowed(
                    posters[i][choices[i]].color,
                ),
            )
            for (j in i + 1 until hues.size) {
                assertTrue(
                    "posters $i/$j repeat family: $hues",
                    hueDistance(hues[i], hues[j]) >= 29.9f,
                )
            }
        }
        // Deterministic: same input, same assignment.
        assertEquals(
            hues,
            featuredUniqueAssignment(posters).second,
        )
    }

    @Test fun bleedColorsEqualLightAllBranches() {
        // B Vivid (2026-12-30): [light, deep, light],
        // light L 0.74 sat 0.72..0.92, deep L 0.46.
        val blue = FeaturedColorTool.bleedColors(
            Color.hsl(220f, 0.50f, 0.30f),
            Color.hsl(280f, 0.60f, 0.40f),
        )
        assertEquals(3, blue.size)
        val light = FeaturedColorTool.hslOf(blue[0])
        assertEquals(0.74f, light.lightness, 0.01f)
        assertTrue(light.saturation in 0.71f..0.93f)
        assertEquals(
            0.46f,
            FeaturedColorTool.hslOf(blue[1]).lightness,
            0.01f,
        )
        assertEquals(blue[0], blue[2])
        // Warm keeps Digger pink light stop.
        val warm = FeaturedColorTool.bleedColors(
            Color.hsl(30f, 0.80f, 0.50f),
        )
        assertEquals(
            0.74f,
            FeaturedColorTool.hslOf(warm[0]).lightness,
            0.01f,
        )
        // Grey lifted 0.60/0.40/0.60 (B Vivid).
        val grey = FeaturedColorTool.bleedColors(Color.Gray)
        assertEquals(
            0.60f,
            FeaturedColorTool.hslOf(grey[0]).lightness,
            0.01f,
        )
        assertEquals(
            0.40f,
            FeaturedColorTool.hslOf(grey[1]).lightness,
            0.01f,
        )
    }

    @Test fun greyArtBleedStillReturnsThreeStops() {
        // v1.2.351 crash: grey/unsampled art returned two
        // stops, glow shader read stop 2 (length=2 index=2).
        for (grey in listOf(
            Color.hsl(0f, 0f, 0.5f),
            Color.hsl(220f, 0.03f, 0.4f),
            Color.Black, Color.White,
        )) {
            assertEquals(
                3, FeaturedColorTool.bleedColors(grey).size,
            )
            assertEquals(
                3,
                FeaturedColorTool.bleedColors(grey, grey).size,
            )
        }
    }

    @Test fun candidatePoolEncodeDecodeRoundTrips() {
        // v5: persisted pool, restored colour is a
        // candidate not a pin.
        val green = Color.hsl(140f, 0.7f, 0.4f)
        val blue = Color.hsl(220f, 0.8f, 0.45f)
        val raw = FeaturedColorTool
            .encodePaletteWithCandidates(
                green, blue,
                listOf(
                    com.neo.novastream.ui
                        .FeaturedColorCandidate(green, 1f),
                    com.neo.novastream.ui
                        .FeaturedColorCandidate(blue, 0.6f),
                ),
            )
        val pool = FeaturedColorTool.decodeCandidates(raw)
        assertEquals(2, pool.size)
        assertEquals(green, pool[0].color)
        assertEquals(blue, pool[1].color)
        assertEquals(
            green,
            FeaturedColorTool.decodePalette(raw)?.first,
        )
    }

    @Test fun explicitPanelRendersOrangeNotPlum() {
        // Colour Engine curated/derived panels carry
        // an explicit rendered panel colour: vivid
        // orange (OKLCH 40/0.50) must render orange,
        // not the warm-art plum companion. Extracted
        // warm art keeps the plum panel exactly.
        val orangePanel = com.neo.novastream.ui.colour
            .Oklch.vividPanel(40f, 0.50f)
        val colors = FeaturedColorTool
            .titleCardColorsForPanel(orangePanel)
        val topHue = com.neo.novastream.ui.colour
            .OkLab.of(colors.panel[0]).hue
        assertTrue("panel hue $topHue", topHue in 25f..60f)
        // Gradient mean is the judged panel colour.
        val mean = com.neo.novastream.ui.colour.OkLab(
            colors.panel.map {
                com.neo.novastream.ui.colour.OkLab.of(it).l
            }.average().toFloat(),
            colors.panel.map {
                com.neo.novastream.ui.colour.OkLab.of(it).a
            }.average().toFloat(),
            colors.panel.map {
                com.neo.novastream.ui.colour.OkLab.of(it).b
            }.average().toFloat(),
        )
        assertTrue(
            "mean DeltaE " +
                mean.deltaE(
                    com.neo.novastream.ui.colour
                        .OkLab.of(orangePanel),
                ),
            mean.deltaE(
                com.neo.novastream.ui.colour
                    .OkLab.of(orangePanel),
            ) < 0.03f,
        )
        // Warm extracted art still renders plum.
        val warm = FeaturedColorTool
            .titleCardPanelRepresentative(
                Color.hsl(40f, 0.85f, 0.5f),
            )
        val warmHue = com.neo.novastream.ui.colour
            .OkLab.of(warm).hue
        assertTrue("warm panel hue $warmHue", warmHue > 300f)
    }
}
