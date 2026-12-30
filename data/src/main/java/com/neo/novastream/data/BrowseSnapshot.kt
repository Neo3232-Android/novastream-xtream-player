package com.neo.novastream.data

import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

/**
 * Durable prepared Movies/Series browse snapshot (v1.2.173).
 *
 * Mohammed's catalog is ~32k movies: filter/sort/dedupe on first
 * entry took ~2s every cold launch because the prepared list only
 * lived in memory. This snapshot persists the prepared default
 * browse order as representative IDs (compact) plus a first window
 * of full items, so a relaunch paints posters immediately and then
 * verifies the catalog fingerprint in the background. It is a
 * disposable cache: any key/fingerprint mismatch recomputes and
 * overwrites it, and a stale snapshot is never the final list.
 *
 * No credentials: the scope key is a SHA-256 hash, ordered IDs are
 * catalog stream IDs, and first-window items go through Store's
 * storedForm encryption for direct URLs/headers like HomeSnapshot.
 */
@Serializable
data class BrowseSnapshot(
    val version: Int = BrowseSnapshotLogic.VERSION,
    /** SHA-256 of the exact browse scope (see keyHash). */
    val keyHash: String = "",
    val type: ContentType = ContentType.VOD,
    val catalogFetchedAt: Long = 0L,
    /** Content fingerprint of the catalog section (see fingerprint). */
    val catalogFingerprint: String = "",
    val totalItems: Int = 0,
    val totalVersions: Int = 0,
    /** Representative IDs in prepared browse order. */
    val orderedIds: List<String> = emptyList(),
    /** Only counts > 1; a missing key means one version. */
    val versionCounts: Map<String, Int> = emptyMap(),
    val categoryCounts: Map<String, Int> = emptyMap(),
    /** First window of full items for instant paint. */
    val firstItems: List<StreamItem> = emptyList(),
    /**
     * Performance Engine cache-integrity stamp (v1.2.381):
     * FNV-1a checksum of the canonical encoding with this
     * field zeroed, written by encode() and verified by
     * decode(). 0 = legacy snapshot written before stamping;
     * accepted once and re-stamped on the next save. A
     * mismatch means the file is corrupt/tampered: decode
     * refuses it and the caller deletes + recomputes
     * (self-heal), so corrupt data can never paint.
     */
    val checksum: Long = 0L,
)

object BrowseSnapshotLogic {
    const val VERSION = 1
    const val MAX_FIRST_ITEMS = 360
    const val MAX_ORDERED_IDS = 70_000
    const val MAX_SNAPSHOT_BYTES = 4L * 1024 * 1024

    /**
     * Exact scope hash: profile/viewer/sort/filters/hidden/taste/
     * adult. Any change produces a different hash, so a snapshot
     * prepared under other rules can never paint.
     */
    fun keyHash(
        type: ContentType,
        profileId: String,
        viewerId: String,
        sort: SortMode,
        hideAdult: Boolean,
        hiddenKeys: Set<String>,
        hiddenCategoryIds: Set<String>,
        tasteHiddenKeys: Set<String>,
        filters: Discovery.BrowseFilters,
    ): String {
        val scope = buildString {
            append("v").append(VERSION).append('|')
            append(type.name).append('|')
            append(profileId).append('|')
            append(viewerId).append('|')
            append(sort.name).append('|')
            append(hideAdult).append('|')
            append(filters.toString()).append('|')
            append(hiddenKeys.sorted().joinToString(",")).append('|')
            append(hiddenCategoryIds.sorted().joinToString(",")).append('|')
            append(tasteHiddenKeys.sorted().joinToString(","))
        }
        return sha256Hex(scope)
    }

    /**
     * Audit2 #39: strong fingerprint of a key set. The browse
     * cache key used Set.hashCode() (32-bit, order-insensitive
     * sum): two different hidden/taste sets could collide and
     * serve a list filtered for someone else — including adult
     * titles a kids viewer must not see. SHA-256 over sorted,
     * length-prefixed entries cannot collide in practice and
     * cannot be confused by separator characters in keys.
     */
    fun setFingerprint(values: Set<String>): String {
        if (values.isEmpty()) return "empty"
        val digest = MessageDigest.getInstance("SHA-256")
        for (value in values.sorted()) {
            digest.update(value.length.toString().toByteArray())
            digest.update(':'.code.toByte())
            digest.update(value.toByteArray(Charsets.UTF_8))
            digest.update(';'.code.toByte())
        }
        return digest.digest()
            .joinToString("") { "%02x".format(it) }
    }

    /**
     * Length-prefixed key encoding: fields containing the old
     * '|' separator (query text, profile ids) can no longer
     * alias a different field split (audit2 #39).
     */
    fun encodeKeyParts(parts: List<String>): String =
        parts.joinToString("") { "${it.length}:${it};" }

    fun sha256Hex(value: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    /**
     * Cheap content fingerprint of one catalog section. FNV-1a over
     * the fields that can change the prepared list (identity, name,
     * added stamp, category, poster, adult flag, extension) plus
     * category names. String hashCodes are cached by the runtime,
     * so this is a single O(n) pass of integer mixes — far cheaper
     * than the sort/dedupe it guards.
     */
    fun fingerprint(
        type: ContentType,
        items: List<StreamItem>,
        categories: List<Category>,
    ): String {
        var hash = -3750763034362895579L // FNV-1a 64 offset basis
        fun mix(value: Long) {
            hash = hash xor value
            hash *= 1099511628211L // FNV prime
        }
        fun mixString(value: String) {
            mix(value.length.toLong())
            mix(value.hashCode().toLong())
        }
        mix(type.ordinal.toLong())
        mix(items.size.toLong())
        for (item in items) {
            mixString(item.id)
            mixString(item.name)
            mix(item.added)
            mixString(item.categoryId)
            mixString(item.icon)
            mixString(item.ext)
            mix(if (item.isAdult) 1L else 0L)
        }
        mix(categories.size.toLong())
        for (category in categories) {
            mixString(category.id)
            mixString(category.name)
        }
        return "%016x".format(hash)
    }

    fun fromResult(
        keyHash: String,
        type: ContentType,
        catalogFetchedAt: Long,
        catalogFingerprint: String,
        result: Discovery.BrowseResult,
        categoryCounts: Map<String, Int>,
    ): BrowseSnapshot? {
        if (result.items.size > MAX_ORDERED_IDS) return null
        return BrowseSnapshot(
            keyHash = keyHash,
            type = type,
            catalogFetchedAt = catalogFetchedAt,
            catalogFingerprint = catalogFingerprint,
            totalItems = result.items.size,
            totalVersions = result.totalVersions,
            orderedIds = result.items.map { it.id },
            versionCounts = result.versionCounts.filterValues { it > 1 },
            categoryCounts = categoryCounts,
            firstItems = result.items.take(MAX_FIRST_ITEMS),
        )
    }

    /**
     * Structural validation before a snapshot may paint. Corrupt,
     * oversized, wrong-version or wrong-scope snapshots are ignored
     * (the caller recomputes), never partially trusted.
     */
    fun isValid(
        snapshot: BrowseSnapshot,
        expectedKeyHash: String,
        expectedType: ContentType,
        expectedCatalogFetchedAt: Long,
    ): Boolean = isPaintable(snapshot, expectedKeyHash, expectedType) &&
        snapshot.catalogFetchedAt == expectedCatalogFetchedAt

    /**
     * Stale-while-revalidate paint gate (v1.2.379): a catalog
     * refresh changes fetchedAt, which used to invalidate the
     * snapshot and blank Movies/Series on "Loading titles…"
     * while 32k titles recomputed. Scope (keyHash: profile/
     * viewer/sort/hidden/taste/adult) must still match exactly,
     * so a stale paint can never show another viewer's list;
     * only the catalog generation may differ. The caller paints
     * resolved IDs instantly and verifies/recomputes behind it.
     */
    fun isPaintable(
        snapshot: BrowseSnapshot,
        expectedKeyHash: String,
        expectedType: ContentType,
    ): Boolean {
        if (snapshot.version != VERSION) return false
        if (snapshot.keyHash != expectedKeyHash) return false
        if (snapshot.type != expectedType) return false
        if (snapshot.catalogFingerprint.isBlank()) return false
        if (snapshot.totalItems < 0 || snapshot.totalVersions < snapshot.totalItems) {
            return false
        }
        if (snapshot.orderedIds.size != snapshot.totalItems) return false
        if (snapshot.orderedIds.size > MAX_ORDERED_IDS) return false
        if (snapshot.orderedIds.any { it.isBlank() }) return false
        if (snapshot.firstItems.size > MAX_FIRST_ITEMS) return false
        if (snapshot.firstItems.size > snapshot.orderedIds.size) return false
        // First window must be the head of the prepared order.
        for ((index, item) in snapshot.firstItems.withIndex()) {
            if (item.id != snapshot.orderedIds[index]) return false
            if (item.type != expectedType) return false
        }
        if (snapshot.versionCounts.values.any { it < 2 || it > 10_000 }) {
            return false
        }
        if (snapshot.categoryCounts.values.any { it < 0 }) return false
        return true
    }

    /**
     * Resolve the prepared order against the live catalog. Returns
     * the full result when every ID resolves; otherwise a partial
     * first-window result (totalItems still reports the full count
     * for the header) that the caller must verify/replace — a
     * partial paint is never final.
     */
    fun resolve(
        snapshot: BrowseSnapshot,
        catalogItems: List<StreamItem>,
    ): Discovery.BrowseResult {
        val byId = HashMap<String, StreamItem>(catalogItems.size)
        for (item in catalogItems) byId[item.id] = item
        val resolved = ArrayList<StreamItem>(snapshot.orderedIds.size)
        for (id in snapshot.orderedIds) {
            // Skip IDs the refreshed catalog dropped instead of
            // truncating at the first missing one: a refresh
            // removing one early title used to collapse the
            // paint to the 360-item first window.
            byId[id]?.let { resolved.add(it) }
        }
        if (resolved.isEmpty()) {
            return Discovery.BrowseResult(
                items = snapshot.firstItems,
                versionCounts = snapshot.versionCounts,
                totalVersions = snapshot.totalVersions,
                totalItems = snapshot.totalItems,
            )
        }
        val missing = snapshot.orderedIds.size - resolved.size
        return Discovery.BrowseResult(
            items = resolved,
            versionCounts = snapshot.versionCounts,
            totalVersions = (snapshot.totalVersions - missing)
                .coerceAtLeast(resolved.size),
            totalItems = resolved.size,
        )
    }

    fun isFullyResolved(
        snapshot: BrowseSnapshot,
        result: Discovery.BrowseResult,
    ): Boolean = result.items.size == snapshot.orderedIds.size

    /** Canonical bytes the checksum covers (stamp zeroed). */
    private fun canonical(snapshot: BrowseSnapshot): ByteArray =
        JsonUtil.json.encodeToString(
            BrowseSnapshot.serializer(),
            snapshot.copy(checksum = 0L),
        ).toByteArray(Charsets.UTF_8)

    fun encode(snapshot: BrowseSnapshot): String {
        val stamped = snapshot.copy(
            checksum = PerformanceEngine.checksum(
                canonical(snapshot),
            ),
        )
        return JsonUtil.json.encodeToString(
            BrowseSnapshot.serializer(), stamped,
        )
    }

    /** True when a stamped snapshot's checksum does not
     *  match its content (corrupt/tampered file). */
    fun isChecksumMismatch(snapshot: BrowseSnapshot): Boolean =
        snapshot.checksum != 0L &&
            !PerformanceEngine.cacheIntact(
                canonical(snapshot), snapshot.checksum,
            )

    fun decode(raw: String?): BrowseSnapshot? {
        if (raw.isNullOrBlank()) return null
        if (raw.toByteArray(Charsets.UTF_8).size > MAX_SNAPSHOT_BYTES) {
            return null
        }
        val snapshot = runCatching {
            JsonUtil.json.decodeFromString(BrowseSnapshot.serializer(), raw)
        }.getOrNull() ?: return null
        // Self-heal gate: a stamped snapshot whose content no
        // longer matches its checksum is refused whole; the
        // caller deletes the file and recomputes.
        if (isChecksumMismatch(snapshot)) return null
        return snapshot
    }
}

/** Outcome of one shared-compute attempt. */
sealed interface ComputeOutcome<out V> {
    data class Completed<V>(val value: V) : ComputeOutcome<V>
    /** Aborted to let higher-priority work run; requeue me. */
    data object Retry : ComputeOutcome<Nothing>
    /** Obsolete (e.g. catalog replaced); drop me. */
    data object Cancelled : ComputeOutcome<Nothing>
    /**
     * Background gate closed (scrolling/posters busy): free the
     * compute slot and requeue after [retryAfterMs] instead of
     * occupying it while waiting (v1.2.174). Waiters stay adopted.
     */
    data class Deferred(val retryAfterMs: Long) : ComputeOutcome<Nothing>
}

/**
 * Shared in-flight compute registry (v1.2.173): prewarm and a user
 * tap on the same browse key adopt ONE computation instead of two
 * competing 32k dedupes. One compute runs at a time; higher
 * priority (a tapped section) jumps the queue and a running
 * low-priority compute is asked to abort/requeue via the
 * shouldContinue callback. Cancelling a waiter never cancels the
 * shared work other waiters adopted.
 */
class SharedCompute<K, V>(
    private val scope: CoroutineScope = CoroutineScope(
        SupervisorJob() + PerformanceEngine.backgroundPool,
    ),
    private val maxConcurrent: Int = 1,
) {
    private class Task<K, V>(
        val key: K,
        var priority: Int,
        val block: suspend (() -> Boolean, () -> Int) -> ComputeOutcome<V>,
        val deferred: CompletableDeferred<V> = CompletableDeferred(),
    ) {
        var started: Boolean = false
        var waiters: Int = 0
        var notBeforeMs: Long = 0L
    }

    private val lock = Any()
    private val tasks = LinkedHashMap<K, Task<K, V>>()
    private var running = 0

    val inFlightCount: Int get() = synchronized(lock) { tasks.size }

    suspend fun computeOnce(
        key: K,
        priority: Int = 0,
        block: suspend (() -> Boolean, () -> Int) -> ComputeOutcome<V>,
    ): V {
        val task = synchronized(lock) {
            val existing = tasks[key]
            if (existing != null) {
                // A tap adopting queued prewarm raises its priority.
                if (!existing.started && priority > existing.priority) {
                    existing.priority = priority
                }
                existing
            } else {
                Task(key, priority, block).also { tasks[key] = it }
            }.also { it.waiters++ }
        }
        pump()
        try {
            return task.deferred.await()
        } finally {
            synchronized(lock) { task.waiters-- }
            // Audit2 #39: queued work nobody waits for anymore
            // (typing moved on, catalog replaced) is dropped
            // instead of retained until it reaches the front.
            pruneObsolete()
        }
    }

    /** Drop queued (not started) tasks with zero waiters. */
    private fun pruneObsolete() {
        val dropped = synchronized(lock) {
            val obsolete = tasks.values.filter {
                !it.started && it.waiters <= 0
            }
            obsolete.forEach { tasks.remove(it.key) }
            obsolete
        }
        dropped.forEach { it.deferred.cancel() }
        if (dropped.isNotEmpty()) pump()
    }

    private fun hasHigherPriorityWaiting(priority: Int): Boolean =
        synchronized(lock) {
            tasks.values.any { !it.started && it.priority > priority }
        }

    private fun pump() {
        val toStart = ArrayList<Task<K, V>>()
        synchronized(lock) {
            while (running < maxConcurrent) {
                val nowMs = System.currentTimeMillis()
                val next = tasks.values
                    .filter { !it.started && it.notBeforeMs <= nowMs }
                    .maxByOrNull { it.priority }
                    ?: break
                next.started = true
                running++
                toStart.add(next)
            }
        }
        for (task in toStart) {
            scope.launch {
                var outcome: ComputeOutcome<V> = ComputeOutcome.Cancelled
                try {
                    outcome = task.block(
                        {
                            // Abort/requeue when higher-priority work
                            // waits, or when every waiter left (typing
                            // moved on, prewarm inputs changed).
                            !hasHigherPriorityWaiting(task.priority) &&
                                synchronized(lock) { task.waiters > 0 }
                        },
                        // Live priority: a tap adopting queued
                        // prewarm raises it, so gate checks inside
                        // the block see the tap, not the prewarm.
                        { synchronized(lock) { task.priority } },
                    )
                } catch (e: CancellationException) {
                    outcome = ComputeOutcome.Cancelled
                } catch (e: Exception) {
                    synchronized(lock) {
                        tasks.remove(task.key)
                        running--
                    }
                    task.deferred.completeExceptionally(e)
                    pump()
                    return@launch
                }
                var requeue = false
                var deferMs = 0L
                synchronized(lock) {
                    running--
                    when (outcome) {
                        is ComputeOutcome.Completed -> tasks.remove(task.key)
                        ComputeOutcome.Cancelled -> tasks.remove(task.key)
                        is ComputeOutcome.Deferred -> {
                            if (task.deferred.isActive && task.waiters > 0) {
                                task.started = false
                                task.notBeforeMs =
                                    System.currentTimeMillis() +
                                        outcome.retryAfterMs
                                deferMs = outcome.retryAfterMs
                                requeue = true
                            } else {
                                tasks.remove(task.key)
                            }
                        }
                        ComputeOutcome.Retry -> {
                            // Requeue only if a waiter still wants it
                            // and higher-priority work is the reason.
                            if (task.deferred.isActive && task.waiters > 0 &&
                                hasHigherPriorityWaitingLocked(task.priority)
                            ) {
                                task.started = false
                                requeue = true
                            } else if (task.deferred.isActive) {
                                // Aborted for another reason (obsolete
                                // catalog): complete by retrying once
                                // inline is wrong; drop and let the
                                // waiter recompute fresh.
                                tasks.remove(task.key)
                            } else {
                                tasks.remove(task.key)
                            }
                        }
                    }
                }
                when (outcome) {
                    is ComputeOutcome.Completed ->
                        task.deferred.complete(outcome.value)
                    ComputeOutcome.Cancelled ->
                        task.deferred.cancel()
                    is ComputeOutcome.Deferred -> {
                        if (!requeue && task.deferred.isActive) {
                            task.deferred.cancel()
                        }
                    }
                    ComputeOutcome.Retry -> {
                        if (!requeue && task.deferred.isActive) {
                            // No higher-priority work remains: run the
                            // block again through a fresh registration
                            // would lose waiters, so complete by
                            // re-running here is handled by pump via
                            // requeue flag; this branch means obsolete.
                            task.deferred.cancel()
                        }
                    }
                }
                if (deferMs > 0) {
                    // Slot is free meanwhile; requeue after the
                    // gate recheck interval. Other queued work
                    // may use the slot right away.
                    scope.launch {
                        delay(deferMs)
                        pump()
                    }
                }
                pump()
            }
        }
    }

    private fun hasHigherPriorityWaitingLocked(priority: Int): Boolean =
        tasks.values.any { !it.started && it.priority > priority }
}
