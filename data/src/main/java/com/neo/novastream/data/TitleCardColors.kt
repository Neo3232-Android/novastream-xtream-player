package com.neo.novastream.data

/**
 * Persisted title-card art colours (Mohammed
 * 2026-12-29, accurate+instant): one assigned palette
 * per title+poster identity, loaded at startup like
 * rating caches so reopen/scroll/tab paints the exact
 * same colour on the first frame. Bounded; persist is
 * debounced by AppViewModel like ChannelLogos.
 */
object TitleCardColors {
    val resolved = ShardedSnapshotMap<String>()

    @Volatile var persist: (() -> Unit)? = null

    const val MAX_ENTRIES = 5_000

    // Identity -> key index for window-first peek.
    // Only |c10 candidate pools are indexed (v1.2.366
    // once-for-all pools); older |c6-|c9 decisions are
    // ignored so posters re-extract a fresh top-12
    // pool. Assignment-cache entries (assign|...) load
    // alongside pools but are never identity-indexed.
    // BUG FIXED v1.2.366: this index still required
    // |c8 while the engine wrote |c9, so persisted
    // pools never reloaded after process death.
    private val byIdentity =
        java.util.concurrent.ConcurrentHashMap<String, String>()

    private fun index(key: String) {
        if (!key.endsWith("|c10")) return
        val identity = key.split('|').take(2)
            .joinToString("|")
        byIdentity[identity] = key
    }

    fun forIdentity(
        identity: String,
    ): Pair<String, String>? {
        val key = byIdentity[identity] ?: return null
        val value = resolved[key] ?: return null
        return key to value
    }

    fun loadCached(cached: Map<String, String>) {
        val incoming = cached.filterKeys {
            (it.endsWith("|c10") ||
                it.startsWith("assign|")) &&
                it !in resolved
        }
        if (incoming.isEmpty()) return
        androidx.compose.runtime.snapshots.Snapshot
            .withMutableSnapshot { resolved.putAll(incoming) }
        incoming.keys.forEach { index(it) }
        trimToCap()
    }

    fun save(key: String, value: String) {
        if (resolved[key] == value) return
        resolved[key] = value
        index(key)
        trimToCap()
        persist?.invoke()
    }

    private fun trimToCap() {
        if (resolved.size <= MAX_ENTRIES) return
        val excess = resolved.size - (MAX_ENTRIES - 500)
        val assignKeys = resolved.keys
            .filter { it.startsWith("assign|") }
        val poolKeys = resolved.keys
            .filter { !it.startsWith("assign|") }
        val evict = (assignKeys + poolKeys)
            .take(excess)
        androidx.compose.runtime.snapshots.Snapshot
            .withMutableSnapshot {
                evict.forEach { resolved.remove(it) }
            }
        evict.forEach { key ->
            val identity = key.split('|').take(2)
                .joinToString("|")
            byIdentity.remove(identity, key)
        }
    }
}
