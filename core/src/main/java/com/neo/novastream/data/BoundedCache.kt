package com.neo.novastream.data

/**
 * Bounded LRU cache (backlog D): entry-count AND byte budget,
 * whichever bites first. The ambient-backdrop bitmap cache was an
 * unbounded map keyed by theme-pack mood — every pack switch kept
 * another ~2.5 MB full-screen bitmap alive for the whole session.
 * Pure Kotlin (no Android types) so the eviction policy is
 * unit-tested directly; callers supply the byte size of a value.
 *
 * Evicted values are only unreferenced, never recycled/disposed:
 * a bitmap may still be on screen in the composition that asked
 * for it, and recycling a drawn bitmap crashes.
 */
class BoundedLruCache<K, V>(
    private val maxEntries: Int,
    private val maxBytes: Long,
    private val sizeOf: (V) -> Long,
) {
    init {
        require(maxEntries > 0) { "maxEntries must be positive" }
        require(maxBytes > 0) { "maxBytes must be positive" }
    }

    // Access-ordered: get() promotes, so iteration starts at the
    // least-recently-used entry.
    private val map = LinkedHashMap<K, V>(16, 0.75f, true)
    private var bytes: Long = 0L

    val size: Int get() = map.size
    val byteSize: Long get() = bytes

    @Synchronized
    fun get(key: K): V? = map[key]

    @Synchronized
    fun put(key: K, value: V) {
        map.remove(key)?.let { bytes -= sizeOf(it).coerceAtLeast(0L) }
        val valueBytes = sizeOf(value).coerceAtLeast(0L)
        // A single value bigger than the whole budget is never
        // cached (the caller still uses it for this frame).
        if (valueBytes > maxBytes) return
        map[key] = value
        bytes += valueBytes
        evict()
    }

    @Synchronized
    fun clear() {
        map.clear()
        bytes = 0L
    }

    /** Keys eldest-first (test/diagnostic visibility). */
    @Synchronized
    fun keysEldestFirst(): List<K> = map.keys.toList()

    private fun evict() {
        val iterator = map.entries.iterator()
        while ((map.size > maxEntries || bytes > maxBytes) && iterator.hasNext()) {
            val eldest = iterator.next()
            bytes -= sizeOf(eldest.value).coerceAtLeast(0L)
            iterator.remove()
        }
        if (bytes < 0L) bytes = 0L
    }
}

/**
 * Trim a persisted string cache (backdrop-art resolutions) to
 * [maxEntries]: oldest misses ("!epochDay") go first — they are
 * cheap to re-resolve and carry no art — then oldest hits.
 * Insertion order is the age order (LinkedHashMap / snapshot map
 * restored from DataStore in stored order). Returns the trimmed
 * copy; the input is untouched.
 */
fun trimStringCache(
    entries: Map<String, String>,
    maxEntries: Int,
): Map<String, String> {
    require(maxEntries >= 0) { "maxEntries must not be negative" }
    if (entries.size <= maxEntries) return entries
    var toDrop = entries.size - maxEntries
    val result = LinkedHashMap(entries)
    val missIterator = result.entries.iterator()
    while (toDrop > 0 && missIterator.hasNext()) {
        if (missIterator.next().value.startsWith("!")) {
            missIterator.remove()
            toDrop--
        }
    }
    val eldestIterator = result.entries.iterator()
    while (toDrop > 0 && eldestIterator.hasNext()) {
        eldestIterator.next()
        eldestIterator.remove()
        toDrop--
    }
    return result
}

/**
 * Entry-count AND byte-bounded trim for persisted string caches.
 * A count cap alone is not a bound when one value is a whole
 * JSON cast list or series detail: 2,000 such values can be
 * tens of megabytes. Misses ("!...") drop first, then eldest,
 * until both budgets fit. A single value larger than the whole
 * budget is dropped rather than retained.
 */
fun trimStringCacheBytes(
    entries: Map<String, String>,
    maxEntries: Int,
    maxBytes: Long,
): Map<String, String> {
    require(maxEntries >= 0) { "maxEntries must not be negative" }
    require(maxBytes >= 0) { "maxBytes must not be negative" }
    fun entryBytes(e: Map.Entry<String, String>): Long =
        e.key.toByteArray(Charsets.UTF_8).size.toLong() +
            e.value.toByteArray(Charsets.UTF_8).size.toLong() + 16L
    val result = LinkedHashMap(entries)
    var bytes = result.entries.sumOf { entryBytes(it) }
    fun dropWhile(predicate: (Map.Entry<String, String>) -> Boolean) {
        val iterator = result.entries.iterator()
        while ((result.size > maxEntries || bytes > maxBytes) &&
            iterator.hasNext()
        ) {
            val entry = iterator.next()
            if (!predicate(entry)) continue
            bytes -= entryBytes(entry)
            iterator.remove()
        }
    }
    dropWhile { it.value.startsWith("!") }
    dropWhile { true }
    return result
}

/**
 * Age-ordered trim for rating caches (audit1 #34). Rating
 * values carry their resolve day: misses as "!epochDay…",
 * hits with a trailing "|epochDay" segment (older hits
 * have none and count as day 0, so they evict first).
 * Eviction is oldest-day first, misses before hits on the
 * same day — never hash/shard order, which used to drop
 * arbitrary (possibly just-resolved) ratings while keeping
 * ancient misses. Count AND byte budgets both apply.
 */
fun ratingCacheDay(value: String): Long {
    if (value.startsWith("!")) {
        return value.substringBefore('|').drop(1)
            .toLongOrNull() ?: 0L
    }
    val last = value.substringAfterLast('|', "")
    // A trailing segment is a day only when it is a plain
    // epoch-day number in a plausible range; genre labels
    // and ratings never look like that.
    val day = last.toLongOrNull() ?: return 0L
    return if (day in 10_000L..100_000L) day else 0L
}

fun trimRatingCache(
    entries: Map<String, String>,
    maxEntries: Int,
    maxBytes: Long,
): Map<String, String> {
    require(maxEntries >= 0) { "maxEntries must not be negative" }
    require(maxBytes >= 0) { "maxBytes must not be negative" }
    fun entryBytes(e: Map.Entry<String, String>): Long =
        e.key.toByteArray(Charsets.UTF_8).size.toLong() +
            e.value.toByteArray(Charsets.UTF_8).size.toLong() + 16L
    var bytes = entries.entries.sumOf { entryBytes(it) }
    if (entries.size <= maxEntries && bytes <= maxBytes) {
        return entries
    }
    val ordered = entries.entries.sortedWith(
        compareBy<Map.Entry<String, String>> {
            ratingCacheDay(it.value)
        }.thenBy { if (it.value.startsWith("!")) 0 else 1 },
    )
    val result = LinkedHashMap(entries)
    for (entry in ordered) {
        if (result.size <= maxEntries && bytes <= maxBytes) break
        bytes -= entryBytes(entry)
        result.remove(entry.key)
    }
    return result
}
