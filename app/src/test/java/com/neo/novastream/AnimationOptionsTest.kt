package com.neo.novastream

import com.neo.novastream.data.JsonUtil
import com.neo.novastream.data.StoreRecovery
import com.neo.novastream.ui.ScrollEntranceGate
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AnimationOptionsTest {
    @Test fun entranceGateClaimsOnceAndRevisitIsInstant() {
        ScrollEntranceGate.resetForTest()
        assertTrue(ScrollEntranceGate.claim("SERIES_1"))
        assertFalse(ScrollEntranceGate.claim("SERIES_1"))
        assertTrue(ScrollEntranceGate.claim("SERIES_2"))
    }

    @Test fun removedAnimationSettingsAreIgnoredSafely() {
        val settings = StoreRecovery.salvageSettings(
            JsonUtil.json,
            """{"bouncyAnimations":true,"scrollAnimation":"Tilt Flow","tapAnimation":"Glow Press"}""",
        )
        assertTrue(settings.bouncyAnimations)
    }
}
