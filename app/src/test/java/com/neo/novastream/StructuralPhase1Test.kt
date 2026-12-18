package com.neo.novastream

import com.neo.novastream.data.ContinuePersistPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StructuralPhase1Test {
    @Test fun immediateAlwaysWrites() {
        assertEquals(
            ContinuePersistPolicy.Decision.Write,
            ContinuePersistPolicy.decide(1_000, 999, 1_000, immediate = true),
        )
    }

    @Test fun firstTickDebouncesBriefly() {
        assertEquals(
            ContinuePersistPolicy.Decision.Wait(1_000),
            ContinuePersistPolicy.decide(10_000, 0, 10_000, immediate = false),
        )
        assertEquals(
            ContinuePersistPolicy.Decision.Write,
            ContinuePersistPolicy.decide(11_000, 0, 10_000, immediate = false),
        )
    }

    @Test fun steadyTicksThrottleToFifteenSeconds() {
        assertEquals(
            ContinuePersistPolicy.Decision.Wait(10_000),
            ContinuePersistPolicy.decide(15_000, 10_000, 14_000, immediate = false),
        )
        assertEquals(
            ContinuePersistPolicy.Decision.Write,
            ContinuePersistPolicy.decide(25_000, 10_000, 14_000, immediate = false),
        )
    }

    @Test fun unchangedPausedTickIsSkipped() {
        assertTrue(
            ContinuePersistPolicy.isUnchangedTick(
                continueFrontKey = "VOD_1_",
                continueFrontPositionMs = 60_000,
                continueFrontDurationMs = 120_000,
                historyMatches = true,
                historyPositionMs = 60_000,
                historyDurationMs = 120_000,
                historyFinished = false,
                key = "VOD_1_",
                positionMs = 60_000,
                durationMs = 120_000,
                finished = false,
            ),
        )
    }

    @Test fun changedOrFinishedTickIsNeverSkipped() {
        assertFalse(
            ContinuePersistPolicy.isUnchangedTick(
                "VOD_1_", 60_000, 120_000, true, 60_000, 120_000,
                false, "VOD_1_", 65_000, 120_000, false,
            ),
        )
        assertFalse(
            ContinuePersistPolicy.isUnchangedTick(
                "VOD_1_", 60_000, 120_000, true, 60_000, 120_000,
                false, "VOD_1_", 60_000, 120_000, true,
            ),
        )
    }
}
