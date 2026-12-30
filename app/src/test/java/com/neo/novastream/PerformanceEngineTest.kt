package com.neo.novastream

import com.neo.novastream.data.PerformanceEngine
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Performance Engine coordinator (v1.2.380): fault isolation,
 *  circuit breaker, watchdog, backpressure, cache integrity,
 *  benchmark gate. */
class PerformanceEngineTest {

    @Before
    fun reset() = PerformanceEngine.resetForTest()

    @Test
    fun `completed run returns value and diagnostics`() = runBlocking {
        val outcome = PerformanceEngine.run(
            PerformanceEngine.Lane.DISCOVERY,
        ) { 42 }
        assertEquals(
            PerformanceEngine.Outcome.Completed(42), outcome,
        )
        assertEquals(
            1L,
            PerformanceEngine.diagnostics()
                .getValue(PerformanceEngine.Lane.DISCOVERY).succeeded,
        )
    }

    @Test
    fun `failure is isolated and breaker opens after threshold`() =
        runBlocking {
            repeat(PerformanceEngine.BREAKER_FAILURE_THRESHOLD) {
                val outcome = PerformanceEngine.run(
                    PerformanceEngine.Lane.COLOUR,
                ) { throw IllegalStateException("boom") }
                assertTrue(
                    outcome is PerformanceEngine.Outcome.Failed,
                )
            }
            val rejected = PerformanceEngine.run(
                PerformanceEngine.Lane.COLOUR,
            ) { 1 }
            assertEquals(
                PerformanceEngine.Outcome.RejectedBreakerOpen,
                rejected,
            )
            assertEquals(
                1L,
                PerformanceEngine.diagnostics()
                    .getValue(PerformanceEngine.Lane.COLOUR)
                    .breakerOpens,
            )
        }

    @Test
    fun `watchdog times out a hung task`() = runBlocking {
        val outcome = PerformanceEngine.run(
            PerformanceEngine.Lane.EFFECTS,
            watchdogMs = 50L,
        ) {
            delay(5_000)
            1
        }
        assertEquals(
            PerformanceEngine.Outcome.WatchdogTimeout, outcome,
        )
    }

    @Test
    fun `backpressure rejects beyond lane bound`() = runBlocking {
        val first = async {
            PerformanceEngine.run(
                PerformanceEngine.Lane.DISCOVERY,
            ) {
                delay(300)
                1
            }
        }
        delay(50)
        val second = PerformanceEngine.run(
            PerformanceEngine.Lane.DISCOVERY,
        ) { 2 }
        assertEquals(
            PerformanceEngine.Outcome.RejectedBackpressure,
            second,
        )
        assertEquals(
            PerformanceEngine.Outcome.Completed(1), first.await(),
        )
    }

    @Test
    fun `breaker policy and cache integrity and benchmark gate`() {
        assertTrue(PerformanceEngine.breakerAllows(100, 0, false))
        assertFalse(PerformanceEngine.breakerAllows(100, 200, false))
        assertFalse(PerformanceEngine.breakerAllows(300, 200, true))
        val bytes = "catalog".toByteArray()
        val sum = PerformanceEngine.checksum(bytes)
        assertTrue(PerformanceEngine.cacheIntact(bytes, sum))
        assertFalse(
            PerformanceEngine.cacheIntact(
                "tampered".toByteArray(), sum,
            ),
        )
        assertFalse(PerformanceEngine.cacheIntact(ByteArray(0), sum))
        assertTrue(
            PerformanceEngine.benchmarkPasses(
                listOf(10, 12, 11, 90), budgetMs = 20,
            ),
        )
        assertFalse(
            PerformanceEngine.benchmarkPasses(
                listOf(30, 40, 50), budgetMs = 20,
            ),
        )
        assertFalse(
            PerformanceEngine.benchmarkPasses(emptyList(), 20),
        )
    }
}
