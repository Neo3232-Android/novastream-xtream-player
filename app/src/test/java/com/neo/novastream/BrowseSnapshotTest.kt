package com.neo.novastream

import com.neo.novastream.data.BrowseSnapshot
import com.neo.novastream.data.BackgroundWorkGate
import com.neo.novastream.data.BrowseSnapshotLogic
import com.neo.novastream.data.Category
import com.neo.novastream.data.ComputeOutcome
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.Discovery
import com.neo.novastream.data.SharedCompute
import com.neo.novastream.data.SortMode
import com.neo.novastream.data.StreamItem
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Durable prepared browse snapshot (v1.2.173): Mohammed's Movies
 * sat on "Loading titles…" ~2s on first entry every cold launch.
 * These pin encode/decode, scope invalidation, stale-catalog
 * rejection, shared-compute dedupe/priority, and snapshot size /
 * resolve cost at his real ~32k catalog scale.
 */
class BrowseSnapshotTest {

    private fun item(id: Int, name: String = "Movie $id 2024") = StreamItem(
        id = id.toString(),
        name = name,
        icon = "https://img.example/$id.jpg",
        categoryId = "${id % 40}",
        type = ContentType.VOD,
        added = 1_700_000_000L + id,
    )

    private fun keyHash(
        profileId: String = "p1",
        viewerId: String = "v1",
        sort: SortMode = SortMode.RECENT,
        hideAdult: Boolean = false,
        hidden: Set<String> = emptySet(),
        hiddenCats: Set<String> = emptySet(),
        taste: Set<String> = emptySet(),
        filters: Discovery.BrowseFilters = Discovery.BrowseFilters(),
    ) = BrowseSnapshotLogic.keyHash(
        ContentType.VOD, profileId, viewerId, sort, hideAdult,
        hidden, hiddenCats, taste, filters,
    )

    private fun snapshot(
        items: List<StreamItem>,
        fetchedAt: Long = 1234L,
        hash: String = keyHash(),
    ): BrowseSnapshot {
        val result = Discovery.BrowseResult(
            items = items,
            versionCounts = mapOf("VOD_1" to 3, "VOD_2" to 1),
            totalVersions = items.size + 2,
        )
        return BrowseSnapshotLogic.fromResult(
            keyHash = hash,
            type = ContentType.VOD,
            catalogFetchedAt = fetchedAt,
            catalogFingerprint = BrowseSnapshotLogic.fingerprint(
                ContentType.VOD, items, emptyList(),
            ),
            result = result,
            categoryCounts = mapOf("1" to items.size),
        )!!
    }

    @Test
    fun `snapshot encode decode round trip caps first window`() {
        val items = (1..1000).map { item(it) }
        val snap = snapshot(items)
        assertEquals(BrowseSnapshotLogic.MAX_FIRST_ITEMS, snap.firstItems.size)
        assertEquals(1000, snap.orderedIds.size)
        // Only multi-version counts persist.
        assertEquals(mapOf("VOD_1" to 3), snap.versionCounts)
        val decoded = BrowseSnapshotLogic.decode(
            BrowseSnapshotLogic.encode(snap),
        )!!
        // encode() stamps the cache-integrity checksum
        // (v1.2.381); content is otherwise identical.
        assertTrue(decoded.checksum != 0L)
        assertEquals(snap, decoded.copy(checksum = 0L))
    }

    @Test
    fun `corrupt and oversized snapshots decode to null`() {
        assertNull(BrowseSnapshotLogic.decode(null))
        assertNull(BrowseSnapshotLogic.decode(""))
        assertNull(BrowseSnapshotLogic.decode("{not json"))
        assertNull(
            BrowseSnapshotLogic.decode(
                "x".repeat(
                    BrowseSnapshotLogic.MAX_SNAPSHOT_BYTES.toInt() + 1,
                ),
            ),
        )
    }

    @Test
    fun `key hash changes with every scope input`() {
        val base = keyHash()
        assertNotEquals(base, keyHash(profileId = "p2"))
        assertNotEquals(base, keyHash(viewerId = "v2"))
        assertNotEquals(base, keyHash(sort = SortMode.NAME))
        assertNotEquals(base, keyHash(hideAdult = true))
        assertNotEquals(base, keyHash(hidden = setOf("VOD_9")))
        assertNotEquals(base, keyHash(hiddenCats = setOf("9")))
        assertNotEquals(base, keyHash(taste = setOf("VOD_9")))
        assertNotEquals(
            base,
            keyHash(filters = Discovery.BrowseFilters(genre = "Drama")),
        )
        // Set order must not matter.
        assertEquals(
            keyHash(hidden = setOf("a", "b")),
            keyHash(hidden = setOf("b", "a")),
        )
    }

    @Test
    fun `validation rejects stale catalog wrong scope and tampering`() {
        val items = (1..10).map { item(it) }
        val snap = snapshot(items)
        assertTrue(
            BrowseSnapshotLogic.isValid(
                snap, keyHash(), ContentType.VOD, 1234L,
            ),
        )
        // Stale catalog (refresh landed) never paints.
        assertFalse(
            BrowseSnapshotLogic.isValid(
                snap, keyHash(), ContentType.VOD, 9999L,
            ),
        )
        // Wrong profile/sort/filter scope never paints.
        assertFalse(
            BrowseSnapshotLogic.isValid(
                snap, keyHash(profileId = "p2"), ContentType.VOD, 1234L,
            ),
        )
        assertFalse(
            BrowseSnapshotLogic.isValid(
                snap, keyHash(), ContentType.SERIES, 1234L,
            ),
        )
        // Tampered counts / first window / version are rejected.
        assertFalse(
            BrowseSnapshotLogic.isValid(
                snap.copy(totalItems = 999),
                keyHash(), ContentType.VOD, 1234L,
            ),
        )
        assertFalse(
            BrowseSnapshotLogic.isValid(
                snap.copy(firstItems = listOf(item(999))),
                keyHash(), ContentType.VOD, 1234L,
            ),
        )
        assertFalse(
            BrowseSnapshotLogic.isValid(
                snap.copy(version = 99),
                keyHash(), ContentType.VOD, 1234L,
            ),
        )
    }

    @Test
    fun `refresh stale snapshot paints but wrong scope never does`() {
        val items = (1..10).map { item(it) }
        val snap = snapshot(items, fetchedAt = 1234L)
        // Same scope, newer catalog generation: paintable
        // (stale-while-revalidate), not valid-as-verified.
        assertTrue(
            BrowseSnapshotLogic.isPaintable(
                snap, keyHash(), ContentType.VOD,
            ),
        )
        assertFalse(
            BrowseSnapshotLogic.isValid(
                snap, keyHash(), ContentType.VOD, 9999L,
            ),
        )
        // Wrong viewer/hidden scope must never paint stale.
        assertFalse(
            BrowseSnapshotLogic.isPaintable(
                snap, keyHash(viewerId = "kids"), ContentType.VOD,
            ),
        )
        assertFalse(
            BrowseSnapshotLogic.isPaintable(
                snap, keyHash(hidden = setOf("x")), ContentType.VOD,
            ),
        )
    }

    @Test
    fun `fingerprint changes when catalog content changes`() {
        val items = (1..100).map { item(it) }
        val cats = listOf(Category("1", "Action", ContentType.VOD))
        val base = BrowseSnapshotLogic.fingerprint(
            ContentType.VOD, items, cats,
        )
        assertEquals(
            base,
            BrowseSnapshotLogic.fingerprint(ContentType.VOD, items, cats),
        )
        // New episode stamp move / rename / poster / category change.
        assertNotEquals(
            base,
            BrowseSnapshotLogic.fingerprint(
                ContentType.VOD,
                items.mapIndexed { i, it ->
                    if (i == 0) it.copy(added = it.added + 1) else it
                },
                cats,
            ),
        )
        assertNotEquals(
            base,
            BrowseSnapshotLogic.fingerprint(
                ContentType.VOD,
                items.mapIndexed { i, it ->
                    if (i == 0) it.copy(name = "Renamed 2024") else it
                },
                cats,
            ),
        )
        assertNotEquals(
            base,
            BrowseSnapshotLogic.fingerprint(
                ContentType.VOD, items,
                listOf(Category("1", "Drama", ContentType.VOD)),
            ),
        )
        assertNotEquals(
            base,
            BrowseSnapshotLogic.fingerprint(
                ContentType.VOD, items + item(101), cats,
            ),
        )
    }

    @Test
    fun `resolve full order and partial first window`() {
        val items = (1..1000).map { item(it) }
        val snap = snapshot(items)
        val full = BrowseSnapshotLogic.resolve(snap, items.reversed())
        assertEquals(items.map { it.id }, full.items.map { it.id })
        assertEquals(1000, full.totalItems)
        assertTrue(BrowseSnapshotLogic.isFullyResolved(snap, full))

        // Catalog lost titles: resolve skips missing IDs and
        // paints every survivor in prepared order (never
        // truncates at the first gap); caller still verifies
        // and swaps in the recomputed list.
        val partial = BrowseSnapshotLogic.resolve(
            snap, items.drop(500),
        )
        assertEquals(
            items.drop(500).map { it.id },
            partial.items.map { it.id },
        )
        assertEquals(500, partial.totalItems)
        assertFalse(BrowseSnapshotLogic.isFullyResolved(snap, partial))
    }

    @Test
    fun `snapshot at 32k scale is compact and resolves fast`() {
        val items = (1..32_753).map { item(it) }
        val snap = snapshot(items)
        val encoded = BrowseSnapshotLogic.encode(snap)
        val bytes = encoded.toByteArray(Charsets.UTF_8).size
        println("browse snapshot 32k: $bytes bytes")
        assertTrue("snapshot $bytes bytes", bytes < 1_500_000)

        val decoded = BrowseSnapshotLogic.decode(encoded)!!
        // Warm up, then measure fingerprint + resolve (the cold
        // launch seed/verify path that replaces the 2s compute).
        BrowseSnapshotLogic.fingerprint(
            ContentType.VOD, items.take(2000), emptyList(),
        )
        val startNs = System.nanoTime()
        val fingerprint = BrowseSnapshotLogic.fingerprint(
            ContentType.VOD, items, emptyList(),
        )
        val resolved = BrowseSnapshotLogic.resolve(decoded, items)
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000
        println("browse snapshot fingerprint+resolve 32k: ${elapsedMs}ms")
        assertEquals(snap.catalogFingerprint, fingerprint)
        assertEquals(items.size, resolved.items.size)
        assertTrue("seed/verify took ${elapsedMs}ms", elapsedMs < 2_000)
    }

    @Test
    fun `shared compute dedupes concurrent waiters`() = runBlocking {
        val shared = SharedCompute<String, Int>()
        val runs = AtomicInteger(0)
        val a = async {
            shared.computeOnce("k", priority = 0) { _, _ ->
                runs.incrementAndGet()
                delay(150)
                ComputeOutcome.Completed(42)
            }
        }
        val b = async {
            shared.computeOnce("k", priority = 10) { _, _ ->
                runs.incrementAndGet()
                ComputeOutcome.Completed(7)
            }
        }
        assertEquals(42, a.await())
        assertEquals(42, b.await())
        assertEquals(1, runs.get())
        assertEquals(0, shared.inFlightCount)
    }

    @Test
    fun `tapped priority jumps queued prewarm and aborted prewarm retries`() =
        runBlocking {
            val shared = SharedCompute<String, String>()
            val order = mutableListOf<String>()
            // Low-priority prewarm starts first and aborts when the
            // tapped task queues behind it.
            val prewarm = async {
                shared.computeOnce("series", priority = -1) { shouldContinue, _ ->
                    synchronized(order) { order.add("series-start") }
                    var waited = 0
                    while (shouldContinue() && waited < 200) {
                        delay(10)
                        waited++
                    }
                    if (!shouldContinue()) {
                        synchronized(order) { order.add("series-abort") }
                        ComputeOutcome.Retry
                    } else {
                        synchronized(order) { order.add("series-done") }
                        ComputeOutcome.Completed("series")
                    }
                }
            }
            delay(50)
            val tapped = async {
                shared.computeOnce("movies", priority = 10) { _, _ ->
                    synchronized(order) { order.add("movies-done") }
                    ComputeOutcome.Completed("movies")
                }
            }
            assertEquals("movies", tapped.await())
            assertEquals("series", prewarm.await())
            val snapshotOrder = synchronized(order) { order.toList() }
            assertTrue(
                snapshotOrder.toString(),
                snapshotOrder.indexOf("movies-done") <
                    snapshotOrder.indexOf("series-done"),
            )
            assertEquals(0, shared.inFlightCount)
        }

    @Test
    fun `cancelling one waiter keeps shared work for the other`() =
        runBlocking {
            val shared = SharedCompute<String, Int>()
            val runs = AtomicInteger(0)
            val first = async {
                shared.computeOnce("k", priority = 0) { _, _ ->
                    runs.incrementAndGet()
                    delay(150)
                    ComputeOutcome.Completed(5)
                }
            }
            val second = async {
                shared.computeOnce("k", priority = 0) { _, _ ->
                    runs.incrementAndGet()
                    ComputeOutcome.Completed(9)
                }
            }
            delay(30)
            first.cancel()
            assertEquals(5, second.await())
            assertEquals(1, runs.get())
        }

    @Test
    fun `background gate waits for scroll and poster settle`() {
        val now = 100_000L
        // Scrolling now: never run, even if posters are idle.
        assertTrue(
            !BackgroundWorkGate.canRun(
                now, scrollingNow = true,
                lastScrollActivityMs = now - 10_000,
                posterPending = 0,
                lastPosterActivityMs = now - 10_000,
            ),
        )
        // Scroll ended 1s ago: still inside the settle window.
        assertTrue(
            !BackgroundWorkGate.canRun(
                now, scrollingNow = false,
                lastScrollActivityMs = now - 1_000,
                posterPending = 0,
                lastPosterActivityMs = now - 10_000,
            ),
        )
        // Posters still decoding: never run.
        assertTrue(
            !BackgroundWorkGate.canRun(
                now, scrollingNow = false,
                lastScrollActivityMs = now - 10_000,
                posterPending = 2,
                lastPosterActivityMs = now - 10_000,
            ),
        )
        // Poster finished 1s ago: settle not reached.
        assertTrue(
            !BackgroundWorkGate.canRun(
                now, scrollingNow = false,
                lastScrollActivityMs = now - 10_000,
                posterPending = 0,
                lastPosterActivityMs = now - 1_000,
            ),
        )
        // Idle + settled: run. Urgent tap/search always runs.
        assertTrue(
            BackgroundWorkGate.canRun(
                now, scrollingNow = false,
                lastScrollActivityMs = now - 3_000,
                posterPending = 0,
                lastPosterActivityMs = now - 3_000,
            ),
        )
        assertTrue(
            BackgroundWorkGate.canRun(
                now, scrollingNow = true,
                lastScrollActivityMs = now,
                posterPending = 5,
                lastPosterActivityMs = now,
                urgent = true,
            ),
        )
    }

    @Test
    fun `deferred background work frees slot and later completes`() =
        runBlocking {
            val shared = SharedCompute<String, String>()
            val order = mutableListOf<String>()
            var attempts = 0
            val deferred = async {
                shared.computeOnce("verify", priority = -20) { _, _ ->
                    attempts++
                    synchronized(order) { order.add("verify-$attempts") }
                    if (attempts == 1) {
                        ComputeOutcome.Deferred(300)
                    } else {
                        ComputeOutcome.Completed("verified")
                    }
                }
            }
            delay(50)
            // While verify is deferred, other work uses the slot.
            val tapped = async {
                shared.computeOnce("movies", priority = 10) { _, _ ->
                    synchronized(order) { order.add("movies") }
                    ComputeOutcome.Completed("movies")
                }
            }
            assertEquals("movies", tapped.await())
            assertEquals("verified", deferred.await())
            val snapshotOrder = synchronized(order) { order.toList() }
            assertEquals(
                listOf("verify-1", "movies", "verify-2"),
                snapshotOrder,
            )
            assertEquals(0, shared.inFlightCount)
        }

    @Test
    fun `tampered stamped snapshot is refused for self-heal`() {
        val snap = snapshot((1..50).map { item(it) })
        val encoded = BrowseSnapshotLogic.encode(snap)
        // Flip a title inside the stamped file: checksum no
        // longer matches, decode refuses the whole snapshot
        // so Store deletes it and recomputes (self-heal).
        val tampered = encoded.replace("Movie 7 2024", "Movie X 2024")
        assertNotEquals(encoded, tampered)
        assertNull(BrowseSnapshotLogic.decode(tampered))
        // Legacy unstamped snapshot still decodes once and is
        // re-stamped on the next save.
        val legacy = com.neo.novastream.data.JsonUtil.json
            .encodeToString(
                BrowseSnapshot.serializer(),
                snap.copy(checksum = 0L),
            )
        assertEquals(
            snap,
            BrowseSnapshotLogic.decode(legacy),
        )
    }
}
