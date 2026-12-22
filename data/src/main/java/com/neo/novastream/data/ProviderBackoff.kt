package com.neo.novastream.data

import java.util.concurrent.ConcurrentHashMap
import kotlin.math.min

/** Per-provider exponential backoff + circuit breaker for unofficial
 * metadata services. Success closes; repeated failures open briefly. */
object ProviderBackoff {
    data class State(val failures: Int = 0, val openUntilMs: Long = 0L)
    private val states = ConcurrentHashMap<String, State>()
    const val FAILURE_THRESHOLD = 3
    const val BASE_BACKOFF_MS = 30_000L
    const val MAX_BACKOFF_MS = 15 * 60_000L

    fun canRequest(provider: String, nowMs: Long = System.currentTimeMillis()): Boolean =
        (states[provider]?.openUntilMs ?: 0L) <= nowMs

    fun recordSuccess(provider: String) { states.remove(provider) }

    fun recordFailure(provider: String, nowMs: Long = System.currentTimeMillis()): State {
        val nextFailures = (states[provider]?.failures ?: 0) + 1
        val openUntil = if (nextFailures >= FAILURE_THRESHOLD) {
            val shift = min(nextFailures - FAILURE_THRESHOLD, 5)
            nowMs + min(BASE_BACKOFF_MS shl shift, MAX_BACKOFF_MS)
        } else 0L
        return State(nextFailures, openUntil).also { states[provider] = it }
    }

    fun state(provider: String): State = states[provider] ?: State()
    fun clearForTest() = states.clear()
}
