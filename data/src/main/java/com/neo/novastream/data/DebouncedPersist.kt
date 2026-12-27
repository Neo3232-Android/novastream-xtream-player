package com.neo.novastream.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Debounced cache persistence (extracted from AppViewModel,
 * audit1 #48 safe extraction + audit2 #36 race fix).
 *
 * Before: plain `job`/`latest` vars mutated from whichever
 * thread resolved a rating/logo, and cancelling the debounce
 * job could not stop a save already running — an older whole-map
 * write could land after a newer one. Now every call stamps a
 * generation under a lock, and the actual save runs under a
 * mutex only if its generation is still the latest; a save that
 * was superseded while waiting is dropped, never written stale.
 */
class DebouncedPersist<T>(
    private val scope: CoroutineScope,
    private val debounceMs: Long = 2_000L,
    private val maxWaitMs: Long = 60_000L,
    private val save: suspend (T) -> Unit,
) {
    private val lock = Any()
    private val saveMutex = Mutex()
    private var job: Job? = null
    private var latest: T? = null
    private var generation = 0L
    private var firstPendingMs = 0L

    operator fun invoke(value: T) {
        val (gen, waitMs) = synchronized(lock) {
            val now = System.currentTimeMillis()
            if (job?.isActive != true) firstPendingMs = now
            latest = value
            generation++
            val wait = minOf(
                debounceMs,
                maxWaitMs - (now - firstPendingMs),
            ).coerceAtLeast(0L)
            job?.cancel()
            generation to wait
        }
        val launched = scope.launch(Dispatchers.IO) {
            delay(waitMs)
            saveMutex.withLock {
                val snapshot = synchronized(lock) {
                    if (gen != generation) {
                        null
                    } else {
                        latest.also { latest = null }
                    }
                }
                if (snapshot != null) {
                    runCatching { save(snapshot) }.onFailure {
                        AppLog.w("debounced-persist") {
                            "save failed: ${it.javaClass.simpleName}"
                        }
                    }
                }
            }
        }
        synchronized(lock) { job = launched }
    }

    /** Drop any pending save (profile switch / clear). */
    fun cancel() {
        synchronized(lock) {
            generation++
            latest = null
            job?.cancel()
            job = null
        }
    }
}

/**
 * Lazy variant: the snapshot is taken when the write runs, not
 * when it is scheduled (rating prefetch resolves thousands of
 * titles; copying the map per resolution was the churn).
 */
class DebouncedPersistLazy(
    private val scope: CoroutineScope,
    private val debounceMs: Long = 5_000L,
    private val maxWaitMs: Long = 60_000L,
    private val save: suspend () -> Unit,
) {
    private val delegate = DebouncedPersist<Unit>(
        scope, debounceMs, maxWaitMs,
    ) { save() }

    operator fun invoke() = delegate(Unit)

    fun cancel() = delegate.cancel()
}
