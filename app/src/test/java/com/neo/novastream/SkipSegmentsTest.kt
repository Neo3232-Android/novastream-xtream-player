package com.neo.novastream

import com.neo.novastream.data.EpisodeSegments
import com.neo.novastream.data.SkipSegment
import com.neo.novastream.data.SkipSegments
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SkipSegmentsTest {

    private fun json(raw: String): JsonObject =
        Json.parseToJsonElement(raw) as JsonObject

    // Live-verified shape: TheIntroDB Breaking Bad S1E1.
    @Test
    fun parseTheIntroDb() {
        val parsed = SkipSegments.parseTheIntroDb(
            json(
                """{"tmdb_id":1396,"type":"tv","season":1,"episode":1,
                   "intro":[{"start_ms":228674,"end_ms":246134}],
                   "credits":[{"start_ms":3432904,"end_ms":null}]}"""
            )
        )
        assertEquals(SkipSegment(228674, 246134), parsed.intro)
        assertEquals(SkipSegment(3432904, null), parsed.credits)
    }

    @Test
    fun parseTheIntroDbNullStartMeansBeginning() {
        val parsed = SkipSegments.parseTheIntroDb(
            json("""{"intro":[{"start_ms":null,"end_ms":90000}],"credits":[]}""")
        )
        assertEquals(SkipSegment(0, 90000), parsed.intro)
        assertNull(parsed.credits)
    }

    // Live-verified shape: IntroDB Breaking Bad S1E2.
    @Test
    fun parseIntroDb() {
        val parsed = SkipSegments.parseIntroDb(
            json(
                """{"intro":{"start_ms":314500,"end_ms":331000},
                   "outro":{"start_ms":2843000,"end_ms":2901000}}"""
            )
        )
        assertEquals(SkipSegment(314500, 331000), parsed.intro)
        assertEquals(SkipSegment(2843000, 2901000), parsed.credits)
    }

    @Test
    fun parseIntroDbNulls() {
        val parsed = SkipSegments.parseIntroDb(
            json("""{"intro":null,"outro":null,"no_intro":true}""")
        )
        assertNull(parsed.intro)
        assertNull(parsed.credits)
    }

    @Test
    fun validateKeepsMatchingCut() {
        val segments = EpisodeSegments(
            intro = SkipSegment(228674, 246134),
            credits = SkipSegment(3432904, null),
        )
        assertEquals(segments, SkipSegments.validate(segments, 3_500_000))
    }

    @Test
    fun validateRejectsCreditsFromDifferentCut() {
        // Credits end 10 minutes before the real duration: wrong cut.
        val segments = EpisodeSegments(
            credits = SkipSegment(2_800_000, 2_900_000),
        )
        assertNull(SkipSegments.validate(segments, 3_500_000))
    }

    @Test
    fun validateRejectsIntroPastEndAndEarlyCredits() {
        val segments = EpisodeSegments(
            intro = SkipSegment(3_400_000, 3_600_000),
            credits = SkipSegment(600_000, 3_500_000),
        )
        assertNull(SkipSegments.validate(segments, 3_500_000))
    }

    @Test
    fun validateUnknownDurationKeepsSegments() {
        val segments = EpisodeSegments(intro = SkipSegment(0, 90_000))
        assertEquals(segments, SkipSegments.validate(segments, 0))
    }

    @Test
    fun cacheCodecRoundTrip() {
        val segments = EpisodeSegments(
            intro = SkipSegment(228674, 246134),
            credits = SkipSegment(3432904, null),
        )
        assertEquals(segments, SkipSegments.decode(SkipSegments.encode(segments, 20000)))
        assertNull(SkipSegments.decode("garbage"))
    }
}
