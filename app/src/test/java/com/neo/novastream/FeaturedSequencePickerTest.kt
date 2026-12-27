package com.neo.novastream

import androidx.compose.ui.graphics.Color
import com.neo.novastream.ui.FeaturedColorCandidate
import com.neo.novastream.ui.featuredSequenceChoices
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FeaturedSequencePickerTest {
    private fun candidate(hue: Float, weight: Float) =
        FeaturedColorCandidate(Color.hsl(hue, 0.75f, 0.4f), weight)

    @Test
    fun `three crimson primaries use distinct art alternatives`() {
        // Mohammed's screenshot: left, centre and right all
        // sampled crimson. Each poster also has a real
        // secondary colour, so the visible three must differ.
        val choices = featuredSequenceChoices(
            listOf(
                listOf(candidate(350f, 1f), candidate(190f, 0.45f)),
                listOf(candidate(350f, 1f), candidate(285f, 0.4f)),
                listOf(candidate(350f, 1f), candidate(230f, 0.45f)),
                listOf(candidate(160f, 1f), candidate(320f, 0.4f)),
                listOf(candidate(210f, 1f), candidate(285f, 0.4f)),
                listOf(candidate(285f, 1f), candidate(190f, 0.4f)),
            ),
        )
        val hues = listOf(350f, 350f, 350f, 160f, 210f, 285f)
        val alternatives = listOf(190f, 285f, 230f, 320f, 285f, 190f)
        val chosen = choices.mapIndexed { i, choice ->
            if (choice == 0) hues[i] else alternatives[i]
        }
        fun distance(a: Float, b: Float): Float {
            val d = kotlin.math.abs(a - b)
            return minOf(d, 360f - d)
        }
        for (i in chosen.indices) {
            assertTrue(
                "neighbours $i repeat: $chosen",
                distance(chosen[i], chosen[(i + 1) % chosen.size]) >= 45f,
            )
            assertTrue(
                "3-window $i repeats: $chosen",
                distance(chosen[i], chosen[(i + 2) % chosen.size]) >= 30f,
            )
        }
    }

    @Test
    fun `primary wins when neighbours already differ`() {
        val choices = featuredSequenceChoices(
            listOf(
                listOf(candidate(350f, 1f), candidate(190f, 0.5f)),
                listOf(candidate(210f, 1f), candidate(350f, 0.5f)),
                listOf(candidate(160f, 1f), candidate(285f, 0.5f)),
                listOf(candidate(285f, 1f), candidate(190f, 0.5f)),
            ),
        )
        assertEquals(listOf(0, 0, 0, 0), choices)
    }

    @Test
    fun `circular wrap neighbour also de-duplicated`() {
        val choices = featuredSequenceChoices(
            listOf(
                listOf(candidate(350f, 1f), candidate(190f, 0.5f)),
                listOf(candidate(210f, 1f)),
                listOf(candidate(160f, 1f)),
                listOf(candidate(350f, 1f), candidate(285f, 0.5f)),
            ),
        )
        // First and last are neighbours in the infinite loop.
        assertTrue(choices[0] != 0 || choices[3] != 0)
    }
}
