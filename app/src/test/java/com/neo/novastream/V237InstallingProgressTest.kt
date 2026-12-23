package com.neo.novastream

import com.neo.novastream.data.InstallStatusPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.2.237: silent session install showed no installing
 * process at all (dialog closed on commit, status hidden in
 * Settings). Progress bands: staging copy 0..30, system
 * session 30..100, monotonic and clamped.
 */
class V237InstallingProgressTest {

    @Test
    fun stagingPercentOwnsZeroToThirty() {
        assertEquals(0, InstallStatusPolicy.stagingPercent(0, 100))
        assertEquals(15, InstallStatusPolicy.stagingPercent(50, 100))
        assertEquals(30, InstallStatusPolicy.stagingPercent(100, 100))
        assertEquals(30, InstallStatusPolicy.stagingPercent(200, 100))
        assertEquals(0, InstallStatusPolicy.stagingPercent(10, 0))
    }

    @Test
    fun installPercentOwnsThirtyToHundred() {
        assertEquals(30, InstallStatusPolicy.installPercent(0f))
        assertEquals(65, InstallStatusPolicy.installPercent(0.5f))
        assertEquals(100, InstallStatusPolicy.installPercent(1f))
        assertEquals(30, InstallStatusPolicy.installPercent(-1f))
        assertEquals(100, InstallStatusPolicy.installPercent(2f))
    }

    @Test
    fun bandsMeetWithoutGoingBackwards() {
        assertTrue(
            InstallStatusPolicy.stagingPercent(100, 100) <=
                InstallStatusPolicy.installPercent(0f),
        )
    }
}
