package com.neo.novastream

import androidx.compose.ui.graphics.Color
import com.neo.novastream.ui.FeaturedColorCandidate
import com.neo.novastream.ui.featuredArtHue
import com.neo.novastream.ui.featuredUniqueAssignment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Mohammed 2026-12-28: Featured info colour is extracted
 * from the displayed art. No remapped families, no
 * steered/invented hues, no invented fallbacks. Duplicate
 * posters spend their own next real art colour; brown /
 * olive / muted keep their hue (rendered vivid same-hue
 * downstream); grey renders charcoal downstream.
 */
class FeaturedSequencePickerTest {
    private fun candidate(hue: Float, weight: Float) =
        FeaturedColorCandidate(Color.hsl(hue, 0.75f, 0.4f), weight)

    private fun candidate(
        hue: Float,
        sat: Float,
        light: Float,
        weight: Float,
    ) = FeaturedColorCandidate(
        Color.hsl(hue, sat, light), weight,
    )

    private fun distance(a: Float, b: Float): Float {
        val d = kotlin.math.abs(a - b)
        return minOf(d, 360f - d)
    }

    @Test
    fun `red art stays red not crimson or teal`() {
        // Proxies: dominant red wall (hue ~358) must stay
        // red; wraparound hues are neighbours, not far.
        val (_, hues) = featuredUniqueAssignment(
            listOf(
                listOf(candidate(358f, 1f)),
                listOf(candidate(210f, 1f)),
                listOf(candidate(160f, 1f)),
            ),
        )
        assertTrue(distance(hues[0], 358f) <= 6f)
        assertEquals(30f, distance(355f, 25f), 0.01f)
        assertTrue(distance(featuredArtHue(
            Color.hsl(0f, 0.8f, 0.4f),
        ), 0f) <= 6f)
        assertTrue(distance(featuredArtHue(
            Color.hsl(8f, 0.8f, 0.4f),
        ), 8f) <= 6f)
    }

    @Test
    fun `brown and olive keep their hue`() {
        // Nearest vivid SAME hue downstream; never magenta
        // (332) for brown or teal (172) for olive.
        val (_, hues) = featuredUniqueAssignment(
            listOf(
                listOf(candidate(25f, 0.55f, 0.18f, 1f)),
                listOf(candidate(75f, 0.45f, 0.25f, 1f)),
                listOf(candidate(285f, 1f)),
            ),
        )
        assertTrue(distance(hues[0], 25f) <= 6f)
        assertTrue(distance(hues[1], 75f) <= 6f)
    }

    @Test
    fun `duplicate spends next real art colour`() {
        val (choices, hues) = featuredUniqueAssignment(
            listOf(
                listOf(candidate(350f, 1f), candidate(190f, 0.45f)),
                listOf(candidate(210f, 1f), candidate(285f, 0.45f)),
                listOf(candidate(160f, 1f), candidate(320f, 0.4f)),
                listOf(candidate(350f, 1f), candidate(230f, 0.45f)),
                listOf(candidate(210f, 1f), candidate(285f, 0.4f)),
                listOf(candidate(285f, 1f), candidate(190f, 0.4f)),
            ),
        )
        // Every chosen hue is a hue that poster offered.
        val offered = listOf(
            listOf(350f, 190f), listOf(210f, 285f),
            listOf(160f, 320f), listOf(350f, 230f),
            listOf(210f, 285f), listOf(285f, 190f),
        )
        hues.forEachIndexed { i, hue ->
            assertTrue(offered[i].any { distance(it, hue) <= 6f })
        }
        for (i in hues.indices) {
            for (j in i + 1 until hues.size) {
                assertTrue(
                    "posters $i and $j share a colour: $hues",
                    distance(hues[i], hues[j]) >= 29.9f,
                )
            }
        }
        assertEquals(0, choices[0])
    }

    @Test
    fun `primary wins when whole list already differs`() {
        val (choices, _) = featuredUniqueAssignment(
            listOf(
                listOf(candidate(358f, 1f), candidate(190f, 0.5f)),
                listOf(candidate(210f, 1f), candidate(350f, 0.5f)),
                listOf(candidate(160f, 1f), candidate(285f, 0.5f)),
                listOf(candidate(285f, 1f), candidate(190f, 0.5f)),
            ),
        )
        assertEquals(listOf(0, 0, 0, 0), choices)
    }

    @Test
    fun `exhausted alternatives never invent a hue`() {
        // Six posters offering only red: hues honestly
        // repeat red (shade separation downstream), never
        // steer to invented distinct families.
        val (choices, hues) = featuredUniqueAssignment(
            List(6) { listOf(candidate(358f, 1f)) },
        )
        assertEquals(List(6) { 0 }, choices)
        assertTrue(hues.all { distance(it, 358f) <= 6f })
    }

    @Test
    fun `unique across full circle incl old banned zone`() {
        val input = listOf(
            listOf(candidate(358f, 1f), candidate(190f, 0.4f)),
            listOf(candidate(25f, 0.55f, 0.2f, 1f)),
            listOf(candidate(75f, 0.45f, 0.25f, 1f)),
            listOf(candidate(175f, 1f)),
            listOf(candidate(220f, 1f)),
            listOf(candidate(285f, 1f)),
        )
        val (_, hues) = featuredUniqueAssignment(input)
        val (_, again) = featuredUniqueAssignment(input)
        assertEquals(hues, again)
        for (i in hues.indices) {
            for (j in i + 1 until hues.size) {
                assertTrue(distance(hues[i], hues[j]) >= 29.9f)
            }
        }
    }
}
