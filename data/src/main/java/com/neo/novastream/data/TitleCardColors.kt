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

    fun loadCached(cached: Map<String, String>) {
        val incoming = cached.filterKeys { it !in resolved }
        if (incoming.isEmpty()) return
        androidx.compose.runtime.snapshots.Snapshot
            .withMutableSnapshot { resolved.putAll(incoming) }
        trimToCap()
    }

    fun save(key: String, value: String) {
        if (resolved[key] == value) return
        resolved[key] = value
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
    }
}
