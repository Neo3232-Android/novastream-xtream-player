package com.neo.novastream

import com.neo.novastream.data.Diagnostics
import com.neo.novastream.data.MemoryScaling
import com.neo.novastream.data.ProviderBackoff
import com.neo.novastream.data.SettingsRegistry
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
}
