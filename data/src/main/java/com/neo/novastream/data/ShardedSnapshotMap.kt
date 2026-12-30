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

    /**
     * Plain mirror of every write (v1.2.386 crash guard).
     * v1.2.385 GT 6 crash: HeroCarousel mergedGenre ->
     * resolved[key] on main during pager subcomposition
     * threw "Reading a state that was created after the
     * snapshot was taken". A shard whose state record was
     * created after the reading snapshot was taken (map
     * first initialized on a background thread while a
     * subcomposition snapshot was already open) has no
     * record visible to that snapshot, and
     * SnapshotStateMap.get throws instead of returning a
     * value. A fresh snapshot taken inside the stale one
     * inherits its visibility, so retrying cannot help
     * (proven by V386CrashJankTest). The mirror is the
     * fallback: reads that throw answer from it, writes
     * update it first so it never lags a landed write.
     * Normal reads keep full per-shard subscription; only
     * the crash-race read loses observation. MainActivity
     * also eagerly initializes every sharded map before
     * first composition so records predate snapshots.
     * Never crash the process over a cache access.
     */
    private val mirror =
        java.util.concurrent.ConcurrentHashMap<String, V>()

    private fun <T> safeRead(
        block: () -> T,
        fallback: () -> T,
    ): T = try {
        block()
    } catch (e: IllegalStateException) {
        fallback()
    }

    /** Shard write that can never crash: a stale or
     *  read-only outer snapshot rejects the write, the
     *  mirror already holds the value, and the next
     *  successful write to the shard re-syncs subscribers. */
    private fun safeShardWrite(block: () -> Unit) {
        try {
            block()
        } catch (e: IllegalStateException) {
            // Mirror is authoritative for fallback reads;
            // see class comment above.
        }
    }

    override fun get(key: String): V? {
        // Touch the shard for per-shard subscription, but
        // the mirror is authoritative: a write rejected by
        // a stale snapshot lives only in the mirror, and a
        // read in a stale snapshot throws on the shard.
        val shardValue = safeRead({ shard(key)[key] }, { null })
        return mirror[key] ?: shardValue
    }
    override fun containsKey(key: String): Boolean {
        val inShard = safeRead(
            { shard(key).containsKey(key) },
            { false },
        )
        return mirror.containsKey(key) || inShard
    }
    override fun put(key: String, value: V): V? {
        val previous = mirror.put(key, value)
        safeShardWrite { shard(key).put(key, value) }
        return previous
    }
    override fun remove(key: String): V? {
        val previous = mirror.remove(key)
        safeShardWrite { shard(key).remove(key) }
        return previous
    }
    override fun clear() {
        mirror.clear()
        safeShardWrite { shards.forEach { it.clear() } }
    }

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
            } catch (e: IllegalStateException) {
                // Stale/read-only outer snapshot (v1.2.385
                // crash class): direct writes update the
                // mirror and best-effort the shards instead
                // of crashing a cache load.
                block()
                return
            }
        }
        // Still contended: direct writes go to the global
        // snapshot one by one and cannot conflict.
        block()
    }
    override val size: Int
        get() = safeRead(
            { shards.sumOf { it.size } },
            { mirror.size },
        )

    // AbstractMutableMap.isEmpty() uses size, which sums all
    // 512 shards. Home derivation called cache.isEmpty() per
    // title (49k x 512 shard reads inside Phase A, v1.2.384
    // diagnostics home_phase_a 5.4s). Any non-empty shard
    // proves non-empty; usually the first shard checked.
    override fun isEmpty(): Boolean = safeRead(
        { shards.none { it.isNotEmpty() } },
        { mirror.isEmpty() },
    )
    /**
     * Persist snapshot without the entries-set allocation
     * (audit1 #34): one presized HashMap filled shard by
     * shard, instead of a LinkedHashSet of SimpleEntry
     * wrappers copied again by toMap().
     */
    fun snapshotMap(): Map<String, V> =
        // Mirror copy: no 512 shard snapshot reads, no
        // stale-snapshot crash class, same contents.
        HashMap(mirror)

    override val entries: MutableSet<MutableMap.MutableEntry<String, V>>
        get() = safeRead(
            {
                val out =
                    LinkedHashSet<MutableMap.MutableEntry<String, V>>()
                for (s in shards) {
                    for ((k, v) in s) {
                        out.add(
                            java.util.AbstractMap
                                .SimpleEntry(k, v),
                        )
                    }
                }
                out
            },
            {
                mirror.entries.mapTo(LinkedHashSet()) { (k, v) ->
                    java.util.AbstractMap.SimpleEntry(k, v)
                }
            },
        )
}
