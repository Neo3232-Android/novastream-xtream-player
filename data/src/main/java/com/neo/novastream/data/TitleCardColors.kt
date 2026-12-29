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

    // Identity -> key index for synchronous first-paint
    // peek (v6): cards must paint exact colour on the
    // first frame, never neutral then colour. Only
    // current-version (|c6) entries are indexed; v5
    // charcoal entries are ignored.
    private val byIdentity =
        java.util.concurrent.ConcurrentHashMap<String, String>()

    private fun index(key: String) {
        if (!key.endsWith("|c6")) return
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
        val incoming = cached.filterKeys { it !in resolved }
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
        val evict = resolved.entries
            .take(resolved.size - (MAX_ENTRIES - 500))
            .map { it.key }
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
