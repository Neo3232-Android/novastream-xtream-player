package com.neo.novastream.data

import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.SnapshotApplyConflictException
import androidx.compose.runtime.snapshots.SnapshotStateMap

/**
 * Slow-scroll fix (v1.2.284): a single SnapshotStateMap
 * records reads on the whole map, so one art record /
 * rating / logo landing invalidated every composed card
 * reader (30-60 on Home) several times a second while
 * slow-scrolling. Sharding by key hash into 64 snapshot
 * maps cuts that fanout ~512x (64 until v1.2.308: with
 * ~30-60 composed cards reading 3 maps each, shard
 * collisions still recomposed settled cards on unrelated
 * landings); a card only re-reads when
 * its own shard changes. Same Map API for callers;
 * [entries]/[size] read every shard (persist/snapshot
 * paths only, never per card).
 */
class ShardedSnapshotMap<V>(
    private val shardCount: Int = 512,
) : AbstractMutableMap<String, V>() {
    private val shards: List<SnapshotStateMap<String, V>> =
        List(shardCount) { mutableStateMapOf() }

    private fun shard(key: String): SnapshotStateMap<String, V> =
        shards[(key.hashCode() and Int.MAX_VALUE) % shardCount]

    override fun get(key: String): V? = shard(key)[key]
    override fun containsKey(key: String): Boolean =
        shard(key).containsKey(key)
    override fun put(key: String, value: V): V? =
        shard(key).put(key, value)
    override fun remove(key: String): V? = shard(key).remove(key)
    override fun clear() = shards.forEach { it.clear() }

    /**
     * Bulk write as ONE snapshot apply (one invalidation wave
     * instead of a reader notification per entry), but never
     * crash on apply conflict. v1.2.375 crash: cache load ran
     * withMutableSnapshot { putAll(thousands) } on IO while a
     * concurrent writer touched the same shard; the long apply
     * window made SnapshotApplyConflictException kill the app
     * (DefaultDispatcher, ImdbRatings.loadCached). A conflict
     * applies nothing, so retrying the idempotent block is
     * safe; after a few conflicts fall back to direct global
     * writes, which cannot conflict. Bulk loads stay batched
     * in the common case and can never crash the process.
     */
    fun putAllBatched(entries: Map<String, V>) {
        if (entries.isEmpty()) return
        applyBatched { putAll(entries) }
    }

    /** Bulk remove, same conflict-safe batching as above. */
    fun removeAllBatched(keys: Collection<String>) {
        if (keys.isEmpty()) return
        applyBatched { keys.forEach { remove(it) } }
    }

    private fun applyBatched(block: () -> Unit) {
        repeat(3) {
            try {
                Snapshot.withMutableSnapshot(block)
                return
            } catch (e: SnapshotApplyConflictException) {
                // Concurrent writer won this apply; nothing was
                // applied, retry against the newer global state.
            }
        }
        // Still contended: direct writes go to the global
        // snapshot one by one and cannot conflict.
        block()
    }
    override val size: Int get() = shards.sumOf { it.size }

    // AbstractMutableMap.isEmpty() uses size, which sums all
    // 512 shards. Home derivation called cache.isEmpty() per
    // title (49k x 512 shard reads inside Phase A, v1.2.384
    // diagnostics home_phase_a 5.4s). Any non-empty shard
    // proves non-empty; usually the first shard checked.
    override fun isEmpty(): Boolean = shards.none { it.isNotEmpty() }
    /**
     * Persist snapshot without the entries-set allocation
     * (audit1 #34): one presized HashMap filled shard by
     * shard, instead of a LinkedHashSet of SimpleEntry
     * wrappers copied again by toMap().
     */
    fun snapshotMap(): Map<String, V> {
        val out = HashMap<String, V>(size * 2)
        for (shard in shards) out.putAll(shard)
        return out
    }

    override val entries: MutableSet<MutableMap.MutableEntry<String, V>>
        get() {
            val out = LinkedHashSet<MutableMap.MutableEntry<String, V>>()
            for (s in shards) {
                for ((k, v) in s) {
                    out.add(
                        java.util.AbstractMap.SimpleEntry(k, v),
                    )
                }
            }
            return out
        }
}
