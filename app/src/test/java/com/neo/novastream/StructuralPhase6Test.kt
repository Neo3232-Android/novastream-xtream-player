package com.neo.novastream

import com.neo.novastream.player.CastOwnership
import com.neo.novastream.player.DlnaRelay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StructuralPhase6Test {
    @Test fun singleCastOwnerRouting() {
        assertEquals(
            CastOwnership.Owner.PHONE,
            CastOwnership.owner(dlnaActive = false, chromecastActive = false),
        )
        assertEquals(
            CastOwnership.Owner.DLNA,
            CastOwnership.owner(dlnaActive = true, chromecastActive = false),
        )
        assertEquals(
            CastOwnership.Owner.CHROMECAST,
            CastOwnership.owner(dlnaActive = false, chromecastActive = true),
        )
        // Both somehow active: DLNA wins deterministically, and
        // starting either must stop the other.
        assertEquals(
            CastOwnership.Owner.DLNA,
            CastOwnership.owner(dlnaActive = true, chromecastActive = true),
        )
        assertTrue(
            CastOwnership.mustStopOther(
                CastOwnership.Owner.DLNA,
                dlnaActive = false, chromecastActive = true,
            ),
        )
        assertTrue(
            CastOwnership.mustStopOther(
                CastOwnership.Owner.CHROMECAST,
                dlnaActive = true, chromecastActive = false,
            ),
        )
        assertFalse(
            CastOwnership.mustStopOther(
                CastOwnership.Owner.DLNA,
                dlnaActive = true, chromecastActive = false,
            ),
        )
    }

    @Test fun stuckStartingDetection() {
        // IDLE relay is never stuck.
        assertFalse(DlnaRelay.isStuckStarting(Long.MAX_VALUE / 2))
        assertTrue(DlnaRelay.STARTING_TIMEOUT_MS >= 60_000L)
    }
}
