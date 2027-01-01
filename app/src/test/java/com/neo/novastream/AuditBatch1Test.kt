package com.neo.novastream

import com.neo.novastream.data.Diagnostics
import com.neo.novastream.data.MemoryScaling
import com.neo.novastream.data.ProviderBackoff
import com.neo.novastream.data.SettingsRegistry
import com.neo.novastream.ui.FeaturedPauseDecision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AuditBatch1Test {
    @Test fun settingsRegistryConsistent() {
        assertEquals(SettingsRegistry.viewerFields, SettingsRegistry.viewerFieldNames())
        assertTrue(SettingsRegistry.appFieldNames().containsAll(SettingsRegistry.excludedFromGlobalSync))
        assertTrue(SettingsRegistry.secretFields.none { it in SettingsRegistry.viewerFields })
    }
    @Test fun providerCircuitBreaker() {
        ProviderBackoff.clearForTest()
        repeat(3) { ProviderBackoff.recordFailure("x", 1000L) }
        assertFalse(ProviderBackoff.canRequest("x", 2000L))
        assertTrue(ProviderBackoff.canRequest("x", 1000L + ProviderBackoff.BASE_BACKOFF_MS + 1))
        ProviderBackoff.recordSuccess("x")
        assertTrue(ProviderBackoff.canRequest("x", 2000L))
    }
    @Test fun diagnosticsRedacts() {
        Diagnostics.clearForTest()
        Diagnostics.record("W", "t", "failed http://host/live/user/pass/1.ts password=abc")
        val text = Diagnostics.snapshotText()
        assertFalse(text.contains("pass/1"))
        assertFalse(text.contains("abc"))
    }
    @Test fun memoryScaling() {
        assertTrue(MemoryScaling.imageDiskBytes(128) < MemoryScaling.imageDiskBytes(512))
        assertEquals(48 * 1024 * 1024, MemoryScaling.bufferCapBytes(128, 192 * 1024 * 1024))
        assertEquals(192 * 1024 * 1024, MemoryScaling.bufferCapBytes(512, 192 * 1024 * 1024))
    }

    @Test fun featuredPauseDecisionBlocksAdvanceBehindSeeAll() {
        // Visible Home Featured, resumed, idle: advances.
        assertTrue(FeaturedPauseDecision.shouldAutoAdvance(
            active = true, resumed = true, itemCount = 5,
            scrolling = false, dataSaverEnabled = false,
            bouncyEnabled = true))
        // See All open (HomeScreen sets active=false): the
        // exact batch1 path - no advance behind See All, so
        // return lands on the same Featured title.
        assertFalse(FeaturedPauseDecision.shouldAutoAdvance(
            active = false, resumed = true, itemCount = 5,
            scrolling = false, dataSaverEnabled = false,
            bouncyEnabled = true))
        // Backgrounded, single title, scrolling, data-saver
        // and animations-off each independently pause it.
        assertFalse(FeaturedPauseDecision.shouldAutoAdvance(
            active = true, resumed = false, itemCount = 5,
            scrolling = false, dataSaverEnabled = false,
            bouncyEnabled = true))
        assertFalse(FeaturedPauseDecision.shouldAutoAdvance(
            active = true, resumed = true, itemCount = 1,
            scrolling = false, dataSaverEnabled = false,
            bouncyEnabled = true))
        assertFalse(FeaturedPauseDecision.shouldAutoAdvance(
            active = true, resumed = true, itemCount = 5,
            scrolling = true, dataSaverEnabled = false,
            bouncyEnabled = true))
        assertFalse(FeaturedPauseDecision.shouldAutoAdvance(
            active = true, resumed = true, itemCount = 5,
            scrolling = false, dataSaverEnabled = true,
            bouncyEnabled = true))
        assertFalse(FeaturedPauseDecision.shouldAutoAdvance(
            active = true, resumed = true, itemCount = 5,
            scrolling = false, dataSaverEnabled = false,
            bouncyEnabled = false))
    }
}
