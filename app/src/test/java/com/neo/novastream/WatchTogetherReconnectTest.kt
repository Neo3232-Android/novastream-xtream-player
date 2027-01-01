package com.neo.novastream

import com.neo.novastream.data.WatchTogetherClient

import com.neo.novastream.data.MqttPublishQueue
import com.neo.novastream.data.WatchTogether
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Reconnect hardening: jittered backoff bounds and ephemeral
 * queue expiry, so a long outage never replays stale chat or
 * buffering state into a room.
 */
class WatchTogetherReconnectTest {

    @Test
    fun backoffStartsFastAndCapsAtFifteenSeconds() {
        // Attempt 0: 500ms base, jittered 75-125%.
        assertEquals(375L, WatchTogether.reconnectBackoffMs(0, 0.0))
        assertTrue(WatchTogether.reconnectBackoffMs(0, 0.999) in 375L..625L)
        // Doubling, then the 15s cap (jittered to at most 18.75s).
        assertEquals(750L, WatchTogether.reconnectBackoffMs(1, 0.0))
        assertEquals(3_000L, WatchTogether.reconnectBackoffMs(3, 0.0))
        assertEquals(11_250L, WatchTogether.reconnectBackoffMs(5, 0.0))
        assertEquals(11_250L, WatchTogether.reconnectBackoffMs(50, 0.0))
        assertTrue(
            WatchTogether.reconnectBackoffMs(50, 0.999) <= 18_750L,
        )
        // Negative attempts never underflow.
        assertEquals(375L, WatchTogether.reconnectBackoffMs(-3, 0.0))
    }

    @Test
    fun ephemeralQueueEntriesExpireButHelloAndStateSurvive() {
        val queue = MqttPublishQueue()
        val t0 = 1_000_000L
        queue.enqueue("hello", byteArrayOf(1), t0)
        queue.enqueue("state", byteArrayOf(2), t0)
        queue.enqueue("chat", byteArrayOf(3), t0)
        queue.enqueue("buffering", byteArrayOf(4), t0)
        // Fresh drain keeps everything, in order.
        assertEquals(
            listOf(1, 2, 3, 4),
            queue.drain(t0 + 1_000L).map { it[0].toInt() },
        )

        queue.enqueue("hello", byteArrayOf(1), t0)
        queue.enqueue("state", byteArrayOf(2), t0)
        queue.enqueue("chat", byteArrayOf(3), t0)
        queue.enqueue("ready", byteArrayOf(5), t0)
        // After a long outage only hello/state replay.
        assertEquals(
            listOf(1, 2),
            queue.drain(t0 + 120_000L).map { it[0].toInt() },
        )
    }

    @Test
    fun reconnectYieldDecisionNeverStrandsJoinedSession() {
        // Not joined: no attempt at all.
        assertEquals(
            WatchTogetherClient.ReconnectDecision.STOPPED,
            WatchTogetherClient.reconnectDecision(
                joined = false, shouldYield = false,
            ),
        )
        assertEquals(
            WatchTogetherClient.ReconnectDecision.STOPPED,
            WatchTogetherClient.reconnectDecision(
                joined = false, shouldYield = true,
            ),
        )
        // Joined, budget clear: proceed routed.
        assertEquals(
            WatchTogetherClient.ReconnectDecision
                .PROCEED_ROUTED,
            WatchTogetherClient.reconnectDecision(
                joined = true, shouldYield = false,
            ),
        )
        // Joined, budget closed (e.g. playback): bounded
        // yield then urgent reconnect — never an unbounded
        // checkpoint that strands the room.
        assertEquals(
            WatchTogetherClient.ReconnectDecision
                .YIELD_BOUNDED_THEN_URGENT,
            WatchTogetherClient.reconnectDecision(
                joined = true, shouldYield = true,
            ),
        )
        assertTrue(
            WatchTogetherClient.RECONNECT_YIELD_BOUND_MS in
                1L..2_000L,
        )
    }

}
