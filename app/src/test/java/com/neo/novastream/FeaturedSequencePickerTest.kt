package com.neo.novastream

import androidx.compose.ui.graphics.Color
import com.neo.novastream.ui.FeaturedColorCandidate
import com.neo.novastream.ui.featuredUniqueAssignment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FeaturedSequencePickerTest {
    private fun candidate(hue: Float, weight: Float) =
        FeaturedColorCandidate(Color.hsl(hue, 0.75f, 0.4f), weight)

    private fun distance(a: Float, b: Float): Float {
        val d = kotlin.math.abs(a - b)
        return minOf(d, 360f - d)
    }

    private fun assertWholeListUnique(hues: List<Float>) {
        for (i in hues.indices) {
            for (j in i + 1 until hues.size) {
                assertTrue(
                    "posters $i and $j share a colour: $hues",
                    distance(hues[i], hues[j]) >= 33.9f,
                )
            }
            // Steering must stay in the allowed vivid arc:
            // never brown/olive/yellow-green/muted/skin.
            assertTrue(hues[i] in 148f..344f)
        }
    }

    @Test
    fun `every poster unique not only neighbours`() {
        // Repeats separated by other cards (0 vs 3, 1 vs 4)
        // must also be de-duplicated using each poster's
        // own next-best art colour.
        val (_, hues) = featuredUniqueAssignment(
            listOf(
                listOf(candidate(350f, 1f), candidate(190f, 0.45f)),
                listOf(candidate(210f, 1f), candidate(285f, 0.45f)),
                listOf(candidate(160f, 1f), candidate(320f, 0.4f)),
                listOf(candidate(350f, 1f), candidate(230f, 0.45f)),
                listOf(candidate(210f, 1f), candidate(285f, 0.4f)),
                listOf(candidate(285f, 1f), candidate(190f, 0.4f)),
            ),
        )
        assertWholeListUnique(hues)
    }

    @Test
    fun `primary wins when whole list already differs`() {
        val (choices, hues) = featuredUniqueAssignment(
            listOf(
                listOf(candidate(350f, 1f), candidate(190f, 0.5f)),
                listOf(candidate(210f, 1f), candidate(350f, 0.5f)),
                listOf(candidate(160f, 1f), candidate(285f, 0.5f)),
                listOf(candidate(285f, 1f), candidate(190f, 0.5f)),
            ),
        )
        assertEquals(listOf(0, 0, 0, 0), choices)
        assertWholeListUnique(hues)
    }

    @Test
    fun `exhausted alternatives steer nearest distinct hues`() {
        // Six posters whose art offers only crimson: no
        // real alternative exists, so hues steer to the
        // nearest allowed distinct set instead of repeating.
        val (_, hues) = featuredUniqueAssignment(
            List(6) { listOf(candidate(350f, 1f)) },
        )
        assertWholeListUnique(hues)
        // One poster keeps (near) its crimson family.
        assertTrue(hues.max() >= 340f)
    }

    @Test
    fun `banned poster tones never assigned`() {
        // Brown/olive/yellow-green primaries remap into
        // allowed families and still end up unique.
        val (_, hues) = featuredUniqueAssignment(
            listOf(
                listOf(candidate(25f, 1f)),
                listOf(candidate(75f, 1f)),
                listOf(candidate(50f, 1f)),
                listOf(candidate(25f, 1f)),
                listOf(candidate(75f, 1f)),
                listOf(candidate(285f, 1f)),
            ),
        )
        assertWholeListUnique(hues)
    }
}
